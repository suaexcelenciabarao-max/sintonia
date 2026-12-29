@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.janela

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.*
import tv.sintonia.app.ui.C
import tv.sintonia.app.ui.Root
import java.awt.AWTEvent
import java.awt.Dimension
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import java.io.RandomAccessFile

/** O espaço da janela, na medida em que as telas são desenhadas. */
val LocalRoom = compositionLocalOf { androidx.compose.ui.unit.DpSize(960.dp, 540.dp) }
/** O tamanho das letras e dos desenhos. Ctrl + e Ctrl - mudam, Ctrl 0 volta ao normal. */
object Zoom { const val NORMAL = 1.3f; var now by mutableFloatStateOf(App.it.prefs.getFloat("tamanho", NORMAL)); private set
    fun to(v: Float) { now = (Math.round(v * 10) / 10f).coerceIn(1f, 2f); App.it.prefs.edit().putFloat("tamanho", now).apply() } }
/** Na TV o desenho enche a tela, para ver de longe. No computador ele tem tamanho certo e a janela maior mostra mais coisas; só encolhe se não couber. */
@Composable fun Canvas(content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().background(C.ink)) {
    val d = LocalDensity.current; val w = with(d) { maxWidth.toPx() }; val h = with(d) { maxHeight.toPx() }; val k = minOf(d.density * Zoom.now, w / 960f, h / 540f).coerceAtLeast(.4f)
    CompositionLocalProvider(LocalDensity provides Density(k, 1f), LocalRoom provides androidx.compose.ui.unit.DpSize((w / k).dp, (h / k).dp)) { Arrows.Here(); content() } }

val blank: PointerIcon by lazy { PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB), java.awt.Point(0, 0), "nada")) }
val icon by lazy { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Thread.currentThread().contextClassLoader.getResourceAsStream(R.drawable.ic_launcher)!!.readBytes()).toComposeImageBitmap()) }

/** O que a janela principal guarda e as outras mexem. */
object Desk {
    var full by mutableStateOf(false)
    var main: java.awt.Window? = null
    /** pedido para mostrar a janela principal */
    var raise by mutableIntStateOf(0)
    /** a janela principal está minimizada ou fechada ao lado do relógio */
    var gone by mutableStateOf(false)
    /** o mouse andou: quem mostra controles escuta aqui */
    var moved by mutableLongStateOf(0L)
    val windows = java.util.WeakHashMap<java.awt.Window, Any>()
    /** tecla ou mouse em qualquer janela do programa */
    fun listen() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { e -> windows[KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow]?.let { key(e, it) } == true }
        Toolkit.getDefaultToolkit().addAWTEventListener({ e -> if (e is MouseEvent) { when (e.id) {
            MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED -> { val p = e.locationOnScreen; if (p != last) { last = p; Hand.mouse = true; Hand.hidden = false; moved = System.nanoTime() } }
            MouseEvent.MOUSE_WHEEL -> { Hand.rolled = System.nanoTime(); Hand.mouse = true; Hand.hidden = false }
            MouseEvent.MOUSE_PRESSED -> { Hand.mouse = true; Hand.hidden = false; if (e.button == 4 || e.button == 3 && !Hand.typing) (e.component as? java.awt.Window ?: javax.swing.SwingUtilities.getWindowAncestor(e.component))?.let { w -> windows[w] }?.let { javax.swing.SwingUtilities.invokeLater { Back.fire(it) } } } } } }, AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK)
    }
    /** Verdadeiro quando a tecla já foi atendida aqui. */
    fun key(e: KeyEvent, where: Any): Boolean { Held.see(e); if (e.id != KeyEvent.KEY_PRESSED) return e.keyCode == KeyEvent.VK_ESCAPE
        if (e.keyCode !in QUIET) { Hand.mouse = false; Hand.hidden = true }
        if (e.isControlDown && !e.isAltDown) when (e.keyCode) { KeyEvent.VK_ADD, KeyEvent.VK_PLUS, KeyEvent.VK_EQUALS -> { Zoom.to(Zoom.now + .1f); return true }; KeyEvent.VK_SUBTRACT, KeyEvent.VK_MINUS -> { Zoom.to(Zoom.now - .1f); return true }; KeyEvent.VK_0, KeyEvent.VK_NUMPAD0 -> { Zoom.to(Zoom.NORMAL); return true } }
        return when { e.keyCode == KeyEvent.VK_ESCAPE -> { if (Held.of(e.keyCode) == 0) Back.fire(where); true }; e.keyCode == KeyEvent.VK_F11 -> { if (Held.of(e.keyCode) == 0) Full.turn(where); true }; else -> false } }
    private var last: java.awt.Point? = null
    private val QUIET = setOf(KeyEvent.VK_ESCAPE, KeyEvent.VK_SHIFT, KeyEvent.VK_CONTROL, KeyEvent.VK_ALT, KeyEvent.VK_WINDOWS, KeyEvent.VK_ALT_GRAPH, KeyEvent.VK_CAPS_LOCK)
}
/** Tela cheia de cada janela. */
object Full { val turns = HashMap<Any, () -> Unit>(); fun turn(where: Any) { turns[where]?.invoke() } }

