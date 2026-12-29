package tv.sintonia.app

import android.app.*
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.*
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.*
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import tv.sintonia.app.data.*
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Um filme ou episódio guardado no celular. O endereço nunca fica aqui, porque leva a senha: só o que é preciso para montá-lo de novo. */
data class Saved(val sourceId: Long, val kind: Int, val rid: String, val season: Int = 0, val number: Int = 0, val title: String, val name: String = "", val category: String = "", val art: String = "", val plot: String = "",
    /** nas listas com usuário e senha, o número e o tipo do arquivo; nas outras, o endereço que já está na lista */ val ref: String = "", val ext: String = "",
    val state: Int = WAIT, val bytes: Long = 0, val total: Long = 0, val note: String = "", val at: Long = 0, val file: String = "") {
    val key get() = "$sourceId/$kind/$rid/$season/$number"
    val code get() = if (kind == Kind.SERIES) "T$season E$number" else ""
    val label get() = if (code.isEmpty()) title else "$title $code"
    val part: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    val pending get() = state == WAIT || state == ON
    companion object { const val WAIT = 0; const val ON = 1; const val PAUSED = 2; const val DONE = 3; const val FAILED = 4 }
}

/** Filmes e episódios baixados para assistir sem internet. Baixa um de cada vez, e cede a vez quando a lista só aceita uma conexão e a pessoa quer assistir. */
object Downloads {
    const val LINK = "baixados"
    /** sempre sobra isto livre no celular */
    const val SPARE = 300_000_000L
    var list by mutableStateOf<List<Saved>>(emptyList()); private set
    /** quantos bytes por segundo estão chegando, sem solavancos; 0 = nada vindo */
    var speed by mutableLongStateOf(0L); private set
    private var root = ""; private lateinit var book: File; private lateinit var prefs: SharedPreferences

    // ---------- a lista ----------
    @Synchronized fun load(c: Context) { val f = File(c.filesDir, "baixados.json"); if (root == f.path) return; root = f.path; book = f; prefs = (c.applicationContext as App).prefs; wifiSaved = prefs.getBoolean("baixar_wifi", true)
        list = try { val a = JSONArray(f.readText()); (0 until a.length()).map { read(a.getJSONObject(it)) } } catch (e: IOException) { emptyList() } catch (e: org.json.JSONException) { Log.w("Baixados", "lista ilegível", e); emptyList() } }
    private fun read(o: JSONObject): Saved { val s = Saved(o.getLong("s"), o.getInt("k"), o.getString("r"), o.optInt("t"), o.optInt("n"), o.optString("title"), o.optString("name"), o.optString("cat"), o.optString("art"), o.optString("plot"), o.optString("ref"), o.optString("ext"), o.optInt("state"), 0, o.optLong("total"), o.optString("note"), o.optLong("at"), o.optString("file"))
        val f = File(s.file); if (s.state == Saved.DONE) return if (f.exists()) s.copy(bytes = f.length()) else s.copy(state = Saved.FAILED, note = GONE)
        return s.copy(state = if (s.state == Saved.ON) Saved.WAIT else s.state, bytes = half(s).length()) }
    private fun write() { val a = JSONArray(); list.forEach { s -> a.put(JSONObject().put("s", s.sourceId).put("k", s.kind).put("r", s.rid).put("t", s.season).put("n", s.number).put("title", s.title).put("name", s.name).put("cat", s.category).put("art", s.art).put("plot", s.plot).put("ref", s.ref).put("ext", s.ext).put("state", s.state).put("total", s.total).put("note", s.note).put("at", s.at).put("file", s.file)) }
        // Escreve ao lado e troca: desligar no meio não estraga a lista.
        try { val t = File(book.path + ".novo"); t.writeText(a.toString()); if (!t.renameTo(book)) { book.writeText(a.toString()); t.delete() } } catch (e: IOException) { Log.w("Baixados", "não guardou a lista", e) } }
    @Synchronized private fun edit(key: String, keep: Boolean = true, f: (Saved) -> Saved): Saved? { val n = list.indexOfFirst { it.key == key }; if (n < 0) return null; val x = f(list[n]); if (x != list[n]) { list = list.toMutableList().also { it[n] = x }; if (keep) write() }; return x }
    fun find(sourceId: Long, kind: Int, rid: String, season: Int = 0, number: Int = 0): Saved? = list.firstOrNull { it.sourceId == sourceId && it.kind == kind && it.rid == rid && it.season == season && it.number == number }
    private fun half(s: Saved) = File(s.file + ".baixando")
    fun poster(s: Saved) = File(s.file + ".jpg")
    /** endereço do arquivo, se já dá para assistir */
    fun ready(s: Saved?): String? = s?.takeIf { it.state == Saved.DONE }?.let { File(it.file) }?.takeIf { it.exists() }?.let { android.net.Uri.fromFile(it).toString() }
    fun local(url: String) = url.startsWith("file:")

