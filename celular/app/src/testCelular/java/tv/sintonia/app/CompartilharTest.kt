package tv.sintonia.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.*
import java.io.File

/** O botão Compartilhar: a imagem de cada assunto, com a logo, e para onde ela vai. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class CompartilharTest : UiBase() {
    private val d get() = app.repo.dao
    private fun um(kind: Int, cat: String? = null) = runBlocking { val ids = d.enabledIds(); d.categories(ids, kind).filter { cat == null || it.category == cat }.flatMap { d.byCategory(ids, kind, it.category, 99) }.first() }
    private fun canal(n: String) = runBlocking { val ids = d.enabledIds(); d.categories(ids, Kind.LIVE).flatMap { d.byCategory(ids, Kind.LIVE, it.category, 99) }.first { it.name.startsWith(n) } }
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasContentDescription(t) or hasAnyDescendant(hasText(t)))).onLast().performClick(); ui.waitForIdle() }
    private fun tem(t: String) = ui.onAllNodes(hasText(t) or hasContentDescription(t)).fetchSemanticsNodes().isNotEmpty()
    /** Desenha nos dois formatos, confere o tamanho e a logo no pé, e guarda para olhar. */
    private fun desenha(n: String, f: Flyer) { assertFalse("endereço do provedor", listOf(f.name, f.tag, f.title, f.facts, f.text, f.where).any { "http" in it || "127.0.0.1" in it || "localhost" in it })
        for (tall in listOf(true, false)) { val j = CoroutineScope(Dispatchers.Default).async { Press(app).draw(f, tall) }; until("desenho $n") { j.isCompleted }; val b = runBlocking { j.await() }
            assertEquals(1080, b.width); assertEquals(if (tall) 1920 else 1350, b.height); val h = b.height; val foot = if (tall) h - 250 else h - 96; var coral = 0; for (y in foot - 46 until foot + 46) for (x in 200 until 880) if (b.getPixel(x, y).let { Color.red(it) == 255 && Color.green(it) == 106 && Color.blue(it) == 77 }) coral++; assertTrue("logo em $n: $coral", coral > 4_000)
            File("build/shots").mkdirs(); File("build/shots/s-$n-${if (tall) "story" else "feed"}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    private fun folhas(): List<Flyer> { until("imagem pronta") { vm.sharing != null }; return vm.sharing!!.also { ui.runOnIdle { vm.sharing = null } } }

    @Test fun `filme, serie e episodio viram imagem`() { launch(quiet = true); see("No ar agora"); val m = um(Kind.MOVIE); val s = um(Kind.SERIES)
        ui.runOnIdle { vm.shareTitle(m) }; val a = folhas().single(); assertEquals("Dica de filme", a.tag); assertTrue(a.text.isNotEmpty()); assertNotNull(a.cover); desenha("filme", a); desenha("filme-sem-cena", a.copy(scene = null)); desenha("filme-sem-imagem", a.copy(scene = null, cover = null, title = "O Fabuloso Destino de um Título Muito Comprido Que Não Acaba Nunca"))
        ui.runOnIdle { vm.shareTitle(s, "T1 E3: Capítulo 3", true) }; val b = folhas().single(); assertEquals("Assistindo agora", b.tag); assertEquals("T1 E3: Capítulo 3", b.where); desenha("serie", b.copy(note = 8.1)) }
    @Test fun `canal leva o programa de agora e a programacao`() { launch(quiet = true); see("No ar agora"); val c = canal("Globo SP"); ui.runOnIdle { vm.shareChannel(c) }; val l = folhas(); assertEquals(listOf("Agora", "Programação"), l.map { it.name }); assertTrue(l[0].live); assertNotNull(l[0].part); assertTrue(l[1].rows.size > 3); assertTrue(l[1].rows.any { it.text == "Jornal Nacional" }); desenha("canal", l[0]); desenha("canal-sem-cena", l[0].copy(scene = null)); desenha("programacao", l[1])
        val n = canal("ESPN"); ui.runOnIdle { vm.shareChannel(n) }; assertTrue("o jogo do canal", folhas().any { it.game != null }) }
    @Test fun `jogo, agenda, tabela e corrida viram imagem`() { launch(quiet = true); see("No ar agora"); val t = System.currentTimeMillis(); val c = canal("SporTV"); val img = app.server.url("/img/logo-SBT.png").toString()
        fun jogo(live: Boolean, over: Boolean = false, a: String = "Flamengo", b: String = "Palmeiras") = Highlight("j$live$over$a", Topic.SPORT, "$a x $b", "Brasileirão", t, t + 7_200_000, emptyList(), c, game = Game("j$live$over$a", "Brasileirão", a, b, listOf(a), listOf(b), t, img, null, live, "x", if (live || over) "2" else "", if (live || over) "1" else "", "63'", over, "C4161C", "0B6B3A", stage = "Rodada 38", tv = listOf("Globo", "SporTV")))
        ui.runOnIdle { vm.shareMatch(jogo(true)) }; folhas().single().let { assertEquals("2 x 1", it.game!!.score); assertEquals("Ao vivo", it.tag); desenha("jogo-ao-vivo", it) }
        ui.runOnIdle { vm.shareMatch(jogo(false)) }; folhas().single().let { assertEquals("", it.game!!.score); assertTrue(it.where.isNotEmpty()); assertFalse("sem hoje", "hoje" in it.text.lowercase()); desenha("jogo-marcado", it) }
        ui.runOnIdle { vm.shareMatch(jogo(false, true)) }; folhas().single().let { assertEquals("Fim de jogo", it.tag); assertEquals("", it.where); desenha("jogo-fim", it) }
        ui.runOnIdle { vm.shareDay(listOf(jogo(true), jogo(false, a = "Bahia", b = "Vitória"), jogo(false, a = "Cruzeiro", b = "Red Bull Bragantino"), jogo(false, true, "Grêmio", "Juventude"))) }; folhas().single().let { assertEquals(4, it.rows.size); assertTrue("ao vivo antes, encerrado por último", it.rows.sortedBy { r -> r.rank }.let { r -> r.first().hot && r.last().text.startsWith("Grêmio") }); desenha("agenda", it) }
        ui.runOnIdle { vm.shareTable(Standing("Brasileirão", listOf(StandGroup("", listOf("P", "J"), (1..20).map { StandRow(it, "Time número $it", null, listOf("${80 - it * 2}", "38")) })))) }; folhas().single().let { assertEquals("78 pts", it.rows[0].tail); desenha("tabela", it) }
        ui.runOnIdle { vm.shareEvent(Highlight("r", Topic.SPORT, "GP de Interlagos", "Fórmula 1", t + 90_000_000, t + 97_000_000, listOf(app.server.url("/img/e-1.png").toString()), c)) }; folhas().single().let { assertFalse(it.live); desenha("corrida", it) } }

    @Test fun `botao na ficha abre a folha e manda a imagem`() { val pm = shadowOf(app.packageManager)
        for ((id, n) in listOf("com.whatsapp" to "WhatsApp", "com.instagram.android" to "Instagram")) pm.installPackage(android.content.pm.PackageInfo().apply { packageName = id; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = id; name = n; flags = android.content.pm.ApplicationInfo.FLAG_INSTALLED } }).also { pm.setApplicationIcon(id, android.graphics.drawable.ColorDrawable(if (n == "WhatsApp") 0xFF25D366.toInt() else 0xFFC13584.toInt())) }
        launch(quiet = true); see("No ar agora"); val m = um(Kind.MOVIE); ui.runOnIdle { vm.open(Screen.Details(m)) }; see("Baixar"); shot("c50-ficha"); toca("Compartilhar"); until("prévia") { tem("Prévia da imagem") }; see("WhatsApp"); see("Instagram"); shot("c51-folha"); toca("Feed e conversa"); until("feed") { tem("Prévia da imagem") }; shot("c52-folha-feed")
        // No Windows o Robolectric não entrega o endereço do arquivo a outro app; o envio em si foi conferido no simulador. Aqui, o arquivo.
        toca("WhatsApp"); until("criou o arquivo") { File(app.cacheDir, "partilha").listFiles().orEmpty().any { it.length() > 10_000 } && (vm.sharing == null || vm.message != null) }; val b = android.graphics.BitmapFactory.decodeFile(File(app.cacheDir, "partilha").listFiles()!!.single().path); assertEquals(1350, b.height); assertEquals(1080, b.width) }
    @Test fun `instagram abre no story ou no feed, e sem as portas ele mesmo pergunta`() { app.repo; val i = Intent(Intent.ACTION_SEND).setType("image/jpeg"); assertEquals("com.instagram.android", instagram(app, i, true).`package`); val pm = shadowOf(app.packageManager)
        fun porta(n: String) = pm.addResolveInfoForIntent(Intent(i).setPackage("com.instagram.android"), android.content.pm.ResolveInfo().apply { activityInfo = android.content.pm.ActivityInfo().apply { packageName = "com.instagram.android"; name = n; applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.instagram.android" } } })
        porta("com.instagram.direct.share.handler.DirectShareHandlerActivity"); porta("com.instagram.share.handleractivity.StoryShareHandlerActivity"); porta("com.instagram.share.handleractivity.ShareHandlerActivity")
        assertTrue(instagram(app, i, true).component!!.className.endsWith(".StoryShareHandlerActivity")); assertTrue(instagram(app, i, false).component!!.className.endsWith(".ShareHandlerActivity")) }
    @Test fun `infantil, adulto e protegido nao compartilham`() { app.repo; app.net.kids = true; launch(quiet = true); see("No ar agora"); val m = um(Kind.MOVIE); assertTrue(vm.shares(m)); assertFalse("adulto", vm.shares(m.copy(category = "XXX Adultos"))); assertFalse(vm.shares(null))
        vm.parents.set("1234"); var p: Profile? = null; ui.runOnIdle { vm.saveProfile(Profile(name = "Lia", color = 3, icon = "pata", kids = true)) { p = it } }; until("perfil") { p != null }; ui.runOnIdle { vm.enter(p!!) }; see("Oi, Lia!"); assertFalse(vm.shares(m)); ui.runOnIdle { vm.shareTitle(m) }; Thread.sleep(200); ui.waitForIdle(); assertNull(vm.sharing) }

    @Test fun `o desenho de baixar se mexe`() { launch(quiet = true); see("No ar agora"); val m = um(Kind.MOVIE); ui.runOnIdle { vm.open(Screen.Details(m)) }; see("Baixar"); val s = Saved(m.sourceId, Kind.MOVIE, m.rid, title = m.title, category = m.category, ref = m.rid, ext = "mp4")
        ui.mainClock.autoAdvance = false; val f = Downloads::class.java.getDeclaredMethod("setList", List::class.java).apply { isAccessible = true }; ui.runOnUiThread { f.invoke(Downloads, listOf(s.copy(state = Saved.ON, bytes = 420_000_000, total = 1_000_000_000))) }
        fun foto(n: String): Bitmap { ui.onRoot().captureRoboImage("build/shots/$n.png"); return android.graphics.BitmapFactory.decodeFile("build/shots/$n.png") }
        ui.mainClock.advanceTimeBy(1_500); see("42%"); see("420 MB de"); val a = foto("c53-baixando"); ui.mainClock.advanceTimeBy(300); val b = foto("c54-baixando"); assertFalse("a seta anda", a.sameAs(b))
        ui.runOnUiThread { f.invoke(Downloads, emptyList<Saved>()) }; ui.mainClock.autoAdvance = true }
    @Test fun `velocidade e tempo que falta`() { val s = Saved(1, Kind.MOVIE, "a", title = "A", category = "c", ref = "a", ext = "mp4", state = Saved.ON, bytes = 100_000_000, total = 1_000_000_000); assertEquals("", pace(s, 0)); assertEquals("3,0 MB/s, faltam 5 min", pace(s, 3_000_000)); assertEquals("500 KB/s, falta 1 min", pace(s.copy(total = 145_000_000), 500_000)); assertEquals("", pace(s.copy(state = Saved.PAUSED), 3_000_000)) }
}
