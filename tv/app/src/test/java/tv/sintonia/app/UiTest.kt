package tv.sintonia.app

import android.content.Context
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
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
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.*

/** Provedor de mentira com catálogo parecido com o de uma lista real. Títulos inventados. */
class DemoNet(private val now: Long) : Dispatcher() {
    /** títulos que o provedor acrescentou depois */
    @Volatile var added = emptyList<String>()
    @Volatile var expires = 0L
    /** episódios da segunda temporada */
    @Volatile var eps = 6
    /** telas ao mesmo tempo; 0 = o provedor não diz */
    @Volatile var max = 0
    /** os canais mandam bytes; sem isto, respondem 404 */
    @Volatile var tv = false
    /** dias que os canais guardam */
    @Volatile var archive = 0
    /** a lista também tem categorias de criança, e uma duvidosa */
    @Volatile var kids = false
    private val h = 3_600_000L
    private val channels get() = plain + if (kids) listOf("Infantil" to listOf("Gloob", "Cartoonito"), "Desenhos Adultos" to listOf("Risada")) else emptyList()
    private val plain = listOf("Abertos" to listOf("Globo SP", "SBT", "Band", "Record"), "Esportes" to listOf("ESPN", "ESPN 2", "SporTV", "Premiere"), "Filmes e Séries" to listOf("TNT", "Telecine"), "Notícias" to listOf("CNN Brasil", "GloboNews"))
    private val movies = listOf("Maré Alta", "Último Trem", "Sertão Azul", "Cidade 9", "O Farol", "Vento Sul", "Noite Clara", "Rota 7", "A Herança", "Zona Norte")
    private fun f(n: String) = java.text.Normalizer.normalize(n, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(' ', '_')
    override fun dispatch(request: RecordedRequest): MockResponse {
        val u = request.requestUrl!!; val a = u.queryParameter("action"); val root = u.resolve("/").toString()
        fun ok(s: String) = MockResponse().setBody(s)
        val flat = channels.flatMapIndexed { ci, (_, l) -> l.map { ci to it } }
        return when {
            u.encodedPath.startsWith("/img/") -> javaClass.getResourceAsStream("/img/" + URLDecoder.decode(u.encodedPath.substringAfter("/img/"), "UTF-8"))?.let { MockResponse().setBody(Buffer().readFrom(it)) } ?: MockResponse().setResponseCode(404)
            u.encodedPath.endsWith("player_api.php") -> when (a) {
                null -> ok("""{"user_info":{"auth":1,"status":"Active"${if (expires > 0) ",\"exp_date\":\"${expires / 1000}\"" else ""}${if (max > 0) ",\"max_connections\":\"$max\",\"active_cons\":\"0\"" else ""}}}""")
                "get_live_categories" -> ok(channels.mapIndexed { i, c -> """{"category_id":"$i","category_name":"${c.first}"}""" }.joinToString(",", "[", "]"))
                "get_live_streams" -> ok(flat.mapIndexed { i, (c, n) -> """{"stream_id":${100 + i},"name":"$n HD","category_id":"$c","epg_channel_id":"${f(n)}","stream_icon":"${root}img/logo-${f(n)}.png","tv_archive":${if (archive > 0) 1 else 0},"tv_archive_duration":"$archive"}""" }.joinToString(",", "[", "]"))
                "get_vod_categories" -> ok("""[{"category_id":"1","category_name":"Lançamentos"},{"category_id":"2","category_name":"Drama"}${if (kids) """,{"category_id":"7","category_name":"Filmes Infantis"},{"category_id":"8","category_name":"Animação"}""" else ""}]""")
                "get_vod_streams" -> ok((movies + movies.map { "$it 2" } + added).mapIndexed { i, n -> """{"stream_id":${200 + i},"name":"$n (2025)","category_id":"${1 + i / 10}","rating":"7.${i % 10}","added":"${1700000000 + i}","container_extension":"mp4","stream_icon":"${root}img/p-${f(n.removeSuffix(" 2"))}.png"}""" }.let { l -> if (!kids) l else l + listOf("Patrulha Canina" to 7, "Moana" to 7, "Minions" to 7, "Turma da Mônica" to 7, "Peppa Pig" to 7, "Sonic" to 8).mapIndexed { i, (n, c) -> """{"stream_id":${270 + i},"name":"$n (2024)","category_id":"$c","rating":"8.0","added":"${1600000000 + i}","container_extension":"mp4","stream_icon":"${root}img/p-${f(movies[i])}.png"}""" } }.joinToString(",", "[", "]"))
                "get_vod_info" -> ok("""{"info":{"name":"Maré Alta","plot":"Uma pescadora volta à cidade natal e descobre que o porto esconde um segredo de família guardado há trinta anos.","cast":"Ana Prado, Beto Lima, Clara Reis, Davi Nunes","genre":"Drama","releasedate":"2025-03-01","rating":"7.8","duration_secs":6720,"youtube_trailer":"abc","backdrop_path":["${root}img/b-0.png"]}}""")
                "get_series_categories" -> ok("""[{"category_id":"1","category_name":"Séries nacionais"}${if (kids) """,{"category_id":"7","category_name":"Desenhos"}""" else ""}]""")
                "get_series" -> ok(movies.take(8).mapIndexed { i, n -> """{"series_id":${300 + i},"name":"$n: A Série","category_id":"1","cover":"${root}img/p-${f(n)}.png","last_modified":"${1700000100 + i + eps}"}""" }.let { l -> if (!kids) l else l + listOf("Bluey", "Show da Luna").mapIndexed { i, n -> """{"series_id":${370 + i},"name":"$n","category_id":"7","cover":"${root}img/p-${f(movies[6 + i])}.png","last_modified":"${1600000100 + i}"}""" } }.joinToString(",", "[", "]"))
                "get_series_info" -> ok("""{"info":{"name":"Cidade 9: A Série","plot":"Nove moradores, um prédio e um desaparecimento.","cast":"Ana Prado, Beto Lima","genre":"Suspense","rating":"8.1"},"episodes":{${(1..2).joinToString(",") { s -> "\"$s\":[" + (1..if (s == 2) eps else 6).joinToString(",") { e -> """{"id":"$s$e","episode_num":$e,"season":$s,"title":"Capítulo $e","container_extension":"mp4","info":{"movie_image":"${root}img/e-${e % 6}.png"}}""" } + "]" }}}}""")
                else -> ok("[]")
            }
            tv && u.encodedPath.startsWith("/live/") -> MockResponse().setBody(Buffer().write(ByteArray(188 * 8_000) { if (it % 188 == 0) 0x47 else 0 }))
            u.encodedPath == "/xmltv.php" -> {
                val fm = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
                val shows = listOf("Sessão da Noite", "NBA: Pistons x Hawks", "Mesa Redonda", "Vento Sul", "Novela das Oito", "Show de Sábado")
                ok("<tv>" + flat.mapIndexed { i, (_, n) -> (0..8).joinToString("") { k ->
                    val st = now - h / 2 - i * 60_000 + k * 3 * h / 2
                    val title = if (n == "ESPN" && k == 0) shows[1] else if (n == "Globo SP" && k == 1) "Jornal Nacional" else if (n == "Band" && k == 1) "Stock Car: etapa de Interlagos" else if (n == "CNN Brasil" && k == 2) "CNN Prime Time" else shows[(i + k) % 6].let { if (it.startsWith("NBA")) "Futebol na Veia" else it }
                    """<programme start="${fm.format(Date(st))}" stop="${fm.format(Date(st + 3 * h / 2))}" channel="${f(n)}"><title>$title</title><desc>Tudo sobre o programa de hoje, com convidados, reportagens e o melhor momento da semana.</desc><category>Variedades</category><icon src="${root}img/e-${(i + k) % 6}.png"/></programme>""" } }.joinToString("") + "</tv>")
            }
            "/racing/" in u.encodedPath && u.encodedPath.endsWith("/scoreboard") -> { val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }; val y = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.YEAR); val f1 = "/f1/" in u.encodedPath
                fun race(id: Int, t: Long, city: String, state: String, top: String) = """{"id":"$id","date":"${iso.format(Date(t))}","name":"Grand Prix of $city",${if (f1) "\"circuit\":{\"fullName\":\"Circuito de $city\",\"address\":{\"city\":\"$city\",\"country\":\"Austrália\"}}," else ""}"competitions":[${if (f1) """{"type":{"abbreviation":"Qual"},"date":"${iso.format(Date(t - 24 * h))}"},""" else ""}{"type":{"abbreviation":"Race"},"date":"${iso.format(Date(t))}","status":{"type":{"state":"$state"}},"competitors":[$top]}]}"""
                val top = listOf("Max Verstappen", "Oscar Piastri", "Kimi Antonelli", "George Russell").mapIndexed { i, n -> """{"order":${i + 1},"athlete":{"displayName":"$n","flag":{"href":"x"}}}""" }.reversed().joinToString(",")
                val base = if (f1) 1000 else if ("/irl/" in u.encodedPath) 2000 else 3000
                // Este ano já acabou; as próximas estão no calendário do ano seguinte.
                ok("""{"events":[${when (val dates = u.queryParameter("dates").orEmpty()) { dates.takeIf { "-" in it } -> race(base + 1, now - 20 * 24 * h, "Abu Dhabi", "post", top); "${y + 1}" -> race(base + 2, now + (30 + base / 1000) * 24 * h, if (f1) "Melbourne" else "Phoenix", "pre", "") + "," + race(base + 3, now + (44 + base / 1000) * 24 * h, "Xangai", "pre", ""); else -> "" }}]}""") }
            u.encodedPath.startsWith("/moto/") -> MockResponse().setResponseCode(500) // uma fonte fora do ar não derruba as outras
            u.encodedPath.endsWith("/standings") -> if ("nba" !in u.encodedPath) MockResponse().setResponseCode(404) else ok("""{"children":[{"name":"Conferência Leste","standings":{"entries":[${listOf("Hawks" to 2, "Pistons" to 1).joinToString(",") { (n, r) -> """{"team":{"displayName":"$n"},"stats":[{"name":"playoffSeed","value":$r,"displayValue":"$r"},{"name":"wins","displayValue":"${20 - r}"},{"name":"losses","displayValue":"$r"}]}""" }}]}}]}""")
            u.encodedPath.startsWith("/espn/") -> {
                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                fun g(id: Int, t: Long, a: String, b: String, live: Boolean = false) = """{"id":"$id","date":"${iso.format(Date(t))}","name":"g","competitions":[{"status":{"type":{"state":"${if (live) "in" else "pre"}"}},"competitors":[{"homeAway":"home","team":{"displayName":"$a"}},{"homeAway":"away","team":{"displayName":"$b"}}]}]}"""
                ok(when { "nba" in u.encodedPath -> """{"events":[${g(1, now - h / 2, "Hawks", "Pistons", true)},${g(2, now + 26 * h, "Bulls", "Jazz")}]}"""; "nfl" in u.encodedPath -> """{"events":[${g(3, now + 50 * h, "Minnesota Vikings", "Washington Commanders")}]}"""; "eng.1" in u.encodedPath -> """{"events":[${g(4, now + 74 * h, "Aston Villa", "Leeds United")}]}"""; else -> """{"events":[]}""" })
            }
            u.encodedPath.startsWith("/agenda/") -> {
                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/Sao_Paulo") }
                fun side(id: Int, n: String, s: Int) = """{"id":$id,"name":"$n","score":$s,"color":"#AA2222","popularityRank":40000,"imageVersion":1}"""
                fun g(id: Int, t: Long, a: String, sa: Int, b: String, sb: Int, phase: Int, sport: Int = 1, comp: Int = 113) = """{"id":$id,"sportId":$sport,"competitionId":$comp,"competitionDisplayName":"x","startTime":"${iso.format(Date(t))}-03:00","statusGroup":$phase,"statusText":"${if (phase == 3) "Segundo Tempo" else "Programação"}","gameTimeDisplay":"${if (phase == 3) "63'" else ""}","hasTVNetworks":true,"homeCompetitor":${side(id * 10, a, sa)},"awayCompetitor":${side(id * 10 + 1, b, sb)}}"""
                if (u.encodedPath.endsWith("/game/")) ok("""{"game":{"id":1,"sportId":1,"startTime":"${iso.format(Date(now))}-03:00","statusGroup":3,"homeCompetitor":${side(910, "Flamengo", goals)},"awayCompetitor":${side(911, "Palmeiras", 0)},"tvNetworks":[{"id":1,"name":"${if (u.queryParameter("gameId") == "92") "Canal Que Não Tenho" else "SporTV"}","countryId":21}],"members":[{"id":7,"name":"Arrascaeta"}],"events":[{"competitorId":910,"gameTimeDisplay":"26'","playerId":7,"eventType":{"id":1,"name":"Gol"}}],"venue":{"name":"Maracanã"}}}""")
                else { val day = SimpleDateFormat("dd/MM/yyyy", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/Sao_Paulo") }; val asked = u.queryParameter("startDate"); fun on(d: Int) = asked == day.format(Date(now + d * 24 * h))
                    ok("""{"competitions":[{"id":113,"name":"Campeonato Brasileiro","countryId":21,"isTop":true,"imageVersion":1}],"games":[${when { on(0) -> g(91, now - 40 * 60_000, "Flamengo", goals, "Palmeiras", 0, if (done) 4 else 3) + "," + g(92, now + 60_000, "Bahia", -1, "Vitória", -1, 2); on(-1) -> g(93, now - 24 * h, "Santos", 2, "Grêmio", 1, 4); on(1) -> g(94, now + 24 * h, "Cruzeiro", -1, "Internacional", -1, 2); else -> "" }}]}""") }
            }
            else -> MockResponse().setResponseCode(404)
        }
    }
    /** gols do Flamengo no jogo ao vivo da agenda */
    @Volatile var goals = 0
    /** o jogo do Flamengo acabou */
    @Volatile var done = false
}

