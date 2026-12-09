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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// **Port a csae-cloud (2026-10-21):** TokenStore sin sucursales.
//
// Que se elimino y por que:
//   - sucursalActivaId / sucursales: csae-cloud no tiene sucursales (el
//     CASINO sale del claim `casino_id` del token). El concepto mas cercano
//     es el DISPOSITIVO (dispositivo_id, que es un string libre en el
//     backend), y ese ya vivia aparte en las keys de dispositivo.
//   - lastSyncAtComensales / lastSyncAtServicios: el sync incremental ahora
//     lo hace UN endpoint (GET /api/v1/sync/pull) con un cursor de texto
//     (`server_timestamp`), no con timestamps ISO por tabla.
//
// Que se agrego:
//   - casinoId: el casino del operador (sale del login). Se usa en la UI
//     para mostrar "Operando: <casino>".
//   - pullCursor: el `server_timestamp` del ultimo pull (UTC, formato
//     'YYYY-MM-DD HH:MM:SS'). Es el cursor del sync incremental.
//
// **Para testear:** [SecureTokenStore] se puede substituir por un fake que
// guarde el JWT en memoria. [TokenStore] es testeable directamente (DataStore
// en temp file).

private val Context.authDataStore: DataStore<Preferences> by preferencesDataStore(name = "auth")

@Singleton
class TokenStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val secureTokenStore: SecureTokenStore,
) {
    /** Constructor secundario para compatibilidad con codigo legacy
     *  (pre-F53a) que pasa Context. Crea el DataStore + un
     *  EncryptedSecureTokenStore. NO usar en codigo nuevo; el codigo
     *  nuevo debe inyectar ambos via DI. */
    constructor(@ApplicationContext context: Context) : this(
        dataStore = context.authDataStore,
        secureTokenStore = EncryptedSecureTokenStore(context),
    )

    private object Keys {
        @Suppress("unused")
        val Jwt = stringPreferencesKey("jwt")
        val Email = stringPreferencesKey("email")
        /** Rol del usuario (claim `rol` del JWT): admin_casino, operador_pos, garzon, totem, viewer. */
        val Rol = stringPreferencesKey("rol")
        /** Casino del operador (claim `casino_id`). */
        val CasinoId = stringPreferencesKey("casino_id")
        /** Razon social del casino (se llena con el pull del catalogo). */
        val CasinoNombre = stringPreferencesKey("casino_nombre")
        /** Nombre del operador (para el header de la UI). */
        val OperadorNombre = stringPreferencesKey("operador_nombre")
        /** Cursor del sync incremental: `server_timestamp` del ultimo pull. */
        val PullCursor = stringPreferencesKey("pull_cursor")
        /** Seleccion del dispositivo POS/kiosko (string libre en csae-cloud). */
        val DispositivoActivoId = stringPreferencesKey("dispositivo_activo_id")
        val DispositivoNombre = stringPreferencesKey("dispositivo_nombre")
    }

    // El JWT se lee del SecureTokenStore (cifrado). Para los consumers que
    // esperan un Flow reactivo, exponemos un Flow que emite el valor actual
    // y se actualiza con cada save/clear.
    private val _jwtFlow = MutableStateFlow(secureTokenStore.getJwt())
    val tokenFlow: Flow<String?> = _jwtFlow.asStateFlow()

    val emailFlow: Flow<String?> = dataStore.data.map { it[Keys.Email] }

    /** Rol actual del usuario (claim `rol` del JWT). */
    val rolFlow: Flow<String?> = dataStore.data.map { it[Keys.Rol] }

    /** Casino del operador. */
    val casinoIdFlow: Flow<String?> = dataStore.data.map { it[Keys.CasinoId] }

    /** Razon social del casino (la UI la muestra como "Operando: <casino>"). */
    val casinoNombreFlow: Flow<String?> = dataStore.data.map { it[Keys.CasinoNombre] }

    val operadorNombreFlow: Flow<String?> = dataStore.data.map { it[Keys.OperadorNombre] }

    /** Cursor del sync incremental (server_timestamp del ultimo pull). */
    val pullCursorFlow: Flow<String?> = dataStore.data.map { it[Keys.PullCursor] }

    /** Dispositivo POS/kiosko activo. */
    val dispositivoActivoFlow: Flow<String?> = dataStore.data.map { it[Keys.DispositivoActivoId] }

    val dispositivoNombreFlow: Flow<String?> = dataStore.data.map { it[Keys.DispositivoNombre] }

    suspend fun getToken(): String? = _jwtFlow.value

    suspend fun save(
        jwt: String,
        email: String,
        rol: String? = null,
        casinoId: String? = null,
        operadorNombre: String? = null,
    ) {
        secureTokenStore.setJwt(jwt)
        _jwtFlow.value = jwt
        dataStore.edit { prefs ->
            prefs[Keys.Email] = email
            if (rol != null) prefs[Keys.Rol] = rol
            if (casinoId != null) prefs[Keys.CasinoId] = casinoId
            if (operadorNombre != null) prefs[Keys.OperadorNombre] = operadorNombre
        }
    }

    /** Guarda el cursor del pull para el proximo sync incremental. */
    suspend fun setPullCursor(cursor: String?) {
        dataStore.edit { prefs ->
            if (cursor != null) prefs[Keys.PullCursor] = cursor
            else prefs.remove(Keys.PullCursor)
        }
    }

    /** Guarda la razon social del casino (viene en el pull del catalogo). */
    suspend fun setCasinoNombre(nombre: String?) {
        dataStore.edit { prefs ->
            if (!nombre.isNullOrBlank()) prefs[Keys.CasinoNombre] = nombre
            else prefs.remove(Keys.CasinoNombre)
        }
    }

    suspend fun setDispositivoActivo(dispositivoId: String?, nombre: String? = null) {
        dataStore.edit { prefs ->
            if (dispositivoId != null) prefs[Keys.DispositivoActivoId] = dispositivoId
            else prefs.remove(Keys.DispositivoActivoId)
            if (nombre != null) prefs[Keys.DispositivoNombre] = nombre
        }
    }

    suspend fun clear() {
        secureTokenStore.clear()
        _jwtFlow.value = null
        dataStore.edit { it.clear() }
    }
}
