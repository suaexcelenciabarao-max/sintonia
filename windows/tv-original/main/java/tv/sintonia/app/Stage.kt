package tv.sintonia.app

import android.content.SharedPreferences
import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch
import tv.sintonia.app.data.Item
import tv.sintonia.app.data.Kind
import tv.sintonia.app.player.LivePlayer

/** O que está tocando no celular, seja canal, filme ou barrinha. A janelinha do Android, a notificação e a tela de bloqueio leem daqui. */
object Stage {
    /** Filme ou episódio com a tela dele aberta. */
    class Vod(val player: ExoPlayer, val play: Screen.Play, val save: () -> Unit)
    var vm: AppVm? = null
    var vod by mutableStateOf<Vod?>(null)
    /** o app está encolhido na janelinha do Android: só o vídeo é desenhado */
    var pip by mutableStateOf(false)
    /** encolhe agora; falso se o aparelho não deixa */
    var enter: (() -> Boolean)? = null
    var canPip by mutableStateOf(false)
    /** onde o vídeo está na tela: a janelinha sai dali */
    var spot by mutableStateOf<Rect?>(null)
    /** canais da lista aberta, para passar ao próximo pela notificação */
    var queue: List<Item> = emptyList()

    const val WINDOW = 0; const val SOUND = 1; const val STOP = 2
    private var prefs: SharedPreferences? = null
    private var way by mutableIntStateOf(WINDOW); private var night by mutableStateOf(true)
    fun load(p: SharedPreferences) { prefs = p; way = p.getInt("leave_way", WINDOW); night = p.getBoolean("dark_play", true) }
    /** ao sair do app: janelinha, só o som ou parar */
    var leave: Int get() = way; set(v) { way = v; prefs?.edit()?.putInt("leave_way", v)?.apply() }
    /** continuar com a tela apagada */
    var dark: Boolean get() = night; set(v) { night = v; prefs?.edit()?.putBoolean("dark_play", v)?.apply() }

    /** [key] muda quando passa a ser outra coisa. */
    data class Now(val player: ExoPlayer, val live: Item?, val title: String, val text: String, val art: String, val key: String)
    fun now(): Now? { val v = vm ?: return null
        (vod?.let { it.player to it.play } ?: v.film?.let { it.player to it.play })?.let { (p, s) -> val n = p.currentMediaItemIndex.coerceIn(s.items.indices); val i = s.items[n]
            return Now(p, null, i.title, i.subtitle, v.cachedMeta(s.item)?.let { it.poster ?: it.backdrop } ?: s.item.logo, "f${s.item.id}/$n") }
        val c = v.live.channel ?: return null; val p = v.live.player ?: return null
        if (v.live.status == LivePlayer.Status.IDLE) return null
        return Now(p, c, c.name, c.category, c.logo, "c${c.id}") }

    val playing: Boolean get() { val n = now() ?: return false; return n.player.playWhenReady && n.player.playbackState != Player.STATE_ENDED }

    fun toggle() { val v = vm ?: return; val n = now() ?: return
        if (n.live == null) { if (n.player.playbackState == Player.STATE_IDLE) n.player.prepare(); if (n.player.playWhenReady) n.player.pause() else n.player.play(); return }
        val l = v.live
        when {
            l.status == LivePlayer.Status.FAILED -> l.again()
            l.held -> l.resume()
            // Parou por uma ligação ou por outro app: nada foi guardado, então volta para o que passa agora.
            !n.player.playWhenReady -> l.live()
            else -> v.pauseLive()
        } }
    fun play() { if (!playing) toggle() }
    fun pause() { if (playing) toggle() }

    /** Próximo canal ou episódio; no filme sem episódios, não faz nada. */
    fun step(by: Int) { val v = vm ?: return; val n = now() ?: return
        if (n.live == null) { vod?.save?.invoke(); if (by > 0) n.player.seekToNextMediaItem() else n.player.seekToPreviousMediaItem(); return }
        v.viewModelScope.launch { val c = n.live
            val l = queue.takeIf { q -> q.any { it.id == c.id } } ?: v.repo.dao.byCategory(v.ids(), Kind.LIVE, c.category, 2000)
            val open = l.filter { it.id == c.id || !v.parents.locks(it) }; if (open.size < 2) return@launch
            val small = v.mini; v.watch(open[Math.floorMod(open.indexOfFirst { it.id == c.id } + by, open.size)]); if (small && !v.mini) v.lower() } }
    fun jump(ms: Long) { val n = now() ?: return; if (n.live != null) { vm?.hop(ms); return }
        val d = n.player.duration; n.player.seekTo((n.player.currentPosition + ms).coerceAtLeast(0).let { if (d > 0) it.coerceAtMost(d - 1_000) else it }) }

    /** Para tudo e fecha a conexão com o provedor. A tela do filme pode não estar sendo desenhada agora, por isso o player para aqui. */
    fun stop() { val v = vm ?: return
        vod?.let { it.save(); it.player.stop(); vod = null; if (v.stack.last() is Screen.Play) v.back() }
        val on = v.stack.last() == Screen.Live && v.fullscreen; v.closeMini(); if (on) { if (v.guest) v.back() else v.fullscreen = false } }
}
