import re
GERAL=[
 (r'\.nativeKeyEvent\b','.tv'),
 (r'^import android\.(annotation|Manifest|app\.(?!Application)|content\.(?!Context|SharedPreferences)|speech|webkit|widget|media|graphics|provider|view\.(?!KeyEvent)|os\.(?!SystemClock)|security|text|appwidget).*\n',''),
 (r'^import androidx\.annotation\..*\n',''),(r'^import androidx\.media3\.common\.util\.UnstableApi\n',''),(r'^\s*@OptIn\(UnstableApi::class\)\s*\n',''),(r'@OptIn\(UnstableApi::class\)\s*',''),
 (r'^import androidx\.compose\.ui\.window\.(Dialog|DialogProperties|DialogWindowProvider)\n',''),
 (r'^import androidx\.compose\.foundation\.lazy\.LazyRow\n',''),
 (r'^import androidx\.compose\.ui\.platform\.(LocalContext|LocalView|LocalConfiguration)\n',''),
 (r'androidx\.compose\.ui\.platform\.LocalContext\.current','LocalContext.current'),
 (r'^import androidx\.(activity\.(?!compose\.BackHandler)|core\.).*\n',''),
 (r'^import androidx\.compose\.ui\.viewinterop\.AndroidView\n',''),
 (r'^import androidx\.media3\.ui\..*\n',''),
 (r'^import androidx\.compose\.ui\.res\.painterResource\n',''),(r'androidx\.compose\.ui\.res\.painterResource\(','painterResource('),
 (r'^(package tv\.sintonia\.app\S*)\n',r'\1\nimport tv.sintonia.janela.*\n'),
 (r'coil3\.SingletonImageLoader\.get\(ctx\)','coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE)'),
 (r'ImageRequest\.Builder\(ctx\)','ImageRequest.Builder(coil3.PlatformContext.INSTANCE)'),
 (r'\.allowHardware\(false\)',''),(r'^import coil3\.request\.allowHardware\n',''),
]
AJ={}
def corta(a,b,novo=''):
    def f(t):
        i=t.find(a); j=t.find(b,i+len(a)) if b else len(t)
        if i<0 or j<0: raise SystemExit('corta nao achou: '+a[:70]+' ... '+str(b)[:70])
        return t[:i]+novo+t[j:]
    return f
def re_(a,b,n=None):
    def f(t):
        t2,k=re.subn(a,b,t,flags=re.M|re.S)
        if k==0: raise SystemExit('re nao achou: '+a[:90])
        return t2
    return f
GERAL+=[
 (r'\(androidx\.compose\.ui\.platform\.LocalView\.current\.parent as\? androidx\.compose\.ui\.window\.DialogWindowProvider\)\?\.window\?\.setDimAmount\((\d)f\)',r'Dim(\1f)'),
 (r'^import androidx\.compose\.ui\.text\.font\.Font\n','import androidx.compose.ui.text.platform.Font\n'),
 (r'@android\.annotation\.SuppressLint\("[A-Za-z]+"\)\s*|@SuppressLint\("[A-Za-z]+"\)\s*',''),
]
AJ['App.kt']=[
 ('open class App : Application(), coil3.SingletonImageLoader.Factory {','open class App : Application(), coil3.SingletonImageLoader.Factory {\n    companion object { lateinit var it: App; private val CACHED = setOf("site.api.espn.com", "api.motogp.pulselive.com", "api.themoviedb.org", "api.tvmaze.com", "api.introdb.app", "api.theintrodb.org", "v3-cinemeta.strem.io", "query.wikidata.org", "opensubtitles-v3.strem.io") }\n    init { App.it = this }'),
 (re_(r'\n    private companion object \{ val CACHED[^\n]*',''),None),
 ('KeystoreVault()','WindowsVault()'),
]
AJ['data/Secrets.kt']=[(corta('/** Cifra senhas','/** Erro cuja','''/** Cifra senhas com a proteção do próprio Windows: só a conta desta pessoa, neste computador, consegue abrir. */
class WindowsVault : Vault {
    override fun seal(s: String): String = java.util.Base64.getEncoder().encodeToString(com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(s.toByteArray()))
    override fun open(s: String): String = if (s.isEmpty()) "" else try { String(com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(java.util.Base64.getDecoder().decode(s))) } catch (e: RuntimeException) { throw UserError("Não consegui ler a senha salva. Remova a lista e adicione de novo.") }
}

'''),None)]
AJ['data/Db.kt']=[
 (corta('fun open(c: Context) = ','\n}',''' fun open(c: Context) = Room.databaseBuilder<Db>(java.io.File(c.filesDir, "sintonia.db").path).setDriver(androidx.sqlite.driver.bundled.BundledSQLiteDriver()).setQueryCoroutineContext(kotlinx.coroutines.Dispatchers.IO).build() }
}
/** Várias mudanças de uma vez: ou entram todas, ou nenhuma. */
suspend fun <R> Db.withTransaction(f: suspend () -> R): R = useWriterConnection { it.immediateTransaction { f() } }
private fun fim() {'''),None),
 ('androidx.sqlite.db.SupportSQLiteQuery','RoomRawQuery'),
]
AJ['data/Repo.kt']=[('import androidx.room.withTransaction\n','')]
AJ['player/LivePlayer.kt']=[
 (corta('private class Renderers','/** Só para arquivos','''fun buildPlayer(ctx: Context, net: OkHttpDataSource.Factory, live: Boolean, sound: Sound = Sound(), audio: String = "pt", text: String = "", alone: Boolean = true): ExoPlayer =
    ExoPlayer(live, { net.agent }, { sound.delayUs }).apply { sound.on = ::lateChanged; trackSelectionParameters = trackSelectionParameters.buildUpon().setPreferredAudioLanguages(audio, "pt", "por")
        .apply { if (text.isEmpty()) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) else setPreferredTextLanguage(text) }.build() }

'''),None),
 ('class Sound { @Volatile var delayUs = 0L }','class Sound { var on: () -> Unit = {}; @Volatile var delayUs = 0L; set(v) { field = v; on() } }'),
 (re_(r'^import androidx\.media3\.(datasource\.DefaultDataSource|exoplayer\.(DefaultLoadControl|DefaultRenderersFactory|audio\.\w+|source\.DefaultMediaSourceFactory))\n',''),None),
 ('import androidx.media3.exoplayer.source.ProgressiveMediaSource\n','import androidx.media3.exoplayer.ProgressiveMediaSource\n'),
 ('import androidx.media3.datasource.okhttp.OkHttpDataSource','import androidx.media3.datasource.OkHttpDataSource'),
]
AJ['player/Tape.kt']=[('import androidx.media3.datasource.TransferListener','import androidx.media3.datasource.TransferListener\nimport androidx.media3.datasource.responseHeaders\nimport androidx.media3.datasource.uri')]
AJ['Phone.kt']=[('import android.net.ConnectivityManager\n',''),(re_(r'val m = c\.getSystemService\(ConnectivityManager::class\.java\); return m\.getLinkProperties[^\n]*\}$',r'''return try { java.net.DatagramSocket().use { s -> s.connect(InetAddress.getByName("192.0.2.1"), 9); s.localAddress }.takeIf { it is Inet4Address && !it.isLoopbackAddress && !it.isAnyLocalAddress } } catch (e: IOException) { null } ?: java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress } }'''),None)]
AJ['ui/Kit.kt']=[
 ('.combinedClickable(src, null, onClick = onClick, onLongClick = onLong)','.mouse(focus0, onLong) { runCatching { req.requestFocus() } }.combinedClickable(src, null, onClick = onClick, onLongClick = onLong)'),
 ('override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) =','override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (Hand.mouse) 0f else'),
 ('b.getPixel(','b.getColor('),('android.graphics.Color.alpha(p)','(p ushr 24)'),
 ('val sel = state.selection','val sel = state.selection; if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && sel.start > 0 || e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && sel.end < state.text.length) return@onPreviewKeyEvent false'),
]
AJ['ui/Trailer.kt']=[
 (corta('private class Bridge','/** Manda um comando'),None),(corta('/** Uma página do YouTube já montada','/** O som sobe aos poucos'),None),(corta('/** Deixa uma página pronta','@Composable fun TrailerScreen'),None),
 ('try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${s.key}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) { vm.message = "Este trailer só abre no app do YouTube, que não está instalado." }','if (ctx.open("https://www.youtube.com/watch?v=${s.key}")) vm.message = "Este trailer só abre no site do YouTube. Abri no navegador." else vm.message = "Não consegui abrir este trailer."'),
 ('.background(Color.Black)) {\n        TrailerView','.background(Color.Black).mouseTap({ js("p.getPlayerState()==1?p.pauseVideo():p.playVideo()") })) {\n        TrailerView'),
 (re_(r'private fun darkRows\(b: android\.graphics\.Bitmap\)','private fun darkRows(b: org.jetbrains.skia.Bitmap)'),None),
 ('b.getPixel(x, y)','b.getColor(x, y)'),(re_(r'android\.graphics\.Color\.red\(p\), android\.graphics\.Color\.green\(p\), android\.graphics\.Color\.blue\(p\)','p shr 16 and 255, p shr 8 and 255, p and 255'),None),
]
AJ['ui/Live.kt']=[
 (corta('@Composable private fun PlayerBoxView','@Composable private fun Video(','@Composable private fun PlayerBoxView(p: androidx.media3.common.Player) = Picture(p)\n'),None),
 (corta('@Composable private fun VideoView','@Composable fun LiveScreen','@Composable private fun VideoView(live: LivePlayer, fit: Fit) = Picture(live.player, fit)\n\n'),None),
]
AJ['ui/Player.kt']=[
 (corta('        AndroidView({ ScreenView(it)','        HouseMark(vm)','        Picture(player, fit, Color.Black)\n        if (player.cue.isNotEmpty() && says.isEmpty() && !(controls && panel == null)) Caption(player.cue, vm.subStyle)\n'),None),
]
AJ['GoalWatch.kt']=[]

