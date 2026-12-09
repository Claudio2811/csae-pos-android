package cl.csae.mobile.data.qr

/**
 * **Port a csae-cloud (2026-10-21):** formatos de payloads QR que
 * entiende la app.
 *
 * Convencion: todos los QR emitidos por CSAE empiezan con `csae:` y tienen
 * un segundo segmento que es el tipo de payload.
 *
 * Ejemplos:
 *  - `csae:comensal:12345678-5` (RUT canonico del comensal)
 *  - `csae:comensal:12.345.678-5` (RUT con puntos y guion, se normaliza)
 *  - `csae:consumir:csm-<uuid>` (ticket: el id del CONSUMO registrado)
 *
 * **Importante:** el parser es case-insensitive en el prefijo y el tipo
 * (RUTs en CHILE son case-insensitive, los tipos tambien). El RUT se
 * normaliza al formato canonico (sin puntos, con guion antes del DV).
 */
sealed interface QrPayload {
    /** Payload no reconocido. Mostramos el texto raw al operador
     *  para que sepa que el QR es de otra cosa (ej: un QR de
     *  autenticacion TOTP). */
    data class Desconocido(val raw: String) : QrPayload

    /** `csae:comensal:RUT`. El operador escaneo el PIN del comensal. */
    data class Comensal(val rutCanonico: String) : QrPayload

    /**
     * **Port a csae-cloud (2026-10-21):** `csae:consumir:<consumo_id>`.
     *
     * En csae-cloud NO existe la tabla de tickets: el ticket ES un consumo
     * en estado `registrado` (emitido, todavia no cobrado). El QR lleva el
     * `id` del consumo, que es lo que permite validar
     * (`GET /api/v1/consumos/:id`) y cobrar
     * (`POST /api/v1/consumos/:id/cobrar`).
     *
     * Antes (backend Azure) este payload era un `qrToken` opaco.
     */
    data class Consumo(val consumoId: String) : QrPayload
}
