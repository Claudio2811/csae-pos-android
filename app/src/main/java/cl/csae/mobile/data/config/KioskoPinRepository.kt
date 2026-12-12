package cl.csae.mobile.data.config

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

private val Context.configDataStore: DataStore<Preferences>
    by preferencesDataStore(name = "config")

/**
 * PIN de salida del modo kiosco.
 *
 * El PIN lo define el casino en el backend; la app solo recibe el hash
 * (PBKDF2-HMAC-SHA256, 100k iteraciones, formato "salt_hex:hash_hex") y lo
 * verifica localmente. Asi el APK no contiene el PIN (antes estaba hardcodeado
 * como "1234", el mismo valor que el PIN de los comensales) y la salida sigue
 * funcionando sin red usando el hash cacheado.
 */
@Singleton
class KioskoPinRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: ConfigApi,
) {
    @Volatile
    private var hash: String? = null

    /** Trae el hash del backend y lo cachea (en memoria y en disco). */
    suspend fun refrescar() {
        try {
            val dto = api.kioskoPin().data
            hash = dto?.pinHash?.takeIf { it.isNotBlank() }
            context.configDataStore.edit { prefs ->
                prefs[KEY_PIN_HASH] = hash ?: ""
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo traer el PIN del kiosco: ${e.message}")
        }
    }

    /** Carga el hash cacheado (para el arranque sin red). */
    suspend fun cargarDeCache() {
        if (!hash.isNullOrBlank()) return
        hash = context.configDataStore.data.first()[KEY_PIN_HASH]?.takeIf { it.isNotBlank() }
    }

    /** false = el casino todavia no configuro el PIN: la salida queda bloqueada. */
    fun estaConfigurado(): Boolean = !hash.isNullOrBlank()

    fun verificar(pin: String): Boolean {
        val almacenado = hash ?: return false
        val partes = almacenado.split(":")
        if (partes.size != 2) return false
        return try {
            val salt = hexABytes(partes[0])
            val esperado = hexABytes(partes[1])
            val spec = PBEKeySpec(pin.toCharArray(), salt, ITERACIONES, esperado.size * 8)
            val calculado = SecretKeyFactory
                .getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(spec)
                .encoded
            MessageDigest.isEqual(calculado, esperado)
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo verificar el PIN: ${e.message}")
            false
        }
    }

    private fun hexABytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }

    companion object {
        private const val TAG = "KioskoPin"
        private const val ITERACIONES = 100_000
        private val KEY_PIN_HASH = stringPreferencesKey("kiosko_pin_hash")
    }
}
