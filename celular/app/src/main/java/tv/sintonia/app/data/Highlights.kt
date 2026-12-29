package tv.sintonia.app.data

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

enum class Topic { SPORT, NEWS, SHOW }

data class Game(val id: String, val league: String, val home: String, val away: String, val homeNames: List<String>,
                val awayNames: List<String>, val start: Long, val homeLogo: String?, val awayLogo: String?, val live: Boolean,
                /** liga no endereço da ESPN, ex. "soccer/eng.1" */ val path: String = "", val homeScore: String = "", val awayScore: String = "", /** "63'", "Intervalo", "Encerrado" */ val clock: String = "", val over: Boolean = false,
                val homeColor: String = "", val awayColor: String = "", val place: String = "", /** "Final", "Semifinal", "Super Bowl" */ val stage: String = "",
                /** símbolo do campeonato */ val badge: String? = null, /** campanha de 0 a 1, quando a fonte diz */ val homeForm: Float = 0f, val awayForm: Float = 0f,
                /** emissoras que transmitem no Brasil, quando a agenda informa */ val tv: List<String> = emptyList(), val onTv: Boolean = false, /** o mesmo jogo na agenda */ val ref: String = "", /** o quanto o jogo interessa, segundo a agenda */ val fame: Int = 0, /** quartos que já acabaram, quando a fonte diz */ val quarters: Int = 0) {
    val key get() = "$league$id"
    /** dois lados, com placar */ val pair get() = away.isNotEmpty()
    /** jogo entre dois times: tem página própria */ val duel get() = pair && path.isNotEmpty()
    val sport get() = Sport.entries.firstOrNull { league in it.leagues } ?: Sport.SOCCER
    val title get() = if (away.isEmpty()) home else "$home x $away"
}

/** Os esportes, na ordem de fábrica; a pessoa muda em Esportes, Preferências. */
enum class Sport(val label: String, val leagues: Set<String>) { SOCCER("Futebol", emptySet()), F1("Automobilismo", setOf("Fórmula 1", "MotoGP", "Indy", "NASCAR")), NBA("NBA", setOf("NBA")), NFL("NFL", setOf("NFL")), UFC("UFC", setOf("UFC")), TENNIS("Tênis", setOf("Tênis")) }

data class Highlight(val key: String, val topic: Topic, val title: String, val label: String, val start: Long, val stop: Long,
                     val images: List<String>,
    /** canal confirmado pelo guia */ val channel: Item?, /** canais da pessoa que costumam passar isso */ val maybe: List<Item> = emptyList(), val game: Game? = null, /** o filme do catálogo da pessoa: dele vem a cena de fundo */ val film: Item? = null,
    /** canais numerados do serviço que transmite ("Disney+: Canal 03"): um deles passa o jogo, a lista não diz qual */ val slots: List<Item> = emptyList())

/** Regras que decidem o que vira destaque. Nenhum canal é "chutado": sem prova no guia, channel fica nulo. */
object Highlights {
    private val news = Regex("\\b(jornal|telejornal|noticias|noticiario|sbt brasil|bom dia|fantastico|brasil urgente|cidade alerta|" +
        "globonews em|edicao das \\d+|cnn (prime time|novo dia|360|arena)|news|reporter|balanco geral|domingo espetacular|globo rural|globo reporter)\\b")
    private val sportCat = Regex("\\b(esportes?|sports?|futebol|premiere|combate|nba|nfl|ufc|f1|jogos)\\b")
    private val newsCat = Regex("\\b(noticias?|news|jornalismo|jornais)\\b")
    private val adult = Regex("\\b(adultos?|xxx|porn\\w*|onlyfans|hot)\\b|\\+\\s*18|18\\s*\\+")

    fun isNews(title: String) = news.containsMatchIn(Titles.norm(title))
    fun topic(category: String): Topic? = Titles.norm(category).let {
        when { sportCat.containsMatchIn(it) -> Topic.SPORT; newsCat.containsMatchIn(it) -> Topic.NEWS; else -> null }
    }
    private val filler = Regex("\\b(televendas|infomercial|programacao (local|a definir)|sem (programacao|informacao)|a definir|programa (religioso|pago)|igreja|missa|culto|horario politico|encerramento|intervalo|loja|shop|to be announced|no information)\\b")
    private val big = Regex("\\b(ao vivo|final|semifinal|estreia|inedito|especial|show|festival|novela|big brother|bbb|the voice|masterchef|a fazenda|domingao|caldeirao|altas horas|sessao da tarde|tela quente|temperatura maxima)\\b")

