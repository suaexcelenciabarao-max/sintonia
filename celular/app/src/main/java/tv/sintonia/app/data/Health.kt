package tv.sintonia.app.data

import tv.sintonia.app.word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** De quem é o problema. */
enum class Blame { NONE, NET, PROVIDER, DEVICE }
data class Verdict(val blame: Blame, val title: String, val text: String)
/** Uma linha do painel. [ok]: verdadeiro bom, falso ruim, nulo atenção. */
data class Check(val name: String, val ok: Boolean?, val text: String)
/** [code]: resposta do servidor; 0 = nem respondeu. */
data class Probe(val ok: Boolean, val ms: Long, val code: Int = 0, val why: String = "", val active: Int = -1, val max: Int = 0, /** a conta foi recusada ou venceu */ val refused: Boolean = false)

/** Descobre se a falha é da internet, do provedor ou do aparelho. Nunca mostra endereços: eles levam usuário e senha. */
class Health(http: OkHttpClient, /** servidores grandes, que quase nunca caem */ private val anchors: List<String> = listOf("https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204"), private val speedUrl: String = "https://speed.cloudflare.com/__down?bytes=4000000") {
    private val http = http.newBuilder().cache(null).connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS).build()
    private fun request(u: String, agent: String) = Request.Builder().url(u).cacheControl(CacheControl.FORCE_NETWORK).header("User-Agent", agent.ifEmpty { DEFAULT_AGENT }).build()

    /** milissegundos até a resposta; nulo sem internet */
    suspend fun net(): Long? = coroutineScope { anchors.map { u -> async(Dispatchers.IO) { val t = System.nanoTime(); try { http.newCall(request(u, "")).execute().use { if (it.code < 500) (System.nanoTime() - t) / 1_000_000 else null } } catch (e: IOException) { null } } }.mapNotNull { it.await() }.minOrNull() }
    /** mega por segundo, baixando no máximo 4 MB; nulo se não deu para medir */
    suspend fun speed(): Int? = runInterruptible(Dispatchers.IO) { try { http.newCall(request(speedUrl, "")).execute().use { r -> if (!r.isSuccessful) return@use null; val i = r.body!!.byteStream(); val b = ByteArray(32_768); val t = System.nanoTime(); var n = 0L
        while (System.nanoTime() - t < 6_000_000_000) { val k = i.read(b); if (k < 0) break; n += k }; if (n < 200_000) null else (n * 8_000.0 / (System.nanoTime() - t)).toInt() } } catch (e: IOException) { null } }

    /** O servidor da lista responde e aceita a conta? [m3u]: o link é o próprio arquivo da lista. */
    suspend fun list(url: String, agent: String, m3u: Boolean): Probe = runInterruptible(Dispatchers.IO) { val t = System.nanoTime(); fun ms() = (System.nanoTime() - t) / 1_000_000
        if (url.toHttpUrlOrNull() == null) return@runInterruptible Probe(false, 0, why = "o endereço não é válido")
        try { http.newCall(request(url, agent)).execute().use { r ->
            if (!r.isSuccessful) return@use Probe(false, ms(), r.code, code(r.code), refused = r.code in listOf(401, 403))
            if (m3u) { val head = r.peekBody(4_096).string(); return@use if ("#EXT" in head) Probe(true, ms(), r.code) else Probe(false, ms(), r.code, "o servidor respondeu, mas não mandou a lista") }
            val u = try { JSONObject(r.body!!.string()).optJSONObject("user_info") } catch (e: JSONException) { null } ?: return@use Probe(false, ms(), r.code, "o servidor respondeu algo que não é a conta")
            val state = u.str("status"); val end = u.str("exp_date").toLongOrNull()?.times(1000)
            val why = if (u.optInt("auth", 1) == 0) "usuário ou senha não foram aceitos" else if (state.equals("Expired", true) || end != null && end < System.currentTimeMillis()) "a conta venceu" else if (state.isNotEmpty() && !state.equals("Active", true)) "a conta está bloqueada ou inativa" else ""
            Probe(why.isEmpty(), ms(), r.code, why, u.str("active_cons").toIntOrNull() ?: -1, u.str("max_connections").toIntOrNull() ?: 0, why.isNotEmpty())
        } } catch (e: IOException) { Probe(false, ms(), why = trouble(e)) } }

    /** Abre um canal por alguns segundos e vê se chega vídeo. */
    suspend fun channel(urls: List<String>, agent: String): Probe { var last = Probe(false, 0, why = "o canal não tem endereço")
        for (u in urls.take(2)) { last = runInterruptible(Dispatchers.IO) { val t = System.nanoTime(); fun ms() = (System.nanoTime() - t) / 1_000_000
            try { http.newCall(request(u, agent)).execute().use { r -> if (!r.isSuccessful) return@use Probe(false, ms(), r.code, code(r.code), refused = r.code in listOf(401, 403))
                val i = r.body!!.byteStream(); val b = ByteArray(16_384); var n = 0; var first = 0L; val want = if (".m3u8" in u) 20 else 120_000
                while (n < want && ms() < 9_000) { val k = i.read(b); if (k < 0) break; if (n == 0) first = ms(); n += k }
                if (n >= want) Probe(true, first, r.code) else Probe(false, ms(), r.code, if (n == 0) "o servidor aceitou, mas não mandou vídeo" else "o vídeo chega devagar demais") } }
            catch (e: IOException) { Probe(false, ms(), why = trouble(e)) } catch (e: IllegalArgumentException) { Probe(false, 0, why = "o endereço não é válido") } }
            if (last.ok) return last }
        return last }

    companion object {
        fun code(c: Int) = when (c) { 401, 403 -> "o acesso foi recusado: conta vencida ou limite de telas"; 404, 410 -> "o canal não existe mais no servidor"; 429 -> "o servidor recebeu pedidos demais"; 456, 458, 461 -> "o limite de telas da conta foi atingido"; in 500..599 -> "o servidor está com defeito (erro $c)"; else -> "o servidor respondeu com erro $c" }
        fun trouble(e: IOException) = when (e) { is java.net.UnknownHostException -> "o endereço do servidor não foi encontrado"; is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "o servidor não respondeu a tempo"; is java.net.ConnectException -> "o servidor não aceita conexão"; else -> "a conexão caiu no meio" }

        /** Junta tudo numa resposta só. [lists]: uma prova por lista; [channel]: nulo se não deu para testar. */
        fun judge(net: Long?, speed: Int?, lists: List<Pair<String, Probe>>, channel: Probe?, /** "" ou o que falta no aparelho */ device: String): Verdict {
            if (net == null) return Verdict(Blame.NET, "O problema é a internet", word("A TV não consegue sair para a internet. Confira o Wi-Fi, o cabo ou o roteador.", "O celular não consegue sair para a internet. Confira o Wi-Fi ou os dados móveis."))
            val bad = lists.filter { !it.second.ok }
            val rest = "Sua internet está funcionando."
            if (lists.isNotEmpty() && bad.size == lists.size) { val (n, p) = bad.first()
                return if (p.refused) Verdict(Blame.PROVIDER, "O problema é a conta no provedor", "$rest Em $n, ${p.why}. Fale com o provedor.") else Verdict(Blame.PROVIDER, "O problema é o provedor", "$rest O servidor de $n falhou: ${p.why}. Não é o aplicativo nem ${word("a sua TV", "o seu celular")}; costuma voltar sozinho.") }
            if (channel != null && !channel.ok) return Verdict(Blame.PROVIDER, "O problema é o provedor", "$rest O provedor responde, mas os canais não abrem: ${channel.why}.")
            if (speed != null && speed < 8) return Verdict(Blame.NET, "A internet está lenta", "Agora ela está em $speed mega. Canais em HD pedem uns 10, e em 4K, uns 25.")
            if (device.isNotEmpty()) return Verdict(Blame.DEVICE, "O aparelho está apertado", device)
            if (bad.isNotEmpty()) return Verdict(Blame.PROVIDER, "Uma das listas está com problema", "Em ${bad[0].first}, ${bad[0].second.why}. As outras estão funcionando.")
            if (channel != null && channel.ms > 5_000) return Verdict(Blame.PROVIDER, "O provedor está lento", "$rest Os canais abrem, mas o servidor demorou ${channel.ms / 1000} segundos para responder.")
            return Verdict(Blame.NONE, "Está tudo funcionando", "Internet, provedor e aparelho responderam bem. Se um canal só não abre, o problema é dele: tente outra versão.")
        }
    }
}
