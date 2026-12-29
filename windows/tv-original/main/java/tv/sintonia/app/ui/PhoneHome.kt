package tv.sintonia.app.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

/** Rolagem de uma página em que a primeira fileira, [head], pode chegar depois das outras: ela entraria escondida, acima; quem está no topo continua no topo. */
@Composable internal fun topList(head: Any?): LazyListState { val list = rememberLazyListState(); fun top() = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
    var high by remember { mutableStateOf(top()) }
    LaunchedEffect(list) { snapshotFlow { list.isScrollInProgress }.collect { if (!it) high = top() } }
    LaunchedEffect(head) { if (high) list.scrollToItem(0) }
    return list }

/** Uma página de fileiras: os destaques no alto, que passam com o dedo, e as fileiras embaixo. */
@Composable internal fun PhonePage(vm: AppVm, rows: List<RowSpec>?, empty: String, stars: List<Item>) {
    val open = rememberHighlightOpener(vm, direct = true)
    if (rows.orEmpty().any { r -> r.cards.orEmpty().any { it is EventCard } }) Every(Unit) { vm.refreshScores(); 60_000 }
    LaunchedEffect(Unit) { if (!vm.held) vm.live.stop() }
    if (rows == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { T("Carregando…", 16.sp, C.dim) }; return }
    if (rows.isEmpty()) { Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) { T(empty, 16.sp, C.dim, lines = 5) }; return }
    val list = topList(if (stars.isNotEmpty()) "" else rows[0].title)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (stars.isNotEmpty()) item(key = "\u0000destaque") { Stars(vm, stars) }
        itemsIndexed(rows, key = { _, r -> r.title }) { _, r -> Shelf(vm, r, false, open) { _, _, _ -> } }
    }
}

@Composable private fun Stars(vm: AppVm, l: List<Item>) { val state = rememberPagerState { l.size }
    if (vm.moves && l.size > 1) LaunchedEffect(state.settledPage, state.isScrollInProgress) { if (!state.isScrollInProgress) { delay(8_000); state.animateScrollToPage((state.settledPage + 1) % l.size) } }
    Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        HorizontalPager(state, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp), pageSpacing = 10.dp, key = { l[it].key }) { n -> val i = l[n]; val m by produceState(vm.cachedMeta(i), i.id, vm.revision) { value = vm.art(i) }
            Focusable("estrela${i.id}", { vm.open(Screen.Details(i)) }, Modifier.fillMaxWidth().heightIn(max = 330.dp).aspectRatio(1.28f), shape = Soft, bg = C.tile, onLong = { vm.favor(i) }) {
                Backdrop(m?.backdrop, if (m == null) null else i.logo, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().scale(1.02f).fade(.3f to Color.Transparent, .75f to Color(0xC70B0D12), 1f to Color(0xF20B0D12), vertical = true))
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), Arrangement.spacedBy(9.dp), Alignment.CenterHorizontally) { TitleArt(m?.logo, m?.title ?: i.title, Modifier.size(210.dp, 74.dp), 25.sp, center = true)
                    T(listOf(m?.year.orEmpty(), m?.genres?.ifEmpty { null }?.let(::dots) ?: i.category).filter { it.isNotEmpty() }.joinToString("  •  "), 12.sp, C.text, true)
                    val go = rememberCoroutineScope(); Focusable("ja${i.id}", { if (i.kind == Kind.SERIES) vm.open(Screen.Details(i)) else go.launch { val p = vm.repo.dao.progressOf(i.sourceId, i.kind, i.rid).firstOrNull(); vm.playMovie(i, p?.position ?: 0) } }, shape = Pill, bg = C.text) { Row(Modifier.padding(20.dp, 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.PlayArrow, 19.dp, C.ink); T(if (i.kind == Kind.SERIES) "Ver episódios" else "Assistir", 14.sp, C.ink, true) } } }
            } }
        if (l.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { repeat(l.size) { Box(Modifier.size(if (it == state.currentPage) 18.dp else 6.dp, 6.dp).clip(Pill).background(if (it == state.currentPage) C.text else C.text.copy(alpha = .35f))) } }
    }
}

