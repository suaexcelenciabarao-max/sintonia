@file:kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package tv.sintonia.app.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.Stage
import tv.sintonia.app.cast.Caster
import tv.sintonia.app.data.Kind

/** As abas de baixo. Pesquisa, Minha lista, Configurações e perfil ficam no alto. */
private val foot = listOf(Tab(Screen.Home, "Início", Icons.Rounded.Home), Tab(Screen.Live, "Canais", Icons.Rounded.LiveTv), Tab(Screen.Movies, "Filmes", Icons.Rounded.Movie), Tab(Screen.Series, "Séries", Icons.Rounded.VideoLibrary), Tab(Screen.Sports, "Esportes", Icons.Rounded.SportsSoccer))
private val names = mapOf(Screen.Home to "", Screen.Live to "Canais", Screen.Movies to "Filmes", Screen.Series to "Séries", Screen.Sports to "Esportes", Screen.Mine to "Minha lista", Screen.Search to "Pesquisar")

/** Páginas que se atualizam puxando para baixo. */
private val pulls = setOf(Screen.Home, Screen.Live, Screen.Movies, Screen.Series, Screen.Sports, Screen.Mine)
@Composable private fun Pulled(vm: AppVm, on: Boolean, page: @Composable () -> Unit) { val body = remember { movableContentOf<@Composable () -> Unit> { it() } }; if (on) Pull(vm.pulling, vm::pull) { body(page) } else body(page) }

/** Botão redondo só com desenho; [label] é lido em voz alta por quem usa leitor de tela. */
@Composable internal fun Dot(label: String, icon: ImageVector, size: Dp = 44.dp, art: Dp = 24.dp, color: Color = C.text, bg: Color = Color.Transparent, onLong: (() -> Unit)? = null, /** no lugar do desenho parado */ draw: (@Composable () -> Unit)? = null, go: () -> Unit) =
    Focusable("dot$label", go, Modifier.size(size).semantics { contentDescription = label }, shape = CircleShape, bg = bg, onLong = onLong) { Box(Modifier.fillMaxSize(), Alignment.Center) { if (draw != null) draw() else Ico(icon, art, color) } }

/** Uma página, com o estado dela guardado enquanto estiver na pilha, na altura [depth]. [video]: o canal ou filme aberto, que pode estar por cima de outra página. */
@Composable private fun Page(vm: AppVm, top: Screen, depth: Int, video: Boolean, holder: SaveableStateHolder, memories: MutableMap<Int, FocusMemory>) {
    val key = "${vm.me.id}:$depth:${top::class.simpleName}:${(top as? Screen.Details)?.item?.id ?: (top as? Screen.Grid)?.category ?: (top as? Screen.Match)?.h?.key ?: (top as? Screen.AddList)?.xtream ?: (top as? Screen.Play)?.item?.id ?: (top as? Screen.EditProfile)?.id ?: (top as? Screen.KidsContent)?.id ?: (top as? Screen.List)?.id ?: (top as? Screen.EditGuide)?.id ?: (top as? Screen.EditChannel)?.item?.id ?: (top as? Screen.Star)?.who?.name ?: if (top == Screen.Movies || top == Screen.Series) "${vm.mix}" else ""}${if (video) ":v" else ""}"
    val mem = memories.getOrPut(key.hashCode()) { FocusMemory() }
    val form = top is Screen.EditProfile || top is Screen.List || top is Screen.EditGuide || top is Screen.EditChannel
    DisposableEffect(key) { onDispose { if (form && top !in vm.stack) { holder.removeState(key); memories.remove(key.hashCode()) } } }
    holder.SaveableStateProvider(key) { key(key) { CompositionLocalProvider(LocalFocusMemory provides mem) { Pulled(vm, !video && (top in pulls || top is Screen.Grid)) { when (top) {
        Screen.Home -> if (vm.kids) KidsHome(vm) else HomeScreen(vm)
        Screen.Live -> PhoneLive(vm, video)
        Screen.Movies -> if (vm.kids) KidsCatalog(vm, Kind.MOVIE) else CatalogScreen(vm, Kind.MOVIE)
        Screen.Series -> if (vm.kids) KidsCatalog(vm, Kind.SERIES) else CatalogScreen(vm, Kind.SERIES)
        Screen.Search -> SearchScreen(vm)
        Screen.Settings -> SettingsScreen(vm)
        Screen.Sports -> SportsScreen(vm)
        Screen.Mine -> MineScreen(vm)
        is Screen.EditProfile -> EditProfileScreen(vm, top.id)
        is Screen.KidsContent -> KidsContentScreen(vm, top.id)
        is Screen.Organize -> OrganizeScreen(vm, top.group)
        is Screen.Fill -> FillScreen(vm, top)
        is Screen.Match -> MatchScreen(vm, top.h)
        is Screen.Table -> TableScreen(top.s) { vm.shareTable(top.s) }
        is Screen.Trailer -> TrailerScreen(vm, top)
        is Screen.Details -> DetailsScreen(vm, top.item)
        is Screen.Grid -> GridScreen(vm, top)
        is Screen.Star -> StarScreen(vm, top)
        is Screen.Play -> PhoneVod(vm, top)
        is Screen.AddList -> AddListScreen(vm, top.xtream)
        is Screen.List -> ListScreen(vm, top.id)
        is Screen.EditGuide -> GuideScreen(vm, top.id)
        Screen.Status -> StatusScreen(vm)
        Screen.Parents -> ParentsScreen(vm)
        is Screen.EditChannel -> EditChannelScreen(vm, top.item)
        is Screen.Categories -> CategoriesScreen(vm, top.kind)
        // O painel do jogo precisa de uma tela de TV.
        Screen.Multi -> PhoneMulti(vm)
        Screen.Saved -> PhoneSaved(vm)
        is Screen.Panel -> LaunchedEffect(Unit) { vm.back() }
    } } } } }
}

