package tv.sintonia.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import tv.sintonia.app.AppVm
import tv.sintonia.app.data.*
import tv.sintonia.app.player.LivePlayer

private const val MOST = 4

/** Até quatro canais juntos no celular: de pé, um embaixo do outro; deitado, lado a lado. O som é o do último canal tocado com o dedo. */
@Composable internal fun PhoneMulti(vm: AppVm) {
    val tiles = remember { mutableStateListOf<LivePlayer>() }; var loud by remember { mutableIntStateOf(0) }
    // Ligação, outro aplicativo ou fone tirado: as imagens seguem, mas em silêncio até a pessoa tocar num canal.
    var hushed by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Int?>(null) }; var bars by remember { mutableStateOf(true) }; var touch by remember { mutableIntStateOf(0) }
    val sources by vm.sources.collectAsState(); val turn = rememberTurn(vm.wall.isNotEmpty() && lying()); val wide = lying(); Immersive(wide)
    val sound = LocalContext.current.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val ear = remember { AudioManager.OnAudioFocusChangeListener { c -> hushed = c != AudioManager.AUDIOFOCUS_GAIN && c != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK } }
    @Suppress("DEPRECATION") fun listen() { hushed = sound.requestAudioFocus(ear, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED }

    fun source(c: Item) = sources.orEmpty().firstOrNull { it.id == c.sourceId }
    /** a lista deste canal já passou do que o provedor permite */
    fun full(c: Item) = source(c)?.takeIf { s -> s.connections > 0 && tiles.count { it.channel?.sourceId == s.id } > s.connections }
    fun put(n: Int, c: Item) {
        if (tiles.withIndex().any { (i, p) -> i != n && p.channel?.id == c.id }) { vm.message = "${plainName(c.name)} já está aberto."; return }
        val p = tiles.getOrNull(n) ?: vm.newPlayer(false).also { it.volume = 0f; tiles += it }; p.play(c)
        full(c)?.let { vm.message = "A lista ${it.name} permite ${it.connections} por vez. Um dos canais pode parar." } }
    fun drop(n: Int) { tiles.removeAt(n).stop(); if (loud > n || loud >= tiles.size) loud = (loud - 1).coerceAtLeast(0) }
    fun enlarge(n: Int) { val on = tiles.mapNotNull { it.channel }; val c = tiles[n].channel ?: return; tiles.forEach { it.stop() }; vm.enlarge(on, on.indexOf(c)) }

    LaunchedEffect(Unit) { vm.live.stop()
        if (vm.wall.isNotEmpty()) { vm.wall.forEachIndexed { n, c -> put(n, c) }; loud = vm.wallAt }
        else vm.lastChannel?.split("/", limit = 2)?.let { (s, r) -> s.toLongOrNull()?.takeIf { it in vm.ids() }?.let { vm.repo.dao.item(it, Kind.LIVE, r) } }?.takeIf { !Highlights.discreet(it) && !vm.parents.locks(it) }?.let { put(0, it) } }
    LaunchedEffect(loud, hushed, tiles.size) { tiles.forEachIndexed { i, p -> p.volume = if (i == loud && !hushed) 1f else 0f } }
    DisposableEffect(Unit) { onDispose { tiles.forEach { it.stop() } } }
    // Fora da tela não há o que ver: solta as conexões do provedor e abre os mesmos canais na volta.
    val kept = remember { mutableListOf<Item>() }; val ctx = LocalContext.current; val view = LocalView.current
    LifecycleStartEffect(Unit) { listen(); view.keepScreenOn = true; kept.forEachIndexed { n, c -> tiles.getOrNull(n)?.play(c) }; kept.clear()
        val noisy = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { hushed = true } }
        ctx.registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) // só o próprio Android manda este aviso
        onStopOrDispose { ctx.unregisterReceiver(noisy); view.keepScreenOn = false; @Suppress("DEPRECATION") sound.abandonAudioFocus(ear); kept.clear(); kept += tiles.mapNotNull { it.channel }; tiles.forEach { it.stop() } } }

    BackHandler { if (picking != null) picking = null else vm.back() }
    AutoHide(bars && picking == null && tiles.size > 1, touch) { bars = false }

    picking?.let { n -> ChannelPicker(vm, tiles.mapNotNull { it.channel?.id }, { picking = null }) { c -> put(n, c); picking = null; bars = true; touch++ }; return }

    @Composable fun tile(n: Int, modifier: Modifier) { val p = tiles.getOrNull(n); val c = p?.channel; val on = n == loud && !hushed
        if (p == null || c == null) { Focusable("maisum", { picking = tiles.size }, modifier, bg = C.tileSoft) { Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { Ico(Icons.Rounded.Add, 32.dp, C.accent); T("Adicionar canal", 15.sp, bold = true) } }; return }
        Box(modifier.clip(Round).background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, null) { if (on) bars = !bars else { loud = n; if (hushed) listen(); bars = true }; touch++ }
            .semantics { contentDescription = "${c.name}${if (on) ", com som" else ", sem som. Toque para ouvir"}" }) {
            key(p) { LiveVideo(p) }
            if (p.status != LivePlayer.Status.PLAYING) Column(Modifier.align(Alignment.Center).clip(Round).background(Color(0xCC0B0D12)).padding(12.dp, 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (p.status == LivePlayer.Status.FAILED) T(if (full(c) != null) "O provedor não liberou mais um canal" else "Fora do ar", 12.sp, C.accent, true, 2) else T("Sintonizando…", 12.sp, C.dim, true) }
            if (bars) Row(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(Pill).background(Color(0x99000000))) {
                Dot("Trocar ${c.name}", Icons.Rounded.SwapHoriz, 38.dp, 20.dp) { picking = n }; Dot("Tela cheia ${c.name}", Icons.Rounded.Fullscreen, 38.dp, 22.dp) { enlarge(n) }; Dot("Tirar ${c.name}", Icons.Rounded.Close, 38.dp, 20.dp) { drop(n); touch++ } }
            Row(Modifier.align(Alignment.BottomStart).padding(8.dp).clip(Pill).background(if (on) C.accent else Color(0x99000000)).padding(9.dp, 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Ico(if (on) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff, 15.dp, if (on) C.ink else C.dim); T(plainName(c.name), 11.sp, if (on) C.ink else C.text, bold = true) }
        } }
    @Composable fun top(modifier: Modifier) = Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot("Voltar", Icons.Rounded.ArrowBack) { vm.back() }
        // O limite é da lista, não do app: melhor saber antes de abrir do que ver um canal cair.
        val most = tiles.firstNotNullOfOrNull { it.channel }?.let { source(it)?.connections } ?: 0
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { T("Multitela", 18.sp, bold = true); T(if (most in 1 until MOST) "Sua lista permite $most por vez" else "Toque num canal para ouvir", 11.sp, C.dim) }
        if (tiles.size in 2 until MOST) Dot("Adicionar canal", Icons.Rounded.Add) { picking = tiles.size }
        Dot(if (wide) "Celular em pé" else "Celular deitado", Icons.Rounded.ScreenRotation, art = 22.dp) { if (wide) turn.tall() else turn.wide() } }

    val shown = tiles.size.coerceIn(2, MOST)
    if (!wide) Column(Modifier.fillMaxSize().background(C.ink).systemBarsPadding()) { top(Modifier.height(54.dp))
        Column(Modifier.fillMaxWidth().weight(1f).padding(6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { repeat(shown) { n -> key(n) { tile(n, Modifier.weight(1f, false).aspectRatio(16f / 9f)) } } } }
    else Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize().displayCutoutPadding().padding(4.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { repeat(2) { n -> key(n) { tile(n, if (shown == 2) Modifier.weight(1f).aspectRatio(16f / 9f) else Modifier.fillMaxHeight().aspectRatio(16f / 9f)) } } }
            if (shown > 2) Row(Modifier.fillMaxWidth().weight(1f), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) { (2 until shown).forEach { n -> key(n) { tile(n, Modifier.fillMaxHeight().aspectRatio(16f / 9f)) } } } }
        // Com três ou quatro canais, o alto da tela é deles: os botões ficam no canto vazio, na lateral.
        if (bars) { if (shown == 2) top(Modifier.align(Alignment.TopCenter).displayCutoutPadding())
            else Column(Modifier.align(Alignment.CenterStart).displayCutoutPadding().padding(4.dp).clip(Pill).background(Color(0xB3000000))) { Dot("Voltar", Icons.Rounded.ArrowBack) { vm.back() }
                if (tiles.size < MOST) Dot("Adicionar canal", Icons.Rounded.Add) { picking = tiles.size }; Dot("Celular em pé", Icons.Rounded.ScreenRotation, art = 22.dp) { turn.tall() } } } }
}

