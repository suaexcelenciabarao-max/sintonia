package tv.sintonia.janela

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.*
import tv.sintonia.app.data.Reminder
import tv.sintonia.app.ui.*
import java.awt.GraphicsEnvironment
import java.awt.Rectangle

/** Os monitores, da esquerda para a direita. */
fun screens(): List<Rectangle> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }.sortedBy { it.x }
private fun work(): Rectangle = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
/** O monitor de cada lado do multitelas: o primeiro é o da janela principal. */
fun screenOf(side: Int): Rectangle { val all = screens(); val w = Desk.windows.entries.firstOrNull { it.value == Back.MAIN }?.key; val mine = w?.let { x -> all.maxByOrNull { val r = it.intersection(x.bounds); if (r.isEmpty) 0 else r.width * r.height } } ?: all.first()
    if (all.size < 2) return mine; val other = all.first { it != mine }; return if ((side == 0) != Wall.flip) mine else other }
object WallFull { val on = mutableStateListOf(true, true) }

/** As outras janelas do programa. */
@Composable fun ApplicationScope.Others(vm: AppVm) {
    LaunchedEffect(vm.me.id, vm.choosing) { if (Wall.open && (vm.kids || vm.choosing)) Wall.close() }
    if (!Wall.mini) (0..1).forEach { s -> if (Wall.shown(s)) key(s) { WallWindow(vm, s) } }
    val top = vm.stack.lastOrNull(); val little = vm.mini && (Desk.gone || top != Screen.Live && top !is Screen.Play)
    if (little) Little(vm)
    if (Wall.open && Wall.mini) Small("multi", "Multitelas", { Wall.close() }, { Wall.shrink(false) }) { WallLittle() }
    LaunchedEffect(Unit) { tv.sintonia.app.Keep.say = { vm.message = it } }
    LaunchedEffect(vm.revision, vm.me.id) { Near.start(vm) }
    Reminders.cards.firstOrNull()?.let { r -> key(r.key) { CardWindow(vm, r) } }
}

@Composable private fun WallWindow(vm: AppVm, side: Int) { val where = "muro$side"; val at = remember { screenOf(side) }
    val state = rememberWindowState(WindowPlacement.Floating, position = WindowPosition(at.x.dp, at.y.dp), size = DpSize(at.width.dp, at.height.dp))
    fun place(full: Boolean) { val r = screenOf(side); state.placement = WindowPlacement.Floating; if (full) { state.position = WindowPosition(r.x.dp, r.y.dp); state.size = DpSize(r.width.dp, r.height.dp) } else { val w = r.width * 2 / 3; val h = w * 9 / 16 + 37; state.position = WindowPosition((r.x + (r.width - w) / 2).dp, (r.y + (r.height - h) / 2).dp); state.size = DpSize(w.dp, h.dp) } }
    Window(Wall::close, state, title = "Sintonia · Multitelas ${side + 1}", icon = icon, onKeyEvent = { Arrows.go(it, Arrows.of(where)) }) {
        LaunchedEffect(Unit) { window.background = java.awt.Color(0x0B, 0x0D, 0x12); window.minimumSize = java.awt.Dimension(640, 400); Desk.windows[window] = where; Win.dark(window); Test.start(window, where); Full.turns[where] = { WallFull.on[side] = !WallFull.on[side] } }
        LaunchedEffect(WallFull.on[side], Wall.flip) { // Sair da tela cheia primeiro: junto, o tamanho novo se perdia.
            if (state.placement == WindowPlacement.Fullscreen) { state.placement = WindowPlacement.Floating; delay(30); Win.framed(window); delay(120) }; place(WallFull.on[side]); if (WallFull.on[side]) { delay(80); state.placement = WindowPlacement.Fullscreen; for (n in 0..3) { delay(70); Win.bare(window) } } }
        // Minimizar o multitelas é virar janelinha, como nos canais; com dois monitores, só o botão faz isso.
        LaunchedEffect(state.isMinimized) { if (state.isMinimized && vm.leaveMini && !Wall.shown(1 - side)) Wall.shrink(true) }
        LaunchedEffect(Wall.raise) { if (Wall.raise > 0) { state.isMinimized = false; window.toFront(); window.requestFocus() } }
        CompositionLocalProvider(LocalWhere provides where) { Canvas { Box(Modifier.fillMaxSize().quietMouse(Wall.picking?.side != side)) { WallScreen(vm, side) } } }
    }
}