AJ['Brand.kt']=[
 ('BitmapFactory.decodeFile(file.path)?.asImageBitmap()','try { org.jetbrains.skia.Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap() } catch (e: RuntimeException) { null }'),
 ('m.compress(Bitmap.CompressFormat.PNG, 100, it)','it.write(m.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)'),('image = m.asImageBitmap()','image = m.toComposeImageBitmap()'),
 ('if (!t.renameTo(file)) return false','file.delete(); if (!t.renameTo(file)) return false'),
 (corta('fun shrink(b: ByteArray)','/** O arquivo dentro do que','''fun shrink(b: ByteArray): org.jetbrains.skia.Image? = try { val m = org.jetbrains.skia.Image.makeFromEncoded(b); val s = minOf(1f, EDGE / maxOf(m.width, m.height).toFloat())
            org.jetbrains.skia.Surface.makeRasterN32Premul((m.width * s).toInt().coerceAtLeast(1), (m.height * s).toInt().coerceAtLeast(1)).run { canvas.drawImageRect(m, org.jetbrains.skia.Rect.makeWH(m.width.toFloat(), m.height.toFloat()), org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()), org.jetbrains.skia.SamplingMode.MITCHELL, null, true); makeImageSnapshot() } } catch (e: RuntimeException) { null }
        '''),None),
 (re_(r'^import androidx\.compose\.ui\.graphics\.asImageBitmap\n','import androidx.compose.ui.graphics.toComposeImageBitmap\n'),None)]
AJ['AppVm.kt']=[
 ('getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java).activeNetwork == null','Phone.home(getApplication<Application>()) == null'),
 ('coil3.SingletonImageLoader.get(c).execute(coil3.request.ImageRequest.Builder(c)','coil3.SingletonImageLoader.get(coil3.PlatformContext.INSTANCE).execute(coil3.request.ImageRequest.Builder(coil3.PlatformContext.INSTANCE)'),
 ('note = "O Android não deixou gravar"','note = "O Windows não deixou gravar"'),
]
AJ['Clip.kt']=[
 (corta('        val clip = MediaItem.Clipp','    private var made','        try { Cutter.cut(from, out, start, length, progress = progress) } catch (e: RuntimeException) { throw IOException(e.message, e) }; return Cut(out, false)\n    }\n'),None),
 (corta('    private var made','    /** Quanto de cada canal'),None),
 (re_(r'^import (androidx\.media3|android\.net|kotlin\.coroutines\.resume)[^\n]*\n',''),None)]
