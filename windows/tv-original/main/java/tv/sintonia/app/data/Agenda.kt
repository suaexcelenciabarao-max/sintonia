package tv.sintonia.app.data

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*

/**
 * Jogos de um dia e os canais que transmitem cada um no Brasil, do 365Scores. Não é uma API oficial:
 * se ela falhar ou mudar, os jogos da ESPN continuam e só some a informação do canal.
 */
class Agenda(private val http: OkHttpClient, private val base: String = "https://webws.365scores.com/web", private val pics: String = "https://imagecache.365scores.com/image/upload/f_png,w_96,h_96,c_limit,q_auto:eco,dpr_1") {
    private val same = "appTypeId=5&langId=31&timezoneName=America/Sao_Paulo&userCountryId=21"
    private val zone = TimeZone.getTimeZone("America/Sao_Paulo")

    private suspend fun json(url: String, fresh: Boolean): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val r = Request.Builder().url(url).apply { if (fresh) cacheControl(okhttp3.CacheControl.FORCE_NETWORK) }.build()
            http.newCall(r).execute().use { if (it.isSuccessful) JSONObject(it.body!!.string()) else null }
        } catch (e: IOException) { null } catch (e: JSONException) { null }
    }

    /** Futebol do mundo todo, NBA e NFL no dia de [at]. */
    suspend fun day(at: Long, fresh: Boolean = false): List<Game> {
        val d = SimpleDateFormat("dd/MM/yyyy", Locale.US).apply { timeZone = zone }.format(Date(at))
        val j = json("$base/games/allscores/?$same&sports=1,2,6&startDate=$d&endDate=$d&showOdds=false&withTop=true", fresh) ?: return emptyList()
        return withContext(Dispatchers.Default) { try { parse(j) } catch (e: JSONException) { emptyList() } }
    }

    private fun parse(j: JSONObject): List<Game> {
        val comps = j.optJSONArray("competitions").objects().associateBy { it.optInt("id") }
        return j.optJSONArray("games").objects().mapNotNull { g -> game(g, comps[g.optInt("competitionId")]) }
    }

    private fun game(g: JSONObject, comp: JSONObject?): Game? {
        val name = comp?.str("name").orEmpty().ifEmpty { g.str("competitionDisplayName").substringBefore(" - ") }
        val league = when (g.optInt("sportId")) { 1 -> known(name, comp?.optInt("countryId") ?: 0); 2 -> if (name == "NBA") "NBA" else return null; 6 -> if (name == "NFL") "NFL" else return null; else -> return null }
        val text = g.str("statusText"); if (text.startsWith("Cancelad") || text.startsWith("Adiad")) return null
        val h = g.optJSONObject("homeCompetitor") ?: return null; val a = g.optJSONObject("awayCompetitor") ?: return null
        val start = time(g.str("startTime")) ?: return null; val phase = g.optInt("statusGroup"); val live = phase == 3; val over = phase == 4
        fun crest(c: JSONObject) = "$pics/v${c.optInt("imageVersion", 1)}/Competitors/${c.optInt("id")}"
        fun score(c: JSONObject) = c.optDouble("score", -1.0).toInt().let { if (it < 0 || !live && !over) "" else "$it" }
        fun color(c: JSONObject) = c.str("color").removePrefix("#")
        fun names(c: JSONObject) = listOf(c.str("name"), c.str("longName"), c.str("shortName")).filter { it.isNotEmpty() }.distinct()
        val clock = if (over) "Encerrado" else if (!live) "" else g.str("gameTimeDisplay").ifEmpty { text }
        return Game(g.optInt("id").toString(), league, h.str("name"), a.str("name"), names(h), names(a), start, crest(h), crest(a), live, PATH, score(h), score(a), clock, over, color(h), color(a),
            stage = g.str("stageName").takeIf { "Regular" !in it }.orEmpty(), badge = comp?.let { "$pics/v${it.optInt("imageVersion", 1)}/Competitions/${it.optInt("id")}" },
            onTv = g.optBoolean("hasTVNetworks"), fame = (if (comp?.optBoolean("isTop") == true) 40 else 0) + ((h.optInt("popularityRank") + a.optInt("popularityRank")) / 2_000).coerceAtMost(30) + (if (g.optBoolean("hasTVNetworks")) 25 else 0) + (if (comp?.optInt("countryId") == 21) 12 else 0))
    }

    /** Os campeonatos que o app já conhece ficam com o nome de sempre, para juntar com a ESPN. */
    private fun known(n: String, country: Int): String { val s = Titles.norm(n); return when {
        s == "campeonato ingles" || s == "premier league" -> "Premier League"; s == "campeonato espanhol" -> "La Liga"; s == "campeonato italiano" -> "Italiano"; s == "campeonato alemao" || s == "bundesliga" -> "Alemão"; s == "campeonato frances" -> "Francês"
        country == 21 && (s == "campeonato brasileiro" || s == "brasileirao" || "serie a" in s) -> "Brasileirão"; country == 21 && "serie b" in s -> "Série B"; s == "copa do brasil" -> "Copa do Brasil"
        "champions league" in s && "uefa" in s || s == "liga dos campeoes" -> "Champions League"; "libertadores" in s -> "Libertadores"; "sul americana" in s -> "Sul-Americana"; "europa league" in s -> "Europa League"
        else -> n } }

    private val networks = Collections.synchronizedMap(HashMap<String, List<String>>())
    /** Emissoras brasileiras de um jogo, como o 365Scores informa. */
    suspend fun tv(id: String): List<String> = networks[id] ?: run {
        val g = json("$base/game/?$same&gameId=$id", false)?.optJSONObject("game") ?: return emptyList()
        g.optJSONArray("tvNetworks").objects().filter { it.optInt("countryId", 21) == 21 }.map { it.str("name") }.filter { it.isNotEmpty() }.distinct().also { if (it.isNotEmpty()) networks[id] = it }
    }
    suspend fun withTv(l: List<Game>): List<Game> = coroutineScope { val gate = Semaphore(6)
        l.map { g -> if (!g.onTv || g.tv.isNotEmpty()) async { g } else async { gate.withPermit { g.copy(tv = tv(g.ref.ifEmpty { g.id })) } } }.awaitAll() }

    /** Página de um jogo que só existe aqui: gols, cartões e local. */
    suspend fun match(g: Game): Match? {
        val x = json("$base/game/?$same&gameId=${g.id}", true)?.optJSONObject("game") ?: return null
        val n = game(x, null) ?: g; val home = x.optJSONObject("homeCompetitor")?.optInt("id")
        val who = x.optJSONArray("members").objects().associate { it.optInt("id") to it.str("shortName").ifEmpty { it.str("name") } }
        val plays = x.optJSONArray("events").objects().mapNotNull { e ->
            val t = e.optJSONObject("eventType"); val label = t?.str("name").orEmpty(); val s = Titles.norm(label)
            val kind = when { s.startsWith("gol") -> Play.Kind.GOAL; "amarelo" in s && "vermelho" !in s -> Play.Kind.YELLOW; "vermelho" in s -> Play.Kind.RED; s.startsWith("substitui") -> Play.Kind.SWAP; else -> return@mapNotNull null }
            Play(e.str("gameTimeDisplay"), listOf(label, who[e.optInt("playerId")].orEmpty()).filter { it.isNotEmpty() }.joinToString(": "), kind, e.optInt("competitorId") == home)
        }
        return Match(if (n.live) "in" else if (n.over) "post" else "pre", n.clock, n.homeScore, n.awayScore, x.optJSONObject("venue")?.str("name").orEmpty(), emptyList(), plays, emptyList(), emptyList(), null, null, false, emptyList(), emptyList(), emptyList())
    }

    /** Placar de agora. */
    suspend fun scores(l: List<Game>): List<Game> { val ids = l.mapTo(HashSet()) { it.id }; return l.map { day0(it.start) }.distinct().flatMap { day(it, true) }.filter { it.id in ids } }
    private fun day0(t: Long) = Calendar.getInstance(zone).apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    companion object {
        const val PATH = "365"
        private val iso = Regex("(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})(?:\\.\\d+)?(?:([+-])(\\d{2}):(\\d{2})|Z)?")
        fun time(s: String): Long? { val m = iso.find(s) ?: return null
            val t = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(m.groupValues[1])?.time ?: return null
            val off = (m.groupValues[3].toIntOrNull() ?: 0) * 60 + (m.groupValues[4].toIntOrNull() ?: 0); return if (m.groupValues[2] == "-") t + off * 60_000L else t - off * 60_000L }

        /** O mesmo jogo nas duas fontes: hora parecida e pelo menos um nome de cada lado igual. */
        fun same(a: Game, b: Game): Boolean = kotlin.math.abs(a.start - b.start) <= 20 * 60_000L && alike(a.homeNames, b.homeNames) && alike(a.awayNames, b.awayNames)
        private val noise = setOf("fc", "cf", "sc", "ac", "afc", "ec", "clube", "club", "de", "do", "da", "the", "city", "united", "real")
        private fun alike(a: List<String>, b: List<String>): Boolean = a.any { x -> b.any { y -> val p = Titles.norm(x); val q = Titles.norm(y)
            p == q || (p.split(' ') - noise).filter { it.length > 3 }.toSet().intersect((q.split(' ') - noise).toSet()).isNotEmpty() } }

        /** Junta as duas fontes: fica o jogo da ESPN, que tem mais detalhes, com os canais do 365Scores; o que só um lado tem também entra. */
        fun merge(espn: List<Game>, other: List<Game>): List<Game> {
            val used = HashSet<String>()
            val a = espn.map { g -> other.firstOrNull { it.id !in used && it.sport == g.sport && same(it, g) }?.let { o -> used += o.id; g.copy(onTv = o.onTv, ref = o.id, fame = o.fame) } ?: g }
            return a + other.filter { it.id !in used }
        }

        /** O mesmo canal escrito de vários jeitos: "GE TV" e "GETV", "Disney+" e "Disney Plus 1", "Amazon Prime" e "Prime Video". */
        private fun canon(key: String) = key.removePrefix("tv ").replace(Regex("^(amazon )?prime( video)?\\b"), "prime video").replace(Regex("^(disney|paramount) plus\\b"), "$1").replace(" ", "")
        /** Como o nome de uma emissora pode começar na lista, para buscar os canais no banco. */
        fun prefixes(tv: String): List<String> { val n = Titles.norm(tv).removePrefix("tv "); val w = n.substringBefore(' ').trimEnd { it.isDigit() }
            return (if ("prime" in n) listOf("prime", "amazon prime") else listOfNotNull(w, "tv $w", Regex("(.+?)(tv|sports?|net)").matchEntire(w)?.let { "${it.groupValues[1]} ${it.groupValues[2]}" })).filter { it.length > 2 } }
        /** "ESPN 4" e "ESPN4 FHD" são o mesmo canal; "Globo" vale por "Globo SP". */
        fun channels(tv: List<String>, mine: List<Item>): List<Item> = tv.flatMap { t ->
            val n = canon(Titles.channelKey(t))
            val l = mine.filter { it.kind == Kind.LIVE }.map { it to canon(Titles.channelKey(it.name)) }
            l.filter { it.second == n || it.second == n + "1" || it.second + "1" == n }.ifEmpty { if (n.last().isDigit()) emptyList() else l.filter { Regex("${Regex.escape(n)}(sp|rj|saopaulo|rio|clubes)").matches(it.second) } }.map { it.first }
        }.distinctBy { Titles.channelKey(it.name) }.take(6)
    }
}
