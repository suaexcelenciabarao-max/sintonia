package tv.sintonia.app

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.sintonia.app.cast.Caster
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer
import tv.sintonia.app.ui.Fit

data class PlayItem(val url: String, val title: String, val subtitle: String, val progress: Progress, val plot: String = "")

sealed interface Screen {
    data object Search : Screen
    data object Home : Screen
    data object Live : Screen
    data object Movies : Screen
    data object Series : Screen
    data object Settings : Screen
    data object Sports : Screen
    data object Mine : Screen
    data object Multi : Screen
    /** filmes e episódios baixados, só no celular */
    data object Saved : Screen
    data class Match(val h: Highlight) : Screen
    /** o jogo com os números ao lado */
    data class Panel(val h: Highlight) : Screen
    data class Table(val s: Standing) : Screen
    data class Trailer(val key: String, val title: String) : Screen
    data class Details(val item: Item) : Screen
    /** tudo o que a lista tem com uma pessoa do elenco de [from] */
    data class Star(val who: Person, val from: Item) : Screen
    data class Grid(val kind: Int, val category: String, /** um gênero junta várias categorias da lista */ val cats: kotlin.collections.List<String> = listOf(category), /** em vez de categorias, palavras no título */ val words: kotlin.collections.List<String> = emptyList()) : Screen
    data class Play(val item: Item, val items: kotlin.collections.List<PlayItem>, val index: Int, val from: Long, val agent: String) : Screen
    data class List(val id: Long) : Screen
    data class AddList(val xtream: Boolean) : Screen
    data class EditGuide(val id: Long) : Screen
    data object Status : Screen
    data object Parents : Screen
    /** 0 = perfil novo */
    data class EditProfile(val id: Int) : Screen
    data class KidsContent(val id: Int) : Screen
    /** arrumar favoritos e grupos; [group] já aberto */
    data class Organize(val group: Long = 0) : Screen
    /** escolher de uma vez o que entra num grupo */
    data class Fill(val group: Long, val kind: Int = Kind.LIVE) : Screen
    data class EditChannel(val item: Item?) : Screen
    data class Categories(val kind: Int) : Screen
}

class AppVm(app: Application) : AndroidViewModel(app) {
    val repo = (app as App).repo
    private val prefs = (app as App).prefs
    val live = newPlayer(true)
    fun newPlayer(alone: Boolean) = LivePlayer(getApplication(), repo.http, viewModelScope, alone, { repo.userAgent(it.sourceId) }, repo::urls) { Recorder.of(it)?.tape }
    /** canal na janelinha enquanto a pessoa navega */
    var mini by mutableStateOf(false); private set

    /** nulo enquanto o banco ainda está abrindo */
    val sources = repo.dao.sources().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Nenhuma lista carregada. "Meus canais" guarda só os canais avulsos e não conta; uma lista que ainda está entrando também não. */
    val noList get() = sources.value?.none { it.type != SourceType.CUSTOM && it.listAt > 0 } == true
    /** só há canais avulsos: a pessoa pode dispensar a entrada e seguir com eles */
    val ownOnly get() = noList && !sources.value.isNullOrEmpty() && sources.value!!.any { it.type == SourceType.CUSTOM }
    private var skipped by mutableStateOf(prefs.getBoolean("own_only", false))
    fun skipList(on: Boolean = true) { skipped = on; prefs.edit().putBoolean("own_only", on).apply() }
    /** a tela de entrada fica na frente do app */
    val gate get() = noList && !(ownOnly && skipped)
    /** cartazes do momento que aparecem atrás da tela de entrada */
    var window by mutableStateOf<tv.sintonia.app.data.Window?>(null); private set
    suspend fun loadWindow() { if (window == null) quietly { window = repo.window() } }
    val stack = mutableStateListOf<Screen>(Screen.Home)
    /** muda quando listas, guia ou favoritos mudam, para as telas recarregarem */
    var revision by mutableIntStateOf(0); private set
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    /** as imagens prontas para compartilhar; a folha aparece enquanto houver */
    var sharing by mutableStateOf<List<Flyer>?>(null)
    fun share(make: suspend () -> List<Flyer>) { if (kids) return; viewModelScope.launch { sharing = make().ifEmpty { null } } }
    private var board by mutableStateOf<List<Highlight>>(emptyList())
    /** O perfil infantil não tem jogos nem destaques, mesmo que uma busca começada antes termine agora. */
    val highlights: List<Highlight> get() = if (kids) emptyList() else board
    /** falso até a primeira busca de destaques terminar */
    var highlightsReady by mutableStateOf(false); private set
    var clock by mutableLongStateOf(System.currentTimeMillis()); private set
    var fullscreen by mutableStateOf(false)
    var liveCategory by mutableStateOf<String?>(null)
    var lastChannel: String? get() = prefs.getString(Mine.key(prefs, "last"), null); set(v) = prefs.edit().putString(Mine.key(prefs, "last"), v).apply()
    var audioLang: String get() = prefs.getString("audio", "pt").orEmpty(); set(v) = prefs.edit().putString("audio", v).apply()
    /** vazio = sem legenda */
    var textLang: String get() = prefs.getString("text", "").orEmpty(); set(v) = prefs.edit().putString("text", v).apply()
    private var look by mutableStateOf(SubStyle.of(prefs.getString("sub_look", "").orEmpty(), prefs.getInt("textSize", 1)))
    /** aparência das legendas, igual em todos os vídeos */
    var subStyle: SubStyle get() = look; set(v) { look = v; prefs.edit().putString("sub_look", v.toString()).apply() }
    var autoTrailer: Boolean get() = prefs.getBoolean("trailer", true); set(v) = prefs.edit().putBoolean("trailer", v).apply()
    var loudTrailer: Boolean get() = prefs.getBoolean("loud", true); set(v) = prefs.edit().putBoolean("loud", v).apply()
    var autoPreview: Boolean get() = prefs.getBoolean("preview", true); set(v) = prefs.edit().putBoolean("preview", v).apply()
    /** trailer e canal começam quando a pessoa para em cima, também no Início; o que fica parado de fábrica são as fileiras */
    var homePreview: Boolean get() = prefs.getBoolean("home_preview", true); set(v) = prefs.edit().putBoolean("home_preview", v).apply()

    // ---------- modo leve ----------
    val lite = Lite(prefs, (app as App).meter)
    /** O que a pessoa escolheu, menos o que o modo leve ou o sono desligam agora. */
    val trailers get() = autoTrailer && !lite.on && !asleep && (homePreview || stack.last() != Screen.Home)
    val previews get() = !PHONE && autoPreview && !lite.on && !asleep
    val moves get() = roam && !lite.on && !asleep
    fun frame(ms: Long) { lite.frame(ms)?.let { message = it } }
    /** o canal pesa demais para a internet de agora e a lista tem uma versão mais leve */
    data class Ease(val from: Item, val to: Item)
    var ease by mutableStateOf<Ease?>(null); private set
    private val stay = HashSet<Long>()
    private fun offerLighter(c: Item) { if (c.id in stay || ease != null || !fullscreen) return; viewModelScope.launch {
        val to = Rescue.lighter(c, repo.dao.loose(ids(), Kind.LIVE, Titles.channelKey(c.name).split(" ").maxBy { it.length }, 400)) ?: return@launch
        if (live.channel?.id == c.id && fullscreen && stack.last() == Screen.Live) ease = Ease(c, to) } }
    fun takeEase() { val e = ease ?: return; ease = null; stay += e.to.id; backup = null; watching = e.to; see(e.to, ""); live.play(e.to); message = "Passando em ${e.to.name}, que pede menos internet." }
    fun refuseEase() { ease?.let { stay += it.from.id }; ease = null }

    // ---------- timer para dormir ----------
    /** hora de parar; nulo sem timer */
    var sleepAt by mutableStateOf<Long?>(null); private set
    /** para quando o filme ou episódio de agora terminar */
    var sleepEnd by mutableStateOf(false); private set
    /** último minuto: a pergunta "ainda está aí?" */
    var dozing by mutableStateOf(false); private set
    /** tudo parado e a tela apagada */
    var asleep by mutableStateOf(false); private set
    private var sleeper: Job? = null
    /** Repete enquanto a tela do filme existir, mesmo com o app fora da vista: o Compose para de desenhar, isto não. */
    fun keeping(what: () -> Unit) = viewModelScope.launch { while (true) { delay(10_000); what() } }
    fun sleepIn(ms: Long) { noSleep(); sleepAt = System.currentTimeMillis() + ms; sleeper = viewModelScope.launch { delay((ms - 60_000).coerceAtLeast(0)); dozing = true; delay(minOf(ms, 60_000)); fallAsleep() } }
    fun sleepAtEnd() { noSleep(); sleepEnd = true }
    fun noSleep() { sleeper?.cancel(); sleeper = null; sleepAt = null; sleepEnd = false; dozing = false }
    fun fallAsleep() { val j = sleeper; sleeper = null; noSleep(); Floating.hide(getApplication()); asleep = true; hop = null; ease = null; fixing?.cancel(); if (PHONE) Caster.stop(); closeMini(); tab(Screen.Home); live.stop(); j?.cancel() }
    fun wake() { asleep = false }

    /** muda quando algo é assistido, para "Continuar assistindo" e o histórico recarregarem */
    var watched by mutableIntStateOf(0); private set
    var tmdbKey: String get() = prefs.getString("tmdb", "").orEmpty(); private set(v) = prefs.edit().putString("tmdb", v).apply()

    private val guides = mutableMapOf<Long, List<Programme>>()
    private val metas = mutableMapOf<Long, Meta>()
    private val full = mutableSetOf<Long>()
    private val series = mutableMapOf<Long, List<Episode>>()
    /** filmes e séries já assistidos por inteiro */
    var done by mutableStateOf<Set<String>>(emptySet()); private set
    fun isDone(i: Item) = "${i.sourceId}/${i.kind}/${i.rid}" in done
    private suspend fun loadDone() { done = repo.dao.doneTitles().mapTo(HashSet()) { "${it.sourceId}/${it.kind}/${it.rid}" } }
    /** muda a cada entrada numa aba, para as fileiras não abrirem sempre na mesma ordem */
    var visit by mutableIntStateOf(kotlin.random.Random.nextInt()); private set
    /** Fileiras que andam sozinhas; de fábrica ficam paradas. Nome novo: o "roam" antigo ficou ligado em quem atualizou o app, sem a pessoa ter pedido. */
    var roam: Boolean get() = prefs.getBoolean("roam_on", false); set(v) = prefs.edit().putBoolean("roam_on", v).apply()
    /** tamanho da imagem de cada canal, para não precisar ajustar de novo */
    private var fits by mutableStateOf(prefs.getString("fits", "").orEmpty().lines().filter { '\t' in it }.associate { it.substringBefore('\t') to Fit.of(it.substringAfter('\t')) })
    fun fitOf(c: Item?) = fits["${c?.sourceId}/${c?.rid}"] ?: Fit.ORIGINAL
    fun setFit(c: Item, f: Fit) { val k = "${c.sourceId}/${c.rid}"; fits = if (f == Fit.ORIGINAL) fits - k else fits + (k to f); prefs.edit().putString("fits", fits.entries.joinToString("\n") { "${it.key}\t${it.value.name}" }).apply() }
    /** categorias e destaques em outra ordem a cada visita */
    /** Celular: a última TV que recebeu vídeo. */
    var lastTv: tv.sintonia.app.cast.Tv? get() = tv.sintonia.app.cast.Tv.unpack(prefs.getString("last_tv", null)); set(v) { prefs.edit().putString("last_tv", v?.pack()).apply() }
    var vary: Boolean get() = prefs.getBoolean("vary", true); set(v) = prefs.edit().putBoolean("vary", v).apply()
    /** muda a cada visita a Filmes ou Séries, para as categorias virem em outra ordem */
    var mix by mutableIntStateOf(kotlin.random.Random.nextInt()); private set
    /** títulos do destaque grande de cada aba */
    val stars = mutableStateMapOf<Int, List<Item>>()

    init {
        viewModelScope.launch { while (true) { delay(20_000); clock = System.currentTimeMillis() } }
        val door = viewModelScope.launch { boot(); loadDone() }
        viewModelScope.launch { while (true) { delay(10_000); if (ready && kids && !away && !asleep && !choosing) spend(10) } }
        viewModelScope.launch { quietly { repo.tidyCustom() } }
        viewModelScope.launch { while (true) { delay(5_000); lite.tick()?.let { message = it } } }
        // Com os avisos de gol ligados, o placar é conferido em qualquer tela do app.
        viewModelScope.launch { while (true) { delay(40_000); if (tastes.goals > 0 && !away && !kids) { refreshScores(); refreshBeats(); afterGame() } } }
        viewModelScope.launch { door.join(); loadHighlights(); while (true) { check(); delay(3_600_000) } }
    }

