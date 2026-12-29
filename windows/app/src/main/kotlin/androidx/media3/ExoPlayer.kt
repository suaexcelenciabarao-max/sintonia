package androidx.media3.exoplayer

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.*
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Pixmap
import org.json.JSONArray
import org.json.JSONObject
import tv.sintonia.janela.LibMpv
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/** Uma fonte de vídeo: um endereço, ou uma leitura feita pelo próprio programa ([open]). */
class MediaSource(val item: MediaItem, val open: (() -> DataSource)? = null)
object ProgressiveMediaSource { class Factory(private val f: () -> DataSource) { fun createMediaSource(m: MediaItem) = MediaSource(m, f) } }

/**
 * O player do Sintonia no Windows: por fora, os mesmos comandos do player da TV; por dentro, o mpv.
 * Cada quadro vira uma imagem comum ([frame]), e por isso os menus passam por cima do vídeo e o mesmo vídeo aparece em qualquer janela.
 * Tudo aqui é chamado na linha da tela; o que vem do mpv chega de outras linhas e é trazido para ela.
 */
class ExoPlayer(live: Boolean, agent: () -> String, /** atraso do som, em microssegundos */ private val late: () -> Long = { 0 }) : Player {
    private val agentOf = agent; private val isLive = live
    private val m = LibMpv.lib
    private val h: Pointer = m.mpv_create() ?: throw IllegalStateException("O vídeo não pôde ser iniciado")
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()
    @Volatile private var dead = false
    private var items: List<MediaSource> = emptyList(); private var index = 0; private var from = 0L
    private var state = Player.STATE_IDLE; private var want = false; private var was = false
    /** cada abertura tem um número: o que ainda chegar da anterior é ignorado */
    private var turn = 0L; private var loaded = false; private var firstShown = false; private var seeking = false; private var caching = false
    private var time = 0.0; private var timeAt = 0L; private var total = 0.0; private var speedNow = 1f; private var loud = 1f; private var gain = 0f
    private var size = VideoSize.UNKNOWN; private var tracks = Tracks.EMPTY; private var code = 0; private var canSeek = false; private var fps = 0f
    private var prefs = TrackSelectionParameters()
    /** a fala da legenda que veio no vídeo */
    var cue by mutableStateOf(""); private set
    /** O quadro que está na tela. */
    @Volatile var frame: Image? = null; private set
    var frames by mutableIntStateOf(0); private set
    var shape by mutableStateOf(0f); private set

    private val streams = HashMap<Long, MediaSource>()
    private class Reading(val src: DataSource) { val buf = ByteArray(256 * 1024); @Volatile var shut = false }
    private val reads = ConcurrentHashMap<Long, Reading>(); private val cookies = AtomicLong(1)
    // O mpv guarda estes endereços: precisam viver tanto quanto o player.
    private val readFn = LibMpv.ReadFn { c, p, n -> val r = reads[Pointer.nativeValue(c)] ?: return@ReadFn -1
        try { val k = r.src.read(r.buf, 0, minOf(n, r.buf.size.toLong()).toInt()); if (k <= 0) 0 else { p.write(0, r.buf, 0, k); k.toLong() } } catch (e: IOException) { if (r.shut) 0 else -1 } catch (e: RuntimeException) { -1 } }
    private val closeFn = LibMpv.CloseFn { c -> reads.remove(Pointer.nativeValue(c))?.let { it.shut = true; shut(it.src) } }
    private val cancelFn = LibMpv.CloseFn { c -> reads[Pointer.nativeValue(c)]?.let { it.shut = true; shut(it.src) } }
    private val openFn = LibMpv.OpenFn { _, uri, info -> val id = uri.getString(0, "UTF-8").substringAfterLast('/').toLongOrNull() ?: return@OpenFn -13
        val s = synchronized(streams) { streams[id] } ?: return@OpenFn -13
        val d = s.open!!.invoke()
        try { d.open(DataSpec(s.item.localConfiguration!!.uri)); val c = cookies.getAndIncrement(); reads[c] = Reading(d)
            val z = Native.POINTER_SIZE.toLong(); info.setPointer(0, Pointer(c)); info.setPointer(z, com.sun.jna.CallbackReference.getFunctionPointer(readFn)); info.setPointer(2 * z, null); info.setPointer(3 * z, null)
            info.setPointer(4 * z, com.sun.jna.CallbackReference.getFunctionPointer(closeFn)); info.setPointer(5 * z, com.sun.jna.CallbackReference.getFunctionPointer(cancelFn)); 0 }
        catch (e: Exception) { (e as? HttpDataSource.InvalidResponseCodeException)?.let { code = it.responseCode }; shut(d); -13 } }
    /** Fechar uma fita pode esperar outra linha: nunca na do mpv. */
    private fun shut(d: DataSource) { thread(isDaemon = true, name = "fecha") { try { d.close() } catch (_: Exception) { } } }