/** O app no celular: menu embaixo, barrinha do que está tocando e as telas de toque. */
@Composable internal fun PhoneRoot(vm: AppVm, exit: () -> Unit) {
    val sources by vm.sources.collectAsStateWithLifecycle()
    val holder = rememberSaveableStateHolder(); val memories = remember { mutableMapOf<Int, FocusMemory>() }
    val hand = rememberCoroutineScope(); val root = androidx.compose.ui.platform.LocalView.current; val slide = remember { Slide(hand, vm, root) }
    val act = LocalActivity.current; val small = LocalConfiguration.current.smallestScreenWidthDp < 600
    LaunchedEffect(small) { act?.requestedOrientation = if (small) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    // O timer parou tudo: no celular não há tela preta, só um aviso.
    LaunchedEffect(vm.asleep) { if (vm.asleep) { vm.wake(); Tube.off(); vm.message = "O timer parou tudo às ${hour(System.currentTimeMillis())}. Boa noite!" } }
    Box(Modifier.fillMaxSize().background(C.ink)) {
        if (sources == null || !vm.ready) return@Box
        val top = vm.stack.last()
        val gate = vm.gate && top !is Screen.AddList && top !is Screen.EditChannel
        val pip = Stage.pip
        if (vm.choosing && !(gate && !vm.kids)) Box(Modifier.fillMaxSize().systemBarsPadding()) { WhoScreen(vm, exit) }
        else if (vm.spent) { BackHandler { exit() }; EnoughScreen(vm) }
        else if (gate) { BackHandler { if (vm.ownOnly) vm.skipList() else exit() }; Welcome(vm) }
        else {
            BackHandler { if (!vm.back()) exit() }
            /** o vídeo ocupa a tela: sem menu, sem margens */
            val video = top == Screen.Multi || top is Screen.Play || top is Screen.Trailer || top == Screen.Live && vm.fullscreen
            LaunchedEffect(video) { if (!video && slide.on) slide.clear() }
            val typing = WindowInsets.isImeVisible; val out = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            // Enquanto o vídeo desce ou sobe, a página de baixo já está no lugar: ela é a mesma antes, durante e depois.
            val (base, depth) = if (!video) top to vm.stack.size else (if (slide.on && !pip) vm.below() else null) ?: (null to 0)
            if (base != null) { val menu = if (vm.kids) kidTabs else foot; val tab = base in names || menu.any { it.screen == base }; val first = vm.noList && (base is Screen.AddList || base is Screen.EditChannel)
                Column(Modifier.fillMaxSize().then(if (base is Screen.Details) Modifier else Modifier.statusBarsPadding())) {
                    if (base !is Screen.Details) { if (tab) Head(vm, base) else Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 2.dp)) { Dot("Voltar", Icons.Rounded.ArrowBack) { out?.onBackPressed() } } }
                    Box(Modifier.weight(1f).fillMaxWidth().then(if (typing) Modifier.imePadding() else if (first) Modifier.navigationBarsPadding() else Modifier)) { Page(vm, base, depth, false, holder, memories) }
                    if (!first && !typing) {
                        if (base != Screen.Saved) OfflineStrip(vm)
                        if ((vm.mini || slide.on) && !pip) MiniBar(vm, slide, top as? Screen.Play) else if (Caster.on) CastBar()
                        Row(Modifier.fillMaxWidth().background(Color(0xFF10141C)).navigationBarsPadding().height(58.dp)) {
                            val on = vm.stack.getOrNull(1)?.takeIf { depth > 1 } ?: Screen.Home
                            menu.forEach { t -> val sel = t.screen == on; Focusable("pe${t.label}", { if (t.screen == Screen.Live) vm.browse() else if (base != t.screen) vm.tab(t.screen) }, Modifier.weight(1f).fillMaxHeight()) {
                                Column(Modifier.fillMaxSize(), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Ico(t.icon, 23.dp, if (sel) C.accent else C.dim); T(t.label, 11.sp, if (sel) C.text else C.dim, sel) } } }
                        }
                    }
                }
            }
            if (video) CompositionLocalProvider(LocalSlide provides slide) { Box(Modifier.fillMaxSize()) { Page(vm, top, vm.stack.size, true, holder, memories) } }
            // Encolhido com o vídeo na barrinha: a janelinha mostra só a imagem.
            if (pip && vm.mini) Box(Modifier.fillMaxSize().background(Color.Black)) { val f = vm.film; if (f != null) PlayerBox(f.player) else LiveVideo(vm.live) }
        }
        if (!pip) { ShareSheet(vm); CastSheets(vm); TubeOff() }
        if (!pip) Overlays(vm, gate, if (vm.stack.last().let { it == Screen.Multi || it is Screen.Play || it == Screen.Live && vm.fullscreen }) 28.dp else if (vm.mini || Caster.on) 150.dp else 92.dp)
    }
}

