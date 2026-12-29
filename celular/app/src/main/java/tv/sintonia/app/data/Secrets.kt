package tv.sintonia.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface Vault { fun seal(s: String): String; fun open(s: String): String }

/** Cifra senhas com uma chave que fica no Android Keystore e não sai do aparelho. */
class KeystoreVault : Vault {
    private val alias = "sintonia"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    override fun seal(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }
    override fun open(s: String): String {
        if (s.isEmpty()) return ""
        val b = Base64.decode(s, Base64.NO_WRAP)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
            String(c.doFinal(b, 12, b.size - 12))
        } catch (e: GeneralSecurityException) { throw UserError("Não consegui ler a senha salva. Remova a lista e adicione de novo.") }
    }
}

/** Erro cuja mensagem já está pronta para aparecer na tela. */
open class UserError(message: String) : Exception(message)
/** o servidor não respondeu ou a conexão caiu: não diz nada sobre usuário e senha */
class Unreachable(message: String) : UserError(message)
/** o servidor respondeu recusando */
class Refused(val code: Int, message: String) : UserError(message)
