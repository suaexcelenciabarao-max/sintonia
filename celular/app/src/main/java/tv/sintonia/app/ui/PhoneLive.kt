package tv.sintonia.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.Recorder
import tv.sintonia.app.Screen
import tv.sintonia.app.Stage
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer

/** Canais no celular: a lista e, por cima dela, o canal aberto. */
@Composable internal fun PhoneLive(vm: AppVm, /** o canal aberto, por cima da lista */ full: Boolean) {
    var cats by remember { mutableStateOf<List<Shortcut>?>(null) }; var cat by remember { mutableStateOf(vm.liveCategory ?: FEATURED) }
    var channels by remember { mutableStateOf<List<Item>>(emptyList()) }; var loaded by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(vm.revision) { val ids = vm.ids(); cats = listOf(Shortcut(FEATURED, if (vm.kids) "Passando agora" else "Em destaque")) + shortcuts(vm, ids) + vm.repo.dao.categories(ids, Kind.LIVE).map { Shortcut(it.category, it.category, it.n) }
        if (cats!!.none { it.key == cat }) cat = FEATURED }
    LaunchedEffect(cat, vm.revision) { vm.liveCategory = cat; channels = channelsOf(vm, vm.ids(), cat); loaded = cat }
    // Voltou de outra página com o canal já parado: abre de novo o que estava passando.
    LaunchedEffect(Unit) { if (full && vm.live.player == null) { val c = vm.lastChannel?.split("/", limit = 2)?.let { (s, r) -> s.toLongOrNull()?.takeIf { it in vm.ids() }?.let { vm.repo.dao.item(it, Kind.LIVE, r) } }; if (c != null) vm.preview(c) else vm.back() } }
    DisposableEffect(Unit) { onDispose { if (!vm.held && !(vm.stack.last() == Screen.Live && vm.fullscreen)) vm.live.stop() } }
    if (full) PhonePlayer(vm, if (loaded == cat) channels else emptyList()) else Lists(vm, cats, cat, channels.takeIf { loaded == cat }) { cat = it }
}

@Composable private fun Lists(vm: AppVm, cats: List<Shortcut>?, cat: String, channels: List<Item>?, pick: (String) -> Unit) {
    val scope = rememberCoroutineScope(); var asked by remember { mutableStateOf<Shortcut?>(null) }
    asked?.let { a -> Menu(a.label, if (a.n == 1) "1 canal" else "${a.n} canais", { asked = null }, if (virtual(a.key)) listOfNotNull<Pair<String, () -> Unit>>("Organizar favoritos e grupos" to { vm.open(Screen.Organize(groupOf(a.key))) }, if (a.key == RECENT) "Limpar os vistos há pouco" to { vm.clearChannels(); Unit } else null)
        else listOf<Pair<String, () -> Unit>>("Criar grupo com estes canais" to { scope.launch { val c = channelsOf(vm, vm.ids(), a.key); vm.newGroup(a.label) { g -> vm.setAll(g, c, true) } }; Unit },
            "Esconder esta categoria" to { scope.launch { vm.ids().forEach { vm.repo.dao.hide(Hidden(it, Kind.LIVE, a.key)) }; vm.changed(); vm.message = "${a.label} saiu daqui. Para trazer de volta: Configurações, Listas." }; Unit }, "Organizar favoritos e grupos" to { vm.open(Screen.Organize()) })) }
    BackHandler(cat != FEATURED) { pick(FEATURED) }
    val open = rememberHighlightOpener(vm)
    Column(Modifier.fillMaxSize()) {
        val row = rememberLazyListState(); LaunchedEffect(cats, cat) { cats?.indexOfFirst { it.key == cat }?.takeIf { it >= 0 }?.let { row.animateScrollToItem((it - 1).coerceAtLeast(0)) } }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(cats.orEmpty(), key = { it.key }) { s -> val on = s.key == cat
                Focusable("cat${s.key}", { pick(s.key) }, shape = Pill, bg = if (on) C.accent else C.tileSoft, onLong = if (s.key == FEATURED || vm.kids) null else ({ asked = s })) { T(s.label, 13.sp, if (on) C.ink else C.text, true, modifier = Modifier.padding(15.dp, 9.dp)) } }
        }
        val topic = remember(cat) { if (virtual(cat)) null else Highlights.topic(cat) }
        val best by key(cat) { produceState<List<Highlight>?>(if (virtual(cat) || vm.kids) emptyList() else vm.best["${vm.me.id}/$cat"]?.filter { it.stop > vm.clock }, vm.highlights, vm.revision) { if (!virtual(cat) && !vm.kids) value = vm.repo.categoryHighlights(vm.ids(), cat, vm.highlights).also { vm.best["${vm.me.id}/$cat"] = it } } }
        if (cat == FEATURED) Featured(vm, open)
        else if (channels == null) Box(Modifier.fillMaxSize(), Alignment.Center) { T("Carregando…", 15.sp, C.dim) }
        else key(cat) {
            val events = remember(vm.highlights, best) { (if (topic == null) best.orEmpty() else (best.orEmpty() + vm.highlights.filter { it.topic == topic }).distinctBy { it.title to it.start }.distinctBy { it.key }).sortedBy { if (it.channel != null) 0 else 1 }.take(16).sortedBy { it.start } }
            LazyColumn(Modifier.fillMaxSize(), topList(events.isEmpty()), contentPadding = PaddingValues(bottom = 24.dp)) {
                // O lugar dos destaques existe desde o começo: chegando depois, eles entrariam escondidos acima dos canais.
                item(key = "\u0000destaques") { if (events.isEmpty()) { if (best == null) Waiting("Destaques") else Spacer(Modifier.height(1.dp)) } else Shelf(vm, remember(events) { RowSpec("Destaques", events.map { EventCard(it) }) }, false, open) { _, _, _ -> } }
                if (channels.isEmpty()) item(key = "\u0000nada") { T("Nada aqui ainda.", 15.sp, C.dim, modifier = Modifier.padding(16.dp, 20.dp)) }
                items(channels, key = { it.id }) { c -> ChannelLine(vm, c) }
            }
        }
    }
}

