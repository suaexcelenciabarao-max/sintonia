package tv.sintonia.app

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Uma versão publicada na página do Sintonia. */
data class Release(val code: Int, val name: String, val notes: List<String>, val file: String, val sha: String) {
    companion object {
        /** {"versionCode":241,"version":"1.0 beta 2","notes":["..."],"exe":"https://...","sha256":"..."} */
        fun of(json: String, safe: Boolean = true): Release? = try { val o = JSONObject(json); val n = o.optJSONArray("notes"); val exe = o.getString("exe"); val sha = o.getString("sha256").lowercase()
            if (safe && !exe.startsWith("https://") || !Regex("[0-9a-f]{64}").matches(sha)) null else Release(o.getInt("versionCode"), o.getString("version"), (0 until (n?.length() ?: 0)).map { n!!.getString(it) }.take(5), exe, sha) } catch (e: JSONException) { null }
    }
}

/** Procura, baixa e entrega ao instalador uma versão nova. O arquivo só é usado se a conferência bater com a do aviso. */
class Updater(c: Context, http: OkHttpClient) {
    private val trial = if (System.getProperty("sintonia.teste") != null) System.getProperty("sintonia.atualiza") else null
    private val url = trial ?: BuildConfig.UPDATE_URL
    private val http = http.newBuilder().cache(null).callTimeout(0, TimeUnit.MILLISECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val folder = File(c.cacheDir, "atualizacao"); private val file = File(folder, "Sintonia-Windows.exe")
    val enabled get() = url.isNotEmpty(); val alone = true; fun allowed() = true; fun askAllowed() = true

    suspend fun look(): Release? = withContext(Dispatchers.IO) { if (!enabled) return@withContext null
        val r = http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); Release.of(r.body!!.string().take(20_000), trial == null) }?.takeIf { it.code > BuildConfig.VERSION_CODE }
        if (r == null) { ready = null; file.delete() }; r }

    /** Baixa e confere. Um arquivo já baixado e certo não é baixado de novo. */
    suspend fun fetch(v: Release, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        folder.mkdirs(); if (file.exists() && hash(file) == v.sha) { ready = file; return@withContext file }; ready = null; val part = File(folder, "baixando")
        http.newCall(Request.Builder().url(v.file).build()).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); val b = r.body!!; val all = b.contentLength(); if (all > MAX) throw IOException("grande demais")
            var n = 0L; var told = -1; val buf = ByteArray(256 * 1024)
            part.outputStream().use { o -> b.byteStream().use { i -> while (true) { val k = i.read(buf); if (k < 0) break; ensureActive(); o.write(buf, 0, k); n += k; if (n > MAX) throw IOException("grande demais"); if (all > 0) (n * 100 / all).toInt().let { p -> if (p > told) { told = p; progress(p) } } } } } }
        if (hash(part) != v.sha) { part.delete(); throw IOException("arquivo incompleto") }
        file.delete(); if (!part.renameTo(file)) throw IOException("não deu para guardar"); ready = file; file }
    private fun hash(f: File): String { val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(256 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().joinToString("") { "%02x".format(it) } }

    /** Pelo botão: o instalador abre, fecha este programa, troca a versão e abre de novo. Sozinho ([silent]), só troca quando a pessoa fecha o programa: veja [closing]. */
    suspend fun install(f: File, silent: Boolean = false): Unit = withContext(Dispatchers.IO) { if (!silent) { ready = null; run(f, "/atualiza") } }

    companion object { private const val MAX = 500L * 1024 * 1024; var failed: ((String) -> Unit)? = null; var refused: (() -> Unit)? = null
        /** já baixada e conferida, esperando o programa fechar */
        @Volatile private var ready: File? = null
        private fun run(f: File, how: String) { ProcessBuilder(f.path, how, "/pasta=" + tv.sintonia.janela.Pasta.program("").path).directory(f.parentFile).start() }
        /** O programa está fechando: é a hora de trocar a versão, sem perguntar nada. */
        fun closing(allowed: Boolean) { val f = ready ?: return; ready = null; if (allowed && f.exists()) try { run(f, "/calado") } catch (e: IOException) { Log.w("Atualizacao", "não abriu o instalador: ${e.message}") } } }
}