    /** Nota de um programa dentro da categoria. Zero = não é destaque. [film]: nota do filme no catálogo da pessoa; [times]: quantas vezes o título aparece no dia. */
    fun score(p: Programme, now: Long, film: Double?, times: Int): Double {
        val title = Titles.norm(p.title); val text = "$title ${Titles.norm(p.genre)}"; val min = (p.stop - p.start) / MIN
        if (title.length < 3 || filler.containsMatchIn(text) || min < 20) return 0.0
        var s = 1.0
        if (film != null) s += 4 + film / 2
        if (big.containsMatchIn(text)) s += 3
        if (isNews(p.title)) s += 2.5
        if ("documentario" in text) s += 2
        if (Regex("\\b(futebol|nba|nfl|formula 1|ufc|libertadores|brasileirao|copa)\\b").containsMatchIn(text)) s += 3
        if (Calendar.getInstance().apply { timeInMillis = p.start }.get(Calendar.HOUR_OF_DAY) in 19..22) s += 2
        if (p.start <= now) s += 1
        if (p.icon.isNotEmpty()) s += .5
        // Programa que se repete o dia inteiro não é destaque.
        return s - (times - 2).coerceAtLeast(0) * 1.0
    }
    /** Conteúdo adulto pode ir para os favoritos, mas não deixa rastro: nem histórico, nem Continuar assistindo, nem último canal. */
    fun discreet(i: Item) = isAdult(i.category) || i.kind == Kind.LIVE && isAdult(i.name)
    fun isAdult(category: String) = category.lowercase().let { "adult swim" !in it && adult.containsMatchIn(it) }

    fun matchGame(g: Game, candidates: List<Programme>): Programme? = candidates.firstOrNull { p ->
        p.start >= g.start - 60 * MIN && p.start <= g.start + 20 * MIN && p.stop > g.start && names(p, g).let { (a, b) -> a && b }
    }
    /** o programa cita o time da casa? e o visitante? */
    private fun names(p: Programme, g: Game): Pair<Boolean, Boolean> {
        val text = " ${Titles.norm(p.title)} ${Titles.norm(p.desc)} "
        fun has(names: List<String>) = names.any { n -> Titles.norm(n).let { it.length > 2 && " $it " in text } }
        return if (g.away.isEmpty()) has(listOf(g.home)).let { it to it } else has(g.homeNames) to has(g.awayNames)
    }
    private val sportName = Regex("\\b(sportv|espn|premiere|bandsports|combate|caze ?tv|ge tv|tnt sports|nosso futebol|dazn|onefootball|nba|nfl)\\b")
    private val sportShow = Regex("\\b(futebol|basquete|jogo|nba|nfl|libertadores|sul americana|brasileirao|campeonato|champions|copa|serie [ab]|liga|playoffs)\\b")
    private val versus = Regex(" (x|vs|versus) ")
    fun sporty(c: Item, p: Programme?) = topic(c.category) == Topic.SPORT || sportName.containsMatchIn(Titles.norm(c.name)) || p != null && Titles.norm("${p.title} ${p.genre}").let { sportShow.containsMatchIn(it) || versus.containsMatchIn(it) }
    /** O jogo que passa agora num canal: o guia cita os dois times ou, sem isso, a emissora do único jogo possível é este canal. Na dúvida, nenhum. */
    fun gameOn(c: Item, p: Programme?, games: List<Highlight>, now: Long, /** placar mais novo */ fresh: (Game) -> Game = { it }): Highlight? {
        // Programa que começou bem depois do apito já é outra coisa: mesa-redonda, reprise, novela.
        val l = games.filter { h -> val g = h.game; g != null && g.duel && now > g.start - 30 * MIN && now < g.start + 5 * 60 * MIN && (p == null || p.start <= g.start + 20 * MIN && p.stop > g.start) }.distinctBy { it.title }
        if (p != null) l.firstOrNull { names(p, it.game!!).let { (a, b) -> a && b } }?.let { return it }
        if (!sporty(c, p)) return null
        val key = Titles.channelKey(c.name); val other = p != null && versus.containsMatchIn(Titles.norm(p.title))
        return l.filter { h -> !fresh(h.game!!).over && (listOfNotNull(h.channel) + if (h.game.tv.isNotEmpty()) h.maybe else emptyList()).any { Titles.channelKey(it.name) == key } &&
            (!other || names(p!!, h.game).let { (a, b) -> a || b }) }.singleOrNull()
    }
    const val MIN = 60_000L

