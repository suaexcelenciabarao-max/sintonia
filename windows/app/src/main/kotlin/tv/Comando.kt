@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.janela.*
import java.awt.event.KeyEvent as K

/** O mouse andou de verdade em cima daqui, mesmo sobre um botão. A tela mudar embaixo dele parado não conta. */
@Composable internal fun Modifier.onMouse(f: () -> Unit): Modifier { val now by rememberUpdatedState(f); val last = remember { arrayOf(Offset.Unspecified) }
    return onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { val p = it.changes.first().position; if (last[0] != p) { val old = last[0]; last[0] = p; if (old != Offset.Unspecified || Hand.mouse) now() } } }

/** O mouse entrou ou saiu daqui. */
@Composable internal fun Modifier.holding(f: (Boolean) -> Unit): Modifier { val now by rememberUpdatedState(f); return onPointerEvent(PointerEventType.Enter) { now(true) }.onPointerEvent(PointerEventType.Exit) { now(false) } }

/** A rodinha em cima do vídeo muda o volume. */
@Composable internal fun Modifier.wheelVolume(): Modifier = onPointerEvent(PointerEventType.Scroll) { val c = it.changes.first(); val d = c.scrollDelta.y; if (d != 0f && !c.isConsumed) { c.consume(); Volume.step(if (d < 0) 5 else -5) } }

/** Teclas que só valem com um vídeo na tela: F tela cheia, M sem som, + e - volume. */
internal fun videoKey(k: KeyEvent, where: Any): Boolean { val e = k.awtEventOrNull ?: return false; val down = e.id == K.KEY_PRESSED; val once = down && Held.of(e.keyCode) == 0
    when (e.keyCode) { K.VK_F -> { if (once) Full.turn(where) }
        K.VK_M -> { if (once) Volume.mute() }
        K.VK_ADD, K.VK_PLUS, K.VK_EQUALS -> { if (down) Volume.step(5) }
        K.VK_SUBTRACT, K.VK_MINUS -> { if (down) Volume.step(-5) }
        else -> return false }; return true }

/** Clicar ou arrastar numa barra. [hover]: onde o mouse está, de 0 a 1. */
@Composable internal fun Modifier.slide(hover: (Float?) -> Unit = {}, go: (Float) -> Unit): Modifier { val now by rememberUpdatedState(go); val over by rememberUpdatedState(hover)
    return onPointerEvent(PointerEventType.Move, PointerEventPass.Initial) { over((it.changes.first().position.x / size.width).coerceIn(0f, 1f)) }.onPointerEvent(PointerEventType.Exit) { over(null) }
        .pointerInput(Unit) {
            fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
            awaitEachGesture {
                val d = awaitFirstDown(false, PointerEventPass.Initial)
                if (currentEvent.buttons.isPrimaryPressed) {
                    d.consume(); now(at(d.position.x))
                    while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.first(); c.consume(); if (!c.pressed) break; over(at(c.position.x)); now(at(c.position.x)) }
                }
            }
        }
}
/** O tempo do ponto da barra em que o mouse está, logo acima dela. */
@Composable internal fun SeekTip(at: Float?, total: Long) = Box(Modifier.fillMaxWidth().height(0.dp)) { if (at != null && total > 0) Box(Modifier.align(BiasAlignment(at * 2 - 1, 1f)).wrapContentSize(Alignment.BottomCenter, true).padding(bottom = 2.dp).clip(Pill).background(C.text).padding(9.dp, 3.dp)) { T(clock((at * total).toLong()), 12.sp, C.ink, true) } }

/** Botão redondo que só aparece para quem usa o mouse. */
@Composable internal fun Round1(icon: ImageVector, modifier: Modifier = Modifier, size: Int = 38, click: () -> Unit) { var hot by remember { mutableStateOf(false) }
    Box(modifier.size(size.dp).clip(Pill).background(if (hot) C.text else Color(0xB31C212B)).onPointerEvent(PointerEventType.Enter) { hot = true }.onPointerEvent(PointerEventType.Exit) { hot = false }.pointerHoverIcon(PointerIcon.Hand).clickable(remember { MutableInteractionSource() }, null, onClick = click), Alignment.Center) { Ico(icon, (size * .58f).dp, if (hot) C.ink else C.text) } }
@Composable internal fun BoxScope.BackButton(on: Boolean, modifier: Modifier = Modifier.padding(22.dp)) { val w = LocalWhere.current
    AnimatedVisibility(on && Hand.mouse, modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) { Round1(Icons.Rounded.ArrowBack) { Back.fire(w) } } }

