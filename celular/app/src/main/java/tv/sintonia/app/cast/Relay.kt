package tv.sintonia.app.cast

import okhttp3.OkHttpClient
import okhttp3.Request
import tv.sintonia.app.Handoff
import tv.sintonia.app.Phone
import tv.sintonia.app.Stall
import tv.sintonia.app.player.Sink
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket

/**
 * O canal picado em pedaços de poucos segundos, sempre a partir de um quadro completo. É assim que o Chromecast aceita o ao vivo:
 * o sinal de TV direto, como o provedor manda, ele não abre. A imagem não é refeita, só cortada.
 */
class Reel(private val dir: File, private val step: Long = 3_000, private val now: () -> Long = System::currentTimeMillis) : Sink {
    class Part(val n: Int, val file: File, val ms: Long, /** o relógio do canal pulou aqui */ val jump: Boolean)
    private val lock = Object(); private val parts = ArrayDeque<Part>(); private var count = 0; private var jumps = 0
    @Volatile override var size = 0L; private set
    @Volatile override var ended = false; private set
    private val cell = ByteArray(188); private var have = 0; private val buf = ByteArrayOutputStream()
    private var pat: ByteArray? = null; private var pmt: ByteArray? = null; private var pmtPid = -1; private var video = -1; private var audio = -1; private var codec = 0
    private var began = 0L; private var first = -1L; private var last = -1L; private var broke = false; private var next = false

    override fun write(b: ByteArray, off: Int, n: Int): Boolean { if (ended) return false; size += n; var i = off; val z = off + n
        while (i < z) { if (have == 0 && b[i] != SYNC) { i++; continue }
            val k = minOf(188 - have, z - i); System.arraycopy(b, i, cell, have, k); have += k; i += k; if (have == 188) { have = 0; try { packet() } catch (e: IndexOutOfBoundsException) { } catch (e: IOException) { end(); return false } } }
        return true }

    private fun packet() { val p = cell; val pid = (p[1].toInt() and 31 shl 8) or (p[2].toInt() and 255); val starts = p[1].toInt() and 64 != 0; val field = p[3].toInt() shr 4 and 3
        val body = if (field and 2 != 0) 5 + (p[4].toInt() and 255) else 4; val full = field and 1 != 0 && body < 188
        if (pid == 0 && starts && full) { pat = p.clone(); val t = body + 1 + (p[body].toInt() and 255); pmtPid = (p[t + 10].toInt() and 31 shl 8) or (p[t + 11].toInt() and 255) }
        else if (pid == pmtPid && starts && full) { pmt = p.clone(); streams(p, body + 1 + (p[body].toInt() and 255)) }
        val lead = if (video >= 0) video else audio
        if (pid == lead && starts && full && pmt != null) { val key = video < 0 || field and 2 != 0 && p[4].toInt() and 255 > 0 && p[5].toInt() and 64 != 0 || fresh(p, body); val t = stamp(p, body)
            if (buf.size() == 0) { if (!key) return; open(t) }
            else { val long = if (t >= 0 && first >= 0) t - first else -1L; val waited = now() - began; if (t >= 0 && last >= 0 && (t < last - 2_000 || t > last + 8_000)) { cut(maxOf(last - first, 200)); broke = true; if (!key) return; open(t) }
                else if (key && (if (long >= 0) long >= step else waited >= step) || long > 12_000) { cut(if (long in 200..20_000) long else waited.coerceIn(200, 20_000)); open(t) } }
            if (t >= 0) last = maxOf(t, last) }
        if (buf.size() > 0) { buf.write(p, 0, 188); if (buf.size() > 40_000_000) throw IOException("pedaço grande demais") } }
    private fun open(t: Long) { buf.reset(); began = now(); first = t; last = t; next = broke; broke = false; pat?.let { buf.write(it) }; pmt?.let { buf.write(it) } }
    private fun cut(ms: Long) { dir.mkdirs(); val f = File(dir, "p$count.ts"); f.writeBytes(buf.toByteArray()); buf.reset()
        synchronized(lock) { parts.addLast(Part(count++, f, ms, next)); while (parts.size > KEEP) parts.removeFirst().let { it.file.delete(); if (it.jump) jumps++ }; lock.notifyAll() } }
    private fun streams(p: ByteArray, t: Int) { val end = minOf(t + 3 + ((p[t + 1].toInt() and 15 shl 8) or (p[t + 2].toInt() and 255)) - 4, 188); var i = t + 12 + ((p[t + 10].toInt() and 15 shl 8) or (p[t + 11].toInt() and 255)); var v = -1; var a = -1
        while (i + 5 <= end) { val type = p[i].toInt() and 255; val pid = (p[i + 1].toInt() and 31 shl 8) or (p[i + 2].toInt() and 255); if (v < 0 && type in setOf(1, 2, 0x1B, 0x24)) { v = pid; codec = type }; if (a < 0 && type in setOf(3, 4, 0x0F, 0x11, 0x81, 6)) a = pid; i += 5 + ((p[i + 3].toInt() and 15 shl 8) or (p[i + 4].toInt() and 255)) }
        video = v; audio = a }
    /** Um quadro completo começa neste pacote? Nem todo canal avisa, então olha o começo da imagem. */
    private fun fresh(p: ByteArray, body: Int): Boolean { var i = body + 9 + (p[body + 8].toInt() and 255); while (i + 3 < 188) { if (p[i].toInt() == 0 && p[i + 1].toInt() == 0 && p[i + 2].toInt() == 1) { val b = p[i + 3].toInt() and 255
        when (codec) { 0x1B -> if (b and 31 == 7 || b and 31 == 5) return true; 0x24 -> if (b shr 1 and 63 in 16..21 || b shr 1 and 63 in 32..34) return true; else -> if (b == 0xB3) return true }; i += 3 } else i++ }; return false }
    /** A hora do quadro, em milésimos; -1 se não vier. */
    private fun stamp(p: ByteArray, b: Int): Long { if (p[b].toInt() != 0 || p[b + 1].toInt() != 0 || p[b + 2].toInt() != 1 || p[b + 7].toInt() and 128 == 0) return -1; fun u(i: Int) = p[b + i].toLong() and 255
        return ((u(9) shr 1 and 7 shl 30) or (u(10) shl 22) or (u(11) shr 1 shl 15) or (u(12) shl 7) or (u(13) shr 1)) / 90 }

