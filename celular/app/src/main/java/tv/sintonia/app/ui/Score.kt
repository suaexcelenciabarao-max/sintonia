package tv.sintonia.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.PHONE
import tv.sintonia.app.Reminders
import tv.sintonia.app.data.*
import kotlin.math.*

internal fun ball(s: Sport) = when (s) { Sport.NFL -> Icons.Rounded.SportsFootball; Sport.NBA -> Icons.Rounded.SportsBasketball; Sport.F1 -> Icons.Rounded.SportsMotorsports; Sport.UFC -> Icons.Rounded.SportsMma; else -> Icons.Rounded.SportsSoccer }
/** O esporte pela palavra do aviso: o aviso guardado para fora do app só leva texto. */
fun sportOf(word: String) = when (word) { "Touchdown", "Field goal", "Pontapé inicial" -> Sport.NFL; "Fim de jogo", "Fim do 1º quarto", "Intervalo", "Fim do 3º quarto", "Prorrogação", "Bola ao alto" -> Sport.NBA; "Largada", "Bandeirada", "Pole" -> Sport.F1; "Luta principal", "Vitória" -> Sport.UFC; else -> Sport.SOCCER }
private fun part(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
/** Passa um pouco do ponto e volta. */
private fun pop(x: Float): Float { val y = x - 1; return 1 + 2.7f * y * y * y + 1.7f * y * y }

/**
 * Aviso de placar: a bola entra quicando, o cartão abre com o impacto, as letras pulam e chove papel picado nas cores do time.
 * Um relógio só, de três segundos, lido apenas ao desenhar; depois fica tudo parado.
 */
@Composable fun ScoreCard(word: String, team: String, score: String, league: String, crest: String?, sport: Sport, colors: Pair<Color, Color>, channel: String, watch: () -> Unit, /** com botões */ hands: Boolean = true, close: () -> Unit) {
    val t = remember { Animatable(0f) }; LaunchedEffect(Unit) { t.animateTo(1f, tween(3_000, easing = LinearEasing)) }
    val (a, b) = colors
    Box(Modifier.width(300.dp).height(150.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val v = t.value; val go = part(v, .2f, 1f); if (go <= 0f || go >= 1f) return@Canvas
            val r = kotlin.random.Random(11); val o = Offset(size.width * .5f, size.height * .42f)
            repeat(54) { n -> val an = r.nextFloat() * 2 * PI.toFloat(); val sp = .35f + r.nextFloat() * .8f; val s = go * 1.6f
                val x = o.x + cos(an) * sp * size.width * .62f * (1 - exp(-3f * s)); val y = o.y + sin(an) * sp * size.height * .7f * (1 - exp(-3f * s)) - size.height * .22f * (1 - exp(-4f * s)) + size.height * .42f * s * s
                val w = (3 + r.nextInt(4)).dp.toPx(); val spin = r.nextFloat() * 900f
                rotate(spin * s, Offset(x, y)) { drawRoundRect(listOf(a, b, Color.White, C.accent)[n % 4], Offset(x - w / 2, y - w / 4), Size(w, w * .55f), CornerRadius(1f), alpha = (1 - part(go, .6f, 1f))) } }
            val ring = part(v, .19f, .42f); if (ring in .01f.. .99f) drawCircle(a.copy(alpha = .55f * (1 - ring)), size.height * (.15f + .75f * ring), Offset(size.width * .13f, size.height * .4f), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
        }
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(vertical = 22.dp).graphicsLayer { val x = part(t.value, .17f, .34f); val s = if (x <= 0f) 0f else pop(x); scaleX = s; scaleY = .6f + .4f * s; alpha = part(t.value, .17f, .22f); transformOrigin = TransformOrigin(.12f, .5f); rotationZ = sin(part(t.value, .34f, .6f) * 4 * PI.toFloat()) * 1.4f * (1 - part(t.value, .34f, .6f)) }
            .clip(Soft).background(Color(0xF7151A23)).background(Brush.horizontalGradient(listOf(a.copy(alpha = .42f), Color.Transparent, b.copy(alpha = .16f)))).border(1.dp, Color(0x33FFFFFF), Soft)
            .drawWithContent { drawContent(); val x = part(t.value, .4f, .62f); if (x in .01f.. .99f) { val at = size.width * (x * 1.5f - .25f); drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0x59FFFFFF), Color.Transparent), Offset(at - 60.dp.toPx(), 0f), Offset(at + 60.dp.toPx(), size.height))) } }) {
            Row(Modifier.fillMaxWidth().padding(start = 64.dp, end = 12.dp, top = 9.dp, bottom = 9.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    val shout = if (word == "Gol") "GOOOL!" else word.uppercase() + "!"
                    Row(Modifier.semantics { contentDescription = "$word: $team!" }) { shout.forEachIndexed { n, c -> T("$c", if (shout.length > 13) 11.sp else if (shout.length > 8) 14.sp else 19.sp, lerp(a, Color.White, .45f), true, modifier = Modifier.clearAndSetSemantics { }.graphicsLayer { val x = part(t.value, .28f + n * .02f, .42f + n * .02f); val again = part(t.value, .62f + n * .02f, .74f + n * .02f); translationY = -(sin(x * PI.toFloat()) * 11 + sin(again * PI.toFloat()) * 6).dp.toPx(); alpha = part(x, 0f, .3f); val s = .5f + .5f * pop(x); scaleX = s; scaleY = s }) } }
                    T(team, 12.sp, bold = true)
                    T(score, 11.sp, C.dim, true, lines = 2, modifier = Modifier.graphicsLayer { val x = part(t.value, .46f, .6f); val s = 1 + .16f * sin(x * PI.toFloat()); scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, .5f) })
                }
                if (hands) Column(Modifier.focusGroup(), Arrangement.spacedBy(5.dp), Alignment.End) {
                    @Composable fun mini(id: String, label: String, first: Boolean, go: () -> Unit) = Focusable(id, go, shape = Pill, first = first, bg = Color(0x26FFFFFF)) { f -> T(label, 10.sp, if (f) C.ink else C.text, true, modifier = Modifier.padding(10.dp, 4.dp)) }
                    if (channel.isNotEmpty()) mini("golver", "Assistir", false, watch); mini("golnao", if (word == Goals.INVITE) "Agora não" else "Fechar", true, close)
                }
            }
        }
        // A bola: vem de cima à direita, quica e fica de escudo ao lado do nome.
        Box(Modifier.align(Alignment.CenterStart).padding(start = 13.dp).size(40.dp).graphicsLayer { val v = part(t.value, 0f, .2f); val far = 1 - v; translationX = far * 270.dp.toPx(); translationY = -abs(sin(v * 2.5f * PI.toFloat() + PI.toFloat() / 2)).let { if (v >= 1f) 0f else it } * 62.dp.toPx() * far; rotationZ = -far * 900f + part(t.value, .2f, .5f).let { -sin(it * PI.toFloat()) * 26f }; val hit = part(t.value, .19f, .27f); val s = 1 + .28f * sin(hit * PI.toFloat()); scaleX = s; scaleY = s }
            .clip(Pill).background(Brush.radialGradient(listOf(lerp(a, Color.White, .25f), a))), Alignment.Center) { if (crest.isNullOrEmpty()) Ico(ball(sport), 32.dp, Color.White) else { Ico(ball(sport), 38.dp, Color(0x40FFFFFF)); Pic(crest, Modifier.size(28.dp), ContentScale.Fit) } }
        if (league.isNotEmpty()) T(league, 9.sp, C.dim, true, modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp).graphicsLayer { alpha = part(t.value, .4f, .5f) }.clip(Pill).background(Color(0xCC0B0D12)).padding(7.dp, 2.dp))
    }
}