    private fun dir(c: Context): File? = (c.getExternalFilesDir("baixados") ?: File(c.filesDir, "baixados")).takeIf { it.isDirectory || it.mkdirs() }
    fun free(c: Context) = dir(c)?.usableSpace ?: 0L
    /** Põe na fila o que ainda não está nela. Devolve quantos entraram. */
    fun add(c: Context, l: List<Saved>): Int { load(c); val d = dir(c) ?: return 0; val t = System.currentTimeMillis()
        val new = synchronized(this) { val new = l.filter { x -> list.none { it.key == x.key } }.mapIndexed { n, x -> x.copy(state = Saved.WAIT, at = t + n, file = File(d, "${x.sourceId}-${x.kind}-${x.rid.hashCode().toUInt()}-${x.season}-${x.number}.${x.ext.ifEmpty { "mp4" }}").path) }; if (new.isNotEmpty()) { list = list + new; write() }; new }
        if (new.isNotEmpty()) start(c); return new.size }
    fun pause(key: String) { edit(key) { if (it.pending) it.copy(state = Saved.PAUSED, note = "") else it }; drop(key) }
    fun pauseAll() { list.filter { it.pending }.forEach { pause(it.key) } }
    fun resume(c: Context, key: String) { edit(key) { if (it.state == Saved.PAUSED || it.state == Saved.FAILED) it.copy(state = Saved.WAIT, note = "", at = System.currentTimeMillis()) else it }; start(c) }
    fun remove(key: String) { val s = synchronized(this) { val s = list.firstOrNull { it.key == key } ?: return; list = list - s; write(); s }; drop(key); listOf(File(s.file), half(s), poster(s)).forEach { it.delete() } }

    // ---------- quando pode ----------
    private var wifiSaved by mutableStateOf(true)
    val wifiOnly get() = wifiSaved
    fun onlyWifi(c: Context, on: Boolean) { wifiSaved = on; prefs.edit().putBoolean("baixar_wifi", on).apply(); start(c, true) }
    private fun net(c: Context): NetworkCapabilities? { val m = c.getSystemService(ConnectivityManager::class.java); return m.getNetworkCapabilities(m.activeNetwork ?: return null) }
    fun offline(c: Context) = c.getSystemService(ConnectivityManager::class.java).activeNetwork == null
    /** Por que não dá para baixar agora, pela internet do celular; vazio = dá. */
    fun hurdle(c: Context): String { val n = net(c) ?: return "Esperando a internet voltar"; return if (wifiSaved && !n.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) "Esperando o Wi-Fi" else "" }
    @Volatile private var heldUntil = 0L
    /** Vai abrir um vídeo da lista [sourceId], que só aceita uma conexão: solta a do download. Verdadeiro se havia uma. */
    fun hold(sourceId: Long): Boolean { heldUntil = SystemClock.elapsedRealtime() + 8_000; val now = line ?: return false; if (now.first.sourceId != sourceId) return false; line = null; now.second.cancel(); return true }
    /** Está assistindo ou gravando pela internet, da mesma lista. O player só pode ser lido na linha principal. */
    private suspend fun watching(sourceId: Long): Boolean = withContext(Dispatchers.Main) { if (Recorder.active.values.any { it.rec.sourceId == sourceId }) return@withContext true
        if (Stage.vm?.stack?.lastOrNull() == Screen.Multi) return@withContext true
        val n = Stage.now() ?: return@withContext false; val play = Stage.vod?.play ?: Stage.vm?.film?.play
        if (n.live != null) n.live.sourceId == sourceId else play != null && play.item.sourceId == sourceId && !local(play.items[n.player.currentMediaItemIndex.coerceIn(play.items.indices)].url) }

