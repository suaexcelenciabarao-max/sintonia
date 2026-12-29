package tv.sintonia.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.sintonia.app.*
import tv.sintonia.app.data.*
import java.io.File
import java.io.IOException

// ---------- o que vai na imagem ----------

/** O que é adulto ou protegido pelo PIN não sai do app, e o perfil infantil não compartilha. */
internal fun AppVm.shares(i: Item?) = PHONE && !kids && i != null && !parents.covers(i.kind, i.category) && !Highlights.isAdult(i.category)

internal fun AppVm.shareTitle(i: Item, episode: String = "", watching: Boolean = false) = share { val m = art(i); val series = i.kind == Kind.SERIES
    listOf(Flyer("", if (watching) "Assistindo agora" else if (series) "Dica de série" else "Dica de filme", m.title.ifEmpty { i.title }, listOf(m.year.ifEmpty { i.year?.toString().orEmpty() }, if (!series && m.runtime > 0) span(m.runtime * 60_000L) else "", dots(m.genres).split(" • ").take(2).joinToString(", ")).filter { it.isNotEmpty() }.joinToString("  ·  "),
        m.overview, m.imdbRating, m.backdrop, m.poster ?: i.logo.ifEmpty { null }, m.logo, where = episode)) }

/** O canal: o que passa agora e, em outra imagem, a programação. */
internal fun AppVm.shareChannel(c: Item) = share { val g = guide(c).filter { it.stop > clock }; val now = g.firstOrNull()?.takeIf { it.start <= clock }; val twin = now?.let { repo.twinOf(ids(), it) }; val m = twin?.takeIf { shares(it) }?.let { art(it) }; val game = gameOn(c, now); val name = plainName(c.name)
    listOfNotNull(game?.let { matchFlyer(it, name).copy(name = "Jogo") },
        Flyer(if (now == null) "Canal" else "Agora", "Ao vivo", now?.title ?: name, now?.let { "${Press.hour(it.start)} às ${Press.hour(it.stop)}" }.orEmpty(), now?.desc.orEmpty(), scene = m?.backdrop ?: now?.icon?.ifEmpty { null }, badge = c.logo.ifEmpty { null }, where = if (now == null) "" else name, live = true, part = now?.let { (clock - it.start).toFloat() / (it.stop - it.start) }),
        g.takeIf { it.size > 1 }?.let { l -> Flyer("Programação", "Programação", name, Press.date(l[0].start), badge = c.logo.ifEmpty { null }, rows = l.map { p -> FlyerRow(Press.hour(p.start), p.title, if (p === now) "agora" else "", p === now) }) }) }

/** Um programa que ainda vai passar, uma corrida, uma luta. */
internal fun AppVm.shareEvent(h: Highlight) = share { val f = h.film ?: owned(h); val m = f?.takeIf { shares(it) }?.let { art(it) }; val now = h.start <= clock && h.stop > clock
    listOf(if (h.game?.pair == true) matchFlyer(h) else Flyer("", if (now) "Ao vivo" else if (h.topic == Topic.SPORT) h.game?.league ?: h.label else "Não perca", h.title, "${Press.date(h.start)}, ${Press.hour(h.start)}", m?.overview.orEmpty(), scene = m?.backdrop ?: h.images.firstOrNull(), badge = h.channel?.logo?.ifEmpty { null } ?: h.game?.badge, where = h.channel?.let { plainName(it.name) }.orEmpty(), live = now)) }

private fun AppVm.matchFlyer(h: Highlight, on: String? = null): Flyer { val g = h.game!!.let { scores[it.key] ?: it }; val (a, b) = g.colors; fun ink(c: Color) = android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())
    val tv = on ?: h.channel?.let { plainName(it.name) } ?: g.tv.take(3).joinToString(", ")
    return Flyer("", if (g.live) "Ao vivo" else if (g.over) "Fim de jogo" else "", g.title, listOf(g.league, g.stage).filter { it.isNotEmpty() }.distinct().joinToString("  ·  "), if (g.live) g.clock else Press.date(g.start), badge = g.badge, where = if (g.over) "" else tv, live = g.live,
        game = FlyerGame(g.home, g.away, g.homeLogo, g.awayLogo, if (g.homeScore.isEmpty() || !g.live && !g.over) "" else "${g.homeScore} x ${g.awayScore}", Press.hour(g.start), ink(a), ink(b))) }
