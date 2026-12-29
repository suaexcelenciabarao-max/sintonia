package tv.sintonia.app.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.withLock

/** Para onde vai um canal enquanto chega. */
interface Sink { val size: Long; val ended: Boolean; /** falso quando não cabe mais nada */ fun write(b: ByteArray, off: Int, n: Int): Boolean; fun end() }

/** Um canal guardado em arquivo enquanto chega. Dá para ler e escrever ao mesmo tempo: serve para pausar o ao vivo e para gravar. */
class Tape(val file: File, /** para de guardar ao chegar neste tamanho */ private val limit: Long, /** espaço que sempre fica livre no aparelho */ private val spare: Long = SPARE, private val now: () -> Long = System::currentTimeMillis) : Sink {
    private class Mark(val at: Long, val off: Long)
    private val lock = Object(); private val marks = ArrayList<Mark>(); private var checked = 0L
    @Volatile override var size = if (file.exists()) file.length() else 0L; private set
    /** ninguém mais escreve aqui */
    @Volatile override var ended = false; private set
    /** parou por falta de espaço, não porque pediram */
    @Volatile var full = false; private set
    private val out = FileOutputStream(file, true)
    val began: Long get() = synchronized(lock) { marks.firstOrNull()?.at ?: now() }

    /** Falso quando não cabe mais nada. */
    override fun write(b: ByteArray, off: Int, n: Int): Boolean = synchronized(lock) {
        if (ended) return false
        val t = now(); if (marks.isEmpty() || t - marks.last().at >= 500) marks += Mark(t, size)
        if (size + n > limit || size - checked > 8_000_000 && file.parentFile!!.usableSpace.also { checked = size } < spare) { full = true; end(); return false }
        try { out.write(b, off, n) } catch (e: IOException) { full = true; end(); return false }
        size += n; lock.notifyAll(); true
    }
    /** Espera chegar mais; -1 quando a fita acabou. */
    internal fun read(pos: Long, r: RandomAccessFile, b: ByteArray, off: Int, n: Int): Int {
        synchronized(lock) { while (pos >= size && !ended) try { lock.wait(1_000) } catch (e: InterruptedException) { throw InterruptedIOException() } }
        if (pos >= size) return -1
        r.seek(pos); return r.read(b, off, minOf(n.toLong(), size - pos).toInt())
    }
    /** O ponto do arquivo que chegou na hora [t], no começo de um pacote. */
    fun at(t: Long): Long = synchronized(lock) { var i = marks.binarySearchBy(t) { it.at }; if (i < 0) i = -i - 2; (marks.getOrNull(i.coerceAtLeast(0))?.off ?: 0L) / 188 * 188 }
    override fun end() = synchronized(lock) { if (!ended) { ended = true; try { out.close() } catch (_: IOException) { }; lock.notifyAll() } }
    companion object { const val SPARE = 500L * 1024 * 1024 }
}

/** Toca uma fita a partir de um ponto. */
@OptIn(UnstableApi::class)
class TapeSource(private val tape: Tape, private val from: Long) : BaseDataSource(false) {
    private var r: RandomAccessFile? = null; private var pos = 0L; private var open = false
    override fun open(spec: DataSpec): Long { transferInitializing(spec); r = RandomAccessFile(tape.file, "r"); pos = from + spec.position; open = true; transferStarted(spec); return C.LENGTH_UNSET.toLong() }
    override fun read(b: ByteArray, off: Int, n: Int): Int { if (n == 0) return 0; val k = tape.read(pos, r ?: throw IOException("fechado"), b, off, n); if (k < 0) return C.RESULT_END_OF_INPUT; pos += k; bytesTransferred(k); return k }
    override fun getUri(): Uri = Uri.fromFile(tape.file)
    override fun close() { r?.close(); r = null; if (open) { open = false; transferEnded() } }
}

/**
 * A conexão do canal que está passando. Ao pausar, [divert] entrega essa mesma conexão para a fita, sem abrir outra
 * (muitas contas só aceitam uma), e o player passa a ler da fita do ponto exato em que estava.
 */
