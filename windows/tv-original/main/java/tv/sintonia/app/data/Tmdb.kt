package tv.sintonia.app.data

import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class Person(val name: String, val role: String, val photo: String?)
data class Meta(val title: String, val overview: String = "", val year: String = "", val runtime: Int = 0, val genres: String = "",
    val rating: Double = 0.0, val votes: Int = 0, val age: String = "", val backdrop: String? = null, val poster: String? = null,
    val cast: List<Person> = emptyList(), val trailer: String? = null, val fromTmdb: Boolean = false,
    val id: Int = 0, val imdb: String = "", /** nome desenhado do filme, com fundo transparente */ val logo: String? = null, val trailers: List<Clip> = emptyList(),
    val status: String = "", val country: String = "", val by: String = "", /** nota do IMDb, quando conhecida */ val imdbRating: Double = 0.0,
    /** imagens largas; a primeira é a [backdrop] */ val backdrops: List<String> = emptyList(), /** foto, nota e data dos episódios por temporada, sem a chave do TMDB */ val videos: Map<Int, List<EpInfo>> = emptyMap(), /** gêneros em inglês, para achar parecidos */ val tags: List<String> = emptyList())
data class Clip(val key: String, val name: String, val type: String = "Trailer")
data class EpInfo(val number: Int, val title: String, val plot: String, val image: String?, val rating: Double, val date: String)
data class Trend(val title: String, val original: String, val year: Int?, val poster: String?, val backdrop: String?, /** outros nomes do mesmo título */ val names: List<String> = emptyList())

fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.str(k: String) = if (isNull(k)) "" else optString(k).trim()

class Tmdb(private val http: OkHttpClient, private val key: () -> String, private val base: String = "https://api.themoviedb.org/3") {
    val enabled get() = key().isNotBlank()

    private fun get(path: String, vararg q: Pair<String, String>): JSONObject {
        val k = key().trim()
        val url = "$base/$path".toHttpUrl().newBuilder().addQueryParameter("language", "pt-BR").apply {
            q.forEach { addQueryParameter(it.first, it.second) }
            if (k.length <= 40) addQueryParameter("api_key", k)
        }.build()
        val r = Request.Builder().url(url).cacheControl(CacheControl.Builder().maxStale(12, TimeUnit.HOURS).build())
        if (k.length > 40) r.header("Authorization", "Bearer $k")
        http.newCall(r.build()).execute().use {
            if (it.code == 401) throw UserError("O TMDB recusou a chave. Confira em Configurações.")
            if (!it.isSuccessful) throw java.io.IOException("TMDB ${it.code}")
            return JSONObject(it.body!!.string())
        }
    }

    private fun type(kind: Int) = if (kind == Kind.SERIES) "tv" else "movie"
    private fun img(p: String, size: String) = p.ifEmpty { null }?.let { "https://image.tmdb.org/t/p/$size$it" }
    private fun JSONObject.year() = (str("release_date").ifEmpty { str("first_air_date") }).take(4)

    fun check() { get("configuration") }

    fun trending(kind: Int, span: String = "week"): List<Trend> = (1..5).flatMap { get("trending/${type(kind)}/$span", "page" to "$it").optJSONArray("results").objects() }.map {
        Trend(it.str("title").ifEmpty { it.str("name") }, it.str("original_title").ifEmpty { it.str("original_name") }, it.year().toIntOrNull(),
            img(it.str("poster_path"), "w342"), img(it.str("backdrop_path"), "w1280"))
    }

    fun find(kind: Int, title: String, year: Int?): Meta? {
        val yearKey = if (kind == Kind.SERIES) "first_air_date_year" else "year"
        val hits = get("search/${type(kind)}", "query" to title, *(year?.let { arrayOf(yearKey to "$it") } ?: emptyArray())).optJSONArray("results").objects()
        val n = Titles.norm(title)
        // Só aceita resultado aproximado quando o ano confirma; senão a ficha poderia ser de outro filme.
        val hit = hits.firstOrNull { Titles.norm(it.str("title").ifEmpty { it.str("name") }) == n || Titles.norm(it.str("original_title").ifEmpty { it.str("original_name") }) == n }
            ?: hits.firstOrNull().takeIf { year != null } ?: return null
        return details(kind, hit.getInt("id"))
    }

