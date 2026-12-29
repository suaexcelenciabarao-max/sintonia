package tv.sintonia.app.data

import java.text.Normalizer

data class CleanTitle(val title: String, val year: Int?)
data class EpisodeName(val show: String, val season: Int, val number: Int, val title: String)

/** Nomes em listas de IPTV vêm cheios de marcas ("Matrix (1999) [Dub] 4K"). Aqui eles viram algo pesquisável. */
object Titles {
    private val accents = Regex("\\p{M}+")
    private val nonWord = Regex("[^a-z0-9]+")
    private val brackets = Regex("\\[[^]]*]")
    private val parenYear = Regex("\\(((?:19|20)\\d{2})\\)")
    private val dashYear = Regex("\\s-\\s((?:19|20)\\d{2})(?=\\s|$)")
    private const val TAGS = "4k|uhd|fhd|hd|sd|hdr|h\\.?26[45]|hevc|1080p|720p|2160p|dub|dublado|leg|legendado|dual|cam|nacional"
    private val parenTag = Regex("\\((?:$TAGS|l|d)\\)", RegexOption.IGNORE_CASE)
    private val tailTag = Regex("(?:\\s+(?:$TAGS))+\\s*$", RegexOption.IGNORE_CASE)
    private val sxe = Regex("^(.*?)[\\s\\-–|.]*\\bS(\\d{1,2})\\s*[.\\-]?\\s*E(?:P)?\\s*(\\d{1,4})\\b(.*)$", RegexOption.IGNORE_CASE)
    private val nxn = Regex("^(.*?)[\\s\\-–|.]+(\\d{1,2})x(\\d{1,3})\\b(.*)$", RegexOption.IGNORE_CASE)
    private val quality = Regex("\\b(?:4k|uhd|fhd|hd|sd|hdr|h26[45]|hevc|alt|1080p|720p)\\b")

    fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(accents, "").lowercase().replace(nonWord, " ").trim()

    private val subbed = Regex("[\\[(]\\s*(?:l|leg|legendado)\\s*[])]|\\b(?:leg|legendado|legendados)\\b", RegexOption.IGNORE_CASE)
    fun subtitled(i: Item) = subbed.containsMatchIn(i.name) || subbed.containsMatchIn(i.category)
    /** O mesmo título e ano uma vez só, no lugar em que apareceu primeiro; entre as versões, a que não é legendada. */
    fun once(l: List<Item>): List<Item> = l.groupBy { it.norm to it.year }.values.map { g -> g.firstOrNull { !subtitled(it) } ?: g[0] }

    fun clean(raw: String): CleanTitle {
        var s = raw.replace(brackets, " ")
        val y = parenYear.find(s) ?: dashYear.find(s)
        if (y != null) s = s.replaceRange(y.range, " ")
        s = s.replace(parenTag, " ").replace(tailTag, "")
        s = s.replace(Regex("\\s+"), " ").trim().trim('-', '|').trim()
        return CleanTitle(s.ifEmpty { raw.trim() }, y?.groupValues?.get(1)?.toInt())
    }

    fun episode(raw: String): EpisodeName? {
        val m = sxe.find(raw) ?: nxn.find(raw) ?: return null
        val (show, s, e, rest) = m.destructured
        if (show.isBlank()) return null
        return EpisodeName(show.trim(), s.toInt(), e.toInt(), rest.trim().trimStart('-', '–', ':', '|', '.').trim())
    }

    /** Chave para comparar canais ignorando a qualidade: "SporTV 2 FHD [H265]" e "SporTV 2" são o mesmo canal. */
    fun channelKey(raw: String): String =
        norm(raw.replace(brackets, " ")).replace(quality, " ").replace(Regex("\\s+"), " ").trim()
}