    // ---------- baixar ----------
    /** o que está vindo agora e a conexão dele */
    @Volatile private var line: Pair<Saved, Call>? = null
    private fun drop(key: String) { line?.takeIf { it.first.key == key }?.let { line = null; it.second.cancel() } }
    /** quem baixava foi encerrado: a conexão não pode ficar aberta sozinha */
    internal fun release() { line?.let { line = null; it.second.cancel() } }
    private val turn = kotlinx.coroutines.sync.Mutex()
    /** pausas entre as tentativas; os testes encurtam */
    internal var beat = 1_000L
    private class Refused(m: String) : IOException(m)

    /** Baixa tudo o que está na fila, um por vez. [tell] conta o andamento. */
    suspend fun work(c: Context, tell: (Saved) -> Unit, done: (Saved) -> Unit = {}) { turn.lock()
        try { load(c); while (true) { val s = list.filter { it.pending }.minByOrNull { it.at } ?: break; one(c, s.key, tell)?.let(done) } }
        finally { list.forEach { x -> if (x.state == Saved.ON) edit(x.key) { it.copy(state = Saved.WAIT) } }; turn.unlock() } }

    private suspend fun one(c: Context, key: String, tell: (Saved) -> Unit, repo: Repo = (c.applicationContext as App).repo): Saved? { var falls = 0
        while (true) {
            val s = list.firstOrNull { it.key == key }?.takeIf { it.pending } ?: return null
            val single = repo.dao.source(s.sourceId)?.connections == 1
            val why = hurdle(c).ifEmpty { if (single && (SystemClock.elapsedRealtime() < heldUntil || watching(s.sourceId))) "Continua quando você parar de assistir" else "" }
            if (why.isNotEmpty()) { edit(key) { if (it.pending) it.copy(state = Saved.WAIT, note = why) else it }?.let(tell); delay(beat * 2); continue }
            val had = half(s).length(); edit(key) { if (it.pending) it.copy(state = Saved.ON, note = "", bytes = had) else it }?.let(tell)
            try { val whole = coroutineScope {
                    // Alguém começou a assistir, ou o Wi-Fi caiu para os dados móveis: solta a conexão.
                    val eye = launch { while (true) { delay(beat); list.firstOrNull { it.key == key }?.let(tell); if (hurdle(c).isNotEmpty() || single && watching(s.sourceId)) drop(key) } }
                    try { withContext(Dispatchers.IO) { pull(repo, s) } } finally { eye.cancel() } }
                if (whole) { withContext(Dispatchers.IO) { val f = File(s.file); f.delete(); if (!half(s).renameTo(f)) throw Refused("Não consegui guardar o arquivo") }
                    return edit(key) { it.copy(state = Saved.DONE, note = "", bytes = File(s.file).length(), total = File(s.file).length()) }.also { if (it == null) { File(s.file).delete(); poster(s).delete() } } }
            } catch (e: Refused) { edit(key) { it.copy(state = Saved.FAILED, note = e.message.orEmpty()) }?.let(tell); return null
            } catch (e: UserError) { edit(key) { it.copy(state = Saved.FAILED, note = e.message.orEmpty()) }?.let(tell); return null
            } catch (e: IOException) { val now = half(s).length(); if (now > had) falls = 0; Log.w("Baixados", "caiu em $now: ${e.javaClass.simpleName}")
                if (hurdle(c).isEmpty() && ++falls >= 6) { edit(key) { it.copy(state = Saved.FAILED, note = if (e is Busy) "O provedor recusou agora (${e.code}). Tente mais tarde" else "A conexão com o provedor caiu várias vezes. Toque para continuar") }?.let(tell); return null }
                delay(beat * 2 * (1 shl falls.coerceAtMost(4))) }
            if (list.none { it.key == key }) { half(s).delete(); poster(s).delete(); return null }
        } }
    private class Busy(val code: Int) : IOException("$code")

