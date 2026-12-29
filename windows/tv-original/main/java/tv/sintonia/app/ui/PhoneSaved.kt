package tv.sintonia.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.*
import tv.sintonia.app.data.Kind

/** O desenho e o nome do que o toque faz em cada situação. */
internal fun savedIcon(s: Saved?): ImageVector = when (s?.state) { null -> Icons.Rounded.Download; Saved.DONE -> Icons.Rounded.DownloadDone; Saved.PAUSED -> Icons.Rounded.PlayCircleOutline; Saved.FAILED -> Icons.Rounded.ErrorOutline; else -> Icons.Rounded.Downloading }
internal fun savedWord(s: Saved?): String = when (s?.state) { null -> "Baixar"; Saved.DONE -> "Baixado"; Saved.PAUSED -> "Pausado"; Saved.FAILED -> "Parou"; Saved.ON -> if (s.total > 0) "${(s.part * 100).toInt()}%" else if (s.bytes > 0) "Baixando" else "Começando"; else -> "Na fila" }

/** O que fazer com um título baixado, ou baixando. */
@Composable internal fun SavedMenu(vm: AppVm, s: Saved, close: () -> Unit) { val c = LocalContext.current; var sure by remember { mutableStateOf(false) }
    val name = if (vm.parents.covers(s.kind, s.category) && !vm.parents.open) "Título protegido" else s.label
    val veil = vm.hides(s); val art = if (veil) null else Downloads.poster(s).takeIf { it.exists() }?.path ?: s.art
    if (sure) { Menu("Apagar $name?", "Sai do celular e libera ${Recorder.size(s.bytes)}. Na sua lista ele continua.", close, listOf("Apagar do celular" to { Downloads.remove(s.key) }), "Voltar", art); return }
    RiseMenu(name, s.note.ifEmpty { if (s.state == Saved.DONE) "Já dá para assistir sem internet, ${Recorder.size(s.bytes)}" else savedWord(s) }, art, true, close, listOfNotNull(
        if (s.state == Saved.DONE) Act("Assistir") { vm.playSaved(s) } else null, if (s.pending) Act("Pausar") { Downloads.pause(s.key) } else null, if (s.state == Saved.PAUSED || s.state == Saved.FAILED) Act("Continuar") { Downloads.resume(c, s.key) } else null,
        Act("Apagar do celular", stay = true) { sure = true }), "Voltar") }

/** Sem internet agora? Confere de tempos em tempos, só com a tela aberta. */
@Composable internal fun rememberOffline(): Boolean { val c = LocalContext.current; val on by produceState(Downloads.offline(c)) { while (true) { value = Downloads.offline(c); delay(3_000) } }; return on }

