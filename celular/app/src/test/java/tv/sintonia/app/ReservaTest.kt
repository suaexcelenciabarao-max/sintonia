package tv.sintonia.app

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

/** Quando a agenda principal cai, a reserva entra; e os serviços com canais numerados são achados na lista. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class ReservaTest {
    private fun c(n: String, i: Long) = Item(id = i, sourceId = 1, kind = Kind.LIVE, rid = n, name = n, title = n, norm = Titles.norm(n), category = "x")
    private val mine = listOf("Disney+: Canal 01", "Disney+: Canal 01²", "Disney+: Canal 02", "DAZN: Canal 04", "DAZN: Canal 05³", "Prime Video: Canal 01", "Prime Video: Canal 02³", "Cazé TV: Canal 01", "Cazé TV: Canal 12", "GOAT: Canal 03", "GOAT: Canal 05",
        "Paramount+: Canal 01 FHD", "Disney Channel HD", "Prime Box Brazil HD", "ESPN 2 HD", "ESPN 3 HD", "Canal Brasil HD").mapIndexed { i, n -> c(n, i + 1L) }
    private fun s(t: String) = Agenda.slots(listOf(t), mine).map(Agenda::slotName)

    @Test fun `os canais numerados dos servicos sao achados`() {
        assertEquals(listOf("Disney+ 1", "Disney+ 2"), s("Disney+")); assertEquals(listOf("DAZN 4", "DAZN 5"), s("DAZN")); assertEquals(listOf("Prime Video 1", "Prime Video 2"), s("Amazon Prime"))
        assertEquals(listOf("Cazé TV 1", "Cazé TV 12"), s("CazéTV")); assertEquals(listOf("GOAT 3", "GOAT 5"), s("Canal GOAT")); assertEquals("ESPN 2 é outro canal", emptyList<String>(), s("ESPN"))
        assertEquals("Disney+ • 2 canais", Agenda.slotsLabel(Agenda.slots(listOf("Disney+"), mine)))
        // Nenhum é cravado quando há mais de um; com um só, é ele.
        listOf("Disney+", "DAZN", "Amazon Prime", "CazéTV", "Canal GOAT").forEach { assertEquals(it, emptyList<Item>(), Agenda.channels(listOf(it), mine)) }
        assertEquals("Paramount+: Canal 01 FHD", Agenda.channels(listOf("Paramount+"), mine).single().name); assertEquals("Canal Brasil HD", Agenda.channels(listOf("Canal Brasil"), mine).single().name)
    }

    @Test fun `cada lista escreve de um jeito`() {
        fun slots(tv: String, vararg n: String) = Agenda.slots(listOf(tv), n.mapIndexed { i, x -> c(x, i + 1L) }).map(Agenda::slotName)
        fun sure(tv: String, vararg n: String) = Agenda.channels(listOf(tv), n.mapIndexed { i, x -> c(x, i + 1L) }).map { it.name }
        assertEquals("junto, separado, com sigla e no meio da frase", listOf("Disney+ 1", "Disney+ 2", "Disney+ 3", "Disney+ 4", "Disney+ 5", "Disney+ 6"),
            slots("Disney+", "DISNEYPLUS1 FHD", "[BR] Disney Plus 2 HD", "Esportes | Disney + 03", "BR: DISNEY EVENTO 4", "Eventos do dia no Disney+ canal 5 FHD", "Evento 6 - Disney Plus", "Disney Channel HD", "24h Kids: Desenhos Disney 7", "US | Disney XD 8"))
        assertEquals(listOf("DAZN 1", "DAZN 2", "DAZN 3"), slots("DAZN", "DAZN FHD", "BR - DAZN2 4K", "Jogo 3 (DAZN)", "PlutoTV US: Sports - DAZN Ringside", "ES: DAZN 4"))
        assertEquals(listOf("Prime Video 1", "Prime Video 2", "Prime Video 3"), slots("Amazon Prime", "PRIME 1", "AmazonPrime 2 HD", "Futebol Prime Video 21:30 - 3", "Prime Box Brazil HD 4"))
        assertEquals(listOf("Cazé TV 1", "Cazé TV 2"), slots("CazéTV", "CAZETV", "Canal Cazé TV 02 ao vivo")); assertEquals(listOf("GOAT 1", "GOAT 2"), slots("Canal GOAT", "Goat TV 1", "Futebol: GOAT 2"))
        assertEquals(listOf("BR | ESPN 2 FHD"), sure("ESPN2", "US | ESPN2", "AR: ESPN 2", "BR | ESPN 2 FHD", "ESPN 3")); assertEquals(listOf("Canal Spor TV 2 HD"), sure("SporTV 2", "SporTV 3", "Canal Spor TV 2 HD"))
        assertEquals(listOf("TNT Brasil FHD"), sure("TNT", "AR: TNT Sports", "TNT Séries HD", "TNT Brasil FHD")); assertEquals(listOf("TV Brasil HD"), sure("TV Brasil", "TV Brasil HD", "Canal Brasil HD")); assertEquals(listOf("BR: X Sports"), sure("Xsports", "BR: X Sports"))
    }
    @Test fun `o jogo no nome do canal prova o canal`() {
        val g = Game("1", "La Liga", "Real Madrid", "Barcelona", listOf("Real Madrid"), listOf("Barcelona"), 0, null, null, false); val l = listOf("DAZN 1 | Sevilla x Betis", "Reprise: Real Madrid x Barcelona", "DAZN 2 | Real Madrid x Barcelona 17:00").mapIndexed { i, n -> c(n, i + 1L) }
        assertEquals(3L, Agenda.titled(g, l)?.id); assertNull(Agenda.titled(g, l.take(2)))
    }

    @Test fun `diz a emissora mesmo sem o canal na lista`() {
        fun g(l: String, tv: List<String> = emptyList(), on: Boolean = false, ref: String = "") = Game("1", l, "A", "B", listOf("A"), listOf("B"), 0, null, null, false, tv = tv, onTv = on, ref = ref)
        fun short(x: Game, ch: Item? = null) = Agenda.toldShort(Highlight("k", Topic.SPORT, x.title, x.league, 0, 1, emptyList(), ch, game = x))
        val pl = g("Premier League", listOf("ESPN 4", "Disney+"), true); assertEquals("Transmissão: ESPN 4, Disney+", Agenda.toldLine(pl)); assertEquals("ESPN 4 e Disney+", short(pl)); assertEquals("com o canal na lista também", "ESPN 4 e Disney+", short(pl, mine[0]))
        // A fonte não informou: o app não deduz nem chuta.
        listOf(g("NBA", ref = "7"), g("NBA", on = true, ref = "7"), g("Belga")).forEach { assertEquals("Transmissão não informada", Agenda.toldLine(it)); assertEquals("Transmissão não informada", short(it)) }
        assertEquals("o guia da lista confirma", "ESPN 2 HD", short(g("NBA"), c("ESPN 2 HD", 9))); assertEquals("YouTube NBB", short(g("NBB", listOf("Youtube NBB"))))
    }

    @Test fun `sem canal o app sugere o que procurar`() {
        val g = Game("1", "Belga", "Club Brugge", "Charleroi", listOf("Club Brugge"), listOf("Charleroi"), 0, null, null, false, tv = listOf("Youtube NBB", "Disney+", "ESPN 2"))
        assertEquals(listOf("Disney", "ESPN", "Club Brugge", "Charleroi"), Agenda.hints(Highlight("k", Topic.SPORT, g.title, g.league, 0, 1, emptyList(), null, game = g)))
    }

    @Test fun `agenda fora do ar usa todo o futebol da reserva`() = runBlocking {
        val now = System.currentTimeMillis(); val at = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(now)
        val srv = MockWebServer(); srv.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest) = if (r.path!!.startsWith("/espn/soccer/all/scoreboard"))
            MockResponse().setBody("""{"leagues":[{"logos":[{"href":"x"}]}],"events":[{"id":"9","date":"$at","name":"B em A","competitions":[{"altGameNote":"Liga Portuguesa, Rodada 3","status":{"displayClock":"30'","type":{"state":"in"}},"competitors":[{"homeAway":"home","score":"1","team":{"displayName":"Santa Clara"}},{"homeAway":"away","score":"0","team":{"displayName":"Estrela"}}]}]}]}""") else MockResponse().setResponseCode(503) }
        srv.start()
        try {
            val http = OkHttpClient(); val e = Espn(http, srv.url("/espn").toString()); assertTrue(Agenda(http, srv.url("/agenda").toString()).day(now).isEmpty())
            val g = e.spare(now).single(); assertEquals("Santa Clara x Estrela", g.title); assertEquals("Liga Portuguesa", g.league); assertTrue(g.live); assertEquals("1", g.homeScore); assertNull(g.badge)
            assertEquals("o placar continua chegando pela reserva", g.key, e.scores(listOf(g)).single().key)
            val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>(); val db = androidx.room.Room.inMemoryDatabaseBuilder(app, Db::class.java).build(); val x = srv.url("/x").toString()
            val r = Repo(app, db, http, app.getSharedPreferences("t", 0), PlainVault, Tmdb(http, { "" }), e, { now }, Extras(http, x, x, x, x, x), home = "", agenda = Agenda(http, srv.url("/agenda").toString()))
            val l = r.day(listOf(1L), now, emptyList()) { it }; assertEquals(listOf("Santa Clara x Estrela"), l.map { it.title }); db.close()
        } finally { srv.shutdown() }
    }
}
