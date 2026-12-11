package cl.csae.mobile.ui.impresion

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.csae.mobile.data.impresion.Comprobante
import cl.csae.mobile.data.impresion.ImpresionRepository
import cl.csae.mobile.data.impresion.Impresora
import cl.csae.mobile.data.impresion.ResultadoImpresion
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * **Impresion de tickets (2026-10-22, ADR-004):** ViewModel de la capa UI de
 * la impresora termica Bluetooth (3nStar PPT305BT).
 *
 * ## Que hace
 *
 *  - Carga las impresoras emparejadas y cual es la configurada.
 *  - Pide el permiso de runtime de Bluetooth SOLO cuando hace falta (el
 *    operador aprieta "Dar permiso").
 *  - Envia el comprobante a la impresora configurada y el ticket de prueba a
 *    una impresora cualquiera.
 *
 * ## Regla importante
 *
 * Los mensajes de error que devuelve [ImpresionRepository] ya estan escritos
 * para el operador final ("la impresora esta apagada", "no hay impresora
 * configurada"). Se muestran TAL CUAL: no se reescriben ni se les agrega
 * contexto, porque el operador entendio esa redaccion en el momento de
 * escribirla.
 */
@HiltViewModel
class ImpresionViewModel @Inject constructor(
    private val repository: ImpresionRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    /** Estado de la operacion de impresion. */
    sealed interface Estado {
        /** Sin operacion en curso. */
        data object Idle : Estado

        /** Falta el permiso de Bluetooth: hay que pedirlo en runtime. */
        data object PidiendoPermiso : Estado

        /** Mandando bytes a la impresora. */
        data object Imprimiendo : Estado

        /** La impresora confirmo la impresion. */
        data class Exito(val mensaje: String) : Estado

        /** Fallo: el mensaje va tal cual lo entrega el repositorio. */
        data class Error(val mensaje: String) : Estado
    }

    private val _estado = MutableStateFlow<Estado>(Estado.Idle)
    val estado: StateFlow<Estado> = _estado.asStateFlow()

    /** Impresoras emparejadas con el dispositivo. */
    private val _impresoras = MutableStateFlow<List<Impresora>>(emptyList())
    val impresoras: StateFlow<List<Impresora>> = _impresoras.asStateFlow()

    /** MAC de la impresora configurada (null si nunca se eligio una). */
    private val _macConfigurada = MutableStateFlow<String?>(null)
    val macConfigurada: StateFlow<String?> = _macConfigurada.asStateFlow()

    /** true si falta el permiso de runtime de Bluetooth. */
    private val _permisoFalta = MutableStateFlow(true)
    val permisoFalta: StateFlow<Boolean> = _permisoFalta.asStateFlow()

    /**
     * Permiso de runtime que hay que pedir: `BLUETOOTH_CONNECT` en Android 12+
     * o el permiso antiguo en versiones anteriores.
     */
    val permisoRequerido: String get() = repository.permisoRequerido()

    /** Carga (o recarga) impresoras emparejadas + impresora configurada. */
    fun cargar() {
        viewModelScope.launch {
            _macConfigurada.value = repository.macConfigurada()
            val falta = !tienePermiso()
            _permisoFalta.value = falta
            _impresoras.value = withContext(Dispatchers.IO) {
                repository.impresorasEmparejadas()
            }
            // Un error (por ejemplo "el operador denies el permiso") no se
            // pisa con el estado de permiso: el operador tiene que leerlo.
            if (falta) {
                if (_estado.value !is Estado.Error) _estado.value = Estado.PidiendoPermiso
            } else if (_estado.value is Estado.PidiendoPermiso) {
                _estado.value = Estado.Idle
            }
        }
    }

    /** Imprime el comprobante en la impresora configurada. */
    fun imprimir(comprobante: Comprobante) {
        if (_estado.value is Estado.Imprimiendo) return
        _estado.value = Estado.Imprimiendo
        viewModelScope.launch {
            // IO: el envio Bluetooth espera el socket con timeout (hasta 3 s
            // por intento) y el render del comprobante dibuja un bitmap.
            // En el hilo principal eso congela la pantalla.
            val r = withContext(Dispatchers.IO) { repository.imprimir(comprobante) }
            when (r) {
                is ResultadoImpresion.Exito ->
                    _estado.value = Estado.Exito("Ticket impreso en ${r.impresora}.")
                is ResultadoImpresion.Error ->
                    _estado.value = Estado.Error(r.mensaje)
            }
        }
    }

    /** Imprime un ticket de prueba en la impresora indicada (o en la que se detecte). */
    fun imprimirPrueba(mac: String? = null) {
        if (_estado.value is Estado.Imprimiendo) return
        _estado.value = Estado.Imprimiendo
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { repository.imprimirPrueba(mac) }
            when (r) {
                is ResultadoImpresion.Exito ->
                    _estado.value = Estado.Exito("Ticket de prueba enviado a ${r.impresora}.")
                is ResultadoImpresion.Error ->
                    _estado.value = Estado.Error(r.mensaje)
            }
        }
    }

    /** Deja la impresora indicada como la configurada. */
    fun elegirImpresora(mac: String) {
        viewModelScope.launch {
            repository.guardarImpresora(mac)
            _macConfigurada.value = mac
            _estado.value = Estado.Exito("Impresora configurada: ${nombreDe(mac)}")
        }
    }

    /** El operador denies el permiso de Bluetooth. */
    fun permisoDenegado() {
        _estado.value = Estado.Error(
            "No se pudo dar el permiso de Bluetooth. Activalo en los ajustes del dispositivo."
        )
    }

    /** Limpia el estado (se usa al abrir el dialogo). */
    fun reset() {
        _estado.value = Estado.Idle
    }

    private fun nombreDe(mac: String): String =
        _impresoras.value.firstOrNull { it.mac == mac }?.nombre ?: mac

    private fun tienePermiso(): Boolean =
        ContextCompat.checkSelfPermission(context, repository.permisoRequerido()) ==
            PackageManager.PERMISSION_GRANTED
}
