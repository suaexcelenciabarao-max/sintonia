package tv.sintonia.app.cast

import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import tv.sintonia.app.*
import tv.sintonia.app.data.Highlights
import tv.sintonia.app.data.Item
import tv.sintonia.app.data.Kind
import tv.sintonia.app.player.Grabber
import tv.sintonia.app.ui.Tube
import java.io.File

/**
 * Jogar para a TV. O vídeo sai do celular e passa na TV; o celular vira o controle.
 * Muitas contas só aceitam uma conexão: por isso o celular para de tocar antes de a TV começar, e só um dos dois fala com o provedor.
 */
object Caster {
    enum class State { OFF, LINKING, READY, LOADING, PLAYING, PAUSED, FAILED }
    var state by mutableStateOf(State.OFF); private set
    val on get() = state != State.OFF
    var tv by mutableStateOf<Tv?>(null); private set
    var live by mutableStateOf<Item?>(null); private set
    var play by mutableStateOf<Screen.Play?>(null); private set
    var index by mutableIntStateOf(0); private set
    var pos by mutableLongStateOf(0L); private set
    var length by mutableLongStateOf(0L); private set
    /** -1: a TV não diz */
    var volume by mutableIntStateOf(-1); private set
    /** a lista de TVs, e o controle do que está passando */
    var asking by mutableStateOf(false); var panel by mutableStateOf(false)
    val found = mutableStateListOf<Tv>(); var looking by mutableStateOf(false); private set
    /** falso: o celular não está no Wi-Fi */
    var home by mutableStateOf(true); private set

