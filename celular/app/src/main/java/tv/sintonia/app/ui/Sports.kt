@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.Reminders
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

data class GameCard(val h: Highlight, val big: Boolean = false) : Card { override val id get() = "j${h.key}" }

private val red = Color(0xFFE5322D); private val yellow = Color(0xFFF2C230); private val green = Color(0xFF3FB56B)
private fun Game.asHighlight() = Highlight(key, Topic.SPORT, title, league, start, start + 2 * 3_600_000L, listOfNotNull(homeLogo, awayLogo), null, game = this)
/** quadro grande com contagem regressiva; mais de um jogo vira páginas */
data class CountCard(val l: List<Highlight>, /** no Início: com o jogo começando, o OK já abre o canal */ val direct: Boolean = false) : Card { override val id get() = "contagem" }

/** Repete enquanto o app está na tela; em segundo plano não consulta nada. */
@Composable fun Every(key: Any?, block: suspend () -> Long) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(key) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) delay(block()) } }
}

/** "Começa em 35 min" perto da hora; antes disso, o dia. */
fun starts(start: Long, now: Long): String = (start - now).let { if (it <= 0) "Começando" else if (it < 6 * 3_600_000L) "Começa em ${span(it)}" else "${day(start, now)}, ${hour(start)}" }

/** Os jogos que a tela mostra: todo ao vivo, de qualquer esporte, vem primeiro e nunca fica atrás do "Ver todos"; depois os principais que vêm e os encerrados. */
internal fun dayGames(l: List<Highlight>, all: Boolean, now: (Highlight) -> Game?): List<Highlight> {
    val (live, rest) = l.partition { now(it)?.live == true }
    return live + (if (all) rest else rest.take((10 - live.size).coerceAtLeast(0))).sortedWith(compareBy({ if (now(it)?.over == true) 1 else 0 }, { it.start }))
}

/** O nome do dia, visto de hoje: 0 é hoje. */
private fun dayName(n: Int): String { val t = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, n) }.time; val f = java.text.SimpleDateFormat("EEEE, dd/MM", java.util.Locale("pt", "BR")).format(t)
    return when (n) { 0 -> "Jogos de hoje"; -1 -> "Resultados de ontem"; 1 -> "Jogos de amanhã"; else -> f.replaceFirstChar { it.uppercase() } } }

