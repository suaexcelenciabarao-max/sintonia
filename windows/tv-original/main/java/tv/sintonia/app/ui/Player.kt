package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import android.media.audiofx.LoudnessEnhancer
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.*
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.sintonia.app.data.Say
import tv.sintonia.app.data.SubFile
import tv.sintonia.app.data.Subtitles
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.Skip
import tv.sintonia.app.player.*
import java.util.Locale
import tv.sintonia.app.ui.C as Ink

private enum class Panel { TEXT, SAYS, AUDIO, SPEED, INFO, EPISODES }

private val br = Locale("pt", "BR")

fun clock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60) }
fun language(tag: String?): String = if (tag == null || tag == "und") "Idioma não informado" else Locale.forLanguageTag(tag).getDisplayLanguage(br).replaceFirstChar { it.uppercase() }
fun codec(mime: String?): String = when (mime) { "audio/ac3" -> "Dolby Digital"; "audio/eac3" -> "Dolby Digital Plus"; "audio/eac3-joc" -> "Dolby Atmos"; "audio/mp4a-latm" -> "AAC"; "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"; "video/avc" -> "H.264"; "video/hevc" -> "H.265"; null -> ""; else -> mime.substringAfter('/').uppercase() }
fun channels(n: Int) = when (n) { 1 -> "Mono"; 2 -> "Estéreo"; 6 -> "5.1"; 8 -> "7.1"; else -> "" }

/** Lista de faixas de um tipo; serve para filmes e para a TV ao vivo. */
@OptIn(UnstableApi::class)
@Composable fun TrackList(player: ExoPlayer, type: Int, picked: (String) -> Unit) {
    var tracks by remember { mutableStateOf(player.currentTracks) }
    DisposableEffect(player) { val l = object : Player.Listener { override fun onTracksChanged(t: Tracks) { tracks = t } }; player.addListener(l); onDispose { player.removeListener(l) } }
    val list = tracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { g to it } }
    val text = type == C.TRACK_TYPE_TEXT
    val any = list.any { (g, i) -> g.isTrackSelected(i) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (text) Choice("Sem legenda", "", !any, first = !any) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, true).build(); picked("") }
        list.forEachIndexed { n, (g, i) ->
            val f = g.getTrackFormat(i); val on = g.isTrackSelected(i)
            Choice(language(f.language) + (f.label?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), if (text) "" else listOf(codec(f.sampleMimeType), channels(f.channelCount)).filter { it.isNotEmpty() }.joinToString(" · ") + if (g.isTrackSupported(i)) "" else word(" · a TV não aceita", " · o celular não aceita"), on, first = on || (!any && !text && n == 0)) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                picked(f.language ?: "und")
            }
        }
        if (list.isEmpty()) T(if (text) "Este vídeo não traz legendas." else "Este vídeo não informa as faixas de áudio.", 14.sp, Ink.dim)
    }
}

@Composable fun Choice(title: String, detail: String, on: Boolean, first: Boolean = false, click: () -> Unit) = Focusable("op$title$detail", click, if (PHONE) Modifier.fillMaxWidth() else Modifier.width(380.dp), shape = if (PHONE) Soft else Round, first = first, bg = if (!PHONE) Ink.tileSoft else if (on) Ink.accent.copy(alpha = .16f) else Color.Transparent) { f ->
    Row(Modifier.fillMaxWidth().padding(14.dp, if (PHONE) 12.dp else 9.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(title, 15.sp, if (f) Ink.ink else Ink.text, true); if (detail.isNotEmpty()) T(detail, 12.sp, if (f) Ink.ink else Ink.dim) }
        if (on) Ico(Icons.Rounded.Check, 18.dp, if (f) Ink.ink else Ink.accent)
    }
}

