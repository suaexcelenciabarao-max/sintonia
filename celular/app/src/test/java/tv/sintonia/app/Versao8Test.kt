package tv.sintonia.app

import android.content.Context
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import java.net.InetAddress

/** Regras do modo leve, sem tela. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [28], application = android.app.Application::class)
class LiteTest {
    private var t = 1_000_000L
    private val prefs get() = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("lite", 0)
    private val meter = Meter { t }; private fun lite() = Lite(prefs, meter) { t }
    /** [s] segundos de imagens a [mega] por segundo, sem parar */
    private fun images(s: Int, mega: Int, kind: Meter.Kind = Meter.Kind.TRUSTED) = repeat(s) { meter.enter(kind); t += 999; meter.leave(kind, mega * 125_000L); t += 1 }

    @Test fun `so liga com um minuto inteiro abaixo de dez mega e volta depois de minutos bons`() {
        val l = lite(); images(6, 4); assertNull("uma medida ruim não basta", l.tick()); assertFalse(l.on); images(30, 4); assertNull(l.tick()); images(35, 4); assertTrue("Volta sozinho" in l.tick()!!); assertTrue(l.on); assertTrue(l.lean); assertEquals(4, l.speed); assertNull(l.tick())
        images(30, 40); assertNull(l.tick()); assertTrue("ainda é cedo", l.on)
        repeat(6) { t += 60_000; images(2, 40); l.tick() }; assertFalse(l.on)
    }
    @Test fun `entre dez e quinze fica como esta`() {
        val a = lite(); images(8, 12); a.tick(); assertFalse(a.on)
        val b = lite(); t += 200_000; images(8, 7); b.tick(); images(62, 7); b.tick(); assertTrue(b.on); assertFalse("7 mega aguenta HD", b.lean); repeat(8) { t += 60_000; images(2, 12); b.tick() }; assertTrue("12 mega não basta para voltar", b.on)
    }
    @Test fun `provedor lento e canal leve nao contam como internet lenta`() {
        val l = lite(); images(30, 2, Meter.Kind.BURST); repeat(60) { meter.enter(Meter.Kind.FLOW); t += 1_000; meter.leave(Meter.Kind.FLOW, 500_000) }; l.tick(); assertFalse(l.on)
    }
    @Test fun `tres paradas em cinco minutos ligam e uma por hora nao`() {
        val l = lite(); assertNull(l.stall()); t += 3_600_000; assertNull(l.stall()); assertFalse(l.on); t += 60_000; assertNull(l.stall()); assertFalse(l.on); assertTrue(l.choking); t += 60_000; assertNotNull(l.stall()); assertTrue(l.on); assertTrue(l.lean); assertTrue(l.choking)
    }
    @Test fun `escolha da pessoa vale mais`() {
        val l = lite(); l.mode = Lite.Mode.FULL; images(8, 2); assertNull(l.tick()); repeat(4) { l.stall() }; assertFalse(l.on); assertFalse(l.choking)
        l.mode = Lite.Mode.LIGHT; assertTrue(l.on); assertEquals(Lite.Mode.LIGHT, lite().mode)
    }
    /** [n] quadros de [ms] cada, com o relógio andando junto */
    private fun frames(l: Lite, n: Int, ms: Long): String? { var said: String? = null; repeat(n) { t += ms; l.frame(ms)?.let { said = it } }; return said }
    @Test fun `aparelho pesado e excecao e o modo leve volta atras sozinho`() {
        t = 60_000; val boot = lite(); assertNull("a TV acabou de ligar", frames(boot, 3_000, 80)); assertFalse(boot.on)
        t = 5_000_000; val l = lite(); assertNull("o app acabou de abrir", frames(l, 1_200, 80)); t += 120_000
        assertNull("um aperto passageiro", frames(l, 450, 80)); frames(l, 180, 10); assertFalse(l.on)
        assertNotNull(frames(l, 1_200, 80)); assertTrue(l.on); assertEquals(Lite.Why.DEVICE, l.why)
        t += 60_000; assertNull(l.tick()); assertTrue(l.on); t += 5 * 60_000; assertNotNull(l.tick()); assertFalse("volta sem fechar o app", l.on)
    }
    @Test fun `versao mais leve do canal`() {
        fun c(id: Long, n: String) = Item(id = id, sourceId = 1, kind = Kind.LIVE, rid = "$id", name = n, title = n, norm = Titles.norm(n), category = "x")
        val all = listOf(c(1, "ESPN 4K"), c(2, "ESPN FHD"), c(3, "ESPN HD"), c(4, "ESPN SD"), c(5, "ESPN 2 SD"))
        assertEquals("ESPN HD", Rescue.lighter(all[0], all)!!.name); assertEquals("ESPN HD", Rescue.lighter(all[1], all)!!.name); assertEquals("ESPN SD", Rescue.lighter(all[2], all)!!.name); assertNull(Rescue.lighter(all[3], all)); assertNull(Rescue.lighter(all[4], all))
        assertTrue(Rescue.heavy(all[1])); assertFalse(Rescue.heavy(all[2]))
    }
}