    private var ctx: Pointer? = null; private val gate = Object(); private var due = false
    private val updateFn = LibMpv.UpdateFn { synchronized(gate) { due = true; gate.notifyAll() } }

    init {
        fun o(k: String, v: String) = m.mpv_set_option_string(h, k, v)
        o("config", "no"); o("terminal", "no"); o("load-scripts", "no"); o("ytdl", "no"); o("osc", "no"); o("input-default-bindings", "no"); o("input-vo-keyboard", "no"); o("osd-level", "0")
        o("vo", "libmpv"); o("idle", "yes"); o("keep-open", "no"); o("hwdec", "auto-copy-safe"); o("hwdec-software-fallback", "3"); o("vd-lavc-threads", "4")
        o("audio-client-name", "Sintonia"); o("audio-fallback-to-null", "yes"); o("volume-max", "400"); o("cache", "yes"); o("network-timeout", "20"); o("sub-visibility", "no"); o("sub-auto", "no"); o("audio-file-auto", "no")
        o("demuxer-lavf-o", "reconnect=0"); o("cache-pause-initial", "no"); o("cache-pause-wait", if (live) "1" else "1.5"); o("hr-seek", "yes"); o("sws-fast", "yes"); o("sws-scaler", "bilinear"); o("sw-fast", "yes"); o("audio-pitch-correction", "yes")
        if (live) { o("demuxer-max-bytes", "80MiB"); o("demuxer-max-back-bytes", "4MiB"); o("demuxer-readahead-secs", "30"); o("cache-secs", "30"); o("demuxer-lavf-analyzeduration", "2"); o("demuxer-lavf-probesize", "2000000"); o("force-seekable", "no") }
        else { o("demuxer-max-bytes", "150MiB"); o("demuxer-max-back-bytes", "60MiB"); o("demuxer-readahead-secs", "60"); o("cache-secs", "120") }
        m.mpv_request_log_messages(h, if (System.getProperty("sintonia.log") != null) "v" else "warn")
        check(m.mpv_initialize(h) >= 0) { "O vídeo não pôde ser iniciado" }
        m.mpv_stream_cb_add_ro(h, "sintonia", null, openFn)
        for ((n, p) in WATCHED.withIndex()) m.mpv_observe_property(h, n + 1L, p, 1)
        tv.sintonia.janela.Playing.all += this
        thread(isDaemon = true, name = "mpv") { events() }
        thread(isDaemon = true, name = "quadros", priority = Thread.MAX_PRIORITY - 2) { paint() }
    }

