package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

private const val KEYS = "abcdefghijklmnopqrstuvwxyz1234567890"
private const val WORKS = "Filmes e séries de "

/** O quanto um título combina com o texto: nome igual, começo do nome, começo de uma palavra; dentro disso, nota e sucesso do momento. */
fun fit(i: Item, norm: String, hot: Set<Long>): Double {
    val near = when { i.norm == norm -> 300; i.norm.startsWith("$norm ") -> 200; i.norm.startsWith(norm) -> 180; " $norm" in " ${i.norm}" -> 100; else -> 0 }
    // Nota quase perfeita costuma ser de título com meia dúzia de votos.
    val rate = (i.rating.toDoubleOrNull() ?: 0.0).let { if (it > 9.5) 6.0 else it }
    return near + rate * 6 + if (i.id in hot) 40 else 0
}
private val pair = Regex("^(Filmes|Séries)(:| de) (.+)$")

/** Primeiro o que está passando na TV; depois filmes e séries juntos, do mais ao menos relevante. */
fun ranked(l: List<Hit>, norm: String, hot: Set<Long> = emptySet()): List<Hit> {
    val air = l.filter { it.air.isNotEmpty() }; val named = l.filter { it.named && it.air.isEmpty() }
    val chs = named.filter { h -> h.items.any { it.kind == Kind.LIVE } }
    val films = (named - chs.toSet()).flatMap { it.items }.distinctBy { it.key }.sortedByDescending { fit(it, norm, hot) }
    val mix = if (films.isEmpty()) emptyList() else listOf(Hit("Filmes e séries", films, named = true))
    val rest = l.filter { !it.named && it.air.isEmpty() }; val people = rest.filter { it.title.startsWith(WORKS) }
    val more = (rest - people.toSet()).groupBy { h -> pair.find(h.title)?.let { "Filmes e séries: ${it.groupValues[3]}" } ?: h.title }.map { (t, g) -> if (g.size == 1) g[0] else Hit(t, (0 until g.maxOf { it.items.size }).flatMap { n -> g.mapNotNull { it.items.getOrNull(n) } }.distinctBy { it.key }) }
    fun starts(h: List<Hit>) = h.any { x -> x.items.any { it.norm.startsWith(norm) } }
    return air + (if (starts(chs)) chs + mix.takeIf { starts(it) }.orEmpty() + people + mix.takeIf { !starts(it) }.orEmpty() else if (starts(mix)) mix + chs + people else people + mix + chs) + more
}

