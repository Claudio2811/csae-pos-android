package cl.csae.mobile.ui.tickets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.auth.TokenStore
import cl.csae.mobile.data.pos.ComensalPOS
import cl.csae.mobile.data.pos.DeviceIdProvider
import cl.csae.mobile.data.pos.PosConsumoRechazadoException
import cl.csae.mobile.data.pos.PosRepository
import cl.csae.mobile.data.pos.RegistrarConsumoResult
import cl.csae.mobile.data.pos.ServicioPOS
import cl.csae.mobile.ui.common.mensajeDeError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// **Sprint Mobile 2 (2026-08-16):** ViewModel de la pantalla POS.
// Estado: idle | buscando | comensalCargado | generando | consumoRegistrado.
//
// **Port a csae-cloud (2026-10-22):** el ticket ES un CONSUMO en estado
// `registrado` (no hay tabla de tickets). El "un servicio por dia" lo
// enforce el backend: si lo rechaza, el `PosRepository` devuelve un
// `PosConsumoRechazadoException` que NO se reintenta y se muestra al
// operador. Si no hay red, el consumo queda en la cola local (`Pendiente`)
// y se sube despues.
@HiltViewModel
class TicketsViewModel @Inject constructor(
    private val posRepository: PosRepository,
    private val deviceIdProvider: DeviceIdProvider,
    private val tokenStore: TokenStore,
) : ViewModel() {

    sealed interface UiState {
        data object Idle : UiState
        data object Buscando : UiState

        /** Comensal encontrado con sus servicios disponibles. */
        data class ComensalCargado(val comensal: ComensalPOS) : UiState

        /** Registrando el consumo (spinner). */
        data class Generando(val comensal: ComensalPOS, val servicio: ServicioPOS) : UiState

        /**
         * Consumo registrado (confirmado por el backend o encolado offline).
         *
         * **Impresion de tickets (2026-10-22):** los campos del comensal, del
         * servicio y de la empresa son los que necesita el comprobante que se
         * imprime en la impresora termica. Tienen valor por defecto para no
         * romper los `when` existentes.
         */
        data class ConsumoRegistrado(
            val consumoId: String,
            val precio: Long,
            val fechaConsumo: String,
            val pendienteSync: Boolean,
            val mensaje: String?,
            val duplicado: Boolean,
            val comensalNombre: String = "",
            val comensalRut: String = "",
            val servicioNombre: String = "",
            val empresaNombre: String = "",
            val contratoNumero: String? = null,
            val ivaIncluido: Boolean = true,
        ) : UiState

        /** El backend rechazo el consumo (ej: "un servicio por dia"). */
        data class Rechazado(val mensaje: String) : UiState

        data class Error(val message: String) : UiState
    }

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _rutInput = MutableStateFlow("")
    val rutInput: StateFlow<String> = _rutInput.asStateFlow()

    /**
     * Razon social del casino (la llena el pull del catalogo). Se usa en el
     * encabezado del comprobante impreso.
     */
    val casinoNombre: StateFlow<String?> =
        tokenStore.casinoNombreFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** UUID del dispositivo POS fisico (persistido en SharedPrefs). */
    val deviceId: String get() = deviceIdProvider.deviceId

    fun setRut(rut: String) {
        _rutInput.value = rut
        // Si hay un error previo y el operador cambia el input, limpiamos.
        if (_state.value is UiState.Error) _state.value = UiState.Idle
    }

    /** Busca el comensal por RUT (cache local primero, servidor si no esta). */
    fun buscarComensal(rut: String) {
        if (_state.value is UiState.Buscando) return
        val r = rut.trim()
        if (r.isEmpty()) {
            _state.value = UiState.Error("Ingresa un RUT para buscar.")
            return
        }
        _state.value = UiState.Buscando
        viewModelScope.launch {
            posRepository.buscarComensal(r)
                .onSuccess { comensal -> _state.value = UiState.ComensalCargado(comensal) }
                .onFailure { ex -> _state.value = UiState.Error(mensajeDeError(ex)) }
        }
    }

    /**
     * Registra el consumo del servicio elegido.
     *
     * - `Confirmado`: el backend lo acepto -> se muestra el ticket con su QR.
     * - `Pendiente`: no hay red -> queda en la cola local, se avisa al operador.
     * - `PosConsumoRechazadoException`: el backend lo rechazo -> se muestra el
     *   mensaje y NO se reintenta.
     */
    fun registrarConsumo(comensal: ComensalPOS, servicio: ServicioPOS) {
        if (_state.value is UiState.Generando) return
        _state.value = UiState.Generando(comensal, servicio)
        viewModelScope.launch {
            posRepository.registrarConsumo(
                comensalId = comensal.id,
                comensalRut = comensal.rut,
                servicio = servicio,
                dispositivoId = deviceIdProvider.deviceId,
            )
                .onSuccess { result ->
                    _state.value = when (result) {
                        is RegistrarConsumoResult.Confirmado -> UiState.ConsumoRegistrado(
                            consumoId = result.consumoId,
                            precio = result.precio,
                            fechaConsumo = result.fechaConsumo,
                            pendienteSync = false,
                            mensaje = if (result.duplicado) {
                                "Este consumo ya estaba registrado. Se confirmo de nuevo."
                            } else {
                                null
                            },
                            duplicado = result.duplicado,
                            comensalNombre = comensal.nombreParaMostrar,
                            comensalRut = comensal.rut,
                            servicioNombre = servicio.nombre,
                            empresaNombre = servicio.empresaRazonSocial.orEmpty(),
                            contratoNumero = servicio.contratoNumero,
                            ivaIncluido = servicio.ivaIncluido,
                        )
                        is RegistrarConsumoResult.Pendiente -> UiState.ConsumoRegistrado(
                            consumoId = result.localId,
                            precio = servicio.precio,
                            fechaConsumo = "",
                            pendienteSync = true,
                            mensaje = result.mensaje,
                            duplicado = false,
                            comensalNombre = comensal.nombreParaMostrar,
                            comensalRut = comensal.rut,
                            servicioNombre = servicio.nombre,
                            empresaNombre = servicio.empresaRazonSocial.orEmpty(),
                            contratoNumero = servicio.contratoNumero,
                            ivaIncluido = servicio.ivaIncluido,
                        )
                    }
                }
                .onFailure { ex ->
                    _state.value = if (ex is PosConsumoRechazadoException) {
                        // Rechazo del backend: no se reintenta, se informa.
                        UiState.Rechazado(ex.mensaje)
                    } else {
                        UiState.Error(mensajeDeError(ex))
                    }
                }
        }
    }

    /** Vuelve a la lista de servicios del comensal (sin perder la busqueda). */
    fun volverAServicios(comensal: ComensalPOS) {
        _state.value = UiState.ComensalCargado(comensal)
    }

    /** Empieza una busqueda nueva (limpia el RUT tipeado). */
    fun nuevaBusqueda() {
        _rutInput.value = ""
        _state.value = UiState.Idle
    }

    /**
     * Cierra el error mostrado (el RUT tipeado se conserva para que el
     * operador no tenga que volver a escribirlo).
     */
    fun clearError() {
        if (_state.value is UiState.Error) _state.value = UiState.Idle
    }
}

/**
 * Nombre del comensal para mostrar (y para el comprobante impreso): el
 * `nombreCompleto` si viene, si no "nombre apellido".
 */
internal val ComensalPOS.nombreParaMostrar: String
    get() = nombreCompleto.ifBlank { "$nombre $apellido".trim() }
