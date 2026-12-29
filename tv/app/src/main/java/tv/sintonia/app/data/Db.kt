package tv.sintonia.app.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

object SourceType { const val M3U = 0; const val XTREAM = 1; /** canais avulsos adicionados à mão */ const val CUSTOM = 2 }

@Entity data class Source(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val type: Int, val url: String,
    val user: String = "", /** cifrada, ver Secrets */ val secret: String = "", val epgUrl: String = "", val listAt: Long = 0, val epgAt: Long = 0, val enabled: Boolean = true,
    @ColumnInfo(defaultValue = "") val userAgent: String = "", /** horas entre atualizações */ @ColumnInfo(defaultValue = "24") val every: Int = 24,
    @ColumnInfo(defaultValue = "0") val onStart: Boolean = false, /** vencimento informado pelo provedor */ @ColumnInfo(defaultValue = "0") val expires: Long = 0,
    /** conexões ao mesmo tempo que o provedor permite; 0 = não informou */ @ColumnInfo(defaultValue = "0") val connections: Int = 0,
    /** fuso do servidor: os endereços do que já passou usam a hora dele */ @ColumnInfo(defaultValue = "") val zone: String = "")

/** Guia de programação da pessoa, à parte das listas. Os programas dele ficam com sourceId negativo. */
@Entity data class Guide(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val url: String, val enabled: Boolean = true,
    /** vale mais do que o guia do provedor; senão, só preenche os canais sem programação */ val first: Boolean = true, val at: Long = 0, /** canais que ele atende, ou o motivo de não ter carregado */ val note: String = "")

/** Gravação: agendada, em andamento ou pronta. */
@Entity data class Recording(@PrimaryKey(autoGenerate = true) val id: Long = 0, val sourceId: Long, val rid: String, val channel: String, val title: String, val icon: String = "",
    val start: Long, val stop: Long, val state: Int = Rec.WAIT, val file: String = "", val bytes: Long = 0, /** por que falhou ou ficou incompleta */ val note: String = "")
object Rec { const val WAIT = 0; const val ON = 1; const val DONE = 2; const val FAILED = 3 }

@Entity(indices = [Index("sourceId", "kind", "category"), Index("sourceId", "kind", "rid"), Index("sourceId", "kind", "norm"), Index("sourceId", "kind", "added")])
data class Item(@PrimaryKey(autoGenerate = true) val id: Long = 0, val sourceId: Long, val kind: Int,
    /** identificador estável entre atualizações da lista */ val rid: String,
    val name: String, val title: String, val norm: String, val year: Int? = null, val category: String, val logo: String = "",
    val url: String = "", val ext: String = "", val epgId: String = "", val rating: String = "", val added: Long = 0, val ord: Int = 0,
    /** dias que o provedor guarda do canal; 0 = não guarda */ @ColumnInfo(defaultValue = "0") val archive: Int = 0, /** como pedir o que já passou, nas listas M3U: "tipo|modelo" */ @ColumnInfo(defaultValue = "") val catchup: String = "",
    /** o código do guia que veio na lista; [epgId] pode apontar para outro guia */ @ColumnInfo(defaultValue = "") val epgOwn: String = "")

@Entity(indices = [Index("sourceId", "seriesRid", "season", "number")])
data class Episode(@PrimaryKey(autoGenerate = true) val id: Long = 0, val sourceId: Long, val seriesRid: String, val season: Int,
    val number: Int, val title: String, val url: String, val image: String = "", val plot: String = "") {
    /** só vêm na ficha do servidor; não são gravados */
    @Ignore var rating = 0.0
    @Ignore var date = ""
}

@Entity(indices = [Index("sourceId", "ch", "start"), Index("sourceId", "start")])
data class Programme(@PrimaryKey(autoGenerate = true) val id: Long = 0, val sourceId: Long, val ch: String, val start: Long, val stop: Long,
    val title: String, val desc: String = "", val genre: String = "", val icon: String = "")

// O que é de cada pessoa leva [profile]; 0 quer dizer "de quem está usando agora" e o banco completa ao gravar.
@Entity(primaryKeys = ["profile", "sourceId", "mediaId"])
data class Progress(val sourceId: Long, val mediaId: String, val kind: Int, val rid: String, val season: Int = 0, val number: Int = 0,
    val position: Long, val duration: Long, val at: Long, val profile: Int = 0)

/** Já assistido até o fim. season e number 0: o filme, ou a série inteira. */
@Entity(primaryKeys = ["profile", "sourceId", "kind", "rid", "season", "number"])
data class Done(val sourceId: Long, val kind: Int, val rid: String, val season: Int, val number: Int, val at: Long, val profile: Int = 0)