AJ['GoalWatch.kt']=[
 (corta('    private fun alarm','    private fun prefs'),None),('.remove(KEY).apply(); c.getSystemService(AlarmManager::class.java).cancel(alarm(c))','.remove(KEY).apply(); GoalClock.stop()'),
 (re_(r'; val m = c\.getSystemService\(AlarmManager::class\.java\)\n[^\n]*\n','\n        GoalClock.at(at)\n'),None),(corta('class GoalReceiver',None),None)]
AJ['data/Db.kt']+=[('androidx.sqlite.db.SimpleSQLiteQuery','RoomRawQuery')]
AJ['ui/Player.kt']+=[('LoudnessEnhancer(player.audioSessionId)','android.media.audiofx.LoudnessEnhancer(player)')]
AJ['ui/Profiles.kt']=[('class Face(val pic: Int','class Face(val pic: String')]
AJ['ui/Kit.kt'][0]=('.combinedClickable(src, null, onClick = onClick, onLongClick = onLong)','.mouse(focused) { runCatching { req.requestFocus() } }.combinedClickable(src, null, onClick = onClick, onLongClick = onLong)')
AJ['ui/Typing.kt']=[(corta('private fun ask() = Intent','/** O que começa a ouvir','') ,None),(corta('    val ctx = LocalContext.current; val tell by rememberUpdatedState(said); val own','/** Para aparelhos que ouvem','    return null\n}\n\n'),None),(corta('/** Para aparelhos que ouvem',None),None)]
AJ['ui/Status.kt']=[('val m = ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }','val m = java.lang.management.ManagementFactory.getOperatingSystemMXBean() as com.sun.management.OperatingSystemMXBean'),
 ('m.lowMemory','m.freeMemorySize < 400_000_000'),('m.availMem','m.freeMemorySize'),('Check("Aparelho"','Check("Computador"'),('Reinicie o aparelho e feche outros aplicativos','Feche outros programas ou reinicie o computador'),('Apague aplicativos ou gravações','Apague arquivos ou gravações'),
 ('· Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}','· ${System.getProperty("os.name")}')]
AJ['ui/Settings.kt']=[(corta('@Composable private fun Widget(vm: AppVm)','@Composable fun SettingsScreen','@Composable private fun Widget(vm: AppVm) {}\n\n'),None),(corta('@Composable private fun Notices(vm: AppVm)','/** As mesmas telas de Esportes','@Composable private fun Notices(vm: AppVm) {}\n'),None)]
AJ['ui/Watch.kt']=[('vm.getApplication()','vm.getApplication<App>()')]
AJ['ui/Trailer.kt']+=[('package tv.sintonia.app.ui\n','package tv.sintonia.app.ui\nimport android.webkit.WebView\n')]
AJ['ui/Watch.kt']+=[(corta('/** A fileira na tela inicial depende',None),None)]
GERAL+=[(r'androidx\.compose\.ui\.window\.Dialog\(','Dialog(')]
AJ['Stage.kt']=[('mutableStateOf<Rect?>','mutableStateOf<java.awt.Rectangle?>')]
AJ['ui/Sports.kt']=[]

AJ['ui/Settings.kt']+=[
 (corta('    if (PHONE) item { Leaving()','    item { Group("Horário da programação")','    item { Group("Janelinha") { Switch("sairmini", Icons.Rounded.PictureInPictureAlt, "Virar janelinha ao minimizar", "O vídeo continua no canto, por cima dos outros programas", vm.leaveMini) { vm.leaveMini = it } } }\n'),None)]

