package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*

@OptIn(ExperimentalTestApi::class)
class Versao7Test : UiBase() {
    private fun back() { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }

    @Test fun `automobilismo mostra a proxima corrida, a TV e os podios`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Automobilismo"); ui.onNodeWithText("Automobilismo").performClick()
        see("Todas as categorias"); see("Melbourne"); see("Faltam 31 dias"); see("Classificação"); shot("80-automobilismo")
        until("todas") { vm.motor?.loading == false }; assertEquals("MotoGP fora do ar não derruba as outras", listOf("Fórmula 1", "Indy", "NASCAR"), vm.motor!!.seasons.map { it.series })
        assertEquals("Stock Car", vm.motor!!.shows.single().label); reach("Stock Car: etapa de Interlagos"); reach("Xangai"); shot("81-calendario"); reach("Verstappen"); shot("82-podios")
    }
    @Test fun `voltar numa categoria de canais leva ao comeco de canais`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Live) }; waitFocus("Em destaque")
        repeat(4) { key(Key.DirectionDown) }; val cat = focused(); assertNotEquals("Em destaque", cat); key(Key.DirectionRight); until("na lista") { focused().isNotEmpty() && focused() != cat }
        back(); assertEquals(Screen.Live, vm.stack.last()); waitFocus("Em destaque"); back(); until("inicio") { vm.stack.last() == Screen.Home }
    }
    @Test fun `menu de avisos liga esportes e mostra o exemplo`() {
        launch(); see("No ar agora"); vm.tastes.goals = 1; ui.runOnIdle { vm.tab(Screen.Sports) }; see("Preferências"); ui.onNodeWithText("Preferências").performClick()
        reach("Avisos durante os jogos"); ui.onNodeWithText("Avisos durante os jogos", useUnmergedTree = true).performClick(); see("Só os times que sigo"); see("Início, touchdown e field goal"); waitFocus("Só os times que sigo"); shot("83-avisos")
        ui.onNodeWithText("Início, touchdown e field goal", useUnmergedTree = true).performClick(); until("NFL desligada") { vm.tastes.alerts == setOf(Sport.SOCCER, Sport.NBA, Sport.F1, Sport.UFC) }
        reach("Ver um exemplo"); ui.onNodeWithText("Ver um exemplo", useUnmergedTree = true).performClick(); see("Exemplo de aviso"); shot("84-exemplo")
    }
    @Test fun `o que vira aviso em cada esporte`() {
        fun g(l: String, a: String, b: String, live: Boolean = true) = Game("1", l, "A", "B", listOf("A"), listOf("B"), 0, null, null, live, "", a, b, over = !live)
        assertEquals(Shout("A", "Gol"), Goals.news(g("Brasileirão", "0", "0"), g("Brasileirão", "1", "0")))
        assertEquals(Shout("B", "Touchdown"), Goals.news(g("NFL", "0", "0"), g("NFL", "0", "6"))); assertEquals(Shout("A", "Field goal"), Goals.news(g("NFL", "7", "0"), g("NFL", "10", "0"))); assertNull(Goals.news(g("NFL", "6", "0"), g("NFL", "7", "0")))
        assertNull(Goals.news(g("NBA", "10", "8"), g("NBA", "12", "8"))); assertEquals(Shout("B", "Fim de jogo"), Goals.news(g("NBA", "99", "100"), g("NBA", "99", "101", false)))
    }
    @Test fun `filme repetido na lista aparece uma vez e a outra versao fica na pagina`() {
        fun i(n: String, id: Long, y: Int = 2026) = Item(id = id, sourceId = 1, kind = Kind.MOVIE, rid = "$id", name = n, title = "Revenge", norm = "revenge", category = "Ação", year = y)
        assertEquals(listOf(2L, 3L), Titles.once(listOf(i("Revenge [L]", 1), i("Revenge", 2), i("Revenge", 3, 1990))).map { it.id })
        launch(); see("No ar agora"); val d = app.repo.dao; val m = runBlocking { d.byCategory(vm.ids(), Kind.MOVIE, "Lançamentos", 1).single() }
        runBlocking { d.addItems(listOf(m.copy(id = 0, rid = "9100", name = m.name + " [L]", added = 1900000000, ord = 9100))); assertEquals(1, d.recent(vm.ids(), Kind.MOVIE, 30).count { it.norm == m.norm }) }
        ui.runOnIdle { vm.open(Screen.Details(m)) }; see("Ver legendado"); shot("85-versoes"); ui.onNodeWithText("Ver legendado").performClick(); see("Ver dublado"); back(); until("inicio") { vm.stack.last() == Screen.Home }
    }
    @Test fun `categorias do guia e horario com fuso`() {
        assertEquals("Fórmula 1", Motorsport.kind("F1: GP do Brasil")); assertEquals("Stock Car", Motorsport.kind("Stock Car Pro Series")); assertEquals("Endurance", Motorsport.kind("24 Horas de Le Mans")); assertEquals(Motorsport.SPECIAL, Motorsport.kind("Auto Esporte"))
        assertNull(Motorsport.kind("Jornal da Band")); assertNull(Motorsport.kind("Rainha da Sucata")); assertEquals(Motorsport.offset("2027-03-07T08:00:00+0000"), Motorsport.offset("2027-03-07T15:00:00+07:00"))
        val b = Motorsport.bikes("""[{"id":"a","kind":"GP","test":false,"additional_name":"CATALONIA","country":"ES","circuit":{"name":"Barcelona"},"date_end":"2027-05-16T18:00:00+02:00","broadcasts":[]},{"id":"t","kind":"TEST","country":"ES","date_end":"2027-02-01T18:00:00+02:00"}]""", 0).single()
        assertEquals("Catalunha", b.name); assertFalse("sem horário divulgado", b.timed)
    }
}