/** Cartão largo com a cena e o nome desenhado: no celular fica no lugar dos cartões que crescem com o foco. */
@Composable internal fun WideTile(vm: AppVm, i: Item, id: String) { val m by produceState(vm.cachedMeta(i), i.id) { value = vm.art(i) }
    Focusable(id, { vm.open(Screen.Details(i)) }, Modifier.size(240.dp, 135.dp), shape = Soft, bg = C.tile, onLong = { vm.favor(i) }) {
        Backdrop(m?.backdrop, if (m == null) null else i.logo, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().scale(1.02f).fade(.35f to Color.Transparent, 1f to Color(0xEB0B0D12), vertical = true))
        Column(Modifier.align(Alignment.BottomStart).padding(12.dp, 10.dp), Arrangement.spacedBy(4.dp)) { TitleArt(m?.logo, m?.title ?: i.title, Modifier.size(140.dp, 44.dp), 17.sp); T(m?.genres?.ifEmpty { null }?.let(::dots) ?: i.category, 11.sp, C.dim) }
        if (i.kind == Kind.SERIES) Tag("SÉRIE", modifier = Modifier.padding(8.dp)) }
}

/** Tudo de uma categoria, carregando mais conforme a pessoa desce. */
@Composable internal fun PhoneGrid(vm: AppVm, s: Screen.Grid) {
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }; var page by rememberSaveable { mutableIntStateOf(1) }; val state = rememberLazyGridState()
    LaunchedEffect(page, vm.revision) { items = if (s.words.isNotEmpty()) heroItems(kidItems(vm), s.words) else vm.repo.dao.byCategories(vm.ids(), s.kind, s.cats, page * 120) }
    val near by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > items.size - 24 } }
    LaunchedEffect(near, items.size) { if (near && s.words.isEmpty() && items.size == page * 120) page++ }
    LazyVerticalGrid(GridCells.Adaptive(102.dp), Modifier.fillMaxSize(), state, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "\u0000nome", span = { GridItemSpan(maxLineSpan) }) { T(s.category, 23.sp, bold = true, lines = 2) }
        items(items, key = { it.key }) { Cover(vm, it, "", false) {} }
    }
}

