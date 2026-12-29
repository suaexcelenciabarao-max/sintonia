package tv.sintonia.app.ui

import tv.sintonia.app.Alerts
import tv.sintonia.app.Stage
import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.BuildConfig
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

/** Marca do app: o ícone e, quando cabe, o nome. [alive]: o ponteiro procura a estação de vez em quando, como num rádio antigo. */
@Composable fun Logo(size: androidx.compose.ui.unit.Dp, name: androidx.compose.ui.unit.TextUnit? = null, alive: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(size * .28f)) {
    if (alive || PHONE) Dial(size) else Image(androidx.compose.ui.res.painterResource(tv.sintonia.app.R.drawable.ic_launcher), "Sintonia", Modifier.size(size).clip(RoundedCornerShape(size * .24f)))
    name?.let { T("Sintonia", it, bold = true) }
}

/** O ícone desenhado, com o ponteiro solto. Entre uma busca e outra fica parado: movimento sem fim gastaria a TV à toa. */
/** [seek]: procurando a estação sem parar, enquanto algo carrega. */
@Composable internal fun Dial(size: androidx.compose.ui.unit.Dp, seek: Boolean = false) {
    val hand = remember { androidx.compose.animation.core.Animatable(0f) }; val wave = remember { androidx.compose.animation.core.Animatable(1f) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) { owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
        val r = kotlin.random.Random(System.nanoTime()); if (seek) androidx.compose.animation.core.withInfiniteAnimationFrameNanos { } /* não acaba nunca: os testes não esperam por ela */ else kotlinx.coroutines.delay(1_200)
        while (true) {
            // Corre o mostrador, erra a estação umas vezes e acerta, com o ponteiro tremendo até firmar.
            var last = 0f; repeat(2 + r.nextInt(2)) { var to: Float; do to = -150f + r.nextFloat() * 205f while (kotlin.math.abs(to - last) < 45f); last = to; hand.animateTo(to, androidx.compose.animation.core.tween(420 + r.nextInt(300))); repeat(2) { hand.animateTo(to + r.nextInt(5, 11) * (if (it == 0) 1 else -1), androidx.compose.animation.core.tween(90)) } }
            hand.animateTo(0f, androidx.compose.animation.core.spring(.28f, 170f)); wave.snapTo(0f); wave.animateTo(1f, androidx.compose.animation.core.tween(900)); kotlinx.coroutines.delay(if (seek) 350L else 5_000L + r.nextInt(4_000))
        }
    } }
    androidx.compose.foundation.Canvas(Modifier.size(size).semantics { contentDescription = "Sintonia" }) {
        val u = this.size.width / 192f; val c = androidx.compose.ui.geometry.Offset(96 * u, 104 * u); val round = androidx.compose.ui.geometry.CornerRadius(44.5f * u)
        drawRoundRect(C.accent, cornerRadius = round)
        if (wave.value < 1f) clipPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, 192 * u, 192 * u, round)) }) { drawCircle(Color.White.copy(alpha = .55f * (1 - wave.value)), (20 + 100 * wave.value) * u, c, style = androidx.compose.ui.graphics.drawscope.Stroke(9 * u)) }
        drawArc(C.ink, 150f, 240f, false, androidx.compose.ui.geometry.Offset(c.x - 46.5f * u, c.y - 46.5f * u), androidx.compose.ui.geometry.Size(93 * u, 93 * u), style = androidx.compose.ui.graphics.drawscope.Stroke(11.2f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        // Ponteiro que afina até a ponta redonda, com as medidas do ícone.
        val tip = androidx.compose.ui.geometry.Offset(c.x + 22.1f * u, c.y - 22.1f * u); val n = 4.67f * u; val m = 2.26f * u
        rotate(hand.value, c) { drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(c.x - n, c.y - n); lineTo(c.x + n, c.y + n); lineTo(tip.x + m, tip.y + m); lineTo(tip.x - m, tip.y - m); close() }, C.ink); drawCircle(C.ink, 3.2f * u, tip) }; drawCircle(C.ink, 9.4f * u, c)
    }
}

@Composable private fun Form(title: String, note: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = side(96.dp), end = side(0.dp), top = if (PHONE) 4.dp else 32.dp, bottom = 60.dp), Arrangement.spacedBy(13.dp)) {
    T(title, 28.sp, bold = true); T(note, 14.sp, C.dim, lines = 3, modifier = Modifier.width(560.dp)); content()
}

/** [front]: ainda sem nenhuma lista, o formulário abre no quadro sobre o app. */
@Composable internal fun Entry(title: String, note: String, phone: String?, front: AppVm? = null, content: @Composable ColumnScope.() -> Unit) { if (front != null && !PHONE) InFront(front) { EntryBody(title, note, phone, content) } else EntryBody(title, note, phone, content) }
@Composable private fun EntryBody(title: String, note: String, phone: String?, content: @Composable ColumnScope.() -> Unit) = Row(Modifier.fillMaxSize().padding(horizontal = side(0.dp)).background(Brush.radialGradient(listOf(C.accent.copy(alpha = .10f), Color.Transparent))), Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally)) {
    Column(Modifier.width(520.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = if (PHONE) 6.dp else 26.dp, bottom = 60.dp), Arrangement.spacedBy(12.dp)) {
        Logo(38.dp, 22.sp, alive = true); T(title, 26.sp, bold = true, modifier = Modifier.padding(top = 4.dp)); T(note, 14.sp, C.dim, lines = 3); content()
    }
    if (phone != null) Box(Modifier.padding(top = 112.dp)) { PhoneSide(phone) }
}

