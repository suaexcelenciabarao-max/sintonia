@file:Suppress("unused")
package androidx.media3.common

import android.net.Uri

object C { const val TIME_UNSET = Long.MIN_VALUE + 1; const val LENGTH_UNSET = -1; const val RESULT_END_OF_INPUT = -1; const val INDEX_UNSET = -1
    const val TRACK_TYPE_AUDIO = 1; const val TRACK_TYPE_VIDEO = 2; const val TRACK_TYPE_TEXT = 3 }
object MimeTypes { const val APPLICATION_M3U8 = "application/x-mpegURL"; const val VIDEO_MP2T = "video/mp2t"; const val AUDIO_AAC = "audio/mp4a-latm"
    /** o nome que o mpv dá ao formato, na forma que as telas conhecem */
    fun of(codec: String?): String? = when { codec == null -> null
        codec == "h264" -> "video/avc"; codec == "hevc" -> "video/hevc"; codec == "mpeg2video" -> "video/mpeg2"; codec == "mpeg4" -> "video/mp4v-es"; codec == "av1" -> "video/av01"; codec == "vp9" -> "video/x-vnd.on2.vp9"; codec == "vp8" -> "video/x-vnd.on2.vp8"
        codec.startsWith("aac") -> "audio/mp4a-latm"; codec == "mp3" -> "audio/mpeg"; codec == "mp2" -> "audio/mpeg-L2"; codec == "ac3" -> "audio/ac3"; codec == "eac3" -> "audio/eac3"; codec == "dts" -> "audio/vnd.dts"; codec == "truehd" -> "audio/true-hd"; codec == "opus" -> "audio/opus"; codec == "flac" -> "audio/flac"; codec == "vorbis" -> "audio/vorbis"
        else -> "video/$codec" } }

class MediaItem(val mediaId: String, val localConfiguration: LocalConfiguration?) {
    class LocalConfiguration(val uri: Uri, val mimeType: String?)
    class Builder { private var uri: Uri? = null; private var id = ""; private var mime: String? = null
        fun setUri(u: String) = apply { uri = Uri.parse(u) }; fun setUri(u: Uri) = apply { uri = u }
        fun setMediaId(s: String) = apply { id = s }; fun setMimeType(s: String?) = apply { mime = s }
        fun build() = MediaItem(id, uri?.let { LocalConfiguration(it, mime) }) }
    companion object { fun fromUri(u: Uri) = Builder().setUri(u).build(); fun fromUri(u: String) = Builder().setUri(u).build() }
}
class Format(val id: Int, val sampleMimeType: String?, val language: String?, val label: String?, val width: Int = -1, val height: Int = -1, val frameRate: Float = -1f, val bitrate: Int = -1, val channelCount: Int = -1, val sampleRate: Int = -1, /** legenda em figura: só o mpv sabe desenhar */ val drawn: Boolean = false)
class VideoSize(val width: Int, val height: Int, val pixelWidthHeightRatio: Float) { companion object { val UNKNOWN = VideoSize(0, 0, 1f) } }
class PlaybackParameters(val speed: Float)
class TrackGroup(val type: Int, internal val formats: List<Format>)
class TrackSelectionOverride(val group: TrackGroup, val index: Int)
class Tracks(val groups: List<Group>) {
    class Group(val mediaTrackGroup: TrackGroup, private val on: List<Boolean>) { val type get() = mediaTrackGroup.type; val length get() = mediaTrackGroup.formats.size
        fun getTrackFormat(i: Int) = mediaTrackGroup.formats[i]; fun isTrackSelected(i: Int) = on[i]; fun isTrackSupported(i: Int) = true; val isSelected get() = on.any { it } }
    companion object { val EMPTY = Tracks(emptyList()) } }
/** O que a pessoa prefere ouvir e ler. [pick]: a faixa escolhida à mão, por tipo. */
class TrackSelectionParameters(val audio: List<String> = emptyList(), val text: List<String> = emptyList(), val off: Set<Int> = emptySet(), val pick: Map<Int, TrackSelectionOverride> = emptyMap()) {
    fun buildUpon() = Builder(this)
    class Builder(p: TrackSelectionParameters) { private var a = p.audio; private var t = p.text; private var off = p.off; private var pick = p.pick
        fun setPreferredAudioLanguages(vararg l: String) = apply { a = l.toList() }; fun setPreferredAudioLanguage(l: String?) = apply { a = listOfNotNull(l) }
        fun setPreferredTextLanguage(l: String?) = apply { t = listOfNotNull(l) }; fun setPreferredTextLanguages(vararg l: String) = apply { t = l.toList() }
        fun setTrackTypeDisabled(type: Int, x: Boolean) = apply { off = if (x) off + type else off - type }
        fun setOverrideForType(o: TrackSelectionOverride) = apply { pick = pick + (o.group.type to o) }; fun clearOverridesOfType(type: Int) = apply { pick = pick - type }
        fun build() = TrackSelectionParameters(a, t, off, pick) } }
open class PlaybackException(message: String?, cause: Throwable?, val errorCode: Int = 0) : Exception(message, cause) { companion object { const val ERROR_CODE_BEHIND_LIVE_WINDOW = 1002 } }

interface Player {
    class PositionInfo(val mediaItemIndex: Int, val positionMs: Long)
    interface Listener {
        fun onPlaybackStateChanged(s: Int) {}; fun onIsPlayingChanged(on: Boolean) {}; fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {}
        fun onMediaItemTransition(m: MediaItem?, reason: Int) {}; fun onPositionDiscontinuity(old: PositionInfo, new: PositionInfo, reason: Int) {}
        fun onPlayerError(e: PlaybackException) {}; fun onRenderedFirstFrame() {}; fun onTracksChanged(t: Tracks) {}; fun onVideoSizeChanged(v: VideoSize) {}
    }
    val playbackState: Int; val isPlaying: Boolean; var playWhenReady: Boolean; val currentPosition: Long; val duration: Long; var volume: Float
    val currentMediaItemIndex: Int; val videoSize: VideoSize; val currentTracks: Tracks
    fun play(); fun pause(); fun stop(); fun release(); fun prepare(); fun seekTo(ms: Long); fun addListener(l: Listener); fun removeListener(l: Listener)
    companion object { const val STATE_IDLE = 1; const val STATE_BUFFERING = 2; const val STATE_READY = 3; const val STATE_ENDED = 4
        const val MEDIA_ITEM_TRANSITION_REASON_AUTO = 1; const val MEDIA_ITEM_TRANSITION_REASON_SEEK = 2; const val DISCONTINUITY_REASON_AUTO_TRANSITION = 0; const val DISCONTINUITY_REASON_SEEK = 1
        const val PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST = 1 }
}