@Composable fun SportsScreen(vm: AppVm) {
    Every(Unit) { vm.refreshScores(); 30_000 }
    var order by remember { mutableIntStateOf(vm.visit) }
    val channels by produceState<List<Card>?>(null, vm.revision, vm.visit) {
        val ids = vm.ids(); val d = vm.repo.dao
        value = airing(vm, d.categories(ids, Kind.LIVE).filter { Highlights.topic(it.category) == Topic.SPORT }.flatMap { d.byCategory(ids, Kind.LIVE, it.category, 30) }.distinctBy { Titles.channelKey(it.name) }.take(40)).let { l -> val new = if (vm.roam) l.shuffled(kotlin.random.Random(vm.visit)).sortedBy { if (it is AirCard) 0 else 1 } else l
            // O guia se atualiza com a tela aberta: a ordem fica, para a seleção não sumir debaixo do controle.
            val old = value.orEmpty().withIndex().associate { it.value.id to it.index }; val same = order == vm.visit; order = vm.visit; if (same) new.sortedBy { old[it.id] ?: Int.MAX_VALUE } else new
        }
    }
    val tables by produceState(emptyList<Card>(), vm.revision) { value = vm.repo.standings().map { StandCard(it) } }
    val open = rememberHighlightOpener(vm)
    var only by rememberSaveable { mutableStateOf(ALL) }; var at by rememberSaveable { mutableIntStateOf(0) }; var all by rememberSaveable { mutableStateOf(false) }; var tune by remember { mutableStateOf(false) }; val chosen = remember { FocusRequester() }
    LaunchedEffect(Unit) { vm.loadAhead() }
    LaunchedEffect(at, vm.taste, vm.highlightsReady, vm.allGames) { if (vm.highlightsReady) { vm.loadDay(at); if (at + 1 <= LAST) vm.loadDay(at + 1) } }
    if (tune) TastesDialog(vm) { tune = false }
    var series by rememberSaveable { mutableStateOf("") }
    // Já busca ao entrar em Esportes: quando a aba é aberta, as corridas costumam estar prontas.
    if (Sport.F1 !in vm.tastes.hidden) Every(Unit) { vm.loadMotor(); 20 * 60_000L }
    fun now(h: Highlight) = h.game?.let { vm.scores[it.key] ?: it }
    fun mine(l: List<Highlight>) = if (only == ALL) l else l.filter { it.game?.sport?.label == only }
    val minute = vm.clock / 60_000
    // Os principais do dia, na hora em que acontecem: ao vivo, depois os que vêm, depois os encerrados.
    val games = remember(vm.agendas, vm.races, vm.scores, at, only, minute, vm.taste) { vm.agendas[at]?.let { l -> if (at != 0) mine(l) else {
        // Também está acontecendo hoje: o jogo que começou antes da meia-noite e a corrida na pista.
        fun on(x: List<Highlight>) = x.filter { now(it)?.live == true && it.game?.sport !in vm.tastes.hidden }
        mine((l + on(vm.agendas[-1].orEmpty()) + if (l.any { it.game?.sport == Sport.F1 && now(it)?.live == true }) emptyList() else on(vm.races)).distinctBy { it.key }) } } }
    LaunchedEffect(at, vm.taste, vm.highlightsReady) { if (at == 0 && vm.highlightsReady && java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) < 5) vm.loadDay(-1, true) }
    val shown = remember(games, all, vm.scores, minute) { games?.let { l -> dayGames(l, all, ::now) } }
    val sorts = remember(vm.taste, vm.allGames, vm.ahead, vm.agendas) { val have = (vm.allGames + vm.ahead + vm.agendas.values.flatten()).mapNotNull { it.game?.sport }.toSet(); vm.tastes.order.filter { (it in have || it == Sport.F1) && it !in vm.tastes.hidden } }
    val rows = remember(channels, tables, only, vm.ahead, vm.allGames, vm.agendas, vm.scores, at, minute, vm.taste) {
        val sport = mine(vm.allGames.filter { it.topic == Topic.SPORT && it.game?.sport !in vm.tastes.hidden })
        val seen = vm.agendas[at].orEmpty().mapTo(HashSet()) { it.key }
        val next = (mine(vm.agendas[at + 1].orEmpty()).take(14) + sport.filter { it.start > vm.clock + 24 * 3_600_000L }).filter { it.key !in seen && now(it)?.over != true && it.start > vm.clock }.distinctBy { it.key }
            .let { l -> val first = l.filter { vm.tastes.follows(it.game!!) }; (first + l).distinctBy { it.key }.take(24) }.sortedBy { it.start }
        val top = Highlights.top(sport, vm.clock); val far = mine(vm.ahead).filter { a -> sport.none { it.key == a.key } && a.game?.sport !in vm.tastes.hidden }
        listOf(RowSpec("Próximos jogos", next.map { MiniCard(it) }), RowSpec("Canais de esporte", if (only == ALL) channels.orEmpty() else emptyList(), move = Move.ROLL), RowSpec("Jogos decisivos", if (top.isEmpty()) emptyList() else listOf(CountCard(top))),
            RowSpec("Próximos grandes eventos", far.take(24).map { GameCard(it) }), RowSpec("Classificação", if (only == ALL) tables else tables.filter { t -> (t as? StandCard)?.s?.league.let { l -> (Sport.entries.firstOrNull { l in it.leagues } ?: Sport.SOCCER).label == only } })).filter { !it.cards.isNullOrEmpty() }
    }
    // Do lado do menu o fundo é liso: os ícones ficam sempre limpos.
    Stadium(Color(0xFF2B4C9B), Color(0xFF8A3A22), Modifier.fillMaxSize(), .5f, false); Box(Modifier.fillMaxSize().background(C.ink.copy(alpha = .45f))); Box(Modifier.fillMaxSize().fade(0f to C.ink, .1f to C.ink, .34f to Color.Transparent))
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(110.dp)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (PHONE) 4.dp else 26.dp, bottom = if (PHONE) 30.dp else 120.dp)) {
            item(key = "\u0000titulo") { Row(Modifier.fillMaxWidth().slide().padding(start = side(92.dp), end = side(40.dp), bottom = 12.dp).focusProperties { onEnter = { runCatching { chosen.requestFocus() } } }.focusGroup(), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                if (!PHONE) T("Esportes", 26.sp, bold = true, modifier = Modifier.padding(end = 8.dp))
                (listOf(ALL) + sorts.map { it.label } + if (tables.isEmpty()) emptyList() else listOf(TABLES)).forEach { s -> Focusable("filtro$s", { only = s }, if (s == only) Modifier.focusRequester(chosen) else Modifier, shape = Pill, bg = if (s == only) C.accent else C.tileSoft, onFocus = { only = s; all = false }) { f -> T(s, 12.sp, if (f || s == only) C.ink else C.text, true, modifier = Modifier.padding(12.dp, 6.dp)) } }
                Spacer(Modifier.weight(1f)); Focusable("preferencias", { tune = true }, shape = Pill, bg = C.tileSoft) { f -> Row(Modifier.padding(12.dp, 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Tune, 15.dp, if (f) C.ink else C.text); T("Preferências", 12.sp, if (f) C.ink else C.text, true) } }
            } }
            if (only == Sport.F1.label) { motorTab(vm, series, { series = it }, open); return@LazyColumn }
            if (only == TABLES) { item(key = "tabelas") { Shelf(vm, RowSpec("Classificação", tables), true, open) { _, _, _ -> } }; return@LazyColumn }
            item(key = "\u0000dia") { Row(Modifier.padding(start = side(92.dp), bottom = 10.dp).focusGroup(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                @Composable fun arrow(id: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, step: Int) = Focusable(id, { if (on) { at += step; all = false } }, Modifier.size(34.dp), shape = Pill, bg = C.tileSoft, zoom = 1.08f) { f -> Box(Modifier.fillMaxSize(), Alignment.Center) { Ico(icon, 22.dp, if (f) C.ink else if (on) C.text else Color(0x55FFFFFF)) } }
                arrow("diaantes", Icons.Rounded.ChevronLeft, at > FIRST, -1); T(dayName(at), 19.sp, bold = true, modifier = Modifier.widthIn(min = if (PHONE) 120.dp else 190.dp).wrapContentWidth()); arrow("diadepois", Icons.Rounded.ChevronRight, at < LAST, 1)
                val live = games.orEmpty().count { now(it)?.live == true }; if (live > 0) Chip(if (PHONE) "$live ao vivo" else if (live == 1) "1 jogo ao vivo" else "$live jogos ao vivo", bg = Red)
                if (PHONE && !vm.kids && !shown.isNullOrEmpty()) Dot("Compartilhar os jogos", Icons.Rounded.Share, 34.dp, 19.dp, bg = C.tileSoft) { vm.shareDay(games.orEmpty()) }
            } }
            if (shown == null) item(key = "\u0000espera") { T("Buscando os jogos…", 15.sp, C.dim, modifier = Modifier.padding(start = side(92.dp), top = 14.dp, bottom = 26.dp)) }
            else if (shown.isEmpty()) item(key = "\u0000vazio") { T("Não encontrei jogos para este dia.", 15.sp, C.dim, modifier = Modifier.padding(start = side(92.dp), top = 14.dp, bottom = 26.dp)) }
            else {
                itemsIndexed(shown.chunked(if (PHONE) 1 else 2), key = { i, _ -> "dupla$i" }) { n, pair -> Row(Modifier.padding(start = side(92.dp), end = side(40.dp), bottom = 10.dp).focusGroup(), Arrangement.spacedBy(12.dp)) {
                    pair.forEachIndexed { i, h -> DayTile(vm, h, "dia${h.key}", n == 0 && i == 0, Modifier.weight(1f), open) }; if (!PHONE && pair.size == 1) Spacer(Modifier.weight(1f)) } }
                if (!all && games.orEmpty().size > shown.size) item(key = "\u0000todos") { Box(Modifier.fillMaxWidth().padding(bottom = 10.dp, end = 0.dp, start = if (PHONE) 0.dp else 52.dp), Alignment.Center) { Focusable("todosjogos", { all = true }, shape = Pill, bg = C.tileSoft) { f -> T("Ver todos os ${games.orEmpty().size} jogos", 13.sp, if (f) C.ink else C.text, true, modifier = Modifier.padding(18.dp, 8.dp)) } } }
            }
            itemsIndexed(rows, key = { _, r -> r.title }) { _, r -> Shelf(vm, r, false, open) { _, _, _ -> } }
        }
    }
}

private const val FIRST = -3; private const val LAST = 6

/** cartão pequeno de "Próximos jogos" */
data class MiniCard(val h: Highlight) : Card { override val id get() = "m${h.key}" }

