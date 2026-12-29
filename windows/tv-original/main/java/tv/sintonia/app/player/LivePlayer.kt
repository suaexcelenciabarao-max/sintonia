package tv.sintonia.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import tv.sintonia.app.data.Item
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
fun agentFactory(http: OkHttpClient) = OkHttpDataSource.Factory(http.newBuilder().cache(null).readTimeout(20, TimeUnit.SECONDS).build())

/** Atraso do som, em microssegundos: positivo faz o áudio sair depois da imagem. */
class Sound { @Volatile var delayUs = 0L }

@OptIn(UnstableApi::class)
private class Renderers(ctx: Context, private val sound: Sound) : DefaultRenderersFactory(ctx) {
    override fun buildAudioSink(c: Context, float: Boolean, params: Boolean): AudioSink? = super.buildAudioSink(c, float, params)?.let { sink ->
        object : ForwardingAudioSink(sink) {
            // O relógio da imagem segue o do som; adiantá-lo atrasa o áudio.
            override fun getCurrentPositionUs(ended: Boolean) = super.getCurrentPositionUs(ended).let { if (it == AudioSink.CURRENT_POSITION_NOT_SET) it else it + sound.delayUs }
        }
    }
}

@OptIn(UnstableApi::class)
fun buildPlayer(ctx: Context, net: OkHttpDataSource.Factory, live: Boolean, sound: Sound = Sound(), audio: String = "pt", text: String = "", alone: Boolean = true): ExoPlayer {
    val data = DefaultDataSource.Factory(ctx, net)
    val b = ExoPlayer.Builder(ctx, Renderers(ctx, sound).setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)).setMediaSourceFactory(DefaultMediaSourceFactory(ctx).setDataSourceFactory(data))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), alone)
    // Memória curta: a troca de canal fica rápida e a Mi Box não sofre.
    if (live) b.setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 30_000, 1_000, 2_500).setPrioritizeTimeOverSizeThresholds(true).build())
    // No celular o som continua com a tela apagada, e tirar o fone pausa em vez de tocar alto.
    if (tv.sintonia.app.PHONE) b.setWakeMode(C.WAKE_MODE_NETWORK).setHandleAudioBecomingNoisy(alone)
    return b.build().apply { trackSelectionParameters = trackSelectionParameters.buildUpon().setPreferredAudioLanguages(audio, "pt", "por")
        .apply { if (text.isEmpty()) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) else setPreferredTextLanguage(text) }.build() }
}

