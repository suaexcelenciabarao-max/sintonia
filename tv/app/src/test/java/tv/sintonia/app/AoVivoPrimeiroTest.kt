package tv.sintonia.app

import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.Game
import tv.sintonia.app.data.Highlight
import tv.sintonia.app.data.Topic
import tv.sintonia.app.ui.dayGames
import tv.sintonia.app.ui.pick

/** Ao vivo é prioridade: nunca fica escondido atrás de "Ver todos os jogos". */
class AoVivoPrimeiroTest {
    private val t = System.currentTimeMillis(); private val h = 3_600_000L
    private fun g(n: Int, league: String, start: Long, live: Boolean = false, over: Boolean = false) = Game("$n", league, "A$n", "B$n", listOf("A$n"), listOf("B$n"), start, null, null, live, over = over)
    private fun hl(g: Game) = Highlight(g.key, Topic.SPORT, g.title, g.league, g.start, g.start + 2 * h, emptyList(), null, game = g)

    @Test fun `ao vivo de outro esporte aparece mesmo fora dos dez principais`() {
        // Doze de futebol mais importantes; o basquete ao vivo é o último da relação.
        val l = (1..12).map { hl(g(it, "Brasileirão", t + it * h, over = it == 1)) } + hl(g(50, "NBA", t - h, live = true)) + hl(g(51, "Tênis", t - 2 * h, live = true))
        val s = dayGames(l, false) { it.game }; assertEquals(listOf("50", "51"), s.take(2).map { it.game!!.id }); assertEquals(10, s.size); assertEquals("encerrado fica por último", "1", s.last().game!!.id)
        assertEquals(l.size, dayGames(l, true) { it.game }.size); assertEquals("50", dayGames(l, true) { it.game }[0].game!!.id)
    }
    @Test fun `com muitos ao vivo todos aparecem`() { val l = (1..14).map { hl(g(it, "Copa", t, live = true)) } + hl(g(90, "Copa", t + h)); assertEquals((1..14).map { "$it" }, dayGames(l, false) { it.game }.map { it.game!!.id }) }
    @Test fun `placar atualizado manda`() { val l = (1..12).map { hl(g(it, "Copa", t + it * h)) }; assertEquals("12", dayGames(l, false) { x -> x.game!!.let { if (it.id == "12") it.copy(live = true) else it } }[0].game!!.id) }
    @Test fun `no Inicio o ao vivo vem antes e nao e cortado pela liga cheia`() {
        val l = (1..8).map { hl(g(it, "NBA", t + it * h)) } + hl(g(77, "NBA", t - h, live = true)); val p = pick(l); assertEquals("77", p[0].game!!.id)
    }
}
