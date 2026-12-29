package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.material.icons.rounded.Close
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import coil3.toBitmap
import coil3.request.allowHardware
import kotlinx.coroutines.*
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen

/** Aceita o código puro ou qualquer formato de link do YouTube. */
fun youtube(s: String): String? = s.trim().substringAfter("v=").substringAfterLast('/').substringBefore('&').substringBefore('?').takeIf { Regex("[A-Za-z0-9_-]{11}").matches(it) }

/**
 * Quanto ampliar o trailer para ele preencher a tela. Trailers de cinema trazem faixas pretas gravadas no vídeo;
 * as três cenas que o YouTube publica de cada vídeo dizem de que altura elas são.
 */
suspend fun trailerZoom(ctx: android.content.Context, id: String): Float = coroutineScope {
    val bars = (1..3).map { n -> async(Dispatchers.IO) {
        val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data("https://i.ytimg.com/vi/$id/hq$n.jpg").allowHardware(false).size(coil3.size.Size.ORIGINAL).build())
        (r as? coil3.request.SuccessResult)?.image?.toBitmap()?.let(::darkRows)
    } }.awaitAll().filterNotNull()
    zoomOf(bars)
}
/** Linhas pretas acima da cena, como fração da altura do vídeo (a figura vem em 4:3, com o vídeo 16:9 no meio). */
private fun darkRows(b: android.graphics.Bitmap): Float? {
    val full = b.width * 9 / 16; val top = (b.height - full) / 2; if (full < 40 || top < 0) return null
    fun dark(y: Int) = (0 until b.width step 7).all { x -> val p = b.getPixel(x, y); maxOf(android.graphics.Color.red(p), android.graphics.Color.green(p), android.graphics.Color.blue(p)) < 28 }
    val up = (0 until full / 2).firstOrNull { !dark(top + it) } ?: return null
    val down = (0 until full / 2).firstOrNull { !dark(top + full - 1 - it) } ?: return null
    return minOf(up, down).toFloat() / full
}
/** A menor faixa vale: uma cena escura parece ter faixas maiores do que tem. O teto é o formato de cinema mais largo. */
fun zoomOf(bars: List<Float>): Float = bars.minOrNull()?.let { if (it < .02f) 1f else (1f / (1f - 2 * it)).coerceIn(1f, 1.4f) + .01f } ?: 1f

private class Bridge(val view: View, @Volatile var on: (String) -> Unit) { @JavascriptInterface fun state(s: String) { view.post { on(s) } } }

/** Manda um comando para o player do YouTube, se ele já existir. */
fun WebView.yt(c: String) = evaluateJavascript("if(window.p&&p.getPlayerState){$c}", null)

/** Uma página do YouTube já montada, guardada entre um trailer e outro: trocar o vídeo nela é bem mais rápido do que abrir tudo de novo. */
private object Spare { var web: WebView? = null
    val timer = android.os.Handler(android.os.Looper.getMainLooper()); val drop = Runnable { web?.destroy(); web = null }
    fun keep(w: WebView) { timer.removeCallbacks(drop); web?.takeIf { it !== w }?.destroy(); web = w; timer.postDelayed(drop, 240_000) }
    fun take(c: android.content.Context): WebView? { timer.removeCallbacks(drop); val w = web ?: return null; web = null; if (w.context !== c || w.parent != null) { w.destroy(); return null }; return w } }

/** Sem isto o Android desenha um botão de play cinza no lugar do vídeo que ainda não começou. */
private class NoPoster : android.webkit.WebChromeClient() { override fun getDefaultVideoPoster(): android.graphics.Bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888) }

/** O som sobe aos poucos assim que o vídeo anda; a imagem vem logo depois, quando o YouTube tira os botões da frente. */
const val SWELL = "if(p.isMuted()){clearInterval(window.sw);var v=10;p.setVolume(v);p.unMute();window.sw=setInterval(function(){v=Math.min(100,v+10);p.setVolume(v);if(v==100)clearInterval(window.sw)},100)}"

/** Deixa uma página pronta e sem vídeo, à espera do primeiro trailer. */
fun warmTrailer(c: android.content.Context) { if (Spare.web == null) try { Spare.keep(page(c, "", true) {}) } catch (e: RuntimeException) { } }

