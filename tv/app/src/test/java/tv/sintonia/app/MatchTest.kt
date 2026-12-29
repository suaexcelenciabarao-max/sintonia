package tv.sintonia.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.zoomOf

/** Páginas de jogos reais da ESPN, sem as partes que o app não usa. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [28], application = android.app.Application::class)
class MatchTest {
    private fun read(n: String) = Matches.parse(javaClass.getResource("/espn/$n.json")!!.readText())!!

    @Test fun `jogo de futebol encerrado tem placar, lances, numeros e times`() {
        val m = read("encerrado"); assertEquals("post", m.state); assertEquals("0" to "2", m.homeScore to m.awayScore)
        assertEquals(2, m.events.count { it.kind == Play.Kind.GOAL }); assertTrue(m.stats.any { it.label == "Posse de bola" && it.home.endsWith("%") })
        assertTrue(m.stats.all { it.share in 0f..1f }); assertEquals(11, m.home!!.players.count { it.starter }); assertEquals(11, m.away!!.players.count { it.starter }); assertFalse(m.probable)
    }
    @Test fun `jogo futuro mostra os ultimos resultados e nenhum placar`() {
        val m = read("futuro"); assertEquals("pre", m.state); assertEquals("", m.homeScore); assertTrue(m.homeLast.isNotEmpty() && m.awayLast.isNotEmpty()); assertTrue(m.homeLast.all { it.result in "VED" })
    }
    @Test fun `basquete tem quartos e nada em ingles nos titulos`() {
        val m = read("nba"); assertEquals("107" to "96", m.homeScore to m.awayScore); assertEquals(4, m.periods.size)
        assertTrue(m.events.isNotEmpty() && m.events.none { "Quarter" in it.time }); assertTrue(m.leaders.none { it.label in setOf("Points", "Assists", "Rebounds") })
    }
    @Test fun `aviso de novidades concorda em numero e genero`() {
        assertNull(news(intArrayOf(0, 0, 0))); fun n(live: Int, movie: Int, series: Int) = news(IntArray(3).also { it[Kind.LIVE] = live; it[Kind.MOVIE] = movie; it[Kind.SERIES] = series })
        assertEquals("Lista atualizada: 2 séries novas.", n(0, 0, 2)); assertEquals("Lista atualizada: 1 filme novo.", n(0, 1, 0)); assertEquals("Lista atualizada: 12 filmes, 1 série e 3 canais novos.", n(3, 12, 1))
    }
    @Test fun `vencimento em palavras`() {
        val now = java.util.Calendar.getInstance().apply { set(2026, 11, 22, 10, 0, 0) }.timeInMillis; val h = 3_600_000L
        assertTrue(Due(now + 5 * h, now).text.startsWith("Vence hoje, às 15:00")); assertEquals("Vence amanhã, 23/12/2026", Due(now + 20 * h, now).text); assertEquals("Vence em 7 dias, 29/12/2026", Due(now + 7 * 24 * h, now).text)
        assertTrue(Due(now + 7 * 24 * h, now).near); assertFalse(Due(now + 8 * 24 * h, now).near); assertTrue(Due(now - h, now).over); assertEquals("Vencida", Due(Due.UNDATED, now).text)
    }
    @Test fun `trailer com faixas pretas e ampliado, sem faixas fica igual`() {
        assertEquals(1f, zoomOf(emptyList())); assertEquals(1f, zoomOf(listOf(0f, .12f))); assertEquals(1.33f, zoomOf(listOf(.12f, .13f, .4f)), .03f); assertTrue(zoomOf(listOf(.45f)) <= 1.42f)
    }
}
