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
        val name = comp?.str("name").orEmpty().ifEmpty { g.str("competitionDisplayName").substringBefore(" - ").substringAfterLast(", ") }
        val league = when (g.optInt("sportId")) { 1 -> known(name, comp?.optInt("countryId") ?: 0); 2 -> if (name == "NBA") "NBA" else return null; 6 -> if (name == "NFL") "NFL" else return null; else -> return null }
        val text = g.str("statusText"); if (text.startsWith("Cancelad") || text.startsWith("Adiad")) return null
        val h = g.optJSONObject("homeCompetitor") ?: return null; val a = g.optJSONObject("awayCompetitor") ?: return null
        val start = time(g.str("startTime")) ?: return null; val phase = g.optInt("statusGroup"); val live = phase == 3; val over = phase == 4
        fun crest(c: JSONObject) = "$pics/v${c.optInt("imageVersion", 1)}/Competitors/${c.optInt("id")}"
        fun score(c: JSONObject) = c.optDouble("score", -1.0).toInt().let { if (it < 0 || !live && !over) "" else "$it" }
        fun color(c: JSONObject) = c.str("color").removePrefix("#")
        fun names(c: JSONObject) = listOf(c.str("name"), c.str("longName"), c.str("shortName")).filter { it.isNotEmpty() }.distinct()
        val clock = if (over) "Encerrado" else if (!live) "" else g.str("gameTimeDisplay").let { t -> val q = quarter.matchEntire(text)?.groupValues?.get(1); if (t.isEmpty()) text else if (q != null && tv.sintonia.app.PHONE) "${q}º $t" else t }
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
        private val quarter = Regex("Q(\\d)")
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

        /** O mesmo canal escrito de vários jeitos: "GE TV" e "GETV", "X Sports" e "Xsports". */
        private fun canon(key: String) = key.removePrefix("tv ").replace(" ", "")

        /** Serviços que abrem um canal por jogo. Cada lista escreve do seu jeito: junto, separado, com sigla antes ou no meio da frase. */
        private class Service(val name: String, words: String, /** pedaços sem espaço para buscar no banco */ val pieces: List<String>) { val at = Regex("(?<![a-z0-9])(?:$words)(?![a-z])") }
        private val services = listOf(
            Service("Disney+", "disney ?plus|disney", listOf("disney")), Service("DAZN", "da ?zn", listOf("dazn")),
            Service("Prime Video", "amazon ?prime ?video|amazon ?prime|prime ?video|amazon|prime", listOf("prime", "amazon")),
            Service("Cazé TV", "caze ?tv|caze", listOf("caze")), Service("GOAT", "goat ?tv|goat", listOf("goat")), Service("Paramount+", "paramount ?plus|paramount", listOf("paramount")),
            Service("Apple TV+", "apple ?tv ?plus|apple ?tv|apple", listOf("apple")), Service("HBO Max", "hbo ?max", listOf("hbomax")), Service("Nosso Futebol", "nosso ?futebol(?: ?plus)?", listOf("nossofutebol")),
            Service("NBA League Pass", "nba ?league ?pass|nba ?pass", listOf("nbaleaguepass", "nbapass")))
        /** Palavras que não mudam o canal. */
        private val filler = setOf("br", "bra", "brasil", "brazil", "ao", "vivo", "live", "canal", "canais", "jogo", "jogos", "evento", "eventos", "event", "events", "ch", "tv", "ppv", "opcao", "op", "full", "backup", "esporte", "esportes", "futebol", "plus", "tela", "sinal", "link", "premium")
        /** Com uma destas, é outro canal: o infantil, o de filmes, o de outro país. */
        private val other = setOf("channel", "junior", "jr", "xd", "kids", "infantil", "infantis", "desenhos", "historias", "24h", "box", "ringside", "women", "novelas", "series", "serie", "filmes", "filme", "cine", "cinema", "movies", "radio", "music", "trailer", "news",
            "us", "usa", "eua", "uk", "es", "esp", "espanha", "pt", "portugal", "it", "italia", "de", "alemanha", "fr", "franca", "ar", "arg", "argentina", "uy", "mx", "mexico", "ca", "canada", "jp", "japao", "co", "cl", "pe", "latam")
        private val clockTime = Regex("\\b\\d{1,2}(?:[:h]\\d{2}|h)\\b|\\b\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?\\b", RegexOption.IGNORE_CASE); private val versus = Regex(" (?:x|vs|versus) ")
        private fun key(raw: String) = Titles.channelKey(raw.replace(clockTime, " ").replace("+", " plus "))
        private fun service(tv: String): Service? { val k = key(tv).removePrefix("canal ").removePrefix("tv "); return services.firstOrNull { it.at.matches(k) } }
        /** O número do canal dentro do serviço; sem número é o primeiro. Nulo: não é um canal desse serviço. */
        private fun slot(s: Service, raw: String): Int? {
            // O nome do canal pode trazer o jogo que ele passa: esse é tratado à parte.
            val k = key(raw); if (versus.containsMatchIn(k)) return null
            val m = s.at.find(k) ?: return null; val before = k.take(m.range.first); val after = k.drop(m.range.last + 1); val rest = "$before $after".split(' ').filter { it.isNotEmpty() }
            if (rest.any { it in other }) return null
            val n = Regex("\\d{1,2}(?!\\d)").find(after)?.value ?: Regex("\\d{1,2}(?!\\d)").findAll(before).lastOrNull()?.value
            // Sem número, só vale o nome puro: "Disney Teen" não é o Disney+.
            return n?.toInt() ?: if (rest.all { it in filler }) 1 else null
        }
        private fun of(c: Item): Pair<Service, Int>? = services.firstNotNullOfOrNull { s -> slot(s, c.name)?.let { s to it } }
        private val numbered = Regex("(.+?) ?(?:canal|jogo|evento) ?0*(\\d{1,2})")

        /** "BR | ESPN 2 FHD", "Canal ESPN2" e "ESPN 2 ao vivo" valem por "ESPN 2". */
        fun plain(raw: String): String { val all = Titles.channelKey(raw).split(' ').filter { it.isNotEmpty() }
            var a = all; while (a.size > 1 && a[0] in filler) a = a.drop(1); while (a.size > 1 && a.last() in setOf("br", "brasil", "brazil", "vivo", "ao", "live", "backup", "full")) a = a.dropLast(1)
            return (if (a.size == 1 && (a[0] in filler || a[0].all(Char::isDigit))) all else a).joinToString(" ") }

        /** Pedaços do nome de uma emissora, sem espaços, para buscar os canais em qualquer parte do nome. */
        fun pieces(tv: String): List<String> = service(tv)?.pieces ?: listOf(canon(key(tv)).trimEnd { it.isDigit() }).filter { it.length > 2 }

        /** Os canais numerados do serviço que transmite, quando a lista tem vários e não diz qual é o do jogo. */
        fun slots(tv: List<String>, mine: List<Item>): List<Item> { val live = mine.filter { it.kind == Kind.LIVE }
            return tv.flatMap { t -> val s = service(t); val n = canon(Titles.channelKey(t))
                if (s != null) live.mapNotNull { c -> slot(s, c.name)?.let { c to it } }.distinctBy { it.second }.sortedBy { it.second }.map { it.first }.takeIf { it.size > 1 }.orEmpty()
                else if (n.isEmpty() || n.last().isDigit() || live.any { canon(plain(it.name)) == n }) emptyList()
                else live.mapNotNull { c -> numbered.matchEntire(plain(c.name))?.takeIf { canon(it.groupValues[1]) == n }?.let { c to it.groupValues[2].toInt() } }.distinctBy { it.second }.sortedBy { it.second }.map { it.first }
            }.distinctBy { it.sourceId to it.rid } }
        fun slotName(c: Item) = of(c)?.let { (s, n) -> "${s.name} $n" } ?: c.name
        /** Onde a fonte diz que o jogo passa, tenha a pessoa o canal ou não. Só o que ela informa: aqui não se deduz nada. */
        fun told(g: Game): List<String> = g.tv.map { it.replace("Youtube", "YouTube") }
        /** A mesma informação em uma frase. */
        fun toldLine(g: Game): String = told(g).let { l -> if (l.isNotEmpty()) "Transmissão: ${l.take(4).joinToString(", ")}" else "Transmissão não informada" }
        /** E no espaço de um cartão. */
        fun toldShort(h: Highlight): String { val l = h.game?.let(::told).orEmpty()
            return if (l.isNotEmpty()) l.take(2).joinToString(" e ") + (if (l.size > 2) " +${l.size - 2}" else "") else h.channel?.name ?: "Transmissão não informada" }

        /** O que pesquisar para achar o canal à mão: as emissoras informadas e os times. */
        fun hints(h: Highlight): List<String> { val g = h.game ?: return emptyList()
            return (told(g).filter { !Titles.norm(it).startsWith("youtube") }.map { t -> service(t)?.name?.removeSuffix("+") ?: t.trim().trimEnd { it.isDigit() || it == ' ' } }.distinct().take(2) + (if (g.pair) listOf(g.home, g.away) else listOf(g.league))).filter { it.isNotEmpty() }.distinct() }
        /** "Disney+ • 7 canais". */
        fun slotsLabel(l: List<Item>) = l.groupBy { of(it)?.first?.name ?: it.name.substringBefore(':').trim() }.entries.take(2).joinToString(" e ") { (s, c) -> if (c.size == 1) s else "$s • ${c.size} canais" }

        /** O canal que traz o próprio jogo no nome: "DAZN 2 | Real Madrid x Barcelona 17:00". */
        fun titled(g: Game, named: List<Item>): Item? { if (!g.pair) return null
            fun has(k: String, names: List<String>) = names.any { val n = Titles.norm(it); n.length > 2 && " $n " in " $k " }
            return named.firstOrNull { c -> val k = Titles.norm(c.name); versus.containsMatchIn(k) && !Regex("reprise|replay|melhores momentos|classico").containsMatchIn(k) && has(k, g.homeNames) && has(k, g.awayNames) } }

        /** "ESPN 4" e "ESPN4 FHD" são o mesmo canal; "Globo" vale por "Globo SP". */
        fun channels(tv: List<String>, mine: List<Item>): List<Item> { val live = mine.filter { it.kind == Kind.LIVE }; val l = live.map { it to canon(plain(it.name)) }
            return tv.flatMap { t -> val s = service(t); val n = canon(Titles.channelKey(t))
                if (s != null) live.mapNotNull { c -> slot(s, c.name)?.let { c to it } }.let { x -> if (x.distinctBy { it.second }.size == 1) x.map { it.first } else emptyList() }
                else if (n.isEmpty()) emptyList()
                else l.filter { it.second == n || it.second == n + "1" || it.second + "1" == n }.ifEmpty { slots(listOf(t), mine).takeIf { it.size == 1 }?.map { it to n }.orEmpty() }
                    .ifEmpty { if (n.last().isDigit()) emptyList() else l.filter { Regex("${Regex.escape(n)}(sp|rj|saopaulo|rio|clubes|1clubes)").matches(it.second) } }.map { it.first }
            }.distinctBy { Titles.channelKey(it.name) }.take(6) }
    }
}
