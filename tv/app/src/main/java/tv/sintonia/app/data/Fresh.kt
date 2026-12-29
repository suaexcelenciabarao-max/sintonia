package tv.sintonia.app.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Episódio que chegou à lista. [more]: quantos outros vieram junto com ele. */
data class NewEp(val source: Long, val rid: String, val title: String, val season: Int, val number: Int, val more: Int, val at: Long) {
    val code get() = "T$season E$number"
}

/** Percebe episódios novos das séries que a pessoa acompanha: favoritas, começadas ou já vistas. */
class Fresh(private val repo: Repo, private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private fun json(k: String) = try { JSONObject(prefs.getString(k, "{}").orEmpty()) } catch (e: JSONException) { JSONObject() }
    var list: List<NewEp>
        get() = json(Mine.key(prefs, "new_eps")).optJSONArray("l").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) } }.map { NewEp(it.getLong("s"), it.getString("r"), it.getString("t"), it.getInt("n"), it.getInt("e"), it.getInt("m"), it.getLong("a")) }.filter { now() - it.at < 14 * DAY }
        private set(v) = prefs.edit().putString(Mine.key(prefs, "new_eps"), JSONObject().put("l", JSONArray(v.map { JSONObject().put("s", it.source).put("r", it.rid).put("t", it.title).put("n", it.season).put("e", it.number).put("m", it.more).put("a", it.at) })).toString()).apply()
    fun seen(i: Item) { val l = list; val k = l.filterNot { it.source == i.sourceId && it.rid == i.rid }; if (k.size != l.size) list = k }

    /** O que apareceu desde a última conferência. A primeira vez de cada série só anota onde ela está. */
    suspend fun check(ids: List<Long>): List<NewEp> {
        val place = Mine.key(prefs, "eps_known")
        val mine = (repo.dao.favorites(ids, Kind.SERIES) + repo.continueWatching(ids).map { it.item }.filter { it.kind == Kind.SERIES } + repo.seen(ids, Kind.SERIES).map { it.first }).distinctBy { it.sourceId to it.rid }.take(40)
        val known = json(place); val out = ArrayList<NewEp>(); val t = now()
        for (s in mine) {
            val k = "${s.sourceId}/${s.rid}"; val old = known.optJSONArray(k)
            // O provedor diz quando a série mudou; sem mudança, só confere de três em três dias.
            if (old != null && s.added > 0 && old.optLong(0) == s.added && t - old.optLong(3) < 3 * DAY) continue
            val eps = try { repo.episodes(s) } catch (e: java.io.IOException) { continue } catch (e: UserError) { continue }
            val top = eps.filter { it.season > 0 }.maxWithOrNull(ORDER) ?: continue
            val news = if (old == null) emptyList() else eps.filter { it.season > old.optInt(1) || it.season == old.optInt(1) && it.number > old.optInt(2) }
            // Se a lista encolheu, a marca fica onde estava: senão o mesmo episódio seria anunciado de novo quando voltasse.
            val mark = if (old != null && news.isEmpty()) old.optInt(1) to old.optInt(2) else top.season to top.number
            known.put(k, JSONArray(listOf(s.added, mark.first, mark.second, t)))
            news.minWithOrNull(ORDER)?.let { out += NewEp(s.sourceId, s.rid, s.title, it.season, it.number, news.size - 1, t) }
        }
        // Trocaram de pessoa no meio: o que foi achado não é de quem entrou.
        if (place != Mine.key(prefs, "eps_known")) return emptyList()
        prefs.edit().putString(place, known.toString()).apply()
        if (out.isNotEmpty()) list = (out.map { n -> list.firstOrNull { it.source == n.source && it.rid == n.rid }?.let { it.copy(more = it.more + n.more + 1, at = t) } ?: n } + list).distinctBy { it.source to it.rid }
        return out
    }
    private companion object { const val DAY = 86_400_000L; val ORDER = compareBy<Episode>({ it.season }, { it.number }) }
}
