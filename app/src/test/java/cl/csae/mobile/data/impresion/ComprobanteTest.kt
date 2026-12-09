package cl.csae.mobile.data.impresion

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests del comprobante: el desglose de IVA tiene que cuadrar con lo que
 * cobra el backend (que cobra `precio`, sin recalcular nada).
 */
class ComprobanteTest {

    private fun comprobante(
        precio: Long = 6000,
        ivaIncluido: Boolean = true,
        id: String = "csm-123",
    ) = Comprobante(
        consumoId = id,
        fecha = "22-10-2026 13:45",
        casinoNombre = "Casino Industrial Salamanca SpA",
        comensalNombre = "Juan Perez Gonzalez",
        comensalRut = "12.345.678-5",
        empresaNombre = "Minera Salamanca Ltda",
        empresaRut = "76.123.456-7",
        contratoNumero = "CTO-2026-001",
        servicioNombre = "Almuerzo",
        precio = precio,
        ivaIncluido = ivaIncluido,
    )

    @Test
    fun `con IVA incluido el neto es el precio dividido por 1_19`() {
        val c = comprobante(precio = 6000, ivaIncluido = true)
        assertEquals(5042L, c.neto)
        assertEquals(958L, c.iva)
    }

    @Test
    fun `el total es siempre el precio que cobra el backend`() {
        assertEquals(6000L, comprobante(ivaIncluido = true).total)
        assertEquals(6000L, comprobante(ivaIncluido = false).total)
    }

    @Test
    fun `neto mas IVA da el total cuando el IVA viene incluido`() {
        listOf(3500L, 5000L, 5500L, 6000L, 12345L).forEach { precio ->
            val c = comprobante(precio = precio, ivaIncluido = true)
            assertEquals(precio, c.neto + c.iva)
        }
    }

    @Test
    fun `sin IVA incluido el precio es el neto`() {
        val c = comprobante(precio = 6000, ivaIncluido = false)
        assertEquals(6000L, c.neto)
        assertEquals(1140L, c.iva)
    }

    @Test
    fun `el QR lleva el payload de consumo`() {
        assertEquals("csae:consumir:csm-123", comprobante(id = "csm-123").payloadQr)
    }

    @Test
    fun `los montos se formatean en CLP`() {
        assertEquals("$6.000", formatearClp(6000))
        assertEquals("$0", formatearClp(0))
    }

    @Test
    fun `el RUT se formatea con puntos`() {
        assertEquals("12.345.678-5", formatearRut("12345678-5"))
        assertEquals("9.876.543-2", formatearRut("9876543-2"))
    }

    @Test
    fun `un RUT ya formateado no se toca`() {
        assertEquals("12.345.678-5", formatearRut("12.345.678-5"))
    }

    @Test
    fun `un RUT raro se devuelve tal cual`() {
        assertEquals("abc", formatearRut("abc"))
        assertEquals("", formatearRut(""))
    }
}
