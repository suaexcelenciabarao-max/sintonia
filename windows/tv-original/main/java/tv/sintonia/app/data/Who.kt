package tv.sintonia.app.data

import android.content.SharedPreferences

/** Preferências de cada pessoa. As do perfil principal ficam com o nome de sempre, para quem atualizou não perder nada. */
object Mine {
    const val WHO = "who"; const val KIDS = "who_kids"
    fun key(p: SharedPreferences, k: String): String = p.getInt(WHO, 1).let { if (it <= 1) k else "$k@$it" }
    fun forget(p: SharedPreferences, id: Int) { if (id > 1) p.edit().apply { p.all.keys.filter { it.endsWith("@$id") }.forEach { remove(it) } }.apply() }
}

/** O que os nomes das categorias dizem sobre criança. Serve só de sugestão: quem decide é o adulto. */
object Kids {
    private val sure = Regex("\\b(infantil|infantis|kids?|criancas?|desenhos?|baby|bebes?|junior|pre ?escolar|galinha pintadinha|turma da monica|peppa|patrulha canina|gloob|gloobinho|nick jr|cartoonito|zoomoo|babytv|discovery kids)\\b")
    private val maybe = Regex("\\b(animacao|animacoes|animados?|disney|familia|nickelodeon|nick|cartoon|pixar|dreamworks|teen|juvenil|educativ[oa]s?|contos?|fantasia)\\b")
    /** nem com nome de criança: "desenhos adultos", "terror infantil" */
    private val never = Regex("\\b(adult\\w*|terror|horror|18|16|erotic\\w*|hentai|animes?)\\b")
    private fun plain(c: String) = Titles.norm(c)
    fun sure(c: String) = plain(c).let { sure.containsMatchIn(it) && !never.containsMatchIn(it) } && !Highlights.isAdult(c)
    fun maybe(c: String) = !sure(c) && !Highlights.isAdult(c) && plain(c).let { (maybe.containsMatchIn(it) || sure.containsMatchIn(it)) && !never.containsMatchIn(it) }

    /** Assuntos das fileiras do infantil, achados pelo título: muita lista põe todos os filmes de criança numa categoria só. */
    val themes = listOf(
        "Super-heróis" to listOf("homem aranha", "aranhaverso", "batman", "superman", "supergirl", "liga da justica", "vingadores", "heroi", "super heroi", "incriveis", "big hero", "jovens titas", "pj masks", "miraculous"),
        "Princesas e magia" to listOf("princesa", "cinderela", "moana", "frozen", "rapunzel", "enrolados", "valente", "branca de neve", "bela e a fera", "bela adormecida", "barbie", "fada", "sereia", "encanto", "mulan", "tinker bell", "tinkerbell", "magic", "wish", "unicornio", "aladdin"),
        "Bichos e dinossauros" to listOf("dinossauro", "dino", "rei leao", "madagascar", "era do gelo", "zootopia", "kung fu panda", "gato", "cachorro", "caes", "pets", "bicho", "patrulha canina", "ursinho", "urso", "paddington", "nemo", "dory", "pinguim", "pinguins", "sing", "tubarao", "lobo", "formiga", "bee movie", "animais", "101 dalmatas", "rio"),
        "Carros, robôs e brinquedos" to listOf("carros", "robo", "robos", "toy story", "lego", "transformers", "wall e", "avioes", "hot wheels", "thomas", "blaze", "trem", "brinquedo", "playmobil", "trolls"),
        "Para os pequenos" to listOf("peppa", "galinha pintadinha", "bluey", "mundo bita", "bita", "patati", "palavra cantada", "cocomelon", "baby", "bebe", "bebes", "masha", "pocoyo", "show da luna", "daniel tigre", "mickey", "turma da monica", "sitio", "teletubbies", "pequeno"))