@Composable private fun Head(vm: AppVm, top: Screen) = Row(Modifier.fillMaxWidth().height(54.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val name = if (vm.kids && top == Screen.Live) "Desenhos" else names[top].orEmpty()
    if (name.isEmpty()) Logo(28.dp, 19.sp, alive = true) else T(name, 23.sp, bold = true)
    Spacer(Modifier.weight(1f))
    if (vm.kids) { TimeLeft(vm); if (vm.saved.any { it.state == tv.sintonia.app.Saved.DONE }) Dot("Baixados", Icons.Rounded.DownloadForOffline) { vm.open(Screen.Saved) }; Dot("Sair do perfil infantil", Icons.Rounded.Logout) { vm.choose() }; return@Row }
    if (top == Screen.Live) Dot("Multitela", Icons.Rounded.GridView, art = 22.dp) { vm.open(Screen.Multi) }
    if (top == Screen.Movies || top == Screen.Series || top == Screen.Mine) Dot("Baixados", Icons.Rounded.DownloadForOffline, draw = vm.saved.firstOrNull { it.state == tv.sintonia.app.Saved.ON }?.let { s -> { SavedMark(s, 25.dp) } }) { vm.open(Screen.Saved) }
    CastDot(vm)
    if (top != Screen.Search) Dot("Pesquisar", Icons.Rounded.Search) { vm.tab(Screen.Search) }
    Dot("Minha lista", if (top == Screen.Mine) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, color = if (top == Screen.Mine) C.accent else C.text) { if (top != Screen.Mine) vm.tab(Screen.Mine) }
    Dot("Configurações", Icons.Rounded.Settings) { vm.tab(Screen.Settings) }
    Focusable("quem", vm::choose, Modifier.size(44.dp).semantics { contentDescription = "Trocar de perfil" }, shape = CircleShape) { Box(Modifier.fillMaxSize(), Alignment.Center) { Avatar(vm.me, 30.dp) } }
}

/** Está tocando? Acompanha o player, que avisa por conta própria e não pelo Compose. */
@Composable internal fun playing(): Boolean { val p = Stage.now()?.player; var on by remember(p) { mutableStateOf(Stage.playing) }
    DisposableEffect(p) { val l = object : Player.Listener { override fun onEvents(x: Player, e: Player.Events) { on = Stage.playing } }; p?.addListener(l); onDispose { p?.removeListener(l) } }
    return on }

/** O que está tocando, logo acima do menu: toque para voltar à tela cheia. */
@Composable private fun MiniBar(vm: AppVm, slide: Slide, /** o filme que está descendo */ coming: Screen.Play?) { val f = vm.film; val film = f?.play ?: coming; val c = vm.live.channel; val on = playing(); val wide = lying()
    val step = (f?.player ?: Stage.vod?.player)?.currentMediaItemIndex ?: 0
    val now by produceState("", c?.id, vm.clock) { value = if (film != null || c == null) "" else vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock }?.title.orEmpty() }
    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().clip(Soft).background(Color(0xFF222937)).clickable { if (slide.on) Unit else if (f == null && !wide) slide.up { vm.raise() } else vm.raise() }.padding(6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(96.dp, 54.dp).clip(Round).background(Color.Black).onGloballyPositioned { val r = it.boundsInRoot(); if (r != slide.to) slide.to = r }) { if (slide.on) Unit else if (f != null) PlayerBox(f.player) else LiveVideo(vm.live); if (!slide.on) Still(slide) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            T(f?.title ?: film?.items?.getOrNull(step)?.title ?: now.ifEmpty { c?.name.orEmpty() }, 14.sp, bold = true)
            T(if (film != null) film.items.getOrNull(step)?.subtitle?.ifEmpty { null } ?: "Filme" else if (now.isEmpty()) c?.category.orEmpty() else c?.name.orEmpty(), 12.sp, C.dim)
        }
        Dot(if (on) "Pausar" else "Continuar", if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 42.dp) { Stage.toggle() }
        Dot("Fechar", Icons.Rounded.Close, 42.dp, 22.dp) { vm.closeMini() }
    }
}
