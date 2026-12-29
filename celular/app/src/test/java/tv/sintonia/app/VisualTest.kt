package tv.sintonia.app

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.dots
import tv.sintonia.app.ui.isRadio

class VisualTest : UiBase() {
    private fun movies() = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.MOVIE, "Lançamentos", 9) }
    private fun serie() = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.SERIES, "Séries nacionais", 4).last() }

    @Test fun `filmes abre no destaque grande, desce para continuar assistindo e volta`() {
        launch(); see("No ar agora"); val m = movies()
        runBlocking { app.repo.saveProgress(Progress(m[2].sourceId, "m:${m[2].rid}", m[2].kind, m[2].rid, 0, 0, 600_000, 7_740_000, 1)); app.repo.mark(m[9 - 1], 0, 0, true) }
        ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes"); see("Continuar assistindo"); see("Faltam 1h 59m"); shot("40-destaque")
        key(Key.DirectionDown); waitFocus("Faltam 1h 59m"); see(m[2].title); shot("41-continuar")
        key(Key.DirectionUp); waitFocus("Ver detalhes")
        val first = vm.stars[Kind.MOVIE]!!.size; assertTrue(first in 1..6)
        key(Key.DirectionCenter); until("ficha") { vm.stack.last() is Screen.Details }
    }

    @Test fun `episodio visto fica marcado, o botao aponta para o proximo e segurar OK desmarca`() {
        launch(); see("No ar agora"); val s = serie(); val eps = runBlocking { app.repo.episodes(s) }
        fun p(e: Episode, at: Long) = Progress(s.sourceId, "e:${s.rid}:${e.season}:${e.number}", s.kind, s.rid, e.season, e.number, at, 3_600_000, 5)
        runBlocking { app.repo.saveProgress(p(eps[0], 3_600_000 - 239_000), p(eps[1], 0)) }
        ui.runOnIdle { vm.open(Screen.Details(s)) }; waitFocus("Reproduzir T1 E2"); shot("42-serie")
        key(Key.DirectionDown); waitFocus("Temporada 1"); key(Key.DirectionDown); waitFocus("T1 E"); shot("43-episodios")
        vm.mark(s, eps[0], false, eps); until("desmarcado") { runBlocking { app.repo.dao.doneOf(s.sourceId, s.kind, s.rid) }.isEmpty() }
        eps.forEach { vm.mark(s, it, true, eps) }; until("série completa") { vm.isDone(s) }
    }

    @Test fun `menu da ficha marca filme como assistido e a bolinha aparece no cartaz`() {
        launch(); see("No ar agora"); val m = movies()[0]
        ui.runOnIdle { vm.open(Screen.Details(m)) }; waitFocus("Reproduzir"); key(Key.DirectionRight); waitFocus("Pôr na minha lista"); key(Key.DirectionCenter); waitFocus("Na minha lista"); shot("44-mais"); key(Key.DirectionCenter); waitFocus("Pôr na minha lista"); key(Key.DirectionRight); key(Key.DirectionCenter); waitFocus("minha lista"); shot("44-menu")
        walk("Marcar como assistido", Key.DirectionDown); key(Key.DirectionCenter); until("assistido") { vm.isDone(m) }; see("Assistido")
        ui.runOnIdle { vm.tab(Screen.Movies) }; waitFocus("Ver detalhes"); reach("Lançamentos"); shot("45-cartazes")
    }

    @Test fun `abrindo mostra o nome do filme e nao so carregando`() {
        launch(); see("No ar agora"); val m = movies()[0]; runBlocking { vm.meta(m) }
        ui.runOnIdle { vm.playMovie(m, 0) }; until("player") { vm.stack.last() is Screen.Play }; see("SINTONIZANDO"); see("Maré Alta"); shot("46-abrindo")
    }

    @Test fun `radio ganha figura animada e a faixa do canal avisa da seta para baixo`() {
        launch(); see("No ar agora")
        val c = runBlocking { app.repo.dao.byCategory(vm.ids(), Kind.LIVE, "Notícias", 1).single() }
        runBlocking { app.repo.dao.updateItem(c.copy(name = "Rádio Maré FM", logo = "")) }
        val r = runBlocking { app.repo.dao.item(c.sourceId, c.kind, c.rid)!! }; assertTrue(isRadio(r)); assertFalse(isRadio(c))
        ui.runOnIdle { vm.watch(r) }; until("cheia") { vm.fullscreen }; see("Guia, favoritar e mais"); see("Rádio Maré FM"); see("Sintonizando"); shot("47-radio")
        key(Key.DirectionDown); waitFocus("Guia de TV")
    }

    @Test fun `destaques dos canais misturam o que esta no ar`() {
        launch(); see("No ar agora"); ui.runOnIdle { vm.tab(Screen.Live) }; waitFocus("Em destaque"); until("destaques") { vm.highlights.isNotEmpty() }; Thread.sleep(300); see("AO VIVO"); shot("48-destaques-ao-vivo")
        key(Key.DirectionRight)
    }
}

