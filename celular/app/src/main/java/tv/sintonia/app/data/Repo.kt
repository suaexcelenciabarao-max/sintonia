package tv.sintonia.app.data

import tv.sintonia.app.word
import android.content.Context
import android.content.SharedPreferences
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Resume(val item: Item, val progress: Progress)

class Repo(ctx: Context, private val db: Db, val http: OkHttpClient, private val prefs: SharedPreferences, private val vault: Vault,
           val tmdb: Tmdb, private val espn: Espn, private val now: () -> Long = System::currentTimeMillis, private val extras: Extras = Extras(http), val subtitles: Subtitles = Subtitles(http), /** servidores já conhecidos; o app publicado não leva nenhum */ private val home: String = "", private val agenda: Agenda = Agenda(http), private val racing: Motorsport = Motorsport(http)) {
    val dao = db.dao()
    var health = Health(http)
    private val tmp = File(ctx.cacheDir, "sync").apply { mkdirs() }

    /** Ajuste manual, em horas, para guias publicados com o fuso errado. */
    var epgShift: Int
        get() = prefs.getInt("epgShift", 0)
        set(v) = prefs.edit().putInt("epgShift", v).apply()

    // ---------- listas ----------
    suspend fun addM3u(name: String, url: String, epg: String): Long {
        if (url.trim().toHttpUrlOrNull() == null) throw UserError("O link da lista precisa começar com http:// ou https://")
        if (guideUrls(epg).any { it.toHttpUrlOrNull() == null }) throw UserError("O link do guia precisa começar com http:// ou https://")
        xtreamLogin(url)?.let { (u, p) ->
            val why = try { return addXtream(name, url, u, p, epg) } catch (e: UserError) { e }
            // Alguns provedores só liberam o M3U. Se ele também falhar, o primeiro motivo é o mais claro.
            try { return create(Source(name = name.ifBlank { url.trim().toHttpUrlOrNull()!!.host }, type = SourceType.M3U, url = url.trim(), epgUrl = epg.trim())) } catch (_: UserError) { throw why }
        }
        return create(Source(name = name.ifBlank { url.trim().toHttpUrlOrNull()!!.host }, type = SourceType.M3U, url = url.trim(), epgUrl = epg.trim()))
    }

    suspend fun addXtream(name: String, server: String, user: String, pass: String, epg: String = ""): Long {
        if (guideUrls(epg).any { it.toHttpUrlOrNull() == null }) throw UserError("O link do guia precisa começar com http:// ou https://")
        if (user.isBlank() || pass.isBlank()) throw UserError("Preencha usuário e senha.")
        val base = Xtream.normalize(server) ?: throw UserError("O endereço do servidor não parece válido.")
        return create(Source(name = name.ifBlank { base.host }, type = SourceType.XTREAM, url = base.toString(), user = user.trim(), secret = vault.seal(pass.trim()), epgUrl = epg.trim()))
    }

    /** Links "get.php?username=..&password=.." são de servidores Xtream, cuja API traz capas, datas e temporadas organizadas. */
    private fun xtreamLogin(url: String): Pair<String, String>? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (!u.encodedPath.endsWith("/get.php")) return null
        return (u.queryParameter("username") ?: return null) to (u.queryParameter("password") ?: return null)
    }

    /** Canal avulso. [guide] é opcional: código ou nome do canal no guia, quando difere do nome escolhido. */
    suspend fun saveCustom(edit: Item?, name: String, url: String, logo: String, category: String, guide: String): Item {
        if (name.isBlank()) throw UserError("Dê um nome ao canal.")
        val scheme = url.trim().substringBefore("://", "").lowercase()
        if (scheme !in setOf("http", "https", "rtmp", "rtsp")) throw UserError("O link do canal precisa começar com http:// ou https://")
        if (logo.isNotBlank() && logo.trim().toHttpUrlOrNull() == null) throw UserError("O link da imagem precisa começar com http:// ou https://")
        val src = dao.customSource()?.id ?: dao.addSource(Source(name = "Meus canais", type = SourceType.CUSTOM, url = "", listAt = now()))
        val base = edit ?: Item(sourceId = src, kind = Kind.LIVE, rid = java.util.UUID.randomUUID().toString(), name = "", title = "", norm = "", category = "", ord = dao.itemsOf(src).size)
        val n = name.trim()
        val item = base.copy(name = n, title = n, norm = Titles.norm(n), url = url.trim(), logo = logo.trim(), category = category.trim().ifEmpty { "Meus canais" }, epgId = guide.trim().lowercase(), epgOwn = guide.trim().lowercase())
        // Se outra lista já tem esse canal com programação, aproveita na hora.
        val key = Titles.channelKey(guide.ifBlank { n })
        val twin = if (dao.hasGuideElsewhere(item.epgId, -1)) null else dao.channelsLike(dao.enabledIds(), key.substringBefore(' ')).firstOrNull { it.epgId.isNotEmpty() && Titles.channelKey(it.name) == key }
        val done = if (twin != null) item.copy(epgId = twin.epgId, epgOwn = twin.epgId) else item
        if (edit == null) dao.addItems(listOf(done)) else dao.updateItem(done)
        return done
    }

    /** Sem nenhum canal avulso, "Meus canais" sai: vazia, ela contava como lista. */
    suspend fun tidyCustom() { dao.customSource()?.let { if (dao.itemsOf(it.id).isEmpty()) remove(it.id) } }
    suspend fun window() = withContext(Dispatchers.IO) { extras.window() }

    /** Endereços que já funcionaram nesta TV, mesmo de listas removidas, e o que veio com o app. O login sozinho não diz de qual servidor é. */
    suspend fun servers(): List<String> = (dao.xtreamUrls().reversed() + prefs.getString("servers", "").orEmpty().split("\n") + home.split(' ')).filter { it.isNotBlank() }.mapNotNull { Xtream.normalize(it)?.toString() }.distinct()
    private fun keepServer(url: String) = prefs.edit().putString("servers", (listOf(url) + prefs.getString("servers", "").orEmpty().split("\n")).filter { it.isNotBlank() }.distinct().take(8).joinToString("\n")).apply()

    /** Entra só com usuário e senha: pergunta aos servidores conhecidos até um aceitar. Do que aceitou, qualquer falha seguinte é contada como foi. */
    suspend fun addLogin(name: String, user: String, pass: String, epg: String = ""): Long {
        if (user.isBlank() || pass.isBlank()) throw UserError("Preencha usuário e senha.")
        val known = servers(); if (known.isEmpty()) throw UserError("Falta o endereço do servidor, só desta primeira vez.")
        val why = ArrayList<UserError>()
        accepts(known, user.trim(), pass.trim(), why)?.let { return addXtream(name, it, user, pass, epg) }
        throw when {
            why.size == 1 -> why[0]
            why.all { it is Unreachable } -> Unreachable(word("Não consegui falar com o servidor agora. Confira a internet da TV e tente de novo.", "Não consegui falar com o servidor agora. Confira a internet e tente de novo."))
            why.any { it is Unreachable } -> UserError("Um servidor não respondeu e os outros não aceitaram esse usuário e senha. Confira os dados ou tente de novo daqui a pouco.")
            else -> UserError("Nenhum dos servidores conhecidos aceitou esse usuário e senha. Confira os dados ou informe o servidor.")
        }
    }

    /** O primeiro servidor que aceita o login. Um que demora não segura a fila: depois de um segundo e meio o seguinte também é consultado. */
    private suspend fun accepts(known: List<String>, user: String, pass: String, why: MutableList<UserError>): String? = coroutineScope {
        val said = Channel<Pair<String, UserError?>>(Channel.UNLIMITED); var asked = 0; var open = 0; var got: String? = null
        while (got == null && (asked < known.size || open > 0)) {
            if (asked < known.size) { val s = known[asked]; val n = asked++; open++; launch { said.send(s to probe(s, user, pass, n)) } }
            val r = select<Pair<String, UserError?>?> { said.onReceive { it }; if (asked < known.size) onTimeout(1_500) { null } } ?: continue
            open--; if (r.second == null) got = r.first else why += r.second!!
        }
        // Quem ainda está esperando um servidor parado é solto na hora.
        coroutineContext.cancelChildren(); quick.dispatcher.cancelAll(); got
    }
    private suspend fun probe(server: String, user: String, pass: String, n: Int): UserError? = try {
        val u = JSONObject(download(Xtream(server, user, pass).api(null), "porta$n", quick = true).readText()).optJSONObject("user_info")
        if (u == null) UserError(NOT_XTREAM) else if (u.optInt("auth", 1) == 0) UserError("Usuário ou senha incorretos.") else null
    } catch (e: Refused) { if (e.code == 404) UserError(UNKNOWN_LOGIN) else e } catch (e: UserError) { e } catch (e: JSONException) { UserError(NOT_XTREAM) }

    /** Troca os dados de acesso; se o servidor recusar, volta aos anteriores. */
    suspend fun setLogin(id: Long, server: String, user: String, pass: String) {
        val old = dao.source(id) ?: return
        val base = Xtream.normalize(server) ?: throw UserError("O endereço do servidor não parece válido.")
        if (user.isBlank()) throw UserError("Preencha o usuário.")
        dao.updateSource(old.copy(url = base.toString(), user = user.trim(), secret = if (pass.isBlank()) old.secret else vault.seal(pass.trim())))
        try { syncList(id) } catch (e: Throwable) { withContext(kotlinx.coroutines.NonCancellable) { dao.updateSource(old) }; throw e }
    }

    suspend fun userAgent(source: Long) = dao.source(source)?.userAgent.orEmpty().ifEmpty { DEFAULT_AGENT }

    suspend fun setGuideUrl(source: Long, url: String) {
        if (guideUrls(url).any { it.toHttpUrlOrNull() == null }) throw UserError("O link do guia precisa começar com http:// ou https://")
        dao.source(source)?.let { dao.updateSource(it.copy(epgUrl = url.trim())) }
        if (url.isBlank()) dao.dropProgrammes(source); syncGuide(source)
    }

    /** Só guarda a lista se ela realmente abrir. */
    private suspend fun create(s: Source): Long {
        val id = dao.addSource(s)
        try { syncList(id, firstTime = true) } catch (e: Throwable) { withContext(kotlinx.coroutines.NonCancellable) { remove(id) }; throw e }
        if (s.type == SourceType.XTREAM) keepServer(s.url)
        return id
    }

    suspend fun remove(id: Long) = db.withTransaction {
        dao.dropItems(id); dao.dropEpisodes(id); dao.dropProgrammes(id); dao.dropProgress(id); dao.dropFavorites(id); dao.dropHidden(id); dao.dropSeen(id); dao.dropDone(id); dao.dropReminders(id); dao.dropSource(id)
    }

    /** Confere a senha de alguma lista, para quem esqueceu o PIN. Nulo se nenhuma lista tem senha. */
    suspend fun knows(pass: String): Boolean? { val l = dao.sourceList().mapNotNull { s -> if (s.type == SourceType.XTREAM) try { vault.open(s.secret) } catch (e: UserError) { null } else s.url.toHttpUrlOrNull()?.queryParameter("password") }.filter { it.isNotEmpty() }
        return if (l.isEmpty()) null else pass.trim() in l }
    private fun xtream(s: Source) = Xtream(s.url, s.user, vault.open(s.secret))

    /** Pergunta ao provedor só os dados da conta (vencimento e conexões). Vale também para links M3U que trazem usuário e senha. */
    suspend fun account(id: Long) = withContext(Dispatchers.IO) {
        val s = dao.source(id) ?: return@withContext
        val x = when (s.type) { SourceType.XTREAM -> xtream(s); SourceType.M3U -> xtreamLogin(s.url)?.let { (u, p) -> Xtream(s.url, u, p) }; else -> null } ?: return@withContext
        try { JSONObject(download(x.api(null), "conta", s.userAgent).readText()).optJSONObject("user_info")?.takeIf { it.optInt("auth", 1) != 0 }?.let { keepAccount(s.id, it) } } catch (_: JSONException) { }
    }
    private suspend fun keepAccount(id: Long, login: JSONObject): Long? {
        val until = login.str("exp_date").toLongOrNull()?.times(1000)
        dao.setAccount(id, until ?: if (login.str("status").equals("Expired", true)) Due.UNDATED else 0, login.str("max_connections").toIntOrNull() ?: 0); return until
    }

    suspend fun syncList(id: Long, firstTime: Boolean = false) = withContext(Dispatchers.IO) {
        val s = dao.source(id) ?: return@withContext
        try {
            when (s.type) { SourceType.M3U -> syncM3u(s); SourceType.XTREAM -> syncXtream(s) }
        } finally { tmp.listFiles()?.filter { !it.name.startsWith("epg") }?.forEach { it.delete() } }
        if (firstTime) for (k in 0..2) dao.hideAll(dao.allCategories(listOf(id), k).filter { Highlights.isAdult(it.category) }.map { Hidden(id, k, it.category) })
    }

    private suspend fun syncM3u(s: Source) {
        val f = download(s.url, "list", s.userAgent)
        var epg: String? = null
        db.withTransaction {
            dao.dropItems(s.id); dao.dropEpisodes(s.id)
            val items = Batch<Item>(500) { dao.addItems(it) }
            val eps = Batch<Episode>(500) { dao.addEpisodes(it) }
            val shows = HashSet<String>()
            var ord = 0; val head = M3uHead()
            val pending = ArrayList<M3uEntry>()
            suspend fun store(e: M3uEntry) {
                ord++
                val ep = if (e.kind == Kind.SERIES) Titles.episode(e.name) else null
                val c = Titles.clean(ep?.show ?: e.name)
                val norm = Titles.norm(c.title)
                when (e.kind) {
                    Kind.SERIES -> {
                        val rid = "$norm|${c.year ?: ""}"
                        if (shows.add(rid)) items.add(Item(sourceId = s.id, kind = Kind.SERIES, rid = rid, name = ep?.show ?: e.name, title = c.title, norm = norm, year = c.year, category = e.group, logo = e.logo, ord = ord))
                        eps.add(Episode(sourceId = s.id, seriesRid = rid, season = ep?.season ?: 1, number = ep?.number ?: ord, title = ep?.title.orEmpty().ifEmpty { ep?.let { "Episódio ${it.number}" } ?: e.name }, url = e.url, image = e.logo))
                    }
                    Kind.MOVIE -> items.add(Item(sourceId = s.id, kind = Kind.MOVIE, rid = Titles.norm(e.name), name = e.name, title = c.title, norm = norm, year = c.year, category = e.group, logo = e.logo, url = e.url, ord = ord))
                    else -> items.add(Item(sourceId = s.id, kind = Kind.LIVE, rid = "${e.tvgId}|${e.name}", name = e.name, title = e.name, norm = Titles.norm(e.name), category = e.group, logo = e.logo, url = e.url, epgId = e.tvgId.lowercase(), epgOwn = e.tvgId.lowercase(), archive = e.archive, catchup = e.catchup, ord = ord))
                }
            }
            f.bufferedReader().use { reader ->
                // O leitor não é "suspend"; juntamos blocos e gravamos entre eles.
                val lines = reader.lineSequence().iterator()
                val chunk = StringBuilder()
                var n = 0
                suspend fun flush() {
                    M3uParser.parse(chunk.toString().reader(), head) { pending += it }?.let { epg = epg ?: it }
                    chunk.clear(); n = 0
                    pending.forEach { store(it) }; pending.clear()
                }
                while (lines.hasNext()) {
                    val l = lines.next()
                    chunk.append(l).append('\n'); n++
                    if (n >= 2000 && l.isNotBlank() && !l.trimStart().startsWith("#")) flush()
                }
                flush()
            }
            items.flush(); eps.flush()
            if (ord == 0) throw UserError("O link abriu, mas não parece ser uma lista M3U com canais.")
            dao.listDone(s.id, now(), s.epgUrl.ifEmpty { epg.orEmpty() })
        }
    }

    private suspend fun syncXtream(s: Source) {
        val x = xtream(s)
        val hello = try { JSONObject(download(x.api(null), "login", s.userAgent).readText()) } catch (e: JSONException) { null } catch (e: Refused) { throw if (e.code == 404) UserError(UNKNOWN_LOGIN) else e }
        val login = hello?.optJSONObject("user_info") ?: throw UserError(NOT_XTREAM)
        if (login.optInt("auth", 1) == 0) throw UserError("Usuário ou senha incorretos.")
        hello.optJSONObject("server_info")?.str("timezone")?.takeIf { it.isNotEmpty() }?.let { dao.setZone(s.id, it) }
        val until = keepAccount(s.id, login)
        if (login.str("status").equals("Expired", true) || (until != null && until < now()))
            throw UserError("Esta conta venceu" + (until?.let { " em " + java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(it)) } ?: "") + ". Renove com o provedor.")
        login.str("status").let { if (it.isNotEmpty() && !it.equals("Active", true)) throw UserError("O servidor informou que esta conta está inativa ou vencida ($it).") }

        class Part(val kind: Int, val cats: File, val list: File)
        val parts = listOf(Triple(Kind.LIVE, "get_live_categories", "get_live_streams"), Triple(Kind.MOVIE, "get_vod_categories", "get_vod_streams"), Triple(Kind.SERIES, "get_series_categories", "get_series"))
            .map { (k, c, l) -> Part(k, download(x.api(c), "c$k", s.userAgent), download(x.api(l), "l$k", s.userAgent)) }
        db.withTransaction {
            dao.dropItems(s.id); dao.dropEpisodes(s.id)
            var ord = 0
            for (p in parts) {
                val cats = HashMap<String, String>(); val order = HashMap<String, Int>()
                p.cats.bufferedReader().use { r -> Xtream.objects(r) { m -> m["category_id"]?.let { cats[it] = m["category_name"].orEmpty().ifEmpty { "Outros" }; order[it] = order.size } } }
                val buf = ArrayList<Item>()
                p.list.bufferedReader().use { r ->
                    Xtream.objects(r) { m ->
                        val rid = (if (p.kind == Kind.SERIES) m["series_id"] else m["stream_id"]) ?: return@objects
                        val name = m["name"].orEmpty().ifEmpty { "Sem nome" }
                        val c = if (p.kind == Kind.LIVE) CleanTitle(name, null) else Titles.clean(name)
                        val cid = m["category_id"].orEmpty()
                        ord++
                        buf += Item(sourceId = s.id, kind = p.kind, rid = rid, name = name, title = c.title, norm = Titles.norm(c.title), year = c.year ?: m["year"]?.toIntOrNull(),
                            category = cats[cid] ?: "Outros", logo = m["stream_icon"] ?: m["cover"].orEmpty(), ext = m["container_extension"].orEmpty(), epgId = m["epg_channel_id"].orEmpty().lowercase(), epgOwn = m["epg_channel_id"].orEmpty().lowercase(),
                            archive = if (p.kind == Kind.LIVE && m["tv_archive"] == "1") (m["tv_archive_duration"]?.toIntOrNull() ?: 0).coerceIn(1, 30) else 0,
                            rating = m["rating"].orEmpty(), added = (m["added"] ?: m["last_modified"])?.toLongOrNull() ?: 0, ord = (order[cid] ?: 9999) * 200_000 + ord)
                    }
                }
                buf.chunked(500).forEach { dao.addItems(it) }
            }
            if (ord == 0) throw UserError("O login funcionou, mas o servidor não enviou nenhum canal.")
            dao.listDone(s.id, now(), s.epgUrl)
        }
    }

    // ---------- guia ----------
    /** O guia da própria lista. O link que a pessoa pôs vale primeiro e o do provedor completa o que faltar. */
    suspend fun syncGuide(id: Long) = withContext(Dispatchers.IO) {
        val s = dao.source(id) ?: return@withContext
        val urls = (guideUrls(s.epgUrl) + if (s.type == SourceType.XTREAM) listOf(xtream(s).epg) else emptyList()).distinct()
        if (urls.isEmpty()) return@withContext
        // Canais avulsos também podem usar o guia desta lista.
        load(id, urls, s.userAgent) { (dao.epgLinks(id) + dao.customLinks().filter { it.epgId.isEmpty() || !dao.hasGuideElsewhere(it.epgId, id) }).distinctBy { it.id } }
        dao.epgDone(id, now())
    }

    /** Os guias que a pessoa acrescentou, um por cima do outro. Sempre depois dos guias das listas. Um que falhe não impede os outros. */
    suspend fun syncExtras() = withContext(Dispatchers.IO) {
        val taken = HashSet<String>()
        for (g in dao.guides().filter { it.enabled }) {
            val lists = dao.listIds(); val own = -g.id
            try {
                val had = if (g.first) emptySet() else dao.covered(lists, now()).toHashSet()
                val got = load(own, guideUrls(g.url), "") { (lists.flatMap { dao.epgLinks(it) } + dao.customLinks()).distinctBy { it.id }.filter { it.epgId.isEmpty() || it.epgId !in taken && it.epgId !in had } }
                if (g.first && got.isNotEmpty()) got.chunked(400).forEach { dao.dropChannels(lists, it) }
                taken += got; dao.saveGuide(g.copy(at = now(), note = if (got.isEmpty()) "Nenhum canal das suas listas está neste guia" else if (got.size == 1) "1 canal atendido" else "${got.size} canais atendidos"))
            } catch (e: UserError) { dao.saveGuide(g.copy(note = e.message.orEmpty())) } catch (e: org.xmlpull.v1.XmlPullParserException) { dao.saveGuide(g.copy(note = "O arquivo não parece ser um guia XMLTV")) } catch (e: IOException) { dao.saveGuide(g.copy(note = "Não consegui ler o guia")) }
        }
    }
    suspend fun saveGuide(g: Guide): Guide {
        val u = guideUrls(g.url); if (u.isEmpty() || u.any { it.toHttpUrlOrNull() == null }) throw UserError("O link do guia precisa começar com http:// ou https://")
        val done = g.copy(name = g.name.trim().ifEmpty { u[0].toHttpUrlOrNull()!!.host }, url = g.url.trim()); val id = dao.saveGuide(done); return if (g.id == 0L) done.copy(id = id) else done
    }
    /** Os canais voltam para o guia da lista. */
    suspend fun leaveGuide(g: Guide, drop: Boolean) { dao.dropProgrammes(-g.id); if (drop) dao.dropGuide(g.id) else dao.saveGuide(g.copy(enabled = false, note = "")); dao.resetEpg() }

    /** Baixa e guarda os guias de [urls] para os canais de [pick]. Devolve os canais que ganharam programação. */
    private suspend fun load(owner: Long, urls: List<String>, agent: String, pick: suspend () -> List<EpgLink>): Set<String> {
        // Um guia fora do ar não impede os outros.
        var why: UserError? = null
        val files = urls.mapIndexedNotNull { n, u -> try { download(u, "epg$owner-$n", agent) } catch (e: UserError) { why = e; null } }
        if (files.isEmpty()) throw why ?: UserError("Falta o link do guia.")
        val seen = HashSet<String>()
        try {
            val links = pick()
            val known = links.mapTo(HashSet()) { it.epgId }.apply { remove("") }
            val byName = (links.map { Titles.channelKey(it.name) to it } + links.filter { it.epgId.isNotEmpty() }.map { Titles.channelKey(it.epgId) to it }).groupBy({ it.first }, { it.second })
            val idsInGuide = HashSet<String>(); val nameToId = HashMap<String, String>()
            val from = now() - 3 * 3_600_000L; val to = now() + 3 * 86_400_000L
            // 1ª passada: canais do guia, para ligar pelo nome os que vieram sem código.
            for (f in files) Xmltv.open(f.inputStream()).use { Xmltv.parse(it, { cid, n -> idsInGuide += cid.lowercase(); nameToId.putIfAbsent(Titles.channelKey(n), cid.lowercase()) }, {}) }
            val fixes = byName.flatMap { (k, l) -> nameToId[k]?.let { g -> l.filter { it.epgId !in idsInGuide }.map { it.id to g } }.orEmpty() }
            val wanted = known + fixes.map { it.second }
            db.withTransaction {
                dao.dropProgrammes(owner)
                fixes.forEach { (item, g) -> dao.setEpg(item, g) }
                // Canal que o provedor guarda: os dias passados ficam, para poder voltar no tempo.
                val kept = (if (owner > 0) listOf(owner) else dao.listIds()).flatMap { dao.archived(it) }.toHashSet(); val old = now() - KEEP * 86_400_000L
                val batch = Batch<Programme>(1000) { dao.addProgrammes(it) }
                // Há guias que repetem o horário de um canal. Fica só o primeiro programa de cada início.
                val slots = HashSet<Pair<String, Long>>()
                for (f in files) { val mine = HashSet<String>(); Xmltv.open(f.inputStream()).use {
                    Xmltv.parse(it, { _, _ -> }, { p ->
                        val ch = p.channel.lowercase()
                        if (p.stop > (if (ch in kept) old else from) && p.start < to && ch in wanted && ch !in seen && slots.add(ch to p.start)) {
                            mine += ch
                            batch.add(Programme(sourceId = owner, ch = ch, start = p.start, stop = p.stop, title = p.title, desc = p.desc.take(600), genre = p.genre, icon = p.icon))
                        }
                    })
                }; seen += mine }
                batch.flush()
            }
        } finally { files.forEach { it.delete() } }
        return seen
    }

    // ---------- voltar no tempo ----------
    /** O que o canal já passou e o provedor ainda guarda, do mais novo para o mais antigo. */
    suspend fun past(c: Item): List<Programme> = withContext(Dispatchers.IO) {
        if (c.archive == 0) return@withContext emptyList()
        val until = now(); val from = until - minOf(c.archive, KEEP) * 86_400_000L
        val mine = if (c.epgId.isEmpty()) emptyList() else (listOf(c.sourceId) + dao.enabledIds()).distinct().firstNotNullOfOrNull { s -> dao.between(s, c.epgId, from - shift(), until - shift()).ifEmpty { null } }.orEmpty().map { it.shifted() }
        // O guia comum às vezes só traz de hoje em diante; o próprio servidor costuma ter a grade do que guarda.
        val l = if (mine.count { it.stop < until } >= 6) mine else try { table(c).filter { it.stop > from && it.start < until }.ifEmpty { mine } } catch (_: IOException) { mine } catch (_: JSONException) { mine } catch (_: UserError) { mine }
        l.distinctBy { it.start }.sortedByDescending { it.start }
    }
    private suspend fun table(c: Item): List<Programme> { val s = dao.source(c.sourceId) ?: return emptyList(); if (s.type != SourceType.XTREAM) return emptyList()
        fun plain(t: String) = try { String(android.util.Base64.decode(t, android.util.Base64.DEFAULT)).trim() } catch (e: IllegalArgumentException) { t }
        return JSONObject(text(xtream(s).api("get_simple_data_table", "stream_id" to c.rid))).optJSONArray("epg_listings").objects().mapNotNull { o ->
            val a = o.str("start_timestamp").toLongOrNull() ?: return@mapNotNull null; val b = o.str("stop_timestamp").toLongOrNull() ?: return@mapNotNull null
            Programme(sourceId = c.sourceId, ch = c.epgId, start = a * 1000, stop = b * 1000, title = plain(o.str("title")).ifEmpty { "Sem nome" }, desc = plain(o.str("description")).take(600)) } }
    /** Endereços do que passou entre [start] e [stop]. O minuto é a menor medida que os servidores aceitam. */
    suspend fun replay(c: Item, start: Long, stop: Long): List<String> {
        val s = dao.source(c.sourceId) ?: return emptyList(); val zone = if (s.zone.isEmpty()) java.util.TimeZone.getDefault() else java.util.TimeZone.getTimeZone(s.zone)
        return if (s.type == SourceType.XTREAM) xtream(s).replay(c.rid, Catchup.stamp(start, "Y-m-d:H-M", zone), Catchup.minutes(start, stop)) else Catchup.urls(c.catchup, c.url, start, stop, now(), zone)
    }

    private fun shift() = epgShift * 3_600_000L
    private fun Programme.shifted() = shift().let { if (it == 0L) this else copy(start = start + it, stop = stop + it) }
    suspend fun guide(ch: Item, n: Int = 10): List<Programme> = if (ch.epgId.isEmpty()) emptyList() else
        // Pede o dobro porque guias gravados por versões antigas podem ter horários repetidos, e a tela exige um início por programa.
        dao.guide(ch.sourceId, ch.epgId, now() - shift(), n * 2).ifEmpty {
            dao.guideAny(dao.enabledIds(), ch.epgId, now() - shift(), n * 2).let { l -> l.filter { it.sourceId == l.first().sourceId } }
        }.distinctBy { it.start }.take(n).map { it.shifted() }

    suspend fun onAir(source: List<Long>, n: Int): List<Pair<Item, Programme>> {
        val ps = dao.onAir(source, now() - shift(), n * 3).map { it.shifted() }
        val chs = dao.channelsByEpg(source, ps.map { it.ch }.distinct()).groupBy { it.epgId }
        return ps.distinctBy { it.ch }.mapNotNull { p -> chs[p.ch]?.first()?.let { it to p } }.take(n)
    }

    // ---------- destaques ----------
    /** jogos encerrados desde ontem, da última busca de destaques */
    var results: List<Game> = emptyList(); private set
    suspend fun scores(g: List<Game>): List<Game> { val (a, b) = g.partition { it.path == Agenda.PATH }; return espn.scores(b) + if (a.isEmpty()) emptyList() else agenda.scores(a) }
    suspend fun match(g: Game) = if (g.path == Agenda.PATH) agenda.match(g) else espn.match(g)
    suspend fun standing(g: Game) = if (g.path == Agenda.PATH) null else espn.standing(g.path, g.league)

    /** Canais da lista que transmitem um jogo, pelas emissoras que a agenda informa. */
    private suspend fun showing(source: List<Long>, games: List<Game>, /** recebe os canais numerados dos serviços, quando a lista não diz qual é o do jogo */ slots: MutableMap<String, List<Item>>): Map<String, List<Item>> {
        val words = games.flatMap { it.tv }.distinct().flatMap(Agenda::pieces).distinct()
        val mine = words.flatMap { dao.channelsWith(source, it) }.distinctBy { it.id }.filter { !Highlights.isAdult(it.category) }; val named = dao.channelsTitled(source).filter { !Highlights.isAdult(it.category) }
        games.forEach { slots[it.key] = Agenda.slots(it.tv, mine) }
        return games.associate { g -> g.key to (listOfNotNull(Agenda.titled(g, named)) + Agenda.channels(g.tv, mine)).distinctBy { it.id } }
    }

    /** O jogo aberto sem emissora: pergunta de novo, porque a agenda pode ter falhado antes ou ainda não ter sido consultada. */
    suspend fun aired(source: List<Long>, h: Highlight): Highlight = withContext(Dispatchers.IO) {
        val old = h.game; if (old == null || !old.pair || old.over || old.tv.isNotEmpty()) return@withContext h
        val g = agenda.withTv(listOf(if (old.path == Agenda.PATH || old.ref.isNotEmpty()) old else Agenda.merge(listOf(old), agenda.day(old.start)).first())).first()
        if (g.tv.isEmpty()) return@withContext h.copy(game = g)
        val slots = HashMap<String, List<Item>>(); val on = showing(source, listOf(g), slots)[g.key].orEmpty(); val sure = h.channel ?: on.firstOrNull()
        h.copy(game = g, channel = sure, maybe = on, slots = if (sure == null) slots[g.key].orEmpty() else emptyList())
    }

    /** As emissoras dos jogos dos próximos dias: uma pergunta por dia, e o que a fonte não informa fica como estava. */
    suspend fun airs(source: List<Long>, l: List<Highlight>): List<Highlight> = withContext(Dispatchers.IO) {
        val open = l.filter { h -> h.game?.let { it.pair && !it.over && it.tv.isEmpty() && it.start > now() } == true }; val done = HashMap<String, Game>()
        open.map { it.game!! }.distinctBy { it.key }.groupBy { dayOf(it.start) }.values.forEach { d -> val all = agenda.day(d[0].start); if (all.isNotEmpty()) agenda.withTv(Agenda.merge(d, all).take(d.size)).forEach { if (it.tv.isNotEmpty()) done[it.key] = it } }
        if (done.isEmpty()) return@withContext l
        val slots = HashMap<String, List<Item>>(); val on = showing(source, done.values.toList(), slots)
        l.map { h -> val g = done[h.game?.key] ?: return@map h; val sure = h.channel ?: on[g.key]?.firstOrNull(); h.copy(game = g, channel = sure, maybe = on[g.key].orEmpty(), slots = if (sure == null) slots[g.key].orEmpty() else emptyList()) }
    }

    /** Os jogos de um dia, das duas fontes juntas, com o canal de cada um. [known]: o que a ESPN já trouxe. */
    suspend fun day(source: List<Long>, at: Long, known: List<Highlight>, /** ordena e corta: só para os escolhidos se pergunta o canal */ pick: (List<Game>) -> List<Game>): List<Highlight> = withContext(Dispatchers.IO) {
        val mine = known.mapNotNull { h -> h.game?.takeIf { sameDay(it.start, at) } } + results.filter { sameDay(it.start, at) }
        val l = agenda.withTv(pick(Agenda.merge(mine.distinctBy { it.key }, agenda.day(at).ifEmpty { espn.spare(at) }.filter { sameDay(it.start, at) })))
        val slots = HashMap<String, List<Item>>(); val on = showing(source, l, slots); val usual = usual(source, l.filter { it.tv.isEmpty() }.map { it.league })
        // O guia da própria lista também prova onde o jogo passa, mesmo quando a emissora informada é outra.
        val open = l.filter { g -> !g.over && known.none { it.game?.key == g.key && it.channel != null } }; val hour = 3_600_000L
        val ps = if (open.isEmpty()) emptyList() else dao.starting(source, open.minOf { it.start } - hour - shift(), open.maxOf { it.start } + hour - shift()).map { it.shifted() }
        val shown = withContext(Dispatchers.Default) { open.mapNotNull { g -> Highlights.matchGame(g, ps)?.let { g.key to it.ch } }.toMap() }
        val chs = shown.values.distinct().chunked(500).flatMap { dao.channelsByEpg(source, it) }.filter { !Highlights.isAdult(it.category) }.groupBy { it.epgId }
        l.map { g -> val old = known.firstOrNull { it.game?.key == g.key }; val sure = old?.channel ?: chs[shown[g.key]]?.firstOrNull() ?: on[g.key]?.firstOrNull()
            Highlight(old?.key ?: "g${g.league}${g.id}", Topic.SPORT, g.title, g.league, g.start, old?.stop ?: (g.start + 2 * 3_600_000L), listOfNotNull(g.homeLogo, g.awayLogo), sure, on[g.key].orEmpty().ifEmpty { if (g.tv.isEmpty()) usual[g.league].orEmpty() else emptyList() }, g, slots = if (sure == null) slots[g.key].orEmpty() else emptyList()) }
    }
    private fun dayOf(t: Long): Int { val c = java.util.Calendar.getInstance(); c.timeInMillis = t; return c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR) }
    private fun sameDay(a: Long, b: Long) = dayOf(a) == dayOf(b)
    suspend fun highlights(source: List<Long>): List<Highlight> = withContext(Dispatchers.IO) {
        val t = now()
        val ps = dao.starting(source, t - 4 * 3_600_000L - shift(), t + 3 * 86_400_000L - shift()).distinctBy { Triple(it.sourceId, it.ch, it.start) }.map { it.shifted() }
        // Primeiro o que já se sabe da agenda: a tela não espera a internet.
        val week = espn.week(t); results = week.filter { it.over }
        // As emissoras de verdade dos jogos de hoje e de amanhã; sem resposta em alguns segundos, segue sem elas.
        val coming = week.filter { !it.over && it.start > t - 5 * 3_600_000L }; val near = coming.filter { it.pair && it.start < t + 36 * 3_600_000L }
        val told = if (near.isEmpty()) emptyList() else kotlinx.coroutines.withTimeoutOrNull(9_000) { agenda.withTv(Agenda.merge(near, (if (near.any { !sameDay(it.start, t) && it.start < t }) agenda.day(t - 86_400_000L) else emptyList()) + agenda.day(t) + agenda.day(t + 86_400_000L)).take(near.size)) }.orEmpty()
        val tvs = told.filter { it.tv.isNotEmpty() }.associateBy { it.key }; val slots = HashMap<String, List<Item>>(); val on = showing(source, near.map { tvs[it.key] ?: it }, slots)
        val games = coming.map { g -> tvs[g.key] ?: g }.map { g -> g to Highlights.matchGame(g, ps) }
        val news = ps.filter { it.stop > t && it.start < t + 86_400_000L && Highlights.isNews(it.title) }
            .distinctBy { Titles.norm(it.title) to it.start / (30 * Highlights.MIN) }.distinctBy { Titles.norm(it.title) }.take(12)
        val chs = (games.mapNotNull { it.second?.ch } + news.map { it.ch }).distinct().chunked(500).flatMap { dao.channelsByEpg(source, it) }.groupBy { it.epgId }
        // Sem prova no guia, oferecemos os canais da própria lista que costumam passar a liga.
        val usual = usual(source, games.filter { it.second == null }.map { it.first.league })
        val sport = games.map { (g, p) -> Highlight("g${g.league}${g.id}", Topic.SPORT, g.title, g.league, g.start, p?.stop ?: (g.start + 2 * 3_600_000L),
            listOfNotNull(g.homeLogo, g.awayLogo), p?.let { chs[it.ch]?.first() } ?: on[g.key]?.firstOrNull(), if (p != null) emptyList() else on[g.key].orEmpty().ifEmpty { if (g.tv.isEmpty()) usual[g.league].orEmpty() else emptyList() }, g).let { h -> if (h.channel == null) h.copy(slots = slots[g.key].orEmpty()) else h } }
        val journals = news.mapNotNull { p -> chs[p.ch]?.first()?.let { c -> Highlight("n${p.ch}${p.start}", Topic.NEWS, p.title, "Jornal", p.start, p.stop, listOf(p.icon).filter { it.isNotEmpty() }, c) } }
        (sport + journals + shows(source, ps, t)).distinctBy { it.key }.sortedBy { it.start }
    }

    private suspend fun usual(source: List<Long>, leagues: List<String>) = leagues.distinct().associateWith { lg -> Highlights.usualChannels(lg, Highlights.brands(lg).flatMap { dao.channelsWith(source, it.replace(" ", "")) }.distinctBy { it.id }) }
    /** Grandes eventos dos próximos meses: corridas, lutas, torneios e finais. */
    suspend fun ahead(source: List<Long>): List<Highlight> = withContext(Dispatchers.IO) {
        val l = espn.ahead(now()); val u = usual(source, l.map { it.league })
        l.map { g -> Highlight("g${g.league}${g.id}", Topic.SPORT, g.title, g.league, g.start, g.start + 2 * 3_600_000L, listOfNotNull(g.homeLogo, g.awayLogo), null, u[g.league].orEmpty(), g) }
    }

    /** Corridas e programas de automobilismo que passam nos canais da pessoa nos próximos dias. */
    suspend fun motorShows(source: List<Long>): List<Highlight> = withContext(Dispatchers.IO) {
        val t = now(); val ps = dao.motorish(source, t - shift(), t + 7 * 86_400_000L - shift()).map { it.shifted() }.mapNotNull { p -> Motorsport.kind(p.title)?.let { p to it } }
        val chs = ps.map { it.first.ch }.distinct().chunked(500).flatMap { dao.channelsByEpg(source, it) }.filter { !Highlights.isAdult(it.category) }.groupBy { it.epgId }
        ps.mapNotNull { (p, k) -> chs[p.ch]?.first()?.let { c -> Highlight("mt${c.id}${p.start}", Topic.SHOW, p.title, k, p.start, p.stop, listOfNotNull(p.icon.ifEmpty { null }), c) } }
            .distinctBy { Titles.norm(it.title) to it.start }.groupBy { Titles.norm(it.title) }.values.flatMap { it.take(3) }.sortedBy { it.start }.take(60)
    }
    suspend fun beats(paths: Set<String>, t: Long) = racing.beats(paths, t)
    fun motorSeasons(): kotlinx.coroutines.flow.Flow<Season> = racing.seasons(now())
    /** A corrida como destaque: com o canal do guia, se ele já mostra, ou os que costumam passar. */
    suspend fun motorEvents(source: List<Long>, l: List<Race>, shows: List<Highlight>): List<Highlight> = withContext(Dispatchers.IO) {
        val u = usual(source, l.map { it.series }.distinct())
        l.map { r -> val c = shows.firstOrNull { it.label == r.series && it.start in r.start - 90 * Highlights.MIN..r.start + 20 * Highlights.MIN && it.stop > r.start }?.channel
            Highlight("mr${r.id}", Topic.SPORT, "${r.series}: ${r.name}", r.series, r.start, r.start + 2 * 3_600_000L, listOfNotNull(r.flag), c, u[r.series].orEmpty(), Game(r.id, r.series, "${r.series}: ${r.name}", "", listOf(r.series), emptyList(), r.start, null, null, r.live, over = r.over, place = r.place, stage = "Corrida", badge = r.flag)) }
    }

    /** Filmes que passam nos canais: o programa dura como um filme e o título existe no catálogo da pessoa. Documentários vêm pelo gênero ou pelo texto do guia. */
    private suspend fun shows(source: List<Long>, ps: List<Programme>, t: Long): List<Highlight> {
        val soon = ps.filter { it.stop > t + 20 * Highlights.MIN && it.start < t + 30 * 3_600_000L }
        val docs = soon.filter { "documentario" in Titles.norm("${it.genre} ${it.title}") && !Titles.norm(it.title).matches(Regex("documentarios?( especial| tv.*| da .*| do canal.*)?")) }.distinctBy { Titles.norm(it.title) }.take(8)
        val long = soon.filter { it.stop - it.start in 75 * Highlights.MIN..240 * Highlights.MIN && !Highlights.isNews(it.title) }.distinctBy { Titles.norm(it.title) }
        val have = long.map { Titles.norm(it.title) }.filter { it.length > 3 }.chunked(500).flatMap { dao.byNorm(source, Kind.MOVIE, it) }.groupBy { it.norm }
        val films = long.mapNotNull { p -> have[Titles.norm(p.title)]?.firstOrNull()?.let { p to it } }.sortedByDescending { it.second.rating.toDoubleOrNull() ?: 0.0 }.take(12)
        val chs = (docs.map { it.ch } + films.map { it.first.ch }).distinct().chunked(500).flatMap { dao.channelsByEpg(source, it) }.groupBy { it.epgId }
        fun of(p: Programme, label: String, film: Item?) = chs[p.ch]?.first()?.let { c -> Highlight("s${p.ch}${p.start}", Topic.SHOW, p.title, label, p.start, p.stop, listOf(p.icon).filter { it.isNotEmpty() }, c, film = film) }
        return films.mapNotNull { (p, i) -> of(p, "Filme", i) } + docs.mapNotNull { of(it, "Documentário", null) }
    }

    /** Os melhores programas de uma categoria nas próximas 24 horas, tirados do guia da própria lista. [known]: destaques já confirmados, que entram na frente. */
    suspend fun categoryHighlights(source: List<Long>, category: String, known: List<Highlight>): List<Highlight> = withContext(Dispatchers.IO) {
        val chs = dao.byCategory(source, Kind.LIVE, category, 400).filter { it.epgId.isNotEmpty() }.distinctBy { it.epgId }.associateBy { it.epgId }
        val t = now(); val sure = known.filter { it.channel?.category == category && it.stop > t && it.start < t + 86_400_000L }
        val ps = chs.keys.chunked(500).flatMap { dao.airingOn(source, it, t - shift(), t + 86_400_000L - shift()) }.map { it.shifted() }.filter { it.stop > t + 10 * Highlights.MIN }.distinctBy { it.ch to it.start }
        val long = ps.filter { it.stop - it.start >= 75 * Highlights.MIN }.map { Titles.norm(it.title) }.filter { it.length > 3 }.distinct()
        val films = long.chunked(500).flatMap { dao.byNorm(source, Kind.MOVIE, it) }.groupBy { it.norm }
        val times = ps.groupingBy { it.ch to it.title }.eachCount()
        val names = sure.map { Titles.norm(it.title) }.toSet()
        val best = ps.filter { Titles.norm(it.title) !in names && sure.none { h -> h.channel?.epgId == it.ch && h.start < it.stop && it.start < h.stop } }.map { p ->
            val f = if (p.stop - p.start in 75 * Highlights.MIN..240 * Highlights.MIN) films[Titles.norm(p.title)]?.firstOrNull() else null
            Triple(p, f, Highlights.score(p, t, f?.let { it.rating.toDoubleOrNull() ?: 0.0 }, times[p.ch to p.title] ?: 1))
        }.filter { it.third >= 2 }.sortedByDescending { it.third }.distinctBy { Titles.norm(it.first.title) }
            // No máximo dois por canal, para a fileira mostrar a categoria e não uma emissora só.
            .groupBy { it.first.ch }.values.flatMap { it.take(2) }.sortedByDescending { it.third }.take(14)
        (sure + best.map { (p, f, _) -> Highlight("c${p.ch}${p.start}", Topic.SHOW, p.title, if (f != null) "Filme" else p.genre.ifEmpty { chs.getValue(p.ch).name }, p.start, p.stop, listOf(p.icon).filter { it.isNotEmpty() }, chs.getValue(p.ch), film = f) })
            .distinctBy { it.key }.sortedBy { it.start }
    }

    /** O programa que está passando, quando ele também existe em Filmes ou Séries da lista. */
    suspend fun twinOf(source: List<Long>, p: Programme): Item? {
        if (Highlights.isNews(p.title)) return null
        val long = p.stop - p.start >= 75 * Highlights.MIN
        val names = listOf(p.title, Titles.episode(p.title)?.show.orEmpty(), p.title.substringBefore(" - "), Titles.clean(p.title).title).map { Titles.norm(it) }.filter { it.length > 3 }.distinct()
        if (names.isEmpty()) return null
        val l = dao.byNorm(source, if (long) Kind.MOVIE else Kind.SERIES, names).filter { !Highlights.isAdult(it.category) }
        return names.firstNotNullOfOrNull { n -> l.firstOrNull { it.norm == n } }
    }

    // ---------- busca ----------
    private suspend fun titles(source: List<Long>, kind: Int, a: Find.Ask): List<Item> {
        // "1917" e "2012" são nomes de filmes: o texto inteiro sempre é tentado antes de virar ano.
        val exact = dao.search(source, kind, a.norm, 60); val words = a.core.split(' ').filter { it.isNotEmpty() }
        val l = exact.ifEmpty { val w = words.maxByOrNull { it.length }?.takeIf { it.length >= 2 } ?: return emptyList()
            dao.loose(source, kind, w, 400).filter { i -> words.all { it in i.norm } }.ifEmpty { if (w.length < 4) emptyList() else dao.loose(source, kind, w.take(3), 1_500).filter { i -> words.all { w -> w.length < 4 && w in i.norm || Find.close(w, i.norm) } } } }
        return l.filter { a.year == null || it.year == null || it.year == a.year || "${a.year}" in it.norm }
            .sortedWith(compareBy({ if (it.norm == a.norm) 0 else if (it.norm.startsWith(a.norm)) 1 else 2 }, { -(it.rating.toDoubleOrNull() ?: 0.0) })).distinctBy { if (kind == Kind.LIVE) it.id else it.norm to it.year }.take(if (kind == Kind.LIVE) 30 else 18)
    }
    /** Resposta imediata, só com o que está na TV. */
    /** Canais pelo nome, em qualquer ordem, junto ou separado, e depois os que estão passando isso agora. */
    suspend fun findChannels(source: List<Long>, q: String): List<Item> = withContext(Dispatchers.IO) {
        val norm = Titles.norm(q); val whole = norm.replace(" ", ""); if (whole.length < 2) return@withContext emptyList()
        val words = norm.split(' ').filter { it.isNotEmpty() }
        val named = (dao.channelsWith(source, whole) + dao.channelsWith(source, words.maxBy { it.length }).filter { c -> val n = c.norm.replace(" ", ""); words.all { it in n } }).distinctBy { it.id }.sortedBy { if (it.norm.replace(" ", "").startsWith(whole)) 0 else 1 }
        val t = now(); val air = if (norm.length < 3) emptyList() else dao.programmesLike(source, "%" + norm.replace(Regex("[aeiouc ]"), "_") + "%", t - shift(), t + 1 - shift()).map { it.shifted() }.filter { it.start <= t && it.stop > t && norm in Titles.norm(it.title) }.map { it.ch }.distinct().chunked(500).flatMap { dao.channelsByEpg(source, it) }
        (named + air).distinctBy { it.id }.filter { !Highlights.isAdult(it.category) }.take(200)
    }
    suspend fun find(source: List<Long>, q: String): List<Hit> = withContext(Dispatchers.IO) {
        val a = Find.ask(q); if (a.norm.length < 2) return@withContext emptyList()
        fun on(k: Int) = a.kind == null || a.kind == k
        val out = ArrayList<Hit>(); val names = listOf("Canais", "Filmes", "Séries"); val order = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES)
        order.forEachIndexed { n, k -> if (on(k)) out += Hit(names[n], if (a.kind != null && a.core.isEmpty()) emptyList() else titles(source, k, if (a.kind == null) a else Find.Ask(a.core, a.core, a.year, a.kind)), named = true) }
        if (a.core.length >= 3) {
            // O guia guarda os nomes com acento: a comparação final é feita sem eles.
            if (on(Kind.LIVE)) { val t = now()
                val ps = dao.programmesLike(source, "%" + a.core.replace(Regex("[aeiouc ]"), "_") + "%", t - shift(), t + 86_400_000L - shift()).map { it.shifted() }.filter { a.core in Titles.norm(it.title) }.distinctBy { it.ch to it.start }
                val chs = ps.map { it.ch }.distinct().chunked(500).flatMap { dao.channelsByEpg(source, it) }.groupBy { it.epgId }
                out.add(minOf(1, out.size), Hit("Passando na TV", emptyList(), ps.mapNotNull { p -> chs[p.ch]?.first()?.let { it to p } }.distinctBy { it.first.id }.take(16))) }
            val asked = genresIn(a.core)
            for ((k, label) in listOf(Kind.MOVIE to "Filmes", Kind.SERIES to "Séries")) if (on(k)) {
                val cats = dao.categories(source, k).map { it.category }; val g = genres(cats).filter { it.name in asked }.take(2)
                for (x in g) out += Hit("$label: ${x.name}" + (a.year?.let { " de $it" } ?: ""), x.cats.flatMap { mixed(source, k, it, if (a.year == null) 24 else 400, a.norm.hashCode()) }.filter { a.year == null || it.year == a.year }.distinctBy { it.norm }.take(18))
                if (g.isEmpty()) for (c in cats.filter { a.core in Titles.norm(it) }.take(2)) out += Hit("$label: $c", mixed(source, k, c, 18, a.norm.hashCode()))
            }
        }
        if (a.year != null && a.core.isEmpty()) for ((k, label) in listOf(Kind.MOVIE to "Filmes", Kind.SERIES to "Séries")) if (on(k)) out += Hit("$label de ${a.year}", dao.byYear(source, k, a.year, 60).distinctBy { it.norm }.take(24))
        out.filter { it.items.isNotEmpty() || it.air.isNotEmpty() }
    }
    /** Filmes e séries da lista com uma pessoa: ator, atriz ou direção. */
    suspend fun people(source: List<Long>, q: String): List<Hit> = withContext(Dispatchers.IO) {
        val a = Find.ask(q); if (a.core.length < 4 || a.year != null) return@withContext emptyList()
        // Só o sobrenome: completa com quem está nos títulos populares. Assim basta uma consulta à base de pessoas.
        val name = extras.faces(a.core).firstOrNull() ?: a.core
        extras.person(name).filter { it.titles.size >= 3 }.map { w -> Hit("Filmes e séries de ${w.person}", (mine(w.titles.take(250), source, Kind.MOVIE, false) + mine(w.titles.take(250), source, Kind.SERIES, false)).distinctBy { it.kind to it.norm }.take(24)) }.filter { it.items.isNotEmpty() }
    }

    /** Tudo o que a lista tem com [name], do elenco de [from]. Entre pessoas de mesmo nome, vale a que fez [from]. */
    suspend fun starring(source: List<Long>, name: String, from: Item, /** pergunta à lista o ano que falta */ ask: Boolean): List<Item> = withContext(Dispatchers.IO) {
        val all = extras.person(name); val w = all.firstOrNull { x -> x.titles.any { t -> from.norm in (t.names + t.title).map(Titles::norm) } } ?: all.firstOrNull { Titles.norm(it.person) == Titles.norm(name) }
        val t = w?.titles.orEmpty().take(400)
        (listOf(from) + mine(t, source, Kind.MOVIE, ask) + mine(t, source, Kind.SERIES, ask)).distinctBy { it.kind to it.norm }
    }

    // ---------- filmes e séries ----------
    /** Lançamentos do ano que a pessoa tem na lista. */
    suspend fun releases(source: List<Long>, kind: Int): List<Item> = withContext(Dispatchers.IO) {
        val y = java.util.Calendar.getInstance().apply { timeInMillis = now() }.get(java.util.Calendar.YEAR)
        (mine(extras.popular(kind, now()).filter { it.year == y } + extras.releases(kind, now()), source, kind) + dao.byYear(source, kind, y, 60)).distinctBy { it.norm }.take(30)
    }
    suspend fun standings() = espn.standings()
    private val years = java.util.concurrent.ConcurrentHashMap<Long, Int>()
    /** O que está em alta no mundo E existe na lista da pessoa. */
    suspend fun trending(source: List<Long>, kind: Int, span: String = "week"): List<Item> = withContext(Dispatchers.IO) {
        mine(if (tmdb.enabled) tmdb.trending(kind, span) else extras.popular(kind, now()), source, kind).filter { !Highlights.isAdult(it.category) }
    }
    /** Títulos parecidos que a pessoa tem na lista. Completa com a mesma categoria. */
    suspend fun similar(i: Item, m: Meta, source: List<Long>): List<Item> = withContext(Dispatchers.IO) {
        val trends = extras.like(m.tags, i.kind)
        (mine(trends, source, i.kind) + mixed(source, i.kind, i.category, 40, i.id.toInt())).filter { it.id != i.id && it.norm != i.norm }.distinctBy { it.norm }.take(20)
    }
    /** Cruza uma relação de títulos com as listas da pessoa. */
    private suspend fun mine(trends: List<Trend>, source: List<Long>, kind: Int, /** sem o ano na lista, confere na ficha */ ask: Boolean = true): List<Item> {
        val have = trends.flatMap { t -> (listOf(t.title, t.original) + t.names).map { Titles.norm(it) } }.filter { it.isNotEmpty() }.distinct().chunked(500).flatMap { dao.byNorm(source, kind, it) }.groupBy { it.norm }
        fun near(y: Int?, t: Trend) = y != null && t.year != null && kotlin.math.abs(y - t.year) <= 1
        val few = kotlinx.coroutines.sync.Semaphore(4)
        return coroutineScope { trends.map { t -> async {
            val l = (t.names + t.title + t.original).flatMap { have[Titles.norm(it)].orEmpty() }.distinctBy { it.id }
            // Muitas listas não dizem o ano: pergunta à ficha, para "Duna" de 2021 não virar o de 1984.
            l.firstOrNull { near(it.year, t) } ?: l.filter { it.year == null || t.year == null }.take(4).firstOrNull { i ->
                val y = years[i.id] ?: if (!ask) null else few.withPermit { kotlinx.coroutines.withTimeoutOrNull(5_000) { runCatching { listMeta(i).year.take(4).toIntOrNull() }.getOrNull() } }?.also { years[i.id] = it }
                y == null || t.year == null || near(y, t)
            }
        } }.awaitAll() }.filterNotNull().distinctBy { it.id }
    }

    suspend fun meta(i: Item): Meta = withContext(Dispatchers.IO) { listMeta(i).let { if (i.kind == Kind.SERIES && (it.imdb.isEmpty() || it.cast.none { p -> p.photo != null })) extras.series(it, it.year.toIntOrNull() ?: i.year) else it } }
    /** Fotos que faltam no elenco, poucas de cada vez: a base pública tem limite de pedidos. */
    suspend fun faces(l: List<Person>): List<Person> = withContext(Dispatchers.IO) { val few = kotlinx.coroutines.sync.Semaphore(3); kotlinx.coroutines.coroutineScope { l.mapIndexed { i, p -> async { if (i >= 15) p else few.withPermit { extras.face(p) } } }.awaitAll() } }
    /** Completa a ficha com nome desenhado, trailers e mais imagens. */
    suspend fun art(i: Item, m: Meta): Meta = withContext(Dispatchers.IO) { extras.art(if (m.year.isEmpty() && i.year != null) m.copy(year = "${i.year}") else m, i.kind) }
    /** Uma amostra da categoria em ordem embaralhada; a mesma [seed] devolve sempre a mesma ordem. */
    suspend fun mixed(source: List<Long>, kind: Int, cat: String, n: Int, seed: Int): List<Item> {
        val ids = dao.idsOf(source, kind, cat).shuffled(kotlin.random.Random(seed + cat.hashCode())).take(n); val at = ids.withIndex().associate { it.value to it.index }
        return dao.byIds(ids).sortedBy { at[it.id] }
    }
    suspend fun skips(m: Meta, season: Int, episode: Int) = withContext(Dispatchers.IO) { extras.skips(m, season, episode) }
    private suspend fun listMeta(i: Item): Meta = withContext(Dispatchers.IO) {
        val own by lazy { Meta(i.title, year = i.year?.toString().orEmpty(), rating = i.rating.toDoubleOrNull() ?: 0.0, poster = i.logo.ifEmpty { null }) }
        try { if (tmdb.enabled) tmdb.find(i.kind, i.title, i.year)?.let { return@withContext it } } catch (_: IOException) { } catch (_: JSONException) { } catch (_: UserError) { }
        val s = dao.source(i.sourceId) ?: return@withContext own
        if (s.type != SourceType.XTREAM) return@withContext own
        try {
            val x = xtream(s)
            val m = x.meta(text(if (i.kind == Kind.SERIES) x.api("get_series_info", "series_id" to i.rid) else x.api("get_vod_info", "vod_id" to i.rid)), i.title)
            m.copy(year = m.year.ifEmpty { own.year }, rating = m.rating.takeIf { it > 0 } ?: own.rating, poster = m.poster ?: own.poster)
        } catch (_: IOException) { own } catch (_: JSONException) { own }
    }

    suspend fun episodes(i: Item): List<Episode> = withContext(Dispatchers.IO) {
        val s = dao.source(i.sourceId) ?: return@withContext emptyList()
        if (s.type != SourceType.XTREAM) return@withContext dao.episodes(i.sourceId, i.rid)
        val x = xtream(s)
        try { x.episodes(text(x.api("get_series_info", "series_id" to i.rid)), i.sourceId, i.rid) } catch (e: JSONException) { emptyList() }
    }

    /** Endereços para tentar, em ordem. A senha só entra aqui, na hora de tocar. */
    suspend fun urls(i: Item): List<String> {
        val s = dao.source(i.sourceId) ?: return emptyList()
        if (s.type != SourceType.XTREAM) return listOf(i.url)
        val x = xtream(s)
        return if (i.kind == Kind.LIVE) listOf(x.live(i.rid, "ts"), x.live(i.rid, "m3u8")) else listOf(x.movie(i.rid, i.ext))
    }

    /** O endereço do arquivo de um título baixado, montado só na hora. Nulo se a lista foi apagada. */
    suspend fun fileUrl(d: tv.sintonia.app.Saved): String? {
        val s = dao.source(d.sourceId) ?: return null
        if (s.type != SourceType.XTREAM) return d.ref
        val x = xtream(s); return if (d.kind == Kind.MOVIE) x.movie(d.ref, d.ext) else x.episode(d.ref, d.ext)
    }

    suspend fun continueWatching(source: List<Long>): List<Resume> = dao.progress(source).distinctBy { Triple(it.sourceId, it.kind, it.rid) }
        .mapNotNull { p -> dao.item(p.sourceId, p.kind, p.rid)?.takeIf { !Highlights.discreet(it) }?.let { Resume(it, p) } }.take(20)

    /** [next]: episódio que passa a ser o "continuar" quando este termina. */
    suspend fun saveProgress(p: Progress, next: Progress? = null) {
        if (dao.item(p.sourceId, p.kind, p.rid)?.let(Highlights::discreet) == true) return
        if (finished(p)) {
            dao.clearProgress(p.sourceId, p.mediaId)
            dao.finish(Done(p.sourceId, p.kind, p.rid, p.season, p.number, p.at))
            // Enquanto os créditos passam isto roda várias vezes: não pode zerar um próximo já começado.
            if (next != null) dao.saveProgress(dao.progressOf(next.sourceId, next.kind, next.rid).firstOrNull { it.mediaId == next.mediaId }?.copy(at = p.at) ?: next.copy(position = 1, duration = 0, at = p.at))
            else if (p.kind == Kind.SERIES) dao.finish(Done(p.sourceId, p.kind, p.rid, 0, 0, p.at))
        } else if (p.position > 5_000) dao.saveProgress(p)
    }
    /** Marca ou desmarca à mão. */
    suspend fun mark(i: Item, season: Int, number: Int, on: Boolean, at: Long = System.currentTimeMillis()) {
        if (on) { dao.finish(Done(i.sourceId, i.kind, i.rid, season, number, at)); dao.clearProgress(i.sourceId, if (i.kind == Kind.SERIES) "e:${i.rid}:$season:$number" else "m:${i.rid}") }
        else dao.unfinish(i.sourceId, i.kind, i.rid, season, number)
    }
    /** A série fica "assistida" só com todos os episódios vistos; um episódio novo tira a marca. */
    suspend fun checkSeries(i: Item, eps: List<Episode>) {
        if (eps.isEmpty()) return
        val done = dao.doneOf(i.sourceId, i.kind, i.rid).mapTo(HashSet()) { it.season to it.number }
        val all = eps.filter { it.season > 0 }.ifEmpty { eps }.all { (it.season to it.number) in done }
        if (all != ((0 to 0) in done)) mark(i, 0, 0, all)
    }
    suspend fun seen(source: List<Long>, kind: Int? = null): List<Pair<Item, Seen>> = dao.seen(source).filter { kind == null || it.kind == kind }.mapNotNull { h -> dao.item(h.sourceId, h.kind, h.rid)?.takeIf { !Highlights.discreet(it) }?.let { it to h } }
    /** Resumo, foto e nota de cada episódio. Vazio sem a chave do TMDB. */
    suspend fun season(m: Meta, n: Int): List<EpInfo> = withContext(Dispatchers.IO) { (if (m.id == 0 || !tmdb.enabled) emptyList() else try { tmdb.season(m.id, n) } catch (_: IOException) { emptyList() } catch (_: JSONException) { emptyList() } catch (_: UserError) { emptyList() }).ifEmpty { m.videos[n].orEmpty() } }

    // ---------- de quem é o problema ----------
    suspend fun probe(s: Source): Probe = when (s.type) { SourceType.XTREAM -> try { health.list(xtream(s).api(null), s.userAgent, false) } catch (e: UserError) { Probe(false, 0, why = "não consegui ler a senha salva", refused = true) }; else -> health.list(s.url, s.userAgent, true) }
    suspend fun probe(c: Item): Probe = health.channel(try { urls(c) } catch (e: UserError) { emptyList() }, userAgent(c.sourceId))

    // ---------- rede ----------
    private suspend fun text(url: String) = runInterruptible(Dispatchers.IO) { http.newCall(Request.Builder().url(url).build()).execute().use { if (!it.isSuccessful) throw IOException("HTTP ${it.code}"); it.body!!.string() } }

    /** Só para perguntar se o login vale: espera pouco por quem não responde. Fila própria, para poder soltar sem derrubar outros pedidos. */
    private val quick by lazy { http.newBuilder().dispatcher(okhttp3.Dispatcher()).connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build() }

    /** Baixa para um arquivo. Conexão que cai no meio é tentada de novo: as listas são grandes, e uma queda só não pode impedir a pessoa de entrar. */
    private suspend fun download(url: String, name: String, agent: String = "", quick: Boolean = false): File {
        val f = File(tmp, name); val tries = if (quick) 2 else 3; val began = System.nanoTime(); var n = 0
        // As mensagens nunca incluem o link: ele costuma levar usuário e senha.
        val req = try { Request.Builder().url(url).header("Cache-Control", "no-store").header("User-Agent", agent.ifEmpty { DEFAULT_AGENT }).build() } catch (e: IllegalArgumentException) { throw UserError("O link não é válido.") }
        while (true) {
            n++; var answered = false
            try {
                runInterruptible(Dispatchers.IO) { (if (quick) this.quick else http).newCall(req).execute().use { r ->
                    answered = true
                    if (r.code == 401 || r.code == 403) throw Refused(r.code, "O servidor recusou o acesso (${r.code}). Confira usuário e senha ou se a lista venceu.")
                    if (!r.isSuccessful) throw Refused(r.code, "O servidor respondeu com erro ${r.code}.")
                    // O aparelho limpa esta pasta quando falta espaço.
                    tmp.mkdirs(); f.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                } }
                return f
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                val took = (System.nanoTime() - began) / 1_000_000
                // Só o tipo do erro: o texto dele pode trazer o endereço.
                android.util.Log.w("Sintonia", "download $name, tentativa $n, ${took}ms, ${if (answered) "no meio" else "sem resposta"}: ${e.javaClass.simpleName}")
                if (answered && tmp.usableSpace < 5_000_000) throw UserError("Falta espaço no aparelho para guardar a lista.")
                // Quem demorou a não responder não vai responder agora; quem respondeu e caiu merece outra chance.
                if (n >= tries || took > 90_000 || !answered && took > 5_000) throw Unreachable(if (answered) "A conexão com o servidor caiu no meio do download. Tentei $n vezes. Tente de novo daqui a pouco." else word("Não consegui conectar ao servidor. Confira o endereço e a internet da TV.", "Não consegui conectar ao servidor. Confira o endereço e a internet."))
                http.connectionPool.evictAll(); delay(600L * n)
            }
        }
    }
}
private const val NOT_XTREAM = "O servidor não respondeu como um servidor Xtream. Confira o endereço e a porta."
private const val UNKNOWN_LOGIN = "O servidor não reconheceu esse usuário e senha. Confira os dados e o endereço."

private class Batch<T>(private val size: Int, private val write: suspend (List<T>) -> Unit) {
    private val buf = ArrayList<T>(size)
    suspend fun add(t: T) { buf += t; if (buf.size >= size) flush() }
    suspend fun flush() { if (buf.isNotEmpty()) { write(buf.toList()); buf.clear() } }
}

/** Ninguém vê os créditos até o fim: faltando uns 4 minutos já conta como assistido (menos em vídeos curtos). */
fun finished(p: Progress): Boolean = p.duration > 0 && p.duration - p.position <= minOf(maxOf(240_000L, p.duration / 20), p.duration * 15 / 100)

/** dias de programação passada que valem a pena guardar */
private const val KEEP = 7
const val DEFAULT_AGENT = "SintoniaTV/1.0"
/** "http://a,http://b" ou um link por linha. Vírgulas dentro de um link são preservadas. */
fun guideUrls(s: String): List<String> = s.split(Regex("[,\\s]+(?=https?://)")).map { it.trim() }.filter { it.isNotEmpty() }