/** O volume, por um instante, quando ele muda. */
@Composable internal fun BoxScope.VolumeNote() { var on by remember { mutableStateOf(false) }; val n = Volume.turn; LaunchedEffect(n) { if (n > 0 && System.nanoTime() - Volume.at < 500_000_000) { on = true; delay(1_300) }; on = false }
    AnimatedVisibility(on, Modifier.align(Alignment.TopCenter).padding(top = 62.dp), enter = fadeIn(), exit = fadeOut()) { Row(Modifier.clip(Pill).background(Color(0xE61C212B)).padding(16.dp, 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Ico(Volume.icon, 20.dp); Bar(Volume.shown / 100f, Modifier.width(120.dp), C.accent); T("${Volume.shown}%", 13.sp, bold = true) } } }
/** Volume na barra dos controles: o clique no desenho tira o som, a barrinha escolhe. */
@Composable internal fun VolumeBar(tool: @Composable (ImageVector, String, () -> Unit) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) { tool(Volume.icon, if (Volume.quiet) "Ligar o som" else "Tirar o som") { Volume.mute() }
    Box(Modifier.width(64.dp).height(24.dp).pointerHoverIcon(PointerIcon.Hand).slide { Volume.to((it * 100).toInt()) }, Alignment.CenterStart) { Bar(Volume.shown / 100f, Modifier.fillMaxWidth(), C.text) } }

/** Menos, desenho (tira e devolve o som), barrinha de arrastar, porcentagem e mais. */
@Composable internal fun VolumeStrip(wide: Int = 90) = Row(Modifier.wheelVolume(), verticalAlignment = Alignment.CenterVertically) {
    Tap(Icons.Rounded.Remove) { Volume.step(-10) }; Tap(Volume.icon) { Volume.mute() }
    Box(Modifier.width(wide.dp).height(26.dp).pointerHoverIcon(PointerIcon.Hand).slide { Volume.to(Math.round(it * 100)) }, Alignment.CenterStart) { Bar(Volume.shown / 100f, Modifier.fillMaxWidth(), C.accent) }
    T("${Volume.shown}%", 12.sp, bold = true, modifier = Modifier.padding(start = 8.dp).width(36.dp)); Tap(Icons.Rounded.Add) { Volume.step(10) } }
@Composable private fun Tap(icon: ImageVector, click: () -> Unit) { var hot by remember { mutableStateOf(false) }
    Box(Modifier.size(30.dp).clip(Pill).background(if (hot) C.text else Color.Transparent).onPointerEvent(PointerEventType.Enter) { hot = true }.onPointerEvent(PointerEventType.Exit) { hot = false }.pointerHoverIcon(PointerIcon.Hand).clickable(remember { MutableInteractionSource() }, null, onClick = click), Alignment.Center) { Ico(icon, 18.dp, if (hot) C.ink else C.text) } }
/** O volume entre os botões do canal: funciona com o mouse e com as setas. */
@Composable internal fun VolumeTiles() = Row(Modifier.wheelVolume(), Arrangement.spacedBy(4.dp)) {
    Focusable("bvolmenos", { Volume.step(-10) }, Modifier.size(50.dp, 80.dp), bg = C.tileSoft) { f -> Box(Modifier.align(Alignment.Center)) { Ico(Icons.Rounded.Remove, 24.dp, if (f) C.ink else C.text) } }
    Focusable("bvolume", { Volume.mute() }, Modifier.size(128.dp, 80.dp), bg = C.tileSoft) { f -> val ink = if (f) C.ink else C.text
        Column(Modifier.fillMaxSize().padding(10.dp, 8.dp), Arrangement.spacedBy(3.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Ico(Volume.icon, 22.dp, ink); T(if (Volume.quiet) "Sem som" else "Volume ${Volume.shown}%", 12.sp, ink, true)
            Box(Modifier.fillMaxWidth().height(16.dp).pointerHoverIcon(PointerIcon.Hand).slide { Volume.to(Math.round(it * 100)) }, Alignment.Center) { Bar(Volume.shown / 100f, Modifier.fillMaxWidth(), C.accent) } } }
    Focusable("bvolmais", { Volume.step(10) }, Modifier.size(50.dp, 80.dp), bg = C.tileSoft) { f -> Box(Modifier.align(Alignment.Center)) { Ico(Icons.Rounded.Add, 24.dp, if (f) C.ink else C.text) } } }

/** Tela cheia do programa inteiro, no canto de cima à direita. */
@Composable internal fun BoxScope.FullButton(on: Boolean, modifier: Modifier = Modifier.padding(12.dp)) { val w = LocalWhere.current
    AnimatedVisibility(on, modifier.align(Alignment.TopEnd), enter = fadeIn(), exit = fadeOut()) { Round1(if (Desk.full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen) { Full.turn(w) } } }

// As mesmas peças para as janelas que moram fora daqui.
@Composable fun Modifier.seen(f: () -> Unit) = onMouse(f)
@Composable fun Modifier.wheel() = wheelVolume()
@Composable fun Modifier.twice(f: () -> Unit) = mouseTap({}, f)
@Composable fun VolumeOut(wide: Int) = VolumeStrip(wide)
@Composable fun RoundOut(icon: ImageVector, click: () -> Unit) = Round1(icon, size = 32, click = click)
