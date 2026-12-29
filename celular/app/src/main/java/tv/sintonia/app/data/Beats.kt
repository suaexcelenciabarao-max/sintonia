package tv.sintonia.app.data

import org.json.JSONObject

/** Uma corrida, uma classificação ou uma luta, do ponto de vista dos avisos. */
data class Beat(val id: String, /** o evento inteiro: o fim de semana de corrida ou a noite de lutas */ val event: String, val path: String, val league: String, val kind: Kind, val name: String, val start: Long, val state: Int,
                /** quem venceu e, nas corridas, os seguintes */ val top: List<String> = emptyList(), /** "Nocaute sobre Fulano no 2º round" */ val note: String = "", val crest: String? = null) {
    enum class Kind { RACE, POLE, FIGHT, MAIN }
    val key get() = "$path$id"
    val sport get() = if (path == Beats.UFC) Sport.UFC else Sport.F1
    /** ainda vale perguntar: começou há pouco ou está para começar */
    fun open(t: Long) = state < Beats.DONE && t > start - 2 * 60_000L && t < start + 6 * 3_600_000L
}
/** O que vai no cartão. */
data class Call(val word: String, val who: String, val text: String)

/** Avisos de automobilismo e UFC: não há placar para comparar, e sim o começo e o fim de cada prova ou luta. */
object Beats {
    const val WAIT = 0; const val ON = 1; const val DONE = 2
    const val UFC = "mma/ufc"; const val MOTO = "moto"
    val series = mapOf("racing/f1" to Motorsport.FORMULA, "racing/irl" to Motorsport.INDY, "racing/nascar-premier" to Motorsport.NASCAR)
    fun paths(on: Set<Sport>) = (if (Sport.F1 in on) series.keys + MOTO else emptySet()) + if (Sport.UFC in on) setOf(UFC) else emptySet()

    fun news(old: Beat, new: Beat): Call? = when {
        new.state <= old.state -> null
        new.state == ON -> when (new.kind) { Beat.Kind.RACE -> Call("Largada", new.league, "${new.name}: começou agora"); Beat.Kind.MAIN -> Call("Luta principal", new.name, "Começou agora"); else -> null }
        else -> when (new.kind) {
            Beat.Kind.RACE -> Call("Bandeirada", new.top.first(), listOf(new.name, new.top.drop(1).take(2).mapIndexed { i, n -> "${i + 2}º $n" }.joinToString(", ")).filter { it.isNotEmpty() }.joinToString(" · "))
            Beat.Kind.POLE -> Call("Pole", new.top.first(), "Larga na frente: ${new.name}")
            else -> Call("Vitória", new.top.first(), new.note)
        }
    }

    private fun state(c: JSONObject) = when (c.optJSONObject("status")?.optJSONObject("type")?.str("state")) { "in" -> ON; "post" -> DONE; else -> WAIT }
    private fun off(c: JSONObject) = c.optJSONObject("status")?.optJSONObject("type")?.str("name") in setOf("STATUS_CANCELED", "STATUS_POSTPONED")
    private fun JSONObject.who() = optJSONObject("athlete")?.str("displayName").orEmpty()

    fun races(json: String, path: String): List<Beat> { val league = series.getValue(path); val names = Motorsport.parse(json, league).associate { it.id to it.name }
        return JSONObject(json).optJSONArray("events").objects().flatMap { e -> val l = e.optJSONArray("competitions").objects()
            l.mapNotNull { c -> val type = c.optJSONObject("type")?.str("abbreviation").orEmpty(); val kind = when { type == "Qual" -> Beat.Kind.POLE; type == "Race" || type == "SR" || l.size == 1 -> Beat.Kind.RACE; else -> return@mapNotNull null }
                if (off(c)) return@mapNotNull null
                val top = c.optJSONArray("competitors").objects().filter { it.optInt("order") in 1..3 }.sortedBy { it.optInt("order") }.map { it.who() }.filter { it.isNotEmpty() }; val s = state(c)
                val place = names[e.str("id")] ?: e.str("name")
                // Terminou, mas a fonte ainda não disse quem ganhou: espera, para o aviso sair completo.
                Beat(c.str("id"), e.str("id"), path, league, kind, if (type == "SR") "Sprint, $place" else place, Motorsport.zulu(c.str("date")) ?: return@mapNotNull null, if (s == DONE && top.isEmpty()) ON else s, top, crest = c.optJSONArray("competitors").objects().firstOrNull { it.optInt("order") == 1 }?.optJSONObject("athlete")?.optJSONObject("flag")?.str("href")) } } }

    private val ends = listOf("Kotko" to "Nocaute sobre", "Submission" to "Finalizou", "Decision" to "Venceu por pontos")
    /** Só o card principal: uma noite tem mais de dez lutas e avisar todas cansaria. */
    fun fights(json: String): List<Beat> = JSONObject(json).optJSONArray("events").objects().flatMap { e -> val l = e.optJSONArray("competitions").objects(); val main = l.maxOfOrNull { it.str("date") }
        l.filter { it.str("date") == main && !off(it) }.let { card -> card.mapNotNull { c -> val p = c.optJSONArray("competitors").objects(); if (p.size != 2) return@mapNotNull null
            val win = p.firstOrNull { it.optBoolean("winner") }; val s = state(c); val round = c.optJSONObject("status")?.optInt("period") ?: 0; val said = c.optJSONArray("details").objects().map { it.optJSONObject("type")?.str("text").orEmpty() }.firstOrNull { it.startsWith("Unofficial Winner") }.orEmpty()
            val how = ends.firstOrNull { said.endsWith(it.first) }?.second
            Beat(c.str("id"), e.str("id"), UFC, "UFC", if (c === card.last()) Beat.Kind.MAIN else Beat.Kind.FIGHT, p.joinToString(" x ") { it.who() }, Motorsport.zulu(c.str("date")) ?: return@mapNotNull null, if (s == DONE && win == null) ON else s, listOfNotNull(win?.who()),
                win?.let { w -> val lost = p.first { it !== w }.who(); if (how == null) "Venceu $lost" else if (how.endsWith("pontos")) "$how: $lost" else "$how $lost no ${round}º round" }.orEmpty(), win?.optJSONObject("athlete")?.optJSONObject("flag")?.str("href")) } } }
}