# ---------- mouse, teclado e janela ----------
AJ['App.kt']+=[('.components { add(','.components { add(Smooth.Factory()); add(')]
AJ['ui/Live.kt']+=[
 ('corner: Boolean = false) = Box(Modifier.fillMaxSize()) {\n    Video(live, fit)','corner: Boolean = false, cover: Boolean = corner) = Box(Modifier.fillMaxSize()) {\n    Picture(live.player, fit, cover = cover)'),
 (corta('@Composable private fun Video(live','@Composable fun LiveScreen'),None),
 ('LaunchedEffect(bar, touch) { if (bar) { delay(20_000); shut() } }','LaunchedEffect(bar, touch, Hand.mouse) { if (bar) { delay(if (Hand.mouse) 3_500 else 20_000); shut() } }; val where = LocalWhere.current'),
 ('    Box(Modifier.fillMaxSize().focusRequester(req).onPreviewKeyEvent { k ->\n        val e = k.tv; val down = e.action == KeyEvent.ACTION_DOWN\n        if (guide',
  '''    Box(Modifier.fillMaxSize().onMouse { if (!guide && !tracks && !past && !rec && !card) { bar = true; touch++ } }.wheelDown { shut(); guide = true }.mouseTap({ when { past -> past = false; rec -> rec = false; tracks -> tracks = false; guide -> guide = false; card -> card = false; vm.live.status == LivePlayer.Status.FAILED -> vm.live.again(); bar -> shut(); else -> bar = true } }, { Full.turn(where) })
        .focusRequester(req).onPreviewKeyEvent { k ->
        val e = k.tv; val down = e.action == KeyEvent.ACTION_DOWN
        if (videoKey(k, where)) return@onPreviewKeyEvent true
        if (guide'''),
 ('.onPreviewKeyEvent { touch++; false }) {\n        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp)','.onMouse { touch++ }.wheelDown { shut(); guide = true }.onPreviewKeyEvent { touch++; videoKey(it, where) }) {\n        Row(Modifier.fillMaxWidth().padding(horizontal = 48.dp)'),
 ('items(zap, key = { it.id }) { x -> Box(Modifier.onPreviewKeyEvent { k -> if (k.tv.keyCode == KeyEvent.KEYCODE_DPAD_CENTER && k.tv.action == KeyEvent.ACTION_UP) guide = false; false }) { ChannelRow(vm, x, openEvent, x.id == c.id, onHero = { hero = it }) } }',
  'items(zap, key = { it.id }) { x -> ChannelRow(vm, x, openEvent, x.id == c.id, after = { guide = false }, onHero = { hero = it }) }'),
 ('pick: ((Item) -> Unit)? = null, onHero: (Hero) -> Unit) {','pick: ((Item) -> Unit)? = null, after: () -> Unit = {}, onHero: (Hero) -> Unit) {'),
 ('{ pick?.invoke(c) ?: vm.watch(c) }','{ pick?.invoke(c) ?: run { vm.watch(c); after() } }'),
 ('Row(Modifier.widthIn(max = 340.dp).clip(Pill)','Row(Modifier.mouseTap({ if (shownGame != null) vm.stats(shownGame) else if (shownTwin != null) vm.open(tv.sintonia.app.Screen.Details(shownTwin)) }).widthIn(max = 340.dp).clip(Pill)'),
 ('    if (past && c != null) PastPanel','''    val near = bar && !guide && !tracks && !past && !rec
    BackButton(near || guide || tracks)
    AnimatedVisibility(near && Hand.mouse && zap.size > 1, Modifier.align(Alignment.CenterStart).padding(22.dp), enter = fadeIn(), exit = fadeOut()) { Round1(Icons.Rounded.ChevronLeft, Modifier.onMouse { touch++ }, 46) { move(-1) } }
    AnimatedVisibility(near && Hand.mouse && zap.size > 1, Modifier.align(Alignment.CenterEnd).padding(22.dp), enter = fadeIn(), exit = fadeOut()) { Round1(Icons.Rounded.ChevronRight, Modifier.onMouse { touch++ }, 46) { move(1) } }
    VolumeNote()
    if (past && c != null) PastPanel'''),
 ('        item { act("pausa"','        item { val w = LocalWhere.current; act("cheia", if (Desk.full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (Desk.full) "Sair da cheia" else "Tela cheia") { Full.turn(w) } }\n        item { Box(Modifier.wheelVolume()) { act("volume", Volume.icon, if (Volume.quiet) "Ligar o som" else "Volume ${Volume.shown}%") { Volume.mute() } } }\n        item { act("pausa"'),
]
AJ['ui/Catalog.kt']=[('LiveVideo(vm.live) }','LiveVideo(vm.live, cover = true) }')]
AJ['ui/Player.kt']+=[
 ('    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { touch++; false }) {\n        Picture','''    val where = LocalWhere.current; var hover by remember { mutableStateOf<Float?>(null) }
    fun press() { if (failed) { failed = false; player.prepare() } else if (panel == null && !gallery) toggle() }
    Box(Modifier.fillMaxSize().background(Color.Black).onMouse { touch++; if (panel == null && !gallery && !failed) { still = false; controls = true } }.wheelVolume().onPreviewKeyEvent { k -> touch++
        if (panel != null || gallery) false else if (videoKey(k, where)) true else if (controls && k.tv.keyCode == KeyEvent.KEYCODE_SPACE) { if (k.tv.action == KeyEvent.ACTION_DOWN && k.tv.repeatCount == 0) toggle(); true } else false }) {
        Picture'''),
 ('Box(Modifier.fillMaxSize().focusRequester(req).onPreviewKeyEvent { k ->\n            val e = k.tv; val down = e.action == KeyEvent.ACTION_DOWN\n            if (controls)','Box(Modifier.fillMaxSize().mouseTap(::press) { Full.turn(where) }.focusRequester(req).onPreviewKeyEvent { k ->\n            val e = k.tv; val down = e.action == KeyEvent.ACTION_DOWN\n            if (controls)'),
 ('Focusable("barra", { toggle() }, Modifier.padding(top = 10.dp).fillMaxWidth().onPreviewKeyEvent','SeekTip(hover, total)\n                    Focusable("barra", { toggle() }, Modifier.padding(top = 10.dp).fillMaxWidth().slide({ hover = it }) { if (total > 0) { val t = (it * total).toLong().coerceAtMost(total - 1_000); player.seekTo(t); pos = t } }.onPreviewKeyEvent'),
 ('                        Tool("info",','                        Tool("cheia", if (Desk.full) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, if (Desk.full) "Sair da tela cheia" else "Tela cheia") { Full.turn(where) }\n                        VolumeBar { i, l, go -> Tool("volume", i, l, click = go) }\n                        Tool("info",'),
 ('panel == null) Row(Modifier.align(Alignment.BottomEnd).padding(48.dp).clip(Pill)','panel == null) Row(Modifier.align(Alignment.BottomEnd).padding(48.dp).mouseTap({ hop() }).clip(Pill)'),
 ('        AnimatedVisibility(gallery,','        BackButton(controls || panel != null); VolumeNote()\n        AnimatedVisibility(gallery,'),
 ('    Box(Modifier.fillMaxSize().background(Ink.ink).focusRequester(req).onPreviewKeyEvent','    Box(Modifier.fillMaxSize().background(Ink.ink).mouseTap({ at?.let { (i, _) -> if (i.kind == tv.sintonia.app.data.Kind.LIVE) go { vm.watch(i) } else go { vm.open(Screen.Details(i)) } } }).focusRequester(req).onPreviewKeyEvent'),
]
AJ['ui/Root.kt']=[('            if (vm.mini && top != Screen.Live && top !is Screen.Play) Box(','            if (menu.none { it.screen == top } && top !is Screen.Play && top !is Screen.Trailer && !vm.fullscreen) BackButton(true, Modifier.padding(12.dp))\n            if (vm.mini && top != Screen.Live && top !is Screen.Play) Box('),
 ('.clip(Round).background(Color.Black)) {\n                val f = vm.film','.clip(Round).background(Color.Black).mouseTap({ vm.growMini() })) {\n                val f = vm.film')]
