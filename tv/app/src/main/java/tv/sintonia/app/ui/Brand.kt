package tv.sintonia.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.Brand
import tv.sintonia.app.Phone
import tv.sintonia.app.Upload

/** A marca logo acima do vídeo e embaixo de menus e avisos. */
@Composable fun HouseMark(vm: AppVm) { if (vm.brand.on && !vm.kids && !vm.asleep) BrandMark(vm.brand) }
/** A imagem da casa no lugar escolhido. Não recebe foco. */
@Composable fun BrandMark(b: Brand, modifier: Modifier = Modifier) { val i = b.image ?: return
    BoxWithConstraints(modifier.fillMaxSize()) { val gap = maxWidth * .025f; val wide = i.width.toFloat() / i.height
        // Uma logo comprida e uma quadrada precisam parecer do mesmo tamanho: o limite de altura é maior que o de largura, em proporção.
        val w = minOf(maxWidth * b.size.part * 1.25f, maxHeight * b.size.part * 1.5f * wide)
        Image(i, "Sua marca", Modifier.align(BiasAlignment(b.spot.x, b.spot.y)).padding(gap).width(w).aspectRatio(wide).alpha(if (b.faint) .35f else 1f), contentScale = ContentScale.Fit) } }

@Composable internal fun BrandSettings(vm: AppVm) { val b = vm.brand; var ask by remember { mutableStateOf(false) }; var sure by remember { mutableStateOf(false) }; val has = b.image != null
    Column {
        T("A logo do seu bar ou uma propaganda por cima do vídeo, em tela cheia.", 13.sp, C.dim, lines = 2, modifier = Modifier.padding(top = 4.dp))
        Group("Imagem") {
            Opt("marcaenviar", Icons.Rounded.QrCode2, if (has) "Trocar a imagem" else "Enviar uma imagem", "PNG ou JPEG, pelo celular, com um QR code") { ask = true }
            if (has) Opt("marcaliga", Icons.Rounded.Visibility, "Mostrar na tela", "Em canais, filmes, multitela e Painel do jogo", if (b.on) "Sim" else "Não", b.on) { b.on = !b.on }
        }
        if (has) { Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(16.dp)) {
                Box(Modifier.width(264.dp).aspectRatio(16f / 9f).clip(Soft).background(Brush.verticalGradient(listOf(Color(0xFF3B6E4A), Color(0xFF1E4A2C)))).border(1.dp, Color(0x33FFFFFF), Soft)) { BrandMark(b, Modifier.alpha(if (b.on) 1f else .25f)); if (!b.on) T("Desligada", 13.sp, bold = true, modifier = Modifier.align(Alignment.Center)) }
                Column(Modifier.width(324.dp), Arrangement.spacedBy(7.dp)) {
                    T("Tamanho", 13.sp, C.dim, true); Row(Modifier.focusGroup(), Arrangement.spacedBy(7.dp)) { Brand.Size.entries.forEach { s -> Pick("tam$s", s.label, b.size == s) { b.size = s } } }
                    T("Aparência", 13.sp, C.dim, true, modifier = Modifier.padding(top = 5.dp)); Row(Modifier.focusGroup(), Arrangement.spacedBy(7.dp)) { Pick("marcacheia", "Normal", !b.faint) { b.faint = false }; Pick("marcadagua", "Marca d'água", b.faint) { b.faint = true } }
                } }
            T("Lugar", 13.sp, C.dim, true, modifier = Modifier.padding(top = 12.dp, bottom = 7.dp))
            Brand.Spot.entries.chunked(3).forEach { l -> Row(Modifier.padding(bottom = 7.dp).focusGroup(), Arrangement.spacedBy(7.dp)) { l.forEach { s -> Pick("lugar$s", s.label, b.spot == s) { b.spot = s } } } }
            Btn(if (sure) "Aperte de novo para apagar" else "Apagar a imagem", Icons.Rounded.Delete, id = "marcaapagar") { if (sure) { b.drop(); sure = false } else sure = true }
        }
    }
    if (ask) UploadDialog(vm) { ask = false }
}
@Composable private fun Pick(id: String, label: String, on: Boolean, go: () -> Unit) = Btn(label, if (on) Icons.Rounded.Check else null, id = id, onClick = go)

@Composable private fun UploadDialog(vm: AppVm, close: () -> Unit) { val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var url by remember { mutableStateOf<String?>(null) }; val shut by rememberUpdatedState(close)
    DisposableEffect(Unit) {
        val u = Phone.home(ctx)?.let { Upload(it) { f -> vm.brand.take(f).also { ok -> if (ok) scope.launch { vm.brand.on = true; vm.message = "Imagem recebida. Agora escolha o lugar e o tamanho."; shut() } } } }
        if (u == null || !u.start(scope)) { vm.message = "Não encontrei a rede da TV. Confira o Wi-Fi ou o cabo."; shut() } else url = u.address
        // A resposta ao celular ainda está saindo quando a tela fecha: só a porta fecha na hora.
        onDispose { u?.stop() } }
    val at = url ?: return
    Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        Row(Modifier.width(640.dp).clip(Soft).background(Color(0xFF1C212B)).padding(26.dp), Arrangement.spacedBy(26.dp), Alignment.CenterVertically) { Qr(at, 210.dp)
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) { T("Envie pelo celular", 22.sp, bold = true)
                T("1. Ponha o celular no mesmo Wi-Fi da TV.", 14.sp, lines = 2); T("2. Aponte a câmera para o código.", 14.sp, lines = 2); T("3. Escolha a imagem e toque em Enviar para a TV.", 14.sp, lines = 2)
                T("Sem câmera, abra este endereço no celular:", 12.sp, C.dim, lines = 2, modifier = Modifier.padding(top = 4.dp)); T(at.removePrefix("http://"), 14.sp, C.accent, true, 2)
                Box(Modifier.padding(top = 8.dp)) { Btn("Cancelar", first = true, id = "marcafecha", onClick = close) } } }
    } }
}