/** Escolher um canal: categorias no alto e a lista embaixo, como em Canais. */
@Composable private fun ChannelPicker(vm: AppVm, /** já estão na tela */ open: List<Long>, close: () -> Unit, pick: (Item) -> Unit) {
    var cat by remember { mutableStateOf<String?>(null) }
    val cats by produceState<List<Shortcut>>(emptyList()) { val ids = vm.ids(); value = shortcuts(vm, ids) + vm.repo.dao.categories(ids, Kind.LIVE).map { Shortcut(it.category, it.category, it.n) }; cat = value.firstOrNull { s -> channelsOf(vm, ids, s.key).any { it.id !in open } }?.key }
    val chs by produceState<List<Item>?>(null, cat) { value = cat?.let { channelsOf(vm, vm.ids(), it) }?.filter { it.id !in open && !vm.parents.locks(it) } }
    val seek = rememberSeek(vm, open); val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize().background(C.ink).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(54.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) { T("Escolha o canal", 20.sp, bold = true, modifier = Modifier.weight(1f)); Dot("Fechar", Icons.Rounded.Close, go = close) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp), Arrangement.spacedBy(2.dp), Alignment.Bottom) { Box(Modifier.weight(1f).padding(end = 6.dp)) { key(seek.turn) { Field("Canal, time ou programa", seek.text, { seek.text = it }, hint = "Buscar canal", onDone = { keys?.hide() }) } }
            if (seek.text.isNotEmpty()) Dot("Limpar", Icons.Rounded.Clear, 42.dp) { seek.put("") }; seek.voice?.let { Dot("Falar", Icons.Rounded.Mic, 42.dp, color = C.accent, go = it) } }
        if (seek.on) { val l = seek.found; if (l.isNullOrEmpty()) T(if (l == null) "Procurando…" else "Nenhum canal encontrado para “${seek.text}”.", 15.sp, C.dim, lines = 2, modifier = Modifier.padding(16.dp, 18.dp))
            else { val at = rememberLazyListState(); LaunchedEffect(at.isScrollInProgress) { if (at.isScrollInProgress) keys?.hide() }; LaunchedEffect(l) { at.scrollToItem(0) }; LazyColumn(Modifier.fillMaxSize(), at, contentPadding = PaddingValues(bottom = 24.dp)) { items(l, key = { it.id }) { c -> ChannelLine(vm, c) { pick(c) } } } }
            return@Column }
        LazyRow(contentPadding = PaddingValues(16.dp, 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(cats, key = { it.key }) { s -> val on = s.key == cat
            Focusable("pc${s.key}", { cat = s.key }, shape = Pill, bg = if (on) C.accent else C.tileSoft) { T(s.label, 13.sp, if (on) C.ink else C.text, true, modifier = Modifier.padding(15.dp, 9.dp)) } } }
        key(cat) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) { items(chs.orEmpty(), key = { it.id }) { c -> ChannelLine(vm, c) { pick(c) } } } }
    }
}
