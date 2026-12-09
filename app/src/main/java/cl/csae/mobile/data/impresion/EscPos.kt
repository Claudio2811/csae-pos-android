package cl.csae.mobile.data.impresion

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream

/**
 * Comandos ESC/POS para la impresora termica Bluetooth 3nStar PPT305BT.
 *
 * **Por que raster y no texto:** el comprobante se dibuja completo en un
 * Bitmap (texto + QR) y despues se convierte a un raster 1-bit. Asi no
 * importa el code page de la impresora ni el charset: los acentos y la
 * tilde salen bien ("Almuerzo", "Perez", "N" con virgulilla) sin tocar
 * `ESC t`. Es el mismo criterio que usa la app de ParkSur con esta
 * impresora (`EscPosConverter`).
 *
 * **Por que NO el SDK del fabricante:** el JAR `posprinterconnectandsendsdk`
 * de 3nStar usa un UUID RFCOMM interno propio, y la PPT305BT (como el 99%
 * de las ESC/POS genericas) escucha SOLO en el UUID SPP estandar
 * `00001101-0000-1000-8000-00805F9B34FB`. Con el SDK, `connectBtPort` fallaba
 * siempre con la misma MAC. La conexion va directo por `BluetoothSocket`
 * (ver `BluetoothSpp`).
 *
 * Referencia de comandos:
 *  - ESC @        reset
 *  - GS v 0       raster bit image (modo normal)
 *  - ESC d 4      avanzar 4 lineas (espacio para el corte)
 *  - GS V 0       corte completo
 */
object EscPos {

    /** Ancho imprimible: 80 mm a 203 DPI = 640 dots. */
    const val ANCHO_DOTS = 640

    /** DPI de la PPT305BT. */
    const val DPI = 203

    /** Bytes por linea del raster (640 dots / 8 bits). */
    const val BYTES_POR_LINEA = ANCHO_DOTS / 8

    private val INIT = byteArrayOf(0x1B, 0x40) // ESC @
    private val CODEPAGE = byteArrayOf(0x1B, 0x74, 0x00) // ESC t 0 (PC437)
    private val CHARSET = byteArrayOf(0x1B, 0x52, 0x00) // ESC R 0 (USA)
    private val FUENTE = byteArrayOf(0x1D, 0x21, 0x00) // GS ! 0 (tamano normal)
    private val ALINEAR_IZQUIERDA = byteArrayOf(0x1B, 0x61, 0x00) // ESC a 0
    private val AVANZAR = byteArrayOf(0x1B, 0x64, 0x04) // ESC d 4
    private val CORTAR = byteArrayOf(0x1D, 0x56, 0x30) // GS V 0 (corte completo)

    /**
     * Convierte un bitmap a un payload ESC/POS listo para enviar.
     *
     * Pasos: init -> escalar al ancho de la impresora -> 1 bit por pixel
     * (umbral por luminancia) -> empaquetar en `GS v 0` -> avanzar -> cortar.
     */
    fun aBytes(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(INIT)
        out.write(CODEPAGE)
        out.write(CHARSET)
        out.write(FUENTE)
        out.write(ALINEAR_IZQUIERDA)

        if (bitmap.width <= 0 || bitmap.height <= 0) {
            // Bitmap vacio: no enviamos raster, solo cortamos.
            out.write(AVANZAR)
            out.write(CORTAR)
            return out.toByteArray()
        }

        // Escala al ancho de la impresora preservando el aspect ratio.
        val escala = ANCHO_DOTS.toFloat() / bitmap.width.toFloat()
        val alto = Math.max(1, Math.round(bitmap.height * escala))
        val escalado = Bitmap.createScaledBitmap(bitmap, ANCHO_DOTS, alto, true)

        val raster = rasterBytes(ANCHO_DOTS, alto) { x, y ->
            val pixel = escalado.getPixel(x, y)
            val lum = (0.299 * Color.red(pixel) +
                0.587 * Color.green(pixel) +
                0.114 * Color.blue(pixel)).toInt()
            lum < 128
        }

        if (escalado !== bitmap) escalado.recycle()

        if (raster.all { it == 0.toByte() }) {
            // Todo blanco: no tiene sentido mandar un raster vacio.
            out.write(AVANZAR)
            out.write(CORTAR)
            return out.toByteArray()
        }

        // GS v 0 m xL xH yL yH [datos]
        out.write(0x1D)
        out.write(0x76)
        out.write(0x30) // modo normal
        out.write(BYTES_POR_LINEA and 0xFF)
        out.write((BYTES_POR_LINEA shr 8) and 0xFF)
        out.write(alto and 0xFF)
        out.write((alto shr 8) and 0xFF)
        out.write(raster)

        out.write(AVANZAR)
        out.write(CORTAR)
        return out.toByteArray()
    }

    /**
     * Raster 1-bit (1 = negro), MSB primero, [ancho x alto] pixeles.
     *
     * Se separa de la parte que usa `Bitmap` para que sea testeable en
     * JVM (los tests unitarios no corren Android).
     *
     * @param esNegro devuelve `true` si el pixel (x, y) es negro.
     */
    fun rasterBytes(ancho: Int, alto: Int, esNegro: (x: Int, y: Int) -> Boolean): ByteArray {
        val bytesPorLinea = (ancho + 7) / 8
        val datos = ByteArray(bytesPorLinea * alto)
        for (y in 0 until alto) {
            for (x in 0 until ancho) {
                if (!esNegro(x, y)) continue
                val idx = y * bytesPorLinea + (x / 8)
                if (idx in datos.indices) {
                    // MSB primero: el bit 7 es el pixel de la izquierda.
                    datos[idx] = (datos[idx].toInt() or (1 shl (7 - (x % 8)))).toByte()
                }
            }
        }
        return datos
    }
}
