@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer
import tv.sintonia.janela.*
import java.awt.event.KeyEvent as K

private val veil = Color(0xCC0B0D12)

// ---------- escolher a divisão, na janela principal ----------
@Composable fun WallHome(vm: AppVm) {
    val two = remember { screens().size > 1 }; val sources by vm.sources.collectAsState()
    androidx.activity.compose.BackHandler { vm.back() }
    Stadium(Color(0xFF3B2A6B), Color(0xFF14507A), Modifier.fillMaxSize(), .45f); Box(Modifier.fillMaxSize().background(C.ink.copy(alpha = .5f)))
    Column(Modifier.fillMaxSize().padding(start = side(92.dp), top = 34.dp, end = 36.dp), Arrangement.spacedBy(6.dp)) {
        T("Multitelas", 30.sp, bold = true)
        T("Jogos, canais, filmes e séries ao mesmo tempo, cada um numa tela." + if (two) " Dá para usar os dois monitores." else "", 14.sp, C.dim)
        sources.orEmpty().filter { it.enabled && it.connections in 1..3 }.let { l -> if (l.isNotEmpty()) T(l.joinToString("  ·  ") { "A lista ${it.name} permite ${it.connections} ${if (it.connections == 1) "tela" else "telas"} por vez" }, 12.sp, C.accent, true, 2) }
        if (Wall.open) { Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { Btn("Voltar para as telas", Icons.Rounded.GridView, true, true, "muro") { Wall.shrink(false) }; Btn("Fechar o multitelas", Icons.Rounded.Close) { Wall.close() } } }
        else if (Wall.saved) Row(Modifier.padding(top = 12.dp)) { Btn("Abrir como da última vez", Icons.Rounded.Replay, true, true, "ultima") { Wall.resume(vm) } }
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().padding(top = 6.dp).focusGroup(), contentPadding = PaddingValues(4.dp, 10.dp, 4.dp, 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(Split.entries.filter { two || !it.two }) { s -> SplitCard(s, two, s == Split.TWO && !Wall.saved && !Wall.open) { Wall.start(vm, s) } } }
    }
}
@Composable private fun SplitCard(s: Split, two: Boolean, first: Boolean, go: () -> Unit) = Focusable("d$s", go, Modifier.fillMaxWidth().height(132.dp), shape = Soft, first = first, ring = true, zoom = 1.04f, bg = Color(0xE610141D)) { f ->
    Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft))
    Column(Modifier.fillMaxSize().padding(12.dp, 11.dp), Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().height(58.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Monitor(s.a, s.stats == 0, true); if (two) Monitor(s.b, s.stats == 1, s.two) }
        Column(Modifier, Arrangement.spacedBy(2.dp)) { T(s.label, 14.sp, if (f) C.accent else C.text, true); T(s.note, 11.sp, C.dim) } } }
/** O desenho de um monitor com as telas dentro. */
@Composable private fun Monitor(n: Int, stats: Boolean, used: Boolean) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(88.dp, 50.dp).clip(Round).background(Color(0xFF0B0D12)).border(1.dp, if (used) Color(0x80FFFFFF) else Color(0x26FFFFFF), Round).padding(4.dp)) {
        Tiled(n + if (stats) 1 else 0, 3) { i -> Box(Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(if (i < n) C.accent.copy(alpha = .85f) else Color(0xFF6FA8FF)), Alignment.Center) { if (i >= n) Ico(Icons.Rounded.BarChart, 16.dp, C.ink) } } }
    Box(Modifier.size(22.dp, 4.dp).background(if (used) Color(0x80FFFFFF) else Color(0x26FFFFFF))) }

/** Divide a área como o multitela da TV: duas lado a lado, três com a última no meio, quatro em quadro. */
@Composable internal fun Tiled(n: Int, gap: Int = 8, first: Float = 1f, cell: @Composable (Int) -> Unit) = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(gap.dp), Alignment.CenterHorizontally) {
    if (n == 1) { Box(Modifier.fillMaxSize()) { cell(0) }; return@Column }
    Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(gap.dp)) { (0 until minOf(n, 2)).forEach { i -> Box(Modifier.weight(if (i == 0) first else 1f).fillMaxHeight()) { cell(i) } } }
    if (n > 2) Row(Modifier.fillMaxWidth(if (n == 3) .5f else 1f).weight(1f), Arrangement.spacedBy(gap.dp)) { (2 until n).forEach { i -> Box(Modifier.weight(1f).fillMaxHeight()) { cell(i) } } } }

