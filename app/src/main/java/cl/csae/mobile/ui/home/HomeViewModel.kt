package cl.csae.mobile.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.auth.AuthRepository
import cl.csae.mobile.data.auth.TokenStore
import cl.csae.mobile.data.catalogo.CatalogoRepository
import cl.csae.mobile.data.catalogo.PullSummary
import cl.csae.mobile.data.pos.DeviceIdProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * **Port a csae-cloud (2026-10-22):** HomeViewModel.
 *
 * ## Que desaparece
 *
 * csae-cloud NO tiene sucursales ni registro de dispositivos:
 *  - el CASINO sale del claim `casino_id` del token,
 *  - el dispositivo es un UUID local estable ([DeviceIdProvider]), no una
 *    entidad del backend.
 *
 * Por eso el top bar ya no muestra el chip de sucursal ni el de dispositivo:
 * muestra operador + casino + identificador del dispositivo local.
 *
 * ## Que se agrega
 *
 * La accion "Sincronizar catalogo" baja el catalogo (comensales, servicios,
 * asignaciones) desde csae-cloud y muestra el resultado.
 */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val tokenStore: TokenStore,
    private val authRepository: AuthRepository,
    private val catalogoRepository: CatalogoRepository,
    deviceIdProvider: DeviceIdProvider,
) : ViewModel() {

    /** Nombre del operador (claim `nombre` del login). */
    val operadorNombre: StateFlow<String?> =
        tokenStore.operadorNombreFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Razon social del casino (la llena el pull del catalogo). */
    val casinoNombre: StateFlow<String?> =
        tokenStore.casinoNombreFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Identificador del casino (claim `casino_id`). */
    val casinoId: StateFlow<String?> =
        tokenStore.casinoIdFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * Identificador del dispositivo local. csae-cloud no registra los
     * dispositivos: es un UUID estable por instalacion que se manda como
     * metadata del consumo.
     */
    val dispositivoId: String = deviceIdProvider.deviceId

    /** Estado de la ultima sincronizacion del catalogo. */
    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    /** Descarga el catalogo desde csae-cloud. */
    fun sincronizarCatalogo() {
        if (_syncState.value is SyncState.Loading) return
        _syncState.value = SyncState.Loading
        viewModelScope.launch {
            catalogoRepository.sync()
                .onSuccess { summary -> _syncState.value = SyncState.Done(summary) }
                .onFailure { ex ->
                    _syncState.value = SyncState.Error(
                        ex.message?.takeIf { it.isNotBlank() }
                            ?: "No se pudo sincronizar el catalogo. Verifica tu conexion.",
                    )
                }
        }
    }

    /** Cierra la sesion del operador (borra el token guardado). */
    fun logout() {
        viewModelScope.launch { authRepository.logout() }
    }

    /** Limpia el mensaje de sincronizacion una vez que la UI lo mostro. */
    fun clearSyncMessage() {
        val s = _syncState.value
        if (s is SyncState.Done || s is SyncState.Error) _syncState.value = SyncState.Idle
    }

    sealed interface SyncState {
        data object Idle : SyncState
        data object Loading : SyncState
        data class Done(val summary: PullSummary) : SyncState
        data class Error(val message: String) : SyncState
    }
}
