package tv.sintonia.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Trecho que dá para pular. end nulo: vai até o fim do arquivo. */
data class Skip(val kind: Kind, val start: Long, val end: Long?) { enum class Kind { INTRO, RECAP, CREDITS } }

/** Uma pessoa e os filmes e séries em que atuou, dirigiu ou que criou. */
data class Works(val person: String, val titles: List<Trend>)

/** o que aparece atrás da tela de entrada: uma cena larga e duas fileiras de cartazes */
class Window(val back: String?, val movies: List<String>, val series: List<String>)

/** Bases públicas, sem chave. Só recebem o código do título, nunca dados da pessoa nem da lista. */
class Extras(private val http: OkHttpClient, private val maze: String = "https://api.tvmaze.com", private val introDb: String = "https://api.introdb.app", private val theIntro: String = "https://api.theintrodb.org",
    private val cinema: String = "https://v3-cinemeta.strem.io", private val wiki: String = "https://query.wikidata.org",
    /** o que as pessoas mais leem na Wikipédia; num teste, o mesmo endereço falso da outra */ private val pages: String = if ("wikidata.org" in wiki) "https://wikimedia.org/api/rest_v1" else wiki) {
    private fun get(base: String, path: String, vararg q: Pair<String, String>): JSONObject? = try {
        val u = "${base.trimEnd('/')}/$path".toHttpUrl().newBuilder().apply { q.forEach { addQueryParameter(it.first, it.second) } }.build()
        http.newCall(Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (Linux; Android TV)").build()).execute().use { if (it.isSuccessful) JSONObject(it.body!!.string()) else null }
    } catch (e: IOException) { null } catch (e: JSONException) { null }

    /** Completa a ficha de uma série com o código do IMDb e as fotos do elenco. Só aceita título igual, para não trocar uma série por outra. */
    fun series(m: Meta, year: Int?): Meta {
        val d = get(maze, "singlesearch/shows", "q" to m.title, "embed" to "cast") ?: return m
        val y = d.str("premiered").take(4).toIntOrNull()
        if (Titles.norm(d.str("name")) != Titles.norm(m.title) || (year != null && y != null && kotlin.math.abs(year - y) > 1)) return m
        val cast = d.optJSONObject("_embedded")?.optJSONArray("cast").objects().take(15).mapNotNull { c ->
            c.optJSONObject("person")?.let { p -> Person(p.str("name"), c.optJSONObject("character")?.str("name").orEmpty(), p.optJSONObject("image")?.str("medium")?.ifEmpty { null }) }
        }
        return m.copy(imdb = m.imdb.ifEmpty { d.optJSONObject("externals")?.str("imdb").orEmpty() }, cast = cast.ifEmpty { m.cast }, rating = if (m.rating > 0) m.rating else d.optJSONObject("rating")?.optDouble("average", 0.0)?.takeIf { !it.isNaN() } ?: 0.0)
    }

    /** nome do ator → foto; vazio quando a base não tem */
    private val photos = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Muitas listas mandam só os nomes do elenco: procura a foto de cada um pelo nome. Sem nome igual, fica sem foto; não mostra outra pessoa. */
    fun face(p: Person): Person {
        val n = Titles.norm(p.name); if (p.photo != null || n.isEmpty()) return p
        val url = photos[n] ?: try {
            val u = "${maze.trimEnd('/')}/search/people".toHttpUrl().newBuilder().addQueryParameter("q", p.name).build()
            http.newCall(Request.Builder().url(u).header("User-Agent", "Mozilla/5.0 (Linux; Android TV)").build()).execute().use { r -> if (!r.isSuccessful) null else org.json.JSONArray(r.body!!.string()).objects().mapNotNull { it.optJSONObject("person") }
                .filter { Titles.norm(it.str("name")) == n }.firstNotNullOfOrNull { it.optJSONObject("image")?.str("medium")?.ifEmpty { null } }.orEmpty() }
        } catch (e: IOException) { null } catch (e: JSONException) { null }
        if (url != null) photos[n] = url
        return if (url.isNullOrEmpty()) p else p.copy(photo = url)
    }

    /** Nome desenhado, trailers, outra imagem larga e nota do IMDb. O código do TMDB que a lista traz leva ao do IMDb pelo Wikidata. */
    fun art(m: Meta, kind: Int): Meta {
        val tv = kind == Kind.SERIES; val type = if (tv) "series" else "movie"
        val code = m.imdb.ifEmpty { if (m.id > 0) code(m.id, tv) else search(m, type) }
        if (!Regex("tt\\d+").matches(code)) return m
        val d = get(cinema, "meta/$type/$code.json")?.optJSONObject("meta") ?: return m.copy(imdb = code)
        val a = m.year.toIntOrNull(); val b = d.str("releaseInfo").take(4).toIntOrNull()
        // Código errado na lista não pode trocar o nome desenhado de um filme pelo de outro.
        if (a != null && b != null && kotlin.math.abs(a - b) > 1) return m
        val back = d.str("background").ifEmpty { null }
        val backs = (m.backdrops.ifEmpty { listOfNotNull(m.backdrop) } + listOfNotNull(back)).distinct()
        val clips = (m.trailers + d.optJSONArray("trailers").objects().map { Clip(it.str("source"), "Trailer", if (it.str("type") == "Clip") "Cena" else "Trailer") }).filter { it.key.isNotEmpty() }.distinctBy { it.key }.take(12)
        val videos = if (tv) d.optJSONArray("videos").objects().groupBy({ it.optInt("season") }) { EpInfo(it.optInt("episode", it.optInt("number")), "", "", it.str("thumbnail").ifEmpty { null }, it.str("rating").toDoubleOrNull() ?: 0.0, it.str("released").take(10)) } else emptyMap()
        return m.copy(imdb = code, logo = m.logo ?: d.str("logo").ifEmpty { null }, imdbRating = d.str("imdbRating").toDoubleOrNull() ?: 0.0, backdrop = m.backdrop ?: back, backdrops = backs, trailers = clips, trailer = m.trailer ?: clips.firstOrNull()?.key,
            country = m.country.ifEmpty { d.str("country") }.split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString { country(it) ?: it }, runtime = if (m.runtime > 0) m.runtime else d.str("runtime").substringBefore(' ').toIntOrNull() ?: 0, videos = videos, tags = d.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.optString(it) } }.orEmpty())
    }
    /** Cartazes do momento, para o fundo da tela de entrada. Nada da pessoa vai no pedido. */
    fun window(): Window? {
        fun top(t: String) = get(cinema, "catalog/$t/top.json")?.optJSONArray("metas").objects().take(12)
        val m = top("movie"); val s = top("series"); if (m.isEmpty() && s.isEmpty()) return null
        return Window((m + s).firstOrNull { it.str("background").isNotEmpty() }?.str("background"), m.map { it.str("poster") }.filter { it.isNotEmpty() }, s.map { it.str("poster") }.filter { it.isNotEmpty() })
    }
    /**
     * O que está em alta, sem chave. A relação de sempre demora a notar uma estreia (a série do Harry Potter ficou de fora dela na semana em que o mundo só falava nisso);
     * por isso conta junto o que as pessoas andam procurando na Wikipédia, daqui e de fora. Quem está bem colocado em mais de uma relação sobe.
     */
    fun popular(kind: Int, now: Long = System.currentTimeMillis()): List<Trend> {
        val talk = talk(now); val top = get(cinema, "catalog/${if (kind == Kind.SERIES) "series" else "movie"}/top.json")?.optJSONArray("metas").objects().filter { TT.matches(it.str("id")) }.take(90)
        val score = LinkedHashMap<String, Double>(); val found = HashMap<String, Trend>()
        fun add(l: List<Pair<String, Trend>>, weight: Double) = l.forEachIndexed { n, (id, t) -> score[id] = (score[id] ?: 0.0) + weight / (8 + n)
            found[id] = found[id]?.let { it.copy(year = it.year ?: t.year, names = (it.names + t.names + t.title).distinct()) } ?: t }
        for ((l, weight) in talk) add(l.filter { it.kind == kind }.map { it.id to it.trend }, weight)
        add(top.map { it.str("id") }.zip(named(top)), .7)
        return score.entries.sortedByDescending { it.value }.map { found.getValue(it.key) }
    }
    private class Talk(val id: String, val kind: Int, val trend: Trend)
    @Volatile private var talked: Pair<Long, List<Pair<List<Talk>, Double>>>? = null
    private val quick by lazy { http.newBuilder().callTimeout(12, java.util.concurrent.TimeUnit.SECONDS).build() }
    /** Filmes e séries mais procurados na Wikipédia em português e em inglês, cada relação com o seu peso. Vale por três horas: os números saem uma vez por dia. */
    @Synchronized private fun talk(now: Long): List<Pair<List<Talk>, Double>> {
        talked?.takeIf { now - it.first in 0 until 3 * 3_600_000L }?.let { return it.second }
        val l = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { listOf("pt" to 1.0, "en" to .8).map { (lang, weight) -> async { talk(lang, now) to weight } }.awaitAll() }
        if (l.all { it.first.isNotEmpty() }) talked = now to l
        return l
    }
    private fun talk(lang: String, now: Long): List<Talk> = try {
        // O dia de hoje ainda não saiu, e o de ontem pode atrasar: junta os dois últimos que existirem.
        val day = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val views = HashMap<String, Long>(); var days = 0
        for (n in 1..3) { if (days == 2) break
            val a = ask(Request.Builder().url("${pages.trimEnd('/')}/metrics/pageviews/top/$lang.wikipedia/all-access/${day.format(java.util.Date(now - n * 86_400_000L))}"))?.optJSONArray("items")?.optJSONObject(0)?.optJSONArray("articles") ?: continue
            days++; a.objects().forEach { x -> val t = x.str("article"); if (t.isNotEmpty() && !INNER.containsMatchIn(t) && !t.contains("xxx", true)) views[t] = (views[t] ?: 0) + x.optLong("views") } }
        val best = views.entries.sortedByDescending { it.value }.take(500).map { it.key }
        if (best.isEmpty()) emptyList() else {
            val q = "SELECT ?a ?i (SAMPLE(?t) AS ?tv) (SAMPLE(?f) AS ?film) (MIN(YEAR(?d)) AS ?y) (GROUP_CONCAT(DISTINCT ?l; separator=\"|\") AS ?n) WHERE { VALUES ?a { ${best.joinToString(" ") { "<https://$lang.wikipedia.org/wiki/${address(it)}>" }} } " +
                "?a schema:about ?x. ?x wdt:P345 ?i. FILTER(STRSTARTS(?i,\"tt\")) OPTIONAL{?x wdt:P4983 ?t} OPTIONAL{?x wdt:P4947 ?f} OPTIONAL{?x wdt:P577|wdt:P580 ?d} OPTIONAL{?x rdfs:label|skos:altLabel ?l FILTER(LANG(?l) IN (\"pt-br\",\"pt\",\"mul\"))} } GROUP BY ?a ?i"
            val rows = ask(Request.Builder().url("${wiki.trimEnd('/')}/sparql").header("Accept", "application/sparql-results+json").post(okhttp3.FormBody.Builder().add("format", "json").add("query", q).build()))
                ?.optJSONObject("results")?.optJSONArray("bindings").objects()
            rows.mapNotNull { b -> fun v(k: String) = b.optJSONObject(k)?.str("value").orEmpty()
                val page = java.net.URLDecoder.decode(v("a").substringAfter("/wiki/").replace("+", "%2B"), "UTF-8"); val name = page.replace('_', ' ').substringBefore(" ("); val year = v("y").toIntOrNull()
                val kind = if (v("tv").isNotEmpty()) Kind.SERIES else if (v("film").isNotEmpty()) Kind.MOVIE else return@mapNotNull null
                // Sem o ano não dá para conferir: aí só vale o nome principal, não os apelidos.
                (views[page] ?: 0) to Talk(v("i"), kind, Trend(name, name, year, null, null, if (year == null) emptyList() else v("n").split('|').map { it.substringBefore(" (") }.filter { it.isNotBlank() }.distinct()))
            }.sortedByDescending { it.first }.map { it.second }.distinctBy { it.id }
        }
    } catch (e: IOException) { emptyList() } catch (e: JSONException) { emptyList() }
    private fun ask(r: Request.Builder): JSONObject? = quick.newCall(r.header("User-Agent", "Sintonia/1.0 (Android)").build()).execute().use { if (it.isSuccessful) JSONObject(it.body!!.string()) else null }
    /** O endereço da página do jeito que o Wikidata escreve. */
    private fun address(t: String) = listOf("%28" to "(", "%29" to ")", "%2C" to ",", "%3A" to ":", "%21" to "!", "%7E" to "~", "%3B" to ";", "%2F" to "/").fold(java.net.URLEncoder.encode(t, "UTF-8")) { s, (a, b) -> s.replace(a, b) }
    private companion object { val TT = Regex("tt\\d+"); /** páginas da própria Wikipédia, como "Especial:Pesquisar" */ val INNER = Regex("^[^_]+:[^_]") }
    /** Populares que dividem gêneros com um título; os que têm mais em comum vêm antes. */
    fun like(tags: List<String>, kind: Int): List<Trend> {
        val l = tags.take(3).flatMap { get(cinema, "catalog/${if (kind == Kind.SERIES) "series" else "movie"}/top/genre=$it.json")?.optJSONArray("metas").objects() }.distinctBy { it.str("id") }
        return named(l.sortedByDescending { x -> val g = x.optJSONArray("genres"); tags.count { t -> g != null && (0 until g.length()).any { g.optString(it) == t } } })
    }
    /** Lançados neste ano; em janeiro e fevereiro, também os do ano passado. */
    fun releases(kind: Int, now: Long): List<Trend> {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = now }; val y = c.get(java.util.Calendar.YEAR)
        val l = (if (c.get(java.util.Calendar.MONTH) < 2) listOf(y, y - 1) else listOf(y)).flatMap { get(cinema, "catalog/${if (kind == Kind.SERIES) "series" else "movie"}/year/genre=$it.json")?.optJSONArray("metas").objects() }
        return named(l.distinctBy { it.str("id") })
    }
    @Volatile private var known: List<String>? = null
    private val met = java.util.concurrent.ConcurrentHashMap<String, List<Works>>()
    /** Nomes completos de quem está nos títulos populares: "nolan" vira "Christopher Nolan". */
    fun faces(q: String): List<String> {
        val all = known ?: listOf("movie/top", "movie/top/genre=Drama", "movie/top/genre=Action", "movie/top/genre=Comedy", "series/top").flatMap { get(cinema, "catalog/$it.json")?.optJSONArray("metas").objects() }.flatMap { m ->
            listOf("director", "cast").flatMap { k -> m.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty() } }.filter { it.isNotBlank() }.also { if (it.isNotEmpty()) known = it }
        val words = q.split(' ')
        return all.filter { n -> val parts = Titles.norm(n).split(' '); words.all { w -> parts.any { it.startsWith(w) } } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(3)
    }
    /** Ator, atriz, direção ou criação, pelo nome digitado. Traz no máximo duas pessoas, as mais conhecidas. */
    fun person(q: String): List<Works> = met[q] ?: look(q).also { if (it.isNotEmpty()) met[q] = it }
    private fun look(q: String): List<Works> {
        val name = q.replace(Regex("[^\\p{L}\\p{M}' .-]"), " ").replace("'", " ").replace(Regex("\\s+"), " ").trim(); if (name.length < 4) return emptyList()
        val sparql = "SELECT ?p ?pl ?i ?l ?y ?s WHERE { SERVICE wikibase:mwapi { bd:serviceParam wikibase:endpoint 'www.wikidata.org'; wikibase:api 'EntitySearch'; mwapi:search '$name'; mwapi:language 'pt'. ?p wikibase:apiOutputItem mwapi:item. } " +
            "?p wdt:P31 wd:Q5. ?x wdt:P161|wdt:P57|wdt:P170 ?p; wdt:P345 ?i; wikibase:sitelinks ?s. FILTER(STRSTARTS(?i,'tt')) ?x rdfs:label ?l. FILTER(LANG(?l) IN ('pt-br','pt','en')) ?p rdfs:label ?pl. FILTER(LANG(?pl)='pt') OPTIONAL{?x wdt:P577 ?d. BIND(YEAR(?d) AS ?y)} } ORDER BY DESC(?s) LIMIT 1500"
        val rows = get(wiki, "sparql", "format" to "json", "query" to sparql)?.optJSONObject("results")?.optJSONArray("bindings").objects().map { b -> { k: String -> b.optJSONObject(k)?.str("value").orEmpty() } }
        val words = Titles.norm(name).split(' ')
        return rows.groupBy { it("p") }.values.filter { l -> Titles.norm(l[0]("pl")).let { n -> words.all { it in n } } }.map { l ->
            val works = l.groupBy { it("i") }.values.map { x -> val names = x.map { it("l").substringBefore(" (") }.distinct(); Triple(Trend(names[0], names[0], x.mapNotNull { it("y").toIntOrNull() }.minOrNull(), null, null, names), x[0]("s").toIntOrNull() ?: 0, 0) }
            Works(l[0]("pl"), works.sortedByDescending { it.second }.map { it.first }) to works.sumOf { it.second }
        }.sortedByDescending { it.second }.take(2).map { it.first }
    }
    /** Dá a cada título (código do IMDb, nome e ano) o nome em português. */
    fun named(all: List<JSONObject>): List<Trend> {
        val l = all.filter { TT.matches(it.str("id")) }.take(90)
        if (l.isEmpty()) return emptyList()
        val q = "SELECT ?i ?l WHERE { VALUES ?i { ${l.joinToString(" ") { "\"${it.str("id")}\"" }} } ?x wdt:P345 ?i; rdfs:label|skos:altLabel ?l. FILTER(LANG(?l) IN (\"pt-br\", \"pt\")) }"
        val names = get(wiki, "sparql", "format" to "json", "query" to q)?.optJSONObject("results")?.optJSONArray("bindings").objects()
            .groupBy({ it.optJSONObject("i")?.str("value").orEmpty() }) { it.optJSONObject("l")?.str("value").orEmpty().substringBefore(" (") }
        return l.map { Trend(it.str("name"), it.str("name"), it.str("releaseInfo").take(4).toIntOrNull(), null, null, names[it.str("id")].orEmpty()) }
    }
    fun country(en: String): String? = java.util.Locale.getISOCountries().firstOrNull { java.util.Locale("", it).getDisplayCountry(java.util.Locale.ENGLISH) == en }?.let { java.util.Locale("", it).getDisplayCountry(java.util.Locale("pt", "BR")) }
    private fun code(id: Int, tv: Boolean): String = get(wiki, "sparql", "format" to "json", "query" to "SELECT ?i WHERE { ?x wdt:${if (tv) "P4983" else "P4947"} \"$id\"; wdt:P345 ?i } LIMIT 1")
        ?.optJSONObject("results")?.optJSONArray("bindings").objects().firstOrNull()?.optJSONObject("i")?.str("value").orEmpty()
    /** Sem o ano na lista, só vale quando um único título tem aquele nome: com dois, seria um palpite. */
    private fun search(m: Meta, type: String): String {
        val same = get(cinema, "catalog/$type/top/search=${m.title.replace('/', ' ')}.json")?.optJSONArray("metas").objects().filter { Titles.norm(it.str("name")) == Titles.norm(m.title) }
        return (if (m.year.isEmpty()) same.singleOrNull() else same.firstOrNull { it.str("releaseInfo").take(4) == m.year.take(4) })?.str("id").orEmpty()
    }

    /** Aberturas e créditos marcados pela comunidade. season 0 = filme. */
    fun skips(m: Meta, season: Int, episode: Int): List<Skip> {
        val ep = if (season > 0) arrayOf("season" to "$season", "episode" to "$episode") else emptyArray()
        val a = if (season > 0 && m.imdb.isNotEmpty()) get(introDb, "segments", "imdb_id" to m.imdb, *ep)?.let { d ->
            listOf("intro" to Skip.Kind.INTRO, "recap" to Skip.Kind.RECAP, "outro" to Skip.Kind.CREDITS).mapNotNull { (n, k) -> d.optJSONObject(n)?.let { skip(k, it) } }
        }.orEmpty() else emptyList()
        if (a.any { it.kind == Skip.Kind.INTRO } && a.any { it.kind == Skip.Kind.CREDITS }) return a
        val id = if (m.id > 0) "tmdb_id" to "${m.id}" else if (m.imdb.isNotEmpty()) "imdb_id" to m.imdb else return a
        // O mesmo código do TMDB pode ser de um filme e de uma série; confere o tipo da resposta.
        val b = get(theIntro, "v2/media", id, *ep)?.takeIf { it.str("type") == if (season > 0) "tv" else "movie" }?.let { d ->
            listOf("intro" to Skip.Kind.INTRO, "recap" to Skip.Kind.RECAP, "credits" to Skip.Kind.CREDITS).flatMap { (n, k) -> d.optJSONArray(n).objects().mapNotNull { skip(k, it) } }
        }.orEmpty()
        return a + b.filter { x -> a.none { it.kind == x.kind } }
    }
    private fun skip(k: Skip.Kind, o: JSONObject): Skip? {
        val s = if (o.isNull("start_ms")) 0L else o.optLong("start_ms"); val e = if (o.isNull("end_ms")) null else o.optLong("end_ms")
        return Skip(k, s, e).takeIf { if (e == null) k == Skip.Kind.CREDITS && s > 0 else e - s >= 3_000 }
    }
}