/** Pesquisa: letras à esquerda, capas à direita, mudando a cada letra. Entende nome, pessoa, gênero, categoria e ano. */
@Composable fun SearchScreen(vm: AppVm) {
    var q by rememberSaveable { mutableStateOf("") }
    /** muda quando o texto vem das letras da tela, para o campo mostrar o novo valor */
    var n by remember { mutableIntStateOf(0) }
    fun put(s: String) { q = s.take(60); n++ }
    LaunchedEffect(vm.wanted) { if (vm.wanted.isNotEmpty()) { put(vm.wanted); vm.wanted = "" } }
    val norm = Titles.norm(q)
    val popular by produceState<List<Item>>(emptyList(), vm.revision) {
        fun mix(a: List<Item>, b: List<Item>) = (0 until maxOf(a.size, b.size)).flatMap { listOfNotNull(a.getOrNull(it), b.getOrNull(it)) }.take(30)
        value = mix(vm.hotSaved(Kind.MOVIE), vm.hotSaved(Kind.SERIES)); val ids = vm.ids(); val d = vm.repo.dao
        value = mix(vm.hot(Kind.MOVIE).ifEmpty { d.recent(ids, Kind.MOVIE, 15) }, vm.hot(Kind.SERIES).ifEmpty { d.recent(ids, Kind.SERIES, 15) })
    }
    var busy by remember { mutableStateOf(false) }; val hot by produceState(emptySet<Long>(), vm.revision) { value = (vm.hotSaved(Kind.MOVIE) + vm.hotSaved(Kind.SERIES)).mapTo(HashSet()) { it.id } }
    val hits by produceState<List<Hit>>(emptyList(), norm, vm.revision) {
        if (norm.length < 2) { value = emptyList(); busy = false; return@produceState }
        busy = true; delay(220); val ids = vm.ids(); val base = vm.repo.find(ids, q).map { h -> h.copy(items = h.items.filterIndexed { n, i -> i.kind == Kind.LIVE || h.items.take(n).none { it.kind == i.kind && it.norm == i.norm && (it.year == i.year || it.year == null || i.year == null) } }) }; value = ranked(base, norm, hot)
        // Só um filme com esse nome: completa com os parecidos.
        val named = base.filter { it.named }.flatMap { it.items }.filter { it.kind != Kind.LIVE }
        delay(450)
        if (named.isNotEmpty() && named.distinctBy { it.norm }.size <= 3) { val i = named.first(); val like = vm.similar(i).filter { x -> named.none { it.id == x.id } }; if (like.isNotEmpty()) value = ranked(value + Hit("Parecidos com ${i.title}", like.take(20)), norm, hot) }
        val who = vm.repo.people(ids, q); if (who.isNotEmpty()) value = ranked(value + who, norm, hot)
        busy = false
    }
    val tips = remember(hits, norm) { if (norm.length < 2) (vm.searches + (if (vm.kids) Kids.heroes.map { it.first }.take(4) else listOf("Ação", "Comédia", "Terror", "Animes", "Documentários"))).distinctBy { Titles.norm(it) }.take(4)
        else (hits.filter { it.title.startsWith(WORKS) }.map { it.title.removePrefix(WORKS) } + hits.filter { it.named }.flatMap { it.items }.sortedBy { if (it.norm.startsWith(norm)) 0 else 1 }.map { if (it.kind == Kind.LIVE) plainName(it.name) else it.title } + (if (vm.kids) emptyList() else genresIn(norm))).distinctBy { Titles.norm(it) }.filter { Titles.norm(it) != norm }.take(4) }
    fun keep() { if (norm.length >= 2) vm.searches = (listOf(q.trim()) + vm.searches).distinctBy { Titles.norm(it) } }
    val voice = rememberVoice(vm) { put(it) }; var phone by remember { mutableStateOf(false) }
    if (phone) PhoneDialog(vm, "O que você procura?", listOf(tv.sintonia.app.Ask("busca", "Nome, ator, diretor, gênero ou ano", q)), "Pesquisar", stay = false, close = { phone = false }) { put(it["busca"].orEmpty()); keep() }
    if (PHONE) { PhoneSearch(vm, q, n, norm, busy, popular, hits, tips, voice, { q = it }, ::put, ::keep); return }
    Row(Modifier.fillMaxSize().padding(start = 92.dp, top = 26.dp)) {
        Column(Modifier.width(258.dp)) {
            key(n) { Field("Nome, ator, diretor, gênero ou ano", q, { q = it }, width = 252.dp, hint = "Pesquisar", onDone = { keep() }) }
            Column(Modifier.padding(top = 10.dp).onPreviewKeyEvent { k ->
                val e = k.nativeKeyEvent; val c = e.unicodeChar.toChar()
                // Teclado de verdade ligado na TV: digita direto.
                when { e.keyCode == KeyEvent.KEYCODE_DEL -> { if (e.action == KeyEvent.ACTION_DOWN) put(q.dropLast(1)); true }
                    e.unicodeChar != 0 && (c.isLetterOrDigit() || c == ' ') -> { if (e.action == KeyEvent.ACTION_DOWN) put(q + c); true }
                    else -> false }
            }.focusGroup(), Arrangement.spacedBy(3.dp)) {
                KEYS.chunked(6).forEach { l -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { l.forEach { c -> Focusable("tecla$c", { put(q + c) }, Modifier.size(39.5.dp, 33.dp), first = c == 'a', bg = C.tileSoft) { f -> Box(Modifier.fillMaxSize(), Alignment.Center) { T("$c", 16.sp, if (f) C.ink else C.text, true) } } } } }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    @Composable fun wide(id: String, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, go: () -> Unit) = Focusable(id, go, Modifier.size(82.dp, 33.dp), bg = C.tileSoft) { f -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Ico(icon, 16.dp, if (f) C.ink else C.text); T(label, 11.sp, if (f) C.ink else C.text, true) } }
                    wide("espaco", Icons.Rounded.SpaceBar, "Espaço") { if (q.isNotEmpty() && !q.endsWith(" ")) put("$q ") }; wide("apaga", Icons.Rounded.Backspace, "Apagar") { put(q.dropLast(1)) }; wide("limpa", Icons.Rounded.Close, "Limpar") { put("") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    @Composable fun half(id: String, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, w: androidx.compose.ui.unit.Dp, go: () -> Unit) = Focusable(id, go, Modifier.size(w, 33.dp), bg = C.tileSoft) { f -> Row(Modifier.fillMaxSize(), Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Ico(icon, 16.dp, if (f) C.ink else C.accent); T(label, 12.sp, if (f) C.ink else C.text, true) } }
                    voice?.let { v -> half("falar", Icons.Rounded.Mic, "Falar", 124.5.dp, v) }
                    half("celular", Icons.Rounded.Smartphone, if (voice == null) "Digitar pelo celular" else "Celular", if (voice == null) 252.dp else 124.5.dp) { phone = true }
                }
            }
            Column(Modifier.padding(top = 9.dp).focusGroup()) { tips.forEach { s -> Focusable("dica$s", { put(s) }, Modifier.width(252.dp)) { f -> T(s, 14.sp, if (f) C.ink else C.dim, true, modifier = Modifier.padding(8.dp, 5.dp)) } } }
        }
        val shown = if (norm.length < 2) listOf(Hit("Populares agora", popular)) else hits
        // A cada texto novo a lista de capas volta ao começo.
        val state = key(norm.length < 2) { rememberLazyGridState() }; LaunchedEffect(norm) { state.scrollToItem(0) }
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxSize().focusRestorer().focusGroup(), state, contentPadding = PaddingValues(start = 18.dp, end = 40.dp, top = 2.dp, bottom = 80.dp), horizontalArrangement = Arrangement.spacedBy(11.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            if (norm.length >= 2 && hits.isEmpty()) item(key = "nada", span = { GridItemSpan(maxLineSpan) }) { T(if (busy) "Procurando…" else "Nada encontrado para “$q”. Tente o nome de um ator, um gênero ou um ano.", 16.sp, C.dim, lines = 3, modifier = Modifier.padding(top = 26.dp)) }
            shown.forEach { h ->
                if (h.items.isEmpty() && h.air.isEmpty()) return@forEach
                item(key = "t${h.title}", span = { GridItemSpan(maxLineSpan) }) { T(h.title, 16.sp, bold = true, modifier = Modifier.padding(top = 6.dp)) }
                items(h.items, key = { "${h.title}/${it.key}" }) { i -> Cover(vm, i, h.title) { keep() } }
                items(h.air, key = { (i, p) -> "${h.title}/${i.key}/${p.start}" }) { (i, p) -> Channel(vm, i, h.title, p) { keep() } }
            }
        }
    }
}

