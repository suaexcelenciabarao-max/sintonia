package tv.sintonia.app.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.media.AudioManager
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import tv.sintonia.app.Stage
import kotlin.math.abs

/** De pé ou deitado. O botão de tela cheia manda; depois que a pessoa vira o aparelho de verdade, quem manda é ele. */
internal class Turn(private val a: Activity?) {
    private var forced = 0
    fun wide() { forced = 1; a?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
    fun tall() { forced = 2; a?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    fun free() { forced = 0; a?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    fun turned(d: Int) { if (d < 0 || a == null || forced == 0 || Settings.System.getInt(a.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) != 1) return
        val lying = d in 65..115 || d in 245..295; val up = d < 25 || d > 335; if (forced == 1 && lying || forced == 2 && up) free() }
}
@Composable internal fun rememberTurn(/** já abre deitado */ wide: Boolean): Turn { val a = LocalActivity.current; val ctx = LocalContext.current; val small = LocalConfiguration.current.smallestScreenWidthDp < 600
    val t = remember { Turn(a) }
    DisposableEffect(Unit) { if (wide) t.wide() else t.free()
        val l = object : OrientationEventListener(ctx) { override fun onOrientationChanged(d: Int) = t.turned(d) }; l.enable()
        onDispose { l.disable(); a?.requestedOrientation = if (small) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
    return t }
@Composable internal fun lying(): Boolean = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

/** Deitado, as barras do Android saem; um deslize na borda traz de volta por um instante. */
@Composable internal fun Immersive(on: Boolean) { val w = LocalActivity.current?.window ?: return
    DisposableEffect(on) { val c = WindowCompat.getInsetsController(w, w.decorView)
        if (on) { c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(WindowInsetsCompat.Type.systemBars()) }
        onDispose { if (on) c.show(WindowInsetsCompat.Type.systemBars()) } } }

/** Diz à janelinha do Android de onde o vídeo sai. */
internal fun Modifier.spotted() = onGloballyPositioned { if (!Stage.pip) { val r = it.boundsInWindow(); val n = Rect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()); if (n != Stage.spot) Stage.spot = n } }

/** O caminho do vídeo entre a tela e a barrinha, de 0 a 1. Ele acompanha o dedo e, solto, termina o caminho sozinho. */
internal class Slide(private val scope: CoroutineScope, private val vm: tv.sintonia.app.AppVm, private val root: android.view.View) {
    /** o último quadro, no lugar do escuro enquanto o vídeo passa de uma imagem para a outra */
    var still by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    val p = Animatable(0f); var on by mutableStateOf(false); private set
    /** onde o vídeo está na tela e onde fica a imagem da barrinha */
    var from by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero); var to by mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)
    private var job: Job? = null; private var grab: Float? = null
    private val way get() = (to.top - from.top).coerceAtLeast(1f); private val soft = spring<Float>(Spring.DampingRatioNoBouncy, 420f, .001f)
    private fun begin() { job?.cancel(); on = true; vm.sliding = true }
    fun drag(y: Float) { val g = grab ?: p.value.also { grab = it; begin() }; scope.launch { p.snapTo((g + y / way).coerceIn(0f, 1f)) } }
    /** Desce até a barrinha; [end] troca a página. [speed]: pixels por segundo do dedo. */
    fun down(speed: Float = 0f, end: () -> Unit) { grab = null; begin(); job = scope.launch { p.animateTo(1f, soft, (speed / way).coerceAtMost(12f)); still = snap(root); end(); clear() } }
    fun back(speed: Float = 0f) { grab = null; begin(); job = scope.launch { p.animateTo(0f, soft, (speed / way).coerceAtLeast(-12f)); clear() } }
    /** Cresce da barrinha até o lugar dele na tela. */
    fun up(open: () -> Unit) { grab = null; job?.cancel(); job = scope.launch { still = snap(root); p.snapTo(1f); on = true; vm.sliding = true; open()
        // Abrir a página leva alguns quadros; contando esse tempo, o vídeo já apareceria grande.
        repeat(3) { withFrameNanos {} }; p.animateTo(0f, soft); clear() } }
    /** O dedo saiu: seguiu para baixo ou passou de um terço do caminho, desce; senão, volta. */
    fun drop(speed: Float, fast: Float, end: () -> Unit) { if (speed > fast || speed > -fast && p.value > .3f) down(speed, end) else back(speed) }
    fun clear() { grab = null; on = false; vm.sliding = false; scope.launch { if (!on) p.snapTo(0f) } }
}
/** Retrato do vídeo que está na tela, ou nulo se o aparelho não deixar. */
private suspend fun snap(root: android.view.View): androidx.compose.ui.graphics.ImageBitmap? { if (android.os.Build.VERSION.SDK_INT < 24) return null
    fun find(v: android.view.View): android.view.SurfaceView? = if (v is android.view.SurfaceView) v.takeIf { it.isShown && it.width > 0 && it.holder.surface?.isValid == true } else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
    val s = find(root.rootView) ?: return null; val b = android.graphics.Bitmap.createBitmap(640, (640 * s.height / s.width).coerceIn(1, 1200), android.graphics.Bitmap.Config.ARGB_8888)
    return kotlinx.coroutines.withTimeoutOrNull(150) { kotlinx.coroutines.suspendCancellableCoroutine { c -> try { android.view.PixelCopy.request(s, b, { r -> if (c.isActive) c.resumeWith(Result.success(if (r == android.view.PixelCopy.SUCCESS) b.asImageBitmap() else null)) }, android.os.Handler(android.os.Looper.getMainLooper())) } catch (_: IllegalArgumentException) { c.resumeWith(Result.success(null)) } } } }
/** O retrato fica até o primeiro quadro novo aparecer. */
@Composable internal fun Still(s: Slide?) { val b = s?.still ?: return; val p = Stage.now()?.player
    LaunchedEffect(b) { delay(900); if (s.still === b) s.still = null }
    val scope = rememberCoroutineScope(); DisposableEffect(p, b) { val l = object : androidx.media3.common.Player.Listener { override fun onRenderedFirstFrame() { scope.launch { delay(60); if (s.still === b) s.still = null } } }; p?.addListener(l); onDispose { p?.removeListener(l) } }
    androidx.compose.foundation.Image(b, null, Modifier.fillMaxSize().background(Color.Black), contentScale = androidx.compose.ui.layout.ContentScale.Fit) }
internal val LocalSlide = staticCompositionLocalOf<Slide?> { null }
/** A imagem que encolhe e desce. */
internal fun Modifier.sinks(s: Slide?) = if (s == null) this else onGloballyPositioned { val r = it.boundsInRoot(); if (r != s.from) s.from = r }.graphicsLayer { val p = s.p.value
    if (s.on && s.from.width > 0 && s.to.width > 0) { transformOrigin = TransformOrigin(0f, 0f); scaleX = lerp(1f, s.to.width / s.from.width, p); scaleY = lerp(1f, s.to.height / s.from.height, p); translationX = (s.to.left - s.from.left) * p; translationY = (s.to.top - s.from.top) * p } }
/** O que está em volta da imagem some enquanto ela desce. */
internal fun Modifier.fades(s: Slide?) = if (s == null) this else graphicsLayer { if (s.on) { alpha = (1f - s.p.value * 3.4f).coerceIn(0f, 1f); translationY = (s.to.top - s.from.top) * s.p.value * .6f } }
/** Fundo que deixa ver a página de baixo. O vídeo precisa ficar fora de camada transparente, por isso só a cor muda. */
internal fun Modifier.veil(s: Slide?, c: Color) = drawBehind { drawRect(c, alpha = if (s != null && s.on) (1f - s.p.value * 1.25f).coerceIn(0f, 1f) else 1f) }

/** O que aparece no meio da tela durante um gesto. */
internal class Hud(val icon: ImageVector, val text: String, val part: Float? = null)
/** Os gestos de um vídeo. [side]: arrasto para os lados, de -1 a 1 da largura; [done] diz se a pessoa soltou. [pull]: quanto o dedo desceu e, ao soltar, a velocidade; nula enquanto ele anda. */
internal class Moves(val tap: () -> Unit, val twice: (right: Boolean) -> Unit, val hold: (Boolean) -> Unit = {}, val side: (Float, done: Boolean) -> Unit, val pull: (Float, speed: Float?) -> Unit, val pinch: (bigger: Boolean) -> Unit)

/** Toque, toque duplo, arrastar e pinçar por cima da imagem. Deitado, para cima e para baixo é brilho à esquerda e volume à direita; de pé, para baixo encolhe. */
@Composable internal fun Touches(m: Moves, wide: Boolean, off: Boolean, show: (Hud?) -> Unit, /** o que fica por cima da imagem: o arrasto também vale começando num botão */ over: @Composable BoxScope.() -> Unit) { val now by rememberUpdatedState(m); val big by rememberUpdatedState(wide); val dead by rememberUpdatedState(off); val hud by rememberUpdatedState(show)
    val spot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val a = LocalActivity.current; val sound = LocalContext.current.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    DisposableEffect(Unit) { onDispose { a?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = -1f } } } }
    Box(Modifier.fillMaxSize().onGloballyPositioned { spot[0] = it }.semantics { contentDescription = "Vídeo. Toque para ver os controles" }.pointerInput(Unit) {
        detectTapGestures(onTap = { now.tap() }, onDoubleTap = { if (!dead) now.twice(it.x > size.width / 2) }, onLongPress = { if (!dead) now.hold(true) }, onPress = { tryAwaitRelease(); now.hold(false) })
    }.pointerInput(Unit) { awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false); if (dead) return@awaitEachGesture
        // O alto da tela é do Android: dali desce a barra de avisos.
        val edge = first.position.y < 28.dp.toPx() && big
        var mode = 0; var sum = Offset.Zero; var zoom = 1f; var from = 0f; val slop = viewConfiguration.touchSlop * 1.4f
        // A imagem anda com o dedo: a conta é feita na tela, que fica parada.
        fun root(o: Offset) = spot[0]?.takeIf { it.isAttached }?.localToRoot(o) ?: o
        var last = root(first.position); val pace = VelocityTracker(); var done = false
        try { while (true) { val e = awaitPointerEvent(); val on = e.changes.filter { it.pressed }; if (on.isEmpty()) break; if (edge) continue
            if (on.size >= 2 && (mode == 0 || mode == 9)) { mode = 9; zoom *= e.calculateZoom(); e.changes.forEach { it.consume() }; continue }
            if (mode == 9) { e.changes.forEach { it.consume() }; continue }
            val c = on[0]; if (mode == 0 && c.isConsumed) { mode = -1 }; if (mode == -1) continue; val at = root(c.position); if (c.id == first.id || mode == 0) sum += at - last; last = at; pace.addPosition(c.uptimeMillis, at)
            if (mode == 0 && sum.getDistance() > slop) { mode = if (abs(sum.x) > abs(sum.y)) 1 else if (!big) 2 else if (first.position.x < size.width / 2) 3 else 4; sum = Offset.Zero
                from = if (mode == 3) a?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: .5f else if (mode == 4) sound.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC) else 0f }
            if (mode == 0) continue; c.consume()
            when (mode) { 1 -> now.side(sum.x / size.width, false); 2 -> now.pull(sum.y, null)
                3, 4 -> { val v = (from - sum.y / (size.height * .7f)).coerceIn(0f, 1f)
                    if (mode == 3) a?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = v.coerceAtLeast(.01f) } }
                    else { val max = sound.getStreamMaxVolume(AudioManager.STREAM_MUSIC); val to = Math.round(v * max); if (to != sound.getStreamVolume(AudioManager.STREAM_MUSIC)) sound.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0) }
                    hud(Hud(if (mode == 3) Icons.Rounded.BrightnessMedium else if (v == 0f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, "${(v * 100).toInt()}%", v)) } } }
        done = true } finally { if (!done) { if (mode == 2) now.pull(0f, 0f) else if (mode == 1) now.side(0f, true) } }
        when (mode) { 1 -> now.side(sum.x / size.width, true); 2 -> now.pull(sum.y, pace.calculateVelocity().y); 3, 4 -> hud(null); 9 -> if (zoom > 1.12f) now.pinch(true) else if (zoom < .9f) now.pinch(false) }
    } }, content = over)
}
@Composable internal fun BoxScope.HudView(h: Hud?) { if (h == null) return
    Row(Modifier.align(Alignment.Center).clip(Pill).background(Color(0xCC0B0D12)).padding(18.dp, 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Ico(h.icon, 22.dp); if (h.part != null) Bar(h.part, Modifier.width(90.dp), C.accent); T(h.text, 15.sp, bold = true) } }

/** Barra de tempo que se arrasta. Enquanto o dedo anda, só o relógio muda; o vídeo pula quando solta. */
@Composable internal fun SeekBar(pos: Long, total: Long, modifier: Modifier, moving: (Long?) -> Unit, go: (Long) -> Unit) { val all by rememberUpdatedState(total); val seek by rememberUpdatedState(go); val tell by rememberUpdatedState(moving); var at by remember { mutableStateOf<Float?>(null) }
    val part = at ?: if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
    Box(modifier.height(36.dp).semantics { contentDescription = "Posição no vídeo" }.pointerInput(Unit) { awaitEachGesture { val d = awaitFirstDown(); d.consume(); if (all <= 0) return@awaitEachGesture
        fun set(x: Float) { at = (x / size.width).coerceIn(0f, 1f); tell((all * at!!).toLong()) }; set(d.position.x)
        while (true) { val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break; if (!c.pressed) { c.consume(); break }; set(c.position.x); c.consume() }
        at?.let { seek((all * it).toLong()) }; at = null; tell(null) } }, Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(4.dp).clip(Pill).background(Color(0x59FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(C.accent)) }
        BoxWithConstraints(Modifier.fillMaxWidth()) { Box(Modifier.offset(x = (maxWidth - 14.dp) * part).size(if (at != null) 18.dp else 14.dp).clip(CircleShape).background(C.accent)) }
    }
}

/** Um painel por cima do vídeo: sobe de baixo com o celular em pé, entra pela direita com ele deitado. */
@Composable internal fun Tray(title: String, close: () -> Unit, content: LazyListScope.() -> Unit) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { androidx.activity.compose.BackHandler(onBack = close); val wide = lying()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(remember { MutableInteractionSource() }, null, onClick = close)) {
        LazyColumn(Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter).then(if (wide) Modifier.width(390.dp).fillMaxHeight() else Modifier.fillMaxWidth().heightIn(max = maxHeight * .72f))
            .clip(if (wide) RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp) else RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Deep).clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp, if (wide) 14.dp else 9.dp, 16.dp, 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "\u0000alto") { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { if (!wide) Box(Modifier.size(38.dp, 4.dp).clip(Pill).background(Color(0x40FFFFFF)))
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) { T(title, 20.sp, bold = true, modifier = Modifier.weight(1f)); Dot("Fechar", Icons.Rounded.Close, 36.dp, 20.dp, C.dim, Color(0x1AFFFFFF), go = close) } } }
            content()
        }
    } }
