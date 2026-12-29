package tv.sintonia.app.data

/** O mesmo canal em outra resolução ou em outra lista, do mais parecido ao mais diferente. */
object Rescue {
    private fun level(n: String): Int { val s = " ${Titles.norm(n)} "; return when { Regex(" (8k|4k|uhd) ").containsMatchIn(s) -> 3; Regex(" (fhd|full hd|1080p?) ").containsMatchIn(s) -> 2; " sd " in s || " 480p " in s -> 0; else -> 1 } }
    /** FHD ou 4K no nome */
    fun heavy(c: Item) = level(c.name) >= 2
    /** Uma versão que pede menos internet: HD no lugar de FHD ou 4K; se já é HD, a SD. */
    fun lighter(c: Item, all: List<Item>): Item? { val at = level(c.name); return twins(c, all).filter { level(it.name) < at && level(it.name) <= 1 }.maxWithOrNull(compareBy({ level(it.name) }, { if (it.sourceId == c.sourceId) 1 else 0 })) }
    fun twins(c: Item, all: List<Item>): List<Item> { val key = Titles.channelKey(c.name); val at = level(c.name)
        return all.filter { it.kind == Kind.LIVE && it.id != c.id && Titles.channelKey(it.name) == key }.distinctBy { it.id }
            // Com a mesma distância, a resolução menor vem antes: ela pede menos do sinal.
            .sortedWith(compareBy({ kotlin.math.abs(level(it.name) - at) }, { level(it.name) })) }
}