    // ---------- o que chega do mpv ----------
    private fun main(f: () -> Unit) = SwingUtilities.invokeLater { if (!dead) f() }
    private fun events() {
        while (!dead) {
            val e = m.mpv_wait_event(h, 1.0) ?: continue; val id = e.getInt(0); if (id == 0) continue
            val data = e.getPointer(16)
            when (id) {
                1 -> return
                2 -> { val text = data.getPointer(16).getString(0, "UTF-8"); Regex("HTTP error (\\d{3})").find(text)?.let { code = it.groupValues[1].toInt() }
                    if (LOG) print("mpv ${data.getPointer(0).getString(0)}: $text") }
                6 -> { }
                7 -> { val why = data.getInt(0); val err = data.getInt(4); val t = turn; main { if (t == turn) over(why, err) } }
                8 -> main { loaded = true; if (!isLive || from > 0) { }; tune() }
                21 -> main { seeking = false; if (loaded) update() }
                22 -> { val name = data.getPointer(0).getString(0); val v = if (data.getInt(8) == 1) data.getPointer(16)?.getPointer(0)?.getString(0, "UTF-8") else null; main { prop(name, v) } }
            }
        }
    }
    private fun prop(name: String, v: String?) { when (name) {
        "time-pos" -> if (v != null && !seeking) { time = v.toDoubleOrNull() ?: time; timeAt = System.nanoTime() }
        "duration" -> total = v?.toDoubleOrNull() ?: 0.0
        "paused-for-cache" -> { caching = v == "yes"; update() }
        "core-idle" -> update()
        "seekable" -> canSeek = v == "yes"
        "estimated-vf-fps", "container-fps" -> v?.toFloatOrNull()?.takeIf { it > 1 }?.let { if (name == "container-fps" || fps <= 0) fps = it }
        "sub-text" -> cue = v.orEmpty().trim()
        "video-params" -> v?.let { try { val o = JSONObject(it); val w = o.optInt("w"); val hh = o.optInt("h"); if (w > 0 && hh > 0) { val dw = o.optDouble("dw", w.toDouble()); val dh = o.optDouble("dh", hh.toDouble()); val turned = o.optInt("rotate") % 180 != 0
            size = VideoSize(if (turned) hh else w, if (turned) w else hh, 1f).let { s -> val r = if (turned) dh / dw else dw / dh; VideoSize(s.width, s.height, (r * s.height / s.width).toFloat()) }; shape = size.width * size.pixelWidthHeightRatio / size.height
            bright(o.optString("gamma")); listeners.forEach { l -> l.onVideoSizeChanged(size) } } } catch (_: org.json.JSONException) { } }
        "track-list" -> v?.let(::list)
    } }
    private var toned = false
    /** Filme em HDR sem isto fica lavado: as cores são trazidas para uma tela comum. */
    private fun bright(gamma: String) { val hdr = gamma == "pq" || gamma == "hlg"; if (hdr == toned || dead) return; if (!hdr && toned) return; toned = hdr
        cmd("vf", "add", "@hdr:lavfi=[scale=w='min(1920,iw)':h=-2,zscale=t=linear:npl=203,format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0,zscale=t=bt709:m=bt709:r=tv,format=yuv420p]") }

    private fun list(json: String) { val a = try { JSONArray(json) } catch (e: org.json.JSONException) { return }
        val all = (0 until a.length()).map { a.getJSONObject(it) }.filter { !it.optBoolean("albumart") }
        fun group(type: String, n: Int): Tracks.Group? { val l = all.filter { it.optString("type") == type }; if (l.isEmpty()) return null
            return Tracks.Group(TrackGroup(n, l.map { o -> val c = o.optString("codec").ifEmpty { null }; Format(o.optInt("id"), MimeTypes.of(c), o.optString("lang").ifEmpty { null }, o.optString("title").ifEmpty { null }, o.optInt("demux-w", -1), o.optInt("demux-h", -1), o.optDouble("demux-fps", -1.0).toFloat(), o.optInt("demux-bitrate", -1), o.optInt("demux-channel-count", o.optInt("audio-channels", -1)), o.optInt("demux-samplerate", -1), c in PICTURES) }), l.map { it.optBoolean("selected") }) }
        tracks = Tracks(listOfNotNull(group("video", C.TRACK_TYPE_VIDEO), group("audio", C.TRACK_TYPE_AUDIO), group("sub", C.TRACK_TYPE_TEXT)))
        m.mpv_set_property_string(h, "sub-visibility", if (chosen(C.TRACK_TYPE_TEXT)?.drawn == true) "yes" else "no")
        listeners.forEach { it.onTracksChanged(tracks) } }
    private fun chosen(type: Int): Format? = tracks.groups.firstOrNull { it.type == type }?.let { g -> (0 until g.length).firstOrNull(g::isTrackSelected)?.let(g::getTrackFormat) }

