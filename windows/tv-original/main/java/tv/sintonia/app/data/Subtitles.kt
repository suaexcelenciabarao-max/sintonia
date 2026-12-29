package tv.sintonia.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** Legenda oferecida pela internet; [release] diz para qual arquivo do vídeo ela foi feita. */
data class SubFile(val id: String, val url: String, val lang: String, val release: String)
/** Uma fala, com começo e fim em milésimos de segundo. */
data class Say(val start: Long, val end: Long, val text: String)

/** Legendas do OpenSubtitles, sem cadastro. Só recebe o código do título e o número do episódio. */
class Subtitles(private val http: OkHttpClient, private val base: String = "https://opensubtitles-v3.strem.io") {
    private fun text(u: String) = http.newCall(Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (Linux; Android TV)").build()).execute().use { if (it.isSuccessful) it.body!!.string() else throw IOException("${it.code}") }
    /** Nulo quando a busca falhou; vazio quando não há nenhuma. */
    suspend fun list(imdb: String, season: Int, number: Int): List<SubFile>? = withContext(Dispatchers.IO) {
        if (!imdb.startsWith("tt")) return@withContext emptyList()
        try { JSONObject(text("${base.trimEnd('/')}/subtitles/" + (if (season > 0 || number > 0) "series/$imdb:$season:$number" else "movie/$imdb") + ".json")).optJSONArray("subtitles").objects()
            .map { SubFile(it.str("id"), it.str("url"), it.str("lang"), it.str("movieReleaseName").ifEmpty { it.str("subtitleFileName") }) }.filter { it.url.startsWith("http") && it.lang.isNotEmpty() }.distinctBy { it.url } } catch (e: IOException) { null } catch (e: JSONException) { null }
    }
    suspend fun read(f: SubFile): List<Say>? = withContext(Dispatchers.IO) { try { parse(text(f.url)).ifEmpty { null } } catch (e: IOException) { null } }

    companion object {
        private val time = Regex("(?:(\\d+):)?(\\d{1,2}):(\\d{2})[,.](\\d{1,3})")
        private fun ms(m: MatchResult) = m.groupValues.let { (_, h, min, s, x) -> ((h.toLongOrNull() ?: 0) * 3600 + min.toLong() * 60 + s.toLong()) * 1000 + x.padEnd(3, '0').toLong() }
        /** SRT e WebVTT. Blocos com defeito são pulados. */
        fun parse(s: String): List<Say> = s.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n\\s*\n")).mapNotNull { b ->
            val l = b.trim().lines(); val at = l.indexOfFirst { "-->" in it }; if (at < 0) return@mapNotNull null
            val t = time.findAll(l[at]).map(::ms).toList(); if (t.size < 2 || t[1] <= t[0]) return@mapNotNull null
            val x = l.drop(at + 1).joinToString("\n").replace(Regex("<[^>]*>|\\{[^}]*\\}"), "").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim()
            if (x.isEmpty()) null else Say(t[0], t[1], x)
        }.sortedBy { it.start }
        /** Falas na tela num instante. Pode haver duas ao mesmo tempo. */
        fun at(l: List<Say>, t: Long): String { val i = l.binarySearch { it.start.compareTo(t) }.let { if (it >= 0) it else -it - 2 }; if (i < 0) return ""
            return (maxOf(0, i - 3)..minOf(i + 1, l.lastIndex)).map { l[it] }.filter { t >= it.start && t < it.end }.joinToString("\n") { it.text } }
        private val three by lazy { Locale.getISOLanguages().associateBy { try { Locale(it).isO3Language } catch (e: java.util.MissingResourceException) { it } } }
        private val own = mapOf("pob" to "Português (Brasil)", "por" to "Português (Portugal)", "zht" to "Chinês (tradicional)", "zhc" to "Chinês", "spl" to "Espanhol (América Latina)")
        fun language(code: String): String = own[code] ?: Locale(three[code] ?: code).getDisplayLanguage(Locale("pt", "BR")).replaceFirstChar { it.uppercase() }
        private val top = listOf("pob", "por", "eng", "spa", "spl")
        /** Português primeiro, depois inglês e espanhol, e o resto em ordem alfabética. */
        fun byLanguage(l: List<SubFile>): List<Pair<String, List<SubFile>>> = l.groupBy { it.lang }.toList().sortedWith(compareBy({ top.indexOf(it.first).let { n -> if (n < 0) 99 else n } }, { language(it.first) }))
    }
}

/** Aparência das legendas. [edge]: 0 sem contorno, 1 contorno preto, 2 caixa preta. */
data class SubStyle(val size: Int = 1, val color: Int = 0, val bold: Boolean = false, val edge: Int = 1, val lift: Int = 0, val alpha: Int = 100) {
    override fun toString() = listOf(size, color, if (bold) 1 else 0, edge, lift, alpha).joinToString(",")
    companion object { fun of(s: String, size: Int) = s.split(",").mapNotNull { it.toIntOrNull() }.let { if (it.size == 6) SubStyle(it[0], it[1], it[2] == 1, it[3], it[4], it[5]) else SubStyle(size) } }
}