class TestApp : App() {
    lateinit var net: DemoNet
    val server = MockWebServer()
    override fun createRepo(): Repo {
        val now = System.currentTimeMillis()
        server.dispatcher = DemoNet(now).also { net = it }; server.start()
        val http = OkHttpClient()
        return Repo(this, Db.open(this), http, prefs, PlainVault, Tmdb(http, { "" }), Espn(http, server.url("/espn").toString()), extras = server.url("/extra").toString().let { Extras(http, it, it, it, it, it) }, home = "", agenda = Agenda(http, server.url("/agenda").toString(), server.url("/img").toString()), racing = Motorsport(http, server.url("/espn").toString(), server.url("/moto").toString())).also { it.health = Health(http, listOf(server.url("/xmltv.php").toString()), server.url("/speed").toString()) }
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = TestApp::class, qualifiers = "w960dp-h540dp-land-television-xhdpi")
abstract class UiBase {
    @get:Rule val ui = createEmptyComposeRule()
    protected val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    protected lateinit var vm: AppVm
    protected var scenario: ActivityScenario<MainActivity>? = null
    @After fun close() { scenario?.close() }

    /** [quiet]: sem prévias no Início. [factory]: do jeito que o app sai de fábrica. */
    protected fun launch(seed: Boolean = true, roam: Boolean = false, quiet: Boolean = false, factory: Boolean = false) {
        if (quiet) app.prefs.edit().putBoolean("home_preview", false).commit()
        if (!quiet && !factory) app.prefs.edit().putBoolean("roam_on", roam).putBoolean("vary", roam).putBoolean("home_preview", true).commit()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false) // TV não tem toque
        if (seed) runBlocking { val id = app.repo.addXtream("Lista de teste", app.server.url("/").toString(), "a", "b"); app.repo.syncGuide(id) }
        val s = ActivityScenario.launch(MainActivity::class.java); scenario = s
        s.onActivity { vm = androidx.lifecycle.ViewModelProvider(it)[AppVm::class.java] }
    }
    /** No Robolectric o player e o banco trabalham em threads reais, então damos tempo de verdade a eles. */
    protected fun until(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(); ui.mainClock.advanceTimeBy(100); if (ok()) return
            if (System.currentTimeMillis() > end) fail("esperava $what; fontes=${vm.sources.value?.size} pilha=${vm.stack.toList()} mesmo=${vm.repo === app.repo} raizes=${ui.onAllNodes(isRoot()).fetchSemanticsNodes().size}; foco='${focused()}'; tela=${ui.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { texts(it) }.take(25)}")
            Thread.sleep(20)
        }
    }
    protected fun see(text: String) = until("texto '$text'") { ui.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    /** Rola as listas da tela até o texto aparecer, como o controle faria. */
    protected fun reach(text: String) {
        val m = hasText(text, substring = true) or hasAnyDescendant(hasText(text, substring = true))
        until("alcançar '$text'") {
            if (ui.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) return@until true
            val n = ui.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().size
            (0 until n).any { i -> runCatching { ui.onAllNodes(hasScrollToNodeAction())[i].performScrollToNode(m) }.isSuccess }
        }
    }
    /** Anda com a seta até o foco chegar no texto. */
    protected fun walk(text: String, k: Key = Key.DirectionRight) { repeat(12) { if (text in focused()) return; key(k); Thread.sleep(60); ui.waitForIdle() }; waitFocus(text) }
    protected fun key(a: Key, b: Key? = null) = listOfNotNull(a, b).forEach { k -> ui.onRoot().performKeyInput { pressKey(k) }; ui.waitForIdle() }
    protected fun shot(n: String) { Thread.sleep(700); ui.waitForIdle(); ui.onRoot().captureRoboImage("build/shots/$n.png") }
    protected fun texts(x: SemanticsNode): List<String> = x.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + x.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + x.children.flatMap { texts(it) }
    protected fun focused(): String = ui.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().joinToString("|") { texts(it).joinToString("|") }
    protected fun waitFocus(text: String) = until("foco em '$text'") { text in focused() }

}

