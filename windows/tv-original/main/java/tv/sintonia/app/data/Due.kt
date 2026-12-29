package tv.sintonia.app.data

import java.text.SimpleDateFormat
import java.util.*

/** Vencimento de uma lista, em palavras. [days] conta dias do calendário: 0 = hoje. */
class Due(val at: Long, now: Long) {
    val over = at <= now
    val days = ((noon(at) - noon(now)) / 86_400_000.0).let { Math.round(it).toInt() }
    /** perto o bastante para avisar ao abrir o app */
    val near = !over && days <= 7
    private val pt = Locale("pt", "BR")
    private fun noon(t: Long) = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val date: String get() = SimpleDateFormat("dd/MM/yyyy", pt).format(Date(at))
    val text: String get() = when {
        over && at <= UNDATED -> "Vencida"
        over -> "Venceu em $date"
        days == 0 -> "Vence hoje, às ${SimpleDateFormat("HH:mm", pt).format(Date(at))}"
        days == 1 -> "Vence amanhã, $date"
        else -> "Vence em $days dias, $date"
    }
    /** o provedor disse que venceu, mas não disse quando */
    companion object { const val UNDATED = 1L; fun of(s: Source, now: Long) = if (s.expires > 0) Due(s.expires, now) else null }
}
