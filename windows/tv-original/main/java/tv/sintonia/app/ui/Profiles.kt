@file:kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import tv.sintonia.app.AppVm
import tv.sintonia.app.R
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

/** Um rostinho: o desenho e a cor de fundo dele, usada na luz e no contorno. */
class Face(val pic: Int, val color: Color)
val PEOPLE = linkedMapOf(
    "cachos" to Face(R.drawable.av_cachos, Color(0xFFFCD860)), "coques" to Face(R.drawable.av_coques, Color(0xFF2BC4A9)), "gorro" to Face(R.drawable.av_gorro, Color(0xFFFA6F69)),
    "tiara" to Face(R.drawable.av_tiara, Color(0xFFB570ED)), "vovo" to Face(R.drawable.av_vovo, Color(0xFFFCA54B)), "fones" to Face(R.drawable.av_fones, Color(0xFF4FCADC)),
    "dino" to Face(R.drawable.av_dino, Color(0xFF6BC470)), "astronauta" to Face(R.drawable.av_astronauta, Color(0xFF4A4FC0)), "gatinha" to Face(R.drawable.av_gatinha, Color(0xFFFD92A4)),
    "detetive" to Face(R.drawable.av_detetive, Color(0xFFF2C467)), "cozinha" to Face(R.drawable.av_cozinha, Color(0xFFFE9E80)), "heroi" to Face(R.drawable.av_heroi, Color(0xFFDD4458)),
    "roqueiro" to Face(R.drawable.av_roqueiro, Color(0xFFA349CD)), "gamer" to Face(R.drawable.av_gamer, Color(0xFF6A55D8)), "ursinho" to Face(R.drawable.av_ursinho, Color(0xFFC0713C)),
    "pipoca" to Face(R.drawable.av_pipoca, Color(0xFF3E74C4)), "ninja" to Face(R.drawable.av_ninja, Color(0xFFD4404C)), "explorador" to Face(R.drawable.av_explorador, Color(0xFFB8AB6A)),
    "raposa" to Face(R.drawable.av_raposa, Color(0xFFF68936)), "robozinho" to Face(R.drawable.av_robozinho, Color(0xFF496DCE)), "gato" to Face(R.drawable.av_gato, Color(0xFFFE9C94)),
    "cachorro" to Face(R.drawable.av_cachorro, Color(0xFFFFBE55)), "alien" to Face(R.drawable.av_alien, Color(0xFF5FE07A)), "panda" to Face(R.drawable.av_panda, Color(0xFF7FDDB0)),
    "careta" to Face(R.drawable.av_careta, Color(0xFFFCCB4A)), "oculos" to Face(R.drawable.av_oculos, Color(0xFF33A6FA)), "estrelas" to Face(R.drawable.av_estrelas, Color(0xFFF0A9B8)),
    "soneca" to Face(R.drawable.av_soneca, Color(0xFFB190E7)), "pintora" to Face(R.drawable.av_pintora, Color(0xFFCE5FEC)), "mago" to Face(R.drawable.av_mago, Color(0xFF7D55C8)),
)
/** Símbolos, que usam a cor escolhida pela pessoa. */
val FACES = linkedMapOf("estrela" to Icons.Rounded.Star, "coracao" to Icons.Rounded.Favorite, "bola" to Icons.Rounded.SportsSoccer, "filme" to Icons.Rounded.Movie, "musica" to Icons.Rounded.MusicNote, "foguete" to Icons.Rounded.RocketLaunch, "pata" to Icons.Rounded.Pets, "robo" to Icons.Rounded.SmartToy, "flor" to Icons.Rounded.LocalFlorist, "bolo" to Icons.Rounded.Cake)
val HUES = listOf(Color(0xFFFF6A4D), Color(0xFF4DA3FF), Color(0xFF3CCB7F), Color(0xFFFFC23D), Color(0xFFB07BFF), Color(0xFFFF7BB5), Color(0xFF35C9C9), Color(0xFF9AA7BD))
/** O rostinho de quem não escolheu símbolo; quem nunca escolheu nada fica com a raposa. */
private fun face(p: Profile) = if (p.icon in FACES) null else PEOPLE[p.icon] ?: PEOPLE.getValue("raposa")
fun hue(p: Profile) = face(p)?.color ?: HUES[Math.floorMod(p.color, HUES.size)]
@Composable fun Avatar(p: Profile, size: Dp, modifier: Modifier = Modifier) { val f = face(p)
    if (f != null) Image(painterResource(f.pic), null, modifier.size(size).clip(CircleShape))
    else Box(modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(lerp(hue(p), Color.White, .18f), hue(p), lerp(hue(p), Color(0xFF2A0A28), .25f)))), Alignment.Center) { Ico(FACES.getValue(p.icon), size * .56f, lerp(hue(p), Color(0xFF14060F), .82f)) } }

