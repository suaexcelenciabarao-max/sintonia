package tv.sintonia.app

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlinx.coroutines.*
import tv.sintonia.app.data.Reminder
import tv.sintonia.app.ui.*

/** O aviso por cima de outro aplicativo da TV. É só um desenho: não recebe o controle nem abre tela, então o que está passando não pausa. */
object Cover {
    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        val reg = LifecycleRegistry(this); private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = reg; override val savedStateRegistry get() = saved.savedStateRegistry
        fun start() { saved.performRestore(null as Bundle?); reg.currentState = Lifecycle.State.RESUMED }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var now: Pair<ComposeView, Owner>? = null; private var job: Job? = null
    @Volatile var key = ""; private set

    fun show(c: Context, r: Reminder) { val a = c.applicationContext; scope.launch { drop(a); val o = Owner(); val v = ComposeView(a)
        v.setViewTreeLifecycleOwner(o); v.setViewTreeSavedStateRegistryOwner(o); o.start()
        v.setContent { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Box(Modifier.padding(16.dp)) { Paper(r) } } }
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END }
        try { a.getSystemService(WindowManager::class.java).addView(v, lp) } catch (e: RuntimeException) { Log.w("Avisos", "a TV não deixou desenhar por cima", e); o.reg.currentState = Lifecycle.State.DESTROYED; return@launch }
        now = v to o; key = r.key; job = scope.launch { delay(if (Reminders.isGoal(r)) 12_000 else 20_000); drop(a) } } }
    /** [k] vazio tira qualquer um. */
    fun hide(c: Context, k: String = "") { val a = c.applicationContext; scope.launch { if (k.isEmpty() || k == key) { job?.cancel(); drop(a) } } }
    private fun drop(a: Context) { val (v, o) = now ?: return; now = null; key = ""; o.reg.currentState = Lifecycle.State.DESTROYED; a.getSystemService(WindowManager::class.java).removeView(v) }
}
