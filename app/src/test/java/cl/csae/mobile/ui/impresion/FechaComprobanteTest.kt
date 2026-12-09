package cl.csae.mobile.ui.impresion

import cl.csae.mobile.util.NegocioClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * **Impresion de tickets (2026-10-22):** la fecha del comprobante.
 *
 * El backend manda el instante en ISO-8601 UTC ("2026-10-21T15:30:00Z") y el
 * comprobante va con la hora que ve el comensal (hora de Chile).
 */
class FechaComprobanteTest {

    private val patron = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")

    @Test
    fun `el instante UTC se muestra en hora de Chile`() {
        val instante = Instant.parse("2026-10-21T15:30:00Z")
        val esperado = LocalDateTime.ofInstant(instante, NegocioClock.ZONA).format(patron)

        assertEquals(esperado, formatearFechaComprobante("2026-10-21T15:30:00Z"))
    }

    @Test
    fun `el formato es dd-MM-yyyy con hora de 24 horas`() {
        val salida = formatearFechaComprobante("2026-10-21T15:30:00Z")

        assertTrue(salida, salida.matches(Regex("""\d{2}-\d{2}-\d{4} \d{2}:\d{2}""")))
    }

    @Test
    fun `una fecha sin zona se interpreta como hora de Chile`() {
        assertEquals("21-10-2026 15:30", formatearFechaComprobante("2026-10-21 15:30:00"))
        assertEquals("21-10-2026 15:30", formatearFechaComprobante("2026-10-21T15:30:00"))
    }

    @Test
    fun `sin fecha usa la hora actual`() {
        val ahora = LocalDateTime.now(NegocioClock.ZONA).format(patron)

        assertEquals(ahora, formatearFechaComprobante(null))
        assertEquals(ahora, formatearFechaComprobante(""))
    }

    @Test
    fun `una fecha que no se entiende usa la hora actual`() {
        val ahora = LocalDateTime.now(NegocioClock.ZONA).format(patron)

        assertEquals(ahora, formatearFechaComprobante("no es una fecha"))
    }
}