@RunWith(RobolectricTestRunner::class) @Config(sdk = [28], application = android.app.Application::class)
class RegrasTest {
    private fun p(pos: Long, dur: Long) = Progress(1, "x", Kind.MOVIE, "1", position = pos, duration = dur, at = 1)
    private val min = 60_000L

    @Test fun `conta como assistido uns quatro minutos antes do fim`() {
        assertTrue(finished(p(41 * min, 45 * min))); assertFalse(finished(p(40 * min, 45 * min)))
        assertFalse(finished(p(6 * min, 10 * min))); assertTrue(finished(p(9 * min, 10 * min))) // curtinho: não marca cedo demais
        assertFalse(finished(p(5, 0)))
    }
    @Test fun `generos saem dos nomes das categorias`() {
        val g = genres(listOf("FILMES | TERROR", "FILMES | AÇÃO", "FILMES | ANIMAÇÃO", "FILMES | FICÇÃO E FANTASIA", "FILMES | COLEÇÃO", "SÉRIES | TERROR 4K")).associate { it.name to it.cats }
        assertEquals(listOf("FILMES | TERROR", "SÉRIES | TERROR 4K"), g["Terror"]); assertEquals(listOf("FILMES | AÇÃO"), g["Ação"]); assertEquals(listOf("FILMES | ANIMAÇÃO"), g["Crianças & família"]); assertEquals(4, g.size)
        assertEquals("Ficção científica • Ação • Aventura", dots("Ficção científica, Ação, Aventura"))
    }
    @Test fun `populares ganham nome em portugues e a ficha ganha nome desenhado`() {
        val web = MockWebServer();
        web.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { val u = request.requestUrl!!; return MockResponse().setBody(when {
            u.encodedPath.endsWith("top.json") -> """{"metas":[{"id":"tt1","name":"Dune","releaseInfo":"2021"}]}"""
            "sparql" in u.encodedPath && "P4947" in u.queryParameter("query")!! -> """{"results":{"bindings":[{"i":{"value":"tt1"}}]}}"""
            "sparql" in u.encodedPath -> """{"results":{"bindings":[{"i":{"value":"tt1"},"l":{"value":"Duna (filme)"}}]}}"""
            else -> """{"meta":{"logo":"http://l/1.png","background":"http://b/2.jpg","imdbRating":"8.0","releaseInfo":"2021","country":"United States","trailers":[{"source":"AAAAAAAAAAA","type":"Trailer"}]}}""" }) } }
        web.start(); val u = web.url("/x").toString(); val x = Extras(OkHttpClient(), u, u, u, u, u)
        assertEquals(listOf("Duna"), x.popular(Kind.MOVIE).single().names)
        val m = x.art(Meta("Duna", year = "2021", id = 5, backdrop = "http://b/1.jpg", backdrops = listOf("http://b/1.jpg")), Kind.MOVIE)
        assertEquals("http://l/1.png", m.logo); assertEquals(8.0, m.imdbRating, 0.0); assertEquals(listOf("http://b/1.jpg", "http://b/2.jpg"), m.backdrops); assertEquals("AAAAAAAAAAA", m.trailer); assertEquals("Estados Unidos", m.country)
        // Código que aponta para um filme de outro ano não é aproveitado.
        assertNull(x.art(Meta("Outro", year = "1999", id = 5), Kind.MOVIE).logo)
        web.shutdown()
    }
}
