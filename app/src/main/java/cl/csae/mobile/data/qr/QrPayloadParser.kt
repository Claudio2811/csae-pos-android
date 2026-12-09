package cl.csae.mobile.data.qr

/**
 * **Sprint F52 (2026-08-17, QR scanning):** parser de strings QR
 * crudos (lo que devuelve ML Kit) a un [QrPayload] tipado.
 *
 * El parser es TOLERANTE: si el prefijo no es `csae:`, devuelve
 * [QrPayload.Desconocido] con el texto raw. Asi nunca tira una
 * excepcion (ML Kit puede leer cualquier QR; no todos son nuestros).
 *
 * Reglas de normalizacion del RUT (ver CSAE.Domain.ValueObjects.Rut):
 *  - Mayusculas (el DV es case-insensitive).
 *  - Sin puntos, con guion antes del DV. Ej: "11.111.111-0" -> "11111111-0".
 *  - Solo caracteres validos (0-9 y K).
 *  - Si el formato no calza (no hay guion o el cuerpo no es numerico
 *    excepto el DV), devuelve Desconocido.
 */
object QrPayloadParser {

    private const val PREFIX = "csae"
    private const val SEPARATOR = ":"
    private const val TYPE_COMENSAL = "comensal"
    private const val TYPE_CONSUMIR = "consumir"

    /** Prefijo del id de consumo en csae-cloud (`newId('csm')`). */
    private const val PREFIX_CONSUMO = "csm-"

    /**
     * Parsea un string raw a un [QrPayload]. Nunca tira excepcion.
     * Si el formato no es valido, devuelve [QrPayload.Desconocido].
     */
    fun parse(raw: String?): QrPayload {
        if (raw.isNullOrBlank()) return QrPayload.Desconocido(raw ?: "")
        val trimmed = raw.trim()

        // Split por ':'. Esperamos al menos 2 segmentos (prefix + tipo).
        val parts = trimmed.split(SEPARATOR)
        if (parts.size < 3) return QrPayload.Desconocido(trimmed)
        if (!parts[0].equals(PREFIX, ignoreCase = true)) {
            return QrPayload.Desconocido(trimmed)
        }

        return when (parts[1].lowercase()) {
            TYPE_COMENSAL -> parseComensal(parts.drop(2).joinToString(SEPARATOR), trimmed)
            TYPE_CONSUMIR -> parseConsumo(parts.drop(2).joinToString(SEPARATOR), trimmed)
            else -> QrPayload.Desconocido(trimmed)
        }
    }

    /**
     * **Port a csae-cloud (2026-10-21):** parsea un QR de ticket.
     * Formato: `csae:consumir:csm-<uuid>`.
     *
     * El id del consumo en csae-cloud lo genera `newId('csm')`
     * (ver `src/lib/db.ts` del backend): prefijo `csm-` + UUID v4.
     * Aceptamos tambien un UUID pelado (36 chars) por si alguien reimprime
     * el QR con otro generador.
     */
    private fun parseConsumo(consumoIdInput: String, raw: String): QrPayload {
        val consumoId = consumoIdInput.trim()
        if (consumoId.isEmpty()) return QrPayload.Desconocido(raw)

        val sinPrefijo = if (consumoId.startsWith(PREFIX_CONSUMO, ignoreCase = true)) {
            consumoId.substring(PREFIX_CONSUMO.length)
        } else {
            consumoId
        }

        // UUID con guiones (D format, 36) o sin guiones (N format, 32).
        if (sinPrefijo.length != 36 && sinPrefijo.length != 32) {
            return QrPayload.Desconocido(raw)
        }
        val hex = sinPrefijo.replace("-", "")
        if (hex.length != 32 || !hex.all { it.isDigit() || it in 'A'..'F' || it in 'a'..'f' }) {
            return QrPayload.Desconocido(raw)
        }
        return QrPayload.Consumo(consumoId)
    }

    /**
     * Normaliza un RUT al formato canonico: sin puntos, con guion
     * antes del DV, mayusculas. Si el formato no es valido, devuelve null.
     */
    fun normalizarRut(input: String?): String? {
        if (input.isNullOrBlank()) return null
        val limpio = input.replace(".", "").replace(" ", "").uppercase()
        // El RUT canonico tiene la forma NNNNNNNN-D o NNNNNNNN-K
        // donde N son digitos. El guion separa el cuerpo del DV.
        if (limpio.length < 3) return null
        val guion = limpio.lastIndexOf('-')
        if (guion < 1) return null
        val cuerpo = limpio.substring(0, guion)
        val dv = limpio.substring(guion + 1)
        if (cuerpo.isEmpty() || dv.isEmpty()) return null
        if (!cuerpo.all { it.isDigit() }) return null
        if (dv.length != 1 || !(dv[0].isDigit() || dv[0] == 'K')) return null
        return "$cuerpo-$dv"
    }

    private fun parseComensal(rutInput: String, raw: String): QrPayload {
        val rutCanonico = normalizarRut(rutInput)
            ?: return QrPayload.Desconocido(raw)
        return QrPayload.Comensal(rutCanonico)
    }
}
