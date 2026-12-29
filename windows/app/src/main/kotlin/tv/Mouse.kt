@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import tv.sintonia.janela.Hand

/** Passar o mouse por cima é o mesmo que chegar com o controle; segurar o botão esquerdo é o mesmo que segurar o OK. */
@Composable internal fun Modifier.mouse(focused: Boolean, focus: () -> Unit): Modifier { val on by rememberUpdatedState(focused)
    return pointerHoverIcon(PointerIcon.Hand)
        // Só o mouse que andou aponta: uma fileira que passa por baixo do mouse parado não rouba a seleção.
        .onPointerEvent(PointerEventType.Move) { if (Hand.points && !on) focus() }
        .onPointerEvent(PointerEventType.Enter) { if (Hand.points && !on) focus() } }

/** Um clique e dois cliques num lugar que não é botão, como o vídeo. */
@Composable internal fun Modifier.mouseTap(one: () -> Unit, two: (() -> Unit)? = null): Modifier { val a by rememberUpdatedState(one); val b by rememberUpdatedState(two)
    return pointerInput(two == null) { detectTapGestures(onDoubleTap = if (two == null) null else { _ -> b?.invoke() }) { a() } } }
