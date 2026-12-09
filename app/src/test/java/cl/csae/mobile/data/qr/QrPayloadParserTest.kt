package cl.csae.mobile.data.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Sprint F52 (2026-08-17, QR scanning):** tests del parser.
 *
 * Cubre:
 *  - Formato valido: `csae:comensal:RUT` con distintas variantes
 *    del RUT (canonico, con puntos, con DV K, con DV k minuscula).
 *  - Formato invalido: prefijo incorrecto, tipo desconocido, RUT
 *    sin formato, string vacio, null.
 *  - Normalizacion de RUT: con/sin puntos, con/sin espacios, con
 *    guion, sin guion, DV en K/k/numero.
 */
class QrPayloadParserTest {

    // ====================================================================
    // parse(): formato comensal valido
    // ====================================================================

    @Test
    fun `parse comensal con RUT canonico`() {
        val payload = QrPayloadParser.parse("csae:comensal:11000020-0")
        assertTrue("Expected Comensal, got $payload", payload is QrPayload.Comensal)
        assertEquals("11000020-0", (payload as QrPayload.Comensal).rutCanonico)
    }

    @Test
    fun `parse comensal con RUT con puntos y guion`() {
        val payload = QrPayloadParser.parse("csae:comensal:11.000.020-0")
        assertTrue(payload is QrPayload.Comensal)
        assertEquals("11000020-0", (payload as QrPayload.Comensal).rutCanonico)
    }

    @Test
    fun `parse comensal con RUT sin puntos`() {
        val payload = QrPayloadParser.parse("csae:comensal:11.000.020-0")
        // Mismo caso que arriba pero confirmamos que no agrego doble guion.
        assertEquals("11000020-0", (payload as QrPayload.Comensal).rutCanonico)
    }

    @Test
    fun `parse comensal con DV K mayuscula`() {
        val payload = QrPayloadParser.parse("csae:comensal:22000015-K")
        assertTrue(payload is QrPayload.Comensal)
        assertEquals("22000015-K", (payload as QrPayload.Comensal).rutCanonico)
    }

    @Test
    fun `parse comensal con DV k minuscula se normaliza a K mayuscula`() {
        val payload = QrPayloadParser.parse("csae:comensal:22000015-k")
        assertTrue(payload is QrPayload.Comensal)
        assertEquals("22000015-K", (payload as QrPayload.Comensal).rutCanonico)
    }

    @Test
    fun `parse con espacios extra se trimea`() {
        val payload = QrPayloadParser.parse("  csae:comensal:11000020-0  ")
        assertTrue(payload is QrPayload.Comensal)
    }

    @Test
    fun `parse con prefijo en mayuscula (CSAE) se acepta`() {
        val payload = QrPayloadParser.parse("CSAE:comensal:11000020-0")
        assertTrue(payload is QrPayload.Comensal)
    }

    @Test
    fun `parse con tipo en mayuscula (COMENSAL) se acepta`() {
        val payload = QrPayloadParser.parse("csae:COMENSAL:11000020-0")
        assertTrue(payload is QrPayload.Comensal)
    }

    // ====================================================================
    // parse(): formato invalido
    // ====================================================================

    @Test
    fun `parse string vacio devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("")
        assertTrue(payload is QrPayload.Desconocido)
    }

    @Test
    fun `parse null devuelve Desconocido`() {
        val payload = QrPayloadParser.parse(null)
        assertTrue(payload is QrPayload.Desconocido)
    }

    @Test
    fun `parse prefijo incorrecto devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("otro:comensal:11000020-0")
        assertTrue(payload is QrPayload.Desconocido)
    }

    @Test
    fun `parse tipo desconocido devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("csae:otro:foo")
        assertTrue(payload is QrPayload.Desconocido)
    }

    @Test
    fun `parse con RUT invalido devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("csae:comensal:no-es-rut")
        assertTrue(payload is QrPayload.Desconocido)
    }

    @Test
    fun `parse con muy pocos segmentos devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("csae:comensal")
        assertTrue(payload is QrPayload.Desconocido)
    }

    @Test
    fun `parse un QR que no es nuestro (URL) devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("https://example.com")
        assertTrue(payload is QrPayload.Desconocido)
        // El raw se preserva para que el operador sepa que leyo algo.
        assertEquals("https://example.com", (payload as QrPayload.Desconocido).raw)
    }

    // ====================================================================
    // parse(): formato de TICKET (csae-cloud: el ticket es un consumo)
    // ====================================================================

    @Test
    fun `parse consumir con id de consumo de csae cloud`() {
        val payload = QrPayloadParser.parse("csae:consumir:csm-11111111-1111-1111-1111-111111111111")
        assertTrue("Expected Consumo, got $payload", payload is QrPayload.Consumo)
        assertEquals(
            "csm-11111111-1111-1111-1111-111111111111",
            (payload as QrPayload.Consumo).consumoId,
        )
    }

    @Test
    fun `parse consumir acepta un UUID pelado`() {
        val payload = QrPayloadParser.parse("csae:consumir:11111111-1111-1111-1111-111111111111")
        assertTrue(payload is QrPayload.Consumo)
        assertEquals(
            "11111111-1111-1111-1111-111111111111",
            (payload as QrPayload.Consumo).consumoId,
        )
    }

    @Test
    fun `parse consumir con tipo en mayuscula se acepta`() {
        val payload = QrPayloadParser.parse("CSAE:CONSUMIR:csm-11111111-1111-1111-1111-111111111111")
        assertTrue(payload is QrPayload.Consumo)
    }

    @Test
    fun `parse consumir con id que no es un UUID devuelve Desconocido`() {
        val payload = QrPayloadParser.parse("csae:consumir:no-es-un-uuid")
        assertTrue(payload is QrPayload.Desconocido)
    }

    // ====================================================================
    // normalizarRut()
    // ====================================================================

    @Test
    fun `normalizarRut canónico se queda igual`() {
        assertEquals("11000020-0", QrPayloadParser.normalizarRut("11000020-0"))
    }

    @Test
    fun `normalizarRut con puntos se limpian`() {
        assertEquals("11000020-0", QrPayloadParser.normalizarRut("11.000.020-0"))
    }

    @Test
    fun `normalizarRut con espacios se limpian`() {
        assertEquals("11000020-0", QrPayloadParser.normalizarRut(" 11 000 020-0 "))
    }

    @Test
    fun `normalizarRut minuscula se vuelve mayuscula`() {
        assertEquals("22000015-K", QrPayloadParser.normalizarRut("22000015-k"))
    }

    @Test
    fun `normalizarRut sin guion devuelve null`() {
        assertNull(QrPayloadParser.normalizarRut("110000200"))
    }

    @Test
    fun `normalizarRut con guion al inicio devuelve null`() {
        assertNull(QrPayloadParser.normalizarRut("-11000020-0"))
    }

    @Test
    fun `normalizarRut con DV de mas de 1 caracter devuelve null`() {
        assertNull(QrPayloadParser.normalizarRut("11000020-AA"))
    }

    @Test
    fun `normalizarRut con cuerpo no numerico devuelve null`() {
        assertNull(QrPayloadParser.normalizarRut("abc12345-0"))
    }

    @Test
    fun `normalizarRut null o vacio devuelve null`() {
        assertNull(QrPayloadParser.normalizarRut(null))
        assertNull(QrPayloadParser.normalizarRut(""))
    }
}