/** Um jogo do dia: mandante, hora ou placar, visitante, e o canal embaixo. */
@Composable private fun DayTile(vm: AppVm, h: Highlight, id: String, first: Boolean, modifier: Modifier, open: (Highlight) -> Unit) {
    val g = h.game?.let { vm.scores[it.key] ?: it } ?: return; val (hc, ac) = g.colors; val set by vm.reminders.collectAsState()
    val x = g.homeScore.toIntOrNull() ?: 0; val y = g.awayScore.toIntOrNull() ?: 0; fun ink(won: Boolean) = if (g.over && !won) C.dim else C.text
    Focusable(id, { open(h) }, modifier.height(94.dp), shape = Soft, first = first, ring = true, zoom = 1.02f) {
        Box(Modifier.fillMaxSize().background(Color(0xE610141D)).fade(0f to hc.copy(alpha = .34f), .42f to Color.Transparent, .58f to Color.Transparent, 1f to ac.copy(alpha = .34f))); Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft))
        Row(Modifier.align(Alignment.TopCenter).padding(top = 7.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { if (g.badge != null) Pic(g.badge, Modifier.size(13.dp), ContentScale.Fit); T(listOf(g.league, g.stage).filter { it.isNotEmpty() }.distinct().joinToString(" · "), 10.sp, C.dim, true, modifier = Modifier.widthIn(max = 230.dp)); if (vm.tastes.follows(g)) Ico(Icons.Rounded.Star, 12.dp, C.accent); if (set.any { it.key == h.key }) Ico(Icons.Rounded.Notifications, 12.dp) }
        if (g.pair) Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Side(g.homeLogo, "", 34.dp); T(g.home, if (PHONE) 12.sp else 13.sp, ink(x >= y), true, 2, Modifier.padding(start = 8.dp).weight(1f))
            Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(if (g.homeScore.isEmpty()) hour(g.start) else "${g.homeScore} x ${g.awayScore}", 19.sp, bold = true)
                if (g.live) T(g.clock.ifEmpty { "Ao vivo" }, 10.sp, Color(0xFFFF8A80), true) else if (g.over) T("Encerrado", 10.sp, C.dim, true) }
            BasicText(g.away, Modifier.padding(end = 8.dp).weight(1f), TextStyle(ink(y >= x), if (PHONE) 12.sp else 13.sp, FontWeight.SemiBold, fontFamily = Outfit, textAlign = TextAlign.End, lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis); Side(g.awayLogo, "", 34.dp)
        } else Column(Modifier.align(Alignment.Center).padding(horizontal = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(g.title, 14.sp, bold = true); T(if (g.live) "Ao vivo" else if (g.over) "Encerrado" else hour(g.start), 13.sp, if (g.live) Color(0xFFFF8A80) else C.accent, true) }
        if (!g.over) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { val have = h.channel != null; Ico(Icons.Rounded.Tv, 11.dp, if (have) C.accent else C.dim); T(where(h), 10.sp, if (have) C.accent else C.dim, true, modifier = Modifier.widthIn(max = 250.dp)) }
    }
}

/** Jogo de outro dia, em tamanho pequeno. */
@Composable fun MiniTile(vm: AppVm, h: Highlight, id: String, first: Boolean, open: (Highlight) -> Unit) {
    val g = h.game ?: return; val set by vm.reminders.collectAsState()
    Focusable(id, { open(h) }, Modifier.size(186.dp, 100.dp), shape = Soft, first = first, ring = true, zoom = 1.04f, bg = Color(0xE610141D)) {
        Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft))
        Column(Modifier.fillMaxSize().padding(11.dp, 7.dp), Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) { T("${day(g.start, vm.clock)}, ${hour(g.start)}", 10.sp, C.accent, true, modifier = Modifier.weight(1f)); if (set.any { it.key == h.key }) Ico(Icons.Rounded.Notifications, 11.dp); T(g.league, 9.sp, C.dim, modifier = Modifier.padding(start = 4.dp).widthIn(max = 76.dp)) }
            if (g.pair) listOf(g.homeLogo to g.home, g.awayLogo to g.away).forEach { (l, n) -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Side(l, "", 17.dp); T(n, 12.sp, bold = true) } }
            else T(g.title, 12.sp, bold = true, lines = 2)
            if (g.pair) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { val c = if (h.channel != null) C.accent else C.dim; Ico(Icons.Rounded.Tv, 10.dp, c); T(where(h), 9.sp, c, true) }
        }
    }
}

val CLUBS = listOf("Flamengo", "Corinthians", "Palmeiras", "São Paulo", "Vasco da Gama", "Santos", "Fluminense", "Botafogo", "Grêmio", "Internacional", "Cruzeiro", "Atlético Mineiro", "Bahia", "Fortaleza", "Ceará", "Vitória", "Sport Recife", "Brasil", "Real Madrid", "Barcelona")

/** O que ver primeiro, o que esconder, os times que sigo e os avisos de gol. */
@Composable internal fun TastesDialog(vm: AppVm, close: () -> Unit) { var alerts by remember { mutableStateOf(false) }; if (alerts) AlertsDialog(vm) { alerts = false } else TastesBody(vm, { alerts = true }, close) }
@Composable private fun TastesBody(vm: AppVm, alerts: () -> Unit, close: () -> Unit) = androidx.compose.ui.window.Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    val t = vm.tastes; vm.taste
    LazyColumn(Modifier.wide(640.dp).heightIn(max = if (PHONE) 640.dp else 480.dp).panel(Round), contentPadding = PaddingValues(if (PHONE) 16.dp else 24.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { T("Preferências de esporte", 21.sp, bold = true); T("O primeiro da lista aparece na frente, aqui e nos destaques do Início.", 13.sp, C.dim, modifier = Modifier.padding(bottom = 4.dp)) }
        itemsIndexed(t.order, key = { _, s -> s.name }) { i, s -> vm.taste; val on = s !in t.hidden; Row(Modifier.fillMaxWidth().focusGroup(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            T("${i + 1}. ${s.label}", 15.sp, if (on) C.text else C.dim, true, modifier = Modifier.weight(1f))
            Focusable("sobe${s.name}", { if (i > 0) { t.order = t.order.toMutableList().apply { add(i - 1, removeAt(i)) }; vm.tasted() } }, first = i == 0, shape = Pill, bg = C.tileSoft) { f -> Row(Modifier.padding(12.dp, 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.ArrowUpward, 14.dp, if (f) C.ink else C.text); T(if (i == 0) "Primeiro" else "Subir", 12.sp, if (f) C.ink else C.text, true) } }
            Focusable("ver${s.name}", { t.hidden = if (on) t.hidden + s else t.hidden - s; vm.tasted() }, Modifier.width(104.dp), shape = Pill, bg = if (on) C.accent.copy(alpha = .3f) else C.tileSoft) { f -> Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) { T(if (on) "Mostrando" else "Escondido", 12.sp, if (f) C.ink else C.text, true) } }
        } }
        item { T("Times que sigo", 16.sp, bold = true, modifier = Modifier.padding(top = 12.dp)); T("Os jogos deles vêm antes de todos. Outros times: abra um jogo e escolha Seguir.", 12.sp, C.dim) }
        itemsIndexed((t.teams + CLUBS).distinct().chunked(if (PHONE) 2 else 4), key = { i, _ -> "times$i" }) { _, l -> /* lido aqui dentro, senão a linha não se redesenha ao marcar */ vm.taste; Row(Modifier.fillMaxWidth().focusGroup(), Arrangement.spacedBy(7.dp)) { l.forEach { n -> val on = n in t.teams
            Focusable("time$n", { vm.follow(n) }, Modifier.weight(1f), shape = Pill, bg = if (on) C.accent else C.tileSoft) { f -> Box(Modifier.fillMaxWidth().padding(6.dp, 7.dp), Alignment.Center) { T(n, 12.sp, if (f || on) C.ink else C.text, true) } } }; repeat((if (PHONE) 2 else 4) - l.size) { Spacer(Modifier.weight(1f)) } } }
        item { vm.taste; Focusable("avisos", alerts, Modifier.fillMaxWidth().padding(top = 12.dp), shape = Soft, bg = C.tileSoft) { f -> Row(Modifier.fillMaxWidth().padding(14.dp, 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.NotificationsActive, 20.dp, if (f) C.ink else C.accent)
            Column(Modifier.weight(1f)) { T("Avisos durante os jogos", 14.sp, if (f) C.ink else C.text, true); T(word("Gols, resultados, corridas e lutas no canto da tela", "Gols, resultados, corridas e lutas"), 11.sp, if (f) C.ink.copy(alpha = .7f) else C.dim) }; T(listOf("Desligados", "Times que sigo", "Principais jogos")[t.goals], 12.sp, if (f) C.ink else C.accent, true); Ico(Icons.Rounded.ChevronRight, 18.dp, if (f) C.ink else C.dim) } } }
        item { Btn("Pronto", primary = true, id = "tastesok", onClick = close) }
    }
} }

