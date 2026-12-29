package tv.sintonia.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.PHONE
import tv.sintonia.app.Release
import tv.sintonia.app.data.Goals
import tv.sintonia.app.data.Sport
import kotlin.math.*

/** Os quadros do celular: fundo quase preto, cantos bem redondos e as opções juntas num cartão só, como em Configurações. */
internal val Deep = Color(0xFF12161E)
private val Plate = Color(0xFF1B212C)
private val Hair = Color(0x14FFFFFF)
private val Danger = Color(0xFFFF6B63)
private val Big = RoundedCornerShape(28.dp)

/** O fundo dos quadros que ficam no meio da tela. Na TV continua o de sempre. */
@Composable internal fun Modifier.panel(tv: Shape, color: Color = Color(0xFF1C212B)) = if (PHONE) clip(Big).background(Deep).border(1.dp, Hair, Big) else clip(tv).background(color)

/** Quadro que sobe de baixo. Sai puxando para baixo, tocando fora ou com o Voltar. [roll]: o conteúdo inteiro rola, se não couber. */
@Composable internal fun Rise(close: () -> Unit, roll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val work = rememberCoroutineScope(); val show = remember { Animatable(0f) }; val pull = remember { Animatable(0f) }; var tall by remember { mutableIntStateOf(0) }; var gone by remember { mutableStateOf(false) }; val end by rememberUpdatedState(close)
    LaunchedEffect(Unit) { show.animateTo(1f, spring(.86f, 420f)) }
    fun leave() { if (gone) return; gone = true; work.launch { show.animateTo(0f, tween(170)); end() } }
    fun drag(by: Float) { work.launch { pull.snapTo((pull.value + by).coerceAtLeast(0f)) } }
    fun drop(speed: Float) { if (pull.value > tall * .28f || speed > 1_400f && pull.value > 0f) leave() else work.launch { pull.animateTo(0f, spring(.9f, 500f)) } }
    val link = remember { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = if (pull.value > 0f && available.y < 0) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = if (available.y > 0 && source == NestedScrollSource.UserInput) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: Velocity): Velocity = if (pull.value > 0f) { drop(available.y); available } else Velocity.Zero
    } }
    Dialog(::leave, DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        BoxWithConstraints(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { leave() }, Alignment.BottomCenter) {
            Column(Modifier.padding(10.dp).widthIn(max = 480.dp).fillMaxWidth().heightIn(max = maxHeight * .88f).onSizeChanged { tall = it.height }
                .graphicsLayer { translationY = (1 - show.value) * (size.height + 40.dp.toPx()) + pull.value }
                .clip(Big).background(Deep).border(1.dp, Hair, Big).clickable(remember { MutableInteractionSource() }, null) { }
                .draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, onDragStopped = { drop(it) }).nestedScroll(link)) {
                Box(Modifier.padding(top = 9.dp).align(Alignment.CenterHorizontally).size(38.dp, 4.dp).clip(Pill).background(Color(0x40FFFFFF)))
                Column(Modifier.weight(1f, false).then(if (roll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(16.dp, 14.dp, 16.dp, 16.dp), Arrangement.spacedBy(12.dp), content = content)
            }
        }
    } }
}

/** O alto do quadro: a capa, ou o logotipo do canal, o nome e uma linha de explicação. */
@Composable internal fun RiseHead(title: String, note: String = "", art: String? = null, poster: Boolean = true) = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    if (!art.isNullOrEmpty()) Box((if (poster) Modifier.size(46.dp, 66.dp) else Modifier.size(64.dp, 48.dp)).clip(RoundedCornerShape(10.dp)).background(Plate), Alignment.Center) { Pic(art, if (poster) Modifier.fillMaxSize() else Modifier.fillMaxSize().padding(6.dp), if (poster) ContentScale.Crop else ContentScale.Fit) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { T(title, 19.sp, bold = true, lines = 2); if (note.isNotEmpty()) T(note, 13.sp, C.dim, lines = 4) }
}

/** Várias opções num cartão só. */
@Composable internal fun Block(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Plate).padding(5.dp), content = content)