/** Fundo escuro com duas luzes que passeiam bem devagar; uma delas toma a cor de quem está com o foco. No modo leve ficam paradas. */
@Composable private fun Lights(color: Color, still: Boolean, content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0D121D), Color(0xFF141B2A), Color(0xFF0C1019))))) {
    val c by animateColorAsState(color, tween(900), label = "luz")
    // Só a posição muda, lida na hora de desenhar: nada é montado de novo a cada quadro.
    val go = if (still) null else rememberInfiniteTransition(label = "luzes")
    @Composable fun walk(ms: Int): State<Float> = go?.animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = EaseInOutSine), RepeatMode.Reverse), label = "luz") ?: remember { mutableFloatStateOf(.35f) }
    val a = walk(13_000); val b = walk(17_000); val d = walk(9_000)
    Box(Modifier.size(760.dp).graphicsLayer { translationX = (-290 + 470 * a.value).dp.toPx(); translationY = (120 - 190 * b.value).dp.toPx(); alpha = .75f + .25f * d.value }.drawBehind { drawCircle(Brush.radialGradient(listOf(c.copy(alpha = .46f), c.copy(alpha = .16f), Color.Transparent))) })
    Box(Modifier.size(700.dp).graphicsLayer { translationX = (620 - 380 * b.value).dp.toPx(); translationY = (-330 + 300 * a.value).dp.toPx(); alpha = 1f - .3f * d.value }.drawBehind { drawCircle(Brush.radialGradient(listOf(Color(0x668A3FFF), Color(0x24E0407F), Color.Transparent))) })
    content()
}

/** Cartão de vidro do seletor. O contorno e o brilho têm a cor da pessoa. */
@Composable private fun DoorCard(id: String, color: Color, first: Boolean, dashed: Boolean = false, onFocus: () -> Unit, go: () -> Unit, content: @Composable ColumnScope.(Boolean) -> Unit) =
    Focusable(id, go, Modifier.size(142.dp, 178.dp), first = first, shape = RectangleShape, focusBg = Color.Transparent, onFocus = onFocus) { f ->
        val up by animateFloatAsState(if (f) 1f else 0f, spring(.6f, Spring.StiffnessMediumLow), label = "cartao")
        Column(Modifier.align(Alignment.Center).scale(.93f + .07f * up).size(126.dp, 158.dp).drawWithCache {
            val r = 16.dp.toPx(); val round = CornerRadius(r, r); val glass = Brush.verticalGradient(listOf(Color(0x3DB9C7E6), Color(0x1FB9C7E6))); val lit = Brush.verticalGradient(listOf(color.copy(alpha = .30f), Color(0x2EB9C7E6)))
            val edge = Brush.verticalGradient(listOf(lerp(color, Color.White, .35f), color)); val dash = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx())))
            onDrawBehind {
                val k = up.coerceIn(0f, 1f)
                // O brilho em volta: contornos cada vez mais largos e mais fracos.
                if (k > 0f) for (n in 5 downTo 1) { val g = n * 2.dp.toPx(); drawRoundRect(color.copy(alpha = .10f * k), Offset(-g, -g), Size(size.width + 2 * g, size.height + 2 * g), CornerRadius(r + g, r + g)) }
                drawRoundRect(Color(0xFF1B2333), cornerRadius = round); drawRoundRect(glass, cornerRadius = round, alpha = 1f - k); drawRoundRect(lit, cornerRadius = round, alpha = k)
                if (dashed && k < .5f) drawRoundRect(Color(0x66C9D3E6), cornerRadius = round, style = dash) else { drawRoundRect(Color(0x2EFFFFFF), cornerRadius = round, style = Stroke(1.dp.toPx())); drawRoundRect(edge, cornerRadius = round, alpha = k, style = Stroke(2.5.dp.toPx())) }
            }
        }.padding(top = 16.dp, start = 6.dp, end = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) { content(f) }
    }