    private fun details(kind: Int, id: Int): Meta {
        val ages = if (kind == Kind.SERIES) "content_ratings" else "release_dates"
        val d = get("${type(kind)}/$id", "append_to_response" to "credits,videos,images,external_ids,$ages", "include_video_language" to "pt,en", "include_image_language" to "pt,en,null")
        val br = d.optJSONObject(ages)?.optJSONArray("results").objects().firstOrNull { it.str("iso_3166_1") == "BR" }
        val age = br?.str("rating").orEmpty().ifEmpty { br?.optJSONArray("release_dates").objects().map { it.str("certification") }.firstOrNull { it.isNotEmpty() }.orEmpty() }
        val vids = d.optJSONObject("videos")?.optJSONArray("results").objects().filter { it.str("site") == "YouTube" }
        return Meta(d.str("title").ifEmpty { d.str("name") }, d.str("overview"), d.year(), d.optInt("runtime", 0),
            d.optJSONArray("genres").objects().take(3).joinToString(" · ") { it.str("name") }, d.optDouble("vote_average", 0.0), d.optInt("vote_count"), age,
            img(d.str("backdrop_path"), "w1280"), img(d.str("poster_path"), "w342"),
            d.optJSONObject("credits")?.optJSONArray("cast").objects().take(12).map { Person(it.str("name"), it.str("character"), img(it.str("profile_path"), "w185")) },
            (vids.firstOrNull { it.str("type") == "Trailer" } ?: vids.firstOrNull())?.str("key"), true, id,
            d.optJSONObject("external_ids")?.str("imdb_id").orEmpty(),
            d.optJSONObject("images")?.optJSONArray("logos").objects().filter { !it.str("file_path").endsWith(".svg") }.let { l -> l.firstOrNull { it.str("iso_639_1") == "pt" } ?: l.firstOrNull { it.str("iso_639_1") == "en" } ?: l.firstOrNull() }?.let { img(it.str("file_path"), "w500") },
            vids.sortedBy { if (it.str("type") == "Trailer") 0 else 1 }.take(12).map { Clip(it.str("key"), it.str("name"), KINDS[it.str("type")] ?: "Outros") },
            STATUS[d.str("status")] ?: d.str("status"), d.optJSONArray("production_countries").objects().take(2).joinToString { java.util.Locale("", it.str("iso_3166_1")).getDisplayCountry(java.util.Locale("pt", "BR")) },
            (d.optJSONArray("created_by").objects().map { it.str("name") } + d.optJSONObject("credits")?.optJSONArray("crew").objects().filter { it.str("job") == "Director" }.map { it.str("name") }).distinct().take(3).joinToString(),
            backdrops = (listOf(d.str("backdrop_path")) + d.optJSONObject("images")?.optJSONArray("backdrops").objects().filter { it.str("iso_639_1").isEmpty() }.map { it.str("file_path") }).distinct().take(5).mapNotNull { img(it, "w1280") })
    }

    fun season(id: Int, n: Int): List<EpInfo> = get("tv/$id/season/$n").optJSONArray("episodes").objects().map {
        EpInfo(it.optInt("episode_number"), it.str("name"), it.str("overview"), img(it.str("still_path"), "w500"), it.optDouble("vote_average", 0.0), it.str("air_date"))
    }

    private companion object {
        val KINDS = mapOf("Trailer" to "Trailer", "Teaser" to "Teaser", "Clip" to "Cena", "Featurette" to "Especial", "Behind the Scenes" to "Bastidores", "Bloopers" to "Erros de gravação")
        val STATUS = mapOf("Returning Series" to "Em exibição", "Ended" to "Encerrada", "Canceled" to "Cancelada", "In Production" to "Em produção", "Released" to "Lançado", "Planned" to "Planejado", "Post Production" to "Em pós-produção")
    }
}
