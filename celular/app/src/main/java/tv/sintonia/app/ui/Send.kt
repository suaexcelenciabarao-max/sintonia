package tv.sintonia.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import tv.sintonia.app.*
import tv.sintonia.app.data.*
import java.io.File
import java.io.IOException

private fun spot(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** O QR code de um vídeo pronto. [sent]: quanto o celular já baixou; negativo antes de começar. */
@Composable private fun Pickup(at: String, mute: Boolean, sent: Int, other: String, close: () -> Unit, again: () -> Unit) =
    Row(Modifier.width(680.dp).clip(Soft).background(Color(0xFF1C212B)).padding(26.dp), Arrangement.spacedBy(26.dp), Alignment.CenterVertically) {
        Qr(at, 220.dp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Pegue pelo celular", 22.sp, bold = true)
            T("1. Ponha o celular no mesmo Wi-Fi da TV.", 14.sp, lines = 2); T("2. Aponte a câmera para o código e toque em Baixar.", 14.sp, lines = 2); T("3. Abra o Instagram, o X ou o WhatsApp e escolha o vídeo.", 14.sp, lines = 2)
            if (mute) T("O som deste canal não pôde ser convertido: o vídeo vai sem som.", 12.sp, C.accent, lines = 2)
            T(if (sent < 0) "Sem câmera, abra no celular:" else if (sent < 100) "Enviando: $sent%. Não feche esta tela" else "Enviado. Confira no celular antes de fechar", 13.sp, if (sent < 0) C.dim else C.accent, sent >= 0, 2); if (sent < 0) T(at.removePrefix("http://"), 14.sp, C.accent, true, 2)
            Row(Modifier.padding(top = 6.dp).focusGroup(), Arrangement.spacedBy(10.dp)) { Btn("Pronto", primary = true, first = true, id = "enviapronto", onClick = close); Btn(other, id = "enviaoutro", onClick = again) }
        }
    }

/** Celular: o vídeo pronto vai direto para o aplicativo que a pessoa escolher. O arquivo fica até o próximo envio, porque o outro aplicativo ainda vai ler. */
private fun hand(vm: AppVm, ctx: android.content.Context, c: Clip.Cut, title: String) { if (!share(ctx, c.file, title)) vm.message = "Não encontrei um aplicativo para receber o vídeo." else if (c.mute) vm.message = "O som deste canal não pôde ser convertido: o vídeo vai sem som." }

/** O trecho que acabou de ser gravado vai inteiro: prepara e mostra o QR code, sem perguntar nada. O canal continua passando atrás. */
@Composable fun SnipDialog(vm: AppVm, r: Recording, close: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val box = remember { arrayOfNulls<Handoff>(1) }
    var done by remember { mutableIntStateOf(0) }; var url by remember { mutableStateOf<String?>(null) }; var mute by remember { mutableStateOf(false) }; var sent by remember { mutableIntStateOf(-1) }
    DisposableEffect(Unit) { onDispose { box[0]?.stop(); if (!PHONE) Clip.clear(ctx) } }
    LaunchedEffect(Unit) { val file = File(r.file); val net = Phone.home(ctx); val kept = "O trecho ficou em Minha lista, Gravações."
        if (net == null && !PHONE) { vm.message = "Não encontrei a rede da TV. $kept"; close(); return@LaunchedEffect }
        if (file.length() * 12 / 10 + 50_000_000 > ctx.cacheDir.usableSpace) { vm.message = word("Falta espaço na TV para preparar o vídeo. $kept", "Falta espaço no celular para preparar o vídeo. $kept"); close(); return@LaunchedEffect }
        try { val c = Clip.cut(ctx, file, r.title, 0, null) { done = it }; if (PHONE) { hand(vm, ctx, c, r.title); close(); return@LaunchedEffect }; val h = Handoff(c.file, r.title, net ?: return@LaunchedEffect) { sent = it }
            if (h.start(scope)) { box[0] = h; mute = c.mute; url = h.address } else { vm.message = "A rede não deixou abrir a página para o celular. $kept"; close() }
        } catch (e: IOException) { vm.message = "Não consegui preparar o vídeo. $kept"; close() } }
    Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember(url == null) { FocusMemory() }) {
        val at = url
        if (at != null) Pickup(at, mute, sent, "Escolher só uma parte", close) { close(); vm.sendRecording(r) }
        else Column(Modifier.wide(440.dp).panel(Soft).padding(26.dp), Arrangement.spacedBy(12.dp)) {
            T("Preparando o vídeo", 21.sp, bold = true); T(word("O código para o celular já aparece aqui.", "Já já você escolhe para onde enviar."), 14.sp, C.dim); Bar(done / 100f, Modifier.fillMaxWidth(), C.accent)
            Row(Modifier.padding(top = 4.dp)) { Btn("Cancelar", first = true, id = "trechonao", onClick = close) }
        }
    } }
}

