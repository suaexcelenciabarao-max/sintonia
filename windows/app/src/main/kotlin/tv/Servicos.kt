package tv.sintonia.app

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import tv.sintonia.app.data.*
import tv.sintonia.app.player.Grabber
import tv.sintonia.app.player.Tape
import tv.sintonia.app.ui.hour
import tv.sintonia.janela.Pasta
import java.io.File

private val bg = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> Log.w("Serviços", "falhou", e) })
/** Relógios do programa: valem enquanto o Sintonia estiver aberto, mesmo minimizado. */
private class Clocks { private val jobs = HashMap<String, Job>()
    fun at(key: String, t: Long, f: suspend () -> Unit) { stop(key); jobs[key] = bg.launch { while (true) { val left = t - System.currentTimeMillis(); if (left <= 0) break; delay(left.coerceAtMost(30_000)) }; jobs.remove(key); f() } }
    fun stop(key: String) { jobs.remove(key)?.cancel() } }

/** Avisos do próprio Windows, com o Sintonia fora da tela. Quem desenha é a janela. */
object Tray { var show: (String, String) -> Unit = { _, _ -> } }

/** Gravações: agenda, estado e onde ficam os arquivos. */
object Recorder {
    const val LEAD = 60_000L; const val TAIL = 3 * 60_000L; const val SNIP = 10 * 60_000L
    class Live(val rec: Recording, val tape: Tape, internal val grab: Grabber, val since: Long = System.currentTimeMillis())
    val active = mutableStateMapOf<Long, Live>(); private val clocks = Clocks()
    fun of(c: Item?): Live? = if (c == null) null else active.values.firstOrNull { it.rec.sourceId == c.sourceId && it.rec.rid == c.rid }
    fun schedule(c: Context, r: Recording) = clocks.at("${r.id}", r.start - LEAD) { begin(c, r.id) }
    fun cancel(c: Context, id: Long) = clocks.stop("$id")
    fun begin(c: Context, id: Long): Boolean { if (id !in active) bg.launch { tape(id) }; return true }
    fun stop(id: Long) { active[id]?.grab?.stop() }

    data class Place(val dir: File, val name: String, val free: Long, val out: Boolean)
    /** Downloads, a pasta de Vídeos e, se houver, os outros discos. */
    fun places(c: Context): List<Place> { val home = File(System.getProperty("sintonia.videos") ?: File(System.getProperty("user.home"), "Videos").path, "Sintonia").apply { mkdirs() }; val own = home.toPath().root.toString()
        val down = Keep.downloads.apply { mkdirs() }
        return listOf(Place(down, "Pasta Downloads deste computador", down.usableSpace, false), Place(home, "Pasta Vídeos deste computador", home.usableSpace, false)) + File.listRoots().filter { it.path != own && it.usableSpace > 0 && it.canWrite() }.map { Place(File(it, "Sintonia"), "Disco ${it.path.take(2)}", it.usableSpace, true) } }
    fun place(c: Context): Place? { val l = places(c); val want = App.it.prefs.getString("rec_dir", ""); return (l.firstOrNull { it.dir.path == want } ?: l.firstOrNull())?.also { it.dir.mkdirs() } }
    fun size(b: Long) = if (b >= 1_000_000_000) "%.1f GB".format(java.util.Locale("pt", "BR"), b / 1e9) else "${b / 1_000_000} MB"

