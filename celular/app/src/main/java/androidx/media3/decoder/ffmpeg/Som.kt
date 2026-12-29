package androidx.media3.decoder.ffmpeg

import android.media.MediaCodec
import android.media.metrics.LogSessionId
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.transformer.Codec
import androidx.media3.transformer.ExportException
import java.nio.ByteBuffer

/**
 * Abre o som de TV (Dolby e MPEG) com o decodificador que já vai no app, porque muitas TVs não têm o delas para o conversor usar.
 * Mora neste pacote porque a biblioteca não deixa criar o decodificador de fora dele.
 */
@OptIn(UnstableApi::class) class Som private constructor(private val format: Format) : Codec {
    private val dec = FfmpegAudioDecoder(format, 8, 8, 16 * 1024, false)
    private var into: DecoderInputBuffer? = null; private var out: SimpleDecoderOutputBuffer? = null; private var ended = false; private val info = MediaCodec.BufferInfo()

    override fun getConfigurationFormat() = format
    override fun getName(): String = dec.name
    override fun getInputSurface(): Surface = throw UnsupportedOperationException()
    override fun getInputFormat() = format
    override fun maybeDequeueInputBuffer(b: DecoderInputBuffer): Boolean = guard {
        val i = into ?: dec.dequeueInputBuffer()?.also { it.ensureSpaceForWrite(64 * 1024); into = it } ?: return@guard false
        b.data = i.data; true }
    override fun queueInputBuffer(b: DecoderInputBuffer) = guard {
        val i = into ?: return@guard; i.timeUs = b.timeUs; i.format = format; if (b.isEndOfStream) i.setFlags(C.BUFFER_FLAG_END_OF_STREAM)
        into = null; b.data = null; dec.queueInputBuffer(i) }
    override fun signalEndOfInputStream() = throw UnsupportedOperationException()
    private fun pull(): SimpleDecoderOutputBuffer? { if (out == null && !ended) guard { dec.dequeueOutputBuffer() }?.let { if (it.isEndOfStream) { ended = true; it.release() } else out = it }; return out }
    override fun getOutputFormat(): Format? = if (pull() == null) null else Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setChannelCount(dec.channelCount).setSampleRate(dec.sampleRate).setPcmEncoding(dec.encoding).build()
    override fun getOutputBuffer(): ByteBuffer? = pull()?.data
    override fun getOutputBufferInfo(): MediaCodec.BufferInfo? = pull()?.let { info.set(0, it.data?.remaining() ?: 0, it.timeUs, 0); info }
    override fun releaseOutputBuffer(render: Boolean) { out?.release(); out = null }
    override fun releaseOutputBuffer(renderPresentationTimeUs: Long) = releaseOutputBuffer(false)
    override fun isEnded(): Boolean { pull(); return ended && out == null }
    override fun release() { out?.release(); out = null; dec.release() }

    /** Para o som usa este quando o app sabe abrir; o resto fica com o aparelho. */
    class Factory(private val other: Codec.DecoderFactory) : Codec.DecoderFactory {
        override fun createForAudioDecoding(format: Format, session: LogSessionId?): Codec =
            if (format.sampleMimeType != MimeTypes.AUDIO_AAC && FfmpegLibrary.isAvailable() && FfmpegLibrary.supportsFormat(format.sampleMimeType!!)) guard { Som(format) } else other.createForAudioDecoding(format, session)
        override fun createForVideoDecoding(format: Format, surface: Surface, toneMap: Boolean, session: LogSessionId?): Codec = other.createForVideoDecoding(format, surface, toneMap, session)
    }
    private companion object { inline fun <T> guard(f: () -> T): T = try { f() } catch (e: FfmpegDecoderException) { throw ExportException.createForUnexpected(e) } }
}