/** Uma opção: desenho, nome e, no fim, o estado atual, uma marca ou a seta de quem abre outra parte. */
@Composable internal fun RiseRow(id: String, icon: ImageVector, label: String, state: String = "", hot: Boolean = false, danger: Boolean = false, more: Boolean = false, tick: Boolean? = null, go: () -> Unit) = Focusable(id, go, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(9.dp, 7.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(if (danger) Danger.copy(alpha = .16f) else if (hot) C.accent.copy(alpha = .2f) else Color(0x1FC9D3E6)), Alignment.Center) { Ico(icon, 20.dp, if (danger) Danger else if (hot) C.accent else C.text) }
        T(label, 15.sp, if (danger) Danger else C.text, true, 2, Modifier.weight(1f))
        if (state.isNotEmpty()) T(state, 13.sp, if (hot) C.accent else C.dim)
        if (tick != null) Box(Modifier.size(23.dp).clip(CircleShape).then(if (tick) Modifier.background(C.accent) else Modifier.border(2.dp, Color(0x59FFFFFF), CircleShape)), Alignment.Center) { if (tick) Ico(Icons.Rounded.Check, 16.dp, C.ink) }
        if (more) Ico(Icons.Rounded.ChevronRight, 19.dp, Color(0x66FFFFFF))
    }
}

/** Uma escolha de menu. [stay]: o quadro continua aberto, porque a escolha ainda vai perguntar algo. */
internal class Act(val label: String, val stay: Boolean = false, val go: () -> Unit)
@Composable internal fun RiseMenu(title: String, note: String, art: String?, poster: Boolean, close: () -> Unit, options: List<Act>, cancel: String) = Rise(close) {
    RiseHead(title, note, art, poster)
    val (bad, good) = options.partition { grave(it.label) }
    @Composable fun rows(l: List<Act>) = Block { l.forEach { a -> RiseRow("menu${a.label}", signOf(a.label), a.label, danger = grave(a.label)) { if (!a.stay) close(); a.go() } } }
    if (good.isNotEmpty()) rows(good); if (bad.isNotEmpty()) rows(bad)
    // "Voltar" e "Cancelar" não dizem nada que tocar fora ou puxar já não faça. As outras saídas têm nome próprio e ficam.
    if (cancel != "Voltar" && cancel != "Cancelar") Focusable("menusair", close, Modifier.fillMaxWidth(), shape = Pill, bg = Plate) { Box(Modifier.fillMaxWidth().padding(vertical = 13.dp), Alignment.Center) { T(cancel, 15.sp, bold = true) } }
}
/** Saiu uma versão nova: o que mudou e o botão. Enquanto baixa, o quadro fica e mostra quanto falta. */
@Composable internal fun UpdateRise(vm: AppVm, r: Release) = Rise({ vm.offer = false }) { val p = vm.loaded
    RiseHead("Versão nova do Sintonia", "${r.name}. Suas listas, favoritos e histórico continuam iguais.")
    if (r.notes.isNotEmpty()) Block { Column(Modifier.padding(11.dp, 8.dp), Arrangement.spacedBy(6.dp)) { r.notes.forEach { T("•  $it", 14.sp, C.dim, lines = 3) } } }
    if (p != null) { T(if (p < 100) "Baixando: $p%" else "Abrindo o instalador…", 14.sp, C.accent, true); Bar(p / 100f, Modifier.fillMaxWidth(), C.accent) }
    else { Focusable("updsim", { vm.installUpdate() }, Modifier.fillMaxWidth(), shape = Pill, bg = C.accent) { Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), Alignment.Center) { T("Atualizar", 15.sp, C.ink, true) } }
        Focusable("updnao", { vm.offer = false }, Modifier.fillMaxWidth(), shape = Pill, bg = Plate) { Box(Modifier.fillMaxWidth().padding(vertical = 13.dp), Alignment.Center) { T("Agora não", 15.sp, bold = true) } } }
}
private fun grave(l: String) = l.startsWith("Apagar") || l.startsWith("Limpar") || l == "Tirar da lista"

