@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

private val SHUT = 134.dp
private val OPEN = 356.dp
private val TALL = 200.dp
private val GAP = 12.dp

/**
 * Cartazes altos em que o escolhido se abre numa cena larga e, parado nele, o trailer começa.
 * Um único número ([pos]) move tudo: enquanto ele vai de um cartão ao outro, um fecha na mesma medida em que o outro abre
 * e a fileira desliza junto. Ele só é lido ao posicionar e desenhar, então nada é remontado no meio do movimento.
 */
@Composable fun BigShelf(vm: AppVm, row: String, list: List<BigCard>, first: Boolean, /** falso onde o topo da tela já conta a história */ about: Boolean, onFocus: (Card, Hero) -> Unit) {
    if (list.isEmpty()) return
    var saved by rememberSaveable { mutableIntStateOf(0) }; val at = saved.coerceIn(0, list.lastIndex); var inside by remember { mutableStateOf(false) }
    val pos = animateFloatAsState(at.toFloat(), spring(Spring.DampingRatioNoBouncy, 170f, .001f), label = "fileira")
    // A página do trailer já fica montada enquanto a pessoa escolhe: abrir do zero levava mais de três segundos.
    val ctx = LocalContext.current; LaunchedEffect(inside, vm.trailers) { if (inside && vm.trailers && !vm.mini) { delay(120); warmTrailer(ctx) } }
    fun open(i: Int) = (1f - kotlin.math.abs(pos.value - i)).coerceIn(0f, 1f)
    // Os vizinhos só mudam com a fileira parada: montar um cartão novo no começo do movimento dava um tranco.
    var rest by remember { mutableIntStateOf(at) }; LaunchedEffect(at) { delay(600); rest = at }
    // O fundo da tela troca depois que o cartão abriu: as duas coisas juntas pesavam no meio da animação.
    val tell by rememberUpdatedState(onFocus); var told by remember { mutableIntStateOf(-1) }
    LaunchedEffect(at, inside) { if (inside && told != at) { delay(380); told = at; val c = list[at]; tell(c, heroOf(c.item, vm.cachedMeta(c.item))) } }
    androidx.compose.ui.layout.Layout({
        list.forEachIndexed { i, c -> key(c.id) { BigTile(vm, c.item, row + c.id, first && i == 0, i == at && inside, kotlin.math.abs(i - rest) <= 2 || i == at, { open(i) }) {
            if (!inside) { told = i; onFocus(c, heroOf(c.item, vm.cachedMeta(c.item))) }; saved = i } } }
    }, Modifier.onFocusChanged { inside = it.hasFocus }.focusRestorer().focusGroup().fillMaxWidth().height(212.dp)) { ms, c ->
        val shut = SHUT.roundToPx(); val more = OPEN.roundToPx() - shut; val gap = GAP.roundToPx(); val tall = TALL.roundToPx()
        val ps = ms.mapIndexed { i, m -> m.measure(androidx.compose.ui.unit.Constraints.fixed(shut + (more * open(i)).toInt(), tall)) }
        layout(c.maxWidth, c.maxHeight) { var x = 92.dp.toPx() - pos.value * (shut + gap); ps.forEach { it.placeWithLayer(x.toInt(), 6.dp.roundToPx()); x += it.width + gap } }
    }
    if (!about) { Spacer(Modifier.height(12.dp)); return }
    val now = list[at]; val m by produceState(vm.cachedMeta(now.item), now.id) { value = vm.cachedMeta(now.item); value = vm.art(now.item) }
    Column(Modifier.padding(start = 94.dp, bottom = 16.dp).width(620.dp).height(66.dp), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { heroOf(now.item, m).facts.take(4).forEach { T(it, 12.sp, if (it.startsWith("★")) C.accent else C.text, true, modifier = Modifier.widthIn(max = 200.dp)) } }
        T(m?.overview.orEmpty(), 13.sp, C.dim, lines = 2)
    }
}

