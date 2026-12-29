@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package tv.sintonia.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.sintonia.app.*
import tv.sintonia.app.data.*

/** Os episódios por cima do vídeo, com a mesma cara da página da série: temporadas em cima, os mesmos cartões embaixo. */
// a mesma margem da página da série
private val EDGE = 56.dp
@Composable internal fun EpisodesOver(vm: AppVm, s: Screen.Play, now: PlayItem, close: () -> Unit, play: (Int, Long) -> Unit) { val item = s.item
    // Sem a ficha dos episódios (sem internet, por exemplo), valem os nomes que já vieram com o vídeo.
    val spare = remember(s) { s.items.map { Episode(sourceId = item.sourceId, seriesRid = item.rid, season = it.progress.season, number = it.progress.number, title = it.subtitle.substringAfter("· "), url = it.url, plot = it.plot) } }
    val all by produceState(spare) { value = try { vm.episodes(item).ifEmpty { spare } } catch (e: java.io.IOException) { spare } catch (e: UserError) { spare } }
    val meta by produceState(vm.cachedMeta(item)) { value = vm.art(item) }
    val progress by produceState<List<Progress>>(emptyList(), vm.watched) { value = vm.repo.dao.progressOf(item.sourceId, item.kind, item.rid) }
    val done by produceState<Set<Pair<Int, Int>>>(emptySet(), vm.watched) { value = vm.repo.dao.doneOf(item.sourceId, item.kind, item.rid).mapTo(HashSet()) { it.season to it.number } }
    val at = now.progress.season to now.progress.number; var season by remember { mutableIntStateOf(at.first) }; val seasons = all.map { it.season }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }
    val onEp = remember { FocusRequester() }; val side = pivot(EDGE)
    Box(Modifier.fillMaxSize().background(Color(0x8C0B0D12)).fade(.1f to Color.Transparent, .62f to Color(0xF20B0D12), vertical = true).mouseTap(close)) {
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 34.dp)) {
            T(meta?.title ?: item.title, 14.sp, C.dim, true, modifier = Modifier.padding(start = EDGE))
            T(if (seasons.size > 1) "Temporadas" else "Episódios", 20.sp, bold = true, modifier = Modifier.padding(start = EDGE, bottom = 8.dp))
            CompositionLocalProvider(LocalBringIntoViewSpec provides side) {
                if (seasons.size > 1) LazyRow(Modifier.focusGroup(), contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { n -> Focusable("pt$n", { season = n }, shape = Pill, bg = if (n == season) Color(0xB3222630) else Color.Transparent, onFocus = { if (!tv.sintonia.janela.Hand.mouse) season = n }) { f -> T(if (n == 0) "Especiais" else "Temporada $n", 14.sp, if (f) C.ink else if (n == season) C.text else C.dim, true, modifier = Modifier.padding(16.dp, 9.dp)) } }
                }
                val part = all.filter { it.season == season }; key(season, all === spare) {
                    val infos by produceState<Map<Int, EpInfo>>(emptyMap(), meta) { meta?.let { m -> value = vm.repo.season(m, season).associateBy { it.number } } }
                    val first = part.indexOfFirst { it.season to it.number == at }.coerceAtLeast(0); val row = rememberLazyListState(first)
                    // O foco começa no episódio que está passando.
                    if (season == at.first) LaunchedEffect(Unit) { repeat(20) { if (runCatching { onEp.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(40) } }
                    LazyRow(Modifier.padding(top = 12.dp).focusGroup(), row, contentPadding = PaddingValues(horizontal = EDGE, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(part, key = { "${it.season}/${it.number}/${it.url}" }) { e -> val here = e.season to e.number == at
                            Box { EpisodeCard(if (e === part.getOrNull(first)) Modifier.focusRequester(onEp) else Modifier, e, infos[e.number], meta?.backdrop ?: item.logo, progress.firstOrNull { it.season == e.season && it.number == e.number }, (e.season to e.number) in done, {}, { on -> vm.mark(item, e, on, all) }) { from ->
                                    val n = s.items.indexOfFirst { it.progress.season == e.season && it.progress.number == e.number }; if (here || n < 0) close() else play(n, from) }
                                if (here) T("Passando agora", 11.sp, C.ink, true, modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(Pill).background(C.accent).padding(10.dp, 4.dp)) }
                        }
                    }
                }
            }
        }
    }
}
