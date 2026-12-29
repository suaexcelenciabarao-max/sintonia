@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.*
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi

import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.Recorder
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer


@OptIn(UnstableApi::class)
@Composable fun LiveVideo(live: LivePlayer, fit: Fit = Fit.ORIGINAL, corner: Boolean = false) = Box(Modifier.fillMaxSize()) {
    Video(live, fit)
    live.channel?.let { c -> if (isRadio(c) && !live.pictured && live.status != LivePlayer.Status.FAILED) RadioScene(c, live.status == LivePlayer.Status.PLAYING, corner) }
}
/** Só a imagem de um player que já está tocando. */
@OptIn(UnstableApi::class)
@Composable fun PlayerBox(p: androidx.media3.common.Player) = key(tv.sintonia.app.Floating.turn) { PlayerBoxView(p) }
@Composable private fun PlayerBoxView(p: androidx.media3.common.Player) = AndroidView({ PlayerView(it).apply { useController = false; isFocusable = false; setShutterBackgroundColor(0xFF0B0D12.toInt()) } }, Modifier.fillMaxSize(), onRelease = { it.player = null }) { it.player = p }
@OptIn(UnstableApi::class)
@Composable private fun Video(live: LivePlayer, fit: Fit) = key(tv.sintonia.app.Floating.turn) { VideoView(live, fit) }
@Composable private fun VideoView(live: LivePlayer, fit: Fit) = AndroidView({ ScreenView(it).apply { setKeepContentOnPlayerReset(false); setShutterBackgroundColor(0xFF0B0D12.toInt()) } },
    Modifier.fillMaxSize().clipToBounds(), onRelease = { it.player = null }) { it.fit = fit; it.player = live.player }

@Composable fun LiveScreen(vm: AppVm) {
    var cats by remember { mutableStateOf<List<Shortcut>?>(null) }
    var cat by remember { mutableStateOf(vm.liveCategory ?: FEATURED) }
    var channels by remember { mutableStateOf<List<Item>>(emptyList()) }
    var loaded by remember { mutableStateOf<String?>(null) }
    // Nulo com o foco nas categorias: aí o texto é do canal que está passando.
    var hero by remember { mutableStateOf<Hero?>(null) }
    val playing = vm.live.channel
    val now by produceState<Hero?>(null, playing?.id, vm.clock, vm.revision) { value = playing?.let { c -> heroOf(c, vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock }, vm.clock) } }
    LaunchedEffect(hero?.channel?.id) { val c = hero?.channel ?: return@LaunchedEffect; if (vm.previews && !vm.fullscreen && c.id != vm.live.channel?.id) { delay(900); vm.preview(c) } }
    var event by remember { mutableStateOf<Highlight?>(null) }; var scene by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(event) { val h = event ?: return@LaunchedEffect; if (h.topic != Topic.SPORT) { delay(150); vm.scene(h)?.let { scene = h.key to it } } }
    LaunchedEffect(vm.revision) {
        val ids = vm.ids(); val d = vm.repo.dao
        val real = d.categories(ids, Kind.LIVE)
        cats = listOf(Shortcut(FEATURED, if (vm.kids) "Passando agora" else "Em destaque")) + shortcuts(vm, ids) + real.map { Shortcut(it.category, it.category, it.n) }
        if (cats!!.none { it.key == cat }) cat = FEATURED
        // Ao abrir, volta ao último canal; na primeira vez, usa o primeiro da lista.
        if (vm.live.player == null) {
            val last = vm.lastChannel?.split("/", limit = 2)?.let { (s, r) -> s.toLongOrNull()?.takeIf { it in ids }?.let { d.item(it, Kind.LIVE, r) } }?.takeIf { !Highlights.discreet(it) }
            (last ?: real.firstOrNull()?.let { d.byCategory(ids, Kind.LIVE, it.category, 1).firstOrNull() })?.let { vm.preview(it) }
        }
    }
    LaunchedEffect(cat, vm.revision) {
        delay(120); vm.liveCategory = cat
        val ids = vm.ids()
        channels = channelsOf(vm, ids, cat)
        loaded = cat
    }
    DisposableEffect(Unit) { onDispose { if (!vm.mini && vm.stack.last() !is tv.sintonia.app.Screen.Panel) vm.live.stop() } }

    var asked by remember { mutableStateOf<Shortcut?>(null) }; val scope = rememberCoroutineScope()
    asked?.let { a -> Menu(a.label, if (a.n == 1) "1 canal" else "${a.n} canais", { asked = null }, if (virtual(a.key)) listOfNotNull<Pair<String, () -> Unit>>("Organizar favoritos e grupos" to { vm.open(tv.sintonia.app.Screen.Organize(groupOf(a.key))) }, if (a.key == RECENT) "Limpar os vistos há pouco" to { vm.clearChannels(); Unit } else null)
        else listOf<Pair<String, () -> Unit>>("Criar grupo com estes canais" to { val c = channels.takeIf { loaded == a.key }.orEmpty(); vm.newGroup(a.label) { g -> vm.setAll(g, c, true) } }, "Esconder esta categoria" to { scope.launch { vm.ids().forEach { vm.repo.dao.hide(Hidden(it, Kind.LIVE, a.key)) }; vm.changed(); vm.message = "${a.label} saiu daqui. Para trazer de volta: Configurações, Listas." }; Unit }, "Organizar favoritos e grupos" to { vm.open(tv.sintonia.app.Screen.Organize()) })) }

    // Dentro de uma categoria, Voltar leva ao começo de Canais de TV; só dali sai para o Início.
    var top by remember { mutableIntStateOf(0) }
    BackHandler(!vm.fullscreen && cat != FEATURED) { hero = null; event = null; cat = FEATURED; top++ }
    Box(Modifier.fillMaxSize()) {
        LiveVideo(vm.live, if (vm.fullscreen) vm.fitOf(playing) else Fit.ORIGINAL, corner = !vm.fullscreen)
        if (vm.fullscreen) { HouseMark(vm); Fullscreen(vm, channels) }
        else {
            Box(Modifier.fillMaxSize().fade(0f to C.ink.copy(alpha = .92f), .5f to C.ink.copy(alpha = .45f), 1f to C.ink.copy(alpha = .1f)))
            Box(Modifier.fillMaxSize().fade(.25f to Color.Transparent, .55f to C.ink.copy(alpha = .86f), 1f to C.ink, vertical = true))
            val shown = hero ?: now
            // O vídeo só aparece embaixo do nome dele. Em outro programa, ou enquanto o canal sintoniza, entra a imagem do que está em foco.
            if (hero != null && hero?.channel?.id != playing?.id || hero != null && vm.live.status != LivePlayer.Status.PLAYING) { Box(Modifier.fillMaxSize().background(C.ink)); HeroBackdrop(hero?.let { h -> scene?.takeIf { it.first == h.key }?.let { h.copy(image = it.second) } ?: h }, 415.dp, 88.dp) }
            shown?.let { h -> Column(Modifier.padding(start = 280.dp, top = 34.dp).width(if (h.game?.pair == true) 380.dp else 430.dp), Arrangement.spacedBy(9.dp)) {
                HeroText(h, Modifier)
                val go = if (h.game?.duel == true) "Ver a página do jogo" else if (h.channel != null) "Assistir em tela cheia" else if (h.game != null || h.tag == "DESTAQUE") "Ver opções e lembrete" else ""
                if (go.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.clip(Pill).background(C.text).padding(9.dp, 2.dp)) { T("OK", 11.sp, C.ink, true) }; T(go, 13.sp, bold = true) }
            } }
            StatusText(vm, Modifier.align(Alignment.TopEnd).padding(32.dp))
            // A seta para a direita não procura um vizinho: com a categoria ainda carregando não havia nenhum e o foco pulava para outro canto.
            val list = remember { FocusRequester() }; val work = rememberCoroutineScope(); var going by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
            // Só pede o foco com a lista já desenhada: pedido a uma lista recém-criada, ela às vezes ficava em branco.
            val rows = remember(cat) { androidx.compose.foundation.lazy.LazyListState() }; val drawn by rememberUpdatedState(rows)
            fun enter() { going?.cancel(); going = work.launch { repeat(250) { if (drawn.layoutInfo.visibleItemsInfo.isNotEmpty() && runCatching { list.requestFocus() }.getOrDefault(false)) return@launch; delay(80) } } }
            Row(Modifier.fillMaxSize().padding(start = 84.dp, top = 262.dp)) {
                Box(Modifier.onPreviewKeyEvent { k -> val e = k.nativeKeyEvent; val right = e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    if (e.action == KeyEvent.ACTION_DOWN) { if (!right) going?.cancel() else if (e.repeatCount == 0) enter() }; right }) { Categories(cats.orEmpty(), cat, top, { if (vm.live.channel != null) vm.live.channel?.let(vm::watch) }, { hero = null; event = null }, { if (!vm.kids) asked = it }) { cat = it } }
                Guide(vm, cat, { c -> if (loaded == c) channels else null }, list, rows, { event = it }) { hero = it }
            }
        }
    }
}