    suspend fun tidy(c: Context) { val dao = App.it.repo.dao; val now = System.currentTimeMillis()
        for (r in dao.recordings()) if (r.id !in active) when (r.state) {
            Rec.WAIT -> if (r.stop > now + 30_000) schedule(c, r) else dao.saveRecording(r.copy(state = Rec.FAILED, note = "O Sintonia estava fechado na hora"))
            Rec.ON -> if (r.stop > now + 30_000) schedule(c, r) else { val n = File(r.file).length(); dao.saveRecording(r.copy(state = if (n > 1_000_000) Rec.DONE else Rec.FAILED, bytes = n, note = "Ficou incompleta: o Sintonia foi fechado")) }
        } }
    private suspend fun tape(id: Long) {
        val app = App.it; val dao = app.repo.dao; val r = dao.recording(id) ?: return; val now = System.currentTimeMillis()
        if (r.state == Rec.DONE || r.state == Rec.FAILED || id in active) return
        suspend fun fail(why: String) { dao.saveRecording(r.copy(state = Rec.FAILED, note = why)); Tray.show("Não consegui gravar ${r.title}", why) }
        if (r.stop <= now) return fail("O Sintonia estava fechado na hora")
        val old = File(r.file).takeIf { r.file.isNotEmpty() && it.exists() }; val at = (if (id in Keep.phone) places(app).getOrNull(1) else place(app)) ?: return fail("Não encontrei onde guardar")
        if (at.free < 2 * Tape.SPARE) return fail("Falta espaço: restam ${size(at.free)}")
        val c = dao.anyItem(r.sourceId, Kind.LIVE, r.rid) ?: return fail("O canal não está mais na lista")
        val urls = try { app.repo.urls(c) } catch (e: UserError) { return fail(e.message.orEmpty()) }
        val file = old ?: File(at.dir, "${Titles.norm(r.title).replace(' ', '-').take(40).ifEmpty { "canal" }}-${java.text.SimpleDateFormat("dd-MM-yyyy-HH'h'mm").format(java.util.Date())}-${r.id}.ts")
        val tape = try { Tape(file, Long.MAX_VALUE) } catch (e: java.io.IOException) { return fail("Não consegui criar o arquivo") }
        val grab = Grabber(app.repo.http, urls, app.repo.userAgent(r.sourceId), tape)
        val on = r.copy(state = Rec.ON, file = file.path); dao.saveRecording(on); active[id] = Live(on, tape, grab)
        val saver = bg.launch { while (true) { delay(15_000); dao.grow(id, tape.size) } }
        try { val t = Thread({ grab.run(r.stop) }, "gravar$id").apply { isDaemon = true }; t.start(); withContext(NonCancellable) { while (t.isAlive) delay(300) } } finally { saver.cancel(); tape.end(); active.remove(id) }
        if (dao.recording(id) == null) { file.delete(); return }
        val n = tape.size
        if (n < 1_000_000) { file.delete(); return fail("O canal não abriu: ${grab.why.ifEmpty { "sem sinal" }}") }
        val why = if (tape.full) "Parou antes do fim por falta de espaço" else if (grab.falls > 2) "O sinal caiu ${grab.falls} vezes durante a gravação" else ""
        withContext(NonCancellable + Dispatchers.IO) { try { Relogio.fix(file) } catch (e: java.io.IOException) { Log.w("Gravar", "relógio", e) } }
        dao.saveRecording(on.copy(state = Rec.DONE, bytes = n, note = why, stop = minOf(r.stop, System.currentTimeMillis())))
        if (Keep.phone.remove(id)) return
        if (tv.sintonia.app.ui.isRadio(c)) { Tray.show("Gravação pronta: ${r.title}", why.ifEmpty { "Está em ${Keep.label(file.parentFile)}" }); return }
        if (why.isNotEmpty()) Tray.show("Gravação pronta: ${r.title}", why); dao.recording(id)?.let(Keep::finish)
    }
}

object Reminders {
    const val LEAD = 5 * 60_000L; const val STALE = 30 * 60_000L; const val HOW = ""; private val clocks = Clocks()
    /** os cartões que estão por cima da tela agora */
    val cards = mutableStateListOf<Reminder>()
    fun canCover(c: Context) = true; fun askCover(c: Context) = true
    fun at(r: Reminder) = if (r.auto) r.start else r.start - LEAD
    fun schedule(c: Context, r: Reminder) = clocks.at(r.key, at(r)) { ring(c, r) }
    fun cancel(c: Context, key: String) { clocks.stop(key); cards.removeAll { it.key == key } }
    fun ring(c: Context, r: Reminder) { if (App.it.prefs.getBoolean(Mine.KIDS, false)) return; if (cards.none { it.key == r.key }) cards += r }
    suspend fun tidy() { val now = System.currentTimeMillis(); val dao = App.it.repo.dao; dao.reminders().forEach { if (it.start < now - STALE || isGoal(it)) dao.dropReminder(it.key) else schedule(App.it, it) } }
    suspend fun goal(c: Context, r: Reminder) { App.it.repo.dao.remind(r); withContext(Dispatchers.Main) { ring(c, r) } }
    fun isGoal(r: Reminder) = r.key.startsWith("gol")
    fun whenText(r: Reminder) = if (isGoal(r)) (if (r.channel.isEmpty()) r.label else "Passando em ${r.channel}") else (if (r.start > System.currentTimeMillis() + 30_000) "Começa às ${hour(r.start)}" else "Começando agora") + if (r.channel.isEmpty()) "" else " em ${r.channel}"
}
/** O relógio dos gols com o Sintonia minimizado. */
internal object GoalClock { private val clocks = Clocks(); fun at(t: Long) = clocks.at("gols", t) { withContext(Dispatchers.IO) { GoalWatch.check(App.it) } }; fun stop() = clocks.stop("gols") }

