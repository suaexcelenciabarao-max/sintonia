@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import androidx.compose.ui.unit.Dp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.onPreviewKeyEvent
import tv.sintonia.app.AppVm
import tv.sintonia.app.Reminders
import tv.sintonia.app.Screen
import tv.sintonia.app.data.Highlight

internal class Tab(val screen: Screen, val label: String, val icon: ImageVector)
internal val tabs = listOf(Tab(Screen.Search, "Pesquisar", Icons.Rounded.Search), Tab(Screen.Home, "Início", Icons.Rounded.Home), Tab(Screen.Live, "Canais de TV", Icons.Rounded.Sensors), Tab(Screen.Sports, "Esportes", Icons.Rounded.SportsSoccer),
    Tab(Screen.Movies, "Filmes", Icons.Rounded.Movie), Tab(Screen.Series, "Séries", Icons.Rounded.Tv), Tab(Screen.Mine, "Minha lista", Icons.Rounded.Favorite), Tab(Screen.Settings, "Configurações", Icons.Rounded.Settings))

@Composable fun Root(vm: AppVm, exit: () -> Unit) = CompositionLocalProvider(LocalLite provides vm.lite.on) {
    if (PHONE) { PhoneRoot(vm, exit); return@CompositionLocalProvider }
    val sources by vm.sources.collectAsStateWithLifecycle()
    val holder = rememberSaveableStateHolder()
    val memories = remember { mutableMapOf<Int, FocusMemory>() }; val door = remember { FocusMemory() }
    Box(Modifier.fillMaxSize().background(C.ink)) {
        val list = sources
        if (list == null || !vm.ready) return@Box
        val top = vm.stack.last()
        val gate = vm.gate && top !is Screen.AddList && top !is Screen.EditChannel
        if (vm.choosing && !(gate && !vm.kids)) WhoScreen(vm, exit)
        else if (vm.spent) { BackHandler { exit() }; EnoughScreen(vm) }
        else if (gate) {
            BackHandler { if (vm.ownOnly) vm.skipList() else exit() }
            remember { door.pending = true; true } // voltando do formulário, o foco cai na opção que a pessoa tinha escolhido
            CompositionLocalProvider(LocalFocusMemory provides door) { Welcome(vm) }
        } else {
            BackHandler { if (!vm.back()) exit() }
            // Cada nível da pilha guarda rolagem e foco; ao empilhar outra tela no mesmo nível, começa do zero.
            val depth = vm.stack.size
            val key = "${vm.me.id}:$depth:${top::class.simpleName}:${(top as? Screen.Details)?.item?.id ?: (top as? Screen.Grid)?.category ?: (top as? Screen.Match)?.h?.key ?: (top as? Screen.Panel)?.h?.key ?: (top as? Screen.AddList)?.xtream ?: (top as? Screen.Play)?.item?.id ?: (top as? Screen.EditProfile)?.id ?: (top as? Screen.KidsContent)?.id ?: (top as? Screen.List)?.id ?: (top as? Screen.EditGuide)?.id ?: (top as? Screen.EditChannel)?.item?.id ?: if (top == Screen.Movies || top == Screen.Series) "${vm.mix}" else ""}"
            val mem = memories.getOrPut(key.hashCode()) { FocusMemory() }
            remember(key) { mem.pending = true; key }
            // Formulário fechado não guarda nada: o campo devolvia o texto escrito da última vez e gravava por cima do nome de outra pessoa.
            val form = top is Screen.EditProfile || top is Screen.List || top is Screen.EditGuide || top is Screen.EditChannel
            DisposableEffect(key) { onDispose { if (form && top !in vm.stack) { holder.removeState(key); memories.remove(key.hashCode()) } } }
            // O item lembrado pode não existir mais: depois de um tempo, o foco vai para o primeiro.
            val body = remember { FocusRequester() }; val work = rememberCoroutineScope(); val inside = remember { booleanArrayOf(false) }
            LaunchedEffect(key) { delay(2_500); if (mem.pending) mem.last = null; delay(700); var n = 0; while (mem.pending && !inside[0] && n++ < 40) { if (vm.stack.last() == top && runCatching { body.requestFocus() }.getOrDefault(false)) break; delay(500) } }
            // Sair do menu não depende de adivinhar o que está à direita: o foco volta ao último item da aba e, se ele sumiu, vai para o primeiro.
            // Com a aba ainda carregando, o pedido fica de pé e o primeiro item que surgir recebe o foco.
            // Se a pessoa já trocou de aba ou o foco já chegou por outro caminho, o pedido antigo não mexe em nada.
            val current by rememberUpdatedState(key to mem)
            // Lê sempre a aba atual: o menu pode guardar uma versão antiga desta função.
            fun leave() { val now = current; val m = now.second; m.pending = true; work.launch { delay(500); if (current != now) return@launch; if (m.pending) m.last = null; delay(700); if (current == now && m.pending && !inside[0]) runCatching { body.requestFocus() } } }
            Box(Modifier.fillMaxSize().focusRequester(body).onFocusChanged { inside[0] = it.hasFocus }.focusGroup()) { holder.SaveableStateProvider(key) {
                key(key) {
                    CompositionLocalProvider(LocalFocusMemory provides mem) {
                        when (top) {
                            Screen.Home -> if (vm.kids) KidsHome(vm) else HomeScreen(vm)
                            Screen.Live -> LiveScreen(vm)
                            Screen.Movies -> if (vm.kids) KidsCatalog(vm, tv.sintonia.app.data.Kind.MOVIE) else CatalogScreen(vm, tv.sintonia.app.data.Kind.MOVIE)
                            Screen.Series -> if (vm.kids) KidsCatalog(vm, tv.sintonia.app.data.Kind.SERIES) else CatalogScreen(vm, tv.sintonia.app.data.Kind.SERIES)
                            Screen.Search -> SearchScreen(vm)
                            Screen.Settings -> SettingsScreen(vm)
                            Screen.Sports -> SportsScreen(vm)
                            Screen.Mine -> MineScreen(vm)
                            is Screen.EditProfile -> EditProfileScreen(vm, top.id)
                            is Screen.KidsContent -> KidsContentScreen(vm, top.id)
                            is Screen.Organize -> OrganizeScreen(vm, top.group)
                            is Screen.Fill -> FillScreen(vm, top)
                            Screen.Multi -> MultiScreen(vm)
                            // Baixar é só no celular.
                            Screen.Saved -> LaunchedEffect(Unit) { vm.back() }
                            is Screen.Match -> MatchScreen(vm, top.h)
                            is Screen.Panel -> PanelScreen(vm, top.h)
                            is Screen.Table -> TableScreen(top.s)
                            is Screen.Trailer -> TrailerScreen(vm, top)
                            is Screen.Details -> DetailsScreen(vm, top.item)
                            is Screen.Grid -> GridScreen(vm, top)
                            is Screen.Star -> StarScreen(vm, top)
                            is Screen.Play -> VodScreen(vm, top)
                            is Screen.AddList -> AddListScreen(vm, top.xtream)
                            is Screen.List -> ListScreen(vm, top.id)
                            is Screen.EditGuide -> GuideScreen(vm, top.id)
                            Screen.Status -> StatusScreen(vm)
                            Screen.Parents -> ParentsScreen(vm)
                            is Screen.EditChannel -> EditChannelScreen(vm, top.item)
                            is Screen.Categories -> CategoriesScreen(vm, top.kind)
                        }
                    }
                }
            } }
            if (vm.kids && !vm.fullscreen && (top == Screen.Live || top == Screen.Movies || top == Screen.Series)) Box(Modifier.align(Alignment.TopEnd).padding(top = if (top == Screen.Live) 58.dp else 24.dp, end = 32.dp)) { TimeLeft(vm) }
            val menu = if (vm.kids) kidTabs else tabs
            if (menu.any { it.screen == top } && !(top == Screen.Live && vm.fullscreen)) Rail(menu, vm.me, vm::choose, top, if (vm.mini) vm::closeMini else null, vm::growMini, !vm.asleep, ::leave) { if (it != top) vm.tab(it) }
            if (vm.mini && top != Screen.Live && top !is Screen.Play) Box(Modifier.align(Alignment.BottomEnd).padding(28.dp).size(272.dp, 153.dp).clip(Round).background(Color.Black)) {
                val f = vm.film; if (f != null) PlayerBox(f.player) else LiveVideo(vm.live)
                T(f?.title ?: vm.live.channel?.name.orEmpty(), 11.sp, bold = true, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            }
        }
        Overlays(vm, gate)
    }
}

/** Avisos e quadros por cima de qualquer tela. [lift]: a que altura fica a mensagem de baixo. */
@Composable internal fun BoxScope.Overlays(vm: AppVm, gate: Boolean, lift: Dp = 28.dp) {
    Notices(vm, lift)
    vm.due?.let { DueNotice(vm, it) }
    vm.goal?.let { GoalNotice(vm, it) }
    vm.hop?.let { HopNotice(vm, it) }
    vm.ease?.let { EaseNotice(vm, it) }
    // Avisos que podem esperar não interrompem quem está assistindo, e nunca dois de uma vez.
    val calm = !vm.choosing && !vm.kids && !vm.fullscreen && vm.stack.last() !is Screen.Play && vm.stack.last() !is Screen.Panel && vm.due == null && vm.goal == null && vm.busy == null && !gate && !vm.asleep
    if (calm && vm.arrived.isNotEmpty()) EpisodeNotice(vm, vm.arrived)
    else if (calm && vm.offer) vm.release?.let { if (PHONE) UpdateRise(vm, it) else UpdateNotice(vm, it) }
    if (vm.askFloat && !PHONE) FloatNotice(vm)
    vm.favAsk?.let { FavMenu(vm, it) }
    vm.recAsk?.let { RecordingMenu(vm, it) }; vm.sending?.let { SendDialog(vm, it, vm::endSend) }; if (vm.recBook) RecordingsBook(vm); vm.snipped?.let { SnipDialog(vm, it) { vm.snipped = null } }
    vm.clash?.let { ClashNotice(vm, it) }
    vm.pinFor?.let { PinDialog(vm, it) }
    if (vm.dozing) SleepNotice(vm)
    if (vm.asleep && !PHONE) Asleep(vm)
}

@Composable private fun Notice(content: @Composable ColumnScope.() -> Unit) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Column(Modifier.width(500.dp).panel(Round).padding(26.dp), Arrangement.spacedBy(9.dp), content = content) }

