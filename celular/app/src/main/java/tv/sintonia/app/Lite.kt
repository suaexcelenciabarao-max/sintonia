package tv.sintonia.app

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer

/**
 * Velocidade da internet, tirada do que o app já está baixando: nenhum teste gasta dados.
 * Uma medida nunca passa da velocidade real, então vale a maior dos últimos três minutos. Só há prova de lentidão quando
 * as imagens dos servidores grandes demoram: um canal chega no ritmo dele, e o provedor pode ser lento com a internet boa.
 */
class Meter(private val now: () -> Long = SystemClock::elapsedRealtime) {
    /** FLOW: canais, filmes e listas. BURST: imagens. TRUSTED: imagens de um servidor sabidamente rápido. */
    enum class Kind { FLOW, BURST, TRUSTED }
    private class Cell(val at: Long) { var flow = 0L; var burst = 0L; var busy = 0L; var trusted = 0L
        val rate get() = flow * 8.0 / 1_000 + if (burst < 60_000) 0.0 else burst * 8.0 / maxOf(busy, 50) }
    private val cells = ArrayDeque<Cell>(); private var busy = 0; private var trusted = 0; private var last = 0L
    private fun step(): Cell { val t = now()
        val c = cells.lastOrNull()?.takeIf { it.at == t / 1_000 } ?: Cell(t / 1_000).also { cells.addLast(it); while (cells.first().at < it.at - SPAN) cells.removeFirst() }
        if (busy > 0) c.busy += t - last; if (trusted > 0) c.trusted += t - last; last = t; return c }
    @Synchronized fun enter(k: Kind) { step(); if (k != Kind.FLOW) busy++; if (k == Kind.TRUSTED) trusted++ }
    @Synchronized fun leave(k: Kind, bytes: Long) { val c = step(); if (k != Kind.FLOW) busy--; if (k == Kind.TRUSTED) trusted--; if (bytes > 0) { if (k == Kind.FLOW) c.flow += bytes else c.burst += bytes } }
    /** em mega por segundo; zero enquanto quase nada foi baixado */
    @Synchronized fun speed(): Int { step(); return (cells.maxOf { it.rate } / 1_000).toInt() }
    /** já esperou por imagens o bastante para a medida baixa ser da internet, e não de uma imagem pequena */
    @Synchronized fun sure(): Boolean { step(); return cells.sumOf { it.trusted } >= 4_000 }
    private companion object { const val SPAN = 180 }
}

/** Conta os bytes na passagem. [images]: a conexão que só baixa imagens. */
class Metered(private val meter: Meter, private val images: Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val r = chain.proceed(chain.request()); val b = r.body ?: return r; val host = chain.request().url.host
        val kind = if (!images) Meter.Kind.FLOW else if (FAST.any { host == it || host.endsWith(".$it") }) Meter.Kind.TRUSTED else Meter.Kind.BURST
        val src = object : ForwardingSource(b.source()) { override fun read(sink: Buffer, byteCount: Long): Long { var n = 0L; meter.enter(kind); try { n = super.read(sink, byteCount); return n } finally { meter.leave(kind, n) } } }.buffer()
        return r.newBuilder().body(object : ResponseBody() { override fun contentType() = b.contentType(); override fun contentLength() = b.contentLength(); override fun source(): BufferedSource = src }).build()
    }
    private companion object { val FAST = listOf("tmdb.org", "ytimg.com", "metahub.space", "espncdn.com", "media-amazon.com", "tvmaze.com") }
}

