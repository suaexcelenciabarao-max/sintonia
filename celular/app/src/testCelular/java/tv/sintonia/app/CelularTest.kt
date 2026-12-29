package tv.sintonia.app

import android.content.pm.PackageManager
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

/** O aplicativo do celular: abas, infantil, minha lista e a janelinha ao sair. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class CelularTest : UiBase() {
    private val d get() = app.repo.dao
    private fun ids() = runBlocking { d.enabledIds() }
    private fun canal(n: String) = runBlocking { d.categories(ids(), Kind.LIVE).flatMap { d.byCategory(ids(), Kind.LIVE, it.category, 99) }.first { it.name.startsWith(n) } }
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasContentDescription(t) or hasAnyDescendant(hasText(t)))).onFirst().performClick(); ui.waitForIdle() }

    @Test fun `as abas abrem com o dedo`() {
        launch(); see("No ar agora"); shot("c01-inicio")
        listOf("Canais", "Filmes", "Séries", "Esportes").forEachIndexed { n, t -> toca(t); Thread.sleep(300); ui.waitForIdle(); shot("c0${n + 2}-$t") }
    }
    @Test fun `infantil cabe na tela em pe`() {
        app.repo; app.net.kids = true; launch(); see("No ar agora"); var p: Profile? = null; vm.parents.set("1234")
        ui.runOnIdle { vm.saveProfile(Profile(name = "Lia", color = 3, icon = "pata", kids = true, minutes = 30)) { p = it } }; until("perfil") { p != null }
        ui.runOnIdle { vm.enter(p!!) }; see("Oi, Lia!"); shot("c10-infantil"); ui.runOnIdle { vm.browse() }; Thread.sleep(300); shot("c11-infantil-canais")
    }
    @Test fun `minha lista organiza grupos com o dedo`() {
        launch(); see("No ar agora"); val c = canal("ESPN"); val s = canal("SBT"); ui.runOnIdle { vm.toggleFavorite(c); vm.toggleFavorite(s) }; until("favoritos") { runBlocking { d.favorites(ids(), Kind.LIVE).size == 2 } }
        ui.runOnIdle { vm.open(Screen.Organize()) }; see("SBT"); shot("c12-organizar")
    }
    /** sai do app como quem aperta Início */
    private fun sai() { scenario!!.onActivity { a -> MainActivity::class.java.getDeclaredMethod("onUserLeaveHint").apply { isAccessible = true }.invoke(a) } }
    @Test fun `ao sair com um canal tocando vira janelinha`() {
        app.repo; app.net.kids = true; shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true)
        launch(); see("No ar agora"); assertTrue(Stage.canPip); sai(); scenario!!.onActivity { assertFalse("nada tocando", it.isInPictureInPictureMode) }
        val c = canal("SBT"); ui.runOnIdle { vm.watch(c) }; until("canal na tela") { vm.fullscreen && Stage.now() != null }; ui.runOnIdle { vm.live.player!!.playWhenReady = true }
        Stage.leave = Stage.SOUND; sai(); scenario!!.onActivity { assertFalse("escolheu só o som", it.isInPictureInPictureMode) }
        Stage.leave = Stage.WINDOW; until("tocando") { Stage.playing }; sai(); scenario!!.onActivity { assertTrue("janelinha", it.isInPictureInPictureMode) }
    }
    @Test fun `no infantil nao vira janelinha e para ao sair`() {
        app.repo; app.net.kids = true; shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE, true); launch(); see("No ar agora"); var p: Profile? = null; vm.parents.set("1234")
        ui.runOnIdle { vm.saveProfile(Profile(name = "Lia", color = 3, icon = "pata", kids = true)) { p = it } }; until("perfil") { p != null }; val c = canal("Gloob")
        ui.runOnIdle { vm.enter(p!!) }; see("Oi, Lia!"); Stage.leave = Stage.WINDOW; ui.runOnIdle { vm.watch(c) }; until("canal na tela") { vm.fullscreen && vm.live.player != null }; ui.runOnIdle { vm.live.player!!.playWhenReady = true }
        until("tocando") { vm.live.player?.playWhenReady == true }; sai(); scenario!!.onActivity { assertFalse("infantil", it.isInPictureInPictureMode) }
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); until("parou ao sair") { vm.live.player?.playWhenReady != true }
    }
    @Test fun `multitela abre canais, passa o som no toque e volta da tela cheia`() {
        launch(); see("No ar agora"); val a = canal("ESPN"); val b = canal("SBT"); ui.runOnIdle { vm.watch(a) }; until("cheia") { vm.fullscreen }
        ui.runOnIdle { vm.open(Screen.Multi) }; see("Adicionar canal"); until("o canal que passava") { diz("${a.name}, com som") }; assertNull("solta a conexão antiga", vm.live.channel); shot("c13-multitela-um")
        toca("Adicionar canal"); see("Escolha o canal"); shot("c14-multitela-escolher"); ui.onNode(hasClickAction() and hasAnyDescendant(hasText(b.category)) or (hasClickAction() and hasText(b.category))).performClick(); see("SBT"); ui.onAllNodes(hasClickAction() and hasText("SBT", substring = true)).onLast().performClick()
        until("dois canais") { diz("${b.name}, sem som") }; shot("c15-multitela-dois")
        ui.onNode(hasContentDescription("${b.name}, sem som", substring = true)).performClick(); until("o som passou") { diz("${b.name}, com som") && diz("${a.name}, sem som") }
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); until("voltaram os dois") { diz("${b.name}, com som") && diz("${a.name}, sem som") }
        ui.onNode(hasContentDescription("Tela cheia ${b.name}")).performClick(); until("aumentou") { vm.fullscreen && vm.live.channel?.id == b.id }
        ui.runOnIdle { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() } }; until("voltou com os dois") { vm.stack.last() == Screen.Multi && diz("${b.name}, com som") && diz("${a.name}, sem som") }; assertFalse("sem barrinha", vm.mini)
        ui.onNode(hasContentDescription("Tirar ${b.name}")).performClick(); until("ficou um, com som") { diz("${a.name}, com som") }
    }
    @Test fun `pagina do jogo junta as acoes numa fileira`() {
        launch(); see("No ar agora"); until("jogos") { vm.highlights.any { it.game?.pair == true } }; val h = vm.highlights.first { it.game?.pair == true }; val g = h.game!!
        ui.runOnIdle { vm.open(Screen.Match(h.copy(channel = null, maybe = listOf(canal("ESPN"), canal("SBT"), canal("Globo"))))) }; until("fileira") { diz("Procurar outro canal") }; assertTrue(diz("Seguir ${g.home}") && diz("Seguir ${g.away}") && diz("Compartilhar")); shot("c19-jogo-acoes")
        fun topo(t: String): Float { val b = ui.onNode(hasContentDescription(t)).fetchSemanticsNode().boundsInRoot; return b.top }
        assertEquals("na mesma linha", topo("Procurar outro canal"), topo("Compartilhar"), 1f)
        toca("Procurar outro canal"); see("Procurar na sua lista"); shot("c19b-jogo-procurar"); ui.onAllNodes(hasClickAction() and (hasText("Procurar ${g.home}") or hasAnyDescendant(hasText("Procurar ${g.home}")))).onLast().performClick(); until("busca") { vm.stack.last() == Screen.Search }
        ui.runOnIdle { vm.open(Screen.Match(h.copy(channel = null, maybe = emptyList(), slots = emptyList()))) }; see("Procurar na minha lista"); shot("c19c-jogo-sem-canal"); assertFalse(diz("Procurar outro canal"))
    }
    @Test fun `o jogo diz onde passa mesmo sem o canal na lista`() {
        launch(); see("No ar agora"); until("jogos") { vm.highlights.any { it.game?.pair == true } }; val h = vm.highlights.first { it.game?.pair == true }.let { it.copy(channel = null, maybe = emptyList(), slots = emptyList(), game = it.game!!.copy(tv = listOf("ESPN 4", "Disney+"), over = false)) }
        ui.runOnIdle { vm.open(Screen.Match(h)) }; see("Transmissão: ESPN 4, Disney+"); see("Não achei esse canal na sua lista."); shot("c20-onde-passa"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Jogos de hoje"); shot("c20-esportes")
    }
    @Test fun `falar preenche a busca e a multitela`() {
        ouvinte(app); launch(); see("No ar agora"); ui.runOnIdle { vm.open(Screen.Search) }; until("microfone") { diz("Falar") }; toca("Falar"); scenario!!.onActivity { disse(it, "sbt") }; see("SBT HD")
        ui.runOnIdle { vm.back(); vm.open(Screen.Multi) }; see("Adicionar canal"); toca("Adicionar canal"); see("Escolha o canal"); toca("Falar"); scenario!!.onActivity { disse(it, "sbt") }; see("SBT"); shot("c18-multitela-voz")
        ui.onAllNodes(hasClickAction() and hasText("SBT", substring = true)).onLast().performClick(); until("entrou") { diz("SBT HD, com som") }
    }
    @Test fun `multitela busca o canal pelo nome`() {
        launch(); see("No ar agora"); val a = canal("ESPN"); ui.runOnIdle { vm.watch(a) }; until("cheia") { vm.fullscreen }; ui.runOnIdle { vm.open(Screen.Multi) }; see("Adicionar canal"); toca("Adicionar canal"); see("Escolha o canal")
        ui.onNode(hasSetTextAction()).performTextInput("s b t"); see("SBT"); shot("c17-multitela-busca"); ui.onAllNodes(hasClickAction() and hasText("SBT", substring = true)).onLast().performClick(); until("entrou") { diz("SBT HD, sem som") }
        toca("Adicionar canal"); see("Escolha o canal"); ui.onNode(hasSetTextAction()).performTextInput("zzqq"); see("Nenhum canal encontrado para “zzqq”."); toca("Limpar"); until("categorias de volta") { ui.onAllNodesWithText("Nenhum canal", substring = true).fetchSemanticsNodes().isEmpty() }
    }
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun `multitela deitada mostra quatro`() {
        launch(); reach("No ar agora"); val l = runBlocking { d.categories(ids(), Kind.LIVE).flatMap { d.byCategory(ids(), Kind.LIVE, it.category, 99) } }.distinctBy { it.id }.take(4); assertEquals(4, l.size)
        ui.runOnIdle { vm.open(Screen.Multi); vm.enlarge(l, 2) }; until("cheia") { vm.fullscreen }; ui.waitForIdle(); ui.runOnIdle { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() } }; until("os quatro") { l.withIndex().all { (i, c) -> diz("${c.name}, ${if (i == 2) "com" else "sem"} som") } }; shot("c16-multitela-quatro")
    }
    @Test fun `puxar a pagina para baixo atualiza`() {
        launch(); see("No ar agora"); val was = vm.revision
        fun puxa(by: Float) { ui.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(centerX, height * .3f)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, height * by / 12)) }; up() } }
        ui.waitForIdle(); val r0 = vm.revision; puxa(.05f); ui.waitForIdle(); assertFalse("puxada curta", vm.pulling); assertEquals(r0, vm.revision)
        ui.mainClock.autoAdvance = false; puxa(.4f); until("girando") { vm.pulling }; ui.mainClock.advanceTimeBy(300); shot("c20-puxando"); ui.mainClock.autoAdvance = true
        until("terminou") { org.robolectric.shadows.ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); !vm.pulling }; assertTrue(vm.revision > was); see("No ar agora")
    }
    private fun diz(t: String) = ui.onAllNodesWithContentDescription(t, substring = true).fetchSemanticsNodes().isNotEmpty()
}
