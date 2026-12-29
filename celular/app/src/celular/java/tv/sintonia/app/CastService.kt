package tv.sintonia.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import tv.sintonia.app.cast.Caster

/** Enquanto a TV recebe: mantém o celular entregando o vídeo com a tela apagada e põe os controles na notificação. */
class CastService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob()); private var awake: PowerManager.WakeLock? = null; private var wifi: WifiManager.WifiLock? = null
    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); front()
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sintonia:tv").apply { setReferenceCounted(false); acquire(12 * 3_600_000L) }
        @Suppress("DEPRECATION") val way = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(way, "Sintonia:tv").apply { setReferenceCounted(false); acquire() }
        scope.launch { snapshotFlow { listOf(Caster.state, Caster.title, Caster.text, Caster.tv?.name) }.collectLatest { if (!Caster.on) stopSelf() else getSystemService(NotificationManager::class.java).notify(ID, note()) } } }
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int { front(); when (i?.action) { TOGGLE -> Caster.toggle(); CLOSE -> Caster.stop(); PREV -> Caster.step(-1); NEXT -> Caster.step(1); BACK -> Caster.jump(-10_000); AHEAD -> Caster.jump(10_000) }; if (!Caster.on) stopSelf(); return START_NOT_STICKY }
    private fun front() { try { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, note()) } catch (e: IllegalStateException) { Log.w("Celular", "sem primeiro plano", e) } }
    private fun note(): Notification { val b = if (Build.VERSION.SDK_INT >= 26) { getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("tv", "Passando na TV", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }); Notification.Builder(this, "tv") } else @Suppress("DEPRECATION") Notification.Builder(this)
        fun act(icon: Int, name: String, what: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), name, ask(this, what)).build()
        val live = Caster.live != null; val on = Caster.state == Caster.State.PLAYING; val n = if (Caster.busy) 3 else 1
        if (Caster.busy) { b.addAction(if (live) act(R.drawable.pl_prev, "Canal anterior", PREV) else act(R.drawable.pl_back, "Voltar 10 segundos", BACK)); b.addAction(if (on) act(R.drawable.pl_pause, "Pausar", TOGGLE) else act(R.drawable.pl_play, "Continuar", TOGGLE))
            b.addAction(if (live) act(R.drawable.pl_next, "Próximo canal", NEXT) else act(R.drawable.pl_ahead, "Avançar 10 segundos", AHEAD)) }
        b.addAction(act(R.drawable.pl_close, "Parar na TV", CLOSE))
        return b.setSmallIcon(R.drawable.pl_note).setContentTitle(Caster.shown.ifEmpty { "Sintonia na TV" }).setContentText("Passando em ${Caster.tv?.name ?: "sua TV"}").setOngoing(true).setShowWhen(false).setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)).setStyle(Notification.MediaStyle().setShowActionsInCompactView(*(if (n == 3) intArrayOf(0, 1, 2) else intArrayOf(0)))).build() }
    /** Tirado dos aplicativos recentes: quem fecha quer que pare. */
    override fun onTaskRemoved(i: Intent?) { Caster.stop(); stopSelf() }
    override fun onDestroy() { scope.cancel(); awake?.release(); wifi?.release(); super.onDestroy() }
    companion object { private const val ID = 12; private const val TOGGLE = "tv-tocar"; private const val CLOSE = "tv-fechar"; private const val PREV = "tv-anterior"; private const val NEXT = "tv-proximo"; private const val BACK = "tv-voltar"; private const val AHEAD = "tv-avancar"
        private fun ask(c: Context, what: String): PendingIntent = PendingIntent.getService(c, what.hashCode(), Intent(c, CastService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE) }
}