/** A ficha no celular. Quem busca tudo é a DetailsScreen; aqui só se desenha. */
@Composable internal fun PhoneSheet(vm: AppVm, item: Item, meta: Meta?, title: String, all: List<Episode>, eps: List<Episode>?, at: Episode?, last: Progress?, resume: Boolean, seasons: List<Int>, shown: Int?, pick: (Int) -> Unit, progress: List<Progress>, done: Set<Pair<Int, Int>>, fav: Boolean, twin: Item?, trailer: String?, alike: List<Item>, start: () -> Unit) {
    val series = item.kind == Kind.SERIES; var more by remember { mutableStateOf(false) }; var full by remember { mutableStateOf(false) }; val seen = (0 to 0) in done
    if (more) Menu(title, item.category, { more = false }, listOfNotNull<Pair<String, () -> Unit>>(if (vm.shares(item)) "Compartilhar" to { vm.shareTitle(item) } else null, if (vm.kids) null else "Colocar em um grupo" to { vm.favAsk = item }, if (resume) "Assistir do começo" to { if (series) at?.let { vm.playEpisode(item, all, it, 0) } else vm.playMovie(item, 0); Unit } else null, if (series) null else (if (seen) "Marcar como não assistido" else "Marcar como assistido") to { vm.mark(item, null, !seen); Unit }), "Voltar", meta?.poster ?: item.logo)
    // Baixar: o filme de uma vez; na série, o episódio da vez ou a temporada que está na tela.
    val art = meta?.poster ?: item.logo; val got = if (series) null else tv.sintonia.app.Downloads.find(item.sourceId, item.kind, item.rid); var take by remember { mutableStateOf(false) }; var held by remember { mutableStateOf<String?>(null) }
    /** deste título, o que está baixando agora ou espera a vez */
    val coming = tv.sintonia.app.Downloads.list.filter { it.pending && it.sourceId == item.sourceId && it.kind == item.kind && it.rid == item.rid }.let { l -> l.firstOrNull { it.state == tv.sintonia.app.Saved.ON } ?: l.minByOrNull { it.at } }
    fun of(e: Episode) = tv.sintonia.app.Downloads.find(item.sourceId, item.kind, item.rid, e.season, e.number)
    held?.let { k -> val s = tv.sintonia.app.Downloads.list.firstOrNull { it.key == k }; if (s == null) held = null else SavedMenu(vm, s) { held = null } }
    if (take) { val left = all.filter { it.season == shown && of(it) == null }; val name = if (shown == 0) "os especiais" else "a temporada $shown"
        Menu("Baixar $title", "Para assistir depois, mesmo sem internet", { take = false }, listOfNotNull<Pair<String, () -> Unit>>(at?.takeIf { of(it) == null }?.let { e -> "Só o episódio T${e.season} E${e.number}" to { vm.download(item, listOf(e), art); Unit } }, if (left.size > 1) (if (left.size == all.count { it.season == shown }) "Toda $name, ${left.size} episódios" else "O que falta d$name, ${left.size} episódios") to { vm.download(item, left, art); Unit } else null, "Ver baixados" to { vm.open(Screen.Saved) }), "Voltar", art) }
    val infos by produceState<Map<Int, EpInfo>>(emptyMap(), meta, shown) { value = emptyMap(); if (shown != null) meta?.let { m -> value = vm.repo.season(m, shown).associateBy { it.number } } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item(key = "topo") { Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).aspectRatio(1.35f)) {
                Backdrop(meta?.let { it.backdrops.getOrNull(1) ?: it.backdrop }, if (meta == null) null else meta.poster ?: item.logo, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().scale(1.02f).fade(0f to Color(0x66000000), .25f to Color.Transparent, .5f to Color.Transparent, 1f to C.ink, vertical = true))
                Box(Modifier.align(Alignment.BottomStart).padding(16.dp, 4.dp)) { TitleArt(meta?.logo, title, Modifier.size(240.dp, 88.dp), 28.sp) } } }
            item(key = "dados") { Column(Modifier.padding(16.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.slide(), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { val age = meta?.age.orEmpty()
                    listOf(meta?.year?.ifEmpty { null } ?: item.year?.toString().orEmpty(), seasons.count { it > 0 }.let { if (it == 0) "" else if (it == 1) "1 temporada" else "$it temporadas" }, meta?.runtime?.takeIf { it > 0 }?.let { span(it * 60_000L) }.orEmpty(), if (age == "L") "Livre" else age).filter { it.isNotEmpty() }.forEach { T(it, 14.sp, bold = true) }
                    meta?.let { m -> if (m.imdbRating > 0) ImdbNote(m.imdbRating, 14.sp) else if (m.rating > 0) T("★ %.1f".format(m.rating), 14.sp, Color(0xFFF5C518), true) }; if (!series && seen) { SeenBadge(); T("Assistido", 13.sp, C.dim, true) } }
                T(dots(meta?.genres.orEmpty()).ifEmpty { item.category }, 13.sp, C.dim, true)
                Focusable("play", start, Modifier.fillMaxWidth(), shape = Pill, bg = C.text) { Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Ico(Icons.Rounded.PlayArrow, 25.dp, C.ink); T((if (resume) "Continuar" else "Assistir") + if (series && at != null) " T${at.season} E${at.number}" else "", 16.sp, C.ink, true) } }
                if (resume && last != null && last.duration > 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Bar(last.position.toFloat() / last.duration, Modifier.weight(1f), C.accent); T("Faltam ${span(last.duration - last.position)}", 12.sp, C.dim) }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { @Composable fun act(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, hot: Boolean = false, id: String = label, art: (@Composable () -> Unit)? = null, go: () -> Unit) = Focusable("ato$id", go, Modifier.weight(1f)) { Column(Modifier.fillMaxWidth().padding(vertical = 7.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { if (art != null) art() else Ico(icon, 24.dp, if (hot) C.accent else C.text); T(label, 11.sp, C.dim, true) } }
                    act("Minha lista", if (fav) Icons.Rounded.Check else Icons.Rounded.Add, fav) { vm.toggleFavorite(item) }; if (trailer != null && !vm.kids) act("Trailer", Icons.Rounded.Theaters) { vm.open(Screen.Trailer(trailer, title)) }
                    twin?.let { o -> act(if (Titles.subtitled(o)) "Legendado" else if (Titles.subtitled(item)) "Dublado" else "Outra versão", Icons.Rounded.Translate) { vm.swap(Screen.Details(o)) } }
                    if (!vm.kids && (!series || all.isNotEmpty())) act(savedWord(got), savedIcon(got), got != null, "baixar", { SavedMark(if (series) coming else got, 24.dp) }) { if (series) take = true else if (got != null) held = got.key else vm.download(item, art = art) }; act("Mais", Icons.Rounded.MoreHoriz) { more = true } }
                if (coming != null && !vm.kids) SavedStrip(coming) { held = coming.key }
                meta?.overview?.takeIf { it.isNotEmpty() }?.let { story -> Focusable("sinopse", { full = !full }, Modifier.fillMaxWidth()) { T(story, 15.sp, lines = if (full) 40 else 4) } }
            } }
            if (series) { item(key = "temporadas") { if (eps == null || seasons.isEmpty()) T(if (eps == null) "Carregando episódios…" else "Esta série está sem episódios na sua lista.", 14.sp, C.dim, modifier = Modifier.padding(16.dp, 10.dp))
                    else LazyRow(contentPadding = PaddingValues(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(seasons) { s -> val on = s == shown; Focusable("t$s", { pick(s) }, shape = Pill, bg = if (on) C.accent else C.tileSoft) { T(if (s == 0) "Especiais" else "Temporada $s", 13.sp, if (on) C.ink else C.text, true, modifier = Modifier.padding(15.dp, 9.dp)) } } } }
                items(all.filter { it.season == shown }, key = { "e${it.id}/${it.number}/${it.url}" }) { e -> val i = infos[e.number]; val p = progress.firstOrNull { it.season == e.season && it.number == e.number }; val gone = (e.season to e.number) in done; val on = e === at
                    Focusable("ep${e.season}/${e.number}", { vm.playEpisode(item, all, e, p?.position?.takeIf { it > 1_000 } ?: 0) }, Modifier.fillMaxWidth(), onLong = { vm.mark(item, e, !gone, all) }) { Column(Modifier.padding(16.dp, 9.dp), Arrangement.spacedBy(7.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(134.dp, 76.dp).clip(Round).background(C.tile)) { Pic(i?.image ?: e.image.ifEmpty { meta?.backdrop ?: item.logo }, Modifier.fillMaxSize(), seen = gone); if (gone) SeenBadge(Modifier.align(Alignment.TopEnd).padding(5.dp)); if (p != null && p.duration > 0) Bar(p.position.toFloat() / p.duration, Modifier.align(Alignment.BottomCenter).fillMaxWidth(), C.accent) }
                            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { T("Episódio ${e.number}", 12.sp, if (on) C.accent else C.dim, true); T(i?.title?.ifEmpty { null } ?: e.title, 15.sp, bold = true, lines = 2); (i?.date?.ifEmpty { null } ?: e.date).split('-').takeIf { it.size == 3 }?.reversed()?.joinToString("/")?.let { T(it, 11.sp, C.dim) } }
                            val g = of(e); if (!vm.kids) Column(horizontalAlignment = Alignment.CenterHorizontally) { Dot(if (g == null) "Baixar episódio ${e.number}" else "Download do episódio ${e.number}: ${savedWord(g)}", savedIcon(g), 40.dp, draw = { SavedMark(g, 24.dp, C.dim) }) { if (g == null) vm.download(item, listOf(e), art) else held = g.key }; if (g?.state == tv.sintonia.app.Saved.ON) T(savedWord(g), 10.sp, C.accent, true) } }
                        (i?.plot?.ifEmpty { null } ?: e.plot).takeIf { it.isNotEmpty() }?.let { T(it, 13.sp, C.dim, lines = 2) } } } } }
            val cast = meta?.cast.orEmpty()
            if (cast.isNotEmpty()) item(key = "elenco") { Column(Modifier.padding(top = 16.dp)) { T("Elenco", 18.sp, bold = true, modifier = Modifier.padding(16.dp, 4.dp)); LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) { itemsIndexed(cast) { n, a -> Focusable("el$n", { vm.open(Screen.Star(a, item)) }, Modifier.width(94.dp)) { Column(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                PicOrName(a.photo, a.name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), Modifier.size(66.dp).clip(CircleShape).background(Color(0xCC1C2029)), size = 16.sp, at = androidx.compose.ui.BiasAlignment(0f, -.75f)); T(a.name, 12.sp, bold = true); if (a.role.isNotEmpty()) T(a.role, 11.sp, C.dim) } } } } } }
            val clips = meta?.trailers.orEmpty().takeIf { !vm.kids }.orEmpty().filter { youtube(it.key) != null }.distinctBy { it.key }
            if (clips.isNotEmpty()) item(key = "trailers") { Column(Modifier.padding(top = 16.dp)) { T("Trailers", 18.sp, bold = true, modifier = Modifier.padding(16.dp, 4.dp)); LazyRow(contentPadding = PaddingValues(16.dp, 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(clips, key = { it.key }) { c -> Column(Modifier.width(190.dp)) {
                Focusable("tr${c.key}", { vm.open(Screen.Trailer(youtube(c.key)!!, title)) }, Modifier.size(190.dp, 107.dp), bg = C.tile) { Pic("https://img.youtube.com/vi/${youtube(c.key)}/mqdefault.jpg", Modifier.fillMaxSize()); Box(Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(Color(0xB30B0D12)), Alignment.Center) { Ico(Icons.Rounded.PlayArrow, 26.dp) } }; T(c.name, 12.sp, modifier = Modifier.padding(top = 6.dp)) } } } } }
            if (alike.isNotEmpty()) item(key = "parecidos") { Column(Modifier.padding(top = 16.dp)) { Shelf(vm, remember(alike) { RowSpec(if (series) "Séries parecidas" else "Filmes parecidos", alike.map { ItemCard(it) }) }, false, {}) { _, _, _ -> } } }
            val facts = meta?.let { m -> listOf("País de origem" to m.country, (if (series) "Criação" else "Direção") to m.by, "Situação" to m.status, "Na sua lista" to item.category).filter { it.second.isNotEmpty() } }.orEmpty()
            if (facts.isNotEmpty()) item(key = "detalhes") { Column(Modifier.padding(16.dp, 18.dp)) { facts.forEachIndexed { n, (k, v) -> if (n > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF))); Row(Modifier.padding(vertical = 9.dp)) { T(k, 13.sp, C.dim, true, modifier = Modifier.width(120.dp)); T(v, 13.sp, lines = 3) } } } }
        }
        val back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
        Box(Modifier.statusBarsPadding().padding(8.dp)) { Dot("Voltar", Icons.Rounded.ArrowBack, 42.dp, bg = Color(0x8C0B0D12)) { back?.onBackPressedDispatcher?.onBackPressed() } }
        if (vm.shares(item)) Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) { Dot("Compartilhar", Icons.Rounded.Share, 42.dp, 22.dp, bg = Color(0x8C0B0D12)) { vm.shareTitle(item) } }
    }
}

