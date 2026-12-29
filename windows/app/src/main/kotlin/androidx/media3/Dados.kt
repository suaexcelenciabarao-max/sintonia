package androidx.media3.datasource

import android.net.Uri
import okhttp3.Call
import okhttp3.Request
import java.io.IOException
import java.io.InputStream

class DataSpec(val uri: Uri, val position: Long = 0) { fun buildUpon() = Builder(uri, position); class Builder(private val u: Uri, private var p: Long) { fun setPosition(x: Long) = apply { p = x }; fun build() = DataSpec(u, p) } }
interface TransferListener
interface DataSource { fun addTransferListener(l: TransferListener); fun open(s: DataSpec): Long; fun read(b: ByteArray, off: Int, n: Int): Int; fun getUri(): Uri?; fun getResponseHeaders(): Map<String, List<String>> = emptyMap(); fun close()
    interface Factory { fun createDataSource(): DataSource } }
abstract class BaseDataSource(network: Boolean) : DataSource { override fun addTransferListener(l: TransferListener) {}; protected fun transferInitializing(s: DataSpec) {}; protected fun transferStarted(s: DataSpec) {}; protected fun bytesTransferred(n: Int) {}; protected fun transferEnded() {} }
val DataSource.uri: Uri? get() = getUri()
val DataSource.responseHeaders: Map<String, List<String>> get() = getResponseHeaders()
object HttpDataSource { class InvalidResponseCodeException(val responseCode: Int) : IOException("HTTP $responseCode") }

/** Uma conexão com o provedor, que pode ser fechada de outra linha a qualquer momento. */
class OkHttpDataSource(private val http: Call.Factory, private val agent: String) : BaseDataSource(true) {
    class Factory(private val http: Call.Factory) : DataSource.Factory { @Volatile var agent = ""; private set
        fun setUserAgent(s: String?) = apply { agent = s.orEmpty() }
        override fun createDataSource(): DataSource = OkHttpDataSource(http, agent) }
    @Volatile private var call: Call? = null; private var body: InputStream? = null; private var at: Uri? = null
    override fun open(s: DataSpec): Long { at = s.uri
        val c = http.newCall(Request.Builder().url(s.uri.toString()).apply { if (agent.isNotEmpty()) header("User-Agent", agent); if (s.position > 0) header("Range", "bytes=${s.position}-") }.build()); call = c
        val r = c.execute(); if (!r.isSuccessful) { r.close(); throw HttpDataSource.InvalidResponseCodeException(r.code) }
        body = r.body!!.byteStream(); return r.body!!.contentLength() }
    override fun read(b: ByteArray, off: Int, n: Int): Int = (body ?: throw IOException("fechado")).read(b, off, n)
    override fun getUri(): Uri? = at
    override fun close() { call?.cancel(); try { body?.close() } catch (_: IOException) { } catch (_: RuntimeException) { }; body = null }
}