/** Quem está assistindo? Aparece ao abrir, quando há mais de um perfil, e pelo desenho no menu. */
@Composable fun WhoScreen(vm: AppVm, exit: () -> Unit) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    val mem = LocalFocusMemory.current // o botão de baixo só entra depois que alguém tem o foco: antes, ele o tomava dos cartões
    var edit by remember { mutableStateOf(false) }; var near by remember { mutableStateOf(hue(vm.me)) }
    BackHandler { if (edit) edit = false else if (vm.cold) exit() else vm.choosing = false }
    // Mexer em perfil é coisa de adulto: some no infantil e, ao abrir o app com PIN ligado, até alguém entrar.
    val adult = !vm.kids && (!vm.cold || !vm.parents.on)
    Lights(near, vm.lite.on || vm.asleep) {
        Row(Modifier.fillMaxWidth().padding(side(48.dp), if (PHONE) 12.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) { Logo(34.dp, 21.sp, alive = !vm.asleep); Spacer(Modifier.weight(1f)); T(hour(vm.clock), 17.sp, C.dim, true) }
        Column(Modifier.fillMaxSize().padding(top = 46.dp).focusGroup(), Arrangement.Center, Alignment.CenterHorizontally) {
            T(if (edit) "Gerenciar perfis" else "Quem está assistindo?", if (PHONE) 25.sp else 34.sp, bold = true); T(if (edit) "Escolha o perfil que você quer mudar" else "Escolha um perfil para começar a assistir", 16.sp, C.dim, modifier = Modifier.padding(top = 5.dp, bottom = 14.dp))
            LazyRow(Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(horizontal = side(40.dp))) {
                items(vm.people, key = { it.id }) { p -> val c = hue(p)
                    DoorCard("quem${p.id}", c, p.id == vm.me.id, onFocus = { near = c }, go = { if (edit) vm.manage(p.id) else vm.enter(p) }) { f ->
                        /* a arte tem uns 140 pixels: até 70 dp a TV só diminui a figura, nunca estica */ Box(Modifier.padding(vertical = 9.dp)) { Avatar(p, 54.dp, Modifier.border(2.dp, lerp(c, Color.White, if (f) .55f else .2f), CircleShape)); if (edit) Box(Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape).background(C.text), Alignment.Center) { Ico(Icons.Rounded.Edit, 14.dp, C.ink) } }
                        T(p.name, 16.sp, bold = true, modifier = Modifier.padding(top = 8.dp))
                        Row(Modifier.padding(top = 4.dp).height(18.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                            @Composable fun note(i: androidx.compose.ui.graphics.vector.ImageVector, t: String) { val k = if (f) lerp(c, Color.White, .45f) else C.dim; Ico(i, 13.dp, k); T(t, 11.5.sp, k) }
                            if (p.kids) note(Icons.Rounded.ChildCare, "Infantil") else if (p.locked && vm.parents.on) note(Icons.Rounded.Lock, "Pede o PIN") else if (p.id == 1) note(Icons.Rounded.Star, "Perfil padrão") } } }
                if (adult) item(key = "novo") { DoorCard("quemnovo", C.accent, false, true, { near = C.accent }, { vm.manage(0) }) { f ->
                    Box(Modifier.padding(vertical = 9.dp).size(54.dp).clip(CircleShape).background(if (f) C.accent else Color(0x2EC9D3E6)), Alignment.Center) { Ico(Icons.Rounded.Add, 26.dp, if (f) C.ink else C.dim) }; T("Adicionar perfil", 13.5.sp, if (f) C.text else C.dim, true, modifier = Modifier.padding(top = 10.dp)) } }
            }
            Box(Modifier.padding(top = 14.dp).height(44.dp)) { if (adult && !mem.pending) Btn(if (edit) "Pronto" else "Gerenciar perfis", if (edit) Icons.Rounded.Check else Icons.Rounded.ManageAccounts, id = "quemgerir") { edit = !edit } }
        }
    }
}

