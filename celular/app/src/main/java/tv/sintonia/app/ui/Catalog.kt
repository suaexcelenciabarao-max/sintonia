@file:kotlin.OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import tv.sintonia.app.word
import tv.sintonia.app.PHONE
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

/** O que o topo da tela descreve: muda conforme o item em foco. */
data class Hero(val key: String, val title: String, val facts: List<String> = emptyList(), val text: String = "", val cast: String = "", val image: String? = null, val poster: Boolean = false, /** símbolo do canal ou do campeonato, para quando não há cena */ val logo: String? = null, val game: Game? = null, /** etiqueta em cima do nome */ val tag: String = "", /** canal que está passando isto agora: o vídeo de fundo é o dele */ val channel: Item? = null)

fun heroOf(i: Item, m: Meta?): Hero = Hero("i${i.id}", m?.title ?: i.title,
    listOfNotNull(m?.rating?.takeIf { it > 0 }?.let { "★ %.1f".format(it) }, m?.genres?.ifEmpty { null }?.let(::dots) ?: i.category, m?.age?.ifEmpty { null }?.let { if (it == "L") "Livre" else it }, m?.runtime?.takeIf { it > 0 }?.let { span(it * 60_000L) }, m?.year?.ifEmpty { null } ?: i.year?.toString()),
    m?.overview.orEmpty(), m?.cast.orEmpty().take(3).joinToString { it.name },
    // Direto na imagem larga: enquanto a ficha não chega, nada de cartaz. Ele só aparece se o título não tiver outra.
    if (m == null) null else m.backdrop ?: m.poster ?: i.logo, m?.backdrop == null)
fun heroOf(c: Item, p: Programme?, now: Long): Hero = Hero("c${c.id}${p?.start}", p?.title ?: c.name,
    listOfNotNull(c.name, p?.genre?.ifEmpty { null }, p?.let { if (it.start > now) "${day(it.start, now)}, ${hour(it.start)}" else "${span(it.stop - now)} restantes" }), p?.desc.orEmpty(), image = p?.icon?.ifEmpty { null }, logo = c.logo, tag = if (p != null && p.start <= now) "AO VIVO" else "", channel = c.takeIf { p == null || p.start <= now })
fun heroOf(h: Highlight, now: Long): Hero = Hero(h.key, h.title, listOf(h.label, "${day(h.start, now)}, ${hour(h.start)}"),
    (if (h.game != null && !h.game.over) tv.sintonia.app.data.Agenda.toldLine(h.game) + ". " else "") + when { h.channel != null -> "No canal ${h.channel.name}." + if (h.start > now + 60_000) (if (h.film != null) " Aperte OK para agendar ou para ver o filme agora, que também está na sua lista." else " Aperte OK para agendar: aviso 5 minutos antes ou o canal abrindo sozinho.") else ""; h.slots.isNotEmpty() -> "Passa em ${tv.sintonia.app.data.Agenda.slotsLabel(h.slots)}. Aperte OK para escolher."; h.maybe.isNotEmpty() -> "Costuma passar em ${h.maybe.take(3).joinToString { it.name }}. Aperte OK para escolher."; h.game != null -> "Não achei o canal na sua lista. Aperte OK para procurar na sua lista."; else -> "Não encontrei esse evento nos seus canais." }, image = if (h.topic == Topic.SPORT) null else h.images.firstOrNull(), logo = h.game?.badge ?: h.channel?.logo ?: h.maybe.firstOrNull()?.logo, game = h.game,
    tag = if (now in h.start until h.stop && h.game?.over != true) "AO VIVO" else h.game?.stage.orEmpty().uppercase().ifEmpty { "DESTAQUE" }, channel = h.channel?.takeIf { now in h.start until h.stop && h.game?.over != true })

@Composable fun HeroText(h: Hero, modifier: Modifier, lines: Int = 3) = Column(modifier, Arrangement.spacedBy(7.dp)) {
    if (h.tag == "AO VIVO") LiveBadge() else if (h.tag.isNotEmpty()) Tag(h.tag, C.accent, C.ink)
    T(h.title, 30.sp, bold = true, lines = 2)
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { h.facts.take(5).forEach { T(it, 13.sp, if (it.startsWith("★")) C.accent else C.text, true, modifier = Modifier.widthIn(max = 220.dp)) } }
    if (h.text.isNotEmpty()) T(h.text, 15.sp, C.text, lines = lines)
    if (h.cast.isNotEmpty()) T("Com ${h.cast}", 13.sp, C.dim)
}

/** Fundo largo atrás das fileiras. Nunca um cartaz pequeno no canto: sem cena larga, o cartaz cobre tudo, escurecido; jogo ganha a arena com os escudos. */
@Composable fun HeroBackdrop(h: Hero?, /** onde o texto termina: os escudos ficam depois */ left: androidx.compose.ui.unit.Dp = 170.dp, crest: androidx.compose.ui.unit.Dp = 128.dp, video: (@Composable BoxScope.() -> Unit)? = null) = Box(Modifier.fillMaxSize()) {
    Fade(h?.let { Scene(it.image, it.poster, it.logo, it.game) }, 450) { v -> Box(Modifier.fillMaxSize()) {
        val area = Modifier.align(Alignment.TopEnd).fillMaxWidth(.72f).fillMaxHeight(.76f)
        when {
            v == null -> Unit
            v.game != null && v.game.pair -> Arena(v.game, area, crest, left)
            !v.image.isNullOrEmpty() -> if (v.poster) Pic(v.image, area.graphicsLayer { alpha = .42f }) else Backdrop(v.image, v.logo, area)
            !v.logo.isNullOrEmpty() -> Box(area.fade(0f to Color.Transparent, .55f to Color(0xFF1B2333), 1f to Color(0xFF131926))) { Pic(v.logo, Modifier.align(Alignment.Center).padding(start = 90.dp).size(440.dp, 260.dp).graphicsLayer { alpha = .3f }, ContentScale.Fit) }
        }
    } }
    // 16:9 exato: o vídeo é uma camada separada e, se sobrasse, vazaria para fora do degradê.
    if (video != null) Box(Modifier.align(Alignment.TopEnd).fillMaxHeight(.76f).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true), content = video)
    Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(.78f).fillMaxHeight(.77f).fade(0f to C.ink, .1f to C.ink, .45f to C.ink.copy(alpha = .35f), 1f to Color.Transparent))
    Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(.78f).fillMaxHeight(.77f).fade(.45f to Color.Transparent, 1f to C.ink, vertical = true))
}
private data class Scene(val image: String?, val poster: Boolean, val logo: String?, val game: Game?)

