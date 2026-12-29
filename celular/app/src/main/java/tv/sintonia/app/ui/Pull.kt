package tv.sintonia.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Puxar a página para baixo, já no topo dela, atualiza: a setinha desce com o dedo e fica girando enquanto [busy]. */
@Composable internal fun Pull(busy: Boolean, go: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope(); val far = with(LocalDensity.current) { 72.dp.toPx() }
    val y = remember { Animatable(0f) }; var drag by remember { mutableFloatStateOf(0f) }; var held by remember { mutableStateOf(false) }
    val spinning by rememberUpdatedState(busy); val start by rememberUpdatedState(go)
    // Soltou ou terminou: volta para o lugar de girar ou some.
    LaunchedEffect(busy, held) { if (!held) y.animateTo(if (busy) far else 0f, tween(220)) }
    val hand = remember(far) { object : NestedScrollConnection {
        fun move(d: Float) { drag = d; held = true; scope.launch { y.snapTo(d) } }
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (!held || source != NestedScrollSource.UserInput || available.y >= 0) return Offset.Zero
            val d = (drag + available.y / 2).coerceAtLeast(0f); val used = (d - drag) * 2; if (used != 0f) move(d); return Offset(0f, used)
        }
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (spinning || source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
            move((drag + available.y / 2).coerceAtMost(far * 1.4f)); return Offset(0f, available.y)
        }
        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!held) return Velocity.Zero
            val d = drag; drag = 0f; if (d >= far) start(); held = false
            return if (d > 0) available else Velocity.Zero
        }
    } }
    // A rolagem de fora, que não anda, é para o gesto valer também numa página vazia.
    Box(Modifier.fillMaxSize().clipToBounds().nestedScroll(hand).scrollable(rememberScrollableState { 0f }, Orientation.Vertical)) {
        content()
        if (y.value > 0f || busy) Box(Modifier.align(Alignment.TopCenter).graphicsLayer { translationY = y.value - 48.dp.toPx(); alpha = (y.value / far * 1.5f).coerceIn(0f, 1f) }.size(42.dp).shadow(6.dp, CircleShape).background(Color(0xFF222937), CircleShape)
            .semantics { contentDescription = if (busy) "Atualizando" else "Puxe para atualizar" }, Alignment.Center) {
            if (busy) { val turn by rememberInfiniteTransition(label = "gira").animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "gira"); Box(Modifier.graphicsLayer { rotationZ = turn }) { Ico(Icons.Rounded.Refresh, 25.dp, C.accent) } }
            else Box(Modifier.graphicsLayer { rotationZ = y.value / far * 270f }) { Ico(Icons.Rounded.Refresh, 25.dp, if (y.value >= far) C.accent else C.dim) }
        }
    }
}
