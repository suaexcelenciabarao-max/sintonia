@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

internal val kidTabs = listOf(Tab(Screen.Home, "Início", Icons.Rounded.Home), Tab(Screen.Live, "Desenhos", Icons.Rounded.LiveTv), Tab(Screen.Movies, "Filmes", Icons.Rounded.Movie), Tab(Screen.Series, "Séries", Icons.Rounded.Tv), Tab(Screen.Search, "Pesquisar", Icons.Rounded.Search))
internal val Night = Color(0xFF120F38)
private fun sparkle(c: Offset, r: Float) = Path().apply { moveTo(c.x, c.y - r); quadraticTo(c.x, c.y, c.x + r, c.y); quadraticTo(c.x, c.y, c.x, c.y + r); quadraticTo(c.x, c.y, c.x - r, c.y); quadraticTo(c.x, c.y, c.x, c.y - r); close() }
/** Céu do amanhecer com estrelas. Fica parado: é desenhado uma vez só. [glow]: altura da luz, em parte da tela. */
private fun Modifier.dawn(glow: Float) = drawWithCache {
    val w = size.width; val h = size.height; val r = java.util.Random(11)
    val light = Brush.radialGradient(0f to Color(0xFFE2A54A), .2f to Color(0xFFE59062), .38f to Color(0xFFD9748F), .58f to Color(0xFF8C55AB), .78f to Color(0xFF3A3486), 1f to Color(0xFF101B47), center = Offset(w / 2, h * glow), radius = maxOf(w * .62f, h * .55f))
    val dots = List(46) { Triple(Offset(r.nextFloat() * w, r.nextFloat() * h * .8f), .6f + r.nextFloat() * 1.1f, .25f + r.nextFloat() * .5f) }
    val stars = List(11) { sparkle(Offset(r.nextFloat() * w, r.nextFloat() * h * .62f), (3f + r.nextFloat() * 4f).dp.toPx()) }
    onDrawBehind { drawRect(light); dots.forEach { (o, s, a) -> drawCircle(Color.White, s.dp.toPx(), o, a) }; stars.forEach { drawPath(it, Color(0xE6FFF6DC)) } }
}
/** Corações e arco-íris riscados à mão por cima da cena. */
private fun Modifier.doodles() = drawWithCache {
    val u = 1.dp.toPx(); val w = size.width; val h = size.height
    val heart = Path().apply { moveTo(0f, 12 * u); cubicTo(-20 * u, -2 * u, -11 * u, -16 * u, 0f, -6 * u); cubicTo(11 * u, -16 * u, 20 * u, -2 * u, 0f, 12 * u); close() }
    val line = Stroke(1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val hearts = listOf(floatArrayOf(.44f, .10f, 1f, -14f, 0f), floatArrayOf(.63f, .17f, .8f, 16f, 1f), floatArrayOf(.955f, .30f, 1.25f, 12f, 1f), floatArrayOf(.135f, .33f, .95f, -18f, 1f), floatArrayOf(.80f, .245f, .7f, -10f, 0f))
    onDrawBehind {
        hearts.forEach { (x, y, k, turn, full) -> withTransform({ translate(w * x, h * y); rotate(turn, Offset.Zero); scale(k, k, Offset.Zero) }) { if (full > 0) drawPath(heart, Color(0xF2FF4F7B)); drawPath(heart, if (full > 0) Color(0xFFFFE2EA) else Color(0xFFFFC93C), style = line) } }
        listOf(Triple(.965f, .50f, -24f), Triple(.245f, .24f, -12f)).forEach { (x, y, turn) -> rotate(turn, Offset(w * x, h * y)) { listOf(0xFFFF5D6C, 0xFFFFC93C, 0xFF8E6BFF).forEachIndexed { i, c -> val d = (34 - i * 7) * u; drawArc(Color(c), 180f, 180f, false, Offset(w * x - d, h * y - d), Size(d * 2, d * 2), style = Stroke(4.5f * u, cap = StrokeCap.Round)) } } }
    }
}
/** Fundo das telas infantis que são só de fileiras: o céu, mais escuro atrás dos cartões para o texto aparecer. */
@Composable private fun Sky(content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().dawn(1.08f).background(Color(0x59120F38)), content = content)
@Composable private fun KidsMark() = T("infantil", 25.sp, Color(0xFFFFD84D), true)

/** Filmes e séries liberados, de uma vez: são poucas categorias. */
suspend fun kidItems(vm: AppVm): List<Item> { val ids = vm.ids(); val d = vm.repo.dao; val c = d.kidCats(vm.me.id).groupBy({ it.kind }, { it.category })
    return listOf(Kind.MOVIE, Kind.SERIES).flatMap { k -> c[k]?.let { d.byCategories(ids, k, it, 4000) }.orEmpty() }.filter { !Kids.rude(it.norm) }.distinctBy { it.kind to it.norm } }
fun heroItems(l: List<Item>, words: List<String>) = l.filter { i -> words.any { " $it" in " ${i.norm}" } }
suspend fun kidChannels(vm: AppVm): List<Pair<Item, Programme?>> { val ids = vm.ids(); val d = vm.repo.dao
    return d.categories(ids, Kind.LIVE).flatMap { d.byCategory(ids, Kind.LIVE, it.category, 300) }.distinctBy { Titles.channelKey(it.name) }.map { c -> c to vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock } } }

