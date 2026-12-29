package tv.sintonia.janela

import androidx.compose.runtime.*
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import tv.sintonia.app.*
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer
import tv.sintonia.app.player.agentFactory
import tv.sintonia.app.player.buildPlayer
import tv.sintonia.app.player.mediaItem

/** Como as telas se dividem: [a] neste monitor, [b] no outro, [stats] onde ficam os números do jogo (-1: em nenhum). */
enum class Split(val label: String, val note: String, val a: Int, val b: Int, val stats: Int = -1) {
    TWO("2 telas", "Lado a lado", 2, 0), THREE("3 telas", "Duas em cima, uma embaixo", 3, 0), FOUR("4 telas", "Tudo num monitor só", 4, 0),
    ONE_ONE("1 + 1", "Uma em cada monitor", 1, 1), TWO_TWO("2 + 2", "Duas em cada monitor", 2, 2), THREE_ONE("3 + 1", "Uma sozinha no outro", 3, 1),
    GAMES("2 jogos + estatísticas", "Jogos num monitor, números no outro", 2, 0, 1), GAME("1 jogo + estatísticas", "Jogo grande, números no outro", 1, 0, 1),
    GAME_HERE("Jogo + estatísticas", "Os dois lado a lado", 1, 0, 0);
    val two get() = b > 0 || stats == 1
}

/** Filme ou episódio numa das telas. */
class Reel(val player: ExoPlayer, val items: List<PlayItem>) {
    var index by mutableIntStateOf(0); var pos by mutableLongStateOf(0L); var total by mutableLongStateOf(0L); var playing by mutableStateOf(true); var failed by mutableStateOf(false); var loading by mutableStateOf(true); var over by mutableStateOf(false)
    val now get() = items[index.coerceIn(items.indices)]
}

/** Uma das telas do multitelas. */
class Tile(side: Int) {
    var side by mutableIntStateOf(side); var item by mutableStateOf<Item?>(null); var live by mutableStateOf<LivePlayer?>(null); var reel by mutableStateOf<Reel?>(null)
    /** o jogo que está passando aqui */
    var game by mutableStateOf<Highlight?>(null); var asked: Highlight? = null; internal var job: Job? = null
}

