package cl.csae.mobile.data.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * **Port a csae-cloud (2026-10-21):** envelope de error de csae-cloud.
 *
 * El backend Azure usaba RFC 7807 (ProblemDetails: `{type,title,status,detail}`).
 * csae-cloud usa un envelope propio (ver `src/lib/errors.ts`):
 *
 * ```json
 * {
 *   "error": {
 *     "code": "FORBIDDEN",
 *     "message": "El token de empresa cliente no tiene acceso a la API del casino.",
 *     "details": { "campo": "motivo" }
 *   }
 * }
 * ```
 *
 * `details` es opcional y su forma depende del error (flatten de Zod, mapa
 * libre, undefined). Se tipa como [JsonElement] para no romper el parseo
 * cuando el backend cambia la forma.
 */
@Serializable
data class ApiErrorEnvelope(
    val error: ApiErrorBody? = null,
)

@Serializable
data class ApiErrorBody(
    /** Codigo estable del error: UNAUTHORIZED, FORBIDDEN, NOT_FOUND, CONFLICT, BAD_REQUEST, UNPROCESSABLE_ENTITY, RATE_LIMITED, INTERNAL_ERROR. */
    val code: String? = null,
    /** Mensaje legible para el operador. */
    val message: String? = null,
    /** Contexto opcional (campos, ids). */
    val details: JsonElement? = null,
)
