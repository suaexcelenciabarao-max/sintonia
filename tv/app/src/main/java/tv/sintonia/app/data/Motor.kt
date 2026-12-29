package tv.sintonia.app.data

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

/** Um treino, uma classificação ou a corrida. */
data class Lap(val name: String, val start: Long)
data class Driver(val name: String, val flag: String?)
data class Race(val id: String, val series: String, val name: String, val place: String, val flag: String?, val start: Long, val laps: List<Lap>, val live: Boolean, val over: Boolean,
                /** os três primeiros, quando a fonte diz */ val podium: List<Driver> = emptyList(), /** falso quando só o dia foi divulgado */ val timed: Boolean = true)
data class Season(val series: String, val races: List<Race>, val table: Standing?)
data class Motor(val seasons: List<Season>, /** corridas e programas que o guia da pessoa mostra */ val shows: List<Highlight>, /** ainda faltam categorias */ val loading: Boolean = false)

/** Automobilismo: calendários e resultados públicos da ESPN e da MotoGP. Não são APIs oficiais: uma falha só deixa aquela categoria de fora. */
class Motorsport(private val http: OkHttpClient, private val espn: String = "https://site.api.espn.com/apis/site/v2/sports", private val moto: String = "https://api.motogp.pulselive.com/motogp/v1") {
    private suspend fun text(url: String, fresh: Boolean = false): String? = withContext(Dispatchers.IO) { try { http.newCall(Request.Builder().url(url).apply { if (fresh) cacheControl(okhttp3.CacheControl.FORCE_NETWORK) }.build()).execute().use { if (it.isSuccessful) it.body!!.string() else null } } catch (e: java.io.IOException) { null } }