/** [grp] 0: todos os favoritos. Os grupos são recortes dele: quem está num grupo está também no 0. [pos] 0: nunca foi ordenado à mão. */
@Entity(primaryKeys = ["profile", "grp", "sourceId", "kind", "rid"])
data class Favorite(val sourceId: Long, val kind: Int, val rid: String, val at: Long, val profile: Int = 0, val grp: Long = 0, val pos: Int = 0)
@Entity data class FavGroup(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val profile: Int = 0, val pos: Int = 0)
data class GroupCount(val grp: Long, val kind: Int, val n: Int)

/** Uma pessoa da casa. O 1 é o principal: nasce com o app, não vira infantil e não pode ser apagado. */
@Entity data class Profile(@PrimaryKey(autoGenerate = true) val id: Int = 0, val name: String, val color: Int = 0, val icon: String = "", /** só abre o que está em [KidCat] */ val kids: Boolean = false,
    /** pede o PIN para entrar */ val locked: Boolean = false, /** minutos por dia; 0 = sem limite */ val minutes: Int = 0)
/** Quem está usando agora. Fica no banco para que nenhuma consulta esqueça de respeitar. */
@Entity data class Who(@PrimaryKey val id: Int = 1, val profile: Int, val kids: Boolean)
/** Categoria liberada para um perfil infantil. O que não está aqui não aparece. */
@Entity(primaryKeys = ["profile", "kind", "category"]) data class KidCat(val profile: Int, val kind: Int, val category: String)

/** Lembrete de um programa ou jogo. rid vazio: o canal ainda não é conhecido. auto: abre o canal sozinho na hora. */
@Entity data class Reminder(@PrimaryKey val key: String, val title: String, val label: String, val start: Long, val sourceId: Long, val rid: String, val channel: String, val auto: Boolean)

/** Histórico: uma linha por canal, filme ou série, com o que foi visto por último. */
@Entity(primaryKeys = ["profile", "sourceId", "kind", "rid"])
data class Seen(val sourceId: Long, val kind: Int, val rid: String, val at: Long, val note: String = "", val profile: Int = 0)

@Entity(primaryKeys = ["sourceId", "kind", "category"])
data class Hidden(val sourceId: Long, val kind: Int, val category: String)

data class CategoryCount(val category: String, val n: Int)
data class KindCount(val sourceId: Long, val kind: Int, val n: Int)
data class EpgLink(val id: Long, val name: String, val epgId: String)

private const val ME = "COALESCE((SELECT profile FROM Who WHERE id = 1), 1)"
/** No perfil infantil só passa o que foi liberado; na dúvida, fica de fora. */
private const val SAFE = "(COALESCE((SELECT kids FROM Who WHERE id = 1), 0) = 0 OR EXISTS (SELECT 1 FROM KidCat k WHERE k.profile = $ME AND k.kind = i.kind AND k.category = i.category))"
private const val VISIBLE = "NOT EXISTS (SELECT 1 FROM Hidden h WHERE h.sourceId = i.sourceId AND h.kind = i.kind AND h.category = i.category) AND $SAFE"

@Dao interface AppDao {
    @Query("SELECT * FROM Source ORDER BY id") fun sources(): Flow<List<Source>>
    /** canais de categorias diferentes, para testar: um só fora do ar não diz nada do provedor */ @Query("SELECT * FROM Item WHERE sourceId = :s AND kind = 0 AND epgId != '' GROUP BY category ORDER BY ord LIMIT 3") suspend fun sample(s: Long): List<Item>
    @Query("SELECT * FROM Source ORDER BY id") suspend fun sourceList(): List<Source>
    @Query("SELECT * FROM Source WHERE id = :id") suspend fun source(id: Long): Source?
    @Query("SELECT url FROM Source WHERE type = 1 ORDER BY id") suspend fun xtreamUrls(): List<String>
    @Insert suspend fun addSource(s: Source): Long
    @Update suspend fun updateSource(s: Source)
    @Query("UPDATE Source SET listAt = :at, epgUrl = :epg WHERE id = :id") suspend fun listDone(id: Long, at: Long, epg: String)
    @Query("UPDATE Source SET expires = :at, connections = :n WHERE id = :id") suspend fun setAccount(id: Long, at: Long, n: Int)
    @Query("SELECT sourceId, kind, COUNT(*) n FROM Item GROUP BY sourceId, kind") suspend fun counts(): List<KindCount>
    @Query("UPDATE Source SET epgAt = :at WHERE id = :id") suspend fun epgDone(id: Long, at: Long)
    @Query("DELETE FROM Source WHERE id = :id") suspend fun dropSource(id: Long)