/** Uma linha de painel: desenho, nome e o estado atual. [more]: abre outra parte. */
@Composable internal fun TrayLine(icon: ImageVector, label: String, state: String = "", hot: Boolean = false, more: Boolean = false, go: () -> Unit) = RiseRow("bandeja$label", icon, label, state, hot, more = more, go = go)

/** Os controles somem sozinhos com o vídeo andando. */
@Composable internal fun AutoHide(on: Boolean, touch: Int, hide: () -> Unit) { LaunchedEffect(on, touch) { if (on) { delay(4_000); hide() } } }

/** Botões lado a lado; no celular, os que não cabem descem para a linha de baixo. */
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable internal fun Buttons(modifier: Modifier = Modifier.padding(top = 6.dp), gap: Int = 10, middle: Boolean = false, content: @Composable () -> Unit) =
    if (tv.sintonia.app.PHONE) FlowRow(modifier, Arrangement.spacedBy(8.dp, if (middle) Alignment.CenterHorizontally else Alignment.Start), Arrangement.spacedBy(8.dp)) { content() } else Row(modifier, Arrangement.spacedBy(gap.dp)) { content() }
/** Lado a lado na TV, um embaixo do outro no celular. */
@Composable internal fun Beside(modifier: Modifier = Modifier, gap: Int = 10, at: Alignment.Vertical = Alignment.Top, content: @Composable () -> Unit) =
    if (tv.sintonia.app.PHONE) Column(modifier, Arrangement.spacedBy(10.dp)) { content() } else Row(modifier, Arrangement.spacedBy(gap.dp), at) { content() }
/** No celular a fileira que não cabe desliza com o dedo. */
@Composable internal fun Modifier.slide(): Modifier = if (tv.sintonia.app.PHONE) horizontalScroll(rememberScrollState()) else this