    // ---------- perfis ----------
    var people by mutableStateOf<List<Profile>>(emptyList()); private set
    /** quem está usando agora */
    var me by mutableStateOf(Profile(1, "Principal", icon = "rosto")); private set
    val kids get() = me.kids
    /** já se sabe quem está usando; antes disso nada é mostrado */
    var ready by mutableStateOf(false); private set
    /** a tela "Quem está assistindo?" */
    var choosing by mutableStateOf(false)
    /** ela apareceu ao abrir o app: ainda não há ninguém escolhido */
    var cold by mutableStateOf(false); private set
    /** categorias liberadas no perfil infantil, "tipo/categoria" */
    private var free by mutableStateOf<Set<String>>(emptySet())
    /** o que é gravado em nome de alguém nunca cruza com a troca de pessoa */
    private val personal = Mutex()
    /** Ao abrir: -1 continua com o último (o normal), 0 pergunta quem é, outro número entra direto naquele perfil. Até a 0.10.4 o normal era perguntar: o zero antigo não conta como escolha. */
    var startIn: Int get() = prefs.getInt("abrir_em", prefs.getInt("start_in", 0).takeIf { it > 0 } ?: -1); set(v) = prefs.edit().putInt("abrir_em", v).apply()
    private suspend fun boot() {
        val d = repo.dao; if (d.profiles().none { it.id == 1 }) d.addProfile(Profile(1, "Principal", icon = "rosto"))
        val l = d.profiles(); var now = l.firstOrNull { it.id == d.me() } ?: l.first()
        // Quem fechou o app no infantil volta no infantil: abrir de novo não pode ser um jeito de escapar.
        l.firstOrNull { it.id == startIn && it.id != now.id && !asksPin(now, it) }?.let { now = it }
        settle(now); if (l.size > 1 && (startIn == 0 || now.locked && parents.on)) { cold = true; choosing = true }
        ready = true
    }
    private fun asksPin(from: Profile, to: Profile) = parents.on && (from.kids && from.id != to.id || to.locked)
    private suspend fun settle(p: Profile) {
        val d = repo.dao; free = if (p.kids) d.kidCats(p.id).mapTo(HashSet()) { "${it.kind}/${it.category}" } else emptySet(); val all = d.profiles()
        // Daqui em diante, sem pausas: a pessoa nova nunca aparece com o tempo de outra.
        d.setWho(Who(profile = p.id, kids = p.kids)); prefs.edit().putInt(Mine.WHO, p.id).putBoolean(Mine.KIDS, p.kids).apply(); me = p; people = all; loadTime(); newEps = fresh.list
    }
    /** Escolheram alguém. Sair do infantil, ou entrar num perfil com cadeado, pede sempre o PIN, mesmo digitado há pouco. */
    fun enter(p: Profile) { if (p.id == me.id && !cold) { choosing = false; return }; if (asksPin(me, p)) pinFor = { change(p) } else change(p) }
    /** Abriram um lembrete ou uma sugestão da tela inicial: vai direto, a não ser que o perfil peça PIN. */
    private fun skipDoor(): Boolean { if (cold && me.locked && parents.on) { message = "Escolha o perfil antes."; return false }; cold = false; choosing = false; return true }
    /** Abre "Quem está assistindo?" a partir do menu. */
    fun choose() { closeMini(); choosing = true }
    /** Criar ou mudar um perfil a partir de "Quem está assistindo?": ao terminar, volta para lá. */
    fun manage(id: Int) { cold = false; choosing = false; toDoor = true; open(Screen.EditProfile(id)) }
    private var toDoor = false
    private var changing: Job? = null
    private fun change(p: Profile, then: suspend () -> Unit = {}) { if (changing?.isActive == true) return
        changing = viewModelScope.launch {
            if (p.id != me.id) {
                fixing?.cancel(); seeing?.cancel(); noSleep(); hop = null; ease = null; goal = null; sending = null; dropSnip(); snipped = null; recBook = false; sendBack = null; due = null; arrived = emptyList(); clash = null; recAsk = null; favAsk = null
                if (PHONE) Caster.stop(); closeMini(); fullscreen = false; guest = false; covered.clear(); stack.clear(); stack += Screen.Home
                // O filme guarda onde parou ao sair da tela; só depois a pessoa muda.
                withTimeoutOrNull(1_500) { while (filmLeaving != null) delay(16) }
                picking.values.forEach { it.cancel() }; picking.clear(); previous = null; watching = null; liveCategory = null
                personal.withLock { settle(p) }
                stars.clear(); shelves.clear(); covers.clear(); changed(); loadDone(); watched++; visit++; if (!p.kids) tasted()
                // Os destaques foram achados só entre os canais que a pessoa anterior podia ver: do infantil para o adulto, os jogos ficavam "fora da sua lista".
                known = emptyList(); board = tastes.trim(known) { "" }; relight(0)
                message = if (p.kids) "Perfil infantil: ${p.name}." else "Olá, ${p.name}."
            }
            if (p.kids) parents.lock(); cold = false; choosing = false; then()
        } }
    /** Pede o PIN, se houver um, antes de uma decisão de adulto. */
    fun guarded(go: () -> Unit) { if (parents.on) pinFor = go else go() }
    /** o que o perfil de agora pode ver */
    fun safe(i: Item) = !kids || "${i.kind}/${i.category}" in free
    private fun mayOpen(s: Screen) = !kids || when (s) { Screen.Home, Screen.Live, Screen.Movies, Screen.Series, Screen.Search, Screen.Saved, is Screen.Grid, is Screen.Star -> true; is Screen.Details -> safe(s.item); is Screen.Play -> safe(s.item) && !spent; is Screen.AddList -> gate; else -> false }
    /** Grava um perfil novo ou mudado. Um infantil novo já vem com as categorias que têm nome de criança. */
    fun saveProfile(p: Profile, done: (Profile) -> Unit = {}) = viewModelScope.launch {
        val d = repo.dao; val old = d.profiles().firstOrNull { it.id == p.id }; val id = if (old == null) d.addProfile(p.copy(id = 0)).toInt() else { d.saveProfile(p); p.id }; val now = p.copy(id = id)
        if (now.kids && old?.kids != true && d.kidCats(id).isEmpty()) d.allowKids((0..2).flatMap { k -> d.allCategories(ids(), k).filter { Kids.sure(it.category) }.map { KidCat(id, k, it.category) } })
        people = d.profiles(); if (id == me.id) settle(now); done(now)
    }
    fun dropProfile(p: Profile) { if (p.id == 1) return; fun gone() = viewModelScope.launch { repo.dao.dropProfile(p.id); Mine.forget(prefs, p.id); if (startIn == p.id) startIn = -1; people = repo.dao.profiles(); message = "Perfil ${p.name} apagado." }
        if (p.id == me.id) change(people.first { it.id == 1 }) { gone() } else gone() }

    // ---------- tempo do infantil ----------
    /** segundos usados hoje e os que um adulto liberou a mais */
    var used by mutableIntStateOf(0); private set
    private var bonus by mutableIntStateOf(0); private var usedOn = ""
    val timeLeft get() = me.minutes * 60 + bonus - used
    /** acabou o tempo de hoje */
    val spent get() = kids && me.minutes > 0 && timeLeft <= 0
    private fun loadTime() { usedOn = day(System.currentTimeMillis()); val l = prefs.getString("kid_time@${me.id}", "").orEmpty().split('|'); val same = l.size == 3 && l[0] == usedOn; used = if (same) l[1].toIntOrNull() ?: 0 else 0; bonus = if (same) l[2].toIntOrNull() ?: 0 else 0 }
    private fun keepTime() = prefs.edit().putString("kid_time@${me.id}", "$usedOn|$used|$bonus").apply()
    fun spend(s: Int) { if (!kids || me.minutes <= 0) return; if (day(System.currentTimeMillis()) != usedOn) loadTime(); if (spent) return
        val was = timeLeft; used += s; keepTime(); if (was > 300 && timeLeft <= 300 && timeLeft > 0) message = "Faltam 5 minutos para acabar o tempo de hoje."
        if (spent) { message = null; closeMini(); tab(Screen.Home); live.stop() } }
    fun moreTime(minutes: Int) = guarded { bonus += (-timeLeft).coerceAtLeast(0) + minutes * 60; keepTime() }

    // ---------- grupos de favoritos ----------
    /** item com o menu de favoritos aberto */
    var favAsk by mutableStateOf<Item?>(null)
    /** Segurar OK num canal, filme ou série. No infantil não há grupos: marca e desmarca direto. */
    fun favor(i: Item) { if (kids) toggleFavorite(i) else favAsk = i }
    fun setGroup(g: Long, i: Item, on: Boolean) = viewModelScope.launch { val d = repo.dao; if (on) d.favorite(Favorite(i.sourceId, i.kind, i.rid, System.currentTimeMillis(), grp = g)) else if (g == 0L) d.unfavorite(i.sourceId, i.kind, i.rid) else d.ungroup(g, i.sourceId, i.kind, i.rid); revision++ }
    fun setAll(g: Long, l: List<Item>, on: Boolean) = viewModelScope.launch { if (on) repo.dao.favoriteAll(g, l, System.currentTimeMillis()) else repo.dao.ungroupAll(g, l); revision++ }
    fun newGroup(name: String, i: Item? = null, done: (Long) -> Unit = {}) { val n = name.trim().take(24); if (n.isEmpty()) { message = "Dê um nome ao grupo."; return }
        viewModelScope.launch { val d = repo.dao; val l = d.groups(); val id = l.firstOrNull { Titles.norm(it.name) == Titles.norm(n) }?.id ?: d.addGroup(FavGroup(name = n, profile = d.me(), pos = (l.maxOfOrNull { it.pos } ?: 0) + 1))
            if (i != null) { d.favorite(Favorite(i.sourceId, i.kind, i.rid, System.currentTimeMillis(), grp = id)); message = "${if (i.kind == Kind.LIVE) i.name else i.title} entrou em $n." }; revision++; done(id) } }
    fun renameGroup(g: FavGroup, name: String) { if (name.isNotBlank()) viewModelScope.launch { if (repo.dao.groups().any { it.id != g.id && Titles.norm(it.name) == Titles.norm(name) }) { message = "Já existe um grupo com esse nome."; return@launch }; repo.dao.saveGroups(listOf(g.copy(name = name.trim().take(24)))); revision++ } }
    fun moveGroup(g: FavGroup, by: Int) = viewModelScope.launch { val l = repo.dao.groups().toMutableList(); val at = l.indexOfFirst { it.id == g.id }; val to = at + by; if (at < 0 || to !in l.indices) return@launch; l.add(to, l.removeAt(at)); repo.dao.saveGroups(l.mapIndexed { n, x -> x.copy(pos = n + 1) }); revision++ }
    /** O grupo some; o que estava nele continua nos favoritos. */
    fun dropGroup(g: FavGroup) = viewModelScope.launch { repo.dao.emptyGroup(g.id); repo.dao.dropGroupRow(g.id); message = "Grupo ${g.name} apagado. Os favoritos continuam."; revision++ }
    fun arrange(g: Long, kind: Int, l: List<Item>) = viewModelScope.launch { repo.dao.arrange(g, kind, l.map { it.sourceId to it.rid }); revision++ }

    // ---------- controle dos pais ----------
    val parents = Parents(prefs)
    /** o que fazer depois do PIN certo; não nulo = a pergunta está na tela */
    var pinFor by mutableStateOf<(() -> Unit)?>(null)
    private fun needsPin(s: Screen) = !parents.open && when (s) { is Screen.Details -> parents.locks(s.item); is Screen.Play -> parents.locks(s.item); is Screen.Grid -> s.cats.any { parents.covers(s.kind, it) }
        Screen.Parents, is Screen.Categories, is Screen.EditProfile, is Screen.KidsContent -> true; Screen.Settings, is Screen.List, is Screen.AddList -> parents.settings; else -> false }