/** Só para arquivos do próprio aparelho. */
fun localPlayer(ctx: Context): ExoPlayer = buildPlayer(ctx, OkHttpDataSource.Factory(okhttp3.OkHttpClient() as okhttp3.Call.Factory), false)
fun mediaItem(url: String, forceHls: Boolean = false, id: String = ""): MediaItem = MediaItem.Builder().setUri(url).setMediaId(id)
    .apply { if (forceHls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()

/** Um único player para a TV ao vivo: muitos provedores aceitam só uma conexão por conta. */
@OptIn(UnstableApi::class)
class LivePlayer(private val ctx: Context, http: OkHttpClient, private val scope: CoroutineScope, /** falso na multitela: os players dividem o som entre si */ private val alone: Boolean = true, private val agent: suspend (Item) -> String, private val urls: suspend (Item) -> List<String>, /** a fita, se este canal já está sendo gravado: aí não se abre outra conexão */ private val taped: (Item) -> Tape? = { null }) {
    private val net = agentFactory(http); private val web = http
    enum class Status { IDLE, LOADING, PLAYING, FAILED }
    var channel by mutableStateOf<Item?>(null); private set
    var status by mutableStateOf(Status.IDLE); private set
    var player by mutableStateOf<ExoPlayer?>(null); private set
    /** já apareceu imagem neste canal; rádio nunca tem */
    var pictured by mutableStateOf(false); private set
    var volume = 1f; set(v) { field = v; player?.volume = v }
    /** o canal não voltou depois de todas as tentativas */
    var onFail: ((Item) -> Unit)? = null
    /** estava passando e parou para carregar */
    var onStall: ((Item) -> Unit)? = null
    private var tries: List<MediaItem> = emptyList()
    private var attempt = 0
    private var job: Job? = null; private var guard: Job? = null
    /** endereço que já funcionou neste canal: na queda, ele é tentado primeiro */
    private var good = 0
    private var played = false
    /** o canal estava passando, caiu e está sendo reiniciado */
    var restarting by mutableStateOf(false); private set
    /** quando o problema começou; zero com o canal bem */
    private var since = 0L
    private var began = 0L
    private fun clock() = android.os.SystemClock.elapsedRealtime()

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(s: Int) {
            when (s) {
                Player.STATE_READY -> { status = Status.PLAYING; played = true; restarting = false }
                Player.STATE_BUFFERING -> { if (played && status == Status.PLAYING && clock() - began > 8_000) channel?.let { onStall?.invoke(it) }; status = Status.LOADING }
                // Transmissão ao vivo não termina: se "acabou", a conexão caiu.
                Player.STATE_ENDED -> { val x = past; if (x == null) retry() else { val t = x.from + (player?.currentPosition ?: 0)
                    // Acabou o pedaço pedido: segue do ponto em que parou, até alcançar o ao vivo.
                    if (t > now() - 90_000) live() else if (t - x.from < 20_000) lost() else rewind(t, t + 3_600_000) } }
            }
        }
        override fun onRenderedFirstFrame() { pictured = true }
        override fun onPlayerError(e: PlaybackException) {
            (generateSequence<Throwable>(e) { it.cause }.firstOrNull { it is HttpDataSource.InvalidResponseCodeException } as? HttpDataSource.InvalidResponseCodeException)?.let { refusal = it.responseCode }
            if (past != null) retry()
            else if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) player?.run { seekToDefaultPosition(); prepare() } else retry()
        }
        override fun onIsPlayingChanged(on: Boolean) {
            // Só zera as tentativas após tocar de verdade por um tempo.
            if (on) { val c = channel; scope.launch { delay(10_000); if (player?.isPlaying == true && channel == c) { if (attempt > 0) good = slot(); attempt = 0; since = 0 } } }
        }
    }

    fun play(c: Item) {
        if (channel?.id == c.id && status != Status.FAILED && player != null) { if (past != null) live(); return }
        clear()
        refusal = 0; channel = c; status = Status.LOADING; attempt = 0; pictured = false; good = 0; played = false; restarting = false; since = clock(); began = since
        job?.cancel(); watch()
        job = scope.launch {
            val p = player ?: buildPlayer(ctx, net, true, alone = alone).also { it.volume = volume; it.addListener(listener); player = it }
            p.stop(); net.setUserAgent(agent(c))
            val list = try { urls(c) } catch (e: Exception) { if (e is CancellationException) throw e; emptyList() }
            tries = list.flatMap { u -> if (".m3u8" in u) listOf(mediaItem(u)) else listOf(mediaItem(u), mediaItem(u, forceHls = true)) }
            // A conexão anterior leva um instante para fechar, e a conta pode aceitar só uma.
            if (gap) { gap = false; delay(800) }
            val r = taped(c); start()
            // Guardar desde já: dá para voltar mesmo sem ter pausado antes.
            if (keep && r == null) { delay(6_000); if (channel?.id == c.id && status == Status.PLAYING && past == null) hold() }
        }
    }

    // ---------- pausar e voltar no tempo ----------
    /** programa que já passou, pedido ao provedor. [from]: a hora do começo do vídeo */
    class Past(val from: Long, val stop: Long)
    var past by mutableStateOf<Past?>(null); private set
    var held by mutableStateOf(false); private set
    /** quanto o canal está atrás do ao vivo, em milissegundos, por causa de pausas e voltas */
    var lag by mutableLongStateOf(0L); private set
    /** guardar o canal o tempo todo, e não só depois de pausar */
    var keep = false
    /** resposta do servidor na última falha; 0 = nem respondeu */
    var refusal = 0; private set
    /** pede ao provedor o que passou entre dois horários */
    var replay: (suspend (Item, Long, Long) -> List<String>)? = null
    /** o que já passou não abriu */
    var onLost: (() -> Unit)? = null
    private var tape: Tape? = null; private var own = false; private var grab: Grabber? = null; private var since0 = 0L
    /** canal em pedaços: a fita começou à parte e o player ainda precisa passar para ela */
    private var gap = false
    private var jumpIn = false; private var tee: Tee? = null
    private fun now() = System.currentTimeMillis()
    val shifted get() = past != null || held || lag > 0
    /** a hora em que passou o que está na tela; nulo no ao vivo */
    fun moment(): Long? = past?.let { it.from + (player?.currentPosition ?: 0) } ?: if (held) since0 - lag else if (lag > 0) now() - lag else null

    private fun clear() { grab?.stop(); grab = null; val t = tape; tape = null; if (own && t != null) { t.end(); t.file.delete() }; own = false; tee = null; jumpIn = false; past = null; held = false; lag = 0 }
    /** Começa a guardar o canal a partir de agora, na mesma conexão. */
    private fun hold(): Boolean {
        if (tape != null) return true
        val dir = java.io.File(ctx.cacheDir, "fita").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val room = minOf(dir.usableSpace - 2 * Tape.SPARE, 6_000_000_000L); if (room < 100_000_000) return false
        val t = try { Tape(java.io.File(dir, "${now()}.ts"), room) } catch (e: java.io.IOException) { return false }
        val u = tries.getOrNull(slot())?.localConfiguration?.uri?.toString() ?: return false; tape = t; own = true
        fun fetch() { scope.launch { if (tape !== t || t.ended) return@launch; val g = Grabber(web, listOf(u), channel?.let { agent(it) }.orEmpty(), t); grab = g; Thread({ g.run(Long.MAX_VALUE); t.end() }, "fita").start() } }
        if (tee?.divert(t) { fetch() } != true) { jumpIn = true; fetch() }
        return true
    }
    /** Falso se não há espaço para guardar o que vai passando. */
    fun pause(): Boolean { val p = player ?: return false; if (held) return true; if (past == null && !hold()) return false; since0 = now(); held = true; p.pause(); return true }
    fun resume() { if (!held) return; val t = tape; val gone = now() - since0; held = false; if (past != null) { player?.play(); return }
        lag += gone; if (jumpIn && t != null && gone > 5_000) roll(t, 0) else player?.play() }
    /** Falso quando não há para onde voltar. */
    fun jump(d: Long): Boolean {
        past?.let { x -> val p = player ?: return false; val to = moment()!! + d
            if (to > now() - 60_000) { live(); return true }
            if (p.isCurrentMediaItemSeekable && p.duration > 0 && to - x.from in 0 until p.duration) p.seekTo(to - x.from) else { val at = if (d > 0) (to + 59_999) / 60_000 * 60_000 else to; if (at > now() - 60_000) live() else rewind(at, maxOf(x.stop, at + 600_000)) } // sem isto, avançar meio minuto voltaria ao mesmo minuto
            return true }
        val t = tape ?: return false; val here = moment() ?: now(); val to = maxOf(here + d, t.began); if (to > now() - 3_000) { live(); return true }
        held = false; lag = now() - to; roll(t, t.at(to)); return true
    }
    /** Fecha a conexão sem sair do canal: a gravação vai usar essa vaga. */
    fun hush() { job?.cancel(); guard?.cancel(); player?.stop(); clear(); status = Status.LOADING }
    /** Vai para o começo do que está guardado. */
    fun first(): Boolean { val t = tape ?: return false; return jump(t.began - now()) }
    val fromTape get() = tape != null && !own
    /** Volta para o que está passando agora. */
    fun live() { val c = channel ?: return; player?.stop(); gap = own || past != null || grab != null; clear(); status = Status.FAILED; play(c) }
    /** Toca o que passou em [from]; os servidores contam por minuto. */
    fun rewind(from: Long, stop: Long) { val c = channel ?: return; val ask = replay ?: return
        job?.cancel(); player?.stop(); clear(); val at = from / 60_000 * 60_000; past = Past(at, stop); status = Status.LOADING; attempt = 0; played = false; since = clock(); began = since; watch()
        job = scope.launch { delay(800); val list = try { ask(c, at, minOf(stop + 300_000, now())) } catch (e: Exception) { if (e is CancellationException) throw e; emptyList() }
            tries = list.map { mediaItem(it) }; if (tries.isEmpty()) lost() else start() } }
    private fun lost() { onLost?.invoke(); live() }
    private fun roll(t: Tape, from: Long) { jumpIn = false; status = Status.LOADING; player?.run { setMediaSource(ProgressiveMediaSource.Factory({ TapeSource(t, from) }).createMediaSource(MediaItem.fromUri(android.net.Uri.fromFile(t.file)))); prepare(); playWhenReady = true } }

    /** Sinal preso não dá erro: a rodinha gira para sempre ou a imagem congela. Aqui isso é percebido e a conexão recomeça. */
    private fun watch() { guard?.cancel(); guard = scope.launch {
        var waiting = 0; var frozen = 0; var last = -1L
        while (true) { delay(STEP); val p = player ?: continue; if (held) { waiting = 0; frozen = 0; continue }
            if (p.playbackState == Player.STATE_BUFFERING) { waiting++; frozen = 0; if (waiting * STEP >= if (played) 12_000 else 18_000) { waiting = 0; retry() } }
            else if (p.isPlaying) { waiting = 0; if (p.currentPosition == last) { if (++frozen * STEP >= 8_000) { frozen = 0; retry() } } else frozen = 0; last = p.currentPosition }
            else { waiting = 0; frozen = 0 } }
    } }

    private fun slot() = if (tries.isEmpty()) 0 else (if (played) good + maxOf(0, attempt - 1) else attempt) % tries.size
    private fun start() {
        channel?.let(taped)?.takeIf { past == null && !it.ended }?.let { r -> tape = r; own = false; roll(r, r.at(now() - 4_000)); return }
        val m = tries.getOrNull(slot()) ?: return fail()
        tee = null
        player?.run {
            if (past != null || !alone || m.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8 || ".m3u8" in m.localConfiguration?.uri.toString()) setMediaItem(m)
            else setMediaSource(ProgressiveMediaSource.Factory({ Tee(net.createDataSource()).also { tee = it } }).createMediaSource(m))
            prepare(); playWhenReady = true
        }
    }

    private fun retry() {
        past?.let { x -> val t = moment()!!; if (played && t - x.from > 20_000) rewind(t, x.stop) else if (attempt + 1 < tries.size) { attempt++; start() } else lost(); return }
        // A fita acabou ou engasgou: volta para o ao vivo.
        if (tape != null) clear()
        attempt++; if (since == 0L) since = clock(); val down = clock() - since
        // Um canal que estava passando tem mais tempo para voltar do que um que nem abriu.
        // "Não existe" em todos os endereços não muda com insistência: melhor contar logo o motivo.
        if (!played && (refusal == 404 || refusal == 410) && attempt >= tries.size) return fail()
        if (tries.isEmpty() || down > 30_000 || attempt >= tries.size * 3 && (!played || down > 25_000)) return fail()
        status = Status.LOADING; restarting = played
        job?.cancel()
        job = scope.launch { if (attempt % tries.size == 0 || attempt > tries.size * 3) delay(2_000); start() }
    }
    internal fun fail() { job?.cancel(); guard?.cancel(); player?.stop(); clear(); status = Status.FAILED; channel?.let { onFail?.invoke(it) } }

    fun again() { val c = channel ?: return; status = Status.FAILED; play(c) }

    /** Fecha a conexão com o provedor. */
    fun stop() { job?.cancel(); guard?.cancel(); player?.release(); player = null; clear(); status = Status.IDLE; channel = null }
}

private const val STEP = 2_000L
