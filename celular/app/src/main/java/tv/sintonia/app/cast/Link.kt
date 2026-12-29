package tv.sintonia.app.cast

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** O que mandar para a TV. */
class Media(val url: String, val type: String, val title: String, val text: String, val art: String, val live: Boolean, val from: Long)
/** O que a TV diz que está fazendo. Tempos em milésimos; [volume] de 0 a 100, ou -1 se ela não diz. */
data class Report(val state: State, val pos: Long = 0, val length: Long = 0, val volume: Int = -1) { enum class State { LOADING, PLAYING, PAUSED, ENDED, FAILED, /** a conversa caiu, ou outra pessoa assumiu a TV */ GONE } }

/** A conversa com uma TV. Tudo aqui trava: chamar fora da linha principal. */
interface Link {
    /** Falso se ela não respondeu. */
    fun open(): Boolean
    fun load(m: Media); fun play(); fun pause(); fun seek(ms: Long); fun volume(v: Int)
    /** pede notícias; elas chegam pelo aviso */
    fun ask()
    /** Para o que estiver passando e desliga a conversa. */
    fun close()
}

/** Chromecast e Google TV: mensagens curtas por uma conexão cifrada, com o tocador que já vem em todos eles. */
class Chrome(private val lan: Lan, private val tv: Tv, private val tell: (Report) -> Unit) : Link {
    private var s: Socket? = null; private val lock = Any(); private var id = 0
    @Volatile private var app = ""; @Volatile private var session = ""; @Volatile private var media = -1; @Volatile private var floor = -1; @Volatile private var volume = -1; @Volatile private var shut = false; @Volatile private var loading = 0; @Volatile private var length = 0L
    private val ready = CountDownLatch(1); @Volatile private var heard = 0L

    override fun open(): Boolean { try {
        val raw = lan.net?.socketFactory?.createSocket() ?: Socket(); raw.connect(InetSocketAddress(tv.host, tv.port), 4_000)
        s = trust.socketFactory.createSocket(raw, tv.host, tv.port, true).apply { soTimeout = 15_000; tcpNoDelay = true }
        say(MAIN, CONNECTION, JSONObject().put("type", "CONNECT")); heard = System.currentTimeMillis()
        Thread({ listen() }, "tv-ouve").start(); Thread({ beat() }, "tv-pulso").start()
        ask(MAIN, RECEIVER, JSONObject().put("type", "LAUNCH").put("appId", PLAYER))
        return ready.await(12, TimeUnit.SECONDS) && app.isNotEmpty() && !shut || run { close(); false }
    } catch (e: IOException) { close(); return false } }

    private fun listen() { try { val i = DataInputStream(s!!.getInputStream())
        while (!shut) { val n = i.readInt(); if (n !in 0..1_000_000) break; val b = ByteArray(n); i.readFully(b); heard = System.currentTimeMillis(); val (from, space, text) = Wire.read(b) ?: continue; try { hear(from, space, JSONObject(text)) } catch (_: org.json.JSONException) { } }
    } catch (_: IOException) { }; ready.countDown(); if (!shut) { shut = true; try { s?.close() } catch (_: IOException) { }; tell(Report(Report.State.GONE)) } }
    private fun beat() { while (!shut) { try { Thread.sleep(5_000); if (!shut) say(MAIN, HEART, JSONObject().put("type", "PING")) } catch (e: IOException) { return } catch (e: InterruptedException) { return } } }

