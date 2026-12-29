package tv.sintonia.app

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import org.jetbrains.skia.*

/** Diminui as imagens com suavidade: do jeito comum, escudos e logos ficavam serrilhados. */
class Smooth(private val source: ImageSource, private val options: Options) : Decoder {
    override suspend fun decode(): DecodeResult { val m = Image.makeFromEncoded(source.source().use { it.readByteArray() })
        try { fun px(d: coil3.size.Dimension) = (d as? coil3.size.Dimension.Pixels)?.px
            val w = px(options.size.width); val h = px(options.size.height); val k = when { w == null && h == null -> 1f; w == null -> h!! / m.height.toFloat(); h == null -> w / m.width.toFloat(); options.scale == coil3.size.Scale.FILL -> maxOf(w / m.width.toFloat(), h / m.height.toFloat()); else -> minOf(w / m.width.toFloat(), h / m.height.toFloat()) }.coerceAtMost(1f)
            val nw = Math.round(m.width * k).coerceAtLeast(1); val nh = Math.round(m.height * k).coerceAtLeast(1); val b = Bitmap(); b.allocN32Pixels(nw, nh); b.erase(0)
            Canvas(b).use { it.drawImageRect(m, Rect.makeWH(m.width.toFloat(), m.height.toFloat()), Rect.makeWH(nw.toFloat(), nh.toFloat()), if (k < .7f) FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR) else CubicResampler(1 / 3f, 1 / 3f), null, true) }
            b.setImmutable(); return DecodeResult(b.asImage(), k < 1f) } finally { m.close() } }
    class Factory : Decoder.Factory { override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder = Smooth(result.source, options) }
}
