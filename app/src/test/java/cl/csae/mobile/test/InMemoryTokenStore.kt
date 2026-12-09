package cl.csae.mobile.test

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import cl.csae.mobile.data.auth.SecureTokenStore
import cl.csae.mobile.data.auth.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers

/**
 * **Sprint F73 (2026-08-25, tests):** helper para crear un [TokenStore]
 * en tests sin necesitar Context ni AndroidKeyStore.
 *
 * **Por que:** [PosRepository] (y otras clases que inyectan [TokenStore])
 * no se pueden instanciar en unit tests JVM-only porque el constructor
 * real requiere [DataStore]<[Preferences]> (que se crea con un Context
 * + extension property) y un [SecureTokenStore] (que internamente
 * usa EncryptedSharedPreferences).
 *
 * **Solucion:** usamos [PreferenceDataStoreFactory.create] con un
 * scope de coroutines dedicado y un directorio temporal del sistema
 * (NO requiere Context). El [SecureTokenStore] es el fake in-memory
 * existente ([InMemorySecureTokenStore]).
 *
 * **Uso:**
 * ```
 * val tokenStore = createInMemoryTokenStore()
 * val repo = PosRepository(api, dao, scheduler, tokenStore)
 * ```
 */
object TestTokenStore {

    /**
     * Crea un [TokenStore] con un DataStore en archivo temporal y un
     * [SecureTokenStore] in-memory. Devuelve el TokenStore + una
     * funcion para cerrarlo (limpia el archivo).
     */
    fun create(
        initialRol: String? = null,
        initialDispositivoId: String? = null,
    ): TestTokenStoreHandle {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tempFile = File.createTempFile("auth-test-${UUID.randomUUID()}", ".preferences_pb")
        tempFile.deleteOnExit()
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempFile }
        )
        val secureTokenStore: SecureTokenStore = InMemorySecureTokenStore()
        val tokenStore = TokenStore(dataStore, secureTokenStore)

        // Si nos pidieron setear el rol o dispositivo para que el repo
        // los vea al instanciarse, lo hacemos en background antes de devolver.
        // **Port a csae-cloud (2026-10-21):** `save` ya no lleva sucursales
        // (csae-cloud no tiene sucursales: el casino sale del claim del token).
        if (initialRol != null) {
            kotlinx.coroutines.runBlocking {
                tokenStore.save(
                    jwt = "test-jwt-token",
                    email = "test@test.cl",
                    rol = initialRol,
                )
            }
        }
        if (initialDispositivoId != null) {
            kotlinx.coroutines.runBlocking {
                tokenStore.setDispositivoActivo(initialDispositivoId)
            }
        }

        return TestTokenStoreHandle(tokenStore, scope, tempFile, secureTokenStore)
    }
}

class TestTokenStoreHandle(
    val tokenStore: TokenStore,
    private val scope: CoroutineScope,
    private val tempFile: File,
    val secureTokenStore: SecureTokenStore,
) {
    /** Cierra el scope + borra el archivo temporal. Llamar en @After. */
    fun close() {
        scope.cancel()
        runCatching { tempFile.delete() }
    }
}