    private fun hear(from: String, space: String, m: JSONObject) { val type = m.optString("type")
        when { type == "PING" -> say(from, HEART, JSONObject().put("type", "PONG"))
            type == "LAUNCH_ERROR" -> ready.countDown()
            type == "CLOSE" && from == app && app.isNotEmpty() && ready.count == 0L -> { shut = true; try { s?.close() } catch (_: IOException) { }; tell(Report(Report.State.GONE)) }
            type == "RECEIVER_STATUS" -> { val st = m.getJSONObject("status"); st.optJSONObject("volume")?.let { volume = if (it.optBoolean("muted")) 0 else Math.round(it.optDouble("level", 0.0) * 100).toInt() }
                val a = st.optJSONArray("applications")?.optJSONObject(0)
                if (a?.optString("appId") == PLAYER) { if (app.isEmpty()) { session = a.optString("sessionId"); app = a.optString("transportId"); say(app, CONNECTION, JSONObject().put("type", "CONNECT")); ready.countDown() } }
                // Outra pessoa abriu outro aplicativo na TV.
                else if (a != null && app.isNotEmpty() && !a.optBoolean("isIdleScreen")) { shut = true; try { s?.close() } catch (_: IOException) { }; tell(Report(Report.State.GONE)) } }
            type == "LOAD_FAILED" || type == "LOAD_CANCELLED" || type == "ERROR" && m.optInt("requestId") == loading -> if (m.optInt("requestId") == loading) tell(Report(Report.State.FAILED))
            type == "MEDIA_STATUS" && space == MEDIA -> { val x = m.optJSONArray("status")?.optJSONObject(0) ?: return; val n = x.optInt("mediaSessionId", -1)
                // Notícia atrasada do que passava antes não vale para o que acabou de ser pedido.
                if (n <= floor || n < media) return; if (n > media) { media = n; length = 0 }
                x.optJSONObject("media")?.optDouble("duration", 0.0)?.takeIf { it > 0 && !it.isNaN() }?.let { length = (it * 1000).toLong() }
                val at = (x.optDouble("currentTime", 0.0) * 1000).toLong()
                val how = when (x.optString("playerState")) { "PLAYING" -> Report.State.PLAYING; "PAUSED" -> Report.State.PAUSED; "BUFFERING", "LOADING" -> Report.State.LOADING
                    else -> when (x.optString("idleReason")) { "FINISHED" -> Report.State.ENDED; "ERROR" -> Report.State.FAILED; "CANCELLED" -> Report.State.GONE; else -> return } }
                tell(Report(how, at, length, volume)) } } }

    private fun say(to: String, space: String, m: JSONObject) { val b = Wire.write(ME, to, space, m.toString()); synchronized(lock) { val o = s?.getOutputStream() ?: throw IOException("fechado"); o.write(byteArrayOf((b.size ushr 24).toByte(), (b.size ushr 16).toByte(), (b.size ushr 8).toByte(), b.size.toByte()) + b); o.flush() } }
    private fun ask(to: String, space: String, m: JSONObject): Int { val n = synchronized(lock) { ++id }; try { say(to, space, m.put("requestId", n)) } catch (e: IOException) { if (!shut) { shut = true; tell(Report(Report.State.GONE)) } }; return n }

    override fun load(m: Media) { val meta = JSONObject().put("metadataType", 0).put("title", m.title).put("subtitle", m.text); if (m.art.startsWith("http")) meta.put("images", org.json.JSONArray().put(JSONObject().put("url", m.art)))
        val info = JSONObject().put("contentId", m.url).put("contentType", m.type).put("streamType", if (m.live) "LIVE" else "BUFFERED").put("metadata", meta)
        if (m.live) info.put("hlsSegmentFormat", "ts")
        floor = maxOf(floor, media); media = -1; synchronized(lock) { loading = id + 1 }; ask(app, MEDIA, JSONObject().put("type", "LOAD").put("sessionId", session).put("media", info).put("autoplay", true).put("currentTime", if (m.live) 0 else m.from / 1000.0)) }
    private fun media(type: String, more: JSONObject.() -> Unit = {}) { if (media >= 0) ask(app, MEDIA, JSONObject().put("type", type).put("mediaSessionId", media).apply(more)) }
    override fun play() = media("PLAY"); override fun pause() = media("PAUSE")
    override fun seek(ms: Long) = media("SEEK") { put("currentTime", ms / 1000.0) }
    override fun volume(v: Int) { ask(MAIN, RECEIVER, JSONObject().put("type", "SET_VOLUME").put("volume", JSONObject().put("level", v.coerceIn(0, 100) / 100.0))) }
    override fun ask() { if (System.currentTimeMillis() - heard > 14_000) { try { s?.close() } catch (_: IOException) { }; return }; if (media >= 0) ask(app, MEDIA, JSONObject().put("type", "GET_STATUS")) }
    override fun close() { val was = shut; shut = true; try { if (!was && session.isNotEmpty()) say(MAIN, RECEIVER, JSONObject().put("type", "STOP").put("sessionId", session).put("requestId", 9999)) } catch (_: IOException) { }; try { s?.close() } catch (_: IOException) { } }