/** As imagens têm tamanho fixo e só mudam de escala e transparência. Os vizinhos já ficam prontos antes de abrir. */
@Composable private fun BigTile(vm: AppVm, i: Item, id: String, first: Boolean, live: Boolean, near: Boolean, open: () -> Float, focus: () -> Unit) {
    val m by produceState(vm.cachedMeta(i), i.id, near) { if (near) value = vm.art(i) }
    Focusable(id, { vm.open(Screen.Details(i)) }, Modifier, shape = Soft, first = first, bg = C.tile, ring = true, onLong = { vm.favor(i) }, onFocus = focus) {
        PicOrName(i.logo, i.title, Modifier.align(Alignment.Center).requiredSize(SHUT, TALL).graphicsLayer { val k = 1f + (OPEN / SHUT - 1f) * open(); scaleX = k; scaleY = k })
        if (near) {
            Pic(m?.backdrop, Modifier.align(Alignment.Center).requiredSize(OPEN, TALL).graphicsLayer { alpha = (open() * 1.6f).coerceAtMost(1f) })
            if (live) Teaser(vm, m)
            Box(Modifier.align(Alignment.CenterStart).requiredSize(OPEN, TALL).graphicsLayer { alpha = ((open() - .5f) * 2f).coerceIn(0f, 1f); translationX = (OPEN.toPx() - (SHUT.toPx() + (OPEN - SHUT).toPx() * open())) / 2f }) {
                Box(Modifier.fillMaxSize().fade(.45f to Color.Transparent, 1f to Color(0xE60B0D12), vertical = true)); Box(Modifier.align(Alignment.BottomStart).padding(16.dp, 13.dp)) { TitleArt(m?.logo, m?.title ?: i.title, Modifier.size(190.dp, 62.dp), 21.sp) } }
        }
        if (vm.isDone(i)) SeenBadge(Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

/**
 * Trailer dentro do cartão, com som quando a imagem aparece; só aparece depois que o YouTube recolhe os botões dele, e some de novo se eles forem voltar.
 * A página é montada no dobro do tamanho e reduzida: num quadro pequeno o YouTube usa outro desenho, com o botão de pause no meio.
 */
@Composable private fun BoxScope.Teaser(vm: AppVm, m: Meta?) {
    val key by produceState<String?>(null, m?.trailer) { value = null; val k = m?.trailer?.let(::youtube); if (k != null && vm.trailers && !vm.mini) { delay(260); value = k } }
    var web by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var clean by remember(key) { mutableStateOf(false) }; var over by remember(key) { mutableStateOf(false) }
    val ctx = LocalContext.current; val zoom by produceState(1f, key) { key?.let { value = trailerZoom(ctx, it) } }
    val show by animateFloatAsState(if (clean) 1f else 0f, tween(if (clean) 700 else 120), label = "trailer")
    if (!over) key?.let { k -> TrailerView(k, true, Modifier.align(Alignment.Center).requiredSize(OPEN * 2, TALL * 2).graphicsLayer { alpha = show; scaleX = zoom / 2f; scaleY = zoom / 2f }, { web = it }) { st -> when (st) { "1" -> if (vm.loudTrailer) web?.yt(SWELL); "limpo" -> clean = true; "2", "3" -> clean = false; "0", "erro" -> { clean = false; over = true } } } }
}

// ---------- arena ----------
fun near(a: Color, b: Color) = kotlin.math.abs(a.red - b.red) + kotlin.math.abs(a.green - b.green) + kotlin.math.abs(a.blue - b.blue) < .45f
/** Cor do time; as muito escuras sumiriam no fundo do app. */
fun tint(hex: String, other: Color): Color = hex.toLongOrNull(16)?.let { Color(0xFF000000 or it) }?.takeIf { it.luminance() > .045f } ?: other
private val rival = Color(0xFF6FA8FF)
val Game.colors: Pair<Color, Color> get() { val a = tint(homeColor, C.accent); return a to tint(awayColor, rival).let { if (near(it, a)) (if (near(rival, a)) Color(0xFFE8EBF2) else rival) else it } }

/** Refletores, arquibancada e gramado desenhados: serve para qualquer esporte e não depende de foto. */
fun DrawScope.stadium(hc: Color, ac: Color, power: Float = 1f, /** falso atrás de uma página inteira, onde os refletores passariam por cima do texto */ lamps: Boolean = true) {
    drawRect(Color(0xFF0B0F18))
    drawRect(Brush.radialGradient(listOf(hc.copy(alpha = .62f * power), Color.Transparent), Offset(size.width * .06f, size.height * .45f), size.width * .58f))
    drawRect(Brush.radialGradient(listOf(ac.copy(alpha = .62f * power), Color.Transparent), Offset(size.width * .94f, size.height * .45f), size.width * .58f))
    // público: pontinhos sempre nos mesmos lugares
    val r = kotlin.random.Random(7); repeat(240) { val x = r.nextFloat(); val y = .3f + r.nextFloat() * .32f; drawCircle(Color.White.copy(alpha = r.nextFloat() * .16f * power), size.minDimension * .0035f, Offset(size.width * x, size.height * y)) }
    if (lamps) for (side in 0..1) for (n in 0..2) { val x = size.width * (if (side == 0) .05f + n * .11f else .95f - n * .11f); val to = size.width * (if (side == 0) .3f + n * .2f else .7f - n * .2f); val y = size.height * (.03f + n * .02f); val half = size.width * .07f
        drawPath(Path().apply { moveTo(x, y); lineTo(to - half, size.height); lineTo(to + half, size.height); close() }, Brush.verticalGradient(listOf(Color.White.copy(alpha = .15f * power), Color.Transparent), y, size.height * .95f))
        repeat(4) { k -> drawCircle(Color.White.copy(alpha = .85f * power), size.minDimension * .007f, Offset(x + (k - 1.5f) * size.width * .012f, y)) }
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .3f * power), Color.Transparent), Offset(x, y), size.width * .06f), size.width * .06f, Offset(x, y)) }
    drawOval(Brush.radialGradient(listOf(Color.White.copy(alpha = .13f * power), Color.Transparent), Offset(size.width / 2, size.height * .96f), size.width * .45f), Offset(size.width * .02f, size.height * .74f), Size(size.width * .96f, size.height * .5f))
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x990B0D12)), size.height * .55f, size.height))
}
@Composable fun Stadium(hc: Color, ac: Color, modifier: Modifier = Modifier, power: Float = 1f, lamps: Boolean = true) = Canvas(modifier) { stadium(hc, ac, power, lamps) }

/** Os dois escudos grandes sob os refletores, nas cores dos times. */
@Composable fun Arena(g: Game, modifier: Modifier, crest: Dp, /** deixa a esquerda livre para o texto */ left: Dp = 0.dp) { val (hc, ac) = g.colors
    Box(modifier) { Stadium(hc, ac, Modifier.fillMaxSize())
        Row(Modifier.fillMaxSize().padding(start = left, end = 24.dp, bottom = 40.dp), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Side(g.homeLogo, g.home, crest); T("VS", 24.sp, Color(0xB3FFFFFF), true); Side(g.awayLogo, g.away, crest) } } }
@Composable fun Side(url: String?, name: String, size: Dp) = PicOrName(url, name, Modifier.size(size), ContentScale.Fit, size = 15.sp)