    /** Cada categoria sai assim que chega: a mais lenta não segura as outras. */
    fun seasons(now: Long): Flow<Season> = channelFlow {
        listOf(FORMULA to "f1", INDY to "irl", NASCAR to "nascar-premier").forEach { (n, p) -> launch { guarded { american(n, p, now) }?.let { send(it) } } }
        launch { guarded { bikes(now) }?.let { s -> send(s); guarded { crowned(s) }?.let { send(it) } } }
    }
    /** Corridas e lutas de ontem a depois de amanhã, para os avisos. Nulo quando nada respondeu. */
    suspend fun beats(paths: Set<String>, now: Long): List<Beat>? = coroutineScope {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }; val dates = "${day.format(Date(now - 86_400_000L))}-${day.format(Date(now + 2 * 86_400_000L))}"
        paths.map { p -> async { try {
            if (p == Beats.MOTO) text("$moto/events?seasonYear=${year(now)}")?.let { t -> withContext(Dispatchers.Default) { bikes(t, now) } }?.filter { it.timed && it.start > now - 86_400_000L && it.start < now + 2 * 86_400_000L }
                // A MotoGP não informa ao vivo: só dá para avisar a largada, pelo horário.
                ?.map { Beat(it.id, it.id, p, MOTOGP, Beat.Kind.RACE, it.name, it.start, if (now >= it.start) Beats.ON else Beats.WAIT, crest = it.flag) }
            else text("$espn/$p/scoreboard?dates=$dates&lang=pt&region=br&limit=300", true)?.let { t -> withContext(Dispatchers.Default) { if (p == Beats.UFC) Beats.fights(t) else Beats.races(t, p) } }
        } catch (e: JSONException) { null } } }.awaitAll().filterNotNull().let { if (it.isEmpty() && paths.isNotEmpty()) null else it.flatten() }
    }
    private suspend fun guarded(b: suspend () -> Season?): Season? = try { b()?.takeIf { it.races.isNotEmpty() } } catch (e: JSONException) { null }
    private fun year(now: Long) = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)

    private suspend fun american(name: String, path: String, now: Long): Season? = coroutineScope {
        val table = async { text("${espn.replace("/apis/site/v2/", "/apis/v2/")}/racing/$path/standings?lang=pt&region=br") }
        suspend fun get(dates: String) = text("$espn/racing/$path/scoreboard?dates=$dates&lang=pt&region=br&limit=300")?.let { t -> withContext(Dispatchers.Default) { parse(t, name) } }.orEmpty()
        // Só dos últimos meses para cá: a temporada inteira com resultados passa de 800 KB. Entre uma temporada e outra, as próximas corridas são as do ano que vem.
        val y = year(now); val back = now - 70 * 86_400_000L; val day = SimpleDateFormat("yyyyMMdd", Locale.US)
        val near = async { get("${day.format(Date(back))}-${year(back)}1231") }; val here = if (year(back) != y) async { get("$y") } else null; val late = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.MONTH) >= Calendar.OCTOBER; val ahead = if (late) async { get("${y + 1}") } else null
        val a = near.await() + here?.await().orEmpty(); val l = if (a.none { !it.over }) a + (ahead?.await() ?: get("${y + 1}")) else a.also { ahead?.cancel() }
        val last = l.filter { it.over }.maxOfOrNull { year(it.start) } ?: y
        Season(name, l.distinctBy { it.id }.sortedBy { it.start }, table.await()?.let { t -> Espn.table(t, name)?.copy(league = "$name $last") })
    }

    private suspend fun bikes(now: Long): Season? = coroutineScope {
        val y = year(now); suspend fun get(n: Int) = text("$moto/events?seasonYear=$n")?.let { t -> withContext(Dispatchers.Default) { bikes(t, now) } }.orEmpty()
        val a = get(y); val l = (if (a.none { !it.over }) a + get(y + 1) else a).sortedBy { it.start }
        Season(MOTOGP, l, null)
    }
    /** O pódio da MotoGP pede cinco consultas em sequência; chega depois do calendário. */
    private suspend fun crowned(s: Season): Season? { val last = s.races.lastOrNull { it.over } ?: return null; val top = podium(year(last.start)); return if (top.isEmpty()) null else s.copy(races = s.races.map { if (it.id == last.id) it.copy(podium = top) else it }) }
    private suspend fun podium(y: Int): List<Driver> {
        val s = text("$moto/results/seasons")?.let { JSONArray(it).objects() }?.firstOrNull { it.optInt("year") == y }?.str("id") ?: return emptyList()
        val c = text("$moto/results/categories?seasonUuid=$s")?.let { JSONArray(it).objects() }?.firstOrNull { it.str("name").startsWith("MotoGP") }?.str("id") ?: return emptyList()
        val e = text("$moto/results/events?seasonUuid=$s&isFinished=true")?.let { JSONArray(it).objects() }?.filter { !it.optBoolean("test") }?.maxByOrNull { it.str("date_start") }?.str("id") ?: return emptyList()
        val r = text("$moto/results/sessions?eventUuid=$e&categoryUuid=$c")?.let { JSONArray(it).objects() }?.firstOrNull { it.str("type") == "RAC" }?.str("id") ?: return emptyList()
        return text("$moto/results/session/$r/classification?test=false")?.let { JSONObject(it).optJSONArray("classification").objects() }.orEmpty().filter { it.optInt("position") in 1..3 }.sortedBy { it.optInt("position") }
            .mapNotNull { x -> x.optJSONObject("rider")?.let { Driver(it.str("full_name"), flag(it.optJSONObject("country")?.str("iso"))) } }
    }

    companion object {
        const val FORMULA = "Fórmula 1"; const val MOTOGP = "MotoGP"; const val INDY = "Indy"; const val NASCAR = "NASCAR"
        val ORDER = listOf(FORMULA, "Stock Car", MOTOGP, INDY, NASCAR, "Fórmula 2", "Fórmula E", "Endurance", "Rali", "Superbike", "Motocross", "Porsche Cup", "Copa Truck", "Kart", SPECIAL)
        const val SPECIAL = "Corridas e especiais"
        private val pt = Locale("pt", "BR")
        private fun flag(iso: String?) = iso?.takeIf { it.length == 2 }?.let { "https://flagcdn.com/w160/${it.lowercase()}.png" }
        private val lands by lazy { Locale.getISOCountries().associateBy { Titles.norm(Locale("", it).getDisplayCountry(pt)) } + mapOf("usa" to "US", "eua" to "US", "holanda" to "NL", "inglaterra" to "GB", "gra bretanha" to "GB", "bahrein" to "BH", "catar" to "QA", "qatar" to "QA", "monaco" to "MC") }
        private val iso = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})")
        fun zulu(s: String) = iso.find(s)?.let { Xmltv.time(it.groupValues.drop(1).joinToString("")) }
        /** "2027-03-07T15:00:00+0700" ou "+07:00" */
        fun offset(s: String): Long? = try { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).parse(s.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2"))?.time } catch (e: java.text.ParseException) { null }

        private val names = mapOf("FP1" to "Treino 1", "FP2" to "Treino 2", "FP3" to "Treino 3", "SS" to "Classificação da sprint", "SR" to "Sprint", "Qual" to "Classificação", "Race" to "Corrida", "Q1" to "Classificação", "SPR" to "Sprint", "RAC" to "Corrida")
        fun parse(json: String, series: String): List<Race> = JSONObject(json).optJSONArray("events").objects().mapNotNull { e ->
            val l = e.optJSONArray("competitions").objects(); val race = l.firstOrNull { it.optJSONObject("type")?.str("abbreviation") == "Race" } ?: l.lastOrNull() ?: return@mapNotNull null
            val start = zulu(race.str("date")) ?: return@mapNotNull null; val type = (race.optJSONObject("status") ?: e.optJSONObject("status"))?.optJSONObject("type"); if (type?.str("name") in setOf("STATUS_CANCELED", "STATUS_POSTPONED")) return@mapNotNull null
            val at = e.optJSONObject("circuit"); val where = at?.optJSONObject("address"); val land = where?.str("country").orEmpty()
            val top = if (type?.str("state") != "post") emptyList() else race.optJSONArray("competitors").objects().filter { it.optInt("order") in 1..3 }.sortedBy { it.optInt("order") }.mapNotNull { x -> x.optJSONObject("athlete")?.let { Driver(it.str("displayName"), it.optJSONObject("flag")?.str("href")) } }
            val name = if (at == null) e.str("name").removePrefix("Grand Prix of ").removePrefix("NASCAR Cup Series at ") else if (land in setOf("USA", "EUA", "Estados Unidos")) at.str("fullName") else where?.str("city").orEmpty().ifEmpty { e.str("name") }
            Race(e.str("id"), series, name, listOf(if (land == "USA") "Estados Unidos" else land, at?.str("fullName").orEmpty()).filter { it.isNotEmpty() && it != name }.joinToString(" · "), if (at == null) flag("US") else flag(lands[Titles.norm(land)]), start,
                if (l.size < 2) emptyList() else l.mapNotNull { c -> Lap(names[c.optJSONObject("type")?.str("abbreviation")] ?: return@mapNotNull null, zulu(c.str("date")) ?: return@mapNotNull null) }.sortedBy { it.start },
                type?.str("state") == "in", type?.str("state") == "post", top, race.optBoolean("timeValid", true) && !(at == null && midnight(start)))
        }
        /** Meia-noite em Nova York é só o preenchimento de quem ainda não divulgou o horário. */
        private fun midnight(t: Long) = Calendar.getInstance(TimeZone.getTimeZone("America/New_York")).run { timeInMillis = t; get(Calendar.HOUR_OF_DAY) == 0 && get(Calendar.MINUTE) == 0 }
        private val regions = mapOf("CATALONIA" to "Catalunha", "ARAGON" to "Aragão", "VALENCIA" to "Valência")
        fun bikes(json: String, now: Long): List<Race> = JSONArray(json).objects().filter { it.str("kind") == "GP" && !it.optBoolean("test") }.mapNotNull { e ->
            val laps = e.optJSONArray("broadcasts").objects().filter { it.optJSONObject("category")?.str("acronym") == "MGP" }.mapNotNull { b -> Lap(names[b.str("shortname")] ?: return@mapNotNull null, offset(b.str("date_start")) ?: return@mapNotNull null) }.sortedBy { it.start }
            val race = laps.lastOrNull { it.name == "Corrida" }?.start; val end = offset(e.str("date_end")) ?: return@mapNotNull null; val start = race ?: (end - 4 * 3_600_000L); val c = e.str("country")
            Race(e.str("id"), MOTOGP, regions[e.str("additional_name").trim()] ?: Locale("", c).getDisplayCountry(pt), e.optJSONObject("circuit")?.str("name").orEmpty(), flag(c), start, laps, now in start until start + 3_600_000L, start + 3_600_000L <= now, timed = race != null)
        }

        /** De que categoria é um programa do guia; nulo se não é de automobilismo. */
        fun kind(title: String): String? { val t = Titles.norm(title); return kinds.firstOrNull { it.first.containsMatchIn(t) }?.second }
        private val kinds = listOf("formula ?1|f1" to FORMULA, "formula ?2|f2" to "Fórmula 2", "formula ?e" to "Fórmula E", "moto ?gp|motovelocidade|moto ?[23]" to MOTOGP, "stock car" to "Stock Car", "indycar|formula indy|indy( 500| lights| nxt)?" to INDY, "nascar" to NASCAR,
            "wec|le mans|endurance|imsa|24 horas de \\w+" to "Endurance", "rally|rali|rallye|dakar|wrc" to "Rali", "superbikes?" to "Superbike", "motocross|supercross|enduro" to "Motocross", "porsche (cup|carrera|supercup)" to "Porsche Cup", "(copa|formula) truck" to "Copa Truck", "kart|kartismo" to "Kart",
            "automobilismo|auto ?esporte|acelerados|top gear|the grand tour|senna|interlagos|drift|motorsports?|esporte a motor|velocidade maxima ao vivo" to SPECIAL).map { (r, n) -> Regex("\\b($r)\\b") to n }
    }
}
