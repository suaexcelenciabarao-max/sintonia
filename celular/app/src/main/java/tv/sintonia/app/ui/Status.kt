package tv.sintonia.app.ui

import android.app.ActivityManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import tv.sintonia.app.*
import tv.sintonia.app.data.*

/** Um olhar só: internet, provedor e aparelho, e de quem é o problema. */
@Composable fun StatusScreen(vm: AppVm) { val ctx = LocalContext.current; var turn by remember { mutableIntStateOf(0) }
    var checks by remember { mutableStateOf<List<Check>>(emptyList()) }; var end by remember { mutableStateOf<Verdict?>(null) }
    LaunchedEffect(turn) { checks = emptyList(); end = null; val h = vm.repo.health; fun add(c: Check) { checks = checks + c }
        val net = h.net(); add(Check("Internet", net != null, if (net == null) "Sem resposta" else "Respondeu em $net ms"))
        val lists = if (net == null) emptyList() else coroutineScope { vm.repo.dao.sourceList().filter { it.enabled && it.type != SourceType.CUSTOM }.map { s -> async { s to vm.repo.probe(s) } }.awaitAll() }
        lists.forEach { (s, p) -> add(Check(if (s.name.startsWith("Lista", true)) s.name else "Lista ${s.name}", p.ok, (if (p.ok) "O servidor respondeu em ${p.ms} ms" + (if (p.max > 0) " · ${p.active.coerceAtLeast(0)} de ${p.max} telas em uso" else "") else p.why.replaceFirstChar(Char::uppercase)) + (Due.of(s, vm.clock)?.let { " · ${it.text}" } ?: ""))) }
        // Com uma conexão só, testar um canal derrubaria o que está passando.
        val busy = vm.live.channel != null || Recorder.active.isNotEmpty(); val good = lists.firstOrNull { it.second.ok }?.first
        val ch = if (good == null || busy && good.connections in 0..1) null else { var r: Probe? = null; val l = vm.repo.dao.sample(good.id); for (c in l) { val p = vm.repo.probe(c); r = p; if (p.ok) { add(Check("Canais", true, "${c.name} abriu em ${"%.1f".format(java.util.Locale("pt", "BR"), p.ms / 1000f)} s")); break } }
            r?.also { if (!it.ok) add(Check("Canais", false, "Testei ${l.size} e nenhum abriu: ${it.why}")) } }
        if (good != null && ch == null && busy) add(Check("Canais", null, "Pulado: sua lista aceita uma conexão e ela está em uso"))
        val sp = if (net == null) null else h.speed(); if (net != null) add(Check("Velocidade", sp?.let { it >= 8 }, if (sp == null) "Não consegui medir agora" else "$sp mega"))
        val m = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }; val free = ctx.filesDir.usableSpace
        val dev = if (free < 300_000_000) "Restam só ${Recorder.size(free)} de espaço. Apague aplicativos ou gravações que não usa." else if (m.lowMemory) "A memória está quase cheia. Reinicie o aparelho e feche outros aplicativos." else ""
        add(Check("Aparelho", dev.isEmpty(), "${Recorder.size(m.availMem)} de memória e ${Recorder.size(free)} de espaço livres"))
        val old = vm.repo.dao.sourceList().filter { it.enabled && it.type != SourceType.CUSTOM && it.epgAt > 0 }.minOfOrNull { it.epgAt }
        if (old != null) add(Check("Guia de programação", if (System.currentTimeMillis() - old < 3 * 86_400_000L) true else null, "Atualizado ${day(old, vm.clock).lowercase()}, ${hour(old)}"))
        end = Health.judge(net, sp, lists.map { it.first.name to it.second }, ch, dev)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(96.dp), if (PHONE) 4.dp else 28.dp, side(48.dp), 60.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { T("Está tudo funcionando?", 28.sp, bold = true) }
        item { val v = end; val tone = if (v == null) C.dim else if (v.blame == Blame.NONE) Color(0xFF6FCF97) else C.accent
            Row(Modifier.width(800.dp).clip(Soft).background(tone.copy(alpha = .13f)).border(1.dp, tone.copy(alpha = .45f), Soft).padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Ico(when (v?.blame) { null -> Icons.Rounded.HourglassTop; Blame.NONE -> Icons.Rounded.CheckCircle; Blame.NET -> Icons.Rounded.WifiOff; Blame.PROVIDER -> Icons.Rounded.Dns; Blame.DEVICE -> Icons.Rounded.Memory }, 34.dp, tone)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { T(v?.title ?: "Testando…", 20.sp, bold = true); T(v?.text ?: "Leva uns 15 segundos.", 14.sp, C.dim, lines = if (PHONE) 8 else 4) } } }
        item { Btn(if (end == null) "Testando…" else "Testar de novo", Icons.Rounded.Refresh, first = true, id = "testar") { if (end != null) turn++ } }
        item { Column(Modifier.width(800.dp).clip(Soft).background(Color(0xFF151A23)).padding(8.dp)) { checks.chunked(if (PHONE) 1 else 2).forEach { two -> Row(Modifier.fillMaxWidth()) { two.forEach { c -> Row(Modifier.weight(1f).padding(12.dp, 9.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Ico(if (c.ok == true) Icons.Rounded.CheckCircle else if (c.ok == null) Icons.Rounded.RemoveCircleOutline else Icons.Rounded.Error, 22.dp, if (c.ok == true) Color(0xFF6FCF97) else if (c.ok == null) C.dim else Red)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { T(c.name, 15.sp, bold = true); T(c.text, 13.sp, C.dim, lines = 3) } } }; if (!PHONE && two.size == 1) Spacer(Modifier.weight(1f)) } } } }
        item { T("Sintonia ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}", 12.sp, C.dim) }
    }
}
