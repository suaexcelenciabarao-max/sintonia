package tv.sintonia.app

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*

/** Os efeitos de rádio e TV antiga no app da TV. */
@OptIn(ExperimentalTestApi::class)
class SintoniaTvTest : UiBase() {
    private fun canal() = runBlocking { app.repo.dao.item(vm.ids()[0], Kind.LIVE, "100")!! }
    private fun foto(n: String) = ui.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/$n.png")
    private fun some(t: String) = ui.onAllNodesWithText(t, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()

    @Test fun `inicio diz so destaques`() { launch(quiet = true); see("Destaques"); assertTrue(some("da semana")); shot("180-destaques") }

    @Test fun `canal abrindo mostra sintonizando e fora do ar mostra as barras`() {
        launch(quiet = true); see("Destaques"); val c = canal(); ui.runOnIdle { vm.watch(c) }; until("cheia") { vm.fullscreen }; see("SINTONIZANDO"); foto("181-sintonizando")
        ui.runOnIdle { vm.live.fail() }; until("fora do ar") { !some("FORA DO AR") }; ui.runOnIdle { vm.refuseHop() }; ui.mainClock.advanceTimeBy(600); see("OK tenta de novo"); foto("182-fora-do-ar")
        // O OK continua tentando de novo, como antes.
        key(androidx.compose.ui.input.key.Key.DirectionCenter); until("tentou") { vm.live.status != tv.sintonia.app.player.LivePlayer.Status.FAILED }; assertTrue(vm.fullscreen)
    }
    @Test fun `filme que nao abre mostra sinal perdido`() {
        launch(quiet = true); see("Destaques"); val m = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.MOVIE, "Lançamentos", 9) }[0]; runBlocking { vm.meta(m) }
        ui.runOnIdle { vm.playMovie(m, 0) }; see("SINTONIZANDO"); foto("183-filme"); until("falhou") { org.robolectric.shadows.ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS); !some("SINAL PERDIDO") }; ui.mainClock.advanceTimeBy(600); see("OK tenta de novo"); foto("184-filme-falhou")
    }
    @Test fun `timer desliga como tubo e um botao acorda`() {
        launch(quiet = true); see("Destaques"); ui.mainClock.autoAdvance = false; ui.runOnUiThread { vm.fallAsleep() }
        var n = 0; while (ui.onAllNodes(isRoot()).fetchSemanticsNodes().size < 2 && n++ < 40) { ui.mainClock.advanceTimeByFrame(); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        repeat(5) { ui.mainClock.advanceTimeBy(64); org.robolectric.shadows.ShadowLooper.idleMainLooper(); println("raizes ${ui.onAllNodes(isRoot()).fetchSemanticsNodes().size}"); foto("185-tubo-$it") }
        ui.mainClock.autoAdvance = true; see("Boa noite"); foto("187-dormiu"); assertTrue(vm.asleep); ui.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(androidx.compose.ui.input.key.Key.DirectionDown) }; until("acordou") { !vm.asleep }
    }
}
