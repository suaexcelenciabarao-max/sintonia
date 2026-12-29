package tv.sintonia.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.cast.Caster
import tv.sintonia.app.cast.Tv

/** O ícone de sempre: a telinha com as ondas. Cheio e laranja quando já está passando na TV. */
@Composable internal fun CastDot(vm: AppVm, size: Dp = 44.dp) { if (!vm.kids) Dot(if (Caster.on) "Passando na TV" else "Jogar para a TV", if (Caster.on) Icons.Rounded.CastConnected else Icons.Rounded.Cast, size, 23.dp, if (Caster.on) C.accent else C.text) { castTap() } }
internal fun castTap() { if (Caster.on && Caster.state != Caster.State.LINKING) Caster.panel = true else Caster.asking = true }

private fun how(): String = when (Caster.state) { Caster.State.LINKING -> "Conectando a ${Caster.tv?.name}"; Caster.State.READY -> "Conectado a ${Caster.tv?.name}"; Caster.State.LOADING -> "Sintonizando em ${Caster.tv?.name}…"; Caster.State.PAUSED -> "Pausado em ${Caster.tv?.name}"; Caster.State.FAILED -> "Sinal perdido em ${Caster.tv?.name}"; else -> "Passando em ${Caster.tv?.name}" }

@Composable internal fun CastSheets(vm: AppVm) { val ctx = LocalContext.current
    if (Caster.asking) { LaunchedEffect(Unit) { Caster.look(ctx) }; Rise({ Caster.rest(); Caster.asking = false }) { Pick(vm) } }
    if (Caster.panel && Caster.on) Rise({ Caster.panel = false }) { Remote(vm) } }

@Composable private fun ColumnScope.Pick(vm: AppVm) { val ctx = LocalContext.current; val last = remember { vm.lastTv }; val linking = Caster.state == Caster.State.LINKING
    RiseHead("Jogar para a TV", if (!Caster.home) "Ligue o Wi-Fi do celular. Ele e a TV precisam estar na mesma rede." else "O vídeo passa na TV e o celular vira o controle.")
    // A última TV usada fica à mão antes mesmo de a busca terminar.
    val list = Caster.found.toList().let { l -> if (last != null && Caster.home && l.none { it.host == last.host }) listOf(last) + l else l }
    if (list.isNotEmpty()) Block { list.forEach { t: Tv -> val me = linking && Caster.tv?.host == t.host; RiseRow("tv${t.host}:${t.port}", Icons.Rounded.Tv, t.name, if (me) "Conectando…" else t.model.takeIf { it != t.name }.orEmpty().take(18), hot = me) { if (!linking) Caster.pick(vm, t) } } }
    if (Caster.looking && !linking) Box(Modifier.fillMaxWidth().padding(vertical = if (list.isEmpty()) 18.dp else 4.dp), Alignment.Center) { if (list.isEmpty()) Tuning("PROCURANDO TVS") else T("Procurando mais TVs…", 13.sp, C.dim) }
    if (!Caster.looking && !linking) { if (list.isEmpty() && Caster.home) T("Não achei nenhuma TV. Confira se ela está ligada e no mesmo Wi-Fi do celular. Funciona com Chromecast, Google TV, Android TV e muitas Samsung e LG.", 14.sp, C.dim, lines = 6, modifier = Modifier.padding(horizontal = 4.dp))
        Btn("Procurar de novo", Icons.Rounded.Refresh, primary = list.isEmpty()) { Caster.look(ctx) } } }

@Composable private fun ColumnScope.Remote(vm: AppVm) { val s = Caster.play; val c = Caster.live; val st = Caster.state; var drag by remember { mutableStateOf<Long?>(null) }
    RiseHead(Caster.title.ifEmpty { "Tudo pronto" }, if (st == Caster.State.READY) "Conectado a ${Caster.tv?.name}. Escolha um canal, filme ou série e ele abre na TV." else how(), if (c != null) c.logo else s?.let { p -> vm.cachedMeta(p.item)?.poster ?: p.item.logo }, c == null)
    if (st == Caster.State.LOADING) Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) { Tuning(size = 44.dp) }
    else if (st == Caster.State.FAILED) { T(if (c != null) "O canal não abriu na TV. Pode estar fora do ar, ou vir em um formato que ela não aceita." else "A TV não conseguiu abrir este vídeo. Pode ser o formato dele, que ela não aceita.", 14.sp, C.dim, lines = 4, modifier = Modifier.padding(horizontal = 4.dp)); Btn("Tentar de novo", Icons.Rounded.Refresh, primary = true) { Caster.again() } }
    else if (Caster.busy) { val on = st == Caster.State.PLAYING
        if (s != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { T(clock(drag ?: Caster.pos), 12.sp, bold = true); SeekBar(Caster.pos, Caster.length, Modifier.weight(1f), { drag = it }) { Caster.seekTo(it); drag = null }; T(if (Caster.length > 0) clock(Caster.length) else "", 12.sp) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (c != null) Dot("Canal anterior", Icons.Rounded.SkipPrevious, 50.dp, 32.dp) { Caster.step(-1) } else Dot("Voltar 10 segundos", Icons.Rounded.Replay10, 50.dp, 32.dp) { Caster.jump(-10_000) }
            Dot(if (on) "Pausar" else "Continuar", if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 62.dp, 38.dp, C.ink, C.accent) { Caster.toggle() }
            if (c != null) Dot("Próximo canal", Icons.Rounded.SkipNext, 50.dp, 32.dp) { Caster.step(1) } else Dot("Avançar 10 segundos", Icons.Rounded.Forward10, 50.dp, 32.dp) { Caster.jump(10_000) }
            if (s != null && Caster.index + 1 < s.items.size) Dot("Próximo episódio", Icons.Rounded.SkipNext, 50.dp, 30.dp) { Caster.step(1) } } }
    if (Caster.volume >= 0) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Dot("Diminuir o volume da TV", Icons.Rounded.VolumeDown) { Caster.loud(Caster.volume - 5) }; Bar(Caster.volume / 100f, Modifier.weight(1f), C.accent); Dot("Aumentar o volume da TV", Icons.Rounded.VolumeUp) { Caster.loud(Caster.volume + 5) } }
    Block { if (Caster.busy) RiseRow("trazer", Icons.Rounded.Smartphone, "Continuar no celular") { Caster.bring() }
        RiseRow("soltar", Icons.Rounded.Close, "Parar na TV", danger = true) { Caster.stop() } } }

/** Fica no lugar da barrinha enquanto a TV está recebendo. */
@Composable internal fun CastBar() { val on = Caster.state == Caster.State.PLAYING
    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().clip(Soft).background(Color(0xFF222937)).clickable { castTap() }.padding(6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(54.dp).clip(Round).background(C.accent.copy(alpha = .16f)), Alignment.Center) { Ico(Icons.Rounded.CastConnected, 26.dp, C.accent) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(Caster.title.ifEmpty { "Escolha o que assistir" }, 14.sp, bold = true); T(how(), 12.sp, if (Caster.state == Caster.State.FAILED) C.accent else C.dim) }
        if (on || Caster.state == Caster.State.PAUSED) Dot(if (on) "Pausar" else "Continuar", if (on) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 42.dp) { Caster.toggle() }
        Dot("Parar na TV", Icons.Rounded.Close, 42.dp, 22.dp) { Caster.stop() } } }
