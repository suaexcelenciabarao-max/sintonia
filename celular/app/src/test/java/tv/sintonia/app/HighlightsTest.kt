package tv.sintonia.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class HighlightsTest {
    private val h = 3_600_000L
    private val t0 = 1_000 * h
    private fun prog(title: String, start: Long, stop: Long = start + 2 * h, ch: String = "c", desc: String = "") =
        Programme(sourceId = 1, ch = ch, start = start, stop = stop, title = title, desc = desc)
    private val game = Game("1", "NBA", "Atlanta Hawks", "Detroit Pistons", listOf("Atlanta Hawks", "Hawks"),
        listOf("Detroit Pistons", "Pistons"), t0, null, null, false)

    @Test fun `liga jogo ao canal quando o guia cita os dois times`() {
        val p = prog("NBA: Pistons x Hawks", t0 - h / 4)
        assertEquals(p, Highlights.matchGame(game, listOf(prog("Filme", t0), p)))
    }

    @Test fun `aceita times na descricao`() {
        val p = prog("NBA Ao Vivo", t0, desc = "Detroit Pistons enfrenta o Atlanta Hawks")
        assertEquals(p, Highlights.matchGame(game, listOf(p)))
    }

    @Test fun `nao inventa canal com um so time ou fora do horario`() {
        assertNull(Highlights.matchGame(game, listOf(prog("Hawks x Bulls", t0))))
        assertNull(Highlights.matchGame(game, listOf(prog("Reprise Pistons x Hawks", t0 + 6 * h))))
    }

    @Test fun `nome curto nao casa dentro de outra palavra`() {
        val g = game.copy(homeNames = listOf("Real"), awayNames = listOf("Inter"))
        assertNull(Highlights.matchGame(g, listOf(prog("Realidade Internacional", t0))))
    }

    @Test fun `reconhece telejornais e ignora o resto`() {
        listOf("Jornal Nacional", "SBT Brasil", "Bom Dia São Paulo", "JORNAL DA BAND - ao vivo", "Fantástico")
            .forEach { assertTrue(it, Highlights.isNews(it)) }
        listOf("Jornada nas Estrelas", "Novela das Nove", "Brasileirão").forEach { assertFalse(it, Highlights.isNews(it)) }
    }

    @Test fun `le jogos da espn em portugues`() {
        val json = """{"leagues":[{"name":"NBA"}],"events":[{"id":"9","date":"2026-12-24T00:00Z","name":"Detroit Pistons em Atlanta Hawks",
          "competitions":[{"status":{"type":{"state":"in"}},"competitors":[
           {"homeAway":"home","team":{"displayName":"Atlanta Hawks","shortDisplayName":"Hawks","logo":"http://l/a.png"}},
           {"homeAway":"away","team":{"displayName":"Detroit Pistons","shortDisplayName":"Pistons"}}]}]}]}"""
        val g = Espn.parse(json, "NBA").single()
        assertEquals("Atlanta Hawks", g.home); assertEquals("Detroit Pistons", g.away)
        assertEquals("http://l/a.png", g.homeLogo); assertTrue(g.live)
        assertEquals(java.time.Instant.parse("2026-12-24T00:00:00Z").toEpochMilli(), g.start)
    }

    @Test fun `evento sem times, como ufc, usa o nome`() {
        val json = """{"events":[{"id":"1","date":"2027-01-16T22:00Z","name":"UFC Fight Night: Rodriguez vs. Garcia","competitions":[{"competitors":[{"athlete":{}}]}]}]}"""
        val g = Espn.parse(json, "UFC").single()
        assertEquals("UFC Fight Night: Rodriguez vs. Garcia", g.home); assertEquals("", g.away)
    }

    @Test fun `categoria do canal define o tipo de destaque`() {
        assertEquals(Topic.SPORT, Highlights.topic("Canais | ESPORTES HD"))
        assertEquals(Topic.NEWS, Highlights.topic("Notícias"))
        assertNull(Highlights.topic("Infantil"))
        assertTrue(Highlights.isAdult("XXX | Adultos +18"))
        assertFalse(Highlights.isAdult("Adult Swim"))
    }

    private fun ch(n: String) = Item(sourceId = 1, kind = Kind.LIVE, rid = n, name = n, title = n, norm = Titles.norm(n), category = "x")

    @Test fun `sem prova no guia sugere os canais da propria lista`() {
        val mine = listOf("ESPN 2 FHD", "ESPN HD", "ESPN FHD", "ESPN Memória", "SporTV HD", "Globo SP", "TNT").map(::ch)
        assertEquals(listOf("ESPN HD", "ESPN 2 FHD", "SporTV HD"), Highlights.usualChannels("NBA", mine).map { it.name })
        assertEquals(listOf("TNT"), Highlights.usualChannels("Champions League", mine).map { it.name })
        assertTrue(Highlights.usualChannels("NBA", listOf(ch("Cartoon"))).isEmpty())
    }

    @Test fun `destaque da categoria prefere filme bom e descarta televendas e reprise o dia todo`() {
        val t = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 15) }.timeInMillis
        fun p(n: String, min: Int = 100) = Programme(sourceId = 1, ch = "a", start = t, stop = t + min * 60_000L, title = n)
        assertEquals(0.0, Highlights.score(p("Televendas"), t - 1, null, 1), 0.0)
        assertEquals(0.0, Highlights.score(p("Vinheta", 5), t - 1, null, 1), 0.0)
        val film = Highlights.score(p("Vento Sul"), t - 1, 8.0, 1)
        assertTrue(film > Highlights.score(p("Jornal da Tarde"), t - 1, null, 1))
        assertTrue(Highlights.score(p("Desenho"), t - 1, null, 9) < 0)
    }
}