/** Pesquisa com o teclado do celular: o campo no alto, sugestões e capas embaixo. */
@Composable internal fun PhoneSearch(vm: AppVm, q: String, n: Int, norm: String, busy: Boolean, popular: List<Item>, hits: List<Hit>, tips: List<String>, voice: (() -> Unit)?, type: (String) -> Unit, put: (String) -> Unit, keep: () -> Unit) {
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current; val focus = androidx.compose.ui.platform.LocalFocusManager.current; fun away() { keep(); keys?.hide(); focus.clearFocus() }
    val state = rememberLazyGridState(); LaunchedEffect(norm) { state.scrollToItem(0) }; LaunchedEffect(state.isScrollInProgress) { if (state.isScrollInProgress) keys?.hide() }
    val shown = if (norm.length < 2) listOf(Hit("Populares agora", popular)) else hits
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), Arrangement.spacedBy(2.dp), Alignment.Bottom) { Box(Modifier.weight(1f).padding(end = 6.dp)) { key(n) { Field("Nome, ator, diretor, gênero ou ano", q, type, hint = "O que você procura?", onDone = ::away) } }
            if (q.isNotEmpty()) Dot("Limpar", Icons.Rounded.Close, 42.dp) { put("") }; voice?.let { Dot("Falar", Icons.Rounded.Mic, 42.dp, color = C.accent, go = it) } }
        if (tips.isNotEmpty()) LazyRow(contentPadding = PaddingValues(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(tips) { s -> Focusable("dica$s", { put(s); away() }, shape = Pill, bg = C.tileSoft) { T(s, 13.sp, bold = true, modifier = Modifier.padding(14.dp, 8.dp)) } } }
        LazyVerticalGrid(GridCells.Adaptive(102.dp), Modifier.fillMaxSize(), state, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (norm.length >= 2 && hits.isEmpty()) item(key = "nada", span = { GridItemSpan(maxLineSpan) }) { T(if (busy) "Procurando…" else "Nada encontrado para “$q”. Tente o nome de um ator, um gênero ou um ano.", 15.sp, C.dim, lines = 3, modifier = Modifier.padding(top = 20.dp)) }
            shown.forEach { h -> if (h.items.isEmpty() && h.air.isEmpty()) return@forEach
                item(key = "t${h.title}", span = { GridItemSpan(maxLineSpan) }) { T(h.title, 17.sp, bold = true, lines = 2, modifier = Modifier.padding(top = 8.dp)) }
                items(h.items, key = { "${h.title}/${it.key}" }) { i -> Cover(vm, i, h.title) { keep() } }
                items(h.air, key = { (i, p) -> "${h.title}/${i.key}/${p.start}" }) { (i, p) -> Channel(vm, i, h.title, p) { keep() } } }
        }
    }
}

