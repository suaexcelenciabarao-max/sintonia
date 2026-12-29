package tv.sintonia.app.ui

import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.C as Ink

val subSizes = listOf("Pequena" to 20, "Normal" to 26, "Grande" to 34, "Enorme" to 43, "Gigante" to 52)
val subColors = listOf("Branca" to 0xFFFFFFFF, "Amarela" to 0xFFFFD60A, "Azul-clara" to 0xFF1FE0F5, "Verde" to 0xFF3BE28A, "Laranja" to 0xFFFF9F43, "Rosa" to 0xFFFF7EB6, "Cinza" to 0xFFC4C9D4)
private val edges = listOf("Sem contorno", "Contorno preto", "Caixa preta")

/** A fala na tela, do jeito que a pessoa escolheu. */
@Composable fun BoxScope.Caption(text: String, s: SubStyle, /** o vídeo menor pede letra menor */ scale: Float = 1f) { if (text.isEmpty()) return
    val size = subSizes[s.size.coerceIn(0, subSizes.lastIndex)].second * scale
    val style = TextStyle(Color(subColors[s.color.coerceIn(0, subColors.lastIndex)].second), size.sp, if (s.bold) FontWeight.SemiBold else FontWeight.Normal, fontFamily = Outfit, lineHeight = (size * 1.25f).sp, textAlign = TextAlign.Center)
    Box(Modifier.align(Alignment.BottomCenter).padding(start = if (PHONE) 16.dp else 60.dp, end = if (PHONE) 16.dp else 60.dp, bottom = ((26 + s.lift * 14) * scale).dp).graphicsLayer { alpha = s.alpha / 100f }.then(if (s.edge == 2) Modifier.clip(Round).background(Color(0xCC000000)).padding(14.dp, 4.dp) else Modifier), Alignment.Center) {
        if (s.edge == 1) BasicText(text, style = style.copy(color = Color.Black, drawStyle = Stroke(size * .3f, join = StrokeJoin.Round)))
        BasicText(text, style = style)
    }
}

