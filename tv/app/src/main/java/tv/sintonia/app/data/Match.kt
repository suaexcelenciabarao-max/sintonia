package tv.sintonia.app.data

import org.json.JSONObject

data class Play(val time: String, val text: String, val kind: Kind, /** nulo = lance neutro */ val home: Boolean?, val score: String = "") { enum class Kind { GOAL, YELLOW, RED, SWAP, OTHER } }
data class Stat(val label: String, val home: String, val away: String, /** parte do mandante na barra, de 0 a 1 */ val share: Float)
data class Player(val number: String, val name: String, val role: String, val starter: Boolean, val photo: String?, val note: String, /** linha do campo, 0 = goleiro */ val line: Int = 0, /** -1 esquerda, 1 direita */ val side: Float = 0f)
data class Lineup(val team: String, val formation: String, val players: List<Player>)
data class Past(val id: String, val start: Long, val rival: String, val logo: String?, val score: String, val result: Char, val league: String, val atHome: Boolean)
/** Quem lidera um quesito em cada time; [value] serve para comparar as barras. */
data class LeadSide(val name: String, val text: String, val photo: String?, val value: Float)
data class Leader(val label: String, val home: LeadSide, val away: LeadSide)
/** Confronto anterior entre os dois. */
data class Meeting(val start: Long, val home: String, val away: String, val homeLogo: String?, val awayLogo: String?, val score: String)
/** Machucado, suspenso ou em dúvida. */
data class Out(val name: String, val role: String, val photo: String?, val status: String)

/** Tudo o que a página de um jogo mostra. Listas vazias quando a fonte ainda não tem a informação. */
data class Match(val state: String, val clock: String, val homeScore: String, val awayScore: String, val place: String, val periods: List<Pair<String, String>>,
                 val events: List<Play>, val feed: List<Play>, val stats: List<Stat>, val home: Lineup?, val away: Lineup?, /** escalação tirada do último jogo, não a oficial */ val probable: Boolean,
                 val homeLast: List<Past>, val awayLast: List<Past>, val leaders: List<Leader>, val meetings: List<Meeting> = emptyList(), val balance: String = "", val homeOut: List<Out> = emptyList(), val awayOut: List<Out> = emptyList(), /** chance do mandante, de 0 a 1 */ val chance: Float? = null)