/** Personagem: a foto redonda e o nome. Abre tudo o que a lista tem dele. */
data class HeroCard(val name: String, val words: List<String>, val item: Item) : Card { override val id get() = "p$name" }
/** Os que têm capa; numa lista que não manda capa nenhuma, todos: a cena ainda vem da ficha. */
private fun pictured(l: List<Item>) = l.filter { it.logo.isNotEmpty() }.ifEmpty { l }
/** A fileira dos personagens muda de ordem a cada abertura do app. */
private fun mixed(l: List<HeroCard>, turn: Int) = if (turn == 0) l else l.shuffled(kotlin.random.Random(turn))
private fun heroCards(all: List<Item>) = Kids.heroes.mapNotNull { (n, w) -> pictured(heroItems(all, w)).firstOrNull()?.let { HeroCard(n, w, it) } }
private fun AppVm.hero(h: HeroCard) = open(Screen.Grid(Kind.MOVIE, h.name, emptyList(), h.words))
/** Fileiras por assunto; com menos de quatro títulos não vale uma fileira. */
private fun themeRows(all: List<Item>) = Kids.themes.map { (n, w) -> RowSpec(n, heroItems(all, w).take(40).map { ItemCard(it) }) }.filter { it.cards!!.size >= 4 }

@Composable internal fun HeroTile(vm: AppVm, h: HeroCard, id: String, first: Boolean, onFocus: (Hero) -> Unit) = Column(Modifier.width(128.dp).padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val m by produceState(vm.cachedMeta(h.item), h.item.id) { value = vm.art(h.item) }
    Focusable(id, { vm.hero(h) }, Modifier.size(120.dp), shape = CircleShape, first = first, bg = C.tile, ring = true, zoom = 1.06f, onFocus = { onFocus(Hero(id, h.name)) }) {
        // A inicial fica por baixo: só aparece quando o título não tem imagem nenhuma.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF5A4FB0), Color(0xFF2A2563)))), Alignment.Center) { T(h.name.take(1), 44.sp, Color(0xB3FFFFFF), true) }
        val face = Kids.faces[h.name]; var bad by remember(h.name) { mutableStateOf(false) }
        if (face == null || bad) Scene(m?.backdrop ?: m?.poster, h.item.logo, Modifier.fillMaxSize())
        else { val tall = 120.dp / face.size; Pic(face.url, Modifier.align(Alignment.TopStart).wrapContentSize(Alignment.TopStart, unbounded = true).offset(60.dp - tall * face.wide * face.x, 60.dp - tall * face.y).requiredSize(tall * face.wide, tall), fail = { bad = true }) } }
    T(h.name, 14.sp, bold = true, modifier = Modifier.padding(top = 10.dp))
}

