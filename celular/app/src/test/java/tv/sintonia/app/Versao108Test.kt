package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.*

class Versao108Test : UiBase() {
    private fun back() { scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    private fun st(s: String, round: Int = 0) = """"status":{"period":$round,"type":{"name":"X","state":"$s"}}"""
    private fun a(n: String, order: Int, win: Boolean = false) = """{"order":$order,"winner":$win,"athlete":{"displayName":"$n"}}"""
    private fun f1(race: String, who: String = "") = """{"events":[{"id":"9","name":"GP","circuit":{"fullName":"Yas Marina","address":{"city":"Abu Dhabi","country":"Emirados"}},"competitions":[{"id":"1","date":"2026-12-04T09:30Z","type":{"abbreviation":"FP1"},${st("post")}},{"id":"2","date":"2026-12-05T14:00Z","type":{"abbreviation":"Qual"},${st("post")},"competitors":[${a("Hadjar", 1)}]},{"id":"3","date":"2026-12-06T13:00Z","type":{"abbreviation":"Race"},${st(race)},"competitors":[$who]}]}]}"""
    private fun ufc(co: String, main: String, end: String = "") = """{"events":[{"id":"7","name":"UFC 335","competitions":[{"id":"1","date":"2026-12-12T22:00Z",${st("post", 1)},"competitors":[${a("P1", 1, true)},${a("P2", 2)}]},{"id":"2","date":"2026-12-13T02:00Z",${st(co, 2)},"details":[{"type":{"text":"Unofficial Winner Kotko"}}],"competitors":[${a("Pavlovich", 2)},${a("Pereira", 1, co == "post")}]},{"id":"3","date":"2026-12-13T02:00Z",${st(main, 5)},"details":[{"type":{"text":"Unofficial Winner Decision"}}],"competitors":[${a("Oliveira", 1)},${a("Lopes", 2, end == "sim")}]}]}]}"""

    @Test fun `corrida avisa largada, pole e podio`() {
        val p = "racing/f1"; val x = Beats.races(f1("pre"), p); assertEquals(listOf(Beat.Kind.POLE, Beat.Kind.RACE), x.map { it.kind }); val on = Beats.races(f1("in"), p)[1]
        assertEquals("Largada", Beats.news(x[1], on)!!.word); assertNull(Beats.news(on, on)); assertNull(Beats.news(on, x[1]))
        // Acabou sem vencedor informado: espera em vez de avisar pela metade.
        assertNull(Beats.news(on, Beats.races(f1("post"), p)[1]))
        assertEquals(Call("Bandeirada", "Verstappen", "Abu Dhabi · 2º Piastri, 3º Norris"), Beats.news(on, Beats.races(f1("post", listOf(a("Piastri", 2), a("Verstappen", 1, true), a("Norris", 3)).joinToString(",")), p)[1]))
        assertEquals(Call("Pole", "Hadjar", "Larga na frente: Abu Dhabi"), Beats.news(x[0].copy(state = Beats.ON), x[0]))
    }
    @Test fun `ufc avisa so o card principal`() {
        val x = Beats.fights(ufc("in", "pre")); assertEquals(listOf(Beat.Kind.FIGHT, Beat.Kind.MAIN), x.map { it.kind }); val y = Beats.fights(ufc("post", "in"))
        assertEquals(Call("Vitória", "Pereira", "Nocaute sobre Pavlovich no 2º round"), Beats.news(x[0], y[0])); assertEquals(Call("Luta principal", "Oliveira x Lopes", "Começou agora"), Beats.news(x[1], y[1]))
        assertNull("empate não vira aviso", Beats.news(y[1], Beats.fights(ufc("post", "post"))[1])); assertEquals(Call("Vitória", "Lopes", "Venceu por pontos: Oliveira"), Beats.news(y[1], Beats.fights(ufc("post", "post", "sim"))[1]))
        assertEquals(Sport.UFC, sportOf("Vitória")); assertEquals(Sport.F1, sportOf("Bandeirada"))
    }
    @Test fun `de fabrica avisa os principais jogos e os cinco esportes`() {
        launch(); see("No ar agora"); assertEquals(2, vm.tastes.goals); assertEquals(setOf(Sport.SOCCER, Sport.NFL, Sport.NBA, Sport.F1, Sport.UFC), vm.tastes.alerts)
        // Quem tinha desligado o basquete na versão antiga continua sem ele e ganha os novos.
        app.prefs.edit().putString("alert_sports", "SOCCER,NFL").apply(); assertEquals(setOf(Sport.SOCCER, Sport.NFL, Sport.F1, Sport.UFC), vm.tastes.alerts); vm.tastes.alerts = setOf(Sport.SOCCER); assertEquals(setOf(Sport.SOCCER), vm.tastes.alerts)
    }
    @Test fun `o aviso de corrida aparece na tela e respeita a escolha`() {
        launch(); see("No ar agora"); val t = System.currentTimeMillis(); val b = Beat("3", "9", "racing/f1", "Fórmula 1", Beat.Kind.RACE, "Interlagos", t, Beats.WAIT); val end = b.copy(state = Beats.DONE, top = listOf("Verstappen", "Norris", "Piastri"))
        fun hear(x: Beat, at: Long) { ui.runOnIdle { kotlinx.coroutines.MainScope().launch { vm.hear(listOf(x), at) } }; ui.waitForIdle() }
        hear(b, t); assertNull(vm.goal); hear(end, t + 3 * 3_600_000L); assertNull("tarde demais", vm.goal)
        hear(b.copy(id = "4"), t + 3 * 3_600_000L + 1_000); hear(end.copy(id = "4"), t + 3 * 3_600_000L + 41_000); until("aviso") { vm.goal != null }; assertEquals("Bandeirada", vm.goal!!.word); see("Verstappen"); shot("108-corrida"); ui.runOnIdle { vm.goal = null }
        vm.tastes.alerts = setOf(Sport.SOCCER); hear(b.copy(id = "5"), t + 3 * 3_600_000L + 50_000); hear(end.copy(id = "5"), t + 3 * 3_600_000L + 90_000); assertNull(vm.goal)
    }
    @Test fun `voltar da tela cheia devolve as multitelas`() {
        launch(); see("No ar agora"); val l = kotlinx.coroutines.runBlocking { listOf("Esportes", "Abertos").map { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, it, 1).single() } }
        ui.runOnIdle { vm.open(Screen.Multi) }; see("Adicionar canal"); ui.runOnIdle { vm.enlarge(l, 1) }; until("cheia") { vm.fullscreen && vm.stack.last() == Screen.Live }; assertEquals(l[1].id, vm.live.channel?.id)
        back(); until("multitelas") { vm.stack.last() == Screen.Multi && !vm.fullscreen }; until("foco na que foi aumentada") { focused().contains(l[1].name) }; see("adicione até 4 telas"); shot("109-multitelas")
        // OK na outra tela, de verdade, e volta de novo.
        key(androidx.compose.ui.input.key.Key.DirectionLeft); until("primeira") { focused().contains(l[0].name) }; key(androidx.compose.ui.input.key.Key.DirectionCenter); until("cheia 2") { vm.fullscreen && vm.live.channel?.id == l[0].id }; assertEquals(l.map { it.id }, vm.wall.map { it.id })
        ui.runOnIdle { vm.open(Screen.Multi) }; until("pela barra") { vm.stack.last() == Screen.Multi }; assertEquals(1, vm.stack.count { it == Screen.Multi }); until("foco 1") { focused().contains(l[0].name) }
        back(); until("saiu") { vm.stack.last() == Screen.Home }; ui.runOnIdle { vm.open(Screen.Multi) }; assertTrue("recomeça do zero", vm.wall.isEmpty())
    }
    @Test fun `basquete avisa cada quarto e a prorrogacao`() {
        fun g(a: Int, b: Int, q: Int, live: Boolean = true) = Game("1", "NBA", "A", "B", listOf("A"), listOf("B"), 0, null, null, live, "", "$a", "$b", over = !live, quarters = q)
        assertNull(Goals.news(g(10, 8, 0), g(20, 18, 0))); assertEquals(Shout("B", "Fim do 1º quarto"), Goals.news(g(20, 22, 0), g(25, 30, 1))); assertEquals(Shout("Tudo igual", "Intervalo"), Goals.news(g(50, 48, 1), g(55, 55, 2)))
        assertNull("o 3º quarto começou", Goals.news(g(55, 55, 2), g(58, 55, 2))); assertEquals(Shout("Tudo igual", "Prorrogação"), Goals.news(g(99, 97, 3), g(99, 99, 4))); assertEquals("Fim de jogo", Goals.news(g(99, 97, 3), g(101, 99, 0, false))!!.word)
        fun s(name: String, p: Int) = Espn.parse("""{"events":[{"id":"1","date":"2026-12-25T20:00Z","name":"g","competitions":[{"status":{"period":$p,"type":{"name":"$name","state":"in"}},"competitors":[{"homeAway":"home","score":"9","team":{"displayName":"A"}},{"homeAway":"away","score":"8","team":{"displayName":"B"}}]}]}]}""", "NBA").single().quarters
        assertEquals(listOf(0, 1, 1, 2, 2), listOf(s("STATUS_IN_PROGRESS", 1), s("STATUS_END_PERIOD", 1), s("STATUS_IN_PROGRESS", 2), s("STATUS_HALFTIME", 2), s("STATUS_IN_PROGRESS", 3)))
    }
    @Test fun `o celular baixa o video inteiro ou em pedacos`() {
        assertEquals(0L..1L, Handoff.part("bytes=0-1", 10)); assertEquals(5L..9L, Handoff.part("bytes=5-", 10)); assertEquals(8L..9L, Handoff.part("bytes=-2", 10)); assertNull(Handoff.part("bytes=10-", 10)); assertNull(Handoff.part("x", 10)); assertEquals("gol-do-flamengo.mp4", Clip.name("Gol do Flamengo!"))
        val f = java.io.File.createTempFile("video", ".mp4").apply { writeBytes(ByteArray(200_000) { it.toByte() }) }; val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO); val h = Handoff(f, "Gol <b>", java.net.InetAddress.getByName("127.0.0.1")) {}; assertTrue(h.start(job)); val at = h.address!!
        val http = okhttp3.OkHttpClient(); fun get(u: String, r: String = "") = http.newCall(okhttp3.Request.Builder().url(u).header("User-Agent", "iPhone").apply { if (r.isNotEmpty()) header("Range", r) }.build()).execute()
        try { get(at).use { val b = it.body!!.string(); assertTrue("Salvar Vídeo" in b && "Gol &lt;b&gt;" in b) }
            get("$at/${f.name}?baixar").use { assertEquals(200, it.code); assertTrue("attachment" in it.header("Content-Disposition")!!); assertArrayEquals(f.readBytes(), it.body!!.bytes()) }
            get("$at/${f.name}", "bytes=100-199").use { assertEquals(206, it.code); assertEquals("bytes 100-199/200000", it.header("Content-Range")); assertArrayEquals(f.readBytes().copyOfRange(100, 200), it.body!!.bytes()) }
            get("$at/${f.name}", "bytes=999999-").use { assertEquals(416, it.code) }; get(at.dropLast(1) + "/${f.name}").use { assertEquals(404, it.code) }; get("$at/../../etc").use { assertEquals(404, it.code) } } finally { h.stop(); f.delete() }
    }
    @Test fun `clicar no ator mostra so o que a lista tem com ele e voltar devolve o foco`() {
        launch(); see("No ar agora"); val all = runBlocking { app.repo.dao.recent(vm.ids(), Kind.MOVIE, 200) }.distinctBy { it.norm }; val m = all[0]; val other = all[1]; val out = all[2]; val net = app.server.dispatcher
        app.server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() { override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = if ("sparql" !in request.path.orEmpty()) net.dispatch(request) else okhttp3.mockwebserver.MockResponse().setBody(
            listOf(m.title to 1, other.title to 2, "Filme Que Não Tenho" to 3).joinToString(",", """{"results":{"bindings":[""", "]}}") { (t, n) -> """{"p":{"value":"q1"},"pl":{"value":"Ana Prado"},"i":{"value":"tt$n"},"l":{"value":"$t"},"y":{"value":"2025"},"s":{"value":"9"}}""" }) }
        ui.runOnIdle { vm.open(Screen.Details(m)) }; waitFocus("Reproduzir"); reach("Ana Prado"); see("Ana Prado"); walk("Ana Prado", Key.DirectionDown); key(Key.DirectionCenter)
        until("página da pessoa") { vm.stack.last() is Screen.Star }; see("2 títulos na sua lista"); shot("150-ator"); val seen = ui.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { texts(it) }; assertFalse(out.title in seen)
        key(Key.DirectionRight); key(Key.DirectionCenter); until("ficha do outro") { (vm.stack.last() as? Screen.Details)?.item?.norm == other.norm }
        ui.runOnIdle { vm.back(); }; see("2 títulos na sua lista"); ui.runOnIdle { vm.back() }; waitFocus("Ana Prado")
    }
    @Test fun `gravacao pronta oferece enviar para o celular`() {
        launch(); see("No ar agora"); val f = java.io.File(app.cacheDir, "g.ts").apply { writeBytes(ByteArray(1000)) }
        val r = Recording(id = 5, sourceId = 1, rid = "1", channel = "Canal", title = "Jogo de hoje", icon = "", start = System.currentTimeMillis(), stop = System.currentTimeMillis(), state = Rec.DONE, file = f.path)
        ui.runOnIdle { vm.recAsk = r }; see("Enviar para o celular"); ui.runOnIdle { vm.recAsk = null; vm.sendRecording(r) }; see("Mostrar o código"); see("Onde começa"); ui.runOnIdle { vm.sending = null }
        ui.runOnIdle { vm.sendRecording(r.copy(file = "/nao/existe.ts")) }; until("avisa") { "não está aqui" in vm.message.orEmpty() }; assertNull(vm.sending)
    }
    @Test fun `destaque do canal que a lista tambem tem oferece os dois caminhos`() {
        launch(); see("No ar agora"); val m = runBlocking { app.repo.dao.recent(vm.ids(), Kind.MOVIE, 1) }.single(); val t = System.currentTimeMillis() + 5 * 3_600_000L
        fun h(title: String, topic: Topic = Topic.SHOW, min: Long = 100) = Highlight("k$title$topic$min", topic, title, "Filme", t, t + min * 60_000, emptyList(), null)
        assertEquals(m.norm, runBlocking { vm.owned(h(m.title)) }?.norm); assertNull(runBlocking { vm.owned(h("Não Existe Na Lista")) }); assertNull(runBlocking { vm.owned(h(m.title, Topic.SPORT)) })
        assertEquals("série pelo programa curto", Kind.SERIES, runBlocking { vm.owned(h("${app.repo.dao.recent(vm.ids(), Kind.SERIES, 1).single().title}", min = 40)) }?.kind)
    }
    @Test fun `som de cinema vira estereo sem estourar`() {
        for (n in 1..8) { val m = Clip.blend(n); val o = if (n == 1) 1 else 2; assertEquals(n * o, m.size); for (c in 0 until o) assertEquals("$n canais", 1f, (0 until n).map { m[it * o + c] }.sum(), .001f) }
    }
    @Test fun `avisos dos jogos tambem ficam em configuracoes`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Settings) }; waitFocus("Listas"); walk("Avisos", Key.DirectionDown); key(Key.DirectionCenter); see("Avisos durante os jogos"); see("Avisar de episódio novo"); shot("151-avisos")
        key(Key.DirectionRight); walk("Avisos durante os jogos", Key.DirectionUp); key(Key.DirectionCenter); see("O que avisar"); see("Largada, pole da F1 e pódio")
    }
    @Test fun `imagem do bar chega pelo celular e aparece so sobre o video`() {
        fun png(w: Int, h: Int) = java.io.ByteArrayOutputStream().also { android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val img = png(300, 100); val body = "--XY\r\nContent-Disposition: form-data; name=\"f\"; filename=\"a.png\"\r\nContent-Type: image/png\r\n\r\n".toByteArray() + img + "\r\n--XY--\r\n".toByteArray()
        assertArrayEquals(img, Brand.fileIn(body, "XY")); assertNull(Brand.fileIn(body, "")); assertNull(Brand.fileIn("nada".toByteArray(), "XY"))
        var came: ByteArray? = null; val u = Upload(java.net.InetAddress.getByName("127.0.0.1")) { came = it; it.size > 5 }; assertTrue(u.start(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO))); val http = okhttp3.OkHttpClient()
        fun post(b: ByteArray) = http.newCall(okhttp3.Request.Builder().url(u.address!!).post(okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).addFormDataPart("f", "a.png", okhttp3.RequestBody.create(null, b)).build()).build()).execute().use { it.code to it.body!!.string() }
        try { assertTrue("Olhe a TV" in post(img).second); assertArrayEquals(img, came); assertTrue("PNG ou JPEG" in post(ByteArray(3)).second); came = null; assertEquals(413, post(ByteArray(Brand.MOST + 10)).first); assertNull(came) } finally { u.stop() }
        launch(); see("No ar agora"); assertNull(vm.brand.image); assertTrue(vm.brand.take(img)); ui.runOnIdle { vm.brand.on = true; vm.brand.spot = Brand.Spot.TOP_LEFT }
        fun mark() = ui.onAllNodesWithContentDescription("Sua marca").fetchSemanticsNodes().size
        assertEquals("nos menus não aparece", 0, mark()); val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Esportes", 1).single() }
        ui.runOnIdle { vm.watch(c) }; until("marca no canal") { mark() == 1 }; shot("152-marca"); ui.runOnIdle { vm.brand.on = false }; until("desligada") { mark() == 0 }
        val again = Brand(app, app.prefs).apply { load() }; assertNotNull("fica guardada", again.image); assertEquals(Brand.Spot.TOP_LEFT, again.spot)
        ui.runOnIdle { vm.brand.on = true; vm.tab(Screen.Settings) }; waitFocus("Listas"); walk("Sua marca", Key.DirectionDown); see("Trocar a imagem"); see("Marca d'água"); shot("153-marca-config"); vm.brand.drop(); assertNull(Brand(app, app.prefs).apply { load() }.image)
    }
    @Test fun `painel do jogo mostra o canal com os numeros e voltar desfaz passo a passo`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Flamengo"); until("dia") { vm.agendas[0] != null }; val h = vm.agendas[0]!!.first { it.title == "Flamengo x Palmeiras" }; val c = h.channel!!; val page = Screen.Match(h)
        ui.runOnIdle { vm.open(page) }; see("Transmissão: SporTV"); see("Painel do jogo"); ui.runOnIdle { vm.panel(h, c) }; until("painel") { vm.stack.last() is Screen.Panel }; see("Números"); see("não tem números"); waitFocus("SporTV"); key(Key.DirectionRight); walk("Lances"); see("Arrascaeta"); shot("155-painel"); walk("SporTV", Key.DirectionLeft); assertEquals(c.id, vm.live.channel?.id); assertFalse(vm.mini)
        key(Key.DirectionCenter); until("cheia") { vm.fullscreen && vm.stack.last() == Screen.Live }; assertEquals(c.id, vm.live.channel?.id); back(); if (vm.stack.last() == Screen.Live) back(); until("de volta ao painel") { vm.stack.last() is Screen.Panel }; assertEquals("o canal continua", c.id, vm.live.channel?.id)
        back(); until("página") { vm.stack.last() == page }; until("canal parou") { vm.live.channel == null || vm.live.status == tv.sintonia.app.player.LivePlayer.Status.IDLE }
        ui.runOnIdle { vm.watch(c) }; until("cheia") { vm.fullscreen }; ui.runOnIdle { vm.stats(h) }; until("janelinha") { vm.mini }; ui.runOnIdle { vm.panel(h, c) }; until("painel") { vm.stack.last() is Screen.Panel && !vm.mini }; back(); until("de novo na janelinha") { vm.mini && vm.stack.last() == page }; assertEquals(c.id, vm.live.channel?.id)
    }
    @Test fun `jogo acabou, espera um pouco e chama para outro que esta rolando`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Sports) }; see("Flamengo"); until("dia") { vm.agendas[0] != null }; val c = vm.agendas[0]!!.first { it.title == "Flamengo x Palmeiras" }.channel!!; val now = System.currentTimeMillis()
        fun go(t: Long) { val j = MainScope().launch { vm.refreshScores(); vm.afterGame(t) }; until("conferiu") { j.isCompleted } }
        ui.runOnIdle { vm.watch(c) }; until("canal") { vm.fullscreen }; go(now); assertNull("jogo em andamento", vm.goal)
        app.net.done = true; go(now + 1_000); assertEquals("placar final", true, vm.scores.values.first { it.home == "Flamengo" }.over); go(now + 60_000); assertNull("ainda é cedo", vm.goal)
        go(now + 125_000); val g = vm.goal!!; assertEquals("Está rolando", g.word); assertEquals("Hawks x Pistons", g.team); assertTrue(g.channel!!.name, "ESPN" in g.channel!!.name)
        see("Quer assistir?"); see("Agora não"); waitFocus("Agora não"); shot("156-outro-jogo"); ui.runOnIdle { vm.goal = null }; go(now + 170_000); assertNull("chama uma vez só", vm.goal)
        // Desligado, ou com a pessoa em outra tela, não chama.
        app.net.done = false; vm.tastes.nextGame = false; go(now + 200_000); app.net.done = true; go(now + 210_000); go(now + 400_000); assertNull(vm.goal)
    }
    @Test fun `nba e nfl avisam o comeco do jogo uma vez`() {
        fun g(l: String, a: Int, b: Int, live: Boolean, q: Int = 0, over: Boolean = false) = Game("1", l, "A", "B", listOf("A"), listOf("B"), 0, null, null, live, "", "$a", "$b", over = over, quarters = q)
        assertEquals(Shout("A x B", "Bola ao alto"), Goals.news(g("NBA", 0, 0, false), g("NBA", 2, 0, true))); assertEquals(Shout("A x B", "Pontapé inicial"), Goals.news(g("NFL", 0, 0, false), g("NFL", 0, 0, true)))
        assertNull(Goals.news(g("NBA", 2, 0, true), g("NBA", 4, 0, true))); assertNull("já ia longe", Goals.news(g("NBA", 0, 0, false), g("NBA", 18, 12, true))); assertNull("futebol só avisa gol", Goals.news(g("Brasileirão", 0, 0, false), g("Brasileirão", 0, 0, true)))
        assertEquals("O jogo começou agora", Goals.text(g("NBA", 0, 0, true), "Bola ao alto")); assertEquals(Sport.NFL, sportOf("Pontapé inicial")); assertEquals(Sport.NBA, sportOf("Bola ao alto"))
    }
}
