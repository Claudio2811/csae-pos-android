package cl.csae.mobile.data.impresion

import android.graphics.Bitmap
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orquesta la impresion de un comprobante: arma el bitmap, lo convierte a
 * ESC/POS y lo manda a la impresora Bluetooth.
 *
 * Reglas de ADR-004:
 *  - timeout de conexion: 3 s;
 *  - hasta 3 intentos antes de darle error al operador;
 *  - el error al operador tiene que ser entendible ("la impresora esta
 *    apagada", "no hay impresora configurada"), nunca un codigo interno.
 */
@Singleton
class ImpresionRepository @Inject constructor(
    private val bluetooth: BluetoothSpp,
    private val preferencias: PreferenciasImpresora,
) {

    companion object {
        /** Intentos totales antes de reportar fallo (ADR-004). */
        const val INTENTOS = 3

        /** Espera entre reintentos. */
        const val PAUSA_ENTRE_INTENTOS_MS = 800L
    }

    /** Impresoras emparejadas disponibles para elegir. */
    fun impresorasEmparejadas(): List<Impresora> = bluetooth.impresorasEmparejadas()

    /** MAC de la impresora configurada. */
    suspend fun macConfigurada(): String? = preferencias.mac()

    suspend fun guardarImpresora(mac: String) = preferencias.guardarMac(mac)

    /** El bluetooth esta listo para imprimir (adaptador + permiso). */
    fun disponible(): Boolean = bluetooth.disponible()

    fun permisoRequerido(): String = bluetooth.permisoRuntime()

    /**
     * Imprime el comprobante de un consumo en la impresora configurada.
     */
    suspend fun imprimir(comprobante: Comprobante): ResultadoImpresion {
        val bytes = try {
            EscPos.aBytes(ComprobanteRenderer.render(comprobante))
        } catch (e: Exception) {
            return ResultadoImpresion.Error("No se pudo preparar el comprobante: ${e.message}")
        }

        return enviarDetectando(bytes)
    }

    /**
     * Imprime un ticket de prueba: sirve para validar la conexion con la
     * impresora sin gastar un consumo real.
     */
    suspend fun imprimirPrueba(mac: String? = null): ResultadoImpresion {
        val comprobante = Comprobante(
            consumoId = "prueba",
            fecha = "22-10-2026 13:00",
            casinoNombre = "CSAE - Impresora",
            comensalNombre = "Prueba de impresion",
            comensalRut = "00.000.000-0",
            empresaNombre = "Prueba de impresion",
            servicioNombre = "PRUEBA",
            precio = 0,
            ivaIncluido = false,
        )
        val bytes = try {
            EscPos.aBytes(ComprobanteRenderer.render(comprobante))
        } catch (e: Exception) {
            return ResultadoImpresion.Error("No se pudo preparar la prueba: ${e.message}")
        }
        return if (mac.isNullOrBlank()) enviarDetectando(bytes) else enviarConReintentos(mac, bytes)
    }

    /**
     * Imprime detectando sola cual es la impresora conectada.
     *
     * El operador no elige: se prueban las emparejadas en orden de preferencia
     * (la configurada primero, despues las que por nombre parecen impresora y
     * al final el resto) y se usa la primera que acepte la conexion SPP. Esa
     * queda guardada como la configurada para la proxima vez.
     *
     * Se corta la busqueda cuando el fallo no se arregla probando otra
     * impresora (permisos, Bluetooth apagado) o cuando ya se empezo a enviar
     * algo: seguir probando imprimiria dos veces.
     */
    private suspend fun enviarDetectando(bytes: ByteArray): ResultadoImpresion {
        val macs = candidatas()
        if (macs.isEmpty()) {
            return ResultadoImpresion.Error(
                "No hay ninguna impresora emparejada con este dispositivo."
            )
        }

        var ultimo = ResultadoImpresion.Error(
            "No se pudo conectar con ninguna de las impresoras emparejadas."
        )
        for (mac in macs) {
            when (val r = bluetooth.enviar(mac, bytes)) {
                is ResultadoImpresion.Exito -> {
                    // Solo se guarda si NO habia ninguna configurada: si el
                    // operador ya eligio una, la autodeteccion no debe
                    // pisasela (con dos impresoras en el local, la preferencia
                    // cambiaria sola en cada impresion).
                    if (preferencias.mac() == null) preferencias.guardarMac(mac)
                    return r
                }
                is ResultadoImpresion.Error -> {
                    ultimo = r
                    val noSeguir = r.mensaje.startsWith("Falta el permiso") ||
                        r.mensaje.startsWith("El Bluetooth esta apagado") ||
                        r.mensaje.startsWith("La impresora dejo de responder")
                    if (noSeguir) return r
                }
            }
        }
        return ultimo
    }

    /**
     * Candidatas en orden de preferencia: la configurada, despues las que por
     * nombre parecen impresora termica y al final el resto de las emparejadas.
     */
    private suspend fun candidatas(): List<String> {
        val emparejadas = bluetooth.impresorasEmparejadas()
        val configurada = preferencias.mac()
        val resto = emparejadas.filter { it.mac != configurada }
        val ordenadas = buildList {
            emparejadas.firstOrNull { it.mac == configurada }?.let { add(it) }
            addAll(resto.filter { pareceImpresora(it) })
            addAll(resto.filterNot { pareceImpresora(it) })
        }
        return ordenadas.map { it.mac }
    }

    /**
     * Heuristica por nombre: las termicas Bluetooth suelen anunciarse con el
     * nombre de firmware ("4B-2033PA-79BA") o con la marca/modelo.
     */
    private fun pareceImpresora(i: Impresora): Boolean {
        val n = i.nombre.lowercase()
        return n.contains("print") || n.contains("pos") || n.contains("3nstar") ||
            n.contains("ppt") || n.contains("tp-") || n.contains("star") ||
            Regex("\\d{2}pa").containsMatchIn(n)
    }

    private suspend fun enviarConReintentos(mac: String, bytes: ByteArray): ResultadoImpresion {
        var ultimoError: ResultadoImpresion.Error? = null
        for (intento in 1..INTENTOS) {
            when (val r = bluetooth.enviar(mac, bytes)) {
                is ResultadoImpresion.Exito -> return r
                is ResultadoImpresion.Error -> {
                    ultimoError = r
                    // No reintentar si el problema es de permisos o de
                    // configuracion: no va a cambiar solo.
                    if (r.mensaje.startsWith("Falta el permiso") ||
                        r.mensaje.startsWith("El Bluetooth esta apagado")
                    ) {
                        return r
                    }
                    if (intento < INTENTOS) delay(PAUSA_ENTRE_INTENTOS_MS)
                }
            }
        }
        return ultimoError ?: ResultadoImpresion.Error("No se pudo imprimir")
    }
}

/** Convierte un bitmap a ESC/POS (usado por los tests y por el repositorio). */
fun bitmapABytesEscPos(bitmap: Bitmap): ByteArray = EscPos.aBytes(bitmap)