@Composable fun AddListScreen(vm: AppVm, xtream: Boolean) {
    var name by remember { mutableStateOf("") }; var url by remember { mutableStateOf("") }; var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }; var epg by remember { mutableStateOf("") }
    val go = { vm.addList(xtream, name, url, user, pass, epg) }
    // Decidido ao abrir: a lista passa a existir antes de terminar de carregar, e o quadro não pode sumir no meio.
    val front = remember { vm.takeIf { it.noList } }
    // Sem nenhum servidor conhecido, o campo já aparece; nas outras vezes o app descobre sozinho.
    val known by produceState<Boolean?>(null) { value = vm.repo.servers().isNotEmpty() }
    var more by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }; var n by remember { mutableIntStateOf(0) }; val site = !xtream || known != true || more
    val phone = rememberPhone(if (xtream) "Entrar com usuário e senha" else "Entrar com o link da lista", listOfNotNull(if (xtream) null else tv.sintonia.app.Ask("url", "Link da lista", url, url = true), if (xtream) tv.sintonia.app.Ask("user", "Usuário", user) else null, if (xtream) tv.sintonia.app.Ask("pass", "Senha", pass, secret = true) else null,
            if (xtream && site) tv.sintonia.app.Ask("url", "Servidor (exemplo: http://servidor.com:8080)", url, url = true) else null, if (!xtream || more) tv.sintonia.app.Ask("epg", "Link da programação (opcional)", epg, url = true) else null, if (!xtream || more) tv.sintonia.app.Ask("name", "Nome da lista (opcional)", name) else null), "Enviar para a TV", listOf(site, more, tries)) { m ->
            m["url"]?.let { url = it }; m["user"]?.let { user = it }; m["pass"]?.let { pass = it }; m["epg"]?.let { epg = it }; m["name"]?.let { name = it }; n++; go() }
    val tip = if (phone != null) "Se preferir, use o código ao lado e digite no celular." else ""
    // Com a rede no ar o código já está na tela; sem ela, o botão explica e tenta de novo.
    val byPhone = @Composable { if (phone == null && !PHONE) Btn("Digitar pelo celular", Icons.Rounded.Smartphone, id = "celular") { tries++; vm.message = "Não encontrei a rede da TV. Confira o Wi-Fi ou o cabo." } }
    // Em cima dos campos: descendo do último, o primeiro botão continua sendo o de entrar.
    key(n) { if (xtream) { val k = known ?: return; Entry("Entrar com usuário e senha", if (k) "Digite só o login e a senha. O servidor eu descubro sozinho. $tip" else "Use os dados que seu provedor enviou. O servidor só é preciso nesta primeira vez. $tip", phone, front) {
        byPhone(); Field("Usuário", user, { user = it }, first = !more, width = 520.dp); Field("Senha", pass, { pass = it }, secret = true, width = 520.dp, onDone = if (k && !more) go else null)
        if (!k || more) Field("Servidor", url, { url = it }, first = more, type = KeyboardType.Uri, hint = "http://servidor.com:8080", width = 520.dp, onDone = if (more) null else go)
        if (more) { Field("Link da programação (opcional)", epg, { epg = it }, type = KeyboardType.Uri, hint = "Só se o provedor enviou um separado", width = 520.dp); Field("Nome da lista (opcional)", name, { name = it }, onDone = go, width = 520.dp) }
        // Descendo da senha, o foco cai sempre em Entrar.
        val enter = remember { FocusRequester() }; val mem = LocalFocusMemory.current
        Row(Modifier.focusProperties { onEnter = { enter.requestFocus() } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Box(Modifier.focusRequester(enter)) { Btn("Entrar", primary = true, onClick = go) }; if (!more) Btn(if (k) "Outro servidor" else "Mais opções") { mem.last = null; mem.pending = true; more = true } }
    } } else Entry("Entrar com o link da lista", "Cole o link M3U que seu provedor enviou. $tip", phone, front) {
        byPhone(); Field("Link da lista", url, { url = it }, first = true, type = KeyboardType.Uri, hint = "http://", width = 520.dp); Field("Link da programação (opcional)", epg, { epg = it }, type = KeyboardType.Uri, hint = "Só se o provedor enviou um separado", width = 520.dp)
        Field("Nome da lista (opcional)", name, { name = it }, onDone = go, width = 520.dp); Btn("Adicionar lista", primary = true, onClick = go)
    } }
}

/** Um guia que não vem com nenhuma lista. */
@Composable fun GuideScreen(vm: AppVm, id: Long) { val all by vm.guideList.collectAsStateWithLifecycle(); val old = all.firstOrNull { it.id == id }; if (id != 0L && old == null) return
    var name by remember { mutableStateOf(old?.name.orEmpty()) }; var url by remember { mutableStateOf(old?.url.orEmpty()) }; var first by remember { mutableStateOf(old?.first ?: true) }; var sure by remember { mutableStateOf(false) }; var n by remember { mutableIntStateOf(0) }
    val go = { vm.saveGuide((old ?: tv.sintonia.app.data.Guide(name = "", url = "")).copy(name = name, url = url, first = first, enabled = true), old == null) }
    val phone = rememberPhone("Guia de programação", listOf(tv.sintonia.app.Ask("url", "Link do guia (XMLTV)", url, url = true), tv.sintonia.app.Ask("name", "Nome (opcional)", name)), "Enviar para a TV", Unit) { m -> url = m["url"].orEmpty(); name = m["name"].orEmpty(); n++; go() }
    Entry(if (old == null) "Adicionar guia" else old.name, if (old == null) "Cole o link de um guia no formato XMLTV (.xml ou .xml.gz). Ele é ligado aos canais pelo código ou pelo nome." else old.note.ifEmpty { "Ainda não foi carregado" }, phone) {
        key(n) { Field("Link do guia", url, { url = it }, first = true, type = KeyboardType.Uri, hint = "http://", width = 520.dp); Field("Nome (opcional)", name, { name = it }, width = 520.dp, onDone = go) }
        Line("prioridade", "Quando o canal já tem programação", if (first) "Usar este guia" else "Manter a do provedor") { first = !first }
        Buttons(Modifier, 12) { Btn(if (old == null) "Adicionar guia" else "Salvar e atualizar", primary = true, id = "guiasalvar", onClick = go)
            if (old != null) { if (old.enabled) Btn("Desligar") { vm.leaveGuide(old, false) }; Btn(if (sure) word("Aperte de novo", "Toque de novo") else "Remover", id = "guiaremover") { if (sure) vm.leaveGuide(old, true) else sure = true } } }
    }
}

