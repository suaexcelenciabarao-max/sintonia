package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import tv.sintonia.app.AppVm
import tv.sintonia.app.Ask
import tv.sintonia.app.Phone

/** O código desenhado quadrado a quadrado: nítido em qualquer tamanho. */
@Composable fun Qr(text: String, size: Dp) { val m = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0)) }
    Box(Modifier.size(size).clip(Round).background(Color.White).padding(size * .07f)) { Canvas(Modifier.fillMaxSize().semantics { contentDescription = "QR code: $text" }) { val s = kotlin.math.floor(this.size.width / m.width); val o = (this.size.width - s * m.width) / 2
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) drawRect(Color.Black, Offset(o + x * s, o + y * s), Size(s, s)) } } }

/** O endereço da página para o celular enquanto a tela estiver aberta; nulo sem rede. Muda quando [again] muda. */
@Composable fun rememberPhone(title: String, asks: List<Ask>, button: String, again: Any?, got: (Map<String, String>) -> Unit): String? {
    if (PHONE) return null // já é o celular
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var url by remember { mutableStateOf<String?>(null) }; val done by rememberUpdatedState(got)
    DisposableEffect(again) { val p = Phone.home(ctx)?.let { Phone(title, asks, button, it) { m -> done(m) } }; url = if (p != null && p.start(scope)) p.address else null; onDispose { p?.stop() } }
    return url
}
/** O QR code ao lado de um formulário: nenhum botão para apertar antes. */
@Composable fun PhoneSide(at: String) = Column(Modifier.width(232.dp).clip(Soft).background(Color(0xFF151A23)).padding(20.dp), Arrangement.spacedBy(9.dp), Alignment.CenterHorizontally) {
    T("Mais fácil pelo celular", 16.sp, bold = true); Qr(at, 168.dp); T("No mesmo Wi-Fi da TV, aponte a câmera, preencha lá e toque em enviar.", 12.sp, C.dim, lines = 3); T(at.removePrefix("http://"), 12.sp, C.accent, true, 2)
}

/** O QR code na TV e a página no celular. [stay]: continua aberto depois de receber, para mandar outro texto. */
@Composable fun PhoneDialog(vm: AppVm, title: String, asks: List<Ask>, button: String, stay: Boolean = false, close: () -> Unit, steps: List<String> = emptyList(), link: Pair<String, String>? = null, got: (Map<String, String>) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var url by remember { mutableStateOf<String?>(null) }; val done by rememberUpdatedState(got); val shut by rememberUpdatedState(close)
    DisposableEffect(Unit) {
        val p = Phone.home(ctx)?.let { Phone(title, asks, button, it, steps, link) { m -> done(m); if (!stay) shut() } }
        if (p == null || !p.start(scope)) { vm.message = "Não encontrei a rede da TV. Confira o Wi-Fi ou o cabo."; shut() } else url = p.address
        onDispose { p?.stop() }
    }
    val at = url ?: return
    Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        Row(Modifier.width(640.dp).clip(Soft).background(Color(0xFF1C212B)).padding(26.dp), Arrangement.spacedBy(26.dp), Alignment.CenterVertically) {
            Qr(at, 210.dp)
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                T("Digite pelo celular", 22.sp, bold = true)
                T("1. Ponha o celular no mesmo Wi-Fi da TV.", 14.sp, lines = 2); T("2. Aponte a câmera para o código.", 14.sp, lines = 2); T(if (steps.isEmpty()) "3. Escreva lá e toque em ${button}." else "3. Siga os passos da página e toque em ${button}.", 14.sp, lines = 2)
                T("Sem câmera, abra este endereço no celular:", 12.sp, C.dim, lines = 2, modifier = Modifier.padding(top = 4.dp)); T(at.removePrefix("http://"), 14.sp, C.accent, true, 2)
                Box(Modifier.padding(top = 8.dp)) { Btn(if (stay) "Pronto" else "Cancelar", first = true, id = "celfecha", onClick = close) }
            }
        }
    } }
}

private fun ask() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR").putExtra(RecognizerIntent.EXTRA_PROMPT, "Diga o nome, o ator ou o gênero").putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
private fun screen(c: Context) = ask().resolveActivity(c.packageManager) != null

/** O que começa a ouvir. Sem o serviço de voz no aparelho, o botão diz o que falta. */
@Composable fun rememberVoice(vm: AppVm, said: (String) -> Unit): (() -> Unit)? {
    val ctx = LocalContext.current; val tell by rememberUpdatedState(said); val own = remember { screen(ctx) }
    val can = remember { own || SpeechRecognizer.isRecognitionAvailable(ctx) }
    val page = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { tell(it) } }
    var hearing by remember { mutableStateOf(false) }
    val permit = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) hearing = true else vm.message = "Sem o microfone liberado, a busca por voz não funciona." }
    if (hearing) Hearing(vm, { hearing = false }) { hearing = false; tell(it) }
    if (!can) return { vm.message = "Falta o serviço de voz neste aparelho. Instale ou ative o aplicativo Google e tente de novo." }
    fun hear() { if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) hearing = true else permit.launch(Manifest.permission.RECORD_AUDIO) }
    return { if (own) try { page.launch(ask()) } catch (e: ActivityNotFoundException) { hear() } catch (e: SecurityException) { hear() } else hear() }
}

/** Para aparelhos que ouvem mas não têm tela própria de voz. */
@Composable private fun Hearing(vm: AppVm, close: () -> Unit, said: (String) -> Unit) { val ctx = LocalContext.current; var part by remember { mutableStateOf("") }; val end by rememberUpdatedState(close); val tell by rememberUpdatedState(said)
    DisposableEffect(Unit) {
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        r.setRecognitionListener(object : RecognitionListener {
            private fun first(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            override fun onResults(b: Bundle?) { first(b).let { if (it.isBlank()) end() else tell(it) } }
            override fun onPartialResults(b: Bundle?) { first(b).let { if (it.isNotBlank()) part = it } }
            override fun onError(e: Int) { vm.message = when (e) { SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> word("Não entendi. Tente de novo, falando perto do controle.", "Não entendi. Tente de novo, falando mais perto."); SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "A busca por voz precisa de internet."; else -> word("A busca por voz não respondeu nesta TV.", "A busca por voz não respondeu neste celular.") }; end() }
            override fun onReadyForSpeech(b: Bundle?) {}; override fun onBeginningOfSpeech() {}; override fun onRmsChanged(v: Float) {}; override fun onBufferReceived(b: ByteArray?) {}; override fun onEndOfSpeech() {}; override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(ask().putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)); onDispose { r.destroy() }
    }
    Dialog(close) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Column(Modifier.width(420.dp).panel(Soft).padding(26.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(Pill).background(C.accent), Alignment.Center) { Ico(Icons.Rounded.Mic, 32.dp, C.ink) }
        T(part.ifEmpty { "Pode falar…" }, 20.sp, bold = true, lines = 2); T("Diga o nome, o ator ou o gênero", 13.sp, C.dim); Btn("Cancelar", first = true, id = "vozfecha", onClick = close) } } }
}