/** Quais jogos avisar, o que conta em cada esporte e se vale com outro app aberto. */
@Composable fun AlertsDialog(vm: AppVm, close: () -> Unit) = androidx.compose.ui.window.Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    val ctx = androidx.compose.ui.platform.LocalContext.current; val t = vm.tastes; vm.taste
    // Abre na opção em uso: na primeira da lista, um OK sem querer desligaria os avisos.
    val chosen = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(Unit) { repeat(3) { withFrameNanos { } }; runCatching { chosen.requestFocus() } }
    val permit = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    LazyColumn(Modifier.wide(560.dp).heightIn(max = if (PHONE) 640.dp else 500.dp).panel(RoundedBig, Color(0xFF171B24)), contentPadding = PaddingValues(22.dp, 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { T("Avisos durante os jogos", 20.sp, bold = true); T("Quando sai um gol, uma largada ou um resultado, um cartão pequeno aparece ${if (PHONE) "no alto" else "no canto"} da tela. Pode atrasar até um minuto.", 12.sp, C.dim, lines = if (PHONE) 4 else 2, modifier = Modifier.padding(top = 3.dp, bottom = 6.dp)) }
        item { vm.taste; Column(Modifier.focusGroup(), Arrangement.spacedBy(5.dp)) {
            val mine = t.teams.let { l -> if (l.isEmpty()) "Você ainda não segue nenhum time" else l.take(3).joinToString(", ") + if (l.size > 3) " e mais ${l.size - 3}" else "" }
            listOf(Triple(Icons.Rounded.NotificationsOff, "Não avisar", "Nenhum aviso de placar"), Triple(Icons.Rounded.Star, "Só os times que sigo", mine), Triple(Icons.Rounded.EmojiEvents, "Meus times e os principais jogos", "Também clássicos, decisões e jogos grandes")).forEachIndexed { i, (icon, name, note) -> val on = t.goals == i
                Focusable("gols$i", { t.goals = i; vm.tasted(); if (i > 0 && android.os.Build.VERSION.SDK_INT >= 33) permit.launch(android.Manifest.permission.POST_NOTIFICATIONS) }, (if (on) Modifier.focusRequester(chosen) else Modifier).fillMaxWidth(), shape = Soft, first = on, bg = if (on) C.accent.copy(alpha = .16f) else C.tileSoft) { f -> val ink = if (f) C.ink else C.text
                    Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Ico(icon, 20.dp, if (f) C.ink else if (on) C.accent else C.dim); Column(Modifier.weight(1f)) { T(name, 14.sp, ink, true); T(note, 11.sp, if (f) C.ink.copy(alpha = .7f) else C.dim, lines = if (PHONE) 3 else 1) }
                        if (on) Ico(Icons.Rounded.CheckCircle, 20.dp, if (f) C.ink else C.accent) else Box(Modifier.size(17.dp).border(1.5.dp, if (f) C.ink else Color(0x55FFFFFF), Pill)) } } }
        } }
        if (t.goals > 0) {
            item { T("O que avisar", 13.sp, C.dim, true, modifier = Modifier.padding(top = 8.dp)) }
            listOf(listOf(Sport.SOCCER to "Cada gol", Sport.NFL to "Início, touchdown e field goal", Sport.NBA to "Início, cada quarto e final"), listOf(Sport.F1 to "Largada, pole da F1 e pódio", Sport.UFC to "Lutas do card principal")).forEach { row -> item { vm.taste; Row(Modifier.fillMaxWidth().then(if (PHONE) Modifier.height(IntrinsicSize.Max) else Modifier).focusGroup(), Arrangement.spacedBy(8.dp)) { row.forEach { (s, what) -> val on = s in t.alerts
                Focusable("avisa${s.name}", { t.alerts = if (on) t.alerts - s else t.alerts + s; vm.tasted() }, Modifier.weight(1f).then(if (PHONE) Modifier.fillMaxHeight() else Modifier), shape = Soft, bg = if (on) C.accent.copy(alpha = .16f) else C.tileSoft) { f -> Column(Modifier.fillMaxWidth().padding(12.dp, 9.dp), Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Ico(ball(s), 20.dp, if (f) C.ink else if (on) C.accent else C.dim); if (on) Ico(Icons.Rounded.CheckCircle, 16.dp, if (f) C.ink else C.accent) }
                    T(s.label, 13.sp, if (f) C.ink else if (on) C.text else C.dim, true); T(what, 10.sp, if (f) C.ink.copy(alpha = .7f) else C.dim, lines = if (PHONE) 3 else 1) } } } } } }
            if (t.goals == 1 && (Sport.F1 in t.alerts || Sport.UFC in t.alerts)) item { T("Corridas e lutas não têm time: avisam sempre que estiverem marcadas.", 11.sp, C.dim) }
            item { vm.taste; Focusable("golsoutro", { t.nextGame = !t.nextGame; vm.tasted() }, Modifier.fillMaxWidth().padding(top = 4.dp), shape = Soft, bg = C.tileSoft) { f -> Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Ico(Icons.Rounded.SkipNext, 20.dp, if (f) C.ink else if (t.nextGame) C.accent else C.dim); Column(Modifier.weight(1f)) { T("Chamar para outro jogo", 14.sp, if (f) C.ink else C.text, true); T("Quando o jogo que você vê acaba e tem outro rolando", 11.sp, if (f) C.ink.copy(alpha = .7f) else C.dim, lines = if (PHONE) 3 else 1) }; Toggle(t.nextGame, f) } } }
            if (!tv.sintonia.app.PHONE) item { vm.taste; Focusable("golsfora", { t.goalsAway = !t.goalsAway; vm.tasted(); if (t.goalsAway && !Reminders.canCover(ctx) && !Reminders.askCover(ctx)) vm.message = Reminders.HOW }, Modifier.fillMaxWidth().padding(top = 4.dp), shape = Soft, bg = C.tileSoft) { f -> Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Ico(Icons.Rounded.PictureInPictureAlt, 20.dp, if (f) C.ink else if (t.goalsAway) C.accent else C.dim); Column(Modifier.weight(1f)) { T("Avisar fora do Sintonia", 14.sp, if (f) C.ink else C.text, true); T("Aparece mesmo com outro aplicativo aberto", 11.sp, if (f) C.ink.copy(alpha = .7f) else C.dim, lines = if (PHONE) 3 else 1) }; Toggle(t.goalsAway, f) } } }
        }
        item { Row(Modifier.padding(top = 8.dp).focusGroup(), Arrangement.spacedBy(10.dp)) { Btn("Pronto", primary = true, id = "avisosok", onClick = close); if (t.goals > 0) Btn("Ver um exemplo", Icons.Rounded.PlayArrow, id = "exemplo") { vm.tryGoal() } } }
    }
} }
private val RoundedBig = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)

/** Chave de ligar e desligar. */
@Composable private fun Toggle(on: Boolean, focus: Boolean) { val x by animateFloatAsState(if (on) 1f else 0f, label = "chave")
    Canvas(Modifier.size(36.dp, 20.dp).semantics { contentDescription = if (on) "Ligado" else "Desligado" }) { val r = size.height / 2; drawRoundRect(lerp(Color(0x66808896), C.accent, x), cornerRadius = CornerRadius(r)); drawCircle(if (focus) C.ink else Color.White, r * .76f, Offset(r + (size.width - 2 * r) * x, r)) } }