internal fun AppVm.shareMatch(h: Highlight) = share { listOf(matchFlyer(h)) }

/** Os jogos de um dia, um por linha. */
internal fun AppVm.shareDay(l: List<Highlight>) = share { listOf(Flyer("", "Agenda do dia", if (l.mapNotNull { it.game?.league }.distinct().size == 1) l[0].game!!.league else "Jogos do dia", Press.date(l[0].start), rows = l.sortedBy { it.start }.map { h -> val g = h.game!!.let { scores[it.key] ?: it }
    FlyerRow(Press.hour(g.start), if (g.pair && g.homeScore.isNotEmpty() && (g.live || g.over)) "${g.home} ${g.homeScore} x ${g.awayScore} ${g.away}" else g.title, if (g.live) "ao vivo" else if (g.over) "" else h.channel?.let { plainName(it.name) } ?: g.tv.firstOrNull().orEmpty(), g.live, -tastes.worth(g) - if (g.live) 25 else if (g.over) 0 else 15) })) }

internal fun AppVm.shareTable(s: Standing) = share { s.groups.filter { it.rows.isNotEmpty() }.map { g -> Flyer(g.name.ifEmpty { s.league }, "Classificação", s.league, listOf(g.name, Press.date(System.currentTimeMillis())).filter { it.isNotEmpty() }.joinToString("  ·  "),
    rows = g.rows.mapIndexed { n, r -> val what = g.cols.firstOrNull().orEmpty(); FlyerRow("${if (r.rank > 0) r.rank else n + 1}", r.name, r.cells.firstOrNull()?.let { if (what == "P" || what == "Pontos") "$it pts" else "$it $what" }.orEmpty()) }) }.take(4) }

// ---------- para onde vai ----------

private const val INSTA = "com.instagram.android"
private fun send(uri: Uri) = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("Sintonia", uri) }
/** O Instagram tem uma porta para o story e outra para o feed. Se os nomes mudarem, ele mesmo pergunta. */
internal fun instagram(c: Context, i: Intent, story: Boolean): Intent { val l = try { c.packageManager.queryIntentActivities(Intent(i).setPackage(INSTA), 0).map { it.activityInfo.name } } catch (e: RuntimeException) { emptyList() }
    fun has(n: String, vararg w: String) = w.any { n.substringAfterLast('.').contains(it, true) }
    val door = l.firstOrNull { if (story) has(it, "story", "stories") else has(it, "feed") } ?: if (story) null else l.firstOrNull { has(it, "ShareHandler") && !has(it, "story", "stories", "reel", "clips", "direct") }
    return Intent(i).apply { if (door != null) setClassName(INSTA, door) else setPackage(INSTA) } }

internal fun keepPicture(c: Context, b: Bitmap): Uri? { val d = File(c.cacheDir, "partilha").apply { mkdirs() }
    // As últimas ficam: o outro app pode ainda estar lendo.
    d.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
    return try { val f = File(d, "Sintonia-${System.currentTimeMillis()}.jpg"); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }; FileProvider.getUriForFile(c, "${c.packageName}.partilha", f) } catch (e: IOException) { null } catch (e: IllegalArgumentException) { null } }

/** Guarda na galeria, em Imagens/Sintonia. Só do Android 10 em diante, onde não precisa pedir permissão. */
private fun gallery(c: Context, b: Bitmap): Boolean { if (Build.VERSION.SDK_INT < 29) return false; val r = c.contentResolver
    val v = android.content.ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "Sintonia-${System.currentTimeMillis()}.jpg"); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg"); put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Sintonia"); put(MediaStore.MediaColumns.IS_PENDING, 1) }
    val u = try { r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) } catch (e: RuntimeException) { null } ?: return false
    return try { val ok = r.openOutputStream(u)?.use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) } == true; if (ok) { v.clear(); v.put(MediaStore.MediaColumns.IS_PENDING, 0); r.update(u, v, null, null) } else r.delete(u, null, null); ok } catch (e: IOException) { r.delete(u, null, null); false } }

private class App2(val id: String, val label: String, val icon: ImageBitmap)
private fun installed(c: Context): List<App2> = listOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business", INSTA to "Instagram").mapNotNull { (id, n) -> try { val i: android.graphics.drawable.Drawable? = c.packageManager.getApplicationIcon(id); i?.let { App2(id, n, it.toBitmap(144, 144).asImageBitmap()) } } catch (e: PackageManager.NameNotFoundException) { null } }