/** Todos os rostinhos de uma vez; OK escolhe e volta. */
@Composable private fun AvatarPicker(vm: AppVm, p: Profile, close: () -> Unit, pick: (String) -> Unit) = CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    BackHandler { close() }; var near by remember { mutableStateOf(hue(p)) }; val now = if (p.icon in FACES || p.icon in PEOPLE) p.icon else "raposa"
    Lights(near, vm.lite.on || vm.asleep) { Column(Modifier.fillMaxSize().then(if (PHONE) Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp) else Modifier).focusGroup(), Arrangement.Center, Alignment.CenterHorizontally) {
        T("Escolha seu avatar", 30.sp, bold = true); T("Rostinhos e personagens para o seu perfil", 15.sp, C.dim, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        @Composable fun dot(k: String, size: Dp, c: Color) = Focusable("av$k", { pick(k) }, Modifier.size(size), first = k == now, shape = RectangleShape, focusBg = Color.Transparent, onFocus = { near = c }) { f ->
            val up by animateFloatAsState(if (f) 1f else 0f, spring(.55f, Spring.StiffnessMedium), label = "avatar")
            Box(Modifier.align(Alignment.Center).size(size).scale(.84f + .14f * up).border(if (f) 3.dp else 1.5.dp, if (f) Color.White else c.copy(alpha = .55f), CircleShape).padding(5.dp)) { Avatar(p.copy(icon = k), size - 10.dp) }
            if (k == now) Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).size(22.dp).clip(CircleShape).background(C.text), Alignment.Center) { Ico(Icons.Rounded.Check, 15.dp, C.ink) } }
        PEOPLE.entries.chunked(if (PHONE) 4 else 10).forEach { l -> Row { l.forEach { (k, v) -> dot(k, 84.dp, v.color) } } }
        T("Símbolos", 13.sp, C.dim, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)); Row(Modifier.slide()) { FACES.keys.forEach { k -> dot(k, 62.dp, HUES[Math.floorMod(p.color, HUES.size)]) } }
    } }
}

private val LIMITS = listOf(0, 30, 60, 90, 120, 180)
internal fun limitName(m: Int) = when { m == 0 -> "Sem limite"; m < 60 -> "$m min por dia"; m % 60 == 0 -> "${m / 60} h por dia"; else -> "${m / 60} h ${m % 60} por dia" }

