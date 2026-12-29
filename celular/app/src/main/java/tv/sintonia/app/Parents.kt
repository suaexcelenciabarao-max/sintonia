package tv.sintonia.app

import android.content.SharedPreferences
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tv.sintonia.app.data.Highlights
import tv.sintonia.app.data.Item
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Controle dos pais: um PIN de quatro números protege conteúdo adulto, as categorias escolhidas e, se a pessoa quiser, as Configurações. */
class Parents(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    var on by mutableStateOf(prefs.contains("pin")); private set
    /** "tipo/categoria" */
    var cats by mutableStateOf(prefs.getStringSet("pin_cats", emptySet())!!.toSet()); private set
    var settings by mutableStateOf(prefs.getBoolean("pin_settings", true)); private set
    /** o PIN foi digitado há pouco: não pergunta a cada passo */
    private var until by mutableStateOf(0L)
    val open get() = !on || now() < until
    private var misses = 0; private var wait = 0L
    /** segundos até poder tentar de novo */
    val blocked get() = ((wait - now() + 999) / 1000).coerceAtLeast(0).toInt()

    // O PIN nunca é guardado: só o resultado de uma conta demorada com ele.
    private fun hash(pin: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 20_000, 256)).encoded
    private fun text(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    fun set(pin: String) { require(pin.length == 4 && pin.all(Char::isDigit)); val salt = ByteArray(16).also(SecureRandom()::nextBytes); prefs.edit().putString("pin", text(salt) + ":" + text(hash(pin, salt))).apply(); on = true; misses = 0; until = now() + STAY }
    fun check(pin: String): Boolean { if (blocked > 0) return false; val (s, h) = prefs.getString("pin", null)?.split(':') ?: return true
        if (MessageDigest.isEqual(hash(pin, Base64.decode(s, 0)), Base64.decode(h, 0))) { misses = 0; until = now() + STAY; return true }
        if (++misses >= 5) { misses = 0; wait = now() + 60_000 }; return false }
    fun off() { prefs.edit().remove("pin").apply(); on = false; until = 0 }
    fun lock() { until = 0 }
    fun toggle(kind: Int, cat: String) { val k = "$kind/$cat"; cats = if (k in cats) cats - k else cats + k; prefs.edit().putStringSet("pin_cats", cats).apply() }
    fun guardSettings(v: Boolean) { settings = v; prefs.edit().putBoolean("pin_settings", v).apply() }
    /** a categoria pede o PIN, mesmo que ele já tenha sido digitado */
    fun covers(kind: Int, cat: String) = on && ("$kind/$cat" in cats || Highlights.isAdult(cat))
    fun locks(i: Item) = !open && covers(i.kind, i.category)
    private companion object { const val STAY = 60 * 60_000L }
}
