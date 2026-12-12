package cl.csae.mobile.data.db

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Clave de cifrado de la base local (SQLCipher).
 *
 * La clave se genera una vez (32 bytes aleatorios) y se guarda en
 * `EncryptedSharedPreferences`, que esta respaldada por el Android Keystore: el
 * archivo de la base puede quedar en el dispositivo, pero sin el Keystore del
 * sistema no se puede descifrar.
 *
 * Por que cifrar: la base local guarda el padron completo de comensales (RUT y
 * nombre) y la cola de consumos pendientes. Una tablet robada entregaba todo eso
 * en texto plano.
 *
 * Si el Keystore no esta disponible se devuelve `null` y la app abre la base SIN
 * cifrar. NO se usa una clave derivada del dispositivo: es predecible (cualquiera
 * que sepa el fingerprint puede descifrar) y, peor, si el Keystore vuelve a
 * funcionar en el siguiente arranque la clave nueva no abre la base ya cifrada y
 * la app se queda sin datos para siempre.
 */
@Singleton
class ClaveBaseDatos @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @Volatile
    private var cache: ByteArray? = null

    /** @return la passphrase, o `null` si el Keystore no esta disponible. */
    fun passphrase(): ByteArray? {
        if (!nativoCargado) {
            // Sin la libreria nativa, SQLCipher no puede abrir nada: se sigue
            // con la base sin cifrar en vez de dejar la app sin base.
            return null
        }
        cache?.let { return it }

        val prefs = try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                NOMBRE_PREFS,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Keystore no disponible: la base local quedara sin cifrar", e)
            return null
        }

        val guardada = prefs.getString(CLAVE, null)
        if (guardada != null) {
            return try {
                Base64.decode(guardada, Base64.NO_WRAP).also { cache = it }
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "La clave guardada esta corrupta: base sin cifrar", e)
                null
            }
        }

        val nueva = ByteArray(32).also { SecureRandom().nextBytes(it) }
        // `commit()` y no `apply()`: la clave tiene que estar en disco ANTES de
        // que se cifre la base con ella. Si el proceso muere con un `apply()`
        // pendiente, la clave se pierde y la base queda ilegible para siempre.
        val guardadaOk = prefs.edit()
            .putString(CLAVE, Base64.encodeToString(nueva, Base64.NO_WRAP))
            .commit()
        if (!guardadaOk) {
            Log.e(TAG, "No se pudo persistir la clave: base sin cifrar")
            return null
        }
        cache = nueva
        return nueva
    }

    companion object {
        private const val TAG = "ClaveBaseDatos"
        private const val NOMBRE_PREFS = "csae_db_key"
        private const val CLAVE = "passphrase"

        @Volatile
        private var nativoCargado = true

        init {
            // La libreria nativa tiene que estar cargada ANTES de que se cree el
            // factory de SQLCipher. Hilt inyecta los campos de la Application
            // antes de `onCreate()`, asi que no se puede confiar solo en la
            // carga que hace CsaeApp: se repite aqui, que es el punto por el que
            // pasa siempre la construccion de la base.
            try {
                System.loadLibrary("sqlcipher")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "No se pudo cargar sqlcipher: ${e.message}")
                nativoCargado = false
            }
        }
    }
}
