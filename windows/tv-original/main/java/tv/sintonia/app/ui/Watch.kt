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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import tv.sintonia.app.*
import tv.sintonia.app.data.*

private val card = Color(0xFF1C212B)
@Composable private fun Sheet(close: () -> Unit, width: Int = 500, content: @Composable ColumnScope.() -> Unit) = if (PHONE) Rise(close, roll = false, content = content) else Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    Column(Modifier.wide(width.dp).clip(Soft).background(card).padding(26.dp), Arrangement.spacedBy(9.dp), content = content) } }

/** Faixa de quem está atrás do ao vivo: a hora do que se vê e como andar. */
@Composable fun BoxScope.PastBar(vm: AppVm) { val live = vm.live; if (!live.shifted) return
    val at by produceState(live.moment(), live.held, live.lag, live.past) { while (true) { value = live.moment(); delay(500) } }; val t = at ?: return
    val gap = System.currentTimeMillis() - t
    Row(Modifier.align(Alignment.TopStart).padding(32.dp, 24.dp).clip(Pill).background(Color(0xD91C212B)).padding(14.dp, 7.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) {
        Ico(if (live.held) Icons.Rounded.Pause else Icons.Rounded.History, 18.dp, C.accent)
        T(if (live.held) "Pausado" else "Passou às ${hour(t)}", 14.sp, bold = true); T(if (gap < 60_000) "menos de 1 min atrás do ao vivo" else "${if (gap < 3_600_000) "${gap / 60_000} min" else span(gap)} atrás do ao vivo", 13.sp, C.dim)
        T(if (live.held) "OK continua" else "◀ ▶ 30 s   ·   OK pausa   ·   Voltar: ao vivo", 12.sp, C.dim)
    }
}

/** O que o canal já passou. Sem arquivo no provedor, diz isso em vez de mostrar uma lista vazia. */
@Composable fun PastPanel(vm: AppVm, c: Item, close: () -> Unit) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    val list by produceState<List<Programme>?>(null, c.id) { value = vm.repo.past(c) }
    val l = list; val now = vm.clock; val on = l?.firstOrNull { it.start <= now && it.stop > now }
    LazyColumn(Modifier.fillMaxHeight().then(if (PHONE) Modifier.fillMaxWidth() else Modifier.width(540.dp)).background(C.ink.copy(alpha = .92f)), contentPadding = PaddingValues(side(48.dp), 34.dp, 26.dp, 60.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item { T("Voltar no tempo", 24.sp, bold = true) }
        if (c.archive == 0) { item { T("O provedor não guarda o que já passou neste canal. Mesmo assim você pode pausar o ao vivo e voltar até o ponto da pausa.", 14.sp, C.dim, lines = 4) }
            item { Choice("Pausar agora", "Continua de onde parou", false, first = true) { close(); vm.pauseLive() } }; return@LazyColumn }
        item { T("O provedor guarda ${if (c.archive == 1) "1 dia" else "${c.archive} dias"} deste canal.", 14.sp, C.dim) }
        if (l == null) { item { T("Buscando…", 15.sp, C.dim) }; return@LazyColumn }
        if (on != null) item { Choice("Do começo: ${on.title}", "Começou às ${hour(on.start)}", false, first = true) { close(); vm.replay(c, on) } }
        listOf(30, 60, 120).forEach { m -> item { Choice(if (m < 60) "$m minutos atrás" else if (m == 60) "1 hora atrás" else "2 horas atrás", "", false, first = on == null && m == 30) { close(); vm.live.rewind(System.currentTimeMillis() - m * 60_000L, System.currentTimeMillis()) } } }
        l.filter { it.stop <= now }.groupBy { day(it.start, now) }.forEach { (d, ps) -> item(key = "d$d") { T(d, 15.sp, C.accent, true, modifier = Modifier.padding(top = 10.dp)) }
            items(ps, key = { it.start }) { p -> Choice(p.title, "${hour(p.start)} às ${hour(p.stop)}", false) { close(); vm.replay(c, p) } } }
        if (l.none { it.stop <= now }) item { T("O guia não traz os nomes do que já passou, mas os atalhos acima funcionam.", 13.sp, C.dim, lines = 3) }
    }
}

/** Até quando gravar o canal que está na tela. */
@Composable fun RecordMenu(vm: AppVm, c: Item, now: Programme?, close: () -> Unit) {
    val on = Recorder.of(c); val t = System.currentTimeMillis(); val old = "Ver gravações anteriores" to { vm.recBook = true }
    if (on != null) { Menu("Gravando ${on.rec.title}", "Até ${hour(on.rec.stop)}. Já ocupa ${Recorder.size(on.tape.size)}", close, listOfNotNull(if (isRadio(c)) null else (if (vm.snip == on.rec.id) word("Terminar e enviar para o celular", "Terminar e compartilhar") else word("Parar e enviar para o celular", "Parar e compartilhar")) to { vm.endSnip(on.rec.id) }, "Parar e guardar" to { vm.stopRecording(on.rec); Unit }, old, "Ver desde o começo da gravação" to { vm.live.first(); Unit }), "Continuar gravando"); return }
    val free = remember { Recorder.place(vm.getApplication()) }; fun rec(ms: Long): () -> Unit = { vm.record(c, now?.title ?: c.name, now?.icon.orEmpty(), t, t + ms) }
    Menu("Gravar ${c.name}", free?.let { "${Recorder.size(it.free)} livres. Uma hora em HD: 2 a 3 GB" } ?: "Não encontrei onde guardar", close,
        listOfNotNull(if (isRadio(c)) null else word("Gravar trecho e enviar para o celular", "Gravar um trecho e compartilhar") to { vm.record(c, now?.title ?: c.name, now?.icon.orEmpty(), t, t + Recorder.SNIP, true); Unit }, old, now?.let { "Até o fim de ${it.title}, às ${hour(it.stop)}" to rec(it.stop - t + Recorder.TAIL) }) + listOf("30 minutos" to rec(30 * 60_000L), "1 hora" to rec(3_600_000L), "2 horas" to rec(7_200_000L), "4 horas" to rec(14_400_000L)))
}

/** Em que pé está uma gravação, em uma linha. */
internal fun about(r: Recording, now: Long) = when (r.state) { Rec.ON -> "Gravando agora, até ${hour(r.stop)}"; Rec.WAIT -> "Vai gravar ${day(r.start, now).lowercase()}, ${hour(r.start)}"; Rec.DONE -> "${day(r.start, now)}, ${Recorder.size(r.bytes)}"; else -> r.note } + ". ${r.channel}"

/** As gravações por cima do canal, sem sair dele. Escolher uma abre o mesmo menu de Minha lista. */
@Composable fun RecordingsBook(vm: AppVm) = Sheet({ vm.recBook = false }, 560) {
    val saved by vm.recordings.collectAsStateWithLifecycle(); val l = remember(saved) { saved.sortedWith(compareBy({ if (it.state == Rec.ON) 0 else if (it.state == Rec.WAIT) 2 else 1 }, { if (it.state == Rec.WAIT) it.start else -it.start })) }
    T("Gravações", 21.sp, bold = true); if (l.isEmpty()) T("Você ainda não gravou nada.", 14.sp, C.dim)
    LazyColumn(Modifier.fillMaxWidth().weight(1f, false), verticalArrangement = Arrangement.spacedBy(7.dp)) { items(l, key = { it.id }) { r ->
        Focusable("gravada${r.id}", { vm.recBook = false; vm.recAsk = r }, Modifier.fillMaxWidth(), shape = if (PHONE) Soft else Round, first = r.id == l.first().id, bg = if (PHONE) Color(0xFF1B212C) else C.tileSoft) { f -> Column(Modifier.padding(14.dp, 9.dp)) { T(r.title, 15.sp, if (f) C.ink else C.text, true); T(about(r, vm.clock), 12.sp, if (f) C.ink else C.dim) } } } }
    // Com gravações, o Voltar do controle fecha: um botão aqui ficaria com o foco antes da lista.
    if (l.isEmpty() && !PHONE) Btn("Voltar", first = true, id = "gravadasvolta") { vm.recBook = false }
}

/** Gravação escolhida em Minha lista. */
@Composable fun RecordingMenu(vm: AppVm, r: Recording) { val close = { vm.recAsk = null }; val day = "${day(r.start, vm.clock)}, ${hour(r.start)}, em ${r.channel}"
    val drop = "Apagar" to { vm.dropRecording(r); Unit }
    Menu(r.title, listOf(day, r.note).filter { it.isNotEmpty() }.joinToString(". "), close, when (r.state) {
        Rec.WAIT -> listOf("Cancelar a gravação" to { vm.stopRecording(r); Unit }); Rec.ON -> listOf("Parar e guardar" to { vm.stopRecording(r); Unit }, drop)
        Rec.DONE -> listOf("Assistir" to { vm.playRecording(r); Unit }, word("Enviar para o celular", "Compartilhar") to { vm.sendRecording(r); Unit }, drop); else -> listOf("Tirar da lista" to { vm.dropRecording(r); Unit }) }, "Voltar") }

/** A lista só aceita uma conexão e a gravação está usando. */
@Composable fun ClashNotice(vm: AppVm, k: AppVm.Clash) = Sheet({ vm.endClash(false) }) {
    val r = k.live.rec; var left by remember(k) { mutableIntStateOf(20) }
    if (k.fresh) LaunchedEffect(k) { while (left > 0) { delay(1_000); left-- }; if (vm.clash == k) vm.endClash(false) }
    T(if (k.fresh) "Começou a gravação de ${r.title}" else "Estou gravando ${r.title}", 21.sp, bold = true, lines = 2)
    T("Sua lista só aceita uma conexão por vez, e ela está com ${r.channel}. Abrir outra coisa agora interrompe a gravação.", 14.sp, C.dim, lines = 3)
    if (k.fresh) T("Indo para ${r.channel} em $left s", 16.sp, C.accent, true)
    Buttons { Btn(if (k.fresh) "Ver ${r.channel}" else "Continuar gravando", primary = true, first = true, id = "clashnao") { vm.endClash(false) }; Btn("Parar a gravação", id = "clashsim") { vm.endClash(true) } }
}

@Composable fun RecordSettings(vm: AppVm) { val ctx = LocalContext.current; var n by remember { mutableIntStateOf(0) }; val l = remember(n) { Recorder.places(ctx) }; val at = remember(n) { Recorder.place(ctx) }
    val saved by vm.recordings.collectAsStateWithLifecycle()
    Column {
        Group("Onde guardar") { l.forEach { p -> Opt("lugar${p.dir.path}", if (p.out) if (PHONE) Icons.Rounded.SdCard else Icons.Rounded.Usb else Icons.Rounded.Storage, p.name, "${Recorder.size(p.free)} livres", if (p.dir == at?.dir) "Em uso" else "", true) { (ctx.applicationContext as App).prefs.edit().putString("rec_dir", p.dir.path).apply(); n++ } }
            Note(word("Uma hora em HD ocupa uns 2 a 3 GB. Conecte um pen drive para ter mais espaço: ele aparece aqui.", "Uma hora em HD ocupa uns 2 a 3 GB. Se o celular tiver cartão de memória, ele aparece aqui.")) }
        Group("Suas gravações") { Opt("gravacoes", Icons.Rounded.VideoLibrary, "Ver gravações", if (saved.isEmpty()) "Nenhuma ainda" else "${saved.count { it.state == Rec.DONE }} prontas, ${saved.count { it.state == Rec.WAIT }} agendadas") { vm.tab(Screen.Mine) } }
        Group("Pausar o ao vivo") { Switch("guardar", Icons.Rounded.History, "Guardar o canal enquanto assisto", word("Dá para voltar mesmo sem ter pausado. Usa a memória da TV o tempo todo", "Dá para voltar mesmo sem ter pausado. Usa a memória do celular o tempo todo"), vm.keepLive) { vm.keepLive = it } }
        T(word("Para gravar com a TV apagada, o aparelho precisa continuar na tomada e com internet.", "Para gravar com a tela apagada, o celular precisa ter bateria e internet na hora."), 12.sp, C.dim, lines = 2, modifier = Modifier.padding(6.dp, 10.dp))
    } }

/** Pede a permissão que falta para a janelinha sair do app. */
@Composable fun FloatNotice(vm: AppVm) { val ctx = LocalContext.current; Sheet({ vm.askFloat = false }) {
    T("Levar a janelinha para outros aplicativos?", 21.sp, bold = true, lines = 2)
    T("O Android só deixa se você permitir. Na próxima tela, procure o Sintonia e ligue a chave. É uma vez só.", 14.sp, C.dim, lines = 3)
    Buttons { Btn("Liberar", primary = true, first = true, id = "floatsim") { vm.askFloat = false; if (!Reminders.askCover(ctx)) vm.message = Reminders.HOW }; Btn("Agora não", id = "floatnao") { vm.askFloat = false } }
} }

/** A fileira na tela inicial depende do aceite da pessoa: aqui ela vê como está e pede de novo. */
@Composable fun HomeRowState(vm: AppVm) { val ctx = LocalContext.current; var n by remember { mutableIntStateOf(0) }; val st by produceState<HomeRows.State?>(null, n) { value = HomeRows.state(ctx) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { n++ }
    val s = st ?: return
    Opt("fileira", Icons.Rounded.ViewCarousel, "Fileira do Sintonia", when (s) { HomeRows.State.ON -> "O aparelho aceitou. Se não estiver visível, desça a tela inicial até o fim"; HomeRows.State.OFF -> "O aparelho ainda não mostra. Aperte para pedir"; HomeRows.State.NONE -> "Ainda não foi criada: abra Filmes uma vez e volte aqui"; else -> "Este aparelho não tem esse recurso" }, when (s) { HomeRows.State.ON -> "Ativa"; HomeRows.State.OFF -> "Mostrar"; else -> "" }, s == HomeRows.State.ON) {
        val i = HomeRows.ask(ctx); if (i != null) try { ask.launch(i) } catch (e: android.content.ActivityNotFoundException) { vm.message = "Esta TV não abre o pedido. Procure Sintonia em Personalizar a tela inicial." } }
}