    @Insert suspend fun addItems(l: List<Item>)
    @Insert suspend fun addEpisodes(l: List<Episode>)
    @Insert suspend fun addProgrammes(l: List<Programme>)
    @Query("DELETE FROM Item WHERE sourceId = :s") suspend fun dropItems(s: Long)
    @Query("SELECT rid FROM Item WHERE sourceId = :source AND kind = :kind") suspend fun rids(source: Long, kind: Int): List<String>
    @Query("DELETE FROM Episode WHERE sourceId = :s") suspend fun dropEpisodes(s: Long)
    @Query("DELETE FROM Programme WHERE sourceId = :s") suspend fun dropProgrammes(s: Long)
    @Query("DELETE FROM Progress WHERE sourceId = :s") suspend fun dropProgress(s: Long)
    @Query("DELETE FROM Favorite WHERE sourceId = :s") suspend fun dropFavorites(s: Long)
    @Query("DELETE FROM Hidden WHERE sourceId = :s") suspend fun dropHidden(s: Long)

    @Query("SELECT category, COUNT(*) n FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND $VISIBLE GROUP BY category ORDER BY MIN(sourceId * 1000000000 + ord)")
    suspend fun categories(s: List<Long>, kind: Int): List<CategoryCount>
    @Query("SELECT category, COUNT(*) n FROM Item WHERE sourceId IN (:s) AND kind = :kind GROUP BY category ORDER BY MIN(sourceId * 1000000000 + ord)")
    suspend fun allCategories(s: List<Long>, kind: Int): List<CategoryCount>
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND category = :cat AND $SAFE ORDER BY sourceId, ord LIMIT :n OFFSET :off")
    suspend fun byCategory(s: List<Long>, kind: Int, cat: String, n: Int, off: Int = 0): List<Item>
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND added > 0 AND $VISIBLE ORDER BY added DESC LIMIT :n")
    suspend fun recentAll(s: List<Long>, kind: Int, n: Int): List<Item>
    /** Provedores cadastram o mesmo título duas vezes (dublado e legendado, por exemplo): aqui ele aparece uma vez só. A outra versão fica na página do título. */
    suspend fun recent(s: List<Long>, kind: Int, n: Int): List<Item> = Titles.once(recentAll(s, kind, n * 4)).take(n)
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND norm IN (:norms) AND $VISIBLE")
    suspend fun byNorm(s: List<Long>, kind: Int, norms: List<String>): List<Item>
    @Query("SELECT * FROM Item i WHERE sourceId = :s AND kind = :kind AND rid = :rid AND $SAFE LIMIT 1") suspend fun item(s: Long, kind: Int, rid: String): Item?
    /** sem olhar o perfil: para o que roda sozinho, como uma gravação agendada */ @Query("SELECT * FROM Item WHERE sourceId = :s AND kind = :kind AND rid = :rid LIMIT 1") suspend fun anyItem(s: Long, kind: Int, rid: String): Item?
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND (norm LIKE :q || '%' OR norm LIKE '% ' || :q || '%') AND $VISIBLE ORDER BY length(norm) LIMIT :n")
    suspend fun search(s: List<Long>, kind: Int, q: String, n: Int): List<Item>
    /** qualquer parte do nome, para juntar palavras fora de ordem e perdoar erros de digitação */
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND norm LIKE '%' || :w || '%' AND $VISIBLE LIMIT :n") suspend fun loose(s: List<Long>, kind: Int, w: String, n: Int): List<Item>
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND year = :y AND $VISIBLE ORDER BY added DESC LIMIT :n") suspend fun byYear(s: List<Long>, kind: Int, y: Int, n: Int): List<Item>
    @Query("SELECT * FROM Programme WHERE sourceId IN (:s) AND start < :until AND stop > :now AND title LIKE :q ORDER BY start LIMIT 80") suspend fun programmesLike(s: List<Long>, q: String, now: Long, until: Long): List<Programme>
    @RawQuery suspend fun programmes(q: androidx.sqlite.db.SupportSQLiteQuery): List<Programme>
    /** Montada fora do @Query: o conferidor do Room trava com tantos filtros seguidos. Todas as palavras são fixas; os números entram como números. */
    suspend fun motorish(s: List<Long>, now: Long, until: Long): List<Programme> = programmes(androidx.sqlite.db.SimpleSQLiteQuery("SELECT * FROM Programme WHERE sourceId IN (${s.joinToString(",")}) AND start < $until AND stop > $now AND (" + MOTOR.joinToString(" OR ") { "title LIKE '%$it%'" } + ") ORDER BY start LIMIT 600"))
    @Query("SELECT COUNT(DISTINCT i.epgId) FROM Item i WHERE i.sourceId IN (:s) AND i.kind = 0 AND i.epgId IN (SELECT ch FROM Programme WHERE sourceId IN (:s) AND start <= :now AND stop > :now) AND $VISIBLE") suspend fun onAirCount(s: List<Long>, now: Long): Int
    @Query("DELETE FROM Progress WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid") suspend fun forgetProgress(s: Long, kind: Int, rid: String)
    @Query("DELETE FROM Seen WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid") suspend fun forgetSeen(s: Long, kind: Int, rid: String)
    @Query("SELECT * FROM Done WHERE profile = $ME") suspend fun allDone(): List<Done>
    @Query("SELECT i.* FROM Item i JOIN Favorite f ON f.sourceId = i.sourceId AND f.kind = i.kind AND f.rid = i.rid WHERE f.profile = $ME AND f.grp = :g AND i.sourceId IN (:s) AND i.kind = :kind AND $SAFE GROUP BY i.sourceId, i.rid ORDER BY f.pos, f.at DESC")
    suspend fun favorites(s: List<Long>, kind: Int, g: Long = 0): List<Item>
    @Query("SELECT id, name, epgId FROM Item WHERE sourceId = :s AND kind = 0") suspend fun epgLinks(s: Long): List<EpgLink>
    @Query("SELECT id, name, epgId FROM Item WHERE kind = 0 AND sourceId IN (SELECT id FROM Source WHERE type = 2)") suspend fun customLinks(): List<EpgLink>
    @Query("SELECT * FROM Item WHERE sourceId = :s ORDER BY ord") suspend fun itemsOf(s: Long): List<Item>
    @Update suspend fun updateItem(i: Item)
    @Query("DELETE FROM Item WHERE id = :id") suspend fun dropItem(id: Long)
    @Query("SELECT EXISTS(SELECT 1 FROM Programme WHERE ch = :ch AND sourceId != :notIn)") suspend fun hasGuideElsewhere(ch: String, notIn: Long): Boolean
    @Query("SELECT * FROM Programme WHERE sourceId IN (:s) AND ch = :ch AND stop > :from ORDER BY sourceId, start LIMIT :n") suspend fun guideAny(s: List<Long>, ch: String, from: Long, n: Int): List<Programme>
    @Query("SELECT * FROM Source WHERE type = 2 LIMIT 1") suspend fun customSource(): Source?
    /** As listas ligadas e, no fim, os guias à parte com sinal negativo: assim toda consulta de programação já enxerga os dois. */
    @Query("SELECT id FROM (SELECT id, 0 AS g FROM Source WHERE enabled = 1 UNION ALL SELECT -id AS id, 1 AS g FROM Guide WHERE enabled = 1) ORDER BY g, abs(id)") suspend fun enabledIds(): List<Long>
    @Query("SELECT id FROM Source WHERE enabled = 1 ORDER BY id") suspend fun listIds(): List<Long>
    @Query("SELECT * FROM Guide ORDER BY id") fun guidesFlow(): Flow<List<Guide>>
    @Query("SELECT * FROM Guide ORDER BY id") suspend fun guides(): List<Guide>
    @Upsert suspend fun saveGuide(g: Guide): Long
    @Query("DELETE FROM Guide WHERE id = :id") suspend fun dropGuide(id: Long)
    @Query("UPDATE Item SET epgId = epgOwn WHERE kind = 0 AND epgOwn != epgId") suspend fun resetEpg()
    @Query("SELECT DISTINCT ch FROM Programme WHERE sourceId IN (:s) AND stop > :now") suspend fun covered(s: List<Long>, now: Long): List<String>
    @Query("DELETE FROM Programme WHERE sourceId IN (:s) AND ch IN (:chs)") suspend fun dropChannels(s: List<Long>, chs: List<String>)
    @Query("SELECT DISTINCT epgId FROM Item WHERE sourceId = :s AND kind = 0 AND archive > 0 AND epgId != ''") suspend fun archived(s: Long): List<String>
    @Query("SELECT * FROM Programme WHERE sourceId = :s AND ch = :ch AND start < :until AND stop > :from ORDER BY start") suspend fun between(s: Long, ch: String, from: Long, until: Long): List<Programme>
    @Query("UPDATE Source SET zone = :z WHERE id = :id") suspend fun setZone(id: Long, z: String)