/** O desenho de cada opção, pelo que ela diz: os menus são montados em muitos lugares e só trazem o nome. */
internal fun signOf(l: String): ImageVector = with(Icons.Rounded) { when {
    l.startsWith("Procurar ") -> Search; l.startsWith("Apagar") || l == "Tirar da lista" -> DeleteOutline; l.startsWith("Limpar") -> CleaningServices
    l.startsWith("Gravar um trecho") -> ContentCut; "ompartilhar" in l || l.startsWith("Enviar") -> Share
    l.startsWith("Tirar dos favoritos") -> HeartBroken; l.startsWith("Organizar") || l.startsWith("Mais novos") -> SwapVert; l.startsWith("Ordenar") -> SortByAlpha
    l.startsWith("Mudar o nome") -> Edit; "para a esquerda" in l -> ArrowBack; "para a direita" in l -> ArrowForward
    l.startsWith("Escolher os grupos") || l.startsWith("Criar grupo") || "em um grupo" in l -> CreateNewFolder; "avoritos" in l -> FavoriteBorder
    l.startsWith("Levar para o começo") -> VerticalAlignTop; l.startsWith("Levar para o fim") -> VerticalAlignBottom
    l.startsWith("Marcar como não") || l.startsWith("Esconder") -> VisibilityOff; l.startsWith("Marcar como") -> CheckCircleOutline
    l == "Cancelar o timer" -> TimerOff; l.startsWith("Cancelar lembrete") -> NotificationsOff; l.startsWith("Me avisar") -> NotificationsActive; l.startsWith("Abrir o canal") -> LiveTv
    l.startsWith("Parar") || l.startsWith("Cancelar a gravação") -> StopCircle; l.startsWith("Tirar") -> RemoveCircleOutline
    "do começo" in l || "desde o começo" in l -> Replay; l.startsWith("Em ") && l.endsWith("minutos") -> Bedtime; l.endsWith(" minutos") || l.endsWith(" hora") || l.endsWith(" horas") -> Schedule
    "acabar" in l || l.startsWith("Até o fim") || l.startsWith("No fim") -> Flag
    l == "Ver baixados" -> DownloadDone; l.startsWith("Só o episódio") -> Download; l.startsWith("Toda ") || l.startsWith("O que falta") || l.startsWith("Ver gravações") || l.startsWith("Ver a série") -> VideoLibrary
    l.startsWith("Ver o filme") -> Movie; l == "Pausar" -> Pause; l.startsWith("Gravar") -> FiberManualRecord; l.startsWith("Ver detalhes") -> Info; else -> PlayArrow
} }

/** Um botão redondo com o nome embaixo: o que mais se usa fica no alto do quadro. */
@Composable internal fun RowScope.Quick(icon: ImageVector, label: String, hot: Boolean = false, tint: Color? = null, go: () -> Unit) = Focusable("rapido$label", go, Modifier.weight(1f), shape = RoundedCornerShape(16.dp)) {
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(if (hot) C.accent.copy(alpha = .22f) else Plate), Alignment.Center) { Ico(icon, 24.dp, tint ?: if (hot) C.accent else C.text) }
        Middle(label, 12, if (hot) C.accent else C.dim)
    }
}
@Composable private fun Middle(s: String, size: Int, color: Color, bold: Boolean = false, lines: Int = 1) = androidx.compose.foundation.text.BasicText(s, style = TextStyle(color, size.sp, if (bold) FontWeight.SemiBold else FontWeight.Normal, fontFamily = Outfit, textAlign = TextAlign.Center, lineHeight = (size * 1.25f).sp), overflow = TextOverflow.Ellipsis, maxLines = lines)

