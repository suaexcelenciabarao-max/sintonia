package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import java.net.InetAddress

/** O que entrou na 0.9.0. */
@OptIn(ExperimentalTestApi::class)
class Versao9Test : UiBase() {
    @After fun rede() { Phone.forced = null; Recorder.active.clear() }
    private fun top() = ui.onAllNodes(isRoot()).onLast()
    private fun dkey(k: Key) { top().performKeyInput { pressKey(k) }; ui.waitForIdle() }
    private fun waitDialog(t: String) = until("foco no quadro em '$t'") { t in focused() }
    private fun dshot(n: String) { ui.waitForIdle(); top().captureRoboImage("build/shots/$n.png") }
    /** o endereço que está dentro do QR code da tela */
    private fun code(): String { until("QR code") { ui.onAllNodes(hasContentDescription("QR code: ", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        return ui.onAllNodes(hasContentDescription("QR code: ", substring = true)).fetchSemanticsNodes().last().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription][0].removePrefix("QR code: ") }
    private fun web(u: String, vararg f: Pair<String, String>) = OkHttpClient().newCall(Request.Builder().url(u).apply { if (f.isNotEmpty()) post(FormBody.Builder().apply { f.forEach { add(it.first, it.second) } }.build()) }.build()).execute().use { it.body!!.string() }

    @Test fun `a primeira tela ja traz o QR code e a lista entra pelo celular`() {
        Phone.forced = InetAddress.getLoopbackAddress(); launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); see("Mais fácil pelo celular"); val u = code(); shot("101-boas-vindas-qr")
        val page = web(u); assertTrue(page, "Se você recebeu um link" in page && "Se você recebeu usuário e senha" in page)
        web(u, "url" to "", "user" to "u", "pass" to "p", "site" to app.server.url("/").toString(), "epg" to ""); see("Destaques"); assertEquals(1, runBlocking { vm.ids() }.size)
    }
    @Test fun `link e senha tambem mostram o QR code ao lado`() {
        Phone.forced = InetAddress.getLoopbackAddress(); launch(false); waitFocus("Lista M3U"); key(Key.DirectionDown, Key.DirectionCenter); see("Mais fácil pelo celular"); val page = web(code()); assertTrue("type=\"password\"" in page); shot("102-login-qr")
    }
    private fun canal(rid: String) = runBlocking { app.repo.dao.item(vm.ids()[0], Kind.LIVE, rid)!! }
    private fun pin(p: String) { p.forEach { c -> dkey(listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four)[c - '0']) } }