    @Query("SELECT * FROM Recording ORDER BY start DESC") fun recordingsFlow(): Flow<List<Recording>>
    @Query("SELECT * FROM Recording ORDER BY start") suspend fun recordings(): List<Recording>
    @Query("SELECT * FROM Recording WHERE id = :id") suspend fun recording(id: Long): Recording?
    @Upsert suspend fun saveRecording(r: Recording): Long
    @Query("DELETE FROM Recording WHERE id = :id") suspend fun dropRecording(id: Long)
    @Query("UPDATE Recording SET bytes = :n WHERE id = :id") suspend fun grow(id: Long, n: Long)
    @Query("UPDATE Item SET epgId = :epg WHERE id = :id") suspend fun setEpg(id: Long, epg: String)
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = 0 AND epgId IN (:ids) AND $VISIBLE ORDER BY ord") suspend fun channelsByEpg(s: List<Long>, ids: List<String>): List<Item>

    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = 0 AND norm LIKE :prefix || '%' AND $VISIBLE ORDER BY ord LIMIT 200") suspend fun channelsLike(s: List<Long>, prefix: String): List<Item>
    /** [piece] sem espaços, em qualquer parte do nome: "sportv" acha "BR | Spor TV 2". */
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = 0 AND REPLACE(norm, ' ', '') LIKE '%' || :piece || '%' AND $VISIBLE ORDER BY ord LIMIT 300") suspend fun channelsWith(s: List<Long>, piece: String): List<Item>
    /** Canais que trazem um jogo no próprio nome. */
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = 0 AND (norm LIKE '% x %' OR norm LIKE '% vs %' OR norm LIKE '% versus %') AND $VISIBLE ORDER BY ord LIMIT 600") suspend fun channelsTitled(s: List<Long>): List<Item>

