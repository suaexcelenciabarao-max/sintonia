package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.data.*

/** uma corrida do calendário */
data class RaceCard(val r: Race, val h: Highlight) : Card { override val id get() = "corrida${r.id}" }
/** o pódio de uma corrida que já aconteceu */
data class PodiumCard(val r: Race) : Card { override val id get() = "podio${r.id}" }

/** A cor de cada categoria, para reconhecer de longe. */
fun motorColor(s: String) = when (s) { Motorsport.FORMULA -> Color(0xFFE8322B); Motorsport.MOTOGP -> Color(0xFFF0662B); Motorsport.INDY -> Color(0xFF3E8BFF); Motorsport.NASCAR -> Color(0xFFF2C230); "Stock Car" -> Color(0xFF35C27A); "Endurance" -> Color(0xFF5AA0E8); "Rali" -> Color(0xFFB98A5A); "Fórmula E" -> Color(0xFF38C6E8); else -> Color(0xFFB08CFF) }

private fun dayOnly(t: Long) = java.text.SimpleDateFormat("d 'de' MMMM", java.util.Locale("pt", "BR")).format(java.util.Date(t))
private fun short(t: Long) = java.text.SimpleDateFormat("dd/MM", java.util.Locale("pt", "BR")).format(java.util.Date(t))
private fun week(t: Long) = java.text.SimpleDateFormat("EEE dd/MM", java.util.Locale("pt", "BR")).format(java.util.Date(t)).replace(".", "").replaceFirstChar { it.uppercase() }
private fun Race.on(now: Long) = live || !over && timed && now in start until start + 2 * 3_600_000L
/** "Faltam 79 dias" */
fun until(start: Long, now: Long): String { val d = daysTo(start, now); return if (start <= now) "Agora" else if (d == 0) "Faltam ${span(start - now)}" else if (d == 1) "É amanhã" else "Faltam $d dias" }
private fun daysTo(a: Long, now: Long): Int { fun day(t: Long) = java.util.Calendar.getInstance().run { timeInMillis = t; (timeInMillis + get(java.util.Calendar.ZONE_OFFSET) + get(java.util.Calendar.DST_OFFSET)) / 86_400_000L }
    return (day(a) - day(now)).toInt() }

