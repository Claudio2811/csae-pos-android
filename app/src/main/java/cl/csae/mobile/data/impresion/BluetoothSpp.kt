package cl.csae.mobile.data.impresion

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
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

        /** Timeout del envio: un comprobante con QR son ~50 KB por trozos. */
        const val TIMEOUT_ENVIO_MS = 30_000L

        /** Bytes por write(): el buffer del socket RFCOMM es mucho mas chico que un ticket. */
        const val TROZO_BYTES = 1024

        /**
         * Pausa entre trozos: marca el RITMO de envio.
         *
         * La PPT305BT imprime a 70 mm/s, o sea ~560 filas/s = ~40 KB/s de raster.
         * Mandandole a ~83 KB/s (12 ms por KB) se le llenaba el buffer: imprimia
         * el ticket y despues volvia a interpretar lo que habia quedado dentro
         * (basura y hasta un segundo QR). A 50 ms por KB el envio queda en
         * ~20 KB/s, por debajo de lo que la impresora puede consumir.
         */
        const val PAUSA_ENTRE_TROZOS_MS = 50L

        /** Pausa antes de cerrar el socket: si no, se pierde el final (el QR). */
        const val PAUSA_ANTES_DE_CERRAR_MS = 250L

        private const val TAG = "CSAE/print"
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
            val canal = socket ?: return ResultadoImpresion.Error("No se pudo abrir el socket de la impresora")

            // 1) Conexion, con timeout corto: si la impresora esta apagada el
            //    POS no se queda colgado esperando.
            val fConectar = executor.submit<Boolean> { canal.connect(); true }
            val errorConexion = esperar(fConectar, timeoutMs, esConexion = true)
            if (errorConexion != null) return errorConexion

            // 2) Envio POR TROZOS. Un comprobante con QR son ~50 KB y el buffer
            //    del socket RFCOMM es mucho mas chico: un solo write() de ese
            //    tamaño pierde bytes, la impresora se desincroniza y el ticket
            //    sale como basura (sin el QR del final).
            volcarDiagnostico(bytes)
            Log.i(TAG, "enviando ${bytes.size} bytes a $mac en trozos de $TROZO_BYTES")
            val fEnviar = executor.submit<Boolean> {
                val out = canal.outputStream
                var offset = 0
                while (offset < bytes.size) {
                    val n = minOf(TROZO_BYTES, bytes.size - offset)
                    out.write(bytes, offset, n)
                    out.flush()
                    offset += n
                    if (offset < bytes.size) Thread.sleep(PAUSA_ENTRE_TROZOS_MS)
                }
                true
            }
            val errorEnvio = esperar(fEnviar, TIMEOUT_ENVIO_MS, esConexion = false)
            if (errorEnvio != null) return errorEnvio

            return ResultadoImpresion.Exito(bytes.size, device.name ?: mac)
        } catch (e: IOException) {
            return ResultadoImpresion.Error(
                "No se pudo conectar con la impresora: ${e.message ?: "sin detalle"}"
            )
        } catch (e: SecurityException) {
            return ResultadoImpresion.Error("Falta el permiso de Bluetooth para imprimir")
        } finally {
            // Pausa antes de cerrar: si el socket se cierra apenas se termina de
            // escribir, la impresora puede perder el final del ticket (el QR va
            // al final).
            try { Thread.sleep(PAUSA_ANTES_DE_CERRAR_MS) } catch (e: InterruptedException) { }
            try { socket?.close() } catch (e: IOException) { }
            executor.shutdown()
        }
    }

    /**
     * Guarda el ultimo payload enviado para poder inspeccionarlo.
     *
     * El papel no se puede "leer" desde la app: cuando un ticket sale mal, lo
     * unico que permite saber QUE se mando es el payload. Queda en el directorio
     * externo de la app (`ultimo-payload.bin`) y se sobrescribe en cada impresion.
     * Nunca puede romper la impresion: si falla, se ignora.
     */
    private fun volcarDiagnostico(bytes: ByteArray) {
        try {
            val dir = context.getExternalFilesDir(null) ?: return
            val archivo = java.io.File(dir, "ultimo-payload.bin")
            archivo.writeBytes(bytes)
            Log.i(TAG, "payload de diagnostico en ${archivo.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "no se pudo guardar el payload de diagnostico: ${e.message}")
        }
    }

    /**
     * Espera un `Future` y traduce sus fallos a un [ResultadoImpresion.Error].
     * Devuelve `null` si la tarea termino bien.
     *
     * `Future.get()` NO lanza la excepcion de la tarea: la ENVUELVE en
     * `ExecutionException`. Un `socket.connect()` que falla con IOException
     * (impresora apagada, fuera de alcance, socket cerrado) llega por ahi; sin
     * este catch la excepcion subia hasta el hilo principal y la app moria.
     */
    private fun esperar(
        future: Future<Boolean>,
        timeoutMs: Long,
        esConexion: Boolean,
    ): ResultadoImpresion.Error? = try {
        val ok = future.get(timeoutMs, TimeUnit.MILLISECONDS)
        if (ok) null else ResultadoImpresion.Error("La impresora no confirmo la impresion")
    } catch (e: TimeoutException) {
        future.cancel(true)
        ResultadoImpresion.Error(
            if (esConexion) {
                "La impresora no respondio a tiempo. Revisa que este encendida y emparejada."
            } else {
                "La impresora dejo de responder mientras se enviaba el ticket."
            }
        )
    } catch (e: ExecutionException) {
        val causa = e.cause
        ResultadoImpresion.Error(
            when (causa) {
                is IOException -> "No se pudo conectar con la impresora: ${causa.message ?: "sin detalle"}"
                is SecurityException -> "Falta el permiso de Bluetooth para imprimir"
                else -> "Error al imprimir: ${causa?.message ?: e.message ?: "sin detalle"}"
            }
        )
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        ResultadoImpresion.Error("La impresion fue interrumpida")
    }
}