/** Painel de legendas em três colunas: idioma, legenda e aparência. */
@Composable fun SubPanel(style: SubStyle, onStyle: (SubStyle) -> Unit, files: List<SubFile>?, looking: Boolean, own: @Composable () -> Unit, ownOn: Boolean, picked: SubFile?, late: Long, onLate: (Long) -> Unit, sync: () -> Unit, pick: (SubFile) -> Unit) {
    val langs = remember(files) { Subtitles.byLanguage(files.orEmpty()) }
    var lang by remember { mutableStateOf(picked?.lang) }
    Row(Modifier.fillMaxSize().padding(start = 48.dp, top = 30.dp, end = 30.dp), Arrangement.spacedBy(22.dp)) {
        Column(Modifier.width(212.dp)) {
            T("Legendas", 26.sp, bold = true, modifier = Modifier.padding(bottom = 14.dp))
            LazyColumn(Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                @Composable fun line(id: String, label: String, n: Int, on: Boolean, first: Boolean, go: () -> Unit) = Focusable("l$id", go, Modifier.fillMaxWidth(), first = first, bg = if (on) Ink.tile else Color.Transparent, onFocus = go) { f ->
                    Row(Modifier.fillMaxWidth().padding(12.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) { T(label, 14.sp, if (f) Ink.ink else Ink.text, true, modifier = Modifier.weight(1f)); if (n > 0) Box(Modifier.clip(Pill).background(if (f) Color(0x260B0D12) else Ink.tile).padding(8.dp, 2.dp)) { T("$n", 11.sp, if (f) Ink.ink else Ink.text, true) } } }
                item(key = "video") { line("video", "Do vídeo", 0, lang == null, picked == null) { lang = null } }
                items(langs, key = { it.first }) { (k, l) -> line(k, Subtitles.language(k), l.size, lang == k, k == picked?.lang) { lang = k } }
                if (langs.isEmpty()) item(key = "nada") { T(if (looking) "Buscando legendas na internet…" else if (files == null) "Não consegui buscar legendas na internet agora." else "Nenhuma legenda na internet para este título.", 13.sp, Ink.dim, lines = 4, modifier = Modifier.padding(12.dp)) }
            }
        }
        Column(Modifier.weight(1f).padding(top = 6.dp)) {
            T(lang?.let { "${Subtitles.language(it)} · OpenSubtitles" } ?: "Legendas que vêm no vídeo", 13.sp, Ink.dim, true, modifier = Modifier.padding(bottom = 12.dp, top = 6.dp))
            if (lang == null) own()
            else LazyColumn(Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(langs.firstOrNull { it.first == lang }?.second.orEmpty(), key = { _, f -> f.url }) { n, f -> Focusable("s${f.url}", { pick(f) }, Modifier.fillMaxWidth(), bg = Ink.tileSoft) { on -> Row(Modifier.fillMaxWidth().padding(14.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { T("Opção ${n + 1}", 15.sp, if (on) Ink.ink else Ink.text, true); T(f.release.replace('.', ' '), 12.sp, if (on) Ink.ink else Ink.dim) }
                    if (f.url == picked?.url) Ico(Icons.Rounded.Check, 18.dp, if (on) Ink.ink else Ink.accent) } } }
            }
        }
        // "Sincronizar pela fala" entra no topo da coluna quando uma legenda é ligada: sem voltar ao começo, ficaria escondida.
        val look = rememberLazyListState(); LaunchedEffect(picked?.url) { withFrameNanos { }; look.scrollToItem(0) }
        LazyColumn(Modifier.width(296.dp).focusRestorer().focusGroup(), look, contentPadding = PaddingValues(top = 6.dp, bottom = 50.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (picked != null) {
                item(key = "sync") { Focusable("sync", sync, Modifier.fillMaxWidth(), bg = Ink.accent) { Row(Modifier.fillMaxWidth().padding(14.dp, 10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Sync, 20.dp, Ink.ink); Column { T("Sincronizar pela fala", 15.sp, Ink.ink, true); T("Escolha a frase que está sendo dita", 12.sp, Ink.ink) } } } }
                item(key = "atraso") { Stepper("Atraso da legenda", "%+.1f s".format(java.util.Locale("pt", "BR"), late / 1000f), { onLate(late - 100) }) { onLate(late + 100) } }
            }
            looks(style, onStyle)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.looks(style: SubStyle, onStyle: (SubStyle) -> Unit) {
    item(key = "tamanho") { Stepper("Tamanho", subSizes[style.size].first, { onStyle(style.copy(size = (style.size - 1).coerceAtLeast(0))) }) { onStyle(style.copy(size = (style.size + 1).coerceAtMost(subSizes.lastIndex))) } }
    item(key = "cor") { Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) { T("Cor: ${subColors[style.color].first.lowercase()}", 14.sp, Ink.dim)
        Row(Modifier.focusRestorer().focusGroup(), Arrangement.spacedBy(7.dp)) { subColors.forEachIndexed { n, (_, c) -> Focusable("cor$n", { onStyle(style.copy(color = n)) }, Modifier.size(32.dp), shape = Pill, bg = Color(c), focusBg = Color(c), zoom = 1.2f, ring = true) { if (n == style.color) Box(Modifier.fillMaxSize(), Alignment.Center) { Ico(Icons.Rounded.Check, 18.dp, Ink.ink) } } } } } }
    item(key = "contorno") { Stepper("Contorno", edges[style.edge], { onStyle(style.copy(edge = (style.edge + 2) % 3)) }, 136) { onStyle(style.copy(edge = (style.edge + 1) % 3)) } }
    item(key = "negrito") { Stepper("Negrito", if (style.bold) "Ligado" else "Desligado", { onStyle(style.copy(bold = !style.bold)) }) { onStyle(style.copy(bold = !style.bold)) } }
    item(key = "altura") { Stepper("Altura na tela", if (style.lift == 0) "Embaixo" else "+${style.lift}", { onStyle(style.copy(lift = (style.lift - 1).coerceAtLeast(0))) }) { onStyle(style.copy(lift = (style.lift + 1).coerceAtMost(12))) } }
    item(key = "opaca") { Stepper("Opacidade", "${style.alpha}%", { onStyle(style.copy(alpha = (style.alpha - 10).coerceAtLeast(30))) }) { onStyle(style.copy(alpha = (style.alpha + 10).coerceAtMost(100))) } }
}
/** Só a aparência da legenda, para a bandeja do celular. */
@Composable internal fun SubLook(style: SubStyle, onStyle: (SubStyle) -> Unit) = LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) { looks(style, onStyle) }

@Composable fun Stepper(label: String, value: String, less: () -> Unit, wide: Int = 96, more: () -> Unit) = Column(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
    T(label, 14.sp, Ink.dim)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Btn("−", id = "menos$label", onClick = less); Box(Modifier.width(wide.dp), Alignment.Center) { T(value, 15.sp, bold = true) }; Btn("+", id = "mais$label", onClick = more) }
}

/** As falas da legenda ao lado do filme: OK na que está sendo dita acerta o tempo dali para a frente. */
@Composable fun BoxScope.SayList(says: List<Say>, /** posição no vídeo já com o atraso */ now: Long, pick: (Say) -> Unit) {
    val here = says.indexOfLast { it.start <= now }.coerceAtLeast(0); val from = remember { here }
    val state = rememberLazyListState((from - 3).coerceAtLeast(0))
    Column(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(430.dp).background(Ink.ink.copy(alpha = .93f)).padding(start = side(40.dp), top = 28.dp, end = 16.dp)) {
        T("Sincronizar pela fala", 22.sp, bold = true)
        T(word("Ache a frase que está sendo dita e aperte OK bem na hora.", "Ache a frase que está sendo dita e toque nela bem na hora."), 13.sp, Ink.dim, lines = 2, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        LazyColumn(Modifier.focusGroup(), state, contentPadding = PaddingValues(bottom = 60.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            itemsIndexed(says, key = { n, _ -> n }) { n, s -> Focusable("fala$n", { pick(s) }, Modifier.fillMaxWidth(), first = n == from, bg = if (n == here) Ink.tile else Ink.tileSoft) { f -> Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), Arrangement.spacedBy(12.dp)) {
                T(clock(s.start), 12.sp, if (f) Ink.ink else if (n == here) Ink.accent else Ink.dim, true, modifier = Modifier.width(50.dp).padding(top = 2.dp)); T(s.text.replace('\n', ' '), 14.sp, if (f) Ink.ink else Ink.text, lines = 3, modifier = Modifier.weight(1f)) } } }
        }
    }
}