/** O que passa agora: a cena do programa e o canal num canto. Sem cena, só o canal, sempre no mesmo azul da noite. */
@Composable internal fun KidAir(vm: AppVm, a: AirCard, id: String, first: Boolean, onFocus: (Hero) -> Unit) = Focusable(id, { vm.watch(a.item) }, Modifier.size(214.dp, 124.dp), shape = Soft, first = first, ring = true, zoom = 1.05f, onLong = { vm.favor(a.item) }, onFocus = { onFocus(heroOf(a.item, a.p, vm.clock)) }) {
    var bad by remember(a.p.icon) { mutableStateOf(false) }; val pic = a.p.icon.isNotEmpty() && !bad
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF34306F), Color(0xFF1B1847)))))
    if (pic) { Pic(a.p.icon, Modifier.fillMaxSize(), fail = { bad = true }); Box(Modifier.fillMaxSize().fade(.3f to Color.Transparent, .95f to Color(0xF2120F38), vertical = true))
        Box(Modifier.padding(8.dp).size(60.dp, 32.dp).clip(Round).background(Color(0xCC120F38))) { PicOrName(a.item.logo, plainName(a.item.name), Modifier.fillMaxSize(), ContentScale.Fit, 5.dp, 9.sp) } }
    else PicOrName(a.item.logo, plainName(a.item.name), Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(120.dp, 56.dp), ContentScale.Fit, size = 19.sp)
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp, 10.dp), Arrangement.spacedBy(6.dp)) { T(a.p.title, 14.sp, bold = true); Bar(((vm.clock - a.p.start).toFloat() / (a.p.stop - a.p.start)).coerceIn(0f, 1f), Modifier.fillMaxWidth(), Color(0xFFFFC93C)) }
}

/** A cena larga; sem ela, o cartaz. */
@Composable private fun Scene(wide: String?, poster: String, modifier: Modifier) { var bad by remember(wide) { mutableStateOf(false) }; if (wide.isNullOrEmpty() || bad) Pic(poster, modifier) else Pic(wide, modifier, fail = { bad = true }) }

/** Cartão do palco: um título, um personagem ou, sem nenhum dos dois, a surpresa, que abre um título liberado sorteado na hora. */
private class Star(val item: Item? = null, val hero: HeroCard? = null) { val id = hero?.id ?: item?.key ?: "surpresa"; val of = hero?.item ?: item }

/** Parado e simples: a cena com o nome desenhado. Quem muda com o foco é o fundo da tela inteira. */
@Composable private fun StageCard(vm: AppVm, s: Star, first: Boolean, focus: () -> Unit, gift: () -> Unit, tell: (String?) -> Unit) {
    val i = s.of; val m by produceState(i?.let { vm.cachedMeta(it) }, i?.id) { if (i != null) value = vm.art(i) }
    Focusable("palco${s.id}", { if (s.hero != null) vm.hero(s.hero) else if (s.item != null) vm.open(Screen.Details(s.item)) else gift() },
        Modifier.size(152.dp, 96.dp), shape = Soft, first = first, bg = Night, ring = true, zoom = 1.07f, onLong = s.item?.let { x -> { vm.favor(x) } }, onFocus = focus) { f ->
        LaunchedEffect(f, m) { if (f) { kotlinx.coroutines.delay(220); tell(m?.backdrop) } }
        if (i != null) { Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF5A4FB0), Color(0xFF2A2563))))); Scene(m?.backdrop ?: m?.poster, i.logo, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().fade(.25f to Color(0x33120F38), 1f to Color(0xE6120F38), vertical = true))
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp).size(130.dp, 42.dp), Alignment.Center) { TitleArt(s.hero?.let { Kids.logos[it.name] } ?: m?.logo, s.hero?.name ?: i.title, Modifier.fillMaxSize(), 16.sp, center = true) } }
        else { Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFFFE08A), Color(0xFFFFB3C7), Color(0xFFB9A5FF)))).drawWithCache { val l = listOf(.14f to .24f, .85f to .2f, .2f to .74f, .82f to .7f).mapIndexed { k, (x, y) -> sparkle(Offset(size.width * x, size.height * y), (5 + k % 3 * 2).dp.toPx()) }; onDrawBehind { l.forEach { drawPath(it, Color.White) } } })
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { T("?", 40.sp, Color(0xFF6A35BE), true); T("Surpresa", 13.sp, Color(0xFF4B2390), true) } }
    }
}

/** Sorteia um título e já traz a ficha dele, pulando o que a ficha diz não ser de criança. Sem ficha nenhuma (rede fora), vai um dos personagens conhecidos. */
private suspend fun draw(vm: AppVm, all: List<Item>): Item? { val l = all.filter { !vm.isDone(it) }.ifEmpty { all }.shuffled()
    for (i in l.take(8)) { val m = kotlinx.coroutines.withTimeoutOrNull(3_000) { vm.art(i) } ?: continue; if (m.overview.isNotEmpty() && !Kids.grown(m)) return i }
    return l.firstOrNull { i -> Kids.heroes.any { (_, w) -> heroItems(listOf(i), w).isNotEmpty() } } }
