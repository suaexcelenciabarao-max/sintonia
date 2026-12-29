package tv.sintonia.app

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import java.io.File

/** Baixar para assistir sem internet. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class BaixadosTest : UiBase() {
    private val web = MockWebServer(); private val body = ByteArray(3_000_000) { (it * 31 + it / 977).toByte() }; private val asked = java.util.Collections.synchronizedList(mutableListOf<String?>())
    private val d get() = app.repo.dao
    @After fun fim() { Downloads.beat = 1_000; web.shutdown() }
    private fun rede(on: Boolean = true, wifi: Boolean = true) { val m = app.getSystemService(ConnectivityManager::class.java); if (!on) { shadowOf(m).setDefaultNetworkActive(false); shadowOf(m).setActiveNetworkInfo(null); return }
        val n = org.robolectric.shadow.api.Shadow.newInstanceOf(NetworkCapabilities::class.java); shadowOf(n).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET); if (wifi) shadowOf(n).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) else shadowOf(n).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED); shadowOf(m).setNetworkCapabilities(m.activeNetwork, n) }
    /** [cut]: em quantos pedidos a conexão cai no meio. [resume]: o servidor aceita continuar de onde parou. */
    private fun serve(cut: Int = 0, resume: Boolean = true, slow: Boolean = false, content: ByteArray = body) { var left = cut
        web.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse { val range = r.getHeader("Range"); asked += range; val from = if (resume) range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0 else 0
            if (from >= content.size) return MockResponse().setResponseCode(416)
            return MockResponse().setHeader("Content-Type", "video/mp4").setBody(Buffer().write(content, from, content.size - from)).apply { if (range != null && resume) { setResponseCode(206); setHeader("Content-Range", "bytes $from-${content.size - 1}/${content.size}") }
                if (left > 0) { left--; socketPolicy = SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY }; if (slow) throttleBody(200_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS) } } } }
    private fun lista(connections: Int = 0) = runBlocking { val s = d.addSource(Source(name = "L", type = SourceType.M3U, url = web.url("/l").toString(), connections = connections, listAt = 1)); s }
    private fun filme(s: Long, cat: String = "Filmes") = Saved(s, Kind.MOVIE, "f1", title = "Filme A", category = cat, ref = web.url("/f1.mp4").toString(), ext = "mp4")
    private var ends = 0
    private fun baixa(): Job = CoroutineScope(Dispatchers.Default).launch { Downloads.work(app, {}) { ends++ } }
    private fun um() = Downloads.list.first()
    private fun espera(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!ok()) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); if (System.currentTimeMillis() > end) fail("esperava $what: ${Downloads.list}"); Thread.sleep(10) } }
    private fun veio() = File(um().file + ".baixando").length()
    private fun pronto() { rede(); Downloads.beat = 20; Downloads.load(app) }

    @Test fun `cai no meio e continua de onde parou`() { pronto(); serve(cut = 2); Downloads.add(app, listOf(filme(lista()))); baixa(); espera("pronto") { um().state == Saved.DONE }
        assertArrayEquals(body, File(um().file).readBytes()); assertEquals(3, asked.size); assertNull(asked[0]); assertTrue("retomou: $asked", asked[1]!!.removePrefix("bytes=").removeSuffix("-").toInt() > 0); espera("avisou") { ends == 1 }; assertFalse(File(um().file + ".baixando").exists()) }
    @Test fun `servidor que nao retoma recomeca sem estragar o arquivo`() { pronto(); serve(cut = 1, resume = false); Downloads.add(app, listOf(filme(lista()))); baixa(); espera("pronto") { um().state == Saved.DONE }; assertArrayEquals(body, File(um().file).readBytes()) }
    @Test fun `arquivo trocado no servidor joga fora o pedaco antigo`() { pronto(); serve(slow = true); Downloads.add(app, listOf(filme(lista()))); val j = baixa(); espera("pedaço") { um().total > 0 && veio() > 0 }; val other = ByteArray(2_500_000) { (it * 7).toByte() }
        Downloads.pause(um().key); espera("parou") { j.isCompleted }; File(um().file + ".baixando").writeBytes(body.copyOf(1_000_000)); asked.clear(); serve(content = other); assertEquals(body.size.toLong(), um().total); Downloads.resume(app, um().key); baixa(); espera("pronto") { um().state == Saved.DONE }; assertArrayEquals(other, File(um().file).readBytes()) }
    @Test fun `recusas viram explicacao e nao ficam tentando`() { pronto(); val s = lista(); web.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest) = if ("f1" in r.path!!) MockResponse().setHeader("Content-Type", "text/html").setBody("<html>") else MockResponse().setResponseCode(404) }
        Downloads.add(app, listOf(filme(s), filme(s).copy(rid = "f2", ref = web.url("/f2.mp4").toString()), filme(s).copy(rid = "f3", ref = web.url("/x.m3u8").toString()))); val j = baixa(); espera("fim") { j.isCompleted }
        assertEquals(listOf(Downloads.NEVER, "O provedor não tem mais este arquivo", Downloads.NEVER), Downloads.list.map { it.note }); assertTrue(Downloads.list.all { it.state == Saved.FAILED }) }
    @Test fun `espera o wifi, e a pessoa pode liberar os dados moveis`() { pronto(); serve(); rede(wifi = false); Downloads.add(app, listOf(filme(lista()))); baixa(); espera("aviso") { um().note == "Esperando o Wi-Fi" }; Thread.sleep(200); assertTrue(asked.isEmpty())
        Downloads.onlyWifi(app, false); espera("pronto") { um().state == Saved.DONE }; assertArrayEquals(body, File(um().file).readBytes()) }
    @Test fun `com uma conexao so, assistir passa na frente`() { pronto(); serve(slow = true); val s = lista(1); Downloads.add(app, listOf(filme(s))); val j = baixa(); espera("vindo") { veio() > 0 }
        assertFalse("outra lista não atrapalha", Downloads.hold(s + 9)); espera("soltou") { Downloads.hold(s) }; espera("na espera") { um().state == Saved.WAIT && um().note.startsWith("Continua quando") }; assertFalse(j.isCompleted); assertTrue(File(um().file + ".baixando").length() > 0); j.cancel(); espera("fim") { j.isCompleted } }
    @Test fun `pausar guarda o pedaco e apagar nao deixa nada`() { pronto(); serve(slow = true); Downloads.add(app, listOf(filme(lista()))); var j = baixa(); espera("vindo") { veio() > 300_000 }; Downloads.pause(um().key); espera("parou") { j.isCompleted }; assertEquals(Saved.PAUSED, um().state); val f = File(um().file + ".baixando"); assertTrue(f.length() > 0)
        assertEquals("já está na lista", 0, Downloads.add(app, listOf(um()))); Downloads.resume(app, um().key); j = baixa(); espera("vindo") { um().state == Saved.ON }; Downloads.remove(um().key); espera("acabou") { j.isCompleted }; assertTrue(Downloads.list.isEmpty()); assertTrue("sobrou: ${f.parentFile!!.list()!!.toList()}", f.parentFile!!.list()!!.isEmpty()) }

    // ---------- na tela ----------
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasContentDescription(t) or hasAnyDescendant(hasText(t)))).onFirst().performClick(); ui.waitForIdle() }
    private fun titulo(kind: Int) = runBlocking { val ids = d.enabledIds(); d.categories(ids, kind).flatMap { d.byCategory(ids, kind, it.category, 99) }.first { !Highlights.isAdult(it.category) } }
    private fun guarda(s: Saved, state: Int = Saved.DONE) { Downloads.add(app, listOf(s)); val x = Downloads.list.first { it.key == s.key }; if (state == Saved.DONE) { File(x.file).writeBytes(body); val f = File(app.filesDir, "baixados.json"); val a = org.json.JSONArray(f.readText()); for (n in 0 until a.length()) a.getJSONObject(n).let { if (it.getString("r") == s.rid && it.getInt("n") == s.number) it.put("state", Saved.DONE) }; f.writeText(a.toString()); Downloads::class.java.getDeclaredField("root").apply { isAccessible = true }.set(Downloads, ""); Downloads.load(app) } else Downloads.pause(x.key) }
    @Test fun `filme baixado toca do celular e aparece em Baixados`() { rede(); launch(); see("No ar agora"); val m = titulo(Kind.MOVIE); ui.runOnIdle { vm.open(Screen.Details(m)) }; see("Baixar"); shot("c30-ficha-baixar"); toca("Baixar"); until("na fila") { Downloads.list.size == 1 }; see("Na fila")
        val s = um(); assertEquals(m.rid, s.ref); assertFalse("sem endereço nem senha guardados", "http" in File(app.filesDir, "baixados.json").readText().replace(s.art, "").replace("\\/", "/").replace(s.art, "")); guarda(s); Downloads.remove(s.key); guarda(s)
        ui.runOnIdle { vm.playMovie(m, 0) }; until("tocando") { vm.stack.last() is Screen.Play }; assertTrue(Downloads.local((vm.stack.last() as Screen.Play).items[0].url)); ui.runOnIdle { vm.back(); vm.open(Screen.Saved) }; see("Ocupam"); see(m.title); shot("c31-baixados") }
    @Test fun `serie baixa a temporada e toca sem internet`() { rede(); launch(); see("No ar agora"); val x = titulo(Kind.SERIES); val eps = runBlocking { app.repo.episodes(x) }; assertTrue(eps.size > 1); ui.runOnIdle { vm.open(Screen.Details(x)) }; see("Temporada 1"); toca("Baixar"); see("Só o episódio"); shot("c32-baixar-serie"); val all = ui.onAllNodes(hasText("episódios", substring = true) and hasClickAction() or (hasClickAction() and hasAnyDescendant(hasText("episódios", substring = true)))).fetchSemanticsNodes().size; assertTrue(all > 0)
        ui.runOnIdle { vm.download(x, eps) }; until("na fila") { Downloads.list.size == eps.size }; assertTrue("só o número do episódio: ${um().ref}", "/" !in um().ref); val l = Downloads.list; l.take(2).forEach { guarda(it) }; runBlocking { assertTrue(eps[0].url == app.repo.fileUrl(l[0])) }
        app.server.shutdown(); ui.runOnIdle { vm.changed(); vm.playSaved(Downloads.list.first { it.state == Saved.DONE }) }; until("tocando") { vm.stack.last() is Screen.Play }; val p = vm.stack.last() as Screen.Play; assertEquals(2, p.items.size); assertTrue(p.items.all { Downloads.local(it.url) }) }
    @Test fun `sem internet o caminho aparece, e o PIN esconde o que e protegido`() { rede(); launch(); see("No ar agora"); val m = titulo(Kind.MOVIE); guarda(Saved(m.sourceId, Kind.MOVIE, m.rid, title = m.title, category = m.category, ref = m.rid, ext = "mp4")); guarda(Saved(m.sourceId, Kind.MOVIE, "zz", title = "Nome Secreto", category = "XXX Adultos", ref = "zz", ext = "mp4")); vm.parents.set("1234"); vm.parents.lock()
        rede(on = false); val m2 = app.getSystemService(ConnectivityManager::class.java); if (m2.activeNetwork == null) { see("Ver baixados"); shot("c33-sem-internet"); toca("Ver baixados") } else ui.runOnIdle { vm.open(Screen.Saved) }
        see("Toque e digite o PIN"); see(m.title); assertTrue(ui.onAllNodesWithText("Nome Secreto", substring = true).fetchSemanticsNodes().isEmpty()); shot("c34-protegido"); val x = Downloads.list.first { it.rid == "zz" }; ui.runOnIdle { vm.playSaved(x) }; until("pede o PIN") { vm.pinFor != null }; assertFalse(vm.stack.last() is Screen.Play)
        assertFalse("na notificação também não", Downloads.note(app, x).extras.getCharSequence("android.title").toString().contains("Secreto")) }
    @Test fun `infantil so ve o que esta liberado e nao baixa nem apaga`() { rede(); app.repo; app.net.kids = true; launch(); see("No ar agora"); var p: Profile? = null; vm.parents.set("1234"); val m = titulo(Kind.MOVIE); guarda(Saved(m.sourceId, Kind.MOVIE, "zz", title = "Coisa de Adulto", category = "Categoria fechada", ref = "zz", ext = "mp4"))
        ui.runOnIdle { vm.saveProfile(Profile(name = "Lia", color = 3, icon = "pata", kids = true)) { p = it } }; until("perfil") { p != null }; ui.runOnIdle { vm.enter(p!!) }; see("Oi, Lia!"); assertTrue(vm.saved.isEmpty()); assertTrue(ui.onAllNodesWithContentDescription("Baixados").fetchSemanticsNodes().isEmpty()) }
}
