package android.net

class Uri private constructor(private val s: String) {
    val scheme: String? get() = s.substringBefore(':', "").ifEmpty { null }
    val path: String? get() = if (scheme == "file") java.io.File(java.net.URI(s)).path else try { java.net.URI(s).path } catch (e: java.net.URISyntaxException) { null }
    val host: String? get() = try { java.net.URI(s).host } catch (e: java.net.URISyntaxException) { null }
    override fun toString() = s; override fun equals(other: Any?) = other is Uri && other.s == s; override fun hashCode() = s.hashCode()
    companion object { fun parse(s: String) = Uri(s); fun fromFile(f: java.io.File) = Uri(f.toURI().toString()) }
}
