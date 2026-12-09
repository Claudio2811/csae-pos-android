package cl.csae.mobile.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * **Port a csae-cloud (2026-10-21):** tests del reloj del negocio.
 *
 * La app tiene que contar el dia EXACTAMENTE como lo cuenta el backend
 * (`src/lib/fecha.ts` -> `businessDayCL`), porque la regla del producto es
 * "un comensal, un servicio por dia" y si la app y el backendaran en dias
 * distintos el operador ve un error sin entender por que.
 *
 * ## La regla de Chile
 *
 * Chile continental usa UTC-3 (CLST) del primer sabado de septiembre al
 * primer sabado de abril, y UTC-4 (CLT) de abril a septiembre. Ojo: el
 * verano chileno es UTC-4, al reves de la mayoria del hemisferio norte.
 *
 * ## Por que no usar el offset del dispositivo
 *
 * El telefono puede estar en otra zona horaria (un operador que viaja, o
 * un dispositivo mal configurado). El dia de negocio SIEMPRE es el de
 * Chile, no el del dispositivo. Por eso el helper usa
 * `ZoneId.of("America/Santiago")` en vez de la zona del dispositivo.
 */
class NegocioClockTest {

    @Test
    fun `dia de negocio usa la fecha de Chile, no la de UTC`() {
        // 2026-10-21 23:30 UTC -> en Chile (UTC-3) es las 20:30 del mismo dia.
        val instante = Instant.parse("2026-10-21T23:30:00Z")
        assertEquals("2026-10-21", NegocioClock.diaDeNegocio(instante))

        // 2026-10-22 02:30 UTC -> en Chile (UTC-3) sigue siendo 21 de octubre.
        val instante2 = Instant.parse("2026-10-22T02:30:00Z")
        assertEquals("2026-10-21", NegocioClock.diaDeNegocio(instante2))
    }

    @Test
    fun `dia de negocio cambia a medianoche hora de Chile`() {
        // 2026-10-22 02:59 UTC = 21 oct 23:59 en Chile -> todavia 21.
        assertEquals("2026-10-21", NegocioClock.diaDeNegocio(Instant.parse("2026-10-22T02:59:00Z")))
        // 2026-10-22 03:00 UTC = 22 oct 00:00 en Chile -> ya es 22.
        assertEquals("2026-10-22", NegocioClock.diaDeNegocio(Instant.parse("2026-10-22T03:00:00Z")))
    }

    @Test
    fun `dia de negocio respeta el horario de verano chileno con UTC menos 3`() {
        // En OCTUBRE Chile esta en UTC-3 (CLST). OJO con la aritmetica:
        // 01:30 UTC MENOS 3 horas son las 22:30 del dia ANTERIOR.
        // 2026-10-22 01:30 UTC -> 21 oct 22:30 en Chile -> sigue siendo 21.
        assertEquals("2026-10-21", NegocioClock.diaDeNegocio(Instant.parse("2026-10-22T01:30:00Z")))
        // 2026-10-22 03:00 UTC -> 22 oct 00:00 en Chile -> ya es 22.
        assertEquals("2026-10-22", NegocioClock.diaDeNegocio(Instant.parse("2026-10-22T03:00:00Z")))
        // 2026-10-21 23:30 UTC -> 21 oct 20:30 en Chile -> mismo dia.
        assertEquals("2026-10-21", NegocioClock.diaDeNegocio(Instant.parse("2026-10-21T23:30:00Z")))
    }

    @Test
    fun `dia de negocio respeta el horario de invierno chileno con UTC menos 4`() {
        // En JULIO Chile esta en UTC-4 (CLT). 02:30 UTC MENOS 4 horas son
        // las 22:30 del dia ANTERIOR.
        // 2026-07-15 02:30 UTC -> 14 jul 22:30 en Chile -> sigue siendo 14.
        assertEquals("2026-07-14", NegocioClock.diaDeNegocio(Instant.parse("2026-07-15T02:30:00Z")))
        // 2026-07-15 03:30 UTC -> 14 jul 23:30 en Chile -> sigue siendo 14.
        assertEquals("2026-07-14", NegocioClock.diaDeNegocio(Instant.parse("2026-07-15T03:30:00Z")))
        // 2026-07-15 04:30 UTC -> 15 jul 00:30 en Chile -> ya es 15.
        assertEquals("2026-07-15", NegocioClock.diaDeNegocio(Instant.parse("2026-07-15T04:30:00Z")))
    }

    @Test
    fun `instanteUtc devuelve ISO 8601 con Z para que el backend lo convierta a hora de Chile`() {
        val iso = NegocioClock.instanteUtc(Instant.parse("2026-10-21T15:30:00Z"))
        assertEquals("2026-10-21T15:30:00Z", iso)
        // Con 'Z' al final: el backend detecta el sufijo y lo convierte
        // (ver parseFechaCliente en src/lib/fecha.ts).
        assertTrue("el instante debe terminar en Z", iso.endsWith("Z"))
        assertTrue("el instante no debe llevar espacio", !iso.contains(" "))
    }
}