/** Favoritos e grupos no celular: grupos no alto; as setas de cada linha mudam a ordem. */
@Composable internal fun PhoneOrganize(vm: AppVm, groups: List<FavGroup>, counts: List<GroupCount>, at: Long, kind: Int, group: FavGroup?, list: List<Item>, ready: Boolean, go: (Long) -> Unit, show: (Int) -> Unit, name: (FavGroup) -> Unit, ask: (Item) -> Unit, put: (List<Item>) -> Unit) {
    var tools by remember { mutableStateOf(false) }; var sure by remember(at) { mutableStateOf(false) }
    if (tools) Menu(group?.name ?: "Favoritos", "Ordem e nome", { tools = false }, listOfNotNull<Pair<String, () -> Unit>>(if (list.size > 1) "Ordenar de A a Z" to { put(list.sortedBy { if (it.kind == Kind.LIVE) Titles.norm(it.name) else it.norm }) } else null, if (list.size > 1) "Mais novos primeiro" to { vm.arrange(at, kind, emptyList()); Unit } else null,
        group?.let { "Mudar o nome" to { name(it) } }, group?.let { "Mover o grupo para a esquerda" to { vm.moveGroup(it, -1); Unit } }, group?.let { "Mover o grupo para a direita" to { vm.moveGroup(it, 1); Unit } }, group?.let { "Apagar o grupo" to { sure = true } }), "Voltar")
    if (sure && group != null) Menu("Apagar ${group.name}?", "Os canais e títulos continuam nos favoritos", { sure = false }, listOf("Apagar o grupo" to { go(0); vm.dropGroup(group); Unit }), "Voltar")
    fun shift(n: Int, by: Int) { val to = n + by; if (to in list.indices) put(list.toMutableList().apply { add(to, removeAt(n)) }) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "\u0000alto") { Column { T("Favoritos", 23.sp, bold = true, modifier = Modifier.padding(16.dp, 2.dp))
            LazyRow(contentPadding = PaddingValues(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(listOf(FavGroup(0, "Todos")) + groups, key = { it.id }) { g -> Btn("${g.name}  ${counts.filter { it.grp == g.id }.sumOf { it.n }}", primary = g.id == at, id = "orgg${g.id}") { go(g.id) } }; item(key = "novo") { Btn("Novo grupo", Icons.Rounded.Add) { name(FavGroup(0, "")) } } }
            Row(Modifier.padding(16.dp, 0.dp), Arrangement.spacedBy(8.dp)) { listOf("Canais" to Kind.LIVE, "Filmes" to Kind.MOVIE, "Séries" to Kind.SERIES).forEach { (n, k) -> val on = k == kind; Focusable("orgk$k", { show(k) }, Modifier.weight(1f), bg = if (on) C.tile else Color.Transparent) { Box(Modifier.fillMaxWidth().padding(vertical = 9.dp), Alignment.Center) { T("$n  ${counts.firstOrNull { it.grp == at && it.kind == k }?.n ?: 0}", 13.sp, if (on) C.text else C.dim, true) } } } }
            Buttons(Modifier.padding(16.dp, 10.dp)) { Btn(if (kind == Kind.LIVE) "Escolher canais" else if (kind == Kind.MOVIE) "Escolher filmes" else "Escolher séries", Icons.Rounded.Checklist, id = "orgadd") { vm.open(Screen.Fill(at, kind)) }; if (group != null || list.size > 1) Btn("Ordem e nome", Icons.Rounded.Tune) { tools = true } }
            if (ready && list.isEmpty()) T(if (at == 0L) "Nada aqui ainda. Segure o dedo em um canal, filme ou série para favoritar, ou use o botão Escolher." else "Este grupo ainda não tem nada deste tipo. Use o botão Escolher.", 14.sp, C.dim, lines = 4, modifier = Modifier.padding(16.dp, 8.dp)) } }
        itemsIndexed(list, key = { _, i -> i.key }) { n, i -> Row(Modifier.animateItem().padding(horizontal = 16.dp).fillMaxWidth().clip(Round).background(C.tileSoft).clickable { ask(i) }.padding(start = 10.dp).height(56.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) {
            Box(Modifier.size(if (kind == Kind.LIVE) 58.dp else 30.dp, 42.dp).clip(Round).background(Color(0xFF232A37))) { PicOrName(i.logo, "", Modifier.fillMaxSize(), if (kind == Kind.LIVE) ContentScale.Fit else ContentScale.Crop, if (kind == Kind.LIVE) 5.dp else 0.dp) }
            Column(Modifier.weight(1f)) { T(if (kind == Kind.LIVE) i.name else i.title, 14.sp, bold = true); T(i.category, 11.sp, C.dim) }
            Row { Dot("Subir ${i.name}", Icons.Rounded.KeyboardArrowUp, 42.dp, color = if (n > 0) C.text else Color(0x33FFFFFF)) { shift(n, -1) }; Dot("Descer ${i.name}", Icons.Rounded.KeyboardArrowDown, 42.dp, color = if (n < list.lastIndex) C.text else Color(0x33FFFFFF)) { shift(n, 1) } } } }
    }
}

/** Marcar de uma vez o que entra num grupo. */
@Composable internal fun PhoneFill(vm: AppVm, s: Screen.Fill, name: String, cats: List<CategoryCount>, now: String?, l: List<Item>, on: Set<String>, pick: (String) -> Unit) = Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 2.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { T(name, 21.sp, bold = true, modifier = Modifier.weight(1f)); T(if (on.size == 1) "1 escolhido" else "${on.size} escolhidos", 13.sp, C.accent, true) }
    LazyRow(contentPadding = PaddingValues(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(cats, key = { it.category }) { c -> Btn(c.category, primary = c.category == now) { pick(c.category) } } }
    val all = l.isNotEmpty() && l.all { it.key in on }
    key(now) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (l.isNotEmpty()) item(key = "todos") { Line("ftodos", if (all) "Desmarcar todos" else "Marcar todos", "${l.count { it.key in on }} de ${l.size}") { vm.setAll(s.group, l, !all) } }
        items(l, key = { it.key }) { i -> val inside = i.key in on; Focusable("f${i.key}", { vm.setGroup(s.group, i, !inside) }, Modifier.fillMaxWidth(), bg = C.tileSoft) { Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(if (inside) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, 23.dp, if (inside) C.accent else C.text); T(if (s.kind == Kind.LIVE) i.name else i.title, 14.sp, bold = true, modifier = Modifier.weight(1f)); Pic(i.logo, Modifier.size(56.dp, 34.dp), ContentScale.Fit) } } }
    } }
}
