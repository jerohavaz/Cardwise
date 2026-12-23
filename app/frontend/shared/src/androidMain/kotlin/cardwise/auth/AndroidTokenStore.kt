package cardwise.auth

import android.content.Context
import android.util.Base64
import cardwise.api.Tokens
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager

/**
 * Stores the tokens in SharedPreferences, encrypted with Tink (AES-256-GCM).
 * The encryption key is protected by the Android Keystore.
 */
class AndroidTokenStore(context: Context) : TokenStore {

    private val prefs = context.getSharedPreferences("tokens", Context.MODE_PRIVATE)

    private val aead: Aead = run {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context, "keyset", "tokens_keyset")
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://tokens_key")
            .build()
            .keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    override fun save(tokens: Tokens) {
        prefs.edit()
            .putString(ACCESS, encrypt(tokens.accessToken))
            .putString(REFRESH, encrypt(tokens.refreshToken))
            .apply()
    }

    override fun load(): Tokens? = runCatching {
        val access = prefs.getString(ACCESS, null) ?: return null
        val refresh = prefs.getString(REFRESH, null) ?: return null
        Tokens(decrypt(access), decrypt(refresh))
    }.getOrNull()

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private fun encrypt(value: String): String =
        Base64.encodeToString(aead.encrypt(value.encodeToByteArray(), null), Base64.NO_WRAP)

    private fun decrypt(value: String): String =
        aead.decrypt(Base64.decode(value, Base64.NO_WRAP), null).decodeToString()

    private companion object {
        const val ACCESS = "access_token"
        const val REFRESH = "refresh_token"
    }
}
