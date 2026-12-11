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
    fun `el ancho de la impresora es 576 dots (72 mm a 203 DPI)`() {
        // La PPT305BT imprime como maximo 72 mm, no 80: con 640 dots el
        // sobrante se enreda con la linea siguiente y el ticket sale basura.
        assertEquals(576, EscPos.ANCHO_DOTS)
        assertEquals(72, EscPos.BYTES_POR_LINEA)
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

    @Test
    fun `el encabezado del raster lleva el modo m despues de GS v 0`() {
        // 16 dots de ancho = 2 bytes por linea; 2 filas.
        val payload = EscPos.aBytes(16, 2) { x, y -> x == 0 && y == 0 }

        // INIT(2) + CODEPAGE(3) + CHARSET(3) + FUENTE(3) + ALINEAR(3) = 14.
        val i = 14
        assertEquals(0x1D.toByte(), payload[i])     // GS
        assertEquals(0x76.toByte(), payload[i + 1]) // v
        assertEquals(0x30.toByte(), payload[i + 2]) // 0
        assertEquals(0x00.toByte(), payload[i + 3]) // m = 0 (modo): OBLIGATORIO
        assertEquals(2.toByte(), payload[i + 4])    // xL = 16 / 8
        assertEquals(0.toByte(), payload[i + 5])    // xH
        assertEquals(2.toByte(), payload[i + 6])    // yL = 2 filas
        assertEquals(0.toByte(), payload[i + 7])    // yH

        // Lo que sigue es el raster (xL * alto) y despues AVANZAR(3) + CORTAR(3).
        val raster = payload.copyOfRange(i + 8, payload.size - 6)
        assertEquals(2 * 2, raster.size)
    }

    @Test
    fun `un raster todo blanco no manda imagen, solo avanza y corta`() {
        val payload = EscPos.aBytes(16, 2) { _, _ -> false }
        // 14 de encabezado + 3 de AVANZAR + 3 de CORTAR: sin GS v 0.
        assertEquals(20, payload.size)
        assertTrue(payload.none { it == 0x76.toByte() })
    }

    @Test
    fun `un raster alto se parte en tiras de 24 filas como el SDK de 3nStar`() {
        // 300 filas -> 12 tiras de 24 + 1 de 12. Cada tira lleva su propio GS v 0.
        val payload = EscPos.aBytes(16, 300) { x, y -> x == 0 && y == 0 }

        val esperado = 14 + (12 * (8 + 2 * 24)) + (8 + 2 * 12) + 6
        assertEquals(esperado, payload.size)

        // La primera tira declara 24 filas en su yL.
        assertEquals(24.toByte(), payload[14 + 6])
        // La segunda arranca despues de la primera y tambien declara 24.
        val segunda = 14 + 8 + 2 * 24
        assertEquals(0x1D.toByte(), payload[segunda])
        assertEquals(24.toByte(), payload[segunda + 6])
        // La ultima declara las 12 que sobran.
        val ultima = 14 + 12 * (8 + 2 * 24)
        assertEquals(12.toByte(), payload[ultima + 6])
    }
}
