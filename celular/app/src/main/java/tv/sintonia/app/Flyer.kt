package tv.sintonia.app

import android.content.Context
import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

/** Uma linha de uma lista: hora, canal ou posição, o texto e o que vai no fim. */
data class FlyerRow(val lead: String, val text: String, val tail: String = "", val hot: Boolean = false, /** quando não cabem todas, ficam as de número menor */ val rank: Int = 0)
/** Os dois lados de um jogo. Sem [score], [time] ocupa o lugar do placar. */
data class FlyerGame(val home: String, val away: String, val homeLogo: String?, val awayLogo: String?, val score: String, val time: String, val homeColor: Int, val awayColor: Int)

/** O que vai em uma imagem para compartilhar. Nada aqui diz o provedor, a lista ou quem compartilhou. */
data class Flyer(/** nome da opção, quando há mais de uma */ val name: String, val tag: String, val title: String, val facts: String = "", val text: String = "", /** nota do IMDb */ val note: Double = 0.0,
    /** cena larga */ val scene: String? = null, /** cartaz em pé */ val cover: String? = null, /** nome desenhado */ val art: String? = null,
    /** logotipo do canal ou do campeonato */ val badge: String? = null, /** onde passa */ val where: String = "", val live: Boolean = false, /** quanto do programa já passou */ val part: Float? = null, val game: FlyerGame? = null, val rows: List<FlyerRow> = emptyList())

/** Desenha a imagem inteira aqui no celular, sem mandar nada para fora. */
class Press(private val c: Context) {
    companion object { const val W = 1080; const val TALL = 1920; const val WIDE = 1350
        private const val INK = 0xFF0B0D12.toInt(); private const val TEXT = 0xFFF4F6FA.toInt(); private const val DIM = 0xFFC3CAD8.toInt(); private const val HOT = 0xFFFF6A4D.toInt(); private const val LIVE = 0xFFE5322D.toInt(); private const val GOLD = 0xFFF5C518.toInt()
        private val pt = Locale("pt", "BR")
        /** "Sábado, 27 de dezembro": a imagem pode ser vista outro dia, por isso nunca diz "hoje". */
        fun date(t: Long): String = SimpleDateFormat("EEEE, d 'de' MMMM", pt).format(Date(t)).replaceFirstChar { it.uppercase() }
        fun hour(t: Long): String = SimpleDateFormat("HH:mm", pt).format(Date(t))
        fun hex(s: String, or: Int): Int = try { if (s.length == 6) Color.parseColor("#$s") else or } catch (e: IllegalArgumentException) { or }
    }
    private val bold = ResourcesCompat.getFont(c, R.font.outfit_semibold) ?: Typeface.DEFAULT_BOLD; private val plain = ResourcesCompat.getFont(c, R.font.outfit_regular) ?: Typeface.DEFAULT
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun veil(color: Int, a: Float) = Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private suspend fun pic(url: String?, w: Int, h: Int): Bitmap? { if (url.isNullOrEmpty()) return null
        val r = withTimeoutOrNull(9_000) { coil3.SingletonImageLoader.get(c).execute(ImageRequest.Builder(c).data(url).size(w, h).allowHardware(false).build()) } as? SuccessResult ?: return null
        return try { r.image.toBitmap().takeIf { it.width > 7 && it.height > 7 } } catch (e: IllegalArgumentException) { null } }

    /** Um pedaço da imagem, com a altura dele. [spare]: sai se faltar lugar. */
    private class Block(val h: Float, val gap: Float, val spare: Boolean = false, val draw: (Canvas, Float) -> Unit)