/** Escolher um trecho da gravação, vendo-o na TV, e entregar ao celular por QR code. */
@Composable fun SendDialog(vm: AppVm, r: Recording, close: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val file = remember { File(r.file) }
    var total by remember { mutableLongStateOf(0L) }; var start by remember { mutableLongStateOf(0L) }; /** nulo: até o fim */ var len by remember { mutableStateOf<Long?>(30_000L) }
    var busy by remember { mutableStateOf<Int?>(null) }; var url by remember { mutableStateOf<String?>(null) }; var cut by remember { mutableStateOf<Clip.Cut?>(null) }; var sent by remember { mutableIntStateOf(-1) }; var now by remember { mutableLongStateOf(0L) }
    val box = remember { arrayOfNulls<Handoff>(1) }
    val p = remember { vm.clipPlayer().apply { setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file))); prepare() } }
    DisposableEffect(Unit) { val l = object : Player.Listener { override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_READY && total == 0L && p.duration > 0) total = p.duration } }; p.addListener(l)
        onDispose { p.release(); box[0]?.stop(); if (!PHONE) Clip.clear(ctx) } }
    // Quem parou de assistir logo depois do lance quer os segundos de antes dele.
    LaunchedEffect(total) { if (total > 0) { val at = vm.repo.dao.progressOf(r.sourceId, Kind.MOVIE, "gravacao${r.id}").firstOrNull()?.position ?: 0; start = (at - 25_000).coerceIn(0, (total - 1_000).coerceAtLeast(0)) } }
    // O trecho se repete na telinha; mexer no começo mostra na hora de onde ele sai.
    LaunchedEffect(start, len, url, total) { if (url != null) { p.pause(); return@LaunchedEffect }; if (total == 0L) return@LaunchedEffect; delay(250); p.seekTo(start); p.play(); while (true) { delay(250); now = p.currentPosition; if (now > (len?.let { start + it } ?: total) || p.playbackState == Player.STATE_ENDED) { p.seekTo(start); p.play() } } }
    fun make() { if (busy != null || total == 0L) return; val net = Phone.home(ctx); if (net == null && !PHONE) { vm.message = "Não encontrei a rede da TV. Confira o Wi-Fi ou o cabo."; return }
        val end = len?.let { minOf(start + it, total) } ?: total; val need = file.length() * (end - start) / total
        if (need * 12 / 10 + 50_000_000 > ctx.cacheDir.usableSpace) { vm.message = "Este trecho ocuparia ${Recorder.size(need)} e falta espaço ${word("na TV", "no celular")}. Escolha um menor."; return }
        busy = 0; p.pause(); scope.launch { try { val c = Clip.cut(ctx, file, r.title, start, if (end >= total) null else end - start) { busy = it }; if (PHONE) { hand(vm, ctx, c, r.title); return@launch }; val h = Handoff(c.file, r.title, net ?: return@launch) { sent = it }
                if (h.start(scope)) { box[0] = h; cut = c; url = h.address } else vm.message = "A rede não deixou abrir a página para o celular." }
            catch (e: IOException) { vm.message = "Não consegui preparar este trecho. Tente mudar o começo." } finally { busy = null } } }
    Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember(url == null) { FocusMemory() }) {
        val at = url; val c = cut
        if (at != null && c != null) Pickup(at, c.mute, sent, "Outro trecho", close) { box[0]?.stop(); box[0] = null; url = null; cut = null; sent = -1 }
        else Column(Modifier.wide(780.dp).panel(Soft).then(if (PHONE) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(if (PHONE) 16.dp else 22.dp), Arrangement.spacedBy(12.dp)) {
            Column { T(word("Enviar para o celular", "Compartilhar"), 21.sp, bold = true); T(r.title, 13.sp, C.dim) }
            Beside(gap = 20) {
                Column(Modifier.width(400.dp), Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(Round).background(Color.Black)) { PlayerBox(p); if (total == 0L) T("Abrindo a gravação…", 13.sp, C.dim, modifier = Modifier.align(Alignment.Center)) }
                    val end = len?.let { minOf(start + it, total) } ?: total; val all = total.coerceAtLeast(1).toFloat()
                    BoxWithConstraints(Modifier.fillMaxWidth().height(8.dp).clip(Pill).background(Color(0x33FFFFFF))) { Box(Modifier.offset(maxWidth * (start / all)).width((maxWidth * ((end - start) / all)).coerceAtLeast(5.dp)).fillMaxHeight().clip(Pill).background(C.accent)); Box(Modifier.offset(maxWidth * (now / all).coerceIn(0f, .995f)).width(2.dp).fillMaxHeight().background(Color.White)) }
                    T("De ${spot(start)} a ${spot(end)}, numa gravação de ${spot(total)}", 12.sp, C.dim)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("Onde começa", 13.sp, C.dim, true)
                    fun move(d: Long) { start = (start + d).coerceIn(0, (total - 1_000).coerceAtLeast(0)) }
                    listOf(listOf("- 5 s" to -5_000L, "+ 5 s" to 5_000L, "+ 30 s" to 30_000L), listOf("- 1 min" to -60_000L, "+ 1 min" to 60_000L, "+ 10 min" to 600_000L)).forEachIndexed { i, l -> Row(Modifier.focusGroup(), Arrangement.spacedBy(7.dp)) { l.forEachIndexed { n, (t, d) -> Btn(t, id = "anda$i$n") { move(d) } } } }
                    T("Quanto tempo", 13.sp, C.dim, true, modifier = Modifier.padding(top = 6.dp))
                    listOf(listOf("15 s" to 15_000L, "30 s" to 30_000L, "1 min" to 60_000L), listOf("90 s" to 90_000L, "5 min" to 300_000L, "Até o fim" to null)).forEachIndexed { i, l -> Row(Modifier.focusGroup(), Arrangement.spacedBy(7.dp)) { l.forEachIndexed { n, (t, d) -> Btn(t, if (len == d) Icons.Rounded.Check else null, id = "dura$i$n", first = i == 0 && n == 1) { len = d } } } }
                    Buttons(Modifier.padding(top = 10.dp).focusGroup(), 8) { Btn(busy?.let { "Preparando $it%" } ?: word("Mostrar o código", "Compartilhar"), if (PHONE) Icons.Rounded.Share else Icons.Rounded.QrCode2, primary = true, id = "enviacodigo") { make() }; Btn("Voltar", id = "enviavolta", onClick = close) }
                }
            }
        }
    } }
}