    /** Emissoras que costumam transmitir cada liga no Brasil. Direitos mudam: é só uma sugestão, nunca uma certeza. */
    private val usual = mapOf(
        "NBA" to listOf("espn", "sportv", "nba", "prime video"), "NFL" to listOf("espn", "sportv", "nfl", "ge tv"),
        "Premier League" to listOf("espn"), "La Liga" to listOf("espn"),
        "Europa League" to listOf("caze tv", "cazetv", "sbt"), "Sul-Americana" to listOf("espn", "sbt", "paramount"), "Série B" to listOf("sportv", "premiere", "espn"), "Italiano" to listOf("espn"), "Alemão" to listOf("sportv", "onefootball", "caze tv", "cazetv"), "Francês" to listOf("caze tv", "cazetv"),
        "Champions League" to listOf("tnt", "space", "sbt"), "Libertadores" to listOf("espn", "globo", "ge tv"),
        "Brasileirão" to listOf("premiere", "sportv", "globo", "record", "caze tv", "cazetv"),
        "Copa do Brasil" to listOf("sportv", "premiere", "globo", "prime video"),
        "UFC" to listOf("ufc", "combate", "paramount"), "Tênis" to listOf("espn", "sportv"), "Copa da Inglaterra" to listOf("espn"), "Copa da Liga Inglesa" to listOf("espn"), "Supercopa do Brasil" to listOf("globo", "sportv", "premiere"), "Recopa Sul-Americana" to listOf("espn", "globo"), "Copa do Mundo" to listOf("globo", "sportv", "caze tv", "cazetv"), "Eliminatórias" to listOf("globo", "sportv"), "Fórmula 1" to listOf("sportv", "globo", "band", "bandsports"), "MotoGP" to listOf("espn"), "Indy" to listOf("espn"))
    fun brands(league: String) = usual[league].orEmpty()

    private val prestige = mapOf("Copa do Mundo" to 45, "Mundial de Clubes" to 32, "Copa América" to 28, "Eurocopa" to 28, "Supercopa do Brasil" to 26, "Champions League" to 24, "Libertadores" to 24, "Recopa Sul-Americana" to 22, "NFL" to 20, "Copa do Brasil" to 18, "NBA" to 17, "Brasileirão" to 17,
        "Eliminatórias" to 16, "Premier League" to 14, "La Liga" to 14, "Fórmula 1" to 14, "UFC" to 14, "Supercopa da Espanha" to 14, "Italiano" to 10, "Alemão" to 10, "Europa League" to 10, "Sul-Americana" to 10, "Tênis" to 10)
    private val giants = listOf("flamengo", "palmeiras", "corinthians", "sao paulo", "santos", "vasco", "fluminense", "botafogo", "gremio", "internacional", "atletico mg", "cruzeiro", "real madrid", "barcelona", "atletico madrid", "manchester city", "manchester united", "liverpool", "arsenal", "chelsea", "tottenham", "bayern", "borussia dortmund",
        "psg", "paris saint", "juventus", "milan", "internazionale", "napoli", "boca juniors", "river plate", "brasil", "argentina", "franca", "espanha", "inglaterra", "alemanha", "portugal", "lakers", "warriors", "celtics", "thunder", "knicks", "chiefs", "eagles", "cowboys", "49ers", "bills", "packers")
    /** O peso de um jogo na escolha do destaque: fase decisiva, campeonato, camisa e campanha dos times. */
    fun weight(g: Game): Int {
        val s = Titles.norm(g.stage)
        val phase = when { "semifina" in s -> 45; "quartas" in s -> 30; "oitavas" in s -> 18; "final" in s || "super bowl" in s -> 65; "playoff" in s || "mata mata" in s -> 25; s == "corrida" -> 24; "grand slam" in s -> 16; else -> 0 }
        fun giant(n: String) = Titles.norm(n).let { x -> if (giants.any { it in x }) 8 else 0 }
        return phase + (prestige[g.league] ?: 4) + giant(g.home) + giant(g.away) + ((g.homeForm + g.awayForm) * 9).toInt() + (if (Regex("UFC \\d+").containsMatchIn(g.home)) 14 else 0)
    }
    /** Os jogos que merecem o quadro grande: os mais pesados dos próximos dias, sem uma liga tomar conta. */
    fun top(l: List<Highlight>, now: Long, n: Int = 5): List<Highlight> = l.filter { h -> h.game != null && !h.game.over && h.start > now - 4 * 3_600_000L && h.start < now + 7 * 86_400_000L }
        .sortedByDescending { weight(it.game!!) + (if (it.channel != null) 3 else 0) }.groupBy { it.label }.values.flatMap { it.take(2) }.sortedByDescending { weight(it.game!!) }.take(n)