    companion object { private const val ME = "sender-sintonia"; private const val MAIN = "receiver-0"; const val PLAYER = "CC1AD845"
        private const val U = "urn:x-cast:com.google.cast."; const val CONNECTION = U + "tp.connection"; const val HEART = U + "tp.heartbeat"; const val RECEIVER = U + "receiver"; const val MEDIA = U + "media"
        /** O certificado de um Chromecast é dele mesmo, sem ninguém que o assine: não há com o que comparar. Vale só para esta conversa, dentro de casa. */
        private val trust by lazy { SSLContext.getInstance("TLS").apply { init(null, arrayOf(@android.annotation.SuppressLint("CustomX509TrustManager") object : X509TrustManager { @android.annotation.SuppressLint("TrustAllX509TrustManager") override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
            @android.annotation.SuppressLint("TrustAllX509TrustManager") override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {}; override fun getAcceptedIssuers() = emptyArray<X509Certificate>() }), null) } }
    }
}

/** O envelope das mensagens do Chromecast (protobuf, seis campos). */
object Wire {
    fun write(from: String, to: String, space: String, text: String): ByteArray = ByteArrayOutputStream().apply { fun num(v: Int) { var x = v; while (x > 127) { write(x and 127 or 128); x = x ushr 7 }; write(x) }
        fun str(n: Int, s: String) { val b = s.toByteArray(); write(n shl 3 or 2); num(b.size); write(b) }
        write(8); write(0); str(2, from); str(3, to); str(4, space); write(40); write(0); str(6, text) }.toByteArray()
    /** De quem veio, o assunto e o texto. */
    fun read(b: ByteArray): Triple<String, String, String>? { try { var i = 0; val f = HashMap<Int, String>(); fun num(): Int { var r = 0; var k = 0; while (true) { val x = b[i++].toInt(); r = r or (x and 127 shl k); if (x >= 0) return r; k += 7 } }
        while (i < b.size) { val t = num(); when (t and 7) { 0 -> num(); 2 -> { val n = num(); if (n < 0 || n > b.size - i) return null; f[t shr 3] = String(b, i, n, Charsets.UTF_8); i += n }; else -> return null } }
        return Triple(f[2].orEmpty(), f[4].orEmpty(), f[6] ?: return null) } catch (e: IndexOutOfBoundsException) { return null } }
}