/** Guarda o lugar de uma fileira que ainda está chegando. */
@Composable private fun Waiting(title: String) = Column(Modifier.fillMaxWidth().height(182.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) { T(title, 17.sp, bold = true, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.wrapContentWidth(Alignment.Start, true), Arrangement.spacedBy(12.dp)) { repeat(2) { Box(Modifier.size(236.dp, 124.dp).clip(Round).background(C.tileSoft)) } } }

/** Destaques da semana, um dia por fileira, e o que está no ar agora. */
@Composable private fun Featured(vm: AppVm, open: (Highlight) -> Unit) {
    val air by produceState<List<Card>?>(null, vm.revision, vm.clock / 300_000) { val ids = vm.ids()
        value = if (vm.kids) kidChannels(vm).map { (c, p) -> if (p != null) AirCard(c, p) else ChannelCard(c) }
        else { val mine = vm.repo.dao.favorites(ids, Kind.LIVE).take(4).mapNotNull { c -> vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock }?.let { AirCard(c, it) } }; (mine + vm.repo.onAir(ids, 16).map { AirCard(it.first, it.second) }).distinctBy { it.id }.take(16) } }
    val rows = remember(air, vm.highlights, vm.kids) { listOf(RowSpec("No ar agora", air.orEmpty())) + (if (vm.kids) emptyList() else once(vm.highlights).groupBy { day(it.start, vm.clock) }.map { (d, l) -> RowSpec(d, l.map { EventCard(it) }) }) }
    if (rows.all { it.cards.isNullOrEmpty() }) { Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) { T(if (vm.kids) { if (air == null) "Carregando…" else "Nada passando agora. Escolha uma categoria acima." } else if (air == null || vm.highlights.isEmpty() && !vm.highlightsReady) "Buscando os destaques…" else "Escolha uma categoria acima para ver os canais.", 15.sp, C.dim, lines = 2) }; return }
    val full = rows.filter { !it.cards.isNullOrEmpty() }
    LazyColumn(Modifier.fillMaxSize(), topList(full[0].title), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { if (air == null) item(key = "No ar agora") { Waiting("No ar agora") }; items(full, key = { it.title }) { r -> Shelf(vm, r, false, open) { _, _, _ -> } } }
}

