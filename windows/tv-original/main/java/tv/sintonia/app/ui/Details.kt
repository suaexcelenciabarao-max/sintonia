@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

private val EDGE = 56.dp

@Composable fun DetailsScreen(vm: AppVm, item: Item) {
    // Primeiro a ficha rápida da lista; o nome desenhado, os trailers e a outra imagem chegam em seguida.
    var ready by remember { mutableStateOf(false) }
    val meta by produceState(vm.cachedMeta(item)) { if (value == null) value = vm.meta(item); value = vm.art(item); ready = true; value = vm.cast(item) }
    val alike by produceState(emptyList<Item>(), ready) { if (ready) value = vm.similar(item) }
    val progress by produceState<List<Progress>>(emptyList(), vm.watched) { value = vm.repo.dao.progressOf(item.sourceId, item.kind, item.rid) }
    val done by produceState<Set<Pair<Int, Int>>>(emptySet(), vm.watched) { value = vm.repo.dao.doneOf(item.sourceId, item.kind, item.rid).mapTo(HashSet()) { it.season to it.number } }
    val fav by produceState(false, vm.revision) { value = vm.repo.dao.isFavorite(item.sourceId, item.kind, item.rid) }
    val series = item.kind == Kind.SERIES
    val eps by produceState<List<Episode>?>(null) { if (series) { value = try { vm.episodes(item) } catch (e: java.io.IOException) { vm.message = "Não consegui carregar os episódios."; emptyList() } catch (e: UserError) { vm.message = e.message; emptyList() }; vm.checkSeries(item, value.orEmpty()) } }
    val all = eps.orEmpty()
    val last = progress.firstOrNull()
    // Onde continuar: o episódio começado ou, sem ele, o primeiro ainda não visto.
    val at = all.firstOrNull { it.season == last?.season && it.number == last.number } ?: all.firstOrNull { it.season > 0 && (it.season to it.number) !in done } ?: all.firstOrNull { it.season > 0 } ?: all.firstOrNull()
    val resume = last != null && last.position > 1_000
    var season by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
    val seasons = all.map { it.season }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }
    val shown = season?.takeIf { it in seasons } ?: at?.season
    val title = meta?.title ?: item.title
    val trailer = meta?.trailer?.let(::youtube) ?: meta?.trailers?.firstNotNullOfOrNull { youtube(it.key) }
    var menu by remember { mutableStateOf(false) }
    /** o trailer de fundo já está passando / foi trazido para a tela cheia, sem recomeçar */
    var rolling by remember { mutableStateOf(false) }; var theater by remember { mutableStateOf(false) }
    val onPlay = remember { FocusRequester() }
    /** o mesmo filme em outro cadastro da lista: dublado, legendado ou outra cópia */
    val twin by produceState<Item?>(null, item.id) { if (item.kind == Kind.MOVIE) value = vm.repo.dao.byNorm(listOf(item.sourceId), Kind.MOVIE, listOf(item.norm)).filter { it.year == item.year }.sortedBy { it.id }.let { l -> if (l.size < 2) null else l[(l.indexOfFirst { it.id == item.id } + 1) % l.size].takeIf { it.id != item.id } } }
    if (!rolling) theater = false
    fun leave() { theater = false; runCatching { onPlay.requestFocus() } }
    val mem = LocalFocusMemory.current
    fun close() { menu = false; mem.last = "mais"; mem.pending = true }
    fun start() { if (series) at?.let { vm.playEpisode(item, all, it, if (resume) last!!.position else 0) } else vm.playMovie(item, last?.position ?: 0) }
    if (PHONE) { PhoneSheet(vm, item, meta, title, all, eps, at, last, resume, seasons, shown, { season = it }, progress, done, fav, twin, trailer, alike, ::start); return }

    // Descer para uma fileira cai sempre no lugar esperado, e não no cartão que calhar de estar embaixo do botão.
    val onSeason = remember { FocusRequester() }; val onEp = remember { FocusRequester() }; val onCast = remember { FocusRequester() }; val onClip = remember { FocusRequester() }; val onLike = remember { FocusRequester() }
    val list = rememberLazyListState()
    var onTop by remember { mutableStateOf(true) }
    DetailsBackdrop(vm, item, meta, trailer, { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120 }, menu, theater, ::leave) { rolling = it; if (!it && theater) leave() }
    val veil by animateFloatAsState(if (theater) 0f else 1f, tween(350), label = "ficha")

    val px = with(LocalDensity.current) { 104.dp.toPx() }
    val spec = remember(px) { object : BringIntoViewSpec {
        // Nos botões do topo a página volta inteira para o começo; nas fileiras, o foco para sempre na mesma altura.
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (onTop) offset - containerSize else offset - px
    } }
    val side = pivot(EDGE)
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        LazyColumn(Modifier.fillMaxSize().graphicsLayer { alpha = veil }, list, contentPadding = PaddingValues(bottom = 220.dp)) {
            item(key = "topo") {
                Column(Modifier.height(if (series) 416.dp else 436.dp).padding(start = EDGE, bottom = 20.dp), Arrangement.spacedBy(9.dp, Alignment.Bottom)) {
                    TitleArt(meta?.logo, title, Modifier.size(270.dp, 100.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        val age = meta?.age.orEmpty()
                        listOf(meta?.year?.ifEmpty { null } ?: item.year?.toString().orEmpty(), seasons.count { it > 0 }.let { if (it == 0) "" else if (it == 1) "1 temporada" else "$it temporadas" }, meta?.runtime?.takeIf { it > 0 }?.let { span(it * 60_000L) }.orEmpty(), if (age == "L") "Livre" else age)
                            .filter { it.isNotEmpty() }.forEach { T(it, 14.sp, bold = true) }
                        meta?.let { m -> if (m.imdbRating > 0) ImdbNote(m.imdbRating, 14.sp) else if (m.rating > 0) T("★ %.1f".format(m.rating), 14.sp, Color(0xFFF5C518), true) }
                        if (!series && (0 to 0) in done) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { SeenBadge(); T("Assistido", 13.sp, C.dim, true) }
                    }
                    T(dots(meta?.genres.orEmpty()).ifEmpty { item.category }, 13.sp, C.dim, true)
                    meta?.overview?.takeIf { it.isNotEmpty() }?.let { T(it, 15.sp, lines = 3, modifier = Modifier.width(470.dp)) }
                    Row(Modifier.padding(top = 6.dp).onPreviewKeyEvent { k -> (rolling && k.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP).also { if (it && k.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN) theater = true } }.focusRestorer().focusGroup(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        val label = if (resume) "Retomar" + (if (series && at != null) " T${at.season} E${at.number}" else "") else "Reproduzir" + (if (series && at != null) " T${at.season} E${at.number}" else "")
                        Focusable("play", ::start, Modifier.width(290.dp).focusRequester(onPlay), shape = Pill, first = true, bg = C.text.copy(alpha = .82f), focusBg = C.text, ring = false, zoom = 1.04f, onFocus = { onTop = true }) {
                            Row(Modifier.fillMaxWidth().height(42.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Ico(Icons.Rounded.PlayArrow, 22.dp, C.ink); T(label, 15.sp, C.ink, true) }
                        }
                        Focusable("naLista", { vm.toggleFavorite(item) }, Modifier.size(42.dp).semantics { contentDescription = if (fav) "Na minha lista" else "Pôr na minha lista" }, shape = CircleShape, bg = Color(0xB3222630), zoom = 1.06f, onFocus = { onTop = true }) { f -> Box(Modifier.fillMaxSize(), Alignment.Center) { Ico(if (fav) Icons.Rounded.Check else Icons.Rounded.Add, 24.dp, if (f) C.ink else if (fav) C.accent else C.text) } }
                        twin?.let { o -> Focusable("versao", { vm.swap(tv.sintonia.app.Screen.Details(o)) }, shape = Pill, bg = Color(0xB3222630), zoom = 1.04f, onFocus = { onTop = true }) { f -> T(if (Titles.subtitled(o)) "Ver legendado" else if (Titles.subtitled(item)) "Ver dublado" else "Outra versão", 14.sp, if (f) C.ink else C.text, true, modifier = Modifier.padding(18.dp, 12.dp)) } }
                        Focusable("mais", { menu = true }, Modifier.size(42.dp), shape = CircleShape, bg = Color(0xB3222630), zoom = 1.06f, onFocus = { onTop = true }) { f -> Box(Modifier.fillMaxSize(), Alignment.Center) { Ico(Icons.Rounded.MoreHoriz, 22.dp, if (f) C.ink else C.text) } }
                    }
                }
            }
            if (series) item(key = "temporadas") {
                Column {
                    T("Temporadas", 20.sp, bold = true, modifier = Modifier.padding(start = EDGE, bottom = 8.dp))
                    if (eps == null) T("Carregando episódios…", 15.sp, C.dim, modifier = Modifier.padding(start = EDGE))
                    else if (seasons.isEmpty()) T("Esta série está sem episódios na sua lista.", 15.sp, C.dim, modifier = Modifier.padding(start = EDGE))
                    else CompositionLocalProvider(LocalBringIntoViewSpec provides side) { LazyRow(Modifier.focusProperties { onEnter = { runCatching { onSeason.requestFocus() } } }.focusGroup(), contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons) { s -> Focusable("t$s", { season = s }, if (s == shown) Modifier.focusRequester(onSeason) else Modifier, shape = Pill, bg = if (s == shown) Color(0xB3222630) else Color.Transparent, onFocus = { onTop = false; season = s }) { f -> T(if (s == 0) "Especiais" else "Temporada $s", 14.sp, if (f) C.ink else if (s == shown) C.text else C.dim, true, modifier = Modifier.padding(16.dp, 9.dp)) } }
                    } }
                }
            }
            if (series && shown != null) item(key = "eps") {
                val part = all.filter { it.season == shown }
                key(shown) {
                    val infos by produceState<Map<Int, EpInfo>>(emptyMap(), meta) { meta?.let { m -> value = vm.repo.season(m, shown).associateBy { it.number } } }
                    val row = rememberLazyListState((part.indexOfFirst { it === at }).coerceAtLeast(0))
                    CompositionLocalProvider(LocalBringIntoViewSpec provides side) { LazyRow(Modifier.padding(top = 12.dp).focusRestorer(onEp).focusGroup(), row, contentPadding = PaddingValues(horizontal = EDGE, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(part, key = { "${it.id}/${it.number}/${it.url}" }) { e ->
                            EpisodeCard(if (e === (at?.takeIf { it.season == shown } ?: part.first())) Modifier.focusRequester(onEp) else Modifier, e, infos[e.number], meta?.backdrop ?: item.logo, progress.firstOrNull { it.season == e.season && it.number == e.number }, (e.season to e.number) in done, { onTop = false }, { on -> vm.mark(item, e, on, all) }) { from -> vm.playEpisode(item, all, e, from) }
                        }
                    } }
                }
            }
            val cast = meta?.cast.orEmpty()
            if (cast.isNotEmpty()) item(key = "elenco") {
                Column(Modifier.padding(top = 20.dp)) {
                    T("Elenco", 20.sp, bold = true, modifier = Modifier.padding(start = EDGE, bottom = 8.dp))
                    CompositionLocalProvider(LocalBringIntoViewSpec provides side) { LazyRow(Modifier.focusRestorer(onCast).focusGroup(), contentPadding = PaddingValues(horizontal = EDGE - 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(cast) { n, a ->
                            Focusable("el$n", { vm.open(Screen.Star(a, item)) }, Modifier.width(98.dp).then(if (n == 0) Modifier.focusRequester(onCast) else Modifier), focusBg = C.tile, onFocus = { onTop = false }) { Column(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                                PicOrName(a.photo, a.name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), Modifier.size(66.dp).clip(CircleShape).background(Color(0xCC1C2029)), size = 16.sp, at = androidx.compose.ui.BiasAlignment(0f, -.75f))
                                T(a.name, 12.sp, bold = true); if (a.role.isNotEmpty()) T(a.role, 11.sp, C.dim)
                            } }
                        }
                    } }
                }
            }
            val clips = meta?.trailers.orEmpty().takeIf { !vm.kids }.orEmpty().filter { youtube(it.key) != null }
            if (clips.isNotEmpty()) item(key = "trailers") {
                val types = clips.map { it.type }.distinct()
                var type by remember(types) { mutableStateOf(types.first()) }
                Column(Modifier.padding(top = 20.dp)) {
                    Row(Modifier.padding(start = EDGE, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        T("Trailers", 20.sp, bold = true)
                        if (types.size > 1) Focusable("tipo", { type = types[(types.indexOf(type) + 1) % types.size] }, shape = Pill, bg = Color(0xB3222630), onFocus = { onTop = false }) { f -> Row(Modifier.padding(14.dp, 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { T(type, 13.sp, if (f) C.ink else C.text, true); Ico(Icons.Rounded.KeyboardArrowDown, 16.dp, if (f) C.ink else C.text) } }
                    }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides side) { val part = clips.filter { it.type == type }
                        LazyRow(Modifier.focusRestorer(onClip).focusGroup(), contentPadding = PaddingValues(horizontal = EDGE, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(part, key = { _, c -> c.key }) { n, c -> Column(Modifier.width(178.dp)) {
                            Focusable("tr${c.key}", { vm.open(Screen.Trailer(youtube(c.key)!!, title)) }, Modifier.size(178.dp, 100.dp).then(if (n == 0) Modifier.focusRequester(onClip) else Modifier), bg = C.tile, ring = true, zoom = 1.04f, onFocus = { onTop = false }) { Pic("https://img.youtube.com/vi/${youtube(c.key)}/mqdefault.jpg", Modifier.fillMaxSize()) }
                            T(if (part.size > 1 && part.count { it.name == c.name } > 1) "${c.name} ${n + 1}" else c.name, 13.sp, bold = true, modifier = Modifier.padding(top = 7.dp))
                        } }
                    } }
                }
            }
            if (alike.isNotEmpty()) item(key = "parecidos") {
                Column(Modifier.padding(top = 20.dp)) {
                    T(if (series) "Séries parecidas" else "Filmes parecidos", 20.sp, bold = true, modifier = Modifier.padding(start = EDGE, bottom = 10.dp))
                    CompositionLocalProvider(LocalBringIntoViewSpec provides side) { LazyRow(Modifier.focusRestorer(onLike).focusGroup(), contentPadding = PaddingValues(horizontal = EDGE, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(alike, key = { _, i -> i.id }) { n, i -> Box(if (n == 0) Modifier.focusRequester(onLike) else Modifier) { CardView(vm, ItemCard(i), "par", false, {}) { onTop = false } } }
                    } }
                }
            }
            val facts = meta?.let { m -> listOf("Lançamento" to m.year.ifEmpty { item.year?.toString().orEmpty() }, "Duração" to (if (m.runtime > 0) span(m.runtime * 60_000L) else ""), "País de origem" to m.country, (if (series) "Criação" else "Direção") to m.by, "Situação" to m.status, "Na sua lista" to item.category).filter { it.second.isNotEmpty() } }.orEmpty()
            if (facts.isNotEmpty()) item(key = "detalhes") {
                Focusable("detalhes", {}, Modifier.padding(EDGE - 14.dp, 20.dp).width(520.dp), focusBg = C.tileSoft, onFocus = { onTop = false }) { Column(Modifier.padding(14.dp)) {
                    T(if (series) "Detalhes da série" else "Detalhes do filme", 20.sp, bold = true, modifier = Modifier.padding(bottom = 6.dp))
                    facts.forEachIndexed { n, (k, v) -> if (n > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF))); Row(Modifier.padding(vertical = 9.dp)) { T(k, 13.sp, C.dim, true, modifier = Modifier.width(150.dp)); T(v, 13.sp, lines = 2) } }
                } }
            }
        }
    }
    // Fica no alto, longe do texto; some ao descer a página.
    AnimatedVisibility(rolling && onTop && !menu && !theater, Modifier.fillMaxWidth(), enter = fadeIn(), exit = fadeOut()) { Box(Modifier.fillMaxWidth().padding(top = 16.dp), Alignment.TopCenter) { UpHint("Seta para cima: trailer em tela cheia") } }
    if (menu) {
        BackHandler { close() }
        CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
            Box(Modifier.fillMaxSize().background(Color(0xB3000000)), Alignment.Center) {
                Column(Modifier.width(400.dp).clip(Round).background(Color(0xFF171B23)).padding(16.dp).focusGroup(), Arrangement.spacedBy(6.dp)) {
                    T(title, 18.sp, bold = true, modifier = Modifier.padding(8.dp, 4.dp))
                    val seen = (0 to 0) in done
                    // No infantil só o que já está passando no fundo: a tela própria do trailer pode mandar para o app do YouTube.
                    val play = trailer != null && (!vm.kids || rolling)
                    if (play) Option("Assistir ao trailer", Icons.Rounded.Theaters, true) { close(); if (rolling) theater = true else trailer?.let { vm.open(Screen.Trailer(it, title)) } }
                    Option(if (fav) "Tirar da minha lista" else "Colocar na minha lista", if (fav) Icons.Rounded.Check else Icons.Rounded.Add, !play) { vm.toggleFavorite(item); close() }
                    if (!vm.kids) Option("Colocar em um grupo", Icons.Rounded.Bookmarks) { close(); vm.favAsk = item }
                    if (resume) Option("Assistir do começo", Icons.Rounded.Replay) { close(); if (series) at?.let { vm.playEpisode(item, all, it, 0) } else vm.playMovie(item, 0) }
                    if (!series) Option(if (seen) "Marcar como não assistido" else "Marcar como assistido", Icons.Rounded.DoneAll) { vm.mark(item, null, !seen); close() }
                }
            }
        }
    }
}

@Composable private fun Option(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, first: Boolean = false, click: () -> Unit) = Focusable("op$label", click, Modifier.fillMaxWidth(), first = first) { f ->
    Row(Modifier.padding(12.dp, 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { val c = if (f) C.ink else C.text; Ico(icon, 20.dp, c); T(label, 15.sp, c, true) }
}

@Composable private fun EpisodeCard(modifier: Modifier, e: Episode, i: EpInfo?, spare: String, p: Progress?, seen: Boolean, onFocus: () -> Unit, mark: (Boolean) -> Unit, play: (Long) -> Unit) =
    Focusable("ep${e.season}/${e.number}", { play(p?.position?.takeIf { it > 1_000 } ?: 0) }, modifier.size(312.dp, 190.dp), bg = C.tile, ring = true, zoom = 1.03f, onLong = { mark(!seen) }, onFocus = onFocus) {
        Pic(i?.image ?: e.image.ifEmpty { spare }, Modifier.fillMaxSize(), seen = seen)
        Box(Modifier.fillMaxSize().fade(.08f to Color.Transparent, .6f to Color(0xC7090B10), 1f to Color(0xF7090B10), vertical = true))
        if (seen) SeenBadge(Modifier.align(Alignment.TopEnd).padding(0.dp).offset((-9).dp, 9.dp))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp, 11.dp), Arrangement.spacedBy(4.dp)) {
            val ink = if (seen) C.dim else C.text
            Box(Modifier.clip(Round).background(Color(0xCC0B0D12)).padding(8.dp, 3.dp)) { T("T${e.season} E${e.number}", 11.sp, ink, true) }
            T(i?.title?.ifEmpty { null } ?: e.title, 16.sp, ink, true, 2)
            (i?.plot?.ifEmpty { null } ?: e.plot).takeIf { it.isNotEmpty() }?.let { T(it, 12.sp, if (seen) C.dim.copy(alpha = .8f) else C.text, lines = 3) }
            val note = i?.rating?.takeIf { it > 0 } ?: e.rating; val date = (i?.date?.ifEmpty { null } ?: e.date).split('-').takeIf { it.size == 3 }?.reversed()?.joinToString("/").orEmpty()
            if (note > 0 || date.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T(if (note > 0) "★ %.1f".format(note) else "", 12.sp, Color(0xFFF5C518), true); T(date, 12.sp, C.dim, true) }
            if (p != null && p.duration > 0) Bar(p.position.toFloat() / p.duration, Modifier.fillMaxWidth())
        }
    }

/** Tela cheia: a imagem da ficha é outra, diferente da do menu, e o trailer entra por cima dela, sem som. */
@Composable private fun DetailsBackdrop(vm: AppVm, item: Item, meta: Meta?, trailer: String?, scrolled: () -> Boolean, hold: Boolean, theater: Boolean, onLeave: () -> Unit, onRoll: (Boolean) -> Unit) = Box(Modifier.fillMaxSize()) {
    val image = meta?.let { it.backdrops.getOrNull(1) ?: it.backdrop }
    Fade(image, 700) { v -> Backdrop(v, meta?.poster ?: item.logo, Modifier.fillMaxSize()) }
    var rolling by remember { mutableStateOf(false) }; var clean by remember { mutableStateOf(false) }; var over by remember { mutableStateOf(false) }
    val key by produceState<String?>(null, trailer) { if (trailer != null && vm.trailers && !vm.held) { delay(150); value = trailer } }
    val rolling0 = remember { booleanArrayOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val zoom by produceState(1f, trailer) { if (trailer != null && vm.trailers) value = trailerZoom(ctx, trailer) }
    var web by remember { mutableStateOf<android.webkit.WebView?>(null) }
    fun js(c: String) = web?.evaluateJavascript("if(window.p&&p.getPlayerState){$c}", null)
    // O trailer começa escondido atrás da foto e só aparece quando o YouTube já recolheu os botões dele.
    LaunchedEffect(clean, theater) { if (clean) rolling = true else if (!theater) rolling = false }
    LaunchedEffect(rolling) { onRoll(rolling) }
    LaunchedEffect(theater) { if (theater) js("p.unMute();p.setVolume(100)") else if (rolling0[0]) js("p.playVideo()") }
    // Com som desde que a imagem aparece; rolando a ficha para ler, ele se cala.
    LaunchedEffect(clean, theater) { if (clean && (theater || vm.loudTrailer)) { rolling0[0] = true; js("clearInterval(window.sw);p.unMute();p.setVolume(100)") } else if (!theater && !vm.loudTrailer) js("p.mute()") }
    val size by animateFloatAsState(if (theater) 1f else zoom, tween(500), label = "tamanho")
    val show by animateFloatAsState(if (rolling) 1f else 0f, tween(900), label = "trailer")
    if (!over) key?.let { k -> TrailerView(k, true, Modifier.fillMaxSize().graphicsLayer { alpha = show; scaleX = size; scaleY = size }, { web = it }) { st -> when (st) { "limpo" -> clean = true; "1" -> if (vm.loudTrailer && !scrolled()) js(SWELL); "2", "3" -> clean = false; "0", "erro" -> { clean = false; rolling = false; over = true } } } }
    val shade by animateFloatAsState(if (theater) 0f else 1f, tween(350), label = "sombra")
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shade }.fade(0f to C.ink.copy(alpha = .93f), .28f to C.ink.copy(alpha = .74f), .7f to Color.Transparent))
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shade }.fade(.45f to Color.Transparent, 1f to C.ink.copy(alpha = .9f), vertical = true))
    val dim by animateFloatAsState(if (hold || remember { derivedStateOf(scrolled) }.value) .74f else 0f, tween(350), label = "escurecer")
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = dim }.background(C.ink))
    if (theater) Theater({ js("p.getPlayerState()==1?p.pauseVideo():p.playVideo()") }, { d -> js("p.seekTo(p.getCurrentTime()+($d),true)") }) { onLeave() }
}