@Composable private fun StatusText(vm: AppVm, modifier: Modifier) = when (vm.live.status) {
    LivePlayer.Status.LOADING -> T("Sintonizando ${vm.live.channel?.name.orEmpty()}…", 13.sp, C.dim, modifier = modifier)
    LivePlayer.Status.FAILED -> T("${vm.live.channel?.name.orEmpty()} está fora do ar.", 13.sp, C.accent, true, modifier = modifier)
    else -> Unit
}

@Composable private fun Categories(cats: List<Shortcut>, selected: String, /** muda quando Voltar pede o começo da lista */ top: Int, /** OK na categoria: o canal que está passando em tela cheia */ full: () -> Unit, enter: () -> Unit, /** segurar OK */ more: (Shortcut) -> Unit, pick: (String) -> Unit) {
    val here = remember { FocusRequester() }
    val state = rememberLazyListState()
    LaunchedEffect(cats) { cats.indexOfFirst { it.key == selected }.takeIf { it > 3 }?.let { state.scrollToItem(it - 1) } }
    LaunchedEffect(top) { if (top > 0) { state.scrollToItem(0); repeat(20) { if (runCatching { here.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; delay(60) } } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(38.dp)) {
        LazyColumn(Modifier.width(182.dp).focusProperties { onEnter = { runCatching { here.requestFocus() } } }.focusGroup(), state, contentPadding = PaddingValues(bottom = 200.dp)) {
            items(cats, key = { it.key }) { s -> val c = s.key
                val on = c == selected
                Focusable("cat$c", { if (on) full() else pick(c) }, Modifier.width(174.dp).then(if (on) Modifier.focusRequester(here) else Modifier), first = on, bg = if (on) C.tile else Color.Transparent, onLong = if (c == FEATURED) null else ({ more(s) }), onFocus = { enter(); pick(c) }) { f ->
                    Row(Modifier.fillMaxWidth().padding(12.dp, 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { T(s.label, 15.sp, if (f) C.ink else if (on) C.text else C.dim, true, modifier = Modifier.weight(1f)); if (s.n > 0) T("${s.n}", 11.sp, if (f) C.ink else C.dim) }
                }
            }
        }
    }
}

@Composable private fun Guide(vm: AppVm, cat: String, /** nulo enquanto a categoria carrega */ load: (String) -> List<Item>?, door: FocusRequester, rows: androidx.compose.foundation.lazy.LazyListState, onEvent: (Highlight?) -> Unit, onHero: (Hero) -> Unit) {
    val open = rememberHighlightOpener(vm)
    // Lido aqui dentro: lido na tela de fora, às vezes ela não se redesenhava e a lista ficava em branco para sempre.
    val channels = load(cat)
    val topic = remember(cat) { if (virtual(cat)) null else Highlights.topic(cat) }
    // Espera os destaques antes de listar os canais: se a fileira entrasse depois, ficaria escondida acima do foco.
    // O key(cat) zera a espera a cada troca: sem ele, valiam por um instante os destaques da categoria anterior.
    val best by key(cat) { produceState<List<Highlight>?>(null, vm.highlights, vm.revision) { if (!virtual(cat) && !vm.kids) { delay(120); value = vm.repo.categoryHighlights(vm.ids(), cat, vm.highlights) } else value = emptyList() } }
    val events = remember(cat, vm.highlights, best) { when {
        cat == FEATURED -> once(vm.highlights)
        topic != null -> (best.orEmpty() + vm.highlights.filter { it.topic == topic }).distinctBy { it.title to it.start }.distinctBy { it.key }.sortedBy { if (it.channel != null) 0 else 1 }.take(16).sortedBy { it.start }
        else -> best.orEmpty()
    } }
    // Nos destaques entram também alguns canais no ar agora, no meio dos jogos e filmes.
    val air by produceState<List<Card>?>(if (cat == FEATURED && !vm.kids) null else emptyList(), cat, vm.revision) { if (cat == FEATURED && !vm.kids) { val ids = vm.ids()
        val mine = vm.repo.dao.favorites(ids, Kind.LIVE).take(4).mapNotNull { c -> vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock }?.let { AirCard(c, it) } }
        value = (mine + vm.repo.onAir(ids, 16).map { AirCard(it.first, it.second) }).distinctBy { it.id }.take(10) } }
    // O infantil não tem destaques da semana: no lugar, tudo o que passa agora e os canais que a criança marcou.
    val kid by produceState<List<Pair<String, List<Card>>>?>(null, cat, vm.revision, vm.clock / 300_000) { if (cat == FEATURED && vm.kids) { val l = kidChannels(vm); val on = l.filter { it.second != null }.map { AirCard(it.first, it.second!!) }
        value = listOf("No ar agora" to on, "Seus favoritos" to airing(vm, vm.repo.dao.favorites(vm.ids(), Kind.LIVE)), (if (on.isEmpty()) "Canais" else "Mais canais") to l.filter { it.second == null }.map { ChannelCard(it.first) }).filter { it.second.isNotEmpty() } } }
    // A lista já nasce completa: criada vazia e preenchida depois, às vezes continuava em branco.
    if (cat != FEATURED && (best == null || channels == null)) return
    key(cat) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(if (events.isEmpty()) 0.dp else 26.dp)) {
            LazyColumn(Modifier.fillMaxSize().focusRequester(door).focusRestorer().focusGroup(), rows, contentPadding = PaddingValues(start = 14.dp, bottom = 220.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (cat == FEATURED && vm.kids) items(kid.orEmpty(), key = { it.first }) { (t, l) -> EventRow(vm, t, emptyList(), open, onEvent, onHero, l) }
                else if (cat == FEATURED) {
                    if (events.isEmpty()) item(key = "espera") { T("Buscando os destaques…", 15.sp, C.dim) }
                    val now = air
                    if (now != null) {
                        val days = events.groupBy { day(it.start, vm.clock) }
                        if (now.isNotEmpty() && "Hoje" !in days) item(key = "agora") { EventRow(vm, "No ar agora", emptyList(), open, onEvent, onHero, now) }
                        days.forEach { (d, l) -> item(key = d) { EventRow(vm, d, l, open, onEvent, onHero, if (d == "Hoje") now else emptyList()) } }
                    }
                } else {
                    if (events.isNotEmpty()) item(key = "eventos") { EventRow(vm, if (cat == FAVORITES) "Destaques" else "Destaques de $cat", events, open, onEvent, onHero) }
                    items(channels.orEmpty(), key = { it.id }) { ChannelRow(vm, it, open, onHero = onHero) }
                }
            }
        }
    }
}

@Composable private fun EventRow(vm: AppVm, title: String, l: List<Highlight>, open: (Highlight) -> Unit, onEvent: (Highlight?) -> Unit, onHero: (Hero) -> Unit, /** canais no ar, um a cada dois destaques */ air: List<Card> = emptyList()) = Column {
    T(title, 14.sp, bold = true, modifier = Modifier.padding(start = 6.dp, bottom = 5.dp))
    val mix = remember(l, air) { val a = air.iterator(); l.flatMapIndexed { n, h -> listOf<Card>(EventCard(h)) + if (n % 2 == 1 && a.hasNext()) listOf(a.next()) else emptyList() } + a.asSequence().toList() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(6.dp)) {
        LazyRow(Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(start = 6.dp, top = 3.dp, end = 48.dp, bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(mix, key = { it.id }) { c -> CardView(vm, c, "ev", false, open) { onEvent((c as? EventCard)?.h); onHero(it) } }
        }
    }
}

@Composable fun ChannelRow(vm: AppVm, c: Item, open: (Highlight) -> Unit, first: Boolean = false, /** o que o OK faz; na multitela, escolhe o canal */ pick: ((Item) -> Unit)? = null, onHero: (Hero) -> Unit) {
    val guide by produceState<List<Programme>?>(null, c.id, vm.revision, vm.clock) { value = vm.guide(c).filter { it.stop > vm.clock } }
    val now = guide?.firstOrNull()?.takeIf { it.start <= vm.clock }
    val next = guide.orEmpty().filter { it.start > vm.clock }.take(8)
    val playing = vm.live.channel?.id == c.id; val saved by vm.recordings.collectAsState()
    Row(Modifier.height(60.dp), Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(96.dp, 60.dp).glass()) {
            PicOrName(c.logo, c.name, Modifier.fillMaxSize(), ContentScale.Fit, 9.dp, 11.sp, isRadio(c))
            if (playing) Box(Modifier.align(Alignment.CenterStart).size(3.dp, 30.dp).clip(Pill).background(C.accent))
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(0.dp)) {
            LazyRow(Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(end = 48.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                item(key = "agora") {
                    Focusable("ch${c.id}", { pick?.invoke(c) ?: vm.watch(c) }, Modifier.size(296.dp, 60.dp), shape = Soft, first = first, bg = C.tile, onLong = { vm.favor(c) }, onFocus = { onHero(heroOf(c, now, vm.clock)) }) { f ->
                        val ink = if (f) C.ink else C.text
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            if (!now?.icon.isNullOrEmpty()) Pic(now!!.icon, Modifier.size(86.dp, 60.dp))
                            Column(Modifier.padding(horizontal = 12.dp).weight(1f), Arrangement.spacedBy(7.dp)) {
                                T(now?.title ?: c.name, 14.sp, ink, true)
                                if (now != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                                    T("${span(now.stop - vm.clock)} restantes", 11.sp, ink); Bar((vm.clock - now.start).toFloat() / (now.stop - now.start), Modifier.weight(1f), ink)
                                } else if (guide != null) T("Sem programação", 11.sp, ink.copy(alpha = .7f))
                            }
                        }
                    }
                }
                items(next, key = { it.start }) { p ->
                    Focusable("ch${c.id}p${p.start}", { if (pick != null) pick(c) else if (vm.kids) vm.watch(c) else open(Highlight("p${c.sourceId}/${c.rid}/${p.start}", Topic.SHOW, p.title, c.name, p.start, p.stop, emptyList(), c)) }, Modifier.size(188.dp, 60.dp), shape = Soft, bg = C.tileSoft, onFocus = { onHero(heroOf(c, p, vm.clock)) }) { f ->
                        val ink = if (f) C.ink else C.text
                        Column(Modifier.padding(12.dp, 10.dp), Arrangement.spacedBy(5.dp)) { T(p.title, 14.sp, ink, true); Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { T(hour(p.start), 11.sp, ink)
                            if (vm.taping(c, p.start, p.stop, saved) != null) { Box(Modifier.size(7.dp).clip(Pill).background(Red)); T("Vai gravar", 11.sp, ink, true) } } }
                    }
                }
            }
        }
    }
}

/** Esquerda/direita troca de canal, baixo abre a barra, OK ou cima abre o guia por cima da imagem, Voltar vai para a grade completa. */
@Composable private fun BoxScope.Fullscreen(vm: AppVm, listed: List<Item>) {
    val req = remember { FocusRequester() }
    var banner by remember { mutableStateOf(true) }; var guide by remember { mutableStateOf(false) }; var bar by remember { mutableStateOf(false) }; var touch by remember { mutableIntStateOf(0) }; var tracks by remember { mutableStateOf(false) }
    var past by remember { mutableStateOf(false) }; var rec by remember { mutableStateOf(false) }
    /** o que a faixa mostrava por último: na saída ela some inteira, sem trocar de conteúdo no meio */
    val full = remember { booleanArrayOf(false) }
    // OK apertado aqui dentro (o de quem ainda segura o botão que abriu o canal não conta) e se ele já virou "canal anterior".
    val press = remember { booleanArrayOf(false, false, false) }
    fun shut() { bar = false; banner = false }
    val c = vm.live.channel
    val openEvent = rememberHighlightOpener(vm)
    // Quem veio de um destaque ou da pesquisa navega pelos canais da mesma categoria.
    val every by produceState(listed, c?.category, listed) { value = if (c == null || listed.any { it.id == c.id }) listed else vm.repo.dao.byCategory(vm.ids(), Kind.LIVE, c.category, 2000) }
    // Os protegidos por PIN ficam fora do sobe e desce de canais.
    val zap = remember(every, vm.parents.open) { every.filter { it.id == c?.id || !vm.parents.locks(it) } }
    LaunchedEffect(bar, touch) { if (bar) { delay(20_000); shut() } }
    LaunchedEffect(guide, tracks, bar, past, rec) { if (!guide && !tracks && !bar && !past && !rec) runCatching { req.requestFocus() } }
    LaunchedEffect(c?.id, banner) { if (banner) { delay(5_000); banner = false } }
    LaunchedEffect(c?.id) { banner = true }
    fun move(d: Int) { val i = zap.indexOfFirst { it.id == c?.id }; if (zap.isNotEmpty()) vm.watch(zap[Math.floorMod(i + d, zap.size)]) }
    /** a seta para cima abriu o cartão com a identificação do filme */
    var card by remember { mutableStateOf(false) }
    BackHandler { if (past) past = false else if (card) card = false else if (tracks) tracks = false else if (bar) shut() else if (guide) guide = false else if (vm.live.shifted) vm.live.live() else if (vm.guest) vm.back() else vm.fullscreen = false }
    // O programa de agora também está em Filmes ou Séries da lista: um aviso pequeno em cima, e a seta para cima abre a ficha.
    val airing by produceState<Programme?>(null, c?.id, vm.clock, vm.revision) { value = c?.let { x -> vm.guide(x).firstOrNull { it.start <= vm.clock && it.stop > vm.clock } } }
    val same by produceState<Item?>(null, airing?.title, airing?.start) { value = null; val t = airing ?: return@produceState; value = vm.repo.twinOf(vm.ids(), t) }
    // Passando um jogo, a seta para cima abre o placar e as estatísticas dele. Vai junto o canal, para o jogo do anterior não valer no seguinte.
    val match by produceState<Pair<Long, Highlight>?>(null, c?.id, airing?.title, airing?.start, vm.clock, vm.agendas, vm.allGames) { value = c?.let { x -> vm.gameOn(x, airing)?.let { x.id to it } } }
    val game = match?.takeIf { it.first == c?.id }?.second; val twin = same.takeIf { game == null }
    var tip by remember { mutableStateOf(false) }
    LaunchedEffect(twin?.id, game?.key) { tip = false; if (twin != null || game != null) { tip = true; delay(5_000); tip = false } }
    LaunchedEffect(card) { if (card) { delay(15_000); card = false } }; LaunchedEffect(c?.id, twin?.id) { card = false }
    val clear = tip && !card && !guide && !tracks && !bar && !past; val shownTwin = twin?.takeIf { clear }; val shownGame = game?.takeIf { clear }
    Box(Modifier.fillMaxSize().focusRequester(req).onPreviewKeyEvent { k ->
        val e = k.nativeKeyEvent; val down = e.action == KeyEvent.ACTION_DOWN
        if (guide || tracks || bar || past) return@onPreviewKeyEvent false
        // Fora do ao vivo, as setas andam no tempo e o OK pausa. As teclas de mídia valem sempre.
        when (e.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { if (down && e.repeatCount == 0) vm.pauseLive(); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (down && !vm.live.held) vm.pauseLive(); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { if (down && vm.live.held) vm.pauseLive(); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down && e.repeatCount == 0) vm.hop(-30_000); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down && e.repeatCount == 0) vm.hop(30_000); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_MEDIA_RECORD -> { if (down && e.repeatCount == 0 && !vm.kids) rec = true; return@onPreviewKeyEvent true }
        }
        // Gravando um trecho para o celular: o OK termina.
        val cut = vm.snip; if (cut != null && !card && Recorder.of(c)?.rec?.id == cut && (e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER)) { if (down && e.repeatCount == 0) press[2] = true else if (!down && press[2]) { press[2] = false; vm.endSnip(cut) }; return@onPreviewKeyEvent true }
        if (vm.live.shifted && !card) when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down && e.repeatCount == 0) vm.hop(-30_000); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down && e.repeatCount == 0) vm.hop(30_000); return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (down && e.repeatCount == 0) press[0] = true else if (!down && press[0]) { press[0] = false; vm.pauseLive() }; return@onPreviewKeyEvent true }
        }
        val film = twin
        if (card && film != null) when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP -> { if (down && e.repeatCount == 0) press[2] = true else if (!down && press[2]) { press[2] = false; card = false; vm.open(tv.sintonia.app.Screen.Details(film)) }; return@onPreviewKeyEvent true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (!down) card = false; return@onPreviewKeyEvent true }
        }
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (down && e.repeatCount == 0) move(-1); true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_CHANNEL_UP -> { if (down && e.repeatCount == 0) move(1); true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (down) { if (e.repeatCount == 0) { press[0] = true; press[1] = false } else if (press[0] && !press[1] && e.repeatCount >= 5) { press[1] = true; vm.swapChannel() } }
                else if (press[1]) { press[0] = false; press[1] = false } else { press[0] = false; if (vm.live.status == LivePlayer.Status.FAILED) vm.live.again() else { banner = false; guide = true } }; true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (!down) { banner = false; bar = true }; true }
            KeyEvent.KEYCODE_DPAD_UP -> { if (!down) { if (game != null) vm.stats(game) else if (shownTwin != null) vm.open(tv.sintonia.app.Screen.Details(shownTwin)) else if (film != null) { banner = false; card = true } else { banner = false; guide = true } }; true }
            else -> false
        }
    }.focusable())
    /** já mostrou imagem: então o sinal se perdeu, e não que nunca abriu */ var seen by remember(c?.id) { mutableStateOf(false) }; LaunchedEffect(c?.id, vm.live.pictured) { if (vm.live.pictured) seen = true }
    val opening = vm.live.status == LivePlayer.Status.LOADING && !vm.live.pictured && c != null && !isRadio(c)
    if (opening) Static()
    if (vm.live.status == LivePlayer.Status.FAILED) {
        val why by produceState<Verdict?>(null, c?.id) { value = null; c?.let { value = vm.blame(it) } }
        OffAir(if (why?.blame == Blame.NET) "SEM SINAL" else if (seen) "SINAL PERDIDO" else "FORA DO AR", why?.title ?: "Não consegui abrir este canal", why?.text.orEmpty(), c?.name.orEmpty(), "OK tenta de novo. Esquerda ou direita troca de canal.")
    }
    val slow by produceState(false, vm.live.status, c?.id) { value = false; if (vm.live.status == LivePlayer.Status.LOADING) { delay(4_000); value = true } }
    if (!bar && !guide && !past) PastBar(vm)
    if (Recorder.of(c) != null && !guide && !past) Row(Modifier.align(Alignment.TopEnd).padding(32.dp, if (vm.message != null) 78.dp else 24.dp).clip(Pill).background(Color(0xD91C212B)).padding(11.dp, 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.size(9.dp).clip(Pill).background(Red)); val l = Recorder.of(c); if (l == null || l.rec.id != vm.snip) T("Gravando", 12.sp, bold = true) else {
        val s by produceState(0L, l) { while (true) { value = (System.currentTimeMillis() - l.since) / 1000; delay(500) } }; T("Gravando trecho  %d:%02d".format(s / 60, s % 60), 14.sp, bold = true); T("OK termina e envia", 13.sp, C.dim) } }
    // Só aparece se o canal demorar um pouco: numa troca rápida, a logo piscaria à toa.
    val waits by produceState(false, opening, c?.id) { value = false; if (opening) { delay(1_200); value = true } }
    if (opening) { if (waits && !bar && !guide) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Tuning(); T(c?.name.orEmpty(), 16.sp, bold = true); if (slow) T("O canal está demorando a responder.", 14.sp, C.dim) } }
    else if (slow && !bar && !guide) Column(Modifier.align(Alignment.Center).clip(Round).background(Color(0xB30B0D12)).padding(24.dp, 14.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        T(if (vm.live.restarting || vm.live.pictured) "O sinal de ${c?.name.orEmpty()} caiu" else "Sintonizando ${c?.name.orEmpty()}…", 19.sp, bold = true); T(if (vm.live.restarting) "Reiniciando o canal…" else if (vm.live.pictured) "Esperando o canal voltar…" else "O canal está demorando a responder.", 14.sp, C.dim)
    }
    // O que o aviso mostrava por último: na saída ele some inteiro.
    val lastTip = remember { arrayOf("", "") }; if (shownTwin != null) { lastTip[0] = "Assista em ${if (shownTwin.kind == Kind.SERIES) "Séries" else "Filmes"}:"; lastTip[1] = shownTwin.title } else if (shownGame != null) { lastTip[0] = "Estatísticas:"; lastTip[1] = shownGame.title }
    AnimatedVisibility(shownTwin != null || shownGame != null, Modifier.align(Alignment.TopCenter).padding(top = 16.dp), enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it }, exit = fadeOut(tween(260))) {
        Row(Modifier.widthIn(max = 340.dp).clip(Pill).background(Color(0xD91C212B)).padding(start = 4.dp, top = 3.dp, end = 11.dp, bottom = 3.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Box(Modifier.size(15.dp).clip(Pill).background(C.text), Alignment.Center) { Ico(Icons.Rounded.KeyboardArrowUp, 13.dp, C.ink) }
            T(lastTip[0], 10.sp, C.dim); T(lastTip[1], 10.sp, bold = true)
        }
    }
    AnimatedVisibility(card && twin != null, Modifier.align(Alignment.TopStart).padding(48.dp, 36.dp), enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { -it / 4 }, exit = fadeOut(tween(260))) { lastFilm(twin)?.let { FilmCard(vm, it) } }
    val up = (banner || bar) && !guide && !tracks && c != null; if (up) full[0] = bar; val whole = full[0]
    AnimatedVisibility(up, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 5 }, exit = fadeOut(tween(260)) + slideOutVertically(tween(300)) { it / 3 }) {
        if (c == null) return@AnimatedVisibility
        val g by produceState<List<Programme>>(emptyList(), c.id, vm.clock) { value = vm.guide(c).filter { it.stop > vm.clock } }
        val now = g.firstOrNull()?.takeIf { it.start <= vm.clock }; val next = g.firstOrNull { it.start > vm.clock }
        Column(Modifier.fillMaxWidth().fade(0f to Color.Transparent, .5f to C.ink.copy(alpha = .9f), vertical = true).padding(top = 60.dp, bottom = if (whole) 26.dp else 12.dp).onPreviewKeyEvent { touch++; false }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Box(Modifier.size(120.dp, 74.dp).clip(Round).background(C.tile)) { PicOrName(c.logo, c.name, Modifier.fillMaxSize(), ContentScale.Fit, 10.dp, radio = isRadio(c)) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    T((zap.indexOfFirst { it.id == c.id }.takeIf { it >= 0 }?.let { "${it + 1}  " } ?: "") + c.name + if (vm.live.status == LivePlayer.Status.LOADING) " · sintonizando…" else "", 13.sp, C.dim, true)
                    if (whole) quality(vm.live).forEach { Box(Modifier.clip(Round).background(C.tile).padding(7.dp, 2.dp)) { T(it, 11.sp, bold = true) } }
                }
                T(now?.title ?: if (isRadio(c)) c.name else "Sem programação para este canal", 22.sp, bold = true)
                if (now != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { T("${hour(now.start)} às ${hour(now.stop)}", 13.sp); Bar((vm.clock - now.start).toFloat() / (now.stop - now.start), Modifier.width(260.dp), C.accent) }
            }
            if (next != null) Column(Modifier.width(230.dp), Arrangement.spacedBy(4.dp)) { T("A seguir, ${hour(next.start)}", 13.sp, C.dim); T(next.title, 16.sp, bold = true, lines = 2) }
        }
        if (!whole) DownHint("Guia, favoritar e mais" + (vm.previous?.takeIf { it.id != c.id }?.let { "   ·   Segure OK para voltar a ${plainName(it.name)}" } ?: ""), Modifier.align(Alignment.CenterHorizontally))
        if (whole) QuickBar(vm, c, game, { shut(); guide = true }, { shut(); tracks = true }, { shut(); past = true }, { shut(); rec = true }, { shut(); vm.pauseLive() }) { bar = false; banner = true }
        }
    }
    if (guide && c != null && zap.any { it.id == c.id }) CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        var hero by remember { mutableStateOf<Hero?>(null) }
        Box(Modifier.fillMaxSize().fade(.15f to C.ink.copy(alpha = .25f), .5f to C.ink.copy(alpha = .9f), 1f to C.ink, vertical = true))
        hero?.let { HeroText(it, Modifier.padding(start = 48.dp, top = 96.dp).width(520.dp), 2) }
        Row(Modifier.fillMaxSize().padding(start = 34.dp, top = 262.dp)) {
            val at = zap.indexOfFirst { it.id == c.id }
            CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(0.dp)) {
                LazyColumn(Modifier.fillMaxSize().focusGroup(), rememberLazyListState(at), contentPadding = PaddingValues(start = 14.dp, bottom = 220.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(zap, key = { it.id }) { x -> Box(Modifier.onPreviewKeyEvent { k -> if (k.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER && k.nativeKeyEvent.action == KeyEvent.ACTION_UP) guide = false; false }) { ChannelRow(vm, x, openEvent, x.id == c.id, onHero = { hero = it }) } }
                }
            }
        }
    }
    if (past && c != null) PastPanel(vm, c) { past = false }
    if (rec && c != null) RecordMenu(vm, c, airing) { rec = false }
    if (tracks) vm.live.player?.let { p -> CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        LazyColumn(Modifier.fillMaxHeight().width(500.dp).background(C.ink.copy(alpha = .9f)), contentPadding = PaddingValues(48.dp, 36.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { T("Áudio", 22.sp, bold = true) }; item { TrackList(p, androidx.media3.common.C.TRACK_TYPE_AUDIO) {} }
            item { T("Legendas", 22.sp, bold = true) }; item { TrackList(p, androidx.media3.common.C.TRACK_TYPE_TEXT) {} }
        }
    } }
}

