package cl.csae.mobile.ui.impresion

import cl.csae.mobile.util.NegocioClock
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

private val FORMATO_COMPROBANTE: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")

/**
 * **Impresion de tickets (2026-10-22):** formatea la fecha del consumo para
 * el comprobante ("22-10-2026 13:45").
 *
 * Acepta el instante ISO-8601 que manda el backend ("2026-10-21T15:30:00Z") y
 * lo muestra en hora de Chile (es la hora que ve el comensal). Si la fecha no
 * viene o no se puede entender, usa la hora actual: es mejor imprimir una
 * hora aproximada que no imprimir nada.
 */
internal fun formatearFechaComprobante(fecha: String?): String {
    val instante = fecha?.let { parsearInstante(it) } ?: Instant.now()
    return FORMATO_COMPROBANTE.withZone(NegocioClock.ZONA).format(instante)
}

/** Convierte el texto de fecha del backend a instante (null si no se entiende). */
private fun parsearInstante(texto: String): Instant? {
    val limpio = texto.trim()
    if (limpio.isEmpty()) return null
    return runCatching { Instant.parse(limpio) }
        .recoverCatching { OffsetDateTime.parse(limpio).toInstant() }
        .recoverCatching {
            LocalDateTime.parse(limpio.replace(' ', 'T')).atZone(NegocioClock.ZONA).toInstant()
        }
        .getOrNull()
}