    /** Traz o que falta do arquivo. Falso = a conexão foi solta de propósito; exceção = caiu. */
    private suspend fun pull(repo: Repo, s: Saved): Boolean {
        val url = repo.fileUrl(s) ?: throw Refused("A lista deste título não está mais no Sintonia"); if (".m3u8" in url) throw Refused(NEVER)
        val http = repo.http.newBuilder().cache(null).readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build(); val f = half(s); var have = f.length()
        if (s.art.startsWith("http") && !poster(s).exists()) try { http.newCall(Request.Builder().url(s.art).build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes()?.takeIf { it.size < 3_000_000 }?.let { poster(s).writeBytes(it) } } } catch (_: IOException) { } catch (_: IllegalArgumentException) { }
        val ask = try { Request.Builder().url(url) } catch (e: IllegalArgumentException) { throw Refused("O endereço deste título não é válido") }
        val call = http.newCall(ask.header("User-Agent", repo.userAgent(s.sourceId)).header("Accept-Encoding", "identity").apply { if (have > 0) header("Range", "bytes=$have-") }.build())
        line = s to call; if (list.firstOrNull { it.key == s.key }?.pending != true) { line = null; return false }
        try { call.execute().use { r ->
            if (r.code == 416 && s.total > 0 && have == s.total) return true
            // O arquivo do servidor mudou de tamanho: o pedaço guardado não serve mais.
            if (r.code == 416) { f.delete(); throw IOException("recomeçar") }
            if (r.code in listOf(404, 410)) throw Refused("O provedor não tem mais este arquivo")
            if (!r.isSuccessful) throw Busy(r.code)
            val b = r.body ?: throw IOException("vazio"); val type = b.contentType()?.toString().orEmpty().lowercase()
            if (type.startsWith("text/") || "mpegurl" in type || "json" in type) throw Refused(NEVER)
            val range = r.header("Content-Range")?.let { Regex("bytes (\\d+)-\\d+/(\\d+)").find(it) }; val total: Long
            if (r.code == 206 && range != null && range.groupValues[1].toLong() == have && (s.total == 0L || have == 0L || range.groupValues[2].toLong() == s.total)) total = range.groupValues[2].toLong()
            else if (r.code == 206 && have > 0) { f.delete(); throw IOException("recomeçar") } else { have = 0; total = b.contentLength().coerceAtLeast(0) }
            edit(s.key) { it.copy(total = total, bytes = have) }
            val room = (f.parentFile ?: f).usableSpace - SPARE; if (total - have > room) throw Refused("Falta espaço: precisa de ${Recorder.size(total - have)} e o celular tem ${Recorder.size((room + SPARE).coerceAtLeast(0))} livres")
            RandomAccessFile(f, "rw").use { o -> o.setLength(have); o.seek(have); val buf = ByteArray(128 * 1024); val i = b.byteStream(); var at = have; var said = 0L; var then = SystemClock.elapsedRealtime(); var had = have; speed = 0
                while (true) { val n = i.read(buf); if (n < 0) break
                    try { o.write(buf, 0, n) } catch (e: IOException) { throw Refused("O celular ficou sem espaço") }
                    at += n; val t = SystemClock.elapsedRealtime(); if (t - said > 700) { said = t; edit(s.key, false) { it.copy(bytes = at) } }
                    if (t - then > 1_000) { val now = (at - had) * 1000 / (t - then); speed = if (speed == 0L) now else (speed * 7 + now * 3) / 10; then = t; had = at } }
                if (at == 0L || total > 0 && at < total) throw IOException("veio pela metade"); return true }
        } } catch (e: IOException) { if (e !is Refused && line?.second !== call) return false; throw e } finally { speed = 0; if (line?.second === call) line = null }
    }

