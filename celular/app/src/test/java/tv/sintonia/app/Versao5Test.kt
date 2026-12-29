package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.*

class Versao5Test : UiBase() {
    @Test fun `letras da tela buscam e completam com parecidos`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Search) }; waitFocus("a"); see("Populares agora"); shot("50-busca")
        key(Key.DirectionCenter); until("letra") { "a" in ui.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().joinToString { it.config.toString() } }
        ui.onNode(hasSetTextAction()).performTextClearance(); ui.onNode(hasSetTextAction()).performTextInput("vento sul"); see("Filmes"); see("Passando na TV"); reach("Parecidos com Vento Sul"); shot("51-busca-parecidos")
    }
    @Test fun `resultado que comeca com o texto vem antes`() {
        fun i(n: String, k: Int) = Item(sourceId = 1, kind = k, rid = n, name = n, title = n, norm = Titles.norm(n), category = "x")
        val l = ranked(listOf(Hit("Canais", listOf(i("Canal do Batman", 0)), named = true), Hit("Filmes: Terror", listOf(i("X", 1))), Hit("Filmes", listOf(i("Batman", 1)), named = true)), "bat")
        assertEquals(listOf("Filmes e séries", "Canais", "Filmes: Terror"), l.map { it.title }); assertEquals("ESPN 2", plainName("ESPN 2 FHD")); assertEquals("FHD", qualityOf("ESPN 2 FHD")); assertNull(qualityOf("SBT"))
    }
    @Test fun `segurar OK tira de continuar assistindo`() {
        launch(); see("No ar agora"); val m = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.MOVIE, "Lançamentos", 3) }
        runBlocking { m.take(2).forEachIndexed { n, i -> app.repo.saveProgress(Progress(i.sourceId, "m:${i.rid}", i.kind, i.rid, 0, 0, 600_000, 7_740_000, n + 1L)) } }
        ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes"); see("Continuar assistindo"); key(Key.DirectionDown); waitFocus("Faltam"); val gone = focused().substringBefore('|')
        ui.onNode(isFocused()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); see("Tirar de Continuar assistindo"); waitFocus("Tirar de"); ui.onAllNodes(isFocused()).onLast().performClick()
        until("saiu") { runBlocking { app.repo.continueWatching(vm.ids()) }.size == 1 }; until("foco segue") { "Faltam" in focused() }; assertTrue(gone.isNotEmpty())
    }
    @Test fun `barra do canal abre em duas etapas e some inteira`() {
        launch(); see("No ar agora"); val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 1).single() }
        ui.runOnIdle { vm.watch(c) }; until("cheia") { vm.fullscreen && focused().isEmpty() }
        key(Key.DirectionDown); waitFocus("Guia de TV"); see("Parecidos com este canal"); assertTrue(ui.onAllNodesWithText("SporTV HD").fetchSemanticsNodes().isEmpty()); shot("52-barra-1")
        key(Key.DirectionDown); until("segunda fileira") { focused().isNotEmpty() && "Guia de TV" !in focused() }; shot("53-barra-2")
        key(Key.DirectionUp); waitFocus("Guia de TV")
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; until("tudo some") { focused().isEmpty() && ui.onAllNodesWithText("Parecidos com este canal").fetchSemanticsNodes().isEmpty() && ui.onAllNodesWithText("Guia de TV").fetchSemanticsNodes().isEmpty() }
    }
    @Test fun `em canais o nome no topo e o do video`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Live) }; waitFocus("Em destaque"); until("canal") { vm.live.channel != null }
        val c = vm.live.channel!!; see(c.name); see("Assistir em tela cheia"); assertTrue("texto de outro programa", ui.onAllNodesWithText("Ver a página do jogo").fetchSemanticsNodes().isEmpty()); shot("54-canais")
        key(Key.DirectionRight); walk("Hawks x Pistons"); see("Ver a página do jogo"); shot("54b-canais-jogo"); walk("Em destaque", Key.DirectionLeft); key(Key.DirectionCenter); until("tela cheia") { vm.fullscreen }
    }
    @Test fun `esportes filtra e mostra contagem regressiva`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Jogos de hoje"); see("Flamengo"); shot("55-esportes"); reach("Contagem regressiva"); shot("56-contagem")
        ui.runOnIdle { vm.tab(Screen.Home); vm.tab(Screen.Sports) }; see("Flamengo"); walk("Todos", Key.DirectionUp); walk("NFL"); until("sem futebol") { ui.onAllNodesWithText("Flamengo").fetchSemanticsNodes().isEmpty() }; reach("Minnesota Vikings"); shot("57-nfl")
    }
    @Test fun `configuracoes tem secoes e assinatura`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Settings) }; waitFocus("Listas"); see("Lista de teste"); shot("58-config")
        walk("Sobre", Key.DirectionDown); reach("Feito por B@rão"); shot("60-sobre")
        key(Key.DirectionRight); assertNotEquals("Sobre", focused()); key(Key.DirectionLeft); waitFocus("Sobre")
    }
    @Test fun `no inicio descer passa por todas as fileiras`() { launch(); see("No ar agora"); waitFocus("Hawks x Pistons"); key(Key.DirectionDown); key(Key.DirectionDown); until("cartao grande") { ui.onAllNodesWithText("Para assistir hoje").fetchSemanticsNodes().isNotEmpty() && "Hawks" !in focused() && "AO VIVO" !in focused() && !Regex("^\\d+\\|").containsMatchIn(focused()) }; shot("62-inicio-cresce"); val one = focused(); key(Key.DirectionRight); ui.mainClock.advanceTimeBy(1500); assertNotEquals(one, focused()); key(Key.DirectionLeft); ui.mainClock.advanceTimeBy(1500); assertEquals(one, focused()) }
    @Test fun `cartao que cresce`() { launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes"); reach("Escolhidos para você"); shot("61-cresce") }
    @Test fun `legenda e lida e segue a fala`() {
        val l = Subtitles.parse("1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Oi</i>\r\n\r\n2\n00:00:03.000 --> 00:00:04.000\nTudo bem?\n\nestragado\n")
        assertEquals(listOf("Oi", "Tudo bem?"), l.map { it.text }); assertEquals("Oi", Subtitles.at(l, 1_200)); assertEquals("", Subtitles.at(l, 2_700)); assertEquals("Português (Brasil)", Subtitles.language("pob"))
        assertEquals(SubStyle(2, 1, true, 2, 3, 80), SubStyle.of("2,1,1,2,3,80", 1))
    }
}
