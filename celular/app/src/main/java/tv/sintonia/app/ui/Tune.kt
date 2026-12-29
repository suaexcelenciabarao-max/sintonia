package tv.sintonia.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import tv.sintonia.app.PHONE
import kotlin.random.Random

/*
 * O jeito de rádio e TV antiga do Sintonia, no celular e na TV. Nada aqui espera: cada efeito cobre um tempo que já existia
 * (o canal abrindo, o canal que não abriu) e some no instante em que a imagem chega. No modo leve fica tudo parado.
 */

/** Chuvisco sorteado uma vez só; na tela ele apenas troca de lugar. */
private val snow by lazy { val w = 128; val h = 96; val r = Random(7); ImageBitmap(w, h).also { b -> val p = IntArray(w * h) { val v = r.nextInt(256); (255 shl 24) or (v shl 16) or (v shl 8) or v }; b.asAndroidBitmap().setPixels(p, 0, w, 0, 0, w, h) } }
private fun DrawScope.snow(seed: Int, alpha: Float, top: Float = 0f, tall: Float = size.height) { val k = 2.5.dp.toPx(); val r = Random(seed); val w = (128 * k).toInt(); val h = (96 * k).toInt(); val x = -r.nextInt(w); val y = -r.nextInt(h)
    clipRect(top = top, bottom = top + tall) { var a = x; while (a < size.width) { var b = y + top.toInt(); while (b < top + tall) { drawImage(snow, IntOffset.Zero, IntSize(128, 96), IntOffset(a, b), IntSize(w, h), alpha, filterQuality = FilterQuality.None); b += h }; a += w } } }
/** Doze trocas por segundo: parece chiado e quase não gasta. */
@Composable private fun flicker(): State<Int> { if (LocalLite.current) return remember { mutableIntStateOf(3) }; val t = rememberInfiniteTransition(label = "chuvisco").animateFloat(0f, 1f, infiniteRepeatable(tween(4_000, easing = LinearEasing)), label = "troca"); return remember { derivedStateOf { (t.value * 48).toInt() } } }

/** Chuvisco de leve por trás do canal que está abrindo. */
@Composable internal fun Static(alpha: Float = .13f, moving: Boolean = true) { val f = if (moving) flicker() else remember { mutableIntStateOf(3) }; Canvas(Modifier.fillMaxSize()) { snow(f.value, alpha) } }

/** A régua do rádio, com o ponteiro passeando atrás da estação. */
@Composable private fun Scale(w: Dp) { val t = if (LocalLite.current) remember { mutableFloatStateOf(.5f) } else rememberInfiniteTransition(label = "regua").animateFloat(.06f, .94f, infiniteRepeatable(keyframes { durationMillis = 3_200; .06f at 0; .55f at 900 using FastOutSlowInEasing; .42f at 1_300; .8f at 2_100 using FastOutSlowInEasing; .7f at 2_500; .94f at 3_200 }, RepeatMode.Reverse), label = "ponteiro")
    Canvas(Modifier.size(w, 16.dp)) { val n = 28; repeat(n + 1) { i -> val x = size.width * i / n; val big = i % 4 == 0; drawLine(Color.White.copy(alpha = if (big) .55f else .25f), Offset(x, size.height), Offset(x, size.height * if (big) .35f else .62f), 1.dp.toPx()) }
        val x = size.width * t.value; drawLine(C.accent, Offset(x, 0f), Offset(x, size.height), 2.5.dp.toPx(), StrokeCap.Round) } }

@Composable internal fun Spaced(s: String, size: TextUnit, color: Color = C.text, wide: TextUnit = 3.sp) = androidx.compose.foundation.text.BasicText(s, style = TextStyle(color, size, FontWeight.SemiBold, fontFamily = Outfit, letterSpacing = wide, textAlign = androidx.compose.ui.text.style.TextAlign.Center))

/** A logo procurando a estação: aparece enquanto o filme carrega. */
@Composable internal fun Tuning(text: String = "SINTONIZANDO", modifier: Modifier = Modifier, size: Dp = if (PHONE) 54.dp else 64.dp) = Column(modifier.semantics(true) { contentDescription = text }, Arrangement.spacedBy(9.dp), Alignment.CenterHorizontally) { Dial(size, true); Spaced(text, if (PHONE) 13.sp else 17.sp); Scale(if (PHONE) 150.dp else 210.dp) }