    @Query("SELECT * FROM Episode WHERE sourceId = :s AND seriesRid = :rid ORDER BY season, number") suspend fun episodes(s: Long, rid: String): List<Episode>
    @Query("SELECT * FROM Programme WHERE sourceId = :s AND ch = :ch AND stop > :from ORDER BY start LIMIT :n") suspend fun guide(s: Long, ch: String, from: Long, n: Int): List<Programme>
    @Query("SELECT * FROM Programme WHERE sourceId IN (:s) AND start BETWEEN :a AND :b ORDER BY start") suspend fun starting(s: List<Long>, a: Long, b: Long): List<Programme>
    @Query("SELECT * FROM Programme WHERE sourceId IN (:s) AND ch IN (:chs) AND stop > :a AND start < :b ORDER BY start") suspend fun airingOn(s: List<Long>, chs: List<String>, a: Long, b: Long): List<Programme>
    @Query("SELECT * FROM Programme WHERE sourceId IN (:s) AND start <= :now AND stop > :now ORDER BY (icon = ''), start DESC LIMIT :n") suspend fun onAir(s: List<Long>, now: Long, n: Int): List<Programme>

    @Upsert suspend fun putProgress(p: Progress)
    suspend fun saveProgress(p: Progress) = putProgress(if (p.profile == 0) p.copy(profile = me()) else p)
    @Query("DELETE FROM Progress WHERE profile = $ME AND sourceId = :s AND mediaId = :m") suspend fun clearProgress(s: Long, m: String)
    @Query("SELECT * FROM Progress WHERE profile = $ME AND sourceId IN (:s) ORDER BY at DESC LIMIT 60") suspend fun progress(s: List<Long>): List<Progress>
    @Query("SELECT * FROM Progress WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid ORDER BY at DESC") suspend fun progressOf(s: Long, kind: Int, rid: String): List<Progress>
    @Upsert suspend fun putDone(d: Done)
    suspend fun finish(d: Done) = putDone(if (d.profile == 0) d.copy(profile = me()) else d)
    @Query("DELETE FROM Done WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid AND season = :season AND number = :number") suspend fun unfinish(s: Long, kind: Int, rid: String, season: Int, number: Int)
    @Query("SELECT * FROM Done WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid") suspend fun doneOf(s: Long, kind: Int, rid: String): List<Done>
    @Query("SELECT * FROM Done WHERE profile = $ME AND season = 0 AND number = 0") suspend fun doneTitles(): List<Done>
    @Query("DELETE FROM Done WHERE sourceId = :s") suspend fun dropDone(s: Long)
    @Query("SELECT id FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND category = :cat AND $SAFE") suspend fun idsOf(s: List<Long>, kind: Int, cat: String): List<Long>
    @Query("SELECT * FROM Item i WHERE sourceId IN (:s) AND kind = :kind AND category IN (:cats) AND $SAFE ORDER BY sourceId, ord LIMIT :n") suspend fun byCategories(s: List<Long>, kind: Int, cats: List<String>, n: Int): List<Item>
    @Query("SELECT * FROM Item i WHERE id IN (:ids) AND $SAFE") suspend fun byIds(ids: List<Long>): List<Item>
    @Upsert suspend fun remind(r: Reminder)
    @Query("SELECT * FROM Reminder ORDER BY start") fun remindersFlow(): kotlinx.coroutines.flow.Flow<List<Reminder>>
    @Query("SELECT * FROM Reminder") suspend fun reminders(): List<Reminder>
    @Query("SELECT * FROM Reminder WHERE `key` = :key") suspend fun reminder(key: String): Reminder?
    @Query("DELETE FROM Reminder WHERE `key` = :key") suspend fun dropReminder(key: String)
    @Query("DELETE FROM Reminder WHERE sourceId = :s AND rid != ''") suspend fun dropReminders(s: Long)
    @Upsert suspend fun putSeen(s: Seen)
    suspend fun see(s: Seen) = putSeen(if (s.profile == 0) s.copy(profile = me()) else s)
    @Query("SELECT * FROM Seen WHERE profile = $ME AND sourceId IN (:s) ORDER BY at DESC LIMIT 100") suspend fun seen(s: List<Long>): List<Seen>
    @Query("DELETE FROM Seen WHERE profile = $ME AND kind = 0") suspend fun dropSeenChannels()
    @Query("DELETE FROM Seen WHERE sourceId = :s") suspend fun dropSeen(s: Long)
    /** Limpar o histórico mexe só no de quem está usando; ao tirar a lista, vai o de todos. */
    @Query("DELETE FROM Progress WHERE profile = $ME") suspend fun clearMyProgress()
    @Query("DELETE FROM Seen WHERE profile = $ME") suspend fun clearMySeen()
    @Query("DELETE FROM Done WHERE profile = $ME") suspend fun clearMyDone()

