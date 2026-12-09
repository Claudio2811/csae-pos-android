package cl.csae.mobile.data.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **Sprint F53a (2026-08-17, release hardening):** interface para
 * el storage cifrado del JWT.
 *
 * El JWT es el unico dato realmente sensible que guardamos en el
 * POS (da acceso completo a la API). El resto (email, sucursales,
 * lastSyncAt) sigue en DataStore plano porque no es informacion
 * sensible y el costo de cifrar/descifrar en cada get/put no se
 * justifica.
 *
 * **Por que interface:** desacopla la implementacion cifrada
 * (que requiere Context + AndroidKeyStore + master key) de la
 * logica del TokenStore. Asi los tests inyectan un fake en
 * memoria sin necesitar todas esas dependencias.
 *
 * **Pitfall:** `androidx.security:security-crypto` esta en alpha.
 * En algun momento Google va a deprecarla en favor de DataStore + Tink.
 * Por ahora es la opcion mas simple y battle-tested. Migracion
 * futura: reemplazar la impl por DataStore<T> + Serializer custom
 * que encripte/decifre via Tink.
 */
interface SecureTokenStore {
    fun getJwt(): String?
    fun setJwt(jwt: String?)
    fun clear()
}

/**
 * Implementacion de produccion: usa EncryptedSharedPreferences
 * (AES256-GCM con master key en AndroidKeyStore).
 */
@Singleton
class EncryptedSecureTokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : SecureTokenStore {
    private val masterKey: MasterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        PREF_FILE_NAME,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    override fun getJwt(): String? = prefs.getString(KEY_JWT, null)

    override fun setJwt(jwt: String?) {
        prefs.edit().apply {
            if (jwt.isNullOrBlank()) remove(KEY_JWT) else putString(KEY_JWT, jwt)
        }.apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREF_FILE_NAME = "csae_secure_auth"
        private const val KEY_JWT = "jwt"
    }
}