/** o mesmo antes e depois de atualizar a lista, ao contrário do número no banco */
val Item.key get() = "$sourceId.$kind.$rid"
sealed interface Card { val id: String }
data class ItemCard(val item: Item, val progress: Float? = null, /** abre direto de onde parou */ val resume: Progress? = null, val note: String = "") : Card { override val id get() = "i${item.key}" }
data class AirCard(val item: Item, val p: Programme) : Card { override val id get() = "a${item.key}" }
data class EventCard(val h: Highlight) : Card { override val id get() = "e${h.key}" }
/** cartaz que se abre em cena larga, com trailer, quando recebe o foco */
data class BigCard(val item: Item) : Card { override val id get() = "b${item.key}" }
data class MoreCard(val kind: Int, val category: String) : Card { override val id get() = "m$kind$category" }
data class ChannelCard(val item: Item) : Card { override val id get() = "k${item.key}" }
data class StandCard(val s: Standing) : Card { override val id get() = "t${s.league}" }
/** o filme ou a série do cartão */
fun Card.title(): Item? = (this as? ItemCard)?.item ?: (this as? KeptCard)?.item?.takeIf { it.kind != Kind.LIVE } ?: (this as? RankCard)?.item ?: (this as? BigCard)?.item
/** Minha lista: segurar OK oferece os favoritos e o histórico. [fav]: está nesta fileira por ser favorito. */
data class KeptCard(val item: Item, val fav: Boolean, val note: String = "") : Card { override val id get() = "h${item.key}" }
class ActionCard(override val id: String, val title: String, val text: String, /** pergunta feita antes de agir; sem ela, age no primeiro OK */ val ask: String? = null, val click: () -> Unit) : Card
data class GenreCard(val kind: Int, val g: Genre) : Card { override val id get() = "g$kind${g.name}" }
data class RankCard(val item: Item, val n: Int) : Card { override val id get() = "n${item.key}" }
class RowSpec(val title: String, val cards: List<Card>? = null, val load: (suspend () -> List<Card>)? = null, /** segunda parte do letreiro "TOP 10" */ val top: String? = null, val move: Move = Move.NONE, /** etiqueta ao lado do título */ val note: String = "") { val big get() = title in BIG; /** cartões já buscados: ao voltar, a fileira tem a mesma altura e nada pula */ var got: List<Card>? = null }
/** fileiras de cartões que crescem */
val BIG = setOf("Escolhidos para você", "Fora do comum", "Para assistir hoje")
/** [ROLL]: anda enquanto o foco está fora. [TOUR]: além disso, com o controle parado em cima, passa sozinha para o próximo. */
enum class Move { NONE, ROLL, TOUR }

@Composable fun CardView(vm: AppVm, card: Card, rowId: String, first: Boolean, openEvent: (Highlight) -> Unit, near: String? = null, onFocus: (Hero) -> Unit) {
    val id = rowId + card.id
    when (card) {
        is ItemCard -> if (card.resume != null) ResumeTile(vm, card, card.resume, id, first, near, onFocus) else Column(Modifier.width(108.dp).then(if (PHONE) Modifier.clickable(remember { MutableInteractionSource() }, null) { vm.open(Screen.Details(card.item)) } else Modifier)) { Focusable(id, { card.resume?.let { vm.resume(card.item, it) } ?: vm.open(Screen.Details(card.item)) }, Modifier.size(108.dp, 160.dp), first = first, bg = C.tile, ring = true, zoom = 1.08f, onLong = { vm.favor(card.item) }, onFocus = { onFocus(heroOf(card.item, vm.cachedMeta(card.item))) }) {
            PicOrName(card.item.logo, card.item.title, Modifier.fillMaxSize())
            if (card.note.isNotEmpty()) Box(Modifier.align(Alignment.BottomStart).padding(7.dp, 16.dp).clip(Round).background(C.ink.copy(alpha = .85f)).padding(7.dp, 3.dp)) { T(card.note, 11.sp, bold = true) }
            card.progress?.let { Bar(it, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), C.accent) }
            if (vm.isDone(card.item)) SeenBadge(Modifier.align(Alignment.TopEnd).offset((-6).dp, 6.dp))
        }; T(card.item.title, 12.sp, C.dim, modifier = Modifier.padding(top = 9.dp, start = 2.dp)) }
        is HeroCard -> HeroTile(vm, card, id, first, onFocus)
        is AirCard -> if (vm.kids) KidAir(vm, card, id, first, onFocus) else Focusable(id, { vm.watch(card.item) }, Modifier.size(200.dp, 124.dp), shape = Soft, first = first, ring = true, zoom = 1.08f, onLong = { vm.favor(card.item) }, onFocus = { onFocus(heroOf(card.item, card.p, vm.clock)) }) {
            Pic(card.p.icon, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(if (card.p.icon.isEmpty()) 0x00000000 else 0x8A0B0D12)).glass())
            Box(Modifier.fillMaxSize().fade(.5f to Color.Transparent, 1f to Color(0xD90B0D12), vertical = true))
            LiveBadge(Modifier.padding(9.dp)); qualityOf(card.item.name)?.let { Tag(it, Color(0x990B0D12), modifier = Modifier.align(Alignment.TopEnd).padding(9.dp)) }
            PicOrName(card.item.logo, plainName(card.item.name), Modifier.align(Alignment.TopCenter).padding(top = 30.dp).size(104.dp, 46.dp), ContentScale.Fit, size = 15.sp)
            val part = ((vm.clock - card.p.start).toFloat() / (card.p.stop - card.p.start)).coerceIn(0f, 1f)
            Column(Modifier.align(Alignment.BottomStart).padding(11.dp, 9.dp), Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { T(card.p.title, 12.sp, bold = true, modifier = Modifier.weight(1f)); T("${(part * 100).toInt()}%", 10.sp, C.dim, true, modifier = Modifier.padding(start = 6.dp)) }
                Bar(part, Modifier.fillMaxWidth(), C.accent)
            }
        }
        is BigCard -> if (PHONE) WideTile(vm, card.item, id)
        is CountCard -> if (PHONE) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { card.l.forEach { h -> GameTile(vm, GameCard(h, true), id + h.key, false, openEvent, onFocus) } } else CountTile(vm, card, id, first, openEvent, onFocus)
        is EventCard -> EventTile(vm, card.h, id, first, openEvent, onFocus)
        is GameCard -> GameTile(vm, card, id, first, openEvent, onFocus)
        is MiniCard -> MiniTile(vm, card.h, id, first, openEvent)
        is KeptCard -> KeptTile(vm, card, id, first, near, onFocus)
        is ChannelCard -> Focusable(id, { vm.watch(card.item) }, Modifier.size(164.dp, 100.dp), shape = Soft, first = first, ring = true, zoom = 1.08f, onLong = { vm.favor(card.item) }, onFocus = { onFocus(heroOf(card.item, null, vm.clock)) }) {
            Box(Modifier.fillMaxSize().glass()); PicOrName(card.item.logo, "", Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(110.dp, 48.dp), ContentScale.Fit, radio = isRadio(card.item))
            if (isRadio(card.item)) Tag("RÁDIO", modifier = Modifier.padding(7.dp))
            Row(Modifier.align(Alignment.BottomCenter).padding(10.dp, 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { T(plainName(card.item.name), 11.sp, bold = true, modifier = Modifier.weight(1f, false)); qualityOf(card.item.name)?.let { Tag(it) } }
        }
        is ActionCard -> { var sure by remember { mutableStateOf(false) }
            Focusable(id, { if (card.ask != null && !sure) sure = true else { sure = false; card.click() } }, Modifier.size(270.dp, 108.dp), first = first, bg = C.tileSoft, onFocus = { onFocus(Hero(id, card.title, text = card.text)) }) { f -> LaunchedEffect(f) { if (!f) sure = false }; Column(Modifier.padding(14.dp), Arrangement.spacedBy(5.dp)) { T(if (sure) card.ask.orEmpty() else card.title, 15.sp, if (f) C.ink else C.text, true, 2); T(card.text, 12.sp, if (f) C.ink else C.dim, lines = 3) } } }
        is RaceCard -> RaceTile(vm, card, id, first, openEvent, onFocus)
        is PodiumCard -> PodiumTile(vm, card, id, first, onFocus)
        is StandCard -> Focusable(id, { vm.open(Screen.Table(card.s)) }, Modifier.size(250.dp, 186.dp), shape = Soft, first = first, bg = C.tileSoft, ring = true, onFocus = { onFocus(Hero(id, card.s.league, listOf("Classificação atual"), "Aperte OK para ver a tabela completa.")) }) { f ->
            val g = card.s.groups.first(); val c = C.text; Box(Modifier.fillMaxSize().glass())
            Column(Modifier.padding(14.dp, 11.dp), Arrangement.spacedBy(5.dp)) {
                T(listOf(card.s.league, g.name).filter { it.isNotEmpty() }.distinct().joinToString(" · "), 13.sp, C.accent, true)
                g.rows.take(5).forEach { r -> Row(verticalAlignment = Alignment.CenterVertically) { T("${r.rank}", 12.sp, c, true, modifier = Modifier.width(22.dp)); Pic(r.logo, Modifier.size(16.dp), ContentScale.Fit); T(r.name, 12.sp, c, modifier = Modifier.padding(start = 6.dp).weight(1f)); T(if (card.s.league == "NBA" || card.s.league == "NFL") r.cells.take(2).joinToString("-") else r.cells.first(), 12.sp, c, true) } }
                T("Ver tabela completa", 11.sp, if (f) C.text else C.dim, true, modifier = Modifier.padding(top = 2.dp))
            }
        }
        is GenreCard -> {
            val pic by produceState<String?>(null, card.g.name) { value = vm.cover(card.g, card.kind) }
            Focusable(id, { vm.open(Screen.Grid(card.kind, card.g.name, card.g.cats)) }, Modifier.size(126.dp), first = first, bg = C.tile, ring = true, shape = Soft, zoom = 1.06f, onFocus = { onFocus(Hero(id, card.g.name, text = "Tudo o que a sua lista tem de ${card.g.name.lowercase()}.", image = pic)) }) {
                Pic(pic, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(0x80080A0E)))
                BasicText(card.g.name.uppercase(), Modifier.align(Alignment.Center).padding(8.dp), androidx.compose.ui.text.TextStyle(C.text, 14.sp, androidx.compose.ui.text.font.FontWeight.SemiBold, fontFamily = Outfit, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 17.sp))
            }
        }
        is RankCard -> Row(verticalAlignment = Alignment.Bottom) {
            Outlined("${card.n}", 84.sp, Modifier.offset(x = 7.dp, y = 12.dp))
            Focusable(id, { vm.open(Screen.Details(card.item)) }, Modifier.size(108.dp, 160.dp), first = first, bg = C.tile, ring = true, zoom = 1.08f, onLong = { vm.favor(card.item) }, onFocus = { onFocus(heroOf(card.item, vm.cachedMeta(card.item))) }) {
                PicOrName(card.item.logo, card.item.title, Modifier.fillMaxSize())
                if (vm.isDone(card.item)) SeenBadge(Modifier.align(Alignment.TopEnd).offset((-6).dp, 6.dp))
            }
        }
        is MoreCard -> Focusable(id, { vm.open(Screen.Grid(card.kind, card.category)) }, Modifier.size(108.dp, 160.dp), bg = C.tileSoft) { f -> T("Ver todos", 14.sp, if (f) C.ink else C.text, true, 2, Modifier.align(Alignment.Center)) }
    }
}