/** TVs que recebem vídeo pela rede de casa: Samsung, LG, Philips e outras. */
class Soap(private val lan: Lan, private val tv: Tv, private val tell: (Report) -> Unit) : Link {
    @Volatile private var shut = false; @Volatile private var loud = -1; private var misses = 0; /** já mostrou alguma coisa desde o último pedido */ private var ran = false; private var since = 0L; private var from = 0L
    private fun call(url: String, service: String, act: String, args: String = ""): String { val c = lan.open(URL(url)); c.connectTimeout = 3_000; c.readTimeout = 6_000; c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\""); c.setRequestProperty("SOAPACTION", "\"urn:schemas-upnp-org:service:$service:1#$act\"")
        try { c.outputStream.use { it.write("""<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$act xmlns:u="urn:schemas-upnp-org:service:$service:1"><InstanceID>0</InstanceID>$args</u:$act></s:Body></s:Envelope>""".toByteArray()) }
            if (c.responseCode !in 200..299) throw Refused(); return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) } } finally { c.disconnect() } }
    private class Refused : IOException("recusado")
    private fun av(act: String, args: String = "") = call(tv.control, "AVTransport", act, args)
    private fun tag(x: String, n: String) = Regex("<$n[^>]*>(.*?)</$n>", RegexOption.DOT_MATCHES_ALL).find(x)?.groupValues?.get(1).orEmpty()
    override fun open(): Boolean = try { av("GetTransportInfo"); if (tv.volume.isNotEmpty()) try { loud = tag(call(tv.volume, "RenderingControl", "GetVolume", "<Channel>Master</Channel>"), "CurrentVolume").toIntOrNull() ?: -1 } catch (_: IOException) { }; true } catch (e: IOException) { false }
    override fun load(m: Media) { ran = false; since = System.currentTimeMillis(); from = if (m.live) 0 else m.from
        val item = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>${safe(m.title)}</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:${m.type}:DLNA.ORG_OP=${if (m.live) "00" else "01"};DLNA.ORG_FLAGS=01700000000000000000000000000000">${safe(m.url)}</res></item></DIDL-Lite>"""
        try { try { av("Stop") } catch (_: Refused) { }; av("SetAVTransportURI", "<CurrentURI>${safe(m.url)}</CurrentURI><CurrentURIMetaData>${safe(item)}</CurrentURIMetaData>"); av("Play", "<Speed>1</Speed>"); tell(Report(Report.State.LOADING, from, 0, loud)) } catch (e: IOException) { tell(Report(Report.State.FAILED)) } }
    private fun quiet(f: () -> Unit) { try { f() } catch (_: IOException) { } }
    override fun play() = quiet { av("Play", "<Speed>1</Speed>") }; override fun pause() = quiet { av("Pause") }
    override fun seek(ms: Long) = quiet { av("Seek", "<Unit>REL_TIME</Unit><Target>${time(ms)}</Target>") }
    override fun volume(v: Int) { if (tv.volume.isNotEmpty()) quiet { call(tv.volume, "RenderingControl", "SetVolume", "<Channel>Master</Channel><DesiredVolume>${v.coerceIn(0, 100)}</DesiredVolume>"); loud = v.coerceIn(0, 100) } }
    override fun ask() { if (shut || since == 0L) return
        val st = try { tag(av("GetTransportInfo"), "CurrentTransportState").also { misses = 0 } } catch (e: IOException) { if (++misses >= 4 && !shut) { shut = true; tell(Report(Report.State.GONE)) }; return }
        var at = 0L; var all = 0L; quiet { val p = av("GetPositionInfo"); at = millis(tag(p, "RelTime")); all = millis(tag(p, "TrackDuration")) }
        val how = when (st) { "PLAYING" -> { if (!ran) { ran = true; if (from > 5_000) { seek(from); from = 0 } }; Report.State.PLAYING }
            "PAUSED_PLAYBACK" -> Report.State.PAUSED; "TRANSITIONING" -> Report.State.LOADING
            // Parou: no fim do vídeo, porque alguém usou o controle, ou porque nem começou.
            else -> if (!ran) { if (System.currentTimeMillis() - since < 12_000) return; Report.State.FAILED } else Report.State.ENDED }
        tell(Report(how, at, all, loud)) }
    override fun close() { if (!shut) { shut = true; if (since > 0) quiet { av("Stop") } } }
    companion object {
        fun safe(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        fun plain(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
        fun time(ms: Long) = (ms / 1000).let { "%02d:%02d:%02d".format(java.util.Locale.ROOT, it / 3600, it / 60 % 60, it % 60) }
        fun millis(s: String): Long { val p = s.substringBefore('.').split(':').map { it.toLongOrNull() ?: return 0 }; return if (p.size != 3) 0 else (p[0] * 3600 + p[1] * 60 + p[2]) * 1000 }
    }
}