/** Um canal na lista: logotipo, o que passa agora e quanto falta. */
@Composable internal fun ChannelLine(vm: AppVm, c: Item, go: (() -> Unit)? = null) {
    val guide by produceState<List<Programme>?>(null, c.id, vm.revision, vm.clock) { value = vm.guide(c).filter { it.stop > vm.clock }.take(2) }
    val now = guide?.firstOrNull()?.takeIf { it.start <= vm.clock }; val next = guide?.firstOrNull { it.start > vm.clock }; val on = vm.live.channel?.id == c.id
    Focusable("canal${c.id}", { if (go != null) go() else vm.watch(c) }, Modifier.fillMaxWidth(), onLong = if (go != null) null else ({ vm.favor(c) }), bg = if (on) C.tileSoft else Color.Transparent) { Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Box(Modifier.size(84.dp, 54.dp).glass(Round)) { PicOrName(c.logo, plainName(c.name), Modifier.fillMaxSize(), ContentScale.Fit, 7.dp, 10.sp, isRadio(c)) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { T(plainName(c.name), 12.sp, if (on) C.accent else C.dim, true, modifier = Modifier.weight(1f, false)); qualityOf(c.name)?.let { Tag(it) }; if (Recorder.of(c) != null) Box(Modifier.size(8.dp).clip(Pill).background(Red)) }
            T(now?.title ?: if (guide == null) "" else "Sem programação", 15.sp, if (now != null) C.text else C.dim, now != null)
            if (now != null) Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { Bar((vm.clock - now.start).toFloat() / (now.stop - now.start), Modifier.width(70.dp), C.accent); T(if (next != null) "${hour(next.start)}  ${next.title}" else "até ${hour(now.stop)}", 11.sp, C.dim) }
        }
    } }
}

private enum class Drawer { MORE, TRACKS, GUIDE }