/** O canal está parando para carregar e a lista tem o mesmo em qualidade menor. */
@Composable private fun EaseNotice(vm: AppVm, e: AppVm.Ease) = Dialog({ vm.refuseEase() }) { Notice {
    var left by remember(e) { mutableIntStateOf(12) }
    LaunchedEffect(e) { while (left > 0) { delay(1_000); left-- }; if (vm.ease == e) vm.takeEase() }
    T("Sua internet está lenta para ${e.from.name}", 21.sp, bold = true, lines = 2)
    T("A sua lista tem ${e.to.name}, que pede menos internet e deve parar menos.", 14.sp, C.dim, lines = 2); T("Mudando em $left s", 16.sp, C.accent, true)
    Buttons { Btn("Mudar agora", primary = true, first = true, id = "levesim") { vm.takeEase() }; Btn("Ficar neste canal", id = "levenao") { vm.refuseEase() } }
} }

@Composable private fun EpisodeNotice(vm: AppVm, l: List<tv.sintonia.app.data.NewEp>) = Dialog({ vm.arrived = emptyList() }) { Notice {
    T(if (l.size == 1 && l[0].more == 0) "Episódio novo" else "Episódios novos", 22.sp, bold = true)
    l.take(4).forEachIndexed { n, e -> Focusable("novo$n", { vm.playNew(e) }, Modifier.fillMaxWidth(), first = n == 0, bg = C.tileSoft) { f -> Row(Modifier.fillMaxWidth().padding(14.dp, 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Ico(Icons.Rounded.PlayArrow, 20.dp, if (f) C.ink else C.accent); Column(Modifier.weight(1f)) { T(e.title, 16.sp, if (f) C.ink else C.text, true); T(e.code + if (e.more > 0) " e mais ${e.more}" else "", 13.sp, if (f) C.ink else C.dim) } } } }
    if (l.size > 4) T("E mais ${l.size - 4} séries. Todas estão no Início.", 13.sp, C.dim)
    Btn("Depois", id = "novodepois") { vm.arrived = emptyList() }
} }

@Composable private fun UpdateNotice(vm: AppVm, r: tv.sintonia.app.Release) = Dialog({ if (vm.loaded == null) vm.offer = false }) { Notice {
    T("Versão nova do Sintonia: ${r.name}", 21.sp, bold = true, lines = 2)
    r.notes.forEach { T("•  $it", 14.sp, C.dim, lines = 2) }
    val p = vm.loaded
    if (p != null) { T(if (p < 100) "Baixando: $p%" else "Abrindo o instalador…", 15.sp, C.accent, true); Bar(p / 100f, Modifier.fillMaxWidth(), C.accent) }
    else T("Suas listas, favoritos e histórico continuam iguais.", 14.sp, lines = 2)
    Buttons { Btn("Atualizar", primary = true, first = true, id = "updsim") { vm.installUpdate() }; if (p == null) Btn("Agora não", id = "updnao") { vm.offer = false } }
} }

/** Último minuto do timer: pequeno, no canto, para não atrapalhar quem ainda está vendo. */
@Composable private fun SleepNotice(vm: AppVm) = Dialog({ vm.noSleep() }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
    (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f)
    val left by produceState(60) { while (true) { vm.sleepAt?.let { value = ((it - System.currentTimeMillis() + 999) / 1000).toInt().coerceIn(0, 60) }; delay(500) } }
    CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Box(Modifier.fillMaxSize().padding(if (PHONE) 12.dp else 16.dp), if (PHONE) Alignment.TopCenter else Alignment.TopEnd) { Column(Modifier.then(if (PHONE) Modifier.statusBarsPadding().widthIn(max = 460.dp).fillMaxWidth() else Modifier.width(330.dp)).panel(Soft, Color(0xF21C212B)).padding(18.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { Ico(Icons.Rounded.Bedtime, 20.dp, C.accent); T("Vou desligar em $left s", 17.sp, bold = true) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Continuar", first = true, id = "sononao") { vm.noSleep(); vm.message = "Timer cancelado." }; Btn("Mais 30 min", id = "sonomais") { vm.sleepIn(30 * 60_000L) } }
    } } }
}

/** Tudo parado e a tela preta. A TV pode apagar sozinha; qualquer botão acorda o app. */
@Composable private fun Asleep(vm: AppVm) = Dialog({ vm.wake() }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
    // A tela fecha como TV de tubo por cima do que estava aberto; só depois fica preta de vez.
    val lite = LocalLite.current; var shut by remember { mutableStateOf(lite) }
    (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window.let { w -> SideEffect { w?.setDimAmount(if (shut) 1f else 0f) } }
    LaunchedEffect(Unit) { if (!shut) { Tube.off(); delay(260); shut = true } }
    val at = remember { hour(System.currentTimeMillis()) }; var say by remember { mutableStateOf(true) }; LaunchedEffect(Unit) { delay(8_000); say = false }
    CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Focusable("acordar", { vm.wake() }, Modifier.fillMaxSize().onPreviewKeyEvent { k -> if (k.nativeKeyEvent.action == android.view.KeyEvent.ACTION_UP) vm.wake(); true }, androidx.compose.ui.graphics.RectangleShape, first = true, bg = if (shut) Color.Black else Color.Transparent, focusBg = if (shut) Color.Black else Color.Transparent, ring = false) {
        if (say && shut) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { T("Boa noite", 26.sp, C.dim, true); T("O timer parou tudo às $at. Qualquer botão volta.", 14.sp, C.dim) }
        TubeOff()
    } }
}

/** O canal não voltou em nenhuma resolução: avisa e passa para um parecido, se a pessoa não disser que não. */
@Composable private fun HopNotice(vm: AppVm, h: AppVm.Hop) = Dialog({ vm.refuseHop() }) { CompositionLocalProvider(LocalFocusMemory provides remember(h) { FocusMemory() }) {
    var left by remember(h) { mutableIntStateOf(12) }
    LaunchedEffect(h) { while (left > 0) { delay(1_000); left-- }; if (vm.hop == h) vm.takeHop() }
    Column(Modifier.width(500.dp).panel(Round).padding(26.dp), Arrangement.spacedBy(9.dp)) {
        T("${h.from.name} está fora do ar", 21.sp, bold = true, lines = 2)
        val why by produceState<tv.sintonia.app.data.Verdict?>(null, h) { value = vm.blame(h.from) }
        T(why?.title ?: "Vendo de quem é o problema…", 16.sp, bold = true, lines = 2); T(why?.text ?: "Reiniciei o canal e tentei as outras resoluções da sua lista.", 14.sp, C.dim, lines = 3)
        T("Mudando para ${h.to.name} em $left s", 16.sp, C.accent, true, lines = 2)
        Buttons { Btn("Mudar agora", primary = true, first = true, id = "hopsim") { vm.takeHop() }; Btn("Ficar neste canal", id = "hopnao") { vm.refuseHop() } }
    }
} }

/** Aviso de placar, no canto. O foco começa em "Fechar": um OK dado sem ver não troca de canal. */
@Composable private fun GoalNotice(vm: AppVm, g: tv.sintonia.app.data.Goal) = Dialog({ vm.goal = null }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
    LaunchedEffect(g.key) { delay(if (g.word == tv.sintonia.app.data.Goals.INVITE) 25_000 else 12_000); if (vm.goal?.key == g.key) vm.goal = null }
    (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f)
    val a = tint(g.colors.first, C.accent); val b = tint(g.colors.second, Color(0xFF6FA8FF))
    if (PHONE) { key(g.key) { ScoreBanner(g.word, g.team, g.score, g.league, g.crest, ball(g.sport), a to b, g.channel?.name.orEmpty(), { vm.goal = null; if (vm.stack.last() is Screen.Panel) vm.back(); g.channel?.let(vm::watch) }) { vm.goal = null } }; return@Dialog }
    key(g.key) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Box(Modifier.fillMaxSize().padding(16.dp), Alignment.TopEnd) {
        ScoreCard(g.word, g.team, g.score, g.league, g.crest, g.sport, if (g.score.startsWith(g.team)) a to b else b to a, g.channel?.name.orEmpty(), { vm.goal = null; if (vm.stack.last() is Screen.Panel) vm.back(); g.channel?.let(vm::watch) }) { vm.goal = null }
    } } }
}

