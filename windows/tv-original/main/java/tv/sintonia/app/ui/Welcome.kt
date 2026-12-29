package tv.sintonia.app.ui

import tv.sintonia.app.PHONE
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.AppVm
import tv.sintonia.app.Ask
import tv.sintonia.app.Screen

/** O quadro de entrada em primeiro plano, com o app aparecendo atrás. */
@Composable internal fun InFront(vm: AppVm, size: Modifier = Modifier.size(848.dp, 488.dp), content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(C.ink).then(if (PHONE) Modifier.systemBarsPadding() else Modifier), Alignment.Center) {
    Behind(vm)
    val shape = RoundedCornerShape(26.dp)
    Box((if (PHONE) Modifier.padding(16.dp) else size).clip(shape).background(Color(0xFF12161F)).background(Brush.radialGradient(listOf(C.accent.copy(alpha = .12f), Color.Transparent)))
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x52FFFFFF), Color(0x14FFFFFF))), shape), Alignment.Center, content = content)
}

/** Um retrato do app: menu, destaque e cartazes do momento. Nada aqui recebe o foco; sem internet, ficam os cartões lisos. */
@Composable private fun Behind(vm: AppVm) {
    LaunchedEffect(Unit) { vm.loadWindow() }
    val w = vm.window
    Box(Modifier.fillMaxSize().clearAndSetSemantics { }) {
        Pic(w?.back, Modifier.fillMaxWidth().height(330.dp)); Box(Modifier.fillMaxWidth().height(331.dp).fade(0f to Color(0x330B0D12), 1f to C.ink, vertical = true))
        Column(Modifier.padding(start = side(88.dp), top = 210.dp), Arrangement.spacedBy(12.dp)) {
            listOf(w?.movies.orEmpty(), w?.series.orEmpty()).forEachIndexed { r, l ->
                Box(Modifier.size(if (r == 0) 150.dp else 190.dp, 12.dp).clip(Pill).background(Color(0x40FFFFFF)))
                Row(Modifier.wrapContentWidth(Alignment.Start, true), Arrangement.spacedBy(12.dp)) { repeat(9) { n ->
                    Box(Modifier.size(104.dp, 156.dp).clip(Round).background(Brush.verticalGradient(listOf(TINTS[(n + r * 2) % TINTS.size], Color(0xFF161B25)))), Alignment.Center) {
                        if (l.getOrNull(n) == null) Ico(if (r == 0) Icons.Rounded.Movie else Icons.Rounded.Tv, 26.dp, Color(0x40FFFFFF)) else Pic(l[n], Modifier.fillMaxSize()) } } }
            }
        }
        if (!PHONE) Column(Modifier.fillMaxHeight().width(72.dp).background(Color(0xE60B0D12)).padding(vertical = 27.dp), Arrangement.spacedBy(21.dp), Alignment.CenterHorizontally) {
            Logo(26.dp); Spacer(Modifier.weight(1f)); tabs.forEach { t -> if (t.screen == Screen.Settings) Spacer(Modifier.weight(1f)); Ico(t.icon, 18.dp, if (t.screen == Screen.Home) C.text else C.dim) }
        }
        Box(Modifier.fillMaxSize().background(Color(0x6606070A)))
    }
}
private val TINTS = listOf(Color(0xFF3B2A3F), Color(0xFF24384A), Color(0xFF49312B), Color(0xFF2A4038), Color(0xFF3A3552))

/** A primeira coisa que a pessoa vê ao instalar: como ela quer entrar. */
@Composable fun Welcome(vm: AppVm) = InFront(vm, Modifier) {
    @Composable fun door(label: String, note: String, icon: ImageVector, first: Boolean = false, go: () -> Unit) = Focusable(label, go, Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), first = first, bg = Color(0x24C9D3E6), zoom = 1.03f) { f ->
        Row(Modifier.fillMaxWidth().padding(16.dp, 15.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(C.accent), Alignment.Center) { Ico(icon, 24.dp, C.ink) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(label, 19.sp, if (f) C.ink else C.text, true); T(note, 13.sp, if (f) C.ink.copy(alpha = .7f) else C.dim) }
            Ico(Icons.Rounded.ChevronRight, 22.dp, if (f) C.ink else C.dim)
        }
    }
    // Uma página só para os dois jeitos: a pessoa preenche o que o provedor enviou.
    val phone = rememberPhone("Adicionar minha lista", listOf(Ask("url", "Link da lista", url = true, head = "Se você recebeu um link"),
        Ask("user", "Usuário", head = "Se você recebeu usuário e senha"), Ask("pass", "Senha", secret = true), Ask("site", "Servidor (só se o provedor enviou)", url = true),
        Ask("epg", "Link da programação", url = true, head = "Opcional")), "Enviar para a TV", Unit) { m -> val link = m["url"].orEmpty(); val epg = m["epg"].orEmpty()
        if (link.isNotBlank()) vm.addList(false, "", link, "", "", epg) else vm.addList(true, "", m["site"].orEmpty(), m["user"].orEmpty(), m["pass"].orEmpty(), epg) }
    Row((if (PHONE) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(if (PHONE) 18.dp else 36.dp, if (PHONE) 24.dp else 30.dp), Arrangement.spacedBy(32.dp), Alignment.CenterVertically) {
        Column(Modifier.width(if (phone == null) 500.dp else 430.dp), Arrangement.spacedBy(11.dp)) {
            Logo(38.dp, 23.sp, alive = true); T("Como você quer entrar?", if (PHONE) 24.sp else 27.sp, lines = 2, bold = true, modifier = Modifier.padding(top = 6.dp))
            T("Use o que o seu provedor enviou. É só desta primeira vez.", 14.sp, C.dim, lines = 2, modifier = Modifier.padding(bottom = 4.dp))
            door("Lista M3U", "Entrar com o link da lista", Icons.Rounded.Link, true) { vm.open(Screen.AddList(false)) }
            door("Usuário e senha", "Entrar com o login do provedor", Icons.Rounded.Person) { vm.open(Screen.AddList(true)) }
            // Descendo das portas, o foco para no primeiro botão, e não no que estiver mais perto do meio.
            val low = remember { FocusRequester() }
            Buttons(Modifier.padding(top = 4.dp).focusProperties { onEnter = { if (vm.ownOnly) low.requestFocus() } }.focusGroup()) {
                if (vm.ownOnly) Box(Modifier.focusRequester(low)) { Btn("Usar só meus canais", Icons.Rounded.Check) { vm.skipList() } }
                Btn("Adicionar canal avulso", Icons.Rounded.Add) { vm.open(Screen.EditChannel(null)) }
            }
        }
        if (phone != null) PhoneSide(phone)
    }
}