@OptIn(UnstableApi::class)
class Tee(private val up: DataSource) : DataSource {
    private val lock = java.util.concurrent.locks.ReentrantLock(); @Volatile private var side: TapeSource? = null; private var spec: DataSpec? = null; private var shut = false
    override fun addTransferListener(l: TransferListener) = up.addTransferListener(l)
    override fun open(s: DataSpec): Long = lock.withLock { side?.let { return it.open(s) }; spec = s; shut = false; up.open(s) }
    override fun read(b: ByteArray, off: Int, n: Int): Int { lock.withLock { if (side == null) return up.read(b, off, n) }; return side!!.read(b, off, n) }
    override fun getUri(): Uri? = up.uri
    override fun getResponseHeaders(): Map<String, List<String>> = up.responseHeaders
    override fun close() = lock.withLock { val s = side; if (s != null) s.close() else { shut = true; up.close() } }
    /** Falso se a conexão já não estava aberta. [after]: chamado na linha da fita quando esta conexão cair. */
    fun divert(tape: Tape, after: () -> Unit): Boolean {
        // Com o sinal preso, a leitura segura a trava: quem pediu a pausa é a tela, que não pode ficar esperando.
        if (!lock.tryLock(700, TimeUnit.MILLISECONDS)) return false
        try { val s = spec ?: return false; if (shut || side != null) return false; side = TapeSource(tape, 0).also { it.open(s.buildUpon().setPosition(0).build()) } } finally { lock.unlock() }
        Thread({ val b = ByteArray(64 * 1024)
            try { while (!tape.ended) { val n = up.read(b, 0, b.size); if (n < 0) break; if (!tape.write(b, 0, n)) break } } catch (_: IOException) { } catch (_: RuntimeException) { }
            try { up.close() } catch (_: IOException) { }
            if (!tape.ended) after() }, "fita").start()
        return true
    }
}

/** Baixa um canal para uma fita, religando quando cai. Entende transmissão direta e em pedaços (HLS). */
class Grabber(http: OkHttpClient, private val urls: List<String>, private val agent: String, private val tape: Sink, private val now: () -> Long = System::currentTimeMillis) {
    private val http = http.newBuilder().cache(null).connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    @Volatile private var call: Call? = null; @Volatile private var stopped = false
    /** o último motivo de queda, em palavras */
    @Volatile var why = ""; private set
    /** quantas vezes a conexão caiu depois de já estar gravando */
    @Volatile var falls = 0; private set
    private var last = -1L; private var map = ""

    fun stop() { stopped = true; call?.cancel() }
    private fun going(until: Long) = !stopped && !tape.ended && now() < until && !Thread.currentThread().isInterrupted
    fun run(until: Long) {
        var n = 0; var good = -1
        while (going(until) && urls.isNotEmpty()) {
            val i = if (good >= 0) good else n % urls.size; val before = tape.size
            try { pull(urls[i], until); why = "a transmissão parou" } catch (e: IOException) { why = (e as? Refused)?.message ?: tv.sintonia.app.data.Health.trouble(e) } catch (e: IllegalArgumentException) { why = "o endereço não é válido" } catch (e: java.security.GeneralSecurityException) { why = "o canal é protegido" }
            if (!going(until)) break
            if (tape.size - before > 300_000) { good = i; n = 0; falls++ } else { good = -1; n++ }
            try { Thread.sleep((500L * n * n).coerceIn(300, 15_000)) } catch (e: InterruptedException) { return }
        }
    }
    private class Refused(m: String) : IOException(m)
    private fun <T> get(u: String, use: (InputStream) -> T): T { val c = http.newCall(Request.Builder().url(u).header("User-Agent", agent).build()); call = c
        if (stopped) throw IOException("parado"); return c.execute().use { r -> if (!r.isSuccessful) throw Refused(tv.sintonia.app.data.Health.code(r.code)); use(r.body!!.byteStream()) } }