/** Página do celular e versão nova, com rede de verdade no próprio computador. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [28], application = android.app.Application::class)
class PhoneTest {
    private val http = OkHttpClient()
    private fun get(u: String, body: FormBody? = null) = http.newCall(Request.Builder().url(u).apply { if (body != null) post(body) }.build()).execute().use { it.code to it.body!!.string() }
    @OptIn(ExperimentalCoroutinesApi::class) @Test fun `texto escrito no celular chega inteiro e sem o codigo ninguem entra`() = runBlocking {

        val got = CompletableDeferred<Map<String, String>>(); val scope = CoroutineScope(Dispatchers.IO)
        val p = Phone("Entrar", listOf(Ask("user", "Usuário", "a\"<b>"), Ask("pass", "Senha", secret = true)), "Enviar", InetAddress.getLoopbackAddress()) { got.complete(it) }
        assertTrue(p.start(scope)); val at = p.address!!
        try {
            val (ok, page) = get(at); assertEquals(200, ok); assertTrue(page, "a&quot;&lt;b&gt;" in page && "type=\"password\"" in page)
            assertEquals(404, get(at.substringBeforeLast('/') + "/").first); assertEquals(404, get(at + "x").first); assertFalse(got.isCompleted)
            assertEquals(200, get(at, FormBody.Builder().add("user", " joão & cia ").add("pass", "ç=1+2%").add("outro", "x").build()).first)
            assertEquals(mapOf("user" to "joão & cia", "pass" to "ç=1+2%"), run { val end = System.currentTimeMillis() + 5_000; while (!got.isCompleted && System.currentTimeMillis() < end) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(10) }; got.getCompleted() })
            // Lixo não derruba a página.
            java.net.Socket(InetAddress.getLoopbackAddress(), java.net.URL(at).port).use { it.getOutputStream().write("oi\r\n\r\n".toByteArray()); it.getInputStream().read() }; assertEquals(200, get(at).first)
        } finally { p.stop(); scope.cancel() }
        assertTrue(runCatching { get(at) }.isFailure)
    }
    @Test fun `qr code pode ser lido de volta`() {
        val u = "http://192.168.0.20:41234/abcd2345"; val m = QRCodeWriter().encode(u, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0)); val k = 8; val b = 4; val w = (m.width + 2 * b) * k
        val px = IntArray(w * w) { i -> val x = i % w / k - b; val y = i / w / k - b; if (x in 0 until m.width && y in 0 until m.height && m[x, y]) 0xFF000000.toInt() else -1 }
        assertEquals(u, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, w, px)))).text)
    }
    @Test fun `versao nova e conferida antes de instalar`() = runBlocking {
        val apk = ByteArray(300_000) { (it % 251).toByte() }; val sha = java.security.MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
        var code = BuildConfig.VERSION_CODE + 1; var sum = sha; var downloads = 0
        val s = MockWebServer(); s.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest) = if (r.path == "/x/versao.json") MockResponse().setBody("""{"versionCode":$code,"version":"9.9.9","notes":["Uma","Duas"],"apk":"app.apk","sha256":"$sum"}""") else if (r.path == "/x/app.apk") MockResponse().setBody(Buffer().write(apk)).also { downloads++ } else MockResponse().setResponseCode(404) }
        val ctx = ApplicationProvider.getApplicationContext<Context>(); val u = Updater(ctx, http, s.url("/x/versao.json").toString())
        val r = u.look()!!; assertEquals("9.9.9", r.name); assertEquals(listOf("Uma", "Duas"), r.notes)
        val seen = ArrayList<Int>(); assertArrayEquals(apk, u.fetch(r) { seen += it }.readBytes()); assertTrue(seen.last() >= 95); u.fetch(r) {}; assertEquals("não baixa duas vezes", 1, downloads)
        sum = "0".repeat(64); assertTrue("arquivo trocado é recusado", runCatching { u.fetch(u.look()!!) {} }.isFailure)
        code = BuildConfig.VERSION_CODE; assertNull(u.look()); sum = "oi"; code++; assertNull(u.look()); assertFalse(Updater(ctx, http, "").enabled); s.shutdown()
    }
}

@OptIn(ExperimentalTestApi::class)
class Versao8Test : UiBase() {
    @Test fun `sem previas o inicio fica parado`() {
        launch(quiet = true); see("Destaques"); assertFalse(vm.roam); assertFalse(vm.homePreview); until("foco") { focused().isNotEmpty() }; Thread.sleep(800); ui.waitForIdle(); val on = focused(); pass(20_000); ui.mainClock.advanceTimeBy(20_000); ui.waitForIdle()
        assertNull("nenhum canal começou", vm.live.channel); assertEquals("o foco não andou sozinho", on, focused()); assertFalse(vm.moves); shot("90-inicio-parado")
    }
    @Test fun `modo leve desliga o que baixa sozinho e as configuracoes mostram`() {
        launch(); see("Destaques"); assertTrue(vm.previews); ui.runOnIdle { vm.lite.mode = Lite.Mode.LIGHT }; assertFalse(vm.previews); assertFalse(vm.trailers); assertFalse(vm.moves)
        ui.runOnIdle { vm.tab(Screen.Settings) }; waitFocus("Listas"); walk("Geral", Key.DirectionDown); key(Key.DirectionRight); see("Sempre leve"); shot("91-config-modo-leve")
    }
    @Test fun `segurar OK vai e volta entre dois canais`() {
        launch(); see("No ar agora"); val l = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 10) }
        ui.runOnIdle { vm.watch(l[0]) }; until("primeiro") { vm.fullscreen }; ui.runOnIdle { vm.watch(l[1]) }; see(l[1].name); ui.waitForIdle()
        hold(); until("voltou") { vm.live.channel?.id == l[0].id }; ui.waitForIdle(); shot("92-canal-anterior"); hold(); until("foi de novo") { vm.live.channel?.id == l[1].id }
        // Um toque curto continua abrindo o guia.
        key(Key.DirectionCenter); waitFocus("restantes"); assertEquals(l[1].id, vm.live.channel!!.id)
    }
    private fun hold() { ui.waitForIdle(); scenario!!.onActivity { a -> val t = android.os.SystemClock.uptimeMillis(); repeat(9) { n -> a.dispatchKeyEvent(KeyEvent(t, t + n * 50, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, n)) }; a.dispatchKeyEvent(KeyEvent(t, t + 500, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0)) } }
    @Test fun `timer para dormir avisa, para tudo e acorda com qualquer botao`() {
        launch(); see("No ar agora"); val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 10)[0] }
        ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; ui.waitForIdle(); key(Key.DirectionDown); waitFocus("Guia de TV"); walk("Dormir"); shot("93-barra-dormir")
        key(Key.DirectionCenter); see("Timer para dormir"); see("Quando o programa acabar"); waitDialog("Em 30 minutos"); dshot("94-timer")
        ui.runOnIdle { vm.sleepIn(1_500) }; see("Vou desligar em"); dshot("95-aviso-dormir"); pass(1_600); until("dormiu") { vm.asleep }
        assertFalse(vm.fullscreen); assertEquals(Screen.Home, vm.stack.last()); assertNotEquals(tv.sintonia.app.player.LivePlayer.Status.PLAYING, vm.live.status); see("Boa noite")
        scenario!!.onActivity { assertEquals("a TV pode apagar", 0, it.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        dkey(Key.DirectionDown); until("acordou") { !vm.asleep }; assertNull(vm.sleepAt); ui.waitForIdle()
        scenario!!.onActivity { assertNotEquals(0, it.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    @Test fun `timer pode ser cancelado no ultimo minuto`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.sleepIn(5_000) }; see("Vou desligar em"); waitDialog("Continuar"); dkey(Key.DirectionCenter); until("cancelou") { !vm.dozing && vm.sleepAt == null }; pass(6_000); ui.waitForIdle(); assertFalse(vm.asleep)
    }
    /** faz o relógio do Android andar */
    private fun pass(ms: Long) = org.robolectric.shadows.ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
    @Test fun `episodio novo de serie acompanhada avisa uma vez e abre`() {
        launch(); see("No ar agora"); val s = runBlocking { app.repo.dao.recent(vm.ids(), Kind.SERIES, 10).first() }
        ui.runOnIdle { vm.toggleFavorite(s) }; until("favorita") { runBlocking { app.repo.dao.isFavorite(s.sourceId, s.kind, s.rid) } }
        runBlocking { vm.freshCheck() }; assertTrue("a primeira vez só anota", vm.newEps.isEmpty() && vm.arrived.isEmpty())
        app.net.eps = 8; runBlocking { app.repo.syncList(vm.ids().first()) }; ui.runOnIdle { vm.changed() }; runBlocking { vm.freshCheck() }
        assertEquals(1, vm.newEps.size); assertEquals("T2 E7", vm.newEps[0].code); assertEquals(1, vm.newEps[0].more); see("Episódios novos"); waitDialog("T2 E7"); dshot("96-episodio-novo")
        runBlocking { vm.freshCheck() }; assertEquals(1, vm.newEps.size)
        dkey(Key.DirectionDown); waitDialog("Depois"); dkey(Key.DirectionCenter); until("fechou") { vm.arrived.isEmpty() }; reach("Episódios novos das suas séries"); shot("97-inicio-episodios")
        ui.runOnIdle { vm.playNew(vm.newEps[0]) }; until("abriu o episódio") { (vm.stack.last() as? Screen.Play)?.let { it.items[it.index].subtitle.startsWith("T2 E7") } == true }; assertTrue(vm.newEps.isEmpty())
    }
    @Test fun `no dia do jogo o inicio abre com o time seguido e o OK abre o canal`() {
        app.repo; app.net.goals = 2; launch(quiet = true); see("Destaques"); ui.runOnIdle { vm.follow("Flamengo") }; until("agenda") { vm.agendas[0] != null }; assertTrue("times=${vm.tastes.teams} ${vm.agendas[0]!!.map { it.title + it.game?.live + it.game?.over + it.game?.start }} agora=${vm.clock}", vm.matchDay().isNotEmpty()); see("Dia de jogo: Flamengo"); waitFocus("FLAMENGO"); see("Assistir agora"); see("SporTV"); shot("98-dia-de-jogo")
        key(Key.DirectionCenter); until("canal do jogo") { vm.fullscreen }; assertEquals("SporTV HD", vm.live.channel!!.name)
        ui.runOnIdle { vm.back(); vm.gameMode = false; vm.follow("Flamengo") }; ui.waitForIdle(); assertTrue(vm.matchDay().isEmpty())
    }
    @Test fun `busca recebe o texto do celular`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Search) }; see("Celular"); shot("99-busca")
        ui.onAllNodesWithText("Celular", useUnmergedTree = true).onFirst().assertExists()
    }
    @Test fun `adicionar lista oferece o celular`() { launch(false); see("Como você quer entrar?"); waitFocus("Lista M3U"); key(Key.DirectionDown, Key.DirectionCenter); see("Senha"); see("Digitar pelo celular"); shot("100-login-celular") }

    /** O último quadro aberto por cima da tela. */
    private fun top() = ui.onAllNodes(isRoot()).onLast()
    private fun dkey(k: Key) { top().performKeyInput { pressKey(k) }; ui.waitForIdle() }
    private fun waitDialog(t: String) = until("foco no quadro em '$t'") { t in focused() }
    private fun dshot(n: String) { ui.waitForIdle(); top().captureRoboImage("build/shots/$n.png") }
}
