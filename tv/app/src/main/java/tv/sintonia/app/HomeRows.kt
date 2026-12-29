package tv.sintonia.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.sintonia.app.data.*

/**
 * O Sintonia na tela inicial da Android TV: uma fileira com as sugestões e o "Continuar assistindo" do sistema.
 * Quem decide se mostra é a tela inicial de cada aparelho; sem suporte, nada acontece.
 */
object HomeRows {
    const val OPEN = "abrir"
    data class Card(val item: Item, val poster: String, val text: String, /** só em Continuar assistindo */ val resume: Progress? = null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO); private val turn = Mutex()

    fun link(i: Item, resume: Boolean) = "${i.sourceId}|${i.kind}|${if (resume) 1 else 0}|${i.rid}"
    private fun intent(c: Context, x: Card) = Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(OPEN, link(x.item, x.resume != null)).toUri(Intent.URI_INTENT_SCHEME)

    enum class State { NONE, OFF, ON, UNSUPPORTED }
    /** O que a tela inicial decidiu sobre a fileira. */
    suspend fun state(c: Context): State = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 26 || !c.packageManager.hasSystemFeature("android.software.leanback")) return@withContext State.UNSUPPORTED
        val id = (c.applicationContext as App).prefs.getLong("home_row", 0); if (id == 0L) return@withContext State.NONE
        try { c.contentResolver.query(TvContract.buildChannelUri(id), arrayOf(TvContract.Channels.COLUMN_BROWSABLE), null, null, null)?.use { if (!it.moveToFirst()) State.NONE else if (it.getInt(0) == 1) State.ON else State.OFF } ?: State.UNSUPPORTED } catch (e: SecurityException) { State.UNSUPPORTED } catch (e: IllegalArgumentException) { State.UNSUPPORTED }
    }
    /** A pergunta do próprio Android: "adicionar este canal à tela inicial?". Só a pessoa pode aceitar. */
    fun ask(c: Context): Intent? { val id = (c.applicationContext as App).prefs.getLong("home_row", 0); return if (Build.VERSION.SDK_INT < 26 || id == 0L) null else Intent(TvContract.ACTION_REQUEST_CHANNEL_BROWSABLE).putExtra(TvContract.EXTRA_CHANNEL_ID, id) }

    fun save(c: Context, picks: List<Card>, going: List<Card>) {
        if (Build.VERSION.SDK_INT < 26 || !c.packageManager.hasSystemFeature("android.software.leanback")) return
        // Alguns aparelhos não têm o serviço da tela inicial ou recusam a gravação: o app segue sem a fileira.
        scope.launch { turn.withLock { try { row(c, picks) } catch (e: SecurityException) { } catch (e: IllegalArgumentException) { } catch (e: android.database.SQLException) { }
            try { next(c, going) } catch (e: SecurityException) { } catch (e: IllegalArgumentException) { } catch (e: android.database.SQLException) { } } }
    }

    @RequiresApi(26) private fun row(c: Context, l: List<Card>) {
        val r = c.contentResolver; val prefs = (c.applicationContext as App).prefs; var id = prefs.getLong("home_row", 0)
        val there = id > 0 && r.query(TvContract.buildChannelUri(id), arrayOf(TvContract.Channels._ID), null, null, null)?.use { it.moveToFirst() } == true
        if (!there) {
            if (l.isEmpty()) return
            id = r.insert(TvContract.Channels.CONTENT_URI, ContentValues().apply {
                put(TvContract.Channels.COLUMN_TYPE, TvContract.Channels.TYPE_PREVIEW); put(TvContract.Channels.COLUMN_DISPLAY_NAME, "Sintonia: para assistir hoje")
                put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI, Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).toUri(Intent.URI_INTENT_SCHEME)) })?.let(ContentUris::parseId) ?: return
            r.openOutputStream(TvContract.buildChannelLogoUri(id))?.use { o -> android.graphics.BitmapFactory.decodeResource(c.resources, R.drawable.ic_launcher)?.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o) }
            TvContract.requestChannelBrowsable(c, id); prefs.edit().putLong("home_row", id).apply()
        }
        r.delete(TvContract.buildPreviewProgramsUriForChannel(id), null, null)
        l.forEachIndexed { n, x -> r.insert(TvContract.PreviewPrograms.CONTENT_URI, ContentValues().apply { put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, id); put(TvContract.PreviewPrograms.COLUMN_WEIGHT, l.size - n); common(c, x) }) }
    }

    @RequiresApi(26) private fun next(c: Context, l: List<Card>) {
        val r = c.contentResolver; r.delete(TvContract.WatchNextPrograms.CONTENT_URI, null, null)
        l.forEach { x -> val p = x.resume!!; r.insert(TvContract.WatchNextPrograms.CONTENT_URI, ContentValues().apply {
            put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, if (p.position > 0) TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE else TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT)
            put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, p.at)
            if (p.duration > 0) { put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, p.position.toInt()); put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, p.duration.toInt()) }
            common(c, x) }) }
    }

    @RequiresApi(26) private fun ContentValues.common(c: Context, x: Card) {
        put(TvContract.PreviewPrograms.COLUMN_TYPE, if (x.item.kind == Kind.SERIES) TvContract.PreviewPrograms.TYPE_TV_SERIES else TvContract.PreviewPrograms.TYPE_MOVIE)
        put(TvContract.PreviewPrograms.COLUMN_TITLE, x.item.title); put(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION, x.text)
        put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, x.poster); put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.PreviewPrograms.ASPECT_RATIO_2_3)
        put(TvContract.PreviewPrograms.COLUMN_INTENT_URI, intent(c, x)); put(TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, link(x.item, x.resume != null))
    }

    /** Endereço de uma imagem que outro aplicativo consegue abrir. */
    fun picture(vararg urls: String?) = urls.firstOrNull { !it.isNullOrEmpty() && Uri.parse(it).scheme in setOf("http", "https") }.orEmpty()
}
