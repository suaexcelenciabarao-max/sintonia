@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

// Categorias que não vêm da lista começam com um caractere que nenhum provedor usa.
internal const val FEATURED = "\u0000destaques"
internal const val FAVORITES = "\u0000favoritos"
internal const val RECENT = "\u0000recentes"
private const val GROUP = "\u0000grupo"
/** o grupo desta linha; 0 para as outras */ internal fun groupOf(c: String) = c.removePrefix(GROUP).toLongOrNull()?.takeIf { c.startsWith(GROUP) } ?: 0L
internal fun virtual(c: String) = c.startsWith("\u0000")
/** Uma linha da coluna de categorias. [n]: quantos canais tem; 0 não mostra número. */
data class Shortcut(val key: String, val label: String, val n: Int = 0)

/** Favoritos, os grupos da pessoa e os vistos há pouco: vêm antes das categorias da lista. */
suspend fun shortcuts(vm: AppVm, ids: List<Long>): List<Shortcut> { val d = vm.repo.dao; val n = d.groupCounts(ids).filter { it.kind == Kind.LIVE }.associate { it.grp to it.n }
    val all = d.favorites(ids, Kind.LIVE).size; val past = vm.repo.seen(ids, Kind.LIVE).size
    return listOfNotNull(Shortcut(FAVORITES, "Favoritos", all).takeIf { all > 0 }) + d.groups().filter { (n[it.id] ?: 0) > 0 }.map { Shortcut(GROUP + it.id, it.name, n[it.id] ?: 0) } + listOfNotNull(Shortcut(RECENT, "Vistos há pouco", past).takeIf { past > 0 }) }
suspend fun channelsOf(vm: AppVm, ids: List<Long>, key: String, max: Int = 2000): List<Item> { val d = vm.repo.dao
    return when { key == FEATURED -> emptyList(); key == FAVORITES -> d.favorites(ids, Kind.LIVE); key == RECENT -> vm.repo.seen(ids, Kind.LIVE).map { it.first }.distinctBy { it.id }; key.startsWith(GROUP) -> d.favorites(ids, Kind.LIVE, key.removePrefix(GROUP).toLongOrNull() ?: -1); else -> d.byCategory(ids, Kind.LIVE, key, max) } }