@Composable fun EditProfileScreen(vm: AppVm, id: Int) {
    val old = vm.people.firstOrNull { it.id == id }; if (id != 0 && old == null) return
    var p by remember { mutableStateOf(old ?: Profile(name = "", color = vm.people.size, icon = (PEOPLE.keys - vm.people.map { it.icon }.toSet()).ifEmpty { PEOPLE.keys }.random())) }; var choose by remember { mutableStateOf(false) }; val mem = LocalFocusMemory.current
    var pin by remember { mutableStateOf<(() -> Unit)?>(null) }; var sure by remember { mutableStateOf(false) }
    if (choose) { AvatarPicker(vm, p, { mem.pending = true; choose = false }) { p = p.copy(icon = it); mem.pending = true; choose = false }; return }
    pin?.let { next -> NewPin(vm, { pin = null }) { pin = null; next() } }
    /** O infantil e o cadeado só valem com um PIN: sem ele, qualquer um sairia. */
    fun save(then: (Profile) -> Unit) { val now = p.copy(name = p.name.trim()); if (now.name.isEmpty()) { vm.message = "Dê um nome ao perfil."; return }
        val go = { vm.saveProfile(now) { then(it) }; Unit }; if ((now.kids || now.locked) && !vm.parents.on) pin = go else go() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(96.dp), if (PHONE) 4.dp else 28.dp, side(48.dp), 80.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { Avatar(p, 60.dp); Column { T(if (id == 0) "Novo perfil" else p.name.ifBlank { "Perfil" }, 27.sp, bold = true); T("Cada perfil tem os próprios favoritos, grupos, histórico e times.", 14.sp, C.dim) } } }
        item { Field("Nome", p.name, { p = p.copy(name = it.take(16)) }, first = true) }
        item { Focusable("avatar", { mem.last = "avatar"; choose = true }, shape = Soft, bg = C.tileSoft, focusBg = Color(0x40C9D3E6), ring = false) { Row(Modifier.width(460.dp).padding(14.dp, 11.dp), Arrangement.spacedBy(15.dp), Alignment.CenterVertically) { Avatar(p, 58.dp); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T("Trocar avatar", 16.sp, bold = true); T("${PEOPLE.size} rostinhos e ${FACES.size} símbolos", 13.sp, C.dim) }; Ico(Icons.Rounded.ChevronRight, 20.dp, C.dim) } } }
        if (p.icon in FACES) item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { T("Cor do símbolo", 13.sp, C.dim); Row(Modifier.slide().focusGroup(), Arrangement.spacedBy(7.dp)) { HUES.forEachIndexed { n, h -> Focusable("cor$n", { p = p.copy(color = n) }, Modifier.size(46.dp), shape = CircleShape, bg = h, ring = true) { if (hue(p) == h) Box(Modifier.fillMaxSize(), Alignment.Center) { Ico(Icons.Rounded.Check, 24.dp, C.ink) } } } } } }
        // O principal cuida das listas e dos outros perfis; e quem está usando agora não pode se trancar no infantil sem querer.
        if (id != 1 && id != vm.me.id) item { Line("infantil", "Perfil infantil", if (p.kids) "Sim" else "Não") { p = p.copy(kids = !p.kids, locked = false) } }
        if (p.kids) { item { T("Só mostra o que você liberar, com menu e cartões próprios. Para sair dele é preciso o PIN. Para a criança também não escolher o seu perfil ao abrir o app, ligue nele \"Pedir o PIN para entrar\".", 13.sp, C.dim, lines = if (PHONE) 7 else 3, modifier = Modifier.width(660.dp)) }
            item { Line("limite", "Tempo de uso", limitName(p.minutes)) { p = p.copy(minutes = LIMITS[(LIMITS.indexOf(p.minutes) + 1) % LIMITS.size]) } }
            item { Line("conteudo", "O que pode aparecer", if (id == 0 || old?.kids != true) "Salvar e escolher" else "Escolher") { save { n -> if (id == 0) vm.swap(Screen.EditProfile(n.id)); vm.open(Screen.KidsContent(n.id)) } } }
        } else item { Line("cadeado", "Pedir o PIN para entrar", if (p.locked) "Sim" else "Não") { p = p.copy(locked = !p.locked) } }
        item { Buttons(Modifier.padding(top = 8.dp)) { Btn("Salvar", primary = true, id = "perfilsalvar") { save { n -> vm.message = "Perfil ${n.name} salvo."; if (id == 0 && n.kids) { vm.swap(Screen.KidsContent(n.id)) } else vm.back() } }
            if (id > 1) Btn(if (sure) word("Aperte de novo: apaga os favoritos e o histórico dele", "Toque de novo para apagar tudo dele") else "Apagar perfil", id = "perfilapagar") { if (sure) { val o = old!!; vm.back(); vm.dropProfile(o) } else sure = true } } }
    }
}

