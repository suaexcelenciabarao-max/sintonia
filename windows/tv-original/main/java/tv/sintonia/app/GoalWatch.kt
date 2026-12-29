package tv.sintonia.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import tv.sintonia.app.data.*

/** Avisos de gol com o Sintonia fora da tela: um despertador curto confere os jogos acompanhados e só existe enquanto houver jogo. */
object GoalWatch {
    private const val KEY = "goal_watch"
    private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 0, Intent(c, GoalReceiver::class.java).setData(Uri.parse("gols:conferir")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun prefs(c: Context) = (c.applicationContext as App).prefs

    fun schedule(c: Context, l: List<Highlight>, beats: List<Pair<Beat, Item?>> = emptyList()) {
        val t = Tastes(prefs(c)); if (t.goals == 0 || !t.goalsAway || l.isEmpty() && beats.isEmpty()) { stop(c); return }
        val a = JSONArray(); l.take(40).forEach { h -> val g = h.game!!; val ch = h.channel ?: h.maybe.firstOrNull()
            a.put(JSONObject().put("id", g.id).put("league", g.league).put("home", g.home).put("away", g.away).put("start", g.start).put("path", g.path).put("hs", g.homeScore).put("as", g.awayScore).put("qt", g.quarters).put("on", g.live)
                .put("src", ch?.sourceId ?: 0).put("rid", ch?.rid.orEmpty()).put("ch", ch?.name.orEmpty())) }
        beats.take(20).forEach { (b, ch) -> a.put(JSONObject().put("beat", b.kind.name).put("state", b.state).put("id", b.id).put("event", b.event).put("path", b.path).put("league", b.league).put("name", b.name).put("start", b.start).put("src", ch?.sourceId ?: 0).put("rid", ch?.rid.orEmpty()).put("ch", ch?.name.orEmpty())) }
        prefs(c).edit().putString(KEY, a.toString()).apply(); next(c, a)
    }
    fun stop(c: Context) { prefs(c).edit().remove(KEY).apply(); c.getSystemService(AlarmManager::class.java).cancel(alarm(c)) }

    /** Uma noite de lutas ou uma corrida com chuva passa das três horas de um jogo. */
    private fun last(o: JSONObject) = (if (o.has("beat")) 6 else 3) * 3_600_000L
    private fun beat(o: JSONObject) = Beat(o.str("id"), o.str("event"), o.str("path"), o.str("league"), Beat.Kind.valueOf(o.str("beat")), o.str("name"), o.optLong("start"), o.optInt("state"))

    private fun next(c: Context, a: JSONArray) {
        val now = System.currentTimeMillis(); val start = a.objects().filter { it.optLong("start") > now - last(it) }.minOfOrNull { it.optLong("start") } ?: return stop(c)
        val at = if (start > now) start else now + 60_000; val m = c.getSystemService(AlarmManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 31 && !m.canScheduleExactAlarms()) m.set(AlarmManager.RTC, at, alarm(c)) else m.setExact(AlarmManager.RTC, at, alarm(c))
    }

    suspend fun check(c: Context) {
        val a = try { JSONArray(prefs(c).getString(KEY, null) ?: return) } catch (e: org.json.JSONException) { return stop(c) }
        val now = System.currentTimeMillis(); val app = c.applicationContext as App
        val on = a.objects().filter { it.optLong("start") <= now && it.optLong("start") > now - last(it) }
        fun game(o: JSONObject) = Game(o.str("id"), o.str("league"), o.str("home"), o.str("away"), listOf(o.str("home")), listOf(o.str("away")), o.optLong("start"), null, null, o.optBoolean("on"), o.str("path"), o.str("hs"), o.str("as"), quarters = o.optInt("qt"))
        val new = try { app.repo.scores(on.filter { !it.has("beat") }.map(::game)).associateBy { it.key } } catch (e: java.io.IOException) { emptyMap() }
        val beats = on.filter { it.has("beat") }.mapTo(HashSet()) { it.str("path") }.let { if (it.isEmpty()) null else app.repo.beats(it, now) }.orEmpty().associateBy { it.key }
        val left = JSONArray()
        for (o in a.objects()) {
            if (o.has("beat")) { val old = beat(o); val b = beats[old.key]
                if (b != null) { Beats.news(old, b)?.let { s -> Reminders.goal(c, Reminder("gol${b.key}${s.word}", "${s.word}: ${s.who}!", s.text, now, o.optLong("src"), o.str("rid"), o.str("ch"), false)) }; o.put("state", maxOf(old.state, b.state)) }
                if (o.optInt("state") < Beats.DONE && old.start > now - last(o) && !(old.path == Beats.MOTO && o.optInt("state") == Beats.ON)) left.put(o); continue }
            val old = game(o); val g = new[old.key]
            if (g != null) { Goals.news(old, g)?.let { s -> Reminders.goal(c, Reminder("gol${g.key}${g.homeScore}x${g.awayScore}${s.word}", "${s.word}: ${s.team}!", Goals.text(g, s.word), now, o.optLong("src"), o.str("rid"), o.str("ch"), false)) }
                o.put("hs", g.homeScore).put("as", g.awayScore).put("qt", maxOf(g.quarters, o.optInt("qt"))).put("on", g.live) }
            if (g?.over != true) left.put(o)
        }
        prefs(c).edit().putString(KEY, left.toString()).apply(); next(c, left)
    }
}

class GoalReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val done = goAsync(); CoroutineScope(Dispatchers.IO).launch { try { GoalWatch.check(c) } finally { done.finish() } } }
}
