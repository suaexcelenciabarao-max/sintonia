package tv.sintonia.janela

import java.awt.Robot
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.SwingUtilities

/** Só para os testes (-Dsintonia.teste=pasta): recebe teclas e cliques por arquivo e guarda a tela, sem mexer no mouse da pessoa. */
object Test { var vm: tv.sintonia.app.AppVm? = null; val shots = HashMap<String, java.awt.Window>()
    fun start(w: java.awt.Window, name: String = "principal") { val dir = File(System.getProperty("sintonia.teste") ?: return); shots[name] = w; if (name != "principal") return
        kotlin.concurrent.thread(isDaemon = true) { val f = File(dir, "comando.txt"); while (true) { Thread.sleep(60); if (!f.exists()) continue; Thread.sleep(30); val l = f.readLines(); f.delete()
            for (c in l) try { run(c.trim(), dir) } catch (e: Exception) { File(dir, "resposta.txt").appendText("ERRO $c: $e\n") }; File(dir, "pronto.txt").writeText("ok") } } }
    private var at = "principal"
    private fun run(c: String, dir: File) { val (a, b) = (c.split(' ', limit = 2) + "").let { it[0] to it[1] }; val w = shots[at] ?: shots["principal"]!!
        val pane = (w as javax.swing.RootPaneContainer).contentPane; val t = find(pane) ?: pane
        when (a) { "" -> {}
            "sai" -> { File(dir, "pronto.txt").writeText("ok"); Shut.run(); Runtime.getRuntime().halt(0) }; "minimiza" -> SwingUtilities.invokeAndWait { (w as java.awt.Frame).let { f -> f.extendedState = f.extendedState or java.awt.Frame.ICONIFIED } }
            "restaura" -> SwingUtilities.invokeAndWait { Desk.raise++ }
            "aviso" -> SwingUtilities.invokeAndWait { val g = b == "gol"; tv.sintonia.app.Reminders.cards += tv.sintonia.app.data.Reminder(key = if (g) "gol9" else "x9", title = if (g) "Gol: Flamengo!" else "Flamengo x Palmeiras", label = if (g) "Flamengo 1 x 0 Palmeiras" else "Brasileirão", start = System.currentTimeMillis() + 300_000, sourceId = 1, rid = "101", channel = "ESPN 2 HD", auto = false) }
            // A janela deixa de ouvir o mouse de verdade: a pessoa pode usar o computador durante o teste.
            "surda" -> com.sun.jna.Function.getFunction("user32", "EnableWindow").invokeInt(arrayOf(com.sun.jna.Native.getWindowPointer(w), 0))
            "janelas" -> File(dir, "resposta.txt").appendText(shots.filter { it.value.isDisplayable }.map { "${it.key}=${it.value.bounds}" }.joinToString("\n") + "\n")
            "mede" -> { val p = Playing.all.filterIsInstance<androidx.media3.exoplayer.ExoPlayer>().lastOrNull { it.frame != null }; File(dir, "resposta.txt").appendText(Meter.run(b.toLong()) { p?.frame } + "\n") }
            "inteira" -> { val s = shot(w); val im = java.awt.image.BufferedImage(w.width, w.height, 1); im.createGraphics().drawImage(s, 0, 0, null); javax.imageio.ImageIO.write(im, "png", File(dir, "$b.png")) }
            "maximiza" -> SwingUtilities.invokeAndWait { (w as androidx.compose.ui.awt.ComposeWindow).placement = if (b == "nao") androidx.compose.ui.window.WindowPlacement.Floating else androidx.compose.ui.window.WindowPlacement.Maximized }
            "estado" -> SwingUtilities.invokeAndWait { val x = w as androidx.compose.ui.awt.ComposeWindow; File(dir, "resposta.txt").appendText("$b: ${x.placement} cheia=${Desk.full} min=${x.isMinimized} ${x.bounds.let { r -> "${r.x},${r.y} ${r.width}x${r.height}" }} dentro=${t.width}x${t.height}\n") }
            "espera" -> Thread.sleep(b.toLong()); "janela" -> at = b
            "tecla" -> { val (k, n) = b.split(' ').let { it[0] to (it.getOrNull(1)?.toInt() ?: 1) }; repeat(n) { key(t, KEYS[k] ?: KeyEvent.getExtendedKeyCodeForChar(k[0].code), k); Thread.sleep(140) } }
            "segura" -> { val k = KEYS[b]!!; repeat(12) { send(t, KeyEvent.KEY_PRESSED, k); Thread.sleep(50) }; send(t, KeyEvent.KEY_RELEASED, k) }
            "texto" -> b.forEach { ch -> SwingUtilities.invokeAndWait { KM.redispatch(t, KeyEvent(t, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, 0, ch)) }; Thread.sleep(25) }
            "mouse", "clique", "direito", "duplo", "roda", "arrasta" -> { val p = b.split(' '); val x = p[0].toInt() * t.width / 1920; val y = p[1].toInt() * t.height / 1080
                fun m(id: Int, bt: Int = 0, mask: Int = 0, n: Int = 0) = SwingUtilities.invokeAndWait { val s = t.locationOnScreen; t.dispatchEvent(MouseEvent(t, id, System.currentTimeMillis(), mask, x, y, s.x + x, s.y + y, n, false, bt)) }
                m(MouseEvent.MOUSE_MOVED); Thread.sleep(60)
                if (a == "roda") SwingUtilities.invokeAndWait { t.dispatchEvent(java.awt.event.MouseWheelEvent(t, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, x, y, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, p[2].toInt())) }
                if (a == "arrasta") { val to = p[2].toInt() * t.width / 1920; fun d(id: Int, xx: Int, mask: Int) = SwingUtilities.invokeAndWait { val s = t.locationOnScreen; t.dispatchEvent(MouseEvent(t, id, System.currentTimeMillis(), mask, xx, y, s.x + xx, s.y + y, 1, false, if (id == MouseEvent.MOUSE_DRAGGED) 0 else 1)) }
                    d(MouseEvent.MOUSE_PRESSED, x, InputEvent.BUTTON1_DOWN_MASK); for (n in 1..12) { Thread.sleep(16); d(MouseEvent.MOUSE_DRAGGED, x + (to - x) * n / 12, InputEvent.BUTTON1_DOWN_MASK) }; d(MouseEvent.MOUSE_RELEASED, to, 0) }
                val bt = if (a == "direito") 3 else 1; val mask = if (bt == 3) InputEvent.BUTTON3_DOWN_MASK else InputEvent.BUTTON1_DOWN_MASK
                if (a == "clique" || a == "direito" || a == "duplo") repeat(if (a == "duplo") 2 else 1) { m(MouseEvent.MOUSE_PRESSED, bt, mask, it + 1); Thread.sleep(40); m(MouseEvent.MOUSE_RELEASED, bt, 0, it + 1); Thread.sleep(60) } }
            // Puxa pelo ponto x,y da janela (em pontos dela) e anda dx,dy na tela.
            "puxa" -> { val (x, y, dx, dy) = b.split(' ').map { it.toInt() }; val o = t.locationOnScreen
                fun d(id: Int, k: Int, mask: Int, bt: Int) = SwingUtilities.invokeAndWait { val s = t.locationOnScreen; val ax = o.x + x + dx * k / 12; val ay = o.y + y + dy * k / 12; t.dispatchEvent(MouseEvent(t, id, System.currentTimeMillis(), mask, ax - s.x, ay - s.y, ax, ay, 1, false, bt)) }
                d(MouseEvent.MOUSE_MOVED, 0, 0, 0); Thread.sleep(60); d(MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK, 1); for (k in 1..12) { Thread.sleep(16); d(MouseEvent.MOUSE_DRAGGED, k, InputEvent.BUTTON1_DOWN_MASK, 0) }; d(MouseEvent.MOUSE_RELEASED, 12, 0, 1); Thread.sleep(120) }
            "foto" -> { val r = w.bounds; val o = t.locationOnScreen; val im = java.awt.image.BufferedImage(t.width, t.height, 1); val g = im.createGraphics(); g.drawImage(shot(w), r.x - o.x, r.y - o.y, null); g.dispose(); javax.imageio.ImageIO.write(im, "png", File(dir, "$b.png")) }
            "tamanho" -> SwingUtilities.invokeAndWait { val (x, y, ww, h) = b.split(' ').map { it.toInt() }; w.setBounds(x, y, ww, h) }
            "vm" -> SwingUtilities.invokeAndWait { File(dir, "resposta.txt").appendText(vm!!.let { v -> "tela=${v.stack.toList()} cheia=${v.fullscreen} mini=${v.mini} canal=${v.live.channel?.name} estado=${v.live.status} msg=${v.message} ocupado=${v.busy}\n" }) } } }
    private val KEYS = mapOf("cima" to KeyEvent.VK_UP, "baixo" to KeyEvent.VK_DOWN, "esq" to KeyEvent.VK_LEFT, "dir" to KeyEvent.VK_RIGHT, "ok" to KeyEvent.VK_ENTER, "esc" to KeyEvent.VK_ESCAPE, "espaco" to KeyEvent.VK_SPACE, "f11" to KeyEvent.VK_F11, "tab" to KeyEvent.VK_TAB, "pgup" to KeyEvent.VK_PAGE_UP, "pgdn" to KeyEvent.VK_PAGE_DOWN, "apaga" to KeyEvent.VK_BACK_SPACE)
    private object KM { fun redispatch(t: java.awt.Component, e: KeyEvent) { t.dispatchEvent(e) } }
    private fun find(c: java.awt.Container): java.awt.Component? { for (x in c.components) { if (x is java.awt.Canvas || x.javaClass.name.contains("SkiaLayer") || x.javaClass.name.contains("HardwareLayer")) return if (x is java.awt.Container) find(x) ?: x else x; if (x is java.awt.Container) find(x)?.let { return it } }; return null }
    private fun send(t: java.awt.Component, id: Int, k: Int) = SwingUtilities.invokeAndWait { val e = KeyEvent(t, id, System.currentTimeMillis(), 0, k, KeyEvent.CHAR_UNDEFINED); if (shots[at]!!.isFocused || !Desk.key(e, Desk.windows[shots[at]!!] ?: Back.MAIN)) t.dispatchEvent(e) }
    private fun key(t: java.awt.Component, k: Int, name: String) { send(t, KeyEvent.KEY_PRESSED, k); Thread.sleep(40); send(t, KeyEvent.KEY_RELEASED, k) }
    /** a janela como o Windows a desenhou, mesmo por baixo de outras */
    private fun shot(w: java.awt.Window): java.awt.Image { val h = com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Native.getWindowPointer(w)); val u = com.sun.jna.platform.win32.User32.INSTANCE; val g = com.sun.jna.platform.win32.GDI32.INSTANCE; val ww = w.width; val hh = w.height
        val dc = u.GetDC(null); val mem = g.CreateCompatibleDC(dc); val bmp = g.CreateCompatibleBitmap(dc, ww, hh); val old = g.SelectObject(mem, bmp); u.PrintWindow(h, mem, 2)
        val bi = com.sun.jna.platform.win32.WinGDI.BITMAPINFO(); bi.bmiHeader.biWidth = ww; bi.bmiHeader.biHeight = -hh; bi.bmiHeader.biPlanes = 1; bi.bmiHeader.biBitCount = 32; val buf = com.sun.jna.Memory(ww * hh * 4L); g.GetDIBits(dc, bmp, 0, hh, buf, bi, 0)
        val im = java.awt.image.BufferedImage(ww, hh, 1); im.setRGB(0, 0, ww, hh, buf.getIntArray(0, ww * hh), 0, ww); g.SelectObject(mem, old); g.DeleteObject(bmp); g.DeleteDC(mem); u.ReleaseDC(null, dc); return im }
}