/** O que o perfil infantil pode ver. Vem marcado o que tem nome de criança; o resto espera a decisão de um adulto. */
@Composable fun KidsContentScreen(vm: AppVm, id: Int) { val p = vm.people.firstOrNull { it.id == id } ?: return
    var kind by remember { mutableIntStateOf(Kind.LIVE) }; var turn by remember { mutableIntStateOf(0) }
    val cats by produceState<List<CategoryCount>>(emptyList(), kind) { value = vm.repo.dao.categories(vm.ids(), kind).filter { !Highlights.isAdult(it.category) }.sortedBy { if (Kids.sure(it.category)) 0 else if (Kids.maybe(it.category)) 1 else 2 } }
    val free by produceState<Set<Pair<Int, String>>?>(null, turn) { value = vm.repo.dao.kidCats(id).mapTo(HashSet()) { it.kind to it.category } }
    val work = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(side(96.dp), if (PHONE) 4.dp else 28.dp, side(48.dp), 80.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item { T("O que ${p.name} pode ver", 28.sp, bold = true) }
        item { T("As categorias com nome de criança já vêm liberadas. As outras ficam de fora até você liberar. Vale abrir a categoria antes, para conferir: os nomes vêm do provedor.", 14.sp, C.dim, lines = if (PHONE) 6 else 3, modifier = Modifier.width(660.dp)) }
        item { Buttons(Modifier.padding(vertical = 6.dp)) { listOf("Canais" to Kind.LIVE, "Filmes" to Kind.MOVIE, "Séries" to Kind.SERIES).forEach { (n, k) -> Btn("$n  ${free.orEmpty().count { it.first == k }}", primary = k == kind, first = k == Kind.LIVE, id = "kk$k") { kind = k } }; Btn("Pronto", id = "kkok") { vm.back() } } }
        items(cats, key = { "$kind${it.category}" }) { c -> val on = kind to c.category in free.orEmpty()
            Line("kc${c.category}", c.category, (if (on) "Liberada" else if (Kids.maybe(c.category)) "Fora  ·  confira antes" else "Fora") + "  ·  ${c.n}") { work.launch { if (on) vm.repo.dao.denyKids(id, kind, c.category) else vm.repo.dao.allowKids(listOf(KidCat(id, kind, c.category))); turn++ } } }
    }
}

/** Configurações, Perfis. */
@Composable internal fun ProfileSettings(vm: AppVm) = Column {
    Group("Quem usa este aparelho") {
        vm.people.forEach { p -> Focusable("perfil${p.id}", { vm.open(Screen.EditProfile(p.id)) }, Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), focusBg = Color(0x40C9D3E6)) { f -> Row(Modifier.fillMaxWidth().padding(11.dp, 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            Avatar(p, 36.dp); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(p.name, 15.sp, bold = true); T(if (p.kids) "Infantil  ·  ${limitName(p.minutes)}" else if (p.locked) "Pede o PIN para entrar" else if (p.id == 1) "Perfil principal" else "Favoritos e histórico próprios", 12.sp, if (f) C.text else C.dim) }
            if (p.id == vm.me.id) T("Usando agora", 13.sp, C.accent, true); Ico(Icons.Rounded.ChevronRight, 18.dp, Color(0x99FFFFFF)) } } }
        Opt("perfilnovo", Icons.Rounded.Add, "Novo perfil", "Para outra pessoa da casa ou para criança") { vm.open(Screen.EditProfile(0)) }
    }
    if (vm.people.size > 1) { var at by remember { mutableIntStateOf(vm.startIn) }; Group("Ao abrir o Sintonia") {
        val all = listOf(-1, 0) + vm.people.map { it.id }
        Opt("abrirem", Icons.Rounded.Login, "Começar em", "Quem fechar o app no perfil infantil volta nele", when (at) { 0 -> "Perguntar quem é"; -1 -> "Último usado"; else -> vm.people.firstOrNull { it.id == at }?.name ?: "Último usado" }, at != 0) { at = all[(all.indexOf(at) + 1) % all.size]; vm.startIn = at } } }
    T("As listas, o guia e as Configurações valem para todos.", 12.sp, C.dim, lines = 2, modifier = Modifier.padding(6.dp, 10.dp))
}
