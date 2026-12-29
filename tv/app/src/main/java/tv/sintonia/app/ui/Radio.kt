package tv.sintonia.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.data.Item
import tv.sintonia.app.data.Kind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val word = Regex("\\br[aá]dios?\\b", RegexOption.IGNORE_CASE)
/** Rádio: pelo nome do canal ou pela categoria em que a lista o colocou. */
fun isRadio(c: Item) = c.kind == Kind.LIVE && (word.containsMatchIn(c.name) || word.containsMatchIn(c.category))

private val duets = listOf(Color(0xFFFF6A4D) to Color(0xFF7A2BD9), Color(0xFF2FB8FF) to Color(0xFF4A36D6), Color(0xFFFFB03A) to Color(0xFFD62F6B), Color(0xFF35D0A0) to Color(0xFF1C6FD0), Color(0xFFFF5C9A) to Color(0xFF5A34E0))
/** Cada rádio tem sempre as mesmas cores. */
fun radioColors(name: String) = duets[Math.floorMod(name.hashCode(), duets.size)]

/** Figura para a rádio que não traz logotipo. */
@Composable fun RadioTile(name: String) { val (a, b) = radioColors(name); Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a.copy(alpha = .8f), b.copy(alpha = .85f)))).padding(5.dp), Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Ico(Icons.Rounded.Radio, 22.dp); T(name, 10.sp, bold = true) } }

/** No lugar da imagem que a rádio não transmite: logotipo com ondas em volta e barras de som. Parada enquanto não há som. */
@Composable fun RadioScene(c: Item, playing: Boolean, /** no guia o centro fica coberto; sobe para o canto livre */ corner: Boolean) = BoxWithConstraints(Modifier.fillMaxSize().background(C.ink)) {
    val (a, b) = radioColors(c.name); val h = if (corner) 250.dp else maxHeight; val small = maxHeight < 260.dp
    val clock = rememberInfiniteTransition(label = "radio")
    // O valor só é lido ao desenhar: a tela não é remontada a cada quadro.
    val t = clock.animateFloat(0f, 1f, infiniteRepeatable(tween(6_000, easing = LinearEasing)), label = "tempo")
    val on by animateFloatAsState(if (playing) 1f else 0f, tween(700), label = "som")
    Canvas(Modifier.fillMaxSize()) {
        val m = Offset(size.width * if (corner) .76f else .5f, if (corner) h.toPx() * .42f else size.height * .4f)
        drawRect(Brush.radialGradient(listOf(a.copy(alpha = .42f), b.copy(alpha = .30f), Color.Transparent), m, size.height * 1.15f))
        repeat(3) { n -> val k = (t.value * 2 + n / 3f) % 1f; drawCircle(a.copy(alpha = .38f * (1f - k) * on), h.toPx() * (.17f + .22f * k), m, style = Stroke(2.dp.toPx())) }
    }
    Column(Modifier.align(if (corner) Alignment.TopEnd else Alignment.TopCenter).then(if (corner) Modifier.fillMaxWidth(.48f) else Modifier.fillMaxWidth()).padding(top = h * if (corner) .26f else .24f), Arrangement.spacedBy(h * .045f), Alignment.CenterHorizontally) {
        Box(Modifier.size(h * .32f).clip(CircleShape).background(Brush.linearGradient(listOf(a, b))), Alignment.Center) {
            var ok by remember(c.logo) { mutableStateOf(false) }
            if (!ok) Ico(Icons.Rounded.Radio, h * .15f)
            if (c.logo.isNotEmpty()) coil3.compose.AsyncImage(c.logo, null, Modifier.fillMaxSize().padding(h * .06f), contentScale = ContentScale.Fit, onSuccess = { ok = true })
        }
        Canvas(Modifier.size(h * .62f, h * .12f)) {
            val n = 25; val w = size.width / (n * 1.7f)
            repeat(n) { i ->
                val p = t.value * 2 * PI.toFloat(); val edge = 1f - abs(i - n / 2f) / n
                // Voltas inteiras de cada onda, para a repetição não dar tranco.
                val y = .10f + on * edge * abs(sin(p * 5 + i * .9f) * .55f + sin(p * 8 - i * 1.7f) * .35f)
                val s = size.height * y.coerceIn(.08f, 1f)
                drawRoundRect(Brush.verticalGradient(listOf(a, b)), Offset(i * w * 1.7f, (size.height - s) / 2), Size(w, s), CornerRadius(w / 2))
            }
        }
        if (!small && !corner) { T(c.name, 26.sp, bold = true); T(if (playing) "Rádio ao vivo" else "Sintonizando…", 15.sp, C.dim) }
    }
}