/** A janelinha por cima dos outros programas, sempre a mesma: arrasta, muda de tamanho, fecha e volta com dois cliques. [who]: "mini" ou "multi". */
@Composable private fun Small(who: String, name: String, close: () -> Unit, grow: () -> Unit, content: @Composable () -> Unit) { val prefs = App.it.prefs; val size = remember { prefs.getInt("mini_w", 480).coerceIn(LITTLE, screens().maxOf(::widest)) }
    val at = remember { val tall = size * 9 / 16; val x = prefs.getInt("${who}_x", Int.MIN_VALUE); val y = prefs.getInt("${who}_y", 0); val w = floor(screenOf(if (Wall.flip) 1 else 0))
        // O lugar guardado só vale se ainda existir: um monitor pode ter sido desligado.
        val r = if (x != Int.MIN_VALUE && screens().any { it.contains(Rectangle(x, y, size, tall)) }) Rectangle(x, y, size, tall) else Rectangle(w.x + w.width - size - 24, w.y + w.height - tall - 24, size, tall)
        // Com a outra janelinha já aberta no mesmo lugar, esta vai para cima dela, ou para baixo se não couber.
        Desk.windows.entries.firstOrNull { (it.value == "mini" || it.value == "multi") && it.value != who && it.key.isShowing }?.key?.bounds?.let { o -> if (o.intersects(r)) { val up = o.y - tall - 16; r.y = if (screens().any { it.contains(Rectangle(r.x, up, size, tall)) }) up else o.y + o.height + 16 } }
        WindowPosition(r.x.dp, r.y.dp) }
    val state = rememberWindowState(position = at, size = DpSize(size.dp, (size * 9 / 16).dp)); val first = remember { state.position to state.size }
    LaunchedEffect(state.position, state.size) { delay(500); if (state.position to state.size != first) prefs.edit().putInt("mini_w", state.size.width.value.toInt()).putInt("${who}_x", state.position.x.value.toInt()).putInt("${who}_y", state.position.y.value.toInt()).apply() }
    // Sem foco: abrir a janelinha não tira o teclado de onde a pessoa está.
    Window(close, state, title = "Sintonia · $name", icon = icon, undecorated = true, resizable = false, alwaysOnTop = true, focusable = false) { val hold = remember { Hold() }; LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(LITTLE, LITTLE * 9 / 16); Desk.windows[window] = who; Test.start(window, who) }
        var on by remember { mutableStateOf(true) }; var n by remember { mutableIntStateOf(0) }; LaunchedEffect(n) { on = true; delay(2_500); on = false }
        CompositionLocalProvider(LocalWhere provides who, LocalDensity provides Density(LocalDensity.current.density * 1.25f, 1f)) { Box(Modifier.fillMaxSize().loose(window, hold)) { Box(Modifier.fillMaxSize().background(Color.Black).seen { n++ }.wheel().twice(grow)) { content()
            AnimatedVisibility(on, enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxSize()) {
                T(name, 11.sp, bold = true, modifier = Modifier.align(Alignment.TopStart).padding(8.dp).widthIn(max = 150.dp).clip(Pill).background(Color(0xB30B0D12)).padding(10.dp, 4.dp))
                Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 46.dp)) { RoundOut(Icons.Rounded.OpenInFull, grow) }
                Grip(Modifier.align(Alignment.BottomEnd).padding(5.dp))
                Box(Modifier.align(Alignment.BottomCenter).padding(8.dp).holds(hold).clip(Pill).background(Color(0xCC0B0D12)).padding(horizontal = 4.dp)) { VolumeOut(70) } } }
            // O fechar fica sempre à vista.
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { RoundOut(Icons.Rounded.Close, close) } } } }
    }
}
private fun floor(r: Rectangle): Rectangle { val c = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration }.first { it.bounds == r }; val i = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(c); return Rectangle(r.x + i.left, r.y + i.top, r.width - i.left - i.right, r.height - i.top - i.bottom) }

