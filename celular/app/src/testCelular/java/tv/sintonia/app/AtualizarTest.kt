package tv.sintonia.app

import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config

/** O aviso de versão nova no celular e a parte Atualização das Configurações. Roda com -PupdateUrl apontando para qualquer endereço. */
@Config(sdk = [28], qualifiers = "w360dp-h780dp-port-xhdpi", application = TestApp::class)
class AtualizarTest : UiBase() {
    private fun poe(r: Release) = AppVm::class.java.getDeclaredMethod("setRelease", Release::class.java).apply { isAccessible = true }.invoke(vm, r)
    private fun quadro(n: String) { Thread.sleep(500); ui.waitForIdle(); ui.onAllNodes(isRoot()).onLast().captureRoboImage("build/shots/$n.png") }
    private fun toca(t: String) { ui.onAllNodes(hasClickAction() and (hasText(t) or hasAnyDescendant(hasText(t)))).onLast().performClick(); ui.waitForIdle() }

    @Test fun `aviso sobe e agora nao fecha`() {
        launch(); see("No ar agora"); ui.runOnIdle { poe(Release(BuildConfig.VERSION_CODE + 1, "1.0 beta 99", listOf("Primeira novidade", "Segunda novidade"), "https://exemplo.test/a.apk", "0".repeat(64))); vm.offer = true }
        see("Versão nova do Sintonia"); see("Primeira novidade"); see("Atualizar"); quadro("u01-aviso"); toca("Agora não"); until("fechou") { !vm.offer }
    }
}
