package cl.csae.mobile.data.impresion

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton

/** Impresora Bluetooth emparejada con el dispositivo. */
data class Impresora(val mac: String, val nombre: String)

/** Resultado de una operacion sobre la impresora. */
sealed interface ResultadoImpresion {
    data class Exito(val bytesEnviados: Int, val impresora: String) : ResultadoImpresion
    data class Error(val mensaje: String) : ResultadoImpresion
}

/**
 * Cliente Bluetooth Classic (SPP) para la impresora termica 3nStar PPT305BT.
 *
 * **Por que NO el SDK del fabricante:** el JAR `posprinterconnectandsendsdk`
 * de 3nStar usa un UUID RFCOMM INTERNO propio. La PPT305BT (como casi todas
 * las ESC/POS genericas) escucha SOLO en el UUID SPP estandar
 * `00001101-0000-1000-8000-00805F9B34FB`, asi que con el SDK la conexion
 * fallaba siempre (`onfailed`) aunque la impresora estuviese encendida y
 * emparejada. Este cliente usa `BluetoothSocket` + UUID SPP estandar, que
 * es el patron que si funciono con la impresora del casino.
 *
 * Ver `docs/arquitectura/adr-004-bluetooth-printer.md`.
 */
@Singleton
class BluetoothSpp @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    companion object {
        /** UUID SPP estandar (Serial Port Profile). */
        val UUID_SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** Timeout de conexion segun ADR-004. */
        const val TIMEOUT_CONEXION_MS = 3_000L
    }

    private val adaptador: BluetoothAdapter?
        get() = BluetoothAdapter.getDefaultAdapter()

    /** El dispositivo tiene Bluetooth y el permiso `BLUETOOTH_CONNECT`. */
    fun disponible(): Boolean {
        val adapter = adaptador ?: return false
        if (!adapter.isEnabled) return false
        return tienePermiso()
    }

    /** El permiso de runtime (`BLUETOOTH_CONNECT` en Android 12+). */
    fun tienePermiso(): Boolean {
        val permiso = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            android.Manifest.permission.BLUETOOTH_CONNECT
        } else {
            android.Manifest.permission.BLUETOOTH
        }
        return ContextCompat.checkSelfPermission(context, permiso) == PackageManager.PERMISSION_GRANTED
    }

    /** Nombre a mostrar en el permiso de runtime. */
    fun permisoRuntime(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            android.Manifest.permission.BLUETOOTH_CONNECT
        } else {
            android.Manifest.permission.BLUETOOTH
        }

    /** Impresoras ya emparejadas con el dispositivo. */
    fun impresorasEmparejadas(): List<Impresora> {
        val adapter = adaptador ?: return emptyList()
        if (!tienePermiso()) return emptyList()
        return try {
            adapter.bondedDevices
                .map { Impresora(it.address, it.name ?: it.address) }
                .sortedBy { it.nombre }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    /**
     * Envia bytes a la impresora.
     *
     * La conexion se hace en un hilo aparte con timeout: `socket.connect()`
     * puede quedarse colgado varios segundos si la impresora esta apagada.
     */
    fun enviar(
        mac: String,
        bytes: ByteArray,
        timeoutMs: Long = TIMEOUT_CONEXION_MS,
    ): ResultadoImpresion {
        val adapter = adaptador ?: return ResultadoImpresion.Error("Este dispositivo no tiene Bluetooth")
        if (!tienePermiso()) {
            return ResultadoImpresion.Error("Falta el permiso de Bluetooth. Activalo para poder imprimir.")
        }
        if (!adapter.isEnabled) {
            return ResultadoImpresion.Error("El Bluetooth esta apagado. Enciendelo para poder imprimir.")
        }

        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(mac)
        } catch (e: IllegalArgumentException) {
            return ResultadoImpresion.Error("La direccion de la impresora no es valida")
        }

        var socket: BluetoothSocket? = null
        val executor = Executors.newSingleThreadExecutor()
        try {
            // Si hay un escaneo de undispositivos en curso, interrumpe el
            // discover y la conexion falla.
            try { adapter.cancelDiscovery() } catch (e: SecurityException) { }

            socket = device.createRfcommSocketToServiceRecord(UUID_SPP)

            val future = executor.submit<Boolean> {
                socket.connect()
                val out = socket.outputStream
                out.write(bytes)
                out.flush()
                true
            }

            val ok = try {
                future.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                future.cancel(true)
                return ResultadoImpresion.Error(
                    "La impresora no respondio a tiempo. Revisa que este encendida y emparejada."
                )
            } catch (e: ExecutionException) {
                // `Future.get()` NO lanza la excepcion de la tarea: la ENVUELVE
                // en ExecutionException. Un `socket.connect()` que falla con
                // IOException (impresora apagada, fuera de alcance, socket
                // cerrado) llega por ACA y no al `catch (e: IOException)` de
                // abajo. Sin este catch la excepcion subia hasta el hilo
                // principal y la app moria: en el POS eso deja al operador sin
                // pantalla a mitad de turno.
                val causa = e.cause
                return ResultadoImpresion.Error(
                    when (causa) {
                        is IOException -> "No se pudo conectar con la impresora: ${causa.message ?: "sin detalle"}"
                        is SecurityException -> "Falta el permiso de Bluetooth para imprimir"
                        else -> "Error al imprimir: ${causa?.message ?: e.message ?: "sin detalle"}"
                    }
                )
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return ResultadoImpresion.Error("La impresion fue interrumpida")
            } catch (e: IOException) {
                return ResultadoImpresion.Error(
                    "No se pudo conectar con la impresora: ${e.message ?: "sin detalle"}"
                )
            } catch (e: SecurityException) {
                return ResultadoImpresion.Error("Falta el permiso de Bluetooth para imprimir")
            }

            if (!ok) return ResultadoImpresion.Error("La impresora no confirmo la impresion")
            return ResultadoImpresion.Exito(bytes.size, device.name ?: mac)
        } catch (e: IOException) {
            return ResultadoImpresion.Error(
                "No se pudo conectar con la impresora: ${e.message ?: "sin detalle"}"
            )
        } catch (e: SecurityException) {
            return ResultadoImpresion.Error("Falta el permiso de Bluetooth para imprimir")
        } finally {
            try { socket?.close() } catch (e: IOException) { }
            executor.shutdown()
        }
    }
}
