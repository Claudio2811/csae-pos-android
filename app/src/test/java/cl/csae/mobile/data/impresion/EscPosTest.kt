package cl.csae.mobile.data.impresion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests del raster ESC/POS (la parte pura, sin Android).
 *
 * El bitmap se dibuja en la app, pero el empaquetado de bits es donde se
 * producian los errores silenciosos: un MSB/LSB invertido produce un
 * ticket con el texto ilegible o el QR que no escanea.
 */
class EscPosTest {

    @Test
    fun `el raster mide bytes por linea por alto`() {
        val raster = EscPos.rasterBytes(16, 3) { _, _ -> false }
        assertEquals((16 + 7) / 8 * 3, raster.size)
    }

    @Test
    fun `el ancho de la impresora es 640 dots a 203 DPI`() {
        assertEquals(640, EscPos.ANCHO_DOTS)
        assertEquals(80, EscPos.BYTES_POR_LINEA)
    }

    @Test
    fun `el pixel mas a la izquierda es el bit mas alto`() {
        val raster = EscPos.rasterBytes(8, 1) { x, _ -> x == 0 }
        assertEquals(0x80.toByte(), raster[0])
    }

    @Test
    fun `el ultimo pixel de un byte va en el bit menos alto`() {
        val raster = EscPos.rasterBytes(8, 1) { x, _ -> x == 7 }
        assertEquals(0x01.toByte(), raster[0])
    }

    @Test
    fun `varios pixeles se empaquetan en el mismo byte`() {
        val raster = EscPos.rasterBytes(8, 1) { x, _ -> x == 0 || x == 3 }
        // 1000_0000 or 0001_0000 = 1001_0000
        assertEquals(0x90.toByte(), raster[0])
    }

    @Test
    fun `cada linea del raster empieza en su propio byte`() {
        val raster = EscPos.rasterBytes(8, 2) { _, y -> y == 1 }
        assertEquals(0x00.toByte(), raster[0])
        assertEquals(0xFF.toByte(), raster[1])
    }

    @Test
    fun `un ancho que no es multiplo de 8 no se desborda`() {
        val raster = EscPos.rasterBytes(20, 1) { x, _ -> x == 19 }
        assertEquals(3, raster.size)
        // El pixel 19 cae en el byte 2 (19/8) y, dentro de ese byte, en el
        // bit 4 (7 - 19%8): mascara 0001_0000.
        assertEquals(0x10.toByte(), raster[2])
    }

    @Test
    fun `un raster completamente blanco no tiene bits`() {
        val raster = EscPos.rasterBytes(64, 4) { _, _ -> false }
        assertTrue(raster.all { it == 0.toByte() })
    }
}
