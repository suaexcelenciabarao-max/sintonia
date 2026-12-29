package tv.sintonia.app

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.sintonia.app.data.*
import java.io.File
import java.nio.file.Files

/** Guarda as gravações no computador como um vídeo MP4 comum, que abre em qualquer programa. */
object Keep {
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main); private val turn = Mutex(); private var waiting by mutableIntStateOf(0)
    /** a gravação que está virando MP4 agora, e quanto falta */
    var now by mutableStateOf<Long?>(null); private set
    var done by mutableIntStateOf(0); private set
    val busy get() = waiting > 0
    /** trechos que vão para o celular: esses não passam por aqui */
    val phone = HashSet<Long>()
    var say: (String) -> Unit = {}

    val downloads: File get() { val t = System.getProperty("sintonia.videos"); if (t != null) return File(t, "Downloads")
        return File(try { com.sun.jna.platform.win32.Shell32Util.getKnownFolderPath(com.sun.jna.platform.win32.KnownFolders.FOLDERID_Downloads) } catch (e: com.sun.jna.platform.win32.Win32Exception) { System.getProperty("user.home") + "\\Downloads" }) }
    fun label(d: File) = if (d == downloads) "Downloads" else d.path
    fun show(f: File) { if (f.exists()) ProcessBuilder("explorer.exe", "/select,", f.path).start() else say("O arquivo não está mais lá.") }

    private fun free(dir: File, title: String, at: Long, tail: String): File { val name = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex(" +"), " ").trim().trimEnd('.').take(80).ifEmpty { "Gravação" } + java.text.SimpleDateFormat(" dd-MM-yyyy HH'h'mm").format(java.util.Date(at)) + tail
        return generateSequence(1) { it + 1 }.map { File(dir, name + (if (it == 1) "" else " ($it)") + ".mp4") }.first { !it.exists() } }

    /** A gravação que acabou: vira MP4 na mesma pasta e fica no lugar da original. */
    fun finish(r: Recording) = go(r, File(r.file).parentFile, 0, null, true)
    /** Uma cópia, inteira ou só um trecho, em Downloads. A gravação não muda. */
    fun copy(r: Recording, start: Long = 0, length: Long? = null) { say("Guardando o vídeo em Downloads…"); go(r, downloads, start, length, false) }

    private fun go(r: Recording, dir: File, start: Long, length: Long?, swap: Boolean) { waiting++; work.launch { try { turn.withLock {
        val from = File(r.file); val half = File(App.it.cacheDir, "guardar/${r.id}.mp4")
        try { withContext(Dispatchers.IO) { half.parentFile.mkdirs(); half.delete(); dir.mkdirs() }
            if (from.length() * 12 / 10 + 50_000_000 > minOf(half.parentFile.usableSpace, dir.usableSpace)) throw java.io.IOException("falta espaço no computador")
            now = r.id; done = 0; if (start > 0 || length != null || !Cutter.pack(from, half) { done = it }) Cutter.cut(from, half, start, length, (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)) { done = it }
            val to = withContext(Dispatchers.IO) { free(dir, r.title, r.start, if (swap || start == 0L && length == null) "" else " trecho").also { Files.move(half.toPath(), it.toPath()) } }
            if (swap) { val dao = App.it.repo.dao; val old = dao.recording(r.id)
                // Apagada enquanto era preparada: não sobra nada.
                if (old == null) { to.delete(); return@withLock }; dao.saveRecording(old.copy(file = to.path, bytes = to.length())); drop(from) }
            say("Vídeo guardado em ${label(dir)}: ${to.name}"); Tray.show("Vídeo guardado em ${label(dir)}", to.name)
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w("Guardar", "falhou", e); half.delete()
            say(if (swap) "A gravação está em ${label(dir)}, mas não consegui passar para MP4: ${e.message}." else "Não consegui guardar o vídeo: ${e.message}.") }
    } } finally { now = null; waiting-- } } }
    /** O canal na tela pode ainda estar lendo a gravação: espera ele soltar o arquivo. */
    private fun drop(f: File) { if (f.delete() || !f.exists()) return; tv.sintonia.janela.Shut.todo += { f.delete() }; work.launch { while (f.exists()) { delay(5_000); f.delete() } } }
}