@SuppressLint("SetJavaScriptEnabled")
private fun page(c: android.content.Context, /** vazio: só monta */ id: String, muted: Boolean, on: (String) -> Unit) = WebView(c).apply {
    // Sem isto o Android monta a página com altura zero: o trailer toca, mas não aparece.
    layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
    isFocusable = false; setBackgroundColor(android.graphics.Color.TRANSPARENT)
    settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false; webChromeClient = NoPoster()
    val b = Bridge(this, on); tag = b; addJavascriptInterface(b, "app")
    loadDataWithBaseURL("https://tv.sintonia.app/", """<!DOCTYPE html><html><head><link rel="preconnect" href="https://www.youtube.com"><link rel="preconnect" href="https://i.ytimg.com"><style>html,body{height:100%;margin:0;background:#0B0D12;overflow:hidden}#p{position:absolute;top:0;left:0;width:100%;height:100%;border:0}</style></head><body><div id="p"></div><script src="https://www.youtube.com/iframe_api" onerror="app.state('erro')"></script><script>
        var p,run=0,was=-1;setInterval(function(){if(!window.p||!p.getPlayerState)return;var t=p.getCurrentTime();if(p.getPlayerState()!=1){if(p.getPlayerState()!=-1)run=0}else if(t!=was){run++;if(run==19)app.state('limpo')}was=t},200);function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',${if (id.isEmpty()) "" else "videoId:'$id',"}playerVars:{autoplay:${if (id.isEmpty()) 0 else 1},mute:${if (muted) 1 else 0},controls:0,rel:0,playsinline:1,hl:'pt-BR',cc_lang_pref:'pt',iv_load_policy:3,origin:'https://tv.sintonia.app'},
        events:{onReady:function(e){if(window.next){var n=next;next=null;p.mute();p.loadVideoById(n)}else if(${id.isNotEmpty()})e.target.playVideo()}${if (muted) ",onApiChange:function(e){try{e.target.unloadModule('captions')}catch(x){}}" else ""},onStateChange:function(e){${if (muted) "if(e.data==1)try{p.unloadModule('captions')}catch(x){};" else ""}if(e.data==2||e.data==3)run=0;app.state(''+e.data)},onError:function(){app.state('erro')}}})}</script></body></html>""", "text/html", "utf-8", null)
}

/**
 * Player oficial do YouTube embutido. [on] recebe "1" tocando, "2" pausado, "0" terminou, "erro" quando não dá para tocar aqui
 * e "limpo" depois de 3,8 s seguidos de vídeo: é quando o YouTube recolhe o título e os botões que mostra ao começar.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable fun TrailerView(id: String, /** dentro de outra tela: começa mudo e quem o usa liga o som quando a imagem aparece */ muted: Boolean, modifier: Modifier, ready: (WebView) -> Unit = {}, on: (String) -> Unit) = AndroidView({ c ->
    // Algumas TVs vêm sem o componente de navegador.
    try {
        val old = if (muted) Spare.take(c) else null
        old?.apply { (tag as Bridge).on = on; onResume(); evaluateJavascript("run=0;was=-1;if(window.p&&p.loadVideoById){p.mute();p.loadVideoById('$id')}else{next='$id'}", null); ready(this) } ?: page(c, id, muted, on).also(ready)
    } catch (e: RuntimeException) { View(c).also { v -> v.post { on("erro") } } }
}, modifier, onRelease = { v -> (v as? WebView)?.let { w -> if (!muted) w.destroy() else { (w.tag as Bridge).on = {}; w.evaluateJavascript("window.next=null;clearInterval(window.sw);if(window.p&&p.stopVideo){p.mute();p.stopVideo()}", null); w.onPause(); /* pelo relógio da tela, não por w.post: fora da tela ele só roda se a página voltar, e cada trailer deixava uma página presa na memória */ Spare.timer.post { (w.parent as? android.view.ViewGroup)?.removeView(w); Spare.keep(w) } } } }) // desmontar a página trava a tela um instante: dentro de outra tela, ela fica guardada para o próximo trailer

@Composable fun TrailerScreen(vm: AppVm, s: Screen.Trailer) {
    val ctx = LocalContext.current
    val req = remember { FocusRequester() }
    var web by remember { mutableStateOf<WebView?>(null) }
    var started by remember { mutableStateOf(false) }
    if (PHONE) { rememberTurn(true); Immersive(true) } else LaunchedEffect(Unit) { req.requestFocus() }
    fun js(c: String) = web?.evaluateJavascript("if(window.p&&p.getPlayerState){$c}", null)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        TrailerView(s.key, false, Modifier.fillMaxSize(), { web = it }) { st ->
            if (st == "1") started = true
            if (st == "0") vm.back()
            if (st == "erro") { vm.back(); try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${s.key}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) { vm.message = "Este trailer só abre no app do YouTube, que não está instalado." } }
        }
        if (!started) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { T(s.title, 28.sp, bold = true); T("Carregando o trailer…", 15.sp, C.dim) }
        Box(Modifier.fillMaxSize().focusRequester(req).onPreviewKeyEvent { k ->
            val e = k.nativeKeyEvent; val down = e.action == KeyEvent.ACTION_DOWN
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { if (down && e.repeatCount == 0) js("p.getPlayerState()==1?p.pauseVideo():p.playVideo()"); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) js("p.seekTo(p.getCurrentTime()-10,true)"); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) js("p.seekTo(p.getCurrentTime()+10,true)"); true }
                else -> false
            }
        }.then(if (PHONE) Modifier.pointerInput(Unit) { detectTapGestures(onTap = { js("p.getPlayerState()==1?p.pauseVideo():p.playVideo()") }, onDoubleTap = { js("p.seekTo(p.getCurrentTime()${if (it.x < size.width / 2) "-" else "+"}10,true)") }) } else Modifier.focusable()))
        if (PHONE) Box(Modifier.displayCutoutPadding().padding(10.dp)) { Dot("Fechar", androidx.compose.material.icons.Icons.Rounded.Close, bg = Color(0x8C0B0D12)) { vm.back() } }
    }
}