// ---------- um monitor do multitelas ----------
@Composable fun WallScreen(vm: AppVm, side: Int) {
    val where = LocalWhere.current; var bar by remember { mutableStateOf(true) }; var touch by remember { mutableIntStateOf(0) }; val req = remember { FocusRequester() }; var leave by remember { mutableLongStateOf(0L) }
    val picking = Wall.picking?.takeIf { it.side == side }; val here = Wall.on(side); val big = Wall.big[side]?.takeIf { it in here }; val stats = Wall.stats == side
    LaunchedEffect(bar, touch) { if (bar) { delay(3_000); bar = false } }
    LaunchedEffect(picking) { if (picking == null) { delay(60); runCatching { req.requestFocus() } } }
    Back.Handle(true) { when { picking != null -> Wall.picking = null; big != null -> Wall.big[side] = null; System.currentTimeMillis() - leave < 3_000 -> Wall.close(); else -> { leave = System.currentTimeMillis(); Wall.say("Volte mais uma vez para fechar o multitelas") } } }
    Box(Modifier.fillMaxSize().background(C.ink).onMouse { bar = true; touch++ }.focusRequester(req).onPreviewKeyEvent { k ->
        if (picking != null) return@onPreviewKeyEvent false
        val e = k.awtEventOrNull ?: return@onPreviewKeyEvent false; val s = Wall.sound; val c = e.keyCode
        when { videoKey(k, where) -> true; c in K.VK_1..K.VK_4 -> { if (e.id == K.KEY_PRESSED) Wall.tiles.getOrNull(c - K.VK_1)?.takeIf { it.item != null }?.let(Wall::hear); true }
            c == K.VK_SPACE && s?.reel != null -> { if (e.id == K.KEY_PRESSED && Held.of(c) == 0) Wall.toggle(s); true }
            c == K.VK_LEFT && s?.reel != null -> { if (e.id == K.KEY_PRESSED) Wall.seek(s, s.reel!!.pos - 10_000); true }; c == K.VK_RIGHT && s?.reel != null -> { if (e.id == K.KEY_PRESSED) Wall.seek(s, s.reel!!.pos + 10_000); true }
            else -> false } }.focusTarget()) {
        val n = here.size + if (stats) 1 else 0
        Box(Modifier.fillMaxSize().padding(if (big != null || n == 1) 0.dp else 6.dp)) {
            if (big != null) key(big) { Cell(vm, big, bar) }
            else Tiled(n, 6, if (n == 2 && stats) 1.75f else 1f) { i -> val t = here.getOrNull(i); if (t != null) key(t) { Box(Modifier.fillMaxSize(), Alignment.Center) { Box(if (n == 2) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()) { Cell(vm, t, bar) } } } else StatsWall(vm) } }
        // As opções do monitor inteiro, no alto.
        AnimatedVisibility(bar && picking == null, Modifier.align(Alignment.TopCenter).padding(top = 12.dp), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
            Row(Modifier.clip(Pill).background(Color(0xF01C212B)).border(1.dp, Color(0x26FFFFFF), Pill).padding(5.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
                if (Wall.tiles.size < Wall.MOST) Mini(Icons.Rounded.Add, "Mais uma tela") { Wall.add(side) }
                Mini(Icons.Rounded.BarChart, if (Wall.stats >= 0) "Tirar estatísticas" else "Estatísticas") { Wall.numbers(if (screens().size > 1) 1 - side else side) }
                if (screens().size > 1) Mini(Icons.Rounded.SwapHoriz, "Trocar monitores") { Wall.swap() }
                VolumeStrip()
                Mini(Icons.Rounded.PictureInPictureAlt, "Janelinha") { Wall.shrink(true) }
                Mini(if (WallFull.on[side]) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (WallFull.on[side]) "Janela" else "Tela cheia") { Full.turn(where) }
                Mini(Icons.Rounded.Close, "Fechar") { Wall.close() } } }
        if (picking != null) CompositionLocalProvider(LocalFocusMemory provides remember(picking) { FocusMemory() }) { WallPicker(vm, picking) }
        VolumeNote(); HouseMark(vm)
        var note by remember { mutableStateOf<String?>(null) }; LaunchedEffect(Wall.turn) { note = Wall.note; if (note != null) { delay(4_500); note = null; Wall.note = null } }
        AnimatedVisibility(note != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp), enter = fadeIn(), exit = fadeOut()) { Box(Modifier.widthIn(max = 620.dp).clip(Soft).background(Color(0xF71C212B)).padding(20.dp, 12.dp)) { T(note ?: Wall.note.orEmpty(), 14.sp, bold = true, lines = 3) } }
    }
}
@Composable private fun Mini(icon: ImageVector, label: String, click: () -> Unit) { var hot by remember { mutableStateOf(false) }
    Row(Modifier.clip(Pill).background(if (hot) C.text else Color.Transparent).onPointerEvent(PointerEventType.Enter) { hot = true }.onPointerEvent(PointerEventType.Exit) { hot = false }.pointerHoverIcon(PointerIcon.Hand).mouseTap(click).padding(11.dp, 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Ico(icon, 17.dp, if (hot) C.ink else C.text); T(label, 12.sp, if (hot) C.ink else C.text, true) } }

/** Uma tela: clique dá o som a ela, dois cliques a deixam no monitor todo, o lápis troca o que passa. */
@Composable private fun Cell(vm: AppVm, t: Tile, bar: Boolean) {
    var over by remember { mutableStateOf(false) }; val item = t.item; val live = t.live; val reel = t.reel; val mine = Wall.sound === t && item != null; val alone = Wall.tiles.count { it.item != null } < 2; val big = Wall.big[t.side] === t
    var fresh by remember { mutableStateOf(false) }; LaunchedEffect(mine) { if (mine && !alone) { fresh = true; delay(2_500) }; fresh = false }
    Box(Modifier.fillMaxSize().clip(if (big) androidx.compose.ui.graphics.RectangleShape else Round).background(if (item == null) Color(0xFF12161F) else Color.Black).then(if (!big && (mine && !alone || over && item == null)) Modifier.border(2.dp, if (mine) C.accent else C.text, Round) else Modifier)
        .onPointerEvent(PointerEventType.Enter) { over = true }.onPointerEvent(PointerEventType.Exit) { over = false }
        .then(if (item != null) Modifier.wheelVolume() else Modifier).mouseTap({ if (item == null) Wall.picking = t else if (t.live?.status == LivePlayer.Status.FAILED || t.reel?.failed == true) Wall.retry(t) else Wall.hear(t) }, { if (item != null) Wall.grow(t) })) {
        if (item == null) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Ico(Icons.Rounded.Add, 38.dp, if (over) C.accent else C.dim); T("Escolher o que passar aqui", 15.sp, if (over) C.text else C.dim, true); T("Jogo, canal, filme ou série", 12.sp, C.dim) }
        else {
            Box(Modifier.fillMaxSize().padding(if (mine && !alone && !big) 2.dp else 0.dp)) { if (reel != null) { Picture(reel.player, back = Color.Black); if (reel.player.cue.isNotEmpty()) Caption(reel.player.cue, vm.subStyle, if (big || Wall.on(t.side).size == 1) 1f else .6f) } else if (live != null) LiveVideo(live) }
            val bad = live?.status == LivePlayer.Status.FAILED || reel?.failed == true
            val wait = if (item.kind == Kind.LIVE) live?.status != LivePlayer.Status.PLAYING else reel == null || reel.loading
            if (bad || wait) Box(Modifier.align(Alignment.Center).clip(Round).background(veil).padding(14.dp, 8.dp)) { T(if (bad) (if (Wall.full(item) != null) "O provedor não liberou mais uma tela" else "Não abriu. Clique para tentar de novo") else "Abrindo ${if (item.kind == Kind.LIVE) item.name else item.title}…", 13.sp, if (bad) C.accent else C.dim, true) }
            AnimatedVisibility(fresh && !(over && bar), Modifier.align(Alignment.TopStart).padding(12.dp), enter = fadeIn(), exit = fadeOut()) { Row(Modifier.clip(Pill).background(veil).padding(10.dp, 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.VolumeUp, 15.dp, C.accent); T("Som desta tela", 11.sp, bold = true) } }
        }
        AnimatedVisibility(over && bar, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) { Column(Modifier.fillMaxWidth().fade(0f to Color.Transparent, 1f to Color(0xF00B0D12), vertical = true).padding(12.dp, 26.dp, 12.dp, 10.dp), Arrangement.spacedBy(6.dp)) {
            if (reel != null) { var at by remember { mutableStateOf<Float?>(null) }; SeekTip(at, reel.total)
                Box(Modifier.fillMaxWidth().height(12.dp).pointerHoverIcon(PointerIcon.Hand).slide({ at = it }) { if (reel.total > 0) Wall.seek(t, (it * reel.total).toLong()) }, Alignment.Center) { Bar(if (reel.total > 0) reel.pos.toFloat() / reel.total else 0f, Modifier.fillMaxWidth(), C.accent) } }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                if (reel != null) { Dot(Icons.Rounded.Replay10) { Wall.seek(t, reel.pos - 10_000) }; Dot(if (reel.playing && !reel.over) Icons.Rounded.Pause else Icons.Rounded.PlayArrow) { Wall.toggle(t) }; Dot(Icons.Rounded.Forward10) { Wall.seek(t, reel.pos + 10_000) }; if (reel.index < reel.items.lastIndex) Dot(Icons.Rounded.SkipNext) { reel.player.seekToNextMediaItem() } }
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) { if (item != null) { T(t.game?.title ?: if (item.kind == Kind.LIVE) item.name else item.title, 13.sp, bold = true); val x = if (t.game != null) item.name else reel?.now?.subtitle.orEmpty(); if (x.isNotEmpty()) T(x, 11.sp, C.dim) } }
                if (item != null) { if (mine) VolumeBar { i, _, go -> Dot(i, true, go) } else Dot(Icons.Rounded.VolumeOff) { Wall.hear(t) }; Dot(Icons.Rounded.Edit) { Wall.picking = t } }
                if (screens().size > 1) Dot(Icons.Rounded.ScreenShare) { Wall.move(t) }
                if (item != null) Dot(if (big) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen) { Wall.grow(t) }
                Dot(Icons.Rounded.Close) { Wall.drop(t) } } } }
    }
}
@Composable private fun Dot(icon: ImageVector, on: Boolean = false, click: () -> Unit) { var hot by remember { mutableStateOf(false) }
    Box(Modifier.size(32.dp).clip(Pill).background(if (hot) C.text else Color.Transparent).onPointerEvent(PointerEventType.Enter) { hot = true }.onPointerEvent(PointerEventType.Exit) { hot = false }.pointerHoverIcon(PointerIcon.Hand).mouseTap(click), Alignment.Center) { Ico(icon, 19.dp, if (hot) C.ink else if (on) C.accent else C.text) } }