/** A aba de automobilismo: a próxima largada, o que passa na TV, o calendário, os pódios e os campeonatos. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun LazyListScope.motorTab(vm: AppVm, pick: String, choose: (String) -> Unit, open: (Highlight) -> Unit) {
    val m = vm.motor
    if (m == null) { item(key = "\u0000motorespera") { T("Buscando as corridas…", 15.sp, C.dim, modifier = Modifier.padding(start = side(92.dp), top = 14.dp)) }; return }
    val kinds = (m.seasons.map { it.series } + m.shows.map { it.label }).distinct().sortedBy { Motorsport.ORDER.indexOf(it).let { n -> if (n < 0) 99 else n } }
    val on = if (pick in kinds) pick else ""
    fun mine(s: String) = on.isEmpty() || s == on
    val events = vm.races.associateBy { it.key }
    val races = m.seasons.filter { mine(it.series) }.flatMap { it.races }.sortedBy { it.start }
    val next = races.filter { !it.over && (it.start > vm.clock || it.on(vm.clock)) }
    val shows = m.shows.filter { mine(it.label) && it.stop > vm.clock }
    if (kinds.isEmpty() && m.loading) { item(key = "\u0000motorespera") { T("Buscando as corridas…", 15.sp, C.dim, modifier = Modifier.padding(start = side(92.dp), top = 14.dp)) }; return }
    if (kinds.isEmpty()) { item(key = "\u0000motorvazio") { T("Não consegui buscar as corridas agora. Confira a internet e volte daqui a pouco.", 15.sp, C.dim, lines = 2, modifier = Modifier.padding(start = side(92.dp), top = 14.dp)) }; return }
    item(key = "\u0000categorias") { val now = remember { FocusRequester() }; CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pivot(92.dp)) { LazyRow(Modifier.padding(bottom = 12.dp).focusProperties { onEnter = { runCatching { now.requestFocus() } } }.focusGroup(), contentPadding = PaddingValues(start = side(92.dp), end = side(40.dp)), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        items(listOf("") + kinds, key = { "cat$it" }) { k -> val sel = k == on; Focusable("motor$k", { choose(k) }, if (sel) Modifier.focusRequester(now) else Modifier, shape = Pill, bg = if (sel) motorColor(k).copy(alpha = if (k.isEmpty()) .5f else .75f) else C.tileSoft) { f ->
            Row(Modifier.padding(12.dp, 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (k.isNotEmpty()) Box(Modifier.size(7.dp).clip(Pill).background(if (sel && !f) C.text else motorColor(k))); T(k.ifEmpty { "Todas as categorias" }, 12.sp, if (f) C.ink else C.text, true) } } }
    } } }
    next.firstOrNull()?.let { r -> item(key = "\u0000largada") { StartGrid(vm, r, events["mr${r.id}"], open) } }
    val past = races.filter { it.over && it.podium.isNotEmpty() }.sortedByDescending { it.start }.let { l -> if (on.isEmpty()) l.distinctBy { it.series } + l.groupBy { it.series }.values.flatMap { it.drop(1).take(1) }.sortedByDescending { it.start } else l.take(8) }
    val rows = listOf(
        RowSpec("Na TV: corridas e programas", shows.map { EventCard(it) }),
        RowSpec("Calendário", next.drop(1).let { l -> if (on.isNotEmpty()) l else l.groupBy { it.series }.values.flatMap { it.take(5) }.sortedBy { it.start } }.take(24).mapNotNull { r -> events["mr${r.id}"]?.let { RaceCard(r, it) } }),
        RowSpec("Últimos pódios", past.map { PodiumCard(it) }),
        RowSpec("Campeonatos", m.seasons.filter { mine(it.series) }.mapNotNull { s -> s.table?.let { StandCard(it) } })).filter { !it.cards.isNullOrEmpty() }
    // O nome da categoria entra na chave: ao trocar, a fileira recomeça do início.
    items(rows, key = { "$on/${it.title}" }) { r -> Shelf(vm, r, false, open) { _, _, _ -> } }
    if (shows.isEmpty()) item(key = "\u0000semtv") { T(if (on.isEmpty()) "Nenhuma corrida na programação dos seus canais nos próximos dias." else "Nada de $on na programação dos seus canais nos próximos dias.", 13.sp, C.dim, modifier = Modifier.padding(start = side(92.dp), top = 8.dp)) }
}

/** A próxima corrida: semáforo de largada, contagem e os horários do fim de semana. */
@Composable private fun StartGrid(vm: AppVm, r: Race, h: Highlight?, open: (Highlight) -> Unit) {
    val hue = motorColor(r.series); val run = remember(r.id) { Animatable(0f) }; var turn by remember { mutableIntStateOf(0) }
    // Acende as cinco luzes, apaga e o carro larga. Uma vez ao abrir e a cada vez que o foco chega: nada fica rodando à toa.
    LaunchedEffect(r.id, turn) { run.snapTo(0f); run.animateTo(1f, tween(3_400, easing = LinearEasing)) }
    val set by vm.reminders.collectAsState(); val now = r.on(vm.clock)
    Focusable("largada${r.id}", { if (!r.timed) vm.message = "O horário desta corrida ainda não foi divulgado." else h?.let(open) }, Modifier.padding(start = side(92.dp), end = side(40.dp), bottom = 16.dp).fillMaxWidth().height(if (PHONE) 256.dp else 206.dp), shape = Soft, first = true, ring = true, zoom = 1.01f, onFocus = { turn++ }) {
        Canvas(Modifier.fillMaxSize()) { track(hue, run.value, r.series) }
        Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft))
        Column(Modifier.align(Alignment.TopStart).padding(20.dp, 16.dp).width(430.dp), Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Tag(r.series, hue, if (hue.luminance() > .4f) C.ink else Color.White); if (now) LiveBadge() else T("Próxima corrida", 12.sp, C.dim, true); if (h != null && set.any { it.key == h.key }) Ico(Icons.Rounded.Notifications, 14.dp) }
            Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Pic(r.flag, Modifier.size(38.dp, 26.dp).clip(Round)); T(r.name, if (PHONE) 21.sp else 26.sp, bold = true) }
            if (r.place.isNotEmpty()) T(r.place, 13.sp, C.dim)
            BasicText(if (now) "Corrida em andamento" else until(r.start, vm.clock), Modifier.padding(top = 4.dp), style = gold(25.sp))
            T(if (r.timed) "${week(r.start)}, largada às ${hour(r.start)}" else "${dayOnly(r.start)}, horário a confirmar", 13.sp, bold = true)
        }
        if (r.laps.isNotEmpty()) Column((if (PHONE) Modifier.align(Alignment.BottomStart).padding(20.dp, 14.dp).fillMaxWidth() else Modifier.align(Alignment.TopEnd).padding(top = 48.dp, end = 20.dp).width(238.dp)), Arrangement.spacedBy(3.dp)) {
            r.laps.distinctBy { it.name }.takeLast(5).forEach { l -> val done = l.start + 3_600_000L < vm.clock; Row { T(l.name, 11.sp, if (done) C.dim else C.text, l.name == "Corrida", modifier = Modifier.weight(1f)); T("${week(l.start)}, ${hour(l.start)}", 11.sp, if (done) C.dim else if (l.name == "Corrida") hue.light() else C.text, true) } }
        }
    }
}
private fun Color.light() = lerp(this, Color.White, .35f)
private fun span01(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

/** Asfalto, zebra, luzes e o carro (ou a moto) passando. Tudo desenhado: não depende de foto. */
private fun DrawScope.track(hue: Color, t: Float, series: String) {
    drawRect(Brush.linearGradient(listOf(Color(0xFF1A1E27), Color(0xFF0D1017)), Offset.Zero, Offset(size.width, size.height)))
    drawRect(Brush.radialGradient(listOf(hue.copy(alpha = .42f), Color.Transparent), Offset(size.width * .92f, size.height * .1f), size.width * .55f))
    // quadriculado sumindo para a direita
    val q = size.height / 13; for (x in 0 until 14) for (y in 0 until 13) if ((x + y) % 2 == 0) drawRect(Color.White.copy(alpha = .05f * (x / 14f)), Offset(size.width - (14 - x) * q, y * q), Size(q, q))
    val road = size.height * .80f; drawRect(Color(0xFF07090D), Offset(0f, road), Size(size.width, size.height - road))
    val k = size.width / 46; val kerb = size.height * .028f; for (n in 0..46) drawRect(if (n % 2 == 0) hue else Color(0xFFE9ECF2), Offset(n * k, road - kerb), Size(k, kerb), alpha = .85f)
    for (n in 0..11) drawRect(Color.White.copy(alpha = .16f), Offset(n * size.width / 11f, size.height * .905f), Size(size.width / 26f, size.height * .012f))
    // semáforo
    val lit = (t / .5f * 5).toInt().coerceAtMost(5); val out = t > .56f; val r = 5.5.dp.toPx(); val gap = 18.dp.toPx(); val x0 = size.width - 20.dp.toPx() - gap * 5; val y0 = 16.dp.toPx()
    drawRoundRect(Color(0xE6000000), Offset(x0, y0), Size(gap * 5, gap * 1.15f), CornerRadius(gap * .4f))
    for (n in 0 until 5) { val c = Offset(x0 + gap * (n + .5f), y0 + gap * .575f); val on = n < lit && !out
        if (on) drawCircle(Brush.radialGradient(listOf(Color(0x99FF2A1F), Color.Transparent), c, r * 2.4f), r * 2.4f, c); drawCircle(if (on) Color(0xFFFF3B2E) else if (out) Color(0xFF1F6B3E) else Color(0xFF33171A), r, c) }
    // parado no grid até as luzes apagarem; depois atravessa a pista e, na volta, para no grid outra vez
    val go = span01(t, .56f, .78f); val back = span01(t, .82f, 1f); val home = size.width * .05f
    val x = if (t < .56f) home else if (t < .8f) home + go * go * size.width * 1.1f else -size.width * .16f + (home + size.width * .16f) * (1 - (1 - back) * (1 - back)); val fast = if (t < .56f || t >= .8f) (1 - back) * (if (t >= .8f) 1f else 0f) else go
    if (fast > .02f) for (n in 0..5) { val y = road + size.height * (.02f + n * .016f); val len = size.width * (.12f + .05f * (n % 3)) * fast; drawLine(Brush.horizontalGradient(listOf(Color.Transparent, hue.copy(alpha = .75f)), x - len, x), Offset(x - len, y), Offset(x, y), 1.6.dp.toPx(), StrokeCap.Round) }
    val s = size.height * .15f / 24f; translate(x, road + size.height * .135f - 24f * s) { scale(s, s, Offset.Zero) { when (series) { Motorsport.MOTOGP -> bike(hue); Motorsport.NASCAR -> stock(hue); else -> car(hue) } } }
}
/** Carro de fórmula visto de lado, num quadro de 100 x 24. */
private fun DrawScope.car(hue: Color) {
    val body = Path().apply { moveTo(4f, 15f); lineTo(6f, 9f); lineTo(30f, 5.5f); lineTo(38f, 3f); lineTo(45f, 4f); lineTo(47f, 9f); lineTo(58f, 9.5f); lineTo(70f, 12f); lineTo(96f, 17f); lineTo(96f, 19f); lineTo(4f, 19.5f); close() }
    drawPath(body, hue); drawPath(Path().apply { moveTo(20f, 14f); lineTo(60f, 13f); lineTo(72f, 16.5f); lineTo(20f, 18f); close() }, Color(0x55000000))
    drawRect(hue, Offset(0f, 2f), Size(9f, 2.4f)); drawRect(Color(0xFFE9ECF2), Offset(0f, 4.4f), Size(9f, 1.6f)); drawRect(Color(0xFF20242D), Offset(5f, 5f), Size(2f, 8f)); drawRect(Color(0xFFE9ECF2), Offset(89f, 19.4f), Size(11f, 1.6f))
    drawCircle(Color(0xFFF7F8FA), 3f, Offset(50f, 7f)); drawRect(Color(0xFF14171E), Offset(50f, 6f), Size(3.4f, 1.8f))
    for (w in listOf(16f, 80f)) { drawCircle(Color(0xFF0A0C10), 6.2f, Offset(w, 17.6f)); drawCircle(Color(0xFFF2C230), 4.4f, Offset(w, 17.6f), style = androidx.compose.ui.graphics.drawscope.Stroke(.8f)); drawCircle(Color(0xFF4A515E), 2.2f, Offset(w, 17.6f)) }
}
/** Carro de turismo, fechado, com número na porta. */
private fun DrawScope.stock(hue: Color) {
    drawPath(Path().apply { moveTo(1f, 9f); lineTo(24f, 7.5f); lineTo(35f, .5f); lineTo(58f, 0f); lineTo(71f, 7.5f); lineTo(94f, 10f); lineTo(97f, 14f); lineTo(97f, 20f); lineTo(1f, 20f); close() }, hue)
    drawPath(Path().apply { moveTo(29f, 7.5f); lineTo(37f, 2f); lineTo(47f, 1.8f); lineTo(47f, 7.5f); close(); moveTo(49.5f, 1.8f); lineTo(57f, 1.8f); lineTo(66f, 7.5f); lineTo(49.5f, 7.5f); close() }, Color(0xFF14171E))
    drawRect(Color(0xFFE9ECF2), Offset(0f, 5f), Size(9f, 1.8f)); drawRect(Color(0xFF20242D), Offset(6f, 6.5f), Size(1.6f, 3f)); drawRect(Color(0x40000000), Offset(1f, 16.5f), Size(96f, 3.5f)); drawCircle(Color(0xFFF7F8FA), 4.2f, Offset(47f, 12.5f)); drawRect(Color(0xFF14171E), Offset(46.2f, 9.8f), Size(1.8f, 5.4f)); drawRect(Color(0xFFFFF3C4), Offset(92f, 11.5f), Size(4f, 2f))
    for (w in listOf(18f, 78f)) { drawCircle(Color(0xFF0A0C10), 6.2f, Offset(w, 18f)); drawCircle(Color(0xFF8A93A3), 3.4f, Offset(w, 18f)); drawCircle(Color(0xFF30353F), 1.4f, Offset(w, 18f)) }
}
private fun DrawScope.bike(hue: Color) {
    for (w in listOf(14f, 50f)) { drawCircle(Color(0xFF0A0C10), 7f, Offset(w, 17f)); drawCircle(Color(0xFF8A93A3), 4.6f, Offset(w, 17f), style = androidx.compose.ui.graphics.drawscope.Stroke(1f)) }
    drawPath(Path().apply { moveTo(6f, 5f); lineTo(20f, 8f); lineTo(36f, 5f); lineTo(48f, 8f); lineTo(52f, 13f); lineTo(38f, 19f); lineTo(22f, 18f); lineTo(16f, 11f); close() }, hue)
    drawPath(Path().apply { moveTo(17f, 7f); lineTo(22f, 0f); lineTo(34f, -2f); lineTo(41f, 5f); lineTo(34f, 6f); lineTo(27f, 10f); close() }, Color(0xFF2A303C)); drawCircle(Color(0xFFF7F8FA), 3.6f, Offset(40f, 0f)); drawRect(Color(0xFF14171E), Offset(41f, -1f), Size(2.8f, 2f))
}

@Composable fun RaceTile(vm: AppVm, card: RaceCard, id: String, first: Boolean, open: (Highlight) -> Unit, onFocus: (Hero) -> Unit) {
    val r = card.r; val hue = motorColor(r.series); val set by vm.reminders.collectAsState()
    Focusable(id, { if (r.timed) open(card.h) else vm.message = "O horário desta corrida ainda não foi divulgado." }, Modifier.size(196.dp, 118.dp), shape = Soft, first = first, ring = true, zoom = 1.04f, onFocus = { onFocus(heroOf(card.h, vm.clock)) }) {
        Box(Modifier.fillMaxSize().background(Color(0xE610141D)).fade(0f to hue.copy(alpha = .30f), .6f to Color.Transparent)); Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft)); Box(Modifier.align(Alignment.CenterStart).size(4.dp, 118.dp).background(hue))
        Column(Modifier.fillMaxSize().padding(start = 15.dp, top = 9.dp, end = 11.dp, bottom = 9.dp), Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { T(r.series, 10.sp, hue.light(), true, modifier = Modifier.weight(1f)); if (set.any { it.key == card.h.key }) Ico(Icons.Rounded.Notifications, 12.dp); Pic(r.flag, Modifier.size(24.dp, 16.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))) }
            Column { T(r.name, 15.sp, bold = true); T(r.place, 10.sp, C.dim) }
            Row { T(if (r.timed) "${week(r.start)}, ${hour(r.start)}" else week(r.start), 11.sp, bold = true, modifier = Modifier.weight(1f)); T("${daysTo(r.start, vm.clock)} dias", 11.sp, C.dim, true) }
        }
    }
}

