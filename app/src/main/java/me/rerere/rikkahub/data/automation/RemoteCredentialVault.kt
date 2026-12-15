package me.rerere.rikkahub.data.automation

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 可替换的加密实现：生产用 Android Keystore，测试用可控假实现。 */
interface RemoteTokenCipher {
    fun encrypt(plain: String): String
    fun decrypt(payload: String): String?
}

/** 节点 token 的读写边界；持久化层只依赖这个接口，JVM 测试不需要 Android Context。 */
interface RemoteTokenStore {
    fun put(nodeId: String, token: String)
    fun get(nodeId: String): String?
    fun delete(nodeId: String)
    fun has(nodeId: String): Boolean
}

/**
 * 远程节点 token 的加密实现。密钥留在 Android Keystore，不随应用数据备份导出；
 * 密文写进独立 SharedPreferences，节点配置 JSON 里永远没有 token。
 */
class AndroidKeystoreTokenCipher(
    private val alias: String = DEFAULT_ALIAS,
) : RemoteTokenCipher {
    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(body, Base64.NO_WRAP)
    }

    override fun decrypt(payload: String): String? = runCatching {
        val (ivPart, bodyPart) = payload.split(":", limit = 2)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey(),
            GCMParameterSpec(128, Base64.decode(ivPart, Base64.NO_WRAP)),
        )
        String(cipher.doFinal(Base64.decode(bodyPart, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEFAULT_ALIAS = "rm_remote_node_token_v1"
    }
}

class RemoteCredentialVault(
    context: Context,
    private val cipher: RemoteTokenCipher = AndroidKeystoreTokenCipher(),
) : RemoteTokenStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun put(nodeId: String, token: String) {
        require(token.isNotBlank()) { "token required" }
        prefs.edit().putString(key(nodeId), cipher.encrypt(token.trim())).apply()
    }

    override fun get(nodeId: String): String? {
        val payload = prefs.getString(key(nodeId), null) ?: return null
        return cipher.decrypt(payload)?.takeIf { it.isNotBlank() }
    }

    override fun delete(nodeId: String) {
        prefs.edit().remove(key(nodeId)).apply()
    }

    override fun has(nodeId: String): Boolean = prefs.contains(key(nodeId))

    private fun key(nodeId: String) = "token_" + nodeId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

    private companion object {
        const val PREFS = "rm_remote_node_credentials"
    }
}