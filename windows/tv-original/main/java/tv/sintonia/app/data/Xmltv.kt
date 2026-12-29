package tv.sintonia.app.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.GZIPInputStream

data class XmltvProgramme(val channel: String, val start: Long, val stop: Long, val title: String, val desc: String, val genre: String, val icon: String)

object Xmltv {
    /** O arquivo às vezes vem compactado sem avisar; olhamos os dois primeiros bytes. */
    fun open(raw: InputStream): InputStream {
        val b = BufferedInputStream(raw)
        b.mark(2)
        val gz = b.read() == 0x1f && b.read() == 0x8b
        b.reset()
        return if (gz) GZIPInputStream(b) else b
    }

    suspend fun parse(input: InputStream, onChannel: suspend (id: String, name: String) -> Unit, onProgramme: suspend (XmltvProgramme) -> Unit) {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "channel" -> channel(p, onChannel)
                "programme" -> programme(p)?.let { onProgramme(it) }
            }
        }
    }

    private suspend fun channel(p: XmlPullParser, on: suspend (String, String) -> Unit) {
        val id = p.getAttributeValue(null, "id").orEmpty()
        children(p) { if (it == "display-name") on(id, text(p)) else skip(p) }
    }

    private fun programme(p: XmlPullParser): XmltvProgramme? {
        val ch = p.getAttributeValue(null, "channel").orEmpty()
        val start = time(p.getAttributeValue(null, "start"))
        val stop = time(p.getAttributeValue(null, "stop"))
        var title = ""; var desc = ""; var genre = ""; var icon = ""
        children(p) {
            when (it) {
                "title" -> { val t = text(p); if (title.isEmpty()) title = t }
                "desc" -> { val t = text(p); if (desc.isEmpty()) desc = t }
                "category" -> { val t = text(p); if (genre.isEmpty()) genre = t }
                "icon" -> { icon = p.getAttributeValue(null, "src").orEmpty(); skip(p) }
                else -> skip(p)
            }
        }
        if (start == null || stop == null || stop <= start || title.isEmpty()) return null
        return XmltvProgramme(ch, start, stop, title, desc, genre, icon)
    }

    private inline fun children(p: XmlPullParser, on: (String) -> Unit) {
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && p.depth == depth)) return
            if (e == XmlPullParser.START_TAG) on(p.name)
        }
    }

    private fun text(p: XmlPullParser): String {
        val depth = p.depth
        val sb = StringBuilder()
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.TEXT) sb.append(p.text)
            if (e == XmlPullParser.END_DOCUMENT || (e == XmlPullParser.END_TAG && p.depth == depth)) return sb.toString().trim()
        }
    }

    private fun skip(p: XmlPullParser) { children(p) { } }

    /** "20261222203000 -0300" → epoch em ms. Sem fuso, o padrão XMLTV manda usar UTC. */
    fun time(s: String?): Long? {
        if (s == null || s.length < 12 || !s.take(12).all(Char::isDigit)) return null
        fun n(a: Int, b: Int) = s.substring(a, b).toInt()
        val sec = if (s.length >= 14 && s[12].isDigit() && s[13].isDigit()) n(12, 14) else 0
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        c.clear(); c.set(n(0, 4), n(4, 6) - 1, n(6, 8), n(8, 10), n(10, 12), sec)
        val z = s.drop(12).dropWhile(Char::isDigit).trim()
        val off = if (z.length >= 5 && (z[0] == '+' || z[0] == '-') && z.substring(1, 5).all(Char::isDigit))
            (z.substring(1, 3).toInt() * 60 + z.substring(3, 5).toInt()) * (if (z[0] == '-') -1 else 1) else 0
        return c.timeInMillis - off * 60_000L
    }
}