/** O canal aberto. De pé, o vídeo fica no alto e a programação embaixo; deitado, só o vídeo. */
@Composable private fun PhonePlayer(vm: AppVm, listed: List<Item>) {
    val c = vm.live.channel; val live = vm.live; val turn = rememberTurn(vm.fromWall && lying()); val pip = Stage.pip; val lie = lying(); val wide = lie || pip; Immersive(lie && !pip)
    val every by produceState(listed, c?.category, listed) { value = if (c == null || listed.any { it.id == c.id }) listed else vm.repo.dao.byCategory(vm.ids(), Kind.LIVE, c.category, 2000) }
    val zap = remember(every, vm.parents.open, c?.id) { every.filter { it.id == c?.id || !vm.parents.locks(it) } }; SideEffect { Stage.queue = zap }
    var bars by remember { mutableStateOf(true) }; var touch by remember { mutableIntStateOf(0) }; var lock by remember { mutableStateOf(false) }; var hud by remember { mutableStateOf<Hud?>(null) }
    var side by remember { mutableStateOf<Drawer?>(null) }; var past by remember { mutableStateOf(false) }; var rec by remember { mutableStateOf(false) }; var sleepy by remember { mutableStateOf(false) }
    /** o aviso de fora do ar ocupa o meio da imagem */ val down = live.status == LivePlayer.Status.FAILED
    val on = playing() && !live.held; AutoHide(bars && on && side == null, touch) { bars = false }
    LaunchedEffect(c?.id) { bars = true; touch++ }
    fun leave() { if (vm.fromWall) vm.back() else if (live.status == LivePlayer.Status.FAILED) { vm.live.stop(); if (vm.guest) vm.back() else vm.fullscreen = false } else vm.lower() }
    val slide = LocalSlide.current; val fast = with(androidx.compose.ui.platform.LocalDensity.current) { 700.dp.toPx() }
    // Deitado, vindo da multitela ou sem imagem, não há para onde descer com calma: troca direto.
    fun glides() = slide != null && !lie && !pip && !vm.fromWall && c != null && live.status != LivePlayer.Status.FAILED && live.status != LivePlayer.Status.IDLE && vm.below() != null
    fun sink() { if (glides()) slide!!.down { vm.lower() } else leave() }
    fun pull(y: Float, speed: Float?) { if (glides()) { if (speed == null) slide!!.drag(y) else slide!!.drop(speed, fast) { vm.lower() } } else if (slide?.on == true) slide.back() else if (speed != null && y > fast / 14) leave() }
    // Trocar de canal com o dedo: a imagem vai com ele, sai de um lado e a próxima entra do outro.
    val swing = remember { Animatable(0f) }; val hand = rememberCoroutineScope()
    val flat = lie; BackHandler { if (past) past = false else if (lock) { bars = true; vm.message = "Tela bloqueada. Toque no cadeado para liberar." } else if (flat && !vm.fromWall) turn.tall() else sink() }
    fun move(d: Int) { val i = zap.indexOfFirst { it.id == c?.id }; if (zap.size > 1) vm.watch(zap[Math.floorMod(i + d, zap.size)]) }
    fun swipe(x: Float, end: Boolean) { val far = kotlin.math.abs(x) > .12f && zap.size > 1; val to = if (x < 0) -1f else 1f
        hud = if (end || !far) null else Hud(if (x < 0) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious, if (x < 0) "Próximo canal" else "Canal anterior")
        hand.launch { if (!end) swing.snapTo(if (zap.size > 1) x else x * .2f) else if (far) { swing.animateTo(to, tween(150)); move(if (x < 0) 1 else -1); swing.snapTo(-to); swing.animateTo(0f, tween(260)) } else swing.animateTo(0f, tween(200)) } }
    val guide by produceState<List<Programme>>(emptyList(), c?.id, vm.clock, vm.revision) { value = c?.let { x -> vm.guide(x).filter { it.stop > vm.clock } }.orEmpty() }
    val now = guide.firstOrNull()?.takeIf { it.start <= vm.clock }
    val twin by produceState<Item?>(null, now?.title, now?.start) { value = null; now?.let { value = vm.repo.twinOf(vm.ids(), it) } }
    val game by produceState<Highlight?>(null, c?.id, now?.title, now?.start, vm.clock, vm.agendas, vm.allGames) { value = c?.let { vm.gameOn(it, now) } }
    if (sleepy && !pip) SleepMenu(vm, now?.let { "Quando o programa acabar, às ${hour(it.stop)}" }, { now?.let { vm.sleepIn(it.stop - System.currentTimeMillis()) } }) { sleepy = false }
    if (rec && c != null && !pip) RecordMenu(vm, c, now) { rec = false }
    Box(Modifier.fillMaxSize().veil(slide, if (wide) Color.Black else C.ink)) {
        Column(Modifier.fillMaxSize()) {
            Box((if (wide) Modifier.fillMaxSize() else Modifier.zIndex(1f).veil(slide, Color.Black).statusBarsPadding().fillMaxWidth().aspectRatio(16f / 9f).sinks(slide)).spotted()) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = if (pip) 0f else swing.value * size.width }) { LiveVideo(live, if (pip) Fit.ORIGINAL else vm.fitOf(c), corner = false); if (!pip) Still(slide) }
                if (!pip) {
                    Touches(Moves({ bars = !bars; touch++ }, { r -> if (live.shifted || !r) vm.hop(if (r) 30_000 else -30_000) else move(1) }, side = ::swipe, pull = ::pull, pinch = { b -> val f = if (b) Fit.FILL else Fit.ORIGINAL; if (c != null) { vm.setFit(c, f); vm.message = "Imagem: ${f.label}." } }), wide, lock, { hud = it }) {
                    Trouble(vm, c)
                    androidx.compose.animation.AnimatedVisibility(bars && slide?.on != true, enter = fadeIn(), exit = fadeOut()) { if (lock) Box(Modifier.fillMaxSize().safeDrawingPadding()) { Box(Modifier.align(Alignment.CenterStart).padding(14.dp)) { Dot("Liberar a tela", Icons.Rounded.Lock, 50.dp, bg = Color(0xB30B0D12)) { lock = false } } }
                        else Box(Modifier.fillMaxSize().background(if (down) Color.Transparent else Color(0x73000000)).then(if (wide) Modifier.safeDrawingPadding().padding(horizontal = 8.dp) else Modifier)) {
                            Row(Modifier.fillMaxWidth().padding(4.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) { Dot(if (wide) "Voltar" else "Minimizar", if (wide) Icons.Rounded.ArrowBack else Icons.Rounded.KeyboardArrowDown, art = 28.dp) { if (wide && !vm.fromWall) turn.tall() else sink() }
                                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { if (wide) { T(now?.title ?: c?.name.orEmpty(), 16.sp, bold = true); if (now != null) T(c?.name.orEmpty(), 12.sp, C.dim) } else T(c?.name.orEmpty(), 13.sp, bold = true) }
                                if (Stage.canPip && !vm.kids) Dot("Janelinha", Icons.Rounded.PictureInPictureAlt, art = 22.dp) { if (Stage.enter?.invoke() != true) vm.message = "A janelinha abre com o canal passando." }
                                CastDot(vm); if (wide) Dot("Bloquear a tela", Icons.Rounded.LockOpen, art = 22.dp) { lock = true }
                                Dot("Mais opções", Icons.Rounded.MoreVert) { side = Drawer.MORE } }
                            if (!down) Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(if (wide) 44.dp else 26.dp), Alignment.CenterVertically) { val at = if (wide) 54.dp else 46.dp
                                if (live.shifted) Dot("Voltar 30 segundos", Icons.Rounded.Replay30, at, 30.dp) { vm.hop(-30_000); touch++ } else Dot("Canal anterior", Icons.Rounded.SkipPrevious, at, 32.dp) { move(-1); touch++ }
                                Dot(if (on) "Pausar" else "Continuar", if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, at + 12.dp, 42.dp, bg = Color(0x59000000)) { Stage.toggle(); touch++ }
                                if (live.shifted) Dot("Avançar 30 segundos", Icons.Rounded.Forward30, at, 30.dp) { vm.hop(30_000); touch++ } else Dot("Próximo canal", Icons.Rounded.SkipNext, at, 32.dp) { move(1); touch++ } }
                            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 2.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                                if (live.shifted) { val at by produceState(live.moment(), live.held, live.lag, live.past) { while (true) { value = live.moment(); delay(500) } }; T(at?.let { if (live.held) "Pausado" else "Passou às ${hour(it)}" }.orEmpty(), 12.sp, bold = true)
                                    Focusable("aovivo", { live.live() }, shape = Pill, bg = Red) { T("Ir para o ao vivo", 12.sp, Color.White, true, modifier = Modifier.padding(12.dp, 6.dp)) }; Spacer(Modifier.weight(1f)) }
                                else { LiveBadge(); if (now != null) { Bar((vm.clock - now.start).toFloat() / (now.stop - now.start), Modifier.weight(1f), C.accent); T("até ${hour(now.stop)}", 12.sp) } else Spacer(Modifier.weight(1f)) }
                                Dot(if (wide) "Sair da tela cheia" else "Tela cheia", if (wide) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, art = 28.dp) { if (wide) turn.tall() else turn.wide() } }
                        } }
                    HudView(hud) }
                }
            }
            if (!wide && c != null) Box(Modifier.fillMaxSize().fades(slide)) { Below(vm, c, guide, now, twin, game, zap, { past = true }, { rec = true }, { side = it }, { sleepy = true }) }
        }
        if (!pip) when (side) {
            Drawer.MORE -> Tray("Opções", { side = null }) { if (c == null) return@Tray
                item { Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.spacedBy(4.dp)) { val fav by produceState(false, c.id, vm.revision) { value = vm.repo.dao.isFavorite(c.sourceId, c.kind, c.rid) }; val taping = Recorder.of(c) != null
                    Quick(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Favorito" else "Favoritar", fav) { vm.toggleFavorite(c) }
                    if (vm.shares(c)) Quick(Icons.Rounded.Share, "Compartilhar") { side = null; vm.shareChannel(c) }
                    if (!vm.kids) Quick(Icons.Rounded.FiberManualRecord, if (taping) "Gravando" else "Gravar", taping, Red) { side = null; rec = true }
                    Quick(Icons.Rounded.Bedtime, vm.sleepAt?.let { "às ${hour(it)}" } ?: "Timer", vm.sleepAt != null) { side = null; sleepy = true } } }
                item { Block { TrayLine(Icons.Rounded.CalendarViewDay, "Programação e canais", more = true) { side = Drawer.GUIDE }
                    TrayLine(Icons.Rounded.ClosedCaption, "Áudio e legendas", more = true) { side = Drawer.TRACKS }
                    val f = vm.fitOf(c); TrayLine(Icons.Rounded.AspectRatio, "Tamanho da imagem", f.short) { vm.setFit(c, f.next()) }
                    if (!vm.kids) { TrayLine(Icons.Rounded.GridView, "Multitela", "até 4 canais", more = true) { side = null; vm.open(Screen.Multi) }
                        TrayLine(Icons.Rounded.History, "Voltar no tempo", more = true) { side = null; turn.tall(); past = true }
                        vm.previous?.takeIf { it.id != c.id }?.let { p -> TrayLine(Icons.Rounded.SwapHoriz, "Voltar a ${plainName(p.name)}") { side = null; vm.swapChannel() } } } } } }
            Drawer.TRACKS -> Tray("Áudio e legendas", { side = null }) { val p = live.player ?: return@Tray
                item { T("Áudio", 13.sp, C.dim, true) }; item { TrackList(p, androidx.media3.common.C.TRACK_TYPE_AUDIO) {} }; item { T("Legendas", 13.sp, C.dim, true, modifier = Modifier.padding(top = 8.dp)) }; item { TrackList(p, androidx.media3.common.C.TRACK_TYPE_TEXT) {} } }
            Drawer.GUIDE -> Tray("Canais", { side = null }) { items(zap, key = { it.id }) { ChannelLine(vm, it) } }
            null -> Unit
        }
        if (past && c != null && !pip) Box(Modifier.fillMaxSize().background(C.ink).statusBarsPadding().navigationBarsPadding()) { PastPanel(vm, c) { past = false }; Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) { Dot("Fechar", Icons.Rounded.Close) { past = false } } }
    }
}

