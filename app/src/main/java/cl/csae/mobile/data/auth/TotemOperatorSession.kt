package cl.csae.mobile.data.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// **F74a (2026-08-25):** Sesion separada del operador del kiosko Totem.
// Es INDEPENDIENTE del TokenStore del operador POS normal porque:
//  - El operador del Totem no es el mismo que el cajero (rol=2).
//  - El rol=9 (OperadorTotem) solo puede loguearse en dispositivos tipo=2.
//  - Al "Salir" del Totem, queremos limpiar solo la sesion del operador Totem,
//    no la del cajero si estan en el mismo device (caso raro pero posible).
//  - El JWT se guarda en SecureTokenStore (cifrado AES256-GCM), igual que
//    el TokenStore normal, para mantener consistencia con la politica de
//    F53a.
private val Context.totemDataStore: DataStore<Preferences> by preferencesDataStore(name = "totem_operator")

@Singleton
class TotemOperatorSession @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val secureTokenStore: SecureTokenStore,
) {
    /** Constructor secundario para DI cuando no se quiere inyectar
     *  DataStore directamente (legacy, pre-tests). */
    constructor(@ApplicationContext context: Context) : this(
        dataStore = context.totemDataStore,
        secureTokenStore = EncryptedSecureTokenStore(context),
    )

    private object Keys {
        val Email = stringPreferencesKey("email")
        val Rol = stringPreferencesKey("rol")
        // Para auditar quien abrio el totem en cada turno (F74 - "saber quien
        // estuvo a cargo ese dia"). Lo persistimos para que aparezca en /me o
        // en logs de consumo si lo necesitamos.
        val OperadorId = stringPreferencesKey("operador_id")
    }

    private val _jwtFlow = MutableStateFlow(secureTokenStore.getJwt())
    val tokenFlow: Flow<String?> = _jwtFlow.asStateFlow()

    val emailFlow: Flow<String?> = dataStore.data.map { it[Keys.Email] }
    val rolFlow: Flow<String?> = dataStore.data.map { it[Keys.Rol] }
    val operadorIdFlow: Flow<String?> = dataStore.data.map { it[Keys.OperadorId] }

    suspend fun getToken(): String? = _jwtFlow.value

    suspend fun isLoggedIn(): Boolean = !getToken().isNullOrEmpty()

    suspend fun save(jwt: String, email: String, rol: String?, operadorId: String?) {
        secureTokenStore.setJwt(jwt)
        _jwtFlow.value = jwt
        dataStore.edit { prefs ->
            prefs[Keys.Email] = email
            if (rol != null) prefs[Keys.Rol] = rol
            if (operadorId != null) prefs[Keys.OperadorId] = operadorId
        }
    }

    suspend fun clear() {
        secureTokenStore.clear()
        _jwtFlow.value = null
        dataStore.edit { it.clear() }
    }
}
