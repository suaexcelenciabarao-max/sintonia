package tv.sintonia.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Abre a folha de compartilhar do Android com o vídeo pronto. */
internal fun share(c: Context, f: File, title: String): Boolean = try {
    val uri = FileProvider.getUriForFile(c, "${c.packageName}.partilha", f)
    val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TITLE, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(title, uri) }
    c.startActivity(Intent.createChooser(send, "Compartilhar vídeo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
} catch (e: IllegalArgumentException) { false } catch (e: android.content.ActivityNotFoundException) { false }