/** Quem foi escolhido no elenco e só o que a lista tem com essa pessoa. */
@Composable fun StarScreen(vm: AppVm, s: Screen.Star) {
    /** o que já foi achado fica guardado: voltar de um título não procura de novo */
    val mark = "elenco${s.who.name}/${s.from.key}"; var busy by remember { mutableStateOf(true) }
    @Suppress("UNCHECKED_CAST") val items by produceState(vm.shelves[mark] as? List<Item> ?: listOf(s.from), vm.revision) { val ids = vm.ids()
        for (ask in listOf(false, true)) { val l = vm.repo.starring(ids, s.who.name, s.from, ask).filter(vm::safe); if (l.size >= value.size) value = l }
        vm.shelves[mark] = value; busy = false }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = side(48.dp), top = if (PHONE) 4.dp else 24.dp, bottom = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            PicOrName(s.who.photo, s.who.name.split(' ').mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""), Modifier.size(70.dp).clip(androidx.compose.foundation.shape.CircleShape).background(C.tile), size = 18.sp, at = androidx.compose.ui.BiasAlignment(0f, -.75f))
            Column { T(s.who.name, 26.sp, bold = true); T(if (busy && items.size < 2) "Procurando na sua lista…" else if (items.size < 2) "Na sua lista, só encontrei este título" else "${items.size} títulos na sua lista", 14.sp, C.dim) }
        }
        LazyVerticalGrid(if (PHONE) GridCells.Adaptive(102.dp) else GridCells.Fixed(7), Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(side(48.dp), 10.dp, side(48.dp), 60.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(items, key = { _, i -> i.key }) { n, i -> Cover(vm, i, "", n == 0) {} }
        }
    }
}

@Composable internal fun Cover(vm: AppVm, i: Item, row: String, first: Boolean = false, chosen: () -> Unit) = if (i.kind == Kind.LIVE) Channel(vm, i, row, null, chosen) else
    Focusable("$row${i.key}", { chosen(); vm.open(Screen.Details(i)) }, Modifier.fillMaxWidth().aspectRatio(.68f), first = first, bg = C.tile, ring = true, zoom = 1.06f, onLong = { vm.favor(i) }) {
        PicOrName(i.logo, i.title, Modifier.fillMaxSize()); if (i.kind == Kind.SERIES) Tag("SÉRIE", modifier = Modifier.padding(6.dp)); if (vm.isDone(i)) SeenBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
    }

@Composable internal fun Channel(vm: AppVm, i: Item, row: String, p: Programme?, chosen: () -> Unit) = Focusable("$row${i.key}${p?.start ?: ""}", { chosen(); vm.watch(i) }, Modifier.fillMaxWidth().height(86.dp), shape = Soft, ring = true, zoom = 1.06f, onLong = { vm.favor(i) }) {
    Box(Modifier.fillMaxSize().glass()); PicOrName(i.logo, "", Modifier.align(Alignment.TopCenter).padding(top = 9.dp).size(76.dp, 36.dp), ContentScale.Fit, radio = isRadio(i))
    Column(Modifier.align(Alignment.BottomCenter).padding(7.dp, 7.dp), horizontalAlignment = Alignment.CenterHorizontally) { T(p?.title ?: i.name, 10.sp, bold = true); if (p != null) T(if (p.start <= vm.clock) "No ar" else "${day(p.start, vm.clock)}, ${hour(p.start)}", 9.sp, C.accent, true) }
}
