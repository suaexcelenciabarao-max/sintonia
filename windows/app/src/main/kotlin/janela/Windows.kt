package tv.sintonia.janela

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window

private interface Dwm : StdCallLibrary { fun DwmSetWindowAttribute(h: Pointer, a: Int, v: Pointer, n: Int): Int }
private interface Kernel : StdCallLibrary { fun SetThreadExecutionState(f: Int): Int }
/** O que é só do Windows. */
object Win {
    private val dwm by lazy { Native.load("dwmapi", Dwm::class.java) }; private val kernel by lazy { Native.load("kernel32", Kernel::class.java) }
    /** Barra do título escura, da cor do programa. */
    fun dark(w: Window) = try { val h = Native.getWindowPointer(w); val m = Memory(4); m.setInt(0, 1); dwm.DwmSetWindowAttribute(h, 20, m, 4); m.setInt(0, 0x00120D0B); dwm.DwmSetWindowAttribute(h, 35, m, 4); m.setInt(0, 0x00B8AEA6); dwm.DwmSetWindowAttribute(h, 36, m, 4); Unit } catch (e: Throwable) { }
    private const val FRAME = 0x00C00000 or 0x00040000
    /** Tela cheia sem a barra do título nem as bordas: o sistema de janelas às vezes as deixava. Verdadeiro se precisou tirar. */
    fun bare(w: Window): Boolean = try { val u = com.sun.jna.platform.win32.User32.INSTANCE; val h = com.sun.jna.platform.win32.WinDef.HWND(Native.getWindowPointer(w)); val s = u.GetWindowLong(h, -16)
        if (s and FRAME == 0) false else { u.SetWindowLong(h, -16, s and FRAME.inv()); val m = u.MonitorFromWindow(h, 2); val i = com.sun.jna.platform.win32.WinUser.MONITORINFO(); u.GetMonitorInfo(m, i); val r = i.rcMonitor
            fit(h, r); true } } catch (e: Throwable) { false }
    /** O Java só refaz a conta do espaço da moldura quando o tamanho muda: um ponto a menos e de volta. */
    private fun fit(h: com.sun.jna.platform.win32.WinDef.HWND, r: com.sun.jna.platform.win32.WinDef.RECT) { for (less in intArrayOf(1, 0)) com.sun.jna.platform.win32.User32.INSTANCE.SetWindowPos(h, null, r.left, r.top, r.right - r.left, r.bottom - r.top - less, 0x0020 or 0x0004 or 0x0010) }
    /** A moldura de volta, se ela não voltou sozinha. */
    fun framed(w: Window) = try { val u = com.sun.jna.platform.win32.User32.INSTANCE; val h = com.sun.jna.platform.win32.WinDef.HWND(Native.getWindowPointer(w)); val s = u.GetWindowLong(h, -16)
        if (s and FRAME != FRAME) { u.SetWindowLong(h, -16, s or FRAME); val r = com.sun.jna.platform.win32.WinDef.RECT(); u.GetWindowRect(h, r); fit(h, r) }; Unit } catch (e: Throwable) { }
    private var awake = false
    /** Com vídeo tocando, o computador não apaga a tela nem dorme. Chamar sempre na linha da tela. */
    fun awake(on: Boolean) { if (on == awake) return; awake = on; try { kernel.SetThreadExecutionState(if (on) 0x80000003.toInt() else 0x80000000.toInt()) } catch (e: Throwable) { } }
}
/** Todo player tocando agora, em qualquer janela. */
object Playing { val all = java.util.concurrent.CopyOnWriteArraySet<androidx.media3.exoplayer.ExoPlayer>(); val any get() = all.any { it.isPlaying } }