/** O mesmo trailer do fundo, agora com som. OK pausa, os lados avançam e voltam, baixo ou Voltar traz a ficha. */
@Composable private fun Theater(toggle: () -> Unit, seek: (Int) -> Unit, leave: () -> Unit) {
    val req = remember { FocusRequester() }; var hint by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { req.requestFocus(); delay(3_500); hint = false }
    BackHandler(onBack = leave)
    Box(Modifier.fillMaxSize().focusRequester(req).onPreviewKeyEvent { k ->
        val e = k.nativeKeyEvent; val down = e.action == android.view.KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (down && e.repeatCount == 0) toggle(); true }
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) seek(-10); true }
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) seek(10); true }
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { if (e.action == android.view.KeyEvent.ACTION_UP) leave(); true }
            android.view.KeyEvent.KEYCODE_DPAD_UP -> true
            else -> false
        }
    }.focusable()) { AnimatedVisibility(hint, Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), enter = fadeIn(), exit = fadeOut()) { Hint(Icons.Rounded.KeyboardArrowDown, "Seta para baixo: voltar à ficha") } }
}

@Composable private fun UpHint(text: String) = Hint(Icons.Rounded.KeyboardArrowUp, text)
@Composable private fun Hint(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) = Row(Modifier.clip(Pill).background(Color(0x8C0B0D12)).padding(12.dp, 5.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Ico(icon, 18.dp); T(text, 12.sp) }