/** Esconde a setinha do mouse quando ela fica parada em cima de um vídeo. */
@Composable fun Modifier.quietMouse(video: Boolean): Modifier { var idle by remember { mutableStateOf(false) }; LaunchedEffect(Desk.moved, video) { idle = false; if (video) { delay(2_500); idle = true } }
    val off = idle || Hand.hidden; return pointerHoverIcon(if (off) blank else PointerIcon.Default, overrideDescendants = off) }

/** guardada aqui de propósito: solta, a limpeza de memória fechava o arquivo e a trava sumia */
private var held: java.nio.channels.FileLock? = null
private fun alone(): Boolean { // Abrir de novo só traz a janela que já existe.
    val f = File(Pasta.data, "aberto"); val r = RandomAccessFile(f, "rw"); val lock = try { r.channel.tryLock(1, 1, false) } catch (e: java.nio.channels.OverlappingFileLockException) { null }; val call = File(Pasta.data, "chamar")
    if (lock == null) { call.writeText("1"); return false }
    held = lock; call.delete(); kotlin.concurrent.thread(isDaemon = true, name = "chamado") { while (true) { Thread.sleep(700); if (call.exists()) { call.delete(); javax.swing.SwingUtilities.invokeLater { Desk.raise++ } } } }; return true }

fun main() {
    // Sem isto, em algumas placas de vídeo, entrar em tela cheia derrubava o programa. Quem desenha é o Skia; o Direct3D do Java não faz falta.
    System.setProperty("sun.java2d.d3d", "false")
    System.setProperty("skiko.vsync.enabled", "true"); System.setProperty("sun.awt.noerasebackground", "true")
    if (!alone()) return
    val app = App(); coil3.SingletonImageLoader.setSafe { app.newImageLoader(it) }
    Thread.setDefaultUncaughtExceptionHandler { t, e -> try { File(Pasta.data, "erros.txt").let { f -> if (f.length() > 300_000) f.delete(); f.appendText("${java.time.LocalDateTime.now()} [${t.name}] ${e.stackTraceToString()}\n") } } catch (_: java.io.IOException) { }; e.printStackTrace() }
    Desk.listen()
    application {
        val vm = remember { AppVm(app).also { Test.vm = it } }
        var shown by remember { mutableStateOf(true) }
        fun quit() { shown = false; Wall.close(); vm.closeMini(); Win.awake(false); Updater.closing(vm.autoUpdate); exitApplication() }
        MainWindow(vm, shown, { shown = true }, { shown = false }, ::quit)
        Others(vm)
        LaunchedEffect(Unit) { while (true) { Win.awake(Playing.any); delay(2_000) } }
    }
    // O que ainda estiver aberto (navegador do trailer, vídeos) fecha junto.
    Runtime.getRuntime().halt(0.also { Shut.run() })
}
object Shut { val todo = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>(); fun run() = todo.forEach { try { it() } catch (_: Exception) { } } }

