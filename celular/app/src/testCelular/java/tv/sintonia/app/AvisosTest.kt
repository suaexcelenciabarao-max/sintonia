package tv.sintonia.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import java.util.Calendar

/** As notificações do celular, com o app fechado: o que chega, o que não repete e o que nunca aparece. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class AvisosTest : UiBase() {
    private val d get() = app.repo.dao
    private val min = 60_000L
    private val nm get() = app.getSystemService(NotificationManager::class.java)
    private fun lista() = nm.activeNotifications.filter { it.id == 3 }.associate { it.tag to it.notification }
    private fun Notification.titulo() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.texto() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private fun titulos() = lista().values.map { it.titulo() }
    private fun toque(n: Notification) = shadowOf(n.contentIntent).savedIntent.getStringExtra(Alerts.LINK).orEmpty()
    private fun despertador() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtTime }
    private fun tick(t: Long) = runBlocking { Alerts.tick(app, t) }
    private fun hoje(h: Int) = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private val t0 = System.currentTimeMillis()
    private val gostos get() = Tastes(app.prefs)

    @Before fun entra() { Alerts.front = false; app.repo; runBlocking { val id = app.repo.addXtream("Lista de teste", app.server.url("/").toString(), "a", "b"); app.repo.syncGuide(id) }; gostos.tip = false; gostos.teams = listOf("Flamengo", "Bahia") }

    @Test fun `com algo tocando o aviso chega sem som`() {
        val nm = app.getSystemService(android.app.NotificationManager::class.java); val som = org.robolectric.Shadows.shadowOf(app.getSystemService(android.media.AudioManager::class.java)); val alto = android.app.NotificationManager.IMPORTANCE_HIGH
        som.setIsMusicActive(false); assertEquals("t1", Reminders.channel(app, "t1", "Teste", alto))
        som.setIsMusicActive(true); assertEquals("t1_calado", Reminders.channel(app, "t1", "Teste", alto)); assertNull(nm.getNotificationChannel("t1_calado").sound); assertEquals(alto, nm.getNotificationChannel("t1_calado").importance)
        nm.createNotificationChannel(android.app.NotificationChannel("t2", "Desligado", android.app.NotificationManager.IMPORTANCE_NONE)); assertNull("respeita quem desligou", Reminders.channel(app, "t2", "Desligado", alto))
    }

    @Test fun `jogo que vai comecar chega uma vez, com o canal`() {
        // Na agenda de teste o Bahia x Vitória começa um minuto depois de agora.
        tick(t0); val n = lista().values.single(); assertEquals("Bahia x Vitória", n.titulo()); assertTrue(n.texto(), n.texto().startsWith("Começa às "))
        assertEquals(1, despertador().size); nm.cancelAll(); tick(t0 + 20_000); assertTrue(lista().isEmpty())
    }
    @Test fun `gol e fim de jogo chegam com o app fechado e trocam a mesma notificacao`() {
        gostos.teams = listOf("Flamengo"); gostos.goals = 1; tick(t0); assertTrue("${titulos()}", lista().isEmpty()); assertTrue(despertador().single() <= t0 + min + 1_000)
        app.net.goals = 1; tick(t0 + min); var n = lista().values.single(); assertEquals("Gol: Flamengo!", n.titulo()); assertTrue(n.texto(), "Flamengo 1 x 0 Palmeiras" in n.texto() && "SporTV" in n.texto())
        assertTrue(toque(n).isNotEmpty() && toque(n) != Alerts.SPORTS); nm.cancelAll(); tick(t0 + 2 * min); assertTrue("não repete", lista().isEmpty())
        app.net.goals = 2; tick(t0 + 3 * min); assertEquals(1, lista().size); app.net.done = true; tick(t0 + 4 * min)
        n = lista().values.single(); assertEquals("Fim de jogo: Flamengo 2 x 0 Palmeiras", n.titulo()); assertEquals(Alerts.SPORTS, toque(n)); nm.cancelAll(); tick(t0 + 5 * min); assertTrue(lista().isEmpty())
        assertTrue("sem jogo rolando, descansa", despertador().single() > t0 + 30 * min)
    }
    @Test fun `com o app aberto o gol fica so no cartao dele, e nao volta depois`() {
        gostos.teams = listOf("Flamengo"); gostos.goals = 1; tick(t0); Alerts.front = true; app.net.goals = 1; tick(t0 + min); assertTrue(lista().isEmpty()); Alerts.front = false; tick(t0 + 2 * min); assertTrue(lista().isEmpty())
    }
    @Test fun `celular desligado por horas nao despeja gol velho`() {
        gostos.teams = listOf("Flamengo"); gostos.goals = 1; tick(t0); app.net.goals = 3; tick(t0 + 60 * min); assertTrue("${titulos()}", lista().isEmpty())
    }
    @Test fun `cada chave desliga a sua parte e o infantil nao recebe nada`() {
        gostos.soon = false; tick(t0); assertTrue(lista().isEmpty()); app.net.goals = 1; gostos.goalsAway = false; tick(t0 + min); assertTrue(lista().isEmpty()); assertTrue(despertador().isEmpty())
        gostos.soon = true; gostos.goalsAway = true; gostos.goals = 0; tick(t0 + min); assertTrue(lista().isEmpty()); gostos.goals = 2; gostos.tip = true
        runBlocking { val p = d.addProfile(Profile(name = "Lia", kids = true)).toInt(); d.setWho(Who(profile = p, kids = true)) }; tick(t0 + min); assertTrue(lista().isEmpty()); assertTrue(despertador().isEmpty())
    }
    @Test fun `a dica vem uma vez por dia, alterna o tipo e nao repete`() {
        gostos.goals = 0; gostos.tip = true; val h = hoje(19); tick(h - 60 * min); assertTrue(lista().isEmpty()); assertEquals(h, despertador().single())
        val tipos = HashSet<String>(); val vistos = ArrayList<String>()
        for (k in 0..5) { val t = h + k * 24 * 60 * min; nm.cancelAll(); tick(t + 1_000); val n = lista()["dica"]!!; vistos += n.titulo(); tipos += n.titulo().substringBefore(":"); assertTrue(toque(n).count { it == '|' } == 3); nm.cancelAll(); tick(t + 5 * min); assertTrue("uma por dia", lista().isEmpty()) }
        assertEquals("$vistos", vistos.size, vistos.toSet().size); assertTrue("$tipos", tipos.containsAll(listOf("Dica de filme", "Dica de série")))
        // Fora da hora não chega atrasada no dia seguinte de manhã.
        nm.cancelAll(); tick(h + 6 * 24 * 60 * min + 5 * 60 * min); assertTrue(lista().isEmpty())
    }
    @Test fun `a dica de canal diz o que passa agora`() {
        val dia = (0..2).map { t0 + it * 24 * 60 * min }.first { ((it + java.util.TimeZone.getDefault().getOffset(it)) / (24 * 60 * min) % 3) == 0L }
        val x = runBlocking { Alerts.pick(app, dia) }; if (dia == t0) { assertTrue(x!!.title, x.title.startsWith("Dica de canal: ")); assertTrue(x.text, x.text.startsWith("Passando agora: ")) } else assertNotNull(x)
    }
    @Test fun `adulto e protegido nunca viram dica`() {
        runBlocking { val s = d.enabledIds()[0]; d.dropItems(s); d.addItems(listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES).map { Item(sourceId = s, kind = it, rid = "9$it", name = "Quente $it", title = "Quente $it", norm = "quente $it", category = "Adultos") } + Item(sourceId = s, kind = Kind.MOVIE, rid = "200", name = "Segredo", title = "Segredo", norm = "segredo", category = "Terror")) }
        val p = Parents(app.prefs); p.set("1234"); p.toggle(Kind.MOVIE, "Terror"); for (k in 0..2) assertNull(runBlocking { Alerts.pick(app, t0 + k * 24 * 60 * min) })
    }
    @Test fun `tocar no aviso abre o canal`() {
        launch(seed = false); see("Dia de jogo"); val c = runBlocking { d.byCategory(vm.ids(), Kind.LIVE, "Esportes", 9).first { it.name.startsWith("SporTV") } }
        ui.runOnIdle { scenario!!.onActivity { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, android.content.Intent(it.intent).putExtra(Alerts.LINK, HomeRows.link(c, false))) } }; until("canal") { vm.live.channel?.id == c.id }
    }
    @Test fun `as chaves dos avisos estao em Configuracoes`() {
        launch(seed = false); see("Dia de jogo"); ui.runOnIdle { vm.open(Screen.Settings) }; see("Avisos"); toca("Avisos"); see("NOTIFICAÇÕES NO CELULAR"); shot("c20-avisos")
        toca("Gols e resultados"); assertFalse(gostos.goalsAway); toca("Gols e resultados"); assertTrue(gostos.goalsAway); gostos.tip = true; ui.runOnIdle { vm.tasted() }; see("Hora da dica"); toca("Hora da dica"); assertEquals(21, gostos.tipHour); shot("c21-avisos-dica")
    }
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasAnyDescendant(hasText(t)))).onFirst().performClick(); ui.waitForIdle() }
}
