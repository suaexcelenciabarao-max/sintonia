package tv.sintonia.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import tv.sintonia.app.data.*

class NovidadesTest : UiBase() {
    private fun alarms() = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
    private fun click(t: String) = ui.onAllNodesWithText(t, substring = true, useUnmergedTree = true).onFirst().performClick()

    @Test fun `jogo futuro vira lembrete, aparece por cima e pode ser cancelado`() {
        launch(); see("Destaques"); until("destaques") { vm.highlights.any { it.title == "Bulls x Jazz" } }
        val h = vm.highlights.first { it.title == "Bulls x Jazz" }
        waitFocus("Hawks x Pistons"); walk("Bulls x Jazz"); key(Key.DirectionCenter); until("página do jogo") { vm.stack.last() is Screen.Match }; waitFocus("Me avisar"); shot("31-jogo"); key(Key.DirectionCenter); see("Me avisar 5 minutos antes"); click("Me avisar 5 minutos antes")
        until("lembrete salvo") { vm.reminders.value.size == 1 && alarms().size == 1 }
        assertEquals(h.start - Reminders.LEAD, alarms().single().triggerAtTime)
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setData(Uri.fromParts(Reminders.KEY, h.key, null)))
        var started: Intent? = null
        until("aviso na tela") { started = shadowOf(app).nextStartedActivity ?: started; started?.component?.className == AlertActivity::class.java.name }
        assertEquals(1, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
        vm.forget(h.key); until("lembrete cancelado") { vm.reminders.value.isEmpty() && alarms().isEmpty() }
    }

    @Test fun `aviso com outro aplicativo na frente nao abre tela e chega calado`() {
        launch(); see("No ar agora"); org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        try { Reminders.front = false; val s = shadowOf(app); while (s.nextStartedActivity != null) { }
            shadowOf(app.getSystemService(android.media.AudioManager::class.java)).setIsMusicActive(true)
            val nm = app.getSystemService(NotificationManager::class.java)
            ui.runOnIdle { Reminders.ring(app, Reminder("gol1", "Gol: Flamengo!", "Flamengo 1 x 0 Vasco", System.currentTimeMillis(), 1, "1", "Globo", false)) }
            until("cartão por cima") { Cover.key == "gol1" }; assertNull("abrir tela pausaria o outro aplicativo", s.nextStartedActivity)
            val n = nm.activeNotifications.single().notification; assertEquals("lembretes_calado", n.channelId); assertNull(nm.getNotificationChannel(n.channelId).sound)
            ui.runOnIdle { Cover.hide(app) }; until("cartão some") { Cover.key.isEmpty() }
            // Quem pediu para trocar de canal sozinho continua sendo atendido.
            ui.runOnIdle { Reminders.ring(app, Reminder("a", "Jogo", "NBA", System.currentTimeMillis(), 1, "1", "Globo", true)) }; assertEquals(AlertActivity::class.java.name, s.nextStartedActivity?.also { assertTrue("sem encolher o canal", it.flags and Intent.FLAG_ACTIVITY_NO_USER_ACTION != 0) }?.component?.className)
        } finally { Reminders.front = true } }