# No computador se digita direto no campo: sem as letras na tela.
AJ['ui/Search.kt']=[
 ('hint = "Pesquisar", onDone = { keep() }) }','hint = "Pesquisar", first = n == 0, onDone = { keep() }) }'),
 (corta('            Column(Modifier.padding(top = 10.dp).onPreviewKeyEvent { k ->','            Column(Modifier.padding(top = 9.dp).focusGroup()) { tips'),None),
 (re_(r'\.take\(4\) \}$','.take(10) }'),None),
 ('"Animes", "Documentários"))).distinctBy { Titles.norm(it) }.take(4)','"Animes", "Documentários"))).distinctBy { Titles.norm(it) }.take(10)'),
]
AJ['ui/Settings.kt']+=[('if (phone == null && !PHONE) Btn("Digitar pelo celular"','if (false) Btn("Digitar pelo celular"')]
# Palavras: controle remoto e TV viram mouse, teclado e computador.
TEXTO=[
 ("Versão desta TV","Versão deste computador"),("Na TV: corridas e programas","Nos canais: corridas e programas"),
 ('Combinado: vou gravar $title. Deixe o aparelho ligado na tomada.','Combinado: vou gravar $title. Deixe o computador ligado.'),
 ('Aperte OK para terminar','Clique ou aperte Enter para terminar'),('Falta espaço no aparelho','Falta espaço no computador'),('Falta espaço na TV','Falta espaço no computador'),
 ('A internet da TV caiu','A internet do computador caiu'),('Confira a internet da TV','Confira a internet do computador'),('e a internet da TV','e a internet do computador'),
 ('e segure OK para ir e voltar entre os dois','e segure Enter para ir e voltar entre os dois'),
 ('O app continua como estava','O programa continua como estava'),('código que está na TV','código que está na tela do computador'),('Olhe a TV.','Olhe a tela do computador.'),('Enviar para a TV','Enviar para o computador'),('Imagem para a TV','Imagem para o computador'),
 ('Deixe a TV nesta tela','Deixe o computador nesta tela'),('A TV não consegue sair para a internet','O computador não consegue sair para a internet'),('word("a sua TV"','word("o seu computador"'),
 ('O aparelho está apertado','O computador está apertado'),('Internet, provedor e aparelho','Internet, provedor e computador'),('O aparelho folgou','O computador folgou'),('O aparelho está sobrecarregado','O computador está sobrecarregado'),
 ('Não é o aplicativo nem','Não é o programa nem'),('Aperte de novo','Clique de novo'),('a rede da TV','a rede do computador'),('Wi-Fi da TV','Wi-Fi do computador'),
 ('aperte OK bem na hora','clique nela bem na hora'),('Aperte OK para agendar ou','Clique para agendar ou'),('Aperte OK para agendar:','Clique para agendar:'),('Aperte OK para escolher','Clique para escolher'),('Aperte OK para ver','Clique para ver'),
 ('Aperte OK de novo','Clique de novo'),('OK cancela o lembrete','Clique para cancelar o lembrete'),('segure OK em um','clique e segure em um'),('Segure OK em um','Clique e segure em um'),
 
 ('Suba ou desça com as setas. OK solta no lugar, Voltar desfaz.','Suba ou desça com as setas. Clique ou Enter solta no lugar, Esc desfaz.'),('OK pega para mudar de lugar. Segure OK para mais opções.','Clique para mudar de lugar. Segure para mais opções.'),
 ('OK tenta de novo. Esquerda ou direita troca de canal.','Clique para tentar de novo. As setas trocam de canal.'),('OK termina e envia','Enter termina e envia'),('Segure OK para voltar a','Segure Enter para voltar a'),
 ('OK abre, segure para tirar','clique abre, segure para tirar'),('OK abre em tela cheia','clique para tela cheia'),('até sair do app','até fechar o programa'),('formato que a TV não aceita. OK tenta de novo.','formato que o programa não aceita. Clique para tentar de novo.'),
 (' · a TV não aceita',' · não suportada'),('Esta TV não permite','O computador não permite'),('"OK: $hint"','"Enter: $hint"'),('"Voltar: retomar $title"','"Esc: retomar $title"'),('ao abrir o app','ao abrir o programa'),('Quem usa este aparelho','Quem usa este computador'),('Quem fechar o app','Quem fechar o programa'),
 ('Qualquer botão volta.','Qualquer tecla ou clique volta.'),('Aparece mesmo com outro aplicativo aberto','Aparece mesmo com outro programa aberto'),('na TV",','no computador",'),
 ('do provedor ou do aparelho','do provedor ou do computador'),('O app descobre','O programa descobre'),('a internet ou o aparelho ficarem','a internet ou o computador ficarem'),('Continuar assistindo desta TV','Continuar assistindo deste computador'),('Sem ela o app já funciona','Sem ela o programa já funciona'),
 ('Sobre o aplicativo','Sobre o programa'),('O aplicativo não fornece','O programa não fornece'),('OK mostra ou esconde','Clique para mostrar ou esconder'),
 ('"OK continua"','"Espaço continua"'),('◀ ▶ 30 s   ·   OK pausa   ·   Voltar: ao vivo','◀ ▶ 30 s   ·   Espaço pausa   ·   Esc: ao vivo'),('Usa a memória da TV o tempo todo','Usa o disco do computador o tempo todo'),
 ('Para gravar com a TV apagada, o aparelho precisa continuar na tomada e com internet.','Para gravar, o computador precisa estar ligado e com internet. O Sintonia pode ficar fechado ao lado do relógio.'),
 ('"da TV"','"do computador"'),
 ('T("OK", 11.sp, C.ink, true)','T(if (Hand.mouse) "Clique" else "Enter", 11.sp, C.ink, true)'),
]
AJ.setdefault('ui/Details.kt',[]).extend([('{ UpHint("Seta para cima: trailer em tela cheia") }','{ Box(Modifier.mouseTap({ theater = true })) { UpHint("Trailer em tela cheia: clique ou seta para cima") } }')])

# ---------- multitelas do Windows ----------
AJ['ui/Root.kt']+=[('Screen.Multi -> MultiScreen(vm)','Screen.Multi -> WallHome(vm)'),('Tab(Screen.Sports, "Esportes", Icons.Rounded.SportsSoccer),','Tab(Screen.Sports, "Esportes", Icons.Rounded.SportsSoccer), Tab(Screen.Multi, "Multitelas", Icons.Rounded.GridView),')]
AJ['AppVm.kt']=AJ.get('AppVm.kt',[])+[('private suspend fun playOf','suspend fun playOf')]

# ---------- 2.1: tamanho de computador, voltar, arrastar e bolinha ----------
AJ['ui/Live.kt']+=[
 ('else if (bar) shut() else if (guide)','else if (bar && !Hand.mouse) shut() else if (guide)'),('else if (vm.live.shifted) vm.live.live()','else if (vm.live.shifted && !Hand.mouse) vm.live.live()'),
 ('Row(Modifier.fillMaxSize().padding(start = 84.dp, top = 262.dp))','Row(Modifier.fillMaxSize().wheelTo(rows).padding(start = 84.dp, top = low(262.dp)))'),
 ('Row(Modifier.fillMaxSize().padding(start = 34.dp, top = 262.dp))','Row(Modifier.fillMaxSize().padding(start = 34.dp, top = low(262.dp)))'),
 ('LazyColumn(Modifier.fillMaxSize().focusRequester(door)','LazyColumn(Modifier.fillMaxSize().softTop(rows).focusRequester(door)'),
 # com o mouse, passar por cima de uma categoria não troca os canais: só o clique
 ('{ if (on) full() else pick(c) }','{ if (on && !Hand.mouse) full() else pick(c) }'),('onFocus = { enter(); pick(c) }','onFocus = { if (!Hand.mouse) { enter(); pick(c) } }'),
 ('Buscando os destaques da semana…','Buscando os destaques…'),('"DESTAQUE DA SEMANA"','"DESTAQUE"')]
