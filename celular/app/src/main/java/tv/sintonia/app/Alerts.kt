package tv.sintonia.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import tv.sintonia.app.data.*
import tv.sintonia.app.ui.hour
import java.util.Calendar

/**
 * As notificações do celular: jogos que vão começar, gols e resultados, e a dica do dia.
 * Um despertador só, sempre marcado para a próxima coisa a fazer; com o app fechado ele mesmo busca os jogos do dia.
 */
object Alerts {
    const val TICK = "tv.sintonia.app.AVISOS"
    /** as mesmas chaves dos toques do widget, que a tela principal já entende */
    const val LINK = "widget"; const val SPORTS = "esportes"
    private const val PLAN = "avisos_plano"
    private const val MIN = 60_000L; private const val HOUR = 60 * MIN; private const val DAY = 24 * HOUR
    const val LEAD = 10 * MIN
    /** jogos do dia sem time seguido, para não virar uma chuva de avisos */
    private const val OTHERS = 6
    private val oops = CoroutineExceptionHandler { _, e -> Log.w("Avisos", "não consegui conferir", e) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + oops)
    private val turn = Mutex()
    /** O app está aberto na tela: os gols aparecem no cartão dele, e a notificação só repetiria. */
    @Volatile var front = false

    private enum class Ch(val id: String, val label: String, val level: Int) { SOON("jogos", "Jogos que vão começar", NotificationManager.IMPORTANCE_HIGH), GOALS("gols", "Gols e resultados", NotificationManager.IMPORTANCE_HIGH), TIP("dica", "Dica do dia", NotificationManager.IMPORTANCE_DEFAULT) }

