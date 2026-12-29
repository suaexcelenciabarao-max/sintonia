package tv.sintonia.app.data

/** Gênero montado a partir dos nomes de categoria, que mudam de um provedor para outro. */
data class Genre(val name: String, val cats: List<String>)

private val GENRES = listOf("Terror" to "terror|horror", "Comédia" to "comedias?|humor|stand ?up", "Ação" to "acao", "Fantasia & ficção científica" to "ficcao|fantasia|sci ?fi", "Drama" to "dramas?",
    "Suspense" to "suspenses?|thriller|misterio", "Crianças & família" to "infantil|infantis|kids|criancas?|familia|animac(ao|oes)|desenhos?|disney", "Romance" to "romances?|romanticos?", "Aventura" to "aventuras?", "Novelas" to "novelas?|turcas?",
    "Documentários" to "documentarios?|docs?", "Animes" to "animes?", "Doramas" to "doramas?|coreanas?|coreanos?", "Nacionais" to "nacional|nacionais|brasileir[oa]s?", "Crime" to "crimes?|policial|policiais", "Guerra" to "guerras?", "Faroeste" to "faroeste|western", "Musicais" to "musical|musicais|shows?", "Religiosos" to "religios[oa]s?|gospel|cristaos?|biblicos?")
    .map { (n, r) -> n to Regex("\\b($r)\\b") }

/** Nome do gênero escrito pela pessoa: "terror", "filmes de comédia". */
fun genresIn(text: String): List<String> = GENRES.filter { (n, r) -> r.containsMatchIn(text) || text.length >= 3 && Titles.norm(n).split(' ').any { it.startsWith(text) } }.map { it.first }

fun genres(categories: List<String>): List<Genre> {
    val plain = categories.map { it to java.text.Normalizer.normalize(it.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "") }
    return GENRES.mapNotNull { (n, r) -> plain.filter { r.containsMatchIn(it.second) }.map { it.first }.takeIf { it.isNotEmpty() }?.let { Genre(n, it) } }
}
