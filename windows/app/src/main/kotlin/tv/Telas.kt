@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import tv.sintonia.janela.Back
import tv.sintonia.janela.Hand

private val pics = HashMap<String, Painter>()
@Composable fun painterResource(path: String): Painter = remember(path) { pics.getOrPut(path) { BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(Thread.currentThread().contextClassLoader.getResourceAsStream(path)!!.readBytes()).toComposeImageBitmap(), filterQuality = androidx.compose.ui.graphics.FilterQuality.High) } }

private val LocalDim = staticCompositionLocalOf<MutableState<Float>?> { null }
/** Quanto a tela de trás escurece com este quadro aberto. */
@Composable fun Dim(v: Float) { val d = LocalDim.current; SideEffect { d?.value = v } }
/** Um quadro por cima da tela. Esc, o botão de voltar do mouse e um clique fora fecham. */
@Composable fun Dialog(close: () -> Unit, properties: DialogProperties = DialogProperties(), content: @Composable () -> Unit) { val dim = remember { mutableStateOf(.6f) }
    androidx.compose.ui.window.Dialog(close, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = true, usePlatformDefaultWidth = false, usePlatformInsets = false, scrimColor = Color.Black.copy(alpha = dim.value))) { tv.sintonia.janela.Arrows.Here();
        Back.Handle(true, close); CompositionLocalProvider(LocalDim provides dim) { content() } } }

/** Uma fileira que também anda com o mouse: pelas setas nas pontas ou clicando e arrastando. */
@Composable fun LazyRow(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), contentPadding: PaddingValues = PaddingValues(0.dp), horizontalArrangement: Arrangement.Horizontal = Arrangement.Start, verticalAlignment: Alignment.Vertical = Alignment.Top, userScrollEnabled: Boolean = true, content: LazyListScope.() -> Unit) { val work = rememberCoroutineScope()
    val left = contentPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
    Sides(state.canScrollBackward, state.canScrollForward, if (left > 60.dp) left - 20.dp else 0.dp, contentPadding.calculateBottomPadding(), { work.launch { state.turn(it) } }, { Rolled.now(state) }) {
        androidx.compose.foundation.lazy.LazyRow(modifier.dragged(state), state, contentPadding, false, horizontalArrangement, verticalAlignment, userScrollEnabled = userScrollEnabled, content = content) }
}

/** O vídeo de um player, no tamanho escolhido. Só a imagem cresce: a legenda fica no lugar. */
@Composable fun Picture(p: Player?, fit: Fit = Fit.ORIGINAL, back: Color = Color(0xFF0B0D12), modifier: Modifier = Modifier, /** cobre a área toda, cortando a sobra */ cover: Boolean = false) { val x = p as? ExoPlayer; val where = tv.sintonia.janela.LocalWhere.current
    Canvas(modifier.fillMaxSize().clipToBounds()) { drawRect(back); if (x == null) return@Canvas; x.frames; val f = x.frame ?: return@Canvas; tv.sintonia.janela.Meter.draw(where.toString(), f)
        val (w, h) = fit.size(size.width.toInt(), size.height.toInt(), x.shape).let { (a, b) -> if (!cover || a == 0 || b == 0) a to b else maxOf(size.width / a, size.height / b).let { k -> Math.round(a * k) to Math.round(b * k) } }; val l = (size.width - w) / 2f; val t = (size.height - h) / 2f
        drawIntoCanvas { it.nativeCanvas.drawImageRect(f, Rect.makeWH(f.width.toFloat(), f.height.toFloat()), Rect.makeXYWH(l, t, w.toFloat(), h.toFloat()), FilterMipmap(FilterMode.LINEAR, if (w < f.width * .6f) MipmapMode.LINEAR else MipmapMode.NONE), null, true) } } }