private class Bit(val turn: Float, val far: Float, val color: Color, val spin: Float, val wide: Float)
/** A caixa da surpresa: treme, a tampa voa com confete e a capa do sorteado sobe. Um relógio só, lido apenas na hora de desenhar, para não pesar na TV; a ficha vai carregando enquanto isso. */
@Composable private fun GiftBox(vm: AppVm, i: Item, done: () -> Unit) {
    val t = remember { Animatable(0f) }; val m by produceState(vm.cachedMeta(i), i.id) { value = vm.art(i) }
    LaunchedEffect(i.id) { t.animateTo(1f, tween(2_600, easing = LinearEasing)); done() }
    fun part(a: Float, b: Float) = ((t.value - a) / (b - a)).coerceIn(0f, 1f)
    val bits = remember { val r = java.util.Random(); val c = listOf(0xFFFFC93C, 0xFFFF5D6C, 0xFF8E6BFF, 0xFF4FD1C5, 0xFFFFFFFF, 0xFFFF9BD2); List(56) { Bit((-170f + r.nextFloat() * 160f) * (Math.PI.toFloat() / 180f), .35f + r.nextFloat() * .65f, Color(c[it % c.size]), r.nextFloat() * 900f - 450f, 5f + r.nextFloat() * 6f) } }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = part(0f, .07f) }.dawn(.6f).background(Color(0x73120F38)), Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val u = 1.dp.toPx(); val c = Offset(size.width / 2, size.height * .62f); val shake = part(.05f, .4f); val pop = part(.4f, .56f); val out = FastOutSlowInEasing.transform(pop); val gone = part(.5f, .62f)
            // Treme em três sustos, cada um maior que o outro, e murcha um pouco antes de abrir.
            val turn = if (shake < 1f) kotlin.math.sin(shake * 44f) * kotlin.math.abs(kotlin.math.sin(shake * 3f * Math.PI.toFloat())) * (3f + 9f * shake) else 0f
            val grow = FastOutSlowInEasing.transform(part(0f, .1f)) * (1f + .06f * shake); val w = 78 * u; val h = 58 * u
            if (pop > 0f) drawCircle(Brush.radialGradient(listOf(Color(0xCCFFF1B8), Color(0x00FFE08A)), c, (60 + 260 * out) * u), (60 + 260 * out) * u, c, alpha = 1f - part(.6f, .95f) * .55f)
            withTransform({ translate(0f, gone * gone * 150 * u); rotate(turn, Offset(c.x, c.y + h)); scale(grow, grow * (1f - .1f * part(.34f, .4f) + .1f * pop), Offset(c.x, c.y + h)) }) {
                val a = 1f - gone; val round = androidx.compose.ui.geometry.CornerRadius(9 * u)
                drawRoundRect(Color(0xFF7A4BE0), Offset(c.x - w, c.y - h + 8 * u), Size(w * 2, h * 2 - 8 * u), round, alpha = a); drawRect(Color(0xFFFFC93C), Offset(c.x - 13 * u, c.y - h + 8 * u), Size(26 * u, h * 2 - 8 * u), alpha = a)
                withTransform({ translate(out * 90 * u, -out * 170 * u); rotate(out * 58f, Offset(c.x, c.y - h)) }) { val b = 1f - part(.48f, .6f); val y = c.y - h - 14 * u
                    drawRoundRect(Color(0xFF9468F2), Offset(c.x - w - 9 * u, y), Size(w * 2 + 18 * u, 30 * u), round, alpha = b); drawRect(Color(0xFFFFD968), Offset(c.x - 13 * u, y), Size(26 * u, 30 * u), alpha = b)
                    listOf(-1f, 1f).forEach { s -> drawPath(Path().apply { moveTo(c.x, y); cubicTo(c.x + s * 16 * u, y - 40 * u, c.x + s * 58 * u, y - 34 * u, c.x + s * 42 * u, y - 8 * u); quadraticTo(c.x + s * 26 * u, y + 2 * u, c.x, y); close() }, Color(0xFFFFC93C), b) } }
            }
            val fly = part(.41f, 1f); if (fly > 0f) { val go = 1f - (1f - fly) * (1f - fly); bits.forEach { b -> val x = c.x + kotlin.math.cos(b.turn) * b.far * go * size.width * .5f; val y = c.y - 40 * u + kotlin.math.sin(b.turn) * b.far * go * size.height * .72f + fly * fly * size.height * .42f
                rotate(b.spin * fly, Offset(x, y)) { drawRect(b.color, Offset(x - b.wide * u / 2, y - b.wide * u / 4), Size(b.wide * u, b.wide * u * .55f), alpha = 1f - part(.86f, 1f)) } } }
        }
        Column(Modifier.graphicsLayer { val p = part(.43f, .62f); val s = OvershootInterp.transform(p); alpha = (p * 3f).coerceAtMost(1f); scaleX = .25f + .75f * s; scaleY = scaleX; translationY = (1f - p) * 110.dp.toPx() }, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(330.dp, 186.dp).clip(Soft).background(Brush.verticalGradient(listOf(Color(0xFF5A4FB0), Color(0xFF2A2563)))).border(3.dp, Color(0xFFFFE08A), Soft)) { Scene(m?.backdrop ?: m?.poster, i.logo, Modifier.fillMaxSize()) }
            T(i.title, 25.sp, bold = true, modifier = Modifier.padding(top = 14.dp).widthIn(max = 560.dp).graphicsLayer { alpha = part(.6f, .68f) }) }
    }
}
/** Passa um pouquinho do tamanho e volta. */
private val OvershootInterp = Easing { x -> val y = x - 1f; 1f + 2.7f * y * y * y + 1.7f * y * y }