AJ['ui/Player.kt']+=[('controls -> controls = false','controls && !Hand.mouse -> controls = false')]
AJ['ui/Catalog.kt']+=[
 (re_(r'^(package tv\.sintonia\.app\.ui)\n',r'\1\nimport androidx.compose.material.icons.rounded.ChevronLeft\nimport androidx.compose.material.icons.rounded.ChevronRight\n'),None),
 ('"DESTAQUE DA SEMANA"','"DESTAQUE"'),('RowSpec("Destaques da semana"','RowSpec("Destaques"'),
 ('.fillMaxSize().padding(top = 268.dp), state = state','.fillMaxSize().wheelTo(state).padding(top = low(268.dp)).softTop(state), state = state'),
 ('Box(Modifier.fillMaxWidth().height(408.dp))','Box(Modifier.fillMaxWidth().height(low(408.dp, .72f)))'),('.fillMaxWidth().height(540.dp)','.fillMaxWidth().height(low(540.dp, 1f))'),
 ('delay(4_500); if (state.canScrollForward)','delay(4_500); if (Rolled.recent(state)) continue; if (state.canScrollForward)'),
 ('repeat(24) { delay(14_000); if (','repeat(24) { delay(14_000); if (Hand.mouse) return@repeat; if ('),
 ('page % count, count, Modifier.fillMaxSize(),','page % count, count, Modifier.fillMaxSize().pull { d, _ -> if (count > 1 && kotlin.math.abs(d) > 60f) { onStar = true; page = Math.floorMod(page + if (d < 0) 1 else -1, count) } },'),
 ('Arrangement.spacedBy(6.dp)) { repeat(count) { Box(Modifier.size(if (it == page) 22.dp else 6.dp, 6.dp).clip(Pill).background(if (it == page) C.text else C.text.copy(alpha = .55f))) } }',
  'Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { if (Hand.mouse) Round1(androidx.compose.material.icons.Icons.Rounded.ChevronLeft, Modifier.padding(end = 6.dp), 28) { go(Math.floorMod(page - 1, count)) }; repeat(count) { n -> Box(Modifier.size(if (n == page) 22.dp else 6.dp, 6.dp).clip(Pill).background(if (n == page) C.text else C.text.copy(alpha = .55f)).mouseTap({ go(n) })) }; if (Hand.mouse) Round1(androidx.compose.material.icons.Icons.Rounded.ChevronRight, Modifier.padding(start = 6.dp), 28) { go((page + 1) % count) } }'),
]
# A fileira de cartazes que se abrem: com o mouse, passar por cima abre o cartaz no lugar; quem anda são as setas e o arrasto.
AJ['ui/Big.kt']=[
 ('    androidx.compose.ui.layout.Layout({','    val fits = ((LocalRoom.current.width - 92.dp - OPEN) / (SHUT + GAP)).toInt() + 1; val end = (list.size - fits).coerceAtLeast(0)\n    var base by rememberSaveable { mutableIntStateOf(at) }; LaunchedEffect(at, Hand.mouse) { if (!Hand.mouse) base = at }; val roll = animateFloatAsState(base.toFloat(), spring(Spring.DampingRatioNoBouncy, 170f, .001f), label = "rolo")\n    fun turn(n: Int) { base = (base + n).coerceIn(0, maxOf(end, 0)) }\n    Sides(base > 0, base < end, 72.dp, 6.dp, { turn(it * maxOf(1, fits - 1)) }) { androidx.compose.ui.layout.Layout({'),
 ('Modifier.onFocusChanged { inside = it.hasFocus }.focusRestorer().focusGroup().fillMaxWidth().height(212.dp)','Modifier.pull { d, _ -> turn(-Math.round(d / 190f).let { n -> if (n == 0) (if (d > 40) 1 else if (d < -40) -1 else 0) else n }) }.onFocusChanged { inside = it.hasFocus }.focusRestorer().focusGroup().fillMaxWidth().height(212.dp)'),
 ('var x = 92.dp.toPx() - pos.value * (shut + gap)','var x = 92.dp.toPx() - roll.value * (shut + gap)'),
 ('x += it.width + gap } }\n    }\n','x += it.width + gap } }\n    } }\n'),
]
AJ['ui/Kit.kt']+=[('BasicTextField(state, Modifier.fillMaxWidth()','BasicTextField(state, Modifier.fillMaxWidth().textMouse()')]
AJ['ui/Catalog.kt']+=[('containerSize: Float) = offset - if (tall[0]) b else a','containerSize: Float) = if (Hand.mouse) 0f else offset - if (tall[0]) b else a'),('containerSize: Float) = if (onStar) offset','containerSize: Float) = if (Hand.mouse) 0f else if (onStar) offset')]
AJ['ui/Details.kt']+=[('containerSize: Float) = if (onTop)','containerSize: Float) = if (Hand.mouse) 0f else if (onTop)')]
AJ['ui/Sports.kt']+=[('containerSize: Float) = when { offset','containerSize: Float) = if (Hand.mouse) 0f else when { offset')]
AJ['ui/Search.kt']+=[('GridCells.Fixed(5)','GridCells.Adaptive(104.dp)'),('else GridCells.Fixed(7)','else GridCells.Adaptive(108.dp)')]

