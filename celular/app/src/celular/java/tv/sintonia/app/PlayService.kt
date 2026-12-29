package tv.sintonia.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.Player
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

/** Mantém o som com o app fora da tela e põe os controles na notificação, na tela de bloqueio, no fone e no carro. */
class PlayService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private lateinit var session: MediaSession
    private var heard: Player? = null; private var art: Bitmap? = null; private var artOf = ""; private var show = ""
    private var idle: Job? = null
    private val ear = object : Player.Listener { override fun onEvents(p: Player, e: Player.Events) = push() }
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate()
        session = MediaSession(this, "Sintonia").apply { setCallback(object : MediaSession.Callback() {
            override fun onPlay() = Stage.play(); override fun onPause() = Stage.pause(); override fun onStop() = Stage.stop()
            override fun onSkipToNext() = Stage.step(1); override fun onSkipToPrevious() = Stage.step(-1)
            override fun onRewind() = Stage.jump(-10_000); override fun onFastForward() = Stage.jump(10_000)
            override fun onSeekTo(pos: Long) { Stage.now()?.takeIf { it.live == null }?.player?.seekTo(pos) }
            override fun onCustomAction(a: String, x: Bundle?) = obey(a)
        }); isActive = true }
        front()
        scope.launch { snapshotFlow { Stage.now() }.collectLatest { n ->
            if (heard !== n?.player) { heard?.removeListener(ear); heard = n?.player; heard?.addListener(ear) }
            // Entre um canal e outro fica um instante sem nada: só fecha se continuar assim.
            if (n == null) { delay(2_500); stopSelf(); return@collectLatest }
            show = ""; push()
            if (artOf != n.art) { artOf = n.art; art = null; if (n.art.isNotEmpty()) { art = picture(n.art); push() } }
            if (n.live != null) while (true) { val v = Stage.vm ?: break; val t = System.currentTimeMillis(); show = v.guide(n.live).firstOrNull { it.start <= t && it.stop > t }?.title.orEmpty(); push(); delay(60_000) }
        } }
        // O timer de dormir vale mesmo com a tela do filme parada.
        scope.launch { snapshotFlow { Stage.vm?.asleep == true }.collectLatest { if (it) Stage.stop() } }
    }
    private suspend fun picture(u: String): Bitmap? = (SingletonImageLoader.get(this).execute(ImageRequest.Builder(this).data(u).size(512).allowHardware(false).build()) as? SuccessResult)?.image?.toBitmap()

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int { front(); i?.action?.let(::obey); if (Stage.now() == null) stopSelf() else push(); return START_NOT_STICKY }
    private fun obey(a: String) { when (a) { TOGGLE -> Stage.toggle(); NEXT -> Stage.step(1); PREV -> Stage.step(-1); BACK -> Stage.jump(-10_000); AHEAD -> Stage.jump(10_000); CLOSE -> Stage.stop() } }
    private fun front() { try { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, note()) } catch (e: IllegalStateException) { Log.w("Celular", "sem primeiro plano", e) } }

    /** Leva o estado do player para a notificação e para a tela de bloqueio. */
    private fun push() { val n = Stage.now() ?: return; val on = Stage.playing; val live = n.live != null
        val length = if (live) -1L else n.player.duration.coerceAtLeast(-1L)
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, if (live && show.isNotEmpty()) show else n.title).putString(MediaMetadata.METADATA_KEY_ARTIST, if (live && show.isNotEmpty()) n.title else n.text)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, length).apply { art?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }.build())
        var can = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        can = can or if (live) PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS else PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD or if (n.player.hasNextMediaItem()) PlaybackState.ACTION_SKIP_TO_NEXT else 0L
        val b = PlaybackState.Builder().setActions(can).setState(if (!on) PlaybackState.STATE_PAUSED else if (n.player.playbackState == Player.STATE_BUFFERING) PlaybackState.STATE_BUFFERING else PlaybackState.STATE_PLAYING, if (live) PlaybackState.PLAYBACK_POSITION_UNKNOWN else n.player.currentPosition, if (on) n.player.playbackParameters.speed else 0f)
        if (!live) { b.addCustomAction(BACK, "Voltar 10 segundos", R.drawable.pl_back); b.addCustomAction(AHEAD, "Avançar 10 segundos", R.drawable.pl_ahead) }
        b.addCustomAction(CLOSE, "Fechar", R.drawable.pl_close); session.setPlaybackState(b.build())
        getSystemService(NotificationManager::class.java).notify(ID, note())
        // Pausado e esquecido: devolve a conexão ao provedor.
        if (on) { idle?.cancel(); idle = null } else if (idle?.isActive != true) idle = scope.launch { delay(REST); if (Stage.vm?.away != false && !Stage.playing) Stage.stop() } }

    private fun note(): Notification { val n = Stage.now(); val on = Stage.playing; val live = n?.live != null
        val b = if (Build.VERSION.SDK_INT >= 26) { getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("tocando", "Tocando agora", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }); Notification.Builder(this, "tocando") } else @Suppress("DEPRECATION") Notification.Builder(this)
        fun act(icon: Int, name: String, what: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), name, ask(this, what)).build()
        b.addAction(if (live) act(R.drawable.pl_prev, "Canal anterior", PREV) else act(R.drawable.pl_back, "Voltar 10 segundos", BACK))
        b.addAction(if (on) act(R.drawable.pl_pause, "Pausar", TOGGLE) else act(R.drawable.pl_play, "Continuar", TOGGLE))
        b.addAction(if (live) act(R.drawable.pl_next, "Próximo canal", NEXT) else act(R.drawable.pl_ahead, "Avançar 10 segundos", AHEAD)); b.addAction(act(R.drawable.pl_close, "Fechar", CLOSE))
        return b.setSmallIcon(R.drawable.pl_note).setContentTitle(if (live && show.isNotEmpty()) show else n?.title ?: "Sintonia").setContentText(if (live && show.isNotEmpty()) n?.title else n?.text).setLargeIcon(art)
            .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)).setDeleteIntent(ask(this, CLOSE))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT).setShowWhen(false).setOngoing(on).setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2)).build() }

    /** Tirado dos aplicativos recentes: quem fecha quer silêncio. */
    override fun onTaskRemoved(i: Intent?) { Stage.stop(); stopSelf() }
    override fun onDestroy() { scope.cancel(); heard?.removeListener(ear); session.isActive = false; session.release(); super.onDestroy() }

    companion object {
        const val TOGGLE = "tocar"; const val NEXT = "proximo"; const val PREV = "anterior"; const val BACK = "voltar"; const val AHEAD = "avancar"; const val CLOSE = "fechar"
        private const val ID = 9; private const val REST = 10 * 60_000L
        fun ask(c: Context, what: String): PendingIntent = PendingIntent.getService(c, what.hashCode(), Intent(c, PlayService::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)
    }
}
