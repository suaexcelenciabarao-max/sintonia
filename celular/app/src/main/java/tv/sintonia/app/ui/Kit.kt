@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import tv.sintonia.app.PHONE
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.allowHardware
import androidx.compose.material.icons.rounded.Check
import kotlinx.coroutines.flow.collectIndexed
import tv.sintonia.app.R
import java.text.SimpleDateFormat
import java.util.*

object C {
    val ink = Color(0xFF0B0D12); val tile = Color(0x2EC9D3E6); val tileSoft = Color(0x1AC9D3E6)
    val text = Color(0xFFF4F6FA); val dim = Color(0xFFB4BCCB); val accent = Color(0xFFFF6A4D)
}
val Outfit = FontFamily(Font(R.font.outfit_regular), Font(R.font.outfit_semibold, FontWeight.SemiBold))
val Round = RoundedCornerShape(8.dp)
val Pill = RoundedCornerShape(50)
val Soft = RoundedCornerShape(14.dp)
/** Vidro: claro em cima, quase transparente embaixo, com um fio de luz na borda. */
fun Modifier.glass(shape: Shape = Soft, tint: Color = Color(0xFFC9D3E6)) = clip(shape).background(Brush.linearGradient(listOf(tint.copy(alpha = .26f), tint.copy(alpha = .08f)))).border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x12FFFFFF))), shape)
/** "ESPN 2 FHD" → "FHD" */
fun qualityOf(name: String): String? = Regex("(?i)\\b(8k|4k|uhd|fhd|hd|sd)\\b").findAll(name).lastOrNull()?.value?.uppercase()?.let { if (it == "UHD") "4K" else it }
/** "ESPN 2 FHD" → "ESPN 2" */
fun plainName(name: String): String = name.replace(Regex("(?i)\\s*[\\[(]?\\b(8k|4k|uhd|fhd|hd|sd|h\\.?26[45]|hevc)\\b[\\])]?"), "").trim().ifEmpty { name }
@Composable fun Tag(s: String, bg: Color = Color(0xCC0B0D12), color: Color = C.text, modifier: Modifier = Modifier) = Box(modifier.clip(Pill).background(bg).padding(9.dp, 3.dp)) { T(s, 10.sp, color, true) }
val Red = Color(0xFFE5322D)

@Composable fun T(s: String, size: TextUnit = 14.sp, color: Color = C.text, bold: Boolean = false, lines: Int = 1, modifier: Modifier = Modifier) =
    BasicText(s, modifier, TextStyle(color, size, if (bold) FontWeight.SemiBold else FontWeight.Normal, fontFamily = Outfit, lineHeight = size * 1.28f), overflow = TextOverflow.Ellipsis, /* frase inteira, que cabia na largura da TV */ maxLines = if (PHONE && lines == 1 && s.length > 40 && (s.endsWith('.') || ". " in s)) 5 else lines)

@Composable fun Ico(v: ImageVector, size: Dp = 22.dp, color: Color = C.text) =
    Image(rememberVectorPainter(v), null, Modifier.size(size), colorFilter = ColorFilter.tint(color))

/** Lembra o último item focado de cada tela para o controle voltar ao mesmo lugar. */
class FocusMemory { var last by mutableStateOf<String?>(null); var pending by mutableStateOf(true) }
val LocalFocusMemory = staticCompositionLocalOf { FocusMemory() }

/**
 * Base de tudo que o controle remoto alcança. OK clica, OK segurado chama [onLong].
 * [first]: recebe o foco quando a tela abre pela primeira vez.
 */