@Composable fun PodiumTile(vm: AppVm, card: PodiumCard, id: String, first: Boolean, onFocus: (Hero) -> Unit) {
    val r = card.r; val hue = motorColor(r.series); val up = remember(r.id) { Animatable(.35f) }; var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(turn) { if (turn > 0) up.snapTo(.35f); up.animateTo(1f, spring(.62f, 260f)) }
    Focusable(id, { vm.message = "${r.series}, ${r.name}: " + r.podium.withIndex().joinToString(", ") { "${it.index + 1}º ${it.value.name}" } + "." }, Modifier.size(292.dp, 162.dp), shape = Soft, first = first, ring = true, zoom = 1.03f, onFocus = { turn++; onFocus(Hero(id, r.name, listOf(r.series, dayOnly(r.start)))) }) {
        Box(Modifier.fillMaxSize().background(Color(0xE610141D)).fade(0f to hue.copy(alpha = .28f), 1f to Color.Transparent)); Box(Modifier.fillMaxSize().border(1.dp, Color(0x24FFFFFF), Soft))
        Row(Modifier.padding(13.dp, 9.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { T(r.series, 10.sp, hue.light(), true); T(r.name, 12.sp, bold = true, modifier = Modifier.weight(1f)); T(short(r.start), 10.sp, C.dim, true) }
        Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 11.dp), Arrangement.spacedBy(5.dp), Alignment.Bottom) {
            for ((n, tall, tone) in listOf(Triple(1, 40, Color(0xFFC3CAD6)), Triple(0, 56, Color(0xFFF2C230)), Triple(2, 28, Color(0xFFCB8A52)))) { val d = r.podium.getOrNull(n)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (d != null) { Pic(d.flag, Modifier.size(22.dp, 15.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))); BasicText(d.name.substringAfter(' '), Modifier.padding(top = 3.dp, bottom = 4.dp), androidx.compose.ui.text.TextStyle(C.text, 11.sp, androidx.compose.ui.text.font.FontWeight.SemiBold, fontFamily = Outfit, textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        // Só desenha: a altura do degrau cresce sem remontar o cartão.
                        Box(Modifier.fillMaxWidth().height(tall.dp).graphicsLayer { scaleY = up.value; transformOrigin = TransformOrigin(.5f, 1f) }.clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(Brush.verticalGradient(listOf(tone, tone.copy(alpha = .35f)))), Alignment.TopCenter) { T("${n + 1}", 17.sp, C.ink, true, modifier = Modifier.padding(top = 3.dp)) } } } }
        }
    }
}
