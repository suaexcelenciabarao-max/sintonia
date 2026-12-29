package tv.sintonia.janela

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jetbrains.skia.Image
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * O trailer do YouTube toca no Edge que já vem no Windows, sem janela nenhuma: ele manda a imagem para cá e o som sai direto.
 * Como a imagem chega como desenho comum, os textos e efeitos da tela passam por cima dela, igual na TV.
 */
class Web(private val html: String, @Volatile var on: (String) -> Unit) {
    var frame by mutableStateOf<Image?>(null); private set
    var held = false
    private var ws: WebSocket? = null; private var n = 0; private var target = ""; private val wait = ArrayList<String>(); private var ready = false; @Volatile private var dead = false; private var turn = 0
    init { thread(isDaemon = true, name = "trailer") { try { open() } catch (e: Exception) { android.util.Log.w("Trailer", "não abriu", e); tell("erro") } } }
    private fun tell(s: String) = SwingUtilities.invokeLater { if (!dead) on(s) }
    private fun open() {
        val port = Edge.port(); val page = Edge.page(html)
        val o = Edge.http.newCall(Request.Builder().url("http://127.0.0.1:$port/json/new?about:blank").put(RequestBody.create(null, ByteArray(0))).build()).execute().use { JSONObject(it.body!!.string()) }
        target = o.getString("id"); if (dead) return Edge.shut(target)
        ws = Edge.http.newWebSocket(Request.Builder().url(o.getString("webSocketDebuggerUrl")).build(), object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { ws = w; cmd("Page.enable"); cmd("Runtime.enable"); cmd("Runtime.addBinding", JSONObject().put("name", "aviso"))
                cmd("Emulation.setDeviceMetricsOverride", JSONObject().put("width", W).put("height", H).put("deviceScaleFactor", 1).put("mobile", false)); cmd("Page.navigate", JSONObject().put("url", page)); cast(true) }
            override fun onMessage(w: WebSocket, t: String) { val m = JSONObject(t); when (m.optString("method")) {
                "Page.screencastFrame" -> { val p = m.getJSONObject("params"); cmd("Page.screencastFrameAck", JSONObject().put("sessionId", p.getInt("sessionId"))); val k = turn
                    val im = try { Image.makeFromEncoded(java.util.Base64.getDecoder().decode(p.getString("data"))).let { e -> org.jetbrains.skia.Bitmap().run { allocN32Pixels(e.width, e.height, true); org.jetbrains.skia.Canvas(this).drawImage(e, 0f, 0f); setImmutable(); e.close(); Image.makeFromBitmap(this) } } } catch (e: RuntimeException) { return }
                    SwingUtilities.invokeLater { if (!dead && !held && k == turn) frame = im } }
                "Runtime.bindingCalled" -> tell(m.getJSONObject("params").getString("payload"))
                "Page.loadEventFired" -> { val l = synchronized(wait) { ready = true; wait.toList().also { wait.clear() } }; l.forEach(::run) } } }
            override fun onFailure(w: WebSocket, e: Throwable, r: Response?) { if (!dead) tell("erro") }
        })
    }
    private fun cmd(m: String, p: JSONObject = JSONObject()) { ws?.send(JSONObject().put("id", synchronized(this) { ++n }).put("method", m).put("params", p).toString()) }
    private fun cast(x: Boolean) = if (x) cmd("Page.startScreencast", JSONObject().put("format", "jpeg").put("quality", 82).put("maxWidth", W).put("maxHeight", H)) else cmd("Page.stopScreencast")
    private fun run(js: String) = cmd("Runtime.evaluate", JSONObject().put("expression", js).put("userGesture", true))
    fun evaluateJavascript(js: String, x: Any?) { synchronized(wait) { if (!ready) { wait += js; return } }; run(js) }
    /** Fica guardado, sem imagem, até o próximo trailer. */
    fun hold() { held = true; turn++; frame = null; cast(false) }
    fun wake() { held = false; frame = null; turn++; cast(true) }
    fun destroy() { if (dead) return; dead = true; frame = null; thread(isDaemon = true) { Edge.shut(target); ws?.cancel() } }
    companion object { const val W = 1600; const val H = 900 }
}

private object Edge {
    val http = OkHttpClient.Builder().readTimeout(0, TimeUnit.SECONDS).connectTimeout(5, TimeUnit.SECONDS).build()
    private var proc: Process? = null; private var port = 0; private var site: com.sun.net.httpserver.HttpServer? = null; private val pages = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** A página só pode ser aberta por quem sabe o nome dela, e só neste computador. O YouTube recusa endereço em números: por isso "localhost". */
    fun page(html: String): String { val s = synchronized(this) { site ?: com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply { createContext("/") { x -> val b = pages[x.requestURI.path.drop(1)]?.toByteArray(); if (b == null) x.sendResponseHeaders(404, -1) else { x.responseHeaders["Content-Type"] = "text/html; charset=utf-8"; x.responseHeaders["Referrer-Policy"] = "strict-origin-when-cross-origin"; x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.write(b) }; x.close() }; start(); site = this } }
        val k = java.util.UUID.randomUUID().toString(); val o = "http://localhost:${s.address.port}"; pages[k] = html.replace("@ORIGEM@", o); return "$o/$k" }
    private fun exe(): String? = listOf("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA").mapNotNull { System.getenv(it) }.flatMap { listOf("$it/Microsoft/Edge/Application/msedge.exe", "$it/Google/Chrome/Application/chrome.exe") }.firstOrNull { File(it).exists() }
    @Synchronized fun port(): Int { if (proc?.isAlive == true && port > 0) return port
        val dir = File(Pasta.cache, "trailer").apply { mkdirs() }; val f = File(dir, "DevToolsActivePort"); f.delete()
        proc = ProcessBuilder(exe() ?: throw IOException("sem navegador"), "--headless=new", "--remote-debugging-port=0", "--remote-debugging-address=127.0.0.1", "--user-data-dir=${dir.path}", "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-sync", "--disable-background-networking", "--autoplay-policy=no-user-gesture-required", "--hide-scrollbars", "--window-size=${Web.W},${Web.H}", "--disable-features=Translate,msEdgeSidebarV2", "--lang=pt-BR", "about:blank").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        for (i in 0 until 100) { Thread.sleep(100); val p = f.takeIf { it.exists() }?.readLines()?.firstOrNull()?.trim()?.toIntOrNull(); if (p != null) { port = p; return p }; if (proc?.isAlive != true) break }
        stop(); throw IOException("o navegador não respondeu") }
    fun shut(id: String) { if (id.isNotEmpty() && proc?.isAlive == true) try { http.newCall(Request.Builder().url("http://127.0.0.1:$port/json/close/$id").build()).execute().close() } catch (_: IOException) { } }
    fun stop() { proc?.let { p -> p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }; proc = null; port = 0 }
    init { Shut.todo += { stop() } }
}
