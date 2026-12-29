package tv.sintonia.app.data

import android.content.SharedPreferences

/** O que a pessoa quer ver de esporte: a ordem, o que esconder, os times que segue e os avisos de gol. */
class Tastes(private val prefs: SharedPreferences) {
    private fun k(n: String) = Mine.key(prefs, n)
    var order: List<Sport>
        get() = prefs.getString(k("sport_order"), "").orEmpty().split(',').mapNotNull { n -> Sport.entries.firstOrNull { it.name == n } }.let { it + (Sport.entries - it.toSet()) }
        set(v) = prefs.edit().putString(k("sport_order"), v.joinToString(",") { it.name }).apply()
    var hidden: Set<Sport>
        get() = prefs.getString(k("sport_hidden"), "").orEmpty().split(',').mapNotNull { n -> Sport.entries.firstOrNull { it.name == n } }.toSet()
        set(v) = prefs.edit().putString(k("sport_hidden"), v.joinToString(",") { it.name }).apply()
    var teams: List<String>
        get() = prefs.getString(k("sport_teams"), "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = prefs.edit().putString(k("sport_teams"), v.distinct().joinToString("\n")).apply()
    /** 0 desligado, 1 só dos times que sigo, 2 também dos principais jogos do dia (de fábrica) */
    var goals: Int get() = prefs.getInt(k("goals"), 2); set(v) = prefs.edit().putInt(k("goals"), v).apply()
    /** De quais esportes avisar. Quem já tinha escolhido quando só havia três ganha os dois novos ligados, sem perder a escolha. */
    var alerts: Set<Sport> get() = (prefs.getString(k("alert_sports5"), null) ?: (prefs.getString(k("alert_sports"), "SOCCER,NFL,NBA") + ",F1,UFC")).split(',').mapNotNull { n -> Sport.entries.firstOrNull { it.name == n } }.toSet(); set(v) = prefs.edit().putString(k("alert_sports5"), v.joinToString(",") { it.name }).apply()
    /** Depois que o jogo da tela acaba, chamar para outro que esteja rolando. */
    var nextGame: Boolean get() = prefs.getBoolean(k("next_game"), true); set(v) = prefs.edit().putBoolean(k("next_game"), v).apply()
    var goalsAway: Boolean get() = prefs.getBoolean(k("goals_away"), tv.sintonia.app.PHONE); set(v) = prefs.edit().putBoolean(k("goals_away"), v).apply()

    /** No celular: avisar antes de o jogo começar, a dica do dia e a hora dela. */
    var soon: Boolean get() = prefs.getBoolean(k("avisa_antes"), true); set(v) = prefs.edit().putBoolean(k("avisa_antes"), v).apply()
    var tip: Boolean get() = prefs.getBoolean(k("dica"), true); set(v) = prefs.edit().putBoolean(k("dica"), v).apply()
    var tipHour: Int get() = prefs.getInt(k("dica_hora"), 19); set(v) = prefs.edit().putInt(k("dica_hora"), v).apply()
    /** Este jogo merece aviso? */
    fun wants(g: Game) = g.sport in alerts && goals > 0 && (follows(g) || goals == 2 && when (g.sport) { Sport.SOCCER -> Highlights.weight(g) >= 14 || g.fame >= 40; Sport.NFL -> Highlights.weight(g) >= 20; else -> Highlights.weight(g) >= 25 })

    /** O mesmo clube com os nomes que cada fonte usa. */
    private val alias = mapOf("vasco da gama" to "vasco", "atletico mg" to "atletico mineiro", "sport" to "sport recife", "sport club do recife" to "sport recife", "brazil" to "brasil", "fc barcelona" to "barcelona", "rb bragantino" to "bragantino", "red bull bragantino" to "bragantino")
    private fun plain(n: String) = Titles.norm(n).let { alias[it] ?: it }
    fun follows(g: Game): Boolean { val t = teams.mapTo(HashSet(), ::plain); return t.isNotEmpty() && (g.homeNames + g.awayNames).any { plain(it) in t } }
    fun worth(g: Game) = (if (follows(g)) 1_000 else 0) + Highlights.weight(g) + g.fame

    /** O melhor convite depois de [ended]: time seguido, depois o mesmo esporte, depois a ordem de sempre. Liga obscura não serve de convite. */
    fun next(ended: Game, l: List<Highlight>): Highlight? { val rank = order.withIndex().associate { it.value to it.index }
        return l.filter { h -> val g = h.game!!; follows(g) || g.sport !in hidden && (g.path != Agenda.PATH || g.fame >= 25 || Highlights.brands(g.league).isNotEmpty()) }
            .minWithOrNull(compareBy({ if (follows(it.game!!)) 0 else 1 }, { if (it.game!!.sport == ended.sport) 0 else 1 }, { rank[it.game!!.sport] }, { -worth(it.game!!) })) }

    /** Os jogos de um dia: o esporte preferido na frente, cada um com os principais primeiro. Ligas obscuras só entram quando falta jogo. */
    fun day(l: List<Game>, max: Int = 60): List<Game> {
        val on = l.filter { it.sport !in hidden || follows(it) }
        val good = on.filter { it.path != Agenda.PATH || it.fame >= 25 || follows(it) || Highlights.brands(it.league).isNotEmpty() }
        val pool = if (good.size >= 9) good else good + (on - good.toSet()).sortedByDescending { it.fame }.take(12 - good.size)
        val rank = order.withIndex().associate { it.value to it.index }
        return pool.sortedWith(compareBy({ if (follows(it)) 0 else 1 }, { rank[it.sport] }, { -worth(it) })).filterIndexed { n, g -> n < max || g.live }
    }

    /** O tamanho de um jogo para quem usa: o esporte preferido pesa, mas uma liga pequena não passa na frente de um clássico de outro esporte. */
    fun size(g: Game) = worth(g) + (if (g.sport == order.firstOrNull { it !in hidden }) 20 else 0)
    /** O jogo do dia. */
    fun best(l: List<Game>): Game? = day(l, Int.MAX_VALUE).maxByOrNull(::size)

    /** Fora da aba Esportes: nada do que foi escondido, e o que não é o esporte preferido entra em dose pequena. */
    fun trim(l: List<Highlight>, day: (Long) -> String): List<Highlight> {
        val first = order.first { it !in hidden || hidden.size == Sport.entries.size }; val seen = HashMap<String, Int>()
        val keep = l.filter { it.game != null }.sortedWith(compareBy({ if (it.game!!.live) 0 else 1 }, { -worth(it.game!!) })).filter { h -> val g = h.game!!
            if (follows(g)) true else if (g.sport in hidden) false else { val k = "${g.sport}${day(h.start)}"; val n = seen.merge(k, 1, Int::plus)!!; n <= if (g.sport == first) 8 else 2 } }.mapTo(HashSet()) { it.key }
        return l.filter { it.game == null || it.key in keep }
    }
}

/** Um lance que acabou de mudar o placar. */
data class Goal(val key: String, val team: String, val score: String, val league: String, val crest: String?, val channel: Item?, /** "Gol", "Touchdown", "Fim de jogo" */ val word: String = "Gol", val sport: Sport = Sport.SOCCER, val colors: Pair<String, String> = "" to "")
data class Shout(val team: String, val word: String)

object Goals {
    /** O convite para outro jogo usa o mesmo cartão. */
    const val INVITE = "Está rolando"
    /** A palavra do começo do jogo, onde ele tem aviso próprio. */
    val STARTS = mapOf(Sport.NBA to "Bola ao alto", Sport.NFL to "Pontapé inicial")
    fun text(g: Game, word: String) = if (word in STARTS.values) "O jogo começou agora" else "${g.home} ${g.homeScore} x ${g.awayScore} ${g.away}"
    /** O que merece aviso em cada esporte. No basquete toda hora sai cesta: o placar de cada quarto e o resultado. */
    fun news(old: Game, new: Game): Shout? {
        if (!new.live && !new.over) return null
        fun n(s: String) = s.toIntOrNull() ?: 0
        val x = n(new.homeScore); val y = n(new.awayScore)
        val end = if (new.over && !old.over && x != y) Shout(if (x > y) new.home else new.away, "Fim de jogo") else null
        // Pouco placar: quem voltou ao app no meio do jogo não ouve que ele "começou".
        val start = if (new.live && !old.live && !old.over && new.quarters == 0 && x + y <= 15) Shout("${new.home} x ${new.away}", STARTS[new.sport].orEmpty()) else null
        return when (new.sport) {
            Sport.SOCCER -> between(old, new)?.let { Shout(it, "Gol") }
            Sport.NBA -> end ?: if (!new.live || new.quarters <= old.quarters) null else { val lead = if (x == y) "Tudo igual" else if (x > y) new.home else new.away
                when (new.quarters) { 1 -> Shout(lead, "Fim do 1º quarto"); 2 -> Shout(lead, "Intervalo"); 3 -> Shout(lead, "Fim do 3º quarto"); else -> if (x == y) Shout(lead, "Prorrogação") else null } } ?: start
            Sport.NFL -> end ?: listOf(new.home to x - n(old.homeScore), new.away to y - n(old.awayScore)).firstNotNullOfOrNull { (t, d) -> if (d in 6..8) Shout(t, "Touchdown") else if (d == 3) Shout(t, "Field goal") else null } ?: start
            else -> null
        }
    }
    /** Compara dois placares do mesmo jogo. Só futebol: em outros esportes todo lance pontua. */
    fun between(old: Game, new: Game): String? {
        if (new.sport != Sport.SOCCER || !new.live && !new.over) return null
        val a = old.homeScore.toIntOrNull() ?: 0; val b = old.awayScore.toIntOrNull() ?: 0; val x = new.homeScore.toIntOrNull() ?: return null; val y = new.awayScore.toIntOrNull() ?: return null
        return if (x > a) new.home else if (y > b) new.away else null
    }
}
