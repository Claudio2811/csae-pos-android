package cl.csae.mobile.ui.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.pos.PosRepository
import cl.csae.mobile.data.pos.TicketCobrado
import cl.csae.mobile.data.pos.TicketInfo
import cl.csae.mobile.ui.common.mensajeDeError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * **Port a csae-cloud (2026-10-22):** el "ticket" ES un CONSUMO.
 *
 * Ya no existe `POST /pos/tickets/validar` ni `/consumir` con un qrToken
 * opaco: el QR lleva el `id` del consumo y se usa la API de consumos:
 *  1. `validarTicket(consumoId)` -> `GET /api/v1/consumos/:id`
 *  2. `cobrarTicket(consumoId)`  -> `POST /api/v1/consumos/:id/cobrar`
 *
 * Si el consumo no es valido (ya cobrado,etc.) se muestra el mensaje del
 * backend y NO se habilita el boton de cobrar.
 */
@HiltViewModel
class TicketConsumeViewModel @Inject constructor(
    private val posRepository: PosRepository,
) : ViewModel() {

    sealed interface UiState {
        data object Loading : UiState

        /** Consumo valido: se muestra la ficha y se puede cobrar. */
        data class Valido(
            val ticket: TicketInfo,
            val procesando: Boolean = false,
            val error: String? = null,
        ) : UiState

        /** Consumo cobrado. */
        data class Cobrado(val cobro: TicketCobrado) : UiState

        /** Consumo no valido (ya cobrado, etc.). */
        data class Invalido(val mensaje: String) : UiState

        data class Error(val mensaje: String) : UiState
    }

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Valida el consumo escaneado. */
    fun validar(consumoId: String) {
        _state.value = UiState.Loading
        viewModelScope.launch {
            posRepository.validarTicket(consumoId)
                .onSuccess { info ->
                    _state.value = if (info.valido) {
                        UiState.Valido(ticket = info)
                    } else {
                        UiState.Invalido(
                            info.mensaje.ifBlank { "Este consumo ya fue cobrado." },
                        )
                    }
                }
                .onFailure { ex -> _state.value = UiState.Error(mensajeDeError(ex)) }
        }
    }

    /** Cobra el consumo validado. */
    fun cobrar(consumoId: String) {
        val current = _state.value
        if (current !is UiState.Valido || current.procesando) return
        _state.value = current.copy(procesando = true, error = null)
        viewModelScope.launch {
            posRepository.cobrarTicket(
                consumoId = consumoId,
                dispositivoCobro = posRepository.dispositivoPorDefecto(),
            )
                .onSuccess { cobro -> _state.value = UiState.Cobrado(cobro) }
                .onFailure { ex ->
                    // Volvemos a la ficha: el consumo sigue sin cobrar.
                    _state.value = UiState.Valido(
                        ticket = current.ticket,
                        procesando = false,
                        error = mensajeDeError(ex),
                    )
                }
        }
    }
}
