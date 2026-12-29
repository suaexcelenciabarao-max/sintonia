package tv.sintonia.janela

import android.view.KeyEvent as Tecla
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.input.key.KeyEvent
import java.awt.event.KeyEvent as K

/** Quantas vezes a tecla segurada já se repetiu: o Windows não conta, o controle da TV conta. */
object Held { private val n = HashMap<Int, Int>()
    fun see(e: K) { if (e.id == K.KEY_PRESSED) n[e.keyCode] = (n[e.keyCode] ?: -1) + 1 else if (e.id == K.KEY_RELEASED) n.remove(e.keyCode) }
    fun of(code: Int) = (n[code] ?: 0).coerceAtLeast(0); fun clear() = n.clear() }

/** A tecla do computador com o nome que ela teria no controle remoto. */
val KeyEvent.tv: Tecla get() { val e = awtEventOrNull ?: return Tecla(0, 1, 0, 0)
    val num = e.keyLocation == K.KEY_LOCATION_NUMPAD
    val c = when (e.keyCode) { K.VK_UP, K.VK_KP_UP -> Tecla.KEYCODE_DPAD_UP; K.VK_DOWN, K.VK_KP_DOWN -> Tecla.KEYCODE_DPAD_DOWN; K.VK_LEFT, K.VK_KP_LEFT -> Tecla.KEYCODE_DPAD_LEFT; K.VK_RIGHT, K.VK_KP_RIGHT -> Tecla.KEYCODE_DPAD_RIGHT
        K.VK_ENTER -> if (num) Tecla.KEYCODE_NUMPAD_ENTER else Tecla.KEYCODE_ENTER; K.VK_ESCAPE -> Tecla.KEYCODE_BACK; K.VK_SPACE -> Tecla.KEYCODE_SPACE; K.VK_BACK_SPACE -> Tecla.KEYCODE_DEL; K.VK_CONTEXT_MENU -> Tecla.KEYCODE_MENU
        K.VK_PAGE_UP -> Tecla.KEYCODE_CHANNEL_UP; K.VK_PAGE_DOWN -> Tecla.KEYCODE_CHANNEL_DOWN; in K.VK_0..K.VK_9 -> e.keyCode - K.VK_0 + 7; in K.VK_NUMPAD0..K.VK_NUMPAD9 -> e.keyCode - K.VK_NUMPAD0 + 144; else -> 0 }
    val ch = if (e.keyChar == K.CHAR_UNDEFINED || e.keyChar.code < 32 || e.keyChar.code == 127 || e.isControlDown && !e.isAltDown) 0 else e.keyChar.code
    return Tecla(c, if (e.id == K.KEY_RELEASED) 1 else 0, Held.of(e.keyCode), ch) }

/** Voltar: Esc ou o botão lateral do mouse. O último que se ofereceu atende. */
object Back { private class One(var on: Boolean, var f: () -> Unit); private val stacks = HashMap<Any, ArrayList<One>>(); const val MAIN = "principal"
    fun fire(where: Any = MAIN): Boolean { val o = stacks[where]?.lastOrNull { it.on } ?: return false; o.f(); return true }
    @Composable fun Handle(on: Boolean, f: () -> Unit) { val w = LocalWhere.current; val now by rememberUpdatedState(f); val o = remember { One(on) { now() } }; o.on = on; DisposableEffect(w) { stacks.getOrPut(w) { ArrayList() } += o; onDispose { stacks[w]?.remove(o) } } } }
/** em qual janela esta tela está */
val LocalWhere = androidx.compose.runtime.staticCompositionLocalOf<Any> { Back.MAIN }

/** Quem está no comando, o mouse ou o teclado: com o mouse, passar por cima de um item não pode rolar a tela. */
object Hand { var mouse by mutableStateOf(false); var hidden by mutableStateOf(false)
    /** arrastando uma fileira */
    var dragging by mutableStateOf(false)
    /** o mouse está num campo de texto: ali o botão direito é o de colar */
    var typing = false
    /** último giro da bolinha */
    var rolled = 0L
    private var gliding = 0
    /** Enquanto a fileira anda, o cartão que passa por baixo do mouse não pega a seleção: isso cortava o movimento no meio. */
    suspend fun glide(f: suspend () -> Unit) { gliding++; try { f() } finally { gliding-- } }
    /** o mouse andou de verdade agora, e não a tela por baixo dele */
    val points: Boolean get() { val t = System.nanoTime(); return mouse && !dragging && gliding == 0 && t - Desk.moved < 150_000_000 && t - rolled > 300_000_000 } }
val LocalContext = androidx.compose.runtime.staticCompositionLocalOf<android.content.Context> { tv.sintonia.app.App.it }

/** As setas que ninguém quis levam a seleção para o vizinho: na TV quem faz isso é o sistema. */
object Arrows { private val stacks = HashMap<Any, ArrayList<androidx.compose.ui.focus.FocusManager>>()
    /** o menu aberto por cima manda; sem menu, a tela */
    fun of(where: Any) = stacks[where]?.lastOrNull()
    private val to = mapOf(K.VK_UP to androidx.compose.ui.focus.FocusDirection.Up, K.VK_DOWN to androidx.compose.ui.focus.FocusDirection.Down, K.VK_LEFT to androidx.compose.ui.focus.FocusDirection.Left, K.VK_RIGHT to androidx.compose.ui.focus.FocusDirection.Right,
        K.VK_KP_UP to androidx.compose.ui.focus.FocusDirection.Up, K.VK_KP_DOWN to androidx.compose.ui.focus.FocusDirection.Down, K.VK_KP_LEFT to androidx.compose.ui.focus.FocusDirection.Left, K.VK_KP_RIGHT to androidx.compose.ui.focus.FocusDirection.Right)
    fun go(k: KeyEvent, fm: androidx.compose.ui.focus.FocusManager?): Boolean { val e = k.awtEventOrNull ?: return false; val d = to[e.keyCode] ?: return false; return e.id == K.KEY_PRESSED && fm?.moveFocus(d) == true }
    /** guarda quem manda na seleção desta janela */
    @Composable fun Here() { val w = LocalWhere.current; val fm = androidx.compose.ui.platform.LocalFocusManager.current; DisposableEffect(w, fm) { stacks.getOrPut(w) { ArrayList() } += fm; onDispose { stacks[w]?.remove(fm) } } } }