private const val ALL = "Todos"
private const val TABLES = "Classificações"

/** Etiqueta escura com um desenho e um texto curto. */
@Composable private fun Chip(text: String, logo: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, bg: Color = Color(0xB30B0D12), modifier: Modifier = Modifier) = Row(modifier.clip(Pill).background(bg).border(1.dp, Color(0x26FFFFFF), Pill).padding(10.dp, 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    if (logo != null) Pic(logo, Modifier.size(15.dp), ContentScale.Fit); if (icon != null) Ico(icon, 14.dp, C.dim); T(text, 11.sp, bold = true)
}

/** Cartão de placar: os dois lados, o resultado ou a hora, e onde passa. */
@Composable fun GameTile(vm: AppVm, card: GameCard, id: String, first: Boolean, open: (Highlight) -> Unit, onFocus: (Hero) -> Unit) {
    val h = card.h; val g = h.game?.let { vm.scores[it.key] ?: it }
    if (g == null || !g.pair) return EventTile(vm, h, id, first, open, onFocus)
    val (hc, ac) = g.colors; val set by vm.reminders.collectAsState(); val told = set.any { it.key == h.key }
    val time = if (g.live) g.clock.ifEmpty { "Ao vivo" } else if (g.over) g.clock else if (card.big) starts(g.start, vm.clock) else "${day(g.start, vm.clock)}, ${hour(g.start)}"
    val x = g.homeScore.toIntOrNull() ?: 0; val y = g.awayScore.toIntOrNull() ?: 0; fun ink(won: Boolean) = if (g.over && !won) C.dim else C.text
    Focusable(id, { open(h) }, if (card.big) Modifier.size(if (PHONE) 324.dp else 412.dp, 156.dp) else Modifier.size(236.dp, 140.dp), shape = Soft, first = first, ring = true, zoom = 1.03f, onFocus = { onFocus(heroOf(h, vm.clock)) }) {
        if (card.big) Stadium(hc, ac, Modifier.fillMaxSize(), .85f) else Box(Modifier.fillMaxSize().background(Color(0xFF10141D)).fade(0f to hc.copy(alpha = .42f), .55f to Color.Transparent, 1f to ac.copy(alpha = .42f)))
        Box(Modifier.fillMaxSize().border(1.dp, Color(0x2EFFFFFF), Soft))
        if (card.big) {
            Row(Modifier.align(Alignment.TopCenter).padding(top = 9.dp), Arrangement.spacedBy(6.dp)) { Chip("${g.league} • $time", g.badge, if (told) Icons.Rounded.Notifications else null, if (g.live) Red else Color(0xB30B0D12)) }
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                T(g.home, 14.sp, ink(x >= y), true, 2, Modifier.weight(1f)); Side(g.homeLogo, "", if (PHONE) 44.dp else 60.dp)
                T(if (g.homeScore.isEmpty()) "VS" else "${g.homeScore} x ${g.awayScore}", if (g.homeScore.isEmpty()) 15.sp else 21.sp, bold = true, modifier = Modifier.width(if (PHONE) 62.dp else 92.dp).wrapContentWidth())
                Side(g.awayLogo, "", if (PHONE) 44.dp else 60.dp); Box(Modifier.weight(1f), Alignment.CenterEnd) { BasicText(g.away, Modifier.padding(start = 4.dp), TextStyle(ink(y >= x), 14.sp, FontWeight.SemiBold, fontFamily = Outfit, textAlign = TextAlign.End, lineHeight = 18.sp), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            Chip(where(h), icon = Icons.Rounded.Tv, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp).widthIn(max = 340.dp))
        } else Column(Modifier.fillMaxSize().padding(12.dp, 10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (g.badge != null) Pic(g.badge, Modifier.size(15.dp), ContentScale.Fit); T("${g.league} • $time", 11.sp, if (g.live) Color(0xFFFF8A80) else C.accent, true, modifier = Modifier.weight(1f)); if (told) Ico(Icons.Rounded.Notifications, 14.dp) }
            @Composable fun side(name: String, url: String?, score: String, won: Boolean) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Side(url, "", 27.dp); T(name, 13.sp, ink(won), true, modifier = Modifier.padding(start = 10.dp).weight(1f)); T(score, 16.sp, ink(won), true) }
            Column(Modifier.weight(1f), Arrangement.SpaceEvenly) { side(g.home, g.homeLogo, g.homeScore, x >= y); side(g.away, g.awayLogo, g.awayScore, y >= x) }
            if (!g.over) Chip(where(h), icon = Icons.Rounded.Tv, modifier = Modifier.widthIn(max = 212.dp))
        }
    }
}
/** O cartão diz a emissora do jogo; o destaque na cor mostra que ela está na lista. */
internal fun where(h: Highlight) = Agenda.toldShort(h)

private fun left(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); val d = s / 86_400; return (if (d > 0) "${d}d " else "") + "%02d:%02d:%02d".format(s / 3600 % 24, s / 60 % 60, s % 60) }

