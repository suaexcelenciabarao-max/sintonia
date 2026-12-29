@file:Suppress("UNUSED_PARAMETER")
package tv.sintonia.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tv.sintonia.app.AppVm
import tv.sintonia.app.Screen
import tv.sintonia.app.data.*

// As telas de celular não existem aqui; o código compartilhado da TV ainda cita os nomes delas.
@Composable internal fun Modifier.panel(tv: Shape, color: Color = Color(0xFF1C212B)) = clip(tv).background(color)
@Composable internal fun Buttons(modifier: Modifier = Modifier.padding(top = 6.dp), gap: Int = 10, middle: Boolean = false, content: @Composable () -> Unit) = Row(modifier, Arrangement.spacedBy(gap.dp)) { content() }
@Composable internal fun Beside(modifier: Modifier = Modifier, gap: Int = 10, at: Alignment.Vertical = Alignment.Top, content: @Composable () -> Unit) = Row(modifier, Arrangement.spacedBy(gap.dp), at) { content() }
@Composable internal fun Modifier.slide(): Modifier = this
internal class Act(val label: String, val stay: Boolean = false, val go: () -> Unit)
internal class Turn { fun wide() {}; fun tall() {}; fun free() {} }
@Composable internal fun rememberTurn(wide: Boolean) = Turn()
@Composable internal fun Immersive(on: Boolean) {}
internal fun signOf(l: String): ImageVector = throw UnsupportedOperationException()
@Composable internal fun Rise(close: () -> Unit, roll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {}
@Composable internal fun RiseHead(title: String, note: String = "", art: String? = null, poster: Boolean = true) {}
@Composable internal fun Block(content: @Composable ColumnScope.() -> Unit) {}
@Composable internal fun RiseRow(id: String, icon: ImageVector, label: String, state: String = "", hot: Boolean = false, danger: Boolean = false, more: Boolean = false, tick: Boolean? = null, go: () -> Unit) {}
@Composable internal fun RiseMenu(title: String, note: String, art: String?, poster: Boolean, close: () -> Unit, options: List<Act>, cancel: String) {}
@Composable internal fun Dot(label: String, icon: ImageVector, size: Dp = 44.dp, art: Dp = 24.dp, color: Color = C.text, bg: Color = Color.Transparent, onLong: (() -> Unit)? = null, draw: (@Composable () -> Unit)? = null, go: () -> Unit) {}
@Composable internal fun PhoneRoot(vm: AppVm, exit: () -> Unit) {}
@Composable internal fun PhonePage(vm: AppVm, rows: List<RowSpec>?, empty: String, stars: List<Item>) {}
@Composable internal fun PhoneGrid(vm: AppVm, s: Screen.Grid) {}
@Composable internal fun WideTile(vm: AppVm, i: Item, id: String) {}
@Composable internal fun PhoneSheet(vm: AppVm, item: Item, meta: Meta?, title: String, all: List<Episode>, eps: List<Episode>?, at: Episode?, last: Progress?, resume: Boolean, seasons: List<Int>, shown: Int?, pick: (Int) -> Unit, progress: List<Progress>, done: Set<Pair<Int, Int>>, fav: Boolean, twin: Item?, trailer: String?, alike: List<Item>, start: () -> Unit) {}
@Composable internal fun PhoneOrganize(vm: AppVm, groups: List<FavGroup>, counts: List<GroupCount>, at: Long, kind: Int, group: FavGroup?, list: List<Item>, ready: Boolean, go: (Long) -> Unit, show: (Int) -> Unit, name: (FavGroup) -> Unit, ask: (Item) -> Unit, put: (List<Item>) -> Unit) {}
@Composable internal fun PhoneFill(vm: AppVm, s: Screen.Fill, name: String, cats: List<CategoryCount>, now: String?, l: List<Item>, on: Set<String>, pick: (String) -> Unit) {}
@Composable internal fun PhoneSearch(vm: AppVm, q: String, n: Int, norm: String, busy: Boolean, popular: List<Item>, hits: List<Hit>, tips: List<String>, voice: (() -> Unit)?, type: (String) -> Unit, put: (String) -> Unit, keep: () -> Unit) {}
@Composable internal fun ScoreBanner(word: String, team: String, score: String, league: String, crest: String?, icon: ImageVector, colors: Pair<Color, Color>, channel: String, watch: () -> Unit, close: () -> Unit) {}
internal fun share(c: android.content.Context, f: java.io.File, title: String) = false
internal fun AppVm.shares(i: Item?) = false
internal fun AppVm.shareChannel(c: Item) {}
internal fun AppVm.shareEvent(h: Highlight) {}
internal fun AppVm.shareMatch(h: Highlight) {}
internal fun AppVm.shareDay(l: List<Highlight>) {}