    // ---------- favoritos e grupos ----------
    @Upsert suspend fun putFavorites(l: List<Favorite>)
    @Query("SELECT MAX(pos) FROM Favorite WHERE profile = $ME AND grp = :g AND kind = :kind") suspend fun lastPos(g: Long, kind: Int): Int?
    /** Entra no fim de uma ordem feita à mão; sem ela, os mais novos ficam na frente. */
    suspend fun favorite(f: Favorite) { val me = me()
        for (g in setOf(0L, f.grp)) if (!inGroup(g, f.sourceId, f.kind, f.rid)) { val last = lastPos(g, f.kind) ?: 0; putFavorites(listOf(f.copy(profile = me, grp = g, pos = if (last > 0) last + 1 else 0))) } }
    /** Muitos de uma vez, na ordem em que vieram. */
    @Transaction suspend fun favoriteAll(g: Long, l: List<Item>, at: Long) { if (l.isEmpty()) return; val me = me(); val kind = l[0].kind
        for (x in setOf(0L, g)) { val have = favoriteRows(x, kind).mapTo(HashSet()) { it.sourceId to it.rid }; val last = lastPos(x, kind) ?: 0; putFavorites(l.filter { it.sourceId to it.rid !in have }.mapIndexed { n, i -> Favorite(i.sourceId, i.kind, i.rid, at - n, me, x, if (last > 0) last + 1 + n else 0) }) } }
    @Transaction suspend fun ungroupAll(g: Long, l: List<Item>) = l.forEach { if (g == 0L) unfavorite(it.sourceId, it.kind, it.rid) else ungroup(g, it.sourceId, it.kind, it.rid) }
    /** Sair dos favoritos é sair de todos os grupos. */
    @Query("DELETE FROM Favorite WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid") suspend fun unfavorite(s: Long, kind: Int, rid: String)
    @Query("DELETE FROM Favorite WHERE profile = $ME AND grp = :g AND sourceId = :s AND kind = :kind AND rid = :rid") suspend fun ungroup(g: Long, s: Long, kind: Int, rid: String)
    suspend fun isFavorite(s: Long, kind: Int, rid: String): Boolean = inGroup(0, s, kind, rid)
    @Query("SELECT EXISTS(SELECT 1 FROM Favorite WHERE profile = $ME AND grp = :g AND sourceId = :s AND kind = :kind AND rid = :rid)") suspend fun inGroup(g: Long, s: Long, kind: Int, rid: String): Boolean
    @Query("SELECT grp FROM Favorite WHERE profile = $ME AND sourceId = :s AND kind = :kind AND rid = :rid") suspend fun groupsOf(s: Long, kind: Int, rid: String): List<Long>
    @Query("SELECT * FROM Favorite WHERE profile = $ME AND grp = :g AND kind = :kind") suspend fun favoriteRows(g: Long, kind: Int): List<Favorite>
    /** só o que ainda existe nas listas ligadas, para o número bater com o que aparece */
    @Query("SELECT f.grp AS grp, f.kind AS kind, COUNT(DISTINCT f.sourceId || '/' || f.rid) AS n FROM Favorite f JOIN Item i ON i.sourceId = f.sourceId AND i.kind = f.kind AND i.rid = f.rid WHERE f.profile = $ME AND f.sourceId IN (:s) GROUP BY f.grp, f.kind") suspend fun groupCounts(s: List<Long>): List<GroupCount>
    /** Grava a ordem escolhida; [l] vazia de posições volta a ser "mais novos primeiro". */
    @Transaction suspend fun arrange(g: Long, kind: Int, l: List<Pair<Long, String>>) { val at = l.withIndex().associate { it.value to it.index + 1 }; putFavorites(favoriteRows(g, kind).map { it.copy(pos = if (l.isEmpty()) 0 else at[it.sourceId to it.rid] ?: (l.size + 1)) }) }
    @Query("SELECT * FROM FavGroup WHERE profile = $ME ORDER BY pos, id") suspend fun groups(): List<FavGroup>
    @Insert suspend fun addGroup(g: FavGroup): Long
    @Update suspend fun saveGroups(l: List<FavGroup>)
    @Query("DELETE FROM FavGroup WHERE id = :id") suspend fun dropGroupRow(id: Long)
    @Query("DELETE FROM Favorite WHERE grp = :id AND :id != 0") suspend fun emptyGroup(id: Long)