/** As telas todas na janelinha: o clique numa delas passa o som para ela. */
@Composable fun WallLittle() { val l = Wall.tiles.filter { it.item != null }; if (l.isEmpty()) return
    Tiled(l.size, 3) { i -> val t = l.getOrNull(i) ?: return@Tiled; key(t) { val mine = Wall.sound === t && l.size > 1
        Box(Modifier.fillMaxSize().background(Color.Black).then(if (mine) Modifier.border(2.dp, C.accent) else Modifier).mouseTap({ Wall.hear(t) }, { Wall.shrink(false) }).padding(if (mine) 2.dp else 0.dp)) { val r = t.reel; if (r != null) Picture(r.player, back = Color.Black) else t.live?.let { LiveVideo(it) } } } } }

// ---------- o que passar ----------
private enum class Pick(val label: String, val icon: ImageVector, val kind: Int) { GAMES("Jogos", Icons.Rounded.SportsSoccer, -1), LIVE("Canais", Icons.Rounded.Sensors, Kind.LIVE), MOVIES("Filmes", Icons.Rounded.Movie, Kind.MOVIE), SERIES("Séries", Icons.Rounded.Tv, Kind.SERIES) }
@Composable private fun WallPicker(vm: AppVm, t: Tile) {
    var tab by remember { mutableStateOf(when (t.item?.kind) { Kind.MOVIE -> Pick.MOVIES; Kind.SERIES -> Pick.SERIES; Kind.LIVE -> if (t.game != null) Pick.GAMES else Pick.LIVE; else -> if (vm.allGames.any { it.channel != null && (vm.scores[it.game?.key] ?: it.game)?.live == true }) Pick.GAMES else Pick.LIVE }) }
    var q by remember { mutableStateOf("") }; var show by remember { mutableStateOf<Item?>(null) }; var game by remember { mutableStateOf<Highlight?>(null) }
    Back.Handle(show != null || game != null) { show = null; game = null }
    Box(Modifier.fillMaxSize().background(Color(0xFA0B0D12)).mouseTap({})) { Column(Modifier.fillMaxSize().padding(start = 40.dp, top = 24.dp, end = 40.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Round1(Icons.Rounded.ArrowBack) { if (show != null || game != null) { show = null; game = null } else Wall.picking = null }
            Row(Modifier.clip(Pill).background(Color(0x990B0D12)).border(1.dp, Color(0x26FFFFFF), Pill).padding(4.dp), Arrangement.spacedBy(2.dp)) { Pick.entries.forEach { p -> Focusable("p$p", { tab = p; show = null; game = null }, shape = Pill, first = p == tab, bg = if (p == tab) C.tile else Color.Transparent) { f -> Row(Modifier.padding(14.dp, 7.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Ico(p.icon, 17.dp, if (f) C.ink else C.text); T(p.label, 14.sp, if (f) C.ink else if (p == tab) C.text else C.dim, true) } } } }
            Spacer(Modifier.weight(1f)); if ((tab != Pick.GAMES || game != null) && show == null) key(tab, game?.key) { LaunchedEffect(Unit) { q = "" }; Box(Modifier.offset(y = (-7).dp)) { Field("", q, { q = it }, hint = "Pesquisar ${if (game != null) "canais" else tab.label.lowercase()}", width = 250.dp) } } }
        Box(Modifier.fillMaxSize().padding(top = 14.dp)) { val s = show; val g = game
            when { g != null -> Channels(vm, t, g, q); s != null -> Episodes(vm, t, s); tab == Pick.GAMES -> Games(vm, t) { game = it }; tab == Pick.LIVE -> Lives(vm, t, q); else -> key(tab) { Titles(vm, t, tab.kind, q) { show = it } } } }
    } }
}
@Composable private fun Games(vm: AppVm, t: Tile, more: (Highlight) -> Unit) {
    LaunchedEffect(Unit) { vm.loadDay(0, true) }; val now = vm.clock
    val l = (vm.agendas[0].orEmpty() + vm.allGames).filter { it.game != null }.distinctBy { it.game!!.key }.map { it to (vm.scores[it.game!!.key] ?: it.game!!) }.filter { (h, g) -> !g.over && (g.live || g.start > now - 3 * 3_600_000 && g.start < now + 14 * 3_600_000) && (h.channel != null || h.maybe.isNotEmpty() || Near.of(h).isNotEmpty()) }.sortedWith(compareBy({ !it.second.live }, { it.second.start }))
    if (l.isEmpty()) { T(if (vm.agendas[0] == null) "Buscando os jogos…" else "Nenhum jogo de hoje passa nos canais da sua lista.", 15.sp, C.dim); return }
    LazyVerticalGrid(GridCells.Adaptive(204.dp), Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(4.dp, 4.dp, 4.dp, 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(l, key = { it.first.key }) { (h, g) ->
        Focusable("j${h.key}", { val c = (listOfNotNull(h.channel) + h.maybe).distinctBy { it.id }; if (c.size == 1 && (Near.sure(h) || Near.all(h).size == 1)) Wall.put(t, c[0], h) else more(h) }, Modifier.fillMaxWidth().height(104.dp), shape = Soft, ring = true, zoom = 1.04f, bg = Color(0xE610141D)) { val (a, b) = g.colors
            Stadium(a, b, Modifier.fillMaxSize(), .5f, false); Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft))
            Column(Modifier.fillMaxSize().padding(11.dp, 8.dp), Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) { T(g.league, 10.sp, C.dim, true, modifier = Modifier.weight(1f)); if (g.live) LiveBadge() else T(hour(g.start), 11.sp, C.accent, true) }
                if (g.pair) listOf(Triple(g.homeLogo, g.home, g.homeScore), Triple(g.awayLogo, g.away, g.awayScore)).forEach { (p, n, s) -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Pic(p, Modifier.size(19.dp), ContentScale.Fit); T(n, 13.sp, bold = true, modifier = Modifier.weight(1f)); if (g.live) T(s, 13.sp, bold = true) } } else T(g.title, 13.sp, bold = true, lines = 2)
                T(h.channel?.name?.takeIf { Near.sure(h) } ?: Near.all(h).size.let { "$it ${if (it == 1) "canal possível" else "canais possíveis"}" }, 10.sp, C.dim) } } } }
}
@Composable private fun Channels(vm: AppVm, t: Tile, h: Highlight, q: String) { val found = foundChannels(vm, q); val l = (found ?: Near.all(h)).filter(Wall::allowed)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { T(h.title, 22.sp, bold = true); T(if (found != null) "Resultado da busca" else Near.note(h), 14.sp, C.dim, lines = 2)
        LazyColumn(Modifier.focusGroup(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { itemsIndexed(l, key = { _, c -> c.id }) { n, c -> ChannelRow(vm, c, {}, n == 0 && found == null, pick = { Wall.put(t, it, h) }, onHero = {}) } } } }
@Composable private fun Lives(vm: AppVm, t: Tile, q: String) { var cat by remember { mutableStateOf<String?>(null) }
    val cats by produceState<List<Shortcut>>(emptyList()) { val ids = vm.ids(); value = shortcuts(vm, ids) + vm.repo.dao.categories(ids, Kind.LIVE).map { Shortcut(it.category, it.category, it.n) }; cat = value.firstOrNull()?.key }
    val chs by produceState<List<Item>>(emptyList(), cat, q) { val ids = vm.ids(); value = (if (q.trim().length > 1) { delay(220); vm.repo.find(ids, q).flatMap { it.items }.filter { it.kind == Kind.LIVE }.distinctBy { it.id } } else cat?.let { channelsOf(vm, ids, it, 1000) }.orEmpty()).filter(Wall::allowed) }
    Row(Modifier.fillMaxSize()) {
        if (q.trim().length < 2) LazyColumn(Modifier.width(200.dp).focusGroup(), contentPadding = PaddingValues(bottom = 60.dp)) { items(cats) { s -> val c = s.key; Focusable("mc$c", { cat = c }, Modifier.width(188.dp), bg = if (c == cat) C.tile else Color.Transparent) { f -> T(s.label, 14.sp, if (f) C.ink else if (c == cat) C.text else C.dim, true, modifier = Modifier.padding(12.dp, 8.dp)) } } }
        LazyColumn(Modifier.weight(1f).focusGroup(), contentPadding = PaddingValues(start = 10.dp, bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { items(chs, key = { it.id }) { c -> ChannelRow(vm, c, {}, pick = { Wall.put(t, it) }, onHero = {}) } } } }
@Composable private fun Titles(vm: AppVm, t: Tile, kind: Int, q: String, series: (Item) -> Unit) {
    val l by produceState<List<Item>>(emptyList(), q) { val ids = vm.ids(); value = (if (q.trim().length > 1) { delay(220); vm.repo.find(ids, q).flatMap { it.items }.filter { it.kind == kind } } else { val going = vm.repo.dao.progress(ids).filter { it.kind == kind }.mapNotNull { vm.repo.dao.item(it.sourceId, it.kind, it.rid) }.take(10); going + vm.hot(kind) + vm.repo.dao.recent(ids, kind, 120) }).distinctBy { it.id }.filter(Wall::allowed) }
    LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(5.dp, 5.dp, 5.dp, 40.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(l, key = { it.id }) { i ->
        Focusable("f${i.key}", { if (kind == Kind.SERIES) series(i) else Wall.put(t, i) }, Modifier.fillMaxWidth().aspectRatio(.68f), bg = C.tile, ring = true, zoom = 1.05f) { f -> PicOrName(i.logo, i.title, Modifier.fillMaxSize()); if (vm.isDone(i)) SeenBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
            if (f) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xD90B0D12)).padding(7.dp, 5.dp)) { T(i.title, 11.sp, bold = true, lines = 2) } } } } }
@Composable private fun Episodes(vm: AppVm, t: Tile, i: Item) { var bad by remember { mutableStateOf(false) }; var season by remember { mutableIntStateOf(-1) }
    val eps by produceState<List<Episode>>(emptyList(), i.id) { try { value = vm.episodes(i) } catch (e: java.io.IOException) { bad = true } catch (e: UserError) { bad = true } }
    val last by produceState<Progress?>(null, i.id) { value = vm.repo.dao.progressOf(i.sourceId, i.kind, i.rid).firstOrNull() }
    LaunchedEffect(eps, last) { if (season < 0 && eps.isNotEmpty()) season = last?.season?.takeIf { s -> eps.any { it.season == s } } ?: eps.first().season }
    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(10.dp)) { T(i.title, 24.sp, bold = true); if (eps.isEmpty()) { T(if (bad) "Não consegui buscar os episódios agora." else "Buscando os episódios…", 14.sp, C.dim); return@Column }
        Row(Modifier.focusGroup(), Arrangement.spacedBy(6.dp)) { last?.let { p -> eps.firstOrNull { it.season == p.season && it.number == p.number } }?.let { e -> Btn("Continuar T${e.season} E${e.number}", Icons.Rounded.PlayArrow, true) { Wall.episode(t, i, eps, e) } }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(eps.map { it.season }.distinct()) { s -> Btn("Temporada $s", primary = false, id = "t$s") { season = s } } } }
        LazyColumn(Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { items(eps.filter { it.season == season }, key = { it.number }) { e -> Focusable("e${e.season}-${e.number}", { Wall.episode(t, i, eps, e) }, Modifier.fillMaxWidth(), shape = Soft, bg = C.tileSoft) { f -> val ink = if (f) C.ink else C.text
            Row(Modifier.padding(8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Pic(e.image.ifEmpty { i.logo }, Modifier.size(104.dp, 58.dp).clip(Round)); Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { T("${e.number}. ${e.title}", 14.sp, ink, true); if (e.plot.isNotEmpty()) T(e.plot, 11.sp, ink.copy(alpha = .75f), lines = 2) } } } } } } }

// ---------- estatísticas ----------
/** Os números de até dois jogos, um ao lado do outro. */
@Composable private fun StatsWall(vm: AppVm) { val l = Wall.games
    CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory().apply { pending = false } }) {
        if (l.isEmpty()) NoGame(vm) else Row(Modifier.fillMaxSize().clip(Round), Arrangement.spacedBy(6.dp)) { l.forEach { h -> key(h.game!!.key) { Box(Modifier.weight(1f).fillMaxHeight().clip(Round)) { GameStats(vm, h) } } } } } }
