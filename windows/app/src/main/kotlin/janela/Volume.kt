package tv.sintonia.janela

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** O volume do programa, separado do volume do Windows. Vale para tudo o que toca. */
object Volume { private val prefs get() = tv.sintonia.app.App.it.prefs
    var level by mutableIntStateOf(prefs.getInt("volume", 100)); private set
    var quiet by mutableStateOf(false); private set
    var turn by mutableIntStateOf(0); private set
    var at = 0L; private set
    val shown get() = if (quiet) 0 else level
    val icon get() = if (shown == 0) Icons.Rounded.VolumeOff else if (shown < 50) Icons.Rounded.VolumeDown else Icons.Rounded.VolumeUp
    /** Aumentar com o som desligado volta para onde estava. */
    fun step(d: Int) = if (quiet && d > 0) to(level.coerceAtLeast(d)) else to(shown + d)
    fun to(v: Int) { quiet = false; level = v.coerceIn(0, 100); prefs.edit().putInt("volume", level).apply(); tell() }
    fun mute() { quiet = !quiet; if (!quiet && level == 0) level = 50; tell() }
    private fun tell() { at = System.nanoTime(); turn++; Playing.all.forEach { it.sound() } } }
