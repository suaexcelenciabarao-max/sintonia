package tv.sintonia.app

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

/** Os quadros do celular: sobem, fazem o que dizem, fecham; e o aviso de placar bem no meio. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class MenusTest : UiBase() {
    private val d get() = app.repo.dao
    private fun canal(n: String) = runBlocking { val ids = d.enabledIds(); d.categories(ids, Kind.LIVE).flatMap { d.byCategory(ids, Kind.LIVE, it.category, 99) }.first { it.name.startsWith(n) } }
    private fun filme() = runBlocking { val ids = d.enabledIds(); d.categories(ids, Kind.MOVIE).flatMap { d.byCategory(ids, Kind.MOVIE, it.category, 99) }.first() }
    private fun quadro(n: String) { Thread.sleep(500); ui.waitForIdle(); ui.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/$n.png") }
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasContentDescription(t) or hasAnyDescendant(hasText(t)))).onLast().performClick(); ui.waitForIdle() }
    private fun raizes() = ui.onAllNodes(isRoot()).fetchSemanticsNodes().size
    private fun tem(t: String) = ui.onAllNodesWithText(t, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun `favoritos e grupos`() {
        launch(); see("No ar agora"); val c = canal("ESPN"); ui.runOnIdle { vm.newGroup("Futebol"); vm.newGroup("Domingo") }; until("grupos") { runBlocking { d.groups().size == 2 } }
        ui.runOnIdle { vm.favAsk = c }; see("Favoritos e grupos"); quadro("m01-favoritos"); toca("Futebol"); until("entrou no grupo") { runBlocking { d.groupsOf(c.sourceId, c.kind, c.rid).isNotEmpty() } }; quadro("m02-grupo"); assertNotNull("continua aberto", vm.favAsk)
        toca("Novo grupo"); see("Criar grupo"); quadro("m03-nome"); toca("Voltar"); see("Favoritos e grupos"); toca("Pronto"); until("fechou") { vm.favAsk == null }
        ui.runOnIdle { vm.favAsk = c }; see("Favoritos e grupos"); ui.onAllNodes(isRoot()).onLast().performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, height * .05f)) }; until("tocar fora fecha") { vm.favAsk == null }
        ui.runOnIdle { vm.favAsk = c }; see("Favoritos e grupos"); ui.onAllNodesWithText("Favoritos e grupos", useUnmergedTree = true).onFirst().performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(0f, 900f), 250) }; until("puxar fecha") { vm.favAsk == null }
    }
    @Test fun `menu do filme`() {
        launch(); see("No ar agora"); val f = filme(); ui.runOnIdle { vm.open(Screen.Details(f)) }; see("Baixar"); val n = raizes(); toca("Mais"); see("Marcar como assistido"); assertEquals(n + 1, raizes()); quadro("m04-filme")
        toca("Marcar como assistido"); until("fechou") { raizes() == n }; toca("Mais"); see("Marcar como não assistido"); toca("Colocar em um grupo"); see("Favoritos e grupos"); quadro("m05-filme-grupo")
    }
    @Test fun `opcoes do canal e timer`() {
        launch(); see("No ar agora"); val c = canal("ESPN"); ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; ui.waitForIdle(); toca("Mais opções"); see("Multitela"); shot("m06-opcoes")
        toca("Favoritar"); until("favorito") { runBlocking { d.isFavorite(c.sourceId, c.kind, c.rid) } }; see("Favorito"); toca("Áudio e legendas"); see("Sem legenda"); shot("m07-audio"); toca("Fechar")
        toca("Mais opções"); see("Multitela"); toca("Timer"); see("Em 30 minutos"); quadro("m08-timer"); toca("Em 30 minutos"); until("marcou") { vm.sleepAt != null }
        toca("Mais opções"); see("Multitela"); toca("Gravar"); see("30 minutos"); quadro("m09-gravar")
    }
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun `opcoes deitado`() {
        launch(); reach("No ar agora"); val c = canal("ESPN"); ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; ui.waitForIdle(); ui.runOnIdle { vm.favAsk = c }; see("Favoritos e grupos"); quadro("m10-deitado")
        ui.runOnIdle { vm.favAsk = null }; ui.waitForIdle(); ui.runOnIdle { vm.goal = gol(c) }; until("aviso") { desc("Gol: Flamengo!") }; quadro("m11-aviso-deitado")
    }
    private fun gol(c: Item?) = Goal("t${System.nanoTime()}", "Flamengo", "Flamengo 2 x 1 Atlético Mineiro", "Brasileirão", null, c, "Gol", Sport.SOCCER, "e02020" to "202020")
    private fun desc(t: String) = ui.onAllNodesWithContentDescription(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    @Test fun `aviso de placar fica no meio e sai`() {
        launch(); see("No ar agora"); val c = canal("ESPN"); ui.runOnIdle { vm.goal = gol(c) }; until("aviso") { desc("Gol: Flamengo!") }; quadro("m12-gol")
        val all = ui.onAllNodes(isRoot()).onLast().fetchSemanticsNode().boundsInRoot; val bt = ui.onAllNodes(hasClickAction() and hasAnyDescendant(hasText("Assistir em", substring = true)) or (hasClickAction() and hasText("Assistir em", substring = true))).onLast().fetchSemanticsNode().boundsInRoot
        assertEquals("folga igual dos dois lados", bt.left, all.width - bt.right, 2f)
        toca("Fechar"); until("fechou") { vm.goal == null }
        ui.runOnIdle { vm.goal = Goal("nba", "Seu time", "Seu time 112 x 104 Visitante", "NBA", null, null, "Fim de jogo", Sport.NBA) }; until("nba") { desc("Fim de jogo: Seu time!") }; quadro("m13-nba")
        ui.onAllNodes(isRoot()).onLast().performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, height * .8f)) }; until("tocar fora fecha") { vm.goal == null }
        ui.runOnIdle { vm.goal = Goal("inv", "Lakers x Celtics", "O jogo começou agora", "NBA", null, c, "Bola ao alto", Sport.NBA) }; until("começo") { desc("Bola ao alto") }; quadro("m14-comeco"); ui.runOnIdle { vm.goal = null }; ui.waitForIdle()
        ui.runOnIdle { vm.goal = gol(c) }; until("aviso") { desc("Gol: Flamengo!") }; toca("Assistir em ESPN"); until("abriu o canal") { vm.fullscreen && vm.goal == null }
    }
}