class UiTest : UiBase() {
    @Test fun `link digitado continua valendo depois de sair e voltar`() {
        launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); key(Key.DirectionCenter); see("Nome da lista")
        ui.onAllNodes(isFocused()).onFirst().performTextInput("http://x"); ui.runOnIdle { vm.back() }; see("Como você quer entrar?"); waitFocus("Lista M3U"); key(Key.DirectionCenter); see("http://x")
        until("foco no campo") { ui.onAllNodes(isFocused() and hasText("http://x")).fetchSemanticsNodes().isNotEmpty() }; key(Key.DirectionDown, Key.DirectionDown); key(Key.DirectionDown); waitFocus("Adicionar lista")
        val seen = mutableListOf<String>(); key(Key.DirectionCenter); until("um aviso") { vm.message?.let(seen::add); seen.isNotEmpty() }
        assertTrue("$seen", seen.none { it.contains("precisa começar") })
    }
    @Test fun `primeira abertura pede uma lista`() { launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); shot("01-boas-vindas"); key(Key.DirectionDown, Key.DirectionCenter); see("Senha"); shot("02-login") }

    @Test fun `controle sai do campo de texto e chega ao botao`() {
        launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); key(Key.DirectionCenter); see("Nome da lista")
        ui.onAllNodes(isFocused()).onFirst().performTextInput("http://x")
        key(Key.DirectionDown, Key.DirectionDown); key(Key.DirectionDown); waitFocus("Adicionar lista")
        key(Key.DirectionUp, Key.DirectionUp); key(Key.DirectionUp); ui.onNode(isFocused() and hasText("http://x")).assertExists()
    }

    @Test fun `inicio mostra fileiras e o menu abre pela esquerda`() {
        launch(); see("Destaques"); see("No ar agora"); waitFocus("Hawks x Pistons"); shot("03-inicio")
        key(Key.DirectionDown); shot("04-inicio-no-ar")
        key(Key.DirectionUp, Key.DirectionLeft); see("Configurações"); shot("05-menu")
    }

    @Test fun `guia, tela cheia e troca de canal`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Live) }
        see("Em destaque"); waitFocus("Em destaque"); shot("06-guia-destaques")
        key(Key.DirectionDown); see("Sessão da Noite"); shot("07-guia-abertos")
        key(Key.DirectionRight); see("Destaques de Abertos"); key(Key.DirectionDown); waitFocus("restantes"); shot("08-guia-programa")
        key(Key.DirectionCenter); until("estado") { vm.fullscreen }
        val first = vm.live.channel!!.name; see(first); shot("09-tela-cheia")
        key(Key.DirectionRight); assertNotEquals(first, vm.live.channel!!.name)
        key(Key.DirectionLeft); assertEquals(first, vm.live.channel!!.name)
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle(); assertFalse(vm.fullscreen); see("Em destaque")
    }

    @Test fun `descer as categorias com horarios repetidos no guia nao derruba o app`() {
        launch(); see("No ar agora")
        // Repete todos os programas, como fazem alguns provedores.
        runBlocking { val ids = vm.ids(); val d = app.repo.dao; d.addProgrammes(d.starting(ids, 0, Long.MAX_VALUE).map { it.copy(id = 0, title = it.title + " (repetido)") }) }
        ui.runOnIdle { vm.changed(); vm.tab(Screen.Live) }; waitFocus("Em destaque")
        for (c in listOf("Abertos", "Esportes", "Filmes e Séries", "Notícias")) { key(Key.DirectionDown); waitFocus(c); see("Destaques de $c"); see("restantes") }
        for (c in listOf("Filmes e Séries", "Esportes", "Abertos", "Em destaque")) { key(Key.DirectionUp); waitFocus(c) }
    }

    @Test fun `destaque confirmado abre meu canal e sem confirmacao pergunta`() {
        launch(); see("Destaques"); until("estado") { vm.highlights.isNotEmpty() }
        waitFocus("Hawks x Pistons"); key(Key.DirectionCenter)
        // Já está passando: abre direto no jogo, e a seta para cima leva às estatísticas.
        until("estado") { vm.fullscreen }; assertEquals("ESPN HD", vm.live.channel!!.name); assertTrue(vm.stack.none { it is Screen.Match })
        see("Estatísticas:"); key(Key.DirectionUp); until("página do jogo") { vm.stack.last() is Screen.Match }
        ui.runOnIdle { vm.tab(Screen.Live); vm.liveCategory = "Esportes" }
        ui.runOnIdle { vm.tab(Screen.Home) }; see("Destaques")
        waitFocus("Hawks x Pistons"); walk("Bulls x Jazz"); key(Key.DirectionCenter); see("Canais da sua lista para tentar"); see("ESPN 2 HD")
    }

    @Test fun `ficha de filme e de serie`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes"); shot("10-filmes"); reach("Lançamentos")
        val (m, s) = runBlocking { val ids = vm.ids(); app.repo.dao.byCategory(ids, Kind.MOVIE, "Lançamentos", 1).single() to app.repo.dao.byCategory(ids, Kind.SERIES, "Séries nacionais", 4).last() }
        runBlocking { vm.meta(m); vm.meta(s) }; ui.runOnIdle { vm.open(Screen.Details(m)) }; see("pescadora"); waitFocus("Reproduzir"); see("Elenco"); shot("11-filme")
        ui.runOnIdle { vm.back(); vm.open(Screen.Details(s)) }; see("Temporada 2"); shot("12-serie")
    }

    @Test fun `lista vencida se atualiza sozinha e mantem favoritos`() {
        launch(); see("No ar agora"); val ids = runBlocking { vm.ids() }; val d = app.repo.dao
        val m = runBlocking { d.byCategory(ids, Kind.MOVIE, "Lançamentos", 1).single() }; vm.toggleFavorite(m); until("favorito") { runBlocking { d.isFavorite(m.sourceId, m.kind, m.rid) } }
        app.net.added = listOf("Chegou Agora"); vm.check(); Thread.sleep(300); ui.waitForIdle(); assertTrue(runBlocking { d.byNorm(ids, Kind.MOVIE, listOf("chegou agora")) }.isEmpty()) // ainda não venceu
        runBlocking { d.updateSource(d.source(ids[0])!!.copy(listAt = 1)) }; until("filme novo") { vm.check(); runBlocking { d.byNorm(ids, Kind.MOVIE, listOf("chegou agora")) }.size == 1 }
        until("aviso") { vm.message?.contains("1 filme novo") == true }; assertTrue(runBlocking { d.favorites(ids, Kind.MOVIE) }.single().rid == m.rid)
    }

    @Test fun `avisa quando a lista esta perto de vencer e quando venceu`() {
        launch(); see("No ar agora"); assertNull(vm.due); val now = System.currentTimeMillis()
        app.net.expires = now + 3 * 86_400_000L; runBlocking { vm.expiry() }; see("sua lista está vencendo"); see("vence em 3 dias"); waitFocus("Entendi"); vm.due = null
        runBlocking { vm.expiry() }; assertNull(vm.due) // só uma vez por dia
        ui.runOnIdle { vm.tab(Screen.Settings) }; see("Vence em 3 dias"); shot("35-vencimento")
        app.net.expires = now - 86_400_000L; runBlocking { vm.expiry() }; see("Sua lista está vencida"); see("venceu em"); see("Já renovei"); vm.due = null
        app.net.expires = now + 60 * 86_400_000L; runBlocking { vm.expiry() }; assertNull(vm.due)
    }

    @Test fun `destaques andam sozinhos com o controle parado`() {
        launch(roam = true); see("Destaques"); until("foco") { focused().isNotEmpty() }; val a = focused()
        until("foco andou") { focused().let { it.isNotEmpty() && it != a } }
    }

    @Test fun `ficha e barra do canal sugerem parecidos`() {
        launch(); see("No ar agora")
        val (m, c) = runBlocking { val ids = vm.ids(); app.repo.dao.byCategory(ids, Kind.MOVIE, "Lançamentos", 1).single() to app.repo.dao.byCategory(ids, Kind.LIVE, "Esportes", 1).single() }
        val like = runBlocking { vm.similar(m) }; assertTrue(like.isNotEmpty() && like.none { it.id == m.id }); assertTrue(like.all { it.kind == Kind.MOVIE })
        val near = runBlocking { vm.similarChannels(c) }.map { it.first }; assertEquals(3, near.size); assertTrue(near.all { it.category == "Esportes" && it.id != c.id })
        ui.runOnIdle { vm.open(Screen.Details(m)) }; reach("Filmes parecidos"); shot("32-parecidos")
        ui.runOnIdle { vm.back(); vm.watch(c) }; until("cheia") { vm.fullscreen && focused().isEmpty() }
        key(Key.DirectionDown); waitFocus("Guia de TV"); see("Parecidos com este canal"); shot("33-canais-parecidos")
        key(Key.DirectionDown); key(Key.DirectionCenter); until("trocou") { vm.live.channel!!.id in near.map { it.id } }
    }

    @Test fun `pesquisa e configuracoes`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Search) }
        ui.onNode(hasSetTextAction()).performTextInput("espn"); see("Canais"); shot("13-pesquisa")
        ui.runOnIdle { vm.tab(Screen.Settings) }; see("Lista de teste"); shot("14-configuracoes")
        see("Canais: 12, filmes: 20, séries: 8"); ui.onNodeWithText("Lista de teste").performClick(); see("Usar esta lista"); shot("16-lista")
        ui.runOnIdle { vm.back(); vm.open(Screen.EditChannel(null)) }; see("Novo canal"); shot("15-canal-avulso")
    }
}