    @Test fun `aviso aceito abre o canal e o lembrete some`() {
        launch(); see("No ar agora")
        val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 1).single() }
        runBlocking { app.repo.dao.remind(Reminder("x", "Jogo", "NBA", System.currentTimeMillis(), c.sourceId, c.rid, c.name, true)) }
        vm.openReminder("x"); until("canal") { vm.live.channel?.id == c.id && vm.fullscreen }
        assertNull(runBlocking { app.repo.dao.reminder("x") })
    }

    @Test fun `player tem controles, legenda, audio, velocidade e resumo na pausa`() {
        launch(); see("No ar agora")
        val s = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.SERIES, "Séries nacionais", 4).last() }
        val eps = runBlocking { app.repo.episodes(s) }
        ui.runOnIdle { vm.playEpisode(s, eps, eps[0], 0) }; until("player") { vm.stack.last() is Screen.Play }; until("vazio") { focused().isEmpty() }
        key(Key.DirectionUp); waitFocus("Pausar"); shot("20-player")
        key(Key.DirectionCenter); waitFocus("Continuar"); see("Você está assistindo"); shot("21-pausa-controles")
        until("pausa sem controles") { focused().isEmpty() || run { ui.mainClock.advanceTimeBy(1000); false } }; see("Você está assistindo"); shot("21-pausa")
        // Pausa longa: vitrine; Voltar traz a pausa de novo, sem sair do filme.
        ui.runOnIdle { vm.showcaseAfter = 300 }; ui.waitForIdle(); ui.mainClock.autoAdvance = false; key(Key.DirectionUp); see("Voltar: retomar"); until("botão") { ui.onAllNodesWithText("Conferir").fetchSemanticsNodes().isNotEmpty() || ui.onAllNodesWithText("Assistir agora").fetchSemanticsNodes().isNotEmpty() }; ui.onAllNodes(isRoot()).onFirst().captureRoboImage("build/shots/34-vitrine.png")
        vm.showcaseAfter = 180_000; scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; until("sem vitrine") { ui.onAllNodesWithText("Voltar: retomar", substring = true).fetchSemanticsNodes().isEmpty() }; ui.mainClock.autoAdvance = true; assertTrue(vm.stack.last() is Screen.Play)
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; until("controles fechados") { focused().isEmpty() }
        key(Key.DirectionUp); waitFocus("Continuar"); walk("Legendas"); key(Key.DirectionCenter); see("Tamanho"); shot("28-legendas")
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; waitFocus("Legendas"); key(Key.DirectionRight); waitFocus("Áudio"); key(Key.DirectionCenter); see("Atraso do áudio"); see("Amplificação"); shot("29-audio")
    }

    @Test fun `favoritos e historico aparecem na minha lista e podem ser limpos`() {
        launch(); see("No ar agora")
        val (c, m) = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 1).single() to app.repo.dao.byCategory(vm.ids(), Kind.MOVIE, "Lançamentos", 1).single() }
        ui.runOnIdle { vm.toggleFavorite(c); vm.toggleFavorite(m); vm.see(m, "") }
        runBlocking { app.repo.saveProgress(Progress(m.sourceId, "m:${m.rid}", m.kind, m.rid, 0, 0, 60_000, 600_000, 1)) }
        ui.runOnIdle { vm.tab(Screen.Mine) }; see("Canais favoritos"); see("Filmes favoritos"); shot("22-minha-lista")
        until("histórico") { runBlocking { app.repo.seen(vm.ids()) }.size == 1 }
        // Um OK só pergunta: apagar por engano não tem volta.
        reach("Limpar histórico"); click("Limpar histórico"); see("Aperte OK de novo para apagar"); assertEquals(1, runBlocking { app.repo.seen(vm.ids()) }.size)
        click("Aperte OK de novo para apagar"); until("limpo") { runBlocking { app.repo.seen(vm.ids()).isEmpty() && app.repo.dao.progress(vm.ids()).isEmpty() } }
        assertTrue(runBlocking { app.repo.dao.isFavorite(m.sourceId, m.kind, m.rid) })
    }

    @Test fun `esportes, guia por cima da tela cheia, janelinha e multitela`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Jogos de hoje"); see("Hawks"); reach("Canais de esporte"); shot("23-esportes"); reach("Classificação"); shot("23b-classificacao")
        click("NBA · "); see("Conferência Leste"); shot("24-tabela")
        val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 1).single() }
        val other = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Abertos", 1).single() }
        ui.runOnIdle { vm.see(other, ""); vm.watch(c) }; until("cheia") { vm.fullscreen && focused().isEmpty() }
        key(Key.DirectionCenter); waitFocus("restantes"); shot("25-guia-sobre")
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; until("sem guia") { focused().isEmpty() }
        key(Key.DirectionDown); waitFocus("Guia de TV"); shot("30-barra"); walk("Multitela"); walk("Limpar")
        walk("Janelinha", Key.DirectionLeft); key(Key.DirectionCenter); until("mini") { vm.mini && vm.stack.last() == Screen.Home }; assertEquals(c.id, vm.live.channel?.id); shot("26-janelinha")
        ui.runOnIdle { vm.open(Screen.Multi) }; see("Adicionar canal"); assertFalse(vm.mini); shot("27-multitela")
    }
}