    // ---------- perfis ----------
    @Query("SELECT profile FROM Who WHERE id = 1") suspend fun whoNow(): Int?
    suspend fun me(): Int = whoNow() ?: 1
    @Upsert suspend fun setWho(w: Who)
    @Query("SELECT * FROM Profile ORDER BY id") suspend fun profiles(): List<Profile>
    @Insert suspend fun addProfile(p: Profile): Long
    @Update suspend fun saveProfile(p: Profile)
    @Query("SELECT * FROM KidCat WHERE profile = :p") suspend fun kidCats(p: Int): List<KidCat>
    @Upsert suspend fun allowKids(l: List<KidCat>)
    @Query("DELETE FROM KidCat WHERE profile = :p AND kind = :kind AND category = :cat") suspend fun denyKids(p: Int, kind: Int, cat: String)
    @Query("DELETE FROM Profile WHERE id = :p AND id != 1") suspend fun dropProfileRow(p: Int)
    @Query("DELETE FROM KidCat WHERE profile = :p") suspend fun dropKidCats(p: Int)
    @Query("DELETE FROM Favorite WHERE profile = :p") suspend fun dropFavoritesOf(p: Int)
    @Query("DELETE FROM FavGroup WHERE profile = :p") suspend fun dropGroupsOf(p: Int)
    @Query("DELETE FROM Progress WHERE profile = :p") suspend fun dropProgressOf(p: Int)
    @Query("DELETE FROM Seen WHERE profile = :p") suspend fun dropSeenOf(p: Int)
    @Query("DELETE FROM Done WHERE profile = :p") suspend fun dropDoneOf(p: Int)
    @Transaction suspend fun dropProfile(p: Int) { if (p == 1) return; dropKidCats(p); dropFavoritesOf(p); dropGroupsOf(p); dropProgressOf(p); dropSeenOf(p); dropDoneOf(p); dropProfileRow(p) }
    @Upsert suspend fun hide(h: Hidden)
    @Upsert suspend fun hideAll(h: List<Hidden>)
    @Query("DELETE FROM Hidden WHERE sourceId = :s AND kind = :kind AND category = :cat") suspend fun show(s: Long, kind: Int, cat: String)
    @Query("SELECT * FROM Hidden WHERE sourceId IN (:s)") suspend fun hidden(s: List<Long>): List<Hidden>
}

