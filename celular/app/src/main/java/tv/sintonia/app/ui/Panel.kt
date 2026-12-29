package tv.sintonia.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer

private enum class Side(val label: String) { STATS("Números"), PLAYS("Lances"), TEAMS("Times") }

/** Painel do jogo: o canal grande de um lado e os números do jogo, menores, do outro. */
@Composable fun PanelScreen(vm: AppVm, h: Highlight) {
    val game = h.game ?: return; var m by remember { mutableStateOf<Match?>(null) }; var tried by remember { mutableStateOf(false) }
    Every(h.key) { vm.repo.match(game)?.let { m = it }; tried = true; if (m?.state == "post") 3_600_000L else if (m == null) 20_000L else 25_000L }
    // Sair daqui para a tela cheia continua o mesmo canal; para qualquer outro lugar, ele para.
    DisposableEffect(Unit) { onDispose { if (!vm.mini && vm.stack.last() != Screen.Live && vm.stack.last() !is Screen.Panel) vm.live.stop() } }
    val g = vm.scores[game.key] ?: game; val x = m; val (hc, ac) = g.colors; var left by remember { mutableStateOf(vm.panelLeft) }; var part by rememberSaveable { mutableStateOf(Side.STATS) }
    Stadium(hc, ac, Modifier.fillMaxSize(), .5f); Box(Modifier.fillMaxSize().background(C.ink.copy(alpha = .55f)))
    Row(Modifier.fillMaxSize().padding(20.dp, 18.dp), Arrangement.spacedBy(14.dp)) {
        @Composable fun numbers() = Column(Modifier.width(276.dp).fillMaxHeight().clip(Soft).background(Color(0xD911151D)).border(1.dp, Color(0x1FFFFFFF), Soft).padding(8.dp), Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth().clip(Pill).background(Color(0x660B0D12)).padding(3.dp).focusRestorer().focusGroup()) { Side.entries.forEach { s -> Focusable("lado$s", { part = s }, Modifier.weight(1f), shape = Pill, bg = if (s == part) C.tile else Color.Transparent, onFocus = { part = s }) { f -> Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) { T(s.label, 12.sp, if (f) C.ink else if (s == part) C.text else C.dim, true) } } } }
            val none = if (x == null) (if (tried) "Não consegui buscar os números. Tento de novo daqui a pouco." else "Buscando os números do jogo…") else when (part) { Side.STATS -> if (x.stats.isEmpty() && x.leaders.isEmpty()) (if (x.state == "pre") "Os números aparecem aqui quando o jogo começar." else "Este jogo ainda não tem números para mostrar.") else null; Side.PLAYS -> if (x.events.isEmpty() && x.feed.isEmpty()) "Ainda não há lances." else null; Side.TEAMS -> if (x.home == null && x.away == null) "A escalação ainda não saiu." else null }
            if (none != null) Box(Modifier.fillMaxSize().padding(16.dp), Alignment.Center) { T(none, 13.sp, C.dim, lines = 3) }
            else key(part) { LazyColumn(Modifier.fillMaxSize().focusGroup()) { if (x != null) when (part) {
                Side.STATS -> { itemsIndexed(x.stats) { i, s -> StatRow("ps$i", s, hc, ac, 48.dp) }
                    itemsIndexed(x.leaders) { i, l -> Focusable("pl$i", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Column(Modifier.fillMaxWidth().padding(10.dp, 6.dp), Arrangement.spacedBy(3.dp)) { T(l.label, 11.sp, C.dim, true); listOf(l.home to g.homeLogo, l.away to g.awayLogo).forEach { (s, logo) -> Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { Pic(logo, Modifier.size(16.dp), ContentScale.Fit); T(s.name.ifEmpty { "Sem dados" }, 12.sp, modifier = Modifier.weight(1f)); T(s.text, 12.sp, bold = true) } } } } } }
                Side.PLAYS -> itemsIndexed(x.events.ifEmpty { x.feed }) { i, p -> Focusable("pe$i", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Row(Modifier.fillMaxWidth().padding(10.dp, 6.dp), Arrangement.spacedBy(6.dp)) { p.home?.let { Pic(if (it) g.homeLogo else g.awayLogo, Modifier.size(18.dp), ContentScale.Fit) }
                    Column(Modifier.weight(1f)) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) { T(p.time, 11.sp, C.accent, true); Mark(p.kind, g.path) }; T(p.score, 12.sp, bold = true) }; T(p.text, 12.sp, bold = p.kind == Play.Kind.GOAL, lines = 3) } } } }
                Side.TEAMS -> listOfNotNull(x.home, x.away).forEachIndexed { t, l -> item { T(l.team + if (l.formation.isEmpty()) "" else "  ·  ${l.formation}", 13.sp, C.accent, true, modifier = Modifier.padding(10.dp, 8.dp, 10.dp, 4.dp)) }
                    itemsIndexed(l.players.sortedBy { !it.starter }) { i, p -> Focusable("pt$t$i", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Row(Modifier.padding(10.dp, 4.dp)) { T(p.number, 12.sp, C.dim, true, modifier = Modifier.width(28.dp)); T(p.name, 12.sp, if (p.starter) C.text else C.dim, p.starter) } } } }
            } } }
        }
        if (left) numbers()
        Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) {
            Focusable("telao", { vm.live.channel?.let(vm::watch) }, Modifier.fillMaxWidth().aspectRatio(16f / 9f), first = true, bg = Color.Black, ring = true) { f -> LiveVideo(vm.live); HouseMark(vm)
                if (vm.live.status == LivePlayer.Status.FAILED) Bars() else if (vm.live.status == LivePlayer.Status.LOADING && !vm.live.pictured) Static()
                if (vm.live.status != LivePlayer.Status.PLAYING) Box(Modifier.align(Alignment.Center).clip(Round).background(Color(0xCC0B0D12)).padding(14.dp, 8.dp)) { T(if (vm.live.status == LivePlayer.Status.FAILED) "Canal fora do ar" else "Sintonizando ${vm.live.channel?.name.orEmpty()}…", 14.sp, if (vm.live.status == LivePlayer.Status.FAILED) C.accent else C.dim, true) }
                else if (f) T("OK abre em tela cheia", 11.sp, bold = true, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).clip(Pill).background(Color(0xB30B0D12)).padding(10.dp, 4.dp)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                @Composable fun RowScope.team(name: String, logo: String?, end: Boolean) = Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp, if (end) Alignment.End else Alignment.Start), Alignment.CenterVertically) { if (!end) Pic(logo, Modifier.size(46.dp), ContentScale.Fit); T(name, 15.sp, bold = true, lines = 2, modifier = Modifier.weight(1f, false)); if (end) Pic(logo, Modifier.size(46.dp), ContentScale.Fit) }
                team(g.home, g.homeLogo, false)
                Column(Modifier.width(170.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
                    val pre = x?.state == "pre" || x == null && !g.live && !g.over
                    T(if (pre) hour(g.start) else "${x?.homeScore?.ifEmpty { null } ?: g.homeScore.ifEmpty { "0" }}  x  ${x?.awayScore?.ifEmpty { null } ?: g.awayScore.ifEmpty { "0" }}", 32.sp, bold = true)
                    T(if (pre) "Pré-jogo" else (x?.clock ?: g.clock).ifEmpty { if (g.over) "Encerrado" else "Ao vivo" }, 12.sp, C.accent, true) }
                team(g.away, g.awayLogo, true)
            }
            Row(Modifier.focusRestorer().focusGroup(), Arrangement.spacedBy(8.dp)) { Btn("Tela cheia", Icons.Rounded.Fullscreen, id = "painelcheia") { vm.live.channel?.let(vm::watch) }; Btn("Trocar de lado", Icons.Rounded.SwapHoriz, id = "painellado") { left = !left; vm.panelLeft = left } }
        }
        if (!left) numbers()
    }
}