/** O jogo mais importante dos próximos dias, com contagem regressiva. Esquerda e direita trocam de jogo. */
@Composable fun CountTile(vm: AppVm, card: CountCard, id: String, first: Boolean, open: (Highlight) -> Unit, onFocus: (Hero) -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }; val n = at.coerceIn(0, card.l.lastIndex); val h = card.l[n]; val g = h.game!!.let { vm.scores[it.key] ?: it }
    val now by produceState(System.currentTimeMillis()) { while (true) { value = System.currentTimeMillis(); delay(1_000 - value % 1_000) } }
    val (hc, ac) = g.colors
    val play = h.channel?.takeIf { card.direct && now >= g.start - 10 * 60_000 }
    fun turn(k: androidx.compose.ui.input.key.KeyEvent): Boolean { val e = k.nativeKeyEvent; val d = when (e.keyCode) { android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1; android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1; else -> return false }
        if (n + d !in card.l.indices) return d > 0; if (e.action == android.view.KeyEvent.ACTION_DOWN) at = n + d; return true }
    Focusable(id, { if (play != null) vm.watch(play) else open(h) }, Modifier.size(790.dp, 252.dp).onPreviewKeyEvent(::turn), shape = RoundedCornerShape(20.dp), first = first, ring = true, onFocus = { onFocus(heroOf(h, vm.clock)) }) { f ->
        Stadium(hc, ac, Modifier.fillMaxSize())
        Chip(listOf(g.league, g.stage).filter { it.isNotEmpty() }.distinct().joinToString(" • "), g.badge, modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
        Box(Modifier.align(Alignment.Center).padding(horizontal = 70.dp).fillMaxWidth().height(124.dp).glass(RoundedCornerShape(18.dp)))
        if (g.pair) Row(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 30.dp), verticalAlignment = Alignment.CenterVertically) {
            Side(g.homeLogo, "", 104.dp); Column(Modifier.weight(1f).padding(start = 12.dp)) { T(g.home.uppercase(), 16.sp, bold = true, lines = 2); T("Mandante", 11.sp, C.dim) }
            Spacer(Modifier.width(196.dp)); Column(Modifier.weight(1f).padding(end = 12.dp), horizontalAlignment = Alignment.End) { BasicText(g.away.uppercase(), style = TextStyle(C.text, 16.sp, FontWeight.SemiBold, fontFamily = Outfit, textAlign = TextAlign.End, lineHeight = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis); T("Visitante", 11.sp, C.dim) }; Side(g.awayLogo, "", 104.dp)
        } else Row(Modifier.align(Alignment.CenterStart).padding(start = 92.dp).width(210.dp)) { T(g.title, 17.sp, bold = true, lines = 3) }
        Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
            if (g.live || now >= g.start) { LiveBadge(); T(if (g.homeScore.isEmpty()) "Agora" else "${g.homeScore} x ${g.awayScore}", 34.sp, bold = true); T(g.clock, 12.sp, C.dim, true) }
            else { T("Contagem regressiva", 11.sp, C.dim, true); BasicText(left(g.start - now), style = gold(30.sp)); T("${day(g.start, now)}, ${hour(g.start)}", 13.sp, bold = true) }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Chip(where(h), icon = Icons.Rounded.Tv, modifier = Modifier.widthIn(max = 230.dp)); if (g.place.isNotEmpty()) Chip(g.place, icon = Icons.Rounded.Place, modifier = Modifier.widthIn(max = 250.dp)); Chip(if (play != null) "Assistir agora" else if (g.duel) "Detalhes do jogo" else "Ver opções", bg = if (f) C.accent else Color(0xB30B0D12)) }
        if (card.l.size > 1) { if (n > 0) Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) { Ico(Icons.Rounded.ChevronLeft, 26.dp) }; if (n < card.l.lastIndex) Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)) { Ico(Icons.Rounded.ChevronRight, 26.dp) }
            Row(Modifier.align(Alignment.TopEnd).padding(16.dp), Arrangement.spacedBy(5.dp)) { card.l.indices.forEach { Box(Modifier.size(if (it == n) 16.dp else 6.dp, 6.dp).clip(Pill).background(if (it == n) C.accent else Color(0x66FFFFFF))) } } }
    }
}
fun gold(size: androidx.compose.ui.unit.TextUnit) = TextStyle(Brush.verticalGradient(listOf(Color(0xFFFFF0C2), Color(0xFFF0B544))), fontSize = size, fontWeight = FontWeight.SemiBold, fontFamily = Outfit)

@Composable fun TableScreen(s: Standing, /** no celular */ share: (() -> Unit)? = null) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(72.dp), if (PHONE) 4.dp else 36.dp, side(72.dp), 60.dp)) { item { Row(verticalAlignment = Alignment.CenterVertically) { T(s.league, 30.sp, bold = true, modifier = Modifier.weight(1f)); share?.let { Dot("Compartilhar", Icons.Rounded.Share, bg = C.tileSoft, go = it) } } }; table(s, emptySet(), true) }

private fun LazyListScope.table(s: Standing, mark: Set<String>, first: Boolean) = s.groups.forEachIndexed { n, g ->
    item { Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp, start = 12.dp, end = 12.dp)) { T(g.name.ifEmpty { "Classificação" }, 16.sp, C.accent, true, modifier = Modifier.weight(1f)); g.cols.forEach { T(it, 13.sp, C.dim, true, modifier = Modifier.width(if (PHONE) 36.dp else 70.dp)) } } }
    itemsIndexed(g.rows) { i, r -> Focusable("l$n/$i", {}, Modifier.fillMaxWidth(), first = first && n == 0 && i == 0, bg = if (r.name in mark) C.accent.copy(alpha = .25f) else Color.Transparent, focusBg = C.tile) { Row(Modifier.fillMaxWidth().padding(12.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) {
        T("${r.rank}", 15.sp, bold = true, modifier = Modifier.width(36.dp)); Box(Modifier.size(24.dp)) { Pic(r.logo, Modifier.fillMaxSize(), ContentScale.Fit) }; T(r.name, 15.sp, bold = true, modifier = Modifier.padding(start = 12.dp).weight(1f)); r.cells.forEach { T(it, 15.sp, modifier = Modifier.width(if (PHONE) 36.dp else 70.dp)) }
    } } }
}