/** Tudo o que foi baixado: funciona inteira sem internet. */
@Composable internal fun PhoneSaved(vm: AppVm) { val c = LocalContext.current; val all = vm.saved; var ask by remember { mutableStateOf<String?>(null) }
    ask?.let { k -> val s = all.firstOrNull { it.key == k }; if (s == null) ask = null else SavedMenu(vm, s) { ask = null } }
    val why by produceState("", Downloads.wifiOnly) { while (true) { value = Downloads.hurdle(c); delay(2_000) } }
    val free = remember(all.size, all.count { it.state == Saved.DONE }) { Downloads.free(c) }
    // Cada série com os episódios em ordem; o que chegou por último vem na frente.
    val groups = remember(all) { all.groupBy { "${it.sourceId}/${it.kind}/${it.rid}" }.values.sortedByDescending { l -> l.maxOf { it.at } }.map { l -> l.sortedWith(compareBy({ if (it.season == 0) Int.MAX_VALUE else it.season }, { it.number })) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 2.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "\u0000alto") { Column(Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) { T("Baixados", 23.sp, bold = true)
            T(if (all.isEmpty()) "Nada por aqui ainda. Abra um filme ou uma série e toque em Baixar: depois dá para assistir sem internet, no avião ou na estrada." else "Ocupam ${Recorder.size(all.sumOf { it.bytes })}. O celular ainda tem ${Recorder.size(free)} livres.", 13.sp, C.dim, lines = 4)
            if (!vm.kids) { val on = Downloads.wifiOnly; Focusable("sowifi", { Downloads.onlyWifi(c, !on) }, Modifier.fillMaxWidth(), bg = C.tileSoft) { Row(Modifier.padding(14.dp, 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Wifi, 22.dp)
                Column(Modifier.weight(1f)) { T("Baixar só no Wi-Fi", 15.sp, bold = true); T(if (on) "Não gasta a internet do celular" else "Também usa os dados móveis", 12.sp, C.dim) }; T(if (on) "Sim" else "Não", 14.sp, if (on) C.accent else C.dim, true) } } } } }
        groups.forEach { g -> if (g[0].kind == Kind.SERIES) item(key = "g${g[0].key}") { T(if (vm.hides(g[0])) "Título protegido" else g[0].title, 17.sp, bold = true, modifier = Modifier.padding(top = 8.dp)) }
            items(g, key = { it.key }) { s -> val veil = vm.hides(s)
                Focusable("b${s.key}", { when { s.state == Saved.DONE -> vm.playSaved(s); vm.kids -> { }; s.pending -> Downloads.pause(s.key); else -> Downloads.resume(c, s.key) } }, Modifier.fillMaxWidth(), bg = C.tileSoft, onLong = if (vm.kids) null else ({ ask = s.key })) { Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 9.dp, bottom = 9.dp, end = 2.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Box(Modifier.size(50.dp, 72.dp).clip(Round).background(C.tile)) { if (!veil) Pic(Downloads.poster(s).takeIf { it.exists() }?.path ?: s.art, Modifier.fillMaxSize()); if (s.state == Saved.DONE) Box(Modifier.align(Alignment.Center).size(28.dp).clip(Pill).background(Color(0xB30B0D12)), Alignment.Center) { Ico(Icons.Rounded.PlayArrow, 20.dp) } else if (s.pending) Box(Modifier.align(Alignment.Center).size(38.dp).clip(Pill).background(Color(0xB30B0D12)), Alignment.Center) { SavedMark(s, 28.dp) } }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { T(if (veil) "Toque e digite o PIN" else if (s.kind == Kind.SERIES) "${s.code} · ${s.name}" else s.title, 15.sp, bold = true, lines = 2)
                        T(when (s.state) { Saved.DONE -> Recorder.size(s.bytes); Saved.ON -> (if (s.total > 0) "${savedWord(s)}, ${Recorder.size(s.bytes)} de ${Recorder.size(s.total)}" else if (s.bytes > 0) "Baixando, ${Recorder.size(s.bytes)}" else "Começando") + pace(s, Downloads.speed).let { if (it.isEmpty()) "" else "\n$it" }; Saved.PAUSED -> "Pausado" + if (s.total > 0) " em ${(s.part * 100).toInt()}%. Toque para continuar" else ". Toque para continuar"
                            Saved.FAILED -> s.note.ifEmpty { "Parou. Toque para continuar" }; else -> why.ifEmpty { s.note.ifEmpty { "Na fila" } } }, 12.sp, C.dim, lines = 2)
                        if (s.state == Saved.ON || s.state != Saved.DONE && s.total > 0) FlowBar(s, Modifier.fillMaxWidth()) }
                    if (!vm.kids) { if (s.state != Saved.DONE) Ico(if (s.pending) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 24.dp); Dot("Opções de ${if (veil) "título protegido" else s.label}", Icons.Rounded.MoreVert, 42.dp) { ask = s.key } } } } } }
    }
}

/** Sem internet, o caminho para o que ainda dá para assistir fica logo acima do menu. */
@Composable internal fun OfflineStrip(vm: AppVm) { if (!rememberOffline() || vm.saved.none { it.state == Saved.DONE }) return
    Focusable("semnet", { vm.open(Screen.Saved) }, Modifier.padding(8.dp, 5.dp).fillMaxWidth(), shape = Soft, bg = Color(0xFF222937)) { Row(Modifier.fillMaxWidth().padding(14.dp, 11.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.CloudOff, 21.dp, C.accent); T("Sem internet", 14.sp, bold = true, modifier = Modifier.weight(1f)); T("Ver baixados", 14.sp, C.accent, true) } } }