    /** Fica com "ESPN", "ESPN 2", "ESPN HD"; descarta "ESPN Memória" e repetições do mesmo canal em outra qualidade. */
    fun usualChannels(league: String, mine: List<Item>): List<Item> = brands(league).flatMap { b ->
        val exact = Regex("${Regex.escape(b)}( ?\\d{1,2}| clubes| sp| rj| sao paulo| rio)?")
        mine.filter { it.kind == Kind.LIVE && exact.matches(Agenda.plain(it.name)) }.sortedBy { Titles.channelKey(it.name) }
    }.distinctBy { Titles.channelKey(it.name) }.take(10)
}

data class StandRow(val rank: Int, val name: String, val logo: String?, val cells: List<String>)
data class StandGroup(val name: String, val cols: List<String>, val rows: List<StandRow>)
data class Standing(val league: String, val groups: List<StandGroup>)

/** Placar público da ESPN. Não é uma API oficial: qualquer falha só deixa os jogos de fora. */
class Espn(private val http: OkHttpClient, private val base: String = "https://site.api.espn.com/apis/site/v2/sports") {
    /** Copas e estaduais: poucos jogos por mês, uma consulta por mês basta. */
    private val cups = listOf("soccer/fifa.world" to "Copa do Mundo", "soccer/fifa.cwc" to "Mundial de Clubes", "soccer/fifa.intercontinental_cup" to "Copa Intercontinental", "soccer/fifa.worldq.conmebol" to "Eliminatórias", "soccer/fifa.friendly" to "Amistoso", "soccer/conmebol.america" to "Copa América", "soccer/uefa.euro" to "Eurocopa",
        "soccer/uefa.nations" to "Liga das Nações", "soccer/conmebol.recopa" to "Recopa Sul-Americana", "soccer/bra.supercopa_do_brazil" to "Supercopa do Brasil", "soccer/bra.camp.paulista" to "Paulista", "soccer/bra.camp.carioca" to "Carioca", "soccer/bra.camp.mineiro" to "Mineiro", "soccer/bra.camp.gaucho" to "Gaúcho", "soccer/bra.copa_do_nordeste" to "Copa do Nordeste",
        "soccer/eng.fa" to "Copa da Inglaterra", "soccer/eng.league_cup" to "Copa da Liga Inglesa", "soccer/esp.copa_del_rey" to "Copa do Rei", "soccer/esp.super_cup" to "Supercopa da Espanha", "soccer/ita.coppa_italia" to "Copa da Itália", "soccer/ger.dfb_pokal" to "Copa da Alemanha", "soccer/fra.coupe_de_france" to "Copa da França", "mma/ufc" to "UFC", "racing/f1" to "Fórmula 1")
    private val leagues = listOf(
        "soccer/bra.1" to "Brasileirão", "soccer/bra.copa_do_brazil" to "Copa do Brasil", "soccer/conmebol.libertadores" to "Libertadores",
        "soccer/uefa.champions" to "Champions League", "soccer/eng.1" to "Premier League", "soccer/esp.1" to "La Liga",
        "soccer/bra.2" to "Série B", "soccer/conmebol.sudamericana" to "Sul-Americana", "soccer/uefa.europa" to "Europa League", "soccer/ita.1" to "Italiano", "soccer/ger.1" to "Alemão", "soccer/fra.1" to "Francês",
        "basketball/nba" to "NBA", "football/nfl" to "NFL")