@Composable fun Focusable(
    id: String, onClick: () -> Unit, modifier: Modifier = Modifier, shape: Shape = Round, onLong: (() -> Unit)? = null, first: Boolean = false,
    bg: Color = Color.Transparent, focusBg: Color = C.text, ring: Boolean = false, zoom: Float = 1f, onFocus: () -> Unit = {}, content: @Composable BoxScope.(Boolean) -> Unit,
) {
    val mem = LocalFocusMemory.current
    val src = remember { MutableInteractionSource() }
    val held by src.collectIsPressedAsState()
    val focus0 by src.collectIsFocusedAsState(); val focused = focus0 && !PHONE
    val req = remember { FocusRequester() }
    var down by remember { mutableStateOf(false) }; var long by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (PHONE) { if (held) .97f else 1f } else if (focused) zoom else 1f, label = "foco")
    // No celular não há seleção: o dedo aponta. O toque só escurece de leve o que foi tocado.
    if (!PHONE && mem.pending && (mem.last == id || (mem.last == null && first))) LaunchedEffect(Unit) { repeat(25) { if (mem.pending) { withFrameNanos { }; runCatching { req.requestFocus() }; if (mem.pending) kotlinx.coroutines.delay(120) } } } // o pedido pode ser ignorado sem erro: só vale quando o foco chega. Se não chegar, fica pendente e a tela cuida (Root)
    // O aumento fica por dentro do que recebe o foco: por fora, a rolagem mirava um cartão que ainda crescia e a tela tremia ao chegar.
    Box(modifier.focusRequester(req).onFocusChanged { if (it.isFocused) { mem.last = id; mem.pending = false; onFocus() } }
        .onPreviewKeyEvent { k ->
            val e = k.nativeKeyEvent
            if (e.keyCode != KeyEvent.KEYCODE_DPAD_CENTER && e.keyCode != KeyEvent.KEYCODE_ENTER && e.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) return@onPreviewKeyEvent false
            if (e.action == KeyEvent.ACTION_DOWN) {
                if (e.repeatCount == 0) { down = true; long = false } else if (down && !long && onLong != null && e.repeatCount >= 8) { long = true; onLong() }
            } else if (down) { down = false; if (!long) onClick() }
            true
        }
        .combinedClickable(src, null, onClick = onClick, onLongClick = onLong)
        .scale(scale).clip(shape).background(if (focused && !ring) focusBg else bg).then(if (focused && ring) Modifier.border(2.5.dp, C.text, shape) else Modifier)) { content(focused); if (PHONE && held) Box(Modifier.matchParentSize().background(Color(0x24FFFFFF))) }
}

@Composable fun Btn(label: String, icon: ImageVector? = null, primary: Boolean = false, first: Boolean = false, id: String = label, onClick: () -> Unit) =
    Focusable(id, onClick, shape = Pill, first = first, bg = if (primary) C.accent else C.tile) { f ->
        Row(Modifier.padding(horizontal = 18.dp, vertical = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val c = if (f || primary) C.ink else C.text
            icon?.let { Ico(it, 18.dp, c) }; T(label, 14.sp, c, true)
        }
    }

private val gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
@Composable fun Pic(url: String?, modifier: Modifier, scale: ContentScale = ContentScale.Crop, seen: Boolean = false, /** a imagem não veio */ fail: (() -> Unit)? = null) { if (!url.isNullOrEmpty()) AsyncImage(if (LocalLite.current) url.replace("/t/p/w1280/", "/t/p/w780/") else url, null, modifier, contentScale = scale, colorFilter = if (seen) gray else null, alpha = if (seen) .5f else 1f, onError = fail?.let { f -> { f() } }) }

/** O app está no modo leve: imagens menores e menos animação. */
val LocalLite = staticCompositionLocalOf { false }
/** Troca suave de um fundo para outro; no modo leve a troca é seca, para não desenhar dois de uma vez. */
@Composable fun <X> Fade(now: X, ms: Int, content: @Composable (X) -> Unit) = androidx.compose.animation.Crossfade(now, animationSpec = if (LocalLite.current) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(ms), label = "fundo", content = content)
private val dusk = Brush.radialGradient(0f to Color(0xFF2A3650), .6f to Color(0xFF182032), 1f to Color(0xFF10141D), center = Offset(1500f, 120f), radius = 1500f)
/** Cena larga que nunca fica preta: enquanto a imagem não vem, ou se ela falhar, ficam o cartaz escurecido e um fundo azulado. */
@Composable fun Backdrop(url: String?, poster: String?, modifier: Modifier) = Box(modifier.background(dusk)) { var bad by remember(url) { mutableStateOf(false) }
    if (url.isNullOrEmpty() || bad) Pic(poster, Modifier.fillMaxSize().alpha(.35f)); if (!bad) Pic(url, Modifier.fillMaxSize(), fail = { bad = true }) }

/** Bolinha de "já assistido". */
@Composable fun SeenBadge(modifier: Modifier = Modifier) = Box(modifier.size(20.dp).clip(Pill).background(C.text), Alignment.Center) { Ico(androidx.compose.material.icons.Icons.Rounded.Check, 14.dp, C.ink) }

/** Selo amarelo com a nota do IMDb. */
@Composable fun ImdbNote(v: Double, size: TextUnit = 13.sp) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.clip(RoundedCornerShape(3.dp)).background(Color(0xFFF5C518)).padding(horizontal = 4.dp, vertical = 1.dp)) { T("IMDb", size * .74f, Color.Black, true) }
    T("%.1f".format(Locale.US, v), size, Color(0xFFF5C518), true)
}

