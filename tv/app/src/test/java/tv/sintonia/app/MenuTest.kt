package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import org.junit.Assert.*
import org.junit.Test

/** Do menu lateral, a seta para a direita sempre leva ao conteúdo da aba. */
class MenuTest : UiBase() {
    private val tabs = listOf("Pesquisar", "Início", "Canais de TV", "Esportes", "Filmes", "Séries", "Minha lista", "Configurações")
    private fun inMenu() = focused().let { f -> tabs.any { it == f } }
    private fun leave(s: Screen, loaded: String, down: Int = 0) {
        ui.runOnIdle { vm.tab(s) }; see(loaded); until("foco no conteúdo") { focused().isNotEmpty() && !inMenu() }
        repeat(down) { key(Key.DirectionDown) }
        repeat(14) { if (!inMenu()) key(Key.DirectionLeft) }; assertTrue("$s: menu, foco em '${focused()}'", inMenu()); Thread.sleep(300)
        val trail = ArrayList<String>()
        repeat(4) { key(Key.DirectionRight); Thread.sleep(150); ui.mainClock.advanceTimeBy(300); trail += focused() }
        assertFalse("$s ($down): presa no menu em '${focused()}'", inMenu()); assertTrue("$s ($down): foco perdido; ultimo=$trail tela=${ui.onAllNodes(androidx.compose.ui.test.isFocused(), true).fetchSemanticsNodes().map { it.boundsInRoot }}", ui.onAllNodes(androidx.compose.ui.test.isFocused(), true).fetchSemanticsNodes().isNotEmpty())
    }
    @Test fun `inicio`() { launch(); see("No ar agora"); leave(Screen.Home, "Destaques"); leave(Screen.Home, "Destaques", 2) }
    @Test fun `inicio com fileiras em movimento`() { launch(roam = true); see("No ar agora"); leave(Screen.Home, "Destaques", 1) }
    @Test fun `filmes e series`() { launch(); see("No ar agora"); leave(Screen.Movies, "Ver detalhes"); leave(Screen.Series, "Ver detalhes") }
    @Test fun `demais abas`() { launch(); see("No ar agora"); leave(Screen.Live, "Em destaque"); leave(Screen.Sports, "Flamengo"); leave(Screen.Settings, "Lista de teste") }
}