@Composable private fun ApplicationScope.MainWindow(vm: AppVm, shown: Boolean, show: () -> Unit, hide: () -> Unit, quit: () -> Unit) {
    val p = vm.windowPrefs(); val state = rememberWindowState(if (p.getBoolean("win_max", true)) WindowPlacement.Maximized else WindowPlacement.Floating, position = p.getInt("win_x", -1).let { x -> if (x == -1) WindowPosition(androidx.compose.ui.Alignment.Center) else WindowPosition(x.dp, p.getInt("win_y", 60).dp) }, width = p.getInt("win_w", 1280).dp, height = p.getInt("win_h", 757).dp)
    var before by remember { mutableStateOf(state.placement) }
    val turning = rememberCoroutineScope(); var turn by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun full(on: Boolean) { if (on == Desk.full) return; if (on && turn?.isActive != true) before = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Maximized else state.placement; Desk.full = on; turn?.cancel()
        // Da tela cheia direto para maximizada, a janela ficava presa nas duas: primeiro ela volta ao tamanho normal.
        turn = turning.launch { if (on) { state.placement = WindowPlacement.Fullscreen; Desk.main?.let { for (n in 0..3) { delay(70); Win.bare(it) } } } else { state.placement = WindowPlacement.Floating; Desk.main?.let { delay(30); Win.framed(it) }; if (before == WindowPlacement.Maximized) { delay(120); state.placement = WindowPlacement.Maximized } } } }
    fun keep() { val e = p.edit().putBoolean("win_max", (if (Desk.full) before else state.placement) == WindowPlacement.Maximized); if (state.placement == WindowPlacement.Floating && !state.isMinimized) e.putInt("win_x", state.position.x.value.toInt()).putInt("win_y", state.position.y.value.toInt()).putInt("win_w", state.size.width.value.toInt()).putInt("win_h", state.size.height.value.toInt()); e.apply() }
    /** Gravando, com gravação marcada ou lembrete: o programa continua ao lado do relógio até terminar. */
    fun close() { keep(); if (Recorder.active.isNotEmpty() || tv.sintonia.app.Keep.busy || vm.recordings.value.any { it.state == tv.sintonia.app.data.Rec.WAIT } || vm.reminders.value.isNotEmpty()) { Desk.full.let { if (it) full(false) }; vm.closeMini(); hide(); Tray.show("O Sintonia continua aberto", "Tem gravação ou lembrete marcado. Para fechar de vez, clique com o botão direito no ícone ao lado do relógio.") } else quit() }
    val tray = rememberTrayState(); LaunchedEffect(Unit) { Tray.show = { t, x -> tray.sendNotification(Notification(t, x)) } }
    if (!shown || state.isMinimized || Recorder.active.isNotEmpty() || tv.sintonia.app.Keep.busy) Tray(icon, tray, "Sintonia", onAction = { show(); state.isMinimized = false; Desk.raise++ }, menu = { Item("Abrir o Sintonia") { show(); state.isMinimized = false; Desk.raise++ }; Item("Fechar") { quit() } })
    val gone = !shown || state.isMinimized; var life by remember { mutableStateOf(false) }
    // Minimizar é o mesmo que sair do app na TV: o vídeo vira janelinha ou para, e volta junto com a janela.
    LaunchedEffect(gone) { if (gone) { life = true; vm.leaving(); Desk.gone = true; vm.away = true; vm.parents.lock(); GoalWatch.schedule(app(), vm.goalGames(), vm.beatsAhead())
            val x = if (!vm.mini) null else vm.film?.player ?: vm.live.player
            if (x == null || !shown) { vm.film?.player?.pause(); Paused.channel = vm.live.channel; vm.live.stop() } }
        else { val first = !life; Desk.gone = false; vm.away = false; vm.wake(); if (!first) { GoalWatch.stop(app()); vm.returned(); if (vm.mini) vm.film?.player?.play() }; vm.check()
            if (vm.stack.last() == Screen.Live || vm.stack.last() is Screen.Panel || vm.mini && vm.film == null) Paused.channel?.let { vm.live.play(it) }; Paused.channel = null } }
    Window(::close, state, visible = shown, title = "Sintonia", icon = icon, onKeyEvent = { Arrows.go(it, Arrows.of(Back.MAIN)) }) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(800, 490); window.background = java.awt.Color(0x0B, 0x0D, 0x12); Desk.windows[window] = Back.MAIN; Desk.main = window; Full.turns[Back.MAIN] = { full(!Desk.full) }; Win.dark(window); Test.start(window) }
        LaunchedEffect(Desk.raise) { if (Desk.raise > 0) { show(); state.isMinimized = false; delay(50); window.toFront(); window.requestFocus() } }
        LaunchedEffect(state.placement) { if (state.placement != WindowPlacement.Fullscreen && Desk.full) { delay(200); if (turn?.isActive != true) Desk.full = false } }
        val video = vm.stack.lastOrNull().let { it is Screen.Play || it is Screen.Trailer || it == Screen.Live && vm.fullscreen }
        // O Voltar em tela cheia, sem nada para voltar, só sai da tela cheia; na primeira tela ele não fecha o programa.
        Canvas { Box(Modifier.fillMaxSize().quietMouse(video)) { Root(vm) { if (Desk.full) full(false) } } }
    }
}
internal object Paused { var channel: tv.sintonia.app.data.Item? = null }
private fun app() = App.it
fun AppVm.windowPrefs() = App.it.prefs