/** Aviso ao abrir o app: a lista está vencendo ou já venceu. */
@Composable private fun DueNotice(vm: AppVm, s: tv.sintonia.app.data.Source) {
    val d = tv.sintonia.app.data.Due.of(s, vm.clock) ?: return
    Dialog({ vm.due = null }) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        Column(Modifier.width(500.dp).panel(Round).padding(28.dp), Arrangement.spacedBy(12.dp)) {
            T(if (d.over) "Sua lista está vencida" else "Se liga: sua lista está vencendo", 23.sp, if (d.over) C.accent else C.text, true)
            T("${s.name}: ${d.text.replaceFirstChar { it.lowercase() }}.", 17.sp, bold = true, lines = 2)
            T(if (d.over) "Os canais, filmes e séries podem parar de abrir. Fale com o seu provedor para renovar." else "Renove com o seu provedor para não ficar sem os canais.", 15.sp, C.dim, lines = 3)
            Buttons {
                Btn("Entendi", first = true, id = "dueok") { vm.due = null }
                if (d.over) Btn("Já renovei", id = "duenew") { vm.due = null; vm.update(s) }
            }
        }
    } }
}

@Composable private fun BoxScope.Notices(vm: AppVm, lift: Dp) {
    vm.message?.let { m -> LaunchedEffect(m) { delay(4_500); if (vm.message == m) vm.message = null } }
    val text = vm.busy ?: vm.message
    AnimatedVisibility(text != null, Modifier.align(if (vm.fullscreen) Alignment.TopCenter else Alignment.BottomCenter).padding(horizontal = side(0.dp)).padding(top = if (PHONE) 60.dp else 28.dp, bottom = lift), enter = fadeIn(), exit = fadeOut()) {
        val keep = remember { mutableStateOf("") }; text?.let { keep.value = it }
        Box(Modifier.widthIn(max = 640.dp).clip(Pill).background(Color(0xF22A303C)).padding(22.dp, 11.dp)) { T(keep.value, 14.sp, lines = if (PHONE) 4 else 2) }
    }
}