    private fun over(why: Int, err: Int) { when (why) {
        0 -> if (index + 1 < items.size) go(index + 1, 0, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) else { loaded = false; to(Player.STATE_ENDED) }
        4 -> { loaded = false; val c = code; val e = PlaybackException(m.mpv_error_string(err), if (c > 0) HttpDataSource.InvalidResponseCodeException(c) else null, err); from = currentPosition; to(Player.STATE_IDLE); listeners.forEach { it.onPlayerError(e) } }
    } }
    /** O estado que as telas veem, tirado do que o mpv diz. */
    private fun update() { if (state == Player.STATE_IDLE || state == Player.STATE_ENDED) return
        val busy = !loaded || seeking || caching && want || (chosen(C.TRACK_TYPE_VIDEO) != null && !firstShown); to(if (busy) Player.STATE_BUFFERING else Player.STATE_READY) }
    private fun to(s: Int) { val same = s == state; state = s; if (!same) listeners.forEach { it.onPlaybackStateChanged(s) }; playing() }
    private fun playing() { val p = isPlaying; if (p != was) { was = p; listeners.forEach { it.onIsPlayingChanged(p) } } }

    // ---------- quadros ----------
    /** A imagem não copia os pontos: usa esta memória enquanto estiver na tela. [gone]: quando saiu dela; nulo, ainda vai entrar ou está lá. */
    private class Sheet(val mem: Memory, val at: Pointer) { @Volatile var gone: Long? = 0L }
    @Volatile private var onScreen: Sheet? = null
    /** Uma folha que ninguém está vendo. Escrever por cima da que está na tela rasga a imagem. */
    private fun sheet(all: ArrayList<Sheet>, bytes: Long): Sheet { val now = System.nanoTime(); val out = all.filter { it.gone != null }
        return out.firstOrNull { now - it.gone!! > 100_000_000L } ?: if (all.size < 10) Memory(bytes + 64).let { Sheet(it, it.align(64)) }.also { all += it } else out.minByOrNull { it.gone!! } ?: all[0] }
    private fun paint() {
        val api = Memory(3).apply { setString(0, "sw") }; val cp = Memory(48).apply { clear(); setInt(0, 1); setPointer(8, api) }; val out = PointerByReference()
        if (m.mpv_render_context_create(out, h, cp) < 0) return
        val r = out.value; synchronized(gate) { ctx = r }; m.mpv_render_context_set_update_callback(r, updateFn, null)
        val dim = Memory(8); val fmt = Memory(8).apply { setString(0, "bgr0") }; val stride = Memory(8); val ps = Memory(16L * 5); var all = ArrayList<Sheet>(); var before: ArrayList<Sheet>? = null; var bw = 0; var bh = 0
        while (true) {
            synchronized(gate) { while (!due && !dead) gate.wait(500); due = false }
            if (dead) break
            if (m.mpv_render_context_update(r) and 1L == 0L) continue
            val s = size; if (s.width <= 0) { skip(r, dim, fmt, stride, ps); continue }
            // Nunca maior do que a tela: um filme em 4K sai em 1080p, que é o que os monitores mostram.
            val k = minOf(1f, MAX_W / s.width.toFloat(), MAX_H / s.height.toFloat()); val w = ((s.width * k).toInt() and 1.inv()).coerceAtLeast(2); val hh = ((s.height * k).toInt() and 1.inv()).coerceAtLeast(2); val st = (w * 4 + 63) / 64 * 64
            // As folhas do tamanho anterior ficam guardadas: a última ainda pode estar na tela.
            if (bw != w || bh != hh) { before = all; all = ArrayList(); bw = w; bh = hh }
            val page = sheet(all, st.toLong() * hh); val at = page.at; dim.setInt(0, w); dim.setInt(4, hh); stride.setLong(0, st.toLong()); fill(ps, dim, fmt, stride, at)
            if (m.mpv_render_context_render(r, ps) < 0) continue
            val pm = Pixmap.make(ImageInfo(w, hh, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), Pointer.nativeValue(at), st); val im = Image.makeFromPixmap(pm); pm.close()
            val t = turn; page.gone = null
            SwingUtilities.invokeLater { if (dead) page.gone = System.nanoTime() else { onScreen?.let { if (it !== page) it.gone = System.nanoTime() }; onScreen = page; frame = im; frames++; if (t == turn && loaded && !firstShown) { firstShown = true; listeners.forEach { it.onRenderedFirstFrame() }; update() } } }
        }
        m.mpv_render_context_set_update_callback(r, null, null); m.mpv_render_context_free(r)
        synchronized(gate) { ctx = null; gate.notifyAll() }
        // A janela ainda pode desenhar o último quadro uma vez.
        Thread.sleep(2_000); java.lang.ref.Reference.reachabilityFence(all); java.lang.ref.Reference.reachabilityFence(before)
    }
    private fun fill(ps: Memory, dim: Memory, fmt: Memory, stride: Memory, at: Pointer) { for ((n, x) in listOf(17 to dim, 18 to fmt, 19 to stride, 20 to at).withIndex()) { ps.setLong(n * 16L, 0); ps.setInt(n * 16L, x.first); ps.setPointer(n * 16L + 8, x.second) }; ps.setLong(64, 0); ps.setLong(72, 0) }
    private val tiny = Memory(4096)
    private fun skip(r: Pointer, dim: Memory, fmt: Memory, stride: Memory, ps: Memory) { dim.setInt(0, 16); dim.setInt(4, 16); stride.setLong(0, 64); fill(ps, dim, fmt, stride, tiny.align(64)); m.mpv_render_context_render(r, ps) }

