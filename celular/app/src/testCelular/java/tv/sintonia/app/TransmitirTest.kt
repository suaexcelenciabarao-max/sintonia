package tv.sintonia.app

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.robolectric.annotation.Config
import tv.sintonia.app.cast.*
import tv.sintonia.app.data.*
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.URL
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/** Um Chromecast de mentira: fala a língua do de verdade e busca o vídeo no celular. */
class FakeCast : AutoCloseable {
    private val ctx = SSLContext.getInstance("TLS").apply { val k = KeyStore.getInstance("PKCS12").apply { load(FakeCast::class.java.getResourceAsStream("/tv.p12"), "mentira".toCharArray()) }; init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(k, "mentira".toCharArray()) }.keyManagers, null, null) }
    private val server = ctx.serverSocketFactory.createServerSocket(0, 5, InetAddress.getByName("127.0.0.1")); val port get() = server.localPort
    val asked = java.util.concurrent.CopyOnWriteArrayList<JSONObject>(); val oops = java.util.concurrent.CopyOnWriteArrayList<String>(); @Volatile var refuse: (String) -> Boolean = { false }; @Volatile private var s: SSLSocket? = null
    @Volatile var state = "IDLE"; @Volatile var at = 0.0; @Volatile var id = 0; @Volatile var level = .4; private var loaded = JSONObject()
    init { Thread { try { while (true) { val c = server.accept() as SSLSocket; s = c; Thread { try { talk(c) } catch (e: Exception) { oops += e.toString() } }.start() } } catch (_: java.io.IOException) { } }.start() }
    fun say(space: String, m: JSONObject, from: String = "receiver-0") { val b = Wire.write(from, "*", space, m.toString()); val o = s!!.outputStream; synchronized(o) { o.write(java.nio.ByteBuffer.allocate(4).putInt(b.size).array() + b); o.flush() } }
    private fun receiver(n: Int, app: Boolean = true) = say(Chrome.RECEIVER, JSONObject().put("type", "RECEIVER_STATUS").put("requestId", n).put("status", JSONObject().put("volume", JSONObject().put("level", level).put("muted", false)).apply { if (app) put("applications", JSONArray().put(JSONObject().put("appId", Chrome.PLAYER).put("sessionId", "s1").put("transportId", "t1"))) }))
    fun media(why: String = "", n: Int = 0) = say(Chrome.MEDIA, JSONObject().put("type", "MEDIA_STATUS").put("requestId", n).put("status", JSONArray().put(JSONObject().put("mediaSessionId", id).put("playerState", state).put("currentTime", at).put("media", loaded).apply { if (why.isNotEmpty()) put("idleReason", why) })), "t1")
    private fun talk(c: SSLSocket) { val i = DataInputStream(c.inputStream)
        while (true) { val b = ByteArray(i.readInt()); i.readFully(b); val (_, _, t) = Wire.read(b)!!; val m = JSONObject(t); val n = m.optInt("requestId"); if (m.getString("type") !in setOf("GET_STATUS", "PING")) asked += m
            when (m.getString("type")) { "PING" -> say(Chrome.HEART, JSONObject().put("type", "PONG")); "LAUNCH" -> { receiver(n, false); receiver(n) }
                "LOAD" -> { val x = m.getJSONObject("media"); if (refuse(x.getString("contentId"))) say(Chrome.MEDIA, JSONObject().put("type", "LOAD_FAILED").put("requestId", n), "t1") else { id++; loaded = x; if (x.getString("streamType") != "LIVE") x.put("duration", 600.0); at = m.optDouble("currentTime"); state = "PLAYING"; media(n = n) } }
                "GET_STATUS" -> if (id > 0) media(n = n); "PAUSE" -> { state = "PAUSED"; media(n = n) }; "PLAY" -> { state = "PLAYING"; media(n = n) }; "SEEK" -> { at = m.getDouble("currentTime"); media(n = n) }
                "SET_VOLUME" -> { level = m.getJSONObject("volume").getDouble("level"); receiver(n) } } } }
    override fun close() { server.close(); s?.close() }
}