@Composable private fun KeptTile(vm: AppVm, card: KeptCard, id: String, first: Boolean, near: String?, onFocus: (Hero) -> Unit) {
    val i = card.item; var ask by remember { mutableStateOf(false) }; val mem = LocalFocusMemory.current; val live = i.kind == Kind.LIVE
    if (ask) {
        val loved by produceState(card.fav) { value = vm.repo.dao.isFavorite(i.sourceId, i.kind, i.rid) }
        fun leave() { mem.last = near; mem.pending = true }
        Menu(if (live) i.name else i.title, "Minha lista", { ask = false }, listOf<Pair<String, () -> Unit>>(
            (if (loved) "Tirar dos favoritos" else "Adicionar aos favoritos") to { if (card.fav) leave(); vm.toggleFavorite(i); Unit },
            "Apagar do histórico" to { if (!card.fav) leave(); vm.dropHistory(i); Unit }, "Colocar em um grupo" to { vm.favAsk = i }, "Organizar favoritos" to { vm.open(Screen.Organize()) }), art = i.logo, poster = !live)
    }
    if (live) Focusable(id, { vm.watch(i) }, Modifier.size(164.dp, 100.dp), shape = Soft, first = first, ring = true, zoom = 1.08f, onLong = { ask = true }, onFocus = { onFocus(heroOf(i, null, vm.clock)) }) {
        Box(Modifier.fillMaxSize().glass()); PicOrName(i.logo, "", Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(110.dp, 48.dp), ContentScale.Fit, radio = isRadio(i))
        Row(Modifier.align(Alignment.BottomCenter).padding(10.dp, 9.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { T(plainName(i.name), 11.sp, bold = true, modifier = Modifier.weight(1f, false)); qualityOf(i.name)?.let { Tag(it) } }
    } else Column(Modifier.width(108.dp)) { Focusable(id, { vm.open(Screen.Details(i)) }, Modifier.size(108.dp, 160.dp), first = first, bg = C.tile, ring = true, zoom = 1.08f, onLong = { ask = true }, onFocus = { onFocus(heroOf(i, vm.cachedMeta(i))) }) {
        PicOrName(i.logo, i.title, Modifier.fillMaxSize())
        if (card.note.isNotEmpty()) Box(Modifier.align(Alignment.BottomStart).padding(7.dp, 16.dp).clip(Round).background(C.ink.copy(alpha = .85f)).padding(7.dp, 3.dp)) { T(card.note, 11.sp, bold = true) }
        if (vm.isDone(i)) SeenBadge(Modifier.align(Alignment.TopEnd).offset((-6).dp, 6.dp))
    }; T(i.title, 12.sp, C.dim, modifier = Modifier.padding(top = 9.dp, start = 2.dp)) }
}

/** Letra vazada, só com o contorno prateado. */
@Composable private fun Outlined(s: String, size: androidx.compose.ui.unit.TextUnit, modifier: Modifier = Modifier) {
    val base = androidx.compose.ui.text.TextStyle(fontSize = size, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontFamily = Outfit, lineHeight = size, letterSpacing = (-2).sp)
    val w = with(androidx.compose.ui.platform.LocalDensity.current) { 1.6.dp.toPx() }
    Box(modifier) {
        BasicText(s, style = base.copy(color = Color(0xFF151A24)))
        BasicText(s, style = base.copy(brush = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFE6EAF2), Color(0xFF6C7587), Color(0xFFC9D0DC))), drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(w)))
    }
}
@Composable private fun TopTitle(second: String) = Row(Modifier.padding(start = side(92.dp), bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Outlined("TOP 10", 46.sp)
    BasicText("${second.uppercase()}\nDE HOJE", style = androidx.compose.ui.text.TextStyle(C.text, 13.sp, fontFamily = Outfit, letterSpacing = 3.5.sp, lineHeight = 18.sp))
}

/** Continuar assistindo: cartão largo, com a cena, quanto falta e o episódio. */
@Composable private fun ResumeTile(vm: AppVm, card: ItemCard, p: Progress, id: String, first: Boolean, /** cartão vizinho, que recebe o foco se este sair */ near: String?, onFocus: (Hero) -> Unit) {
    val i = card.item
    val m by produceState(vm.cachedMeta(i), i.id) { value = vm.art(i) }
    val ep by produceState<Episode?>(null, i.id, p.season, p.number) { if (p.season > 0) value = try { vm.episodes(i).firstOrNull { it.season == p.season && it.number == p.number } } catch (e: java.io.IOException) { null } catch (e: UserError) { null } }
    var ask by remember { mutableStateOf(false) }; val mem = LocalFocusMemory.current
    if (ask) Menu(i.title, "Continuar assistindo", { ask = false }, listOf(
        "Tirar de Continuar assistindo" to { mem.last = near; mem.pending = true; vm.drop(i); Unit }, (if (vm.kids) "Colocar ou tirar dos favoritos" else "Favoritos e grupos") to { vm.favor(i) }, "Ver detalhes" to { vm.open(Screen.Details(i)) }), art = i.logo)
    Focusable(id, { vm.resume(i, p) }, Modifier.size(228.dp, 128.dp), shape = Soft, first = first, bg = C.tile, ring = true, zoom = 1.06f, onLong = { ask = true }, onFocus = { onFocus(heroOf(i, vm.cachedMeta(i))) }) {
        val wide = m?.backdrop ?: ep?.image?.ifEmpty { null }
        if (wide != null) Pic(wide, Modifier.fillMaxSize()) else if (m != null) Pic(i.logo, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().fade(.3f to Color.Transparent, 1f to Color(0xF0080A0E), vertical = true))
        val badge = if (p.duration > 0) "Faltam ${span(p.duration - p.position)}" else if (p.season > 0) "Próximo episódio" else ""
        if (badge.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).clip(Round).background(Color(0xCC0B0D12)).padding(8.dp, 4.dp)) { T(badge, 11.sp, bold = true) }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(11.dp, 9.dp), Arrangement.spacedBy(1.dp)) {
            if (p.season > 0) T("T${p.season} E${p.number}", 10.sp, C.text, true)
            T(i.title, 14.sp, bold = true); ep?.title?.let { T(it, 11.sp, C.dim) }
            if (card.progress != null && card.progress > 0f) Bar(card.progress, Modifier.padding(top = 5.dp).fillMaxWidth())
        }
    }
}

