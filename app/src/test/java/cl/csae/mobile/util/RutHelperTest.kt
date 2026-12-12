package cl.csae.mobile.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **F74b (2026-08-25):** tests del helper compartido RutHelper.
 * Mismo algoritmo que RutHelper.cs del backend. Si cualquiera de los
 * dos cambia, el otro debe cambiar en paralelo (defense in depth).
 */
class RutHelperTest {

    @Test
    fun `canonizar remueve puntos guion y espacios y uppercase`() {
        assertEquals("123456785", RutHelper.canonizar("12.345.678-5"))
        assertEquals("123456785", RutHelper.canonizar("12345678-5"))
        assertEquals("12345678K", RutHelper.canonizar("12.345.678-k"))
        assertEquals("", RutHelper.canonizar(""))
        assertEquals("123456785", RutHelper.canonizar("  12.345.678-5  "))
    }

    @Test
    fun `computePin devuelve los ultimos 4 digitos del cuerpo antes del DV`() {
        assertEquals("5678", RutHelper.computePin("12.345.678-5"))
        assertEquals("0001", RutHelper.computePin("11000001-4"))
        assertEquals("0001", RutHelper.computePin("1-9"))
        assertEquals("0000", RutHelper.computePin("X"))
    }

    @Test
    fun `computePin pads con ceros a la izquierda si el cuerpo tiene menos de 4 digitos`() {
        assertEquals("0001", RutHelper.computePin("1-9"))
        assertEquals("0012", RutHelper.computePin("12-3"))
        assertEquals("0123", RutHelper.computePin("123-4"))
        assertEquals("1234", RutHelper.computePin("1234-5"))
    }

    // ====================================================================
    // Port a csae-cloud (2026-10-21): canonizarConDv
    // ====================================================================

    @Test
    fun `canonizarConDv deja el RUT con guion que es como lo guarda csae cloud`() {
        // csae-cloud compara el RUT LITERAL contra la columna comensal.rut,
        // que se guarda sin puntos y con guion antes del DV.
        assertEquals("12345678-5", RutHelper.canonizarConDv("12345678-5"))
        assertEquals("12345678-5", RutHelper.canonizarConDv("12.345.678-5"))
        assertEquals("12345678-5", RutHelper.canonizarConDv("12 345 678-5"))
        assertEquals("12345678-5", RutHelper.canonizarConDv("  12.345.678-5  "))
    }

    @Test
    fun `canonizarConDv sube el DV K a mayusculas`() {
        assertEquals("22000015-K", RutHelper.canonizarConDv("22.000.015-k"))
    }

    @Test
    fun `canonizarConDv deja intacto lo que no parece un RUT`() {
        assertEquals("", RutHelper.canonizarConDv(""))
        // Sin guion el ultimo caracter es el DV: se inserta el guion, porque el
        // backend compara el RUT LITERAL contra `comensal.rut` (canonico con
        // guion) y "123456785" no encontraria a nadie.
        assertEquals("12345678-5", RutHelper.canonizarConDv("123456785"))
        // El DV tiene que ser un digito o una K: "abc-1" no es un RUT, asi
        // que se devuelve tal cual (en mayusculas, como hace canonizar).
        assertEquals("ABC-1", RutHelper.canonizarConDv("abc-1"))
    }
}