    private fun pull(u: String, until: Long) {
        // Só pelo começo do conteúdo dá para saber se é uma lista de pedaços: muitos servidores não dizem.
        val list = get(u) { i -> val head = ByteArray(7); var k = 0; while (k < 7) { val n = i.read(head, k, 7 - k); if (n < 0) break; k += n }
            if (String(head, 0, k) == "#EXTM3U") "#EXTM3U" + i.reader().readText() else { if (k > 0) tape.write(head, 0, k); copy(i, until); null } } ?: return
        hls(u, list, until)
    }
    private fun copy(i: InputStream, until: Long) { val b = ByteArray(64 * 1024); while (going(until)) { val n = i.read(b); if (n < 0) return; if (!tape.write(b, 0, n)) return } }

    private fun link(base: String, u: String) = base.toHttpUrlOrNull()?.resolve(u)?.toString() ?: throw IOException("endereço ruim")
    private fun hls(first: String, text: String, until: Long) {
        var u = first; var t = text; val key = HashMap<String, ByteArray>()
        if ("#EXT-X-STREAM-INF" in t) { val l = t.lines(); val best = l.indices.filter { l[it].startsWith("#EXT-X-STREAM-INF") }.maxByOrNull { Regex("[:,]BANDWIDTH=(\\d+)").find(l[it])?.groupValues?.get(1)?.toLongOrNull() ?: 0 }!!
            u = link(first, l.drop(best + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: throw IOException("lista vazia")); t = get(u) { it.reader().readText() } }
        var still = 0
        while (going(until)) {
            var seq = 0L; var target = 6L; var secret: Triple<String, String, String>? = null; val parts = ArrayList<Triple<Long, String, Triple<String, String, String>?>>()
            for (raw in t.lines()) { val x = raw.trim(); when {
                x.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = x.substringAfter(':').trim().toLongOrNull() ?: 0
                x.startsWith("#EXT-X-TARGETDURATION:") -> target = x.substringAfter(':').trim().toDoubleOrNull()?.toLong() ?: 6
                x.startsWith("#EXT-X-MAP:") -> { val m = link(u, Regex("URI=\"([^\"]+)\"").find(x)?.groupValues?.get(1).orEmpty()); if (m != map) { map = m; get(m) { copy(it, until) } } }
                x.startsWith("#EXT-X-KEY:") -> secret = if ("METHOD=NONE" in x) null else if ("METHOD=AES-128" !in x) throw java.security.GeneralSecurityException() else Triple(link(u, Regex("URI=\"([^\"]+)\"").find(x)?.groupValues?.get(1).orEmpty()), Regex("IV=0[xX]([0-9A-Fa-f]+)").find(x)?.groupValues?.get(1).orEmpty(), "")
                x.isNotEmpty() && !x.startsWith("#") -> parts += Triple(seq++, link(u, x), secret) } }
            // O canal recomeçou a contagem: sem isto, nada mais seria novo.
            if (parts.isNotEmpty() && parts.last().first < last - 20) last = -1
            // Começa três pedaços atrás do fim, onde o player também começa.
            val fresh = if (last < 0) parts.takeLast(3) else parts.filter { it.first > last }
            for ((n, p, s) in fresh) { if (!going(until)) return
                get(p) { i -> copy(if (s == null) i else javax.crypto.CipherInputStream(i, Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key.getOrPut(s.first) { get(s.first) { it.readBytes() } }, "AES"), IvParameterSpec(iv(s.second, n))) }), until) }; last = n }
            if ("#EXT-X-ENDLIST" in t) return
            still = if (fresh.isEmpty()) still + 1 else 0; if (still * target > 60) throw IOException("sem pedaços novos")
            try { Thread.sleep((target * 500).coerceIn(500, 5_000)) } catch (e: InterruptedException) { return }
            if (going(until)) t = get(u) { it.reader().readText() }
        }
    }
    private fun iv(hex: String, n: Long): ByteArray = if (hex.isNotEmpty()) hex.padStart(32, '0').chunked(2).map { it.toInt(16).toByte() }.toByteArray() else java.nio.ByteBuffer.allocate(16).putLong(0).putLong(n).array()
}