/** Lê a página de um jogo da ESPN. */
object Matches {
    private val labels = linkedMapOf(
        "possessionPct" to "Posse de bola", "totalShots" to "Finalizações", "shotsOnTarget" to "No gol", "blockedShots" to "Chutes travados", "wonCorners" to "Escanteios", "accuratePasses" to "Passes certos", "effectiveTackles" to "Desarmes", "interceptions" to "Interceptações",
        "saves" to "Defesas do goleiro", "foulsCommitted" to "Faltas", "offsides" to "Impedimentos", "yellowCards" to "Cartões amarelos", "redCards" to "Cartões vermelhos",
        "fieldGoalPct" to "Acerto de arremessos", "threePointFieldGoalPct" to "Acerto de três", "freeThrowPct" to "Acerto de lances livres", "totalRebounds" to "Rebotes", "assists" to "Assistências", "steals" to "Roubos de bola", "blocks" to "Tocos", "pointsInPaint" to "Pontos no garrafão", "fastBreakPoints" to "Pontos em contra-ataque", "largestLead" to "Maior vantagem", "fouls" to "Faltas",
        "totalYards" to "Jardas totais", "netPassingYards" to "Jardas aéreas", "rushingYards" to "Jardas corridas", "firstDowns" to "First downs", "turnovers" to "Bolas perdidas", "possessionTime" to "Tempo de posse",
        "totalGoals" to "Gols no campeonato", "goalsConceded" to "Gols sofridos", "goalAssists" to "Assistências no campeonato", "goalDifference" to "Saldo de gols",
        "avgPoints" to "Pontos por jogo", "avgPointsAgainst" to "Pontos sofridos por jogo", "avgRebounds" to "Rebotes por jogo", "avgAssists" to "Assistências por jogo", "avgSteals" to "Roubos por jogo", "avgBlocks" to "Tocos por jogo", "streak" to "Sequência")
    private val percent = setOf("possessionPct", "fieldGoalPct", "threePointFieldGoalPct", "freeThrowPct")
    private val iso = Regex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})")
    fun time(s: String): Long? = iso.find(s)?.let { Xmltv.time(it.groupValues.drop(1).joinToString("")) }

    fun parse(json: String): Match? {
        val d = JSONObject(json); val c = d.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0) ?: return null
        val sides = c.optJSONArray("competitors").objects(); val h = sides.firstOrNull { it.str("homeAway") == "home" } ?: return null; val a = sides.firstOrNull { it.str("homeAway") == "away" } ?: return null
        val hid = h.optJSONObject("team")?.str("id").orEmpty()
        fun <T> two(l: List<JSONObject>, f: (JSONObject) -> T): Pair<T?, T?> = l.firstOrNull { it.optJSONObject("team")?.str("id") == hid }?.let(f) to l.firstOrNull { it.optJSONObject("team")?.str("id") != hid }?.let(f)
        val type = c.optJSONObject("status")?.optJSONObject("type")
        val state = type?.str("state").orEmpty()
        val venue = d.optJSONObject("gameInfo")?.optJSONObject("venue"); val city = venue?.optJSONObject("address")?.str("city").orEmpty()
        fun lines(x: JSONObject) = x.optJSONArray("linescores").objects().map { it.str("displayValue") }
        val events = d.optJSONArray("keyEvents").objects().mapNotNull { play(it, hid) }.ifEmpty { d.optJSONArray("scoringPlays").objects().mapNotNull { play(it, hid) } }
            .ifEmpty { d.optJSONArray("plays").objects().filter { it.optBoolean("scoringPlay") }.takeLast(40).mapNotNull { play(it, hid) } }
        val feed = d.optJSONArray("commentary").objects().mapNotNull { x -> x.str("text").takeIf { it.isNotEmpty() }?.let { t ->
            val p = x.optJSONObject("play")?.let { play(it, hid, true) }; Play(x.optJSONObject("time")?.str("displayValue").orEmpty(), t, p?.kind ?: Play.Kind.OTHER, null) } }.reversed().take(80)
        val box = d.optJSONObject("boxscore")
        val (hs, aw) = two(box?.optJSONArray("teams").objects()) { t -> t.optJSONArray("statistics").objects().associate { it.str("name") to it.str("displayValue") } }
        val stats = labels.mapNotNull { (k, label) ->
            val x = hs?.get(k)?.ifEmpty { null } ?: return@mapNotNull null; val y = aw?.get(k)?.ifEmpty { null } ?: return@mapNotNull null
            fun n(s: String) = s.replace(",", ".").substringBefore('-').replace(':', '.').toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
            fun show(s: String) = if (k in percent) "${Math.round(n(s))}%" else s
            Stat(label, show(x), show(y), (n(x) + n(y)).let { if (it <= 0f) .5f else n(x) / it })
        }
        val (hl, al) = lineups(d, hid)
        val (hp, ap) = two(d.optJSONArray("lastFiveGames").objects()) { t -> past(t) }
        val (hle, ale) = two(d.optJSONArray("leaders").objects()) { t -> t.optJSONArray("leaders").objects().mapNotNull { l ->
            val top = l.optJSONArray("leaders").objects().firstOrNull() ?: return@mapNotNull null; val who = top.optJSONObject("athlete"); val value = top.optDouble("value", Double.NaN).let { if (it.isNaN()) top.optJSONArray("statistics").objects().firstOrNull()?.optDouble("value", 0.0) ?: 0.0 else it }
            l.str("displayName") to LeadSide(who?.str("shortName").orEmpty(), top.str("displayValue"), who?.optJSONObject("headshot")?.str("href"), value.toFloat()) }.toMap() }
        val series = d.optJSONArray("seasonseries").objects().maxByOrNull { it.optJSONArray("events").objects().size }
        val met = series?.optJSONArray("events").objects().mapNotNull { e -> val s = e.optJSONArray("competitors").objects(); val x = s.firstOrNull { it.str("homeAway") == "home" } ?: return@mapNotNull null; val y = s.firstOrNull { it.str("homeAway") == "away" } ?: return@mapNotNull null; if (x.str("score").isEmpty() || e.str("status") == "pre") return@mapNotNull null
            fun logo(o: JSONObject) = o.optJSONObject("team")?.let { t -> t.str("logo").ifEmpty { t.optJSONArray("logos").objects().firstOrNull()?.str("href").orEmpty() } }?.ifEmpty { null }
            Meeting(time(e.str("date")) ?: return@mapNotNull null, x.optJSONObject("team")?.str("displayName").orEmpty(), y.optJSONObject("team")?.str("displayName").orEmpty(), logo(x), logo(y), "${x.str("score")} x ${y.str("score")}") }.sortedByDescending { it.start }
        val (ho, ao) = two(d.optJSONArray("injuries").objects()) { t -> t.optJSONArray("injuries").objects().mapNotNull { i -> val p = i.optJSONObject("athlete") ?: return@mapNotNull null
            Out(p.str("shortName").ifEmpty { p.str("displayName") }, p.optJSONObject("position")?.str("displayName").orEmpty().let { hoop[it] ?: it }, p.optJSONObject("headshot")?.str("href"), listOf(i.str("status"), i.optJSONObject("details")?.str("type").orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")) } }
        val chance = d.optJSONObject("predictor")?.optJSONObject("homeTeam")?.str("gameProjection")?.toFloatOrNull()?.div(100)
        return Match(state, clock(c.optJSONObject("status"), state), h.str("score"), a.str("score"), listOf(venue?.str("fullName").orEmpty(), city).filter { it.isNotEmpty() }.joinToString(", "), lines(h).zip(lines(a)),
            events.reversed(), feed, stats, hl, al, false, hp.orEmpty(), ap.orEmpty(), hle.orEmpty().mapNotNull { (k, v) -> ale?.get(k)?.let { Leader(words[k] ?: k, v, it) } }, met, series?.str("summary").orEmpty(), ho.orEmpty(), ao.orEmpty(), chance)
    }
    /** O que a fonte deixa em inglês. */
    private val words = mapOf("Jds/Passe" to "Jardas de passe", "Jds/corrida" to "Jardas corridas", "Jds Recebidas" to "Jardas recebidas", "Pontuações" to "Gols", "Points" to "Pontos", "Assists" to "Assistências", "Rebounds" to "Rebotes", "Goals" to "Gols", "Passing Yards" to "Jardas aéreas", "Rushing Yards" to "Jardas corridas", "Receiving Yards" to "Jardas recebidas", "Sacks" to "Sacks", "Tackles" to "Desarmes")
    private val hoop = mapOf("Guarda" to "Armador", "Atacante" to "Ala")

    fun clock(status: JSONObject?, state: String): String { val t = status?.optJSONObject("type"); return when (state) {
        "post" -> if (t?.str("name") in setOf("STATUS_POSTPONED", "STATUS_CANCELED", "STATUS_ABANDONED")) t?.str("description").orEmpty() else "Encerrado"
        "in" -> if (t?.str("name") == "STATUS_HALFTIME") "Intervalo" else t?.str("shortDetail")?.ifEmpty { null } ?: status?.str("displayClock").orEmpty()
        else -> "" } }

    private fun play(e: JSONObject, hid: String, all: Boolean = false): Play? {
        val t = e.optJSONObject("type"); val k = t?.str("type").orEmpty().ifEmpty { t?.str("text").orEmpty().lowercase() }
        val kind = when { "red" in k && "card" in k -> Play.Kind.RED; "yellow" in k -> Play.Kind.YELLOW; "substitution" in k -> Play.Kind.SWAP; e.optBoolean("scoringPlay") || k.startsWith("goal") || k.startsWith("own-goal") -> Play.Kind.GOAL; else -> Play.Kind.OTHER }
        if (!all && kind == Play.Kind.OTHER && !(k.startsWith("halftime") || k.startsWith("start-2nd") || k.startsWith("kickoff") || k.startsWith("end-regular") || "penalty" in k || "var" in k)) return null
        val text = e.str("text").ifEmpty { e.str("shortText") }.ifEmpty { return null }
        val period = e.optJSONObject("period")?.str("displayValue").orEmpty().replace("Quarter", "quarto")
        val score = if (e.has("homeScore") && kind == Play.Kind.GOAL) "${e.optInt("homeScore")} x ${e.optInt("awayScore")}" else ""
        return Play(listOf(e.optJSONObject("clock")?.str("displayValue").orEmpty(), period).filter { it.isNotEmpty() }.joinToString(" · "), text, kind, e.optJSONObject("team")?.str("id")?.ifEmpty { null }?.let { it == hid }, score)
    }

    private fun lineups(d: JSONObject, hid: String): Pair<Lineup?, Lineup?> {
        val soccer = d.optJSONArray("rosters").objects().associate { r -> r.optJSONObject("team")?.str("id").orEmpty() to Lineup(r.optJSONObject("team")?.str("displayName").orEmpty(), r.str("formation"), field(r.optJSONArray("roster").objects(), r.str("formation"))) }.filterValues { it.players.any { p -> p.starter } }
        val all = soccer.ifEmpty { d.optJSONObject("boxscore")?.optJSONArray("players").objects().filter { it.optJSONArray("statistics").objects().singleOrNull() != null }.associate { t ->
            val s = t.optJSONArray("statistics").objects().first(); val keys = s.optJSONArray("keys")?.let { k -> (0 until k.length()).map { k.optString(it) } }.orEmpty()
            t.optJSONObject("team")?.str("id").orEmpty() to Lineup(t.optJSONObject("team")?.str("displayName").orEmpty(), "", s.optJSONArray("athletes").objects().filter { !it.optBoolean("didNotPlay") }.map { x ->
                val v = x.optJSONArray("stats")
                fun of(k: String) = v?.optString(keys.indexOf(k)).orEmpty().ifEmpty { "0" }
                val p = x.optJSONObject("athlete") ?: JSONObject()
                Player(p.str("jersey"), p.str("shortName"), p.optJSONObject("position")?.str("displayName").orEmpty().let { hoop[it] ?: it }, x.optBoolean("starter"), p.optJSONObject("headshot")?.str("href"), if (v == null || v.length() == 0) "" else "${of("points")} pts · ${of("rebounds")} reb · ${of("assists")} ast") })
        }.filterValues { it.players.any { p -> p.starter } } }
        return all[hid] to all.entries.firstOrNull { it.key != hid }?.value
    }

    /** Distribui os titulares pelas linhas da formação ("4-2-3-1") usando a posição de cada um. */
    fun field(roster: List<JSONObject>, formation: String): List<Player> {
        val people = roster.map { x ->
            val p = x.optJSONObject("athlete") ?: JSONObject(); val pos = x.optJSONObject("position"); val n = pos?.str("name").orEmpty(); val place = x.str("formationPlace").toIntOrNull() ?: 0
            val depth = when { "Goalkeeper" in n -> 0f; "Defensive Midfielder" in n -> 2f; "Attacking Midfielder" in n -> 4f; "Midfielder" in n -> 3f; "Forward" in n || "Striker" in n || "Wing" in n && "Back" !in n -> 5f; else -> 1f } + if (place in setOf(7, 10, 11) && "Midfielder" in n) .5f else 0f
            val side = when { "Center Left" in n -> -.4f; "Center Right" in n -> .4f; "Left" in n -> -1f; "Right" in n -> 1f; else -> 0f }
            val note = if (x.optBoolean("subbedOut")) "saiu" else if (x.optBoolean("subbedIn")) "entrou" else ""
            depth to Player(x.str("jersey"), p.str("shortName").ifEmpty { p.str("displayName") }, pos?.str("displayName").orEmpty(), x.optBoolean("starter"), null, note, side = side)
        }
        val eleven = people.filter { it.second.starter }.sortedBy { it.first }.map { it.second }
        val sizes = listOf(1) + formation.split('-').mapNotNull { it.toIntOrNull() }
        // Formação desconhecida: sem campo, só a lista.
        if (sizes.size < 3 || sizes.sum() != eleven.size) return (eleven + people.map { it.second }.filter { !it.starter }).map { it.copy(line = -1) }
        var i = 0
        val placed = sizes.flatMapIndexed { line, n -> eleven.subList(i, i + n).also { i += n }.sortedBy { it.side }.map { it.copy(line = line) } }
        return placed + people.map { it.second }.filter { !it.starter }
    }

    private fun past(t: JSONObject): List<Past> { val me = t.optJSONObject("team")?.str("id").orEmpty(); return t.optJSONArray("events").objects().mapNotNull { e ->
        val o = e.optJSONObject("opponent") ?: return@mapNotNull null; val home = e.str("homeTeamId") == me; val mine = e.str(if (home) "homeTeamScore" else "awayTeamScore"); val other = e.str(if (home) "awayTeamScore" else "homeTeamScore")
        val x = mine.toIntOrNull(); val y = other.toIntOrNull()
        Past(e.str("id"), time(e.str("gameDate")) ?: return@mapNotNull null, o.str("displayName"), o.str("logo").ifEmpty { o.optJSONArray("logos").objects().firstOrNull()?.str("href") }, "$mine x $other", if (x == null || y == null) '-' else if (x > y) 'V' else if (x < y) 'D' else 'E', e.str("leagueName").ifEmpty { e.str("competitionName") }, home)
    }.sortedByDescending { it.start } }
}
