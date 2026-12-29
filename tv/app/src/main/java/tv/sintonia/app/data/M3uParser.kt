package tv.sintonia.app.data

import java.io.BufferedReader
import java.io.Reader

object Kind { const val LIVE = 0; const val MOVIE = 1; const val SERIES = 2 }

data class M3uEntry(val name: String, val url: String, val group: String, val logo: String, val tvgId: String, val kind: Int, /** dias guardados pelo provedor */ val archive: Int = 0, val catchup: String = "")
/** O que o cabeçalho da lista diz para todos os canais sobre voltar no tempo. */
class M3uHead { var type = ""; var model = ""; var days = 0 }

object M3uParser {
    private val attr = Regex("([A-Za-z0-9_-]+)=\"([^\"]*)\"")
    private val videoExt = Regex("\\.(mp4|mkv|avi|mov|m4v|wmv|flv|webm)(\\?.*)?$", RegexOption.IGNORE_CASE)

    /** Lê a lista em fluxo (há listas com centenas de milhares de linhas). Devolve o endereço do guia, se houver. */
    fun parse(reader: Reader, head: M3uHead = M3uHead(), onEntry: (M3uEntry) -> Unit): String? {
        var epg: String? = null
        var info: String? = null
        var group: String? = null
        BufferedReader(reader).forEachLine { rawLine ->
            val line = rawLine.trim().trimStart('\uFEFF')
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U", true) -> {
                    val a = attributes(line)
                    epg = (a["url-tvg"] ?: a["x-tvg-url"])?.trim()?.ifEmpty { null }
                    head.type = a["catchup"] ?: a["catchup-type"].orEmpty(); head.model = a["catchup-source"].orEmpty(); head.days = a["catchup-days"]?.toIntOrNull() ?: 0
                }
                line.startsWith("#EXTINF", true) -> { info = line; group = null }
                line.startsWith("#EXTGRP:", true) -> group = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit
                else -> {
                    info?.let { onEntry(entry(it, group, line, head)) }
                    info = null
                }
            }
        }
        return epg
    }

    private fun attributes(line: String) = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }

    private fun entry(info: String, extGroup: String?, url: String, head: M3uHead): M3uEntry {
        val a = attributes(info)
        val comma = commaOutsideQuotes(info)
        val name = (if (comma >= 0) info.substring(comma + 1).trim() else "").ifEmpty { a["tvg-name"].orEmpty() }.ifEmpty { "Sem nome" }
        val own = a["catchup"] ?: a["catchup-type"]; val off = own in listOf("0", "false", "none", "disabled"); val type = own?.takeIf { it != "1" && it != "true" } ?: head.type; val model = a["catchup-source"] ?: head.model
        val told = listOf("catchup-days", "tvg-rec", "timeshift").firstNotNullOfOrNull { a[it]?.toIntOrNull() }
        // Uma semana é o costume de quem guarda e não diz quanto.
        val days = if (off || kind(name, url) != Kind.LIVE) 0 else told ?: if (own != null || type.isNotEmpty() || model.isNotEmpty()) head.days.takeIf { it > 0 } ?: 7 else 0
        return M3uEntry(name, url, a["group-title"]?.ifEmpty { null } ?: extGroup ?: "Outros",
            a["tvg-logo"].orEmpty(), a["tvg-id"].orEmpty(), kind(name, url), days.coerceIn(0, 30), if (days > 0) Catchup.pack(type.ifEmpty { if (model.isEmpty()) "shift" else "default" }, model) else "")
    }

    private fun commaOutsideQuotes(s: String): Int {
        var quoted = false
        s.forEachIndexed { i, c -> if (c == '"') quoted = !quoted else if (c == ',' && !quoted) return i }
        return s.lastIndexOf(',')
    }

    private fun kind(name: String, url: String): Int = when {
        "/series/" in url -> Kind.SERIES
        "/movie/" in url -> Kind.MOVIE
        videoExt.containsMatchIn(url) -> if (Titles.episode(name) != null) Kind.SERIES else Kind.MOVIE
        else -> Kind.LIVE
    }
}
