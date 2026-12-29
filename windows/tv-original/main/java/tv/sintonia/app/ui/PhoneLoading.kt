package tv.sintonia.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.Downloads
import tv.sintonia.app.Recorder
import tv.sintonia.app.Saved

/** O desenho do download, vivo: a seta cai e o anel se enche enquanto baixa; na fila o anel gira; pronto, o certo salta. */
@Composable internal fun SavedMark(s: Saved?, size: Dp, idle: Color = C.text) {
    if (s?.pending == true) { Falling(s, size); return }
    var was by remember { mutableIntStateOf(s?.state ?: -1) }; val pop = remember { Animatable(1f) }
    LaunchedEffect(s?.state) { val now = s?.state ?: -1; if (now == Saved.DONE && was != now) { pop.snapTo(.2f); pop.animateTo(1f, spring(.42f, 320f)) }; was = now }
    Box(Modifier.size(size).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) { Ico(savedIcon(s), size, if (s == null) idle else C.accent) }
}
@Composable private fun Falling(s: Saved, size: Dp) { val on = s.state == Saved.ON; val sure = on && s.total > 0; val run = rememberInfiniteTransition(label = "baixar")
    val fall = run.animateFloat(0f, 1f, infiniteRepeatable(tween(1_050, easing = LinearEasing)), label = "seta"); val turn = run.animateFloat(0f, 360f, infiniteRepeatable(tween(if (on) 1_100 else 2_400, easing = LinearEasing)), label = "volta")
    val part = animateFloatAsState(if (sure) s.part.coerceAtLeast(.03f) else .22f, tween(900, easing = LinearEasing), label = "anel")
    Canvas(Modifier.size(size)) { val w = this.size.minDimension; val line = w * .095f; val r = w / 2 - line / 2 - w * .02f; val mid = center; val ring = Stroke(line, cap = StrokeCap.Round)
        drawCircle(C.accent.copy(alpha = .26f), r, mid, style = Stroke(line)); rotate(if (sure) 0f else turn.value, mid) { drawArc(C.accent, -90f, 360f * part.value, false, Offset(mid.x - r, mid.y - r), Size(r * 2, r * 2), style = ring) }
        // A seta entra por cima, passa pelo meio devagar e some embaixo.
        val t = if (on) fall.value else .5f; val far = w * .26f; val x = (t - .5f) * 2; val y = mid.y + far * x * x * x; val a = if (on) (1 - x * x * x * x).coerceIn(0f, 1f) else .55f + .45f * kotlin.math.abs(kotlin.math.cos(Math.toRadians(turn.value.toDouble()))).toFloat(); val l = w * .17f; val head = w * .12f; val p = Stroke(w * .085f, cap = StrokeCap.Round, join = StrokeJoin.Round); val ink = C.text.copy(alpha = a)
        drawPath(Path().apply { moveTo(mid.x, y - l); lineTo(mid.x, y + l); moveTo(mid.x - head, y + l - head); lineTo(mid.x, y + l); lineTo(mid.x + head, y + l - head) }, ink, style = p) } }

/** A barra que anda sem saltos, com um brilho passando. Sem o tamanho do arquivo, um pedaço vai e vem. */
@Composable internal fun FlowBar(s: Saved, modifier: Modifier = Modifier) { val on = s.state == Saved.ON; val part = animateFloatAsState(s.part, tween(900, easing = LinearEasing), label = "barra")
    val gleam = if (on || s.state == Saved.WAIT) rememberInfiniteTransition(label = "brilho").animateFloat(0f, 1f, infiniteRepeatable(tween(1_500, easing = LinearEasing)), label = "brilho") else null
    Canvas(modifier.height(5.dp).clip(Pill)) { val r = CornerRadius(size.height / 2); drawRoundRect(C.accent.copy(alpha = .24f), cornerRadius = r); val g = gleam?.value ?: 0f
        if (on && s.total <= 0) { val w = size.width * .34f; drawRoundRect(C.accent, Offset(-w + (size.width + w) * g, 0f), Size(w, size.height), r); return@Canvas }
        val w = size.width * part.value; if (w > 0) drawRoundRect(C.accent, size = Size(maxOf(w, size.height), size.height), cornerRadius = r)
        if (on && w > 0) { val b = 70.dp.toPx(); val x = -b + (w + b) * g; clipRect(0f, 0f, w, size.height) { drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .75f), Color.Transparent), x, x + b), Offset(x, 0f), Size(b, size.height)) } } } }

/** "3,1 MB/s, faltam 7 min"; vazio enquanto não dá para saber. */
internal fun pace(s: Saved, speed: Long): String { if (s.state != Saved.ON || speed < 20_000) return ""; val per = if (speed >= 1_000_000) "%.1f MB/s".format(java.util.Locale("pt", "BR"), speed / 1e6) else "${speed / 1000} KB/s"; if (s.total <= 0) return per
    val left = (s.total - s.bytes) / speed; return "$per, " + if (left < 60) "falta menos de 1 min" else if (left < 3600) (left / 60).let { if (it == 1L) "falta 1 min" else "faltam $it min" } else "faltam ${left / 3600}h ${left % 3600 / 60}min" }

/** Na ficha, enquanto o título baixa: quanto já veio, a que velocidade e quanto falta. */
@Composable internal fun SavedStrip(s: Saved, open: () -> Unit) = Focusable("andamento", open, Modifier.fillMaxWidth(), bg = C.tileSoft) { Column(Modifier.fillMaxWidth().padding(14.dp, 11.dp), Arrangement.spacedBy(7.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { T((if (s.code.isEmpty()) "" else "${s.code}  ") + if (s.state == Saved.ON) (if (s.bytes == 0L) "Começando a baixar" else "Baixando") else s.note.ifEmpty { "Na fila para baixar" }, 13.sp, bold = true, modifier = Modifier.weight(1f)); if (s.state == Saved.ON && s.total > 0) T("${(s.part * 100).toInt()}%", 13.sp, C.accent, true) }
    FlowBar(s, Modifier.fillMaxWidth()); val more = listOf(if (s.total > 0) "${Recorder.size(s.bytes)} de ${Recorder.size(s.total)}" else "", pace(s, Downloads.speed)).filter { it.isNotEmpty() }.joinToString("  ·  "); if (more.isNotEmpty()) T(more, 12.sp, C.dim) } }
