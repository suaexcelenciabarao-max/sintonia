package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.data.*

/** Teclado de números; os números do controle também servem. */
@Composable private fun Pad(title: String, note: String, bad: Boolean, extra: Pair<String, () -> Unit>?, done: (String) -> Unit) { var pin by remember(title) { mutableStateOf("") }
    fun put(d: Int) { if (pin.length < 4) { pin += d; if (pin.length == 4) { val p = pin; pin = ""; done(p) } } }
    Column(Modifier.width(380.dp).panel(Soft).padding(24.dp).onPreviewKeyEvent { k -> val e = k.nativeKeyEvent; val d = if (e.keyCode in 7..16) e.keyCode - 7 else if (e.keyCode in 144..153) e.keyCode - 144 else -1; if (d >= 0 && e.action == android.view.KeyEvent.ACTION_DOWN && e.repeatCount == 0) put(d); d >= 0 }, Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Logo(34.dp, alive = true); T(title, 21.sp, bold = true) }; T(note, 13.sp, if (bad) C.accent else C.dim, bad, 3)
        Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(12.dp)) { repeat(4) { n -> Box(Modifier.size(20.dp).clip(Pill).background(if (n < pin.length) C.accent else Color.Transparent).border(2.dp, if (n < pin.length) C.accent else C.dim, Pill)) } }
        @Composable fun num(id: String, label: String, first: Boolean = false, go: () -> Unit) = Focusable(id, go, Modifier.size(84.dp, 46.dp), first = first, bg = C.tile) { f -> T(label, 20.sp, if (f) C.ink else C.text, true, modifier = Modifier.align(Alignment.Center)) }
        (0..2).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { (1..3).forEach { c -> val d = r * 3 + c; num("pin$d", "$d", d == 5) { put(d) } } } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Spacer(Modifier.width(84.dp)); num("pin0", "0") { put(0) }; num("pinx", "⌫") { pin = pin.dropLast(1) } }
        extra?.let { Btn(it.first, id = "pinextra", onClick = it.second) }
    } }

@Composable fun PinDialog(vm: AppVm, go: () -> Unit) = Dialog({ vm.pinFor = null }) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    var bad by remember { mutableStateOf(false) }; var lost by remember { mutableStateOf(false) }; var wait by remember { mutableIntStateOf(vm.parents.blocked) }; LaunchedEffect(bad, wait) { if (wait > 0) { delay(1_000); wait = vm.parents.blocked } }
    if (lost) Lost(vm, { lost = false }) { vm.pinFor = null; go() }
    else Pad("Digite o PIN", if (wait > 0) "Muitas tentativas. Espere $wait s" else if (bad) "PIN errado. Tente de novo" else "Protegido pelo controle dos pais", bad || wait > 0, "Esqueci o PIN" to { lost = true }) { p -> if (vm.parents.check(p)) { vm.pinFor = null; go() } else { bad = true; wait = vm.parents.blocked } }
} }

/** Quem tem a senha da lista é quem manda nela: serve para tirar o PIN esquecido. */
@Composable private fun Lost(vm: AppVm, back: () -> Unit, done: () -> Unit) { var pass by remember { mutableStateOf("") }; var note by remember { mutableStateOf("Digite a senha da sua lista, a que o provedor enviou. O PIN será removido.") }; val work = rememberCoroutineScope()
    val go = { work.launch { when (vm.repo.knows(pass)) { true -> { vm.parents.off(); vm.message = "PIN removido. Crie outro em Configurações."; done() }; false -> note = "Não é essa a senha da lista."; null -> note = "Suas listas não têm senha. Para tirar o PIN, limpe os dados do Sintonia nas configurações ${word("da TV", "do celular")}; a lista terá de ser adicionada de novo." } }; Unit }
    CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Column(Modifier.width(480.dp).panel(Soft).padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Logo(34.dp, alive = true); T("Esqueci o PIN", 21.sp, bold = true) }; T(note, 14.sp, C.dim, lines = 4); Field("Senha da lista", pass, { pass = it }, first = true, secret = true, width = 420.dp, onDone = go)
        Buttons(Modifier) { Btn("Remover o PIN", primary = true, id = "lostgo", onClick = go); Btn("Voltar", id = "lostback", onClick = back) } } } }

/** Escolher um PIN e repetir para conferir. */
@Composable fun NewPin(vm: AppVm, close: () -> Unit, done: () -> Unit) { var step by remember { mutableIntStateOf(1) }; var one by remember { mutableStateOf("") }; var differ by remember { mutableStateOf(false) }
    Dialog(close) { CompositionLocalProvider(LocalFocusMemory provides remember(step) { FocusMemory() }) { Pad(if (step == 1) "Escolha um PIN" else "Repita o PIN", if (differ) "Os dois não são iguais. Comece de novo" else if (step == 1) "Quatro números" else "Só para conferir", differ, null) { v ->
        if (step == 1) { one = v; differ = false; step = 2 } else if (v == one) { vm.parents.set(v); vm.message = "PIN salvo."; done() } else { differ = true; step = 1 } } } } }

@Composable fun ParentsScreen(vm: AppVm) { val p = vm.parents
    var making by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }; var kind by remember { mutableIntStateOf(Kind.LIVE) }
    val cats by produceState<List<CategoryCount>>(emptyList(), vm.revision, kind) { value = vm.repo.dao.categories(vm.ids(), kind) }
    if (making) NewPin(vm, { making = false }) { making = false }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(96.dp), if (PHONE) 4.dp else 28.dp, side(48.dp), 60.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item { T("Controle dos pais", 28.sp, bold = true) }
        item { T(if (p.on) "Categorias adultas sempre pedem o PIN. Depois de digitado, ele vale por uma hora ou até sair do app." else "Com um PIN, conteúdo adulto e o que você escolher só abrem para quem souber os números.", 14.sp, C.dim, lines = 3) }
        item { Line("pin", if (p.on) "Trocar o PIN" else "Criar PIN", if (p.on) "Ligado" else "Desligado", first = true) { making = true } }
        if (p.on) {
            item { Line("pinconf", "Pedir o PIN em Configurações", if (p.settings) "Sim" else "Não") { p.guardSettings(!p.settings) } }
            item { Line("pinoff", if (sure) word("Aperte de novo para desligar", "Toque de novo para desligar") else "Desligar o controle dos pais", if (vm.people.any { it.kids }) "O perfil infantil fica sem trava" else "Tudo volta a abrir sem PIN") { if (sure) { p.off(); sure = false } else sure = true } }
            item { T("Categorias protegidas", 20.sp, bold = true, modifier = Modifier.padding(top = 14.dp)) }
            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf("Canais" to Kind.LIVE, "Filmes" to Kind.MOVIE, "Séries" to Kind.SERIES).forEach { (n, k) -> Btn(n, primary = k == kind, id = "pk$k") { kind = k } } } }
            items(cats, key = { "$kind${it.category}" }) { c -> val adult = Highlights.isAdult(c.category); Line("pc${c.category}", c.category, if (adult) "Sempre protegida" else if (p.covers(kind, c.category)) "Protegida" else "Livre") { if (!adult) p.toggle(kind, c.category) } }
        }
    }
}