/** A prévia da imagem, o formato e para onde mandar. */
@Composable internal fun ShareSheet(vm: AppVm) { val list = vm.sharing ?: return; val c = LocalContext.current; val go = rememberCoroutineScope(); fun close() { vm.sharing = null }
    var tall by remember { mutableStateOf(true) }; var at by remember(list) { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }; val apps = remember { installed(c) }; val made = remember(list) { mutableStateMapOf<Pair<Int, Boolean>, Bitmap>() }
    val f = list.getOrNull(at); val pic = made[at to tall]
    LaunchedEffect(f, tall) { if (f != null && made[at to tall] == null) { val n = at; made[n to tall] = Press(c.applicationContext).draw(f, tall) } }
    fun give(to: (Uri) -> Intent) { val b = pic ?: return; if (busy) return; busy = true
        go.launch { val u = withContext(Dispatchers.IO) { keepPicture(c, b) }; busy = false
            try { if (u == null) vm.message = "Não consegui preparar a imagem: o celular pode estar sem espaço." else { c.startActivity(to(u)); close() } } catch (e: android.content.ActivityNotFoundException) { vm.message = "Este aplicativo não aceitou a imagem. Use Outros." } catch (e: SecurityException) { vm.message = "Este aplicativo não aceitou a imagem. Use Outros." } } }
    Dialog(::close, DialogProperties(usePlatformDefaultWidth = false)) { CompositionLocalProvider(LocalFocusMemory provides remember { FocusMemory() }) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { close() }, Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Color(0xFF171B23)).clickable(remember { MutableInteractionSource() }, null) { }.padding(top = 10.dp, bottom = 18.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) { T("Compartilhar", 19.sp, bold = true, modifier = Modifier.weight(1f)); Dot("Fechar", Icons.Rounded.Close) { close() } }
                Box(Modifier.weight(1f, false).heightIn(max = 430.dp).padding(horizontal = 24.dp).aspectRatio(if (tall) 1080f / 1920 else 1080f / 1350, tall).clip(Soft).background(C.tileSoft), Alignment.Center) {
                    if (pic != null) Image(remember(pic) { pic.asImageBitmap() }, "Prévia da imagem", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) else T("Criando a imagem…", 14.sp, C.dim) }
                if (list.size > 1) Row(Modifier.slide().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) { list.forEachIndexed { n, x -> Choose("parte$n", x.name, n == at) { at = n } } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Choose("story", "Story e status", tall) { tall = true }; Choose("feed", "Feed e conversa", !tall) { tall = false } }
                Row(Modifier.slide().padding(horizontal = 14.dp), Arrangement.spacedBy(4.dp), Alignment.Top) {
                    apps.forEach { a -> Way(a.label, a.icon, null, pic != null) { give { u -> if (a.id == INSTA) instagram(c, send(u), tall) else send(u).setPackage(a.id) } } }
                    if (Build.VERSION.SDK_INT >= 29) Way("Salvar", null, Icons.Rounded.Download, pic != null) { val b = pic; if (b != null && !busy) { busy = true; go.launch { val ok = withContext(Dispatchers.IO) { gallery(c, b) }; busy = false; vm.message = if (ok) "Imagem salva na galeria, na pasta Sintonia." else "Não consegui salvar a imagem."; close() } } }
                    Way("Outros", null, Icons.Rounded.Share, pic != null) { give { u -> Intent.createChooser(send(u), "Compartilhar") } } }
            } } } } }
@Composable private fun Choose(id: String, label: String, on: Boolean, go: () -> Unit) = Focusable("comp$id", go, shape = Pill, bg = if (on) C.accent else C.tileSoft) { T(label, 13.sp, if (on) C.ink else C.text, true, modifier = Modifier.padding(15.dp, 9.dp)) }
@Composable private fun Way(label: String, art: ImageBitmap?, icon: ImageVector?, on: Boolean, go: () -> Unit) = Focusable("para$label", { if (on) go() }, Modifier.width(82.dp)) { Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    if (art != null) Image(art, null, Modifier.size(50.dp).clip(CircleShape)) else Box(Modifier.size(50.dp).clip(CircleShape).background(C.tile), Alignment.Center) { icon?.let { Ico(it, 24.dp) } }
    androidx.compose.foundation.text.BasicText(label, style = androidx.compose.ui.text.TextStyle(C.dim, 11.sp, fontFamily = Outfit, textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2) } }
