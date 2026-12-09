package cl.csae.mobile.data.kiosko

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **Port a csae-cloud (2026-10-21):** sesion del COMENSAL en el kiosco.
 *
 * Es una sesion SEPARADA de la del operador POS y de la del operador del
 * Totem:
 *
 *  - El operador POS (cajero) usa el token `rol=admin_casino|operador_pos`
 *    de `/api/v1/auth/login`. Le da acceso a la API del casino.
 *  - El operador del Totem abre el kiosco (token `rol=totem`).
 *  - El COMENSAL se autentica en el kiosco con RUT + PIN y recibe un token
 *    `rol=comensal` que SOLO sirve para `/portal-api/kiosko`.
 *
 * Por eso el token del comensal NO puede vivir en el `SecureTokenStore`
 * compartido (que guarda un solo JWT): se pisarian entre si. Este store usa
 * su propio archivo cifrado (AES256-GCM, master key en AndroidKeyStore).
 *
 * La sesion del comensal es de corta duracion: se limpia al salir del
 * kiosco.
 */
@Singleton
class KioskoSession @Inject constructor(
    @ApplicationContext private val context: Context,
) {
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

    private val _tokenFlow = MutableStateFlow(prefs.getString(KEY_JWT, null))
    val tokenFlow = _tokenFlow.asStateFlow()

    /** Token del comensal, o null si no hay sesion de kiosco abierta. */
    fun getToken(): String? = _tokenFlow.value

    fun bearer(): String? = _tokenFlow.value?.let { "Bearer $it" }

    fun save(token: String) {
        prefs.edit().putString(KEY_JWT, token).apply()
        _tokenFlow.value = token
    }

    fun clear() {
        prefs.edit().remove(KEY_JWT).apply()
        _tokenFlow.value = null
    }

    private companion object {
        const val PREF_FILE_NAME = "csae_secure_kiosko"
        const val KEY_JWT = "jwt"
    }
}