    // ---------- comandos ----------
    private fun cmd(vararg a: String) { if (!dead) m.mpv_command_async(h, 0, arrayOf(*a, null)) }
    private fun set(k: String, v: String) { cmd("set", k, v) }
    fun setMediaItem(x: MediaItem) = setMediaSource(MediaSource(x))
    fun setMediaItem(x: MediaItem, at: Long) { items = listOf(MediaSource(x)); index = 0; from = at }
    fun setMediaItems(l: List<MediaItem>, i: Int, at: Long) { items = l.map { MediaSource(it) }; index = i; from = at.coerceAtLeast(0) }
    fun setMediaSource(x: MediaSource) { items = listOf(x); index = 0; from = 0 }
    override fun prepare() { if (items.isEmpty() || dead) return; open() }
    private fun open() {
        val s = items[index]; turn++; loaded = false; firstShown = false; seeking = false; caching = false; time = from / 1000.0; timeAt = 0; total = 0.0; code = 0; cue = ""; fps = 0f; canSeek = false; tracks = Tracks.EMPTY
        val u = s.item.localConfiguration!!; val url = if (s.open != null) { synchronized(streams) { streams.clear(); streams[turn] = s }; "sintonia://$turn" } else if (u.uri.scheme == "file") java.io.File(u.uri.path!!).path else u.uri.toString()
        set("user-agent", agentOf().ifEmpty { "Mozilla/5.0" }); set("start", if (from > 0) "${from / 1000.0}" else "none"); set("pause", if (want) "no" else "yes"); languages(); if (toned) { toned = false; cmd("vf", "remove", "@hdr") }
        set("demuxer-lavf-format", if (s.open != null) "mpegts" else if (u.mimeType == MimeTypes.APPLICATION_M3U8) "hls" else ""); cmd("loadfile", url, "replace"); state = Player.STATE_IDLE; to(Player.STATE_BUFFERING)
    }
    private fun go(n: Int, at: Long, why: Int) { val old = Player.PositionInfo(index, currentPosition); index = n; from = at; val new = Player.PositionInfo(n, at)
        listeners.forEach { it.onPositionDiscontinuity(old, new, if (why == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) Player.DISCONTINUITY_REASON_AUTO_TRANSITION else Player.DISCONTINUITY_REASON_SEEK) }
        open(); listeners.forEach { it.onMediaItemTransition(items[n].item, why) } }
    override fun play() { playWhenReady = true }
    override fun pause() { playWhenReady = false }
    override var playWhenReady: Boolean get() = want
        set(v) { if (v == want) return; if (!v) time = currentPosition / 1000.0; want = v; timeAt = 0; set("pause", if (v) "no" else "yes"); listeners.forEach { it.onPlayWhenReadyChanged(v, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) }; update(); playing() }
    override fun stop() { if (dead) return; if (loaded) from = currentPosition; turn++; loaded = false; cmd("stop"); cue = ""; to(Player.STATE_IDLE) }
    override fun seekTo(ms: Long) { val t = ms.coerceAtLeast(0); if (loaded) { seeking = true; time = t / 1000.0; timeAt = 0; cmd("seek", "${t / 1000.0}", "absolute"); if (state == Player.STATE_ENDED) state = Player.STATE_BUFFERING; update() } else { from = t; time = t / 1000.0; if (state != Player.STATE_IDLE) open() } }
    fun seekTo(i: Int, ms: Long) { if (i == index) seekTo(ms) else if (i in items.indices) go(i, ms, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) }
    fun seekToNextMediaItem() { if (index + 1 < items.size) go(index + 1, 0, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) }
    fun seekToPreviousMediaItem() { if (index > 0) go(index - 1, 0, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) }
    fun seekToDefaultPosition() { from = 0 }
    fun hasNextMediaItem() = index + 1 < items.size
    fun setPlaybackSpeed(x: Float) { speedNow = x; set("speed", "$x") }
    val playbackParameters get() = PlaybackParameters(speedNow)
    fun lateChanged() = set("audio-delay", "${late() / 1e6}")

