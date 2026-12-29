package tv.sintonia.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.day
import tv.sintonia.app.ui.hour
import tv.sintonia.app.ui.plainName

/** O widget da tela inicial: o jogo do time, os canais favoritos com o que passa agora e o que ficou pela metade. */
class HomeWidget : AppWidgetProvider() {
    override fun onReceive(c: Context, i: Intent) { if (i.action == HomeBoard.TICK) hold(c) else super.onReceive(c, i) }
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = hold(c)
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = hold(c)
    override fun onDisabled(c: Context) = HomeBoard.sleep(c)
    private fun hold(c: Context) { val done: PendingResult? = goAsync(); val work = HomeBoard.scope.launch { HomeBoard.draw(c.applicationContext) }
        // O Android dá uns dez segundos ao aviso; se a internet demorar, o desenho termina depois.
        HomeBoard.scope.launch { withTimeoutOrNull(8_000) { work.join() }; done?.finish() } }
}

object HomeBoard {
    const val TICK = "tv.sintonia.app.WIDGET"
    const val LINK = "widget"
    /** em vez de um canal ou filme, a aba de esportes */
    const val SPORTS = "esportes"
    private const val GAME = "widget_jogo2"
    /** daqui para cima o jogo é grande de verdade */
    private const val BIG = 95
    private const val MIN = 60_000L; private const val HOUR = 60 * MIN
    private val oops = CoroutineExceptionHandler { _, e -> Log.w("Widget", "não consegui montar", e) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + oops)
    private val turn = Mutex()

    data class Row(val item: Item, val now: Programme?)
    data class Going(val item: Item, val p: Progress, val art: String)
    data class Duel(val g: Game, val channel: Item?, /** time que a pessoa segue; senão, é o jogo do dia */ val mine: Boolean)
    data class Data(val game: Duel?, val rows: List<Row>, /** os canais são favoritos; senão, os últimos vistos */ val loved: Boolean, val going: List<Going>, val note: String)

    private fun prefs(c: Context) = (c.applicationContext as App).prefs
    private fun ids(c: Context): IntArray = (AppWidgetManager.getInstance(c) as AppWidgetManager?)?.getAppWidgetIds(ComponentName(c, HomeWidget::class.java)) ?: IntArray(0)

    // ---------- o que mostrar ----------
    /** Só o que o perfil de agora pode ver. Conteúdo adulto ou protegido pelo PIN nunca aparece na tela inicial. */
    suspend fun load(c: Context, at: Long = System.currentTimeMillis()): Data {
        val app = c.applicationContext as App; val d = app.repo.dao; val on = d.enabledIds(); val lock = Parents(app.prefs)
        if (on.none { it > 0 }) return Data(null, emptyList(), false, emptyList(), "Abra o Sintonia e entre com a sua lista.")
        val me = d.me(); val who = d.profiles().firstOrNull { it.id == me }
        if (who?.locked == true && lock.on) return Data(null, emptyList(), false, emptyList(), "O perfil ${who.name} pede PIN. Toque para abrir.")
        fun ok(i: Item) = !Highlights.discreet(i) && !lock.locks(i)
        val loved = d.favorites(on, Kind.LIVE).filter(::ok)
        // Poucos favoritos: os últimos canais vistos completam a lista.
        val chans = (loved + if (loved.size >= 6) emptyList() else app.repo.seen(on, Kind.LIVE).map { it.first }.filter(::ok)).distinctBy { it.sourceId to it.rid }.take(maxOf(loved.size, 6)).take(20)
        val rows = chans.map { i -> Row(i, app.repo.guide(i, 2).firstOrNull { it.start <= at && it.stop > at }) }
        val going = app.repo.continueWatching(on).filter { ok(it.item) }.take(2).map { Going(it.item, it.progress, it.item.logo) }
        return Data(if (who?.kids == true) null else kept(c, me), rows, loved.isNotEmpty(), going, if (rows.isEmpty()) "Favorite um canal e ele aparece aqui, com o que está passando." else "")
    }

