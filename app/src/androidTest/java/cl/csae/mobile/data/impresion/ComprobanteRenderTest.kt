package cl.csae.mobile.data.impresion

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Test instrumentado del render del comprobante.
 *
 * El render usa Canvas y Bitmap, que no existen en los unit tests de JVM.
 * Ademas de comprobar que no revienta, deja el comprobante como PNG en
 * `/sdcard/Android/data/cl.csae.pos/files/` para poder revisarlo a ojo
 * (el texto cortado, el QR difuminado, los montos mal alineados) ANTES de
 * mandar nada a una impresora de verdad:
 *
 *   adb shell am instrument -w -e class \
 *     cl.csae.mobile.data.impresion.ComprobanteRenderTest \
 *     cl.csae.pos.test/androidx.test.runner.AndroidJUnitRunner
 *   adb pull /sdcard/Android/data/cl.csae.pos/files/comprobante-prueba.png .
 */
@RunWith(AndroidJUnit4::class)
class ComprobanteRenderTest {

    @Test
    fun renderizaElComprobanteYLoGuardaComoPng() {
        val comprobante = Comprobante(
            consumoId = "csm-e0b35489-04bb-482b-9e17-d99283a07afc",
            fecha = "22-10-2026 13:45",
            casinoNombre = "Casino Industrial Salamanca SpA",
            comensalNombre = "Juan Pérez González",
            comensalRut = "12.345.678-5",
            empresaNombre = "Minera Salamanca Ltda",
            empresaRut = "76.123.456-7",
            contratoNumero = "CTO-2026-001",
            servicioNombre = "Almuerzo",
            precio = 6000,
            ivaIncluido = true,
        )

        val bitmap = ComprobanteRenderer.render(comprobante)

        assertEquals("El ancho debe ser el de una impresora de 80 mm", 640, bitmap.width)
        assertTrue("El comprobante deberia tener altura", bitmap.height > 400)

        // Debe haber tinta: si el render sale en blanco, el ticket impreso
        // seria un papel vacio.
        var pixelesNegros = 0
        for (y in 0 until bitmap.height step 3) {
            for (x in 0 until bitmap.width step 3) {
                if (bitmap.getPixel(x, y) != 0xFFFFFFFF.toInt()) pixelesNegros++
            }
        }
        assertTrue("El comprobante salio en blanco", pixelesNegros > 500)

        val destino = File(
            InstrumentationRegistry.getInstrumentation().targetContext
                .getExternalFilesDir(null),
            "comprobante-prueba.png",
        )
        destino.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue(destino.exists())
    }
}
