package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.ranked

@OptIn(ExperimentalTestApi::class)
class Versao6Test : UiBase() {
    private fun back() { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    /** Voltar pode primeiro fechar a barra do canal; duas vezes bastam. */
    private fun leaveChannel(s: Screen) { back(); if (vm.stack.last() == Screen.Live) back(); until("voltou para $s") { vm.stack.last() == s && !vm.fullscreen } }

    @Test fun `voltar de um canal achado na pesquisa volta para a pesquisa`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Search) }; waitFocus("a")
        ui.onNode(hasSetTextAction()).performTextInput("sportv"); see("Canais"); walk("SporTV"); shot("70-busca-canal"); key(Key.DirectionCenter)
        until("canal") { vm.fullscreen && vm.stack.last() == Screen.Live && "SporTV" in vm.live.channel?.name.orEmpty() }
        leaveChannel(Screen.Search); see("sportv"); see("Canais"); until("mesmo canal em foco") { "SporTV" in focused() }
    }
    @Test fun `voltar de um canal aberto no inicio, em esportes e na pagina do jogo`() {
        launch(); see("No ar agora"); val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 1).single() }
        ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; leaveChannel(Screen.Home)
        ui.runOnIdle { vm.tab(Screen.Sports) }; see("Flamengo"); ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; leaveChannel(Screen.Sports)
        until("dia") { vm.agendas[0] != null }; val h = vm.agendas[0]!!.first { it.title == "Flamengo x Palmeiras" }; val page = Screen.Match(h)
        ui.runOnIdle { vm.open(page) }; see("Transmissão: SporTV"); see("Maracanã"); see("Arrascaeta"); shot("71-jogo"); ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; leaveChannel(page); back(); until("esportes") { vm.stack.last() == Screen.Sports }
        ui.runOnIdle { vm.tab(Screen.Live) }; see("Em destaque"); until("foco em canais") { focused().isNotEmpty() }; ui.runOnIdle { vm.fullscreen = true }; until("cheia") { vm.fullscreen }; back(); if (vm.fullscreen) back(); until("segue em canais") { vm.stack.last() == Screen.Live && !vm.fullscreen }
    }
    @Test fun `esportes troca de dia e mostra o canal de verdade`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Flamengo"); see("Canal Que Não Tenho"); shot("72-hoje")
        until("dia") { vm.agendas[0] != null }; assertEquals("SporTV HD", vm.agendas[0]!!.first { it.title == "Flamengo x Palmeiras" }.channel?.name)
        waitFocus("Flamengo"); key(Key.DirectionUp); key(Key.DirectionLeft); key(Key.DirectionCenter); see("Resultados de ontem"); see("Grêmio"); see("Encerrado"); shot("75-ontem")
        key(Key.DirectionRight, Key.DirectionCenter); see("Jogos de hoje"); key(Key.DirectionCenter); see("Jogos de amanhã"); see("Cruzeiro"); shot("76-amanha")
    }
    @Test fun `preferencias mudam a ordem e o gol aparece na tela`() {
        launch(); see("No ar agora"); vm.tastes.goals = 1; ui.runOnIdle { vm.follow("Flamengo") }; ui.runOnIdle { vm.tab(Screen.Sports) }; see("Flamengo"); until("placar") { vm.scores.values.any { it.home == "Flamengo" } }
        app.net.goals = 1; ui.runOnIdle { MainScope().launch { vm.refreshScores() } }
        until("aviso") { ui.onAllNodesWithContentDescription("Gol: Flamengo!").fetchSemanticsNodes().isNotEmpty() }; see("Flamengo 1 x 0 Palmeiras"); see("Assistir"); waitFocus("Fechar"); shot("73-gol"); ui.onAllNodes(isFocused()).onLast().performClick(); until("fechou") { vm.goal == null }
    }
    @Test fun `gols e preferencias`() {
        fun g(l: String, h: String, a: String, hs: String = "", x: String = "", fame: Int = 0) = Game("$l$h", l, h, a, listOf(h), listOf(a), 0, null, null, true, "", hs, x, fame = fame)
        assertEquals("A", Goals.between(g("Série B", "A", "B", "0", "0"), g("Série B", "A", "B", "1", "0"))); assertEquals("B", Goals.between(g("Série B", "A", "B", "1", "0"), g("Série B", "A", "B", "1", "1")))
        assertNull(Goals.between(g("Série B", "A", "B", "1", "0"), g("Série B", "A", "B", "0", "0"))); assertNull(Goals.between(g("NBA", "A", "B", "1", "0"), g("NBA", "A", "B", "3", "0")))
        val t = Tastes(app.prefs); val l = listOf(g("NBA", "Lakers", "Celtics"), g("Brasileirão", "Bahia", "Vitória"), g("Premier League", "Arsenal", "Chelsea"))
        assertEquals("NBA", t.day(l).last().league); t.teams = listOf("Vitória"); assertEquals("Bahia", t.day(l).first().home); t.order = listOf(Sport.NBA); assertEquals("NBA", t.day(l)[1].league)
        t.hidden = setOf(Sport.NBA); assertTrue(t.day(l).none { it.league == "NBA" })
        assertEquals("NBA de fora, futebol fica", 2, t.trim(l.map { Highlight(it.key, Topic.SPORT, it.title, it.league, 0, 1, emptyList(), null, game = it) }) { "x" }.size)
    }
    @Test fun `emissora vira canal da lista`() {
        fun c(n: String) = Item(sourceId = 1, kind = Kind.LIVE, rid = n, name = n, title = n, norm = Titles.norm(n), category = "x")
        val mine = listOf("ESPN FHD", "ESPN 4 HD", "SporTV", "SporTV 2 HD", "Globo SP", "Globo News", "Prime Video 1").map(::c)
        fun of(vararg t: String) = Agenda.channels(t.toList(), mine).map { it.name }
        assertEquals(listOf("ESPN 4 HD"), of("ESPN4")); assertEquals(listOf("SporTV"), of("SporTV")); assertEquals(listOf("Globo SP"), of("TV Globo")); assertEquals(listOf("Prime Video 1"), of("Amazon Prime")); assertEquals(emptyList<String>(), of("DAZN", "ESPN 3"))
        val more = listOf("GE TV FHD H265", "Caze TV HD", "Disney+ 1 FHD", "Disney Plus 2", "Disney Channel", "X Sports", "SporTV 1 FHD", "Amazon Prime Video HD", "TV Brasil").map(::c); fun got(t: String) = Agenda.channels(listOf(t), more).map { it.name }
        assertEquals(listOf("GE TV FHD H265"), got("GETV")); assertEquals(listOf("Caze TV HD"), got("CazéTV")); assertEquals("com dois canais numerados não há certeza", emptyList<String>(), got("Disney+")); assertEquals(listOf("Disney+ 1 FHD", "Disney Plus 2"), Agenda.slots(listOf("Disney+"), more).map { it.name }); assertEquals(listOf("X Sports"), got("Xsports")); assertEquals(listOf("SporTV 1 FHD"), got(" SporTV")); assertEquals(listOf("Amazon Prime Video HD"), got("Amazon Prime"))
        assertEquals(listOf("getv"), Agenda.pieces("GETV")); assertEquals(listOf("espn"), Agenda.pieces("ESPN 4")); assertTrue("prime" in Agenda.pieces("Amazon Prime"))
        assertEquals(1_766_500_200_000L, Agenda.time("2025-12-23T11:30:00-03:00"))
    }
    @Test fun `busca mistura filmes e series por relevancia, com a TV na frente`() {
        fun i(n: String, k: Int, r: String = "") = Item(sourceId = 1, kind = k, rid = n, name = n, title = n, norm = Titles.norm(n), category = "x", rating = r)
        val p = Programme(sourceId = 1, ch = "a", start = 0, stop = 1, title = "Batman")
        val l = ranked(listOf(Hit("Filmes", listOf(i("Batman Eterno", 1, "5.4"), i("O Menino Batman", 1, "9.0")), named = true), Hit("Passando na TV", emptyList(), listOf(i("Globo", 0) to p)), Hit("Séries", listOf(i("Batman", 2, "7.5"), i("Batman do Futuro", 2, "8.1")), named = true), Hit("Filmes: Ação", listOf(i("X", 1))), Hit("Séries: Ação", listOf(i("Y", 2)))), "batman")
        assertEquals(listOf("Passando na TV", "Filmes e séries", "Filmes e séries: Ação"), l.map { it.title })
        assertEquals(listOf("Batman", "Batman do Futuro", "Batman Eterno", "O Menino Batman"), l[1].items.map { it.title }); assertEquals(l.map { it.title }, ranked(l, "batman").map { it.title })
    }
    @Test fun `minha lista tira so do historico ou so dos favoritos`() {
        launch(); see("No ar agora"); val m = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.MOVIE, "Lançamentos", 1).single() }
        ui.runOnIdle { vm.see(m, "") }; vm.toggleFavorite(m); until("salvo") { runBlocking { app.repo.dao.isFavorite(m.sourceId, m.kind, m.rid) && app.repo.seen(vm.ids()).isNotEmpty() } }
        ui.runOnIdle { vm.tab(Screen.Mine) }; see("Filmes favoritos"); until("foco") { ui.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        ui.onAllNodes(isFocused()).onFirst().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); see("Tirar dos favoritos"); see("Apagar do histórico"); shot("74-minha-lista")
        waitFocus("Tirar dos favoritos"); key2(Key.DirectionDown); waitFocus("Apagar do histórico"); ui.onAllNodes(isFocused()).onLast().performClick()
        until("saiu do historico") { runBlocking { app.repo.seen(vm.ids()).isEmpty() } }; assertTrue(runBlocking { app.repo.dao.isFavorite(m.sourceId, m.kind, m.rid) })
    }
    private fun key2(k: Key) { ui.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }; ui.waitForIdle() }

    @Test fun `login sem servidor descobre o servidor`() {
        app.repo; val r = Repo(app, Db.open(app), okhttp3.OkHttpClient(), app.prefs, PlainVault, Tmdb(okhttp3.OkHttpClient(), { "" }), Espn(okhttp3.OkHttpClient(), app.server.url("/espn").toString()), home = app.server.url("/").toString(), agenda = Agenda(okhttp3.OkHttpClient(), app.server.url("/agenda").toString()))
        runBlocking { val id = r.addLogin("Minha", "a", "b", ""); assertEquals(SourceType.XTREAM, r.dao.source(id)!!.type); assertTrue(r.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 5).isNotEmpty()) }
    }
    @Test fun `seta para a direita em canais sempre entra na lista`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Live) }; waitFocus("Em destaque")
        repeat(4) { key(Key.DirectionDown); val cat = focused(); key(Key.DirectionRight); until("entrou na lista") { focused().isNotEmpty() && focused() != cat && vm.stack.last() == Screen.Live }; key(Key.DirectionLeft); waitFocus(cat) }
    }
    @Test fun `canal repetido em outra resolucao`() {
        fun c(n: String, id: Long) = Item(id = id, sourceId = 1, kind = Kind.LIVE, rid = n, name = n, title = n, norm = Titles.norm(n), category = "x")
        val all = listOf(c("ESPN 4K", 1), c("ESPN FHD", 2), c("ESPN SD", 3), c("ESPN HD", 4), c("ESPN 2 HD", 5), c("ESPN FHD", 6))
        assertEquals(listOf(6L, 4L, 1L, 3L), Rescue.twins(all[1], all).map { it.id })
    }
    @Test fun `canal que cai tenta outra resolucao e depois um parecido`() {
        launch(); see("No ar agora"); val d = app.repo.dao; val c = runBlocking { d.byCategory(vm.ids(), Kind.LIVE, "Esportes", 9) }.first { "SporTV" in it.name }
        runBlocking { d.addItems(listOf(c.copy(id = 0, rid = "9001", name = "SporTV FHD", title = "SporTV FHD", norm = Titles.norm("SporTV FHD")))) }
        ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen && vm.live.channel?.id == c.id }; ui.runOnIdle { vm.live.fail() }
        until("outra resolução") { vm.live.channel?.name == "SporTV FHD" }; ui.runOnIdle { vm.live.fail() }; see("está fora do ar"); see("Mudando para"); waitFocus("Mudar agora"); shot("77-canal-caiu")
        val to = vm.hop!!.to; ui.onAllNodes(isFocused()).onLast().performClick(); until("parecido") { vm.live.channel?.id == to.id && vm.hop == null }; assertTrue(vm.fullscreen)
    }
    @Test fun `apagar um canal do historico`() {
        launch(); see("No ar agora"); val l = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 3) }
        ui.runOnIdle { l.forEach { vm.see(it, "") } }; until("visto") { runBlocking { app.repo.seen(vm.ids()).size == l.size } }; vm.dropChannel(l[0]); until("um a menos") { runBlocking { app.repo.seen(vm.ids()).map { it.first.id }.toSet() == l.drop(1).map { it.id }.toSet() } }
    }
}
