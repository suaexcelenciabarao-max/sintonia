package tv.sintonia.janela

import org.jetbrains.skia.Image

/** Só para os testes: conta os quadros que cada janela desenhou e os que mudaram depois de prontos (imagem rasgada). */
object Meter { val on = System.getProperty("sintonia.teste") != null
    private class Row { var last: Image? = null; var at = 0L; val gaps = ArrayList<Double>() }
    private val rows = HashMap<String, Row>()
    fun draw(where: String, f: Image) { if (!on) return; synchronized(rows) { val r = rows.getOrPut(where) { Row() }; if (r.last === f) return; val t = System.nanoTime(); if (r.at > 0) r.gaps += (t - r.at) / 1e6; r.at = t; r.last = f } }
    private fun sum(f: Image): Long { val p = f.peekPixels() ?: return 0; val b = p.buffer.bytes; var h = 1L; var i = 0; while (i < b.size) { h = h * 31 + b[i]; i += 97 }; return h }
    fun run(ms: Long, frame: () -> Image?): String { synchronized(rows) { rows.clear() }; val end = System.currentTimeMillis() + ms; var seen = 0; var torn = 0
        while (System.currentTimeMillis() < end) { val f = frame(); if (f != null) { val a = sum(f); Thread.sleep(12); seen++; if (sum(f) != a) torn++ }; Thread.sleep(20) }
        return "mudaram depois de prontos: $torn de $seen\n" + synchronized(rows) { rows.map { (k, r) -> val g = r.gaps.sorted(); "$k: ${"%.1f".format(g.size * 1000.0 / ms)} quadros/s, intervalo médio ${"%.0f".format(g.average())} ms, 99% ${"%.0f".format(g.getOrElse(g.size * 99 / 100) { 0.0 })} ms, pior ${"%.0f".format(g.lastOrNull() ?: 0.0)} ms, acima de 60 ms: ${g.count { it > 60 }}" }.joinToString("\n") } }
}
