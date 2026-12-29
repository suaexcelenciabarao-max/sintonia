package tv.sintonia.app


import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.Player
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.sintonia.app.ui.Root
import tv.sintonia.app.ui.isRadio

/** O Sintonia do celular: janelinha do Android, som com a tela apagada e volta para onde estava. */
class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels { viewModelFactory { initializer { AppVm(application) } } }
    /** muda a cada novidade do player, para a janelinha e a notificação acompanharem */
    private var beat by mutableIntStateOf(0)
    private var seen by mutableStateOf(false)
    private var heard: Player? = null
    private val ear = object : Player.Listener { override fun onEvents(p: Player, e: Player.Events) { beat++ } }

    private val permit = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { Alerts.refresh(this, 0) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT); enableEdgeToEdge(clear, clear)
        Stage.vm = vm; Stage.load((application as App).prefs); Stage.enter = ::shrink
        Stage.canPip = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        setContent { Root(vm) { if (tv.sintonia.app.cast.Caster.on || Stage.now() != null && Stage.leave != Stage.STOP && !vm.kids) moveTaskToBack(true) else finish() } }
        lifecycleScope.launch { snapshotFlow { Stage.now()?.player }.collectLatest { p -> heard?.removeListener(ear); heard = p; p?.addListener(ear); beat++ } }
        lifecycleScope.launch { snapshotFlow { beat; val n = Stage.now(); Triple(n?.key, Stage.playing, seen) }.collectLatest { (key, on, seen) ->
            val f = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON; if (on && seen) window.addFlags(f) else window.clearFlags(f)
            // Só dá para começar com o app na tela; depois o serviço segue sozinho.
            if (key != null && on && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) try { startForegroundService0() } catch (e: IllegalStateException) { Log.w("Celular", "o Android não deixou tocar em segundo plano", e) }
        } }
        if (Build.VERSION.SDK_INT >= 26 && Stage.canPip) lifecycleScope.launch { snapshotFlow { beat; Stage.spot; Stage.leave; vm.me; vm.live.pictured; Stage.now()?.key }.collectLatest { try { setPictureInPictureParams(shape()) } catch (e: IllegalStateException) { Log.w("Celular", "janelinha recusada", e) } } }
        lifecycleScope.launch { snapshotFlow { listOf(vm.revision, vm.watched, vm.me, vm.taste) }.collectLatest { HomeBoard.refresh(this@MainActivity) } }
        lifecycleScope.launch { snapshotFlow { tv.sintonia.app.cast.Caster.on }.collectLatest { if (it) try { val i = Intent(this@MainActivity, CastService::class.java); if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (e: IllegalStateException) { Log.w("Celular", "o Android não deixou transmitir em segundo plano", e) } } }
        GoalWatch.stop(this); Downloads.load(this)
        lifecycleScope.launch { snapshotFlow { listOf(vm.revision, vm.me, vm.taste) }.collectLatest { Alerts.refresh(this@MainActivity) } }
        // Uma vez só, depois que a lista já está na tela: antes disso a pergunta não faria sentido.
        if (Build.VERSION.SDK_INT >= 33 && !Alerts.allowed(this)) lifecycleScope.launch { val p = (application as App).prefs; if (p.getBoolean("pediu_avisos", false)) return@launch
            snapshotFlow { seen && vm.ready && !vm.kids && vm.highlightsReady }.first { it }; if (vm.sources.value?.any { it.listAt > 0 } != true) return@launch; kotlinx.coroutines.delay(1_500)
            p.edit().putBoolean("pediu_avisos", true).apply(); permit.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        if (savedInstanceState == null) follow(intent)
    }
    private fun startForegroundService0() { val i = Intent(this, PlayService::class.java); if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); follow(intent) }
    private fun follow(i: Intent?) { i?.getStringExtra(Reminders.KEY)?.let { paused = null; vm.openReminder(it) }
        val w = i?.getStringExtra(HomeBoard.LINK).orEmpty(); if (w.isEmpty()) return; paused = null; if (w == HomeBoard.SPORTS) vm.openSports() else if (w == Downloads.LINK) vm.openSaved() else vm.openLink(w) }

    // ---------- janelinha ----------
    /** Só com imagem passando; rádio continua só no som, e no perfil infantil não há janelinha. */
    private fun fits(): Boolean { val n = Stage.now() ?: return false; return Stage.canPip && Stage.playing && !vm.kids && !(n.live != null && (vm.live.status == tv.sintonia.app.player.LivePlayer.Status.FAILED || isRadio(n.live) && !vm.live.pictured)) }
    @RequiresApi(26) private fun shape(): PictureInPictureParams { val n = Stage.now(); val b = PictureInPictureParams.Builder()
        val v = n?.player?.videoSize; val r = if (v == null || v.width <= 0 || v.height <= 0) 16f / 9f else v.width * v.pixelWidthHeightRatio / v.height
        b.setAspectRatio(Rational((r.coerceIn(.42f, 2.38f) * 1000).toInt(), 1000)); Stage.spot?.let(b::setSourceRectHint)
        fun act(icon: Int, name: String, what: String) = RemoteAction(Icon.createWithResource(this, icon), name, name, PlayService.ask(this, what))
        if (n != null) { val mid = if (Stage.playing) act(R.drawable.pl_pause, "Pausar", PlayService.TOGGLE) else act(R.drawable.pl_play, "Continuar", PlayService.TOGGLE)
            b.setActions(if (n.live != null) listOf(act(R.drawable.pl_prev, "Canal anterior", PlayService.PREV), mid, act(R.drawable.pl_next, "Próximo canal", PlayService.NEXT)) else listOf(act(R.drawable.pl_back, "Voltar 10 segundos", PlayService.BACK), mid, act(R.drawable.pl_ahead, "Avançar 10 segundos", PlayService.AHEAD))) }
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(Stage.leave == Stage.WINDOW && fits()).setSeamlessResizeEnabled(true)
        return b.build() }
    private fun shrink(): Boolean = Build.VERSION.SDK_INT >= 26 && fits() && try { enterPictureInPictureMode(shape()) } catch (e: IllegalStateException) { Log.w("Celular", "janelinha recusada", e); false }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (Build.VERSION.SDK_INT in 26..30 && Stage.leave == Stage.WINDOW) shrink() }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) { super.onPictureInPictureModeChanged(on, c); Stage.pip = on; Alerts.front = !on && seen
        // Fechada no X: a tela já parou. Aberta de novo em tela cheia, ela ainda estaria viva.
        if (!on && lifecycle.currentState == Lifecycle.State.CREATED) { paused = null; Stage.stop() } }

    /** Passando na TV, os botões de volume mandam nela. */
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean { val by = when (e.keyCode) { android.view.KeyEvent.KEYCODE_VOLUME_UP -> 5; android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> -5; else -> 0 }
        if (by != 0 && tv.sintonia.app.cast.Caster.volume >= 0) { if (e.action == android.view.KeyEvent.ACTION_DOWN) tv.sintonia.app.cast.Caster.louder(by); return true }; return super.dispatchKeyEvent(e) }

    // ---------- sair e voltar ----------
    private var paused: tv.sintonia.app.data.Item? = null
    override fun onStop() { super.onStop(); seen = false; if (isChangingConfigurations) return
        vm.away = true; HomeBoard.refresh(this); vm.parents.lock(); Alerts.front = false; vm.swap()
        val lit = getSystemService(PowerManager::class.java).isInteractive
        if (!isFinishing && !vm.kids && Stage.playing && (if (lit) Stage.leave != Stage.STOP else Stage.dark)) return
        // Pausado e guardando o ao vivo: o serviço fecha sozinho depois de alguns minutos.
        if (!isFinishing && !vm.kids && vm.live.held) return
        Stage.vod?.player?.pause(); vm.film?.player?.pause(); paused = vm.live.channel; vm.live.stop() }
    override fun onStart() { super.onStart(); seen = true; vm.away = false; vm.wake(); Alerts.front = !Stage.pip; vm.check(); Downloads.start(this)
        if (vm.stack.last() == Screen.Live && vm.fullscreen || vm.mini && vm.film == null) paused?.let { vm.live.play(it) }; paused = null }
    override fun onDestroy() { heard?.removeListener(ear); if (Stage.vm === vm && !isChangingConfigurations) { Stage.vod = null; Stage.vm = null; Stage.enter = null; stopService(Intent(this, PlayService::class.java)) }; super.onDestroy() }
}