private val MATCH = Regex("^(.+?) (\\d+) x (\\d+) (.+)$")
private fun part(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

/**
 * O aviso de placar no celular: ocupa a largura da tela, com a mesma folga dos dois lados, e o placar fica bem no meio.
 * Desce do alto, a bola cai no lugar, chove papel picado e depois fica tudo parado. Sai puxando para cima ou tocando fora.
 */
@Composable internal fun ScoreBanner(word: String, team: String, score: String, league: String, crest: String?, icon: ImageVector, colors: Pair<Color, Color>, channel: String, watch: () -> Unit, close: () -> Unit) {
    val work = rememberCoroutineScope(); val t = remember { Animatable(0f) }; val show = remember { Animatable(0f) }; var gone by remember { mutableStateOf(false) }; var pull by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { launch { show.animateTo(1f, spring(.78f, 300f)) }; t.animateTo(1f, tween(2_600, easing = LinearEasing)) }
    fun leave() { if (gone) return; gone = true; work.launch { show.animateTo(0f, tween(180)); close() } }
    // As cores vêm na ordem do placar: quem joga em casa à esquerda. A bola fica com a de quem marcou.
    val (a, b) = colors; val m = MATCH.find(score); val mine = if (m == null || score.startsWith(team)) a else b; val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { leave() }.statusBarsPadding().padding(12.dp, 8.dp), Alignment.TopCenter) {
        Box(Modifier.widthIn(max = 460.dp).fillMaxWidth().graphicsLayer { translationY = (show.value - 1) * (size.height + 60.dp.toPx()) + pull }
            .draggable(rememberDraggableState { pull = (pull + it).coerceAtMost(0f) }, Orientation.Vertical, onDragStopped = { if (pull < -60f || it < -900f) leave() else pull = 0f })
            .clip(shape).background(Deep).background(Brush.horizontalGradient(listOf(a.copy(alpha = .34f), Color.Transparent, b.copy(alpha = .34f)))).border(1.dp, Color(0x2BFFFFFF), shape).clickable(remember { MutableInteractionSource() }, null) { }) {
            Canvas(Modifier.matchParentSize()) { val v = part(t.value, .16f, 1f); if (v <= 0f || v >= 1f) return@Canvas
                val r = kotlin.random.Random(11); repeat(44) { n -> val x = r.nextFloat() * size.width + sin(v * 7 + n) * 9.dp.toPx(); val y = -20.dp.toPx() + (v * (1.1f + r.nextFloat() * .9f) - r.nextFloat() * .35f) * (size.height + 30.dp.toPx()); val w = (3 + r.nextInt(4)).dp.toPx()
                    rotate(v * (300 + r.nextFloat() * 600), Offset(x, y)) { drawRoundRect(listOf(a, b, Color.White, C.accent)[n % 4], Offset(x - w / 2, y - w / 4), Size(w, w * .55f), CornerRadius(1f), alpha = .8f * (1 - part(v, .55f, 1f))) } } }
            Column(Modifier.fillMaxWidth().padding(14.dp, 12.dp, 14.dp, 14.dp), Arrangement.spacedBy(11.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).graphicsLayer { val v = part(t.value, .05f, .3f); translationY = -abs(cos(v * 2.5f * PI.toFloat())) * 46.dp.toPx() * (1 - v); rotationZ = -(1 - v) * 360f }.clip(CircleShape).background(Brush.radialGradient(listOf(lerp(mine, Color.White, .25f), mine))), Alignment.Center) { if (crest.isNullOrEmpty()) Ico(icon, 32.dp, Color.White) else { Ico(icon, 40.dp, Color(0x40FFFFFF)); Pic(crest, Modifier.size(29.dp), ContentScale.Fit) } }
                    Column(Modifier.weight(1f).semantics { contentDescription = "$word: $team!" }, Arrangement.spacedBy(1.dp)) {
                        val shout = if (word == "Gol") "GOOOL!" else "$word!"; T(shout, if (shout.length > 16) 16.sp else 20.sp, lerp(mine, Color.White, .55f), true)
                        T(listOf(if (word in SCORED || team !in score) team else "", league).filter { it.isNotEmpty() }.joinToString("  •  "), 12.sp, C.dim) }
                    Dot(if (word == Goals.INVITE) "Agora não" else "Fechar", Icons.Rounded.Close, 36.dp, 20.dp, C.dim, Color(0x1AFFFFFF)) { leave() }
                }
                if (m != null) { val (home, x, y, away) = m.destructured
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Box(Modifier.weight(1f), Alignment.Center) { Middle(home, 15, C.text, true, 2) }
                        Row(Modifier.graphicsLayer { val s = 1 + .16f * sin(part(t.value, .34f, .52f) * PI.toFloat()); scaleX = s; scaleY = s }.clip(RoundedCornerShape(13.dp)).background(Color(0x24FFFFFF)).padding(14.dp, 5.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { T(x, 23.sp, bold = true); T("x", 13.sp, C.dim, true); T(y, 23.sp, bold = true) }
                        Box(Modifier.weight(1f), Alignment.Center) { Middle(away, 15, C.text, true, 2) }
                    }
                } else if (score.isNotEmpty()) Box(Modifier.fillMaxWidth(), Alignment.Center) { Middle(score, 15, C.text, true, 2) }
                if (channel.isNotEmpty()) Focusable("golver", watch, Modifier.fillMaxWidth(), shape = Pill, bg = C.accent) { Row(Modifier.fillMaxWidth().padding(14.dp, 10.dp), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Ico(Icons.Rounded.PlayArrow, 20.dp, C.ink); T("Assistir em ${plainName(channel)}", 14.sp, C.ink, true, modifier = Modifier.weight(1f, false)) } }
            }
        }
    }
}
/** Lances em que importa dizer de quem foi. */
private val SCORED = setOf("Gol", "Touchdown", "Field goal")