/** A fileira na tela inicial só existe na TV. */
object HomeRows { class Card(val item: Item, val poster: String, val text: String, val resume: Progress? = null); enum class State { NONE, OFF, ON, UNSUPPORTED }
    fun save(c: Context, picks: List<Card>, going: List<Card>) {}; fun picture(vararg u: String?) = u.firstOrNull { !it.isNullOrEmpty() && it.startsWith("http") }.orEmpty() }

/** A janelinha por cima dos outros programas. */
object Floating {
    var player by mutableStateOf<ExoPlayer?>(null); private set
    var turn by mutableIntStateOf(0); internal set
    var title = ""; private set; var closed: () -> Unit = {}; private set
    fun allowed(c: Context) = true
    fun show(c: Context, p: ExoPlayer, name: String, onClose: () -> Unit): Boolean { title = name; closed = onClose; player = p; return true }
    fun hide(c: Context) { player = null }
}

/** Avisos por notificação e baixar são do celular. */
object Alerts { suspend fun tip(c: Context, t: Long, sample: Boolean = false) = false; fun refresh(c: Context, wait: Long = 0) {} }
data class Saved(val sourceId: Long, val kind: Int, val rid: String, val season: Int = 0, val number: Int = 0, val title: String, val name: String = "", val category: String = "", val art: String = "", val plot: String = "", val ref: String = "", val ext: String = "", val state: Int = 0, val bytes: Long = 0, val total: Long = 0, val note: String = "", val at: Long = 0, val file: String = "") {
    val key get() = "$sourceId/$kind/$rid/$season/$number"; val code get() = if (kind == Kind.SERIES) "T$season E$number" else ""; val label get() = "$title $code"; val pending get() = false; val part = 0f
    companion object { const val WAIT = 0; const val ON = 1; const val DONE = 2; const val PAUSED = 3; const val FAILED = 4 } }
object Downloads { val list: List<Saved> = emptyList(); fun ready(s: Saved?): String? = null; fun find(sourceId: Long, kind: Int, rid: String, season: Int = 0, number: Int = 0): Saved? = null; fun local(url: String) = url.startsWith("file:"); fun hold(sourceId: Long) = false
    fun add(c: Context, l: List<Saved>) = 0; fun hurdle(c: Context) = ""; fun load(c: Context) {}; fun remove(key: String) {}; fun pause(key: String) {}; fun resume(c: Context, key: String) {}; fun free(c: Context) = 0L; fun offline(c: Context) = false; fun start(c: Context, again: Boolean = false) {} }
class Flyer
class FlyerRow(val lead: String, val text: String, val tail: String = "", val hot: Boolean = false, val rank: Int = 0)
class FlyerGame(val home: String, val away: String, val homeLogo: String?, val awayLogo: String?, val score: String, val time: String, val homeColor: Int, val awayColor: Int)

