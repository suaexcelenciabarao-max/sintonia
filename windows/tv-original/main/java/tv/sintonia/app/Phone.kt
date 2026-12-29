package tv.sintonia.app

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.*
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/** Um campo que a pessoa preenche no celular. */
data class Ask(val id: String, val label: String, val value: String = "", val secret: Boolean = false, val url: Boolean = false, /** título de um grupo de campos, antes deste */ val head: String = "")

/**
 * Uma página pequena servida pela própria TV, para escrever pelo celular na mesma rede Wi-Fi.
 * Só existe enquanto o QR code está na tela, e só responde a quem tem o código sorteado que vai no endereço.
 */
class Phone(private val title: String, private val asks: List<Ask>, private val button: String, private val host: InetAddress, /** o que fazer antes de preencher */ private val steps: List<String> = emptyList(), /** nome e endereço de um botão que abre outra página */ private val link: Pair<String, String>? = null, private val got: (Map<String, String>) -> Unit) {
    private val key = key()
    private var server: ServerSocket? = null; private var job: Job? = null
    val address get() = server?.let { "http://${host.hostAddress}:${it.localPort}/$key" }

    /** Falso quando a rede não deixa. */
    fun start(scope: CoroutineScope): Boolean {
        val s = try { ServerSocket(0, 8, host) } catch (e: IOException) { return false }; server = s
        job = scope.launch(Dispatchers.IO) { while (isActive) { val c = try { s.accept() } catch (e: IOException) { break }; launch { try { c.soTimeout = 8_000; c.use { serve(it) } } catch (e: IOException) { } } } }
        return true
    }
    fun stop() { try { server?.close() } catch (_: IOException) { }; job?.cancel(); server = null }

    private suspend fun serve(c: Socket) {
        val i = c.getInputStream().buffered(); val first = line(i).split(' '); var size = 0; var n = 0
        while (true) { val h = line(i); if (h.isEmpty()) break; if (++n > 60) return; if (h.startsWith("Content-Length:", true)) size = h.substringAfter(':').trim().toIntOrNull() ?: 0 }
        fun send(code: String, body: String) { val b = body.toByteArray(); c.getOutputStream().apply { write("HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() } }
        if (first.size < 2 || first[1].substringBefore('?') != "/$key") return send("404 Not Found", page("<p>Esta página não vale mais. Leia de novo o código que está na TV.</p>"))
        if (first[0] != "POST") return send("200 OK", form(""))
        if (size !in 1..16_000) return send("413 Payload Too Large", page("<p>Texto grande demais.</p>"))
        val raw = ByteArray(size); var at = 0; while (at < size) { val k = i.read(raw, at, size - at); if (k < 0) return; at += k }
        val all = read(String(raw)); send("200 OK", form("<p class=ok>Enviado. Olhe a TV.</p>"))
        withContext(Dispatchers.Main) { got(asks.associate { it.id to all[it.id].orEmpty().trim().take(2_000) }) }
    }

    private fun form(top: String) = page(top + (if (steps.isEmpty()) "" else "<ol>" + steps.joinToString("") { "<li>${esc(it)}</li>" } + "</ol>") + (link?.let { (t, u) -> "<a class=go target=_blank rel=\"noopener noreferrer\" href=\"${esc(u)}\">${esc(t)}</a>" } ?: "") + "<form method=post autocomplete=off>" + asks.joinToString("") { a -> (if (a.head.isEmpty()) "" else "<h2>${esc(a.head)}</h2>") + "<label>${esc(a.label)}<input name=\"${a.id}\" value=\"${esc(a.value)}\" type=\"${if (a.secret) "password" else "text"}\"${if (a.url) " inputmode=url" else ""} autocapitalize=none autocorrect=off spellcheck=false></label>" } + "<button>${esc(button)}</button></form>")
    private fun page(body: String) = page(title, body)

    companion object {
        /** Sem letras que se confundem: o endereço também pode ser digitado. */
        private const val ABC = "abcdefghjkmnpqrstuvwxyz23456789"
        fun key() = java.security.SecureRandom().let { r -> (1..8).map { ABC[r.nextInt(ABC.length)] }.joinToString("") }
        fun line(i: InputStream): String { val b = StringBuilder(); while (true) { val c = i.read(); if (c < 0 || c == 10) break; if (c != 13) b.append(c.toChar()); if (b.length > 4_000) throw IOException("linha grande demais") }; return b.toString() }
        fun page(title: String, body: String) = """<!DOCTYPE html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Sintonia</title><style>body{margin:0;background:#0B0D12;color:#F4F6FA;font:17px/1.4 system-ui,sans-serif}main{max-width:460px;margin:auto;padding:28px 20px}h1{font-size:24px;margin:0 0 20px}label{display:block;color:#B4BCCB;font-size:15px;margin-bottom:16px}input{box-sizing:border-box;width:100%;margin-top:6px;padding:14px;border:1px solid #3a4252;border-radius:12px;background:#171B23;color:#F4F6FA;font-size:17px}input:focus{outline:2px solid #FF6A4D}button{width:100%;padding:15px;border:0;border-radius:30px;background:#FF6A4D;color:#0B0D12;font-size:18px;font-weight:600}h2{font-size:18px;margin:26px 0 12px}ol{padding-left:22px}li{margin-bottom:9px}.go{display:block;text-align:center;padding:14px;margin:18px 0 24px;border:1px solid #FF6A4D;border-radius:30px;color:#FF6A4D;font-weight:600;text-decoration:none}.ok{background:#173524;padding:12px 14px;border-radius:12px}</style></head><body><main><h1>${esc(title)}</h1>$body</main></body></html>"""
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun read(body: String): Map<String, String> = body.split('&').filter { it.isNotEmpty() }.associate { p -> try { URLDecoder.decode(p.substringBefore('='), "UTF-8") to URLDecoder.decode(p.substringAfter('=', ""), "UTF-8") } catch (e: IllegalArgumentException) { "" to "" } }
        /** só para os testes, que não têm rede */
        internal var forced: InetAddress? = null
        /** O endereço da TV na rede de casa; nulo sem rede. */
        fun home(c: Context): InetAddress? { forced?.let { return it }; val m = c.getSystemService(ConnectivityManager::class.java); return m.getLinkProperties(m.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress } }
    }
}