/** Menu curto de um cartão, aberto ao segurar OK. */
@Composable fun Menu(title: String, note: String, close: () -> Unit, options: List<Pair<String, () -> Unit>>, cancel: String = "Cancelar", /** só no celular: a imagem ao lado do nome */ art: String? = null, poster: Boolean = true) = if (PHONE) RiseMenu(title, note, art, poster, close, options.map { (l, go) -> Act(l, go = go) }, cancel) else androidx.compose.ui.window.Dialog(close) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
    // O OK que abriu o menu ainda está apertado: a primeira soltura não conta.
    Column(Modifier.width(420.dp).clip(Soft).background(Color(0xFF1C212B)).padding(24.dp), Arrangement.spacedBy(8.dp)) {
        T(title, 20.sp, bold = true, lines = 2); T(note, 13.sp, C.dim, modifier = Modifier.padding(bottom = 6.dp))
        (options + (cancel to {})).forEachIndexed { n, (label, go) -> Focusable("menu$n", { close(); go() }, Modifier.fillMaxWidth(), first = n == 0, bg = C.tileSoft) { f -> T(label, 15.sp, if (f) C.ink else C.text, true, modifier = Modifier.padding(14.dp, 10.dp)) } }
    }
} }

/** Um destaque: jogo com os escudos nas cores dos times, ou programa com a imagem dele. */
@Composable fun EventTile(vm: AppVm, h: Highlight, id: String, first: Boolean, open: (Highlight) -> Unit, onFocus: (Hero) -> Unit) =
    Focusable(id, { open(h) }, Modifier.size(236.dp, 124.dp), shape = Soft, first = first, ring = true, zoom = 1.04f, onFocus = { onFocus(heroOf(h, vm.clock)) }) {
        val set by vm.reminders.collectAsState(); val g = h.game?.let { vm.scores[it.key] ?: it }
        if (g?.pair == true) { val (a, b) = g.colors; Box(Modifier.fillMaxSize().background(Color(0xFF10141D)).background(Brush.linearGradient(0f to a.copy(alpha = .62f), .49f to a.copy(alpha = .16f), .51f to b.copy(alpha = .16f), 1f to b.copy(alpha = .62f)))) }
        else if (h.topic != Topic.SPORT) { val pic by produceState(h.images.firstOrNull(), h.key) { if (h.film != null) vm.scene(h)?.let { value = it } }
            Pic(pic, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().background(Color(if (pic == null) 0x00000000 else 0x730B0D12))) }
        Box(Modifier.fillMaxSize().glass(tint = if (g?.pair == true) Color(0xFF5A6478) else Color(0xFFC9D3E6)))
        Box(Modifier.fillMaxSize().fade(.45f to Color.Transparent, 1f to Color(0xCC0B0D12), vertical = true))
        Column(Modifier.fillMaxSize().padding(12.dp, 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(h.label, 11.sp, C.accent, true, modifier = Modifier.weight(1f))
                if (set.any { it.key == h.key }) Ico(Icons.Rounded.Notifications, 15.dp)
                if (g?.live == true || g?.over != true && vm.clock in h.start until h.stop) LiveBadge() else T(if (g?.over == true) g.clock else "${day(h.start, vm.clock)} ${hour(h.start)}", 11.sp, C.text, true)
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                if (g?.pair == true) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { Side(g.homeLogo, g.home, 40.dp); T(if (g.homeScore.isNotEmpty()) "${g.homeScore} x ${g.awayScore}" else "VS", 15.sp, bold = true); Side(g.awayLogo, g.away, 40.dp) }
                else (g?.badge ?: h.channel?.logo)?.let { Pic(it, Modifier.size(96.dp, 34.dp), ContentScale.Fit) }
            }
            T(h.title, 13.sp, bold = true)
            Row(verticalAlignment = Alignment.CenterVertically) { T(if (h.game != null) where(h) else h.channel?.name ?: if (h.slots.isNotEmpty()) tv.sintonia.app.data.Agenda.slotsLabel(h.slots) else if (h.maybe.isNotEmpty()) "Canal a confirmar" else "", 11.sp, C.dim, modifier = Modifier.weight(1f))
                val mine by produceState(h.film, h.key) { value = vm.owned(h) }
                if (mine != null) Row(Modifier.padding(end = 5.dp).clip(Pill).background(Color(0x33FFFFFF)).padding(7.dp, 2.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.PlayArrow, 11.dp); T("Na lista", 10.sp, bold = true) }
                if (h.start > vm.clock + 60_000 && g?.over != true && set.none { it.key == h.key }) Row(Modifier.clip(Pill).background(Color(0x33FFFFFF)).padding(7.dp, 2.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.NotificationsActive, 11.dp); T("Agendar", 10.sp, bold = true) } }
        }
    }

