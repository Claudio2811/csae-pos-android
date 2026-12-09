package cl.csae.mobile.ui.comensales

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.catalogo.CatalogoRepository
import cl.csae.mobile.data.catalogo.PullSummary
import cl.csae.mobile.data.comensales.ComensalEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// **Sprint Mobile 1 (2026-08-16):** ComensalesViewModel.
// Offline-first: la lista se lee SIEMPRE del cache local (Flow).
// sync() baja del API cuando el usuario lo pide (boton refresh)
// o cuando se conecta por primera vez despues del login.
//
// **Port a csae-cloud (2026-10-22):** el `ComensalRepository` dejo de existir;
// ahora el catalogo vive en el `CatalogoRepository` (comensales + servicios +
// asignaciones, con pull incremental). La busqueda tambien es local, via
// `buscarLocal(query)`.
@HiltViewModel
class ComensalesViewModel @Inject constructor(
    private val catalogoRepository: CatalogoRepository,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /**
     * Lista reactiva. Sin query muestra todo el catalogo cacheado; con query
     * busca en el cache local (no pega al servidor: el POS debe responder
     * rapido y sin red).
     */
    val comensales: StateFlow<List<ComensalEntity>> = _query
        .flatMapLatest { q ->
            if (q.isBlank()) {
                catalogoRepository.observeComensales()
            } else {
                flow { emit(catalogoRepository.buscarLocal(q)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    /** Baja el catalogo desde csae-cloud. */
    fun sync() {
        if (_syncState.value is SyncState.Loading) return
        _syncState.value = SyncState.Loading
        viewModelScope.launch {
            catalogoRepository.sync()
                .onSuccess { summary -> _syncState.value = SyncState.Done(summary) }
                .onFailure { ex ->
                    _syncState.value = SyncState.Error(
                        ex.message?.takeIf { it.isNotBlank() }
                            ?: "No se pudo sincronizar. Verifica tu conexion."
                    )
                }
        }
    }

    fun setQuery(q: String) { _query.value = q }

    fun clearSyncMessage() {
        val s = _syncState.value
        if (s is SyncState.Done || s is SyncState.Error) {
            _syncState.value = SyncState.Idle
        }
    }

    sealed interface SyncState {
        data object Idle : SyncState
        data object Loading : SyncState
        data class Done(val summary: PullSummary) : SyncState
        data class Error(val message: String) : SyncState
    }
}
