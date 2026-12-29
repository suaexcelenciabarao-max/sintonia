package tv.sintonia.app

import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Uma versão publicada. O endereço do arquivo pode ser só o nome dele, ao lado do aviso. */
data class Release(val code: Int, val name: String, val notes: List<String>, val apk: String, val sha: String) {
    companion object {
        /** {"versionCode":11,"version":"0.9.0","notes":["..."],"apk":"Sintonia.apk","sha256":"..."} */
        fun of(json: String, from: String): Release? = try { val o = JSONObject(json); val n = o.optJSONArray("notes")
            val apk = from.toHttpUrlOrNull()?.resolve(o.getString("apk"))?.toString(); val sha = o.getString("sha256").lowercase()
            if (apk == null || !Regex("[0-9a-f]{64}").matches(sha)) null else Release(o.getInt("versionCode"), o.getString("version"), (0 until (n?.length() ?: 0)).map { n!!.getString(it) }.take(5), apk, sha) } catch (e: JSONException) { null }
    }
}

/** Procura, baixa e entrega ao Android uma versão nova. O Android só aceita se ela tiver a mesma assinatura desta. */
class Updater(private val ctx: Context, http: OkHttpClient, private val url: String = BuildConfig.UPDATE_URL) {
    private val http = http.newBuilder().cache(null).build()
    val enabled get() = url.isNotEmpty()
    private val file get() = File(ctx.cacheDir, "atualizacao/sintonia.apk")

    suspend fun look(): Release? = withContext(Dispatchers.IO) { if (!enabled) return@withContext null
        http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); Release.of(r.body!!.string().take(20_000), url) }?.takeIf { it.code > BuildConfig.VERSION_CODE } }

    /** Baixa e confere. Um arquivo já baixado e certo não é baixado de novo. */
    suspend fun fetch(v: Release, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val f = file; f.parentFile!!.mkdirs(); if (f.exists() && hash(f) == v.sha) return@withContext f
        http.newCall(Request.Builder().url(v.apk).build()).execute().use { r -> if (!r.isSuccessful) throw IOException("HTTP ${r.code}"); val b = r.body!!; val all = b.contentLength(); if (all > MAX) throw IOException("grande demais")
            var n = 0L; var told = -1; val buf = ByteArray(64 * 1024)
            f.outputStream().use { o -> b.byteStream().use { i -> while (true) { val k = i.read(buf); if (k < 0) break; ensureActive(); o.write(buf, 0, k); n += k; if (n > MAX) throw IOException("grande demais"); if (all > 0) (n * 100 / all).toInt().let { p -> if (p >= told + 5) { told = p; progress(p) } } } } } }
        if (hash(f) != v.sha) { f.delete(); throw IOException("arquivo incompleto") }; f
    }
    private fun hash(f: File): String { val d = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().joinToString("") { "%02x".format(it) } }

    fun allowed() = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()
    fun askAllowed(): Boolean = try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: ActivityNotFoundException) { false }
    /** A partir do Android 12, um app já liberado para instalar pode trocar a si mesmo sem perguntar. */
    val alone get() = Build.VERSION.SDK_INT >= 31 && allowed()
    /** Quem decide se pergunta, e quem instala, é o Android. [silent]: se ele quiser perguntar, desiste e deixa para o botão. */
    suspend fun install(f: File, silent: Boolean = false) = withContext(Dispatchers.IO) { quiet = silent
        val p = ctx.packageManager.packageInstaller; val id = p.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) })
        p.openSession(id).use { s -> s.openWrite("sintonia", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender) }
    }
    companion object { private const val MAX = 200L * 1024 * 1024; var failed: ((String) -> Unit)? = null
        /** a instalação em curso começou sozinha */
        @Volatile internal var quiet = false
        /** não deu para instalar sozinho */
        var refused: (() -> Unit)? = null }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> { if (Updater.quiet) { Updater.refused?.invoke(); runCatching { c.packageManager.packageInstaller.abandonSession(i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0)) }; return }
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                try { c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) { Updater.failed?.invoke(word("Esta TV não deixou abrir o instalador.", "Este celular não deixou abrir o instalador.")) } }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> { android.util.Log.w("Atualizacao", "falhou: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"); if (Updater.quiet) Updater.refused?.invoke() else Updater.failed?.invoke("O Android não aceitou a atualização. O app continua como estava.") }
        }
    }
}
