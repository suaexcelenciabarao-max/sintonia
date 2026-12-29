package tv.sintonia.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import tv.sintonia.app.ui.Root

class MainActivity : ComponentActivity() {
    private val vm: AppVm by viewModels { viewModelFactory { initializer { AppVm(application) } } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            // Dormindo, a TV pode apagar sozinha.
            androidx.compose.runtime.LaunchedEffect(vm.asleep) { if (vm.asleep) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            Root(vm) { finish() }
        }
        // Tempo de cada quadro desenhado de verdade: com a tela parada, não chega nenhum.
        if (android.os.Build.VERSION.SDK_INT >= 24) window.addOnFrameMetricsAvailableListener({ _, m, _ -> if (m.getMetric(android.view.FrameMetrics.FIRST_DRAW_FRAME) == 0L) vm.frame(m.getMetric(android.view.FrameMetrics.TOTAL_DURATION) / 1_000_000) }, android.os.Handler(mainLooper))
        if (savedInstanceState == null) reminder(intent)
    }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); setIntent(intent); reminder(intent) }
    private fun reminder(i: android.content.Intent?) { i?.getStringExtra(HomeRows.OPEN)?.let { paused = null; vm.openLink(it) }; i?.getStringExtra(Reminders.KEY)?.let { paused = null; vm.openReminder(it) } }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); vm.leaving() }
    // Ao sair do app, libera a conexão com o provedor; ao voltar, retoma o canal.
    private var paused: tv.sintonia.app.data.Item? = null
    override fun onStop() { super.onStop(); Reminders.front = false; if (isChangingConfigurations) return
        vm.away = true; vm.parents.lock(); GoalWatch.schedule(this, vm.goalGames(), vm.beatsAhead()); vm.saveHome(); vm.swap()
        // Com a janelinha aberta, o vídeo sai junto e fica por cima dos outros aplicativos.
        val p = if (!vm.mini || isFinishing || !getSystemService(android.os.PowerManager::class.java).isInteractive) null else vm.film?.player ?: vm.live.player
        if (p != null && Floating.show(this, p, vm.film?.title ?: vm.live.channel?.name.orEmpty(), vm::closeMini)) return
        vm.film?.player?.pause(); paused = vm.live.channel; vm.live.stop() }
    override fun onStart() { super.onStart(); Reminders.front = true; Cover.hide(this); vm.away = false; vm.wake(); GoalWatch.stop(this); Floating.hide(this); vm.returned(); if (vm.mini) vm.film?.player?.play(); vm.check(); if (vm.stack.last() == Screen.Live || vm.stack.last() is Screen.Panel || vm.mini && vm.film == null) paused?.let { vm.live.play(it) }; paused = null }
}