    @Test fun `painel diz que a culpa e do provedor ou da internet`() {
        launch(quiet = true); see("Destaques"); ui.runOnIdle { vm.open(Screen.Status) }; see("O problema é o provedor"); see("Testei 3 e nenhum abriu"); shot("104-status-provedor")
        app.repo.health = Health(OkHttpClient(), listOf("http://127.0.0.1:1/"), "http://127.0.0.1:1/"); waitFocus("Testar de novo"); key(Key.DirectionCenter); see("O problema é a internet"); shot("105-status-internet")
    }
    @Test fun `canal que nao abre explica de quem e o problema`() {
        launch(quiet = true); see("Destaques"); val c = canal("100"); ui.runOnIdle { vm.watch(c) }; until("tela cheia") { vm.fullscreen && vm.live.player != null }; ui.runOnIdle { vm.live.fail() }; see("O provedor não está entregando este canal"); shot("106-canal-fora")
    }
    @Test fun `PIN protege categoria e configuracoes`() {
        launch(quiet = true); see("Destaques"); ui.runOnIdle { vm.open(Screen.Parents) }; waitFocus("Criar PIN"); key(Key.DirectionCenter); see("Escolha um PIN"); dshot("107-pin"); pin("1234"); see("Repita o PIN"); pin("1111"); see("Os dois não são iguais"); pin("1234"); see("Repita o PIN"); pin("1234")
        until("PIN ligado") { vm.parents.on }; see("Categorias protegidas"); ui.runOnIdle { vm.parents.toggle(Kind.LIVE, "Notícias"); vm.parents.lock() }; shot("108-pais")
        val c = canal("110"); assertEquals("Notícias", c.category); ui.runOnIdle { vm.watch(c) }; see("Digite o PIN"); assertNull(vm.live.channel); pin("0000"); see("PIN errado"); pin("1234"); until("canal aberto") { vm.live.channel?.id == c.id }
        ui.runOnIdle { vm.parents.lock(); vm.live.stop(); vm.fullscreen = false; vm.tab(Screen.Settings) }; see("Digite o PIN"); dshot("109-pin-pede"); repeat(5) { pin("0000") }; see("Muitas tentativas"); assertFalse(vm.parents.check("1234"))
        assertEquals(true, runBlocking { app.repo.knows("b") }); assertEquals(false, runBlocking { app.repo.knows("x") }); assertFalse("1234" in app.prefs.all.values.joinToString())
    }
    @Test fun `troca para a versao legendada no mesmo ponto`() {
        app.repo; app.net.added = listOf("Maré Alta [L]"); launch(quiet = true); see("Destaques")
        val dub = runBlocking { app.repo.dao.item(vm.ids()[0], Kind.MOVIE, "200")!! }; val sub = runBlocking { vm.versions(dub) }.single(); assertTrue(sub.name, Titles.subtitled(sub)); assertEquals(dub.id, runBlocking { vm.versions(sub) }.single().id)
        ui.runOnIdle { vm.open(Screen.Play(dub, listOf(PlayItem("http://127.0.0.1:1/x.mp4", dub.title, "", Progress(dub.sourceId, "m:200", Kind.MOVIE, "200", position = 0, duration = 0, at = 0))), 0, 0, "")) }
        ui.runOnIdle { vm.switchTo(sub, Progress(dub.sourceId, "m:200", Kind.MOVIE, "200", position = 0, duration = 0, at = 0), 90_000) }
        until("outra versão") { (vm.stack.last() as? Screen.Play)?.item?.id == sub.id }; assertEquals(90_000L, (vm.stack.last() as Screen.Play).from); assertEquals(1, vm.stack.count { it is Screen.Play })
    }
    @Test fun `grava, para e aparece em Minha lista`() {
        app.repo; app.net.tv = true; launch(quiet = true); see("Destaques"); val c = canal("100"); val now = System.currentTimeMillis()
        app.getExternalFilesDirs("gravacoes").forEach { org.robolectric.shadows.ShadowEnvironment.setExternalStorageState(it, android.os.Environment.MEDIA_MOUNTED) }
        ui.runOnIdle { vm.record(c, "Jornal Nacional", "", now + 3_600_000, now + 7_200_000) }; until("agendada") { vm.recordings.value.size == 1 }
        ui.runOnIdle { vm.record(c, "Outro", "", now + 3_600_000, now + 7_200_000) }; until("recusa a repetida") { vm.message?.contains("já está marcado") == true }; assertEquals(1, vm.recordings.value.size)
        val id = runBlocking { app.repo.dao.saveRecording(Recording(sourceId = c.sourceId, rid = c.rid, channel = c.name, title = "Sessão da Noite", start = now, stop = now + 600_000)) }
        val s = org.robolectric.Robolectric.buildService(RecordService::class.java, android.content.Intent().putExtra(Recorder.KEY, id)); ui.runOnIdle { s.create().startCommand(0, 1) }
        until("gravando") { (Recorder.active[id]?.tape?.size ?: 0) > 1_400_000 }; ui.runOnIdle { vm.tab(Screen.Mine) }; see("Gravando agora"); shot("110-gravacoes"); Recorder.stop(id)
        until("pronta") { org.robolectric.shadows.ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS); vm.recordings.value.first { it.id == id }.state == Rec.DONE }; val r = vm.recordings.value.first { it.id == id }; assertEquals(r.bytes, java.io.File(r.file).length())
        ui.runOnIdle { vm.recAsk = r }; see("Assistir"); dshot("111-gravacao-menu"); ui.runOnIdle { vm.recAsk = null; vm.dropRecording(r) }; until("apagada") { !java.io.File(r.file).exists() && vm.recordings.value.none { it.id == id } }
    }
    @Test fun `lista de uma conexao pergunta antes de cortar a gravacao`() {
        app.repo; app.net.max = 1; launch(quiet = true); see("Destaques"); until("conexões") { vm.sources.value?.firstOrNull()?.connections == 1 }; val a = canal("100"); val b = canal("101")
        val f = java.io.File.createTempFile("fita", ".ts"); ui.runOnIdle { Recorder.active[7] = Recorder.Live(Recording(7, a.sourceId, a.rid, a.name, "Jornal", "", 0, Long.MAX_VALUE, Rec.ON), tv.sintonia.app.player.Tape(f, 1000, 0), tv.sintonia.app.player.Grabber(OkHttpClient(), emptyList(), "", tv.sintonia.app.player.Tape(f, 1000, 0))) }
        ui.runOnIdle { vm.preview(b) }; assertNull(vm.live.channel); ui.runOnIdle { vm.watch(b) }; see("Sua lista só aceita uma conexão"); waitDialog("Continuar gravando"); dshot("112-uma-conexao"); dkey(Key.DirectionCenter); assertNull(vm.clash); assertNull(vm.live.channel)
    }
    @Test fun `barra traz pausar, voltar no tempo e gravar`() {
        app.repo; app.net.archive = 2; launch(quiet = true); see("Destaques"); val c = canal("100"); assertEquals(2, c.archive); ui.runOnIdle { vm.watch(c) }; until("tela cheia") { vm.fullscreen }; see("Globo SP HD"); Thread.sleep(300); ui.waitForIdle(); key(Key.DirectionDown); waitFocus("Guia de TV"); see("Voltar no tempo"); shot("113-barra")
        walk("Voltar no tempo"); key(Key.DirectionCenter); see("O provedor guarda 2 dias"); see("Do começo"); shot("114-voltar"); waitFocus("Do começo"); key(Key.DirectionCenter); until("passado") { vm.live.past != null }; assertTrue(vm.live.shifted)
        until("pediu ao provedor") { org.robolectric.shadows.ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS); generateSequence { app.server.takeRequest(10, java.util.concurrent.TimeUnit.MILLISECONDS) }.any { "/timeshift/" in it.path!! || "timeshift.php" in it.path!! } }
    }
    /** O provedor respondeu "não existe" (404): nada de insistir por meio minuto antes de contar o motivo. */
    @Test fun `canal que nao existe mais falha logo e diz o motivo`() {
        app.repo; launch(quiet = true); see("Destaques"); val c = canal("100"); val t0 = android.os.SystemClock.elapsedRealtime(); ui.runOnIdle { vm.live.play(c) }
        until("falhou") { org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS); vm.live.status == tv.sintonia.app.player.LivePlayer.Status.FAILED }
        assertEquals(404, vm.live.refusal); val took = android.os.SystemClock.elapsedRealtime() - t0; assertTrue("levou $took ms", took < 20_000)
    }
    @Test fun `gravacao, geral e guia proprio nas configuracoes`() {
        launch(quiet = true); see("Destaques"); ui.runOnIdle { vm.tab(Screen.Settings) }; waitFocus("Listas"); shot("115-listas"); walk("Gravação", Key.DirectionDown); see("ONDE GUARDAR"); shot("116-gravacao"); walk("Controle dos pais", Key.DirectionDown); see("PROTEÇÃO POR PIN")
        ui.runOnIdle { vm.open(Screen.EditGuide(0)) }; see("Link do guia"); shot("117-guia")
    }
}