/** Sintonizando, sem sinal ou fora do ar, no lugar da imagem. */
@Composable private fun BoxScope.Trouble(vm: AppVm, c: Item?) { val live = vm.live; /** já mostrou imagem: então o sinal se perdeu, e não que nunca abriu */ var seen by remember(c?.id) { mutableStateOf(false) }; LaunchedEffect(c?.id, live.pictured) { if (live.pictured) seen = true }
    if (live.status == LivePlayer.Status.FAILED) { val why by produceState<Verdict?>(null, c?.id) { value = null; c?.let { value = vm.blame(it) } }
        OffAir(if (why?.blame == Blame.NET) "SEM SINAL" else if (seen) "SINAL PERDIDO" else "FORA DO AR", why?.title ?: "${c?.name.orEmpty()} está fora do ar", why?.text.orEmpty()) { live.again() } }
    else if (live.status == LivePlayer.Status.LOADING && !live.pictured && c != null && !isRadio(c)) Static()
    val slow by produceState(false, live.status, c?.id) { value = false; if (live.status == LivePlayer.Status.LOADING) { delay(1_500); value = true } }
    if (slow) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 46.dp).clip(Pill).background(Color(0xCC0B0D12)).padding(14.dp, 7.dp)) { T(if (live.restarting) "Reiniciando o canal…" else if (live.pictured) "Esperando o canal voltar…" else "Sintonizando…", 13.sp, bold = true) }
    val l = Recorder.of(c); if (l != null) Row(Modifier.align(Alignment.BottomStart).padding(10.dp, 46.dp).clip(Pill).background(Color(0xD91C212B)).then(Modifier).padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (l.rec.id != vm.snip) Row(Modifier.padding(9.dp, 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(Pill).background(Red)); T("Gravando", 11.sp, bold = true) }
        else { val s by produceState(0L, l) { while (true) { value = (System.currentTimeMillis() - l.since) / 1000; delay(500) } }; Btn("Terminar e compartilhar  %d:%02d".format(s / 60, s % 60), Icons.Rounded.Stop, primary = true, id = "trechofim") { vm.endSnip(l.rec.id) } } }
}