@Composable private fun Sheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Dialog(close) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Column(Modifier.width(440.dp).panel(Soft).padding(22.dp), Arrangement.spacedBy(7.dp), content = content) } }
@Composable private fun Pick(id: String, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, first: Boolean = false, hot: Boolean = false, note: String = "", go: () -> Unit) = Focusable(id, go, Modifier.fillMaxWidth(), first = first, bg = C.tileSoft) { f ->
    Row(Modifier.fillMaxWidth().padding(13.dp, 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(icon, 19.dp, if (f) C.ink else if (hot) C.accent else C.text); T(label, 15.sp, if (f) C.ink else C.text, true, modifier = Modifier.weight(1f)); if (note.isNotEmpty()) T(note, 12.sp, if (f) C.ink else C.dim) } }

/** Segurar OK num canal, filme ou série: favoritar e escolher os grupos, sem sair da tela. */
@Composable fun FavMenu(vm: AppVm, i: Item) { var naming by remember { mutableStateOf(false) }; val close = { vm.favAsk = null }
    if (naming) { NameDialog("Novo grupo", "Um nome para achar rápido: Futebol, Notícias da manhã, Domingo…", "", "Criar grupo", { naming = false }) { vm.newGroup(it, i); close() }; return }
    val state by produceState<Pair<List<FavGroup>, Set<Long>>?>(null, vm.revision) { value = vm.repo.dao.groups() to vm.repo.dao.groupsOf(i.sourceId, i.kind, i.rid).toSet() }
    val (groups, on) = state ?: return; val fav = 0L in on
    if (PHONE) { Rise(close) { val live = i.kind == Kind.LIVE; RiseHead(if (live) i.name else i.title, "Favoritos e grupos", i.logo, !live)
        Block { RiseRow("favsim", if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Tirar dos favoritos" else "Adicionar aos favoritos", hot = fav) { vm.toggleFavorite(i); close() } }
        T("Grupos", 13.sp, C.dim, true, modifier = Modifier.padding(start = 6.dp, top = 2.dp))
        Block { groups.forEach { g -> val inside = g.id in on; RiseRow("favg${g.id}", Icons.Rounded.Folder, g.name, hot = inside, tick = inside) { vm.setGroup(g.id, i, !inside) } }; RiseRow("favnovo", Icons.Rounded.Add, "Novo grupo") { naming = true } }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), Arrangement.spacedBy(10.dp)) { listOf("Organizar" to { close(); vm.open(Screen.Organize()) }, "Pronto" to close).forEachIndexed { n, (l, go) -> Focusable("favfim$n", go, Modifier.weight(1f), shape = Pill, bg = if (n == 1) C.accent else C.tile) { Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) { T(l, 15.sp, if (n == 1) C.ink else C.text, true) } } } }
    }; return }
    Sheet(close) {
        T(if (i.kind == Kind.LIVE) i.name else i.title, 20.sp, bold = true, lines = 2)
        Pick("favsim", if (fav) "Tirar dos favoritos" else "Adicionar aos favoritos", if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, true, fav) { vm.toggleFavorite(i); close() }
        T("Grupos", 13.sp, C.dim, true, modifier = Modifier.padding(top = 6.dp))
        LazyColumn(Modifier.heightIn(max = 210.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(groups, key = { it.id }) { g -> val inside = g.id in on; Pick("favg${g.id}", g.name, if (inside) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, hot = inside) { vm.setGroup(g.id, i, !inside) } }
            item(key = "novo") { Pick("favnovo", "Novo grupo", Icons.Rounded.Add) { naming = true } }
        }
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(9.dp)) { Btn("Pronto", id = "favok", onClick = close); Btn("Organizar", id = "favorg") { close(); vm.open(Screen.Organize()) } }
    }
}

@Composable internal fun NameDialog(title: String, note: String, start: String, ok: String, close: () -> Unit, done: (String) -> Unit) = Sheet(close) { var name by remember { mutableStateOf(start) }; val go = { done(name) }
    T(title, 20.sp, bold = true); T(note, 13.sp, C.dim, lines = 2); Field("Nome", name, { name = it.take(24) }, first = true, width = 396.dp, onDone = go)
    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(9.dp)) { Btn(ok, primary = true, id = "nomeok", onClick = go); Btn("Voltar", id = "nomevolta", onClick = close) } }

private val KINDS = listOf("Canais" to Kind.LIVE, "Filmes" to Kind.MOVIE, "Séries" to Kind.SERIES)