private class Room(val stage: List<Star>, val all: List<Item>, val rows: List<RowSpec>)

@Composable fun KidsHome(vm: AppVm) {
    // A página pronta fica guardada: voltar de um desenho mostra tudo na hora, no mesmo lugar.
    val room by produceState(vm.shelves["kidhome"] as? Room, vm.revision, vm.watched) {
        val ids = vm.ids(); val d = vm.repo.dao; val all = kidItems(vm); val chs = kidChannels(vm); val heroes = heroCards(all)
        fun news(k: Int) = all.filter { it.kind == k }.sortedByDescending { it.added }.take(30)
        val movies = news(Kind.MOVIE); val shows = news(Kind.SERIES); val loved = d.favorites(ids, Kind.MOVIE) + d.favorites(ids, Kind.SERIES)
        // Palco: favoritos da criança e personagens, que se revezam a cada abertura; faltando gente, entram as novidades. A surpresa fica no meio.
        val top = (Kids.stage(loved.map { Star(it) }, heroes.map { Star(hero = it) }, vm.turn) + pictured(movies + shows).map { Star(it) }).distinctBy { it.of!!.key }.take(4)
        val picks = pictured(movies + shows).shuffled(kotlin.random.Random(vm.shuffle)).take(12)
        value = Room(if (all.isEmpty()) emptyList() else top.take(2) + Star() + top.drop(2), all, (listOf(RowSpec("Continuar assistindo", continueCards(vm, null)),
            RowSpec("Passando agora", chs.sortedBy { if (it.second != null) 0 else 1 }.take(20).map { (c, p) -> if (p != null) AirCard(c, p) else ChannelCard(c) }), RowSpec("Personagens", mixed(heroes, vm.turn)), RowSpec("Escolhidos para você", picks.map { BigCard(it) }),
            RowSpec("Meus favoritos", d.favorites(ids, Kind.LIVE).map { ChannelCard(it) } + loved.map { ItemCard(it) }), RowSpec("Filmes", movies.map { ItemCard(it) }), RowSpec("Desenhos e séries", shows.map { ItemCard(it) })) + themeRows(all)).filter { !it.cards.isNullOrEmpty() }).also { vm.shelves["kidhome"] = it }
    }
    LaunchedEffect(Unit) { if (!vm.held) vm.live.stop() }
    // Com a caixa abrindo, o controle espera; só o voltar vale, e cancela.
    var gift by remember { mutableStateOf<Item?>(null) }; var next by remember { mutableStateOf<Item?>(null) }; var asked by remember { mutableStateOf(false) }; val ctx = androidx.compose.ui.platform.LocalContext.current
    // O sorteado e a imagem dele ficam prontos antes do clique: a caixa abre lisa.
    LaunchedEffect(room?.all, asked) { if (next != null && !asked) return@LaunchedEffect; val l = room?.all ?: return@LaunchedEffect; if (l.isEmpty()) return@LaunchedEffect; if (!asked) kotlinx.coroutines.delay(1_200); next = draw(vm, l)
        next?.let { i -> val m = vm.cachedMeta(i); (m?.backdrop ?: m?.poster ?: i.logo).takeIf { it.isNotEmpty() }?.let { coil3.SingletonImageLoader.get(ctx).enqueue(coil3.request.ImageRequest.Builder(ctx).data(it).build()) } }
        if (asked) { asked = false; if (next == null) vm.message = "Não consegui sortear agora. Tente de novo." else gift = next } }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { gift != null && it.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_BACK }) { Sky {
        val r = room; if (r == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { T("Carregando…", 18.sp, C.dim) }; return@Sky }
        if (r.rows.isEmpty() && r.stage.isEmpty()) { Nothing(); return@Sky }
        val list = rememberLazyListState(); var scene by rememberSaveable { mutableStateOf<String?>(null) }; var up by remember { mutableStateOf(r.stage.isNotEmpty()) }; var edge by remember { mutableFloatStateOf(1f) }
        if (r.stage.isNotEmpty()) {
            // No palco, a cena de quem está com o foco toma a tela; descendo para as fileiras, ela escurece.
            val low by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 80 } }; val dark by animateFloatAsState(if (low) .8f else 0f, tween(350), label = "cena"); edge = dark / .8f
            Fade(scene, 600) { s -> Box(Modifier.fillMaxSize().dawn(.72f)) { if (s != null) Pic(s, Modifier.fillMaxSize()) } }
            Box(Modifier.fillMaxSize().fade(0f to Night.copy(alpha = .62f), .26f to Color.Transparent, vertical = true).fade(.45f to Color.Transparent, .8f to Night.copy(alpha = .82f), 1f to Night.copy(alpha = .95f), vertical = true))
            Box(Modifier.fillMaxSize().alpha(1f - dark / .8f).doodles())
            Box(Modifier.fillMaxSize().alpha(dark).background(Night))
        }
        // Com o foco no palco, a página fica sempre no topo; nas fileiras, a escolhida para logo abaixo do título dela.
        val rest = pivot(96.dp); val spec = remember(rest) { object : androidx.compose.foundation.gestures.BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (up) offset - containerSize else rest.calculateScrollDistance(offset, size, containerSize) } }
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec) { LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = if (PHONE) 4.dp else 26.dp, bottom = if (PHONE) 30.dp else 120.dp)) {
            item(key = "\u0000topo") { Row(Modifier.fillMaxWidth().padding(start = side(92.dp), end = side(48.dp)), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Avatar(vm.me, 46.dp); T("Oi, ${vm.me.name}!", if (PHONE) 23.sp else 28.sp, bold = true, modifier = Modifier.weight(1f)); if (!PHONE) { TimeLeft(vm); KidsMark() } } }
            if (r.stage.isNotEmpty()) item(key = "\u0000palco") { Box(Modifier.fillMaxWidth().height(if (PHONE) 250.dp else 312.dp).padding(start = if (PHONE) 0.dp else 92.dp, end = if (PHONE) 0.dp else 48.dp, bottom = 22.dp), Alignment.BottomCenter) { Row(Modifier.slide().padding(horizontal = side(0.dp)).focusRestorer().focusGroup(), Arrangement.spacedBy(14.dp)) { r.stage.forEachIndexed { i, s -> key(s.id) { StageCard(vm, s, i == 0, { up = true }, { if (next != null) gift = next else asked = true }) { scene = it } } } } } }
            itemsIndexed(r.rows, key = { _, x -> x.title }) { n, x -> Shelf(vm, x, r.stage.isEmpty() && n == 0, {}) { _, _, _ -> up = false } }
        } }
        // Nas fileiras, os cartões que saem pela esquerda somem antes de chegar aos ícones do menu.
        if (!PHONE) Box(Modifier.width(88.dp).fillMaxHeight().alpha(edge).fade(0f to Night, .75f to Night, 1f to Color.Transparent))
    }
    gift?.let { g -> androidx.activity.compose.BackHandler { gift = null }; GiftBox(vm, g) { gift = null; vm.open(Screen.Details(g)) } } }
}

