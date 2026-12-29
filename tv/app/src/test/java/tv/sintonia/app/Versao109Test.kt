package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import java.net.InetAddress

@OptIn(ExperimentalTestApi::class)
class Versao109Test : UiBase() {
    @After fun solta() { Phone.forced = null; Recorder.active.clear() }
    private fun top() = ui.onAllNodes(isRoot()).onLast()
    private fun dkey(k: Key) { top().performKeyInput { pressKey(k) }; ui.waitForIdle() }
    private fun waitDialog(t: String) = until("foco no quadro em '$t'") { t in focused() }
    private fun dshot(n: String) { ui.waitForIdle(); top().captureRoboImage("build/shots/$n.png") }
    private fun canal(rid: String) = runBlocking { app.repo.dao.item(vm.ids()[0], Kind.LIVE, rid)!! }
    private fun tick() = org.robolectric.shadows.ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS)
    private fun onAir(): Item { app.repo; app.net.tv = true; Phone.forced = InetAddress.getLoopbackAddress(); launch(quiet = true); see("Destaques"); val c = canal("100")
        app.getExternalFilesDirs("gravacoes").forEach { org.robolectric.shadows.ShadowEnvironment.setExternalStorageState(it, android.os.Environment.MEDIA_MOUNTED) }
        ui.runOnIdle { vm.watch(c) }; until("tela cheia") { vm.fullscreen && vm.live.channel?.id == c.id }; return c }

    @Test fun `gravar trecho termina no OK e ja vai para o celular`() {
        onAir(); key(Key.MediaRecord); see("Gravar trecho e enviar para o celular"); see("Ver gravações anteriores"); see("4 horas"); see("Cancelar"); dshot("170-menu-gravar"); dkey(Key.DirectionCenter)
        until("começou") { vm.snip != null }; val id = vm.snip!!; val r = runBlocking { app.repo.dao.recording(id)!! }; assertEquals(Recorder.SNIP, r.stop - r.start)
        val s = org.robolectric.Robolectric.buildService(RecordService::class.java, android.content.Intent().putExtra(Recorder.KEY, id)); ui.runOnIdle { s.create().startCommand(0, 1) }
        until("gravando") { (Recorder.active[id]?.tape?.size ?: 0) > 1_600_000 }; see("OK termina e envia"); shot("171-gravando-trecho")
        key(Key.DirectionCenter); until("pronto") { tick(); vm.snipped?.id == id || "Minha lista, Gravações" in vm.message.orEmpty() }
        assertNull(vm.snip); assertEquals(Rec.DONE, runBlocking { app.repo.dao.recording(id)!! }.state); assertTrue("o canal continua", vm.live.channel != null && vm.fullscreen)
    }
    @Test fun `parar e guardar desiste do codigo`() {
        val c = onAir(); ui.runOnIdle { vm.record(c, "Jogo", "", System.currentTimeMillis(), System.currentTimeMillis() + Recorder.SNIP, true) }; until("começou") { vm.snip != null }; val id = vm.snip!!
        ui.runOnIdle { vm.endSnip(id) }; assertTrue("cedo demais", "Espere" in vm.message.orEmpty()); assertEquals(id, vm.snip)
        ui.runOnIdle { vm.stopRecording(runBlocking { app.repo.dao.recording(id)!! }) }; until("desistiu") { vm.snip == null }; tick(); assertNull(vm.snipped)
    }
    @Test fun `ve gravacoes anteriores sem sair do canal`() {
        val c = onAir(); val t = System.currentTimeMillis(); val f = java.io.File(app.cacheDir, "a.ts").apply { writeBytes(ByteArray(1000)) }
        ui.runOnIdle { vm.recBook = true }; see("Você ainda não gravou nada"); ui.runOnIdle { vm.recBook = false }
        runBlocking { listOf("Jogo antigo" to 86_400_000L, "Jogo de ontem" to 3_600_000L).forEach { (n, d) -> app.repo.dao.saveRecording(Recording(sourceId = c.sourceId, rid = c.rid, channel = c.name, title = n, start = t - d, stop = t - d + 60_000, state = Rec.DONE, file = f.path, bytes = 90_000_000)) } }
        until("salvas") { vm.recordings.value.size == 2 }; key(Key.MediaRecord); waitDialog("Gravar trecho e enviar para o celular"); dkey(Key.DirectionDown); waitDialog("Ver gravações anteriores"); dkey(Key.DirectionCenter)
        waitDialog("Jogo de ontem"); see("Jogo antigo"); dshot("172-gravacoes-no-canal"); dkey(Key.DirectionCenter); see("Enviar para o celular"); assertEquals("Jogo de ontem", vm.recAsk?.title); assertEquals(c.id, vm.live.channel?.id)
        val r = vm.recAsk!!; ui.runOnIdle { vm.recAsk = null; vm.sendRecording(r) }; until("escolhe") { vm.sending != null }; ui.runOnIdle { vm.endSend() }; until("o canal volta") { vm.live.channel?.id == c.id && vm.fullscreen }
    }
    @Test fun `gravacao marcada pelo guia e cancelada no mesmo lugar`() {
        val c = onAir(); fun programa() { key(Key.DirectionCenter); waitFocus("Sessão da Noite"); key(Key.DirectionRight); waitFocus("Jornal Nacional") }
        programa(); key(Key.DirectionCenter); waitDialog("Me avisar 5 minutos antes"); see("Gravar")
        while ("Gravar" !in focused()) dkey(Key.DirectionDown); dkey(Key.DirectionCenter); until("marcada") { vm.recordings.value.singleOrNull()?.state == Rec.WAIT }; programa(); see("Vai gravar"); shot("173-guia-vai-gravar")
        val r = vm.recordings.value.single(); val mid = (r.start + r.stop) / 2; assertEquals(r.id, vm.taping(c, r.start, r.stop - Recorder.TAIL)?.id); assertNull("o vizinho não conta", vm.taping(c, r.stop - Recorder.TAIL, r.stop + 3_600_000)); assertTrue(mid > r.start)
        key(Key.DirectionCenter); waitDialog("Cancelar a gravação"); see("Marcado para gravar"); dshot("174-cancelar-gravacao"); dkey(Key.DirectionCenter); until("cancelada") { vm.recordings.value.isEmpty() }
        assertEquals("Gravação cancelada.", vm.message); programa(); key(Key.DirectionCenter); waitDialog("Me avisar 5 minutos antes")
    }
}