/** Nome desenhado do filme; sem ele, o nome escrito. Desenho quase preto vira branco para não sumir no fundo escuro. */
@Composable fun TitleArt(url: String?, title: String, modifier: Modifier, size: TextUnit = 34.sp, center: Boolean = false) {
    var bad by remember(url) { mutableStateOf(false) }; var dark by remember(url) { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (url.isNullOrEmpty() || bad) BasicText(title, Modifier.widthIn(max = 560.dp), TextStyle(C.text, size, FontWeight.SemiBold, fontFamily = Outfit, lineHeight = size * 1.15f, textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start), overflow = TextOverflow.Ellipsis, maxLines = 2)
    else AsyncImage(remember(url) { coil3.request.ImageRequest.Builder(ctx).data(url).allowHardware(false).build() }, title, modifier, contentScale = ContentScale.Fit, alignment = if (center) Alignment.Center else Alignment.BottomStart,
        colorFilter = if (dark) ColorFilter.tint(C.text) else null, onSuccess = { dark = isDark(it.result.image) }, onError = { bad = true })
}
private fun isDark(i: coil3.Image): Boolean {
    val b = (i as? coil3.BitmapImage)?.bitmap ?: return false; var sum = 0f; var n = 0
    for (y in 0 until 24) for (x in 0 until 24) { val p = b.getPixel(x * b.width / 24, y * b.height / 24); if (android.graphics.Color.alpha(p) > 128) { sum += Color(p).luminance(); n++ } }
    return n > 0 && sum / n < .06f
}
/** "Drama, Terror" e "Drama / Terror" viram "Drama • Terror". */
private val PLAIN = mapOf("Action & Adventure" to "Ação e aventura", "Sci-Fi & Fantasy" to "Ficção e fantasia", "War & Politics" to "Guerra e política", "Kids" to "Infantil", "Family" to "Família", "Comedy" to "Comédia", "Crime" to "Crime", "Mystery" to "Mistério", "Action" to "Ação", "Adventure" to "Aventura", "Fantasy" to "Fantasia", "Science Fiction" to "Ficção científica", "Animation" to "Animação", "Documentary" to "Documentário", "Horror" to "Terror", "Soap" to "Novela", "Talk" to "Entrevistas", "News" to "Notícias")
fun dots(genres: String) = genres.split(Regex("\\s*[,/·|]\\s*")).map { it.trim() }.map { PLAIN[it] ?: it }.filter { it.isNotEmpty() }.take(4).joinToString(" • ")

/** Imagem com o nome por baixo: se a imagem faltar ou falhar, o nome aparece. */
@Composable fun PicOrName(url: String?, name: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop, pad: Dp = 0.dp, size: TextUnit = 12.sp, /** sem logotipo, desenha uma figura de rádio */ radio: Boolean = false, color: Color = C.dim, /** que parte da foto fica quando ela é cortada */ at: Alignment = Alignment.Center) {
    var ok by remember(url) { mutableStateOf(false) }
    Box(modifier, Alignment.Center) {
        if (!ok && radio) RadioTile(name) else if (!ok) T(name, size, color, true, 3, Modifier.padding(8.dp))
        if (!url.isNullOrEmpty()) AsyncImage(url, null, Modifier.fillMaxSize().padding(pad), alignment = at, contentScale = scale, onSuccess = { ok = true }, onError = { ok = false })
    }
}

@Composable fun Bar(fraction: Float, modifier: Modifier = Modifier, color: Color = C.text) =
    Box(modifier.height(3.dp).clip(Pill).background(color.copy(alpha = .28f))) { Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color)) }