/** Topo que descreve o item em foco + fileiras. Usado no Início e em Minha TV. */
@Composable fun RowsScreen(vm: AppVm, rows: List<RowSpec>?, empty: String) {
    if (PHONE) { PhonePage(vm, rows, empty, emptyList()); return }
    var hero by remember { mutableStateOf<Hero?>(null) }
    var target by remember { mutableStateOf<Item?>(null) }; var near by remember { mutableStateOf<List<Item>>(emptyList()) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val openEvent = rememberHighlightOpener(vm, direct = true)
    // O canal em foco começa a passar no fundo. Uma conexão só: nada de prévia com a janelinha aberta.
    var preview by remember { mutableStateOf<Item?>(null) }
    if (rows.orEmpty().any { r -> r.cards.orEmpty().any { it is EventCard } }) Every(Unit) { vm.refreshScores(); 60_000 }
    val on = vm.previews && vm.homePreview && !vm.held
    LaunchedEffect(preview, on) { if (on) { val c = preview; if (c == null) { delay(250); vm.live.stop() } else { delay(900); vm.preview(c) } } }
    DisposableEffect(Unit) { onDispose { if (!vm.held && vm.stack.last() != Screen.Live) vm.live.stop() } }
    // Busca a ficha só quando o foco para num título, para não disparar um pedido por tecla.
    LaunchedEffect(target) { val i = target ?: return@LaunchedEffect; if (vm.cachedMeta(i) == null) { delay(200); val m = vm.meta(i); if (target == i) hero = heroOf(i, m) }
        // Adianta os dois vizinhos: ao andar para o lado, a imagem já está pronta.
        delay(500); near.forEach { n -> val m = vm.meta(n); m.backdrop?.let { coil3.SingletonImageLoader.get(ctx).enqueue(coil3.request.ImageRequest.Builder(ctx).data(it).build()) } }
    }
    // Destaque de filme: a cena larga vem da ficha dele.
    var event by remember { mutableStateOf<Highlight?>(null) }
    LaunchedEffect(event) { val h = event ?: return@LaunchedEffect; if (h.topic == Topic.SPORT) return@LaunchedEffect; delay(150); val u = vm.scene(h) ?: return@LaunchedEffect; if (event == h && hero?.key == h.key) hero = hero?.copy(image = u) }
    val airing = on && preview != null && vm.live.channel?.id == preview?.id && vm.live.status == tv.sintonia.app.player.LivePlayer.Status.PLAYING
    HeroBackdrop(hero, video = if (airing) ({ LiveVideo(vm.live) }) else null)
    if (rows == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { T("Carregando…", 16.sp, C.dim) }; return }
    if (rows.isEmpty()) { Empty(empty); return }
    hero?.let { HeroText(it, Modifier.padding(start = 92.dp, top = 40.dp).width(430.dp)) }
    val tall = remember { booleanArrayOf(false) }
    // Os destaques podem chegar depois das outras fileiras: se ninguém mexeu ainda, a página volta ao topo e o foco vai para eles.
    val state = rememberLazyListState(); val mem = LocalFocusMemory.current; var touched by remember { mutableStateOf(false) }; var top by remember { mutableStateOf(rows[0].title) }
    LaunchedEffect(rows[0].title) { if (top != rows[0].title) { top = rows[0].title; if (!touched) { state.scrollToItem(0); mem.last = null; mem.pending = true } } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides lifted(tall, 38.dp, 70.dp)) {
        LazyColumn(Modifier.onPreviewKeyEvent { touched = true; false }.fillMaxSize().padding(top = 268.dp), state = state, contentPadding = PaddingValues(bottom = 90.dp)) {
            itemsIndexed(rows, key = { _, r -> r.title }) { n, r -> Shelf(vm, r, n == 0, openEvent) { c, next, h ->
                tall[0] = r.top != null; near = next.mapNotNull { it.title() }; hero = h; target = c.title(); event = (c as? EventCard)?.h; preview = when (c) { is AirCard -> c.item; is ChannelCard -> c.item; is KeptCard -> c.item.takeIf { it.kind == Kind.LIVE }
                    // O que ainda vai passar mostra a cena do filme ou a arena do jogo, nunca o que está no canal agora.
                    is EventCard -> c.h.channel?.takeIf { _ -> vm.clock in c.h.start until c.h.stop && c.h.game?.over != true }; else -> null }
            } }
        }
    }
}

@Composable private fun Empty(text: String) = Box(Modifier.fillMaxSize().padding(start = 96.dp), Alignment.CenterStart) { T(text, 18.sp, C.dim, lines = 3, modifier = Modifier.widthIn(max = 520.dp)) }

/** Distância do topo em que a fileira em foco para. O letreiro do Top 10 é mais alto que um título comum. */
@Composable private fun lifted(tall: BooleanArray, normal: androidx.compose.ui.unit.Dp, high: androidx.compose.ui.unit.Dp): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val (a, b) = with(androidx.compose.ui.platform.LocalDensity.current) { normal.toPx() to high.toPx() }
    return remember(a, b) { object : androidx.compose.foundation.gestures.BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - if (tall[0]) b else a } }
}

/** Uma fileira com título; as categorias só são buscadas quando chegam perto da tela. */
@Composable fun Shelf(vm: AppVm, r: RowSpec, first: Boolean, open: (Highlight) -> Unit, onFocus: (Card, List<Card>, Hero) -> Unit) {
    // Ao atualizar, os cartões antigos ficam até os novos chegarem: sem eles a seleção se perderia.
    var cards by remember(r.title) { mutableStateOf(r.cards ?: r.got) }
    LaunchedEffect(r) { cards = (r.cards ?: r.got ?: r.load?.invoke())?.distinctBy { it.id }; r.got = cards }
    val list = cards
    val state = rememberLazyListState(); var inside by remember { mutableStateOf(false) }; var touch by remember { mutableIntStateOf(0) }
    val fm = androidx.compose.ui.platform.LocalFocusManager.current; val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    if (r.move != Move.NONE && vm.moves) LaunchedEffect(inside, touch, list?.size) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            if (!inside) { delay(3_000L + r.title.length % 4 * 700L); while (true) { delay(4_500); if (state.canScrollForward) state.animateScrollToItem(state.firstVisibleItemIndex + 1) else state.animateScrollToItem(0) } }
            // Uma volta só: sem ninguém na sala, não fica abrindo canais no fundo a noite toda.
            else if (r.move == Move.TOUR) repeat(24) { delay(14_000); if (!fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)) return@repeatOnLifecycle }
        }
    }
    Column(Modifier.heightIn(min = if (list == null) 206.dp else 0.dp)) {
        if (list != null && list.isEmpty()) return@Column
        if (r.top != null) TopTitle(r.top) else Row(Modifier.padding(start = side(92.dp), top = 6.dp, bottom = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { T(r.title, 17.sp, bold = true); if (r.note.isNotEmpty()) Box(Modifier.border(1.dp, Red, Pill).padding(10.dp, 3.dp)) { T(r.note, 10.sp, Color(0xFFFF8A80), true) } }
        if (r.big && !PHONE) { BigShelf(vm, r.title, list.orEmpty().filterIsInstance<BigCard>(), first, about = r.title != "Para assistir hoje") { c, h -> onFocus(c, emptyList(), h) }; return@Column }
        CompositionLocalProvider(LocalBringIntoViewSpec provides pivot(92.dp)) {
            LazyRow(Modifier.onFocusChanged { inside = it.hasFocus }.onPreviewKeyEvent { touch++; false }.focusRestorer().focusGroup(), state, contentPadding = PaddingValues(start = side(92.dp), end = side(48.dp), bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(list.orEmpty(), key = { _, c -> c.id }) { i, c -> CardView(vm, c, r.title, first && i == 0, open, (list.orEmpty().getOrNull(i + 1) ?: list.orEmpty().getOrNull(i - 1))?.let { r.title + it.id }) { h -> onFocus(c, list.orEmpty().drop(i + 1).take(2), h) } }
            }
        }
    }
}

/** Filmes e Séries: o destaque é o começo da página e sobe junto com ela, deixando a tela toda para os cartazes. */
@Composable internal fun PageScreen(vm: AppVm, rows: List<RowSpec>?, empty: String, picked: List<Item>, /** ocupa o topo até os destaques ficarem prontos: a página abre na hora e nada muda de lugar */ spare: Item?) {
    val stars = picked.ifEmpty { listOfNotNull(spare) }
    if (PHONE) { PhonePage(vm, rows, empty, stars); return }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val count = stars.size; val spot = count > 0
    var onStar by remember { mutableStateOf(true) }
    LaunchedEffect(onStar, page, count, vm.moves) { if (onStar && count > 1 && vm.moves) { delay(9_000); page = (page + 1) % count } }
    val star = if (spot) stars[page % count] else null
    var starMeta by remember(star?.id) { mutableStateOf(star?.let { vm.cachedMeta(it) }) }
    LaunchedEffect(star?.id, vm.revision) { if (star != null) starMeta = vm.art(star) }
    // Adianta a ficha do título em foco: ao entrar, a imagem e o trailer já estão a caminho.
    var target by remember { mutableStateOf<Item?>(null) }
    LaunchedEffect(target) { target?.let { delay(350); vm.art(it) } }
    LaunchedEffect(Unit) { if (!vm.held) vm.live.stop() }
    val openEvent = rememberHighlightOpener(vm, direct = true)
    if (rows == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { T("Carregando…", 16.sp, C.dim) }; return }
    if (rows.isEmpty()) { Empty(empty); return }
    val tall = remember { booleanArrayOf(false) }
    val rest = lifted(tall, 88.dp, 104.dp)
    val spec = remember(rest) { object : androidx.compose.foundation.gestures.BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (onStar) offset - containerSize else rest.calculateScrollDistance(offset, size, containerSize) } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (spot) 0.dp else 40.dp, bottom = 120.dp)) {
            if (star != null) item(key = "\u0000destaque") { Box(Modifier.fillMaxWidth().height(408.dp)) {
                // A imagem é mais alta que o bloco e some por baixo da primeira fileira.
                Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).fillMaxWidth().height(540.dp)) { StarBackdrop(starMeta?.backdrop, star.logo.takeIf { starMeta != null }) }
                StarPanel(vm, star, starMeta, page % count, count, Modifier.fillMaxSize(), { onStar = true; target = null }) { page = it }
            } }
            itemsIndexed(rows, key = { _, r -> r.title }) { n, r -> Shelf(vm, r, n == 0 && !spot, openEvent) { c, _, _ -> onStar = false; tall[0] = r.top != null; target = c.title() } }
        }
    }
}