@Database(entities = [Source::class, Item::class, Episode::class, Programme::class, Progress::class, Favorite::class, Hidden::class, Seen::class, Reminder::class, Done::class, Guide::class, Recording::class, FavGroup::class, Profile::class, Who::class, KidCat::class], version = 6, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): AppDao
    companion object { fun open(c: Context) = Room.databaseBuilder(c, Db::class.java, "sintonia.db").addMigrations(V2, V3, V4, V5, V6).build()
        /** Perfis e grupos: tudo que já existia passa a ser do perfil 1, o principal. */
        private val V6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                fun redo(name: String, cols: String, columns: String, key: String) { db.execSQL("ALTER TABLE `$name` RENAME TO `velho_$name`"); db.execSQL("CREATE TABLE `$name` ($columns, PRIMARY KEY($key))"); db.execSQL("INSERT INTO `$name` ($cols, profile) SELECT $cols, 1 FROM `velho_$name`"); db.execSQL("DROP TABLE `velho_$name`") }
                val own = "`sourceId` INTEGER NOT NULL, `kind` INTEGER NOT NULL, `rid` TEXT NOT NULL"
                redo("Progress", "sourceId, mediaId, kind, rid, season, number, position, duration, at", "`sourceId` INTEGER NOT NULL, `mediaId` TEXT NOT NULL, `kind` INTEGER NOT NULL, `rid` TEXT NOT NULL, `season` INTEGER NOT NULL, `number` INTEGER NOT NULL, `position` INTEGER NOT NULL, `duration` INTEGER NOT NULL, `at` INTEGER NOT NULL, `profile` INTEGER NOT NULL", "`profile`, `sourceId`, `mediaId`")
                redo("Done", "sourceId, kind, rid, season, number, at", "$own, `season` INTEGER NOT NULL, `number` INTEGER NOT NULL, `at` INTEGER NOT NULL, `profile` INTEGER NOT NULL", "`profile`, `sourceId`, `kind`, `rid`, `season`, `number`")
                redo("Seen", "sourceId, kind, rid, at, note", "$own, `at` INTEGER NOT NULL, `note` TEXT NOT NULL, `profile` INTEGER NOT NULL", "`profile`, `sourceId`, `kind`, `rid`")
                db.execSQL("ALTER TABLE Favorite RENAME TO velho_Favorite"); db.execSQL("CREATE TABLE `Favorite` ($own, `at` INTEGER NOT NULL, `profile` INTEGER NOT NULL, `grp` INTEGER NOT NULL, `pos` INTEGER NOT NULL, PRIMARY KEY(`profile`, `grp`, `sourceId`, `kind`, `rid`))")
                db.execSQL("INSERT INTO Favorite (sourceId, kind, rid, at, profile, grp, pos) SELECT sourceId, kind, rid, at, 1, 0, 0 FROM velho_Favorite"); db.execSQL("DROP TABLE velho_Favorite")
                db.execSQL("CREATE TABLE IF NOT EXISTS `FavGroup` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `profile` INTEGER NOT NULL, `pos` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Profile` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `color` INTEGER NOT NULL, `icon` TEXT NOT NULL, `kids` INTEGER NOT NULL, `locked` INTEGER NOT NULL, `minutes` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Who` (`id` INTEGER NOT NULL, `profile` INTEGER NOT NULL, `kids` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `KidCat` (`profile` INTEGER NOT NULL, `kind` INTEGER NOT NULL, `category` TEXT NOT NULL, PRIMARY KEY(`profile`, `kind`, `category`))")
            }
        }
        private val V5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Source ADD COLUMN zone TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Item ADD COLUMN archive INTEGER NOT NULL DEFAULT 0"); db.execSQL("ALTER TABLE Item ADD COLUMN catchup TEXT NOT NULL DEFAULT ''"); db.execSQL("ALTER TABLE Item ADD COLUMN epgOwn TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE Item SET epgOwn = epgId WHERE kind = 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Guide` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `first` INTEGER NOT NULL, `at` INTEGER NOT NULL, `note` TEXT NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Recording` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourceId` INTEGER NOT NULL, `rid` TEXT NOT NULL, `channel` TEXT NOT NULL, `title` TEXT NOT NULL, `icon` TEXT NOT NULL, `start` INTEGER NOT NULL, `stop` INTEGER NOT NULL, `state` INTEGER NOT NULL, `file` TEXT NOT NULL, `bytes` INTEGER NOT NULL, `note` TEXT NOT NULL)")
                // Sem isto, só na próxima atualização da lista se saberia quais canais guardam o que já passou.
                db.execSQL("UPDATE Source SET listAt = listAt - 172800000 WHERE type != 2")
            }
        }
        private val V4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `Done` (`sourceId` INTEGER NOT NULL, `kind` INTEGER NOT NULL, `rid` TEXT NOT NULL, `season` INTEGER NOT NULL, `number` INTEGER NOT NULL, `at` INTEGER NOT NULL, PRIMARY KEY(`sourceId`, `kind`, `rid`, `season`, `number`))")
            }
        }
        private val V3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Source ADD COLUMN connections INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Seen` (`sourceId` INTEGER NOT NULL, `kind` INTEGER NOT NULL, `rid` TEXT NOT NULL, `at` INTEGER NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`sourceId`, `kind`, `rid`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `Reminder` (`key` TEXT NOT NULL, `title` TEXT NOT NULL, `label` TEXT NOT NULL, `start` INTEGER NOT NULL, `sourceId` INTEGER NOT NULL, `rid` TEXT NOT NULL, `channel` TEXT NOT NULL, `auto` INTEGER NOT NULL, PRIMARY KEY(`key`))")
            }
        }
        /** A 0.1.0 já foi instalada: atualizar não pode apagar as listas. */
        private val V2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Source ADD COLUMN userAgent TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE Source ADD COLUMN every INTEGER NOT NULL DEFAULT 24")
                db.execSQL("ALTER TABLE Source ADD COLUMN onStart INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE Source ADD COLUMN expires INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}

/** Pedaços de título que podem ser de automobilismo; a escolha fina é de Motorsport.kind. */
private val MOTOR = listOf("rmula", "F1", "moto", "stock car", "indy", "nascar", "rall", "rali", "dakar", "WRC", "WEC", "le mans", "endur", "24 horas", "superbike", "supercross", "porsche", "truck", "kart", "auto%esporte", "automobilismo", "acelerados", "top gear", "grand tour", "senna", "interlagos", "drift")
