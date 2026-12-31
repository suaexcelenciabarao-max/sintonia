@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.janela

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import java.awt.Cursor
import java.awt.MouseInfo
import java.awt.Point
import java.awt.Rectangle
import java.awt.Window
import java.awt.event.MouseEvent

private const val LEFT = 1; private const val RIGHT = 2; private const val TOP = 4; private const val BOTTOM = 8
const val LITTLE = 320
/** A maior largura que a janelinha pode ter sem sair do monitor [r]. */
fun widest(r: Rectangle) = minOf(r.width, r.height * 16 / 9).coerceAtLeast(LITTLE)

/** Quem segura o mouse: o volume, por exemplo, arrasta a barra dele e não a janela. */
class Hold { var on = false }
fun Modifier.holds(h: Hold) = pointerInput(h) { awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) h.on = true } }

/** A janela [w] anda puxada por qualquer ponto e muda de tamanho pelas bordas e pelos cantos, sempre em 16:9.
 *  Olha o mouse antes do vídeo e dos botões: sem isso eles ficavam com o clique e a janela não saía do lugar. O clique simples continua deles. */
@Composable fun Modifier.loose(w: Window, h: Hold): Modifier { var side by remember { mutableIntStateOf(0) }
    val shape = when (side) { LEFT, RIGHT -> Cursor.E_RESIZE_CURSOR; TOP, BOTTOM -> Cursor.N_RESIZE_CURSOR; LEFT or TOP, RIGHT or BOTTOM -> Cursor.NW_RESIZE_CURSOR; RIGHT or TOP, LEFT or BOTTOM -> Cursor.NE_RESIZE_CURSOR; else -> Cursor.DEFAULT_CURSOR }
    return pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(shape)), overrideDescendants = side != 0).pointerInput(w) { awaitPointerEventScope {
        fun zone(p: Offset): Int { val edge = 8.dp.toPx(); val corner = 26.dp.toPx(); val l = p.x; val r = size.width - p.x; val t = p.y; val b = size.height - p.y
            return when { l < corner && t < corner -> LEFT or TOP; r < corner && b < corner -> RIGHT or BOTTOM; l < corner && b < corner -> LEFT or BOTTOM
                // No canto do fechar só a beirada muda o tamanho.
                r < corner && t < corner && (r < edge || t < edge) -> RIGHT or TOP
                l < edge -> LEFT; r < edge -> RIGHT; t < edge -> TOP; b < edge -> BOTTOM; else -> 0 } }
        while (true) { val e = awaitPointerEvent(PointerEventPass.Initial); val c = e.changes.first()
            if (e.type == PointerEventType.Exit) { side = 0; continue }
            side = zone(c.position)
            if (e.type != PointerEventType.Press || !e.buttons.isPrimaryPressed) continue
            h.on = false; val from = e.mouse() ?: MouseInfo.getPointerInfo().location; val old = w.bounds; val s = side; var going = false; if (s != 0) c.consume()
            while (true) { val m = awaitPointerEvent(PointerEventPass.Initial); val end = !m.buttons.isPrimaryPressed; val at = m.mouse()
                // Sem posição é só a tela se refazendo, não a mão da pessoa.
                if (at != null && (!h.on || s != 0)) { val dx = at.x - from.x; val dy = at.y - from.y
                    if (going || dx * dx + dy * dy >= 16) { going = true; w.bounds = if (s == 0) Rectangle(old.x + dx, old.y + dy, old.width, old.height) else sized(old, s, dx, dy) } }
                if (going || s != 0) m.changes.forEach { it.consume() }; if (end) break }
            if (going) inside(w.bounds).let { if (it != w.bounds) w.bounds = it } } } } }

private fun PointerEvent.mouse(): Point? = (awtEventOrNull as? MouseEvent)?.locationOnScreen
private fun nearest(r: Rectangle): Rectangle = screens().maxByOrNull { val i = it.intersection(r); if (i.isEmpty) -Math.hypot(it.centerX - r.centerX, it.centerY - r.centerY) else i.width.toDouble() * i.height } ?: r
/** O lado oposto ao que se puxa fica parado. */
internal fun sized(o: Rectangle, s: Int, dx: Int, dy: Int): Rectangle { val a = if (s and LEFT != 0) -dx else if (s and RIGHT != 0) dx else 0; val b = (if (s and TOP != 0) -dy else if (s and BOTTOM != 0) dy else 0) * 16 / 9
    val wide = (o.width + if (Math.abs(a) > Math.abs(b)) a else b).coerceIn(LITTLE, widest(nearest(o))); val tall = wide * 9 / 16
    return Rectangle(if (s and LEFT != 0) o.x + o.width - wide else o.x, if (s and TOP != 0) o.y + o.height - tall else o.y, wide, tall) }
/** Ao soltar, a janelinha fica inteira dentro do monitor onde está. */
internal fun inside(r: Rectangle): Rectangle { val m = nearest(r); return Rectangle(r.x.coerceIn(m.x, maxOf(m.x, m.x + m.width - r.width)), r.y.coerceIn(m.y, maxOf(m.y, m.y + m.height - r.height)), r.width, r.height) }

/** Os risquinhos do canto que se puxa. */
@Composable fun Grip(modifier: Modifier) = Canvas(modifier.size(16.dp)) { for (n in 1..3) { val d = size.width * n / 3f
    for ((ink, thick) in listOf(Color(0x99000000) to 4.dp, Color.White to 1.6.dp)) drawLine(ink, Offset(size.width - d, size.height), Offset(size.width, size.height - d), thick.toPx(), StrokeCap.Round) } }