    // ---------- gravação ----------
    val recordings = repo.dao.recordingsFlow().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** a lista só aceita uma conexão e ela está com a gravação */
    data class Clash(val live: Recorder.Live, val go: () -> Unit, /** a gravação agendada começou agora, com outro canal na tela */ val fresh: Boolean = false)
    var clash by mutableStateOf<Clash?>(null)
    /** gravação escolhida em Minha lista */
    var recAsk by mutableStateOf<Recording?>(null)
    fun clashOf(i: Item): Recorder.Live? { if (sources.value.orEmpty().firstOrNull { it.id == i.sourceId }?.connections != 1) return null
        return Recorder.active.values.firstOrNull { it.rec.sourceId == i.sourceId && !(i.kind == Kind.LIVE && it.rec.rid == i.rid) } }
    /** Tudo que abre vídeo passa por aqui: o PIN e a conexão única da lista. */
    private fun allow(i: Item, go: () -> Unit) { if (!safe(i)) { message = "Isto não está liberado neste perfil."; return }; if (spent) return; if (parents.locks(i)) { pinFor = { allow(i, go) }; return }; val r = clashOf(i); if (r != null) clash = Clash(r, go) else roomFor(i, go) }
    /** A lista só aceita uma conexão e ela está com um download: ele espera, e o provedor ganha um instante para perceber. */
    private fun roomFor(i: Item, go: () -> Unit) { if (sources.value.orEmpty().firstOrNull { it.id == i.sourceId }?.connections == 1 && Downloads.hold(i.sourceId)) viewModelScope.launch { delay(1_200); go() } else go() }
    /** O canal que começa sozinho ao navegar: nunca pergunta nada, só deixa de abrir. */
    fun preview(c: Item) { if (!(PHONE && Caster.on) && safe(c) && !spent && !parents.locks(c) && clashOf(c) == null) roomFor(c) { live.play(c) } }
    fun endClash(stopIt: Boolean) { val k = clash ?: return; clash = null; if (!stopIt) { if (k.fresh) viewModelScope.launch { repo.dao.item(k.live.rec.sourceId, Kind.LIVE, k.live.rec.rid)?.let(::watch) }; return }
        if (k.live.rec.id == snip) dropSnip(); Recorder.stop(k.live.rec.id); viewModelScope.launch { repeat(40) { if (k.live.rec.id in Recorder.active) delay(250) }; k.go() } }
    /** Grava [c] de [start] a [stop]. [send]: é um trecho, e o QR code abre assim que ele termina. */
    fun record(c: Item, title: String, icon: String, start: Long, stop: Long, send: Boolean = false) = viewModelScope.launch {
        val now = System.currentTimeMillis(); val at = Recorder.place(getApplication())
        if (at == null || at.free < 2 * tv.sintonia.app.player.Tape.SPARE) { message = if (at == null) "Não encontrei onde guardar a gravação." else "Falta espaço para gravar: restam ${Recorder.size(at.free)}."; return@launch }
        val same = recordings.value.filter { it.state <= Rec.ON && it.stop > now }
        if (same.any { it.sourceId == c.sourceId && it.rid == c.rid && it.start < stop && it.stop > start }) { message = "Este canal já está marcado para gravar nesse horário."; return@launch }
        val one = sources.value.orEmpty().firstOrNull { it.id == c.sourceId }?.connections == 1
        same.firstOrNull { one && it.sourceId == c.sourceId && it.start < stop && it.stop > start }?.let { message = "Sua lista aceita uma conexão por vez, e já há uma gravação de ${it.title} nesse horário."; return@launch }
        val r = Recording(sourceId = c.sourceId, rid = c.rid, channel = c.name, title = title, icon = icon, start = start, stop = stop); val id = repo.dao.saveRecording(r)
        if (start - Recorder.LEAD > now + 5_000) { Recorder.schedule(getApplication(), r.copy(id = id)); message = "Combinado: vou gravar $title. Deixe o aparelho ligado na tomada. Para cancelar, abra o programa de novo."; return@launch }
        val here = live.channel?.id == c.id; if (here) live.hush()
        if (Recorder.begin(getApplication(), id)) { if (send) awaitSnip(id); message = if (send) word("Gravando o trecho. Aperte OK para terminar.", "Gravando o trecho. Toque em Gravar para terminar.") else "Gravando $title." } else { repo.dao.saveRecording(r.copy(id = id, state = Rec.FAILED, note = "O Android não deixou gravar")); if (here) live.live() }
        if (here) follow(c)
    }
    /** O canal na tela passa a ser lido da própria gravação: uma conexão só para os dois. */
    private fun follow(c: Item) = viewModelScope.launch { for (n in 0 until 60) { delay(250); if ((Recorder.of(c)?.tape?.size ?: 0) > 600_000) break }; if (live.channel?.id == c.id) live.live() }
    /** A gravação marcada ou em andamento que pega este programa. Conta o meio dele: as sobras de antes e de depois invadem os vizinhos. */
    fun taping(c: Item, start: Long, stop: Long, l: List<Recording> = recordings.value) = l.firstOrNull { val mid = (start + stop) / 2; it.state <= Rec.ON && it.sourceId == c.sourceId && it.rid == c.rid && it.start <= mid && it.stop > mid }
    fun stopRecording(r: Recording) = viewModelScope.launch { if (r.id == snip) dropSnip(); if (r.id in Recorder.active) Recorder.stop(r.id) else { Recorder.cancel(getApplication(), r.id); if (r.state == Rec.WAIT) repo.dao.dropRecording(r.id) }; message = if (r.state == Rec.WAIT) "Gravação cancelada." else "Gravação encerrada." }
    fun dropRecording(r: Recording) = viewModelScope.launch { if (r.id == snip) dropSnip(); repo.dao.dropRecording(r.id); Recorder.cancel(getApplication(), r.id); if (r.id in Recorder.active) Recorder.stop(r.id) else if (r.file.isNotEmpty()) withContext(Dispatchers.IO) { java.io.File(r.file).delete() }; repo.dao.forgetProgress(r.sourceId, Kind.MOVIE, "gravacao${r.id}"); message = "Gravação apagada." }
    /** o trecho que está sendo gravado para o celular, e o que acabou de ficar pronto */
    var snip by mutableStateOf<Long?>(null); private set
    var snipped by mutableStateOf<Recording?>(null)
    private var snipping: Job? = null
    /** Desiste do QR code; a gravação em si continua ou fica guardada. */
    private fun dropSnip() { snipping?.cancel(); snip = null }
    private fun awaitSnip(id: Long) { snipping?.cancel(); snip = id; snipping = viewModelScope.launch {
        var r = repo.dao.recording(id); while (r != null && r.state < Rec.DONE) { delay(300); r = repo.dao.recording(id) }
        snip = null; if (r?.state == Rec.DONE) snipped = r else if (r != null) message = "Não consegui gravar o trecho. ${r.note}" } }
    /** Termina a gravação [id] e abre o QR code. Vale também para uma gravação comum em andamento. */
    fun endSnip(id: Long) { val l = Recorder.active[id]
        // O arquivo com menos de 1 MB é tratado como canal que não abriu.
        if (l == null || l.tape.size < 1_500_000) { message = "Está começando a gravar. Espere mais uns segundos."; return }
        if (snip != id) awaitSnip(id); Recorder.stop(id) }
    /** a lista de gravações aberta por cima do canal */
    var recBook by mutableStateOf(false)
    /** o canal que estava na tela cheia e volta quando o envio fecha */
    private var sendBack: Item? = null
    fun endSend() { sending = null; val c = sendBack; sendBack = null; if (c != null && stack.last() == Screen.Live && fullscreen) watch(c) }
    /** gravação que está indo para o celular */
    var sending by mutableStateOf<Recording?>(null)
    fun sendRecording(r: Recording) = viewModelScope.launch {
        if (!java.io.File(r.file).exists()) { message = "O arquivo não está aqui. Se ele foi para um pen drive, conecte de novo."; return@launch }
        val cat = repo.dao.anyItem(r.sourceId, Kind.LIVE, r.rid)?.category.orEmpty()
        fun go() { sendBack = live.channel?.takeIf { fullscreen && stack.last() == Screen.Live }; closeMini(); live.stop(); sending = r }
        if (!parents.open && parents.covers(Kind.LIVE, cat)) pinFor = { go() } else go()
    }
    /** O player da telinha onde se escolhe o trecho: arquivo do aparelho, com os mesmos decodificadores do app. */
    fun clipPlayer(): androidx.media3.exoplayer.ExoPlayer = tv.sintonia.app.player.localPlayer(getApplication())
    fun playRecording(r: Recording) = viewModelScope.launch {
        if (!java.io.File(r.file).exists()) { message = "O arquivo não está aqui. Se ele foi para um pen drive, conecte de novo."; return@launch }
        val cat = repo.dao.anyItem(r.sourceId, Kind.LIVE, r.rid)?.category.orEmpty(); val rid = "gravacao${r.id}"
        val i = Item(id = -r.id, sourceId = 0, kind = Kind.MOVIE, rid = rid, name = r.title, title = r.title, norm = Titles.norm(r.title), category = cat, logo = r.icon)
        val from = repo.dao.progressOf(r.sourceId, Kind.MOVIE, rid).firstOrNull()?.let { if (it.duration > 0 && it.position > it.duration * .95) 0 else it.position } ?: 0
        fun go() = open(Screen.Play(i, listOf(PlayItem(android.net.Uri.fromFile(java.io.File(r.file)).toString(), r.title, "Gravado de ${r.channel}, ${tv.sintonia.app.ui.day(r.start, clock)}", Progress(r.sourceId, "g:${r.id}", Kind.MOVIE, rid, position = 0, duration = 0, at = 0, profile = me.id))), 0, from, ""))
        if (!parents.open && parents.covers(Kind.LIVE, cat)) pinFor = { go() } else go()
    }
    init { viewModelScope.launch { Recorder.tidy(getApplication()) }
        // Uma gravação agendada começou com o app aberto.
        viewModelScope.launch { var was = emptySet<Long>(); snapshotFlow { Recorder.active.toMap() }.collect { m -> val news = m.filterKeys { it !in was }.values; was = m.keys
            for (n in news) { val c = live.channel ?: continue; if (c.sourceId != n.rec.sourceId) continue
                if (c.rid == n.rec.rid) { if (live.status == LivePlayer.Status.PLAYING && !live.fromTape && !live.shifted) { live.hush(); follow(c) } }
                else if (clashOf(c) != null) { if (fullscreen) clash = Clash(n, { live.live() }, true) else live.stop() } } } } }

    // ---------- pausar e voltar no tempo ----------
    /** guardar o canal o tempo todo, para poder voltar mesmo sem ter pausado */
    var keepLive: Boolean get() = prefs.getBoolean("keep_live", false); set(v) { prefs.edit().putBoolean("keep_live", v).apply(); live.keep = v }
    fun pauseLive() { if (live.held) live.resume() else if (live.status != LivePlayer.Status.PLAYING) return else if (!live.pause()) message = "Falta espaço no aparelho para pausar o ao vivo." }
    /** Anda no tempo; no ao vivo, usa o que está guardado aqui ou, senão, o que o provedor guarda. */
    fun hop(ms: Long) { val c = live.channel ?: return; if (ms > 0 && !live.shifted) return; if (live.jump(ms)) return
        if (c.archive > 0) live.rewind(System.currentTimeMillis() + ms.coerceAtMost(-60_000), System.currentTimeMillis()) else message = "Este provedor não guarda o que já passou neste canal. Pause primeiro e aí dá para voltar." }
    fun replay(c: Item, p: Programme) { if (live.channel?.id != c.id) live.play(c); live.rewind(p.start, p.stop) }

    // ---------- de quem é o problema ----------
    /** O aviso que aparece quando um canal não abre. */
    suspend fun blame(c: Item): Verdict { val n = repo.health.net(); val code = live.refusal
        if (n == null) return Verdict(Blame.NET, "Sua internet caiu", "O canal volta sozinho quando ela voltar.")
        val s = repo.dao.source(c.sourceId); val p = if (s == null) null else repo.probe(s)
        return if (p != null && p.refused) Verdict(Blame.PROVIDER, "O provedor recusou a sua conta", "Sua internet está boa, mas ${p.why}. Fale com o provedor.")
        else if (p != null && !p.ok) Verdict(Blame.PROVIDER, "O servidor do provedor está fora do ar", "Sua internet está boa, mas ${p.why}. Costuma voltar sozinho.")
        else Verdict(Blame.PROVIDER, "O provedor não está entregando este canal", "Sua internet está boa" + (if (code > 0) ", mas ${Health.code(code)}." else " e a sua conta também. O problema é só deste canal.")) }

