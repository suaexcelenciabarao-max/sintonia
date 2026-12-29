package tv.sintonia.app.data

/** Um grupo de resultados da busca. */
data class Hit(val title: String, val items: List<Item>, /** programas que combinam com o texto, com o canal */ val air: List<Pair<Item, Programme>> = emptyList(), val named: Boolean = false)

/** Entende o que foi digitado: nome, palavras fora de ordem, erro de digitação, gênero, categoria, ano e tipo ("série de terror 2020"). */
object Find {
    private val year = Regex("\\b(19[2-9]\\d|20[0-4]\\d)\\b")
    private val kinds = mapOf("filme" to Kind.MOVIE, "filmes" to Kind.MOVIE, "serie" to Kind.SERIES, "series" to Kind.SERIES, "canal" to Kind.LIVE, "canais" to Kind.LIVE)
    private val noise = setOf("de", "do", "da", "dos", "das", "com", "o", "a", "os", "as", "e", "em")
    class Ask(val norm: String, val core: String, val year: Int?, val kind: Int?)
    fun ask(q: String): Ask {
        val n = Titles.norm(q); val y = year.find(n)?.value?.toInt(); val words = n.split(' ').filter { it.isNotEmpty() }
        val kind = words.firstNotNullOfOrNull { kinds[it] }.takeIf { words.size > 1 }
        return Ask(n, words.filter { it != "$y" && (kind == null || it !in kinds) && it !in noise }.joinToString(" "), y, kind)
    }
    /** Quantas letras trocar, pôr ou tirar para uma palavra virar a outra. */
    fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) { val cur = IntArray(b.length + 1); cur[0] = i; for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1); prev = cur }
        return prev[b.length]
    }
    fun close(word: String, name: String): Boolean { val max = if (word.length >= 7) 2 else 1; return name.split(' ').any { w -> kotlin.math.abs(w.length - word.length) <= max && distance(word, w) <= max || w.length > word.length && distance(word, w.take(word.length)) <= 1 } }
}