@Composable private fun NoGame(vm: AppVm) { val now = vm.clock; LaunchedEffect(Unit) { vm.loadDay(0, true) }
    val l = (vm.agendas[0].orEmpty() + vm.allGames).filter { it.game != null }.distinctBy { it.game!!.key }.filter { h -> val g = vm.scores[h.game!!.key] ?: h.game; g.live || !g.over && g.start - now in 0..6 * 3_600_000L }.sortedBy { (vm.scores[it.game!!.key] ?: it.game).let { g -> if (g.live) 0L else g.start } }.take(12)
    Stadium(Color(0xFF3B2A6B), Color(0xFF14507A), Modifier.fillMaxSize(), .45f)
    Column(Modifier.fillMaxSize().padding(40.dp, 70.dp, 40.dp, 20.dp), Arrangement.spacedBy(8.dp)) { T("Estatísticas do jogo", 26.sp, bold = true); T("Coloque um jogo em uma das telas e os números aparecem aqui sozinhos. Ou escolha um para acompanhar:", 14.sp, C.dim, lines = 2)
        LazyVerticalGrid(GridCells.Adaptive(190.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(l, key = { it.key }) { h -> MiniTile(vm, h, "n${h.key}", false) { Wall.follow = it } } } } }

private enum class Tab3(val label: String) { STATS("Números"), PLAYS("Lances"), TEAMS("Times") }
@Composable private fun GameStats(vm: AppVm, h: Highlight) = BoxWithConstraints(Modifier.fillMaxSize()) { val game = h.game!!; val wide = maxWidth > 700.dp; val low = maxHeight < 330.dp
    var m by remember { mutableStateOf<Match?>(null) }; var tried by remember { mutableStateOf(false) }; var part by remember { mutableStateOf(Tab3.STATS) }
    Every(h.key) { vm.repo.match(game)?.let { m = it }; tried = true; if (m?.state == "post") 3_600_000L else if (m == null) 20_000L else 25_000L }
    val g = vm.scores[game.key] ?: game; val x = m; val (hc, ac) = g.colors; val id = game.key
    Stadium(hc, ac, Modifier.fillMaxSize(), .6f); Box(Modifier.fillMaxSize().background(C.ink.copy(alpha = .5f)))
    Column(Modifier.fillMaxSize().padding(16.dp, if (low) 10.dp else 22.dp, 16.dp, 12.dp), Arrangement.spacedBy(if (low) 6.dp else 12.dp), Alignment.CenterHorizontally) {
        T(listOf(g.league, g.stage).filter { it.isNotEmpty() }.distinct().joinToString("  •  "), 12.sp, C.dim, true)
        if (g.pair) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { val crest = if (wide) 92.dp else if (low) 34.dp else 60.dp
            @Composable fun RowScope.team(n: String, logo: String?) = Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Pic(logo, Modifier.size(crest), ContentScale.Fit); T(n, if (wide) 19.sp else 14.sp, bold = true) }
            val pre = x?.state == "pre" || x == null && !g.live && !g.over
            team(g.home, g.homeLogo); Column(Modifier.width(if (wide) 240.dp else 150.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { T(if (pre) hour(g.start) else "${x?.homeScore?.ifEmpty { null } ?: g.homeScore.ifEmpty { "0" }}  x  ${x?.awayScore?.ifEmpty { null } ?: g.awayScore.ifEmpty { "0" }}", if (wide) 50.sp else 32.sp, bold = true)
                T(if (pre) "Pré-jogo" else (x?.clock ?: g.clock).ifEmpty { if (g.over) "Encerrado" else "Ao vivo" }, 13.sp, C.accent, true) }; team(g.away, g.awayLogo) } else T(g.title, 22.sp, bold = true)
        if (x == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { T(if (tried) "Não consegui buscar os números. Tento de novo daqui a pouco." else "Buscando os números do jogo…", 14.sp, C.dim, lines = 2) }; return@Column }
        // Numa tela larga cabem as três partes juntas; dividida, uma de cada vez.
        if (wide) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp)) { Tab3.entries.forEach { p -> Column(Modifier.weight(1f).fillMaxHeight()) { T(p.label, 14.sp, C.dim, true, modifier = Modifier.padding(6.dp, 0.dp, 0.dp, 6.dp)); Part3(p, g, x, id, hc, ac) } } }
        else { Row(Modifier.clip(Pill).background(Color(0x990B0D12)).padding(3.dp)) { Tab3.entries.forEach { p -> Focusable("$id$p", { part = p }, shape = Pill, bg = if (p == part) C.tile else Color.Transparent) { f -> T(p.label, 13.sp, if (f) C.ink else if (p == part) C.text else C.dim, true, modifier = Modifier.padding(16.dp, 6.dp)) } } }; key(part) { Part3(part, g, x, id, hc, ac) } }
    } }
