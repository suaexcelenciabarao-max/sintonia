package tv.sintonia.app

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

/** Respostas copiadas do formato real de cada base. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [28], application = android.app.Application::class)
class ExtrasTest {
    private val web = MockWebServer()
    private var intro = """{"intro":{"start_ms":314500,"end_ms":331000},"recap":null,"outro":{"start_ms":2843000,"end_ms":2901000}}"""
    private lateinit var x: Extras
    @Before fun up() {
        web.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse = request.requestUrl!!.let { u -> when {
            u.encodedPath == "/a/search/people" -> { val q = u.queryParameter("q"); if (q == "Fora do Ar") MockResponse().setResponseCode(429) else MockResponse().setBody("""[{"person":{"name":"Outra Pessoa","image":{"medium":"http://f/x.jpg"}}},{"person":{"name":"Lazaro Ramos","image":{"medium":"http://f/l.jpg"}}}]""") }
            u.encodedPath.startsWith("/a/") -> MockResponse().setBody("""{"name":"Dark","premiered":"2017-12-01","externals":{"imdb":"tt5753856"},"rating":{"average":null},"_embedded":{"cast":[{"person":{"name":"Louis Hofmann","image":{"medium":"http://f/1.jpg"}},"character":{"name":"Jonas"}},{"person":{"name":"Sem Foto","image":null},"character":{"name":"X"}}]}}""")
            u.encodedPath.startsWith("/b/") -> MockResponse().setBody(intro)
            u.encodedPath.startsWith("/d/catalog") -> MockResponse().setBody("""{"metas":[{"id":"tt9","name":"Thunderbolts*","releaseInfo":"2025"},{"id":"tt8","name":"Thunderbolts of Fate","releaseInfo":"1919"},{"id":"tt7","name":"Duna","releaseInfo":"1984"},{"id":"tt6","name":"Duna","releaseInfo":"2021"}]}""")
            u.encodedPath.startsWith("/d/meta") -> MockResponse().setBody("""{"meta":{"background":"http://f/fundo.jpg","trailers":[{"source":"abcdefghijk","type":"Trailer"}]}}""")
            u.queryParameter("season") == null -> MockResponse().setBody("""{"tmdb_id":603,"type":"movie","intro":[{"start_ms":null,"end_ms":40000}],"credits":[{"start_ms":7726981,"end_ms":null}]}""")
            else -> MockResponse().setBody("""{"tmdb_id":1,"type":"tv","intro":[{"start_ms":1000,"end_ms":60000}],"credits":[{"start_ms":2848809,"end_ms":null}]}""")
        } } }
        web.start(); val u = { p: String -> web.url(p).toString() }; x = Extras(OkHttpClient(), u("/a"), u("/b"), u("/c"), u("/d"), u("/e"))
    }
    @After fun down() = web.shutdown()

    @Test fun `serie ganha codigo e fotos, mas so com titulo igual`() {
        val m = x.series(Meta("Dark"), 2017); assertEquals("tt5753856", m.imdb); assertEquals("http://f/1.jpg", m.cast[0].photo); assertNull(m.cast[1].photo)
        assertEquals("", x.series(Meta("Dark Matter"), null).imdb); assertEquals("", x.series(Meta("Dark"), 1999).imdb)
    }
    @Test fun `elenco so com nomes ganha a foto certa e nunca a de outra pessoa`() {
        val p = { n: String -> tv.sintonia.app.data.Person(n, "", null) }; assertEquals("http://f/l.jpg", x.face(p("Lázaro Ramos")).photo); assertNull(x.face(p("Alguém")).photo)
        val n = web.requestCount; x.face(p("Lázaro Ramos")); x.face(p("Alguém")); assertEquals("não pergunta de novo", n, web.requestCount)
        assertNull(x.face(p("Fora do Ar")).photo); x.face(p("Fora do Ar")); assertEquals("falha não fica guardada", n + 2, web.requestCount)
    }
    @Test fun `personagens tem foto com recorte dentro da imagem`() { Kids.heroes.forEach { (h, _) -> val f = Kids.faces[h]!!; assertTrue(h, f.x in 0f..1f && f.y in 0f..1f && f.size in .3f..1.05f) } }
    @Test fun `abertura e creditos do episodio`() {
        assertEquals(listOf(Skip(Skip.Kind.INTRO, 314_500, 331_000), Skip(Skip.Kind.CREDITS, 2_843_000, 2_901_000)), x.skips(Meta("Dark", imdb = "tt1"), 1, 2))
        intro = """{"intro":null,"recap":null,"outro":null}"""
        assertEquals(listOf(Skip(Skip.Kind.INTRO, 1_000, 60_000), Skip(Skip.Kind.CREDITS, 2_848_809, null)), x.skips(Meta("Dark", imdb = "tt1"), 1, 2))
    }
    @Test fun `filme usa o codigo do TMDB e sem codigo nao consulta nada`() {
        assertEquals(Skip(Skip.Kind.INTRO, 0, 40_000), x.skips(Meta("Matrix", id = 603), 0, 0)[0])
        val n = web.requestCount; assertTrue(x.skips(Meta("Nada"), 1, 1).isEmpty()); assertEquals(n, web.requestCount)
    }
    @Test fun `filme sem ano na lista ganha imagem e trailer so quando o nome e unico`() {
        val m = x.art(Meta("Thunderbolts*"), Kind.MOVIE); assertEquals("tt9", m.imdb); assertEquals("abcdefghijk", m.trailer); assertEquals("http://f/fundo.jpg", m.backdrop)
        assertEquals("", x.art(Meta("Duna"), Kind.MOVIE).imdb); assertEquals("tt6", x.art(Meta("Duna", year = "2021"), Kind.MOVIE).imdb)
    }
}