    /** Uma imagem escolhida a dedo e onde está o rosto nela: [wide] é a largura sobre a altura; [x] e [y], o centro; [size], o lado do recorte, em partes da altura. */
    class Face(val url: String, val wide: Float, val x: Float, val y: Float, val size: Float)
    /** A cena larga de um filme cortava o personagem no círculo. Se uma destas não abrir, volta a cena do título. */
    val faces = mapOf(
        "Patrulha Canina" to Face("https://images.metahub.space/background/medium/tt3121722/img", 1.778f, 0.581f, 0.36f, 0.693f),
        "Peppa Pig" to Face("https://static.tvmaze.com/uploads/images/original_untouched/48/122268.jpg", 0.68f, 0.5f, 0.467f, 0.533f),
        "Turma da Mônica" to Face("https://images.metahub.space/poster/medium/tt2765302/img", 0.667f, 0.49f, 0.353f, 0.44f),
        "Bluey" to Face("https://static.tvmaze.com/uploads/images/original_untouched/191/479947.jpg", 0.68f, 0.471f, 0.587f, 0.48f),
        "Mickey" to Face("https://images.metahub.space/background/medium/tt0784896/img", 1.778f, 0.731f, 0.453f, 0.533f),
        "Galinha Pintadinha" to Face("https://static.tvmaze.com/uploads/images/original_untouched/468/1170156.jpg", 0.68f, 0.5f, 0.327f, 0.48f),
        "Frozen" to Face("https://images.metahub.space/poster/medium/tt4520988/img", 0.667f, 0.49f, 0.4f, 0.427f),
        "Bob Esponja" to Face("https://static.tvmaze.com/uploads/images/original_untouched/55/139502.jpg", 0.68f, 0.5f, 0.387f, 0.667f),
        "Homem-Aranha" to Face("https://images.metahub.space/background/medium/tt10862280/img", 1.778f, 0.51f, 0.52f, 0.52f),
        "Pokémon" to Face("https://static.tvmaze.com/uploads/images/original_untouched/50/125792.jpg", 5.414f, 0.619f, 0.48f, 0.907f),
        "Sonic" to Face("https://images.metahub.space/background/medium/tt3794354/img", 1.778f, 0.491f, 0.333f, 0.6f),
        "Carros" to Face("https://images.metahub.space/background/medium/tt0317219/img", 1.778f, 0.562f, 0.633f, 0.72f),
        "Toy Story" to Face("https://images.metahub.space/background/medium/tt0114709/img", 1.778f, 0.42f, 0.367f, 0.733f),
        "Barbie" to Face("https://images.metahub.space/poster/medium/tt2644032/img", 0.712f, 0.253f, 0.32f, 0.347f),
        "Masha e o Urso" to Face("https://images.metahub.space/background/medium/tt1884856/img", 1.778f, 0.532f, 0.48f, 0.933f),
        "PJ Masks" to Face("https://images.metahub.space/poster/medium/tt4148744/img", 0.667f, 0.5f, 0.3f, 0.56f),
        "Minions" to Face("https://images.metahub.space/poster/medium/tt32890033/img", 0.667f, 0.51f, 0.613f, 0.48f),
        "Show da Luna" to Face("https://images.metahub.space/background/medium/tt6428704/img", 1.778f, 0.6f, 0.347f, 0.667f),
        "Dinossauros" to Face("https://images.metahub.space/poster/medium/tt1460205/img", 0.667f, 0.47f, 0.5f, 0.627f),
        "Princesas" to Face("https://images.metahub.space/background/medium/tt0398286/img", 1.778f, 0.623f, 0.227f, 0.427f),
        "Lego" to Face("https://images.metahub.space/background/medium/tt1490017/img", 1.778f, 0.51f, 0.273f, 0.533f),
        "Scooby-Doo" to Face("https://images.metahub.space/background/medium/tt0063950/img", 1.778f, 0.435f, 0.567f, 0.6f),
        "Tom e Jerry" to Face("https://images.metahub.space/background/medium/tt3559124/img", 1.778f, 0.506f, 0.36f, 0.693f),
        "Smurfs" to Face("https://images.metahub.space/background/medium/tt14670820/img", 1.778f, 0.465f, 0.653f, 0.533f),
        "Super Mario" to Face("https://images.metahub.space/background/medium/tt28650488/img", 1.778f, 0.495f, 0.533f, 0.333f))
    /** O nome desenhado do personagem: o primeiro título que a lista tem dele pode ser um especial, que não tem desenho nenhum. A da Mônica só existe com subtítulo, por isso o recorte vem no app. */
    val logos = mapOf("Turma da Mônica" to "android.resource://${tv.sintonia.app.BuildConfig.APPLICATION_ID}/${tv.sintonia.app.R.drawable.logo_monica}") +
        mapOf("Bluey" to "tt7678620", "Peppa Pig" to "tt0426769", "Patrulha Canina" to "tt3121722", "Frozen" to "tt2294629", "Pokémon" to "tt0168366", "Bob Esponja" to "tt0206512", "Mickey" to "tt0784896", "Sonic" to "tt3794354", "Carros" to "tt0317219", "Toy Story" to "tt0114709", "Barbie" to "tt1517268",
            "PJ Masks" to "tt4148744", "Minions" to "tt2293640", "Scooby-Doo" to "tt0063950", "Tom e Jerry" to "tt1361336", "Smurfs" to "tt0081933", "Super Mario" to "tt6718170").mapValues { "https://images.metahub.space/logo/medium/${it.value}/img" }
    /** Quem sobe ao palco na vez [turn]: até dois favoritos e, no resto, os personagens seguintes da roda, para ninguém se repetir na abertura seguinte. */
    fun <T> stage(loved: List<T>, heroes: List<T>, turn: Int, n: Int = 4): List<T> {
        fun wheel(l: List<T>, step: Int) = if (l.isEmpty()) l else (turn.mod(l.size) * step % l.size).let { l.drop(it) + l.take(it) }
        val mine = wheel(loved, 1).take(2); return mine + wheel(heroes, n - mine.size).take(n - mine.size)
    }
    private val rude = Regex("\\b(gato sordido|festa da salsicha|south park|rick and morty|rick e morty|big mouth|uma familia da pesada|family guy|american dad|bojack|hazbin hotel|helluva boss|happy tree friends|beavis|drawn together|fritz the cat|heavy metal|arcane|castlevania|invencivel|invincible)\\b")
    /** Desenho de adulto que o provedor misturou com os de criança. */
    fun rude(norm: String) = rude.containsMatchIn(norm)
    private val grown = Regex("\\b(adultos? jovens|jovens adultos|para adultos|publico adulto|humor adulto|animacao adulta|terror|horror|erotic\\w*|sexo|sexual|drogas?|assassin\\w*|serial killer|estupr\\w*)\\b")
    /** A ficha diz que não é para criança. Só decide o sorteio da surpresa, então vale mais errar para o lado do cuidado. */
    fun grown(m: Meta) = Regex("\\d+").find(m.age)?.value?.toInt()?.let { it >= 14 } == true || grown.containsMatchIn(Titles.norm(m.overview + " " + m.genres))
    /** Personagem e o que procurar nos títulos já liberados. */
    val heroes = listOf("Patrulha Canina" to listOf("patrulha canina"), "Peppa Pig" to listOf("peppa"), "Turma da Mônica" to listOf("turma da monica", "monica"), "Bluey" to listOf("bluey"), "Mickey" to listOf("mickey"), "Galinha Pintadinha" to listOf("galinha pintadinha"),
        "Frozen" to listOf("frozen"), "Bob Esponja" to listOf("bob esponja"), "Homem-Aranha" to listOf("homem aranha"), "Pokémon" to listOf("pokemon"), "Sonic" to listOf("sonic"), "Carros" to listOf("carros"), "Toy Story" to listOf("toy story"), "Barbie" to listOf("barbie"),
        "Masha e o Urso" to listOf("masha"), "PJ Masks" to listOf("pj masks"), "Minions" to listOf("minions", "malvado favorito"), "Show da Luna" to listOf("show da luna"), "Dinossauros" to listOf("dinossauro", "dino"), "Princesas" to listOf("princesa", "cinderela", "bela e a fera", "moana", "rapunzel"),
        "Lego" to listOf("lego"), "Scooby-Doo" to listOf("scooby"), "Tom e Jerry" to listOf("tom e jerry"), "Smurfs" to listOf("smurfs"), "Super Mario" to listOf("super mario"))
}
