package cl.csae.mobile.ui.qr

/**
 * **Port a csae-cloud (2026-10-22):** payload del QR de un CONSUMO.
 *
 * En csae-cloud NO existe la tabla de tickets: el ticket ES un consumo en
 * estado `registrado`. El QR lleva el `id` del consumo, que es lo que
 * permite validar (`GET /api/v1/consumos/:id`) y cobrar
 * (`POST /api/v1/consumos/:id/cobrar`).
 *
 * El formato es el que entiende `cl.csae.mobile.data.qr.QrPayloadParser`
 * (rama `QrPayload.Consumo`).
 */
fun consumoQrPayload(consumoId: String): String = "csae:consumir:$consumoId"
