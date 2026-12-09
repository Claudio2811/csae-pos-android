package cl.csae.mobile.ui.totem

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.auth.TokenStore
import cl.csae.mobile.data.kiosko.KioskoComensal
import cl.csae.mobile.data.kiosko.KioskoComensalDetalle
import cl.csae.mobile.data.kiosko.KioskoRepository
import cl.csae.mobile.data.kiosko.KioskoServicio
import cl.csae.mobile.data.pos.DeviceIdProvider
import cl.csae.mobile.data.servicios.ServicioDao
import cl.csae.mobile.ui.common.mensajeDeError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

// **F73 (2026-08-25, Totem/Kiosko):** ViewModel del kiosco Totem.
//
// **Port a csae-cloud (2026-10-22):** el kiosco autentica al COMENSAL con
// RUT + PIN contra `/portal-api/kiosko/*` (token del comensal, `rol=comensal`),
// NO contra `/api/v1/auth/login` (token del operador). Por eso el flujo es:
//
//  1. RUT  -> se autocompleta el PIN sugerido (derivado del RUT).
//  2. PIN  -> `loginComensal(rut, pin)` abre la sesion del comensal.
//  3. `servicios()` -> lista los servicios del comensal.
//  4. El comensal elige uno -> `consumir(...)` registra el consumo.
//  5. "Volver" -> `cerrarSesion()` y se reinicia para el siguiente comensal.
@HiltViewModel
class TotemViewModel @Inject constructor(
    private val kioskoRepository: KioskoRepository,
    private val deviceIdProvider: DeviceIdProvider,
    private val tokenStore: TokenStore,
    private val servicioDao: ServicioDao,
) : ViewModel() {

    sealed interface TotemState {
        /** Paso 1: ingreso de RUT. */
        data object RutInput : TotemState

        /** Paso 2: ingreso de PIN (se muestra el PIN sugerido). */
        data class PinInput(val rutActual: String, val pinSugerido: String) : TotemState

        /** Paso 3: validando el PIN / cargando los servicios. */
        data object Processing : TotemState

        /** Paso 4: grilla de servicios del comensal. */
        data class ServiceSelect(
            val servicios: List<KioskoServicio>,
            val comensal: KioskoComensal?,
        ) : TotemState

        /**
         * Paso 5: consumo registrado.
         *
         * **Impresion de tickets (2026-10-22):** los campos extra son los que
         * necesita el comprobante impreso (comensal, servicio, empresa,
         * contrato, IVA). Valor por defecto para no romper los `when` previos.
         */
        data class Success(
            val consumoId: String,
            val precio: Double,
            val mensaje: String?,
            val comensalNombre: String = "",
            val comensalRut: String = "",
            val servicioNombre: String = "",
            val empresaNombre: String = "",
            val contratoNumero: String? = null,
            val ivaIncluido: Boolean = true,
            val fechaConsumo: String? = null,
        ) : TotemState

        data class Error(val titulo: String, val detalle: String) : TotemState
    }

    private val _state = MutableStateFlow<TotemState>(TotemState.RutInput)
    val state: StateFlow<TotemState> = _state.asStateFlow()

    /**
     * Razon social del casino (la llena el pull del catalogo). Se usa en el
     * encabezado del comprobante impreso.
     */
    val casinoNombre: StateFlow<String?> =
        tokenStore.casinoNombreFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** RUT tipeado (para mostrar en el panel de PIN). */
    private var rutActual: String = ""

    /** Nombre del comensal autenticado (para el comprobante impreso). */
    private var comensalNombre: String = ""

    /** RUT del comensal autenticado (para el comprobante impreso). */
    private var comensalRut: String = ""

    /** El comensal ingreso su RUT: preparamos el PIN. */
    fun onRutIngresado(rut: String) {
        rutActual = rut
        _state.value = TotemState.PinInput(
            rutActual = rut,
            pinSugerido = kioskoRepository.pinSugerido(rut),
        )
    }

    /** El comensal confirmo el PIN: abrimos la sesion del comensal. */
    fun onPinIngresado(pin: String) {
        val rut = rutActual
        if (rut.isBlank()) {
            _state.value = TotemState.Error(
                titulo = "No pudimos validar tu RUT",
                detalle = "No hay RUT cargado. Vuelve a ingresarlo.",
            )
            return
        }
        _state.value = TotemState.Processing
        viewModelScope.launch {
            kioskoRepository.loginComensal(rut, pin)
                .onSuccess { comensal ->
                    kioskoRepository.servicios()
                        .onSuccess { me ->
                            _state.value = TotemState.ServiceSelect(
                                servicios = me.servicios,
                                comensal = comensal,
                            )
                            // **Impresion (2026-10-22):** guardamos los datos
                            // del comensal para el comprobante impreso.
                            comensalNombre = me.comensal?.nombreCompleto()
                                ?.takeIf { it.isNotBlank() }
                                ?: comensal.nombre
                            comensalRut = me.comensal?.rut?.takeIf { it.isNotBlank() } ?: rut
                        }
                        .onFailure { ex ->
                            kioskoRepository.cerrarSesion()
                            _state.value = TotemState.Error(
                                titulo = "No pudimos cargar tus servicios",
                                detalle = mensajeDeError(ex),
                            )
                        }
                }
                .onFailure { ex ->
                    _state.value = TotemState.Error(
                        titulo = "No pudimos validar tu RUT",
                        detalle = mensajeDeError(ex),
                    )
                }
        }
    }

    /** El comensal eligio un servicio: registramos el consumo. */
    fun onServicioElegido(servicio: KioskoServicio) {
        _state.value = TotemState.Processing
        viewModelScope.launch {
            // **Impresion (2026-10-22):** el IVA incluido sale del catalogo
            // local del servicio (si no esta cacheado, el default del
            // catalogo: IVA incluido).
            val ivaIncluido = servicioDao.findById(servicio.servicioId)?.ivaIncluido ?: true
            kioskoRepository.consumir(
                servicioId = servicio.servicioId,
                contratoId = servicio.contratoId,
                empresaId = servicio.empresaId,
                dispositivoId = deviceIdProvider.deviceId,
            )
                .onSuccess { data ->
                    _state.value = TotemState.Success(
                        consumoId = data.id,
                        precio = data.precio,
                        mensaje = data.mensaje,
                        comensalNombre = comensalNombre,
                        comensalRut = comensalRut,
                        servicioNombre = servicio.servicioNombre
                            ?: servicio.servicioCodigo
                            ?: servicio.servicioId,
                        empresaNombre = servicio.empresaNombre.orEmpty(),
                        contratoNumero = servicio.contratoNumero,
                        ivaIncluido = ivaIncluido,
                        fechaConsumo = data.fechaConsumo,
                    )
                }
                .onFailure { ex ->
                    _state.value = TotemState.Error(
                        titulo = "No pudimos registrar el consumo",
                        detalle = mensajeDeError(ex),
                    )
                }
        }
    }

    /** Cancela el paso actual y vuelve al ingreso de RUT. */
    fun cancelar() {
        kioskoRepository.cerrarSesion()
        limpiarComensal()
        _state.value = TotemState.RutInput
    }

    /** Vuelve al inicio del flujo (siguiente comensal). */
    fun reiniciar() {
        kioskoRepository.cerrarSesion()
        limpiarComensal()
        _state.value = TotemState.RutInput
    }

    private fun limpiarComensal() {
        rutActual = ""
        comensalNombre = ""
        comensalRut = ""
    }
}

/** Nombre completo del comensal del kiosko ("Nombre Apellido Apellido"). */
private fun KioskoComensalDetalle.nombreCompleto(): String =
    listOfNotNull(nombre, apellidoPaterno, apellidoMaterno)
        .filter { it.isNotBlank() }
        .joinToString(" ")