    // ---------- quem mantém vivo ----------
    /** Começa, ou continua, com o app na tela. No Android 14 em diante é uma tarefa pedida pela pessoa: o próprio Android espera o Wi-Fi e retoma. */
    fun start(c: Context, again: Boolean = false) { load(c); val wait = list.filter { it.pending }; if (wait.isEmpty()) return
        try { if (Build.VERSION.SDK_INT >= 34) { val m = c.getSystemService(JobScheduler::class.java); if (!again && turn.isLocked && m.getPendingJob(JOB) != null) return
                m.schedule(JobInfo.Builder(JOB, ComponentName(c, DownloadJob::class.java)).setUserInitiated(true).setRequiredNetworkType(if (wifiSaved) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY).setEstimatedNetworkBytes(wait.sumOf { (it.total - it.bytes).coerceAtLeast(500_000_000) }, 0).build()) }
            else { val i = Intent(c, DownloadService::class.java); if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
        } catch (e: RuntimeException) { Log.w("Baixados", "o Android não deixou começar agora", e) } }
    private fun builder(c: Context, ch: String, name: String, level: Int) = if (Build.VERSION.SDK_INT >= 26) { c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(ch, name, level)); Notification.Builder(c, if (level < NotificationManager.IMPORTANCE_DEFAULT) ch else Reminders.channel(c, ch, name, level) ?: ch) } else @Suppress("DEPRECATION") Notification.Builder(c)
    private fun page(c: Context) = PendingIntent.getActivity(c, 21, Intent(c, MainActivity::class.java).setData(android.net.Uri.fromParts("aviso", LINK, null)).putExtra("widget", LINK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    /** Conteúdo adulto nunca aparece pelo nome fora do app. */
    private fun shown(s: Saved) = if (Highlights.isAdult(s.category)) "Um vídeo" else s.label
    internal fun note(c: Context, s: Saved?): Notification { val b = builder(c, "baixando", "Baixando", NotificationManager.IMPORTANCE_LOW).setSmallIcon(ICON).setContentTitle(if (s == null) "Preparando o download" else shown(s)).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(page(c))
        if (s != null) { val left = list.count { it.pending } - 1; b.setContentText(listOf(if (s.state == Saved.ON) (if (s.total > 0) "${(s.part * 100).toInt()}% de ${Recorder.size(s.total)}" else "Baixando") else s.note.ifEmpty { "Na fila" }, if (left > 0) "mais $left na fila" else "").filter { it.isNotEmpty() }.joinToString(", ")); if (s.state == Saved.ON) b.setProgress(100, (s.part * 100).toInt(), s.total == 0L) }
        return b.addAction(Notification.Action.Builder(null, "Pausar", PendingIntent.getBroadcast(c, 22, Intent(c, DownloadReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)).build()).build() }
    internal fun ended(c: Context, s: Saved) { try { c.getSystemService(NotificationManager::class.java).notify(12, builder(c, "baixados", "Downloads prontos", NotificationManager.IMPORTANCE_DEFAULT).setSmallIcon(ICON).setContentTitle("Pronto: ${shown(s)}").setContentText("Já dá para assistir sem internet").setAutoCancel(true).setOnlyAlertOnce(true).setContentIntent(page(c)).build()) } catch (e: RuntimeException) { Log.w("Baixados", "sem aviso", e) } }
    const val NOTE = 11; private const val JOB = 77
    const val GONE = "O arquivo não está mais no celular. Toque para baixar de novo"; const val NEVER = "O provedor não deixa baixar este título, só assistir pela internet"
}

@RequiresApi(34) class DownloadJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onStartJob(p: JobParameters): Boolean { Downloads.load(this); fun tell(s: Saved?) = try { setNotification(p, Downloads.NOTE, Downloads.note(this, s), JOB_END_NOTIFICATION_POLICY_REMOVE) } catch (e: RuntimeException) { Log.w("Baixados", "tarefa já encerrada", e); Unit }
        tell(null); scope.launch { do Downloads.work(this@DownloadJob, ::tell) { Downloads.ended(this@DownloadJob, it) } while (Downloads.list.any { it.pending }); jobFinished(p, false) }; return true }
    /** Sem Wi-Fi, o Android para e chama de novo sozinho. Se quem parou foi a pessoa, fica pausado. */
    override fun onStopJob(p: JobParameters): Boolean { scope.coroutineContext.cancelChildren(); if (p.stopReason == JobParameters.STOP_REASON_USER) { Downloads.pauseAll(); return false }; Downloads.release(); return true }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

/** O mesmo trabalho nos celulares com Android 13 ou mais antigo. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate); private var on = false
    private val lock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sintonia:baixar").apply { setReferenceCounted(false) } }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, start: Int): Int { Downloads.load(this)
        try { val n = Downloads.note(this, Downloads.list.firstOrNull { it.state == Saved.ON }); if (Build.VERSION.SDK_INT >= 29) startForeground(Downloads.NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(Downloads.NOTE, n) } catch (e: IllegalStateException) { Log.w("Baixados", "sem primeiro plano", e) }
        if (on) return START_NOT_STICKY; on = true
        scope.launch { try { do Downloads.work(this@DownloadService, { s -> if (s.state == Saved.ON) lock.acquire(60_000) else if (lock.isHeld) lock.release(); getSystemService(NotificationManager::class.java).notify(Downloads.NOTE, Downloads.note(this@DownloadService, s)) }) { Downloads.ended(this@DownloadService, it) } while (Downloads.list.any { it.pending }) } finally { on = false; if (lock.isHeld) lock.release(); stopSelf() } }
        return START_NOT_STICKY }
    override fun onDestroy() { scope.cancel(); Downloads.release(); super.onDestroy() }
}
class DownloadReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Downloads.load(c); Downloads.pauseAll() } }