@Composable fun EditChannelScreen(vm: AppVm, item: Item?) {
    var name by remember { mutableStateOf(item?.name.orEmpty()) }; var url by remember { mutableStateOf(item?.url.orEmpty()) }; var logo by remember { mutableStateOf(item?.logo.orEmpty()) }
    var cat by remember { mutableStateOf(item?.category.orEmpty()) }; var guide by remember { mutableStateOf(item?.epgId.orEmpty()) }
    val go = { vm.saveChannel(item, name, url, logo, cat, guide) }
    Form(if (item == null) "Novo canal" else "Editar canal", "A programação entra sozinha quando o nome é igual ao de um canal das suas listas ou do guia.") {
        Beside(gap = 28) {
            Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Field("Nome", name, { name = it }, first = true); Field("Link do canal", url, { url = it }, type = KeyboardType.Uri, hint = "http://"); Field("Link da imagem (opcional)", logo, { logo = it }, type = KeyboardType.Uri, hint = "http://")
                Field("Categoria (opcional)", cat, { cat = it }, hint = "Meus canais"); Field("Nome no guia (opcional)", guide, { guide = it }, hint = "Se for diferente do nome acima", onDone = go)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { PicOrName(logo, name.ifEmpty { "Imagem" }, Modifier.padding(top = 22.dp).size(180.dp, 110.dp).background(C.tile, Round), androidx.compose.ui.layout.ContentScale.Fit, 14.dp, 15.sp) }
        }
        Buttons(Modifier, 12) { Btn("Salvar canal", primary = true, onClick = go); if (item != null) Btn("Remover canal") { vm.removeChannel(item) } }
    }
}

@Composable internal fun Line(id: String, title: String, detail: String, first: Boolean = false, onClick: () -> Unit) = Focusable(id, onClick, Modifier.widthIn(max = 660.dp).fillMaxWidth(), first = first, bg = C.tileSoft) { f ->
    Row(Modifier.fillMaxWidth().padding(16.dp, 11.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { T(title, 15.sp, if (f) C.ink else C.text, true, modifier = Modifier.weight(1f, false)); T(detail, 13.sp, if (f) C.ink else C.dim, modifier = Modifier.padding(start = 16.dp)) }
}
@Composable private fun Head(s: String) = T(s, 19.sp, bold = true, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))

private enum class Section(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    LISTS("Listas", Icons.Rounded.PlaylistPlay), PEOPLE("Perfis", Icons.Rounded.People), MINE("Meus canais", Icons.Rounded.LiveTv), GENERAL("Geral", Icons.Rounded.Tune), ALERTS("Avisos", Icons.Rounded.NotificationsActive), BRAND("Sua marca", Icons.Rounded.Storefront), RECORD("Gravação", Icons.Rounded.FiberManualRecord), PARENTS("Controle dos pais", Icons.Rounded.Lock), ADVANCED("Avançadas", Icons.Rounded.Build), UPDATE("Atualização", Icons.Rounded.SystemUpdate), ABOUT("Sobre", Icons.Rounded.Info)
}
@Composable internal fun Tile(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean = false) = Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(if (on) C.accent else Color(0x26C9D3E6)), Alignment.Center) { Ico(icon, 20.dp, if (on) C.ink else C.text) }
/** Várias linhas dentro de um quadro só. */
@Composable internal fun Group(label: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.width(604.dp).padding(top = 12.dp)) {
    if (label.isNotEmpty()) T(label.uppercase(), 11.sp, C.dim, true, modifier = Modifier.padding(start = 6.dp, bottom = 7.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF151A23)).border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(16.dp)).padding(5.dp), content = content)
}
/** Linha de opção: desenho, nome, explicação e o estado atual. */
@Composable internal fun Opt(id: String, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, state: String = "", hot: Boolean = false, onClick: () -> Unit) = Focusable(id, onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), focusBg = Color(0x40C9D3E6), ring = false) { f ->
    Row(Modifier.fillMaxWidth().padding(11.dp, 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
        Tile(icon); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(title, 15.sp, bold = true, lines = if (PHONE) 2 else 1); if (text.isNotEmpty()) T(text, 12.sp, if (f) C.text else C.dim, lines = if (PHONE) 4 else 2) }
        if (state.isNotEmpty()) T(state, 13.sp, if (hot) C.accent else C.dim, true); Ico(Icons.Rounded.ChevronRight, 18.dp, if (f) C.text else Color(0x66FFFFFF))
    }
}
@Composable internal fun Switch(id: String, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, start: Boolean, set: (Boolean) -> Unit) { var on by remember { mutableStateOf(start) }; Opt(id, icon, title, text, if (on) "Sim" else "Não", on) { on = !on; set(on) } }
@Composable internal fun Note(s: String) = T(s, 13.sp, C.dim, lines = 5, modifier = Modifier.padding(12.dp, 9.dp))

@Composable private fun Signature() = Column(Modifier.width(604.dp).padding(top = 34.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
    if (PHONE) Dial(46.dp) else Image(androidx.compose.ui.res.painterResource(tv.sintonia.app.R.drawable.ic_launcher), null, Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)))
    T("Sintonia", 18.sp, bold = true); T("Feito por B@rão", 14.sp, bold = true); T("Versão ${BuildConfig.VERSION_NAME}", 12.sp, C.dim)
}

