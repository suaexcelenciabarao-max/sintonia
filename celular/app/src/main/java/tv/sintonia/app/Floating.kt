package tv.sintonia.app

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.media3.ui.PlayerView

/**
 * Janelinha por cima dos outros aplicativos. Muitas caixas com Android TV não trazem o "picture-in-picture" do sistema,
 * então o app desenha a própria janela; para isso o Android pede a permissão de sobreposição.
 */
object Floating {
    internal var player: ExoPlayer? = null; private set
    /** muda quando a janelinha de fora devolve o vídeo: a tela do app se religa ao player, senão ficava preta */
    var turn by androidx.compose.runtime.mutableIntStateOf(0); internal set
    internal var title = ""; private set
    internal var closed: () -> Unit = {}; private set

    fun allowed(c: Context) = Settings.canDrawOverlays(c)

    fun show(c: Context, p: ExoPlayer, name: String, onClose: () -> Unit): Boolean {
        if (!allowed(c)) return false
        player = p; title = name; closed = onClose
        return try { c.startService(Intent(c, FloatService::class.java)); true } catch (e: IllegalStateException) { Log.w("Janelinha", "o Android não deixou abrir", e); player = null; false }
    }
    fun hide(c: Context) { if (player == null) return; player = null; c.stopService(Intent(c, FloatService::class.java)) }
}

@androidx.annotation.OptIn(UnstableApi::class)
class FloatService : Service() {
    private var view: FrameLayout? = null; private var video: PlayerView? = null; private var held: ExoPlayer? = null
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    // Outro app com som: a imagem segue e o som daqui para.
    private val focus = AudioManager.OnAudioFocusChangeListener { held?.volume = if (it == AudioManager.AUDIOFOCUS_GAIN) 1f else if (it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) .4f else 0f }
    private val asleep = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = finish() }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); registerReceiver(asleep, IntentFilter(Intent.ACTION_SCREEN_OFF)) }
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == CLOSE) { finish(); return START_NOT_STICKY }
        val p = Floating.player ?: run { stopSelf(); return START_NOT_STICKY }
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(7, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(7, note()) } catch (e: IllegalStateException) { Log.w("Janelinha", "sem primeiro plano", e) }
        if (view == null) try { draw(p) } catch (e: RuntimeException) { Log.w("Janelinha", "a TV não deixou desenhar por cima", e); finish() }
        return START_NOT_STICKY
    }

    private fun note(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        val b = if (Build.VERSION.SDK_INT >= 26) { nm.createNotificationChannel(NotificationChannel("janelinha", "Janelinha", NotificationManager.IMPORTANCE_LOW)); Notification.Builder(this, "janelinha") } else @Suppress("DEPRECATION") Notification.Builder(this)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val close = PendingIntent.getService(this, 2, Intent(this, FloatService::class.java).setAction(CLOSE), PendingIntent.FLAG_IMMUTABLE)
        return b.setSmallIcon(R.drawable.ic_launcher).setContentTitle(Floating.title).setContentText("Na janelinha do Sintonia").setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Fechar", close).build()).build()
    }

    private fun draw(p: ExoPlayer) {
        val d = resources.displayMetrics.density; fun px(v: Int) = (v * d).toInt()
        val box = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val pv = PlayerView(this).apply { useController = false; isFocusable = false; player = p }
        val hint = TextView(this).apply { text = "${Floating.title}\nAbra o Sintonia para voltar ou fechar"; textSize = 11f; setTextColor(0xFFFFFFFF.toInt()); setBackgroundColor(0xB30B0D12.toInt()); setPadding(px(9), px(6), px(9), px(6)) }
        box.addView(pv, FrameLayout.LayoutParams(-1, -1)); box.addView(hint, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(px(304), px(171), type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.BOTTOM or Gravity.END; x = px(24); y = px(24) }
        getSystemService(WindowManager::class.java).addView(box, lp)
        view = box; video = pv; held = p; hint.postDelayed({ hint.visibility = View.GONE }, 7_000)
        p.setAudioAttributes(sound, false)
        @Suppress("DEPRECATION") audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
    }

    private fun finish() { val c = Floating.closed; Floating.hide(this); stopSelf(); c() }

    override fun onDestroy() {
        unregisterReceiver(asleep)
        @Suppress("DEPRECATION") audio.abandonAudioFocus(focus)
        video?.player = null; view?.let { getSystemService(WindowManager::class.java).removeView(it) }
        held?.takeIf { !it.isReleased }?.run { volume = 1f; setAudioAttributes(sound, true) }
        view = null; held = null; Floating.turn++; super.onDestroy()
    }
    private val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    private companion object { const val CLOSE = "fechar" }
}