# ---------- 2.2: Sintonia Windows ----------
AJ['AppVm.kt']+=[('mini = true; tab(to); floatTip() }','mini = true; tab(to); floatTip(); if (to == Screen.Home) message = "O canal está na janelinha. Pode minimizar o Sintonia que ela continua." }')]
AJ['ui/Root.kt']+=[
 (corta('            if (vm.mini && top != Screen.Live && top !is Screen.Play) Box(','        Overlays(vm, gate)','            FullButton(top !is Screen.Play && top !is Screen.Trailer && !vm.fullscreen)\n        }\n'),None),
 ('else 24.dp, end = 32.dp)','else 24.dp, end = 64.dp)'),
 ('    asking?.let { h ->','    var seek by remember { mutableStateOf<Highlight?>(null) }; seek?.let { WhereBox(vm, it) { seek = null } }\n    asking?.let { h ->'),
 ('                    if (h.channel == null && h.maybe.isNotEmpty()) {','                    if (h.game != null && !vm.kids) op("procurar", "Escolher outro canal", h.channel == null && !future && h.maybe.isEmpty()) { asking = null; seek = h }\n                    if (h.channel == null && h.maybe.isNotEmpty()) {'),
 ('            h.maybe.isNotEmpty() -> asking = h\n','            h.maybe.isNotEmpty() -> asking = h\n            h.game != null && !vm.kids -> seek = h\n'),
]
AJ['ui/Live.kt']+=[
 ('StatusText(vm, Modifier.align(Alignment.TopEnd).padding(32.dp))','StatusText(vm, Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 64.dp))'),
 ('Row(Modifier.align(Alignment.TopEnd).padding(32.dp, if','Row(Modifier.align(Alignment.TopEnd).padding(end = if (bar) 72.dp else 32.dp, top = if'),
 # a barra espera mais e não some com o mouse em cima dela
 ('LaunchedEffect(bar, touch, Hand.mouse) { if (bar) { delay(if (Hand.mouse) 3_500 else 20_000); shut() } }','var hold by remember { mutableStateOf(false) }; LaunchedEffect(bar) { if (!bar) hold = false }\n    LaunchedEffect(bar, touch, Hand.mouse, hold) { if (bar) { delay(if (Hand.mouse && !hold) 6_000 else 20_000); shut() } }'),
 ('tip = true; delay(5_000); tip = false','tip = true; delay(20_000); tip = false'),
 ('delay(15_000); card = false','delay(40_000); card = false'),
 ('val clear = tip && !card && !guide && !tracks && !bar && !past','val clear = (tip || bar) && !card && !guide && !tracks && !past'),
 ('Row(Modifier.mouseTap({ if (shownGame != null) vm.stats(shownGame)','Row(Modifier.holding { hold = it; if (it) { bar = true; touch++ } }.onMouse { bar = true; touch++ }.pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand).mouseTap({ if (shownGame != null) vm.stats(shownGame)'),
 ('.widthIn(max = 340.dp).clip(Pill).background(Color(0xD91C212B)).padding(start = 4.dp, top = 3.dp, end = 11.dp, bottom = 3.dp), Arrangement.spacedBy(6.dp)','.widthIn(max = 460.dp).clip(Pill).background(Color(0xF01C212B)).padding(start = 7.dp, top = 6.dp, end = 15.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp)'),
 ('Box(Modifier.size(15.dp).clip(Pill).background(C.text), Alignment.Center) { Ico(Icons.Rounded.KeyboardArrowUp, 13.dp, C.ink) }\n            T(lastTip[0], 10.sp, C.dim); T(lastTip[1], 10.sp, bold = true)','Box(Modifier.size(20.dp).clip(Pill).background(C.text), Alignment.Center) { Ico(if (Hand.mouse) Icons.Rounded.PlayArrow else Icons.Rounded.KeyboardArrowUp, 16.dp, C.ink) }\n            T(lastTip[0], 13.sp, C.dim); T(lastTip[1], 13.sp, bold = true)'),
 ('{ lastFilm(twin)?.let { FilmCard(vm, it) } }','{ lastFilm(twin)?.let { x -> Box(Modifier.pointerHoverIcon(androidx.compose.ui.input.pointer.PointerIcon.Hand).mouseTap({ card = false; vm.open(tv.sintonia.app.Screen.Details(x)) })) { FilmCard(vm, x) } } }'),
 ('.onMouse { touch++ }.wheelDown { shut(); guide = true }.onPreviewKeyEvent { touch++; videoKey(it, where) }','.holding { hold = it }.onMouse { touch++ }.wheelDown { shut(); guide = true }.onPreviewKeyEvent { touch++; videoKey(it, where) }'),
 ('    BackButton(near || guide || tracks)\n','    BackButton(near || guide || tracks)\n    FullButton(near && Hand.mouse, Modifier.padding(22.dp))\n'),
 ('item { Box(Modifier.wheelVolume()) { act("volume", Volume.icon, if (Volume.quiet) "Ligar o som" else "Volume ${Volume.shown}%") { Volume.mute() } } }','item { VolumeTiles() }'),
 (re_(r'^(package tv\.sintonia\.app\.ui)\n',r'\1\nimport androidx.compose.ui.input.pointer.pointerHoverIcon\n'),None),
]
AJ['ui/Sports.kt']+=[
 ('val have = h.channel != null;','val have = Near.sure(h);'),
 (re_(r'^private fun where\(h: Highlight\)[^\n]*',r'private fun where(h: Highlight) = Near.where(h)'),None),
 ('.distinctBy { it.id }.take(3); val tv = h.game.tv','.distinctBy { it.id }.take(3); val tv = h.game.tv; val near = if (state == "post") emptyList() else Near.of(h); val shownNear = if (watch.isEmpty() || h.channel != null && !Near.sure(h)) near.take(3 - watch.size) else emptyList()\n                var seek by remember { mutableStateOf(false) }; if (seek) WhereBox(vm, h) { seek = false }'),
 ('(if (watch.isEmpty()) ". Nenhum deles está na sua lista." else "")','(if (watch.isNotEmpty() && shownNear.isEmpty()) "" else if (near.isNotEmpty()) ". Na sua lista há ${(watch + near).size} ${if ((watch + near).size == 1) "canal" else "canais"} de nome parecido:" else ". Nenhum deles está na sua lista.")'),
 ('                        // Com o jogo na janelinha','                        shownNear.forEachIndexed { i, c -> Btn(c.name, Icons.Rounded.PlayArrow, primary = !future && i == 0, first = !future && i == 0, id = "perto${c.id}") { vm.watch(c) } }\n                        if (state != "post" && !vm.kids) Btn(if (near.size > shownNear.size) "Mais canais (${near.size - shownNear.size})" else "Procurar canal", Icons.Rounded.Search, first = !future && watch.isEmpty() && near.isEmpty(), id = "procurar") { seek = true }\n                        // Com o jogo na janelinha'),
 ('first = watch.isEmpty(), id = "painel"','id = "painel"'),
 ('if (vm.mini) 195.dp else 70.dp).toPx()','70.dp).toPx()'),('else if (vm.mini) 195.dp else 70.dp)','else 70.dp)'),
]
AJ['ui/Catalog.kt']+=[
 ('when { h.channel != null -> "No canal','when { h.channel != null && Near.sure(h) -> "No canal'),
 ('h.maybe.isNotEmpty() -> "Costuma','h.channel != null || h.maybe.isEmpty() && Near.of(h).isNotEmpty() -> "Passa em ${h.game!!.tv.take(2).joinToString(" e ")}. Há ${Near.all(h).size} canais de nome parecido na sua lista. Clique para escolher."; h.maybe.isNotEmpty() -> "Costuma'),
 ('T(h.channel?.name ?: if (h.maybe.isNotEmpty()) "Canal a confirmar" else "", 11.sp','T(h.channel?.name?.takeIf { Near.sure(h) } ?: if (h.game?.tv.orEmpty().isNotEmpty()) Near.where(h) else if (h.maybe.isNotEmpty()) "Canal a confirmar" else "", 11.sp'),
]
# Com o mouse, os botões do filme ficam parados: o nome aparece embaixo do botão, sem empurrar os vizinhos.
AJ['ui/Player.kt']+=[
 ('click: () -> Unit) = Focusable("t$id", click, shape = Pill, first = first) { f ->\n    Row(','click: () -> Unit) = Box { var lit by remember { mutableStateOf(false) }\n    Focusable("t$id", click, shape = Pill, first = first) { f -> LaunchedEffect(f) { lit = f }\n    Row('),
 ('if (f) T(label, 13.sp, Ink.ink, true) }\n}','if (f && !Hand.mouse) T(label, 13.sp, Ink.ink, true) }\n    }\n    if (lit && Hand.mouse) Box(Modifier.align(Alignment.BottomCenter).layout { m, _ -> val p = m.measure(androidx.compose.ui.unit.Constraints()); layout(0, 0) { p.place(-p.width / 2, 3.dp.roundToPx()) } }) { T(label, 12.sp, bold = true) }\n}'),
 ('import androidx.compose.ui.layout.ContentScale','import androidx.compose.ui.layout.ContentScale\nimport androidx.compose.ui.layout.layout'),
 ('BackButton(controls || panel != null); VolumeNote()','BackButton(controls || panel != null); VolumeNote(); FullButton(controls && panel == null && Hand.mouse, Modifier.padding(22.dp))'),
]
AJ['ui/Sports.kt']+=[('Focusable("preferencias", { tune = true }, shape','Focusable("preferencias", { tune = true }, Modifier.padding(end = 34.dp), shape')]