    override val playbackState get() = state
    override val isPlaying get() = state == Player.STATE_READY && want
    /** Entre um aviso e outro do mpv o tempo segue pelo relógio, para barra e legenda não andarem aos saltos. */
    override val currentPosition: Long get() = ((time + if (isPlaying && timeAt > 0) ((System.nanoTime() - timeAt) / 1e9 * speedNow).coerceAtMost(.5) else 0.0) * 1000).toLong().coerceAtLeast(0)
    override val duration: Long get() = if (total > 0) (total * 1000).toLong() else C.TIME_UNSET
    override var volume: Float get() = loud; set(v) { loud = v.coerceIn(0f, 1f); sound() }
    /** amplificação, em decibéis */
    fun boost(db: Float) { gain = db; sound() }
    // O mpv sobe o som ao cubo; as telas falam em proporção direta.
    fun sound() { val v = tv.sintonia.janela.Volume.shown / 100.0; set("volume", "${100 * Math.cbrt(loud * v * v * Math.pow(10.0, gain / 20.0))}") }
    override val currentMediaItemIndex get() = index
    val currentMediaItem get() = items.getOrNull(index)?.item
    val isCurrentMediaItemSeekable get() = canSeek
    override val videoSize get() = size
    override val currentTracks get() = tracks
    val videoFormat: Format? get() = chosen(C.TRACK_TYPE_VIDEO)?.let { f -> Format(f.id, f.sampleMimeType, f.language, f.label, if (size.width > 0) size.width else f.width, if (size.height > 0) size.height else f.height, if (fps > 0) fps else f.frameRate, if (f.bitrate > 0) f.bitrate else ask("video-bitrate")?.toDoubleOrNull()?.toInt() ?: -1) }
    val audioFormat: Format? get() = chosen(C.TRACK_TYPE_AUDIO)?.let { f -> Format(f.id, f.sampleMimeType, f.language, f.label, channelCount = ask("audio-params/channel-count")?.toIntOrNull() ?: f.channelCount, sampleRate = f.sampleRate) }
    val audioSessionId get() = 0
    fun ask(k: String): String? { if (dead) return null; val p = m.mpv_get_property_string(h, k) ?: return null; return p.getString(0, "UTF-8").also { m.mpv_free(p) } }
    override fun addListener(l: Player.Listener) { listeners += l }
    override fun removeListener(l: Player.Listener) { listeners -= l }