private val bars = listOf(0xFFC8C8C8, 0xFFC8C21E, 0xFF1EC2C2, 0xFF1FBF3A, 0xFFBE27BE, 0xFFC4262B, 0xFF2433C2).map { Color(it) }
private fun DrawScope.stripes() { val w = size.width / bars.size; val m = size.height * .78f; bars.forEachIndexed { i, c -> drawRect(c, Offset(w * i, 0f), Size(w + 1, m)) }
    bars.reversed().forEachIndexed { i, c -> drawRect(if (i % 2 == 0) c else Color(0xFF101010), Offset(w * i, m), Size(w + 1, size.height - m)) } }
/** As barras paradas, para as telas pequenas. */
@Composable internal fun Bars() = Canvas(Modifier.fillMaxSize()) { stripes(); drawRect(Color(0x99080A0E)) }
@Composable private fun Middle(s: String, size: TextUnit, color: Color, bold: Boolean) = androidx.compose.foundation.text.BasicText(s, style = TextStyle(color, size, if (bold) FontWeight.SemiBold else FontWeight.Normal, fontFamily = Outfit, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = size * 1.28f), maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
/** As barras coloridas de fora do ar, com o motivo e o que fazer. Entram abrindo a imagem como uma TV de tubo. Na TV não há botão: [tip] diz o que o controle faz e [name], o canal. */
@Composable internal fun OffAir(word: String, title: String, text: String, name: String = "", tip: String = "", again: (() -> Unit)? = null) { val f = flicker(); val come = remember { Animatable(0f) }; val lite = LocalLite.current; LaunchedEffect(Unit) { if (lite) come.snapTo(1f) else come.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Abre de uma linha no meio, como o tubo ligando.
        Canvas(Modifier.fillMaxSize()) { val k = come.value; val h = size.height * (.012f + .988f * k); val y = (size.height - h) / 2
            clipRect(top = y, bottom = y + h) { stripes()
                snow(f.value, .10f); val go = (f.value % 48) / 48f; snow(f.value + 100, .28f, size.height * go, size.height * .07f)
                drawRect(Brush.radialGradient(listOf(Color(0xE6080A0E), Color(0x99080A0E)), center, size.width * .62f)); if (k < 1f) drawRect(Color.White.copy(alpha = (1 - k) * .7f)) } }
        Column(Modifier.align(Alignment.Center).padding(horizontal = 22.dp).widthIn(max = 620.dp), Arrangement.spacedBy(if (PHONE) 5.dp else 8.dp), Alignment.CenterHorizontally) { Spaced(word, if (PHONE) 23.sp else 36.sp, wide = if (PHONE) 4.sp else 7.sp)
            if (name.isNotEmpty()) Middle(name, 19.sp, C.text, true); Middle(title, if (PHONE) 13.sp else 17.sp, C.accent, true); if (text.isNotEmpty()) Middle(text, if (PHONE) 12.sp else 15.sp, C.text, false); Spacer(Modifier.height(2.dp))
            if (again != null) Btn("Tentar de novo", Icons.Rounded.Refresh, primary = true, onClick = again); if (tip.isNotEmpty()) Middle(tip, 14.sp, C.dim, false) } } }

/** A TV de tubo desligando: a imagem vira uma linha, a linha vira um ponto. Passa por cima e não segura nenhum toque. */
object Tube { internal var beat by mutableIntStateOf(0); fun off() { beat++ } }
@Composable internal fun TubeOff() { val p = remember { Animatable(1f) }; val lite = LocalLite.current; val born = remember { Tube.beat }
    LaunchedEffect(Tube.beat) { if (Tube.beat != born && !lite) { p.snapTo(0f); p.animateTo(1f, tween(460, easing = LinearEasing)) } }
    if (p.value < 1f) Canvas(Modifier.fillMaxSize()) { val t = p.value; val shut = (t / .42f).coerceIn(0f, 1f).let { it * it }; val fade = 1f - ((t - .78f) / .22f).coerceIn(0f, 1f); val gap = size.height * (1 - shut) / 2; val m = size.height / 2
        drawRect(Color.Black, Offset.Zero, Size(size.width, m - gap + 1), alpha = fade); drawRect(Color.Black, Offset(0f, m + gap - 1), Size(size.width, m - gap + 1), alpha = fade)
        if (t > .18f) { val w = size.width * (1f - ((t - .42f) / .36f).coerceIn(0f, 1f)); val h = 3.dp.toPx(); drawRoundRect(Color(0x55BFD8FF), Offset((size.width - w) / 2, m - h * 2), Size(w, h * 4), androidx.compose.ui.geometry.CornerRadius(h * 2), alpha = fade); drawRoundRect(Color.White, Offset((size.width - w) / 2, m - h / 2), Size(w, h), androidx.compose.ui.geometry.CornerRadius(h), alpha = fade) } } }
