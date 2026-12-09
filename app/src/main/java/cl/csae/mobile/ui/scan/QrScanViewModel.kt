package cl.csae.mobile.ui.scan

import androidx.lifecycle.ViewModel
import cl.csae.mobile.data.qr.QrPayload
import cl.csae.mobile.data.qr.QrPayloadParser
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * **Sprint F52 (2026-08-17, QR scanning):** ViewModel de la pantalla
 * del scanner QR. Maneja el estado del escaneo y emite el payload
 * detectado para que la UI navegue de vuelta con el RUT pre-llenado.
 *
 * **Por que un ViewModel:** la deteccion del QR ocurre en un callback
 * del ImageAnalysis.Analyzer (corre en background thread). Lo
 * importante es que el callback NO bloquee la camara si se detecto
 * algo invalido. El ViewModel expone un Flow<ScanState> que la UI
 * observa.
 *
 * **Port a csae-cloud (2026-10-22):** el ticket ES un consumo, asi que
 * el QR puede ser de dos tipos:
 *  - `csae:comensal:<rut>`  -> registro de consumo del comensal,
 *  - `csae:consumir:<id>`    -> validar/cobrar ese consumo.
 */
@HiltViewModel
class QrScanViewModel @Inject constructor() : ViewModel() {

    sealed interface ScanState {
        /** Esperando un QR. */
        data object Escaneando : ScanState

        /** QR detectado. La UI navega segun el tipo de payload. */
        data class Detectado(val payload: QrPayload) : ScanState

        /** QR leido pero no es de nuestro formato. Mostramos un mensaje
         *  al operador y seguimos escaneando. */
        data class Invalido(val raw: String) : ScanState
    }

    private val _state = MutableStateFlow<ScanState>(ScanState.Escaneando)
    val state: StateFlow<ScanState> = _state.asStateFlow()

    /** Ultimo payload crudo leido (para no emitir el mismo QR 60 veces). */
    private var ultimoRaw: String? = null

    /**
     * Llamado por [QrScanAnalyzer] cuando ML Kit detecta un QR. Si el
     * payload es valido, se emite Detectado y la UI navega. Si es
     * invalido, se emite Invalido y la UI muestra un mensaje corto.
     * La camara sigue activa en ambos casos (el operador puede escanear
     * otro QR).
     */
    fun onQrDetectado(raw: String) {
        // **F52:** dedupe para no emitir 60 veces el mismo payload.
        if (ultimoRaw == raw) return
        ultimoRaw = raw

        val payload = QrPayloadParser.parse(raw)
        _state.value = when (payload) {
            // QR del comensal: se registra un consumo para el.
            is QrPayload.Comensal -> ScanState.Detectado(payload)
            // QR del consumo (el "ticket"): se valida/cobra.
            is QrPayload.Consumo -> ScanState.Detectado(payload)
            // QR de otra cosa: se avisa y se sigue escaneando.
            is QrPayload.Desconocido -> ScanState.Invalido(raw)
        }
    }

    /** Llamado por la UI despues de navegar. Resetea el estado a
     *  Escaneando para que el operador pueda escanear otro QR. */
    fun onConsumido() {
        _state.value = ScanState.Escaneando
    }
}
