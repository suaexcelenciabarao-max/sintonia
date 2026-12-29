package android.media.audiofx
/** Amplifica o som do filme acima do normal. */
class LoudnessEnhancer(private val p: androidx.media3.exoplayer.ExoPlayer) { private var mb = 0; fun setTargetGain(x: Int) { mb = x; if (enabled) p.boost(mb / 100f) }; var enabled = false; set(v) { field = v; p.boost(if (v) mb / 100f else 0f) }; fun release() { p.boost(0f) } }
