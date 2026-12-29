package tv.sintonia.app.data

import android.util.JsonReader
import android.util.JsonToken
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.Reader

/** Endereços e leitura da API "Xtream Codes" (servidor + usuário + senha). */
class Xtream(server: String, private val user: String, private val pass: String) {
    private val base: HttpUrl = normalize(server) ?: throw UserError("O endereço do servidor não parece válido.")

    private fun path(vararg p: String) = base.newBuilder().apply { p.forEach { addPathSegment(it) } }.build()
    fun api(action: String?, vararg q: Pair<String, String>): String = path("player_api.php").newBuilder().addQueryParameter("username", user).addQueryParameter("password", pass)
        .apply { action?.let { addQueryParameter("action", it) }; q.forEach { addQueryParameter(it.first, it.second) } }.build().toString()
    val epg get() = path("xmltv.php").newBuilder().addQueryParameter("username", user).addQueryParameter("password", pass).build().toString()
    fun live(id: String, ext: String) = path("live", user, pass, "$id.$ext").toString()
    /** O que o canal passou a partir de [at], já na hora do servidor ("2026-01-31:20-15"). */
    fun replay(id: String, at: String, minutes: Long): List<String> = listOf(path("timeshift", user, pass, "$minutes", at, "$id.ts").toString(),
        path("streaming", "timeshift.php").newBuilder().addQueryParameter("username", user).addQueryParameter("password", pass).addQueryParameter("stream", id).addQueryParameter("start", at).addQueryParameter("duration", "$minutes").build().toString(),
        path("timeshift", user, pass, "$minutes", at, "$id.m3u8").toString())
    fun movie(id: String, ext: String) = path("movie", user, pass, "$id.${ext.ifEmpty { "mp4" }}").toString()
    fun episode(id: String, ext: String) = path("series", user, pass, "$id.${ext.ifEmpty { "mp4" }}").toString()

    companion object {
        /** Aceita "servidor.com:8080", com ou sem http e com restos como /get.php?... */
        fun normalize(s: String): HttpUrl? {
            val t = s.trim().let { if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "http://$it" }
            val u = t.toHttpUrlOrNull() ?: return null
            return u.newBuilder().query(null).fragment(null).encodedPath(u.encodedPath.replace(Regex("[^/]+\\.php$"), "").trimEnd('/').ifEmpty { "/" }).build()
        }

        /** Percorre uma lista de objetos simples em fluxo. Cada servidor usa tipos diferentes, então tudo vira texto. */
        fun objects(reader: Reader, on: (Map<String, String>) -> Unit) {
            val r = JsonReader(reader).apply { isLenient = true }
            if (r.peek() != JsonToken.BEGIN_ARRAY) return
            r.beginArray()
            while (r.hasNext()) {
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                val m = HashMap<String, String>()
                r.beginObject()
                while (r.hasNext()) {
                    val k = r.nextName()
                    when (r.peek()) {
                        JsonToken.STRING, JsonToken.NUMBER -> m[k] = r.nextString().trim()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                on(m)
            }
            r.endArray()
        }
    }

    fun episodes(json: String, sourceId: Long, seriesRid: String): List<Episode> {
        val eps = JSONObject(json).opt("episodes")
        val groups: List<JSONArray> = when (eps) {
            is JSONObject -> eps.keys().asSequence().mapNotNull { eps.optJSONArray(it) }.toList()
            is JSONArray -> (0 until eps.length()).mapNotNull { eps.optJSONArray(it) }
            else -> emptyList()
        }
        return groups.flatMap { it.objects() }.map { e ->
            val info = e.optJSONObject("info")
            val n = e.optInt("episode_num")
            val raw = e.str("title")
            Episode(sourceId = sourceId, seriesRid = seriesRid, season = e.optInt("season", 1), number = n,
                title = (Titles.episode(raw)?.title ?: raw).ifEmpty { "Episódio $n" }, url = episode(e.str("id"), e.str("container_extension")),
                image = info?.str("movie_image").orEmpty(), plot = info?.str("plot").orEmpty()).apply {
                rating = info?.str("rating")?.toDoubleOrNull() ?: 0.0; date = info?.str("releasedate").orEmpty().ifEmpty { info?.str("air_date").orEmpty() }.take(10)
            }
        }.sortedWith(compareBy({ it.season }, { it.number }))
    }

    /** Ficha que o próprio servidor traz; usada quando não há chave do TMDB. */
    fun meta(json: String, fallbackTitle: String): Meta {
        val i = JSONObject(json).optJSONObject("info") ?: return Meta(fallbackTitle)
        val backs = (i.optJSONArray("backdrop_path")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: listOf(i.str("backdrop_path"))).filter { it.startsWith("http") }.distinct()
        val clip = i.str("youtube_trailer").ifEmpty { null }
        val people = i.str("cast").ifEmpty { i.str("actors") }.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(12)
        return Meta(i.str("name").ifEmpty { fallbackTitle }.let { Titles.clean(it).title }, i.str("plot").ifEmpty { i.str("description") },
            i.str("releasedate").ifEmpty { i.str("releaseDate") }.take(4), i.optInt("duration_secs") / 60, i.str("genre"),
            i.str("rating").toDoubleOrNull() ?: 0.0, 0, "", backs.firstOrNull(), i.str("movie_image").ifEmpty { i.str("cover") }.ifEmpty { null },
            people.map { Person(it, "", null) }, clip, trailers = listOfNotNull(clip?.let { Clip(it, "Trailer") }), backdrops = backs, country = i.str("country"), id = i.str("tmdb_id").ifEmpty { i.str("tmdb") }.toIntOrNull() ?: 0, by = i.str("director"))
    }
}