    val title get() = live?.name ?: play?.items?.getOrNull(index)?.title.orEmpty()
    val text get() = live?.category ?: play?.items?.getOrNull(index)?.subtitle.orEmpty()
    /** o nome para a notificação e a tela bloqueada: conteúdo adulto não aparece ali */
    val shown get() = if ((live ?: play?.item)?.let(Highlights::discreet) == true) "" else title
    val busy get() = live != null || play != null

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob()); private val line = Dispatchers.IO.limitedParallelism(1)
    private var link: Link? = null; private var relay: Relay? = null; private var reel: Reel? = null; private var grab: Grabber? = null
    private var search: Job? = null; private var work: Job? = null; private var clockwork: Job? = null; private var lan: Lan? = null
    /** cresce a cada pedido: notícia de um pedido antigo não vale */
    private var turn = 0; private var direct = false; private var held = 0L; private var saved = 0L
    internal var make: (Lan, Tv, (Report) -> Unit) -> Link = { l, t, f -> if (t.chrome) Chrome(l, t, f) else Soap(l, t, f) }
    internal var seek: (Lan, () -> Boolean, (Tv) -> Unit) -> Unit = { l, go, f -> Finder.look(l, 12_000, go, f) }

    // ---------- achar ----------
    private var hunt = 0
    fun look(c: Context) { search?.cancel(); val n = ++hunt; found.clear(); val l = Lan.of(c); home = l != null; if (l == null) { looking = false; return }
        looking = true; search = scope.launch { try { withContext(Dispatchers.IO) { val me = coroutineContext; seek(l, { me.isActive }) { t -> scope.launch { if (n == hunt) add(t) } } } } finally { if (search === coroutineContext[Job]) looking = false } } }
    private fun add(t: Tv) { val i = found.indexOfFirst { it.host == t.host && it.port == t.port || it.host == t.host && it.chrome != t.chrome }
        // A mesma TV pode responder dos dois jeitos: o do Chromecast é o mais completo.
        if (i < 0) found += t else if (t.chrome && !found[i].chrome) found[i] = t }
    fun rest() { search?.cancel(); looking = false }

    // ---------- ligar ----------
    fun pick(vm: AppVm, t: Tv) { val c = vm.getApplication<App>(); val l = Lan.of(c) ?: run { home = false; return }; rest(); lan = l; val now = Stage.now(); val film = Stage.vod?.play ?: vm.film?.play
        if (film != null) film.items.getOrNull(now?.player?.currentMediaItemIndex ?: film.index)?.let { no(t, it.url) }?.let { vm.message = it; return }
        work?.cancel(); drop(); val n = ++turn; tv = t; state = State.LINKING
        work = scope.launch { var me: Link? = null; val k = make(l, t) { r -> scope.launch { if (me != null && link === me) hear(vm, r) } }; me = k
            withContext(Dispatchers.IO) { File(c.cacheDir, "tv").deleteRecursively() }
            if (!withContext(line) { k.open() }) { if (n == turn) { state = State.OFF; tv = null; vm.message = "Não consegui falar com ${t.name}. Veja se ela está ligada e no mesmo Wi-Fi." }; return@launch }
            if (n != turn) { withContext(NonCancellable + line) { k.close() }; return@launch }
            link = k; state = State.READY; asking = false; vm.lastTv = t; tick(vm)
            // Só agora o celular para: se a TV não respondesse, nada teria mudado aqui.
            val x = Stage.now(); val s = Stage.vod?.play ?: vm.film?.play
            if (x == null) { vm.message = "Conectado a ${t.name}. Agora escolha o que assistir."; return@launch }
            val at = x.player.currentPosition; val i = x.player.currentMediaItemIndex; val ch = x.live; Tube.off(); Stage.stop(); delay(700)
            if (ch != null) live(vm, ch) else if (s != null) film(vm, s, i, at); panel = true } }

    /** O que nem adianta mandar. Nulo: pode ir. */
    internal fun no(t: Tv, url: String): String? { val e = url.substringBefore('?').substringAfterLast('.').lowercase(); return if (t.chrome && e in setOf("ts", "avi", "wmv", "flv", "mpg", "mpeg", "rmvb")) "${t.name} não abre este tipo de arquivo. Dá para continuar vendo aqui no celular." else null }

    // ---------- mandar ----------
    fun live(vm: AppVm, c: Item) { val k = link ?: return; val t = tv ?: return; val h = lan ?: return; keep(vm); val n = ++turn; stopReel(); live = c; play = null; pos = 0; length = 0; state = State.LOADING; held = System.currentTimeMillis()
        work?.cancel(); work = scope.launch { val urls = vm.repo.urls(c); val agent = vm.repo.userAgent(c.sourceId); val rr = Reel(File(vm.getApplication<App>().cacheDir, "tv/$n")); reel = rr
            val g = Grabber(vm.repo.http, urls, agent, rr); grab = g; Thread({ g.run(Long.MAX_VALUE) }, "tv-canal").start()
            val ok = withContext(Dispatchers.IO) { rr.wait(2, 25_000) }; if (n != turn) return@launch
            if (!ok) { stopReel(); state = State.FAILED; return@launch }
            val base = relay(vm, h)?.live(rr) ?: run { state = State.FAILED; return@launch }
            withContext(line) { k.load(Media("$base/ao-vivo.${if (t.chrome) "m3u8" else "ts"}", if (t.chrome) Relay.HLS else "video/mpeg", c.name, c.category, c.logo, true, 0)) } } }

    fun film(vm: AppVm, s: Screen.Play, i: Int, from: Long) { val t = tv ?: return; val item = s.items.getOrNull(i) ?: return; no(t, item.url)?.let { vm.message = it; return }
        keep(vm); stopReel(); live = null; play = s; index = i; pos = from; length = 0; direct = item.url.startsWith("http"); send(vm) }
    private fun send(vm: AppVm) { val k = link ?: return; val h = lan ?: return; val s = play ?: return; val item = s.items[index]; val n = ++turn; state = State.LOADING; held = System.currentTimeMillis(); saved = held; val at = pos
        val e = item.url.substringBefore('?').substringAfterLast('.').lowercase(); val type = when (e) { "mkv" -> "video/x-matroska"; "webm" -> "video/webm"; "m3u8" -> Relay.HLS; "ts" -> "video/mpeg"; "avi" -> "video/x-msvideo"; else -> "video/mp4" }
        work?.cancel(); work = scope.launch { val url = if (direct) item.url else relay(vm, h)?.film(item.url, s.agent, type) ?: run { state = State.FAILED; return@launch }
            val art = vm.cachedMeta(s.item)?.let { it.poster ?: it.backdrop } ?: s.item.logo; if (n == turn) withContext(line) { k.load(Media(url, type, item.title, item.subtitle, art, false, at)) } } }
    private suspend fun relay(vm: AppVm, l: Lan): Relay? = relay ?: withContext(Dispatchers.IO) { Relay(l.host, vm.repo.http).takeIf { it.start(scope) } }?.also { relay = it }

    // ---------- ouvir ----------
    private fun hear(vm: AppVm, r: Report) { if (!on) return; if (r.volume >= 0 && System.currentTimeMillis() > quiet) volume = r.volume
        when (r.state) {
            Report.State.GONE -> { val name = tv?.name.orEmpty(); keep(vm); drop(); vm.message = "$name parou de receber o vídeo." }
            Report.State.FAILED -> { if (!busy || state == State.FAILED) return
                // A TV não chegou ao provedor sozinha: tenta pelo celular antes de desistir.
                if (play != null && direct) { direct = false; send(vm) } else { stopReel(); state = State.FAILED } }
            Report.State.ENDED -> { if (!busy || state == State.LOADING) return; val s = play
                if (s == null || length > 0 && pos < length * 85 / 100) { val name = tv?.name.orEmpty(); keep(vm); drop(); vm.message = "$name parou de receber o vídeo."; return }
                s.items[index].progress.let { vm.saveProgress(it.copy(position = 100, duration = 100, at = System.currentTimeMillis()), s.items.getOrNull(index + 1)?.progress) }
                if (vm.sleepEnd) { vm.fallAsleep(); return }
                if (index + 1 < s.items.size) { index++; pos = 0; length = 0; direct = s.items[index].url.startsWith("http"); s.items[index].progress.let { vm.see(s.item, if (it.season > 0) "T${it.season} E${it.number}" else "") }; send(vm) } else { play = null; state = State.READY; panel = false } }
            else -> { if (!busy || state == State.FAILED) return; if (r.length > 0) length = r.length; if (r.pos > 0 && System.currentTimeMillis() > still) pos = r.pos
                val to = when (r.state) { Report.State.PLAYING -> State.PLAYING; Report.State.PAUSED -> State.PAUSED; else -> State.LOADING }
                if (to == State.PAUSED && state == State.PLAYING) keep(vm); state = to } } }
    private var quiet = 0L; private var still = 0L
    private fun tick(vm: AppVm) { clockwork?.cancel(); clockwork = scope.launch { while (on) { delay(1_000); val k = link ?: break; if (state == State.PLAYING && live == null) pos += 1_000; launch(line) { k.ask() }
        val t = System.currentTimeMillis(); if (state == State.PLAYING && t - saved > 10_000) { saved = t; keep(vm) }
        // Nem abriu nem deu erro.
        if (state == State.LOADING && t - held > 40_000 && work?.isActive != true) hear(vm, Report(Report.State.FAILED)) else if (state == State.PLAYING) held = t } } }
    private fun keep(vm: AppVm) { val s = play ?: return; if (length <= 0 || pos <= 0) return; s.items.getOrNull(index)?.let { vm.saveProgress(it.progress.copy(position = pos, duration = length, at = System.currentTimeMillis()), s.items.getOrNull(index + 1)?.progress) } }

    // ---------- mandar parar, voltar, avançar ----------
    private fun tell(f: (Link) -> Unit) { val k = link ?: return; scope.launch(line) { f(k) } }
    fun toggle() { if (state == State.PLAYING) { tell { it.pause() }; state = State.PAUSED; Stage.vm?.let(::keep) } else if (state == State.PAUSED) { tell { it.play() }; state = State.PLAYING } }
    fun seekTo(ms: Long) { if (play == null) return; val t = ms.coerceIn(0, (length - 1_000).coerceAtLeast(0)); pos = t; still = System.currentTimeMillis() + 1_500; tell { it.seek(t) } }
    fun jump(ms: Long) = seekTo(pos + ms)
    fun loud(v: Int) { volume = v.coerceIn(0, 100); quiet = System.currentTimeMillis() + 1_500; val x = volume; tell { it.volume(x) } }
    /** Os botões de volume do celular mandam na TV. */
    fun louder(by: Int): Boolean { if (!on || volume < 0) return false; loud(volume + by); return true }
    fun again() { val v = Stage.vm ?: return; val c = live; if (c != null) live(v, c) else if (play != null) { direct = play!!.items[index].url.startsWith("http"); send(v) } }
    fun step(by: Int) { val v = Stage.vm ?: return; val c = live
        if (c == null) { val s = play ?: return; if (index + by in s.items.indices) film(v, s, index + by, 0); return }
        v.viewModelScope.launch { val l = Stage.queue.takeIf { q -> q.any { it.id == c.id } } ?: v.repo.dao.byCategory(v.ids(), Kind.LIVE, c.category, 2000); val open = l.filter { it.id == c.id || !v.parents.locks(it) }
            if (open.size > 1) v.watch(open[Math.floorMod(open.indexOfFirst { it.id == c.id } + by, open.size)]) } }

    /** Traz de volta para o celular, do mesmo ponto. */
    fun bring() { val v = Stage.vm ?: return; val c = live; val s = play; val i = index; val at = pos; keep(v); drop()
        scope.launch { delay(700); if (c != null) v.watch(c) else if (s != null) v.open(s.copy(index = i, from = at)) } }
    fun stop() { Stage.vm?.let(::keep); drop() }
    private fun stopReel() { grab?.stop(); grab = null; reel?.clear(); reel = null }
    private fun drop() { turn++; work?.cancel(); clockwork?.cancel(); stopReel(); relay?.stop(); relay = null; val k = link; link = null; if (k != null) scope.launch(line) { k.close() }
        state = State.OFF; tv = null; live = null; play = null; index = 0; pos = 0; length = 0; volume = -1; panel = false; asking = false }
}
