package tv.sintonia.app

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.Som
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import tv.sintonia.app.data.Titles
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.coroutines.resume

/** Tira de uma gravação um MP4 que o celular e as redes sociais aceitam. A imagem é copiada como está: numa TV box, recodificar levaria muitos minutos. O MP4 é escrito pela biblioteca: o gravador do Android corta bytes do sinal de TV e a imagem não abre. */
@OptIn(UnstableApi::class) object Clip {
    fun dir(c: Context) = File(c.cacheDir, "envio")
    fun clear(c: Context) { dir(c).listFiles()?.forEach { it.delete() } }
    fun name(title: String) = Titles.norm(title).replace(' ', '-').take(40).trim('-').ifEmpty { "video" } + ".mp4"

    data class Cut(val file: File, /** o som do canal não pôde ser convertido */ val mute: Boolean)
    /** [length] nulo: até o fim. Chamar na linha principal, que é a que o conversor usa. */
    suspend fun cut(c: Context, from: File, title: String, start: Long, length: Long?, progress: (Int) -> Unit): Cut {
        val out = withContext(Dispatchers.IO) { clear(c); dir(c).mkdirs(); File(dir(c), name(title)) }
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setStartsAtKeyFrame(true).apply { if (length != null) setEndPositionMs(start + length) }.build()
        val item = MediaItem.Builder().setUri(Uri.fromFile(from)).setMimeType(MimeTypes.VIDEO_MP2T).setClippingConfiguration(clip).build()
        val why = run(c, item, out, false, progress) ?: return Cut(out, false)
        // Alguns canais têm som em Dolby, que nem toda TV sabe abrir: melhor sem som do que sem vídeo.
        run(c, item, out, true, progress)?.let { throw IOException(why.message, it) }; return Cut(out, true)
    }
    private suspend fun run(c: Context, item: MediaItem, out: File, mute: Boolean, progress: (Int) -> Unit): Exception? = coroutineScope {
        val media = DefaultMediaSourceFactory(c, DefaultExtractorsFactory().setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES))
        val t = Transformer.Builder(c).setAudioMimeType(MimeTypes.AUDIO_AAC).setMuxerFactory(InAppMp4Muxer.Factory()).setAssetLoaderFactory(DefaultAssetLoaderFactory(c, Som.Factory(DefaultDecoderFactory.Builder(c).build()), Clock.DEFAULT, media, androidx.media3.datasource.DataSourceBitmapLoader(c)))
        val tick = launch { val h = ProgressHolder(); while (true) { delay(300); made?.let { if (it.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE) progress(h.progress) } } }
        try { suspendCancellableCoroutine<Exception?> { k -> val x = t.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) { if (k.isActive) k.resume(null) }
                override fun onError(composition: Composition, result: ExportResult, e: ExportException) { android.util.Log.w("Envio", "não converteu", e); if (k.isActive) k.resume(e) } }).build()
            made = x; k.invokeOnCancellation { android.os.Handler(android.os.Looper.getMainLooper()).post { x.cancel() } }
            x.start(EditedMediaItem.Builder(item).setRemoveAudio(mute).setEffects(Effects(listOf(stereo()), emptyList())).build(), out.path) } } catch (e: CancellationException) { throw e } catch (e: RuntimeException) { android.util.Log.w("Envio", "o conversor recusou", e); e } finally { tick.cancel(); made = null }
    }
    private var made: Transformer? = null
    /** Som de cinema (5.1) vira estéreo: é o que as redes sociais e o celular esperam. */
    private fun stereo() = ChannelMixingAudioProcessor().apply { for (n in 1..8) putChannelMixingMatrix(ChannelMixingMatrix(n, if (n == 1) 1 else 2, blend(n))) }
    /** Quanto de cada canal vai para a esquerda e para a direita, na ordem do Android. O grave fica de fora, e a soma nunca passa de 1, para não estourar. */
    fun blend(n: Int): FloatArray { if (n == 1) return floatArrayOf(1f)
        val l = 1f to 0f; val r = 0f to 1f; val mid = .707f to .707f; val none = 0f to 0f; val bl = .707f to 0f; val br = 0f to .707f
        val all = when (n) { 2 -> listOf(l, r); 3 -> listOf(l, r, mid); 4 -> listOf(l, r, bl, br); 5 -> listOf(l, r, mid, bl, br); 6 -> listOf(l, r, mid, none, bl, br); 7 -> listOf(l, r, mid, none, bl, br, .5f to .5f); else -> listOf(l, r, mid, none, bl, br, bl, br) }
        val sum = all.sumOf { it.first.toDouble() }.toFloat(); return all.flatMap { listOf(it.first / sum, it.second / sum) }.toFloatArray() }

}

