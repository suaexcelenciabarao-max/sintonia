package tv.sintonia.app

import androidx.compose.ui.test.onRoot
import org.junit.Assert.*
import org.junit.Test
import tv.sintonia.app.ui.AirCard
import tv.sintonia.app.ui.Card

/** O Início acompanha o relógio: ninguém precisa fechar o app para ver o que está passando agora. */
class InicioTest : UiBase() {
    private fun campo(n: String, v: Long) = AppVm::class.java.getDeclaredField(n).apply { isAccessible = true }.setLong(vm, v)
    private fun lido(n: String) = AppVm::class.java.getDeclaredField(n).apply { isAccessible = true }.getLong(vm)
    @Suppress("UNCHECKED_CAST") private fun ar(): List<AirCard> = vm.shelves["ar"]?.let { x -> x.javaClass.getDeclaredField("cards").apply { isAccessible = true }.get(x) as List<Card> }.orEmpty().filterIsInstance<AirCard>()
    private fun relogio(ms: Long) { val s = AppVm::class.java.getDeclaredField("clock\$delegate").apply { isAccessible = true }.get(vm) as androidx.compose.runtime.MutableLongState; s.longValue += ms }

    @Test fun `ao voltar depois de uma hora mostra o que esta passando agora`() {
        launch(quiet = true); see("Destaques"); until("no ar") { ar().size > 3 }; val antes = ar().associate { it.id to it.p.title }
        // Três horas à frente no guia é o mesmo que o tempo ter passado.
        ui.runOnIdle { vm.away = true }; app.repo.epgShift = -3; campo("leftAt", System.currentTimeMillis() - 3_600_000); ui.runOnIdle { vm.away = false }
        until("programas novos") { ar().isNotEmpty() && ar().none { antes[it.id] == it.p.title } }; assertTrue("nada da semana", texts(ui.onRoot().fetchSemanticsNode()).none { "da semana" in it })
        reach(ar().first().p.title); shot("190-inicio-de-volta")
    }
    @Test fun `parado no inicio troca o programa sem trocar o canal de lugar`() {
        launch(quiet = true); until("no ar") { ar().size > 3 }; val antes = ar(); app.repo.epgShift = -3; ui.runOnIdle { relogio(61_000) }
        until("programas novos") { ar().zip(antes).all { (a, b) -> a.p.title != b.p.title } }; assertEquals(antes.map { it.id }, ar().map { it.id })
    }
    @Test fun `os destaques se renovam e sem internet ficam os que estavam`() {
        launch(quiet = true); see("Destaques"); until("prontos") { vm.highlightsReady && vm.highlights.any { it.game != null } }; Thread.sleep(500); val l = vm.highlights
        ui.runOnIdle { campo("litAt", System.currentTimeMillis() - 31 * 60_000); vm.keepFresh() }; until("renovou") { System.currentTimeMillis() - lido("litAt") < 60_000 && vm.highlights.size == l.size }
        val job = AppVm::class.java.getDeclaredField("lighting").apply { isAccessible = true }; until("terminou") { (job.get(vm) as kotlinx.coroutines.Job?)?.isActive != true }
        val b = vm.highlights; app.server.shutdown(); ui.runOnIdle { vm.message = null; campo("litAt", System.currentTimeMillis() - 31 * 60_000); vm.keepFresh() }
        until("tentou") { System.currentTimeMillis() - lido("litAt") < 26 * 60_000 }; val fim = System.currentTimeMillis() + 5_000; until("esperou") { System.currentTimeMillis() > fim }
        assertTrue("guardou os jogos", vm.highlights.count { it.game != null } == b.count { it.game != null }); assertNull(vm.message)
    }
}