/** Durante a saída da animação o filme pode já ter mudado: mostra o último. */
@Composable private fun lastFilm(t: Item?): Item? { val l = remember { arrayOfNulls<Item>(1) }; if (t != null) l[0] = t; return l[0] }

/** O filme ou a série que está passando no canal, com a ficha que a lista tem. */
@Composable private fun FilmCard(vm: AppVm, t: Item) {
    val m by produceState(vm.cachedMeta(t), t.id) { value = try { vm.art(t) } catch (e: java.io.IOException) { null } catch (e: UserError) { null } }
    Row(Modifier.width(560.dp).clip(Soft).background(Color(0xF01C212B)).padding(16.dp), Arrangement.spacedBy(16.dp)) {
        PicOrName(m?.poster ?: t.logo, t.title, Modifier.size(100.dp, 150.dp).clip(Round))
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            T("Passando agora", 12.sp, C.accent, true); T(m?.title ?: t.title, 20.sp, bold = true, lines = 2)
            T(listOf(m?.year?.ifEmpty { null } ?: t.year?.toString().orEmpty(), m?.genres.orEmpty(), m?.imdbRating?.takeIf { it > 0 }?.let { "IMDb %.1f".format(it) }.orEmpty()).filter { it.isNotEmpty() }.joinToString("  ·  "), 12.sp, C.dim)
            m?.overview?.takeIf { it.isNotEmpty() }?.let { T(it, 13.sp, lines = 3) }
            Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Box(Modifier.clip(Pill).background(C.text).padding(9.dp, 2.dp)) { T("OK", 11.sp, C.ink, true) }; T("Ver desde o começo, em ${if (t.kind == Kind.SERIES) "Séries" else "Filmes"}", 12.sp, bold = true) }
        }
    }
}

