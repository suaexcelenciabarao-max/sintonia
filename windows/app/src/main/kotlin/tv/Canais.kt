package tv.sintonia.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import tv.sintonia.app.AppVm
import tv.sintonia.app.data.*

/** Os canais da lista com nome parecido com o da emissora do jogo: "DAZN" traz DAZN 1, DAZN 2, BR DAZN 3… São possibilidades, não certeza. */
object Near { private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main); private var vm: AppVm? = null
    private val map = mutableStateMapOf<String, List<Item>>(); private val asked = HashSet<String>()
    /** Lista ou perfil mudou: tudo é procurado de novo. */
    fun start(v: AppVm) { vm = v; asked.clear(); map.clear() }
    // Palavras que muitos canais têm e que não dizem de qual emissora se trata.
    private val common = setOf("tv", "canal", "rede", "the", "plus", "play", "sport", "sports", "esporte", "esportes", "channel", "league", "pass", "video", "brasil", "brazil", "online", "app", "hd", "amazon", "youtube", "premium", "radio", "gratis", "internacional", "max", "go", "net")
    fun brand(tv: String): String? { val n = Titles.norm(tv); return n.split(' ').map { w -> w.trimEnd { it.isDigit() } }.firstOrNull { it.length > 2 && it !in common } ?: n.takeIf { it.length > 3 && it !in common } }
    fun order(key: String) = compareBy<Item>({ !Titles.norm(it.name).startsWith(key) }, { Titles.channelKey(it.name).replace(Regex("\\d+")) { m -> m.value.padStart(4, '0') } })
    private fun find(tv: String): List<Item> { map[tv]?.let { return it }; val v = vm ?: return emptyList(); val b = brand(tv) ?: return emptyList()
        if (asked.add(tv)) work.launch { val key = Titles.norm(tv); val word = Regex("(^| )${Regex.escape(b)}")
            val l = withContext(Dispatchers.IO) { v.repo.dao.channelsLike(v.ids(), "%$b") }.filter { word.containsMatchIn(Titles.norm(it.name)) && !Highlights.isAdult(it.category) && v.safe(it) }
            // Primeiro os de nome mais próximo, depois na ordem dos números: DAZN 2 antes de DAZN 10.
            map[tv] = l.sortedWith(order(key)).take(60) }
        return emptyList() }
    /** os parecidos que não são o canal confirmado nem os prováveis */
    fun of(h: Highlight): List<Item> { val known = (listOfNotNull(h.channel) + h.maybe).map { it.id }.toSet(); return h.game?.tv.orEmpty().flatMap(::find).filter { it.id !in known }.distinctBy { it.id } }
    /** todos, com os mais certos na frente */
    fun all(h: Highlight): List<Item> = (listOfNotNull(h.channel) + h.maybe + of(h)).distinctBy { it.id }
    private fun plain(s: String) = s.split(' ').filter { it != "plus" && it != "tv" }.joinToString("")
    /** O canal é mesmo aquele: o guia confirma ou o nome é igual ao da emissora. "DAZN 1" para quem anuncia só "DAZN" é palpite. */
    fun sure(h: Highlight): Boolean { val c = h.channel ?: return false; val tv = h.game?.tv.orEmpty(); val name = plain(Titles.channelKey(c.name)); if (of(h).isEmpty() || tv.any { plain(Titles.channelKey(it)) == name }) return true
        val word = Titles.norm(c.name); return tv.none { t -> brand(t)?.let { Regex("(^| )${Regex.escape(it)}").containsMatchIn(word) } == true } }
    fun note(h: Highlight): String { val tv = h.game?.tv.orEmpty(); return if (tv.isEmpty()) (if (h.maybe.isEmpty()) "Ainda não sei a emissora. Procure o canal pelo nome." else "Estes costumam passar ${h.label}.") else "Passa em ${tv.take(3).joinToString(", ")}. " + if (all(h).isEmpty()) "Não achei nome parecido na sua lista; procure pelo nome." else "Na sua lista, estes têm o nome igual ou parecido:" }
    /** onde passa, numa linha curta */
    fun where(h: Highlight): String { if (h.channel != null && sure(h)) return h.channel.name; val tv = h.game?.tv.orEmpty()
        if (tv.isEmpty()) return if (h.maybe.isNotEmpty()) "Canal a confirmar" else "Sem canal na sua lista"
        val n = all(h).size; return tv.take(2).joinToString(" e ") + when (n) { 0 -> " (fora da sua lista)"; 1 -> " · 1 canal possível"; else -> " · $n canais possíveis" } } }