/** Debaixo do vídeo: o que passa agora, o que dá para fazer, o que vem depois e os outros canais. */
@Composable private fun Below(vm: AppVm, c: Item, guide: List<Programme>, now: Programme?, twin: Item?, game: Highlight?, zap: List<Item>, past: () -> Unit, rec: () -> Unit, side: (Drawer) -> Unit, sleep: () -> Unit) {
    val fav by produceState(false, c.id, vm.revision) { value = vm.repo.dao.isFavorite(c.sourceId, c.kind, c.rid) }; val open = rememberHighlightOpener(vm); val saved by vm.recordings.collectAsState(); var more by remember(now?.start) { mutableStateOf(false) }; var all by remember(c.id) { mutableStateOf(false) }
    val alike by produceState<List<Pair<Item, Programme?>>>(emptyList(), c.id) { value = vm.similarChannels(c) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
        item(key = "agora") { Column(Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp), Arrangement.spacedBy(5.dp)) {
            T(now?.title ?: c.name, 20.sp, bold = true, lines = 2); T(listOfNotNull(c.name, now?.let { "${hour(it.start)} às ${hour(it.stop)}" }, now?.genre?.ifEmpty { null }).joinToString("  ·  "), 13.sp, C.dim)
            if (!now?.desc.isNullOrEmpty()) Focusable("sinopse", { more = !more }, Modifier.fillMaxWidth()) { T(now!!.desc, 14.sp, lines = if (more) 20 else 2) } } }
        item(key = "acoes") { LazyRow(contentPadding = PaddingValues(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (game != null && !vm.kids) item { Btn("Estatísticas", Icons.Rounded.Scoreboard, primary = true) { vm.stats(game) } }
            else if (twin != null) item { Btn("Ver do começo em ${if (twin.kind == Kind.SERIES) "Séries" else "Filmes"}", Icons.Rounded.PlayArrow, primary = true, id = "gemeo") { vm.lower(); vm.open(Screen.Details(twin)) } }
            item { Btn(if (fav) "Favorito" else "Favoritar", if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, id = "fav") { vm.toggleFavorite(c) } }
            if (vm.shares(c)) item { Btn("Compartilhar", Icons.Rounded.Share) { vm.shareChannel(c) } }
            if (!vm.kids) { item { Btn(if (Recorder.of(c) != null) "Gravando" else "Gravar", Icons.Rounded.FiberManualRecord, id = "gravar", onClick = rec) }; item { Btn("Voltar no tempo", Icons.Rounded.History, onClick = past) } }
            if (!vm.kids) item { Btn("Multitela", Icons.Rounded.GridView) { vm.open(Screen.Multi) } }; item { Btn("Áudio e legendas", Icons.Rounded.ClosedCaption) { side(Drawer.TRACKS) } }; item { Btn(vm.sleepAt?.let { "Dormir às ${hour(it)}" } ?: "Timer", Icons.Rounded.Bedtime, id = "timer", onClick = sleep) } } }
        val next = guide.filter { it.start > vm.clock }
        if (next.isNotEmpty()) { item(key = "aseguir") { T("A seguir", 17.sp, bold = true, modifier = Modifier.padding(16.dp, 10.dp, 16.dp, 4.dp)) }
            itemsIndexed(if (all) next else next.take(3), key = { _, p -> "p${p.start}" }) { _, p -> Focusable("p${p.start}", { if (!vm.kids) open(Highlight("p${c.sourceId}/${c.rid}/${p.start}", Topic.SHOW, p.title, c.name, p.start, p.stop, emptyList(), c)) }, Modifier.fillMaxWidth()) { Row(Modifier.fillMaxWidth().padding(16.dp, 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Column(Modifier.width(54.dp)) { T(hour(p.start), 14.sp, C.accent, true); if (day(p.start, vm.clock) != "Hoje") T(day(p.start, vm.clock), 10.sp, C.dim) }; T(p.title, 15.sp, lines = 2, modifier = Modifier.weight(1f)); if (vm.taping(c, p.start, p.stop, saved) != null) { Box(Modifier.size(7.dp).clip(Pill).background(Red)); T("Vai gravar", 11.sp) } else if (!vm.kids) Ico(Icons.Rounded.NotificationsNone, 19.dp, C.dim) } } }
            if (!all && next.size > 3) item(key = "todos") { Box(Modifier.padding(16.dp, 6.dp)) { Btn("Ver toda a programação", Icons.Rounded.ExpandMore) { all = true } } } }
        if (alike.isNotEmpty() && !vm.kids) item(key = "parecidos") { Shelf(vm, remember(alike) { RowSpec("Parecidos com este canal", alike.map { (i, p) -> if (p != null) AirCard(i, p) else ChannelCard(i) }) }, false, open) { _, _, _ -> } }
        if (zap.size > 1) { item(key = "outros") { T(c.category.ifEmpty { "Outros canais" }, 17.sp, bold = true, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp)) }; items(zap, key = { it.id }) { ChannelLine(vm, it) } }
    }
}