object Wall {
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main); private lateinit var vm: AppVm
    var open by mutableStateOf(false); private set
    /** todas as telas juntas numa janelinha por cima dos outros programas */
    var mini by mutableStateOf(false); private set
    fun shrink(on: Boolean) { if (on && tiles.none { it.item != null }) { say("Escolha primeiro o que passar nas telas."); return }; if (on) picking = null; mini = on; if (!on) raise++ }
    val tiles = mutableStateListOf<Tile>()
    /** de quem é o som */
    var sound by mutableStateOf<Tile?>(null); private set
    /** a tela que ocupa o monitor todo, em cada monitor */
    val big = mutableStateListOf<Tile?>(null, null)
    var stats by mutableIntStateOf(-1); private set
    /** jogo escolhido à mão para os números */
    var follow by mutableStateOf<Highlight?>(null)
    /** monitores trocados de lugar */
    var flip by mutableStateOf(false); private set
    var note by mutableStateOf<String?>(null); var turn by mutableIntStateOf(0); private set
    /** a tela que está escolhendo o que passar */
    var picking by mutableStateOf<Tile?>(null)
    /** pedido para trazer as telas para a frente */
    var raise by mutableIntStateOf(0)
    const val MOST = 4
    fun on(side: Int) = tiles.filter { it.side == side }
    fun shown(side: Int) = open && (tiles.any { it.side == side } || stats == side)
    fun say(s: String) { note = s; turn++ }

    val saved: Boolean get() = App.it.prefs.getString("muro", "")!!.isNotEmpty()
    private fun begin(v: AppVm) { vm = v; clear(); v.closeMini(); v.live.stop(); flip = App.it.prefs.getBoolean("muro_troca", false); mini = false; open = true }
    private fun clear() { tiles.toList().forEach(::empty); tiles.clear(); big[0] = null; big[1] = null; sound = null; picking = null; follow = null; stats = -1 }

    fun start(v: AppVm, s: Split) { begin(v); repeat(s.a) { tiles += Tile(0) }; repeat(s.b) { tiles += Tile(1) }; stats = s.stats
        // Como na TV, a primeira tela já começa com o último canal.
        if (s.stats < 0) work.launch { val t = tiles.firstOrNull() ?: return@launch; v.lastChannel?.split("/", limit = 2)?.let { (a, r) -> a.toLongOrNull()?.let { v.repo.dao.item(it, Kind.LIVE, r) } }?.takeIf { allowed(it) && !Highlights.discreet(it) }?.let { if (t.item == null) put(t, it) } } }

    /** Abre de novo como estava. */
    fun resume(v: AppVm) { val j = try { JSONObject(App.it.prefs.getString("muro", "")!!) } catch (e: org.json.JSONException) { return }; begin(v); stats = j.optInt("numeros", -1); val l = j.optJSONArray("telas") ?: JSONArray()
        for (n in 0 until l.length()) tiles += Tile(l.getJSONObject(n).optInt("lado"))
        val all = tiles.toList()
        work.launch { all.forEachIndexed { n, t -> val o = l.getJSONObject(n); val kind = o.optInt("tipo", -1); if (kind < 0) return@forEachIndexed; val i = v.repo.dao.item(o.getLong("lista"), kind, o.getString("id"))?.takeIf { allowed(it) } ?: return@forEachIndexed
            if (t !in tiles || t.item != null) return@forEachIndexed
            when (kind) { Kind.SERIES -> { val eps = try { v.episodes(i) } catch (e: Exception) { if (e is CancellationException) throw e; emptyList() }; (eps.firstOrNull { it.season == o.optInt("temporada") && it.number == o.optInt("episodio") } ?: eps.firstOrNull())?.let { episode(t, i, eps, it) } }; else -> put(t, i) } } } }

    private fun keep() { if (!open) return
        val j = JSONObject().put("numeros", stats).put("telas", JSONArray().apply { tiles.forEach { t -> put(JSONObject().put("lado", t.side).apply { t.item?.takeIf { !Highlights.discreet(it) }?.let { i -> put("tipo", i.kind).put("lista", i.sourceId).put("id", i.rid); t.reel?.now?.progress?.let { p -> put("temporada", p.season).put("episodio", p.number) } } }) } })
        App.it.prefs.edit().putString("muro", j.toString()).putBoolean("muro_troca", flip).apply() }

    fun allowed(i: Item) = vm.safe(i) && !vm.parents.locks(i)
    /** a lista deste título, se já houver mais telas abertas nela do que o provedor permite */
    fun full(i: Item): Source? = vm.sources.value.orEmpty().firstOrNull { it.id == i.sourceId }?.takeIf { s -> s.connections > 0 && tiles.count { it.item?.sourceId == s.id } > s.connections }
    private fun warn(i: Item) { full(i)?.let { say("A lista ${it.name} permite ${it.connections} por vez. Para ver mais, escolha algo de outra lista.") } }
    private fun empty(t: Tile) { t.job?.cancel(); t.job = null; t.reel?.let { r -> save(r); r.player.release() }; t.reel = null; t.live?.stop(); t.live = null; t.item = null; t.game = null; t.asked = null }

    /** Canal ou filme numa tela. [h]: o jogo, quando a pessoa escolheu por ele. */
    fun put(t: Tile, i: Item, h: Highlight? = null) {
        if (!allowed(i)) { say("Isto está bloqueado. Libere primeiro na janela principal."); return }
        if (i.kind == Kind.LIVE) { val p = t.live; if (p == null) empty(t); t.item = i; t.game = h; t.asked = h; t.job?.cancel()
            val l = p ?: vm.newPlayer(false).also { t.live = it }; l.play(i); vm.see(i, ""); watchGame(t, i) }
        else { empty(t); t.item = i; t.job = work.launch { try { val seen = vm.repo.dao.progressOf(i.sourceId, i.kind, i.rid).firstOrNull()
            roll(t, listOf(PlayItem(vm.repo.urls(i).first(), i.title, "", Progress(i.sourceId, "m:${i.rid}", i.kind, i.rid, position = 0, duration = 0, at = 0, profile = vm.me.id))), 0, seen?.position ?: 0, i); vm.see(i, "") } catch (e: UserError) { say(e.message.orEmpty()); t.item = null } } }
        settle(t, i) }
    fun episode(t: Tile, i: Item, all: List<Episode>, e: Episode) { if (!allowed(i)) return; empty(t); t.item = i; settle(t, i)
        t.job = work.launch { val from = vm.repo.dao.progressOf(i.sourceId, i.kind, i.rid).firstOrNull { it.season == e.season && it.number == e.number }?.position ?: 0; val p = vm.playOf(i, all, e, from); roll(t, p.items, p.index, from, i); vm.see(i, "T${e.season} E${e.number}") } }
    private fun settle(t: Tile, i: Item) { picking = null; hear(sound?.takeIf { it.item != null && it in tiles } ?: t); keep(); warn(i) }

    private suspend fun roll(t: Tile, items: List<PlayItem>, at: Int, from: Long, i: Item) { val agent = vm.repo.userAgent(i.sourceId)
        val p = buildPlayer(App.it, agentFactory(vm.repo.http).setUserAgent(agent), false, audio = vm.audioLang, text = vm.textLang, alone = false).apply { setMediaItems(items.map { mediaItem(it.url) }, at, from); prepare(); playWhenReady = true }
        val r = Reel(p, items); r.index = at; t.reel = r; hear(sound)
        p.addListener(object : Player.Listener {
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) { r.failed = true }
            override fun onPlaybackStateChanged(s: Int) { r.loading = s == Player.STATE_BUFFERING; if (s == Player.STATE_READY) r.failed = false; r.over = s == Player.STATE_ENDED; if (r.over) save(r) }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { r.playing = on; if (!on) save(r) }
            override fun onMediaItemTransition(m: androidx.media3.common.MediaItem?, reason: Int) { r.index = p.currentMediaItemIndex; r.pos = 0; r.total = 0; keep() }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && old.mediaItemIndex != new.mediaItemIndex) items[old.mediaItemIndex].progress.let { vm.saveProgress(it.copy(position = 100, duration = 100, at = System.currentTimeMillis()), items[new.mediaItemIndex].progress) } }
        })
        keep(); var n = 0; while (true) { delay(500); r.pos = p.currentPosition; r.total = p.duration.let { if (it == C.TIME_UNSET) 0 else it }; if (++n % 20 == 0 && p.isPlaying) save(r) } }
    private fun save(r: Reel) { val i = r.player.currentMediaItemIndex.coerceIn(r.items.indices); val d = r.player.duration.coerceAtLeast(0); if (d > 0) vm.saveProgress(r.items[i].progress.copy(position = r.player.currentPosition, duration = d, at = System.currentTimeMillis()), r.items.getOrNull(i + 1)?.progress) }

    /** De minuto em minuto, descobre que jogo está passando no canal. */
    private fun watchGame(t: Tile, i: Item) { t.job = work.launch { while (true) { val p = try { val now = System.currentTimeMillis(); vm.guide(i).firstOrNull { it.start <= now && it.stop > now } } catch (e: Exception) { if (e is CancellationException) throw e; null }
        val g = vm.gameOn(i, p); if (t.item?.id == i.id) t.game = t.asked?.takeIf { h -> !(vm.scores[h.game?.key] ?: h.game!!).over } ?: g ?: t.asked; delay(60_000) } } }

    fun hear(t: Tile?) { sound = t; tiles.forEach { x -> val v = if (x === t) 1f else 0f; x.live?.volume = v; x.reel?.player?.volume = v } }
    fun drop(t: Tile) { empty(t); if (big[t.side] === t) big[t.side] = null; tiles.remove(t); if (picking === t) picking = null; if (sound === t) hear(tiles.firstOrNull { it.item != null }); if (tiles.isEmpty()) close() else keep() }
    fun add(side: Int) { if (tiles.size >= MOST) { say("São até $MOST telas."); return }; big[side] = null; val t = Tile(side); tiles += t; picking = t; keep() }
    fun move(t: Tile) { if (big[t.side] === t) big[t.side] = null; t.side = 1 - t.side; big[t.side] = null; tiles.remove(t); tiles.add(t); keep() }
    fun grow(t: Tile) { big[t.side] = if (big[t.side] === t) null else t; if (t.item != null) hear(t) }
    fun swap() { flip = !flip; keep() }
    fun numbers(side: Int) { stats = if (stats >= 0) -1 else side; if (stats >= 0) big[stats] = null; keep() }
    fun toggle(t: Tile) { val p = t.reel?.player ?: return; if (t.reel!!.over) { p.seekTo(0); p.play() } else if (p.playWhenReady) p.pause() else p.play() }
    fun seek(t: Tile, to: Long) { val r = t.reel ?: return; val x = to.coerceAtLeast(0).let { if (r.total > 0) it.coerceAtMost(r.total - 1_000) else it }; r.player.seekTo(x); r.pos = x }
    fun retry(t: Tile) { t.live?.again(); t.reel?.let { it.failed = false; it.player.prepare() } }
    fun close() { if (!open) return; if (tiles.isNotEmpty()) keep(); clear(); open = false; mini = false }
    /** os jogos que os números acompanham */
    val games: List<Highlight> get() = (listOfNotNull(follow) + tiles.mapNotNull { it.game }).filter { it.game != null }.distinctBy { it.game!!.key }.take(2)
}
