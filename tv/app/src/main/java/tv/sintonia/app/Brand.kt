package tv.sintonia.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket

/** A imagem da casa por cima do vídeo: a logo de um bar, uma promoção. Uma só, igual em todos os perfis. */
class Brand(c: Context, private val prefs: SharedPreferences) {
    enum class Spot(val label: String, val x: Float, val y: Float) { TOP_LEFT("Em cima, à esquerda", -1f, -1f), TOP("Em cima, no meio", 0f, -1f), TOP_RIGHT("Em cima, à direita", 1f, -1f), LEFT("Embaixo, à esquerda", -1f, 1f), BOTTOM("Embaixo, no meio", 0f, 1f), RIGHT("Embaixo, à direita", 1f, 1f), CENTER("No centro", 0f, 0f) }
    /** [part]: quanto da largura e da altura da tela ela pode ocupar */
    enum class Size(val label: String, val part: Float) { SMALL("Pequena", .11f), MEDIUM("Média", .18f), LARGE("Grande", .28f) }
    private val file = File(c.filesDir, "marca.png")
    var image by mutableStateOf<ImageBitmap?>(null); private set
    private var turn by mutableStateOf(prefs.getBoolean("brand_on", false))
    var on: Boolean get() = turn; set(v) { turn = v; prefs.edit().putBoolean("brand_on", v).apply() }
    private var at by mutableStateOf(Spot.entries.firstOrNull { it.name == prefs.getString("brand_spot", "") } ?: Spot.TOP_RIGHT)
    var spot: Spot get() = at; set(v) { at = v; prefs.edit().putString("brand_spot", v.name).apply() }
    private var big by mutableStateOf(Size.entries.firstOrNull { it.name == prefs.getString("brand_size", "") } ?: Size.MEDIUM)
    var size: Size get() = big; set(v) { big = v; prefs.edit().putString("brand_size", v.name).apply() }
    private var pale by mutableStateOf(prefs.getBoolean("brand_faint", false))
    /** marca d'água: deixa ver o jogo através dela */
    var faint: Boolean get() = pale; set(v) { pale = v; prefs.edit().putBoolean("brand_faint", v).apply() }

    /** Fora da linha principal. */
    fun load() { if (file.exists()) image = BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    /** Guarda uma cópia pequena e sem os dados escondidos da foto, como o lugar onde foi tirada. Falso quando não é uma imagem. Fora da linha principal. */
    fun take(b: ByteArray): Boolean {
        val m = shrink(b) ?: return false; val t = File(file.path + ".novo")
        try { t.outputStream().use { m.compress(Bitmap.CompressFormat.PNG, 100, it) }; if (!t.renameTo(file)) return false } catch (e: IOException) { t.delete(); return false }
        image = m.asImageBitmap(); return true
    }
    fun drop() { file.delete(); image = null; on = false }

    companion object {
        const val EDGE = 1000; const val MOST = 15_000_000
        fun shrink(b: ByteArray): Bitmap? = try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(b, 0, b.size, o); val most = maxOf(o.outWidth, o.outHeight)
            if (o.outWidth <= 0 || o.outHeight <= 0) null else { var n = 1; while (most / (n * 2) >= EDGE) n *= 2
                BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = n })?.let { m -> val s = minOf(1f, EDGE / maxOf(m.width, m.height).toFloat()); val r = turned(b)
                    if (s == 1f && r == 0f) m else Bitmap.createBitmap(m, 0, 0, m.width, m.height, Matrix().apply { postScale(s, s); postRotate(r) }, true) } }
        } catch (e: OutOfMemoryError) { null }
        /** O celular guarda a foto deitada e anota para que lado girar. */
        private fun turned(b: ByteArray): Float = try { if (android.os.Build.VERSION.SDK_INT < 24) 0f else when (ExifInterface(b.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f } } catch (e: IOException) { 0f }
        /** O arquivo dentro do que o navegador envia; nulo quando a pessoa não escolheu nenhum. */
        fun fileIn(body: ByteArray, mark: String): ByteArray? { if (mark.isEmpty()) return null
            val a = find(body, "\r\n\r\n".toByteArray(), 0); if (a < 0) return null; val z = find(body, "\r\n--$mark".toByteArray(), a + 2); return if (z <= a + 4) null else body.copyOfRange(a + 4, z) }
        private fun find(b: ByteArray, w: ByteArray, from: Int): Int { var i = from; while (i <= b.size - w.size) { var k = 0; while (k < w.size && b[i + k] == w[k]) k++; if (k == w.size) return i; i++ }; return -1 }
    }
}

/** A página em que o celular escolhe a imagem e manda para a TV. [got] roda fora da linha principal e diz se a imagem serviu. */
class Upload(host: InetAddress, private val got: (ByteArray) -> Boolean) : Stall(host) {
    override fun serve(c: Socket) {
        val i = c.getInputStream().buffered(); val first = Phone.line(i).split(' '); var size = 0L; var kind = ""; var n = 0
        while (true) { val h = Phone.line(i); if (h.isEmpty()) break; if (++n > 60) return; if (h.startsWith("Content-Length:", true)) size = h.substringAfter(':').trim().toLongOrNull() ?: 0; if (h.startsWith("Content-Type:", true)) kind = h.substringAfter(':').trim() }
        fun send(code: String, body: String) { val b = Phone.page("Imagem para a TV", body).toByteArray(); c.getOutputStream().apply { write("HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() } }
        if (first.getOrNull(1)?.substringBefore('?') != "/$key") return send("404 Not Found", "<p>Esta página não vale mais. Leia de novo o código que está na TV.</p>")
        if (first[0] != "POST") return send("200 OK", form(""))
        if (size !in 1..Brand.MOST.toLong()) { // Sem ler tudo, o navegador mostraria "conexão perdida" no lugar da explicação.
            var left = minOf(size, 80_000_000L); val b = ByteArray(64 * 1024); while (left > 0) { val k = i.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (k < 0) break; left -= k }
            return send("413 Payload Too Large", form("<p>Esta imagem é grande demais. O limite é 15 MB.</p>")) }
        val raw = ByteArray(size.toInt()); var at = 0; while (at < raw.size) { val k = i.read(raw, at, raw.size - at); if (k < 0) return; at += k }
        val f = Brand.fileIn(raw, kind.substringAfter("boundary=", "").trim('"'))
        send("200 OK", form(if (f == null) "<p>Escolha uma imagem primeiro.</p>" else if (got(f)) "<p class=ok>Enviada. Olhe a TV.</p>" else "<p>Não consegui abrir este arquivo. Use uma imagem PNG ou JPEG.</p>"))
    }
    private fun form(top: String) = top + "<p>Escolha a logo ou a propaganda, em PNG ou JPEG. Um PNG sem fundo fica melhor sobre o vídeo.</p><form method=post enctype=\"multipart/form-data\"><label>Imagem<input type=file name=f accept=\"image/png,image/jpeg,image/webp\" required></label><button>Enviar para a TV</button></form>"
}