/** Os canais que combinam com o que a pessoa digitou; nulo enquanto ela não digita. */
@Composable internal fun foundChannels(vm: AppVm, q: String): List<Item>? { val l by produceState<List<Item>?>(null, q) { val s = q.trim(); if (s.length < 2) { value = null; return@produceState }; delay(220)
        value = vm.repo.find(vm.ids(), s).flatMap { it.items }.filter { it.kind == Kind.LIVE && vm.safe(it) }.distinctBy { it.id }.sortedWith(Near.order(Titles.norm(s))).take(80) }; return if (q.trim().length < 2) null else l }

/** Onde assistir: os canais possíveis de um jogo e uma busca, para a pessoa escolher o certo. */
@Composable internal fun WhereBox(vm: AppVm, h: Highlight, close: () -> Unit) { var q by remember { mutableStateOf("") }; val found = foundChannels(vm, q); val l = found ?: Near.all(h); val future = h.start > vm.clock + 60_000
    Dialog(close) { CompositionLocalProvider(LocalFocusMemory provides remember(h) { FocusMemory() }) { Column(Modifier.width(600.dp).clip(Soft).background(Color(0xFF1C212B)).padding(24.dp, 20.dp), Arrangement.spacedBy(8.dp)) {
        T("Onde assistir", 12.sp, C.accent, true); T(h.title, 20.sp, bold = true, lines = 2); T(if (found != null) "Resultado da busca" else Near.note(h), 13.sp, C.dim, lines = 2)
        Field("", q, { q = it }, hint = "Pesquisar canal", width = 552.dp)
        if (l.isEmpty()) T(if (found != null) "Nenhum canal com esse nome." else "", 14.sp, C.dim, modifier = Modifier.padding(vertical = 8.dp))
        LazyColumn(Modifier.heightIn(max = 270.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) { itemsIndexed(l, key = { _, c -> c.id }) { n, c ->
            val p by produceState<Programme?>(null, c.id) { val t = maxOf(h.start, System.currentTimeMillis()); value = try { vm.guide(c).firstOrNull { it.start <= t && it.stop > t } } catch (e: java.io.IOException) { null } catch (e: UserError) { null } }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                Focusable("w${c.id}", { close(); vm.watch(c) }, Modifier.weight(1f), first = n == 0, bg = C.tileSoft) { f -> val ink = if (f) C.ink else C.text
                    Row(Modifier.fillMaxWidth().padding(8.dp, 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { PicOrName(c.logo, c.name, Modifier.size(58.dp, 36.dp), ContentScale.Fit, 3.dp, 9.sp, isRadio(c))
                        Column(Modifier.weight(1f)) { T(c.name, 14.sp, ink, true); T((if (c.id == h.channel?.id && Near.sure(h)) "Mais provável  ·  " else "") + (p?.let { (if (future) "Na hora do jogo: " else "Agora: ") + it.title } ?: "Sem programação"), 11.sp, ink.copy(alpha = .7f)) }
                        T(if (future) "Abrir agora" else "Assistir", 12.sp, ink, true) } }
                if (future) Focusable("a${c.id}", { close(); vm.remind(h.copy(channel = c), true) }, Modifier.size(118.dp, 48.dp), bg = C.tileSoft) { f -> Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Ico(Icons.Rounded.Notifications, 15.dp, if (f) C.ink else C.text); T("Abrir na hora", 11.sp, if (f) C.ink else C.text, true) } } } } }
        Focusable("fechar", close, Modifier.align(Alignment.End), shape = Pill, bg = C.tile) { f -> T("Fechar", 13.sp, if (f) C.ink else C.text, true, modifier = Modifier.padding(18.dp, 7.dp)) } } } } }
