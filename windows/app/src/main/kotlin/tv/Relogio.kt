package tv.sintonia.app

import java.io.File
import java.io.RandomAccessFile

/**
 * Acerta o relógio de uma gravação .ts, no próprio arquivo e sem mudar o tamanho. Quando o canal cai e volta, ou recomeça a contagem,
 * o tempo pula para trás ou para muito longe: sem isto o vídeo em MP4 pararia ali. Pode passar de novo pelo mesmo arquivo.
 */
internal object Relogio {
    private class Epoch(var off: Long)
    private class Line(var epoch: Epoch) { var raw = -1L; var out = -1L; var skip = false }
    private const val WRAP = 1L shl 33; private const val SEC = 90_000L

    /** Quantos pulos havia, ou -1 se o arquivo não é um .ts. */
    fun fix(f: File, stop: () -> Boolean = { false }): Int = RandomAccessFile(f, "rw").use { io ->
        val b = ByteArray(188 * 20_000); var at = 0L; var epoch: Epoch? = null; val lines = HashMap<Int, Line>(); var top = 0L; var jumps = 0; var seen = 0L
        fun u(i: Int) = b[i].toInt() and 255
        fun time(i: Int) = ((u(i).toLong() shr 1) and 7 shl 30) or (u(i + 1).toLong() shl 22) or ((u(i + 2).toLong() shr 1) shl 15) or (u(i + 3).toLong() shl 7) or (u(i + 4).toLong() shr 1)
        fun put(i: Int, t: Long) { b[i] = ((u(i) and 0xF1) or ((t shr 30).toInt() and 7 shl 1)).toByte(); b[i + 1] = (t shr 22).toByte(); b[i + 2] = ((t shr 15).toInt() and 127 shl 1 or 1).toByte(); b[i + 3] = (t shr 7).toByte(); b[i + 4] = ((t.toInt() and 127) shl 1 or 1).toByte() }
        while (true) {
            if (stop()) throw kotlinx.coroutines.CancellationException()
            io.seek(at); var n = 0; while (n < b.size) { val k = io.read(b, n, b.size - n); if (k < 0) break; n += k }
            var p = 0; var dirty = false
            while (p + 188 <= n) {
                if (u(p) != 0x47 || p + 188 < n && u(p + 188) != 0x47) { p++; continue }
                val s = p; p += 188; seen++
                val pid = (u(s + 1) and 31 shl 8) or u(s + 2); if (pid == 0x1FFF) continue; val field = u(s + 3) shr 4 and 3; var q = s + 4
                val line = lines[pid]
                if (field and 2 != 0) { val len = u(q)
                    // O relógio de referência segue o do vídeo já acertado.
                    if (len >= 7 && u(q + 1) and 0x10 != 0) { val t = maxOf(0, top - SEC / 2); b[q + 2] = (t shr 25).toByte(); b[q + 3] = (t shr 17).toByte(); b[q + 4] = (t shr 9).toByte(); b[q + 5] = (t shr 1).toByte(); b[q + 6] = ((t.toInt() and 1) shl 7 or 0x7E).toByte(); b[q + 7] = 0; dirty = true }
                    q += 1 + len }
                if (u(s + 1) and 0x40 != 0 && field and 1 != 0 && q + 14 <= s + 188 && u(q) == 0 && u(q + 1) == 0 && u(q + 2) == 1 && (u(q + 3) in 0xC0..0xEF || u(q + 3) == 0xBD) && u(q + 7) and 0x80 != 0) {
                    val both = u(q + 7) and 0x40 != 0 && q + 19 <= s + 188; val pts = time(q + 9); val raw = if (both) time(q + 14) else pts; val video = u(q + 3) in 0xE0..0xEF
                    val now = epoch ?: Epoch(2 * SEC - raw).also { epoch = it }; val l = line ?: Line(now).also { lines[pid] = it }
                    val step = raw - l.raw
                    if (l.raw >= 0 && (step < -SEC / 2 || step > 10 * SEC)) {
                        // A outra trilha já achou o recomeço? Então é o mesmo.
                        if (l.epoch !== now && raw + now.off in l.out - 3 * SEC..top + 10 * SEC) l.epoch = now
                        else { l.epoch = Epoch(top + SEC / 5 - raw).also { epoch = it }; jumps++ }
                    } else if (l.raw < 0 && raw + now.off !in 0..top + 10 * SEC) { l.epoch = Epoch(top + SEC / 5 - raw).also { epoch = it } }
                    l.raw = raw; var out = raw + l.epoch.off
                    // Imagem nunca volta no tempo; um pedacinho de som que voltaria é descartado.
                    if (out <= l.out && video) { l.epoch.off += l.out + SEC / 100 - out; out = raw + l.epoch.off }
                    l.skip = out <= l.out && !video || out < 0
                    if (!l.skip) { l.out = out; top = maxOf(top, out); put(q + 9, (pts + l.epoch.off + (if (pts < raw) WRAP else 0)) and (WRAP - 1)); if (both) put(q + 14, out and (WRAP - 1)); dirty = true }
                }
                if (lines[pid]?.skip == true) { b[s + 1] = (u(s + 1) or 0x1F).toByte(); b[s + 2] = -1; dirty = true }
            }
            if (seen == 0L) return@use -1
            if (dirty) { io.seek(at); io.write(b, 0, n) }
            if (n < b.size || p == 0) break; at += p
        }
        jumps
    }
}
internal fun main(a: Array<String>) { val t = System.currentTimeMillis(); println("pulos: ${Relogio.fix(File(a[0]))}, ${System.currentTimeMillis() - t} ms") }