    private fun prefs(c: Context) = (c.applicationContext as App).prefs
    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)
    /** A pessoa deixou o Sintonia mandar notificações? */
    fun allowed(c: Context) = Build.VERSION.SDK_INT < 24 || nm(c).areNotificationsEnabled()
    /** O Android deixa o Sintonia acordar na hora, mesmo com o celular parado há muito tempo. */
    fun prompt(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    // ---------- despertador ----------
    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 0, Intent(c, AlertReceiver::class.java).setAction(TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun sleep(c: Context) = c.getSystemService(AlarmManager::class.java).cancel(alarm(c))
    private fun arm(c: Context, at: Long) { val m = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !m.canScheduleExactAlarms()) m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c)) else m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(c)) }

    private var soon: Job? = null
    /** Mudou a pessoa, os times ou uma escolha: refaz daqui a pouco, uma vez só. */
    fun refresh(c: Context, wait: Long = 3_000) { val a = c.applicationContext; soon?.cancel(); soon = scope.launch { delay(wait); withContext(NonCancellable) { tick(a) } } }

    // ---------- o que está combinado ----------
    /** Um jogo acompanhado e o que já foi avisado dele. */
    private class Duel(var g: Game, val mine: Boolean, val key: String, val link: String, val on: String, var told: Boolean)
    private class Race(var b: Beat, var told: Boolean)
    private class Plan(val who: String, var asked: Long, /** última conferida de placar */ var at: Long, val games: List<Duel>, val races: List<Race>)

    private fun who(t: Tastes, me: Int) = listOf(me, t.goals, t.alerts.map { it.name }.sorted(), t.teams.sorted()).joinToString("/")
    private fun read(c: Context): Plan? = try { prefs(c).getString(PLAN, null)?.let(::JSONObject)?.let { o -> Plan(o.str("who"), o.optLong("asked"), o.optLong("at"),
        o.optJSONArray("games").objects().map { x -> Duel(Game(x.str("id"), x.str("league"), x.str("home"), x.str("away"), listOf(x.str("home")), listOf(x.str("away")), x.optLong("start"), x.str("hl").ifEmpty { null }, x.str("al").ifEmpty { null }, x.optBoolean("live"), x.str("path"), x.str("hs"), x.str("as"), x.str("clock"), x.optBoolean("over")), x.optBoolean("mine"), x.str("key"), x.str("link"), x.str("on"), x.optBoolean("told")) },
        o.optJSONArray("races").objects().map { x -> Race(Beat(x.str("id"), x.str("event"), x.str("path"), x.str("league"), Beat.Kind.valueOf(x.str("kind")), x.str("name"), x.optLong("start"), x.optInt("state")), x.optBoolean("told")) }) } } catch (e: JSONException) { null } catch (e: IllegalArgumentException) { null }
    private fun save(c: Context, p: Plan) { val games = JSONArray(); p.games.forEach { d -> val g = d.g; games.put(JSONObject().put("id", g.id).put("league", g.league).put("home", g.home).put("away", g.away).put("start", g.start).put("hl", g.homeLogo.orEmpty()).put("al", g.awayLogo.orEmpty()).put("live", g.live).put("path", g.path).put("hs", g.homeScore).put("as", g.awayScore).put("clock", g.clock).put("over", g.over).put("mine", d.mine).put("key", d.key).put("link", d.link).put("on", d.on).put("told", d.told)) }
        val races = JSONArray(); p.races.forEach { r -> val b = r.b; races.put(JSONObject().put("id", b.id).put("event", b.event).put("path", b.path).put("league", b.league).put("kind", b.kind.name).put("name", b.name).put("start", b.start).put("state", b.state).put("told", r.told)) }
        prefs(c).edit().putString(PLAN, JSONObject().put("who", p.who).put("asked", p.asked).put("at", p.at).put("games", games).put("races", races).toString()).apply() }

    private fun at(t: Long, hour: Int, days: Int = 0): Long = Calendar.getInstance().apply { timeInMillis = t; add(Calendar.DAY_OF_YEAR, days); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private fun clock(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY)

    /** Os jogos das próximas horas: todos os dos times seguidos e os maiores entre os outros. */
    private suspend fun make(c: Context, t: Long, me: Int, old: Plan?): Plan { val app = c.applicationContext as App; val tastes = Tastes(app.prefs); val on = app.repo.dao.enabledIds(); val lock = Parents(app.prefs); val until = t + 16 * HOUR
        val was = old?.games.orEmpty().associateBy { it.g.key }
        val found = listOf(t, until).distinctBy { at(it, 0) }.flatMap { d -> app.repo.day(on, d, emptyList()) { all ->
            val (mine, rest) = all.filter { it.pair && !it.over && it.start > t - 4 * HOUR && it.start < until && tastes.wants(it) }.partition(tastes::follows); mine + rest.sortedByDescending(tastes::worth).take(OTHERS) } }
        val games = found.distinctBy { it.game!!.key }.map { h -> val g = h.game!!; val ch = (h.channel ?: h.maybe.firstOrNull()?.takeIf { g.tv.isNotEmpty() })?.takeIf { !Highlights.discreet(it) && !lock.locks(it) }; val o = was[g.key]
            // O que já se sabia do placar fica: a próxima conferida é que diz o que mudou.
            Duel(if (o == null) g else g.copy(live = o.g.live, over = o.g.over, homeScore = o.g.homeScore, awayScore = o.g.awayScore, clock = o.g.clock), tastes.follows(g), h.key, ch?.let { HomeRows.link(it, false) } ?: SPORTS, ch?.name ?: Agenda.told(g).take(2).joinToString(" e "), o?.told ?: (g.live || g.start < t)) }
        val same = old?.takeIf { it.who == who(tastes, me) }; val keys = games.mapTo(HashSet()) { it.g.key }
        // Sem resposta pode ser só falta de internet: o que já estava combinado continua valendo.
        val kept = same?.games.orEmpty().filter { it.g.key !in keys && !it.g.over && it.g.start > t - 4 * HOUR }
        val heard = if (tastes.goals == 0) emptyList() else Beats.paths(tastes.alerts).let { if (it.isEmpty()) emptyList() else app.repo.beats(it, t) }
        val before = old?.races.orEmpty().associateBy { it.b.key }
        val races = heard?.filter { it.state < Beats.DONE && it.start > t - 6 * HOUR && it.start < until }?.map { b -> before[b.key]?.let { o -> Race(b.copy(state = o.b.state), o.told) } ?: Race(b, b.state > Beats.WAIT || b.start < t) } ?: same?.races.orEmpty()
        return Plan(who(tastes, me), if (found.isEmpty() && heard == null) t - 3 * HOUR else t, if (same == null) t else old.at, games + kept, races) }

    // ---------- a cada despertar ----------
    suspend fun tick(c: Context, t: Long = System.currentTimeMillis()) = turn.withLock {
        val app = c.applicationContext as App; val d = app.repo.dao
        if (!allowed(c) || d.listIds().isEmpty()) { sleep(c); return@withLock }
        val me = d.me(); val person = d.profiles().firstOrNull { it.id == me }
        if (person?.kids == true) { app.prefs.edit().remove(PLAN).apply(); sleep(c); return@withLock }
        val tastes = Tastes(app.prefs); val sport = tastes.goals > 0 && (tastes.soon || tastes.goalsAway)
        if (!sport && !tastes.tip) { app.prefs.edit().remove(PLAN).apply(); sleep(c); return@withLock }
        // Se o Android interromper no meio, este aqui garante a volta.
        arm(c, t + 15 * MIN)
        var p: Plan? = null
        if (sport) {
            p = read(c); if (p == null || p.who != who(tastes, me) || t - p.asked > 4 * HOUR || p.asked > t) { p = make(c, t, me, p); save(c, p) }
            if (tastes.soon) starting(c, p, t); p.games.forEach { if (it.g.start < t) it.told = true }; p.races.forEach { if (it.b.start < t) it.told = true }
            save(c, p); if (tastes.goalsAway) { playing(c, p, t); save(c, p) }
        } else app.prefs.edit().remove(PLAN).apply()
        if (tastes.tip && tipDue(c, tastes, t)) try { withTimeoutOrNull(40_000) { tip(c, t) } } catch (e: java.io.IOException) { Log.w("Avisos", "a dica fica para daqui a pouco", e) }
        arm(c, next(c, p, tastes, t))
    }

    private fun live(d: Duel, t: Long) = !d.g.over && t >= d.g.start && t < d.g.start + 4 * HOUR
    private fun next(c: Context, p: Plan?, s: Tastes, t: Long): Long { val l = ArrayList<Long>()
        if (p != null) { l += maxOf(p.asked + 4 * HOUR, if (clock(t) < 7) at(t, 7) else 0)
            if (s.soon) { p.games.filter { !it.told && it.g.start > t }.forEach { l += it.g.start - LEAD }; p.races.filter { !it.told && it.b.start > t && it.b.kind.big }.forEach { l += it.b.start - LEAD } }
            if (s.goalsAway) { p.games.forEach { if (live(it, t)) l += t + (if (it.mine) 1 else 2) * MIN else if (it.g.start > t) l += it.g.start + MIN }
                p.races.forEach { if (it.b.start > t) l += it.b.start + MIN else if (it.b.open(t)) l += t + 2 * MIN } } }
        if (s.tip) { val today = at(t, s.tipHour); l += if (tipDue(c, s, t)) t + 30 * MIN else if (t < today) today else at(t, s.tipHour, 1) }
        return (l.minOrNull() ?: (t + 4 * HOUR)).coerceAtLeast(t + 30_000) }
    private val Beat.Kind.big get() = this == Beat.Kind.RACE || this == Beat.Kind.MAIN

    /** De madrugada só os times seguidos chamam. */
    private fun awake(t: Long, mine: Boolean) = mine || clock(t) >= 7

    private suspend fun starting(c: Context, p: Plan, t: Long) {
        fun near(s: Long, more: Long = 0) = s > t - MIN && s <= t + LEAD + more
        val dao = (c.applicationContext as App).repo.dao
        val first = p.games.filter { !it.told && !it.g.live && near(it.g.start) }
        // Vários na mesma hora vão numa notificação só; o do time seguido sempre tem a dele.
        val due = if (first.isEmpty()) first else p.games.filter { !it.told && !it.g.live && near(it.g.start, 5 * MIN) }; due.forEach { it.told = true }
        val (mine, rest) = due.filter { awake(t, it.mine) && dao.reminder(it.key) == null }.partition { it.mine }
        fun one(d: Duel) = "Começa às ${hour(d.g.start)}" + (if (d.on.isEmpty()) "" else " em ${d.on}") + " · ${d.g.league}"
        for (d in if (rest.size == 1) mine + rest else mine) post(c, Ch.SOON, d.g.key, d.g.title, one(d), d.link, art = pic(c, d.g.homeLogo, 192), life = 2 * HOUR)
        if (rest.size > 1) { val h = rest.map { hour(it.g.start) }.distinct(); val s = Notification.InboxStyle(); rest.forEach { s.addLine("${it.g.title}, ${hour(it.g.start)}" + if (it.on.isEmpty()) "" else " em ${it.on}") }
            post(c, Ch.SOON, "varios${rest[0].g.start}", if (h.size == 1) "${rest.size} jogos começam às ${h[0]}" else "${rest.size} jogos vão começar", rest.joinToString(", ") { it.g.title }, SPORTS, s, life = 2 * HOUR) }
        for (r in p.races) if (!r.told && r.b.kind.big && r.b.state == Beats.WAIT && near(r.b.start)) { r.told = true; val b = r.b; if (awake(t, false)) post(c, Ch.SOON, b.key, if (b.kind == Beat.Kind.MAIN) "UFC: ${b.name}" else "${b.league}: ${b.name}", if (b.kind == Beat.Kind.MAIN) "O card principal começa às ${hour(b.start)}" else "Começa às ${hour(b.start)}", SPORTS, life = 2 * HOUR) }
    }

    private suspend fun playing(c: Context, p: Plan, t: Long) { val r = (c.applicationContext as App).repo
        // Celular desligado ou sem internet por muito tempo: o que mudou já é passado, só anota.
        val last = p.at; fun fresh(start: Long) = t - maxOf(last, start) < 45 * MIN
        val on = p.games.filter { live(it, t) }; val run = p.races.filter { it.b.open(t) && it.b.start <= t }
        if (on.isEmpty() && run.isEmpty()) { p.at = t; return }
        val new = try { if (on.isEmpty()) emptyMap() else r.scores(on.map { it.g }).associateBy { it.key } } catch (e: java.io.IOException) { emptyMap() }
        val beats = if (run.isEmpty()) emptyMap() else r.beats(run.mapTo(HashSet()) { it.b.path }, t).orEmpty().associateBy { it.key }
        if (new.isNotEmpty() || beats.isNotEmpty()) p.at = t
        for (d in on) { val g = new[d.g.key] ?: continue; val old = d.g; d.g = old.copy(live = g.live, over = g.over, homeScore = g.homeScore, awayScore = g.awayScore, clock = g.clock)
            val say = news(old, d.g) ?: continue; if (!fresh(old.start) || front || !awake(t, d.mine)) continue
            val home = (g.homeScore.toIntOrNull() ?: 0) >= (g.awayScore.toIntOrNull() ?: 0)
            post(c, Ch.GOALS, g.key, say, (if (g.over) listOf(old.league, "Toque para ver os outros jogos") else listOf(score(d.g), g.clock, if (d.on.isEmpty()) "" else "em ${d.on}")).filter { it.isNotEmpty() }.joinToString(" · "), if (g.over) SPORTS else d.link, art = pic(c, if (say.endsWith("${old.away}!") || !say.endsWith("${old.home}!") && !home) old.awayLogo else old.homeLogo, 192), life = 12 * HOUR) }
        for (x in run) { val b = beats[x.b.key] ?: continue; val call = Beats.news(x.b, b); x.b = x.b.copy(state = maxOf(x.b.state, b.state))
            // A largada já foi avisada antes de começar.
            if (call == null || !fresh(b.start) || front || !awake(t, false) || b.kind == Beat.Kind.RACE && b.state == Beats.ON) continue
            post(c, Ch.GOALS, b.key, "${call.word}: ${call.who}", call.text, SPORTS, life = 12 * HOUR) }
    }
    private fun score(g: Game) = "${g.home} ${g.homeScore.ifEmpty { "0" }} x ${g.awayScore.ifEmpty { "0" }} ${g.away}"
    /** O título do aviso. O começo do jogo não entra: ele já foi avisado antes. */
    fun news(old: Game, new: Game): String? = if (new.over && !old.over) "Fim de jogo: ${score(new)}" else Goals.news(old, new)?.takeIf { it.word !in Goals.STARTS.values }?.let { "${it.word}: ${it.team}!" }

    // ---------- dica do dia ----------
    private fun today(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { "${it.get(Calendar.YEAR)}/${it.get(Calendar.DAY_OF_YEAR)}" }
    private fun tipKey(c: Context) = Mine.key(prefs(c), "dica_dia")
    private fun tipDue(c: Context, s: Tastes, t: Long) = t >= at(t, s.tipHour) && t < at(t, s.tipHour) + 4 * HOUR && prefs(c).getString(tipKey(c), "") != today(t)

    /** O que a dica leva. */
    data class Tip(val item: Item, val title: String, val text: String, val more: String, val image: String?)
    /** Um dia canal, outro filme, outro série. Se faltar o do dia, vai o seguinte. [sample]: pedida nas Configurações, não toma o lugar da do dia. */
    suspend fun tip(c: Context, t: Long, sample: Boolean = false): Boolean {
        val x = pick(c, t) ?: return false
        val art = pic(c, x.image, 960); val style = if (art != null && x.item.kind != Kind.LIVE && art.width > art.height) Notification.BigPictureStyle().bigPicture(art).setSummaryText(x.text) else Notification.BigTextStyle().bigText(listOf(x.text, x.more).filter { it.isNotEmpty() }.joinToString("\n"))
        post(c, Ch.TIP, "dica", x.title, x.text, HomeRows.link(x.item, false), style, art, 20 * HOUR)
        val k = Mine.key(prefs(c), "dicas"); val e = prefs(c).edit().putString(k, (listOf("${x.item.kind}/${x.item.norm}") + prefs(c).getString(k, "").orEmpty().split('\n')).filter { it.isNotEmpty() }.take(150).joinToString("\n"))
        if (!sample) e.putString(tipKey(c), today(t)); e.apply()
        return true }
    suspend fun pick(c: Context, t: Long): Tip? { val n = ((t + java.util.TimeZone.getDefault().getOffset(t)) / DAY % 3).toInt(); val kinds = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES); val app = c.applicationContext as App; val d = app.repo.dao; val on = d.enabledIds(); val me = d.me(); val lock = Parents(app.prefs)
        if (d.profiles().firstOrNull { it.id == me }?.let { it.kids || it.locked && lock.on } == true) return null
        val told = app.prefs.getString(Mine.key(app.prefs, "dicas"), "").orEmpty().split('\n').toSet()
        // Conteúdo adulto ou com PIN nunca vira dica; o que a pessoa já viu ou começou também não.
        fun ok(i: Item) = !Highlights.discreet(i) && !lock.locks(i) && "${i.kind}/${i.norm}" !in told
        val seen = (d.doneTitles().map { Triple(it.sourceId, it.kind, it.rid) } + d.progress(on).map { Triple(it.sourceId, it.kind, it.rid) } + d.seen(on).filter { it.kind != Kind.LIVE }.map { Triple(it.sourceId, it.kind, it.rid) }).toSet()
        for (k in 0..2) { val kind = kinds[(n + k) % 3]; val x = if (kind == Kind.LIVE) channel(app, on, t, ::ok) else title(app, on, kind) { ok(it) && Triple(it.sourceId, it.kind, it.rid) !in seen }; if (x != null) return x }
        return null }
    private suspend fun channel(app: App, on: List<Long>, t: Long, ok: (Item) -> Boolean): Tip? {
        val l = app.repo.onAir(on, 80).filter { (i, p) -> ok(i) && !tv.sintonia.app.ui.isRadio(i) && p.stop > t + 25 * MIN && !Highlights.isNews(p.title) && Titles.norm(p.title) != Titles.norm(i.name) }
        val (i, p) = l.shuffled().maxByOrNull { (_, p) -> (if (p.stop - p.start >= 75 * MIN) 2 else 0) + (if (p.desc.isNotEmpty()) 1 else 0) } ?: return null
        return Tip(i, "Dica de canal: ${i.name}", "Passando agora: ${p.title}, até ${hour(p.stop)}", p.desc.take(300), i.logo) }
    private suspend fun title(app: App, on: List<Long>, kind: Int, ok: (Item) -> Boolean): Tip? {
        // Primeiro o que está em alta e existe na lista; depois, o que chegou por último.
        val hot = withTimeoutOrNull(15_000) { try { app.repo.trending(on, kind) } catch (e: java.io.IOException) { emptyList() } catch (e: UserError) { emptyList() } }.orEmpty()
        for (i in (hot.filter(ok).take(12).shuffled() + app.repo.dao.recent(on, kind, 60).filter(ok).shuffled()).distinctBy { it.norm }.take(5)) {
            val m = withTimeoutOrNull(6_000) { try { app.repo.meta(i) } catch (e: java.io.IOException) { null } catch (e: UserError) { null } } ?: continue; if (m.overview.isEmpty()) continue
            val text = listOf(m.year.take(4), m.genres.split(',').take(2).joinToString(",").trim(), if (m.rating > 0) "nota ${String.format(java.util.Locale("pt", "BR"), "%.1f", m.rating)}" else "").filter { it.isNotEmpty() }.joinToString(" · ")
            return Tip(i, (if (kind == Kind.MOVIE) "Dica de filme: " else "Dica de série: ") + i.title, text.ifEmpty { m.overview.take(120) }, m.overview.take(400), m.backdrop ?: m.poster ?: i.logo) }
        return null }

    // ---------- notificação ----------
    private suspend fun pic(c: Context, url: String?, px: Int): Bitmap? { if (url.isNullOrEmpty()) return null
        val r = withTimeoutOrNull(5_000) { coil3.SingletonImageLoader.get(c).execute(ImageRequest.Builder(c).data(url).size(px, px).allowHardware(false).build()) } as? SuccessResult ?: return null
        val b = r.image.toBitmap(); if (b.width < 2 || b.height < 2) return null; val k = minOf(1f, px.toFloat() / maxOf(b.width, b.height))
        return if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b }
    private fun post(c: Context, ch: Ch, tag: String, title: String, text: String, link: String, style: Notification.Style? = null, art: Bitmap? = null, life: Long = 0) {
        val m = nm(c); val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, Reminders.channel(c, ch.id, ch.label, ch.level) ?: return).setTimeoutAfter(life) else @Suppress("DEPRECATION") Notification.Builder(c).setPriority(if (ch == Ch.TIP) Notification.PRIORITY_DEFAULT else Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.fromParts("aviso", "$tag/$link", null)).putExtra(LINK, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // O mesmo jogo usa sempre a mesma notificação: o segundo gol troca o primeiro em vez de empilhar.
        m.notify(tag, 3, b.setSmallIcon(ICON).setContentTitle(title).setContentText(text).setStyle(style ?: Notification.BigTextStyle().bigText(text)).setLargeIcon(art).setContentIntent(open).setAutoCancel(true).setShowWhen(true).build()) }
}

class AlertReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val a = c.applicationContext; val done: PendingResult? = goAsync()
        // Buscar os jogos do dia pode passar do tempo que o Android dá ao aviso: o celular fica acordado até terminar.
        val hold = a.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sintonia:avisos").apply { setReferenceCounted(false); acquire(60_000) }
        val work = Alerts.scope.launch { try { Alerts.tick(a) } finally { hold.release() } }
        Alerts.scope.launch { withTimeoutOrNull(8_500) { work.join() }; done?.finish() } }
}