    /** O jogo guardado, se ainda serve para quem está usando. */
    private suspend fun kept(c: Context, me: Int): Duel? = try { prefs(c).getString(GAME, null)?.let(::JSONObject)?.takeIf { it.str("who") == who(c, me) && it.has("id") }?.let { o ->
        val g = Game(o.str("id"), o.str("league"), o.str("home"), o.str("away"), listOf(o.str("home"), o.str("hn")), listOf(o.str("away"), o.str("an")), o.optLong("start"), o.str("hl").ifEmpty { null }, o.str("al").ifEmpty { null }, o.optBoolean("live"), o.str("path"), o.str("hs"), o.str("as"), o.str("clock"), o.optBoolean("over"))
        if (g.start < System.currentTimeMillis() - 6 * HOUR) null else Duel(g, o.str("rid").ifEmpty { null }?.let { (c.applicationContext as App).repo.dao.item(o.optLong("src"), Kind.LIVE, it) }, o.optBoolean("mine")) } } catch (e: org.json.JSONException) { null }
    /** Mudou a pessoa ou os times que ela segue: o jogo guardado não vale mais. */
    private fun who(c: Context, me: Int) = "$me/" + Tastes(prefs(c)).teams.sorted().joinToString("|")
    private fun keep(c: Context, me: Int, x: Duel?, asked: Long) { val o = JSONObject().put("who", who(c, me)).put("asked", asked)
        if (x != null) { val g = x.g; o.put("id", g.id).put("league", g.league).put("home", g.home).put("away", g.away).put("hn", short(g.home, g.homeNames)).put("an", short(g.away, g.awayNames)).put("start", g.start).put("hl", g.homeLogo.orEmpty()).put("al", g.awayLogo.orEmpty()).put("live", g.live).put("path", g.path).put("hs", g.homeScore).put("as", g.awayScore).put("clock", g.clock).put("over", g.over).put("mine", x.mine).put("src", x.channel?.sourceId ?: 0).put("rid", x.channel?.rid.orEmpty()) }
        prefs(c).edit().putString(GAME, o.toString()).apply() }

    /** Procura o próximo jogo poucas vezes por dia e o placar só enquanto a bola rola. Verdadeiro quando algo mudou. */
    private suspend fun seek(c: Context): Boolean {
        val app = c.applicationContext as App; val d = app.repo.dao; val me = d.me(); if (d.profiles().firstOrNull { it.id == me }?.kids == true) return false
        val t = System.currentTimeMillis(); val old = kept(c, me); val g = old?.g
        val saved = try { prefs(c).getString(GAME, null)?.let(::JSONObject)?.takeIf { it.str("who") == who(c, me) } } catch (e: org.json.JSONException) { null }; val asked = saved?.optLong("asked") ?: 0
        // Em jogo, ou na hora de começar: só o placar.
        if (g != null && !g.over && t > g.start - 2 * MIN && t < g.start + 4 * HOUR) { val n = score(app.repo, g) ?: return false
            keep(c, me, old.copy(g = g.copy(live = n.live, over = n.over, homeScore = n.homeScore, awayScore = n.awayScore, clock = n.clock)), if (n.over) t else asked); return true }
        // O resultado do time da pessoa fica por três horas, o dos outros por uma; depois vem o próximo jogo.
        val rest = when { saved == null -> 0L; g == null -> 12 * HOUR; g.over -> if (old.mine) 3 * HOUR else HOUR; g.start - t > 24 * HOUR -> 12 * HOUR; else -> 4 * HOUR }
        if (t - asked < rest) return false
        val on = d.enabledIds(); val tastes = Tastes(prefs(c)); val mine = tastes.teams.isNotEmpty()
        fun fits(x: Game) = !x.over && x.pair && x.start > t - 4 * HOUR
        fun save(h: Highlight, own: Boolean): Boolean { val lock = Parents(app.prefs)
            keep(c, me, Duel(h.game!!, (h.channel ?: h.maybe.firstOrNull()?.takeIf { h.game.tv.isNotEmpty() })?.takeIf { !Highlights.discreet(it) && !lock.locks(it) }, own), t); return true }
        if (mine) for (n in 0..7) app.repo.day(on, t + n * 24 * HOUR, emptyList()) { all -> all.filter { fits(it) && tastes.follows(it) }.sortedBy { it.start }.take(3) }.minByOrNull { it.start }?.let { return save(it, true) }
        // Sem time escolhido, ou com ele de folga: o jogo do dia. Quando de hoje só sobrou jogo pequeno, já vem o grande de amanhã.
        suspend fun top(n: Int) = app.repo.day(on, t + n * 24 * HOUR, emptyList()) { all -> listOfNotNull(tastes.best(all.filter(::fits))) }.firstOrNull()
        val a = top(0); val b = if (a == null || tastes.size(a.game!!) < BIG) top(1) else null
        listOfNotNull(a, b).maxByOrNull { tastes.size(it.game!!) }?.let { return save(it, false) }
        // Sem resposta nenhuma pode ser só falta de internet: tenta de novo em uma hora, e não em doze.
        if (old == null) keep(c, me, null, t - 11 * HOUR); return false
    }
    private suspend fun score(r: Repo, g: Game): Game? = try { if (g.path != Agenda.PATH) r.scores(listOf(g)).firstOrNull { it.key == g.key } else r.match(g)?.let { g.copy(live = it.state == "in", over = it.state == "post", homeScore = it.homeScore, awayScore = it.awayScore, clock = it.clock.ifEmpty { g.clock }) } } catch (e: java.io.IOException) { null }