private fun LazyListScope.part(vm: AppVm, at: Section) { when (at) { Section.LISTS -> lists(vm); Section.PEOPLE -> item { ProfileSettings(vm) }; Section.MINE -> mine(vm); Section.GENERAL -> general(vm); Section.ALERTS -> item { AlertSettings(vm) }; Section.BRAND -> item { BrandSettings(vm) }; Section.RECORD -> item { RecordSettings(vm) }; Section.PARENTS -> item { Group("Proteção por PIN") { Opt("pais", Icons.Rounded.Lock, "Controle dos pais", if (vm.parents.on) "Trocar o PIN e escolher o que ele protege" else "Um PIN para conteúdo adulto e o que mais você escolher", if (vm.parents.on) "Ligado" else "Desligado", vm.parents.on) { vm.open(Screen.Parents) } } }; Section.ADVANCED -> advanced(vm); Section.UPDATE -> item { UpdateCard(vm) }; Section.ABOUT -> about(vm) } }

/** No celular: a lista das partes e, ao tocar, a parte escolhida; Voltar sobe um nível. */
@Composable private fun PhoneSettings(vm: AppVm) { var at by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Section?>(null) }; val now = at
    androidx.activity.compose.BackHandler(now != null) { at = null }
    key(now) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 2.dp, 16.dp, 30.dp)) {
        item { T(now?.label ?: "Configurações", 26.sp, bold = true) }
        if (now == null) { item { Group("") { Section.entries.filter { it != Section.BRAND && (it != Section.UPDATE || vm.updater.enabled) }.forEach { s -> Opt("secao$s", s.icon, s.label, "") { at = s } } } }; item { Signature() } } else part(vm, now)
    } }
}
/** O que acontece com o vídeo quando a pessoa sai do app ou apaga a tela. */
@Composable private fun Leaving() = Group("Ao sair do Sintonia") {
    Opt("aosair", Icons.Rounded.PictureInPictureAlt, "O que está tocando", when (Stage.leave) { Stage.WINDOW -> "Vai para uma janelinha por cima dos outros aplicativos"; Stage.SOUND -> "O som continua, com os botões na notificação"; else -> "O vídeo para" }, when (Stage.leave) { Stage.WINDOW -> "Janelinha"; Stage.SOUND -> "Só o som"; else -> "Parar" }, Stage.leave != Stage.STOP) { Stage.leave = (Stage.leave + 1) % 3 }
    Switch("apagada", Icons.Rounded.Bedtime, "Continuar com a tela apagada", "Só o som, com os botões na tela de bloqueio", Stage.dark) { Stage.dark = it }
}
/** Pede ao Android para pôr o widget na tela inicial; quem confirma é a pessoa. */
@Composable private fun Widget(vm: AppVm) { val c = androidx.compose.ui.platform.LocalContext.current
    Group("Tela inicial") { Opt("widget", Icons.Rounded.Widgets, "Colocar o widget", "O jogo do seu time, seus canais agora e o que você parou de ver") {
        val m = if (android.os.Build.VERSION.SDK_INT >= 26) c.getSystemService(android.appwidget.AppWidgetManager::class.java) else null
        if (android.os.Build.VERSION.SDK_INT < 26 || m?.isRequestPinAppWidgetSupported != true || !m.requestPinAppWidget(android.content.ComponentName(c, "tv.sintonia.app.HomeWidget"), null, null)) vm.message = "Segure o dedo num espaço vazio da tela inicial, escolha Widgets e procure Sintonia." } } }

@Composable fun SettingsScreen(vm: AppVm) {
    if (PHONE) { PhoneSettings(vm); return }
    var at by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Section.LISTS) }; val here = remember { FocusRequester() }
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 76.dp).width(212.dp).fillMaxHeight().background(Color(0xFF10141C)).focusProperties { onEnter = { runCatching { here.requestFocus() } } }.focusGroup().verticalScroll(rememberScrollState()).padding(12.dp, 22.dp), Arrangement.spacedBy(3.dp)) {
            T("Configurações", 21.sp, bold = true, modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
            Section.entries.filter { it != Section.UPDATE || vm.updater.enabled }.forEach { s -> val on = s == at
                Focusable("secao$s", { at = s }, Modifier.fillMaxWidth().then(if (on) Modifier.focusRequester(here) else Modifier), shape = Soft, first = s == Section.LISTS, bg = if (on) Color(0x26C9D3E6) else Color.Transparent, focusBg = Color(0x4DC9D3E6), onFocus = { at = s }) { Row(Modifier.fillMaxWidth().padding(8.dp, 5.dp), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Tile(s.icon, on); T(s.label, 15.sp, if (on) C.text else C.dim, on) } } }
        }
        key(at) { LazyColumn(Modifier.fillMaxSize().focusGroup(), contentPadding = PaddingValues(26.dp, 28.dp, 26.dp, 60.dp)) {
            item { T(at.label, 27.sp, bold = true) }
            part(vm, at)
            item { Signature() }
        } }
    }
}