/** Menu lateral: só ícones; abre com os nomes quando recebe o foco. */
@Composable private fun Rail(tabs: List<Tab>, me: tv.sintonia.app.data.Profile, who: () -> Unit, current: Screen, closeMini: (() -> Unit)?, growMini: () -> Unit, moves: Boolean, leave: () -> Unit, go: (Screen) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (open) 330.dp else 72.dp, label = "menu"); val sky = me.kids && current == Screen.Home; val ink = if (sky) Night else C.ink; val firm = if (sky) .45f else 1f // no infantil a cena passa por trás dos ícones
    val here = remember { FocusRequester() }
    CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory().apply { pending = false } }) {
        Box(Modifier.fillMaxHeight().width(width).then(if (open) Modifier.fade(0f to ink, .55f to ink.copy(alpha = .93f), 1f to Color.Transparent) else Modifier.fade(0f to ink.copy(alpha = firm), .7f to ink.copy(alpha = .9f * firm), 1f to Color.Transparent))) {
            Column(Modifier.fillMaxHeight().padding(start = 22.dp, top = 27.dp, bottom = 27.dp).width(if (open) 210.dp else 44.dp)
                .onPreviewKeyEvent { k -> (k.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT).also { if (it && k.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN && k.nativeKeyEvent.repeatCount == 0) leave() } }
                .onFocusChanged { open = it.hasFocus }.focusProperties { onEnter = { here.requestFocus() } }.focusGroup(), Arrangement.spacedBy(4.dp)) {
                Row(Modifier.padding(start = 7.dp)) { Logo(26.dp, if (open) 17.sp else null, moves) }
                Spacer(Modifier.weight(1f))
                @Composable fun small(id: String, label: String, icon: ImageVector, go: () -> Unit) = Focusable(id, go, Modifier.fillMaxWidth(), focusBg = Color(0x40FFFFFF)) { Row(Modifier.height(35.dp).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) { Ico(icon, 18.dp, C.accent); if (open) T(label, 15.sp, bold = true, modifier = Modifier.padding(start = 14.dp)) } }
                if (closeMini != null) { small("railgrow", "Voltar à tela cheia", Icons.Rounded.Fullscreen, growMini); small("railmini", "Fechar janelinha", Icons.Rounded.PictureInPictureAlt, closeMini) }
                Focusable("railquem", who, Modifier.fillMaxWidth(), focusBg = Color(0x40FFFFFF)) { Row(Modifier.height(35.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) { Avatar(me, 24.dp); if (open) T(if (me.kids) "Sair" else me.name, 15.sp, bold = true, modifier = Modifier.padding(start = 11.dp)) } }
                tabs.forEach { t ->
                    if (t.screen == Screen.Settings) Spacer(Modifier.weight(1f))
                    val on = t.screen == current
                    Focusable("rail${t.label}", { go(t.screen) }, Modifier.fillMaxWidth().then(if (on) Modifier.focusRequester(here) else Modifier), focusBg = Color(0x40FFFFFF)) { f ->
                        Row(Modifier.height(35.dp).padding(start = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Box(Modifier.size(3.dp, if (on) 15.dp else 0.dp).clip(Pill).background(C.accent))
                            Ico(t.icon, 18.dp, if (on || f || open || me.kids) C.text else C.dim)
                            if (open) T(t.label, 15.sp, bold = true, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
                if (me.kids) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** O que está no ar abre direto no canal confirmado. O que ainda vai passar pode virar lembrete. */
@Composable fun rememberHighlightOpener(vm: AppVm, /** jogo entre dois times abre a página dele */ page: Boolean = true, /** jogo que já começou abre direto no canal; a seta para cima mostra as estatísticas */ direct: Boolean = false): (Highlight) -> Unit {
    var asking by remember { mutableStateOf<Highlight?>(null) }
    val set by vm.reminders.collectAsStateWithLifecycle()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val permit = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    asking?.let { h ->
        val future = h.start > vm.clock + 60_000; val has = set.any { it.key == h.key }
        val mine by produceState(h.film, h.key) { value = vm.owned(h) }
        val saved by vm.recordings.collectAsStateWithLifecycle(); val tape = h.channel?.let { vm.taping(it, h.start, h.stop, saved) }
        fun remind(auto: Boolean) { asking = null; vm.remind(h, auto); if (android.os.Build.VERSION.SDK_INT >= 33) permit.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        val whenIs = "${day(h.start, vm.clock)}, ${hour(h.start)}" + (h.channel?.let { " em ${it.name}" } ?: if (h.game == null) ". O guia ainda não diz o canal." else "") + (h.game?.let { ". " + tv.sintonia.app.data.Agenda.toldLine(it) + "." } ?: "")
        @Composable fun frame(body: @Composable () -> Unit) = if (PHONE) Rise({ asking = null }) { RiseHead(h.title, whenIs); Block { body() } } else Dialog({ asking = null }) { CompositionLocalProvider(LocalFocusMemory provides remember(h) { FocusMemory() }) {
            Column(Modifier.width(440.dp).clip(Round).background(Color(0xFF1C212B)).padding(24.dp), Arrangement.spacedBy(8.dp)) { T(h.title, 20.sp, bold = true, lines = 2); T(whenIs, 14.sp, C.dim, lines = 4, modifier = Modifier.padding(bottom = 4.dp)); body() } } }
        val inset = if (PHONE) Modifier.padding(10.dp, 8.dp) else Modifier
        frame {
                    @Composable fun op(id: String, label: String, first: Boolean = false, go: () -> Unit) = if (PHONE) RiseRow(id, signOf(label), label, go = go) else Focusable(id, go, Modifier.fillMaxWidth(), first = first, bg = C.tileSoft) { f -> T(label, 15.sp, if (f) C.ink else C.text, true, modifier = Modifier.padding(14.dp, 9.dp)) }
                    // Marcada aqui, cancelada aqui: ninguém deve precisar procurar a gravação em Minha lista.
                    if (tape != null) { val waits = tape.state == tv.sintonia.app.data.Rec.WAIT
                        T(if (waits) "Marcado para gravar" else "Gravando agora", 14.sp, C.accent, true, modifier = inset); op("naoGravar", if (waits) "Cancelar a gravação" else "Parar e guardar a gravação", true) { asking = null; vm.stopRecording(tape) } }
                    if (future) {
                        if (has) op("tirar", "Cancelar lembrete", tape == null) { asking = null; vm.forget(h.key) }
                        else {
                            op("lembrar", "Me avisar 5 minutos antes", tape == null) { remind(false) }
                            if (h.channel != null) op("auto", "Abrir o canal sozinho na hora") { remind(true) }
                        }
                        mine?.let { m -> op("naLista", if (m.kind == tv.sintonia.app.data.Kind.SERIES) "Ver a série na sua lista" else "Ver o filme na sua lista, sem esperar") { asking = null; vm.open(Screen.Details(m)) } }
                        if (!PHONE && !Reminders.canCover(ctx)) {
                            T("Para o aviso aparecer por cima de outros aplicativos, o Android pede uma permissão.", 13.sp, C.dim, lines = 2)
                            op("permitir", "Permitir aviso sobre outros apps") { if (!Reminders.askCover(ctx)) vm.message = Reminders.HOW }
                        }
                    }
                    if (tape == null) h.channel?.let { c -> op("gravar", if (future) "Gravar" else "Gravar até o fim") { asking = null; vm.record(c, h.title, h.images.firstOrNull().orEmpty(), if (future) h.start else System.currentTimeMillis(), h.stop + tv.sintonia.app.Recorder.TAIL) } }
                    h.channel?.let { c -> op("ver", "Assistir ${c.name} agora", !future && tape == null) { asking = null; vm.watch(c) } }
                    if (PHONE && !vm.kids && (h.channel == null || vm.shares(h.channel))) op("compartilhar", "Compartilhar") { asking = null; vm.shareEvent(h) }
                    if (!future) mine?.let { m -> op("naLista", if (m.kind == tv.sintonia.app.data.Kind.SERIES) "Ver a série na sua lista" else "Ver o filme do começo, na sua lista") { asking = null; vm.open(Screen.Details(m)) } }
                    if (h.channel == null && h.slots.isEmpty() && h.maybe.isEmpty() && h.game != null) {
                        T("Procurar o canal na sua lista:", 14.sp, C.dim, lines = 2, modifier = inset)
                        tv.sintonia.app.data.Agenda.hints(h).take(3).forEach { t -> op("procurar$t", "Procurar $t") { asking = null; vm.seek(t) } }
                    }
                    if (h.channel == null && h.slots.isNotEmpty()) {
                        T("Um destes canais passa o jogo:", 14.sp, C.dim, lines = 2, modifier = inset)
                        h.slots.take(if (PHONE) 16 else 7).forEachIndexed { i, c -> op("op${c.id}", tv.sintonia.app.data.Agenda.slotName(c), !future && i == 0) { asking = null; vm.watch(c) } }
                    } else if (h.channel == null && h.maybe.isNotEmpty()) {
                        T("Na sua lista, estes costumam passar ${h.label}:", 14.sp, C.dim, lines = 2, modifier = inset)
                        h.maybe.take(if (future) 3 else 6).forEachIndexed { i, c -> op("op${c.id}", c.name, !future && i == 0) { asking = null; vm.watch(c) } }
                    }
        }
    }
    return { h ->
        when {
            direct && h.channel != null && h.start <= vm.clock && h.stop > vm.clock && h.game?.over != true -> vm.watch(h.channel)
            page && h.game?.duel == true -> vm.open(Screen.Match(h))
            h.start > vm.clock + 60_000 -> asking = h
            h.channel != null -> vm.watch(h.channel)
            h.maybe.isNotEmpty() || h.slots.isNotEmpty() || h.game != null -> asking = h
            else -> vm.message = "${day(h.start, vm.clock)}, ${hour(h.start)}. Não encontrei esse evento em nenhum canal da sua lista."
        }
    }
}