/** Corta e converte um pedaço de gravação para MP4, com o próprio mpv. */
internal object Cutter {
    /** Só troca a embalagem, de .ts para MP4: rápido e com a mesma qualidade. Falso quando este vídeo não cabe num MP4 comum e precisa ser convertido. */
    suspend fun pack(from: File, to: File, progress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        if (!from.name.endsWith(".ts") || Relogio.fix(from) { !isActive } < 0) return@withContext false
        val m = tv.sintonia.janela.LibMpv.lib; val h = m.mpv_create() ?: return@withContext false; var ok = false; var bad = false
        fun text(k: String) = m.mpv_get_property_string(h, k)?.let { p -> p.getString(0, "UTF-8").also { m.mpv_free(p) } }
        try { for ((k, v) in listOf("config" to "no", "terminal" to "no", "ytdl" to "no", "load-scripts" to "no", "vo" to "null", "ao" to "null", "ao-null-untimed" to "yes", "untimed" to "yes", "speed" to "100", "video-sync" to "desync", "framedrop" to "no", "hwdec" to "no", "sub" to "no", "vd-lavc-skipframe" to "nonkey", "demuxer-readahead-secs" to "30", "stream-record" to to.path)) if (m.mpv_set_option_string(h, k, v) < 0) { Log.w("Guardar", "opção recusada: $k"); return@withContext false }
            m.mpv_request_log_messages(h, "error"); if (m.mpv_initialize(h) < 0) return@withContext false; m.mpv_command(h, arrayOf("loadfile", from.path, null)); var said = -1
            while (!bad) { ensureActive(); val e = m.mpv_wait_event(h, .3); val id = e?.getInt(0) ?: 0
                if (id == 2) { val t = e!!.getPointer(16).getPointer(16).getString(0, "UTF-8"); if ("writing packet" in t || "Output" in t || "monotonic" in t) { Log.w("Guardar", t.trim()); bad = true } }
                if (id == 8) { val n = text("track-list/count")?.toIntOrNull() ?: 0; val kinds = (0 until n).filter { text("track-list/$it/selected") == "yes" }.map { text("track-list/$it/type") to text("track-list/$it/codec") }
                    if (kinds.none { it.first == "video" } || kinds.any { (t, c) -> if (t == "video") c !in setOf("h264", "hevc") else c !in setOf("aac", "mp3", "ac3", "eac3") }) { Log.w("Guardar", "precisa converter: $kinds"); bad = true } }
                if (id == 7) { ok = e!!.getPointer(16).getInt(0) == 0; break }; if (id == 1) break
                val p = (text("percent-pos")?.toDoubleOrNull() ?: 0.0).toInt().coerceIn(0, 99); if (p > said) { said = p; withContext(Dispatchers.Main) { progress(p) } } }
        } finally { m.mpv_terminate_destroy(h) }
        (ok && !bad && to.length() > from.length() / 3).also { if (!it) to.delete() }
    }
    suspend fun cut(from: File, to: File, start: Long, length: Long?, threads: Int = 0, progress: (Int) -> Unit): Unit = withContext(Dispatchers.IO) {
        val m = tv.sintonia.janela.LibMpv.lib; val h = m.mpv_create() ?: throw java.io.IOException("O vídeo não pôde ser preparado")
        try { fun o(k: String, v: String) { if (m.mpv_set_option_string(h, k, v) < 0) Log.w("Envio", "opção recusada: $k") }
            o("config", "no"); o("terminal", "no"); o("ytdl", "no"); o("load-scripts", "no"); o("o", to.path); o("of", "mp4"); o("ofopts", "movflags=+faststart"); o("ovc", "libx264"); o("ovcopts", "preset=veryfast,crf=21,pix_fmt=yuv420p" + if (threads > 0) ",threads=$threads" else ""); o("oac", "aac"); o("oacopts", "b=160k"); o("audio-channels", "stereo"); o("sub", "no"); o("idle", "yes"); o("vf", "lavfi=[bwdif=deint=interlaced]")
            if (start > 0) o("start", "${start / 1000.0}"); if (length != null) o("length", "${length / 1000.0}")
            if (m.mpv_initialize(h) < 0) throw java.io.IOException("O conversor não abriu"); m.mpv_command(h, arrayOf("loadfile", from.path, null)); var said = -1
            while (true) { ensureActive(); val e = m.mpv_wait_event(h, .3); val id = e?.getInt(0) ?: 0
                if (id == 7) { val d = e!!.getPointer(16); if (d.getInt(0) == 4) throw java.io.IOException(m.mpv_error_string(d.getInt(4))); break }; if (id == 1) break
                fun num(k: String) = m.mpv_get_property_string(h, k)?.let { p -> p.getString(0).also { m.mpv_free(p) }.toDoubleOrNull() }
                val all = (length ?: ((num("duration") ?: 0.0) * 1000 - start).toLong()).coerceAtLeast(1); val p = (((num("time-pos") ?: 0.0) * 1000 - start) * 100 / all).toInt().coerceIn(0, 99); if (p > said) { said = p; withContext(Dispatchers.Main) { progress(p) } } }
        } finally { m.mpv_terminate_destroy(h) }
        if (to.length() < 1000) throw java.io.IOException("O vídeo saiu vazio")
    }
}
