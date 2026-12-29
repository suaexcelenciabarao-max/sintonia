package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.*

/** O que entrou na 0.10.0: grupos de favoritos, perfis e o perfil infantil. */
@OptIn(ExperimentalTestApi::class)
class Versao10Test : UiBase() {
    private val d get() = app.repo.dao
    private fun ids() = runBlocking { d.enabledIds() }
    private fun canal(n: String) = runBlocking { d.categories(ids(), Kind.LIVE).flatMap { d.byCategory(ids(), Kind.LIVE, it.category, 99) }.first { it.name == "$n HD" } }
    private fun filme(cat: String, n: String) = runBlocking { d.byCategory(ids(), Kind.MOVIE, cat, 99).first { it.title.startsWith(n) } }
    private fun favs(g: Long = 0) = runBlocking { d.favorites(ids(), Kind.LIVE, g).map { it.name.removeSuffix(" HD") } }
    private fun longo() { ui.onAllNodes(isFocused()).onLast().performSemanticsAction(SemanticsActions.OnLongClick); ui.waitForIdle() }
    private fun ok() { ui.onAllNodes(isFocused()).onLast().performClick(); ui.waitForIdle() }
    private fun janela(k: Key) { ui.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }; ui.waitForIdle() }
    private fun pin(p: String) { p.forEach { c -> ui.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key(android.view.KeyEvent.KEYCODE_0 + (c - '0'))) }; ui.waitForIdle() } }
    private fun fav(vararg n: String) { n.forEach { x -> val c = canal(x); ui.runOnIdle { vm.toggleFavorite(c) }; until("favorito $x") { x in favs() } } }
    private fun crianca(min: Int = 0): Profile { var p: Profile? = null; vm.parents.set("1234"); ui.runOnIdle { vm.saveProfile(Profile(name = "Lia", color = 3, icon = "pata", kids = true, minutes = min)) { p = it } }; until("perfil") { p != null }; return p!! }
    private fun entra(p: Profile) { ui.runOnIdle { vm.enter(p) }; until("perfil ${p.name}") { vm.me.id == p.id } }

    @Test fun `segurar OK abre os grupos e o grupo aparece em canais de tv`() {
        launch(); see("No ar agora"); fav("SBT"); val c = canal("ESPN"); ui.runOnIdle { vm.favor(c) }; see("Adicionar aos favoritos"); see("Novo grupo"); shot("133-menu-favorito")
        ui.runOnIdle { vm.newGroup("Futebol", c); vm.favAsk = null }; until("grupo") { runBlocking { d.groups().singleOrNull()?.name == "Futebol" } }
        val g = runBlocking { d.groups().single().id }; until("dentro") { favs(g) == listOf("ESPN") }; assertEquals(setOf("SBT", "ESPN"), favs().toSet())
        ui.runOnIdle { vm.favor(c) }; see("Tirar dos favoritos"); shot("134-menu-com-grupo"); ui.runOnIdle { vm.favAsk = null }
        ui.runOnIdle { vm.tab(Screen.Live) }; waitFocus("Em destaque"); key(Key.DirectionDown); waitFocus("Favoritos"); assertTrue("2" in focused()); key(Key.DirectionDown); waitFocus("Futebol"); Thread.sleep(300); shot("135-canais-grupo")
        longo(); see("Organizar favoritos e grupos"); ok(); until("arrumar") { vm.stack.last() == Screen.Organize(g) }; waitFocus("Futebol")
    }
    @Test fun `arrumar a ordem com as setas e voltar desfaz`() {
        launch(); see("No ar agora"); fav("SBT", "Band", "ESPN"); assertEquals(listOf("ESPN", "Band", "SBT"), favs())
        ui.runOnIdle { vm.open(Screen.Organize()) }; waitFocus("Todos os favoritos"); see("ESPN HD"); key(Key.DirectionRight); ui.waitForIdle(); walk("ESPN HD", Key.DirectionDown); shot("136-organizar")
        key(Key.DirectionCenter); see("Suba ou desça"); key(Key.DirectionDown); key(Key.DirectionDown); shot("137-carregando"); assertTrue("ESPN HD" in focused()); key(Key.DirectionCenter); until("ordem") { favs() == listOf("Band", "SBT", "ESPN") }
        key(Key.DirectionCenter); see("Suba ou desça"); key(Key.DirectionUp); scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; see("OK pega"); assertEquals(listOf("Band", "SBT", "ESPN"), favs()); assertTrue(vm.stack.last() is Screen.Organize)
        // Quem entra depois de arrumar vai para o fim, sem bagunçar.
        fav("CNN Brasil"); assertEquals(listOf("Band", "SBT", "ESPN", "CNN Brasil"), favs())
        longo(); see("Levar para o começo"); ok(); until("começo") { favs().first() == "ESPN" }
    }
    @Test fun `escolher varios canais de uma vez`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.newGroup("Esportes da casa") }; until("grupo") { runBlocking { d.groups().isNotEmpty() } }; val g = runBlocking { d.groups().single() }
        ui.runOnIdle { vm.open(Screen.Fill(g.id)) }; see("O que entra em Esportes da casa"); waitFocus("Abertos"); walk("Esportes", Key.DirectionDown); see("Premiere HD"); key(Key.DirectionRight); walk("Marcar todos", Key.DirectionUp); key(Key.DirectionCenter); see("4 escolhidos"); shot("138-escolher")
        assertEquals(setOf("ESPN", "ESPN 2", "SporTV", "Premiere"), favs(g.id).toSet()); key(Key.DirectionDown); key(Key.DirectionCenter); see("3 escolhidos"); assertEquals(4, favs().size)
        ui.runOnIdle { vm.dropGroup(g) }; until("sem grupo") { runBlocking { d.groups().isEmpty() } }; assertEquals(4, favs().size); assertTrue(favs(g.id).isEmpty())
    }
    @Test fun `minha lista mostra os grupos`() {
        launch(); see("No ar agora"); val m = filme("Drama", "Maré Alta"); val c = canal("SBT"); ui.runOnIdle { vm.newGroup("Domingo", c); }; until("grupo") { favs() == listOf("SBT") }; ui.runOnIdle { vm.newGroup("domingo", m) }
        until("um grupo só") { runBlocking { d.groups().size == 1 && d.favorites(ids(), Kind.MOVIE, d.groups()[0].id).size == 1 } }; ui.runOnIdle { vm.tab(Screen.Mine) }; see("Canais favoritos"); reach("Grupo: Domingo"); reach("Organizar favoritos"); shot("139-minha-lista")
    }
    @Test fun `cada perfil tem os proprios favoritos e historico`() {
        launch(); see("No ar agora"); fav("SBT"); val m = filme("Drama", "Maré Alta"); ui.runOnIdle { vm.see(m, ""); vm.searches = listOf("maré") }; until("visto") { runBlocking { d.seen(ids()).isNotEmpty() } }
        assertFalse(vm.choosing); ui.runOnIdle { vm.choose() }; see("Quem está assistindo?"); waitFocus("Principal"); shot("140-quem")
        ui.runOnIdle { vm.choosing = false; vm.open(Screen.EditProfile(0)) }; see("Novo perfil"); shot("141-novo-perfil"); ui.runOnIdle { vm.back() }
        var p: Profile? = null; ui.runOnIdle { vm.saveProfile(Profile(name = "Bia", color = 5, icon = "musica")) { p = it } }; until("salvo") { p != null }; entra(p!!)
        assertTrue(favs().isEmpty()); assertTrue(runBlocking { d.seen(ids()).isEmpty() }); assertTrue(vm.searches.isEmpty()); see("No ar agora"); fav("Band"); ui.runOnIdle { vm.clearHistory() }; until("livre") { vm.busy == null }
        entra(vm.people.first { it.id == 1 }); assertEquals(listOf("SBT"), favs()); assertEquals(1, runBlocking { d.seen(ids()).size }); assertEquals(listOf("maré"), vm.searches)
        ui.runOnIdle { vm.dropProfile(p!!) }; until("apagado") { vm.people.size == 1 }; assertEquals(listOf("SBT"), favs())
    }
    @Test fun `abre direto no ultimo perfil usado`() {
        // O zero da versão antiga não era escolha de ninguém: não pode trazer o painel de volta.
        runBlocking { val x = app.repo.dao; x.addProfile(Profile(1, "Principal", icon = "rosto")); x.addProfile(Profile(name = "Bia", color = 5, icon = "musica")) }; app.prefs.edit().putInt("start_in", 0).commit()
        launch(); see("No ar agora"); assertFalse(vm.choosing || vm.cold); assertEquals("Principal", vm.me.name); entra(vm.people.first { it.name == "Bia" })
        scenario!!.close(); launch(); see("No ar agora"); assertFalse(vm.choosing || vm.cold); assertEquals("Bia", vm.me.name)
        // Quem quiser o painel ainda pode pedir, nas Configurações.
        ui.runOnIdle { vm.startIn = 0 }; scenario!!.close(); launch(); see("Quem está assistindo?"); assertTrue(vm.cold)
    }
    @Test fun `com dois perfis o app pergunta quem e`() {
        runBlocking { val x = app.repo.dao; x.addProfile(Profile(1, "Principal", icon = "rosto")); x.addProfile(Profile(name = "Bia", color = 5, icon = "musica")) }
        app.prefs.edit().putInt("abrir_em", 0).commit(); launch(); see("Quem está assistindo?"); waitFocus("Principal"); assertTrue(vm.cold); key(Key.DirectionRight); waitFocus("Bia"); shot("142-quem-dois"); key(Key.DirectionCenter); until("entrou") { vm.me.name == "Bia" && !vm.choosing }; see("No ar agora")
    }
    @Test fun `criar perfil com avatar e voltar para a escolha`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.choose() }; see("Quem está assistindo?"); waitFocus("Principal"); key(Key.DirectionRight); waitFocus("Adicionar perfil"); key(Key.DirectionCenter); see("Trocar avatar")
        ui.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Bia"); ui.onNode(hasText("Trocar avatar") and hasClickAction()).performClick(); see("Escolha seu avatar"); until("foco") { ui.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }; shot("151-avatares")
        // Voltar fecha só os avatares; escolher volta com o foco no mesmo botão.
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; see("Trocar avatar"); waitFocus("Trocar avatar"); key(Key.DirectionCenter); see("Escolha seu avatar"); until("foco") { ui.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }; key(Key.DirectionCenter); waitFocus("Trocar avatar"); shot("152-editar")
        reach("Salvar"); ui.onAllNodes(hasText("Salvar") and hasClickAction()).onLast().performClick(); see("Quem está assistindo?"); see("Bia"); val bia = vm.people.first { it.name == "Bia" }; assertTrue(bia.icon in PEOPLE); assertEquals(1, vm.me.id)
        // Gerenciar abre o perfil em vez de entrar nele.
        waitFocus("Principal"); key(Key.DirectionDown); waitFocus("Gerenciar perfis"); key(Key.DirectionCenter); see("Escolha o perfil que você quer mudar"); key(Key.DirectionUp); shot("153-gerenciar"); key(Key.DirectionCenter); see("Trocar avatar"); assertTrue(vm.stack.last() is Screen.EditProfile); assertEquals(1, vm.me.id)
    }
    @Test fun `mudar o nome de um perfil nao mexe no nome do outro`() {
        runBlocking { val x = app.repo.dao; x.addProfile(Profile(1, "Principal", icon = "tiara")); x.addProfile(Profile(name = "Bia", color = 5, icon = "musica")); x.addProfile(Profile(name = "Caio", icon = "dino")) }
        app.prefs.edit().putInt("abrir_em", 0).commit(); launch(); see("Quem está assistindo?"); val bia = vm.people.first { it.name == "Bia" }.id; val caio = vm.people.first { it.name == "Caio" }.id
        fun nome() = ui.onAllNodes(hasSetTextAction()).onFirst()
        fun escrito(t: String) = until("nome $t") { nome().fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == t }
        fun salva() { reach("Salvar"); ui.onAllNodes(hasText("Salvar") and hasClickAction()).onLast().performClick(); see("Quem está assistindo?") }
        fun abre(id: Int) { ui.runOnIdle { vm.manage(id) }; see("Trocar avatar") }
        abre(bia); escrito("Bia"); nome().performTextReplacement("Beatriz"); ui.waitForIdle(); salva()
        abre(caio); escrito("Caio"); nome().performTextReplacement("Caio Neto"); ui.waitForIdle(); salva(); assertEquals(listOf("Principal", "Beatriz", "Caio Neto"), vm.people.map { it.name })
        // Desistir no meio não deixa rastro, e o perfil novo começa sempre em branco.
        abre(bia); escrito("Beatriz"); nome().performTextReplacement("Outro"); ui.waitForIdle(); ui.runOnIdle { vm.back() }; see("Quem está assistindo?"); abre(bia); escrito("Beatriz"); ui.runOnIdle { vm.back() }
        abre(0); escrito(""); nome().performTextReplacement("Duda"); ui.waitForIdle(); salva(); abre(0); escrito(""); ui.runOnIdle { vm.back() }; abre(1); escrito("Principal")
        assertEquals(listOf("Principal", "Beatriz", "Caio Neto", "Duda"), vm.people.map { it.name })
    }
    @Test fun `com PIN ligado ninguem mexe em perfil antes de entrar`() {
        runBlocking { val x = app.repo.dao; x.addProfile(Profile(1, "Principal", icon = "tiara", locked = true)); x.addProfile(Profile(name = "Bia", color = 5, icon = "musica")); x.addProfile(Profile(name = "Lia", icon = "dino", kids = true)) }
        Parents(app.prefs).set("1234"); app.prefs.edit().putInt("abrir_em", 0).commit(); launch(); see("Quem está assistindo?"); waitFocus("Principal"); see("Pede o PIN"); see("Infantil"); shot("154-quem-pin"); assertTrue(ui.onAllNodesWithText("Adicionar perfil").fetchSemanticsNodes().isEmpty() && ui.onAllNodesWithText("Gerenciar perfis").fetchSemanticsNodes().isEmpty())
    }
    @Test fun `nomes de categoria infantil`() {
        for (c in listOf("Infantil", "FILMES INFANTIS", "Kids", "Canais | Desenhos", "Discovery Kids", "Séries Infantis")) assertTrue(c, Kids.sure(c))
        for (c in listOf("Desenhos Adultos", "Terror Infantil", "Animação", "Animes", "Filmes", "XXX Kids", "Família", "Ação")) assertFalse(c, Kids.sure(c))
        assertTrue(Kids.maybe("Animação")); assertFalse(Kids.maybe("Desenhos Adultos"))
    }
    @Test fun `o infantil so mostra e so abre o liberado`() {
        app.repo; app.net.kids = true; launch(); see("No ar agora"); val sbt = canal("SBT"); val drama = filme("Drama", "Maré Alta"); val sonic = filme("Animação", "Sonic"); val p = crianca()
        assertEquals(setOf("Infantil", "Filmes Infantis", "Desenhos"), runBlocking { d.kidCats(p.id).map { it.category }.toSet() }); entra(p); see("Oi, Lia!"); see("Passando agora"); see("Gloob"); shot("143-infantil")
        // Nada de fora aparece em nenhuma consulta.
        runBlocking { assertEquals(listOf("Infantil"), d.categories(ids(), Kind.LIVE).map { it.category }); assertTrue(d.byCategory(ids(), Kind.LIVE, "Abertos", 99).isEmpty()); assertNull(d.item(sbt.sourceId, sbt.kind, sbt.rid)); assertTrue(d.byCategories(ids(), Kind.MOVIE, listOf("Drama", "Animação"), 99).isEmpty()); assertTrue(d.byIds(listOf(sbt.id, drama.id)).isEmpty())
            assertTrue(app.repo.find(ids(), "maré").flatMap { h -> h.items + h.air.map { it.first } }.none { it.category !in setOf("Infantil", "Filmes Infantis", "Desenhos") }); assertTrue(app.repo.onAir(ids(), 99).all { it.first.category == "Infantil" }); assertTrue(vm.hotSaved(Kind.MOVIE).all { it.category == "Filmes Infantis" }) }
        // Nem abre por outro caminho.
        for (s in listOf(Screen.Settings, Screen.Sports, Screen.Mine, Screen.Multi, Screen.Parents, Screen.Organize(), Screen.EditProfile(1), Screen.Details(drama), Screen.Details(sonic))) { ui.runOnIdle { vm.open(s); vm.tab(s) }; assertEquals("$s", Screen.Home, vm.stack.last()) }
        ui.runOnIdle { vm.watch(sbt); vm.preview(sbt); vm.playMovie(drama, 0) }; Thread.sleep(200); ui.waitForIdle(); assertFalse(vm.fullscreen); assertNull(vm.live.channel); assertEquals(Screen.Home, vm.stack.last()); assertNull(vm.pinFor)
        assertTrue(vm.highlights.isEmpty() && vm.allGames.isEmpty() && vm.goalGames().isEmpty())
        // Desenhos é a mesma tela de Canais de TV: categorias, guia e tela cheia. Segurar OK não abre o menu que esconde categorias.
        ui.runOnIdle { vm.tab(Screen.Live) }; waitFocus("Passando agora"); see("No ar agora"); shot("144-infantil-canais"); key(Key.DirectionDown); waitFocus("Infantil"); longo(); assertTrue(ui.onAllNodesWithText("Esconder esta categoria").fetchSemanticsNodes().isEmpty()); Thread.sleep(400); key(Key.DirectionRight); until("guia") { focused().isNotEmpty() && "Infantil" !in focused() }; shot("144b-infantil-guia")
        assertTrue(vm.live.channel == null || vm.live.channel!!.category == "Infantil"); assertTrue(ui.onAllNodesWithText("Agendar", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // Filmes e Séries têm o destaque com botão e várias fileiras.
        ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes"); shot("145-infantil-filmes"); reach("Escolhidos para você"); shot("145b-infantil-escolhidos"); reach("Personagens"); reach("Os mais bem avaliados"); reach("Filmes Infantis"); shot("145c-infantil-fileiras")
        @Suppress("UNCHECKED_CAST") val cards = (vm.shelves["kid${Kind.MOVIE}"] as List<RowSpec>).flatMap { r -> r.cards ?: runBlocking { r.load!!() } }; assertTrue(cards.isNotEmpty() && cards.mapNotNull { it.title() ?: (it as? HeroCard)?.item }.all { it.category == "Filmes Infantis" }); assertTrue(vm.stars[Kind.MOVIE].orEmpty().all { it.category == "Filmes Infantis" })
        ui.runOnIdle { vm.tab(Screen.Series) }; waitFocus("Ver detalhes"); shot("145d-infantil-series"); ui.runOnIdle { vm.open(Screen.Trailer("abcdefghijk", "x")) }; assertEquals(Screen.Series, vm.stack.last()); ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes")
        val moana = filme("Filmes Infantis", "Moana"); ui.runOnIdle { vm.open(Screen.Details(moana)) }; see("Reproduzir"); shot("146-infantil-ficha"); ui.runOnIdle { vm.back(); vm.open(Screen.Grid(Kind.MOVIE, "Peppa Pig", emptyList(), listOf("peppa"))) }; until("peppa") { ui.onAllNodesWithText("Peppa Pig").fetchSemanticsNodes().size == 2 && ui.onAllNodes(isFocused()).fetchSemanticsNodes().size == 1 }
        val gloob = canal("Gloob"); ui.runOnIdle { vm.back(); vm.watch(gloob) }; until("cheia") { vm.fullscreen && vm.live.channel?.id == gloob.id }; Thread.sleep(300); key(Key.DirectionDown); waitFocus("Guia de TV"); assertTrue(ui.onAllNodesWithText("Multitela").fetchSemanticsNodes().isEmpty() && ui.onAllNodesWithText("Gravar").fetchSemanticsNodes().isEmpty()); shot("147-infantil-barra")
    }
    @Test fun `palco do infantil se reveza`() {
        val h = ('a'..'y').map { "$it" }; val seen = (0..6).map { Kids.stage(emptyList(), h, it) }
        seen.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", a.none { it in b }) }; assertEquals(h.toSet(), seen.flatten().toSet()); assertTrue(seen.all { it.size == 4 })
        assertEquals(listOf("1", "2", "a", "b"), Kids.stage(listOf("1", "2", "3"), h, 0)); assertEquals(listOf("2", "3"), Kids.stage(listOf("1", "2", "3"), h, 1).take(2))
        assertEquals(listOf("a", "b"), Kids.stage(emptyList(), listOf("a", "b"), 9).sorted()); assertTrue(Kids.stage(emptyList<String>(), emptyList(), 3).isEmpty())
    }
    @Test fun `desenho de adulto em categoria infantil nao entra`() {
        assertTrue(Kids.rude("gato sordido")); assertTrue(Kids.rude("south park o filme")); assertFalse(Kids.rude("gato de botas")); assertFalse(Kids.rude("peppa pig"))
        assertTrue(Kids.grown(Meta("x", "Um épico de animação para adultos jovens."))); assertTrue(Kids.grown(Meta("x", "Um passeio.", age = "16"))); assertFalse(Kids.grown(Meta("x", "Um porquinho vai à praia com os amigos.", age = "10")))
    }
    @Test fun `palco do infantil`() {
        app.repo; app.net.kids = true; launch(); see("No ar agora"); val p = crianca(); entra(p); see("Oi, Lia!"); waitFocus("Patrulha Canina")
        val moana = filme("Filmes Infantis", "Moana"); ui.runOnIdle { vm.toggleFavorite(moana) }; until("favorito no palco") { ui.onAllNodesWithText("Moana", useUnmergedTree = true).fetchSemanticsNodes().any { it.boundsInRoot.bottom < 900f } }
        // Descer leva às fileiras; subir volta para o palco inteiro, com o topo da tela à vista.
        val top = ui.onNodeWithText("Oi, Lia!").fetchSemanticsNode().boundsInRoot.top; fun canais() { until("fileira dos canais") { focused().let { it.isNotEmpty() && "Patrulha Canina" !in it && "Moana" !in it } } }; key(Key.DirectionDown); canais(); key(Key.DirectionDown); shot("143b-infantil-fileiras"); key(Key.DirectionUp); canais(); key(Key.DirectionUp); until("topo") { ui.onAllNodesWithText("Oi, Lia!").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top == top }
        // A surpresa só abre o que foi liberado.
        for (n in 0..4) { if ("?" in focused()) break; key(Key.DirectionRight) }; for (n in 0..4) { if ("?" in focused()) break; key(Key.DirectionLeft) }; waitFocus("?"); shot("143c-infantil-surpresa")
        // A caixa abre antes: o voltar cancela, e sem ele a ficha do sorteado aparece no fim.
        ui.mainClock.autoAdvance = false; key(Key.DirectionCenter); ui.mainClock.advanceTimeBy(700); shot("143d-surpresa-treme"); ui.mainClock.advanceTimeBy(600); shot("143e-surpresa-abre"); assertEquals(Screen.Home, vm.stack.last()); scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.mainClock.autoAdvance = true; Thread.sleep(300); ui.waitForIdle(); assertEquals(Screen.Home, vm.stack.last()); waitFocus("?")
        key(Key.DirectionCenter); until("surpresa") { vm.stack.last() is Screen.Details }; assertTrue((vm.stack.last() as Screen.Details).item.category in setOf("Filmes Infantis", "Desenhos"))
    }
    @Test fun `sair do infantil pede o PIN mesmo digitado ha pouco`() {
        app.repo; app.net.kids = true; launch(); see("No ar agora"); val p = crianca(); entra(p); see("Oi, Lia!")
        key(Key.DirectionLeft); waitFocus("Início"); for (t in listOf("Sair")) walk(t, Key.DirectionUp); shot("148-infantil-menu"); key(Key.DirectionCenter); see("Quem está assistindo?"); assertTrue(ui.onAllNodesWithText("Adicionar perfil").fetchSemanticsNodes().isEmpty()); waitFocus("Lia"); key(Key.DirectionLeft); waitFocus("Principal"); key(Key.DirectionCenter); see("Digite o PIN")
        pin("9999"); see("PIN errado"); assertTrue(vm.kids); pin("1234"); until("saiu") { vm.me.id == 1 }; assertFalse(vm.kids); see("No ar agora")
        // Fechar o app no infantil não é um jeito de escapar.
        entra(p); ui.runOnIdle { vm.startIn = 1 }; scenario!!.close(); val s = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java); scenario = s; s.onActivity { vm = androidx.lifecycle.ViewModelProvider(it)[AppVm::class.java] }; until("de volta") { vm.ready }; assertTrue(vm.kids)
        // Os jogos foram procurados só nos canais do infantil: ao sair, a busca se refaz com a lista inteira.
        until("destaques") { vm.highlightsReady }; ui.runOnIdle { vm.enter(vm.people.first { it.id == 1 }) }; see("Digite o PIN"); pin("1234"); until("adulto de novo") { vm.me.id == 1 }; until("jogo com canal") { vm.allGames.any { it.game != null && it.channel != null } }
    }
    @Test fun `acabou o tempo so com PIN`() {
        app.repo; app.net.kids = true; launch(); see("No ar agora"); val p = crianca(30); entra(p); see("Faltam 30m"); val gloob = canal("Gloob"); ui.runOnIdle { vm.watch(gloob) }; until("cheia") { vm.fullscreen }
        ui.runOnIdle { vm.spend(1_600) }; assertTrue("5 minutos" in vm.message.orEmpty()); ui.runOnIdle { vm.spend(300) }; see("Por hoje é só, Lia!"); shot("149-acabou"); assertNull(vm.live.channel); ui.runOnIdle { vm.watch(gloob) }; assertFalse(vm.fullscreen)
        waitFocus("Mais 30 minutos"); key(Key.DirectionCenter); see("Digite o PIN"); pin("1234"); see("Oi, Lia!"); assertEquals(1_800, vm.timeLeft)
        // Trocar de perfil e voltar não devolve o tempo.
        ui.runOnIdle { vm.spend(1_800) }; assertTrue(vm.spent); ui.runOnIdle { vm.enter(vm.people.first { it.id == 1 }) }; see("Digite o PIN"); pin("1234"); until("adulto") { !vm.kids }; entra(p); assertTrue(vm.spent)
    }
    @Test fun `criar o perfil infantil pela tela exige um PIN`() {
        app.repo; app.net.kids = true; launch(); see("No ar agora"); ui.runOnIdle { vm.open(Screen.EditProfile(0)) }; waitFocus("Nome".take(0)); see("Trocar avatar"); ui.onAllNodes(isFocused()).onFirst().performTextInput("Lia"); ui.waitForIdle()
        reach("Perfil infantil"); ui.onNode(hasText("Perfil infantil") and hasClickAction()).performClick(); see("Tempo de uso"); shot("150-perfil-infantil"); reach("Salvar"); ui.onAllNodes(hasText("Salvar") and hasClickAction()).onLast().performClick(); see("Escolha um PIN"); pin("1234"); see("Repita o PIN"); pin("1234")
        until("conteudo") { vm.stack.last() is Screen.KidsContent }; see("O que Lia pode ver"); see("Infantil"); shot("151-conteudo"); assertTrue(vm.parents.on)
    }
    @Test fun `o ponto do filme fica com quem assistiu`() {
        launch(); see("No ar agora"); val m = filme("Drama", "Maré Alta"); var p: Profile? = null; ui.runOnIdle { vm.saveProfile(Profile(name = "Bia")) { p = it } }; until("salvo") { p != null }
        val old = Progress(m.sourceId, "m:${m.rid}", m.kind, m.rid, position = 50_000, duration = 100_000, at = 1, profile = 1); entra(p!!); ui.runOnIdle { vm.saveProgress(old, null) }; Thread.sleep(200); ui.waitForIdle(); assertTrue(runBlocking { d.progress(ids()).isEmpty() })
    }
}
