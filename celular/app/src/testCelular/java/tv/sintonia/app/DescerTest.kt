package tv.sintonia.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

/** O vídeo desce para a barrinha acompanhando o dedo. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class DescerTest : UiBase() {
    private fun canal() = runBlocking { val ids = app.repo.dao.enabledIds(); app.repo.dao.categories(ids, Kind.LIVE).flatMap { app.repo.dao.byCategory(ids, Kind.LIVE, it.category, 9) }.first() }
    private fun dedo(vararg part: Float, solta: Boolean = true) { ui.onRoot().performTouchInput { down(Offset(centerX, height * .15f)); part.forEach { p -> repeat(10) { advanceEventTime(30); moveBy(Offset(0f, height * p / 10)) } }; if (solta) { advanceEventTime(300); up() } } }
    private fun video() = ui.onNodeWithContentDescription("Vídeo. Toque para ver os controles")
    @Test fun `acompanha o dedo e volta se a pessoa desistir`() { launch(quiet = true); see("No ar agora"); val c = canal(); ui.runOnIdle { vm.watch(c) }; until("aberto") { vm.fullscreen }; see("A seguir"); val y0 = video().fetchSemanticsNode().boundsInRoot
        dedo(.4f, solta = false); until("no caminho") { vm.sliding && video().fetchSemanticsNode().boundsInRoot.let { it.top > y0.top + 200 && it.width < y0.width * .8f } }; assertFalse("ainda não trocou", vm.mini); assertEquals("o canal segue", c.id, vm.live.channel?.id); see("Início"); shot("c40-descendo")
        ui.onRoot().performTouchInput { repeat(10) { advanceEventTime(30); moveBy(Offset(0f, -height * .035f)) }; advanceEventTime(300); up() }; until("voltou") { !vm.sliding }; assertTrue(vm.fullscreen); assertFalse(vm.mini); assertEquals(c.id, vm.live.channel?.id); assertEquals(y0, video().fetchSemanticsNode().boundsInRoot) }
    @Test fun `solto embaixo vira barrinha, e o toque nela traz de volta`() { launch(quiet = true); see("No ar agora"); val c = canal(); ui.runOnIdle { vm.watch(c) }; until("aberto") { vm.fullscreen }; see("A seguir"); val antes = vm.stack.size; dedo(.45f); until("barrinha") { vm.mini && !vm.sliding }; assertEquals(c.id, vm.live.channel?.id); assertTrue(vm.stack.size < antes || !vm.fullscreen); see("Início"); shot("c41-barrinha")
        ui.onAllNodes(hasClickAction() and hasAnyDescendant(hasContentDescription("Fechar"))).onFirst().performTouchInput { click(Offset(width * .4f, height * .5f)) }; until("cresceu") { vm.fullscreen && !vm.sliding }; assertFalse(vm.mini); assertEquals(c.id, vm.live.channel?.id); see("A seguir") }
    @Test fun `arrastar para o lado leva ao proximo canal`() { launch(quiet = true); see("No ar agora"); val c = canal(); ui.runOnIdle { vm.watch(c) }; until("aberto") { vm.fullscreen }; see("A seguir"); Thread.sleep(300)
        ui.onRoot().performTouchInput { down(Offset(width * .8f, height * .15f)); repeat(10) { advanceEventTime(20); moveBy(Offset(-width * .05f, 0f)) }; up() }; until("outro canal") { vm.live.channel != null && vm.live.channel?.id != c.id }; assertTrue(vm.fullscreen); assertFalse(vm.sliding) }
}