/** Uma ação do jogo no celular: o ícone redondo com o nome embaixo. */
@Composable private fun RowScope.Quick(label: String, says: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean = false, go: () -> Unit) = Column(Modifier.weight(1f, false).widthIn(max = 92.dp).fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    Dot(says, icon, 48.dp, 22.dp, if (on) C.accent else C.text, C.tileSoft, go = go)
    androidx.compose.foundation.text.BasicText(label, Modifier.padding(horizontal = 4.dp), TextStyle(C.dim, 11.sp, fontFamily = Outfit, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 14.sp), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }

private enum class Part(val label: String) { SUMMARY("Resumo"), LAST("Últimos jogos"), TABLE("Classificação"), STATS("Estatísticas"), TEAMS("Escalações"), FEED("Lance a lance") }

/** Página de um jogo: placar, onde assistir e tudo o que a fonte sabe dele. */
@Composable fun MatchScreen(vm: AppVm, from: Highlight) {
    val h by produceState(from, from) { value = from; value = vm.repo.aired(vm.ids(), from) }; MatchPage(vm, h)
}
@Composable private fun MatchPage(vm: AppVm, h: Highlight) {
    val game = h.game ?: return
    var m by remember { mutableStateOf<Match?>(null) }; var tried by remember { mutableStateOf(false) }
    Every(h.key) {
        vm.repo.match(game)?.let { m = it }; tried = true
        val left = game.start - System.currentTimeMillis()
        when { m == null -> 20_000L; m?.state == "in" -> 25_000L; m?.state == "post" -> 3_600_000L; left < 75 * 60_000 -> 60_000L; else -> 900_000L }
    }
    val stand by produceState<Standing?>(null, game.path) { value = vm.repo.standing(game) }
    val g = vm.scores[game.key] ?: game; val state = m?.state ?: if (g.live) "in" else if (g.over) "post" else "pre"
    val dialog = rememberHighlightOpener(vm, page = false)
    var tab by rememberSaveable { mutableStateOf(Part.SUMMARY) }
    val tabs = Part.entries.filter { t -> when (t) { Part.SUMMARY -> true; Part.STATS -> !m?.stats.isNullOrEmpty(); Part.TEAMS -> m?.home != null || m?.away != null; Part.FEED -> !m?.feed.isNullOrEmpty(); Part.LAST -> !m?.homeLast.isNullOrEmpty() || !m?.awayLast.isNullOrEmpty(); Part.TABLE -> stand != null } }
    val (hc, ac) = g.colors
    val set by vm.reminders.collectAsState(); val reminded = set.any { it.key == h.key }
    val edge = with(androidx.compose.ui.platform.LocalDensity.current) { 70.dp.toPx() }; val foot = with(androidx.compose.ui.platform.LocalDensity.current) { (if (vm.mini) 195.dp else 70.dp).toPx() }
    // Só rola quando o foco se aproxima da borda: o placar fica à vista o quanto der.
    val calm = remember(edge, foot) { object : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = when { offset < edge -> offset - edge; offset + size > containerSize - foot -> minOf(offset + size - containerSize + foot, offset - edge / 4); else -> 0f } } }
    Stadium(hc, ac, Modifier.fillMaxSize(), .8f); Box(Modifier.fillMaxSize().fade(.35f to Color.Transparent, .75f to C.ink.copy(alpha = .8f), vertical = true))
    CompositionLocalProvider(LocalBringIntoViewSpec provides calm) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(72.dp), if (PHONE) 4.dp else 24.dp, side(72.dp), if (PHONE) 30.dp else if (vm.mini) 195.dp else 70.dp)) {
            item(key = "placar") { Scoreboard(vm, g, m, state) }
            item(key = "acoes") {
                val watch = if (state == "post") emptyList() else (listOfNotNull(h.channel) + if (h.channel == null || h.game.tv.isNotEmpty()) h.maybe else emptyList()).distinctBy { it.id }.take(3); val tv = h.game.tv; val slots = if (state == "post" || h.channel != null) emptyList() else h.slots
                Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (state != "post") {
                        Row(Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Tv, 16.dp, C.accent); T(Agenda.toldLine(h.game), 14.sp, bold = true, lines = 3, modifier = Modifier.weight(1f, false)) }
                        val mine = if (tv.isNotEmpty()) (if (watch.isNotEmpty()) "Na sua lista:" else if (slots.isNotEmpty()) "A sua lista tem os canais, mas não diz qual é o deste jogo: escolha um." else "Não achei esse canal na sua lista.")
                            else if (h.channel != null) "O guia da sua lista confirma o canal:" else if (watch.isNotEmpty()) "Canais da sua lista para tentar:" else "Não achei o canal na sua lista."
                        T(mine, 12.sp, C.dim, lines = 3, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Buttons(Modifier.focusRestorer().focusGroup(), middle = true) {
                        val future = state == "pre" && h.start > vm.clock + 60_000
                        if (future) Btn(if (reminded) "Lembrete marcado" else "Me avisar", if (reminded) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications, primary = !reminded, first = true, id = "avisar") { dialog(h) }
                        watch.forEachIndexed { i, c -> Btn(c.name, Icons.Rounded.PlayArrow, primary = !future && i == 0, first = !future && i == 0, id = "canal${c.id}") { vm.watch(c) } }
                        // Com o jogo na janelinha, o painel segue no mesmo canal.
                        val shown = vm.live.channel?.takeIf { vm.mini && vm.film == null } ?: watch.firstOrNull()
                        if (!PHONE && shown != null && (state == "in" || state == "pre" && g.start - vm.clock < 3_600_000)) Btn("Painel do jogo", Icons.Rounded.ViewSidebar, first = watch.isEmpty(), id = "painel") { vm.panel(h, shown) }
                    }
                    // Sem canal nenhum, procurar é o botão principal; com canais, vira uma ação discreta junto das outras.
                    val hints = if (state == "post" || h.channel != null) emptyList() else Agenda.hints(h).take(4); val lost = watch.isEmpty() && slots.isEmpty(); var seeking by remember { mutableStateOf(false) }
                    fun hunt() { if (hints.size == 1) vm.seek(hints[0]) else seeking = true }
                    if (seeking) Menu("Procurar na sua lista", "O que você quer buscar?", { seeking = false }, hints.map { t -> "Procurar $t" to { vm.seek(t) } })
                    if (lost && hints.isNotEmpty()) Buttons(Modifier.padding(top = 8.dp).focusRestorer().focusGroup(), middle = true) { Btn("Procurar na minha lista", Icons.Rounded.Search, primary = state == "in", id = "procurar") { hunt() } }
                    slots.chunked(if (PHONE) 30 else 6).forEachIndexed { n, l -> Buttons(Modifier.padding(top = 8.dp).focusRestorer().focusGroup(), middle = true) {
                        l.forEachIndexed { i, c -> val on = vm.live.channel?.id == c.id; Btn(Agenda.slotName(c), if (on) Icons.Rounded.Check else Icons.Rounded.PlayArrow, primary = on, first = state == "in" && watch.isEmpty() && n == 0 && i == 0, id = "vaga${c.id}") { vm.watch(c) } } } }
                    if (PHONE) Row(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.Center) { vm.taste
                        if (!lost && hints.isNotEmpty()) Quick("Procurar", "Procurar outro canal", Icons.Rounded.Search) { hunt() }
                        if (g.pair) listOf(g.home, g.away).forEach { n -> val on = n in vm.tastes.teams; Quick(if (on) "Seguindo\n$n" else "Seguir\n$n", if (on) "Seguindo $n" else "Seguir $n", if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder, on) { vm.follow(n) } }
                        if (!vm.kids) Quick("Compartilhar", "Compartilhar", Icons.Rounded.Share) { vm.shareMatch(h) }
                    } else Buttons(Modifier.padding(top = 8.dp).focusRestorer().focusGroup(), middle = true) {
                        vm.taste; if (g.pair) listOf(g.home, g.away).forEach { n -> val on = n in vm.tastes.teams; Btn(if (on) "Seguindo $n" else "Seguir $n", if (on) Icons.Rounded.Star else Icons.Rounded.StarBorder, id = "seguir$n") { vm.follow(n) } }
                        if (!lost && hints.isNotEmpty()) Btn("Procurar canal", Icons.Rounded.Search, id = "procurar") { hunt() }
                    }
                }
            }
            item(key = "abas") {
                Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), Alignment.Center) { Row(Modifier.slide().clip(Pill).background(Color(0x990B0D12)).border(1.dp, Color(0x26FFFFFF), Pill).padding(4.dp).focusRestorer().focusGroup(), Arrangement.spacedBy(2.dp)) {
                    tabs.forEach { t -> Focusable("aba$t", { tab = t }, shape = Pill, first = t == Part.SUMMARY && (state == "post" || state == "in" && h.channel == null && h.maybe.isEmpty() && h.slots.isEmpty()), bg = if (t == tab) C.tile else Color.Transparent, onFocus = { tab = t }) { f -> T(t.label, 14.sp, if (f) C.ink else if (t == tab) C.text else C.dim, true, modifier = Modifier.padding(15.dp, 7.dp)) } }
                } }
            }
            val x = m
            if (x == null) item { Box(Modifier.fillMaxWidth().padding(top = 30.dp), Alignment.Center) { T(if (tried) "Não consegui buscar as informações deste jogo. Tento de novo daqui a pouco." else "Buscando as informações do jogo…", 15.sp, C.dim) } }
            else when (if (tab in tabs) tab else Part.SUMMARY) {
                Part.SUMMARY -> summary(g, x, state, hc, ac)
                Part.STATS -> itemsIndexed(x.stats) { i, s -> StatRow("s$i", s, hc, ac) }
                Part.TEAMS -> teams(x, hc, ac)
                Part.FEED -> itemsIndexed(x.feed) { i, p -> Line("f$i") { T(p.time, 14.sp, C.accent, true, modifier = Modifier.width(56.dp)); Mark(p.kind, g.path); T(p.text, 14.sp, lines = 3, bold = p.kind == Play.Kind.GOAL, modifier = Modifier.weight(1f)) } }
                Part.LAST -> item { Halves(20.dp) { half -> PastList(g.home, x.homeLast, "h", half, vm.clock); PastList(g.away, x.awayLast, "a", half, vm.clock) } }
                Part.TABLE -> stand?.let { table(it, setOf(g.home, g.away), false) }
            }
        }
    }
}