/** O canal ou o filme na janelinha, com o programa aberto ou minimizado. */
@Composable private fun Little(vm: AppVm) { val f = vm.film; val c = vm.live.channel; if (f == null && c == null) return
    Small("mini", f?.title ?: c?.name.orEmpty(), { Paused.channel = if (Desk.gone && vm.film == null && vm.stack.last() == Screen.Live) vm.live.channel else null; vm.closeMini() }, { Desk.raise++; vm.growMini() }) {
        if (f != null) Picture(f.player, back = Color.Black) else { LiveVideo(vm.live)
            val s = vm.live.status; if (s == tv.sintonia.app.player.LivePlayer.Status.LOADING || s == tv.sintonia.app.player.LivePlayer.Status.FAILED) Box(Modifier.fillMaxSize(), Alignment.Center) { T(if (s == tv.sintonia.app.player.LivePlayer.Status.FAILED) "Fora do ar" else "Sintonizando…", 13.sp, bold = true, modifier = Modifier.clip(Pill).background(Color(0xCC0B0D12)).padding(12.dp, 6.dp)) } } } }

/** Lembrete e aviso de gol, por cima de qualquer programa, como na TV. */
@Composable private fun CardWindow(vm: AppVm, r: Reminder) { val goal = Reminders.isGoal(r); val w = remember { work() }; val wide = if (goal) 420 else 540; val tall = if (goal) 210 else 232
    val state = rememberWindowState(position = WindowPosition((w.x + w.width - wide - 16).dp, (if (goal) w.y + 16 else w.y + w.height - tall - 16).dp), size = DpSize(wide.dp, tall.dp)); val work = rememberCoroutineScope()
    fun open() { Reminders.cards.removeAll { it.key == r.key }; Wall.close(); Desk.raise++; vm.openReminder(r.key) }
    fun close() { Reminders.cards.removeAll { it.key == r.key }; Forget.key(vm, r.key) }
    var left by remember { mutableIntStateOf(if (r.auto) 10 else if (goal) 12 else 60) }; LaunchedEffect(Unit) { while (left > 0) { delay(1_000); left-- }; if (r.auto) open() else close() }
    Window(::close, state, title = "Sintonia", icon = icon, undecorated = true, transparent = true, resizable = false, alwaysOnTop = true, focusable = false) { LaunchedEffect(Unit) { Test.start(window, "aviso") }
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density * 1.3f), LocalFocusMemory provides remember { FocusMemory().apply { pending = false } }) {
            if (goal) { val word = r.title.substringBefore(": "); ScoreCard(word, r.title.substringAfter(": ").removeSuffix("!"), r.label, "", null, sportOf(word), C.accent to Color(0xFF6FA8FF), r.channel, ::open, ::close) }
            else Column(Modifier.fillMaxSize().padding(4.dp).clip(Round).background(Color(0xFF1C212B)).border(1.dp, Color(0x26FFFFFF), Round).padding(20.dp), Arrangement.spacedBy(7.dp)) {
                T(r.label, 13.sp, C.accent, true); T(r.title, 21.sp, bold = true, lines = 2); T(Reminders.whenText(r) + if (r.auto) ". Abrindo em $left s." else "", 14.sp, C.dim, lines = 2)
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) { Btn("Assistir", primary = true, id = "abrir", onClick = ::open); Btn(if (r.auto) "Cancelar" else "Agora não", id = "fechar", onClick = ::close) } } } }
}
private object Forget { private val s = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main); fun key(vm: AppVm, k: String) { s.launch { vm.repo.dao.dropReminder(k) } } }
