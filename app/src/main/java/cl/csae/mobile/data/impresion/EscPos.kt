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

    /**
     * Ancho imprimible: 72 mm a 203 DPI (8 dots/mm) = 576 dots.
     *
     * OJO: la PPT305BT es de 80 mm de PAPEL, pero su cabezal imprime como
     * maximo **72 mm** (ficha tecnica: "Max Printing Width 72mm"; el manual
     * la da como ancho de etiqueta por defecto: 2.83" = 72 mm). Mandar un
     * raster de 640 dots (80 mm) hace que los 64 dots sobrantes se enreden
     * con la linea siguiente: el ticket sale como basura y lo que va al
     * final (el QR) no llega a imprimirse.
     */
    const val ANCHO_DOTS = 576

    /** DPI de la PPT305BT. */
    const val DPI = 203

    /** Bytes por linea del raster (576 dots / 8 bits). */
    const val BYTES_POR_LINEA = ANCHO_DOTS / 8

    /**
     * Filas por bloque de `GS v 0`.
     *
     * Un ticket con QR son ~765 filas. Mandarlas en un solo comando hacia que
     * la PPT305BT imprimiera la imagen y despues volcara el sobrante como texto
     * (medio metro de basura). 24 filas es exactamente lo que usa el SDK del
     * fabricante (3nStar `posprinterconnectandsendsdk`): su `rasterBmpToSendData`
     * manda un `GS v 0` por tira de 24 filas, con `yL = 24` y el resto en la ultima.
     */
    const val BLOQUE_FILAS = 24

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
        if (bitmap.width <= 0 || bitmap.height <= 0) return sinRaster()

        // Escala al ancho de la impresora preservando el aspect ratio.
        val escala = ANCHO_DOTS.toFloat() / bitmap.width.toFloat()
        val alto = Math.max(1, Math.round(bitmap.height * escala))
        val escalado = Bitmap.createScaledBitmap(bitmap, ANCHO_DOTS, alto, true)

        val bytes = aBytes(ANCHO_DOTS, alto) { x, y ->
            val pixel = escalado.getPixel(x, y)
            val lum = (0.299 * Color.red(pixel) +
                0.587 * Color.green(pixel) +
                0.114 * Color.blue(pixel)).toInt()
            lum < 128
        }

        if (escalado !== bitmap) escalado.recycle()
        return bytes
    }

    /**
     * Payload ESC/POS completo desde un raster logico.
     *
     * Es la parte PURA (sin `Bitmap`), asi se puede testear en JVM: el
     * encabezado del raster es justo donde se produce el error silencioso que
     * deja el ticket como basura.
     */
    fun aBytes(ancho: Int, alto: Int, esNegro: (x: Int, y: Int) -> Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        encabezado(out)

        val raster = rasterBytes(ancho, alto, esNegro)
        if (raster.all { it == 0.toByte() }) {
            // Todo blanco: no tiene sentido mandar un raster vacio.
            out.write(AVANZAR)
            out.write(CORTAR)
            return out.toByteArray()
        }

        val bytesPorLinea = (ancho + 7) / 8

        // GS v 0 m xL xH yL yH [datos]
        //
        // El byte `m` (modo) es OBLIGATORIO. Sin el, la impresora lee el `xL`
        // como si fuera el modo (72 = invalido), descarta el raster y trata los
        // ~50 KB siguientes como comandos: el ticket sale como basura y la
        // impresora gasta metros de papel. Medido con la PPT305BT.
        //
        // Ademas el raster va en BLOQUES de [BLOQUE_FILAS] filas, cada uno con su
        // propio encabezado. Con un solo `GS v 0` de 765 filas la PPT305BT
        // imprimia la imagen correcta y DESPUES volcaba el sobrante como texto
        // (otro medio metro de basura). Por bloques no le queda nada por
        // reinterpretar.
        var fila = 0
        while (fila < alto) {
            val filasBloque = minOf(BLOQUE_FILAS, alto - fila)
            val desde = fila * bytesPorLinea
            val hasta = desde + filasBloque * bytesPorLinea

            out.write(0x1D) // GS
            out.write(0x76) // v
            out.write(0x30) // 0
            out.write(0x00) // m = 0 (normal)
            out.write(bytesPorLinea and 0xFF) // xL
            out.write((bytesPorLinea shr 8) and 0xFF) // xH
            out.write(filasBloque and 0xFF) // yL
            out.write((filasBloque shr 8) and 0xFF) // yH
            out.write(raster, desde, hasta - desde)

            fila += filasBloque
        }

        out.write(AVANZAR)
        out.write(CORTAR)
        return out.toByteArray()
    }

    /** Payload sin raster: solo inicializa, avanza y corta. */
    private fun sinRaster(): ByteArray {
        val out = ByteArrayOutputStream()
        encabezado(out)
        out.write(AVANZAR)
        out.write(CORTAR)
        return out.toByteArray()
    }

    private fun encabezado(out: ByteArrayOutputStream) {
        out.write(INIT)
        out.write(CODEPAGE)
        out.write(CHARSET)
        out.write(FUENTE)
        out.write(ALINEAR_IZQUIERDA)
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