@Composable private fun Scoreboard(vm: AppVm, g: Game, m: Match?, state: String) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Chip(listOf(g.league, g.stage, m?.place?.ifEmpty { null } ?: g.place).filter { it.isNotEmpty() }.distinct().joinToString(" • "), g.badge)
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun side(name: String, logo: String?, last: List<Past>) = Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Pic(logo, Modifier.size(if (PHONE) 62.dp else 112.dp), ContentScale.Fit); T(name, if (PHONE) 14.sp else 19.sp, bold = true); if (last.isNotEmpty()) Form(last) }
        side(g.home, g.homeLogo, m?.homeLast.orEmpty())
        Column(Modifier.width(if (PHONE) 142.dp else 270.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
            if (state == "pre") {
                BasicText(hour(g.start), style = gold(if (PHONE) 34.sp else 52.sp)); BasicText(day(g.start, vm.clock), style = gold(16.sp)); val near = g.start - vm.clock
                Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp)) { Chip(if (near <= 0) "Começando" else if (near < 86_400_000L) "Faltam ${span(near)}" else "Faltam ${near / 86_400_000L} ${if (near / 86_400_000L == 1L) "dia" else "dias"}", bg = C.accent.copy(alpha = .32f)); if (!PHONE) Chip("Pré-jogo") }
            } else {
                T("${m?.homeScore?.ifEmpty { null } ?: g.homeScore.ifEmpty { "0" }}  x  ${m?.awayScore?.ifEmpty { null } ?: g.awayScore.ifEmpty { "0" }}", if (PHONE) 29.sp else 50.sp, bold = true)
                val clock = m?.clock ?: g.clock; Chip(clock.ifEmpty { if (state == "in") "Ao vivo" else "Encerrado" }, bg = if (state == "in") Red else Color(0xB30B0D12))
                m?.periods?.takeIf { it.size > 1 }?.let { p -> T(p.joinToString("   ") { "${it.first}-${it.second}" }, 12.sp, C.dim) }
            }
        }
        side(g.away, g.awayLogo, m?.awayLast.orEmpty())
    }
}

/** Quem lidera cada quesito: um cartão de cada lado, com foto e barra. */
@Composable private fun LeaderRow(id: String, l: Leader, hc: Color, ac: Color) = Focusable(id, {}, Modifier.fillMaxWidth().padding(vertical = 3.dp), shape = Soft, focusBg = C.tile) { Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val top = maxOf(l.home.value, l.away.value).takeIf { it > 0 } ?: 1f
    @Composable fun RowScope.side(s: LeadSide, c: Color, flip: Boolean) = Row(Modifier.weight(1f).height(62.dp).glass(tint = c).padding(8.dp, 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        @Composable fun face() = Box(Modifier.size(if (PHONE) 34.dp else 48.dp).clip(Pill).background(c.copy(alpha = .35f)), Alignment.Center) { PicOrName(s.photo, s.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), Modifier.fillMaxSize()) }
        if (!flip) face()
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), if (flip) Alignment.End else Alignment.Start) { T(s.text.ifEmpty { s.name.ifEmpty { "Sem dados" } }, 13.sp, bold = true); Box(Modifier.fillMaxWidth().height(4.dp).clip(Pill).background(Color(0x33FFFFFF)), if (flip) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.fillMaxHeight().fillMaxWidth((s.value / top).coerceIn(0f, 1f)).background(c)) } }
        if (flip) face()
    }
    side(l.home, hc, false); Box(Modifier.width(if (PHONE) 74.dp else 150.dp).height(44.dp).glass(), Alignment.Center) { T(l.label, 12.sp, bold = true, lines = 2) }; side(l.away, ac, true)
} }

@Composable private fun OutList(team: String, l: List<Out>, k: String, modifier: Modifier) = Column(modifier) { if (l.isNotEmpty()) { T(team, 13.sp, C.dim, true, modifier = Modifier.padding(12.dp, 4.dp)); l.take(8).chunked(4).forEachIndexed { i, some -> Focusable("$k$i", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Column(Modifier.padding(12.dp, 6.dp), Arrangement.spacedBy(5.dp)) { some.forEach { o -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { T(o.name, 13.sp, bold = true, modifier = Modifier.weight(1f)); T(o.status, 12.sp, C.accent) } } } } } } }

private fun LazyListScope.summary(g: Game, x: Match, state: String, hc: Color, ac: Color) {
    if (state != "pre" && x.events.isNotEmpty()) itemsIndexed(x.events) { i, p -> Line("e$i") {
        T(p.time, 14.sp, C.accent, true, modifier = Modifier.width(if (PHONE) 52.dp else 110.dp)); Mark(p.kind, g.path)
        p.home?.let { Pic(if (it) g.homeLogo else g.awayLogo, Modifier.size(22.dp), ContentScale.Fit) }
        T(p.text, 14.sp, bold = p.kind == Play.Kind.GOAL, lines = 2, modifier = Modifier.padding(start = 8.dp).weight(1f)); T(p.score, 14.sp, bold = true)
    } }
    else {
        x.chance?.let { c -> item { StatRow("chance", Stat("Chance de vencer", "${Math.round(c * 100)}%", "${100 - Math.round(c * 100)}%", c), hc, ac) } }
        itemsIndexed(x.leaders) { i, l -> LeaderRow("d$i", l, hc, ac) }
        if (x.meetings.isNotEmpty()) { item { T("Confrontos diretos" + if (x.balance.isEmpty()) "" else " · ${x.balance}", 15.sp, C.accent, true, modifier = Modifier.padding(12.dp, 10.dp, 12.dp, 4.dp)) }
            itemsIndexed(x.meetings.take(6)) { i, p -> Line("m$i") { T(java.text.SimpleDateFormat(if (PHONE) "dd/MM/yy" else "dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(p.start)), 12.sp, C.dim, modifier = Modifier.width(if (PHONE) 54.dp else 90.dp)); Pic(p.homeLogo, Modifier.size(22.dp), ContentScale.Fit); T(p.home, 13.sp, bold = true, modifier = Modifier.weight(1f)); T(p.score, 15.sp, bold = true); Box(Modifier.weight(1f), Alignment.CenterEnd) { T(p.away, 13.sp, bold = true) }; Pic(p.awayLogo, Modifier.size(22.dp), ContentScale.Fit) } } }
        if (x.homeOut.isNotEmpty() || x.awayOut.isNotEmpty()) { item { T("Desfalques e dúvidas", 15.sp, C.accent, true, modifier = Modifier.padding(12.dp, 10.dp, 12.dp, 4.dp)) }; item { Halves(20.dp) { half -> OutList(g.home, x.homeOut, "oh", half); OutList(g.away, x.awayOut, "oa", half) } } }
        itemsIndexed(x.stats.take(6)) { i, s -> StatRow("r$i", s, hc, ac) }
        if (x.homeLast.isEmpty() && x.awayLast.isEmpty() && x.leaders.isEmpty() && x.stats.isEmpty() && x.meetings.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(top = 24.dp), Alignment.Center) { T(if (state == "pre") "Os detalhes aparecem aqui perto da hora do jogo." else "Ainda não há lances para mostrar.", 15.sp, C.dim) } }
    }
}

private fun LazyListScope.teams(x: Match, hc: Color, ac: Color) {
    if (x.probable) item { Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), Alignment.Center) { T("Escalação provável, com base no último jogo de cada time. A oficial sai cerca de uma hora antes.", 13.sp, C.dim) } }
    val drawn = listOfNotNull(x.home, x.away).all { l -> l.players.any { it.line >= 0 } && l.formation.isNotEmpty() }
    if (drawn) item { Focusable("campo", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Field(x.home, x.away, hc, ac) } }
    item { Halves(20.dp, Modifier.padding(top = 8.dp)) { half -> listOf(x.home to "h", x.away to "a").forEach { (l, k) -> Column(half) { if (l != null) {
        T(l.team, 15.sp, C.accent, true, modifier = Modifier.padding(12.dp, 6.dp))
        (if (drawn) l.players.filter { !it.starter } else l.players).chunked(if (drawn) 4 else 1).forEachIndexed { i, ps -> Focusable("$k$i", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Column(Modifier.padding(12.dp, 5.dp), Arrangement.spacedBy(5.dp)) { ps.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) {
            T(p.number, 13.sp, C.dim, true, modifier = Modifier.width(30.dp)); if (p.photo != null) Box(Modifier.padding(end = 8.dp).size(30.dp).clip(Pill).background(C.tile)) { Pic(p.photo, Modifier.fillMaxSize()) }
            T(p.name, 14.sp, bold = p.starter, modifier = Modifier.weight(1f)); T(p.note.ifEmpty { if (drawn) "reserva" else p.role }, 12.sp, if (p.note == "entrou") green else C.dim)
        } } } } }
    } } } } }
}