    override fun end() = synchronized(lock) { ended = true; lock.notifyAll() }
    fun clear() { end(); synchronized(lock) { parts.clear() }; dir.deleteRecursively() }
    val made get() = synchronized(lock) { count }
    /** Espera haver [n] pedaços; falso se o tempo passou. */
    fun wait(n: Int, ms: Long): Boolean { val end = now() + ms; synchronized(lock) { while (count < n && !ended) { val left = end - now(); if (left <= 0) return false; lock.wait(left) }; return count >= n } }
    fun list(): String = synchronized(lock) { val l = parts.toList().takeLast(SHOW); val old = parts.size - l.size
        buildString { append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${(l.maxOfOrNull { it.ms } ?: 4_000L).let { (it + 999) / 1000 }}\n#EXT-X-MEDIA-SEQUENCE:${l.firstOrNull()?.n ?: 0}\n#EXT-X-DISCONTINUITY-SEQUENCE:${jumps + parts.take(old).count { it.jump }}\n")
            l.forEach { if (it.jump) append("#EXT-X-DISCONTINUITY\n"); append("#EXTINF:${"%.3f".format(java.util.Locale.ROOT, it.ms / 1000.0)},\n${it.n}.ts\n") } } }
    fun part(n: Int): File? = synchronized(lock) { parts.firstOrNull { it.n == n }?.file }
    /** Tudo em seguida, para as TVs que preferem um vídeo sem fim. */
    fun pour(o: OutputStream) { var n = synchronized(lock) { parts.lastOrNull()?.let { maxOf(it.n - 2, parts.first().n) } ?: 0 }
        while (true) { if (!wait(n + 1, 30_000)) return; val b = part(n)?.let { try { it.readBytes() } catch (e: IOException) { null } }; if (b != null) o.write(b); n++; synchronized(lock) { parts.firstOrNull()?.let { if (n < it.n) n = it.n } } } }
    private companion object { const val SYNC: Byte = 0x47; const val KEEP = 14; const val SHOW = 6 }
}

