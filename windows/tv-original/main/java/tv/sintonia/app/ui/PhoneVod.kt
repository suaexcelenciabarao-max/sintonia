package tv.sintonia.app.ui

import android.media.audiofx.LoudnessEnhancer
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.Stage
import tv.sintonia.app.data.*
import tv.sintonia.app.player.*
import tv.sintonia.app.ui.C as Ink

private enum class Pane { MORE, TEXT, LOOK, SAYS, AUDIO, SPEED, EPISODES, INFO }
private val tongue = java.util.Locale("pt", "BR")
private const val TEXT = androidx.media3.common.C.TRACK_TYPE_TEXT; private const val AUDIO = androidx.media3.common.C.TRACK_TYPE_AUDIO

/** Filme ou episódio no celular. O vídeo segue com o app fechado: por isso nada aqui o pausa ao sair, quem decide é a janela do app. */
@OptIn(UnstableApi::class)
@Composable internal fun PhoneVod(vm: AppVm, s: Screen.Play) {
    val ctx = LocalContext.current; val back = remember { vm.takeFilm(s) }; val sound = remember { back?.sound ?: Sound() }; val turn = rememberTurn(true)
    val pip = Stage.pip; val wide = lying() || pip; Immersive(lying() && !pip)
    var failed by remember { mutableStateOf(false) }; var loading by remember { mutableStateOf(back == null) }; var shown by remember { mutableStateOf(back != null) }
    var index by remember { mutableIntStateOf(back?.player?.currentMediaItemIndex ?: s.index) }; var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(s.from) }; var total by remember { mutableLongStateOf(0L) }; var drag by remember { mutableStateOf<Long?>(null) }
    var bars by remember { mutableStateOf(false) }; var touch by remember { mutableIntStateOf(0) }; var lock by remember { mutableStateOf(false) }; var hud by remember { mutableStateOf<Hud?>(null) }; var pane by remember { mutableStateOf<Pane?>(null) }; var sleepy by remember { mutableStateOf(false) }
    var fit by remember { mutableStateOf(Fit.ORIGINAL) }; var speed by remember { mutableFloatStateOf(back?.player?.playbackParameters?.speed ?: 1f) }; var boost by remember { mutableIntStateOf(0) }; var late by remember { mutableIntStateOf((sound.delayUs / 1000).toInt()) }
    var sub by remember { mutableStateOf<SubFile?>(null) }; var says by remember { mutableStateOf<List<Say>>(emptyList()) }; var subLate by remember { mutableLongStateOf(0L) }
    val player = remember { back?.player ?: buildPlayer(ctx.applicationContext, agentFactory(vm.repo.http).setUserAgent(s.agent), false, sound, vm.audioLang, vm.textLang).apply { setMediaItems(s.items.map { mediaItem(it.url) }, s.index, s.from); prepare(); playWhenReady = true } }
    val now = s.items[index]; val next = s.items.getOrNull(index + 1)
    fun save() { val i = s.items[player.currentMediaItemIndex]; vm.saveProgress(i.progress.copy(position = player.currentPosition, duration = player.duration.coerceAtLeast(0), at = System.currentTimeMillis()), s.items.getOrNull(player.currentMediaItemIndex + 1)?.progress) }
    DisposableEffect(Unit) {
        val mine = Stage.Vod(player, s) { save() }; Stage.vod = mine
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { failed = true }
            override fun onMediaItemTransition(m: MediaItem?, reason: Int) { if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && vm.sleepEnd) { player.pause(); vm.fallAsleep(); return }
                if (player.currentMediaItemIndex == index) return; index = player.currentMediaItemIndex; shown = false; pos = 0; total = 0; vm.see(s.item, s.items[index].progress.let { if (it.season > 0) "T${it.season} E${it.number}" else "" }) }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) { if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && old.mediaItemIndex != new.mediaItemIndex) s.items[old.mediaItemIndex].progress.let { vm.saveProgress(it.copy(position = 100, duration = 100, at = System.currentTimeMillis()), s.items[new.mediaItemIndex].progress) } }
            override fun onPlayWhenReadyChanged(on: Boolean, r: Int) { playing = on; if (!on && Stage.vod === mine) save() }
            override fun onPlaybackStateChanged(st: Int) { loading = st == Player.STATE_BUFFERING; if (st == Player.STATE_READY) { failed = false; shown = true }
                // Pode acabar com o app fechado: o serviço precisa saber já que não há mais nada tocando.
                if (st == Player.STATE_ENDED && Stage.vod === mine) { save(); Stage.vod = null; if (vm.sleepEnd) vm.fallAsleep() else vm.back() } }
        }
        player.addListener(l); playing = player.playWhenReady
        // Quem parou tudo pela notificação já guardou o ponto; guardar de novo, com o player parado, estragaria a duração.
        onDispose { player.removeListener(l); val open = Stage.vod === mine; if (open) Stage.vod = null; if (vm.film?.player !== player) { if (open) save(); player.release() } }
    }
    LaunchedEffect(Unit) { while (true) { pos = player.currentPosition; total = player.duration.coerceAtLeast(0); delay(500) } }
    // Fora da tela o Compose dorme; o ponto é guardado por uma tarefa que não depende dele.
    DisposableEffect(Unit) { val job = vm.keeping { if (player.isPlaying && Stage.vod?.player === player) save() }; onDispose { job.cancel() } }
    DisposableEffect(boost) { val e = if (boost == 0) null else try { LoudnessEnhancer(player.audioSessionId).apply { setTargetGain(boost * 100); enabled = true } } catch (_: RuntimeException) { vm.message = "Este celular não permite amplificar o som."; null }; onDispose { e?.release() } }
    AutoHide(bars && playing && pane == null && drag == null, touch) { bars = false }
    fun jump(ms: Long) { val t = (player.currentPosition + ms).coerceAtLeast(0).let { if (total > 0) it.coerceAtMost(total - 1_000) else it }; player.seekTo(t); pos = t }
    fun toggle() { if (player.playWhenReady) player.pause() else { if (failed) { failed = false; player.prepare() }; player.play() }; touch++ }
    fun shrink() { Stage.vod = null; vm.shrinkFilm(player, sound, s) }
    val slide = LocalSlide.current; val fast = with(androidx.compose.ui.platform.LocalDensity.current) { 700.dp.toPx() }
    fun glides() = slide != null && !wide && !failed && vm.below() != null
    fun sink() { if (glides()) slide!!.down { shrink() } else shrink() }
    fun pull(y: Float, speed: Float?) { if (glides()) { if (speed == null) slide!!.drag(y) else slide!!.drop(speed, fast) { shrink() } } else if (slide?.on == true) slide.back() else if (speed != null && y > fast / 14) shrink() }
    val meta by produceState(vm.cachedMeta(s.item)) { value = vm.art(s.item) }
    val other by produceState<List<Item>>(emptyList(), s.item.id) { value = vm.versions(s.item) }
    var looking by remember { mutableStateOf(true) }
    val files by produceState<List<SubFile>?>(emptyList(), index, meta?.imdb) { val m = meta ?: return@produceState; if (m.imdb.isEmpty() && m.id > 0) return@produceState; looking = true; value = vm.repo.subtitles.list(m.imdb, now.progress.season, now.progress.number); looking = false }
    val work = rememberCoroutineScope()
    fun choose(f: SubFile, keep: Boolean = false) { work.launch { val l = vm.repo.subtitles.read(f)
        if (l == null) { if (!keep) vm.message = "Não consegui abrir essa legenda. Tente outra opção." }
        else { sub = f; says = l; if (!keep) { subLate = 0; vm.message = "Legenda ligada." }; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(TEXT, true).build() } } }
    var subFor by remember { mutableIntStateOf(index) }
    LaunchedEffect(index) { if (subFor != index) says = emptyList() }
    LaunchedEffect(files) { val old = sub; if (subFor != index && !files.isNullOrEmpty()) { subFor = index; if (old != null) { subLate = 0; files!!.firstOrNull { it.lang == old.lang }.let { if (it == null) sub = null else choose(it, true) } } } }
    var line by remember { mutableStateOf("") }; LaunchedEffect(says) { line = ""; while (says.isNotEmpty()) { line = Subtitles.at(says, player.currentPosition - subLate); delay(80) } }
    val skips by produceState<List<Skip>>(emptyList(), index, meta) { value = emptyList(); meta?.let { value = vm.repo.skips(it, now.progress.season, now.progress.number) } }
    val skip = skips.firstOrNull { total > 0 && pos >= it.start && (it.end ?: total) <= total + 2_000 && pos < (it.end ?: total) - 1_500 }
    val offer = next != null && total > 60_000 && (skip?.kind == Skip.Kind.CREDITS || total - pos < 40_000)
    val hint = when { offer -> "Próximo episódio"; skip?.kind == Skip.Kind.INTRO -> "Pular abertura"; skip?.kind == Skip.Kind.RECAP -> "Pular resumo"; skip != null -> "Pular créditos"; else -> null }
    fun hop() { if (offer) { save(); player.seekToNextMediaItem() } else skip?.let { val t = (it.end ?: total).coerceAtMost(total - 500); player.seekTo(t); pos = t } }
    BackHandler { if (lock) { bars = true; vm.message = "Tela bloqueada. Toque no cadeado para liberar." } else vm.back() }
    if (sleepy && !pip) SleepMenu(vm, if (now.subtitle.isEmpty()) "Quando o filme acabar" else "Quando este episódio acabar", { vm.sleepAtEnd() }) { sleepy = false }
    val base = remember { floatArrayOf(1f) }

    Box(Modifier.fillMaxSize().veil(slide, if (wide) Color.Black else Ink.ink)) {
        Column(Modifier.fillMaxSize()) {
            Box((if (wide) Modifier.fillMaxSize() else Modifier.zIndex(1f).veil(slide, Color.Black).statusBarsPadding().fillMaxWidth().aspectRatio(16f / 9f).sinks(slide)).spotted()) {
                val k = if (pip) .4f else if (wide) .82f else .6f
                AndroidView({ ScreenView(it).apply { this.player = player; setShutterBackgroundColor(android.graphics.Color.BLACK) } }, Modifier.fillMaxSize(), onRelease = { it.player = null }) {
                    it.fit = if (pip) Fit.ORIGINAL else fit; it.subtitleView?.apply { val v = vm.subStyle; setApplyEmbeddedStyles(false); setApplyEmbeddedFontSizes(false); setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, subSizes[v.size].second * k); setBottomPaddingFraction(.05f + v.lift * .026f); alpha = v.alpha / 100f
                        setStyle(androidx.media3.ui.CaptionStyleCompat(subColors[v.color].second.toInt(), if (v.edge == 2) 0xCC000000.toInt() else 0, 0, if (v.edge == 1) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, android.graphics.Color.BLACK, if (v.bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT)) } }
                if (says.isNotEmpty() && !(bars && !pip)) Caption(line, vm.subStyle, k)
                if (!pip) {
                    if (!shown && !failed) { Pic(meta?.backdrop, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(0x99080A0E))) }
                    Touches(Moves({ bars = !bars; touch++ }, { r -> jump(if (r) 10_000 else -10_000); hud = Hud(if (r) Icons.Rounded.Forward10 else Icons.Rounded.Replay10, "10 segundos"); work.launch { delay(600); hud = null } },
                        hold = { h -> if (h) { base[0] = speed; player.setPlaybackSpeed(2f); hud = Hud(Icons.Rounded.FastForward, "2x") } else if (player.playbackParameters.speed != speed) { player.setPlaybackSpeed(speed); hud = null } },
                        side = { x, end -> val t = (player.currentPosition + (x * (total * .25f).coerceIn(60_000f, 600_000f)).toLong()).coerceIn(0, (total - 1_000).coerceAtLeast(0)); if (total > 0) { hud = if (end) null else Hud(if (x > 0) Icons.Rounded.FastForward else Icons.Rounded.FastRewind, clock(t)); if (end) { player.seekTo(t); pos = t } } },
                        pull = ::pull, pinch = { b -> fit = if (b) Fit.FILL else Fit.ORIGINAL; vm.message = "Imagem: ${fit.label}." }), wide, lock, { hud = it }) {
                    if (failed) Column(Modifier.align(Alignment.Center).padding(20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { T("Não consegui reproduzir ${now.title}", 16.sp, bold = true, lines = 2); T("O arquivo pode estar fora do ar ou em um formato que o celular não aceita.", 13.sp, Ink.dim, lines = 2); Btn("Tentar de novo", Icons.Rounded.Refresh, primary = true) { failed = false; player.prepare(); player.play() } }
                    else if ((loading || !shown) && !bars) T("Carregando…", 14.sp, modifier = Modifier.align(Alignment.Center))
                    androidx.compose.animation.AnimatedVisibility(bars && !failed && slide?.on != true, enter = fadeIn(), exit = fadeOut()) { if (lock) Box(Modifier.fillMaxSize().safeDrawingPadding()) { Box(Modifier.align(Alignment.CenterStart).padding(14.dp)) { Dot("Liberar a tela", Icons.Rounded.Lock, 50.dp, bg = Color(0xB30B0D12)) { lock = false } } }
                        else Box(Modifier.fillMaxSize().background(Color(0x80000000)).then(if (wide) Modifier.safeDrawingPadding().padding(horizontal = 8.dp) else Modifier)) {
                            Row(Modifier.fillMaxWidth().padding(4.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) { Dot("Voltar", Icons.Rounded.ArrowBack) { vm.back() }
                                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { if (wide) { T(now.title, 16.sp, bold = true); if (now.subtitle.isNotEmpty()) T(now.subtitle, 12.sp, Ink.dim) } }
                                if (!vm.kids) { Dot("Continuar navegando", Icons.Rounded.KeyboardArrowDown, art = 28.dp) { sink() }; if (Stage.canPip) Dot("Janelinha", Icons.Rounded.PictureInPictureAlt, art = 22.dp) { if (Stage.enter?.invoke() != true) vm.message = "A janelinha abre com o vídeo passando." } }
                                Dot("Legendas", Icons.Rounded.ClosedCaption, art = 23.dp) { pane = Pane.TEXT }; if (wide) Dot("Bloquear a tela", Icons.Rounded.LockOpen, art = 22.dp) { lock = true }; Dot("Mais opções", Icons.Rounded.MoreVert) { pane = Pane.MORE } }
                            Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(if (wide) 48.dp else 28.dp), Alignment.CenterVertically) { val at = if (wide) 54.dp else 46.dp
                                Dot("Voltar 10 segundos", Icons.Rounded.Replay10, at, 32.dp) { jump(-10_000); touch++ }
                                Dot(if (playing) "Pausar" else "Continuar", if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, at + 12.dp, 42.dp, bg = Color(0x59000000)) { toggle() }
                                Dot("Avançar 10 segundos", Icons.Rounded.Forward10, at, 32.dp) { jump(10_000); touch++ } }
                            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { T(clock(drag ?: pos), 12.sp, bold = true); SeekBar(pos, total, Modifier.weight(1f), { drag = it }) { player.seekTo(it); pos = it; touch++ }; T(if (total > 0) clock(total) else "", 12.sp)
                                if (next != null) Dot("Próximo episódio", Icons.Rounded.SkipNext) { save(); player.seekToNextMediaItem() }
                                Dot(if (wide) "Sair da tela cheia" else "Tela cheia", if (wide) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, art = 28.dp) { if (wide) turn.tall() else turn.wide() } }
                        } }
                    if (hint != null && !lock && !failed) Box(Modifier.align(Alignment.BottomEnd).then(if (wide) Modifier.safeDrawingPadding() else Modifier).padding(end = 14.dp, bottom = 50.dp)) { Focusable("pular", ::hop, shape = Pill, bg = Ink.text) { T(hint, 14.sp, Ink.ink, true, modifier = Modifier.padding(18.dp, 10.dp)) } }
                    HudView(hud) }
                }
            }
            if (!wide) LazyColumn(Modifier.fillMaxSize().fades(slide), contentPadding = PaddingValues(bottom = 40.dp)) {
                item { Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) { T(now.title, 21.sp, bold = true, lines = 2); if (now.subtitle.isNotEmpty()) T(now.subtitle, 14.sp, Ink.accent, true, 2); T(now.plot.ifEmpty { meta?.overview.orEmpty() }, 14.sp, Ink.dim, lines = 8); if (vm.shares(s.item)) Box(Modifier.padding(top = 6.dp)) { Btn("Compartilhar", Icons.Rounded.Share) { vm.shareTitle(s.item, now.subtitle, true) } } } }
                if (s.items.size > 1) { item { T("Episódios", 17.sp, bold = true, modifier = Modifier.padding(16.dp, 6.dp)) }
                    itemsIndexed(s.items) { n, e -> Focusable("ep$n", { if (n != index) { save(); player.seekTo(n, 0); player.play() } }, Modifier.fillMaxWidth(), bg = if (n == index) Ink.tileSoft else Color.Transparent) { Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(if (n == index) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, 20.dp, if (n == index) Ink.accent else Ink.dim); T(e.subtitle, 15.sp, bold = n == index, lines = 2) } } } }
            }
        }
        val shut = { pane = null }
        if (!pip) when (pane) {
            Pane.MORE -> Tray("Opções", shut) {
                item { Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
                    Quick(Icons.Rounded.ClosedCaption, "Legendas") { pane = Pane.TEXT }; Quick(Icons.Rounded.Speaker, "Áudio") { pane = Pane.AUDIO }
                    if (vm.shares(s.item)) Quick(Icons.Rounded.Share, "Compartilhar") { pane = null; vm.shareTitle(s.item, now.subtitle, true) }
                    Quick(Icons.Rounded.Bedtime, if (vm.sleepEnd) "No fim" else vm.sleepAt?.let { "às ${hour(it)}" } ?: "Timer", vm.sleepEnd || vm.sleepAt != null) { pane = null; sleepy = true } } }
                item { Block { if (s.items.size > 1) TrayLine(Icons.Rounded.VideoLibrary, "Episódios", more = true) { pane = Pane.EPISODES }
                    TrayLine(Icons.Rounded.Speed, "Velocidade", if (speed == 1f) "Normal" else "${speed}x".replace('.', ','), more = true) { pane = Pane.SPEED }
                    TrayLine(Icons.Rounded.AspectRatio, "Tamanho da imagem", fit.short) { fit = fit.next() }
                    TrayLine(Icons.Rounded.Info, "Informações do vídeo", more = true) { pane = Pane.INFO } } } }
            Pane.TEXT -> Tray("Legendas", shut) { if (sub != null) { item { TrayLine(Icons.Rounded.Sync, "Sincronizar pela fala", hot = true) { pane = Pane.SAYS } }; item { Stepper("Atraso da legenda", "%+.1f s".format(tongue, subLate / 1000f), { subLate -= 100 }) { subLate += 100 } } }
                item { TrayLine(Icons.Rounded.FormatSize, "Tamanho, cor e posição", more = true) { pane = Pane.LOOK } }
                item { T("Do vídeo", 13.sp, Ink.dim, true, modifier = Modifier.padding(top = 8.dp)) }; item { TrackList(player, TEXT) { vm.textLang = it; sub = null; says = emptyList() } }
                texts(files, looking, sub) { choose(it); pane = null } }
            Pane.LOOK -> Tray("Aparência da legenda", { pane = Pane.TEXT }) { item { SubLook(vm.subStyle) { vm.subStyle = it } } }
            Pane.SAYS -> { BackHandler { pane = Pane.TEXT }; Box(Modifier.fillMaxSize().safeDrawingPadding()) { SayList(says, pos - subLate) { subLate = player.currentPosition - it.start; vm.message = "Legenda sincronizada."; pane = null; bars = false } } }
            Pane.AUDIO -> Tray("Áudio", shut) { if (other.isNotEmpty()) { item { Choice(if (Titles.subtitled(s.item)) "Áudio original, legendado" else "Dublado", "Passando agora", true) { pane = null } }; itemsIndexed(other) { _, o -> Choice(if (Titles.subtitled(o)) "Áudio original, legendado" else "Dublado", "Troca e continua deste ponto", false) { save(); val at = player.currentPosition; player.stop(); pane = null; vm.switchTo(o, now.progress, at) } }; item { T("Faixas deste vídeo", 13.sp, Ink.dim, true, modifier = Modifier.padding(top = 8.dp)) } }
                item { TrackList(player, AUDIO) { vm.audioLang = it } }
                item { Stepper("Atraso do áudio", "%.2f s".format(tongue, late / 1000f), { late = (late - 50).coerceAtLeast(-3000); sound.delayUs = late * 1000L }) { late = (late + 50).coerceAtMost(3000); sound.delayUs = late * 1000L } }
                item { Stepper("Amplificação", "$boost dB", { boost = (boost - 2).coerceAtLeast(0) }) { boost = (boost + 2).coerceAtMost(16) } } }
            Pane.SPEED -> Tray("Velocidade", shut) { listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { v -> item { Choice(if (v == 1f) "Normal" else "${v.toString().trimEnd('0').trimEnd('.').replace('.', ',')}x", "", v == speed) { speed = v; player.setPlaybackSpeed(v); pane = null } } } }
            Pane.EPISODES -> Tray("Episódios", shut) { itemsIndexed(s.items) { n, e -> Choice(e.subtitle, "", n == index) { if (n != index) { save(); player.seekTo(n, 0); player.play() }; pane = null } } }
            Pane.INFO -> Tray("Informações", shut) { item { Info(player, now.title, shut) } }
            null -> Unit
        }
    }
}

/** As legendas da internet, por idioma. Só abre um idioma por vez. */
private fun LazyListScope.texts(files: List<SubFile>?, looking: Boolean, picked: SubFile?, pick: (SubFile) -> Unit) {
    item { val langs = remember(files) { Subtitles.byLanguage(files.orEmpty()) }; var open by remember(files) { mutableStateOf(picked?.lang) }
        Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) { T("Da internet", 13.sp, Ink.dim, true)
            if (langs.isEmpty()) T(if (looking) "Buscando legendas na internet…" else if (files == null) "Não consegui buscar legendas na internet agora." else "Nenhuma legenda na internet para este título.", 14.sp, Ink.dim, lines = 2)
            langs.forEach { (l, all) -> TrayLine(if (open == l) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, Subtitles.language(l), "${all.size}", l == picked?.lang) { open = if (open == l) null else l }
                if (open == l) all.take(30).forEachIndexed { n, f -> Choice("Opção ${n + 1}", f.release.replace('.', ' '), f.url == picked?.url) { pick(f) } } } } }
}
