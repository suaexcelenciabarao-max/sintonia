package tv.sintonia.app

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.*
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.*
import tv.sintonia.app.data.*
import tv.sintonia.app.player.Grabber
import tv.sintonia.app.player.Tape
import java.io.File

/** Gravações: agenda, estado e onde ficam os arquivos. Quem grava é o [RecordService]. */
object Recorder {
    const val KEY = "gravacao"
    /** começa um pouco antes: os guias costumam errar por um minuto */
    const val LEAD = 60_000L
    /** e termina um pouco depois */
    const val TAIL = 3 * 60_000L
    /** um trecho para o celular termina sozinho aqui, se ninguém terminar antes */
    const val SNIP = 10 * 60_000L
    class Live(val rec: Recording, val tape: Tape, internal val grab: Grabber, val since: Long = System.currentTimeMillis())
    /** o que está gravando agora, pelo número da gravação */
    val active = mutableStateMapOf<Long, Live>()
    fun of(c: Item?): Live? = if (c == null) null else active.values.firstOrNull { it.rec.sourceId == c.sourceId && it.rec.rid == c.rid }

    private fun alarm(c: Context, id: Long) = PendingIntent.getBroadcast(c, 0, Intent(c, RecordReceiver::class.java).setData(Uri.fromParts(KEY, "$id", null)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(c: Context, r: Recording) { val m = c.getSystemService(AlarmManager::class.java); val t = (r.start - LEAD).coerceAtLeast(System.currentTimeMillis() + 1_000)
        if (Build.VERSION.SDK_INT >= 31 && !m.canScheduleExactAlarms()) m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, alarm(c, r.id)) else m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, alarm(c, r.id)) }
    fun cancel(c: Context, id: Long) = c.getSystemService(AlarmManager::class.java).cancel(alarm(c, id))
    fun begin(c: Context, id: Long): Boolean = try { val i = Intent(c, RecordService::class.java).putExtra(KEY, id); if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i); true } catch (e: IllegalStateException) { Log.w("Gravação", "o Android não deixou começar", e); false }
    fun stop(id: Long) { active[id]?.grab?.stop() }

    // ---------- onde guardar ----------
    data class Place(val dir: File, val name: String, val free: Long, val out: Boolean)
    /** Memória da TV e, se houver, pen drive ou cartão. */
    fun places(c: Context): List<Place> = c.getExternalFilesDirs("gravacoes").filterNotNull().filter { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }.mapIndexed { n, d -> Place(d, if (n == 0) word("Memória da TV", "Memória do celular") else if (n == 1) word("Pen drive ou cartão", "Cartão de memória") else "Pen drive ou cartão $n", d.usableSpace, n > 0) }
    fun place(c: Context): Place? { val l = places(c); val want = (c.applicationContext as App).prefs.getString("rec_dir", ""); return l.firstOrNull { it.dir.path == want } ?: l.firstOrNull() }
    fun size(b: Long) = if (b >= 1_000_000_000) "%.1f GB".format(java.util.Locale("pt", "BR"), b / 1e9) else "${b / 1_000_000} MB"

    /** Depois de desligar, atualizar ou fechar: retoma o que ainda está no horário e fecha o que passou. */
    suspend fun tidy(c: Context) { val dao = (c.applicationContext as App).repo.dao; val now = System.currentTimeMillis()
        for (r in dao.recordings()) if (r.id !in active) when (r.state) {
            Rec.WAIT -> if (r.stop > now + 30_000) schedule(c, r) else dao.saveRecording(r.copy(state = Rec.FAILED, note = word("A TV estava desligada na hora", "O celular estava desligado na hora")))
            Rec.ON -> if (r.stop > now + 30_000) schedule(c, r) else { val n = File(r.file).length(); dao.saveRecording(r.copy(state = if (n > 1_000_000) Rec.DONE else Rec.FAILED, bytes = n, note = word("Ficou incompleta: a TV desligou ou o app fechou", "Ficou incompleta: o celular desligou ou o app fechou"))) }
        } }
}

class RecordReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val id = i.data?.takeIf { it.scheme == Recorder.KEY }?.schemeSpecificPart?.toLongOrNull()
        if (id != null) { Recorder.begin(c, id); return }
        val done = goAsync(); CoroutineScope(Dispatchers.IO).launch { try { Recorder.tidy(c) } finally { done.finish() } } }
}