/** Filmes e Séries com a mesma página do adulto: destaque no topo, cartazes que abrem com o trailer e várias fileiras, só com o que foi liberado. */
@Composable fun KidsCatalog(vm: AppVm, kind: Int) {
    @Suppress("UNCHECKED_CAST") val rows by produceState(vm.shelves["kid$kind"] as? List<RowSpec>, vm.revision, vm.watched) {
        val ids = vm.ids(); val d = vm.repo.dao; val all = kidItems(vm).filter { it.kind == kind }; val news = all.sortedByDescending { it.added }; val dice = kotlin.random.Random(vm.shuffle)
        val head = listOf(RowSpec("Continuar assistindo", continueCards(vm, kind)))
        val pics = pictured(news); val picks = pics.take(60).shuffled(dice).take(12); val more = pics.filter { it !in picks }.shuffled(kotlin.random.Random(vm.mix)).take(12)
        val themes = themeRows(all); val good = all.filter { (it.rating.toDoubleOrNull() ?: 0.0) >= 7.0 }.sortedByDescending { it.rating.toDoubleOrNull() }.take(30); val old = all.filter { (it.year ?: 9999) < 2008 }.sortedBy { it.year }.take(40)
        val loved = d.favorites(ids, kind).map { ItemCard(it) }; val cats = d.categories(ids, kind).map { c -> RowSpec(c.category, load = { vm.repo.mixed(ids, kind, c.category, 40, vm.mix).map { ItemCard(it) } + (if (c.n > 40) listOf(MoreCard(kind, c.category)) else emptyList()) }) }
        fun page(day: List<Item>) = (head + topRow0(kind, day) + RowSpec("Escolhidos para você", picks.map { BigCard(it) }) + RowSpec("Personagens", mixed(heroCards(all), vm.turn)) + RowSpec("Adicionados recentemente", news.take(30).map { ItemCard(it) }) + RowSpec("Meus favoritos", loved) +
            themes.take(2) + RowSpec("Os mais bem avaliados", if (good.size < 4) emptyList() else good.map { ItemCard(it) }) + RowSpec("Fora do comum", if (more.size < 6) emptyList() else more.map { BigCard(it) }) + themes.drop(2) + RowSpec("Clássicos", if (old.size < 4) emptyList() else old.map { ItemCard(it) }) + cats).filter { it.load != null || !it.cards.isNullOrEmpty() }.distinctBy { it.title }
        if (value == null) value = page(vm.hotSaved(kind, "day"))
        value = page(trend(vm, kind, "day")).also { vm.shelves["kid$kind"] = it }
    }
    LaunchedEffect(kind, vm.revision) { vm.loadStars(kind) }
    val spare by produceState<Item?>(null, vm.revision) { value = vm.repo.dao.recent(vm.ids(), kind, 1).firstOrNull() }
    PageScreen(vm, rows, "Ainda não tem nada aqui. Peça para um adulto escolher o que pode aparecer: Configurações, Perfis, e o seu nome.", vm.stars[kind].orEmpty(), spare)
}