@Composable private fun StarBackdrop(url: String?, poster: String?) = Box(Modifier.fillMaxSize()) {
    Fade(url to poster, 700) { (u, p) -> Backdrop(u, p, Modifier.fillMaxSize()) }
    Box(Modifier.fillMaxSize().fade(0f to C.ink.copy(alpha = .88f), .3f to C.ink.copy(alpha = .6f), .68f to Color.Transparent))
    Box(Modifier.fillMaxSize().fade(.3f to Color.Transparent, .78f to C.ink.copy(alpha = .94f), .86f to C.ink, vertical = true))
}

/** Texto e botão do destaque. */
@Composable private fun StarPanel(vm: AppVm, item: Item, m: Meta?, page: Int, count: Int, modifier: Modifier, focus: () -> Unit, go: (Int) -> Unit) = Box(modifier) {
    Column(Modifier.align(Alignment.BottomStart).padding(start = 92.dp, bottom = 14.dp).width(480.dp), Arrangement.spacedBy(9.dp)) {
        run {
            TitleArt(m?.logo, m?.title ?: item.title, Modifier.size(270.dp, 104.dp))
            T(m?.genres?.ifEmpty { null }?.let(::dots) ?: item.category, 13.sp, C.dim, true)
            m?.overview?.takeIf { it.isNotEmpty() }?.let { T(it, 15.sp, lines = 3) }
        }
        Focusable("destaque", { vm.open(Screen.Details(item)) }, Modifier.padding(top = 4.dp).onPreviewKeyEvent { k ->
            val e = k.nativeKeyEvent; val step = when (e.keyCode) { android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1; android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1; else -> 0 }
            if (step == 0 || count < 2 || (step < 0 && page == 0)) false else { if (e.action == android.view.KeyEvent.ACTION_DOWN) go((page + step) % count); true }
        }, shape = Pill, first = true, bg = C.text, focusBg = C.text, zoom = 1.06f, onFocus = focus) { T("Ver detalhes", 15.sp, C.ink, true, modifier = Modifier.padding(24.dp, 11.dp)) }
    }
    if (count > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 32.dp), Arrangement.spacedBy(6.dp)) { repeat(count) { Box(Modifier.size(if (it == page) 22.dp else 6.dp, 6.dp).clip(Pill).background(if (it == page) C.text else C.text.copy(alpha = .55f))) } }
}

internal suspend fun continueCards(vm: AppVm, kind: Int?) = vm.repo.continueWatching(vm.ids()).filter { kind == null || it.item.kind == kind }.map { ItemCard(it.item, if (it.progress.duration > 0) it.progress.position.toFloat() / it.progress.duration else 0f, it.progress, if (it.progress.season > 0) "T${it.progress.season} E${it.progress.number}" else "") }
internal suspend fun trend(vm: AppVm, kind: Int, span: String = "week") = vm.hot(kind, span)

private suspend fun topRow(vm: AppVm, kind: Int, l: List<Item>? = null) = topRow0(kind, l ?: trend(vm, kind, "day"))
internal fun topRow0(kind: Int, l: List<Item>): RowSpec { val n = if (kind == Kind.MOVIE) "Filmes" else "Séries"; val t = l.take(10); return RowSpec("Top 10 $n", if (t.size < 3) emptyList() else t.mapIndexed { i, x -> RankCard(x, i + 1) }, top = n) }

suspend fun airing(vm: AppVm, chs: List<Item>): List<Card> = chs.map { c -> vm.guide(c).firstOrNull { it.start <= vm.clock && it.stop > vm.clock }?.let { AirCard(c, it) } ?: ChannelCard(c) }

/** O que está no ar em toda a lista, com os favoritos na frente. */
private suspend fun onAirNow(vm: AppVm): List<Card> { val ids = vm.ids(); val d = vm.repo.dao
    val l = (airing(vm, d.favorites(ids, Kind.LIVE)).filterIsInstance<AirCard>() + vm.repo.onAir(ids, 24).map { AirCard(it.first, it.second) }).distinctBy { it.id }
    // Uma rádio aqui e outra lá, trocando a cada visita: só as que têm nome e desenho.
    val radios = d.channelsLike(ids, "radio").filter { isRadio(it) && it.logo.isNotEmpty() && l.none { c -> c.item.id == it.id } }.shuffled(kotlin.random.Random(vm.shuffle)).take(2)
    return if (l.size < 4) l else ArrayList<Card>(l).apply { radios.forEachIndexed { n, r -> add(minOf(4 + n * 8, size), ChannelCard(r)) } } }
/** Com a fileira na tela, cada canal fica no seu lugar e só troca de programa; quem saiu do ar some e os novos entram no fim. */
private suspend fun sameSeats(vm: AppVm, old: List<Card>, now: List<Card>): List<Card> { val by = now.associateBy { it.id }
    val kept = old.mapNotNull { c -> by[c.id] ?: if (c is AirCard) airing(vm, listOf(c.item)).firstOrNull() as? AirCard else c }; val here = kept.mapTo(HashSet()) { it.id }
    return kept + now.filter { it is AirCard && it.id !in here }.take((26 - kept.size).coerceAtLeast(0)) }
private class OnAir(val at: Long, val visit: Int, val cards: List<Card>)