@OptIn(UnstableApi::class)
private fun quality(live: LivePlayer): List<String> {
    val v = live.player?.videoFormat; val a = live.player?.audioFormat
    return listOfNotNull(v?.height?.takeIf { it > 0 }?.let { if (it >= 2160) "4K" else if (it >= 1080) "FHD" else if (it >= 720) "HD" else "SD" }, v?.frameRate?.takeIf { it > 0 }?.let { "${Math.round(it)} FPS" }, a?.let { channels(it.channelCount) }?.ifEmpty { null })
}

/** Avisa quem nunca usou que há mais coisas embaixo. */
@Composable private fun DownHint(text: String, modifier: Modifier) {
    val y = if (LocalLite.current) remember { mutableFloatStateOf(0f) } else androidx.compose.animation.core.rememberInfiniteTransition(label = "dica").let { val v = it.animateFloat(0f, 1f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "sobe e desce"); v }
    Row(modifier.padding(top = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Box(Modifier.graphicsLayer { translationY = y.value * 3.dp.toPx() }) { Ico(Icons.Rounded.KeyboardArrowDown, 18.dp) }
        T(text, 12.sp, C.dim)
    }
}

/** Timer para dormir. [end]: a opção de parar quando acabar o que está passando. */
@Composable fun SleepMenu(vm: AppVm, end: String?, atEnd: () -> Unit, close: () -> Unit) {
    fun done(t: String) { vm.message = t }
    val set = vm.sleepAt?.let { "Vai desligar às ${hour(it)}" } ?: if (vm.sleepEnd) "Vai desligar no fim" else "Um minuto antes eu pergunto se você ainda está aí"
    Menu("Timer para dormir", set, close, listOfNotNull(if (vm.sleepAt == null && !vm.sleepEnd) null else "Cancelar o timer" to { vm.noSleep(); done("Timer cancelado.") }) +
        listOf(30, 60, 90).map { m -> "Em $m minutos" to { vm.sleepIn(m * 60_000L); done("Combinado: paro tudo às ${hour(System.currentTimeMillis() + m * 60_000L)}.") } } + listOfNotNull(end?.let { it to { atEnd(); done("Combinado: paro quando acabar.") } }), "Voltar")
}

/** Barra que sobe com a seta para baixo: atalhos e os últimos canais assistidos. */
@Composable private fun QuickBar(vm: AppVm, c: Item, /** o jogo que está passando */ game: Highlight?, guide: () -> Unit, tracks: () -> Unit, past: () -> Unit, rec: () -> Unit, pause: () -> Unit, /** escolheu um canal */ chosen: () -> Unit) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }, LocalBringIntoViewSpec provides pivot(48.dp)) {
    val fav by produceState(false, c.id, vm.revision) { value = vm.repo.dao.isFavorite(c.sourceId, c.kind, c.rid) }
    val recent by produceState<List<Pair<Item, Programme?>>>(emptyList(), vm.watched) { value = vm.repo.seen(vm.ids(), Kind.LIVE).map { it.first }.filter { it.id != c.id }.take(12).map { i -> i to vm.guide(i).firstOrNull { it.start <= vm.clock && it.stop > vm.clock } } }
    val alike by produceState<List<Pair<Item, Programme?>>>(emptyList(), c.id) { value = vm.similarChannels(c) }
    @Composable fun act(id: String, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, first: Boolean = false, go: () -> Unit) = Focusable("b$id", go, Modifier.size(104.dp, 80.dp), first = first, bg = C.tileSoft) { f ->
        Column(Modifier.fillMaxSize().padding(6.dp), Arrangement.spacedBy(7.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Ico(icon, 24.dp, if (f) C.ink else C.text); T(label, 12.sp, if (f) C.ink else C.text, true) }
    }
    var sleepy by remember { mutableStateOf(false) }
    if (sleepy) { val now by produceState<Programme?>(null, c.id) { value = vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock } }
        SleepMenu(vm, now?.let { "Quando o programa acabar, às ${hour(it.stop)}" }, { now?.let { vm.sleepIn(it.stop - System.currentTimeMillis()) } }) { sleepy = false } }
    var asking by remember { mutableStateOf<Item?>(null) }
    asking?.let { i -> Menu(i.name, "No seu histórico de canais", { asking = null }, listOf("Apagar do histórico" to { vm.dropChannel(i); Unit }, "Assistir agora" to { vm.watch(i); chosen() }, "Apagar todo o histórico de canais" to { vm.clearChannels(); Unit })) }
    @Composable fun tile(id: String, i: Item, p: Programme?, past: Boolean = false) = Focusable(id, { vm.watch(i); chosen() }, Modifier.size(126.dp, 80.dp), shape = Soft, bg = C.tileSoft, ring = true, onLong = if (past) ({ asking = i }) else null) {
        PicOrName(i.logo, i.name, Modifier.fillMaxWidth().height(52.dp), ContentScale.Fit, 8.dp, 12.sp, isRadio(i))
        T(p?.title ?: "Sem informação", 11.sp, if (p != null) C.text else C.dim, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp, 9.dp))
        if (p != null) Bar((vm.clock - p.start).toFloat() / (p.stop - p.start), Modifier.align(Alignment.BottomStart).fillMaxWidth(), C.accent)
    }
    // Os parecidos só abrem na segunda seta para baixo; até lá, uma setinha avisa que eles existem.
    var more by remember { mutableStateOf(false) }; val near = remember { FocusRequester() }
    LaunchedEffect(more) { if (more) repeat(10) { withFrameNanos { }; if (runCatching { near.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    Column {
    LazyRow(Modifier.padding(top = 18.dp).onFocusChanged { if (it.hasFocus) more = false }.onPreviewKeyEvent { k -> (alike.isNotEmpty() && !more && k.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN).also { if (it && k.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) more = true } }.focusGroup(), contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { act("guia", Icons.Rounded.CalendarViewDay, "Guia de TV", true, guide) }
        if (game != null && !vm.kids) item { act("painel", Icons.Rounded.ViewSidebar, "Painel do jogo") { vm.panel(game, c) } }
        item { act("fav", if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Favorito" else "Favoritar") { vm.toggleFavorite(c) } }
        if (!vm.kids) { item { act("mini", Icons.Rounded.PictureInPictureAlt, "Janelinha") { vm.shrink() } }
        item { act("multi", Icons.Rounded.GridView, "Multitela") { vm.open(tv.sintonia.app.Screen.Multi) } } }
        item { act("pausa", if (vm.live.held) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, if (vm.live.held) "Continuar" else "Pausar", go = pause) }
        item { act("tempo", Icons.Rounded.Replay, "Voltar no tempo", go = past) }
        if (vm.live.shifted) item { act("aovivo", Icons.Rounded.SkipNext, "Ao vivo") { vm.live.live(); chosen() } }
        if (!vm.kids) item { act("gravar", Icons.Rounded.FiberManualRecord, if (Recorder.of(c) != null) "Gravando" else "Gravar", go = rec) }
        item { act("volta", Icons.Rounded.SwapHoriz, "Canal anterior") { vm.swapChannel(); chosen() } }
        item { act("dormir", Icons.Rounded.Bedtime, vm.sleepAt?.let { "Às ${hour(it)}" } ?: "Dormir") { sleepy = true } }
        item { act("som", Icons.Rounded.ClosedCaption, "Áudio", go = tracks) }
        item { val f = vm.fitOf(c); act("tela", Icons.Rounded.AspectRatio, if (f == Fit.ORIGINAL) "Imagem" else f.short) { val n = f.next(); vm.setFit(c, n); vm.message = "Imagem: ${n.label}." } }
        if (!vm.kids) item { act("hist", Icons.Rounded.History, "Histórico") { vm.shrink(tv.sintonia.app.Screen.Mine) } }
        items(recent, key = { it.first.id }) { (i, p) -> tile("r${i.id}", i, p, true) }
        if (recent.isNotEmpty()) item { act("limpar", Icons.Rounded.Delete, "Limpar") { vm.clearChannels() } }
    }
    if (alike.isNotEmpty() && !more) DownHint("Parecidos com este canal", Modifier.align(Alignment.CenterHorizontally))
    AnimatedVisibility(alike.isNotEmpty() && more, enter = expandVertically(tween(240)) + fadeIn(tween(240)), exit = shrinkVertically(tween(200)) + fadeOut(tween(160))) { Column {
        T("Parecidos com este canal", 14.sp, bold = true, modifier = Modifier.padding(start = 48.dp, top = 12.dp, bottom = 8.dp))
        LazyRow(Modifier.focusRequester(near).focusRestorer().focusGroup(), contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(alike, key = { it.first.id }) { (i, p) -> tile("p${i.id}", i, p) } }
    } }
    }
}