    private fun lines(s: String, size: Float, color: Int, heavy: Boolean, most: Int, w: Int, side: Layout.Alignment = Layout.Alignment.ALIGN_CENTER): StaticLayout {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = if (heavy) bold else plain }
        return StaticLayout.Builder.obtain(s, 0, s.length, p, w).setAlignment(side).setMaxLines(most).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.06f).setIncludePad(false).build() }
    private fun words(s: String, size: Float, color: Int, heavy: Boolean, most: Int, gap: Float, w: Int = W - 150, spare: Boolean = false): Block? { if (s.isBlank()) return null; val l = lines(s, size, color, heavy, most, w)
        return Block(l.height.toFloat(), gap, spare) { k, y -> k.save(); k.translate((W - w) / 2f, y); l.draw(k); k.restore() } }
    /** Um título comprido diminui antes de ser cortado. */
    private fun title(s: String, big: Float, gap: Float, most: Int = 2): Block? { var z = big; while (z > big * .62f && lines(s, z, TEXT, true, 9, W - 150).lineCount > most) z -= 3f; return words(s, z, TEXT, true, most + 1, gap) }

    private fun cover(k: Canvas, b: Bitmap, to: RectF, p: Paint = soft, lift: Float = .5f) { val z = maxOf(to.width() / b.width, to.height() / b.height); val w = to.width() / z; val h = to.height() / z; val x = (b.width - w) / 2; val y = (b.height - h) * lift
        k.drawBitmap(b, Rect(x.toInt(), y.toInt(), (x + w).toInt(), (y + h).toInt()), to, p) }
    private fun fit(k: Canvas, b: Bitmap, to: RectF, p: Paint = soft) { val z = minOf(to.width() / b.width, to.height() / b.height); val w = b.width * z; val h = b.height * z; k.drawBitmap(b, null, RectF(to.centerX() - w / 2, to.centerY() - h / 2, to.centerX() + w / 2, to.centerY() + h / 2), p) }
    /** Imagem com cantos redondos e uma sombra leve por baixo. */
    private fun card(k: Canvas, b: Bitmap, to: RectF, r: Float) { k.drawRoundRect(RectF(to.left - 2, to.top + 14, to.right + 2, to.bottom + 26), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt(); maskFilter = BlurMaskFilter(34f, BlurMaskFilter.Blur.NORMAL) })
        k.save(); k.clipPath(Path().apply { addRoundRect(to, r, r, Path.Direction.CW) }); cover(k, b, to); k.restore() }
    /** A mesma imagem bem desfocada, para o fundo: encolhe, mistura os vizinhos e estica. */
    private fun haze(b: Bitmap, h: Int): Bitmap { val w = 72; val t = w * h / W; val s = Bitmap.createBitmap(w, t, Bitmap.Config.ARGB_8888); Canvas(s).apply { drawColor(INK); cover(this, b, RectF(0f, 0f, w.toFloat(), t.toFloat())) }
        var a = IntArray(w * t); s.getPixels(a, 0, w, 0, 0, w, t); val r = 3
        repeat(3) { for (across in listOf(true, false)) { val o = IntArray(a.size); for (y in 0 until t) for (x in 0 until w) { var cr = 0; var cg = 0; var cb = 0; for (d in -r..r) { val v = if (across) a[y * w + (x + d).coerceIn(0, w - 1)] else a[(y + d).coerceIn(0, t - 1) * w + x]; cr += Color.red(v); cg += Color.green(v); cb += Color.blue(v) }
            val n = 2 * r + 1; o[y * w + x] = Color.rgb(cr / n, cg / n, cb / n) }; a = o } }
        s.setPixels(a, 0, w, 0, 0, w, t); return s }
    private fun dark(b: Bitmap): Boolean { var sum = 0f; var n = 0; for (y in 0 until 24) for (x in 0 until 24) { val p = b.getPixel(x * b.width / 24, y * b.height / 24); if (Color.alpha(p) > 128) { sum += (Color.red(p) * .3f + Color.green(p) * .59f + Color.blue(p) * .11f) / 255; n++ } }; return n > 0 && sum / n < .28f }

    /** O símbolo do app, num quadro de [s]. */
    private fun mark(k: Canvas, x: Float, y: Float, s: Float) { k.save(); k.translate(x, y)
        k.drawRoundRect(RectF(0f, 0f, s, s), s * .24f, s * .24f, fill(HOT)); k.scale(s / 384f, s / 384f); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 27f }
        k.drawArc(RectF(192 - 108f, 215 - 108f, 192 + 108f, 215 + 108f), 149.4f, 241.2f, false, p); k.drawCircle(192f, 215f, 22f, fill(INK)); p.strokeWidth = 16f; k.drawLine(192f, 215f, 243f, 163f, p); k.restore() }
    /** A logo do Sintonia, sempre no pé da imagem. */
    private fun brand(k: Canvas, mid: Float) { val s = 92f; val l = lines("Sintonia", 58f, TEXT, true, 1, 500, Layout.Alignment.ALIGN_NORMAL); val w = s + 24 + l.getLineWidth(0); val x = (W - w) / 2; mark(k, x, mid - s / 2, s); k.save(); k.translate(x + s + 24, mid - l.height / 2f); l.draw(k); k.restore() }
    /** Ondas de rádio saindo de um canto, bem de leve. */
    private fun waves(k: Canvas, x: Float, y: Float, color: Int) { val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f }; for (n in 1..9) { p.color = veil(color, .15f - n * .013f); k.drawCircle(x, y, 120f * n, p) } }
    private fun glow(k: Canvas, h: Int, x: Float, y: Float, r: Float, color: Int, a: Float) = k.drawRect(0f, 0f, W.toFloat(), h.toFloat(), Paint().apply { isDither = true; shader = RadialGradient(x, y, r, veil(color, a), veil(color, 0f), Shader.TileMode.CLAMP) })
    private fun shade(k: Canvas, from: Float, to: Float, a: Float, b: Float) = k.drawRect(0f, from, W.toFloat(), to, Paint().apply { isDither = true; shader = LinearGradient(0f, from, 0f, to, veil(INK, a), veil(INK, b), Shader.TileMode.CLAMP) })
    private fun pill(s: String, bg: Int, ink: Int, gap: Float, dot: Boolean = false): Block { val l = lines(s, 31f, ink, true, 1, W - 260, Layout.Alignment.ALIGN_NORMAL); val w = l.getLineWidth(0) + 56 + if (dot) 28 else 0
        return Block(62f, gap) { k, y -> val x = (W - w) / 2; k.drawRoundRect(RectF(x, y, x + w, y + 62), 31f, 31f, fill(bg)); if (dot) k.drawCircle(x + 34, y + 31, 9f, fill(ink)); k.save(); k.translate(x + 28 + if (dot) 28 else 0, y + (62 - l.height) / 2f); l.draw(k); k.restore() } }
    /** Nota do IMDb e, na mesma linha, ano, duração e gênero. */
    private fun facts(f: Flyer, gap: Float): Block? { if (f.note <= 0) return words(f.facts, 35f, DIM, true, 2, gap); val n = lines("IMDb  " + "%.1f".format(Locale.US, f.note), 33f, INK, true, 1, 400, Layout.Alignment.ALIGN_NORMAL); val nw = n.getLineWidth(0) + 36; val room = (W - 150 - nw - 24).toInt()
        if (f.facts.isBlank()) return Block(58f, gap) { k, y -> val x = (W - nw) / 2; k.drawRoundRect(RectF(x, y, x + nw, y + 58), 12f, 12f, fill(GOLD)); k.save(); k.translate(x + 18, y + (58 - n.height) / 2f); n.draw(k); k.restore() }
        val l = lines(f.facts, 35f, DIM, true, 1, room, Layout.Alignment.ALIGN_NORMAL); val w = nw + 24 + l.getLineWidth(0)
        return Block(58f, gap) { k, y -> val x = (W - w) / 2; k.drawRoundRect(RectF(x, y, x + nw, y + 58), 12f, 12f, fill(GOLD)); k.save(); k.translate(x + 18, y + (58 - n.height) / 2f); n.draw(k); k.restore(); k.save(); k.translate(x + nw + 24, y + (58 - l.height) / 2f); l.draw(k); k.restore() } }
    private fun list(rows: List<FlyerRow>, gap: Float): Block { val rh = 92f; val x0 = 66f; val lead = rows.maxOf { lines(it.lead, 37f, HOT, true, 1, 300, Layout.Alignment.ALIGN_NORMAL).getLineWidth(0) } + 26
        return Block(rh * rows.size + 28, gap) { k, y -> k.drawRoundRect(RectF(x0, y, W - x0, y + rh * rows.size + 28), 38f, 38f, fill(0x8C10141D.toInt())); k.drawRoundRect(RectF(x0, y, W - x0, y + rh * rows.size + 28), 38f, 38f, fill(0x1AC9D3E6))
            rows.forEachIndexed { n, r -> val top = y + 14 + n * rh; if (r.hot) k.drawRoundRect(RectF(x0 + 12, top + 4, W - x0 - 12, top + rh - 4), 26f, 26f, fill(0x40FF6A4D)) else if (n > 0 && !rows[n - 1].hot) k.drawRect(x0 + 36, top, W - x0 - 36, top + 2, fill(0x1FFFFFFF))
                fun put(l: StaticLayout, x: Float) { k.save(); k.translate(x, top + (rh - l.height) / 2f); l.draw(k); k.restore() }
                val a = lines(r.lead, 37f, HOT, true, 1, 300, Layout.Alignment.ALIGN_NORMAL); put(a, x0 + 38); val t = if (r.tail.isEmpty()) null else lines(r.tail, 30f, DIM, false, 1, 280, Layout.Alignment.ALIGN_NORMAL); val tw = t?.getLineWidth(0) ?: 0f
                put(lines(r.text, 37f, TEXT, true, 1, (W - 2 * x0 - 76 - lead - if (t == null) 0f else tw + 24).toInt(), Layout.Alignment.ALIGN_NORMAL), x0 + 38 + lead); t?.let { put(it, W - x0 - 38 - tw) } } } }

    suspend fun draw(f: Flyer, tall: Boolean): Bitmap = coroutineScope {
        val h = if (tall) TALL else WIDE
        val scene0 = async { pic(f.scene, W, 700) }; val cover0 = async { pic(f.cover, 720, 1080) }; val art0 = async { pic(f.art, 800, 320) }; val badge0 = async { pic(f.badge, 420, 260) }; val home0 = async { pic(f.game?.homeLogo, 300, 300) }; val away0 = async { pic(f.game?.awayLogo, 300, 300) }
        val scene = scene0.await(); val cover = cover0.await(); val art = art0.await(); val badge = badge0.await(); val home = home0.await(); val away = away0.await()
        withContext(Dispatchers.Default) { val out = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888); val k = Canvas(out); k.drawColor(INK)
            // As faixas de cima e de baixo ficam livres: ali o Instagram e o WhatsApp põem os botões deles.
            var top = if (tall) 230f else 74f; val foot = if (tall) h - 250f else h - 96f; val end = foot - if (tall) 110 else 92
            val g = f.game; val wideScene = !tall && scene != null && f.rows.isEmpty()
            if (g != null) { k.drawColor(0xFF0E121A.toInt()); val y = if (tall) h * .4f else h * .36f; glow(k, h, 0f, y, 900f, g.homeColor, .72f); glow(k, h, W.toFloat(), y, 900f, g.awayColor, .72f); waves(k, W / 2f, y, 0xFFFFFFFF.toInt()); shade(k, h * .55f, h.toFloat(), 0f, .85f) }
            else if (wideScene) { val s = RectF(0f, 0f, W.toFloat(), 800f); cover(k, scene!!, s); shade(k, 0f, 180f, .45f, 0f); shade(k, 330f, 801f, 0f, 1f) }
            else if (cover != null || scene != null) { k.drawBitmap(haze((cover ?: scene)!!, h), null, RectF(0f, 0f, W.toFloat(), h.toFloat()), soft); shade(k, 0f, h * .5f, .42f, .52f); shade(k, h * .5f, h.toFloat(), .52f, .86f) }
            else { k.drawColor(0xFF10151F.toInt()); glow(k, h, W * .95f, 0f, h * .62f, HOT, .42f); glow(k, h, 0f, h * .85f, h * .6f, 0xFF3A5BB8.toInt(), .42f); waves(k, W * .95f, 0f, HOT) }

            val b = ArrayList<Block?>()
            fun wherePill() = if (f.where.isEmpty()) null else pill(f.where, 0x33FFFFFF, TEXT, 34f)
            if (g != null) {
                if (badge != null) b += Block(104f, 18f) { c, y -> fit(c, badge, RectF(W / 2f - 80, y, W / 2f + 80, y + 104)) }
                b += words(f.facts, 38f, DIM, true, 2, 26f); if (f.tag.isNotEmpty()) b += pill(f.tag, if (f.live) LIVE else 0x33FFFFFF, TEXT, 46f, f.live)
                val s = if (tall) 300f else 250f; val l = lines(g.home, 45f, TEXT, true, 2, 450); val r = lines(g.away, 45f, TEXT, true, 2, 450)
                b += Block(s + 26 + maxOf(l.height, r.height), 40f) { c, y -> fun side(p: Bitmap?, n: StaticLayout, x: Float, name: String) { if (p != null) fit(c, p, RectF(x - s / 2, y, x + s / 2, y + s)) else { c.drawCircle(x, y + s / 2, s * .42f, fill(0x33FFFFFF)); val i = lines(name.take(1), 110f, TEXT, true, 1, 300); c.save(); c.translate(x - 150, y + s / 2 - i.height / 2f); i.draw(c); c.restore() }; c.save(); c.translate(x - 225, y + s + 26); n.draw(c); c.restore() }
                    side(home, l, W * .26f, g.home); side(away, r, W * .74f, g.away); val x = lines("x", 74f, DIM, true, 1, 100); c.save(); c.translate(W / 2f - 50, y + s / 2 - x.height / 2f); x.draw(c); c.restore() }
                b += words(g.score.ifEmpty { g.time }, if (tall) 190f else 160f, if (g.score.isEmpty()) 0xFFFFDF94.toInt() else TEXT, true, 1, 10f); b += words(f.text, 42f, TEXT, true, 2, 34f); b += wherePill()
            } else if (f.rows.isNotEmpty()) {
                if (badge != null) b += tile(badge, 300f, 176f, 30f); b += pill(f.tag, HOT, INK, 26f); b += title(f.title, 66f, 12f); b += words(f.facts, 37f, DIM, true, 1, 36f)
                val used = b.filterNotNull().sumOf { (it.h + it.gap).toDouble() }.toFloat(); val n = ((end - top - used - 28) / 92f).toInt().coerceIn(1, if (tall) 11 else 8); val stay = f.rows.indices.sortedBy { f.rows[it].rank }.take(n).toSet(); b += list(f.rows.filterIndexed { i, _ -> i in stay }, 0f)
            } else {
                // Filme ou série em pé leva o cartaz; deitado, a cena de ponta a ponta. O canal leva a cena do programa ou o logotipo.
                if (!wideScene) { if (cover != null) { val ch = if (tall) 900f else 610f; b += Block(ch, 40f) { c, y -> val w = ch * 2 / 3; card(c, cover, RectF((W - w) / 2, y, (W + w) / 2, y + ch), 34f) } }
                    else if (scene != null) b += Block(527f, 44f) { c, y -> card(c, scene, RectF(72f, y, W - 72f, y + 527), 34f) } else if (badge != null) b += tile(badge, 520f, 310f, 46f) }
                if (f.tag.isNotEmpty()) b += pill(f.tag, if (f.live) LIVE else HOT, if (f.live) TEXT else INK, 26f, f.live)
                if (art != null && (cover == null || wideScene)) { val p = if (dark(art)) Paint(soft).apply { colorFilter = PorterDuffColorFilter(TEXT, PorterDuff.Mode.SRC_IN) } else soft; val ah = minOf(210f, art.height * 780f / art.width); b += Block(ah, 26f) { c, y -> fit(c, art, RectF(150f, y, W - 150f, y + ah), p) } }
                else b += title(f.title, if (cover != null && tall) 62f else 74f, 22f)
                b += facts(f, 24f)
                f.part?.let { v -> b += Block(12f, 30f) { c, y -> val r = RectF(190f, y, W - 190f, y + 12); c.drawRoundRect(r, 6f, 6f, fill(0x40FFFFFF)); c.drawRoundRect(RectF(r.left, y, r.left + r.width() * v.coerceIn(.02f, 1f), y + 12), 6f, 6f, fill(HOT)) } }
                b += words(f.text, 36f, TEXT, false, if (tall && cover != null) 3 else 4, 30f, W - 180, true); b += wherePill()
            }
            // Cabe o que cabe: primeiro sai a sinopse.
            var l = b.filterNotNull(); fun need(x: List<Block>) = x.sumOf { (it.h + it.gap).toDouble() }.toFloat() - (x.lastOrNull()?.gap ?: 0f)
            if (wideScene) top = 330f; if (need(l) > end - top) l = l.filterNot { it.spare }
            val z = minOf(1f, (end - top) / need(l)); var y = if (wideScene) end - need(l) * z else top + (end - top - need(l) * z) / 2
            for (x in l) { k.save(); k.translate(W / 2f, y); k.scale(z, z); k.translate(-W / 2f, 0f); x.draw(k, 0f); k.restore(); y += (x.h + x.gap) * z }
            brand(k, foot); out } }

    /** O logotipo numa placa de vidro. O que é escuro ganha uma placa clara, para aparecer. */
    private fun tile(p: Bitmap, w: Float, h: Float, gap: Float): Block { val black = dark(p); return Block(h, gap) { c, y -> val r = RectF((W - w) / 2, y, (W + w) / 2, y + h); c.drawRoundRect(r, 34f, 34f, fill(if (black) 0xE6F4F6FA.toInt() else 0x33C9D3E6)); fit(c, p, RectF(r.left + w * .1f, r.top + h * .13f, r.right - w * .1f, r.bottom - h * .13f)) } }
}