@Composable private fun Nothing() = Column(Modifier.fillMaxSize().padding(start = side(100.dp), end = side(48.dp)), Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) { T("Ainda não tem nada aqui", 27.sp, bold = true); T("Peça para um adulto escolher o que pode aparecer: Configurações, Perfis, e o seu nome.", 17.sp, C.dim, lines = 3) }
@Composable internal fun TimeLeft(vm: AppVm) { if (vm.me.minutes > 0) Row(Modifier.clip(Pill).background(Night.copy(alpha = .6f)).padding(14.dp, 7.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Schedule, 17.dp); T("Faltam ${span(vm.timeLeft * 1000L)}", 14.sp, bold = true) } }

/** O tempo combinado acabou: nada mais abre até amanhã ou até um adulto dar mais um pouco. */
@Composable fun EnoughScreen(vm: AppVm) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Column(Modifier.fillMaxSize().dawn(1.08f).background(Color(0x59120F38)), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    Avatar(vm.me, 110.dp); T("Por hoje é só, ${vm.me.name}!", if (PHONE) 26.sp else 34.sp, bold = true); T("Amanhã tem mais. Que tal brincar um pouco agora?", if (PHONE) 15.sp else 18.sp)
    Buttons(Modifier.padding(top = 18.dp), 12, true) { Btn("Mais 30 minutos", Icons.Rounded.Lock, first = true, id = "mais30") { vm.moreTime(30) }; Btn("Trocar de perfil", id = "maistroca") { vm.choose() } }
} }
