package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/** A primeira entrada: a tela na frente do app e o login que não desiste à toa. */
@OptIn(ExperimentalTestApi::class)
class EntradaTest : UiBase() {
    private val extra = ArrayList<java.io.Closeable>()
    @After fun fim() { Phone.forced = null; extra.forEach { it.close() } }

    private fun repo(vararg homes: String): Repo { app.repo; val h = OkHttpClient()
        return Repo(app, Db.open(app), h, app.prefs, PlainVault, Tmdb(h, { "" }), Espn(h, app.server.url("/espn").toString()), home = homes.joinToString(" "), agenda = Agenda(h, app.server.url("/agenda").toString())) }
    private fun fails(b: suspend () -> Unit): String = runBlocking { try { b(); "" } catch (e: UserError) { e.message!! } }
    /** faz o servidor derrubar a conexão no meio de [action], nas primeiras [times] vezes */
    private fun cut(action: String, times: Int): AtomicInteger { app.repo; val n = AtomicInteger(); val old = app.server.dispatcher
        app.server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { val r = old.dispatch(request)
            return if (request.requestUrl!!.queryParameter("action") == action && n.incrementAndGet() <= times) r.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) else r } }
        return n }
    private fun server(answer: (RecordedRequest) -> MockResponse) = MockWebServer().apply { dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = answer(request) }; start(); extra += this }.url("/").toString()
    private suspend fun own() = app.repo.dao.let { d -> d.itemsOf(d.customSource()!!.id).single() }
    private val main get() = app.repo.let { app }.server.url("/").toString()

    @Test fun `conexao que cai no meio e tentada de novo e a lista entra`() {
        val r = repo(main); val n = cut("get_vod_streams", 2)
        runBlocking { val id = r.addLogin("", "a", "b"); assertEquals(3, n.get()); assertEquals(20, r.dao.recent(listOf(id), Kind.MOVIE, 99).size) }
    }
    @Test fun `conexao que cai sempre conta que caiu, sem culpar a senha`() {
        val r = repo(main, server { MockResponse().setResponseCode(404) }); cut("get_series", 99); val m = fails { r.addLogin("", "a", "b") }
        assertTrue(m, "caiu no meio" in m && "senha" !in m); assertTrue(runBlocking { r.dao.sourceList() }.isEmpty())
    }
    @Test fun `servidor mudo nao segura a entrada`() {
        // Aceita a ligação e nunca responde.
        val mute = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { extra += it }; val r = repo("http://127.0.0.1:${mute.localPort}/", main); val t = System.nanoTime()
        runBlocking { r.addLogin("", "a", "b") }; val took = (System.nanoTime() - t) / 1_000_000; assertTrue("levou $took ms", took < 6_000)
        assertEquals(main, runBlocking { r.servers() }.first())
    }
    @Test fun `motivo verdadeiro vem do servidor que reconheceu a conta`() {
        val old = """{"user_info":{"auth":1,"status":"Expired","exp_date":"1764041465"}}"""; val no = server { MockResponse().setBody("""{"user_info":{"auth":0}}""") }
        val m = fails { repo(no, server { MockResponse().setBody(old) }).addLogin("", "a", "b") }; assertTrue(m, "venceu em" in m)
        assertEquals("Usuário ou senha incorretos.", fails { repo(no).addLogin("", "a", "b") })
        assertTrue("Nenhum dos servidores" in fails { repo(no, server { MockResponse().setResponseCode(404) }).addLogin("", "a", "b") })
        assertTrue("não reconheceu" in fails { repo().addXtream("", server { MockResponse().setResponseCode(404) }, "a", "b") })
        val dead = ServerSocket(0).use { it.localPort }; assertTrue("falar com o servidor" in fails { repo("http://127.0.0.1:$dead/", "http://127.0.0.1:$dead/x").addLogin("", "a", "b") } || "conectar ao servidor" in fails { repo("http://127.0.0.1:$dead/").addLogin("", "a", "b") })
    }

    @Test fun `ao instalar a entrada fica na frente e o controle nao escapa para o app atras`() {
        Phone.forced = InetAddress.getLoopbackAddress(); launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); see("Usuário e senha"); see("Mais fácil pelo celular"); shot("120-entrada")
        repeat(3) { key(Key.DirectionLeft) }; assertTrue(focused(), "Lista M3U" in focused()); repeat(3) { key(Key.DirectionUp) }; assertTrue(focused(), "Lista M3U" in focused())
        repeat(6) { key(Key.DirectionDown) }; assertTrue(focused(), "canal avulso" in focused()); repeat(6) { key(Key.DirectionRight) }; assertTrue(focused(), "canal avulso" in focused())
        key(Key.DirectionUp); waitFocus("Usuário e senha"); key(Key.DirectionCenter); see("Senha"); shot("121-entrada-login"); ui.runOnIdle { vm.back() }; waitFocus("Usuário e senha")
        key(Key.DirectionUp); waitFocus("Lista M3U"); key(Key.DirectionCenter); see("Nome da lista"); shot("122-entrada-m3u")
    }
    @Test fun `descendo da senha cai em Entrar, e Mais opcoes leva ao servidor`() {
        launch(false); waitFocus("Lista M3U"); key(Key.DirectionDown, Key.DirectionCenter); see("Senha"); until("campo") { ui.onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        repeat(3) { key(Key.DirectionDown) }; waitFocus("Entrar"); key(Key.DirectionRight); waitFocus("Mais opções"); key(Key.DirectionCenter); see("Nome da lista")
        until("foco no servidor") { "servidor.com" in focused() }
    }
    @Test fun `sem rede local a entrada continua inteira`() { launch(false); waitFocus("Lista M3U"); shot("123-entrada-sem-rede") }
    @Test fun `login pela tela carrega a lista e some da frente`() {
        launch(false); waitFocus("Lista M3U"); ui.runOnIdle { vm.addList(true, "", main, "a", "b", "") }; see("Destaques"); assertFalse(vm.gate)
        ui.runOnIdle { vm.remove(vm.sources.value!!.single()) }; see("Como você quer entrar?"); waitFocus("Lista M3U"); assertTrue(vm.gate)
    }
    @Test fun `so com canais avulsos a entrada aparece, mas pode ser dispensada`() {
        val c = runBlocking { app.repo.saveCustom(null, "Câmera", "http://x/1", "", "", ""); own() }
        launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); see("Usar só meus canais"); shot("124-entrada-meus-canais")
        key(Key.DirectionDown, Key.DirectionDown); waitFocus("Usar só meus canais"); key(Key.DirectionCenter); until("app aberto") { !vm.gate && vm.ownOnly }; assertTrue(app.prefs.getBoolean("own_only", false))
        // Sem o último canal, "Meus canais" sai e a entrada volta.
        ui.runOnIdle { vm.removeChannel(c) }; until("lista vazia") { vm.sources.value!!.isEmpty() }; see("Como você quer entrar?"); ui.onAllNodesWithText("Usar só meus canais").assertCountEquals(0)
    }
    @Test fun `tirar meus canais vazia nunca mexe na lista de verdade`() {
        runBlocking { app.repo.saveCustom(null, "X", "http://x/1", "", "", ""); app.repo.dao.dropItem(own().id) }; launch(); see("Destaques")
        until("so a lista de verdade") { vm.sources.value!!.size == 1 }; assertEquals(SourceType.XTREAM, vm.sources.value!!.single().type); assertFalse(vm.gate); assertEquals(20, runBlocking { app.repo.dao.recent(vm.ids(), Kind.MOVIE, 99).size })
        scenario!!.recreate(); see("Destaques"); assertFalse(vm.gate)
    }
    @Test fun `meus canais vazia nao esconde a entrada`() {
        runBlocking { app.repo.saveCustom(null, "X", "http://x/1", "", "", ""); app.repo.dao.dropItem(own().id) }
        app.prefs.edit().putBoolean("own_only", true).commit(); launch(false); see("Como você quer entrar?"); until("limpou") { vm.sources.value!!.isEmpty() }; waitFocus("Lista M3U")
    }
}