@Composable private fun Tool(id: String, icon: ImageVector, label: String, first: Boolean = false, click: () -> Unit) = Focusable("t$id", click, shape = Pill, first = first) { f ->
    Row(Modifier.padding(11.dp, 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ico(icon, 24.dp, if (f) Ink.ink else Ink.text); if (f) T(label, 13.sp, Ink.ink, true) }
}

@OptIn(UnstableApi::class)
@Composable fun VodScreen(vm: AppVm, s: Screen.Play) {
    val ctx = LocalContext.current
    // Se este filme estava na janelinha, o vídeo segue de onde está, sem abrir de novo.
    val back = remember { vm.takeFilm(s) }
    val sound = remember { back?.sound ?: Sound() }
    var failed by remember { mutableStateOf(false) }; var loading by remember { mutableStateOf(back == null) }
    var index by remember { mutableIntStateOf(back?.player?.currentMediaItemIndex ?: s.index) }
    var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(s.from) }; var total by remember { mutableLongStateOf(0L) }
    var controls by remember { mutableStateOf(false) }; var panel by remember { mutableStateOf<Panel?>(null) }
    var touch by remember { mutableIntStateOf(0) }
    var fit by remember { mutableStateOf(Fit.ORIGINAL) }
    var speed by remember { mutableFloatStateOf(back?.player?.playbackParameters?.speed ?: 1f) }; var boost by remember { mutableIntStateOf(0) }; var late by remember { mutableIntStateOf(0) }
    /** legenda da internet: qual, as falas e o atraso */
    var sub by remember { mutableStateOf<SubFile?>(null) }; var says by remember { mutableStateOf<List<Say>>(emptyList()) }; var subLate by remember { mutableLongStateOf(0L) }
    /** já apareceu imagem deste vídeo */
    var shown by remember { mutableStateOf(back != null) }
    var still by remember { mutableStateOf(false) }
    val player = remember {
        back?.player ?: buildPlayer(ctx, agentFactory(vm.repo.http).setUserAgent(s.agent), false, sound, vm.audioLang, vm.textLang).apply {
            setMediaItems(s.items.map { mediaItem(it.url) }, s.index, s.from); prepare(); playWhenReady = true
        }
    }
    val now = s.items[index]; val next = s.items.getOrNull(index + 1)
    var sleepy by remember { mutableStateOf(false) }
    if (sleepy) SleepMenu(vm, if (now.subtitle.isEmpty()) "Quando o filme acabar" else "Quando este episódio acabar", { vm.sleepAtEnd() }) { sleepy = false }
    fun save() { val i = s.items[player.currentMediaItemIndex]; val d = player.duration.coerceAtLeast(0); vm.saveProgress(i.progress.copy(position = player.currentPosition, duration = d, at = System.currentTimeMillis()), s.items.getOrNull(player.currentMediaItemIndex + 1)?.progress) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { failed = true }
            override fun onMediaItemTransition(m: MediaItem?, reason: Int) { if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && vm.sleepEnd) { player.pause(); vm.fallAsleep(); return }; index = player.currentMediaItemIndex; shown = false; pos = 0; total = 0; vm.see(s.item, s.items[index].progress.let { if (it.season > 0) "T${it.season} E${it.number}" else "" }) }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                // O episódio terminou sozinho: "continuar" passa a apontar para o próximo.
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && old.mediaItemIndex != new.mediaItemIndex) s.items[old.mediaItemIndex].progress.let { vm.saveProgress(it.copy(position = 100, duration = 100, at = System.currentTimeMillis()), s.items[new.mediaItemIndex].progress) }
            }
            override fun onIsPlayingChanged(on: Boolean) { playing = player.playWhenReady }
            override fun onPlayWhenReadyChanged(on: Boolean, r: Int) { playing = on; if (!on) save() }
            override fun onPlaybackStateChanged(st: Int) { loading = st == Player.STATE_BUFFERING; if (st == Player.STATE_READY) { failed = false; shown = true }; if (st == Player.STATE_ENDED) { save(); if (vm.sleepEnd) vm.fallAsleep() else vm.back() } }
        }
        player.addListener(l)
        val owner = (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle
        val ob = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && vm.film?.player !== player) player.pause() }
        vm.filmLeaving = { if (player.isPlaying) vm.shrinkFilm(player, sound, s) }
        owner?.addObserver(ob)
        onDispose { vm.filmLeaving = null; owner?.removeObserver(ob); if (player.playbackState != Player.STATE_ENDED) save(); if (vm.film?.player === player) player.removeListener(l) else player.release() }
    }
    LaunchedEffect(Unit) { var n = 0; while (true) { pos = player.currentPosition; total = player.duration.coerceAtLeast(0); if (++n % 20 == 0 && player.isPlaying) save(); delay(500) } }
    // Alguns aparelhos não oferecem o amplificador; nesse caso o volume segue normal.
    DisposableEffect(boost) { val e = if (boost == 0) null else try { LoudnessEnhancer(player.audioSessionId).apply { setTargetGain(boost * 100); enabled = true } } catch (_: RuntimeException) { vm.message = word("Esta TV não permite amplificar o som.", "Este celular não permite amplificar o som."); null }; onDispose { e?.release() } }
    LaunchedEffect(controls, panel, touch, playing) { if (controls && panel == null && playing) { delay(5_000); controls = false } }
    LaunchedEffect(controls, playing, touch, panel) { still = false; if (!playing && !failed && panel == null) { delay(5_000); controls = false; still = true } }

    // Pausa longa: a tela vira uma vitrine. Qualquer tecla antes disso recomeça a contagem.
    var gallery by remember { mutableStateOf(false) }
    LaunchedEffect(playing, touch, panel, failed, gallery) { if (!playing && !failed && panel == null && !gallery && vm.showcase) { delay(vm.showcaseAfter); gallery = true } }
    fun jump(ms: Long) { val t = (player.currentPosition + ms).coerceAtLeast(0).let { if (total > 0) it.coerceAtMost(total - 1_000) else it }; player.seekTo(t); pos = t }
    fun toggle() { if (player.playWhenReady) player.pause() else player.play() }
    val meta by produceState(vm.cachedMeta(s.item)) { value = vm.art(s.item) }
    val other by produceState<List<tv.sintonia.app.data.Item>>(emptyList(), s.item.id) { value = vm.versions(s.item) }
    var looking by remember { mutableStateOf(true) }
    val files by produceState<List<SubFile>?>(emptyList(), index, meta?.imdb) { val m = meta ?: return@produceState; if (m.imdb.isEmpty() && m.id > 0) return@produceState; looking = true; value = vm.repo.subtitles.list(m.imdb, now.progress.season, now.progress.number); looking = false }
    val work = rememberCoroutineScope()
    fun choose(f: SubFile, keep: Boolean = false) { work.launch {
        val l = vm.repo.subtitles.read(f)
        if (l == null) { if (!keep) vm.message = "Não consegui abrir essa legenda. Tente outra opção." }
        else { sub = f; says = l; if (!keep) { subLate = 0; vm.message = "Legenda ligada." }; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() }
    } }
    // No próximo episódio, continua com legenda no mesmo idioma.
    var subFor by remember { mutableIntStateOf(index) }
    LaunchedEffect(index) { if (subFor != index) says = emptyList() }
    LaunchedEffect(files) { val old = sub; if (subFor != index && !files.isNullOrEmpty()) { subFor = index; if (old != null) { subLate = 0; files!!.firstOrNull { it.lang == old.lang }.let { if (it == null) sub = null else choose(it, true) } } } }
    var line by remember { mutableStateOf("") }
    LaunchedEffect(says) { line = ""; while (says.isNotEmpty()) { line = Subtitles.at(says, player.currentPosition - subLate); delay(80) } }
    val skips by produceState<List<Skip>>(emptyList(), index, meta) { value = emptyList(); meta?.let { value = vm.repo.skips(it, now.progress.season, now.progress.number) } }
    // Marcações que não cabem neste arquivo são de outra versão do vídeo e ficam de fora.
    val skip = skips.firstOrNull { total > 0 && pos >= it.start && (it.end ?: total) <= total + 2_000 && pos < (it.end ?: total) - 1_500 }
    val offer = next != null && total > 60_000 && (skip?.kind == Skip.Kind.CREDITS || total - pos < 40_000)
    val hint = when { offer -> "próximo episódio"; skip?.kind == Skip.Kind.INTRO -> "pular abertura"; skip?.kind == Skip.Kind.RECAP -> "pular resumo"; skip != null -> "pular créditos"; else -> null }
    fun hop() { if (offer) { save(); player.seekToNextMediaItem() } else skip?.let { val t = (it.end ?: total).coerceAtMost(total - 500); player.seekTo(t); pos = t } }
    BackHandler { when { panel == Panel.SAYS -> panel = Panel.TEXT; panel != null -> panel = null; controls -> controls = false; still -> { still = false; player.play() }; else -> vm.back() } }

    val req = remember { FocusRequester() }
    LaunchedEffect(controls, gallery) { if (!controls && !gallery) runCatching { req.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { touch++; false }) {
        AndroidView({ ScreenView(it).apply { this.player = player; setShutterBackgroundColor(android.graphics.Color.BLACK) } }, Modifier.fillMaxSize(), onRelease = { it.player = null }) {
            it.fit = fit; it.subtitleView?.apply { val v = vm.subStyle; setApplyEmbeddedStyles(false); setApplyEmbeddedFontSizes(false); setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, subSizes[v.size].second.toFloat()); setBottomPaddingFraction(.05f + v.lift * .026f); alpha = v.alpha / 100f
                setStyle(androidx.media3.ui.CaptionStyleCompat(subColors[v.color].second.toInt(), if (v.edge == 2) 0xCC000000.toInt() else 0, 0, if (v.edge == 1) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE, android.graphics.Color.BLACK, if (v.bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT)) }
        }
        HouseMark(vm)
        if (says.isNotEmpty() && !(controls && panel == null)) Caption(line, vm.subStyle)
        // Com os controles escondidos, as setas adiantam e o OK pausa.
        Box(Modifier.fillMaxSize().focusRequester(req).onPreviewKeyEvent { k ->
            val e = k.nativeKeyEvent; val down = e.action == KeyEvent.ACTION_DOWN
            if (controls) return@onPreviewKeyEvent false
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { if (down) { jump(-10_000); controls = true }; true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (down) { jump(10_000); controls = true }; true }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) controls = true; true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                    if (down && e.repeatCount == 0) when { failed -> { failed = false; player.prepare() }; hint != null && player.playWhenReady -> hop(); else -> { toggle(); if (!player.playWhenReady) controls = true } }; true
                }
                else -> false
            }
        }.focusable())
        AnimatedVisibility(!shown && !failed && playing, enter = fadeIn(snap()), exit = fadeOut(tween(500))) { Opening(meta, s.item, now) }
        if (loading && shown && !failed) T("Carregando…", 15.sp, Ink.dim, modifier = Modifier.align(Alignment.Center))
        if (failed) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            T("Não consegui reproduzir ${now.title}", 22.sp, bold = true); T("O arquivo pode estar fora do ar ou em um formato que a TV não aceita. OK tenta de novo.", 15.sp, Ink.dim)
        }
        if (hint != null && playing && !controls && !still && panel == null) Row(Modifier.align(Alignment.BottomEnd).padding(48.dp).clip(Pill).background(Ink.text).padding(20.dp, 11.dp)) { T("OK: $hint", 15.sp, Ink.ink, true) }

        AnimatedVisibility((still || !playing) && !failed && panel == null, enter = fadeIn(), exit = fadeOut()) { PausedCard(vm, s, now, controls) }
        // A barra sai enquanto um painel está aberto; ao voltar, o foco cai no mesmo botão.
        val bar = remember(controls) { FocusMemory() }
        remember(panel) { bar.pending = true; panel }
        AnimatedVisibility(controls && panel == null, enter = fadeIn(), exit = fadeOut()) {
            CompositionLocalProvider(LocalFocusMemory provides bar) {
                Column(Modifier.fillMaxSize().fade(.45f to Color.Transparent, 1f to Ink.ink.copy(alpha = .94f), vertical = true).padding(48.dp, 30.dp), Arrangement.Bottom) {
                    // Pausado, quem mostra o nome é o "Você está assistindo".
                    if (playing) T(now.title, 26.sp, bold = true); if (playing && now.subtitle.isNotEmpty()) T(now.subtitle, 14.sp, Ink.dim)
                    Focusable("barra", { toggle() }, Modifier.padding(top = 10.dp).fillMaxWidth().onPreviewKeyEvent { k ->
                        val e = k.nativeKeyEvent
                        // Segurar a seta acelera o avanço.
                        val step = when { e.repeatCount > 30 -> 60_000L; e.repeatCount > 8 -> 30_000L; else -> 10_000L }
                        when (e.keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> { if (e.action == KeyEvent.ACTION_DOWN) jump(-step); true }; KeyEvent.KEYCODE_DPAD_RIGHT -> { if (e.action == KeyEvent.ACTION_DOWN) jump(step); true }; else -> false }
                    }, focusBg = Color.Transparent) { f ->
                        Box(Modifier.fillMaxWidth().height(22.dp), Alignment.CenterStart) {
                            val part = if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
                            Box(Modifier.fillMaxWidth().height(if (f) 8.dp else 5.dp).clip(Pill).background(Color(0x47FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(if (f) Ink.accent else Ink.text)) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tool("voltar", Icons.Rounded.Replay10, "10 segundos") { jump(-10_000) }
                        Tool("play", if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pausar" else "Continuar", first = true) { toggle() }
                        Tool("avancar", Icons.Rounded.Forward10, "10 segundos") { jump(10_000) }
                        if (next != null) Tool("prox", Icons.Rounded.SkipNext, "Próximo episódio") { save(); player.seekToNextMediaItem() }
                        if (hint != null && !offer) Tool("pular", Icons.Rounded.DoubleArrow, hint.replaceFirstChar { it.uppercase() }) { hop() }
                        Spacer(Modifier.width(18.dp))
                        Tool("legenda", Icons.Rounded.ClosedCaption, "Legendas") { panel = Panel.TEXT }
                        Tool("audio", Icons.Rounded.Speaker, "Áudio") { panel = Panel.AUDIO }
                        Tool("vel", Icons.Rounded.Speed, "Velocidade") { panel = Panel.SPEED }
                        Tool("tela", Icons.Rounded.AspectRatio, "Imagem: ${fit.label}") { fit = fit.next() }
                        if (s.items.size > 1) Tool("eps", Icons.Rounded.VideoLibrary, "Episódios") { panel = Panel.EPISODES }
                        Tool("mini", Icons.Rounded.PictureInPictureAlt, "Janelinha") { vm.shrinkFilm(player, sound, s) }
                        Tool("dormir", Icons.Rounded.Bedtime, if (vm.sleepEnd) "Dormir no fim" else vm.sleepAt?.let { "Dormir às ${hour(it)}" } ?: "Timer para dormir") { sleepy = true }
                        Tool("info", Icons.Rounded.Info, "Informações") { panel = Panel.INFO }
                        Spacer(Modifier.weight(1f))
                        T(clock(pos) + if (total > 0) " / ${clock(total)}" else "", 14.sp)
                    }
                }
            }
        }
        if (panel == Panel.SAYS) CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { SayList(says, pos - subLate) { subLate = player.currentPosition - it.start; vm.message = "Legenda sincronizada."; panel = null; controls = false } }
        if (panel == Panel.TEXT) CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) { Box(Modifier.fillMaxSize().background(Ink.ink.copy(alpha = .88f))) {
            SubPanel(vm.subStyle, { vm.subStyle = it }, files, looking, { TrackList(player, C.TRACK_TYPE_TEXT) { vm.textLang = it; sub = null; says = emptyList() } }, sub == null, sub, subLate, { subLate = it }, { panel = Panel.SAYS }) { choose(it) } } }
        else if (panel != Panel.SAYS) panel?.let { p ->
            CompositionLocalProvider(LocalFocusMemory provides remember(p) { FocusMemory() }) {
                Box(Modifier.fillMaxSize().background(Ink.ink.copy(alpha = .86f))) {
                    LazyColumn(Modifier.width(520.dp).fillMaxHeight(), contentPadding = PaddingValues(56.dp, 40.dp, 20.dp, 60.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { T(when (p) { Panel.TEXT, Panel.SAYS -> "Legendas"; Panel.AUDIO -> "Áudio"; Panel.SPEED -> "Velocidade"; Panel.INFO -> "Informações"; Panel.EPISODES -> "Episódios" }, 26.sp, bold = true, modifier = Modifier.padding(bottom = 8.dp)) }
                        when (p) {
                            Panel.TEXT, Panel.SAYS -> Unit
                            Panel.AUDIO -> {
                                if (other.isNotEmpty()) { val sub = tv.sintonia.app.data.Titles.subtitled(s.item)
                                    item { T("Versão", 15.sp, Ink.dim, true) }
                                    item { Choice(if (sub) "Áudio original, legendado" else "Dublado", "Passando agora", true, first = true) { panel = null } }
                                    itemsIndexed(other) { _, o -> Choice(if (tv.sintonia.app.data.Titles.subtitled(o)) "Áudio original, legendado" else "Dublado", "Troca e continua deste ponto", false) { save(); val at = player.currentPosition; player.stop(); panel = null; vm.switchTo(o, now.progress, at) } }
                                    item { T("Faixas deste vídeo", 15.sp, Ink.dim, true, modifier = Modifier.padding(top = 10.dp)) } }
                                item { TrackList(player, C.TRACK_TYPE_AUDIO) { vm.audioLang = it } }
                                item { Stepper("Atraso do áudio", "%.2f s".format(br, late / 1000f), { late = (late - 50).coerceAtLeast(-3000); sound.delayUs = late * 1000L }) { late = (late + 50).coerceAtMost(3000); sound.delayUs = late * 1000L } }
                                item { Stepper("Amplificação", "$boost dB", { boost = (boost - 2).coerceAtLeast(0) }) { boost = (boost + 2).coerceAtMost(16) } }
                            }
                            Panel.SPEED -> listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { v -> item { Choice(if (v == 1f) "Normal" else "${v.toString().trimEnd('0').trimEnd('.').replace('.', ',')}x", "", v == speed, first = v == speed) { speed = v; player.setPlaybackSpeed(v); panel = null } } }
                            Panel.INFO -> item { Info(player, now.title) { panel = null } }
                            Panel.EPISODES -> itemsIndexed(s.items) { n, e -> Choice(e.subtitle, "", n == index, first = n == index) { if (n != index) { save(); player.seekTo(n, 0) }; panel = null } }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(gallery, enter = fadeIn(tween(900)), exit = fadeOut()) { Showcase(vm, s, now.title) { gallery = false } }
    }
}

@OptIn(UnstableApi::class)
@Composable internal fun Info(player: ExoPlayer, title: String, close: () -> Unit) {
    val v = player.videoFormat; val a = player.audioFormat
    fun rate(b: Int) = if (b > 0) "%.1f Mbps".format(br, b / 1e6) else "Não informada"
    val rows = listOf("Vídeo" to codec(v?.sampleMimeType).ifEmpty { "Não informado" }, "Resolução" to (v?.let { "${it.width} × ${it.height}" } ?: "Não informada"), "Quadros por segundo" to (v?.frameRate?.takeIf { it > 0 }?.let { "%.0f".format(it) } ?: "Não informado"), "Taxa do vídeo" to rate(v?.bitrate ?: -1),
        "Áudio" to listOf(codec(a?.sampleMimeType), channels(a?.channelCount ?: 0)).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Não informado" }, "Idioma do áudio" to language(a?.language))
    Column(Modifier.width(400.dp), Arrangement.spacedBy(10.dp)) {
        T(title, 15.sp, Ink.dim, lines = 2)
        rows.forEach { (k, x) -> Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T(k, 14.sp, Ink.dim); T(x, 14.sp, bold = true) } }
        Btn("Fechar", first = true, id = "ok", onClick = close)
    }
}

/** Enquanto o vídeo não chega: a imagem do título, o nome no meio e "Carregando…". */
@Composable private fun Opening(meta: tv.sintonia.app.data.Meta?, item: tv.sintonia.app.data.Item, now: tv.sintonia.app.PlayItem) = Box(Modifier.fillMaxSize().background(Ink.ink)) {
    Pic(meta?.backdrop, Modifier.fillMaxSize())
    Box(Modifier.fillMaxSize().background(Color(0x99080A0E)))
    val beat by androidx.compose.animation.core.rememberInfiniteTransition(label = "abrindo").animateFloat(.45f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulso")
    Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        TitleArt(meta?.logo, meta?.title ?: item.title, Modifier.size(380.dp, 150.dp), 42.sp, center = true)
        if (now.subtitle.isNotEmpty()) T(now.subtitle, 17.sp, bold = true)
        Box(Modifier.graphicsLayer { alpha = beat }) { T("Carregando…", 16.sp) }
    }
}

/** Vitrine da pausa longa: sugestões da própria lista, uma de cada vez. Voltar fecha e a pausa continua no mesmo ponto. */
@Composable private fun Showcase(vm: AppVm, s: Screen.Play, title: String, close: () -> Unit) {
    val list by produceState<List<Pair<tv.sintonia.app.data.Item, tv.sintonia.app.data.Programme?>>?>(null) { value = vm.showcaseOf(s.item) }
    var n by remember { mutableIntStateOf(0) }; var touch by remember { mutableIntStateOf(0) }
    BackHandler(onBack = close)
    LaunchedEffect(list) { if (list?.isEmpty() == true) close() }
    LaunchedEffect(n, touch, list) { if (!list.isNullOrEmpty()) { delay(12_000); n++ } }
    val l = list.orEmpty(); val at = if (l.isEmpty()) null else l[n.mod(l.size)]
    val req = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { req.requestFocus() } }
    // Sai de Play antes de abrir outra tela: ao voltar, o filme continua pelo "Continuar assistindo", no ponto certo.
    fun go(f: () -> Unit) { vm.back(); f() }
    Box(Modifier.fillMaxSize().background(Ink.ink).focusRequester(req).onPreviewKeyEvent { k ->
        val e = k.nativeKeyEvent; val down = e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) { n--; touch++ }; true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) { n++; touch++ }; true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (e.action == KeyEvent.ACTION_UP) at?.let { (i, _) -> if (i.kind == tv.sintonia.app.data.Kind.LIVE) go { vm.watch(i) } else go { vm.open(Screen.Details(i)) } }; true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> { if (e.action == KeyEvent.ACTION_UP) close(); true }
            else -> false
        }
    }.focusable()) {
        Crossfade(at, animationSpec = tween(1_200), label = "vitrine") { x -> if (x != null) Spot(vm, x.first, x.second) }
        T("Voltar: retomar $title", 13.sp, Ink.dim, modifier = Modifier.align(Alignment.TopEnd).padding(40.dp, 26.dp).clip(Pill).background(Color(0xB30B0D12)).padding(14.dp, 7.dp))
    }
}
@Composable private fun Spot(vm: AppVm, i: tv.sintonia.app.data.Item, p: tv.sintonia.app.data.Programme?) = Box(Modifier.fillMaxSize()) {
    val live = i.kind == tv.sintonia.app.data.Kind.LIVE
    val meta by produceState(if (live) null else vm.cachedMeta(i)) { if (!live) value = vm.art(i) }
    // Foto parada que se aproxima e desliza bem devagar; cada sugestão vai para um lado.
    val move = remember { androidx.compose.animation.core.Animatable(0f) }; LaunchedEffect(Unit) { move.animateTo(1f, tween(20_000, easing = androidx.compose.animation.core.LinearEasing)) }
    val way = remember(i.id) { listOf(1f to -1f, -1f to 1f, 1f to 1f, -1f to -1f)[(i.id % 4).toInt()] }
    val image = if (live) p?.icon else meta?.backdrop
    if (!image.isNullOrEmpty()) Pic(image, Modifier.fillMaxSize().graphicsLayer { val v = move.value; scaleX = 1.08f + .12f * v; scaleY = scaleX; translationX = size.width * .035f * way.first * (2 * v - 1) * (scaleX - 1f) / .12f * .5f; translationY = size.height * .035f * way.second * (2 * v - 1) * (scaleY - 1f) / .12f * .5f })
    else if (!live) Pic(meta?.poster ?: i.logo, Modifier.align(Alignment.CenterEnd).padding(end = 96.dp).size(260.dp, 390.dp).clip(Round))
    // Canal sem foto do programa: o símbolo grande ocupa o lado vazio, com o mesmo movimento lento.
    else PicOrName(i.logo, i.name, Modifier.align(Alignment.CenterEnd).padding(end = 90.dp).size(300.dp, 200.dp).graphicsLayer { val v = move.value; scaleX = 1f + .12f * v; scaleY = scaleX; translationX = 14.dp.toPx() * way.first * (2 * v - 1) }, ContentScale.Fit, size = 34.sp, radio = isRadio(i))
    Box(Modifier.fillMaxSize().fade(0f to Ink.ink.copy(alpha = .95f), .45f to Ink.ink.copy(alpha = .6f), .85f to Color.Transparent))
    Box(Modifier.fillMaxSize().fade(.5f to Color.Transparent, 1f to Ink.ink.copy(alpha = .85f), vertical = true))
    Column(Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 48.dp).width(520.dp), Arrangement.spacedBy(10.dp)) {
        T(when { live -> "Ao vivo agora"; i.kind == tv.sintonia.app.data.Kind.SERIES -> "Que tal esta série?"; else -> "Que tal este filme?" }, 15.sp, Ink.accent, true)
        if (live) { if (!image.isNullOrEmpty()) PicOrName(i.logo, i.name, Modifier.size(150.dp, 76.dp), ContentScale.Fit, size = 20.sp, radio = isRadio(i)); T(p?.title ?: i.title, 32.sp, bold = true, lines = 2); T(i.title, 15.sp, Ink.dim); if (!p?.desc.isNullOrEmpty()) T(p!!.desc, 15.sp, lines = 3) }
        else { TitleArt(meta?.logo, meta?.title ?: i.title, Modifier.size(320.dp, 120.dp), 36.sp); T(listOf(meta?.year.orEmpty(), meta?.genres.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · "), 14.sp, Ink.dim); T(meta?.overview.orEmpty(), 15.sp, lines = 3) }
        Row(Modifier.padding(top = 6.dp).clip(Pill).background(Ink.text).padding(22.dp, 11.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Ico(if (live) Icons.Rounded.PlayArrow else Icons.Rounded.Info, 20.dp, Ink.ink); T(if (live) "Assistir agora" else "Conferir", 16.sp, Ink.ink, true) }
    }
}

/** Descanso de tela da pausa: o que está passando e o resumo. */
@Composable private fun PausedCard(vm: AppVm, s: Screen.Play, now: tv.sintonia.app.PlayItem, /** sobe para dar lugar aos controles */ up: Boolean) {
    val meta by produceState(vm.cachedMeta(s.item)) { value = vm.art(s.item) }
    val low by androidx.compose.animation.core.animateDpAsState(if (up) 150.dp else 60.dp, label = "pausa")
    val ep by produceState<tv.sintonia.app.data.EpInfo?>(null, now, meta) { value = meta?.takeIf { now.progress.season > 0 }?.let { m -> vm.repo.season(m, now.progress.season).firstOrNull { it.number == now.progress.number } } }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).fade(0f to Ink.ink.copy(alpha = .8f), .8f to Color.Transparent)) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = low).width(600.dp), Arrangement.spacedBy(8.dp)) {
            T("Você está assistindo", 15.sp, Ink.dim)
            TitleArt(meta?.logo, now.title, Modifier.size(270.dp, 100.dp), 36.sp)
            if (now.subtitle.isNotEmpty()) T(ep?.title?.takeIf { it.isNotEmpty() }?.let { "T${now.progress.season} E${now.progress.number} · $it" } ?: now.subtitle, 17.sp, bold = true)
            T(ep?.plot?.ifEmpty { null } ?: now.plot.ifEmpty { meta?.overview.orEmpty() }, 15.sp, lines = 4)
        }
    }
}