@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class TransmitirTest : UiBase() {
    private val d get() = app.repo.dao; private val tv = FakeCast(); private val sala get() = Tv("TV da Sala", "127.0.0.1", tv.port, "Chromecast")
    private fun canal(n: String) = runBlocking { val ids = d.enabledIds(); d.categories(ids, Kind.LIVE).flatMap { d.byCategory(ids, Kind.LIVE, it.category, 99) }.first { it.name.startsWith(n) } }
    private fun filme() = runBlocking { val ids = d.enabledIds(); d.categories(ids, Kind.MOVIE).flatMap { d.byCategory(ids, Kind.MOVIE, it.category, 99) }.first() }
    private fun quadro(n: String) { Thread.sleep(500); ui.waitForIdle(); ui.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/$n.png") }
    /** Com o relógio andando: as pausas do app também passam. */
    private fun ate(o: String, ok: () -> Boolean) = until(o) { org.robolectric.shadows.ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS); ok() }
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasContentDescription(t) or hasAnyDescendant(hasText(t)))).onLast().performClick(); ui.waitForIdle() }
    private val ts = javaClass.getResourceAsStream("/canal.ts")!!.readBytes()
    private fun get(u: String, range: String? = null) = (URL(u).openConnection() as java.net.HttpURLConnection).run { if (range != null) setRequestProperty("Range", range); responseCode to (if (responseCode < 400) inputStream.readBytes() else ByteArray(0)) }
    /** O provedor manda o canal de mentira e, nos filmes, um arquivo qualquer. */
    private fun provedor() { val old = app.server.dispatcher; app.server.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse { val p = r.requestUrl!!.encodedPath
        return when { p.startsWith("/live/") && p.endsWith(".ts") -> MockResponse().setBody(Buffer().write(ts)); p.startsWith("/movie/") -> { val f = ByteArray(5000) { it.toByte() }; val g = Handoff.part(r.getHeader("Range").orEmpty(), 5000); if (g == null) MockResponse().setBody(Buffer().write(f)) else MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes ${g.first}-${g.last}/5000").setBody(Buffer().write(f, g.first.toInt(), (g.last - g.first + 1).toInt())) }; else -> old.dispatch(r) } } } }
    @Before fun antes() { Phone.forced = InetAddress.getByName("127.0.0.1"); Caster.seek = { _, _, f -> f(sala) } }
    @After fun depois() { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Caster.stop(); Phone.forced = null; tv.close() }

    @Test fun `le a resposta de um chromecast e ignora caixa de som`() {
        fun nome(s: String) = s.split('.').fold(ByteArray(0)) { a, p -> a + p.toByteArray().size.toByte() + p.toByteArray() } + 0
        fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
        fun pacote(ca: String): ByteArray { val alvo = nome("Chromecast-abc._googlecast._tcp.local"); val txt = listOf("id=abc", "md=Chromecast", "fn=TV da Sala é boa", "ca=$ca").fold(ByteArray(0)) { a, s -> a + s.toByteArray().size.toByte() + s.toByteArray() }
            fun rr(n: ByteArray, t: Int, v: ByteArray) = n + u16(t) + u16(0x8001) + byteArrayOf(0, 0, 0, 120) + u16(v.size) + v
            return byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 3) + rr(nome("_googlecast._tcp.local"), 12, byteArrayOf(0xC0.toByte(), 12) .let { alvo }) + rr(alvo, 16, txt) + rr(alvo, 33, u16(0) + u16(0) + u16(8009) + nome("abc.local")) + rr(nome("abc.local"), 1, byteArrayOf(192.toByte(), 168.toByte(), 0, 77)) }
        assertEquals(Tv("TV da Sala é boa", "192.168.0.77", 8009, "Chromecast"), Finder.answer(pacote("201221"), "192.168.0.77")); assertNull(Finder.answer(pacote("199172"), "192.168.0.78")); assertNull(Finder.answer(byteArrayOf(1, 2, 3), "x"))
        assertEquals(sala, Tv.unpack(sala.pack()))
    }
    @Test fun `corta o canal em pedacos que comecam em quadro completo`() { val dir = File(app.cacheDir, "corte"); val r = Reel(dir); var i = 0; while (i < ts.size) { val n = minOf(1000, ts.size - i); assertTrue(r.write(ts, i, n)); i += n }
        assertTrue("${r.made}", r.made >= 3); val l = r.list(); println(l); assertTrue(l.startsWith("#EXTM3U")); Regex("#EXTINF:([\\d.]+)").findAll(l).forEach { assertTrue(it.value, it.groupValues[1].toDouble() in 2.9..4.1) }
        File(System.getProperty("java.io.tmpdir"), "sintonia-pedaco.ts").writeBytes(r.part(1)!!.readBytes()); val b = r.part(1)!!.readBytes(); assertEquals(0, b.size % 188); assertEquals(0x47, b[0].toInt()); assertEquals("começa pela tabela", 0, (b[1].toInt() and 31 shl 8) or b[2].toInt())
        // O canal recomeçou do zero: a TV precisa saber.
        i = 0; while (i < ts.size) { val n = minOf(1000, ts.size - i); r.write(ts, i, n); i += n }; assertTrue(r.list(), "#EXT-X-DISCONTINUITY\n" in r.list()); r.clear(); assertFalse(dir.exists()); assertFalse(r.write(ts, 0, 188)) }

    @Test fun `conversa com o chromecast`() { val said = java.util.concurrent.CopyOnWriteArrayList<Report>(); val k = Chrome(Lan(null, InetAddress.getByName("127.0.0.1")), sala) { said += it }
        try { val s = java.net.Socket("127.0.0.1", tv.port); s.close(); assertTrue("abriu; tv: ${tv.oops}", k.open()) } finally { println("tv: ${tv.asked} ${tv.oops} $said") }
        k.load(Media("http://x/a.mp4", "video/mp4", "Filme", "", "", false, 5_000)); val e = System.currentTimeMillis() + 5_000; while (said.isEmpty() && System.currentTimeMillis() < e) Thread.sleep(20); assertEquals(Report(Report.State.PLAYING, 5_000, 600_000, 40), said.last()); k.close() }

    @Test fun `canal vai para a tv e volta`() {
        launch(); see("No ar agora"); provedor(); val c = canal("ESPN"); quadro("t01-inicio"); ui.runOnIdle { vm.watch(c) }; ate("canal") { vm.fullscreen && Stage.now() != null }; ui.waitForIdle(); quadro("t02-botao-no-canal")
        toca("Jogar para a TV"); see("TV da Sala"); quadro("t03-lista"); toca("TV da Sala"); ate("mandou") { tv.asked.any { it.getString("type") == "LOAD" } }; ate("passando") { Caster.state == Caster.State.PLAYING }
        assertFalse("o celular parou", Stage.playing); assertEquals(c.id, Caster.live?.id); see("Continuar no celular"); quadro("t04-controle")
        val m = tv.asked.first { it.getString("type") == "LOAD" }.getJSONObject("media"); assertEquals("LIVE", m.getString("streamType")); val u = m.getString("contentId"); assertTrue(u, u.startsWith("http://127.0.0.1:") && u.endsWith("/ao-vivo.m3u8")); assertFalse("a senha não vai para a TV", "/a/b/" in u)
        val l = String(get(u).second); val p = l.lines().first { it.endsWith(".ts") }; assertEquals(0x47, get(u.substringBeforeLast('/') + "/" + p).second[0].toInt()); assertEquals("sem o código não abre", 404, get(u.replaceAfter("//127.0.0.1", ":" + URL(u).port + "/x/1/ao-vivo.m3u8")).first)
        ui.runOnIdle { Caster.panel = false }; ui.waitForIdle(); see("Passando em TV da Sala"); quadro("t05-barrinha")
        toca("Pausar"); ate("pausou") { tv.state == "PAUSED" && Caster.state == Caster.State.PAUSED }; ui.runOnIdle { Caster.louder(5) }; ate("volume") { tv.level > .44 }
        val o = canal("SporTV"); ui.runOnIdle { vm.watch(o) }; ate("trocou") { tv.id == 2 && Caster.live?.id == o.id && Caster.state == Caster.State.PLAYING }; assertFalse(Stage.playing)
        toca("Passando na TV"); see("Continuar no celular"); toca("Continuar no celular"); ate("voltou") { !Caster.on && vm.fullscreen && vm.live.channel?.id == o.id }; ate("parou na tv") { tv.asked.any { it.getString("type") == "STOP" && it.has("sessionId") } }
    }
    @Test fun `filme direto e depois pelo celular`() {
        launch(); see("No ar agora"); provedor(); val f = filme(); tv.refuse = { "/movie/" in it }; ui.runOnIdle { Caster.pick(vm, sala) }; until("ligou") { Caster.state == Caster.State.READY }; ui.waitForIdle(); quadro("t06-pronto")
        ui.runOnIdle { vm.playMovie(f, 120_000) }; until("passou pelo celular") { Caster.state == Caster.State.PLAYING }; val loads = tv.asked.filter { it.getString("type") == "LOAD" }; assertEquals(2, loads.size); assertEquals(120.0, loads[1].getDouble("currentTime"), .1)
        val u = loads[1].getJSONObject("media").getString("contentId"); assertTrue(u, u.startsWith("http://127.0.0.1:") && "/filme." in u); val (k, b) = get(u, "bytes=100-199"); assertEquals(206, k); assertEquals(100, b.size); assertEquals(100, b[0].toInt()); assertNull("sem tela de filme no celular", vm.stack.lastOrNull() as? Screen.Play)
        see("Continuar no celular"); quadro("t07-filme"); ui.runOnIdle { Caster.jump(10_000) }; until("andou") { tv.at in 129.0..133.0 }
        tv.state = "IDLE"; tv.media("ERROR"); until("falhou") { Caster.state == Caster.State.FAILED }; quadro("t08-falhou")
        ui.runOnIdle { Caster.stop() }; until("saiu") { !Caster.on }; until("guardou o ponto") { runBlocking { d.progressOf(f.sourceId, f.kind, f.rid).any { it.position > 100_000 } } }
    }
    @Test fun `tv desligada nao atrapalha`() { launch(); see("No ar agora"); val c = canal("ESPN"); ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; tv.close(); ui.runOnIdle { Caster.pick(vm, sala) }; until("avisou") { !Caster.on }; see("Não consegui falar com TV da Sala"); assertTrue(vm.fullscreen); assertNotNull(vm.live.channel) }

    @Test fun `tv samsung ou lg`() { val got = java.util.concurrent.CopyOnWriteArrayList<String>(); var st = "STOPPED"; val s = MockWebServer(); s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse { val a = r.getHeader("SOAPACTION").orEmpty().substringAfter('#').trim('"'); val b = r.body.readUtf8(); got += "$a $b"
        when (a) { "Play" -> st = "PLAYING"; "Pause" -> st = "PAUSED_PLAYBACK"; "Stop" -> st = "STOPPED" }; return MockResponse().setBody(when (a) { "GetTransportInfo" -> "<CurrentTransportState>$st</CurrentTransportState>"; "GetPositionInfo" -> "<TrackDuration>01:00:00</TrackDuration><RelTime>00:01:05</RelTime>"; "GetVolume" -> "<CurrentVolume>12</CurrentVolume>"; else -> "<ok/>" }) } }; s.start(InetAddress.getByName("127.0.0.1"), 0)
        val x = """<root><device><friendlyName>Samsung &amp; Cia</friendlyName><manufacturer>Samsung</manufacturer><serviceList><service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc</controlURL></service><service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/av</controlURL></service></serviceList></device></root>"""
        val t = Finder.device(x, URL("http://127.0.0.1:${s.port}/d.xml"))!!; assertEquals("Samsung & Cia", t.name); assertFalse(t.chrome); val said = java.util.concurrent.CopyOnWriteArrayList<Report>(); val k = Soap(Lan(null, InetAddress.getByName("127.0.0.1")), t) { said += it }
        assertTrue(k.open()); k.load(Media("http://x/a?b=1&c=2", "video/mp4", "Tom & Jerry", "", "", false, 90_000)); k.ask(); val r = said.last(); assertEquals(Report.State.PLAYING, r.state); assertEquals(65_000, r.pos); assertEquals(3_600_000, r.length); assertEquals(12, r.volume)
        assertTrue("volta ao ponto", got.any { it.startsWith("Seek") && "00:01:30" in it }); assertTrue(got.any { it.startsWith("SetAVTransportURI") && "a?b=1&amp;c=2" in it }); k.pause(); k.ask(); assertEquals(Report.State.PAUSED, said.last().state); k.close(); assertTrue(got.last().startsWith("Stop")); s.shutdown() }

    @Test fun `efeitos de sintonia`() { launch(); see("No ar agora"); val f = filme(); app.server.dispatcher.let { old -> app.server.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest) = if (r.path!!.startsWith("/movie/")) MockResponse().setResponseCode(404) else old.dispatch(r) } }; ui.runOnIdle { vm.playMovie(f, 0) }; until("abriu") { vm.stack.last() is Screen.Play }; shot("t10-filme-carregando"); until("falhou") { org.robolectric.shadows.ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS); ui.onAllNodesWithText("SINAL PERDIDO", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }; shot("t11-filme-falhou"); ui.runOnIdle { vm.back() }
        val c = canal("ESPN"); ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; shot("t12-canal-abrindo"); ui.runOnIdle { vm.live.fail() }; see("FORA DO AR"); shot("t13-fora-do-ar") }
}