@Composable fun HomeScreen(vm: AppVm) {
    val minute = vm.clock / 60_000
    LaunchedEffect(minute) { vm.keepFresh() }
    // O que está no ar é conferido ao abrir a aba, ao voltar para o app e a cada minuto.
    val air by produceState((vm.shelves["ar"] as? OnAir)?.cards?.filter { it !is AirCard || it.p.stop > vm.clock }, vm.revision, vm.watched, vm.renewed, minute) {
        val was = vm.shelves["ar"] as? OnAir; val t = System.currentTimeMillis(); val now = onAirNow(vm)
        // Quem foi ver um canal e voltou logo encontra a fileira no mesmo lugar; depois de dez minutos fora daqui, ela vem nova.
        val stay = was != null && was.visit == vm.renewed && t - was.at < 10 * 60_000
        val l = if (stay) sameSeats(vm, was!!.cards, now) else now
        vm.shelves["ar"] = OnAir(t, vm.renewed, l); value = l
    }
    val base by produceState(vm.shelves["inicio"] as? List<RowSpec>, vm.revision, vm.watched, vm.renewed, vm.clock / 3_600_000) {
        val ids = vm.ids(); val d = vm.repo.dao
        val head = listOf(RowSpec("Continuar assistindo", continueCards(vm, null)))
        val rest = listOf(RowSpec("Canais favoritos", d.favorites(ids, Kind.LIVE).map { ChannelCard(it) }), RowSpec("Minha lista", (d.favorites(ids, Kind.MOVIE) + d.favorites(ids, Kind.SERIES)).map { ItemCard(it) }),
            RowSpec("Filmes adicionados recentemente", d.recent(ids, Kind.MOVIE, 24).map { ItemCard(it) }), RowSpec("Séries atualizadas recentemente", d.recent(ids, Kind.SERIES, 24).map { ItemCard(it) }))
        val more = listOf(Kind.MOVIE to "Filmes", Kind.SERIES to "Séries").mapNotNull { (k, n) -> d.categories(ids, k).firstOrNull()?.let { c -> RowSpec("$n: ${c.category}", vm.repo.mixed(ids, k, c.category, 24, vm.mix).map { ItemCard(it) }) } }
        // Já nasce com cartões, usando o que ficou guardado: uma fileira vazia seria pulada ao descer.
        fun some(l: List<Item>) = l.filter { !Highlights.isAdult(it.category) }.shuffled(kotlin.random.Random(vm.shuffle)).take(7)
        val x = some(vm.hotSaved(Kind.MOVIE).ifEmpty { d.recent(ids, Kind.MOVIE, 20) }); val y = some(vm.hotSaved(Kind.SERIES).ifEmpty { d.recent(ids, Kind.SERIES, 20) })
        val today = RowSpec("Para assistir hoje", (0 until 7).flatMap { listOfNotNull(x.getOrNull(it), y.getOrNull(it)) }.map { BigCard(it) })
        fun all(hot: List<RowSpec>) = (head + today + hot + rest + more).filter { it.load != null || !it.cards.isNullOrEmpty() }
        if (value == null) value = all(listOf(topRow(vm, Kind.MOVIE, vm.hotSaved(Kind.MOVIE, "day")), topRow(vm, Kind.SERIES, vm.hotSaved(Kind.SERIES, "day"))))
        value = all(listOf(topRow(vm, Kind.MOVIE), topRow(vm, Kind.SERIES))).also { vm.shelves["inicio"] = it }
        // Atualiza os mais vistos da semana para a próxima vez que o Início abrir.
        trend(vm, Kind.MOVIE); trend(vm, Kind.SERIES)
    }
    val events = remember(vm.highlights, vm.visit, minute) { pick(vm.highlights.filter { it.game != null || it.stop > vm.clock }).let { if (vm.vary) stir(it, vm.visit) else it } }
    val news by produceState<List<Card>>(emptyList(), vm.newEps, vm.revision) { value = vm.newEps.mapNotNull { n -> vm.titleOf(n)?.let { ItemCard(it, note = n.code) } } }
    // Dia de jogo: o time que a pessoa segue abre o Início, com a contagem e o canal.
    val games = vm.matchDay(); val team = games.singleOrNull()?.game?.let { g -> vm.tastes.teams.firstOrNull { it == g.home || it == g.away } }
    // A aba abre sem esperar os destaques. Quando eles chegam e ninguém mexeu ainda, a página sobe e o foco vai para eles.
    val rows = remember(base, air, events, news, games, team) { base?.let { b -> val a = air ?: return@let null; listOfNotNull(if (games.isEmpty()) null else RowSpec("Dia de jogo" + team?.let { ": $it" }.orEmpty(), listOf(CountCard(games, true))),
        if (events.isEmpty()) null else RowSpec("Destaques", events.map { EventCard(it) }, move = Move.TOUR), if (news.isEmpty()) null else RowSpec("Episódios novos das suas séries", news), if (a.isEmpty()) null else RowSpec("No ar agora", a, move = Move.ROLL)) + b } }
    if (PHONE) { // No celular o Início também começa pelos destaques: filme e série, um de cada.
        LaunchedEffect(vm.revision) { vm.loadStars(Kind.MOVIE); vm.loadStars(Kind.SERIES) }; val m = vm.stars[Kind.MOVIE].orEmpty(); val s = vm.stars[Kind.SERIES].orEmpty()
        PhonePage(vm, rows, "Sua lista foi carregada, mas ainda não há nada para mostrar aqui. Abra Canais.", (0 until 4).flatMap { listOfNotNull(m.getOrNull(it), s.getOrNull(it)) }); return }
    RowsScreen(vm, rows, "Sua lista foi carregada, mas ainda não há nada para mostrar aqui. Abra Canais de TV.")
}

/** Favoritos e histórico. */
@Composable fun MineScreen(vm: AppVm) {
    val set by vm.reminders.collectAsState()
    val saved by vm.recordings.collectAsState()
    val rows by produceState<List<RowSpec>?>(null, vm.revision, vm.watched, set, saved.map { it.id to it.state }) {
        val ids = vm.ids(); val d = vm.repo.dao; val seen = vm.repo.seen(ids)
        val clear = ActionCard("limpar", "Limpar histórico", "Apaga o que você assistiu e os pontos de Continuar assistindo. Os favoritos ficam.", word("Aperte OK de novo para apagar", "Toque de novo para apagar")) { vm.clearHistory() }
        val recs = saved.sortedWith(compareBy({ if (it.state == Rec.ON) 0 else if (it.state == Rec.WAIT) 1 else 2 }, { if (it.state == Rec.WAIT) it.start else -it.start })).map { r -> ActionCard("rec${r.id}", r.title, about(r, vm.clock)) { vm.recAsk = r } }
        val alerts = set.filter { it.start > vm.clock - 3_600_000 }.map { r -> ActionCard("lem${r.key}", r.title, "${day(r.start, vm.clock)}, ${hour(r.start)}" + (if (r.channel.isEmpty()) "" else " em ${r.channel}") + word(". OK cancela o lembrete.", ". Toque para cancelar o lembrete.")) { vm.forget(r.key) } }
        val groups = d.groups().map { g -> RowSpec("Grupo: ${g.name}", listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES).flatMap { d.favorites(ids, it, g.id) }.map { KeptCard(it, true) }) }
        val tidy = ActionCard("organizar", "Organizar favoritos", "Mude a ordem, crie grupos e escolha vários canais de uma vez.") { vm.open(Screen.Organize()) }
        value = (listOf(RowSpec("Gravações", recs), RowSpec("Lembretes", alerts), RowSpec("Canais favoritos", d.favorites(ids, Kind.LIVE).map { KeptCard(it, true) }), RowSpec("Filmes favoritos", d.favorites(ids, Kind.MOVIE).map { KeptCard(it, true) }), RowSpec("Séries favoritas", d.favorites(ids, Kind.SERIES).map { KeptCard(it, true) })) + groups + listOf(RowSpec("Arrumar", if (d.groupCounts(ids).isEmpty() && groups.isEmpty()) emptyList() else listOf(tidy)),
            RowSpec("Continuar assistindo", continueCards(vm, null)), RowSpec("Canais que assisti", seen.filter { it.first.kind == Kind.LIVE }.map { KeptCard(it.first, false) }),
            RowSpec("Filmes e séries que assisti", seen.filter { it.first.kind != Kind.LIVE }.map { KeptCard(it.first, false, it.second.note) }), RowSpec("Histórico", if (seen.isEmpty()) emptyList() else listOf(clear)))).filter { !it.cards.isNullOrEmpty() }
    }
    RowsScreen(vm, rows, word("Seus favoritos e seu histórico aparecem aqui. Para favoritar, segure OK em um canal, filme ou série.", "Seus favoritos e seu histórico aparecem aqui. Para favoritar, segure o dedo em um canal, filme ou série."))
}