/** Uma porta aberta na rede de casa para o celular, com um código sorteado no endereço. */
abstract class Stall(private val host: InetAddress) {
    protected val key = Phone.key(); private var server: ServerSocket? = null; private var job: Job? = null
    val address get() = server?.let { "http://${host.hostAddress}:${it.localPort}/$key" }
    fun start(scope: CoroutineScope): Boolean {
        val s = try { ServerSocket(0, 8, host) } catch (e: IOException) { return false }; server = s
        job = scope.launch(Dispatchers.IO) { while (isActive) { val c = try { s.accept() } catch (e: IOException) { break }; launch { try { c.soTimeout = 8_000; c.use { serve(it) } } catch (e: IOException) { } } } }
        return true
    }
    fun stop() { try { server?.close() } catch (_: IOException) { }; job?.cancel(); server = null }
    protected abstract fun serve(c: Socket)
}

/**
 * Entrega um vídeo ao celular pela rede de casa: a página do QR code mostra e deixa baixar.
 * Como a [Phone], só existe com a tela aberta e só responde a quem tem o código sorteado. Nada sai para a internet.
 */
class Handoff(private val file: File, private val title: String, host: InetAddress, /** de 0 a 100, enquanto o celular baixa; fora da linha principal, para a tela nunca segurar o envio */ private val sent: (Int) -> Unit) : Stall(host) {
    override fun serve(c: Socket) {
        val i = c.getInputStream().buffered(); val first = Phone.line(i).split(' '); var range = ""; var agent = ""; var n = 0
        while (true) { val h = Phone.line(i); if (h.isEmpty()) break; if (++n > 60) return; if (h.startsWith("Range:", true)) range = h.substringAfter(':').trim(); if (h.startsWith("User-Agent:", true)) agent = h.substringAfter(':') }
        val o = c.getOutputStream(); fun page(code: String, body: String) { val b = Phone.page(title, body).toByteArray(); o.write("HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n".toByteArray()); o.write(b); o.flush() }
        val path = first.getOrNull(1).orEmpty(); val at = path.substringBefore('?')
        if (at == "/$key") return page("200 OK", body("iPhone" in agent || "iPad" in agent))
        if (at != "/$key/${file.name}" || first[0] !in setOf("GET", "HEAD")) return page("404 Not Found", "<p>Esta página não vale mais. Leia de novo o código que está na TV.</p>")
        val size = file.length(); val span = part(range, size); val save = path.endsWith("?baixar")
        // O iPhone só toca um vídeo se puder pedir pedaços dele.
        if (range.isNotEmpty() && span == null) { o.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$size\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return }
        val a = span?.first ?: 0; val z = span?.last ?: (size - 1)
        o.write(("HTTP/1.1 ${if (span == null) "200 OK" else "206 Partial Content"}\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: ${z - a + 1}\r\n" + (if (span == null) "" else "Content-Range: bytes $a-$z/$size\r\n") + (if (save) "Content-Disposition: attachment; filename=\"${file.name}\"\r\n" else "") + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
        if (first[0] == "HEAD") return
        java.io.RandomAccessFile(file, "r").use { f -> f.seek(a); val b = ByteArray(64 * 1024); var left = z - a + 1; var said = -1
            while (left > 0) { val k = f.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (k < 0) break; o.write(b, 0, k); left -= k
                if (save) { val p = ((size - left - (size - 1 - z)) * 100 / size).toInt(); if (p != said) { said = p; sent(p) } } }; o.flush() }
    }
    private fun body(apple: Boolean) = """<video src="/$key/${file.name}" controls playsinline preload="metadata" style="width:100%;border-radius:12px;background:#000"></video>
        <a class="go" style="background:#FF6A4D;color:#0B0D12;margin-bottom:8px" href="/$key/${file.name}?baixar" download="${file.name}">Baixar o vídeo (${Recorder.size(file.length()).let { if (it == "0 MB") "menos de 1 MB" else it }})</a><h2>Para postar</h2>""" +
        (if (apple) "<ol><li>Toque em Baixar e confirme.</li><li>Abra o app Arquivos, pasta Downloads, e toque no vídeo.</li><li>Toque em compartilhar e escolha Salvar Vídeo. Ele vai para as Fotos.</li><li>Abra o Instagram, o X ou o WhatsApp e escolha o vídeo.</li></ol>"
        else "<ol><li>Toque em Baixar. O vídeo vai para a galeria, na pasta Download.</li><li>Abra o Instagram, o X ou o WhatsApp e escolha o vídeo.</li></ol>") + "<p>Deixe a TV nesta tela até terminar de baixar.</p>"
    companion object {
        /** "bytes=0-1", "bytes=500-" ou "bytes=-200"; nulo quando não há ou não cabe. */
        fun part(h: String, size: Long): LongRange? { val m = Regex("bytes=(\\d*)-(\\d*)").matchEntire(h) ?: return null; val (x, y) = m.destructured
            val a = if (x.isEmpty()) size - (y.toLongOrNull() ?: return null) else x.toLongOrNull() ?: return null; val z = if (x.isEmpty()) size - 1 else (y.toLongOrNull() ?: (size - 1)).coerceAtMost(size - 1)
            return if (a.coerceAtLeast(0) > z || a >= size) null else a.coerceAtLeast(0)..z }
    }
}