/** O celular no meio do caminho entre o provedor, ou a memória dele, e a TV. Só responde a quem tem o código sorteado do endereço. */
class Relay(host: InetAddress, private val http: OkHttpClient) : Stall(host) {
    @Volatile private var reel: Reel? = null; @Volatile private var film: Triple<String, String, String>? = null; @Volatile private var turn = 0
    fun live(r: Reel): String { reel = r; turn++; return "$address/$turn" }
    /** [url]: um arquivo do celular ou um endereço do provedor. */
    fun film(url: String, agent: String, type: String): String { film = Triple(url, agent, type); turn++; return "$address/$turn/filme.${if (type == "video/mp4") "mp4" else "mkv"}" }
    override fun serve(c: Socket) {
        val i = c.getInputStream().buffered(); val first = Phone.line(i).split(' '); var range = ""; var n = 0
        while (true) { val h = Phone.line(i); if (h.isEmpty()) break; if (++n > 60) return; if (h.startsWith("Range:", true)) range = h.substringAfter(':').trim() }
        val o = c.getOutputStream(); val way = first[0]; val path = first.getOrNull(1).orEmpty().substringBefore('?').removePrefix("/$key/", "")
        fun head(code: String, type: String, size: Long, more: String = "") = o.write("HTTP/1.1 $code\r\nContent-Type: $type\r\n${if (size >= 0) "Content-Length: $size\r\n" else ""}Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Headers: *\r\nAccess-Control-Expose-Headers: *\r\nCache-Control: no-store\r\n${more}Connection: close\r\n\r\n".toByteArray())
        if (way == "OPTIONS") { head("204 No Content", "text/plain", 0); return }; if (way != "GET" && way != "HEAD") return head("405 Method Not Allowed", "text/plain", 0)
        val file = path.substringAfter('/'); if (path.isEmpty() || path.substringBefore('/') != "$turn") return head("404 Not Found", "text/plain", 0)
        val r = reel; val f = film
        when { r != null && file == "ao-vivo.m3u8" -> { val b = r.list().toByteArray(); head("200 OK", HLS, b.size.toLong()); if (way == "GET") o.write(b) }
            r != null && file == "ao-vivo.ts" -> { head("200 OK", "video/mpeg", -1, "transferMode.dlna.org: Streaming\r\n"); if (way == "GET") r.pour(o) }
            r != null && file.endsWith(".ts") -> { val b = r.part(file.removeSuffix(".ts").toIntOrNull() ?: -1)?.readBytes() ?: return head("404 Not Found", "text/plain", 0); head("200 OK", "video/mp2t", b.size.toLong()); if (way == "GET") o.write(b) }
            f != null && file.startsWith("filme.") -> if (f.first.startsWith("http")) remote(f, range, way, o, ::head) else local(File(android.net.Uri.parse(f.first).path.orEmpty()), f.third, range, way, o, ::head)
            else -> head("404 Not Found", "text/plain", 0) }
        o.flush()
    }
    private fun String.removePrefix(p: String, none: String) = if (startsWith(p)) substring(p.length) else none
    private fun remote(f: Triple<String, String, String>, range: String, way: String, o: OutputStream, head: (String, String, Long, String) -> Unit) {
        val q = Request.Builder().url(f.first).header("User-Agent", f.second); if (range.isNotEmpty()) q.header("Range", range) else if (way == "HEAD") q.header("Range", "bytes=0-0")
        http.newCall(q.build()).execute().use { r -> if (!r.isSuccessful) return head("502 Bad Gateway", "text/plain", 0, ""); val b = r.body!!; val span = r.header("Content-Range")
            val more = "Accept-Ranges: bytes\r\n" + if (span != null && range.isNotEmpty()) "Content-Range: $span\r\n" else ""
            if (way == "HEAD" && range.isEmpty()) return head("200 OK", f.third, span?.substringAfter('/')?.toLongOrNull() ?: b.contentLength(), more)
            head(if (r.code == 206) "206 Partial Content" else "200 OK", f.third, b.contentLength(), more); if (way == "GET") b.byteStream().copyTo(o, 64 * 1024) } }
    private fun local(file: File, type: String, range: String, way: String, o: OutputStream, head: (String, String, Long, String) -> Unit) { if (!file.exists()) return head("404 Not Found", "text/plain", 0, ""); val size = file.length(); val s = Handoff.part(range, size)
        if (range.isNotEmpty() && s == null) return head("416 Range Not Satisfiable", type, 0, "Content-Range: bytes */$size\r\n"); val a = s?.first ?: 0; val z = s?.last ?: (size - 1)
        head(if (s == null) "200 OK" else "206 Partial Content", type, z - a + 1, "Accept-Ranges: bytes\r\n" + if (s == null) "" else "Content-Range: bytes $a-$z/$size\r\n"); if (way == "HEAD") return
        java.io.RandomAccessFile(file, "r").use { x -> x.seek(a); val b = ByteArray(64 * 1024); var left = z - a + 1; while (left > 0) { val k = x.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (k < 0) break; o.write(b, 0, k); left -= k } } }
    companion object { const val HLS = "application/x-mpegurl" }
}
