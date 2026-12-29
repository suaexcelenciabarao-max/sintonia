package tv.sintonia.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Rect
import tv.sintonia.janela.Web

/** Uma página do YouTube já montada, guardada entre um trailer e outro. */
private object Spare { var web: Web? = null; private val timer = javax.swing.Timer(240_000) { web?.destroy(); web = null }.apply { isRepeats = false }
    fun keep(w: Web) { web?.takeIf { it !== w }?.destroy(); web = w; timer.restart() }
    fun take(): Web? { timer.stop(); val w = web; web = null; return w } }
fun warmTrailer(c: android.content.Context) { if (Spare.web == null) Spare.keep(page("", true) {}.also { it.hold() }) }

private fun page(id: String, muted: Boolean, on: (String) -> Unit) = Web("""<!DOCTYPE html><html><head><link rel="preconnect" href="https://www.youtube.com"><link rel="preconnect" href="https://i.ytimg.com"><style>html,body{height:100%;margin:0;background:#0B0D12;overflow:hidden}#p{position:absolute;top:0;left:0;width:100%;height:100%;border:0}</style></head><body><div id="p"></div><script>var app={state:function(s){aviso(''+s)}}</script><script src="https://www.youtube.com/iframe_api" onerror="app.state('erro')"></script><script>
        var p,run=0,was=-1;setInterval(function(){if(!window.p||!p.getPlayerState)return;var t=p.getCurrentTime();if(p.getPlayerState()!=1){if(p.getPlayerState()!=-1)run=0}else if(t!=was){run++;if(run==19)app.state('limpo')}was=t},200);function onYouTubeIframeAPIReady(){p=new YT.Player('p',{width:'100%',height:'100%',${if (id.isEmpty()) "" else "videoId:'$id',"}playerVars:{autoplay:${if (id.isEmpty()) 0 else 1},mute:${if (muted) 1 else 0},controls:0,rel:0,playsinline:1,hl:'pt-BR',cc_lang_pref:'pt',iv_load_policy:3,origin:'@ORIGEM@'},
        events:{onReady:function(e){if(window.next){var n=next;next=null;p.mute();p.loadVideoById(n)}else if(${id.isNotEmpty()})e.target.playVideo()}${if (muted) ",onApiChange:function(e){try{e.target.unloadModule('captions')}catch(x){}}" else ""},onStateChange:function(e){${if (muted) "if(e.data==1)try{p.unloadModule('captions')}catch(x){};" else ""}if(e.data==2||e.data==3)run=0;app.state(''+e.data)},onError:function(){app.state('erro')}}})}</script></body></html>""", on)

/** [on] recebe "1" tocando, "2" pausado, "0" terminou, "erro" quando não dá para tocar e "limpo" quando o YouTube já recolheu título e botões. */
@Composable fun TrailerView(id: String, muted: Boolean, modifier: Modifier, ready: (Web) -> Unit = {}, on: (String) -> Unit) { val tell by rememberUpdatedState(on)
    val web = remember(id) { val old = if (muted) Spare.take() else null
        (old?.apply { this.on = { tell(it) }; wake(); evaluateJavascript("run=0;was=-1;if(window.p&&p.loadVideoById){p.mute();p.loadVideoById('$id')}else{next='$id'}", null) } ?: page(id, muted) { tell(it) }).also(ready) }
    DisposableEffect(web) { onDispose { if (!muted) web.destroy() else { web.on = {}; web.evaluateJavascript("window.next=null;clearInterval(window.sw);if(window.p&&p.stopVideo){p.mute();p.stopVideo()}", null); web.hold(); Spare.keep(web) } } }
    Canvas(modifier.fillMaxSize().clipToBounds()) { val f = web.frame ?: return@Canvas; val k = maxOf(size.width / f.width, size.height / f.height); val w = f.width * k; val h = f.height * k
        drawIntoCanvas { it.nativeCanvas.drawImageRect(f, Rect.makeWH(f.width.toFloat(), f.height.toFloat()), Rect.makeXYWH((size.width - w) / 2, (size.height - h) / 2, w, h), FilterMipmap(FilterMode.LINEAR), null, true) } } }