@Composable private fun Part3(p: Tab3, g: Game, x: Match, id: String, hc: Color, ac: Color) = Box(Modifier.fillMaxSize().clip(Soft).background(Color(0xD911151D)).border(1.dp, Color(0x1FFFFFFF), Soft).padding(8.dp)) {
    val none = when (p) { Tab3.STATS -> if (x.stats.isEmpty() && x.leaders.isEmpty()) (if (x.state == "pre") "Os números aparecem aqui quando o jogo começar." else "Este jogo ainda não tem números para mostrar.") else null; Tab3.PLAYS -> if (x.events.isEmpty() && x.feed.isEmpty()) (if (x.state == "pre") "Os lances aparecem aqui durante o jogo." else "Nenhum lance informado neste jogo.") else null; Tab3.TEAMS -> if (x.home == null && x.away == null) (if (x.state == "pre") "A escalação ainda não saiu." else "Escalação não informada neste jogo.") else null }
    if (none != null) { T(none, 13.sp, C.dim, lines = 3, modifier = Modifier.align(Alignment.Center).padding(16.dp)); return@Box }
    LazyColumn(Modifier.fillMaxSize()) { when (p) {
        Tab3.STATS -> { itemsIndexed(x.stats) { i, s -> StatRow("$id-s$i", s, hc, ac, 48.dp) }
            itemsIndexed(x.leaders) { _, l -> Column(Modifier.fillMaxWidth().padding(10.dp, 6.dp), Arrangement.spacedBy(3.dp)) { T(l.label, 11.sp, C.dim, true); listOf(l.home to g.homeLogo, l.away to g.awayLogo).forEach { (s, logo) -> Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Pic(logo, Modifier.size(16.dp), ContentScale.Fit); T(s.name.ifEmpty { "Sem dados" }, 12.sp, modifier = Modifier.weight(1f)); T(s.text, 12.sp, bold = true) } } } } }
        Tab3.PLAYS -> items(x.events.ifEmpty { x.feed }) { e -> Row(Modifier.fillMaxWidth().padding(10.dp, 6.dp), Arrangement.spacedBy(6.dp)) { e.home?.let { Pic(if (it) g.homeLogo else g.awayLogo, Modifier.size(18.dp), ContentScale.Fit) }
            Column(Modifier.weight(1f)) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { T(e.time, 11.sp, C.accent, true); Mark(e.kind, g.path) }; T(e.score, 12.sp, bold = true) }; T(e.text, 12.sp, bold = e.kind == Play.Kind.GOAL, lines = 3) } } }
        Tab3.TEAMS -> listOfNotNull(x.home, x.away).forEach { l -> item { T(l.team + if (l.formation.isEmpty()) "" else "  ·  ${l.formation}", 13.sp, C.accent, true, modifier = Modifier.padding(10.dp, 8.dp, 10.dp, 4.dp)) }
            items(l.players.sortedBy { !it.starter }) { y -> Row(Modifier.padding(10.dp, 4.dp)) { T(y.number, 12.sp, C.dim, true, modifier = Modifier.width(28.dp)); T(y.name, 12.sp, if (y.starter) C.text else C.dim, y.starter) } } } } } }
