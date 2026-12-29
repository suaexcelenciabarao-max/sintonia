package tv.sintonia.app.data

import java.util.Calendar
import java.util.TimeZone

/** Endereços do que já passou, nos formatos que as listas M3U usam. */
object Catchup {
    /** "tipo|modelo" guardado no canal; vazio quando ele não tem arquivo */
    fun pack(type: String, model: String) = if (type.isEmpty() && model.isEmpty()) "" else "${type.lowercase()}|$model"

    /** [start] e [stop] em milissegundos. */
    fun urls(pack: String, url: String, start: Long, stop: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): List<String> {
        val type = pack.substringBefore('|'); val model = pack.substringAfter('|', ""); val s = start / 1000; val d = (stop - start) / 1000
        fun fill(t: String) = fill(t, start, stop, now, zone)
        fun join(q: String) = url + if ('?' in url && q.startsWith("?")) "&" + q.drop(1) else q
        return when (type) {
            "append" -> listOf(fill(join(model)))
            "shift", "timeshift", "" -> listOf(fill(join(model.ifEmpty { "?utc={utc}&lutc={lutc}" })))
            "flussonic", "flussonic-ts", "flussonic-hls", "fs" -> {
                val q = url.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }; val path = url.substringBefore('?'); val dir = path.substringBeforeLast('/')
                if (model.isNotEmpty()) listOf(fill(if ("://" in model) model else join(model)))
                else listOf("$dir/archive-$s-$d.ts$q", "$dir/video-$s-$d.m3u8$q", "$dir/timeshift_abs-$s.ts$q").let { if (path.endsWith(".m3u8") || type == "flussonic-hls") it.drop(1) + it.first() else it }
            }
            "xc" -> xtream(url)?.let { (base, u, p, id) -> val at = stamp(start, "Y-m-d:H-M", zone); listOf("$base/timeshift/$u/$p/${minutes(start, stop)}/$at/$id.ts", "$base/timeshift/$u/$p/${minutes(start, stop)}/$at/$id.m3u8") }.orEmpty()
            else -> if (model.isEmpty()) emptyList() else listOf(fill(if ("://" in model) model else join(model)))
        }
    }
    fun minutes(start: Long, stop: Long) = ((stop - start + 59_999) / 60_000).coerceAtLeast(1)
    /** servidor, usuário, senha e canal de um link ".../live/usuario/senha/123.ts" */
    private fun xtream(url: String) = Regex("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\\d+)(?:\\.\\w+)?(?:\\?.*)?$").find(url)?.destructured

    private val hole = Regex("\\$?\\{([A-Za-z]+)(?::([^}]*))?\\}")
    private fun fill(t: String, start: Long, stop: Long, now: Long, zone: TimeZone) = hole.replace(t) { m ->
        val arg = m.groupValues[2]
        fun time(x: Long) = if (arg.isEmpty()) "${x / 1000}" else stamp(x, arg, zone)
        fun split(x: Long) = "${x / 1000 / (arg.toLongOrNull()?.takeIf { it > 0 } ?: 1)}"
        when (m.groupValues[1]) { "utc", "start" -> time(start); "utcend", "end" -> time(stop); "lutc", "now", "timestamp" -> time(now); "duration" -> split(stop - start); "offset" -> split(now - start)
            "Y", "m", "d", "H", "M", "S" -> stamp(start, m.groupValues[1], zone); else -> m.value }
    }
    fun stamp(t: Long, f: String, zone: TimeZone): String { val c = Calendar.getInstance(zone); c.timeInMillis = t; fun n(k: Int, plus: Int = 0) = "%02d".format(java.util.Locale.ROOT, c.get(k) + plus)
        return f.map { when (it) { 'Y' -> "${c.get(Calendar.YEAR)}"; 'm' -> n(Calendar.MONTH, 1); 'd' -> n(Calendar.DAY_OF_MONTH); 'H' -> n(Calendar.HOUR_OF_DAY); 'M' -> n(Calendar.MINUTE); 'S' -> n(Calendar.SECOND); else -> "$it" } }.joinToString("") }
}