# ---------- 2.3: gravar e guardar no computador ----------
AJ['AppVm.kt']+=[
 ('private fun awaitSnip(id: Long) { snipping?.cancel()','private fun awaitSnip(id: Long) { Keep.phone += id; snipping?.cancel()'),
 ('else "Gravando $title." }','else "Gravando $title. Para terminar antes, clique em Gravar de novo." }'),
 ('else "Gravação encerrada." }','else "Gravação encerrada. Guardando o vídeo…" }'),
]
AJ['ui/Watch.kt']+=[
 ('"Parar e guardar" to { vm.stopRecording(on.rec); Unit }, old, "Ver','"Parar e guardar no computador" to { if (on.tape.size < 1_500_000) vm.message = "Está começando a gravar. Espere mais uns segundos." else vm.stopRecording(on.rec); Unit }, old, "Ver'),
 ('        listOfNotNull(if (isRadio(c)) null else word("Gravar trecho','        listOfNotNull("Gravar e guardar no computador, em ${free?.let { Keep.label(it.dir) } ?: "Downloads"}" to rec(7_200_000L), if (isRadio(c)) null else word("Gravar trecho'),
 ('"${day(r.start, now)}, ${Recorder.size(r.bytes)}"; else','if (Keep.now == r.id) "Preparando o vídeo, ${Keep.done}%" else "${day(r.start, now)}, ${Recorder.size(r.bytes)}"; else'),
 ('"Assistir" to { vm.playRecording(r); Unit }, word','"Assistir" to { vm.playRecording(r); Unit }, if (r.file.endsWith(".mp4")) "Mostrar na pasta" to { Keep.show(java.io.File(r.file)) } else "Guardar no computador, em Downloads" to { if (Keep.now == r.id) vm.message = "Já estou preparando este vídeo." else Keep.copy(r) }, word'),
]
AJ['ui/Send.kt']=AJ.get('ui/Send.kt',[])+[
 ('T(word("Enviar para o celular", "Compartilhar"), 21.sp','T("Enviar para o celular ou guardar um trecho", 21.sp'),
 ('primary = true, id = "enviacodigo") { make() }; Btn("Voltar"','primary = true, id = "enviacodigo") { make() }; Btn("Guardar no computador", Icons.Rounded.Download, id = "guardatrecho") { if (busy == null && total > 0) { Keep.copy(r, start, len?.takeIf { start + it < total }); close() } }; Btn("Voltar"'),
]
# Os episódios dentro do vídeo são os mesmos da página da série.
AJ['ui/Details.kt']+=[('@Composable private fun EpisodeCard(','@Composable internal fun EpisodeCard(')]
AJ['ui/Player.kt']+=[
 ('        else if (panel != Panel.SAYS) panel?.let { p ->','        else if (panel == Panel.EPISODES) CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { EpisodesOver(vm, s, now, { panel = null }) { n, from -> save(); player.seekTo(n, from); panel = null } }\n        else if (panel != Panel.SAYS) panel?.let { p ->'),
 ('Panel.EPISODES -> itemsIndexed(s.items) { n, e -> Choice(e.subtitle, "", n == index, first = n == index) { if (n != index) { save(); player.seekTo(n, 0) }; panel = null } }','Panel.EPISODES -> Unit'),
]
# Em janela, o vídeo do fundo passava dois pontos para fora do degradê.
AJ['ui/Catalog.kt']=AJ.get('ui/Catalog.kt',[])+[('fillMaxWidth(.78f).fillMaxHeight(.77f).fade(0f to C.ink, .1f','fillMaxWidth(.81f).fillMaxHeight(.77f).fade(0f to C.ink, .13f')]

# ---------- 1.0 beta: atualização pela página do GitHub ----------
AJ['ui/Settings.kt']+=[('if (android.os.Build.VERSION.SDK_INT < 31) "Neste aparelho o Android sempre pergunta antes" else if (vm.updater.alone) "Instala quando você sai do app, sem perguntar" else "Começa a valer depois da primeira atualização pelo botão"','"Baixa quieto e troca a versão quando você fecha o programa"')]
