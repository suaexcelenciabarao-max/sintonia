package tv.sintonia.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer

/** Até quatro canais juntos. O som é o do quadro em foco. */
@Composable fun MultiScreen(vm: AppVm) {
    val slots = remember { List(4) { mutableStateOf<LivePlayer?>(null) } }
    var picking by remember { mutableStateOf<Int?>(null) }
    val sources by vm.sources.collectAsState()
    /** quantos canais desta lista já estão abertos, contra o que o provedor permite */
    fun full(c: Item): Source? = sources.orEmpty().firstOrNull { it.id == c.sourceId }?.takeIf { s -> s.connections > 0 && slots.count { it.value?.channel?.sourceId == s.id } > s.connections }
    fun put(n: Int, c: Item) { val p = slots[n].value ?: vm.newPlayer(false).also { it.volume = 0f; slots[n].value = it }; p.play(c)
        full(c)?.let { vm.message = "A lista ${it.name} permite ${it.connections} por vez. Para ver mais, escolha um canal de outra lista." } }
    LaunchedEffect(Unit) {
        if (vm.wall.isNotEmpty()) { vm.wall.forEachIndexed { n, c -> put(n, c); slots[n].value?.volume = if (n == vm.wallAt) 1f else 0f }; return@LaunchedEffect }
        vm.lastChannel?.split("/", limit = 2)?.let { (s, r) -> s.toLongOrNull()?.let { vm.repo.dao.item(it, Kind.LIVE, r) } }?.takeIf { !tv.sintonia.app.data.Highlights.discreet(it) }?.let { put(0, it); slots[0].value?.volume = 1f }
    }
    DisposableEffect(Unit) { onDispose { slots.forEach { it.value?.stop() } } }
    BackHandler { if (picking != null) picking = null else vm.back() }
    Box(Modifier.fillMaxSize().background(C.ink)) {
        CompositionLocalProvider(LocalFocusMemory provides remember(picking == null) { FocusMemory() }) {
            // Começa com dois quadros grandes; cada canal novo abre espaço para o próximo, até quatro.
            if (picking == null) { val filled = slots.count { it.value?.channel != null }; val shown = (filled + 1).coerceIn(2, 4)
                Column(Modifier.fillMaxSize().padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                // O limite é da lista, não do app: melhor saber antes de abrir do que ver uma tela cair.
                val most = slots.firstNotNullOfOrNull { it.value?.channel }?.let { c -> sources.orEmpty().firstOrNull { it.id == c.sourceId }?.connections } ?: 0
                T((if (filled < 4) "Multitela  ·  adicione até 4 telas" else "Multitela  ·  4 telas") + if (most in 1..3) "  ·  sua lista permite $most por vez" else "", 13.sp, C.dim, true)
                @Composable fun quad(n: Int, modifier: Modifier) { val p = slots[n].value; val c = p?.channel
                    Focusable("q$n", { if (c == null) picking = n else { val on = slots.mapNotNull { it.value?.channel }; slots.forEach { it.value?.stop() }; vm.enlarge(on, on.indexOf(c).coerceAtLeast(0)) } }, modifier, first = n == (if (vm.wall.isNotEmpty()) vm.wallAt else if (filled in 1..3) filled else 0), bg = C.tileSoft, ring = true,
                        // Ao tirar um canal, os seguintes ocupam o lugar dele e não sobra buraco no meio.
                        onLong = { if (p != null) { p.stop(); val rest = slots.map { it.value }.filter { it != null && it !== p }; slots.forEachIndexed { i, s -> s.value = rest.getOrNull(i) } } }, onFocus = { slots.forEachIndexed { i, s -> s.value?.volume = if (i == n || slots[n].value == null && i == 0) 1f else 0f } }) { f ->
                        if (p == null || c == null) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { Ico(androidx.compose.material.icons.Icons.Rounded.Add, 34.dp, if (f) C.accent else C.dim); T("Adicionar canal", 16.sp, if (f) C.text else C.dim, true) }
                        else {
                            key(p) { LiveVideo(p) }
                            // Com quatro vídeos abrindo juntos, o chuvisco fica parado para não pesar.
                            if (p.status == LivePlayer.Status.FAILED) Bars() else if (p.status == LivePlayer.Status.LOADING && !p.pictured) Static(moving = false)
                            if (p.status != LivePlayer.Status.PLAYING) Box(Modifier.align(Alignment.Center).clip(Round).background(Color(0xCC0B0D12)).padding(14.dp, 8.dp)) {
                                if (p.status == LivePlayer.Status.FAILED) T(if (full(c) != null) "O provedor não liberou mais um canal" else "Fora do ar", 14.sp, C.accent, true) else T("Sintonizando ${c.name}…", 14.sp, C.dim, true)
                            }
                            if (f) T("${c.name}  ·  OK abre, segure para tirar", 12.sp, bold = true, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { (0..1).forEach { n -> key(n) { quad(n, if (shown == 2) Modifier.weight(1f).aspectRatio(16f / 9f) else Modifier.weight(1f).fillMaxHeight()) } } }
                if (shown > 2) Row(Modifier.fillMaxWidth(if (shown == 3) .5f else 1f).weight(1f), Arrangement.spacedBy(8.dp)) { (2 until shown).forEach { n -> key(n) { quad(n, Modifier.weight(1f).fillMaxHeight()) } } }
            }
            HouseMark(vm)
            } else Picker(vm) { c -> put(picking!!, c); picking = null }
        }
    }
}

/** A busca de canais da multitela: o texto, o que achou e a voz, quando o aparelho tem. */
internal class Seek { var text by mutableStateOf(""); var turn by mutableIntStateOf(0); var found by mutableStateOf<List<Item>?>(null); var voice: (() -> Unit)? = null
    val on get() = Titles.norm(text).replace(" ", "").length >= 2
    /** quando o texto não veio do próprio campo */ fun put(s: String) { text = s.take(60); turn++ } }
@Composable internal fun rememberSeek(vm: AppVm, /** já estão na tela */ open: List<Long> = emptyList()): Seek { val s = remember { Seek() }; s.voice = rememberVoice(vm) { s.put(it) }
    LaunchedEffect(s.text, vm.revision) { if (!s.on) { s.found = null; return@LaunchedEffect }; kotlinx.coroutines.delay(220); s.found = vm.repo.findChannels(vm.ids(), s.text).filter { it.id !in open && !vm.parents.locks(it) } }
    return s }

@Composable private fun Picker(vm: AppVm, pick: (Item) -> Unit) {
    val seek = rememberSeek(vm)
    var cat by remember { mutableStateOf<String?>(null) }
    val cats by produceState<List<Shortcut>>(emptyList()) { val ids = vm.ids(); value = shortcuts(vm, ids) + vm.repo.dao.categories(ids, Kind.LIVE).map { Shortcut(it.category, it.category, it.n) }; cat = value.firstOrNull()?.key }
    val chs by produceState<List<Item>>(emptyList(), cat) { val ids = vm.ids(); value = cat?.let { channelsOf(vm, ids, it, 1000) }.orEmpty() }
    var hero by remember { mutableStateOf<Hero?>(null) }
    // Mesmo desenho do guia de TV: categorias à esquerda, o que está passando em cada canal à direita.
    Box(Modifier.fillMaxSize()) {
        hero?.let { h -> HeroBackdrop(h, 415.dp, 88.dp) }
        Column(Modifier.padding(start = 48.dp, top = 30.dp).width(560.dp), Arrangement.spacedBy(9.dp)) { T("Escolha o canal", 24.sp, bold = true); hero?.let { HeroText(it, Modifier, 2) } }
        Row(Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = 48.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) { key(seek.turn) { Field("Canal, time ou programa", seek.text, { seek.text = it }, width = 240.dp, hint = "Buscar canal", onDone = {}) }
            seek.voice?.let { Btn("Falar", androidx.compose.material.icons.Icons.Rounded.Mic, id = "falar", onClick = it) }; if (seek.text.isNotEmpty()) Btn("Limpar", id = "limpar") { seek.put("") } }
        Row(Modifier.fillMaxSize().padding(start = 36.dp, top = 240.dp)) {
            LazyColumn(Modifier.width(192.dp).focusGroup(), contentPadding = PaddingValues(bottom = 200.dp)) { itemsIndexed(cats) { n, s -> val c = s.key; Focusable("pc$c", { cat = c; if (seek.text.isNotEmpty()) seek.put("") }, Modifier.width(182.dp), first = n == 0, bg = if (c == cat) C.tile else androidx.compose.ui.graphics.Color.Transparent, onFocus = { cat = c }) { f -> T(s.label, 15.sp, if (f) C.ink else if (c == cat) C.text else C.dim, true, modifier = Modifier.padding(12.dp, 9.dp)) } } }
            LazyColumn(Modifier.weight(1f).focusRestorer().focusGroup(), contentPadding = PaddingValues(start = 14.dp, bottom = 220.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { if (seek.on && seek.found.isNullOrEmpty()) item(key = "nada") { T(if (seek.found == null) "Procurando…" else "Nenhum canal encontrado para “${seek.text}”.", 15.sp, C.dim, lines = 2, modifier = Modifier.padding(12.dp)) }; items(if (seek.on) seek.found.orEmpty() else chs, key = { it.id }) { c -> ChannelRow(vm, c, {}, pick = pick, onHero = { hero = it }) } }
        }
    }
}