/** Arrumar favoritos: grupos à esquerda, o que há dentro à direita. OK pega um item, as setas o levam, OK solta. */
@Composable fun OrganizeScreen(vm: AppVm, start: Long) {
    val groups by produceState<List<FavGroup>?>(null, vm.revision) { value = vm.repo.dao.groups() }
    val counts by produceState<List<GroupCount>>(emptyList(), vm.revision) { value = vm.repo.dao.groupCounts(vm.ids()) }
    var at by androidx.compose.runtime.saveable.rememberSaveable { mutableLongStateOf(start) }; var kind by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(Kind.LIVE) }
    var list by remember { mutableStateOf<List<Item>>(emptyList()) }; var shown by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    var held by remember { mutableStateOf<String?>(null) }; var before by remember { mutableStateOf<List<Item>>(emptyList()) }
    var naming by remember { mutableStateOf<FavGroup?>(null) }; var asking by remember { mutableStateOf<Item?>(null) }; var sure by remember { mutableStateOf(false) }
    val rows = rememberLazyListState(); val work = rememberCoroutineScope(); val here = remember { FocusRequester() }; val mem = LocalFocusMemory.current
    LaunchedEffect(at, kind, vm.revision) { if (held != null) return@LaunchedEffect; list = vm.repo.dao.favorites(vm.ids(), kind, at); shown = at to kind }
    LaunchedEffect(groups) { if (at != 0L && groups?.none { it.id == at } == true) at = 0 }
    val group = groups.orEmpty().firstOrNull { it.id == at }
    fun put(l: List<Item>) { list = l; vm.arrange(at, kind, l) }
    fun shift(by: Int) { val n = list.indexOfFirst { it.key == held }; val to = n + by; if (n < 0 || to !in list.indices) return; list = list.toMutableList().apply { add(to, removeAt(n)) }; work.launch { rows.scrollToItem((to - 1).coerceAtLeast(0)) } }
    BackHandler(held != null) { list = before; held = null }
    naming?.let { g -> NameDialog(if (g.id == 0L) "Novo grupo" else "Mudar o nome", word("Aparece em Canais de TV e em Minha lista.", "Aparece em Canais e em Minha lista."), g.name, "Salvar", { naming = null }) { n -> naming = null; if (g.id == 0L) vm.newGroup(n) { at = it } else vm.renameGroup(g, n) } }
    asking?.let { i -> fun near() { val n = list.indexOfFirst { it.key == i.key }; mem.last = (list.getOrNull(n + 1) ?: list.getOrNull(n - 1))?.let { "org${it.key}" } ?: "orgg$at"; mem.pending = true }
        Menu(if (i.kind == Kind.LIVE) i.name else i.title, group?.name ?: "Favoritos", { asking = null }, listOf<Pair<String, () -> Unit>>("Levar para o começo" to { put(listOf(i) + (list - i)) }, "Levar para o fim" to { put(list - i + i) }, "Escolher os grupos" to { vm.favAsk = i },
            (if (at == 0L) "Tirar dos favoritos" else "Tirar deste grupo") to { near(); if (at == 0L) { vm.toggleFavorite(i); Unit } else { vm.setGroup(at, i, false); Unit } })) }
    if (PHONE) { PhoneOrganize(vm, groups.orEmpty(), counts, at, kind, group, list, shown == at to kind, { at = it }, { kind = it }, { naming = it }, { asking = it }, ::put); return }
    Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 30.dp)) {
        Column(Modifier.width(236.dp)) {
            T("Favoritos", 26.sp, bold = true, modifier = Modifier.padding(start = 10.dp, bottom = 12.dp))
            LazyColumn(Modifier.focusProperties { onEnter = { runCatching { here.requestFocus() } } }.focusGroup(), contentPadding = PaddingValues(bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(listOf(FavGroup(0, "Todos os favoritos")) + groups.orEmpty(), key = { it.id }) { g -> val on = g.id == at
                    Focusable("orgg${g.id}", { at = g.id }, Modifier.width(224.dp).then(if (on) Modifier.focusRequester(here) else Modifier), first = g.id == start, bg = if (on) C.tile else Color.Transparent, onFocus = { at = g.id; sure = false }) { f ->
                        Row(Modifier.fillMaxWidth().padding(12.dp, 9.dp), Arrangement.spacedBy(8.dp)) { T(g.name, 15.sp, if (f) C.ink else if (on) C.text else C.dim, true, modifier = Modifier.weight(1f)); T("${counts.filter { it.grp == g.id }.sumOf { it.n }}", 13.sp, if (f) C.ink else C.dim) } } }
                item(key = "novo") { Focusable("orgnovo", { naming = FavGroup(0, "") }, Modifier.width(224.dp)) { f -> Row(Modifier.padding(12.dp, 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Add, 18.dp, if (f) C.ink else C.accent); T("Novo grupo", 15.sp, if (f) C.ink else C.text, true) } } }
            }
        }
        Column(Modifier.weight(1f).padding(start = 22.dp, end = 48.dp)) {
            LazyRow(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KINDS.forEach { (n, k) -> item(key = n) { Btn("$n  ${counts.firstOrNull { it.grp == at && it.kind == k }?.n ?: 0}", primary = k == kind, id = "orgk$k") { kind = k } } }
                item(key = "add") { Btn(if (kind == Kind.LIVE) "Escolher canais" else if (kind == Kind.MOVIE) "Escolher filmes" else "Escolher séries", Icons.Rounded.Checklist, id = "orgadd") { vm.open(Screen.Fill(at, kind)) } }
                if (list.size > 1) { item(key = "az") { Btn("De A a Z", Icons.Rounded.SortByAlpha, id = "orgaz") { put(list.sortedBy { if (it.kind == Kind.LIVE) Titles.norm(it.name) else it.norm }) } }
                    item(key = "novos") { Btn("Mais novos primeiro", id = "orgnovos") { vm.arrange(at, kind, emptyList()) } } }
                if (group != null) { item(key = "nome") { Btn("Mudar o nome", Icons.Rounded.Edit, id = "orgnome") { naming = group } }
                    item(key = "sobe") { Btn("Subir grupo", Icons.Rounded.KeyboardArrowUp, id = "orgsobe") { vm.moveGroup(group, -1) } }; item(key = "desce") { Btn("Descer grupo", Icons.Rounded.KeyboardArrowDown, id = "orgdesce") { vm.moveGroup(group, 1) } }
                    item(key = "apaga") { Btn(if (sure) "Aperte de novo para apagar" else "Apagar grupo", Icons.Rounded.Delete, id = "orgapaga") { if (sure) { sure = false; mem.last = "orgg0"; at = 0; mem.pending = true; vm.dropGroup(group) } else sure = true } } }
            }
            T(if (held != null) "Suba ou desça com as setas. OK solta no lugar, Voltar desfaz." else if (list.isEmpty()) "" else "OK pega para mudar de lugar. Segure OK para mais opções.", 13.sp, if (held != null) C.accent else C.dim, held != null, modifier = Modifier.padding(4.dp, 11.dp))
            if (shown == at to kind && list.isEmpty()) T(if (at == 0L) "Nada aqui ainda. Segure OK em um canal, filme ou série para favoritar, ou use o botão Escolher." else "Este grupo ainda não tem nada deste tipo. Use o botão Escolher.", 15.sp, C.dim, lines = 3)
            CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(58.dp)) { LazyColumn(Modifier.fillMaxSize().onPreviewKeyEvent { k -> val e = k.nativeKeyEvent
                if (held == null || e.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) false else { if (e.action == KeyEvent.ACTION_DOWN) { if (e.keyCode == KeyEvent.KEYCODE_DPAD_UP) shift(-1) else if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) shift(1) }; true } }.focusRestorer().focusGroup(), rows, contentPadding = PaddingValues(bottom = 200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(list, key = { _, i -> i.key }) { n, i -> val up = held == i.key
                    Focusable("org${i.key}", { if (up) { held = null; put(list) } else { before = list; held = i.key } }, Modifier.fillMaxWidth(), bg = if (up) C.accent else C.tileSoft, focusBg = if (up) C.accent else C.text, onLong = { if (!up) asking = i }) { f -> val ink = if (f || up) C.ink else C.text
                        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { T("${n + 1}", 14.sp, ink, true, modifier = Modifier.width(26.dp))
                            Box(Modifier.size(if (kind == Kind.LIVE) 62.dp else 30.dp, 42.dp).clip(Round).background(Color(0xFF232A37))) { PicOrName(i.logo, "", Modifier.fillMaxSize(), if (kind == Kind.LIVE) ContentScale.Fit else ContentScale.Crop, if (kind == Kind.LIVE) 5.dp else 0.dp) }
                            Column(Modifier.weight(1f)) { T(if (kind == Kind.LIVE) i.name else i.title, 15.sp, ink, true); T(i.category, 11.sp, ink.copy(alpha = .7f)) }
                            if (up) Ico(Icons.Rounded.SwapVert, 22.dp, ink) } } }
            } }
        }
    }
}