/** Na vitrine, prioriza o que dá para assistir e não deixa uma liga ocupar tudo. */
/** Embaralha dentro de cada grupo: o que está no ar continua na frente do que ainda vai passar. */
fun stir(l: List<Highlight>, seed: Int, now: Long = System.currentTimeMillis()): List<Highlight> = l.shuffled(kotlin.random.Random(seed)).sortedBy { val dull = it.topic != Topic.SPORT && it.film == null; if (it.start <= now && now < it.stop && !dull) 0 else if (it.channel != null) (if (dull) 2 else 1) else 3 }

/** "Balanço Geral GO" e "Balanço Geral MG" são o mesmo programa: fica um só. */
fun once(l: List<Highlight>): List<Highlight> = l.distinctBy { h -> if (h.game != null) h.key else Titles.norm(h.title.replace(Regex("\\s+-?\\s*[A-Z]{2}$"), "")) }

/** Jogo acontecendo agora: vem antes de tudo. */
private fun Highlight.playing(now: Long = System.currentTimeMillis()) = game != null && !game.over && (game.live || start <= now && now < stop)

fun pick(all: List<Highlight>): List<Highlight> = once(all).groupBy { it.label }.values
    .flatMap { g -> g.sortedWith(compareBy({ if (it.playing()) 0 else 1 }, { if (it.channel != null) 0 else if (it.maybe.isNotEmpty()) 1 else 2 })).let { l -> if (g.first().topic == Topic.NEWS) l.distinctBy { h -> Titles.norm(h.title).split(" ").take(2) }.take(2) else l.take(5) } }
    // Jogos e filmes na frente; telejornal e documentário completam a fileira.
    .sortedWith(compareBy({ if (it.playing()) 0 else 1 }, { if (it.channel != null) 0 else 1 }, { if (it.topic == Topic.SPORT && it.start < System.currentTimeMillis()) 0 else if (it.topic == Topic.SPORT || it.film != null) 1 else 2 }, { it.start })).take(24)

@Composable fun CatalogScreen(vm: AppVm, kind: Int) {
    val rows by produceState(vm.shelves["cat$kind"] as? List<RowSpec>, vm.revision, vm.watched) {
        val ids = vm.ids(); val d = vm.repo.dao
        val head = listOf(RowSpec("Continuar assistindo", continueCards(vm, kind)))
        val tail = listOf(RowSpec("Adicionados recentemente", d.recent(ids, kind, 30).map { ItemCard(it) }), RowSpec("Minha lista", d.favorites(ids, kind).map { ItemCard(it) }))
        // As categorias da lista mudam de lugar de tempos em tempos, para dar vez às menos vistas. As fileiras do topo ficam fixas.
        val names = d.categories(ids, kind).let { if (vm.vary) it.shuffled(kotlin.random.Random(vm.shuffle + kind)) else it }; val g = genres(names.map { it.category })
        val explore = RowSpec("Explore por gêneros", if (g.size < 3) emptyList() else g.map { GenreCard(kind, it) })
        val cats = names.map { c ->
            RowSpec(c.category, load = { vm.repo.mixed(ids, kind, c.category, 40, vm.mix).map { ItemCard(it) } + (if (c.n > 40) listOf(MoreCard(kind, c.category)) else emptyList()) })
        }
        val fresh = RowSpec(if (kind == Kind.MOVIE) "Filmes de lançamento" else "Séries novas do ano", load = { vm.repo.releases(ids, kind).map { ItemCard(it) } })
        fun clean(l: List<Item>) = l.filter { !Highlights.isAdult(it.category) }.distinctBy { it.norm }
        val best = RowSpec("Escolhidos para você", load = { clean(trend(vm, kind).shuffled(kotlin.random.Random(vm.shuffle)).ifEmpty { d.recent(ids, kind, 30) }).take(12).map { BigCard(it) } })
        // Títulos bem avaliados de categorias sorteadas, para sair do óbvio.
        val rare = RowSpec("Fora do comum", load = { clean(names.shuffled(kotlin.random.Random(vm.mix)).take(6).flatMap { c -> vm.repo.mixed(ids, kind, c.category, 60, vm.mix).sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }.take(3) }).shuffled(kotlin.random.Random(vm.mix)).take(12).map { BigCard(it) } })
        fun all(day: List<Item>, week: List<Item>) = (head + topRow0(kind, day) + RowSpec("Mais populares da semana", week.map { ItemCard(it) }) + tail.take(1) + explore + fresh + tail.drop(1)).filter { it.load != null || !it.cards.isNullOrEmpty() }
            .let { l -> val c = cats.filter { c -> l.none { it.title == c.title } }; l + c.take(2) + best + c.drop(2).take(6) + (if (c.size > 6) listOf(rare) else emptyList()) + c.drop(8) }
        suspend fun week(day: List<Item>, l: List<Item>) = if (vm.tmdbKey.isEmpty()) day.drop(10) else l.filter { it !in day.take(10) }
        if (value == null) { val day = vm.hotSaved(kind, "day"); value = all(day, week(day, vm.hotSaved(kind))) }
        val day = trend(vm, kind, "day"); value = all(day, week(day, if (vm.tmdbKey.isEmpty()) emptyList() else trend(vm, kind))).also { vm.shelves["cat$kind"] = it }
    }
    LaunchedEffect(kind, vm.revision) { vm.loadStars(kind) }
    val spare by produceState<Item?>(null, vm.revision) { value = vm.repo.dao.recent(vm.ids(), kind, 20).firstOrNull { !Highlights.isAdult(it.category) } }
    PageScreen(vm, rows, if (kind == Kind.MOVIE) "Nenhum filme nas suas listas." else "Nenhuma série nas suas listas.", vm.stars[kind].orEmpty(), spare)
}

@Composable fun GridScreen(vm: AppVm, s: Screen.Grid) {
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    if (PHONE) { PhoneGrid(vm, s); return }
    var page by remember { mutableIntStateOf(1) }
    LaunchedEffect(page, vm.revision) { items = if (s.words.isNotEmpty()) heroItems(kidItems(vm), s.words) else vm.repo.dao.byCategories(vm.ids(), s.kind, s.cats, page * 120) }
    Column(Modifier.fillMaxSize()) {
        T(s.category, 26.sp, bold = true, modifier = Modifier.padding(start = 48.dp, top = 30.dp, bottom = 12.dp))
        LazyVerticalGrid(GridCells.Adaptive(if (vm.kids) 140.dp else 108.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(48.dp, 10.dp, 48.dp, 60.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(items, key = { _, i -> i.id }) { n, i -> CardView(vm, ItemCard(i), "", n == 0, {}) { if (s.words.isEmpty() && n > items.size - 24 && items.size == page * 120) page++ } }
        }
    }
}