    var trackSelectionParameters: TrackSelectionParameters get() = prefs; set(v) { val old = prefs; prefs = v; languages(); if (loaded) for (t in listOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT)) {
        val k = if (t == C.TRACK_TYPE_AUDIO) "aid" else "sid"; val p = v.pick[t]
        if (t in v.off) { if (t !in old.off) set(k, "no") } else if (p != null && p !== old.pick[t]) set(k, "${p.group.formats()[p.index].id}") else if (t in old.off) set(k, "auto") } }
    private fun TrackGroup.formats() = Tracks.Group(this, emptyList()).let { g -> (0 until g.length).map(g::getTrackFormat) }
    private fun languages() { fun all(l: List<String>) = l.flatMap { x -> TWIN[x] ?: listOf(x) }.distinct().joinToString(",")
        set("alang", all(prefs.audio)); set("slang", all(prefs.text)); if (!loaded) { set("sid", if (C.TRACK_TYPE_TEXT in prefs.off) "no" else "auto"); set("aid", "auto") } }
    private fun tune() { set("speed", "$speedNow"); lateChanged(); if (C.TRACK_TYPE_TEXT !in prefs.off && prefs.text.isEmpty() && prefs.pick[C.TRACK_TYPE_TEXT] == null) set("sid", "no"); update() }

    override fun release() { if (dead) return; dead = true; tv.sintonia.janela.Playing.all -= this; turn++; frame = null; listeners.clear(); reads.values.forEach { it.shut = true; shut(it.src) }
        synchronized(gate) { gate.notifyAll() }; m.mpv_wakeup(h)
        thread(isDaemon = true, name = "fim") { synchronized(gate) { val until = System.nanoTime() + 5_000_000_000; while (ctx != null && System.nanoTime() < until) gate.wait(200) }; m.mpv_terminate_destroy(h); keep(this) } }

    companion object { const val MAX_W = 1920f; const val MAX_H = 1080f
        private val LOG = System.getProperty("sintonia.log") != null
        private val WATCHED = listOf("time-pos", "duration", "paused-for-cache", "core-idle", "seekable", "container-fps", "estimated-vf-fps", "sub-text", "video-params", "track-list")
        private val PICTURES = setOf("dvb_subtitle", "hdmv_pgs_subtitle", "dvd_subtitle", "xsub", "dvb_teletext")
        private val TWIN = mapOf("pt" to listOf("pt-BR", "por", "pob", "pt"), "por" to listOf("por", "pt"), "en" to listOf("eng", "en"), "es" to listOf("spa", "es"), "fr" to listOf("fre", "fra", "fr"), "it" to listOf("ita", "it"), "de" to listOf("ger", "deu", "de"), "ja" to listOf("jpn", "ja"))
        private fun keep(p: ExoPlayer) { /* segura as funções chamadas pelo mpv até ele fechar de vez */ p.readFn.hashCode(); p.closeFn.hashCode(); p.cancelFn.hashCode(); p.openFn.hashCode(); p.updateFn.hashCode() } }
}
