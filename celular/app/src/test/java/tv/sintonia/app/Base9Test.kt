package tv.sintonia.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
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
import tv.sintonia.app.player.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** O que há por baixo da 0.9.0: voltar no tempo, fita, guias extras e diagnóstico. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class Base9Test {
    private val now = System.currentTimeMillis() / 60_000 * 60_000; private val h = 3_600_000L
    private val server = MockWebServer(); private val net = FakeNet(now); private val more = HashMap<String, () -> MockResponse>()
    private val c get() = ApplicationProvider.getApplicationContext<Context>(); private val opened = mutableListOf<Db>()
    private fun url(p: String) = server.url(p).toString()
    @Before fun up() { server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = more[request.requestUrl!!.encodedPath]?.invoke() ?: net.dispatch(request) }; server.start() }
    @After fun down() { opened.forEach { it.close() }; server.shutdown() }
    private fun repo(): Repo { val db = Room.inMemoryDatabaseBuilder(c, Db::class.java).build().also { opened += it }; val http = OkHttpClient(); val x = url("/extra")
        return Repo(c, db, http, c.getSharedPreferences("t", 0), PlainVault, Tmdb(http, { "" }), Espn(http, url("/espn")), { now }, Extras(http, x, x, x, x, x), home = "", agenda = Agenda(http, url("/agenda"), url("/img"))) }
    private fun tmp() = File.createTempFile("fita", ".ts")
    private fun bytes(n: Int, seed: Int = 1) = ByteArray(n).also { Random(seed.toLong()).nextBytes(it) }
    private fun wait(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { if (System.currentTimeMillis() > end) fail("esperava $what"); Thread.sleep(20) } }

    @Test fun `enderecos do que ja passou`() { val utc = TimeZone.getTimeZone("UTC"); val a = 1_700_000_000_000L; val b = a + 3_600_000; val n = b + h
        fun u(p: String, x: String = "http://h/c/1.ts?t=9") = Catchup.urls(p, x, a, b, n, utc)
        assertEquals("http://h/c/1.ts?t=9&utc=1700000000&lutc=1700007200", u("shift|").single()); assertEquals("http://h/1?a=1700000000-3600", Catchup.urls("append|?a={utc}-{duration}", "http://h/1", a, b, n, utc).single())
        assertEquals("http://z/2023/11/14/22-13/60", u("default|http://z/{Y}/{m}/{d}/{H}-{M}/{duration:60}").single()); assertEquals("http://z/2023-11-14_22", u("default|http://z/\${start:Y-m-d_H}").single())
        assertEquals("http://h/c/archive-1700000000-3600.ts?t=9", u("flussonic|").first()); assertEquals("http://h/live2/video-1700000000-3600.m3u8", u("fs|", "http://h/live2/index.m3u8").first())
        assertEquals("http://h:80/timeshift/u/p/60/2023-11-14:22-13/55.ts", u("xc|", "http://h:80/live/u/p/55.ts").first()); assertTrue(u("xc|", "http://h/x").isEmpty()); assertTrue(u("default|").isEmpty())
    }
    @Test fun `lista M3U diz quais canais guardam`() { val l = mutableListOf<M3uEntry>()
        M3uParser.parse("""#EXTM3U catchup="shift" catchup-days="3"
#EXTINF:-1 tvg-id="a",Canal A
http://x/1
#EXTINF:-1 catchup="append" catchup-days="7" catchup-source="?x={utc}",Canal B
http://x/2""".reader()) { l += it }
        assertEquals(listOf(3, 7), l.map { it.archive }); assertEquals(listOf("shift|", "append|?x={utc}"), l.map { it.catchup })
        val p = mutableListOf<M3uEntry>(); M3uParser.parse("#EXTM3U\n#EXTINF:-1,Canal\nhttp://x/1".reader()) { p += it }; assertEquals(0, p.single().archive)
    }
    @Test fun `guia proprio vale mais, preenche o que falta e sai sem deixar rastro`() = runBlocking { val f = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US); val r = repo()
        more["/meu.xml"] = { MockResponse().setBody("""<tv><channel id="ESPN"><display-name>ESPN</display-name></channel><programme start="${f.format(Date(now - h))}" stop="${f.format(Date(now + h))}" channel="ESPN"><title>Do meu guia</title></programme></tv>""") }
        val id = r.addM3u("", url("/list.m3u"), ""); r.syncGuide(id); suspend fun title(cat: String) = r.guide(r.dao.byCategory(listOf(id), Kind.LIVE, cat, 1).single()).firstOrNull()?.title
        assertEquals("NBA: Pistons x Hawks", title("Esportes"))
        var g = r.saveGuide(Guide(name = "", url = url("/meu.xml"), first = false)); r.syncExtras(); assertEquals("só preenche: não troca o que já tem", "NBA: Pistons x Hawks", title("Esportes"))
        g = r.saveGuide(r.dao.guides().single().copy(first = true)); r.syncExtras(); assertEquals("Do meu guia", title("Esportes")); assertEquals("Jornal Nacional", title("Notícias")); assertEquals("1 canal atendido", r.dao.guides().single().note)
        r.leaveGuide(r.dao.guides().single(), true); r.syncGuide(id); assertEquals("NBA: Pistons x Hawks", title("Esportes")); assertTrue(r.dao.guides().isEmpty())
        try { r.saveGuide(Guide(name = "x", url = "meu guia")); fail() } catch (e: UserError) { }
    }
    @Test fun `duas listas ligadas ao mesmo tempo`() = runBlocking { val r = repo(); val a = r.addM3u("A", url("/list.m3u"), ""); val b = r.addXtream("B", url("/"), "u", "p"); assertEquals(setOf("ESPN HD", "Globo SP FHD", "ESPN"), listOf("Esportes", "Notícias").flatMap { r.dao.byCategory(listOf(a, b), Kind.LIVE, it, 10) }.map { it.name }.toSet()) }

    @Test fun `atualizar da 0_8 nao perde as listas`() = runBlocking {
        // O banco da versão 4 é o de hoje sem o que a 5 acrescentou.
        val made = Db.open(c); made.dao().sources(); val sql = made.openHelper.writableDatabase.query("SELECT name, sql FROM sqlite_master WHERE sql IS NOT NULL AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%'").use { q -> generateSequence { if (q.moveToNext()) q.getString(0) to q.getString(1) else null }.toList() }; made.close(); c.deleteDatabase("sintonia.db")
        val file = c.getDatabasePath("sintonia.db"); SQLiteDatabase.openOrCreateDatabase(file, null).use { d -> sql.filter { it.first !in listOf("Guide", "Recording", "FavGroup", "Profile", "Who", "KidCat") }.forEach { (_, s) -> d.execSQL(s.replace(Regex(", `(profile|grp|pos)` INTEGER NOT NULL"), "").replace("KEY(`profile`, ", "KEY(").replace("KEY(`grp`, ", "KEY(").replace(Regex(", `(zone|archive|catchup|epgOwn)` (TEXT|INTEGER) NOT NULL DEFAULT ('[^']*'|0)"), "")) }
            d.execSQL("INSERT INTO Source (id,name,type,url,user,secret,epgUrl,listAt,epgAt,enabled,userAgent,every,onStart,expires,connections) VALUES (1,'Casa',1,'http://h','u','s','',500000000,0,1,'',24,0,0,1)"); d.execSQL("INSERT INTO Item (id,sourceId,kind,rid,name,title,norm,category,logo,url,ext,epgId,rating,added,ord) VALUES (1,1,0,'9','SBT','SBT','sbt','Abertos','','','','sbt','',0,0)"); d.execSQL("INSERT INTO Favorite (sourceId,kind,rid,at) VALUES (1,0,'9',5)"); d.execSQL("INSERT INTO Progress (sourceId,mediaId,kind,rid,season,number,position,duration,at) VALUES (1,'m:7',1,'7',0,0,60,100,5)"); d.execSQL("INSERT INTO Seen (sourceId,kind,rid,at,note) VALUES (1,0,'9',5,'')"); d.execSQL("INSERT INTO Done (sourceId,kind,rid,season,number,at) VALUES (1,1,'8',0,0,5)"); d.version = 4 }
        val now5 = Db.open(c).also { opened += it }; val s = now5.dao().source(1)!!; assertEquals("Casa", s.name); assertEquals(500000000L - 172800000, s.listAt); assertEquals("sbt", now5.dao().item(1, Kind.LIVE, "9")!!.epgOwn); assertTrue(now5.dao().guides().isEmpty())
        // O que já existia passa a ser do perfil principal.
        val d = now5.dao(); assertEquals("SBT", d.favorites(listOf(1), Kind.LIVE).single().name); assertEquals(60L, d.progress(listOf(1)).single().position); assertEquals(1, d.seen(listOf(1)).single().profile); assertEquals("8", d.allDone().single().rid)
        d.setWho(Who(profile = 2, kids = false)); assertTrue(d.favorites(listOf(1), Kind.LIVE).isEmpty() && d.progress(listOf(1)).isEmpty() && d.seen(listOf(1)).isEmpty() && d.allDone().isEmpty())
    }
    @Test fun `diagnostico aponta o culpado`() = runBlocking { val ok = Probe(true, 100); val off = Probe(false, 0, why = "o servidor não respondeu a tempo")
        fun j(net: Long?, sp: Int?, l: List<Probe>, ch: Probe?, d: String = "") = Health.judge(net, sp, l.mapIndexed { i, p -> "L$i" to p }, ch, d).blame
        assertEquals(Blame.NET, j(null, null, emptyList(), null)); assertEquals(Blame.PROVIDER, j(20, 100, listOf(off), null)); assertEquals(Blame.PROVIDER, j(20, 100, listOf(ok), off)); assertEquals(Blame.NET, j(20, 3, listOf(ok), ok)); assertEquals(Blame.DEVICE, j(20, 100, listOf(ok), ok, "cheio")); assertEquals(Blame.NONE, j(20, 100, listOf(ok), ok)); assertEquals(Blame.PROVIDER, j(20, 100, listOf(ok, off), ok))
        val he = Health(OkHttpClient()); val p = url("/player_api.php"); assertTrue(he.list(p, "", false).ok); net.auth = 0; assertTrue(he.list(p, "", false).refused); net.auth = 1; net.exp = "\"1000\""; assertEquals("a conta venceu", he.list(p, "", false).why)
        assertTrue(he.list(url("/list.m3u"), "", true).ok); assertFalse(he.list(p, "", true).ok); net.listCode = 403; assertTrue(he.list(url("/list.m3u"), "", true).refused); assertFalse(he.list("http://127.0.0.1:1/", "", true).ok)
        more["/bom"] = { MockResponse().setBody(Buffer().write(bytes(200_000))) }; assertTrue(he.channel(listOf(url("/nada"), url("/bom")), "").ok); assertEquals(404, he.channel(listOf(url("/nada")), "").code)
    }
    @Test fun `fita acha a hora certa e para no limite`() { var t = 1_000L; val f = Tape(tmp(), 188L * 25, 0) { t }; val b = bytes(1880)
        assertTrue(f.write(b, 0, 1880)); t += 1_000; assertTrue(f.write(b, 0, 1880)); assertEquals(0L, f.at(500)); assertEquals(0L, f.at(1_900)); assertEquals(1880L, f.at(2_500)); assertEquals(1_000L, f.began)
        assertFalse(f.write(b, 0, 1880)); assertTrue(f.full && f.ended); assertEquals(3760L, f.file.length()); assertEquals(-1, java.io.RandomAccessFile(f.file, "r").use { f.read(3760, it, b, 0, 10) })
    }
    @Test fun `pausar passa a mesma conexao para a fita sem perder nada`() { val all = bytes(3_000_000); val opens = java.util.concurrent.atomic.AtomicInteger()
        val up = object : BaseDataSource(true) { var pos = 0; override fun open(s: DataSpec): Long { opens.incrementAndGet(); return -1 }
            override fun read(b: ByteArray, o: Int, n: Int): Int { if (pos >= all.size) return -1; val k = minOf(n, 10_000, all.size - pos); all.copyInto(b, o, pos, pos + k); pos += k; return k }; override fun getUri(): Uri? = null; override fun close() { } }
        val tee = Tee(up); tee.open(DataSpec(Uri.parse("http://x/1"))); val got = java.io.ByteArrayOutputStream(); val b = ByteArray(7_777); while (got.size() < 100_000) got.write(b, 0, tee.read(b, 0, b.size))
        val tape = Tape(tmp(), Long.MAX_VALUE, 0); val fell = java.util.concurrent.CountDownLatch(1); assertTrue(tee.divert(tape) { fell.countDown() }); assertFalse(tee.divert(tape) { })
        while (got.size() < all.size) { val k = tee.read(b, 0, b.size); assertTrue(k > 0); got.write(b, 0, k) }
        assertArrayEquals(all, got.toByteArray()); assertTrue(fell.await(5, java.util.concurrent.TimeUnit.SECONDS)); assertEquals(1, opens.get()); tee.close(); tape.end()
    }
    @Test fun `grava transmissao direta e religa quando cai`() { val n = java.util.concurrent.atomic.AtomicInteger(); more["/ts"] = { MockResponse().setBody(Buffer().write(bytes(400_000, n.incrementAndGet()))) }
        val t = Tape(tmp(), Long.MAX_VALUE, 0); val g = Grabber(OkHttpClient(), listOf(url("/nada"), url("/ts")), "a", t); val th = Thread { g.run(Long.MAX_VALUE) }.also { it.start() }; wait("duas conexões") { t.size >= 800_000 }; g.stop(); th.join(5_000); assertFalse(th.isAlive); t.end()
        assertArrayEquals(bytes(400_000, 1) + bytes(400_000, 2), t.file.readBytes().copyOf(800_000)); assertTrue(g.falls >= 1)
    }
    @Test fun `grava canal em pedacos, com senha e na melhor imagem`() { val key = bytes(16, 9); fun iv(n: Long) = java.nio.ByteBuffer.allocate(16).putLong(0).putLong(n).array()
        fun lock(b: ByteArray, n: Long) = Cipher.getInstance("AES/CBC/PKCS5Padding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv(n))); doFinal(b) }
        more["/m.m3u8"] = { MockResponse().setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100\nfraca.m3u8\n#EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=9,BANDWIDTH=900\nboa.m3u8\n") }; more["/k"] = { MockResponse().setBody(Buffer().write(key)) }
        val turn = java.util.concurrent.atomic.AtomicInteger(); more["/boa.m3u8"] = { val a = 10 + minOf(turn.getAndIncrement(), 1); MockResponse().setBody("#EXTM3U\n#EXT-X-TARGETDURATION:1\n#EXT-X-MEDIA-SEQUENCE:$a\n#EXT-X-KEY:METHOD=AES-128,URI=\"/k\"\n" + (a..a + 3).joinToString("") { "#EXTINF:1,\n/p$it\n" }) }
        (10..14).forEach { n -> more["/p$n"] = { MockResponse().setBody(Buffer().write(lock(bytes(1880, n), n.toLong()))) } }
        val t = Tape(tmp(), Long.MAX_VALUE, 0); val g = Grabber(OkHttpClient(), listOf(url("/m.m3u8")), "a", t); val th = Thread { g.run(Long.MAX_VALUE) }.also { it.start() }; wait("quatro pedaços") { t.size >= 1880 * 4 }; g.stop(); th.join(5_000); t.end()
        assertArrayEquals((11..14).map { bytes(1880, it) }.reduce(ByteArray::plus), t.file.readBytes())
    }
}
