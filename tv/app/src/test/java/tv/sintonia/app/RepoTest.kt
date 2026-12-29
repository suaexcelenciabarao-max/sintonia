package tv.sintonia.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import java.text.SimpleDateFormat
import java.util.*

object PlainVault : Vault { override fun seal(s: String) = s.reversed(); override fun open(s: String) = s.reversed() }

/** Servidor falso que imita um provedor Xtream, uma lista M3U, o TMDB e a ESPN. */
class FakeNet(val now: Long) : Dispatcher() {
    var auth = 1
    var listCode = 200
    var exp = "null"
    private fun t(ms: Long) = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).format(Date(ms))
    private val h = 3_600_000L
    override fun dispatch(r: RecordedRequest): MockResponse {
        val u = r.requestUrl!!; val a = u.queryParameter("action")
        fun ok(s: String) = MockResponse().setBody(s)
        return when {
            u.encodedPath == "/list.m3u" -> MockResponse().setResponseCode(listCode).setBody("""#EXTM3U url-tvg="${u.resolve("/epg.xml")}"
#EXTINF:-1 tvg-id="espn" group-title="Esportes",ESPN HD
http://x/1
#EXTINF:-1 group-title="Notícias",Globo SP FHD
http://x/2
#EXTINF:-1 group-title="Adultos +18",Canal Y
http://x/9
#EXTINF:-1 group-title="Filmes",Matrix (1999) [Dub]
http://x/3.mp4
#EXTINF:-1 group-title="Séries",Dark S01E01
http://x/4.mp4
#EXTINF:-1 group-title="Séries",Dark S01E02
http://x/5.mp4
""")
            u.encodedPath == "/epg.xml" || u.encodedPath == "/xmltv.php" -> {
                val xml = """<tv><channel id="ESPN"><display-name>ESPN</display-name></channel><channel id="globo"><display-name>Globo SP</display-name></channel>
<programme start="${t(now - h)}" stop="${t(now + 2 * h)}" channel="ESPN"><title>NBA: Pistons x Hawks</title></programme>
<programme start="${t(now + 2 * h)}" stop="${t(now + 3 * h)}" channel="ESPN"><title>SportsCenter</title></programme>
<programme start="${t(now + 2 * h)}" stop="${t(now + 4 * h)}" channel="ESPN"><title>Horário repetido</title></programme>
<programme start="${t(now + h)}" stop="${t(now + 2 * h)}" channel="globo"><title>Jornal Nacional</title></programme></tv>"""
                MockResponse().setBody(Buffer().also { b -> java.util.zip.GZIPOutputStream(b.outputStream()).use { it.write(xml.toByteArray()) } })
            }
            u.encodedPath.endsWith("player_api.php") -> when (a) {
                null -> ok("""{"user_info":{"auth":$auth,"status":"Active","exp_date":$exp}}""")
                "get_live_categories" -> ok("""[{"category_id":"1","category_name":"Esportes"}]""")
                "get_live_streams" -> ok("""[{"stream_id":10,"name":"ESPN","category_id":"1","epg_channel_id":null,"stream_icon":null}]""")
                "get_vod_categories" -> ok("""[{"category_id":5,"category_name":"Ação"}]""")
                "get_vod_streams" -> ok("""[{"stream_id":20,"name":"Matrix (1999)","category_id":"5","rating":8.7,"added":"1700000000","container_extension":"mkv","extra":{"a":[1]}}]""")
                "get_series_categories" -> ok("[]")
                "get_series" -> ok("""[{"series_id":30,"name":"Dark","cover":"http://c/d.jpg","last_modified":"1700000001"}]""")
                "get_series_info" -> ok("""{"info":{"name":"Dark","plot":"Uma cidade.","cast":"A, B"},"episodes":{"1":[{"id":"77","episode_num":1,"season":1,"title":"Dark - S01E01 - Segredos","container_extension":"mp4","info":{"plot":"p"}}]}}""")
                else -> ok("[]")
            }
            u.encodedPath == "/tmdb/trending/movie/week" -> ok(if (u.queryParameter("page") == "1") """{"results":[{"title":"Outro","original_title":"Other","release_date":"2026-01-01"},{"title":"Matrix","original_title":"The Matrix","release_date":"1999-03-30"}]}""" else """{"results":[]}""")
            u.encodedPath == "/espn/basketball/nba/scoreboard" -> {
                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                ok("""{"events":[{"id":"1","date":"${iso.format(Date(now - h))}","name":"g","competitions":[{"status":{"type":{"state":"in"}},"competitors":[{"homeAway":"home","team":{"displayName":"Atlanta Hawks","shortDisplayName":"Hawks"}},{"homeAway":"away","team":{"displayName":"Detroit Pistons","shortDisplayName":"Pistons"}}]}]},
                {"id":"2","date":"${iso.format(Date(now + 48 * h))}","name":"g","competitions":[{"competitors":[{"homeAway":"home","team":{"displayName":"Chicago Bulls"}},{"homeAway":"away","team":{"displayName":"Utah Jazz"}}]}]}]}""")
            }
            else -> MockResponse().setResponseCode(404)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class RepoTest {
    private val now = System.currentTimeMillis() / 60_000 * 60_000
    private val server = MockWebServer(); private val net = FakeNet(now)
    private lateinit var db: Db; private lateinit var repo: Repo
    private fun url(p: String) = server.url(p).toString()

    @Before fun up() {
        server.dispatcher = net; server.start()
        val c = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(c, Db::class.java).build()
        val http = OkHttpClient()
        repo = Repo(c, db, http, c.getSharedPreferences("t", 0), PlainVault, Tmdb(http, { "k" }, url("/tmdb")), Espn(http, url("/espn")), { now }, Extras(http, url("/extra"), url("/extra"), url("/extra"), url("/extra"), url("/extra")), home = "", agenda = Agenda(http, url("/agenda"), url("/img")))
    }
    @After fun down() { db.close(); server.shutdown() }
    private suspend fun fails(block: suspend () -> Unit): String = try { block(); throw AssertionError("deveria falhar") } catch (e: UserError) { e.message!! }

    @Test fun `m3u vira canais, filmes e series com episodios agrupados`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "")
        assertEquals(listOf("Esportes", "Notícias"), repo.dao.categories(listOf(id), Kind.LIVE).map { it.category })
        assertEquals("Matrix", repo.dao.byCategory(listOf(id), Kind.MOVIE, "Filmes", 10).single().title)
        val dark = repo.dao.byCategory(listOf(id), Kind.SERIES, "Séries", 10).single()
        assertEquals(listOf(1, 2), repo.episodes(dark).map { it.number })
        assertEquals(url("/epg.xml"), repo.dao.source(id)!!.epgUrl)
    }

    @Test fun `categoria adulta comeca oculta mas aparece nas configuracoes`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "")
        assertFalse(repo.dao.categories(listOf(id), Kind.LIVE).any { "Adultos" in it.category })
        assertTrue(repo.dao.allCategories(listOf(id), Kind.LIVE).any { "Adultos" in it.category })
    }

    @Test fun `adulto nao deixa rastro mas pode ser favorito`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); val d = repo.dao; val l = listOf(id); val film = d.byCategory(l, Kind.MOVIE, "Filmes", 1).single(); val y = d.item(id, Kind.LIVE, "|Canal Y")!!; val espn = d.byCategory(l, Kind.LIVE, "Esportes", 1).single()
        d.addItems(listOf(film.copy(id = 0, rid = "xx", name = "Filme X", title = "Filme X", norm = "filme x", category = "XXX | Adultos")))
        fun p(rid: String, pos: Long) = Progress(id, "m:$rid", Kind.MOVIE, rid, position = pos, duration = 6_000_000, at = 5)
        repo.saveProgress(p("xx", 900_000)); repo.saveProgress(p("xx", 5_990_000)); repo.saveProgress(p(film.rid, 900_000)); assertTrue(d.progressOf(id, Kind.MOVIE, "xx").isEmpty() && d.doneOf(id, Kind.MOVIE, "xx").isEmpty())
        // O que versões antigas gravaram também não aparece.
        d.saveProgress(p("xx", 900_000)); d.see(Seen(id, Kind.LIVE, y.rid, 9)); d.see(Seen(id, Kind.LIVE, espn.rid, 8))
        assertEquals(listOf(film.rid), repo.continueWatching(l).map { it.item.rid }); assertEquals(listOf("ESPN HD"), repo.seen(l).map { it.first.name })
        assertTrue(Highlights.discreet(espn.copy(name = "Sexy Hot HD"))); assertFalse(Highlights.discreet(film.copy(title = "xXx", name = "xXx")))
    }

    @Test fun `guia compactado liga canal sem codigo pelo nome`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); repo.syncGuide(id)
        val espn = repo.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 1).single()
        assertEquals(listOf("NBA: Pistons x Hawks", "SportsCenter"), repo.guide(espn).map { it.title })
        val globo = repo.dao.byCategory(listOf(id), Kind.LIVE, "Notícias", 1).single()
        assertEquals("Jornal Nacional", repo.guide(globo).single().title)
        assertEquals("ESPN HD", repo.onAir(listOf(id), 5).single().first.name)
    }

    @Test fun `guia ja gravado com horarios repetidos sai sem repeticao`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); repo.syncGuide(id)
        val h = 3_600_000L; val espn = repo.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 1).single()
        // Como ficava o banco até a versão 0.3.0.
        repo.dao.dropProgrammes(id)
        repo.dao.addProgrammes((0..11).flatMap { i -> listOf("Jornal A$i", "Jornal B$i").map { Programme(sourceId = id, ch = espn.epgId, start = now + i * h, stop = now + (i + 1) * h, title = it) } })
        val g = repo.guide(espn)
        assertEquals((0..9).map { now + it * h }, g.map { it.start })
        val keys = repo.highlights(listOf(id)).map { it.key }; assertEquals(keys.distinct(), keys)
    }

    @Test fun `ajuste de fuso desloca o guia`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); repo.syncGuide(id)
        repo.epgShift = -3
        val espn = repo.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 1).single()
        assertTrue(repo.guide(espn).isEmpty())
        repo.epgShift = 0
    }

    @Test fun `destaque com prova no guia vai direto e sem prova sugere meus canais`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); repo.syncGuide(id)
        val h = repo.highlights(listOf(id))
        val live = h.first { it.title == "Atlanta Hawks x Detroit Pistons" }
        assertEquals("ESPN HD", live.channel?.name); assertTrue(live.maybe.isEmpty())
        val later = h.first { it.title == "Chicago Bulls x Utah Jazz" }
        assertNull(later.channel); assertEquals(listOf("ESPN HD"), later.maybe.map { it.name })
        assertEquals("Globo SP FHD", h.first { it.topic == Topic.NEWS }.channel?.name)
    }

    @Test fun `xtream importa, monta enderecos e guarda senha cifrada`() = runBlocking {
        val id = repo.addXtream("", url("/get.php?x=1"), "ana", "s3nha")
        assertNotEquals("s3nha", repo.dao.source(id)!!.secret)
        val ch = repo.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 1).single()
        assertEquals(listOf(url("/live/ana/s3nha/10.ts"), url("/live/ana/s3nha/10.m3u8")), repo.urls(ch))
        val mv = repo.dao.byCategory(listOf(id), Kind.MOVIE, "Ação", 1).single()
        assertEquals(1999, mv.year); assertEquals(listOf(url("/movie/ana/s3nha/20.mkv")), repo.urls(mv))
        val s = repo.dao.recent(listOf(id), Kind.SERIES, 5).single()
        val ep = repo.episodes(s).single()
        assertEquals("Segredos", ep.title); assertEquals(url("/series/ana/s3nha/77.mp4"), ep.url)
        assertEquals("Uma cidade.", repo.meta(s).overview)
    }

    @Test fun `senha errada avisa e nao deixa lista pela metade`() = runBlocking {
        net.auth = 0
        assertEquals("Usuário ou senha incorretos.", fails { repo.addXtream("", url("/"), "a", "b") })
        assertNull(repo.dao.source(1))
    }

    @Test fun `falha ao atualizar mantem a lista antiga`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "")
        net.listCode = 500
        assertTrue("500" in fails { repo.syncList(id) })
        assertEquals(2, repo.dao.categories(listOf(id), Kind.LIVE).size)
    }

    @Test fun `em alta so mostra o que existe na lista`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "")
        assertEquals(listOf("Matrix"), repo.trending(listOf(id), Kind.MOVIE).map { it.title })
    }

    @Test fun `progresso volta e some quando termina`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "")
        val m = repo.dao.byCategory(listOf(id), Kind.MOVIE, "Filmes", 1).single()
        val p = Progress(id, "m", Kind.MOVIE, m.rid, position = 60_000, duration = 600_000, at = 1)
        repo.saveProgress(p); assertEquals("Matrix", repo.continueWatching(listOf(id)).single().item.title)
        repo.saveProgress(p.copy(position = 590_000)); assertTrue(repo.continueWatching(listOf(id)).isEmpty())
    }

    @Test fun `mistura muda com a semente e repete com a mesma`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); val c = repo.dao.categories(listOf(id), Kind.LIVE).first().category
        repo.dao.addItems((1..30).map { Item(sourceId = id, kind = Kind.MOVIE, rid = "z$it", name = "F$it", title = "F$it", norm = "f$it", category = "Mix") })
        suspend fun m(seed: Int) = repo.mixed(listOf(id), Kind.MOVIE, "Mix", 20, seed).map { it.title }
        assertEquals(m(1), m(1)); assertNotEquals(m(1), m(2)); assertEquals(20, m(1).toSet().size); assertTrue(c.isNotEmpty())
    }

    @Test fun `creditos passando nao zeram o proximo episodio ja comecado`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "")
        fun e(n: Int, pos: Long) = Progress(id, "e:s:1:$n", Kind.SERIES, "s", 1, n, pos, 3_000_000, 9)
        repo.saveProgress(e(2, 900_000)); repo.saveProgress(e(1, 2_900_000), e(2, 0))
        assertEquals(900_000L, repo.dao.progressOf(id, Kind.SERIES, "s").single().position)
        assertEquals(listOf(1), repo.dao.doneOf(id, Kind.SERIES, "s").map { it.number })
    }

    @Test fun `duas listas aparecem somadas e desligar uma a esconde`() = runBlocking {
        val a = repo.addM3u("", url("/list.m3u"), ""); val b = repo.addXtream("", url("/"), "a", "b")
        assertEquals(listOf("ESPN HD", "ESPN"), repo.dao.byCategory(repo.dao.enabledIds(), Kind.LIVE, "Esportes", 9).map { it.name })
        repo.dao.updateSource(repo.dao.source(b)!!.copy(enabled = false))
        assertEquals(listOf(a), repo.dao.enabledIds())
    }

    @Test fun `link get php vira login xtream`() = runBlocking {
        val id = repo.addM3u("", url("/get.php?username=ana&password=x&type=m3u_plus&output=ts"), "")
        assertEquals(SourceType.XTREAM, repo.dao.source(id)!!.type)
        assertEquals("ana", repo.dao.source(id)!!.user)
    }

    @Test fun `canal avulso aproveita a programacao da outra lista pelo nome`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), ""); repo.syncGuide(id)
        val c = repo.saveCustom(null, "ESPN 4K", "http://meu/canal.m3u8", "http://img/e.png", "", "")
        assertEquals("Meus canais", c.category)
        assertEquals("NBA: Pistons x Hawks", repo.guide(c).first().title)
    }

    @Test fun `canal avulso com guia proprio e nome diferente`() = runBlocking {
        repo.saveCustom(null, "Meu canal", "http://meu/1.m3u8", "", "Família", "Globo SP")
        val src = repo.dao.customSource()!!
        repo.setGuideUrl(src.id, url("/epg.xml"))
        val c = repo.dao.itemsOf(src.id).single()
        assertEquals("Jornal Nacional", repo.guide(c).single().title)
        assertEquals("Família", c.category)
    }

    @Test fun `canal avulso sem link valido e recusado`() = runBlocking {
        assertTrue("link do canal" in fails { repo.saveCustom(null, "X", "meu canal", "", "", "") })
    }

    @Test fun `conta vencida informa a data`() = runBlocking {
        net.exp = "\"1764041465\""
        assertTrue("venceu em 25/11/2025" in fails { repo.addXtream("", url("/"), "a", "b") } || "venceu em 24/11/2025" in fails { repo.addXtream("", url("/"), "a", "b") })
    }

    @Test fun `login xtream aceita guia separado`() = runBlocking {
        val id = repo.addXtream("", url("/"), "a", "b", url("/epg.xml")); repo.syncGuide(id)
        assertEquals("NBA: Pistons x Hawks", repo.guide(repo.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 1).single()).first().title)
    }

    @Test fun `login novo errado mantem o acesso anterior`() = runBlocking {
        val id = repo.addXtream("", url("/"), "ana", "x"); net.auth = 0
        fails { repo.setLogin(id, url("/"), "outro", "y") }
        assertEquals("ana", repo.dao.source(id)!!.user); assertEquals(1, repo.dao.categories(listOf(id), Kind.LIVE).size)
    }

    @Test fun `aceita varios guias e ignora o que esta fora do ar`() = runBlocking {
        val id = repo.addM3u("", url("/list.m3u"), "${url("/nada.xml")},${url("/epg.xml")}"); repo.syncGuide(id)
        assertEquals(2, repo.guide(repo.dao.byCategory(listOf(id), Kind.LIVE, "Esportes", 1).single()).size)
    }

    @Test fun `atualizar do banco antigo preserva as listas`() = runBlocking {
        val c = ApplicationProvider.getApplicationContext<Context>()
        // Banco como a versão 0.1.0 deixou: igual ao atual, sem as quatro colunas novas.
        Db.open(c).apply { dao().addSource(Source(name = "Antiga", type = 0, url = "http://x")); close() }
        android.database.sqlite.SQLiteDatabase.openDatabase(c.getDatabasePath("sintonia.db").path, null, 0).use { d ->
            d.execSQL("CREATE TABLE S2 (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `type` INTEGER NOT NULL, `url` TEXT NOT NULL, `user` TEXT NOT NULL, `secret` TEXT NOT NULL, `epgUrl` TEXT NOT NULL, `listAt` INTEGER NOT NULL, `epgAt` INTEGER NOT NULL, `enabled` INTEGER NOT NULL)")
            d.execSQL("INSERT INTO S2 SELECT id,name,type,url,user,secret,epgUrl,listAt,epgAt,enabled FROM Source"); d.execSQL("DROP TABLE Source"); d.execSQL("ALTER TABLE S2 RENAME TO Source")
            val sql = d.rawQuery("SELECT sql FROM sqlite_master WHERE tbl_name = 'Item' AND sql IS NOT NULL ORDER BY type DESC", null).use { q -> generateSequence { if (q.moveToNext()) q.getString(0) else null }.toList() }
            d.execSQL("DROP TABLE Item"); sql.forEach { d.execSQL(it.replace(Regex(", `(archive|catchup|epgOwn)` (TEXT|INTEGER) NOT NULL DEFAULT ('[^']*'|0)"), "")) }; d.version = 1
        }
        val n = Db.open(c); val s = n.dao().source(1)!!; n.close()
        assertEquals("Antiga", s.name); assertEquals(24, s.every)
    }
}