/** Modo leve: com a internet ruim ou o aparelho pesado, o app deixa de fazer sozinho o que baixa ou anima. */
class Lite(private val prefs: SharedPreferences, private val meter: Meter, private val now: () -> Long = SystemClock::elapsedRealtime) {
    enum class Mode(val label: String) { AUTO("Automático"), LIGHT("Sempre leve"), FULL("Sempre completo") }
    enum class Why { NET, STALLS, DEVICE }
    private var chosen by mutableStateOf(Mode.entries.firstOrNull { it.name == prefs.getString("lite", "") } ?: Mode.AUTO)
    var mode: Mode get() = chosen; set(v) { chosen = v; prefs.edit().putString("lite", v.name).apply() }
    var why by mutableStateOf<Why?>(null); private set
    val on get() = chosen == Mode.LIGHT || chosen == Mode.AUTO && why != null
    /** mega por segundo; zero: ainda não deu para medir */
    var speed by mutableIntStateOf(0); private set
    /** nem uma versão pesada de canal passaria bem */
    val lean get() = chosen != Mode.FULL && (why == Why.STALLS || why == Why.NET && speed < 5)
    private var bad = 0L; private val stalls = ArrayDeque<Long>()
    private val born = now(); /** desde quando a internet está lenta sem parar */ private var slowFrom = 0L
    /** quando o aparelho pesado ligou o modo leve, e por quanto tempo ele vale */
    private var since = 0L; private var hold = REST

    /** Chamado de tempos em tempos. Devolve o aviso, quando o modo muda. */
    fun tick(): String? {
        val t = now(); speed = meter.speed(); val slow = meter.sure() && speed < LOW
        if (slow) { bad = t; if (slowFrom == 0L) slowFrom = t } else slowFrom = 0
        if (chosen != Mode.AUTO) return null
        when (why) {
            // Uma medida ruim não basta: só vale lentidão que dura um minuto inteiro.
            null -> { if (!slow || t - slowFrom < 60_000) return null; why = Why.NET; return "Internet lenta: parei os trailers e as imagens pesadas por enquanto. Volta sozinho quando melhorar." }
            Why.DEVICE -> { if (t - since < hold) return null; hold = minOf(hold * 2, 30 * 60_000L); heavy = 0; why = null; return "O aparelho folgou: animações e trailers de volta." }
            // Entra abaixo de 10 e só sai com 15: no meio do caminho fica como está, para não ficar trocando.
            else -> { if (t - bad < CALM || speed < HIGH && t - bad < 5 * CALM) return null; why = null; stalls.clear(); return "A internet melhorou: trailers e imagens de volta." }
        }
    }
    /** O vídeo parou para carregar. Na terceira vez em cinco minutos, liga o modo leve. */
    fun stall(): String? {
        val t = now(); while (stalls.isNotEmpty() && t - stalls.first() > MEMORY) stalls.removeFirst(); stalls.addLast(t); bad = t
        if (stalls.size < 3 || chosen != Mode.AUTO || why != null || meter.speed() >= HIGH) return null
        why = Why.STALLS; return "O vídeo parou para carregar algumas vezes: deixei a internet só para ele por alguns minutos."
    }
    /** duas paradas ou mais nos últimos cinco minutos */
    val choking get() = chosen != Mode.FULL && stalls.count { now() - it <= MEMORY } >= 2

    private var frames = 0; private var late = 0; private var heavy = 0; private var heavyFrom = 0L
    /**
     * Tempo de um quadro. Só conta como aparelho pesado quando metade dos quadros atrasa por um minuto inteiro de uso.
     * Aparelho que acabou de ligar e app que acabou de abrir ficam lentos por natureza: esses minutos não contam.
     */
    fun frame(ms: Long): String? {
        val t = now(); if (t < BOOT || t - born < START) return null
        frames++; if (ms > 50) late++
        if (frames < 90) return null
        if (late >= 45) { if (heavy++ == 0) heavyFrom = t } else heavy = 0
        frames = 0; late = 0
        if (heavy < 6 || t - heavyFrom < 60_000 || chosen != Mode.AUTO || why != null) return null
        why = Why.DEVICE; since = t; return "O aparelho está sobrecarregado: parei as animações e os trailers por alguns minutos. Volta sozinho."
    }
    private companion object { const val LOW = 10; const val HIGH = 15; const val CALM = 2 * 60_000L; const val MEMORY = 5 * 60_000L; const val REST = 5 * 60_000L; const val BOOT = 10 * 60_000L; const val START = 2 * 60_000L }
}
