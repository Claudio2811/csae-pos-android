package cl.csae.mobile.data.impresion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import cl.csae.mobile.data.qr.QrEncoder

/**
 * Dibuja el comprobante de consumo como bitmap listo para convertir a
 * ESC/POS (ver [EscPos]).
 *
 * Por que bitmap y no texto ESC/POS directo: el comprobante tiene acentos
 * ("Almuerzo", "Perez", tilde), y el code page de la impresora no los
 * soporta de forma confiable. Rasterizando todo, el texto sale tal cual.
 *
 * Medidas en "dots" (1 dot = 1/203 pulgadas). El ancho util de una
 * impresora de 80 mm es de 640 dots.
 */
object ComprobanteRenderer {

    const val ANCHO = EscPos.ANCHO_DOTS

    private const val MARGEN = 24
    private const val ALTO_QR_MAX = 208
    private const val ZONA_SILENCIO = 4

    /** Alto de una linea de texto (multiplicador del textSize). */
    private const val INTERLINEADO = 1.45f

    private class Fila(
        val izq: String,
        val der: String? = null,
        val paint: Paint,
        val centrado: Boolean = false,
        val gapAntes: Float = 0f,
        /** Separador horizontal: se dibuja como linea, no como guiones. */
        val esLinea: Boolean = false,
    )

    /**
     * Renderiza el comprobante.
     *
     * @throws IllegalStateException si el QR no se puede generar.
     */
    fun render(comprobante: Comprobante): Bitmap {
        val matriz = QrEncoder.encode(comprobante.payloadQr, QrEncoder.Ecc.MEDIUM)
        val modulos = matriz.size + ZONA_SILENCIO * 2
        // El modulo debe caer en un numero ENTERO de dots: si no, los bordes
        // del QR quedan difuminados y los lectores de codigo fallan.
        val dotsPorModulo = Math.max(1, ALTO_QR_MAX / modulos)
        val anchoQr = modulos * dotsPorModulo

        val titulo = paint(26f, bold = true)
        val subtitulo = paint(22f, bold = true)
        val texto = paint(21f)
        val textoNegrita = paint(21f, bold = true)
        val chico = paint(17f)
        val monto = paint(22f, bold = true)
        val separador = Paint().apply {
            color = Color.BLACK
            strokeWidth = 2f
            style = Paint.Style.STROKE
            textSize = 12f
        }

        val filas = mutableListOf<Fila>()

        filas += Fila(comprobante.casinoNombre.uppercase(), paint = titulo, centrado = true)
        filas += Fila("COMPROBANTE DE CONSUMO", paint = subtitulo, centrado = true, gapAntes = 4f)
        filas += Fila("", paint = separador, gapAntes = 6f, esLinea = true)
        filas += Fila("Fecha: ${comprobante.fecha}", paint = texto, gapAntes = 6f)
        filas += Fila("Comensal: ${comprobante.comensalNombre}", paint = texto)
        filas += Fila("RUT: ${comprobante.comensalRut}", paint = texto)
        filas += Fila("", paint = separador, gapAntes = 6f, esLinea = true)
        filas += Fila("Empresa: ${comprobante.empresaNombre}", paint = texto, gapAntes = 6f)
        if (!comprobante.empresaRut.isNullOrBlank()) {
            filas += Fila("RUT empresa: ${comprobante.empresaRut}", paint = texto)
        }
        if (!comprobante.contratoNumero.isNullOrBlank()) {
            filas += Fila("Contrato: ${comprobante.contratoNumero}", paint = texto)
        }
        filas += Fila("Servicio: ${comprobante.servicioNombre}", paint = textoNegrita)
        filas += Fila("", paint = separador, gapAntes = 6f, esLinea = true)

        if (comprobante.ivaIncluido) {
            filas += Fila("Neto", formatearClp(comprobante.neto), texto, gapAntes = 6f)
            filas += Fila("IVA (19%)", formatearClp(comprobante.iva), texto)
        } else {
            filas += Fila("Neto (IVA no incluido)", formatearClp(comprobante.neto), texto, gapAntes = 6f)
        }
        filas += Fila("TOTAL", formatearClp(comprobante.total), monto, gapAntes = 4f)

        // Alto total: suma de las filas + QR + pie.
        var alto = MARGEN.toFloat()
        filas.forEach { alto += it.gapAntes + it.paint.textSize * INTERLINEADO }
        alto += 12f + anchoQr + 10f
        val pie = listOf(
            Fila("Consumo: ${comprobante.consumoId}", paint = chico, centrado = true),
            Fila("Gracias por su visita", paint = chico, centrado = true),
        )
        pie.forEach { alto += it.gapAntes + it.paint.textSize * INTERLINEADO }
        filas += pie
        alto += MARGEN

        val bitmap = Bitmap.createBitmap(ANCHO, alto.toInt().coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        var y = MARGEN.toFloat()
        for (fila in filas) {
            y += fila.gapAntes
            val base = y + fila.paint.textSize
            val disponible = (ANCHO - MARGEN * 2).toFloat()
            if (fila.esLinea) {
                // Separador: linea real, no una tanda de guiones (que se
                // recortaba con puntos suspensivos al no caber el ancho).
                val yLinea = base - fila.paint.textSize / 2f
                canvas.drawLine(
                    MARGEN.toFloat(), yLinea,
                    (ANCHO - MARGEN).toFloat(), yLinea,
                    fila.paint,
                )
            } else if (fila.centrado) {
                val ancho = fila.paint.measureText(fila.izq)
                canvas.drawText(recortar(fila.izq, fila.paint, disponible), (ANCHO - ancho) / 2f, base, fila.paint)
            } else if (fila.der != null) {
                val anchoDer = fila.paint.measureText(fila.der)
                canvas.drawText(recortar(fila.izq, fila.paint, disponible - anchoDer), MARGEN.toFloat(), base, fila.paint)
                canvas.drawText(fila.der, ANCHO - MARGEN - anchoDer, base, fila.paint)
            } else {
                canvas.drawText(recortar(fila.izq, fila.paint, disponible), MARGEN.toFloat(), base, fila.paint)
            }
            y += fila.paint.textSize * INTERLINEADO
        }

        // QR centrado (con zona de silencio incluida en el ancho).
        val xQr = (ANCHO - anchoQr) / 2f
        val paintQr = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL
            isAntiAlias = false
        }
        for (filaModulo in 0 until matriz.size) {
            for (colModulo in 0 until matriz.size) {
                if (!matriz.isDark(colModulo, filaModulo)) continue
                val left = xQr + (colModulo + ZONA_SILENCIO) * dotsPorModulo
                val top = y + (filaModulo + ZONA_SILENCIO) * dotsPorModulo
                canvas.drawRect(left, top, left + dotsPorModulo, top + dotsPorModulo, paintQr)
            }
        }

        return bitmap
    }

    private fun paint(textSize: Float, bold: Boolean = false) = Paint().apply {
        isAntiAlias = true
        color = Color.BLACK
        this.textSize = textSize
        typeface = if (bold) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else Typeface.MONOSPACE
    }

    /** Recorta el texto con puntos suspensivos si no cabe en el ancho. */
    private fun recortar(texto: String, paint: Paint, anchoMax: Float): String {
        if (paint.measureText(texto) <= anchoMax) return texto
        var corte = texto.length
        while (corte > 1) {
            val candidato = texto.substring(0, corte) + "..."
            if (paint.measureText(candidato) <= anchoMax) return candidato
            corte--
        }
        return "..."
    }
}
