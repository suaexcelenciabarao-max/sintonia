@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import tv.sintonia.janela.Hand
import tv.sintonia.janela.LocalRoom

/** Uma altura desenhada para a tela da TV, no espaço maior do computador: o topo cresce, mas menos que a lista. */
@Composable internal fun low(x: Dp, part: Float = .42f): Dp { val more = LocalRoom.current.height - 540.dp; return if (more > 0.dp) x + more * part else x }

/** Quando a pessoa mexeu na fileira por último: a que anda sozinha espera. */
internal object Rolled { private val at = java.util.WeakHashMap<LazyListState, Long>(); fun now(s: LazyListState) { at[s] = System.nanoTime() }; fun recent(s: LazyListState) = at[s].let { it != null && System.nanoTime() - it < 30_000_000_000L } }

/** Clicar e arrastar uma fileira. Um arrasto nunca vira clique no cartão de baixo. */
@Composable internal fun Modifier.dragged(state: LazyListState): Modifier { val work = rememberCoroutineScope(); val fling = ScrollableDefaults.flingBehavior()
    return pull({ Rolled.now(state); state.dispatchRawDelta(-it) }) { _, v -> work.launch { Hand.glide { state.scroll { with(fling) { performFling(-v) } } } } } }

/** Um arrasto para os lados: [move] a cada pedaço, [done] ao soltar, com o total e a velocidade. */
@Composable internal fun Modifier.pull(move: (Float) -> Unit = {}, done: (Float, Float) -> Unit): Modifier { val m by rememberUpdatedState(move); val d by rememberUpdatedState(done)
    return pointerInput(Unit) { awaitEachGesture {
        val first = awaitFirstDown(false, PointerEventPass.Initial); if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val start = first.position; var last = start.x; var on = false; val speed = VelocityTracker()
        try { while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.first()
            if (!on && kotlin.math.abs(c.position.x - start.x) > 7.dp.toPx() && kotlin.math.abs(c.position.x - start.x) > kotlin.math.abs(c.position.y - start.y)) { on = true; Hand.dragging = true }
            if (on) { m(c.position.x - last); speed.addPosition(c.uptimeMillis, c.position); c.consume() }
            last = c.position.x
            if (!c.pressed) { if (on) d(c.position.x - start.x, speed.calculateVelocity().x); break } } } finally { if (on) Hand.dragging = false }
    } } }

/** Leva a fileira um punhado de cartões para o lado, sempre parando no começo de um deles. */
internal suspend fun LazyListState.turn(way: Int) { Rolled.now(this); val i = layoutInfo; val all = i.visibleItemsInfo; if (all.isEmpty()) return
    val end = i.viewportEndOffset - i.afterContentPadding; val whole = all.filter { it.offset >= -2 && it.offset + it.size <= end + 2 }
    val to = if (way > 0) maxOf((whole.lastOrNull()?.index ?: firstVisibleItemIndex) + 1, firstVisibleItemIndex + 1) else (whole.firstOrNull()?.index ?: firstVisibleItemIndex) - maxOf(1, whole.size)
    Hand.glide { animateScrollToItem(to.coerceIn(0, i.totalItemsCount - 1)) } }

/** As setas nas pontas de uma fileira, para o mouse. A faixa inteira da ponta é clicável, não só o desenho. */
@Composable internal fun Sides(back: Boolean, on: Boolean, left: Dp = 0.dp, bottom: Dp = 0.dp, go: (Int) -> Unit, seen: () -> Unit = {}, content: @Composable () -> Unit) { var over by remember { mutableStateOf(false) }
    Box(Modifier.onPointerEvent(PointerEventType.Enter) { over = true }.onPointerEvent(PointerEventType.Exit) { over = false }.onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { seen() }) { content()
        val here = over && Hand.mouse && !Hand.dragging
        Box(Modifier.matchParentSize().padding(bottom = bottom)) { Arrow(here, back, Modifier.align(Alignment.CenterStart).padding(start = left), false) { go(-1) }; Arrow(here, on, Modifier.align(Alignment.CenterEnd), true) { go(1) } } } }
/** Chegando na ponta, a seta só some quando o mouse sai dela: sumindo antes, o clique seguinte abria o cartão de baixo. */
@Composable private fun Arrow(here: Boolean, can: Boolean, modifier: Modifier, right: Boolean, go: () -> Unit) { var hot by remember { mutableStateOf(false) }
    AnimatedVisibility(here && (can || hot), modifier.fillMaxHeight(), enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) { DisposableEffect(Unit) { onDispose { hot = false } }
        Box(Modifier.fillMaxHeight().width(40.dp).onPointerEvent(PointerEventType.Enter) { hot = true }.onPointerEvent(PointerEventType.Exit) { hot = false }.pointerHoverIcon(if (can) PointerIcon.Hand else PointerIcon.Default).clickable(remember { MutableInteractionSource() }, null) { if (can) go() }, Alignment.Center) {
            Box(Modifier.size(28.dp).clip(Pill).background(if (hot && can) C.text else Color(0xE61C212B)), Alignment.Center) { Ico(if (right) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, 20.dp, if (hot && can) C.ink else if (can) C.text else C.text.copy(alpha = .3f)) } } } }

/** A bolinha do mouse em qualquer ponto da página anda na lista dela. */
@Composable internal fun Modifier.wheelTo(state: LazyListState): Modifier { val work = rememberCoroutineScope(); val step = with(LocalDensity.current) { 110.dp.toPx() }
    return onPointerEvent(PointerEventType.Scroll) { val c = it.changes.first(); if (!c.isConsumed && c.scrollDelta.y != 0f) { c.consume(); work.launch { state.animateScrollBy(c.scrollDelta.y * step, tween(180)) } } } }
/** A bolinha para baixo num canal em tela cheia é o mesmo que descer com o controle. */
@Composable internal fun Modifier.wheelDown(f: () -> Unit): Modifier { val now by rememberUpdatedState(f)
    return onPointerEvent(PointerEventType.Scroll) { val c = it.changes.first(); if (!c.isConsumed && c.scrollDelta.y > 0f) { c.consume(); now() } } }

/** O que sobe na lista some aos poucos na borda de cima, em vez de ser cortado. */
internal fun Modifier.softTop(state: LazyListState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent()
    if (state.canScrollBackward) drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = 9.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 9.dp.toPx()), blendMode = BlendMode.DstIn) }
/** Num campo de texto o botão direito continua sendo o do Windows, com copiar e colar. */
@Composable internal fun Modifier.textMouse(): Modifier { DisposableEffect(Unit) { onDispose { Hand.typing = false } }; return onPointerEvent(PointerEventType.Enter) { Hand.typing = true }.onPointerEvent(PointerEventType.Exit) { Hand.typing = false } }