class RecordService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate); private var lock: PowerManager.WakeLock? = null
    @Suppress("DEPRECATION") private val wifi by lazy { (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager).createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sintonia:gravar") }
    private var jobs = 0
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, start: Int): Int {
        if (i?.action == STOP) { Recorder.active.keys.toList().forEach(Recorder::stop); if (jobs == 0) stopSelf(); return START_NOT_STICKY }
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(8, note("Preparando a gravação"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(8, note("Preparando a gravação")) } catch (e: IllegalStateException) { Log.w("Gravação", "sem primeiro plano", e) }
        val id = i?.getLongExtra(Recorder.KEY, 0) ?: 0; if (id == 0L || id in Recorder.active) { if (jobs == 0) stopSelf(); return START_NOT_STICKY }
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sintonia:gravar").apply { setReferenceCounted(false) }
        jobs++; scope.launch { try { tape(id) } finally { if (--jobs == 0) { try { lock?.release(); if (wifi.isHeld) wifi.release() } catch (_: RuntimeException) { }; stopSelf() } } }
        return START_NOT_STICKY
    }
    private suspend fun tape(id: Long) {
        val app = application as App; val dao = app.repo.dao; val r = dao.recording(id) ?: return; val now = System.currentTimeMillis()
        if (r.state == Rec.DONE || r.state == Rec.FAILED) return
        suspend fun fail(why: String) { dao.saveRecording(r.copy(state = Rec.FAILED, note = why)); tell("Não consegui gravar ${r.title}", why) }
        if (r.stop <= now) return fail(word("A TV estava desligada na hora", "O celular estava desligado na hora"))
        lock?.acquire(r.stop - now + 60_000); try { wifi.acquire() } catch (_: RuntimeException) { }
        val old = File(r.file).takeIf { r.file.isNotEmpty() && it.exists() }; val at = Recorder.place(this) ?: return fail("Não encontrei onde guardar")
        if (at.free < 2 * Tape.SPARE) return fail("Falta espaço: restam ${Recorder.size(at.free)}")
        val c = dao.anyItem(r.sourceId, Kind.LIVE, r.rid) ?: return fail("O canal não está mais na lista")
        val urls = try { app.repo.urls(c) } catch (e: UserError) { return fail(e.message.orEmpty()) }
        val file = old ?: File(at.dir, "${r.id}-${Titles.norm(r.title).replace(' ', '-').take(40).ifEmpty { "canal" }}.ts")
        val tape = try { Tape(file, Long.MAX_VALUE) } catch (e: java.io.IOException) { return fail("Não consegui criar o arquivo") }
        val grab = Grabber(app.repo.http, urls, app.repo.userAgent(r.sourceId), tape)
        val on = r.copy(state = Rec.ON, file = file.path); dao.saveRecording(on); Recorder.active[id] = Recorder.Live(on, tape, grab)
        getSystemService(NotificationManager::class.java).notify(8, note(r.title))
        val saver = scope.launch { while (true) { delay(15_000); dao.grow(id, tape.size) } }
        try { val t = Thread({ grab.run(r.stop) }, "gravar$id"); t.start(); withContext(NonCancellable) { while (t.isAlive) delay(500) } } finally { saver.cancel(); tape.end(); Recorder.active.remove(id) }
        // Apagada enquanto gravava: não volta para a lista.
        if (dao.recording(id) == null) { file.delete(); return }
        val n = tape.size
        if (n < 1_000_000) { file.delete(); return fail("O canal não abriu: ${grab.why.ifEmpty { "sem sinal" }}") }
        val why = if (tape.full) "Parou antes do fim por falta de espaço" else if (grab.falls > 2) "O sinal caiu ${grab.falls} vezes durante a gravação" else ""
        dao.saveRecording(on.copy(state = Rec.DONE, bytes = n, note = why, stop = minOf(r.stop, System.currentTimeMillis()))); tell("Gravação pronta: ${r.title}", why.ifEmpty { "Está em Minha lista, Gravações" })
    }
    private fun builder(ch: String, name: String, level: Int) = if (Build.VERSION.SDK_INT >= 26) { getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(ch, name, level)); Notification.Builder(this, if (level < NotificationManager.IMPORTANCE_DEFAULT) ch else Reminders.channel(this, ch, name, level) ?: ch) } else @Suppress("DEPRECATION") Notification.Builder(this)
    private fun open() = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    private fun note(t: String) = builder("gravando", "Gravando", NotificationManager.IMPORTANCE_LOW).setSmallIcon(ICON).setContentTitle(t).setContentText("O Sintonia está gravando").setOngoing(true).setContentIntent(open())
        .addAction(Notification.Action.Builder(null, "Parar", PendingIntent.getService(this, 3, Intent(this, RecordService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build()).build()
    private fun tell(t: String, text: String) = getSystemService(NotificationManager::class.java).notify(9, builder("gravacoes", "Gravações", NotificationManager.IMPORTANCE_DEFAULT).setSmallIcon(ICON).setContentTitle(t).setContentText(text).setAutoCancel(true).setContentIntent(open()).build())
    // O Android 15 dá um limite de horas por dia: fecha direito o que já foi gravado.
    override fun onTimeout(id: Int, type: Int) { Recorder.active.keys.toList().forEach(Recorder::stop) }
    override fun onDestroy() { Recorder.active.keys.toList().forEach(Recorder::stop); super.onDestroy() }
    private companion object { const val STOP = "parar" }
}
