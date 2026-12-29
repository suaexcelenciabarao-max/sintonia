package tv.sintonia.app.ui

/**
 * Tamanho da imagem na tela. Quase todo canal e filme já chega em 16:9, com as faixas pretas dentro do próprio vídeo:
 * nesse caso "preencher" e "esticar" comuns não mudam nada. Aqui cada modo muda a imagem de verdade, com ou sem faixas.
 */
enum class Fit(val label: String, val short: String) {
    ORIGINAL("Original", "Original"), SOME("Ampliar um pouco", "Ampliar"), FILL("Preencher a tela, cortando as bordas", "Preencher"),
    WIDE("Esticar para os lados", "Esticar lados"), TALL("Esticar para cima e para baixo", "Esticar altura"), OLD("4:3, para imagem achatada", "4:3");
    fun next() = entries[(ordinal + 1) % entries.size]
    /** Largura e altura do vídeo numa tela de [w] x [h]. [ratio]: proporção do vídeo. */
    fun size(w: Int, h: Int, ratio: Float): Pair<Int, Int> {
        val r = if (ratio > 0f) ratio else 16f / 9; val s = w.toFloat() / h
        val fw = if (r >= s) w.toFloat() else h * r; val fh = if (r >= s) w / r else h.toFloat()
        // Menos de 3% de sobra é arredondamento do arquivo, não faixa preta.
        val sides = fw < w * .97f; val bars = fh < h * .97f
        val (a, b) = when (this) {
            ORIGINAL -> fw to fh
            SOME -> fw * 1.15f to fh * 1.15f
            FILL -> { val k = if (sides || bars) maxOf(w / fw, h / fh) else 4f / 3; fw * k to fh * k }
            WIDE -> (if (sides) w.toFloat() else fw * 4 / 3) to fh
            TALL -> fw to (if (bars) h.toFloat() else fh * 4 / 3)
            OLD -> h * 4f / 3 to h.toFloat()
        }
        return Math.round(a) to Math.round(b)
    }
    companion object { fun of(n: String?) = entries.firstOrNull { it.name == n } ?: ORIGINAL }
}
