package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*

/** O que entrou na 0.9.2. */
@OptIn(ExperimentalTestApi::class)
class Versao92Test : UiBase() {
    private fun canal(n: String) = runBlocking { app.repo.dao.categories(vm.ids(), Kind.LIVE).flatMap { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, it.category, 99) }.first { it.name == "$n HD" } }
    private fun abre(n: String): Item { val c = canal(n); ui.runOnIdle { vm.watch(c) }; until("tela cheia") { vm.fullscreen && vm.live.player != null }; return c }

    @Test fun `pagina do jogo tem um so procurar`() {
        launch(); see("No ar agora"); until("jogos") { vm.highlights.any { it.game?.pair == true } }; val h = vm.highlights.first { it.game?.pair == true }
        ui.runOnIdle { vm.open(Screen.Match(h.copy(channel = null, maybe = listOf(canal("ESPN"), canal("SBT"))))) }; see("Procurar canal"); assertEquals(1, ui.onAllNodesWithText("Procurar", substring = true).fetchSemanticsNodes().size); shot("92-jogo-acoes")
        ui.onAllNodesWithText("Procurar canal").onFirst().performClick(); see("Procurar na sua lista"); ui.onAllNodesWithText(h.game!!.home).onLast().performClick(); until("busca") { vm.stack.last() == Screen.Search }
    }
    @Test fun `o jogo diz onde passa mesmo sem o canal na lista`() {
        launch(); see("No ar agora"); until("jogos") { vm.highlights.any { it.game?.pair == true } }; val h = vm.highlights.first { it.game?.pair == true }.let { it.copy(channel = null, maybe = emptyList(), slots = emptyList(), game = it.game!!.copy(tv = listOf("ESPN 4", "Disney+"), over = false)) }
        ui.runOnIdle { vm.open(Screen.Match(h)) }; see("Transmissão: ESPN 4, Disney+"); see("Não achei esse canal na sua lista."); shot("93-onde-passa"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Jogos de hoje"); shot("93-esportes")
    }
    @Test fun `falar preenche a busca e a multitela`() {
        ouvinte(app); launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Search) }; see("Falar"); ui.onAllNodesWithText("Falar").onFirst().performClick(); ui.waitForIdle(); scenario!!.onActivity { disse(it, "sbt") }; see("SBT HD")
        ui.runOnIdle { vm.open(Screen.Multi) }; see("Adicionar canal"); ui.onAllNodesWithText("Adicionar canal").onFirst().performClick(); see("Escolha o canal"); ui.onAllNodesWithText("Falar").onFirst().performClick(); ui.waitForIdle(); scenario!!.onActivity { disse(it, "sbt") }
        until("só o achado") { ui.onAllNodesWithText("restantes", substring = true).fetchSemanticsNodes().size == 1 && ui.onAllNodesWithText("ESPN", substring = true).fetchSemanticsNodes().isEmpty() }; shot("92-multitela-voz")
    }
    @Test fun `sem servico de voz o botao explica`() { launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Search) }; see("Falar"); ui.onAllNodesWithText("Falar").onFirst().performClick(); until("explicou") { vm.message?.startsWith("Falta o serviço de voz") == true } }

    @Test fun `multitela busca o canal pelo nome`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.open(Screen.Multi) }; see("Adicionar canal"); ui.onAllNodesWithText("Adicionar canal").onFirst().performClick(); see("Escolha o canal")
        ui.onNode(hasSetTextAction()).performTextInput("s b t"); until("só o achado") { ui.onAllNodesWithText("restantes", substring = true).fetchSemanticsNodes().size == 1 && ui.onAllNodesWithText("ESPN", substring = true).fetchSemanticsNodes().isEmpty() }; shot("92-multitela-busca")
        ui.onNode(hasSetTextAction()).performTextInput("zzqq"); see("Nenhum canal encontrado")
    }
    @Test fun `janelinha e multitela vem logo depois de favoritar`() {
        launch(); see("No ar agora"); abre("Globo SP"); Thread.sleep(300); key(Key.DirectionDown); waitFocus("Guia de TV"); shot("130-barra")
        for (t in listOf("Favorit", "Janelinha", "Multitela", "Pausar", "Voltar no tempo", "Gravar", "Canal anterior", "Dormir", "Áudio", "Imagem", "Histórico")) { key(Key.DirectionRight); waitFocus(t) }
    }
    @Test fun `no jogo a seta para cima abre as estatisticas e voltar devolve a tela cheia`() {
        launch(); see("No ar agora"); val c = abre("SporTV"); see("Estatísticas:"); see("Flamengo x Palmeiras"); shot("131-aviso"); key(Key.DirectionUp)
        until("pagina do jogo") { (vm.stack.last() as? Screen.Match)?.h?.title == "Flamengo x Palmeiras" }; see("Arrascaeta"); assertTrue(vm.mini); assertEquals(c.id, vm.live.channel?.id); shot("132-estatisticas")
        ui.runOnIdle { vm.back() }; until("tela cheia") { vm.stack.last() == Screen.Live && vm.fullscreen && !vm.mini }; assertEquals(c.id, vm.live.channel?.id); assertNotNull(vm.live.player)
        ui.runOnIdle { vm.back() }; until("inicio") { vm.stack.last() == Screen.Home }; assertFalse(vm.mini)
    }
    @Test fun `o guia tambem diz qual e o jogo`() {
        launch(); see("No ar agora"); abre("ESPN"); see("Estatísticas:"); key(Key.DirectionUp); until("NBA") { (vm.stack.last() as? Screen.Match)?.h?.game?.league == "NBA" }
    }
    @Test fun `sem jogo a seta para cima continua abrindo o guia`() {
        launch(); see("No ar agora"); val c = abre("CNN Brasil"); until("agenda") { vm.allGames.isNotEmpty() }; Thread.sleep(300); assertNull(runBlocking { vm.gameOn(c, vm.guide(c).firstOrNull()) }); key(Key.DirectionUp); Thread.sleep(300); ui.waitForIdle(); assertEquals(Screen.Live, vm.stack.last()); assertFalse(vm.mini)
    }
    @Test fun `de fabrica tudo toca sozinho e as fileiras ficam paradas`() {
        launch(factory = true); see("Destaques"); assertTrue(vm.homePreview); assertTrue(vm.trailers); assertTrue(vm.previews); assertTrue(vm.autoTrailer); assertTrue(vm.loudTrailer); assertEquals(2, vm.tastes.goals); assertFalse(vm.roam)
        see("No ar agora"); until("o canal em foco começa sozinho no Início") { org.robolectric.shadows.ShadowLooper.idleMainLooper(); if (vm.live.channel == null) key(Key.DirectionDown); Thread.sleep(100); ui.mainClock.advanceTimeBy(1_000); vm.live.channel != null }; assertEquals(Screen.Home, vm.stack.last())
    }
    @Test fun `na duvida nenhum jogo e escolhido`() {
        val t = 1_800_000_000_000L; val m = 60_000L
        fun c(n: String, cat: String = "x") = Item(id = n.hashCode().toLong(), sourceId = 1, kind = Kind.LIVE, rid = n, name = n, title = n, norm = Titles.norm(n), category = cat)
        fun g(a: String, b: String, start: Long, ch: Item?, over: Boolean = false, path: String = "p") = Highlight("$a$b", Topic.SPORT, "$a x $b", "Brasileirão", start, start + 120 * m, emptyList(), ch, game = Game("$a$b", "Brasileirão", a, b, listOf(a), listOf(b), start, null, null, true, path, over = over, tv = listOf("x")))
        fun p(title: String, start: Long, min: Int = 150) = Programme(sourceId = 1, ch = "a", start = start, stop = start + min * m, title = title)
        val tv = c("SporTV FHD"); val a = g("Flamengo", "Palmeiras", t - 40 * m, c("SporTV HD")); val b = g("Bahia", "Vitória", t - 30 * m, c("SporTV"))
        fun on(ch: Item, pr: Programme?, vararg l: Highlight) = Highlights.gameOn(ch, pr, l.toList(), t)?.title
        assertEquals("outra qualidade do mesmo canal", a.title, on(tv, null, a)); assertNull("dois jogos possíveis", on(tv, null, a, b)); assertEquals("o guia desempata", b.title, on(tv, p("Bahia x Vitória", t - 40 * m), a, b))
        assertNull("o guia fala de outro jogo", on(tv, p("Santos x Grêmio", t - 40 * m), a)); assertEquals("nome abreviado de um lado", a.title, on(tv, p("Flamengo x Pal", t - 40 * m), a))
        assertNull("programa depois do jogo", on(tv, p("Mesa Redonda", t - 5 * m), a)); assertNull("reprise", on(tv, p("Flamengo x Palmeiras", t - 5 * m), a)); assertNull("outro canal", on(c("ESPN"), null, a)); assertNull("encerrado", on(tv, null, g("Flamengo", "Palmeiras", t - 120 * m, tv, true)))
        val globo = c("Globo SP"); val d = g("Flamengo", "Palmeiras", t - 40 * m, globo); assertNull("novela na emissora do jogo", on(globo, p("Novela das Oito", t - 40 * m), d)); assertEquals(d.title, on(globo, p("Futebol", t - 40 * m), d))
        assertNull("sem página própria", on(tv, null, g("Flamengo", "Palmeiras", t, tv, path = ""))); assertNull("ainda falta muito", on(tv, null, g("Flamengo", "Palmeiras", t + 90 * m, tv)))
    }
}

/** Um aparelho com serviço de voz: apertar "Falar" devolve o que foi dito. */
internal fun ouvinte(app: android.app.Application) { val n = android.content.ComponentName("voz", "voz.Tela"); val p = org.robolectric.Shadows.shadowOf(app.packageManager); p.addActivityIfNotPresent(n)
    p.addIntentFilterForActivity(n, android.content.IntentFilter(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply { addCategory(android.content.Intent.CATEGORY_DEFAULT) }) }
internal fun disse(a: android.app.Activity, t: String) { val s = org.robolectric.Shadows.shadowOf(a); val i = generateSequence { s.nextStartedActivityForResult }.last().intent; org.junit.Assert.assertEquals(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH, i.action)
    s.receiveResult(i, android.app.Activity.RESULT_OK, android.content.Intent().putStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS, arrayListOf(t))) }