/** Marcar de uma vez o que entra: categorias à esquerda, tudo o que elas têm à direita. */
@Composable fun FillScreen(vm: AppVm, s: Screen.Fill) {
    val name by produceState("Favoritos") { value = vm.repo.dao.groups().firstOrNull { it.id == s.group }?.name ?: "Favoritos" }
    val cats by produceState<List<CategoryCount>>(emptyList()) { value = vm.repo.dao.categories(vm.ids(), s.kind) }
    var cat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }; val now = cat ?: cats.firstOrNull()?.category
    val list by produceState<Pair<String, List<Item>>?>(null, now) { value = null; now?.let { kotlinx.coroutines.delay(120); value = it to vm.repo.dao.byCategory(vm.ids(), s.kind, it, 2000) } }
    val on by produceState<Set<String>>(emptySet(), vm.revision) { value = vm.repo.dao.favoriteRows(s.group, s.kind).mapTo(HashSet()) { "${it.sourceId}.${it.kind}.${it.rid}" } }
    val here = remember { FocusRequester() }
    if (PHONE) { PhoneFill(vm, s, name, cats, now, list?.second.orEmpty(), on) { cat = it }; return }
    Column(Modifier.fillMaxSize().padding(start = 48.dp, top = 28.dp)) {
        Row(Modifier.padding(start = 10.dp, bottom = 12.dp), Arrangement.spacedBy(14.dp), Alignment.Bottom) { T("O que entra em $name", 25.sp, bold = true); T(if (on.size == 1) "1 escolhido" else "${on.size} escolhidos", 15.sp, C.accent, true, modifier = Modifier.padding(bottom = 3.dp)) }
        Row(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(38.dp)) { LazyColumn(Modifier.width(236.dp).focusProperties { onEnter = { runCatching { here.requestFocus() } } }.focusGroup(), contentPadding = PaddingValues(bottom = 200.dp)) {
                items(cats, key = { it.category }) { c -> val sel = c.category == now; Focusable("fc${c.category}", { cat = c.category }, Modifier.width(224.dp).then(if (sel) Modifier.focusRequester(here) else Modifier), first = sel, bg = if (sel) C.tile else Color.Transparent, onFocus = { cat = c.category }) { f ->
                    Row(Modifier.fillMaxWidth().padding(12.dp, 9.dp), Arrangement.spacedBy(8.dp)) { T(c.category, 15.sp, if (f) C.ink else if (sel) C.text else C.dim, true, modifier = Modifier.weight(1f)); T("${c.n}", 13.sp, if (f) C.ink else C.dim) } } } } }
            val l = list?.takeIf { it.first == now }?.second.orEmpty(); val all = l.isNotEmpty() && l.all { it.key in on }
            CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(58.dp)) { key(now) { LazyColumn(Modifier.weight(1f).padding(start = 18.dp, end = 48.dp).focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (l.isNotEmpty()) item(key = "todos") { Line("ftodos", if (all) "Desmarcar todos desta categoria" else "Marcar todos desta categoria", "${l.count { it.key in on }} de ${l.size}") { vm.setAll(s.group, l, !all) } }
                items(l, key = { it.key }) { i -> val inside = i.key in on; Focusable("f${i.key}", { vm.setGroup(s.group, i, !inside) }, Modifier.widthIn(max = 660.dp).fillMaxWidth(), bg = C.tileSoft) { f -> val ink = if (f) C.ink else C.text
                    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Ico(if (inside) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, 22.dp, if (inside && !f) C.accent else ink); T(if (s.kind == Kind.LIVE) i.name else i.title, 15.sp, ink, true, modifier = Modifier.weight(1f)); Pic(i.logo, Modifier.size(56.dp, 34.dp), ContentScale.Fit) } } }
            } } }
        }
    }
}
