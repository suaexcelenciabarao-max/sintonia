package tv.sintonia.janela

import java.io.File

/** Onde ficam as coisas: a pasta do programa e a pasta dos dados da pessoa. */
object Pasta {
    /** os dados desta pessoa; -Dsintonia.dados troca de lugar nos testes */
    val data: File by lazy { File(System.getProperty("sintonia.dados") ?: File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"), "SintoniaTV").path).apply { mkdirs() } }
    val cache: File by lazy { File(data, "cache").apply { mkdirs() } }
    /** arquivos que vêm junto com o programa */
    fun program(name: String): File = File(System.getProperty("sintonia.programa") ?: File(System.getProperty("java.home")).parentFile.path, name)
}