    // ---------- quando mostrar ----------
    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 0, Intent(c, HomeWidget::class.java).setAction(TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun sleep(c: Context) = c.getSystemService(AlarmManager::class.java).cancel(alarm(c))
    /** A próxima virada: um programa que acaba, um jogo que começa ou o placar. Nunca acorda o celular: com a tela apagada, espera. */
    fun next(x: Data, t: Long): Long { val g = x.game?.g
        val turn = x.rows.mapNotNull { it.now?.stop }.minOrNull()?.plus(5_000)
        val game = when { g == null || g.over -> null; t > g.start - 2 * MIN && t < g.start + 4 * HOUR -> t + 90_000; else -> g.start }
        return listOfNotNull(turn, game, t + 30 * MIN).min().coerceAtLeast(t + MIN) }
    private fun wait(c: Context, at: Long) { val m = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !m.canScheduleExactAlarms()) m.set(AlarmManager.RTC, at, alarm(c)) else m.setExact(AlarmManager.RTC, at, alarm(c)) }

    private var soon: Job? = null
    /** Algo mudou no app: refaz daqui a pouco, uma vez só. */
    fun refresh(c: Context) { val a = c.applicationContext; soon?.cancel(); soon = scope.launch { delay(1_500); draw(a) } }

    suspend fun draw(c: Context) = turn.withLock {
        val all = ids(c); if (all.isEmpty()) { sleep(c); return@withLock }
        // Primeiro o que já está no aparelho; a internet pode demorar.
        var x = load(c); put(c, all, x); if (x.note.isEmpty() || x.rows.isNotEmpty() || x.game != null || (c.applicationContext as App).repo.dao.listIds().isNotEmpty()) if (try { seek(c) } catch (e: java.io.IOException) { false } catch (e: UserError) { false }) { x = load(c); put(c, all, x) }
        wait(c, next(x, System.currentTimeMillis()))
    }
    private suspend fun put(c: Context, all: IntArray, x: Data) { val m = AppWidgetManager.getInstance(c)
        for (id in all) { val o = m.getAppWidgetOptions(id); m.updateAppWidget(id, view(c, x, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320).takeIf { it > 0 } ?: 320, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 380).takeIf { it > 0 } ?: 380)) } }

    // ---------- desenho ----------
    private fun open(c: Context, link: String, n: Int, mutable: Boolean = false) = PendingIntent.getActivity(c, n, Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { if (!mutable) { putExtra(LINK, link); data = Uri.fromParts("widget", link, null) } },
        PendingIntent.FLAG_UPDATE_CURRENT or if (!mutable) PendingIntent.FLAG_IMMUTABLE else if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)

    /** Em pé cabem as três partes; mais baixo, saem o que ficou pela metade e depois o jogo. */
    suspend fun view(c: Context, x: Data, w: Int, h: Int, list: Boolean = Build.VERSION.SDK_INT >= 31): RemoteViews = coroutineScope {
        val v = RemoteViews(c.packageName, R.layout.w_board); val now = System.currentTimeMillis()
        v.setOnClickPendingIntent(R.id.w_board, open(c, "", 1))
        val g = x.game?.takeIf { h >= 170 || x.rows.isEmpty() }; val tall = h >= 230; val going = if (h >= 320) x.going.take(if (w >= 250) 2 else 1) else emptyList()
        v.setViewVisibility(R.id.w_game, if (g != null) View.VISIBLE else View.GONE)
        if (g != null) { val a = async { pic(c, g.g.homeLogo, 90) }; val b = async { pic(c, g.g.awayLogo, 90) }; game(c, v, g, now, w, tall); v.setImageViewBitmap(R.id.w_home, a.await() ?: word(g.g.home, 90)); v.setImageViewBitmap(R.id.w_away, b.await() ?: word(g.g.away, 90)) }
        v.setTextViewText(R.id.w_title, if (x.rows.isEmpty()) "Sintonia" else if (x.loved) "Meus canais agora" else "Últimos canais")
        v.setViewVisibility(R.id.w_note, if (x.rows.isEmpty()) View.VISIBLE else View.GONE); v.setTextViewText(R.id.w_note, x.note)
        // Antes do Android 12 a lista não rola: entram os que cabem.
        val shown = if (list) x.rows else x.rows.take(((h - 44 - (if (g != null) (if (tall) 122 else 86) else 0) - (if (going.isNotEmpty()) 98 else 0)) / 48).coerceIn(1, 12))
        val rows = shown.map { r -> async { row(c, r, now) } }.awaitAll()
        v.setViewVisibility(R.id.w_list, if (list && rows.isNotEmpty()) View.VISIBLE else View.GONE); v.setViewVisibility(R.id.w_rows, if (!list && rows.isNotEmpty()) View.VISIBLE else View.GONE)
        if (list && Build.VERSION.SDK_INT >= 31) {
            val b = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            rows.forEachIndexed { n, r -> r.setOnClickFillInIntent(R.id.w_row, Intent().putExtra(LINK, HomeRows.link(shown[n].item, false))); b.addItem(shown[n].item.id, r) }
            v.setPendingIntentTemplate(R.id.w_list, open(c, "", 2, true)); v.setRemoteAdapter(R.id.w_list, b.build())
        } else { v.removeAllViews(R.id.w_rows); rows.forEachIndexed { n, r -> r.setOnClickPendingIntent(R.id.w_row, open(c, HomeRows.link(shown[n].item, false), 3)); v.addView(R.id.w_rows, r) } }
        v.setViewVisibility(R.id.w_more, if (going.isNotEmpty()) View.VISIBLE else View.GONE); v.removeAllViews(R.id.w_going)
        going.map { async { film(c, it) } }.awaitAll().forEachIndexed { n, f -> if (n > 0) v.addView(R.id.w_going, RemoteViews(c.packageName, R.layout.w_gap)); v.addView(R.id.w_going, f) }
        v
    }
    private fun game(c: Context, v: RemoteViews, x: Duel, now: Long, w: Int, tall: Boolean) { val g = x.g
        v.setViewVisibility(R.id.w_top, if (tall) View.VISIBLE else View.GONE); v.setTextViewTextSize(R.id.w_score, android.util.TypedValue.COMPLEX_UNIT_SP, if (w < 250) 18f else 24f)
        for (n in listOf(R.id.w_home_name, R.id.w_away_name)) v.setTextViewTextSize(n, android.util.TypedValue.COMPLEX_UNIT_SP, if (w < 250) 10f else 12f)
        v.setTextViewText(R.id.w_league, if (x.mine) g.league else (if (day(g.start, now) == day(now, now) || g.start < now) "Jogo do dia" else "Destaque de amanhã") + (if (w >= 250) " · ${g.league}" else ""))
        v.setTextViewText(R.id.w_score, if (g.homeScore.isNotEmpty() && (g.live || g.over)) "${g.homeScore} x ${g.awayScore}" else hour(g.start))
        v.setTextViewText(R.id.w_when, if (g.live) g.clock.ifEmpty { "Ao vivo" } else if (g.over) "Encerrado" else day(g.start, now)); v.setTextColor(R.id.w_when, if (g.live) 0xFFFF6A4D.toInt() else 0xFFB4BCCB.toInt())
        v.setTextViewText(R.id.w_home_name, short(g.home, g.homeNames)); v.setTextViewText(R.id.w_away_name, short(g.away, g.awayNames)); v.setContentDescription(R.id.w_game, "${g.home} contra ${g.away}, ${g.league}"); val ch = x.channel?.takeIf { !g.over }
        v.setViewVisibility(R.id.w_watch, if (ch != null) View.VISIBLE else View.GONE); if (ch != null) { v.setTextViewText(R.id.w_watch, plainName(ch.name)); v.setContentDescription(R.id.w_watch, "Assistir em ${ch.name}"); v.setOnClickPendingIntent(R.id.w_watch, open(c, HomeRows.link(ch, false), 4)) }
        v.setOnClickPendingIntent(R.id.w_game, open(c, SPORTS, 5)) }
    private suspend fun row(c: Context, r: Row, now: Long): RemoteViews { val v = RemoteViews(c.packageName, R.layout.w_channel); val p = r.now; val n = plainName(r.item.name)
        v.setImageViewBitmap(R.id.w_logo, pic(c, r.item.logo, 96) ?: word(n, 96)); v.setTextViewText(R.id.w_name, n)
        v.setTextViewText(R.id.w_now, p?.title ?: "Ao vivo"); v.setTextViewText(R.id.w_until, if (p == null) "" else "até ${hour(p.stop)}")
        v.setViewVisibility(R.id.w_bar, if (p == null) View.GONE else View.VISIBLE); if (p != null) v.setProgressBar(R.id.w_bar, 100, ((now - p.start) * 100 / (p.stop - p.start).coerceAtLeast(1)).toInt().coerceIn(2, 100), false); return v }
    private suspend fun film(c: Context, x: Going): RemoteViews { val v = RemoteViews(c.packageName, R.layout.w_film); val p = x.p
        v.setImageViewBitmap(R.id.w_poster, pic(c, x.art, 180, round = true) ?: word(x.item.title, 120)); v.setTextViewText(R.id.w_name, x.item.title)
        val left = (p.duration - p.position) / MIN
        v.setTextViewText(R.id.w_now, listOf(if (p.season > 0) "T${p.season} E${p.number}" else "", if (p.duration <= 0) "" else if (left < 60) "faltam $left min" else "falta ${left / 60} h ${left % 60}").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Continuar" })
        v.setViewVisibility(R.id.w_bar, if (p.duration > 0) View.VISIBLE else View.INVISIBLE); if (p.duration > 0) v.setProgressBar(R.id.w_bar, 100, (p.position * 100 / p.duration).toInt().coerceIn(3, 100), false)
        v.setOnClickPendingIntent(R.id.w_film, open(c, HomeRows.link(x.item, true), 6)); return v }

    private suspend fun pic(c: Context, url: String?, px: Int, round: Boolean = false): Bitmap? { if (url.isNullOrEmpty()) return null
        val r = withTimeoutOrNull(6_000) { coil3.SingletonImageLoader.get(c).execute(ImageRequest.Builder(c).data(url).size(px, px).allowHardware(false).build()) } as? SuccessResult ?: return null
        val b = r.image.toBitmap(); if (b.width < 2 || b.height < 2) return null
        // Alguns servidores mandam a imagem inteira: aqui ela sempre encolhe, porque o Android recusa widgets pesados.
        val k = minOf(1f, px.toFloat() / maxOf(b.width, b.height)); val s = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b; if (!round) return s
        val o = Bitmap.createBitmap(s.width, s.height, Bitmap.Config.ARGB_8888); val e = s.width * .09f
        Canvas(o).drawRoundRect(0f, 0f, s.width.toFloat(), s.height.toFloat(), e, e, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(s, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }); return o }
    /** "Manchester City" → "Man City", quando a fonte dá um nome curto; siglas não servem. */
    private fun short(name: String, all: List<String>) = all.filter { it.length > 3 }.minByOrNull { it.length }?.takeIf { name.length > 10 } ?: name
    /** Sem imagem, as iniciais. */
    private fun word(name: String, px: Int): Bitmap { val o = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888); val w = name.split(' ').filter { it.isNotEmpty() }
        val t = if (w.size > 1) w.take(3).joinToString("") { it.take(1) } else name.take(3); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F6FA.toInt(); textAlign = Paint.Align.CENTER; textSize = px * .36f; typeface = Typeface.DEFAULT_BOLD }
        Canvas(o).drawText(t.uppercase(), px / 2f, px / 2f - (p.ascent() + p.descent()) / 2, p); return o }
}