    /** O serviço recusa intervalos de datas, por isso é uma consulta por dia. */
    suspend fun week(now: Long): List<Game> = coroutineScope {
        val gate = Semaphore(8)
        leagues.flatMap { (path, name) ->
            (-1..6).map { d ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        day(path, name, now + d * 86_400_000L)
                    }
                }
            }
        }.let { days -> days + cups.flatMap { (path, name) -> months(now - 86_400_000L, now + 7 * 86_400_000L).map { m -> async(Dispatchers.IO) { gate.withPermit { ask(path, name, m) } } } } +
            listOf("tennis/atp", "tennis/wta").map { p -> async(Dispatchers.IO) { gate.withPermit { ask(p, "Tênis", stamp(now)) } } } }.awaitAll().flatten()
            .filter { it.league != "Amistoso" || "Brasil" in listOf(it.home, it.away) }.distinctBy { it.league + it.id }.filter { it.start > now - 30 * 3_600_000L && it.start < now + 7 * 86_400_000L }
            .sortedBy { it.start }
    }

    /** [fresh]: placar de agora, sem reaproveitar a resposta guardada. */
    private suspend fun text(url: String, fresh: Boolean = false): String? = withContext(Dispatchers.IO) { try { http.newCall(Request.Builder().url(url).apply { if (fresh) cacheControl(okhttp3.CacheControl.FORCE_NETWORK) }.build()).execute().use { if (it.isSuccessful) it.body!!.string() else null } } catch (e: java.io.IOException) { null } }

    /** O serviço conta os dias pelo horário de Nova York. */
    private fun stamp(at: Long, how: String = "yyyyMMdd") = SimpleDateFormat(how, Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }.format(Date(at))
    private fun months(a: Long, b: Long): List<String> = (a..b step 20 * 86_400_000L).map { stamp(it, "yyyyMM") }.plus(stamp(b, "yyyyMM")).distinct()
    private suspend fun day(path: String, name: String, at: Long, fresh: Boolean = false) = ask(path, name, stamp(at), fresh)
    /** Corridas, lutas, torneios de tênis e decisões além dos próximos sete dias. */
    suspend fun ahead(now: Long): List<Game> = coroutineScope {
        val from = now + 6 * 86_400_000L; val gate = Semaphore(4); val year = stamp(now, "yyyy").toInt()
        val l = listOf("$year", "${year + 1}").map { y -> async(Dispatchers.IO) { gate.withPermit { ask("racing/f1", "Fórmula 1", y).filter { it.stage == "Corrida" } } } } +
            (listOf("mma/ufc" to "UFC", "tennis/atp" to "Tênis") + cups.filter { it.first !in setOf("mma/ufc", "racing/f1", "soccer/fifa.friendly") && "camp." !in it.first } + listOf("soccer/conmebol.libertadores" to "Libertadores", "soccer/uefa.champions" to "Champions League")).flatMap { (p, n) -> months(from, now + 60 * 86_400_000L).map { m -> async(Dispatchers.IO) { gate.withPermit { ask(p, n, m, whole = true) } } } }
        l.awaitAll().flatten().filter { it.start > from && !it.over && (!it.pair || Highlights.weight(it) >= 60) }.distinctBy { it.league + it.id }.sortedBy { it.start }
            .let { all -> val races = all.filter { it.league == "Fórmula 1" }.take(6); (races + all.filter { it.league != "Fórmula 1" }.groupBy { it.league }.values.flatMap { it.take(6) }).sortedBy { it.start } }
    }
    private suspend fun ask(path: String, name: String, day: String, fresh: Boolean = false, /** o torneio de tênis inteiro, não os jogos */ whole: Boolean = false): List<Game> {
        return try { text("$base/$path/scoreboard?dates=$day&lang=pt&region=br&limit=300", fresh)?.let { t -> withContext(Dispatchers.Default) { if (path.startsWith("tennis")) (if (whole) cups(t) else tennis(t)) else parse(t, name, path) } }.orEmpty() } catch (e: org.json.JSONException) { emptyList() }
    }
    /** Reserva da agenda: todo o futebol que a ESPN cobre num dia, mais NBA e NFL. O dia daqui pega o fim do dia anterior de lá. */
    suspend fun spare(at: Long): List<Game> = coroutineScope {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = at; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 5) }.timeInMillis
        val days = listOf(stamp(c), stamp(c + 23 * 3_600_000L)).distinct()
        listOf(ALL to "", "basketball/nba" to "NBA", "football/nfl" to "NFL").flatMap { (p, n) -> days.map { d -> async(Dispatchers.IO) { ask(p, n, d) } } }.awaitAll().flatten().distinctBy { it.id }
    }
    /** Placar de agora dos jogos pedidos: uma consulta por liga e dia. */
    suspend fun scores(games: List<Game>): List<Game> = coroutineScope { games.filter { it.path.isNotEmpty() }.groupBy { Triple(it.path, if (it.path == ALL) "" else it.league, stamp(it.start)) }.values.map { g -> async { day(g[0].path, if (g[0].path == ALL) "" else g[0].league, g[0].start, true) } }.awaitAll().flatten() }

    /** Página do jogo. Antes de sair a escalação oficial, usa a do último jogo de cada time como provável. */
    suspend fun match(g: Game): Match? = try {
        val m = text("$base/${g.path}/summary?event=${g.id}&lang=pt&region=br", true)?.let { Matches.parse(it) }
        if (m == null || m.state != "pre" || m.home != null && m.away != null) m else coroutineScope {
            val sport = g.path.substringBefore('/'); val any = if (sport == "soccer") "soccer/all" else g.path
            suspend fun last(team: String, l: List<Past>): Lineup? = l.firstOrNull()?.let { p -> try { text("$base/$any/summary?event=${p.id}&lang=pt&region=br")?.let { Matches.parse(it) }?.let { x -> listOf(x.home, x.away).firstOrNull { it?.team == team } } } catch (e: org.json.JSONException) { null } }
            val h = async { last(g.home, m.homeLast) }; val a = async { last(g.away, m.awayLast) }
            fun clean(l: Lineup?) = l?.copy(players = l.players.map { it.copy(note = "") })
            m.copy(home = m.home ?: clean(h.await()), away = m.away ?: clean(a.await()), probable = true)
        }
    } catch (e: org.json.JSONException) { null }

    suspend fun standing(path: String, league: String): Standing? = try { text("${base.replace("/apis/site/v2/", "/apis/v2/")}/$path/standings?lang=pt&region=br")?.let { table(it, league) } } catch (e: org.json.JSONException) { null }

    private val tables = listOf("basketball/nba" to "NBA", "football/nfl" to "NFL", "racing/f1" to "Fórmula 1", "soccer/bra.1" to "Brasileirão", "soccer/conmebol.libertadores" to "Libertadores",
        "soccer/uefa.champions" to "Champions League", "soccer/eng.1" to "Premier League", "soccer/esp.1" to "La Liga", "soccer/ita.1" to "Italiano", "soccer/ger.1" to "Alemão", "soccer/bra.2" to "Série B")

    suspend fun standings(): List<Standing> = coroutineScope {
        tables.map { (path, name) -> async(Dispatchers.IO) {
            try { http.newCall(Request.Builder().url("${base.replace("/apis/site/v2/", "/apis/v2/")}/$path/standings?lang=pt&region=br").build()).execute().use { if (it.isSuccessful) table(it.body!!.string(), name) else null } }
            catch (e: java.io.IOException) { null } catch (e: org.json.JSONException) { null }
        } }.awaitAll().filterNotNull()
    }

    companion object {
        private val soccer = listOf("points" to "P", "gamesPlayed" to "J", "wins" to "V", "ties" to "E", "losses" to "D", "pointDifferential" to "SG")
        private val columns = mapOf("NBA" to listOf("wins" to "V", "losses" to "D", "winPercent" to "%", "gamesBehind" to "JA", "streak" to "Seq."),
            "NFL" to listOf("wins" to "V", "losses" to "D", "ties" to "E", "winPercent" to "%", "pointDifferential" to "SP"))

        fun table(json: String, league: String): Standing? {
            val d = JSONObject(json)
            val groups = (d.optJSONArray("children").objects().ifEmpty { listOf(d) }).mapNotNull { g ->
                val list = g.optJSONObject("standings")?.optJSONArray("entries").objects()
                if (list.isEmpty()) return@mapNotNull null
                val all = list.map { e -> e to e.optJSONArray("stats").objects().associateBy { it.str("name") } }
                // Pilotos usam "championshipPts"; equipes de F1, "points".
                val cols = columns[league] ?: if (league in Sport.F1.leagues) listOf((if ("championshipPts" in all[0].second) "championshipPts" else "points") to "Pontos") else soccer
                val rows = all.map { (e, st) ->
                    val who = e.optJSONObject("team") ?: e.optJSONObject("athlete") ?: JSONObject()
                    StandRow((st["rank"] ?: st["playoffSeed"])?.optDouble("value", 0.0)?.toInt() ?: 0, who.str("displayName"), who.optJSONArray("logos").objects().firstOrNull()?.str("href") ?: who.optJSONObject("flag")?.str("href"), cols.map { (k, _) -> st[k]?.str("displayValue").orEmpty().ifEmpty { "-" } })
                }.sortedBy { if (it.rank == 0) 999 else it.rank }.mapIndexed { i, r -> if (r.rank == 0) r.copy(rank = i + 1) else r }
                StandGroup(g.str("name").takeIf { it.any { c -> c.isLetter() } }.orEmpty(), cols.map { it.second }, rows)
            }
            return if (groups.isEmpty()) null else Standing(league, groups)
        }

        private val iso = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})")
        private fun time(s: String) = iso.find(s)?.let { Xmltv.time(it.groupValues.drop(1).joinToString("")) }
        private val phases = mapOf("final" to "Final", "finals" to "Final", "semifinals" to "Semifinal", "quarterfinals" to "Quartas de final", "round-of-16" to "Oitavas de final", "super-bowl" to "Super Bowl", "post-season" to "Playoffs")
        private fun stage(e: JSONObject, c: JSONObject?): String {
            val slug = e.optJSONObject("season")?.str("slug").orEmpty(); val note = c?.optJSONArray("notes").objects().map { it.str("headline") }.firstOrNull { it.isNotEmpty() }.orEmpty()
            val alt = c?.str("altGameNote").orEmpty().substringAfter(", ", "").takeIf { x -> x.isNotEmpty() && x.none { it.isDigit() } }.orEmpty().let { if (it == "League Phase") "Fase de liga" else if (it == "Group Stage") "Fase de grupos" else it }
            return if (slug == "post-season" && note.isNotEmpty()) (if ("Super Bowl" in note || "Final" in note) note else "Playoffs · $note") else phases[slug] ?: phases.entries.firstOrNull { slug.endsWith("-" + it.key) }?.value ?: alt
        }
        /** "10-6" ou "7-6-3" vira uma fração de vitórias. */
        private fun form(t: JSONObject?): Float { val n = t?.optJSONArray("records").objects().firstOrNull()?.str("summary").orEmpty().split('-').mapNotNull { it.toIntOrNull() }; val all = n.sum(); return if (all < 5) 0f else n[0].toFloat() / all }
        /** Partidas de tênis que valem a pena: simples, das quartas em diante, ou qualquer rodada de um Grand Slam. */
        fun tennis(json: String): List<Game> = JSONObject(json).optJSONArray("events").objects().flatMap { e -> val major = e.optBoolean("major")
            e.optJSONArray("groupings").objects().filter { "singles" in it.optJSONObject("grouping")?.str("slug").orEmpty() }.flatMap { g -> g.optJSONArray("competitions").objects().mapNotNull { c ->
                val round = c.optJSONObject("round")?.str("displayName").orEmpty(); val late = round in TENNIS; if (!late && (!major || "Qualifying" in round)) return@mapNotNull null
                val st = c.optJSONObject("status"); val state = st?.optJSONObject("type")?.str("state").orEmpty(); val start = time(c.str("date")) ?: return@mapNotNull null; val p = c.optJSONArray("competitors").objects(); if (p.size != 2) return@mapNotNull null
                fun who(i: Int) = p[i].optJSONObject("athlete")
                val a = who(0)?.str("displayName").orEmpty(); val b = who(1)?.str("displayName").orEmpty(); if (a.isEmpty() || b.isEmpty() || a == "TBD" || b == "TBD" || st?.optJSONObject("type")?.str("name") == "STATUS_CANCELED") return@mapNotNull null
                fun sets(i: Int) = if (state == "pre") "" else "${p[i].optJSONArray("linescores").objects().count { it.optBoolean("winner") }}"
                Game(c.str("id"), "Tênis", a, b, listOf(a, a.substringAfterLast(' ')), listOf(b, b.substringAfterLast(' ')), start, who(0)?.optJSONObject("flag")?.str("href"), who(1)?.optJSONObject("flag")?.str("href"), state == "in", "", sets(0), sets(1), Matches.clock(st, state), state == "post", place = e.str("name"),
                    stage = listOf(e.str("name"), TENNIS[round] ?: "Grand Slam").joinToString(" · "))
            } } }
        private val TENNIS = mapOf("Quarterfinal" to "Quartas de final", "Quarterfinals" to "Quartas de final", "Semifinal" to "Semifinal", "Semifinals" to "Semifinal", "Final" to "Final", "Finals" to "Final")
        private fun cups(json: String): List<Game> = JSONObject(json).optJSONArray("events").objects().mapNotNull { e -> Game(e.str("id"), "Tênis", e.str("name").substringBefore(" presented by"), "", listOf(e.str("name")), emptyList(), time(e.str("date")) ?: return@mapNotNull null, null, null, false, place = e.optJSONObject("venue")?.str("displayName").orEmpty(), stage = if (e.optBoolean("major")) "Grand Slam" else "Torneio") }
        /** Um fim de semana de Fórmula 1 vira classificação, sprint e corrida, cada uma na sua hora. */
        private fun races(e: JSONObject, badge: String?): List<Game> = e.optJSONArray("competitions").objects().mapNotNull { c ->
            val name = mapOf("Qual" to "Classificação", "SR" to "Corrida sprint", "Race" to "Corrida")[c.optJSONObject("type")?.str("abbreviation")] ?: return@mapNotNull null
            val place = e.optJSONObject("circuit"); val at = place?.optJSONObject("address"); val where = listOf(at?.str("city").orEmpty(), at?.str("country").orEmpty()).filter { it.isNotEmpty() }.distinct().joinToString(", ").ifEmpty { e.str("name") }
            val st = c.optJSONObject("status"); val state = st?.optJSONObject("type")?.str("state").orEmpty()
            Game(e.str("id") + c.str("id"), "Fórmula 1", "$name da F1: $where", "", listOf("formula 1", "formula1", "f1"), emptyList(), time(c.str("date")) ?: return@mapNotNull null, null, null, state == "in", "racing/f1", clock = Matches.clock(st, state), over = state == "post", place = place?.str("fullName").orEmpty(), stage = name, badge = badge)
        }
        /** todos os campeonatos numa consulta só; cada jogo diz o seu */ const val ALL = "soccer/all"
        fun parse(json: String, name: String, path: String = ""): List<Game> {
            val root = JSONObject(json); val events = root.optJSONArray("events") ?: return emptyList()
            val mark = root.optJSONArray("leagues").objects().firstOrNull()?.optJSONArray("logos").objects().let { l -> l.getOrNull(1) ?: l.firstOrNull() }?.str("href")
            if (path == "racing/f1") return events.objects().flatMap { races(it, mark) }
            return (0 until events.length()).mapNotNull { i ->
                val e = events.getJSONObject(i)
                val m = iso.find(e.optString("date")) ?: return@mapNotNull null
                val start = Xmltv.time(m.groupValues.drop(1).joinToString("")) ?: return@mapNotNull null
                val comp = e.optJSONArray("competitions")?.optJSONObject(0)
                val league = name.ifEmpty { comp?.str("altGameNote").orEmpty().substringBefore(',').trim().ifEmpty { "Futebol" } }; val badge = if (name.isEmpty()) null else mark
                val status = comp?.optJSONObject("status") ?: e.optJSONObject("status"); val state = status?.optJSONObject("type")?.optString("state").orEmpty()
                val clock = Matches.clock(status, state); val place = comp?.optJSONObject("venue")?.str("fullName").orEmpty()
                val teams = comp?.optJSONArray("competitors")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
                    .filter { it.has("team") }
                fun score(w: String) = if (state == "pre") "" else teams.firstOrNull { it.optString("homeAway") == w }?.str("score").orEmpty()
                val home = teams.firstOrNull { it.optString("homeAway") == "home" }?.getJSONObject("team")
                val away = teams.firstOrNull { it.optString("homeAway") == "away" }?.getJSONObject("team")
                fun names(t: JSONObject) = listOf(t.optString("displayName"), t.optString("shortDisplayName")).filter { it.isNotBlank() }.distinct()
                fun logo(t: JSONObject) = t.optString("logo").ifEmpty { null }
                if (home != null && away != null)
                    Game(e.optString("id"), league, home.optString("displayName"), away.optString("displayName"), names(home), names(away), start, logo(home), logo(away), state == "in", path, score("home"), score("away"), clock, state == "post", home.str("color"), away.str("color"), place, stage(e, comp), badge, form(teams.firstOrNull { it.optString("homeAway") == "home" }), form(teams.firstOrNull { it.optString("homeAway") == "away" }), quarters = if (state != "in") 0 else (status?.optInt("period") ?: 0).let { p -> if (status?.optJSONObject("type")?.str("name") in setOf("STATUS_END_PERIOD", "STATUS_HALFTIME")) p else (p - 1).coerceAtLeast(0) })
                else Game(e.optString("id"), league, e.optString("name"), "", listOf(e.optString("name")), emptyList(), start, null, null, state == "in", path, clock = clock, over = state == "post", place = place, badge = badge)
            }
        }
    }
}
