package tv.sintonia.app

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.Extras
import tv.sintonia.app.data.Kind

/** O caso real de 27/12/2026: a série do Harry Potter estreou, era o assunto do momento e não estava na relação de populares. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [28], application = android.app.Application::class)
class EmAltaTest {
    private val web = MockWebServer(); private val now = 1_798_372_800_000L // 27/12/2026, 12h UTC
    private var down = false; private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    @Before fun up() { web.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { val p = request.requestUrl!!.encodedPath; asked += p
        if (p.endsWith("/top.json")) return MockResponse().setBody("""{"metas":[{"id":"tt1","name":"Dexter: Resurrection","releaseInfo":"2025–"},{"id":"tt2","name":"Tulsa King","releaseInfo":"2022–"}]}""")
        if (down) return MockResponse().setResponseCode(503)
        if ("pageviews" in p) return if (p.endsWith("2026/12/26")) MockResponse().setResponseCode(404) else MockResponse().setBody("""{"items":[{"articles":[{"article":"Especial:Pesquisar","views":999999},{"article":"XXX_(série_de_filmes)","views":9000},{"article":"Harry_Potter_(série_de_televisão)","views":4568},{"article":"Avengers:_Doomsday","views":2163},{"article":"Rauls","views":1781}]}]}""")
        val q = if (request.method == "POST") java.net.URLDecoder.decode(request.body.readUtf8(), "UTF-8") else return MockResponse().setBody("""{"results":{"bindings":[{"i":{"value":"tt1"},"l":{"value":"Dexter: Ressurreição"}}]}}""")
        assertFalse("página interna ou adulta foi junto", "Especial" in q || "XXX" in q); val l = if ("//pt." in q) "pt" else "en"
        assertTrue(q, "<https://$l.wikipedia.org/wiki/Harry_Potter_(s%C3%A9rie_de_televis%C3%A3o)>" in q)
        fun row(page: String, id: String, kind: String, year: String, names: String) = """{"a":{"value":"https://$l.wikipedia.org/wiki/$page"},"i":{"value":"$id"},"$kind":{"value":"5"}${if (year.isEmpty()) "" else ""","y":{"value":"$year"}"""},"n":{"value":"$names"}}"""
        return MockResponse().setBody("""{"results":{"bindings":[${row("Rauls", "tt9", "tv", "", "Rauls|Apelido")},${row("Harry_Potter_(s%C3%A9rie_de_televis%C3%A3o)", "tt3", "tv", "2026", "Harry Potter|Harry Potter e a Pedra Filosofal")},${row("Avengers:_Doomsday", "tt4", "film", "2026", "Vingadores: Doutor Destino")}]}}""") } }; web.start() }
    @After fun off() = web.shutdown()
    private fun x() = web.url("/x").toString().let { Extras(OkHttpClient(), it, it, it, it, it) }

    @Test fun `estreia muito procurada passa na frente e a relacao de sempre continua`() {
        val x = x(); val l = x.popular(Kind.SERIES, now)
        assertEquals("Harry Potter", l[0].title); assertEquals(2026, l[0].year); assertTrue("Harry Potter e a Pedra Filosofal" in l[0].names)
        assertEquals(setOf("Harry Potter", "Rauls", "Dexter: Resurrection", "Tulsa King"), l.map { it.title }.toSet()); assertTrue("Dexter: Ressurreição" in l.first { it.title.startsWith("Dexter") }.names)
        assertFalse("sem o ano, apelido não vale", "Apelido" in l.first { it.title == "Rauls" }.names)
        assertTrue("ontem ainda não saiu: usa os dois dias anteriores", asked.any { it.endsWith("pt.wikipedia/all-access/2026/12/24") })
        val n = asked.count { "pageviews" in it }; assertEquals("Vingadores: Doutor Destino", x.popular(Kind.MOVIE, now + 60_000).first { it.title.startsWith("Avengers") }.names[0]); assertEquals("não pergunta de novo", n, asked.count { "pageviews" in it })
    }
    @Test fun `sem a Wikipedia fica a relacao de sempre`() { down = true; assertEquals(listOf("Dexter: Resurrection", "Tulsa King"), x().popular(Kind.SERIES, now).map { it.title }) }
}