/** Os dois times no campo, o mandante atacando para a direita. */
@Composable private fun Field(home: Lineup?, away: Lineup?, hc: Color, ac: Color) = Box(Modifier.fillMaxWidth().height(300.dp).padding(6.dp).clip(Round).background(Color(0xFF17452F)).border(1.dp, Color(0x55FFFFFF), Round)) {
    Box(Modifier.align(Alignment.Center).width(1.dp).fillMaxHeight().background(Color(0x55FFFFFF))); Box(Modifier.align(Alignment.Center).size(86.dp).border(1.dp, Color(0x55FFFFFF), Pill))
    listOf(Alignment.CenterStart, Alignment.CenterEnd).forEach { Box(Modifier.align(it).size(62.dp, 150.dp).border(1.dp, Color(0x55FFFFFF))) }
    Row(Modifier.fillMaxSize().padding(vertical = 18.dp)) {
        @Composable fun half(l: Lineup?, color: Color, flip: Boolean) = Row(Modifier.weight(1f).fillMaxHeight()) {
            val lines = l?.players.orEmpty().filter { it.starter }.groupBy { it.line }.toSortedMap().values.toList()
            (if (flip) lines.reversed() else lines).forEach { ps -> Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.SpaceAround, Alignment.CenterHorizontally) { (if (flip) ps.reversed() else ps).forEach { p -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(24.dp).clip(Pill).background(color), Alignment.Center) { T(p.number, 11.sp, if (color.luminance() > .45f) C.ink else Color.White, true) }; T(p.name, if (PHONE) 8.sp else 10.sp, Color.White)
            } } } }
        }
        half(home, hc, false); half(away, ac, true)
    }
    T(home?.formation.orEmpty(), 11.sp, Color(0xCCFFFFFF), true, modifier = Modifier.align(Alignment.TopStart).padding(8.dp, 4.dp)); T(away?.formation.orEmpty(), 11.sp, Color(0xCCFFFFFF), true, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp, 4.dp))
}

@Composable private fun Line(id: String, content: @Composable RowScope.() -> Unit) = Focusable(id, {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Row(Modifier.fillMaxWidth().padding(14.dp, 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content) }

@Composable internal fun Mark(k: Play.Kind, path: String) = Box(Modifier.size(22.dp), Alignment.Center) { when (k) {
    Play.Kind.GOAL -> Ico(if (path.startsWith("basketball")) Icons.Rounded.SportsBasketball else if (path.startsWith("football")) Icons.Rounded.SportsFootball else Icons.Rounded.SportsSoccer, 20.dp); Play.Kind.SWAP -> Ico(Icons.Rounded.SwapVert, 20.dp, green)
    Play.Kind.YELLOW, Play.Kind.RED -> Box(Modifier.size(11.dp, 15.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(if (k == Play.Kind.RED) red else yellow)); Play.Kind.OTHER -> Box(Modifier.size(5.dp).clip(Pill).background(C.dim))
} }

@Composable internal fun StatRow(id: String, s: Stat, hc: Color, ac: Color, /** largura de cada número */ edge: Dp = 90.dp) = Focusable(id, {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Column(Modifier.fillMaxWidth().padding(if (edge < 90.dp) 10.dp else 14.dp, 6.dp), Arrangement.spacedBy(5.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) { T(s.home, 15.sp, bold = true, modifier = Modifier.width(edge)); T(s.label, if (edge < 90.dp) 12.sp else 13.sp, C.dim, modifier = Modifier.weight(1f).wrapContentWidth()); Box(Modifier.width(edge), Alignment.CenterEnd) { T(s.away, 15.sp, bold = true) } }
    Row(Modifier.fillMaxWidth().height(5.dp), Arrangement.spacedBy(3.dp)) { val a = s.share.coerceIn(.02f, .98f); Box(Modifier.weight(a).fillMaxHeight().clip(Pill).background(hc)); Box(Modifier.weight(1f - a).fillMaxHeight().clip(Pill).background(ac)) }
} }

@Composable private fun Form(l: List<Past>) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { l.take(5).reversed().forEach { Badge(it.result) } }
@Composable private fun Badge(r: Char) = Box(Modifier.size(if (PHONE) 16.dp else 22.dp).clip(RoundedCornerShape(5.dp)).background(when (r) { 'V' -> green; 'D' -> red; else -> Color(0xFF7B8394) }), Alignment.Center) { T("$r", if (PHONE) 9.sp else 11.sp, Color.White, true) }

@Composable private fun PastList(team: String, l: List<Past>, k: String, modifier: Modifier, now: Long) = Column(modifier) {
    T(team, 15.sp, C.accent, true, modifier = Modifier.padding(12.dp, 6.dp))
    l.forEachIndexed { i, p -> Focusable("$k$i", {}, Modifier.fillMaxWidth(), focusBg = C.tile) { Row(Modifier.fillMaxWidth().padding(12.dp, 7.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Badge(p.result); Pic(p.logo, Modifier.size(22.dp), ContentScale.Fit)
        Column(Modifier.weight(1f)) { T(p.rival, 14.sp, bold = true); T("${day(p.start, now)} · ${if (p.atHome) "em casa" else "fora"} · ${p.league}", 11.sp, C.dim) }; T(p.score, 15.sp, bold = true)
    } } }
}
