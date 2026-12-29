package tv.sintonia.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*

/** O widget da tela inicial: o que mostra, o que esconde e para onde cada toque leva. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class WidgetTest : UiBase() {
    private val d get() = app.repo.dao
    private fun ids() = runBlocking { d.enabledIds() }
    private fun canal(n: String) = runBlocking { d.categories(ids(), Kind.LIVE).flatMap { d.byCategory(ids(), Kind.LIVE, it.category, 99) }.first { it.name.startsWith(n) } }
    private fun load() = runBlocking { HomeBoard.load(app) }
    private fun desenha(x: HomeBoard.Data, w: Int, h: Int, nome: String): View { val v = runBlocking { HomeBoard.view(app, x, w, h, false) }.apply(app, FrameLayout(app)); val k = app.resources.displayMetrics.density
        v.measure(View.MeasureSpec.makeMeasureSpec((w * k).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * k).toInt(), View.MeasureSpec.EXACTLY)); v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        // À mão: a captura pronta abre outra tela por baixo e o teste nunca fecha.
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888); v.draw(android.graphics.Canvas(b)); java.io.File("build/shots").mkdirs(); java.io.File("build/shots/$nome.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; return v }
    private fun textos(v: View): List<String> = if (v.visibility != View.VISIBLE) emptyList() else if (v is TextView) listOf(v.text.toString()) else if (v is ViewGroup) (0 until v.childCount).flatMap { textos(v.getChildAt(it)) } else emptyList()
    /** toca e devolve o destino pedido ao app */
    private fun destino(v: View): String { shadowOf(app).clearNextStartedActivities(); assertTrue(v.performClick()); return shadowOf(app).nextStartedActivity.getStringExtra(HomeBoard.LINK).orEmpty() }
    private fun prepara() { launch(); see("No ar agora"); val l = listOf("ESPN", "SBT", "Globo").map(::canal); ui.runOnIdle { l.forEach { vm.toggleFavorite(it) } }; until("favoritos") { runBlocking { d.favorites(ids(), Kind.LIVE).size == 3 } } }
    private fun meio(n: String, kind: Int = Kind.MOVIE): Item = runBlocking { val i = d.search(ids(), kind, Titles.norm(n), 5).first()
        d.saveProgress(if (kind == Kind.MOVIE) Progress(i.sourceId, "m:${i.rid}", kind, i.rid, position = 40 * 60_000, duration = 110 * 60_000, at = 5) else Progress(i.sourceId, "e:${i.rid}:1:3", kind, i.rid, 1, 3, 20 * 60_000, 45 * 60_000, 9)); i }
    private fun poe() { val m = AppWidgetManager.getInstance(app); shadowOf(m).createWidget(HomeWidget::class.java, R.layout.w_board); shadowOf(m).bindAppWidgetId(1, ComponentName(app, HomeWidget::class.java)) }

    @Test fun `as tres partes aparecem e cada toque leva ao lugar certo`() {
        prepara(); val f = meio("Maré Alta"); meio("Cidade 9", Kind.SERIES); Tastes(app.prefs).teams = listOf("Flamengo"); app.net.goals = 2; poe(); runBlocking { HomeBoard.draw(app) }
        val x = load(); assertEquals("Flamengo", x.game!!.g.home); assertTrue(x.game!!.mine); assertEquals("2", x.game!!.g.homeScore); assertTrue(x.game!!.channel!!.name.startsWith("SporTV")); assertEquals(3, x.rows.size); assertTrue(x.rows.all { it.now != null }); assertEquals(2, x.going.size)
        val v = desenha(x, 340, 420, "w01-inteiro"); val t = textos(v); listOf("2 x 0", "Meus canais agora", "ESPN", "Continuar assistindo", "Maré Alta", "T1 E3 · faltam 25 min", "falta 1 h 10").forEach { s -> assertTrue("$s em $t", s in t) }
        assertEquals(HomeBoard.SPORTS, destino(v.findViewById(R.id.w_game))); assertEquals(HomeRows.link(x.game!!.channel!!, false), destino(v.findViewById(R.id.w_watch))); assertEquals("", destino(v))
        val linhas = v.findViewById<ViewGroup>(R.id.w_rows); assertEquals(HomeRows.link(x.rows[0].item, false), destino(linhas.getChildAt(0))); assertEquals(HomeRows.link(x.rows[1].item, false), destino(linhas.getChildAt(1)))
        val g = v.findViewById<ViewGroup>(R.id.w_going); val alvos = (0 until g.childCount).map { g.getChildAt(it) }.filter { it.id == R.id.w_film }.map { destino(it) }; assertTrue("$alvos", HomeRows.link(f, true) in alvos)
        desenha(x, 340, 200, "w02-baixo"); desenha(x, 200, 380, "w03-estreito"); desenha(x, 180, 110, "w04-minimo"); desenha(x, 380, 560, "w05-alto")
    }
    private fun jogo(liga: String, a: String, b: String, fama: Int, caminho: String = Agenda.PATH) = Game("$a$b", liga, a, b, listOf(a), listOf(b), System.currentTimeMillis() + 3_600_000, null, null, false, caminho, fame = fama)
    @Test fun `o jogo do dia e o mais importante`() { app.repo; val t = Tastes(app.prefs)
        val united = jogo("Premier League", "Manchester United", "Nottingham Forest", 94); val nba = jogo("NBA", "Los Angeles Lakers", "Philadelphia 76ers", 68); val sobra = jogo("5ª Divisão Inglesa", "Woking", "Yeovil", 25)
        assertEquals(united, t.best(listOf(sobra, nba, united))); assertEquals("liga pequena não passa na frente da NBA", nba, t.best(listOf(sobra, nba))); assertTrue(t.size(united) >= 95); assertTrue("à noite o de amanhã ganha", t.size(united) > t.size(nba)); assertTrue(t.size(sobra) < 95)
        t.teams = listOf("Woking"); assertEquals("o time da pessoa vem primeiro", sobra, t.best(listOf(sobra, nba, united))) }
    @Test fun `placar da NBA e centralizado`() { prepara(); val x = load(); val g = jogo("NBA", "Los Angeles Clippers", "Memphis Grizzlies", 60).copy(homeNames = listOf("Los Angeles Clippers", "Clippers"), awayNames = listOf("Memphis Grizzlies", "Grizzlies"), live = true, homeScore = "104", awayScore = "126", clock = "4º 03:18")
        for ((w, h, n) in listOf(Triple(340, 420, "w10-nba"), Triple(340, 200, "w11-nba-baixo"), Triple(200, 380, "w12-nba-estreito"))) { val v = desenha(x.copy(game = HomeBoard.Duel(g, canal("ESPN"), false)), w, h, n); val s = v.findViewById<View>(R.id.w_score); val p = IntArray(2); s.getLocationInWindow(p); var l = 0; var e: View = s; while (e !== v) { l += e.left; e = e.parent as View }; assertEquals("no meio em $n", v.width / 2f, l + s.width / 2f, 2f) } }
    @Test fun `os toques abrem o canal, o filme no ponto e os esportes`() {
        prepara(); val f = meio("Maré Alta"); val c = canal("SBT")
        fun vai(l: String) = ui.runOnIdle { scenario!!.onActivity { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, Intent(it.intent).putExtra(HomeBoard.LINK, l)) } }
        vai(HomeRows.link(c, false)); until("canal") { vm.fullscreen && vm.live.channel?.id == c.id }; vai(HomeBoard.SPORTS); until("esportes") { vm.stack.last() == Screen.Sports }
        vai(HomeRows.link(f, true)); until("filme") { (vm.stack.last() as? Screen.Play)?.let { it.item.id == f.id && it.from == 40 * 60_000L } == true }
    }
    @Test fun `adulto, protegido e infantil nao vazam para a tela inicial`() {
        prepara(); val f = meio("Maré Alta"); val s = d.let { ids()[0] }
        val quente = runBlocking { d.addItems(listOf(Item(sourceId = s, kind = Kind.LIVE, rid = "999", name = "Canal Quente", title = "Canal Quente", norm = "canal quente", category = "Adultos"))); d.item(s, Kind.LIVE, "999")!! }
        runBlocking { d.favorite(Favorite(s, Kind.LIVE, "999", 99)) }; assertFalse(load().rows.any { it.item.rid == quente.rid })
        // Categoria com PIN some, mesmo com o PIN digitado há pouco no app aberto.
        val e = canal("ESPN"); ui.runOnIdle { vm.parents.set("1234"); vm.parents.toggle(Kind.LIVE, e.category); vm.parents.toggle(Kind.MOVIE, f.category) }; load().let { x -> assertFalse(x.rows.any { it.item.category == e.category }); assertTrue(x.rows.isNotEmpty()); assertTrue(x.going.isEmpty()) }
        runBlocking { val p = d.addProfile(Profile(name = "Lia", kids = true)).toInt(); d.setWho(Who(profile = p, kids = true)); d.favorite(Favorite(s, Kind.LIVE, canal2("SBT"), 1)) }
        load().let { x -> assertNull(x.game); assertTrue(x.rows.isEmpty()); assertTrue(x.going.isEmpty()); desenha(x, 340, 380, "w06-infantil") }
        runBlocking { val p = d.addProfile(Profile(name = "Ana", locked = true)).toInt(); d.setWho(Who(profile = p, kids = false)) }; load().let { x -> assertTrue(x.note, "PIN" in x.note); assertTrue(x.rows.isEmpty()) }
    }
    private fun canal2(n: String) = runBlocking { d.search(ids(), Kind.LIVE, Titles.norm(n), 1).firstOrNull()?.rid ?: "101" }
    @Test fun `sem lista e sem favoritos explica o que fazer`() {
        app.repo; load().let { x -> assertTrue("lista" in x.note); desenha(x, 340, 300, "w07-sem-lista") }
        launch(); see("No ar agora"); load().let { x -> assertTrue(x.note, "Favorite um canal" in x.note); desenha(x, 340, 300, "w08-sem-favoritos") }
    }
    @Test @Config(sdk = [35]) fun `no Android novo a lista rola com todos os favoritos`() {
        app.repo; val id = runBlocking { app.repo.addXtream("Lista de teste", app.server.url("/").toString(), "a", "b").also { app.repo.syncGuide(it) } }; val l = runBlocking { d.categories(listOf(id), Kind.LIVE).flatMap { d.byCategory(listOf(id), Kind.LIVE, it.category, 99) } }.take(9); runBlocking { l.forEachIndexed { n, i -> d.favorite(Favorite(i.sourceId, i.kind, i.rid, 100L - n)) } }
        val v = runBlocking { HomeBoard.view(app, HomeBoard.load(app), 340, 420) }.apply(app, FrameLayout(app)); /* quem enche a lista é a tela inicial do Android; aqui só se confere que ela é a usada */ assertEquals(9, load().rows.size); assertEquals(View.VISIBLE, v.findViewById<View>(R.id.w_list).visibility); assertEquals(View.GONE, v.findViewById<View>(R.id.w_rows).visibility)
    }
    @Test fun `trocar de time troca o jogo e a proxima conferida acompanha a hora`() {
        prepara(); poe(); Tastes(app.prefs).teams = listOf("Flamengo"); runBlocking { HomeBoard.draw(app) }; assertEquals("Flamengo", load().game!!.g.home)
        Tastes(app.prefs).teams = listOf("Cruzeiro"); assertNotEquals("o antigo não serve", "Flamengo", load().game?.g?.home); runBlocking { HomeBoard.draw(app) }; val x = load(); assertEquals("Cruzeiro", x.game!!.g.home); desenha(x, 340, 420, "w09-amanha")
        val t = System.currentTimeMillis(); assertTrue(HomeBoard.next(x, t) in t + 60_000..t + 30 * 60_000)
        val vivo = x.copy(game = x.game!!.copy(g = x.game!!.g.copy(start = t - 600_000, live = true))); assertTrue("placar em dois minutos", HomeBoard.next(vivo, t) <= t + 90_000)
        Tastes(app.prefs).teams = emptyList(); runBlocking { HomeBoard.draw(app) }; assertFalse("jogo do dia", load().game!!.mine)
    }
}