private fun LazyListScope.lists(vm: AppVm) {
    item { val sources by vm.sources.collectAsStateWithLifecycle(); val counts by produceState<List<KindCount>>(emptyList(), vm.revision, sources) { value = vm.repo.dao.counts() }; val l = sources.orEmpty().filter { it.type != SourceType.CUSTOM }
        Column {
            if (l.isNotEmpty()) Group("Suas listas") { l.forEach { s -> val d = Due.of(s, vm.clock); val late = d != null && (d.over || d.near)
                Focusable("src${s.id}", { vm.open(Screen.List(s.id)) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), focusBg = Color(0x40C9D3E6)) { Row(Modifier.fillMaxWidth().padding(11.dp, 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                    Tile(Icons.Rounded.PlaylistPlay); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(s.name, 15.sp, bold = true); T(summary(counts, s.id), 12.sp, C.dim); T(d?.text ?: "Vencimento não informado pelo provedor", 12.sp, if (late) C.accent else C.dim, late) }
                    T(if (s.enabled) "Ligada" else "Desligada", 13.sp, if (s.enabled) C.accent else C.dim, true); Ico(Icons.Rounded.ChevronRight, 18.dp, Color(0x99FFFFFF)) } } }
            }
            if (l.isNotEmpty()) Group("Atualizar agora") { val hour = remember { java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")) }; fun last(t: Long) = if (t > 0) "Última vez: ${hour.format(java.util.Date(t))}" else "Ainda não foi atualizado"
                Opt("todas", Icons.Rounded.Refresh, "Atualizar listas e guia", last(l.minOf { it.listAt })) { vm.updateAll() }
                Opt("soguia", Icons.Rounded.CalendarMonth, "Atualizar só o guia", last(l.minOf { it.epgAt })) { vm.updateGuides() }
                Opt("status", Icons.Rounded.NetworkCheck, "Testar a conexão", "Mostra se o problema é da internet, do provedor ou do aparelho") { vm.open(Screen.Status) } }
            Group("Adicionar") { Opt("addlink", Icons.Rounded.Link, "Adicionar link", "Lista M3U enviada pelo provedor") { vm.open(Screen.AddList(false)) }; Opt("addlogin", Icons.Rounded.Key, "Usuário e senha", "O app descobre o servidor sozinho") { vm.open(Screen.AddList(true)) } }
            val guides by vm.guideList.collectAsStateWithLifecycle()
            Group("Guias de programação") {
                guides.forEach { g -> Opt("guia${g.id}", Icons.Rounded.CalendarMonth, g.name, g.note.ifEmpty { "Ainda não foi carregado" }, if (g.enabled) "Ligado" else "Desligado", g.enabled) { vm.open(Screen.EditGuide(g.id)) } }
                Opt("addguia", Icons.Rounded.Add, "Adicionar guia", "Um link seu no formato XMLTV, que vale para todas as listas") { vm.open(Screen.EditGuide(0)) } }
            Group("Favoritos") { Opt("arrumar", Icons.Rounded.Favorite, "Organizar favoritos e grupos", "Ordem, grupos e escolher vários canais de uma vez") { vm.open(Screen.Organize()) } }
            Group("O que aparece") { listOf(Triple("Canais", Icons.Rounded.LiveTv, Kind.LIVE), Triple("Filmes", Icons.Rounded.Movie, Kind.MOVIE), Triple("Séries", Icons.Rounded.Tv, Kind.SERIES)).forEach { (n, i, k) -> Opt("k$k", i, "Categorias de ${n.lowercase()}", "Escolha o que mostrar e o que esconder") { vm.open(Screen.Categories(k)) } } }
            T("Várias listas e vários guias podem ficar ligados ao mesmo tempo: tudo aparece junto.", 12.sp, C.dim, modifier = Modifier.padding(6.dp, 10.dp))
        } }
}
private fun LazyListScope.mine(vm: AppVm) {
    item { val sources by vm.sources.collectAsStateWithLifecycle(); val custom = sources.orEmpty().firstOrNull { it.type == SourceType.CUSTOM }
        val mine by produceState<List<Item>>(emptyList(), custom?.id, vm.revision) { value = custom?.let { vm.repo.dao.itemsOf(it.id) }.orEmpty() }; var epg by remember(custom?.epgUrl) { mutableStateOf(custom?.epgUrl.orEmpty()) }
        Column {
            Group("Canais avulsos") { Opt("addcanal", Icons.Rounded.Add, "Adicionar canal", "Um canal seu, com nome, link e imagem") { vm.open(Screen.EditChannel(null)) }; mine.forEach { c -> Opt("mine${c.id}", Icons.Rounded.LiveTv, c.name, c.category) { vm.open(Screen.EditChannel(c)) } } }
            if (custom != null) Group("Programação dos meus canais") { Beside(Modifier.padding(12.dp), at = Alignment.Bottom) { key(custom.epgUrl) { Field("Link do guia (opcional)", epg, { epg = it }, type = KeyboardType.Uri, hint = "Guia no formato XMLTV", width = 470.dp) }; Btn("Salvar", id = "epgsave") { vm.setGuideUrl(custom, epg) } } }
        } }
}
/** As notificações do celular, com o Sintonia fechado. */
@Composable private fun Notices(vm: AppVm) { val c = androidx.compose.ui.platform.LocalContext.current; val t = vm.tastes; vm.taste; var look by remember { mutableIntStateOf(0) }
    // A pessoa pode ter mudado a permissão lá nas configurações do Android: confere de novo na volta.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { look++; onPauseOrDispose { } }
    fun go(i: android.content.Intent) = try { c.startActivity(i); true } catch (e: android.content.ActivityNotFoundException) { false }
    fun page() { val i = if (android.os.Build.VERSION.SDK_INT >= 26) android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.packageName) else android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${c.packageName}")); if (!go(i)) vm.message = "Abra as Configurações do celular, Notificações, e libere o Sintonia." }
    // Quem já recusou duas vezes não vê mais a pergunta do Android: aí o caminho é a página do aplicativo.
    val permit = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> look++; if (ok) Alerts.refresh(c, 0) else page() }
    val on = remember(look) { Alerts.allowed(c) }; val prompt = remember(look) { Alerts.prompt(c) }
    Group("Notificações no celular") {
        if (!on) Opt("avisolibera", Icons.Rounded.NotificationsOff, "Notificações bloqueadas", "O celular não está deixando o Sintonia avisar. Toque para liberar", "Liberar") { if (android.os.Build.VERSION.SDK_INT >= 33) permit.launch(android.Manifest.permission.POST_NOTIFICATIONS) else page() }
        Switch("avisoantes", Icons.Rounded.Schedule, "Jogos que vão começar", "Dez minutos antes, com o canal que passa", t.soon) { t.soon = it; vm.tasted() }
        Switch("avisogols", Icons.Rounded.SportsSoccer, "Gols e resultados", "Também corridas e lutas, com o Sintonia fechado", t.goalsAway) { t.goalsAway = it; vm.tasted() }
        Switch("avisodica", Icons.Rounded.Lightbulb, "Dica do dia", "Um canal, um filme ou uma série da sua lista, um por dia", t.tip) { t.tip = it; vm.tasted() }
        if (t.tip) { Opt("avisohora", Icons.Rounded.Schedule, "Hora da dica", "Toque para mudar", "${t.tipHour}h") { val l = listOf(9, 12, 15, 19, 21); t.tipHour = l[(l.indexOf(t.tipHour) + 1) % l.size]; vm.tasted() }
            if (on) Opt("avisoexemplo", Icons.Rounded.NotificationsActive, "Receber uma dica agora", "Para ver como ela chega") { vm.sampleTip() } }
        if (!prompt) Opt("avisopronto", Icons.Rounded.Bolt, "Avisos sem atraso", "Com o celular parado há muito tempo, o Android segura os avisos. Toque e escolha Permitir", "Permitir") { @android.annotation.SuppressLint("BatteryLife") val i = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:${c.packageName}")); if (!go(i)) go(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    } }
/** As mesmas telas de Esportes, para quem procura os avisos aqui. */
@Composable private fun AlertSettings(vm: AppVm) { var open by remember { mutableIntStateOf(0) }; val t = vm.tastes; vm.taste
    Column { if (PHONE) Notices(vm); Group("Esportes") {
            Opt("cfgavisos", Icons.Rounded.NotificationsActive, word("Avisos durante os jogos", "Quais jogos avisar"), word("Gols, resultados, corridas e lutas no canto da tela", "Nas notificações e dentro do Sintonia"), listOf("Desligados", "Times que sigo", "Principais jogos")[t.goals], t.goals > 0) { open = 1 }
            Opt("cfgtimes", Icons.Rounded.Star, "Times que sigo", t.teams.let { l -> if (l.isEmpty()) "Nenhum ainda. Também muda a ordem dos esportes" else l.take(3).joinToString(", ") + if (l.size > 3) " e mais ${l.size - 3}" else "" }) { open = 2 } }
        Group("Séries") { Switch("avisoeps", Icons.Rounded.VideoLibrary, "Avisar de episódio novo", "Das séries favoritas e das que você começou", vm.tellEps) { vm.tellEps = it } } }
    if (open == 1) AlertsDialog(vm) { open = 0 } else if (open == 2) TastesDialog(vm) { open = 0 }
}

private fun LazyListScope.general(vm: AppVm) {
    item { Group("Internet") { val l = vm.lite; Opt("leve", Icons.Rounded.Speed, "Modo leve", when (l.mode) { tv.sintonia.app.Lite.Mode.AUTO -> if (l.on) "Ligado por enquanto, sem trailers nem animações. Volta ao normal sozinho" else "Só liga se a internet ou o aparelho ficarem ruins por um bom tempo, e volta sozinho"
        tv.sintonia.app.Lite.Mode.LIGHT -> "Sem trailer nem canal sozinho, e imagens menores"; else -> "Tudo ligado, mesmo com a internet ruim" } + if (l.speed > 0) ". Medido há pouco: ${l.speed} mega" else "", l.mode.label, l.on) { l.mode = tv.sintonia.app.Lite.Mode.entries.let { it[(l.mode.ordinal + 1) % it.size] } } } }
    item { Group("Início") {
        if (!PHONE) Switch("inicioprevia", Icons.Rounded.Home, "Canal e trailer sozinhos no Início", "Começam quando você para em cima", vm.homePreview) { vm.homePreview = it }
        Switch("movimento", Icons.Rounded.SwapHoriz, "Fileiras que andam sozinhas", "No Início, em Esportes e nos destaques de Filmes e Séries", vm.roam) { vm.roam = it }
        Switch("variar", Icons.Rounded.Shuffle, "Variar a ordem", "Categorias e destaques trocam de lugar a cada visita", vm.vary) { vm.vary = it }
        Switch("diadejogo", Icons.Rounded.SportsSoccer, "Dia de jogo", "Quando o seu time joga, o Início abre com a contagem e o canal", vm.gameMode) { vm.gameMode = it }
    } }
    item { Group("Ao navegar") {
        if (!PHONE) Switch("previa", Icons.Rounded.PlayCircle, "Passar o canal ao fundo", "Em Canais de TV, o canal em foco começa sozinho", vm.autoPreview) { vm.autoPreview = it }
        if (!PHONE) Switch("trailer", Icons.Rounded.Movie, "Tocar o trailer sozinho", "Nas fichas e nos cartões que crescem", vm.autoTrailer) { vm.autoTrailer = it }
        if (!PHONE) Switch("tsom", Icons.Rounded.VolumeUp, "Trailer com som", "O som entra junto com a imagem", vm.loudTrailer) { vm.loudTrailer = it }
        Switch("consertar", Icons.Rounded.Sync, "Recuperar canal que cai", "Reinicia, tenta outra resolução e, por último, um canal parecido", vm.autoFix) { vm.autoFix = it }
        if (!PHONE) Switch("vitrine", Icons.Rounded.Pause, "Sugestões na pausa longa", "Aparecem depois de 3 minutos de pausa", vm.showcase) { vm.showcase = it }
    } }
    if (PHONE) item { Leaving(); Widget(vm) } else item { val ctx = androidx.compose.ui.platform.LocalContext.current; Group("Janelinha") { Opt("flutuar", Icons.Rounded.PictureInPictureAlt, "Continuar fora do Sintonia", "A janelinha segue por cima dos outros aplicativos", if (tv.sintonia.app.Floating.allowed(ctx)) "Permitido" else "Permitir") { if (!tv.sintonia.app.Reminders.askCover(ctx)) vm.message = tv.sintonia.app.Reminders.HOW }
        Switch("sairmini", Icons.Rounded.Home, "Virar janelinha ao sair", "Ao apertar Home com um vídeo aberto, ele continua no canto", vm.leaveMini) { vm.leaveMini = it } } }
    if (!PHONE) item { val ctx = androidx.compose.ui.platform.LocalContext.current; Column { Group("Tela inicial da TV") { Switch("telainicial", Icons.Rounded.Home, "Sintonia na tela inicial", "Sugestões e Continuar assistindo aparecem lá, se o aparelho permitir", vm.homeRows) { vm.homeRows = it }; HomeRowState(vm) }; Group("Lembretes de jogos") { Opt("cobrir", Icons.Rounded.Notifications, "Aviso por cima de outros aplicativos", "O lembrete aparece mesmo com outro app aberto", if (tv.sintonia.app.Reminders.canCover(ctx)) "Permitido" else "Permitir") { if (tv.sintonia.app.Reminders.canCover(ctx) || !tv.sintonia.app.Reminders.askCover(ctx)) vm.message = tv.sintonia.app.Reminders.HOW } } } }
    item { Group("Horário da programação") { vm.revision; Row(Modifier.fillMaxWidth().padding(12.dp, 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Tile(Icons.Rounded.Schedule); T("Ajuste: ${vm.repo.epgShift.let { if (it > 0) "+$it" else "$it" }} h", 15.sp, bold = true, modifier = Modifier.weight(1f)); Btn("−1 h") { vm.shiftGuide(-1) }; Btn("+1 h") { vm.shiftGuide(1) } } } }
    item { var sure by remember { mutableStateOf(false) }; Group("Histórico") { Opt("limpar", Icons.Rounded.Delete, if (sure) word("Aperte de novo para limpar", "Toque de novo para limpar") else "Limpar histórico", word("Apaga o que você assistiu e o Continuar assistindo desta TV", "Apaga o que você assistiu e o Continuar assistindo deste celular")) { if (sure) { vm.clearHistory(); sure = false } else sure = true } } }
}
private fun LazyListScope.advanced(vm: AppVm) {
    item { var tmdb by remember { mutableStateOf(vm.tmdbKey) }; Group("Fichas de filmes e séries") { Note("Com uma chave gratuita do TMDB as fichas ficam mais completas, com mais fotos e textos em português. Crie a sua em themoviedb.org, no menu Configurações, API. Sem ela o app já funciona.")
        Beside(Modifier.padding(12.dp, 4.dp, 12.dp, 12.dp), at = Alignment.Bottom) { Field("Chave do TMDB", tmdb, { tmdb = it }, secret = true, width = 470.dp); Btn("Salvar", id = "tmdbsave") { vm.setTmdb(tmdb) } } } }
}
/** A versão desta TV, o botão de procurar e, quando há uma nova, o que mudou e o botão de atualizar. */
@Composable private fun UpdateCard(vm: AppVm) = Column { val r = vm.release; val p = vm.loaded; val hour = remember { java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR")) }
    Group(word("Versão desta TV", "Versão deste celular")) {
        Row(Modifier.fillMaxWidth().padding(11.dp, 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) { Tile(if (r == null) Icons.Rounded.Check else Icons.Rounded.SystemUpdate, r != null); Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { T("Sintonia ${BuildConfig.VERSION_NAME}", 15.sp, bold = true)
            T(if (r != null) "A versão ${r.name} está disponível" else if (vm.lookedAt > 0) "Conferido em ${hour.format(java.util.Date(vm.lookedAt))}" else "Ainda não conferido", 12.sp, if (r != null) C.accent else C.dim) } }
        // Um botão só, no mesmo lugar: procurar vira atualizar, e a seleção não se perde.
        Opt("versao", Icons.Rounded.Refresh, if (p != null) (if (p < 100) "Baixando: $p%" else "Abrindo o instalador…") else if (vm.looking) "Procurando…" else if (r != null) "Atualizar agora" else "Verificar atualizações",
            if (r != null) "Listas, perfis, favoritos e histórico continuam iguais" else "O app também confere sozinho e avisa", hot = r != null) { if (p != null) Unit else if (r != null) vm.installUpdate() else vm.findUpdate() }
        if (p != null) Bar(p / 100f, Modifier.fillMaxWidth().padding(12.dp, 8.dp), C.accent)
    }
    Group("Automático") { Switch("sozinho", Icons.Rounded.Autorenew, "Atualizar sozinho", if (android.os.Build.VERSION.SDK_INT < 31) "Neste aparelho o Android sempre pergunta antes" else if (vm.updater.alone) "Instala quando você sai do app, sem perguntar" else "Começa a valer depois da primeira atualização pelo botão", vm.autoUpdate) { vm.autoUpdate = it } }
    if (r != null && r.notes.isNotEmpty()) Group("O que muda na ${r.name}") { r.notes.forEach { Note("•  $it") } }
}
private fun LazyListScope.about(vm: AppVm) {
    item { Group("Sobre o aplicativo") { Focusable("sobre0", {}, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), focusBg = Color(0x40C9D3E6)) { Row(Modifier.fillMaxWidth().padding(11.dp, 11.dp), Arrangement.spacedBy(13.dp)) { Tile(Icons.Rounded.LiveTv); Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { T("Conteúdo", 15.sp, bold = true)
        T("O Sintonia é só um player. O aplicativo não fornece canais, filmes nem séries: tudo vem das listas que você adiciona.", 13.sp, C.dim, lines = 4)
        T("O Sintonia não se responsabiliza por conteúdos de terceiros nem pelo que for acrescentado por eles.", 13.sp, C.dim, lines = 4) } } } } }
}

private fun summary(c: List<KindCount>, id: Long): String {
    fun n(k: Int) = java.text.NumberFormat.getIntegerInstance(java.util.Locale("pt", "BR")).format(c.firstOrNull { it.sourceId == id && it.kind == k }?.n ?: 0)
    return "Canais: ${n(Kind.LIVE)}, filmes: ${n(Kind.MOVIE)}, séries: ${n(Kind.SERIES)}"
}

/** Tudo de uma lista num lugar só. O que o provedor informa já vem preenchido. */
@Composable fun ListScreen(vm: AppVm, id: Long) {
    val sources by vm.sources.collectAsStateWithLifecycle()
    val s = sources.orEmpty().firstOrNull { it.id == id } ?: return
    val counts by produceState<List<KindCount>>(emptyList(), vm.revision) { value = vm.repo.dao.counts() }
    var name by remember { mutableStateOf(s.name) }; var epg by remember { mutableStateOf(s.epgUrl) }; var agent by remember { mutableStateOf(s.userAgent) }
    var server by remember { mutableStateOf(s.url) }; var user by remember { mutableStateOf(s.user) }; var pass by remember { mutableStateOf("") }
    var sure by remember { mutableStateOf(false) }; var phone by remember { mutableStateOf(false) }; var n by remember { mutableIntStateOf(0) }
    if (phone) PhoneDialog(vm, "Acesso da lista ${s.name}", listOf(tv.sintonia.app.Ask("server", "Servidor", server, url = true), tv.sintonia.app.Ask("user", "Usuário", user), tv.sintonia.app.Ask("pass", "Senha (vazia mantém a atual)", secret = true)), "Enviar para a TV", close = { phone = false }) { m -> server = m["server"].orEmpty(); user = m["user"].orEmpty(); pass = m["pass"].orEmpty(); n++; vm.setLogin(s, server, user, pass) }
    val date = remember { java.text.SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", java.util.Locale("pt", "BR")) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(96.dp), 28.dp, side(48.dp), 80.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { T(s.name, 28.sp, bold = true) }
        item { T(summary(counts, id), 14.sp, C.dim) }
        item { val d = Due.of(s, vm.clock); T(d?.text ?: "O provedor não informou quando esta lista vence.", 14.sp, if (d != null && (d.over || d.near)) C.accent else C.dim, d != null) }
        item { Line("ligada", "Usar esta lista", if (s.enabled) "Ligada" else "Desligada", first = true) { vm.edit(s.copy(enabled = !s.enabled)) } }
        item { Line("atualizar", "Atualizar agora", if (s.listAt > 0) "Última vez: ${date.format(java.util.Date(s.listAt))}" else "") { vm.update(s) } }
        item { Line("testar", "Testar conexão", "Vê se o servidor responde, se a conta está ativa e se os canais abrem") { vm.open(Screen.Status) } }
        item { Line("horas", "Atualizar a cada", "${s.every} horas") { val o = listOf(6, 12, 24, 48, 72); vm.edit(s.copy(every = o[(o.indexOf(s.every) + 1) % o.size])) } }
        item { Line("inicio", "Atualizar ao abrir o app", if (s.onStart) "Sim" else "Não") { vm.edit(s.copy(onStart = !s.onStart)) } }
        item { Head("Grupos visíveis") }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Canais", id = "g0") { vm.open(Screen.Categories(Kind.LIVE)) }; Btn("Filmes", id = "g1") { vm.open(Screen.Categories(Kind.MOVIE)) }; Btn("Séries", id = "g2") { vm.open(Screen.Categories(Kind.SERIES)) } } }
        item { Head("Dados da lista") }
        item { SaveRow("nome", { if (name.isNotBlank()) vm.edit(s.copy(name = name.trim())) }) { Field("Nome", name, { name = it }, width = 520.dp) } }
        item { SaveRow("epg", { vm.setGuideUrl(s, epg) }) { Field("Programação (EPG)", epg, { epg = it }, type = KeyboardType.Uri, hint = if (s.type == SourceType.XTREAM) "Automática. Um link aqui vale primeiro" else "Nenhuma", width = 520.dp) } }
        item { SaveRow("agente", { vm.edit(s.copy(userAgent = agent.trim())) }) { Field("User-Agent", agent, { agent = it }, hint = "Padrão. Mude só se o provedor pedir", width = 520.dp) } }
        if (s.type == SourceType.XTREAM) {
            item { Head("Acesso") }
            if (!PHONE) item { Btn("Digitar pelo celular", Icons.Rounded.Smartphone, id = "celular") { phone = true } }
            item(key = "servidor$n") { Field("Servidor", server, { server = it }, type = KeyboardType.Uri, width = 520.dp) }
            item(key = "usuario$n") { Field("Usuário", user, { user = it }, width = 520.dp) }
            item(key = "senha$n") { SaveRow("acesso", { vm.setLogin(s, server, user, pass) }) { Field("Senha", pass, { pass = it }, secret = true, hint = "Deixe vazio para manter a atual", width = 520.dp) } }
        }
        item { Spacer(Modifier.height(10.dp)); Btn(if (sure) word("Aperte de novo para excluir", "Toque de novo para excluir") else "Excluir lista", id = "excluir") { if (sure) vm.remove(s) else sure = true } }
    }
}
@Composable private fun SaveRow(id: String, save: () -> Unit, field: @Composable () -> Unit) = Beside(at = Alignment.Bottom) { field(); Btn("Salvar", id = "salvar$id", onClick = save) }

@Composable fun CategoriesScreen(vm: AppVm, kind: Int) {
    var cats by remember { mutableStateOf<List<Pair<CategoryCount, Boolean>>>(emptyList()) }
    val scope = rememberCoroutineScope()
    suspend fun load() { val ids = vm.ids(); val hid = vm.repo.dao.hidden(ids).filter { it.kind == kind }.map { it.category }.toSet(); cats = vm.repo.dao.allCategories(ids, kind).map { it to (it.category !in hid) } }
    LaunchedEffect(Unit) { load() }
    DisposableEffect(Unit) { onDispose { vm.changed() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(96.dp), 30.dp, side(48.dp), 80.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item { T("Categorias visíveis", 28.sp, bold = true) }
        item { T(word("OK mostra ou esconde. Categorias adultas começam escondidas.", "Toque para mostrar ou esconder. Categorias adultas começam escondidas."), 14.sp, C.dim, modifier = Modifier.padding(bottom = 8.dp)) }
        items(cats, key = { it.first.category }) { (c, on) ->
            Line("hc${c.category}", c.category, if (on) "Visível" else "Escondida", first = c == cats.first().first) {
                scope.launch { vm.ids().forEach { id -> if (on) vm.repo.dao.hide(Hidden(id, kind, c.category)) else vm.repo.dao.show(id, kind, c.category) }; load(); if (kind == Kind.LIVE) vm.relight() }
            }
        }
    }
}