    // ---------- navegação ----------
    /** As multitelas guardadas enquanto uma delas está em tela cheia, e qual foi aumentada. */
    var wall: List<Item> = emptyList(); private set
    var wallAt = 0; private set
    /** o canal em tela cheia é uma das multitelas */
    val fromWall get() = wall.isNotEmpty() && stack.last() == Screen.Live && stack.getOrNull(stack.size - 2) == Screen.Multi
    /** Aumenta uma das multitelas. Elas continuam por baixo: Voltar devolve todas como estavam. */
    fun enlarge(all: List<Item>, n: Int) { wall = all; wallAt = n; watch(all[n]) }
    fun open(s: Screen) {
        if (!mayOpen(s)) return
        if (needsPin(s)) { pinFor = { open(s) }; return }
        // "Multitela" com uma das telas aumentada: é voltar para elas, não montar tudo de novo.
        if (s is Screen.Multi) { if (fromWall) { back(); return }; wall = emptyList() }
        if (s is Screen.Play && s.item.id > 0 && !Downloads.local(s.items[s.index].url)) { clashOf(s.item)?.let { clash = Clash(it, { open(s) }); return }; var wait = true; roomFor(s.item) { if (wait) wait = false else open(s) }; if (wait) { wait = false; return } }
        if (PHONE && s is Screen.Play && Caster.on && Caster.state != Caster.State.LINKING) { Caster.film(this, s, s.index, s.from); Caster.panel = true; return }
        if (s !is Screen.Live) { if (stack.last() == Screen.Live && fullscreen) covered[stack.size] = guest else covered.remove(stack.size); guest = false; fullscreen = false }
        // Muitas contas aceitam só uma conexão: filme e trailer encerram a janelinha.
        if (s is Screen.Play || s is Screen.Trailer || s is Screen.Multi) { if (film?.play !== s) dropFilm(); mini = false }
        if (s is Screen.Details && s.item.kind == Kind.SERIES) seenNew(s.item)
        stack += s
    }
    /** a janelinha abriu porque a pessoa saiu do app: ao voltar, o vídeo volta para a tela cheia */
    var autoMini = false; private set
    var leaveMini: Boolean get() = prefs.getBoolean("leave_mini", true); set(v) = prefs.edit().putBoolean("leave_mini", v).apply()
    /** a tela de filme passa o player para a janelinha */
    var filmLeaving: (() -> Unit)? = null
    /** A pessoa apertou Home com um vídeo na tela. */
    fun leaving() { if (kids || mini || !leaveMini || !Floating.allowed(getApplication())) return
        if (stack.last() is Screen.Play) { filmLeaving?.invoke(); autoMini = film != null } else if (stack.last() == Screen.Live && fullscreen && !live.held && live.status == LivePlayer.Status.PLAYING) { mini = true; autoMini = true } }
    fun returned() { if (!autoMini) return; autoMini = false; if (!mini) return; val f = film; if (f != null) open(f.play) else mini = false }
    var askFloat by mutableStateOf(false)
    /** Página do jogo que está passando: ele segue na janelinha, e Voltar devolve a tela cheia. */
    fun stats(h: Highlight) { val on = live.channel != null && live.status != LivePlayer.Status.FAILED; open(Screen.Match(h)); mini = on }
    /** Painel do jogo: o canal grande com os números ao lado. */
    fun panel(h: Highlight, c: Item) = allow(c) { val s = Screen.Panel(h); open(s); if (stack.last() == s) { dropFilm(); mini = false; ease = null; live.play(c) } }
    var panelLeft: Boolean get() = prefs.getBoolean("panel_left", false); set(v) = prefs.edit().putBoolean("panel_left", v).apply()
    /** a logo ou propaganda da casa sobre o vídeo */
    val brand = Brand(app, prefs)
    fun shrink(to: Screen = Screen.Home) { mini = true; tab(to); floatTip() }
    /** Leva sugestões e o Continuar assistindo para a tela inicial da TV. */
    var homeRows: Boolean get() = prefs.getBoolean("home_rows", true); set(v) { prefs.edit().putBoolean("home_rows", v).apply(); saveHome() }
    fun saveHome() { if (kids) return; viewModelScope.launch {
        if (!homeRows) { HomeRows.save(getApplication(), emptyList(), emptyList()); return@launch }
        fun ok(i: Item) = !Highlights.isAdult(i.category)
        fun card(i: Item, p: Progress?): HomeRows.Card { val m = metas[i.id]; return HomeRows.Card(i, HomeRows.picture(m?.poster, i.logo), m?.overview.orEmpty().take(200), p) }
        val a = hotSaved(Kind.MOVIE).filter(::ok); val b = hotSaved(Kind.SERIES).filter(::ok)
        val picks = (0 until 10).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }.map { card(it, null) }.filter { it.poster.isNotEmpty() }
        HomeRows.save(getApplication(), picks, repo.continueWatching(ids()).filter { ok(it.item) }.take(10).map { card(it.item, it.progress) }.filter { it.poster.isNotEmpty() })
    } }
    /** Um cartão da tela inicial da TV foi escolhido. */
    fun openLink(link: String) { val (s, k, r, rid) = link.split('|', limit = 4).takeIf { it.size == 4 } ?: return
        viewModelScope.launch { while (!ready) delay(50); if (!skipDoor()) return@launch; val i = repo.dao.item(s.toLongOrNull() ?: return@launch, k.toIntOrNull() ?: return@launch, rid) ?: return@launch
            if (i.kind == Kind.LIVE) { tab(Screen.Home); watch(i); return@launch }
            tab(Screen.Home); val p = if (r == "1") repo.continueWatching(ids()).firstOrNull { it.item.id == i.id }?.progress else null
            if (p != null) resume(i, p) else open(Screen.Details(i)) } }

    /** Manda agora uma dica como a de todo dia, para a pessoa ver como chega. */
    fun sampleTip() = viewModelScope.launch { message = "Procurando uma dica na sua lista…"; val ok = try { withTimeoutOrNull(40_000) { Alerts.tip(getApplication(), System.currentTimeMillis(), true) } == true } catch (e: java.io.IOException) { false }; message = if (ok) "Pronto: puxe as notificações do celular para ver." else "Não achei uma dica agora. Tente de novo daqui a pouco." }

    /** Tocaram no jogo do widget. */
    fun openSports() = viewModelScope.launch { while (!ready) delay(50); if (skipDoor()) tab(Screen.Sports) }

    // ---------- canal que cai ----------
    var autoFix: Boolean get() = prefs.getBoolean("auto_fix", true); set(v) = prefs.edit().putBoolean("auto_fix", v).apply()
    /** nenhuma versão do canal funcionou: em alguns segundos passa para um parecido */
    data class Hop(val from: Item, val to: Item)
    var hop by mutableStateOf<Hop?>(null); private set
    private var origin: Item? = null; private var backup: Long? = null; private val dead = HashSet<Long>(); private var hops = 0; private var fixing: Job? = null
    init { viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { brand.load() }; live.replay = repo::replay; live.keep = keepLive; live.onLost = { message = "O provedor não entregou esse horário. Voltei para o ao vivo." }
        live.onFail = ::rescue; live.onStall = { c -> lite.stall()?.let { message = it }; if (lite.choking) offerLighter(c) } }
    private fun offline(): Boolean = getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null
    private fun rescue(c: Item) {
        if (!autoFix || stack.last() != Screen.Live && stack.last() !is Screen.Panel && !mini) return
        fixing?.cancel(); fixing = viewModelScope.launch {
            fun still() = live.channel?.id == c.id && live.status == LivePlayer.Status.FAILED
            // Sem internet não adianta trocar: espera voltar e retoma o mesmo canal.
            if (offline()) { message = word("A internet da TV caiu. O canal volta sozinho quando ela voltar.", "A internet do celular caiu. O canal volta sozinho quando ela voltar."); while (offline()) delay(3_000); if (still()) live.again(); return@launch }
            if (c.id != backup) { origin = c; dead.clear() }
            dead += c.id; val first = origin!!
            val next = Rescue.twins(first, repo.dao.loose(ids(), Kind.LIVE, Titles.channelKey(first.name).split(" ").maxBy { it.length }, 400)).firstOrNull { it.id !in dead }
            if (!still()) return@launch
            if (next != null) { backup = next.id; message = "${first.name} caiu. Tentando em ${next.name}…"; live.play(next); return@launch }
            if (fullscreen && stack.last() == Screen.Live && hops < 3) similarChannels(first).firstOrNull { it.first.id !in dead }?.let { if (still()) { hop = Hop(first, it.first); return@launch } }
            keepTrying(first)
        }
    }
    /** Fica no canal e tenta de novo a cada minuto. */
    private suspend fun keepTrying(c: Item) { val now = live.channel?.id; delay(60_000); if (live.channel?.id == now && live.status == LivePlayer.Status.FAILED) { backup = null; if (now == c.id) live.again() else live.play(c) } }
    fun takeHop() { val h = hop ?: return; hop = null; hops++; backup = null; watching = h.to; see(h.to, ""); live.play(h.to); message = "${h.from.name} está fora do ar. Mudamos para ${h.to.name}." }
    fun refuseHop() { val h = hop ?: return; hop = null; hops = 3; backup = null; fixing?.cancel(); fixing = viewModelScope.launch { live.stop(); live.play(h.from) } }

    /** o app saiu da tela */
    var away = false; set(v) { val t = System.currentTimeMillis(); if (v && !field) leftAt = t else if (!v && field) { clock = t; if (t - leftAt > 10 * 60_000) { visit++; renewed++ } }; field = v }
    private var leftAt = 0L
    /** muda quando a pessoa volta ao app depois de um tempo: o Início se refaz em vez de mostrar o que tinha ficado */
    var renewed by mutableIntStateOf(0); private set
    private var litAt = 0L
    /** Chamado de minuto em minuto com o Início na tela: os destaques valem por meia hora. */
    fun keepFresh() { if (away || asleep || kids || !highlightsReady || lighting?.isActive == true || System.currentTimeMillis() - litAt < 30 * 60_000) return; lighting = viewModelScope.launch { loadHighlights(true) } }
    /** Celular: o vídeo está a caminho da barrinha, ou voltando dela; a página que aparece embaixo não pode mexer no que está passando. */
    var sliding by mutableStateOf(false)
    /** Os destaques já achados de cada categoria: voltando à lista, eles aparecem na hora. */
    val best = mutableMapOf<String, List<Highlight>>()
    val held get() = mini || sliding
    /** A página que fica à mostra quando o vídeo desce, e a altura dela na pilha. Nulo: embaixo há outro vídeo. */
    fun below(): Pair<Screen, Int>? = if (stack.last() == Screen.Live && !guest) Screen.Live to stack.size else stack.getOrNull(stack.size - 2)?.takeIf { it != Screen.Live && it != Screen.Multi && it !is Screen.Play && it !is Screen.Trailer }?.let { it to stack.size - 1 }
    fun closeMini() { mini = false; dropFilm(); live.stop() }

    /** Filme ou episódio na janelinha: o mesmo player passa da tela cheia para cá e volta, sem abrir o vídeo de novo. */
    class Film(val player: androidx.media3.exoplayer.ExoPlayer, val sound: tv.sintonia.app.player.Sound, val play: Screen.Play) {
        val title get() = play.items[player.currentMediaItemIndex.coerceIn(play.items.indices)].title
        internal var job: Job? = null
        internal val end = End()
        internal class End : androidx.media3.common.Player.Listener { var on: () -> Unit = {}
            override fun onPlaybackStateChanged(s: Int) { if (s == androidx.media3.common.Player.STATE_ENDED) on() }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) = on() }
    }
    var film by mutableStateOf<Film?>(null); private set
    private fun keep(f: Film) { val p = f.player; val n = p.currentMediaItemIndex; f.play.items.getOrNull(n)?.let { saveProgress(it.progress.copy(position = p.currentPosition, duration = p.duration.coerceAtLeast(0), at = System.currentTimeMillis()), f.play.items.getOrNull(n + 1)?.progress) } }
    fun shrinkFilm(p: androidx.media3.exoplayer.ExoPlayer, sound: tv.sintonia.app.player.Sound, s: Screen.Play) {
        val f = Film(p, sound, s); film = f; mini = true; p.play()
        f.end.on = { if (film === f) { if (sleepEnd) fallAsleep() else closeMini() } }; p.addListener(f.end)
        f.job = viewModelScope.launch { while (true) { delay(10_000); if (p.isPlaying) keep(f) } }
        back(); floatTip()
    }
    /** A tela cheia pega de volta o player que estava na janelinha. */
    fun takeFilm(s: Screen.Play): Film? = film?.takeIf { it.play === s }?.also { it.job?.cancel(); it.player.removeListener(it.end); film = null; mini = false }
    private fun dropFilm() { val f = film ?: return; film = null; f.job?.cancel(); f.player.removeListener(f.end); keep(f); f.player.release() }
    fun growMini() { val f = film; if (f != null) open(f.play) else tab(Screen.Live) }
    /** Celular: o canal desce para a barrinha e a pessoa volta para onde estava. */
    fun lower() { if (live.channel == null || live.status == LivePlayer.Status.IDLE) { live.stop(); back(); return }; mini = true; if (guest) back() else fullscreen = false }
    /** Celular: a lista de canais abre sem tirar o que está tocando na barrinha. */
    fun browse() { if (!mayOpen(Screen.Live)) return; visit++; toDoor = false; covered.clear(); guest = false; fullscreen = false; stack.clear(); stack += Screen.Home; stack += Screen.Live }
    /** Celular: a barrinha cresce. O canal abre por cima da página em que a pessoa está, e Voltar devolve a ela. */
    fun raise() { if (film != null) { growMini(); return }; mini = false; fullscreen = true; if (stack.last() != Screen.Live) { guest = true; stack += Screen.Live } }
    private fun floatTip() { if (PHONE) return;  if (!Floating.allowed(getApplication()) && !prefs.getBoolean("float_ask9", false)) { prefs.edit().putBoolean("float_ask9", true).apply(); askFloat = true } }

    /** Canal aberto a partir de outra tela: o Voltar devolve a pessoa para lá, não para a grade de canais. */
    var guest by mutableStateOf(false); private set
    /** como estava o canal em tela cheia quando outra página foi aberta por cima dele, pela altura na pilha */
    /** Troca a tela de cima sem empilhar: Voltar continua levando para onde a pessoa estava. */
    fun swap(s: Screen) { if (mayOpen(s)) stack[stack.lastIndex] = s }
    private val covered = mutableMapOf<Int, Boolean>()
    /** texto que a Pesquisa já abre preenchido */
    var wanted by mutableStateOf("")
    fun seek(text: String) { tab(Screen.Search); wanted = text }
    fun tab(s: Screen) { if (!mayOpen(s)) return; if (needsPin(s)) { pinFor = { tab(s) }; return }; visit++; toDoor = false; covered.clear(); guest = false; if (s == Screen.Movies || s == Screen.Series) mix++; if (s == Screen.Live && film != null) { dropFilm(); mini = false }; fullscreen = s == Screen.Live && mini; if (s == Screen.Live) mini = false; stack.clear(); if (s != Screen.Home) stack += Screen.Home; stack += s }
    fun back(): Boolean = if (stack.size > 1) { if (stack.last() == Screen.Live) { fullscreen = false; guest = false }; val was = stack.removeAt(stack.lastIndex); if (toDoor && stack.none { it is Screen.EditProfile || it is Screen.KidsContent }) { toDoor = false; choosing = true }
        // O jogo tinha saído da tela cheia para a página dele: volta para a janelinha.
        if (was is Screen.Panel && stack.last() is Screen.Match && stack.getOrNull(stack.size - 2) == Screen.Live) mini = true
        if (stack.last() == Screen.Live) covered.remove(stack.size)?.let { guest = it; fullscreen = true; if (film == null) mini = false }; true } else false

    private var seeing: Job? = null
    /** o canal escolhido agora e o que a pessoa via antes dele */
    private var watching: Item? = null; private var since = 0L
    var previous by mutableStateOf<Item?>(null); private set
    /** Segurar OK: vai e volta entre dois canais. Sem um anterior nesta sessão, usa o último do histórico. */
    fun swapChannel() = viewModelScope.launch {
        val now = live.channel; val to = previous?.takeIf { it.id != now?.id } ?: repo.seen(ids(), Kind.LIVE).map { it.first }.firstOrNull { it.id != now?.id }
        if (to == null) { message = word("Assista a outro canal e segure OK para ir e voltar entre os dois.", "Assista a outro canal para ir e voltar entre os dois."); return@launch }
        val from = watching ?: now; watch(to); if (from != null && from.id != to.id) previous = from
    }
    fun watch(c: Item) = allow(c) { tune(c) }
    private fun tune(c: Item) {
        // Só conta como anterior o canal em que a pessoa parou: quem passou por cinco canais quer voltar ao primeiro.
        val t = android.os.SystemClock.elapsedRealtime(); watching?.let { if (it.id != c.id && (t - since > 8_000 || previous == null || previous?.id == c.id)) previous = it }
        if (watching?.id != c.id) since = t; watching = c; ease = null
        if (!Highlights.discreet(c)) lastChannel = "${c.sourceId}/${c.rid}"
        if (PHONE && Caster.on && Caster.state != Caster.State.LINKING) { Caster.live(this, c); seeing?.cancel(); seeing = viewModelScope.launch { delay(10_000); if (Caster.live?.id == c.id) see(c, "") }; return }
        fixing?.cancel(); hop = null; hops = 0; backup = null
        dropFilm(); mini = false; if (live.shifted && live.channel?.id == c.id) live.live() else live.play(c); fullscreen = true
        seeing?.cancel(); seeing = viewModelScope.launch { delay(10_000); if (live.channel?.id == c.id) see(c, "") }
        if (stack.last() != Screen.Live) { liveCategory = c.category; guest = true; stack += Screen.Live }
        if (lite.lean && Rescue.heavy(c)) offerLighter(c)
    }

    // ---------- episódios novos ----------
    private val fresh = Fresh(repo, prefs)
    /** séries acompanhadas com episódio que a pessoa ainda não abriu */
    var newEps by mutableStateOf(fresh.list); private set
    /** os que acabaram de chegar, para o aviso */
    var arrived by mutableStateOf<List<NewEp>>(emptyList())
    var tellEps: Boolean get() = prefs.getBoolean("tell_eps", true); set(v) = prefs.edit().putBoolean("tell_eps", v).apply()
    suspend fun freshCheck() { val l = fresh.check(ids()); newEps = fresh.list; if (tellEps && !kids && l.isNotEmpty()) arrived = l }
    private fun seenNew(i: Item) { fresh.seen(i); newEps = fresh.list }
    suspend fun titleOf(n: NewEp) = repo.dao.item(n.source, Kind.SERIES, n.rid)
    fun playNew(n: NewEp) { arrived = emptyList(); viewModelScope.launch {
        val i = titleOf(n) ?: return@launch; seenNew(i); busy = "Abrindo ${i.title}…"
        val eps = try { episodes(i) } catch (e: java.io.IOException) { emptyList() } catch (e: UserError) { emptyList() } finally { busy = null }
        val e = eps.firstOrNull { it.season == n.season && it.number == n.number }; if (e == null) open(Screen.Details(i)) else playEpisode(i, eps, e, 0) } }

    // ---------- versão nova ----------
    val updater = Updater(app, repo.http)
    var release by mutableStateOf<Release?>(null); private set
    /** aviso aberto na tela */
    var offer by mutableStateOf(false)
    /** quanto já baixou, de 0 a 100 */
    var loaded by mutableStateOf<Int?>(null); private set
    init { Updater.failed = { message = it }; Updater.refused = { release?.let { prefs.edit().putInt("upd_no", it.code).apply() } } }
    /** Atualizar sem perguntar, quando o Android deixa. */
    var autoUpdate: Boolean get() = prefs.getBoolean("upd_auto", true); set(v) = prefs.edit().putBoolean("upd_auto", v).apply()
    private var parcel: java.io.File? = null; private var parcelling: Job? = null
    private fun alone(r: Release) = autoUpdate && updater.alone && prefs.getInt("upd_no", 0) != r.code
    /** Saíram do app: é a hora de trocar a versão, porque instalar fecha o aplicativo. Nunca com gravação em curso ou para começar. */
    fun swap() { val f = parcel ?: return; parcelling?.cancel(); parcelling = viewModelScope.launch { delay(15_000)
        val soon = System.currentTimeMillis() + 10 * 60_000; if (!away || mini || PHONE && (Stage.playing || Stage.pip || live.held || Caster.on || Downloads.list.any { it.state == Saved.ON }) || Recorder.active.isNotEmpty() || recordings.value.any { it.state < Rec.ON && it.start < soon && it.stop > soon - 10 * 60_000 }) return@launch
        parcel = null; try { updater.install(f, true) } catch (e: java.io.IOException) { Updater.refused?.invoke() } } }
    /** conferindo agora, a pedido */
    var looking by mutableStateOf(false); private set
    /** quando conferiu pela última vez */
    var lookedAt by mutableLongStateOf(prefs.getLong("upd_at", 0)); private set
    suspend fun lookUpdate(ask: Boolean = false) {
        val t = System.currentTimeMillis(); if (!updater.enabled || !ask && t - prefs.getLong("upd_at", 0) < DAY / 4 && release == null) return
        val r = try { updater.look() } catch (e: java.io.IOException) { if (ask) message = "Não consegui conferir agora. Tente de novo mais tarde."; return } catch (e: IllegalArgumentException) { return }
        prefs.edit().putLong("upd_at", t).apply(); lookedAt = t; release = r
        if (r == null) { if (ask) message = "Você já está com a versão mais nova."; return }
        // Baixa quieto e espera a pessoa sair. Se o Android quiser perguntar, na próxima vez aparece o aviso de sempre.
        if (!ask && alone(r)) { if (parcel == null && loaded == null) parcel = try { updater.fetch(r) {} } catch (e: java.io.IOException) { null }; if (away) swap(); return }
        val seen = "${r.code}/${day(t)}"; if (ask || prefs.getString("upd_seen", "") != seen) { if (!kids) { prefs.edit().putString("upd_seen", seen).apply(); offer = true } }
    }
    fun findUpdate() { if (looking) return; looking = true; viewModelScope.launch { try { lookUpdate(true) } finally { looking = false } } }
    fun installUpdate() { val r = release ?: return; if (loaded != null) return
        if (!updater.allowed()) { message = if (updater.askAllowed()) "Libere o Sintonia nesta tela, volte e escolha Atualizar de novo." else word("Libere o Sintonia em Configurações da TV, Segurança, Fontes desconhecidas.", "Libere o Sintonia nas configurações do celular, em Fontes desconhecidas."); return }
        loaded = 0; viewModelScope.launch { try { val f = updater.fetch(r) { loaded = it }; loaded = 100; updater.install(f) } catch (e: java.io.IOException) { message = "Não consegui baixar a versão nova. O app continua como estava." } finally { loaded = null; offer = false } } }

    // ---------- lembretes ----------
    val reminders = repo.dao.remindersFlow().map { l -> l.filter { !Reminders.isGoal(it) } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun remind(h: Highlight, auto: Boolean) = viewModelScope.launch {
        val c = h.channel
        val r = Reminder(h.key, h.title, h.label, h.start, c?.sourceId ?: 0, c?.rid.orEmpty(), c?.name.orEmpty(), auto && c != null)
        repo.dao.remind(r); Reminders.schedule(getApplication(), r)
        message = if (r.auto) "Combinado: ${r.channel} abre sozinho na hora." else "Combinado: aviso você antes de começar."
    }
    fun forget(key: String) = viewModelScope.launch { repo.dao.dropReminder(key); Reminders.cancel(getApplication(), key); message = "Lembrete cancelado." }
    /** Chamado quando a pessoa aceita o aviso, mesmo com o app fechado. */
    fun openReminder(key: String) = viewModelScope.launch {
        while (!ready) delay(50)
        if (kids) { message = "Saia do perfil infantil para abrir este lembrete."; return@launch }; if (!skipDoor()) return@launch
        val r = repo.dao.reminder(key); repo.dao.dropReminder(key)
        val c = r?.takeIf { it.rid.isNotEmpty() }?.let { repo.dao.item(it.sourceId, Kind.LIVE, it.rid) }
        if (c != null) watch(c) else { tab(Screen.Sports); if (r != null) message = "Escolha o canal que está passando ${r.title}." }
    }

    // ---------- dados ----------
    suspend fun ids() = repo.dao.enabledIds()
    suspend fun guide(c: Item): List<Programme> {
        guides[c.id]?.takeIf { l -> l.isNotEmpty() && l.first().stop > System.currentTimeMillis() }?.let { return it }
        return repo.guide(c).also { guides[c.id] = it }
    }
    fun cachedMeta(i: Item) = metas[i.id]
    suspend fun meta(i: Item): Meta = metas[i.id] ?: repo.meta(i).also { if (!it.bare) metas[i.id] = it }
    /** Ficha completa: nome desenhado, trailers e mais imagens. */
    suspend fun art(i: Item): Meta { val m = meta(i); if (i.id in full) return m; return repo.art(i, m).also { if (!it.bare) { metas[i.id] = it; full += i.id } } }
    /** O elenco com as fotos que a lista não mandou. */
    suspend fun cast(i: Item): Meta { val m = art(i); if (m.cast.none { it.photo == null }) return m; return m.copy(cast = repo.faces(m.cast)).also { if (metas[i.id] === m) metas[i.id] = it } }
    /** Ficha vazia é quase sempre uma falha de rede: não é guardada, para tentar de novo na próxima vez. */
    private val Meta.bare get() = overview.isEmpty() && backdrop == null && cast.isEmpty()
    suspend fun episodes(i: Item): List<Episode> = series[i.id] ?: try { repo.episodes(i).also { if (it.isNotEmpty()) series[i.id] = it } } catch (e: java.io.IOException) { kept(i).ifEmpty { throw e } }
    /** Sem internet, a série tem os episódios que estão no celular. */
    private fun kept(i: Item) = Downloads.list.filter { it.sourceId == i.sourceId && it.kind == i.kind && it.rid == i.rid && it.season + it.number > 0 }.mapNotNull { s -> Downloads.ready(s)?.let { Episode(sourceId = s.sourceId, seriesRid = s.rid, season = s.season, number = s.number, title = s.name, url = it, plot = s.plot) } }.sortedWith(compareBy({ it.season }, { it.number }))

    // ---------- baixados ----------
    /** o que este perfil pode ver */
    val saved: List<Saved> get() = Downloads.list.filter { !kids || "${it.kind}/${it.category}" in free }
    /** pede o PIN: nem o nome aparece */
    fun hides(s: Saved) = !parents.open && parents.covers(s.kind, s.category)
    private fun ending(url: String) = url.substringBefore('?').substringAfterLast('/')
    private fun kind(s: String) = s.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(5)
    fun download(i: Item, eps: List<Episode> = emptyList(), art: String = "") = viewModelScope.launch {
        val pass = repo.dao.source(i.sourceId)?.type == SourceType.XTREAM; val pic = art.ifEmpty { i.logo }
        val l = if (i.kind == Kind.SERIES) eps.filter { !Downloads.local(it.url) }.map { e -> val end = ending(e.url); Saved(i.sourceId, i.kind, i.rid, e.season, e.number, i.title, e.title, i.category, pic, e.plot, if (pass) end.substringBeforeLast('.') else e.url, kind(end.substringAfterLast('.', "mp4"))) }
            else listOf(Saved(i.sourceId, i.kind, i.rid, title = i.title, category = i.category, art = pic, ref = if (pass) i.rid else i.url, ext = kind(if (pass) i.ext else ending(i.url).substringAfterLast('.', "mp4"))))
        val n = Downloads.add(getApplication(), l); val why = Downloads.hurdle(getApplication())
        message = if (n == 0) "Já está em Baixados." else (if (n == 1) (if (why.isEmpty()) "Baixando ${l[0].title}." else "${l[0].title} entrou na fila.") else "$n episódios na fila.") + (if (why == "Esperando o Wi-Fi") " Começa quando o celular estiver no Wi-Fi." else if (why.isNotEmpty()) " Começa quando a internet voltar." else " Pode sair do app, ele continua.") }
    /** Toca do celular, mesmo sem internet e mesmo que o título já tenha saído da lista. */
    fun playSaved(s: Saved) = viewModelScope.launch {
        if (Downloads.ready(s) == null) { message = "O arquivo não está mais no celular. Baixe de novo."; return@launch }
        val i = repo.dao.anyItem(s.sourceId, s.kind, s.rid) ?: Item(id = -1_000_000L - (s.sourceId to s.rid).hashCode().toUInt().toLong(), sourceId = s.sourceId, kind = s.kind, rid = s.rid, name = s.title, title = s.title, norm = Titles.norm(s.title), category = s.category, logo = s.art)
        val was = repo.dao.progressOf(s.sourceId, s.kind, s.rid).firstOrNull { it.season == s.season && it.number == s.number }; val from = was?.let { if (it.duration > 0 && it.position > it.duration * .95) 0 else it.position } ?: 0
        if (s.kind != Kind.SERIES) { playMovie(i, from); return@launch }
        val l = kept(i); val e = l.firstOrNull { it.season == s.season && it.number == s.number } ?: return@launch; playEpisode(i, l, e, from) }
    /** O aviso de download pronto foi tocado. */
    fun openSaved() { viewModelScope.launch { while (!ready) delay(50); if (skipDoor() && stack.last() != Screen.Saved) { tab(Screen.Home); open(Screen.Saved) } } }
    fun changed() { guides.clear(); hot.clear(); metas.clear(); full.clear(); series.clear(); revision++ }
    /** Escolhe os destaques do topo: populares da semana ou, sem a chave do TMDB, os recém-chegados. Só entra quem tem imagem larga. */
    fun loadStars(kind: Int) { if (stars[kind].isNullOrEmpty() && picking[kind]?.isActive != true) picking[kind] = viewModelScope.launch { pickStars(kind) } }
    private val covers = mutableMapOf<String, String>()
    /** Uma cena de algum título do gênero, para o fundo do quadro. */
    suspend fun cover(g: Genre, kind: Int): String? = covers["$kind${g.name}"] ?: run {
        for (i in repo.mixed(ids(), kind, g.cats.first(), 4, mix)) { val b = withTimeoutOrNull(6_000) { meta(i) }?.backdrop ?: continue; covers["$kind${g.name}"] = b; return@run b }; null
    }
    /** fileiras prontas da última visita a cada aba, para ela abrir na hora */
    val shelves = mutableMapOf<String, Any>()
    /** grandes eventos dos próximos dois meses */
    var ahead by mutableStateOf<List<Highlight>>(emptyList()); private set
    /** Automobilismo: primeiro o que passa na TV, que já está no aparelho; depois os calendários, que vêm da internet. */
    var motor by mutableStateOf<Motor?>(null); private set
    var races by mutableStateOf<List<Highlight>>(emptyList()); private set
    private var motorAt = 0L; private var motorJob: Job? = null
    fun loadMotor() { if (motorJob?.isActive == true || System.currentTimeMillis() - motorAt < 20 * 60_000L) return
        motorJob = viewModelScope.launch { quietly {
            val id = ids(); val shows = repo.motorShows(id); val got = motor?.seasons.orEmpty().associateBy { it.series }.toMutableMap(); val cards = races.groupBy { it.label }.toMutableMap()
            fun put(loading: Boolean) { races = cards.values.flatten(); motor = Motor(got.values.sortedBy { Motorsport.ORDER.indexOf(it.series) }, shows, loading) }
            put(true); var n = 0; repo.motorSeasons().collect { s -> cards[s.series] = repo.motorEvents(id, s.races, shows); got[s.series] = s; n++; put(true) }; put(false); if (n > 0) motorAt = System.currentTimeMillis() } } }
    private var aheadAt = 0L
    suspend fun loadAhead() { if (System.currentTimeMillis() - aheadAt < 3 * 3_600_000L) return; quietly { repo.ahead(ids()).let { ahead = it; if (it.isNotEmpty()) aheadAt = System.currentTimeMillis() } } }
    /** Cena de fundo de um destaque: a do filme, quando ele está na lista; senão, a do guia. */
    private val owned = mutableMapOf<String, Item?>()
    /** O filme ou a série do destaque, se a lista também tiver: dá para ver sem esperar o canal. */
    suspend fun owned(h: Highlight): Item? { if (h.topic == Topic.SPORT) return null; if (h.film != null) return h.film; if (h.key in owned) return owned[h.key]
        return repo.twinOf(ids(), Programme(sourceId = 0, ch = "", start = h.start, stop = h.stop, title = h.title, desc = "")).also { owned[h.key] = it } }
    suspend fun scene(h: Highlight): String? = h.film?.let { f -> try { withTimeoutOrNull(8_000) { art(f) }?.backdrop } catch (e: java.io.IOException) { null } catch (e: UserError) { null } } ?: if (h.topic == Topic.SPORT) null else h.images.firstOrNull()
    var searches: List<String> get() = prefs.getString(Mine.key(prefs, "searches"), "").orEmpty().split("\n").filter { it.isNotBlank() }; set(v) = prefs.edit().putString(Mine.key(prefs, "searches"), v.take(6).joinToString("\n")).apply()
    private val hot = mutableMapOf<String, Pair<Long, List<Item>>>()
    /** O que está em alta e existe na lista. Vale por uma hora e fica guardado para a próxima abertura do app. */
    suspend fun hot(kind: Int, span: String = "week"): List<Item> {
        val k = "$kind$span"; val who = me.id; val t = System.currentTimeMillis(); hot[k]?.takeIf { t - it.first < 3_600_000 }?.let { return it.second }
        val l = try { repo.trending(ids(), kind, span) } catch (e: java.io.IOException) { emptyList() } catch (e: UserError) { message = e.message; emptyList() }
        // A busca é demorada: se trocaram de pessoa no meio, o resultado não serve para quem entrou.
        if (who != me.id) return emptyList(); if (l.isNotEmpty() && kids) hot[k] = t to l else if (l.isNotEmpty()) { hot[k] = t to l; prefs.edit().putString("hot_$k", l.take(30).joinToString("\n") { "${it.sourceId}/${it.rid}" }).apply() }
        return l
    }
    suspend fun hotSaved(kind: Int, span: String = "week"): List<Item> { hot["$kind$span"]?.let { return it.second }; val on = ids(); return prefs.getString("hot_$kind$span", "").orEmpty().split("\n").mapNotNull { l -> l.substringBefore('/').toLongOrNull()?.takeIf { it in on }?.let { repo.dao.item(it, kind, l.substringAfter('/')) } } }
    /** ordem das categorias: muda a cada seis horas */
    val shuffle get() = (clock / (6 * 3_600_000L)).toInt()
    /** A vez do palco do infantil: anda uma casa cada vez que o app abre, e a cada seis horas se ele ficar aberto. Nunca muda com a criança escolhendo. */
    private val opened = prefs.getInt("kidturn", 0).also { prefs.edit().putInt("kidturn", (it + 1) % 100_000).apply() }; private val born = shuffle
    val turn get() = opened + (shuffle - born).coerceAtLeast(0)
    private val picking = mutableMapOf<Int, Job>()
    /** Falso só quando a imagem falha de verdade; demora não elimina o título. */
    private suspend fun opens(url: String): Boolean { val c = getApplication<Application>(); return withTimeoutOrNull(4_000) { coil3.SingletonImageLoader.get(c).execute(coil3.request.ImageRequest.Builder(c).data(url).size(1280, 720).build()) } !is coil3.request.ErrorResult }
    private suspend fun pickStars(kind: Int) {
        val hot = try { hot(kind).take(14) } catch (e: java.io.IOException) { emptyList() } catch (e: UserError) { emptyList() }
        // Os três mais falados entram sempre; os outros se revezam.
        val pool = (hot.take(3).shuffled() + hot.drop(3).shuffled() + repo.dao.recent(ids(), kind, 40).shuffled()).filter { !ADULT.containsMatchIn(it.category) }.distinctBy { it.norm }.take(16)
        for (i in pool) {
            val m = withTimeoutOrNull(6_000) { art(i) } ?: continue
            if (m.backdrop != null && m.overview.isNotEmpty() && opens(m.backdrop)) stars[kind] = stars[kind].orEmpty() + i
            if (stars[kind].orEmpty().size >= 6) return
        }
    }
    // ---------- vitrine da pausa longa ----------
    var showcase: Boolean get() = !kids && prefs.getBoolean("showcase", true); set(v) = prefs.edit().putBoolean("showcase", v).apply()
    /** quanto tempo de pausa até a vitrine aparecer */
    var showcaseAfter = 180_000L
    /** Filmes, séries e canais da própria lista, intercalados, sem repetir o que está pausado. */
    suspend fun showcaseOf(i: Item): List<Pair<Item, Programme?>> = coroutineScope {
        val like = async { similar(i).take(8) }
        fun some(kind: Int) = async { repo.dao.recent(ids(), kind, 30).shuffled() }
        val m = some(Kind.MOVIE); val s = some(Kind.SERIES); val c = async { repo.onAir(ids(), 30).shuffled() }
        fun ok(x: Item) = x.norm != i.norm && !ADULT.containsMatchIn(x.category)
        val near = like.await().filter(::ok); val films = (stars[Kind.MOVIE].orEmpty() + m.await()).filter(::ok); val shows = (stars[Kind.SERIES].orEmpty() + s.await()).filter(::ok); val live = c.await().filter { ok(it.first) }
        (0 until 5).flatMap { n -> listOfNotNull(near.getOrNull(n)?.let { it to null }, live.getOrNull(n), films.getOrNull(n)?.let { it to null }, shows.getOrNull(n)?.let { it to null }) }.distinctBy { it.first.id }
    }

    /** As outras cópias do mesmo título na lista: dublada, legendada ou repetida. */
    suspend fun versions(i: Item): List<Item> = if (i.id <= 0) emptyList() else repo.dao.byNorm(ids(), i.kind, listOf(i.norm)).filter { it.id != i.id && (it.year == i.year || it.year == null || i.year == null) }.let { l -> val sub = Titles.subtitled(i)
        // Uma de cada tipo: a mesma versão repetida não ajuda quem quer trocar o áudio.
        listOfNotNull(l.firstOrNull { Titles.subtitled(it) != sub }) }
    /** Troca a cópia sem sair do lugar: mesmo episódio, mesmo ponto. */
    fun switchTo(to: Item, now: Progress, at: Long) = viewModelScope.launch {
        try {
            if (to.kind == Kind.MOVIE) swap(Screen.Play(to, listOf(PlayItem(repo.urls(to).first(), to.title, "", Progress(to.sourceId, "m:${to.rid}", to.kind, to.rid, position = 0, duration = 0, at = 0, profile = me.id))), 0, at, repo.userAgent(to.sourceId)))
            else { val eps = episodes(to); val e = eps.firstOrNull { it.season == now.season && it.number == now.number }; if (e == null) { message = "A outra versão não tem este episódio."; return@launch }; swap(playOf(to, eps, e, at)) }
            see(to, if (now.season > 0) "T${now.season} E${now.number}" else ""); message = if (Titles.subtitled(to)) "Agora com o áudio original." else "Agora dublado."
        } catch (e: java.io.IOException) { message = "Não consegui abrir a outra versão." } catch (e: UserError) { message = e.message }
    }

    /** Parecidos com um filme ou série, tirados da própria lista. */
    suspend fun similar(i: Item): List<Item> = try { repo.similar(i, art(i), ids()) } catch (e: java.io.IOException) { emptyList() }
    /** Outros canais do mesmo tipo, a partir do atual; primeiro os que têm programação. */
    suspend fun similarChannels(c: Item): List<Pair<Item, Programme?>> {
        val l = repo.dao.byCategory(ids(), Kind.LIVE, c.category, 400); val at = l.indexOfFirst { it.id == c.id }; val own = Titles.channelKey(c.name)
        return (l.drop(at + 1) + l.take(at.coerceAtLeast(0))).filter { Titles.channelKey(it.name) != own }.distinctBy { Titles.channelKey(it.name) }.take(40)
            .map { i -> i to guide(i).firstOrNull { it.start <= clock && it.stop > clock } }.sortedBy { if (it.second == null) 1 else 0 }.take(14)
    }

    fun mark(i: Item, e: Episode?, on: Boolean, all: List<Episode> = emptyList()) = viewModelScope.launch {
        repo.mark(i, e?.season ?: 0, e?.number ?: 0, on); if (e != null) repo.checkSeries(i, all); loadDone(); watched++
        message = if (on) "Marcado como assistido." else "Marca de assistido removida."
    }
    suspend fun checkSeries(i: Item, eps: List<Episode>) { repo.checkSeries(i, eps); loadDone() }

    private var checking: Job? = null
    /** Confere se as listas venceram. Roda ao abrir, ao voltar para o app e de hora em hora; nunca durante um filme. */
    fun check() { if (checking?.isActive == true || busy != null || stack.last() is Screen.Play) return; checking = viewModelScope.launch { refresh(); expiry(); freshCheck(); lookUpdate() } }
    /** lista vencida ou perto de vencer, para o aviso na tela */
    var due by mutableStateOf<Source?>(null)
    private var warnedNow = false
    /** Pergunta de novo ao provedor antes de avisar: a conta pode ter sido renovada. Avisa uma vez por dia; a vencida, também a cada abertura do app. */
    suspend fun expiry() {
        if (kids) return
        for (id in ids()) {
            try { repo.account(id) } catch (_: UserError) { } catch (_: java.io.IOException) { }
            val s = repo.dao.source(id) ?: continue; val d = Due.of(s, System.currentTimeMillis()) ?: continue
            val seen = "$id/${s.expires}/${day(clock)}"
            if ((d.near || d.over) && !fullscreen && stack.last() !is Screen.Play && (prefs.getString("due_seen", "") != seen || d.over && !warnedNow)) { prefs.edit().putString("due_seen", seen).apply(); warnedNow = true; due = s; return }
        }
    }
    private fun day(t: Long) = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(t))
    /** a pessoa puxou a página para baixo e ainda está carregando */
    var pulling by mutableStateOf(false); private set
    /** Atualiza o que está na tela: jogos, placares e o que passa agora. A lista do provedor também, se já tiver dez minutos; ela pode demorar, então o giro espera um pouco e o resto termina por trás. */
    fun pull() {
        if (pulling || busy != null) return
        pulling = true
        viewModelScope.launch { try {
            changed(); aheadAt = 0; if (motor != null) { motorAt = 0; loadMotor() }
            val old = days.keys.toList()
            val work = viewModelScope.launch {
                coroutineScope { launch { loadHighlights(); old.forEach { n -> launch { loadDay(n) } } }; launch { refreshScores() }; launch { loadAhead() } }
                // A conferência da abertura pode estar no meio: esta vem logo depois dela.
                checking?.join(); viewModelScope.launch { refresh(true); freshCheck() }.also { checking = it }.join()
            }
            delay(700); withTimeoutOrNull(8_000) { work.join() }
        } finally { pulling = false } }
    }
    private suspend fun refresh(/** foi um pedido: falha e sucesso são avisados */ asked: Boolean = false) {
        val now = System.currentTimeMillis(); var touched = false; var guided = false; val fresh = IntArray(3)
        // Um erro aqui fica calado: a pessoa não pediu nada e a próxima conferência tenta de novo.
        // A lista guardada continua valendo: queda passageira do servidor só vira aviso depois de três dias sem atualizar.
        val old3 = ids().any { id -> repo.dao.source(id)?.let { it.type != SourceType.CUSTOM && now - it.listAt > 3 * DAY } == true }
        suspend fun calm(b: suspend () -> Unit) = try { b(); touched = true; true } catch (e: UserError) { if (asked) message = e.message else if (now - warned > DAY && (old3 || "recusou" in e.message.orEmpty())) { warned = now; message = e.message }; false } catch (e: java.io.IOException) { if (asked) message = "Falha de conexão ao atualizar."; false } catch (e: org.xmlpull.v1.XmlPullParserException) { false }
        for (id in ids()) {
            val s = repo.dao.source(id) ?: continue
            // Lista recarregada perde as ligações com o guia: ele vem de novo junto.
            var fresh0 = false
            if (s.type != SourceType.CUSTOM && (if (asked) now - s.listAt > 10 * 60_000L else s.onStart || now - s.listAt > s.every * 3_600_000L)) {
                val old = (0..2).map { repo.dao.rids(id, it).toHashSet() }
                if (calm { repo.syncList(id) }.also { fresh0 = it }) (0..2).forEach { k -> if (old[k].isNotEmpty()) fresh[k] += repo.dao.rids(id, k).toHashSet().count { it !in old[k] } }
            }
            if (now - s.epgAt > DAY / 2 || fresh0) guided = calm { repo.syncGuide(id) } || guided
        }
        if (guided || repo.dao.guides().any { it.enabled && now - it.at > DAY / 2 }) { repo.syncExtras(); touched = true }
        if (!touched) return
        changed(); loadHighlights(); (news(fresh) ?: if (asked && message == null) "Tudo atualizado." else null)?.let { message = it }
    }
    private var warned = 0L
    private suspend fun quietly(b: suspend () -> Unit) = try { b() } catch (e: UserError) { message = e.message } catch (e: java.io.IOException) { message = "Falha de conexão ao atualizar." }
        catch (e: org.xmlpull.v1.XmlPullParserException) { message = "O guia de programação veio com defeito e foi ignorado." }
    /** placar mais novo de cada jogo, pela chave do jogo */
    var scores by mutableStateOf<Map<String, Game>>(emptyMap()); private set
    /** Atualiza o que está em andamento ou para começar; sem jogo assim, não consulta nada. */
    suspend fun refreshScores() {
        val t = System.currentTimeMillis()
        val l = (agendas.filterKeys { it in -1..0 }.values.flatten() + allGames).mapNotNull { it.game }.distinctBy { it.key }.map { scores[it.key] ?: it }.filter { !it.over && it.start < t + 5 * 60_000 && it.start > t - 5 * 3_600_000 }
        if (l.isEmpty()) return
        val new = try { repo.scores(l) } catch (e: java.io.IOException) { return }
        val was = scores; scores = scores + new.associateBy { it.key }
        if (tastes.goals > 0) for (g in new) { val old = was[g.key] ?: continue; if (!wantsGoals(g)) continue; val s = Goals.news(old, g) ?: continue; val team = s.team
            val h = agendas.values.flatten().firstOrNull { it.game?.key == g.key } ?: allGames.firstOrNull { it.game?.key == g.key }
            goal = Goal("gol${g.key}${g.homeScore}${g.awayScore}${s.word}", team, Goals.text(g, s.word), g.league, if (team == g.home) g.homeLogo else if (team == g.away) g.awayLogo else null, h?.channel ?: h?.maybe?.firstOrNull(), s.word, g.sport, g.homeColor to g.awayColor) }
    }
    /** o jogo que a pessoa está vendo, o canal dele e a hora em que acabou */
    private var seat: Highlight? = null; private var seatOn = 0L; private var ended = 0L
    /** Acabou o jogo da tela: espera dois minutos, para a festa e as entrevistas, e chama uma vez para outro ao vivo. Se nenhum estiver rolando, continua de olho por meia hora. */
    suspend fun afterGame(t: Long = System.currentTimeMillis()) {
        val c = live.channel?.takeIf { film == null && (mini || fullscreen && stack.last() == Screen.Live || stack.last() is Screen.Panel) }
        if (c == null || !tastes.nextGame || tastes.goals == 0) { seat = null; ended = 0; return }
        if (c.id != seatOn) { seat = null; ended = 0; seatOn = c.id }
        fun now(h: Highlight) = h.game!!.let { scores[it.key] ?: it }
        // O próprio canal já emendou outra partida: é ela que conta.
        gameOn(c, guide(c).firstOrNull { it.start <= t && it.stop > t })?.takeIf { now(it).live && !now(it).over }?.let { seat = it; ended = 0; return }
        val s = seat ?: return; if (ended == 0L) { if (now(s).over) ended = t; return }
        if (t - ended < 2 * 60_000 || goal != null) return
        if (t - ended > 30 * 60_000) { seat = null; ended = 0; return }
        fun at(h: Highlight) = h.channel ?: h.maybe.firstOrNull()?.takeIf { h.game!!.tv.isNotEmpty() }
        val h = tastes.next(now(s), (agendas[0].orEmpty() + agendas[-1].orEmpty() + allGames).filter { h -> h.game?.duel == true && h.game.key != s.game!!.key && now(h).live && !now(h).over && at(h)?.let { it.id != c.id && safe(it) && !parents.locks(it) } == true }) ?: return
        val g = now(h); seat = null; ended = 0
        goal = Goal("outro${g.key}$t", "${g.home} x ${g.away}", (if (g.homeScore.isEmpty()) "" else "${g.homeScore} x ${g.awayScore} agora. ") + "Quer assistir?", g.league, g.homeLogo, at(h), Goals.INVITE, g.sport, g.homeColor to g.awayColor)
    }
    private var beats = emptyMap<String, Beat>(); private var beatPlan = 0L; private var beatAt = 0L; private val told = HashSet<String>()
    /** Corridas e lutas: o calendário a cada três horas; de perto, só o que está para começar ou em andamento. */
    suspend fun refreshBeats() {
        val t = System.currentTimeMillis(); val on = Beats.paths(tastes.alerts); val due = t - beatPlan > 3 * 3_600_000L
        val ask = if (due) Beats.paths(setOf(Sport.F1, Sport.UFC)) else beats.values.filter { it.path in on && it.open(t) }.mapTo(HashSet()) { it.path }
        if (on.isEmpty() || ask.isEmpty()) return
        val l = repo.beats(ask, t); if (due) beatPlan = if (l == null) t - 3 * 3_600_000L + 5 * 60_000 else t
        if (l != null) hear(l, t)
    }
    suspend fun hear(l: List<Beat>, t: Long) {
        // Depois de muito tempo sem conferir (TV dormindo, outro app), o que mudou já é passado: só anota.
        val near = t - beatAt < 10 * 60_000L; beatAt = t; val was = beats; beats = (was + l.associateBy { it.key }).filterValues { it.start > t - 2 * 86_400_000L }
        if (!near) return
        for (b in l) { val old = was[b.key] ?: continue; if (b.sport !in tastes.alerts || tastes.goals == 0) continue; val c = Beats.news(old, b) ?: continue; if (!told.add("${b.key}${c.word}")) continue
            // Um aviso de cada vez: numa noite de UFC, o fim de uma luta e o começo da outra chegam juntos.
            withTimeoutOrNull(15_000) { while (goal != null) delay(300) }
            goal = Goal("gol${b.key}${c.word}", c.who, c.text, b.league, b.crest, stage(b), c.word, b.sport) }
    }
    /** Onde está passando: o que o guia mostra agora ou o canal já conhecido daquele evento. */
    private suspend fun stage(b: Beat): Item? { val t = System.currentTimeMillis()
        return (if (b.sport == Sport.F1) repo.motorShows(ids()).firstOrNull { it.label == b.league && it.start <= t + 5 * 60_000 && it.stop > t }?.channel else null) ?: known(b) }
    private fun known(b: Beat) = allGames.firstOrNull { h -> h.game?.let { it.league == b.league && it.id.startsWith(b.event) } == true }?.let { it.channel ?: it.maybe.firstOrNull() }
    /** O que ainda pode render aviso com o app fechado, cada um com o canal que já se conhece. */
    fun beatsAhead(): List<Pair<Beat, Item?>> = if (kids) emptyList() else beats.values.filter { it.sport in tastes.alerts && it.state < Beats.DONE && it.start > System.currentTimeMillis() - 6 * 3_600_000L }.sortedBy { it.start }.map { it to known(it) }
    private var tries = 0
    /** Mostra como o aviso fica, para a pessoa decidir se quer. Cada toque mostra o de outro esporte ligado. */
    fun tryGoal() { val s = tastes.alerts.toList().let { if (it.isEmpty()) Sport.SOCCER else it[tries++ % it.size] }
        if (s == Sport.F1 || s == Sport.UFC) { goal = Goal("exemplo${System.currentTimeMillis()}", if (s == Sport.F1) "Seu piloto" else "Seu lutador", if (s == Sport.F1) "Interlagos · 2º Fulano, 3º Beltrano" else "Nocaute sobre Fulano no 2º round", "Exemplo de aviso", null, null, if (s == Sport.F1) "Bandeirada" else "Vitória", s); return }
        val t = (if (s == Sport.SOCCER) tastes.teams.firstOrNull { it in tv.sintonia.app.ui.CLUBS } else null) ?: "Seu time"; goal = Goal("exemplo${System.currentTimeMillis()}", t, "$t ${mapOf(Sport.NFL to "14 x 7", Sport.NBA to "112 x 104")[s] ?: "1 x 0"} Visitante", "Exemplo de aviso", null, null, mapOf(Sport.NFL to "Touchdown", Sport.NBA to "Fim de jogo")[s] ?: "Gol", s) }
    val tastes = Tastes(prefs)
    /** muda quando a pessoa mexe nas preferências de esporte */
    var taste by mutableIntStateOf(0); private set
    fun tasted() { taste++; days = emptyMap(); asked.clear(); dayJobs.values.forEach { it.cancel() }; dayJobs.clear(); board = tastes.trim(allGames) { tv.sintonia.app.ui.day(it, clock) } }
    fun follow(team: String) { val on = team in tastes.teams; tastes.teams = if (on) tastes.teams - team else tastes.teams + team; message = if (on) "Você deixou de seguir $team." else "Seguindo $team: os jogos dele aparecem primeiro."; tasted(); if (gameMode) viewModelScope.launch { loadDay(0) } }
    var goal by mutableStateOf<Goal?>(null)
    /** todos os jogos conhecidos, antes do corte das preferências */
    val allGames: List<Highlight> get() = if (kids) emptyList() else known
    private var known by mutableStateOf<List<Highlight>>(emptyList())
    fun wantsGoals(g: Game) = tastes.wants(g)
    /** jogos por dia: 0 é hoje, -1 ontem, 1 amanhã */
    val agendas: Map<Int, List<Highlight>> get() = if (kids) emptyMap() else days
    private var days by mutableStateOf<Map<Int, List<Highlight>>>(emptyMap())
    private val asked = mutableMapOf<Int, Long>()
    private val dayJobs = mutableMapOf<Int, Job>()
    /** A busca segue mesmo que a tela seja trocada no meio: recomeçar a cada visita deixava "Buscando os jogos" por muito tempo. */
    suspend fun loadDay(n: Int, hush: Boolean = false) { (dayJobs[n]?.takeIf { it.isActive } ?: viewModelScope.launch { fetchDay(n, hush) }.also { dayJobs[n] = it }).join() }
    private suspend fun fetchDay(n: Int, /** quem está vendo um canal não pediu isto: falha não vira aviso */ hush: Boolean) {
        if (kids) return
        val t = System.currentTimeMillis(); if (agendas[n] != null && t - (asked[n] ?: 0) < 15 * 60_000) return
        val at = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, n) }.timeInMillis
        val said = message
        val who = me.id; quietly { val l = repo.day(ids(), at, allGames) { tastes.day(it) }; if (who != me.id) return@quietly; asked[n] = t; days = days + (n to l) }
        if (hush && agendas[n] == null) message = said
    }
    private var sought = 0L
    /** O jogo que está passando neste canal, se der para ter certeza. A agenda do dia só é buscada em canal ou programa de esporte. */
    suspend fun gameOn(c: Item, p: Programme?): Highlight? {
        if (kids) return null
        val t = System.currentTimeMillis()
        if (agendas[0] == null && Highlights.sporty(c, p) && t - sought > 5 * 60_000) { sought = t; loadDay(0, true) }
        return Highlights.gameOn(c, p, agendas[0].orEmpty() + agendas[-1].orEmpty() + allGames, t) { scores[it.key] ?: it }
    }
    /** Os jogos de futebol de hoje que podem render um aviso, para acompanhar também com o app fechado. */
    fun goalGames(): List<Highlight> = (agendas[0].orEmpty() + allGames).filter { h -> h.game?.let { wantsGoals(it) && !(scores[it.key] ?: it).over } == true }.distinctBy { it.game!!.key }
    /** O jogo de hoje de um time seguido: o que está rolando ou, senão, o próximo. */
    fun matchDay(): List<Highlight> {
        // Lidos antes de qualquer saída: é assim que o Início fica sabendo quando a pessoa passa a seguir um time.
        val t = clock; val all = agendas[0].orEmpty() + allGames; if (taste < 0 || !gameMode || tastes.teams.isEmpty()) return emptyList()
        return all.filter { h -> val g = h.game?.let { scores[it.key] ?: it }; g != null && g.pair && tastes.follows(g) && (g.live || day(g.start) == day(t)) && !g.over && t - g.start < 4 * 3_600_000 }
            .sortedBy { if (it.channel != null) 0 else 1 }.distinctBy { it.game!!.key }.distinctBy { it.title }.sortedBy { it.start } }
    var gameMode: Boolean get() = prefs.getBoolean("game_mode", true); set(v) = prefs.edit().putBoolean("game_mode", v).apply()
    private var lighting: Job? = null
    /** Refaz os destaques quando muda o que a pessoa pode ver: outro perfil, uma lista ligada ou uma categoria mostrada. */
    fun relight(wait: Long = 1_500) { lighting?.cancel(); lighting = viewModelScope.launch { delay(wait); loadHighlights() } }
    /** Depois que a tela já tem os jogos, completa onde cada um dos próximos dias passa. */
    private fun tellWeek() { val l = known; val who = me.id; viewModelScope.launch { quietly { val n = repo.airs(ids(), l); if (n !== l && known === l && who == me.id) { known = n; board = tastes.trim(n) { tv.sintonia.app.ui.day(it, clock) } } } } }
    private suspend fun loadHighlights(/** ninguém pediu: sem internet, fica o que já estava, sem aviso, e tenta de novo em cinco minutos */ hush: Boolean = false) { val who = me.id; val said = message; litAt = System.currentTimeMillis(); if (hush) litAt -= 25 * 60_000; quietly { val l = repo.highlights(ids()); if (who != me.id || hush && l.none { it.game != null } && known.any { it.game != null }) return@quietly; litAt = System.currentTimeMillis(); known = l; asked.clear(); board = tastes.trim(l) { tv.sintonia.app.ui.day(it, clock) } }; if (hush && message == "Falha de conexão ao atualizar.") message = said; if (tastes.goals > 0 || gameMode && tastes.teams.isNotEmpty()) loadDay(0); highlightsReady = true; tellWeek(); if (autoStars) { loadStars(Kind.MOVIE); loadStars(Kind.SERIES) } }
    /** já deixa prontos os destaques de Filmes e Séries */
    private val autoStars get() = vary

    /** Roda uma tarefa demorada mostrando o andamento; erros viram mensagem na tela. */
    fun task(label: String, done: (() -> Unit)? = null, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch {
            var ok = false
            try { block(); ok = true } catch (e: UserError) { message = e.message }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "Algo deu errado (${e.javaClass.simpleName})." } finally { busy = null }
            if (ok) { changed(); done?.invoke() }
            loadHighlights()
        }
    }

    fun addList(xtream: Boolean, name: String, url: String, user: String, pass: String, epg: String) = task("Carregando sua lista…", { tab(Screen.Home) }) {
        val id = if (!xtream) repo.addM3u(name, url, epg) else if (url.isBlank()) repo.addLogin(name, user, pass, epg) else repo.addXtream(name, url, user, pass, epg)
        changed(); busy = "Carregando a programação…"
        quietly { repo.syncGuide(id) }; repo.syncExtras()
    }
    fun update(s: Source) = task("Atualizando ${s.name}…", { message = "${s.name} atualizada."; viewModelScope.launch { freshCheck() } }) { repo.syncList(s.id); quietly { repo.syncGuide(s.id) }; repo.syncExtras() }
    fun updateAll() = task("Atualizando listas e guias…", { message = "Listas e guias atualizados."; viewModelScope.launch { freshCheck() } }) { ids().forEach { id -> quietly { repo.syncList(id) }; quietly { repo.syncGuide(id) } }; repo.syncExtras() }
    /** Só a programação, sem baixar de novo canais, filmes e séries. */
    fun updateGuides() = task("Atualizando a programação…", { message = "Programação atualizada." }) { ids().forEach { id -> quietly { repo.syncGuide(id) } }; repo.syncExtras() }
    val guideList = repo.dao.guidesFlow().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun saveGuide(g: Guide, leave: Boolean = false) = task("Carregando a programação…", { if (leave) back(); viewModelScope.launch { message = repo.dao.guides().firstOrNull { it.url == g.url.trim() }?.let { "${it.name}: ${it.note.replaceFirstChar(Char::lowercase)}." } } }) { repo.saveGuide(g); repo.dao.resetEpg(); ids().filter { it > 0 }.forEach { id -> quietly { repo.syncGuide(id) } }; repo.syncExtras() }
    fun leaveGuide(g: Guide, drop: Boolean) = task(if (drop) "Removendo o guia…" else "Desligando o guia…", { if (drop) back() }) { repo.leaveGuide(g, drop); ids().filter { it > 0 }.forEach { id -> quietly { repo.syncGuide(id) } }; repo.syncExtras() }
    fun edit(s: Source) = task("Salvando…", { message = "Alteração salva." }) { repo.dao.updateSource(s) }
    fun setLogin(s: Source, server: String, user: String, pass: String) = task("Conferindo o acesso…", { message = "Acesso atualizado." }) { repo.setLogin(s.id, server, user, pass) }
    fun remove(s: Source) = task("Removendo…", { back() }) { live.stop(); repo.remove(s.id); skipList(false); stars.clear(); shelves.clear(); relight() }
    fun toggle(s: Source) = task("Salvando…") { repo.dao.updateSource(s.copy(enabled = !s.enabled)); stars.clear(); shelves.clear(); relight() }
    fun saveChannel(edit: Item?, name: String, url: String, logo: String, cat: String, guide: String) = task("Salvando canal…", { back() }) { repo.saveCustom(edit, name, url, logo, cat, guide); if (noList) skipList() }
    fun removeChannel(i: Item) = task("Removendo…", { back() }) { repo.dao.dropItem(i.id); repo.tidyCustom() }
    fun setGuideUrl(s: Source, url: String) = task("Carregando a programação…", { message = "Programação salva." }) { repo.setGuideUrl(s.id, url); repo.syncExtras() }
    fun shiftGuide(d: Int) { repo.epgShift = (repo.epgShift + d).coerceIn(-12, 12); changed(); viewModelScope.launch { loadHighlights() } }
    fun setTmdb(key: String) = task("Conferindo a chave…", { message = if (key.isBlank()) "Chave removida." else "Chave aceita." }) {
        val old = tmdbKey; tmdbKey = key.trim()
        if (key.isNotBlank()) try { withContext(Dispatchers.IO) { repo.tmdb.check() } } catch (e: Exception) { tmdbKey = old; throw if (e is UserError) e else UserError("Não consegui falar com o TMDB agora.") }
    }
    fun clearHistory() = task("Limpando…", { message = "Histórico limpo." }) { repo.dao.clearMyProgress(); repo.dao.clearMySeen(); repo.dao.clearMyDone(); loadDone(); watched++ }

    /** Tira um título de "Continuar assistindo" e do histórico; a marca de assistido e os favoritos ficam. */
    fun drop(i: Item) = viewModelScope.launch { repo.dao.forgetProgress(i.sourceId, i.kind, i.rid); repo.dao.forgetSeen(i.sourceId, i.kind, i.rid); watched++; message = "${i.title} saiu de Continuar assistindo." }

    /** Tira um título só do histórico: os favoritos ficam. */
    fun dropHistory(i: Item) = viewModelScope.launch { repo.dao.forgetProgress(i.sourceId, i.kind, i.rid); repo.dao.forgetSeen(i.sourceId, i.kind, i.rid); watched++; message = "${if (i.kind == Kind.LIVE) i.name else i.title} saiu do histórico." }

    /** Apaga um só canal do histórico. */
    fun dropChannel(i: Item) = viewModelScope.launch { repo.dao.forgetSeen(i.sourceId, i.kind, i.rid); watched++; message = "${i.name} saiu do histórico." }

    fun clearChannels() = viewModelScope.launch { repo.dao.dropSeenChannels(); watched++; message = "Histórico de canais limpo." }

    fun toggleFavorite(i: Item) = viewModelScope.launch {
        val d = repo.dao
        if (d.isFavorite(i.sourceId, i.kind, i.rid)) { val more = d.groupsOf(i.sourceId, i.kind, i.rid).any { it != 0L }; d.unfavorite(i.sourceId, i.kind, i.rid); message = if (more) "Tirado da sua lista e dos grupos." else "Tirado da sua lista." }
        else { d.favorite(Favorite(i.sourceId, i.kind, i.rid, System.currentTimeMillis())); message = "Adicionado à sua lista." }
        revision++
    }

    fun playMovie(i: Item, from: Long) = viewModelScope.launch {
        try { see(i, ""); open(Screen.Play(i, listOf(PlayItem(Downloads.ready(Downloads.find(i.sourceId, i.kind, i.rid)) ?: repo.urls(i).first(), i.title, "", Progress(i.sourceId, "m:${i.rid}", i.kind, i.rid, position = 0, duration = 0, at = 0, profile = me.id), metas[i.id]?.overview.orEmpty())), 0, from, repo.userAgent(i.sourceId))) }
        catch (e: UserError) { message = e.message }
    }
    fun playEpisode(i: Item, season: List<Episode>, e: Episode, from: Long) = viewModelScope.launch { see(i, "T${e.season} E${e.number}"); open(playOf(i, season, e, from)) }
    private suspend fun playOf(i: Item, season: List<Episode>, e: Episode, from: Long) = Screen.Play(i, season.map {
        PlayItem(Downloads.ready(Downloads.find(i.sourceId, i.kind, i.rid, it.season, it.number)) ?: it.url, i.title, "T${it.season} E${it.number} · ${it.title}", Progress(i.sourceId, "e:${i.rid}:${it.season}:${it.number}", i.kind, i.rid, it.season, it.number, 0, 0, 0, me.id), it.plot)
    }, season.indexOf(e), from, repo.userAgent(i.sourceId))
    /** Volta direto ao ponto em que a pessoa parou. */
    fun resume(i: Item, p: Progress) {
        if (i.kind != Kind.SERIES) { playMovie(i, p.position); return }
        viewModelScope.launch {
            busy = "Abrindo ${i.title}…"
            val eps = try { episodes(i) } catch (e: java.io.IOException) { emptyList() } catch (e: UserError) { emptyList() } finally { busy = null }
            val e = eps.firstOrNull { it.season == p.season && it.number == p.number }
            if (e == null) open(Screen.Details(i)) else playEpisode(i, eps, e, p.position)
        }
    }
    fun saveProgress(p: Progress, next: Progress?) { viewModelScope.launch { personal.withLock {
        // O filme era de quem saiu: o ponto não vai para quem entrou.
        if (p.profile != 0 && p.profile != me.id) return@withLock
        // Durante os créditos isto roda várias vezes: a conta só recebe na primeira.
        val news = finished(p) && repo.dao.doneOf(p.sourceId, p.kind, p.rid).none { it.season == p.season && it.number == p.number }
        repo.saveProgress(p, next); loadDone(); watched++
    } } }
    fun see(i: Item, note: String) { if (Highlights.discreet(i)) return; val who = me.id; viewModelScope.launch { repo.dao.see(Seen(i.sourceId, i.kind, i.rid, System.currentTimeMillis(), note, who)); watched++ } }

    override fun onCleared() { if (PHONE) Caster.stop(); Floating.hide(getApplication()); dropFilm(); live.stop() }
    private companion object { const val DAY = 86_400_000L; val ADULT = Regex("adult|xxx|porn|er[oó]tic|18\\+|\\+18", RegexOption.IGNORE_CASE) }
}

/** "Lista atualizada: 12 filmes e 3 canais novos." Nulo quando não entrou nada. */
fun news(n: IntArray): String? {
    val l = listOf(Triple(n[Kind.MOVIE], "filme", "filmes"), Triple(n[Kind.SERIES], "série", "séries"), Triple(n[Kind.LIVE], "canal", "canais")).filter { it.first > 0 }
    if (l.isEmpty()) return null
    val t = l.map { (q, one, many) -> "$q ${if (q == 1) one else many}" }
    val end = if (l.size == 1 && l[0].second == "série") (if (l[0].first == 1) "nova" else "novas") else if (l.size == 1 && l[0].first == 1) "novo" else "novos"
    return "Lista atualizada: " + (if (t.size == 1) t[0] else t.dropLast(1).joinToString(", ") + " e " + t.last()) + " $end."
}