@Composable fun LiveBadge(modifier: Modifier = Modifier) = Row(modifier.clip(Pill).background(Red).padding(horizontal = 5.dp, vertical = 1.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
    Box(Modifier.size(3.5.dp).clip(Pill).background(Color.White)); T("AO VIVO", 7.sp, Color.White, true)
}

@Composable fun Field(label: String, value: String, onChange: (String) -> Unit, first: Boolean = false, secret: Boolean = false, type: KeyboardType = KeyboardType.Text, hint: String = "", width: Dp = 460.dp, onDone: (() -> Unit)? = null) {
    val src = remember { MutableInteractionSource() }; val focused by src.collectIsFocusedAsState()
    val req = remember { FocusRequester() }; val mem = LocalFocusMemory.current
    if (!PHONE && first && mem.pending && mem.last == null) LaunchedEffect(Unit) { withFrameNanos { }; if (runCatching { req.requestFocus() }.isSuccess) mem.pending = false }
    Column(if (PHONE) Modifier.fillMaxWidth() else Modifier.width(width), Arrangement.spacedBy(5.dp)) {
        T(label, 13.sp, C.dim)
        // Versão baseada em estado: a versão simples duplicava letras quando a TV demorava a responder ao teclado.
        val state = rememberTextFieldState(value)
        // O texto do campo sobrevive a sair e voltar da tela, mas o valor de quem o usa não: sem comparar na volta, o link aparecia escrito e chegava vazio.
        val tell by rememberUpdatedState(onChange); val known by rememberUpdatedState(value)
        LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collectIndexed { n, it -> if (n > 0 || it != known) tell(it) } }
        val focus = androidx.compose.ui.platform.LocalFocusManager.current; val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        // Passar pelo campo não abre o teclado, só o OK. O sistema ignora o pedido de teclado enquanto o campo não começa a receber texto, e quem começa isso é esta opção.
        var typing by remember { mutableStateOf(false) }; LaunchedEffect(focused) { if (!focused) typing = false }
        // O campo consome as setas; sem isto o controle remoto fica preso nele.
        val keys = Modifier.onPreviewKeyEvent { k ->
            val e = k.nativeKeyEvent; val sel = state.selection
            val to = when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                KeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                KeyEvent.KEYCODE_DPAD_LEFT -> if (sel.collapsed && sel.start == 0) FocusDirection.Left else null
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (sel.collapsed && sel.end == state.text.length) FocusDirection.Right else null
                KeyEvent.KEYCODE_DPAD_CENTER -> { if (e.action == KeyEvent.ACTION_UP) { if (typing) keyboard?.show() else typing = true }; return@onPreviewKeyEvent true }
                else -> null
            } ?: return@onPreviewKeyEvent false
            if (e.action == KeyEvent.ACTION_DOWN) focus.moveFocus(to)
            true
        }
        BasicTextField(state, Modifier.fillMaxWidth().then(keys).focusRequester(req).clip(Round).background(if (focused) Color(0x4DC9D3E6) else C.tile).border(2.dp, if (focused) C.text else Color.Transparent, Round).padding(12.dp, 10.dp),
            lineLimits = TextFieldLineLimits.SingleLine, interactionSource = src, cursorBrush = SolidColor(C.accent), textStyle = TextStyle(C.text, 15.sp, fontFamily = Outfit),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type, showKeyboardOnFocus = PHONE || typing, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
            onKeyboardAction = if (onDone != null) KeyboardActionHandler { onDone() } else null,
            outputTransformation = if (secret && !focused) OutputTransformation { replace(0, length, "•".repeat(length)) } else null,
            decorator = { inner -> Box { if (state.text.isEmpty()) T(hint, 15.sp, C.dim.copy(alpha = .6f)); inner() } })
    }
}

/** Mantém o item focado sempre na mesma altura/coluna, como nos apps de TV. */
@Composable fun pivot(start: Dp): BringIntoViewSpec {
    val px = with(LocalDensity.current) { start.toPx() }
    return remember(px) { object : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (size + px > containerSize) offset else offset - px } }
}

/** Margem lateral: larga na TV, por causa do menu e das bordas cortadas; no celular, a de sempre. */
fun side(tv: Dp): Dp = if (PHONE) 16.dp else tv
/** Largura de um quadro solto na tela: no celular ele ocupa a tela, com uma folga dos lados. */
internal fun Modifier.wide(w: Dp) = if (PHONE) padding(horizontal = 14.dp).widthIn(max = w).fillMaxWidth() else width(w)
/** Duas metades: lado a lado na TV, uma embaixo da outra no celular. */
@Composable internal fun Halves(gap: Dp, modifier: Modifier = Modifier, content: @Composable (Modifier) -> Unit) = if (PHONE) Column(modifier, Arrangement.spacedBy(12.dp)) { content(Modifier.fillMaxWidth()) } else Row(modifier, Arrangement.spacedBy(gap)) { content(Modifier.weight(1f)) }

fun Modifier.fade(vararg stops: Pair<Float, Color>, vertical: Boolean = false) = background(if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops))

private val pt = Locale("pt", "BR")
fun hour(t: Long): String = SimpleDateFormat("HH:mm", pt).format(Date(t))
fun day(t: Long, now: Long): String {
    fun d(x: Long) = Calendar.getInstance().apply { timeInMillis = x; set(Calendar.HOUR_OF_DAY, 12) }.timeInMillis / 86_400_000L
    return when (d(t) - d(now)) { 0L -> "Hoje"; 1L -> "Amanhã"; -1L -> "Ontem"; else -> SimpleDateFormat("EEE dd/MM", pt).format(Date(t)).replace(".", "").replaceFirstChar { it.uppercase() } }
}
fun span(ms: Long): String { val m = (ms / 60_000).coerceAtLeast(1); return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" }
