package cl.csae.mobile.data.api

import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException

/**
 * **Port a csae-cloud (2026-10-21):** extrae el mensaje legible de un
 * Throwable de Retrofit/OkHttp.
 *
 * csae-cloud responde los errores con el envelope `{error:{code,message,details}}`
 * (NO RFC 7807 como el backend Azure). Este extractor lo parsea y lo
 * traduce a un [ApiException] tipado que la UI puede usar para decidir
 * color, mensaje y accion.
 *
 * Uso:
 * ```
 * try {
 *     api.pushConsumos(items)
 * } catch (e: Throwable) {
 *     val ex = ApiErrorExtractor.extractTyped(e)
 *     when (ex.code) {
 *         401 -> mostrarLogin()
 *         400, 409 -> mostrarErrorValidacion(ex.detail)
 *         else -> mostrarError(ex.mensajeParaOperador())
 *     }
 * }
 * ```
 */
object ApiErrorExtractor {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    /** Back-compat: devuelve solo el string legible. Para UI rica, usar [extractTyped]. */
    fun extract(t: Throwable): String = extractTyped(t).mensajeParaOperador()

    /**
     * Extrae una [ApiException] tipada con el codigo HTTP, el `code` del
     * backend y el mensaje para el operador.
     */
    fun extractTyped(t: Throwable): ApiException = when (t) {
        is HttpException -> fromHttpExceptionTyped(t)
        is IOException -> ApiException(
            kind = ApiExceptionKind.Red,
            code = 0,
            title = "Sin conexion",
            detail = t.message ?: "No hay conexion a la red.",
        )
        else -> ApiException(
            kind = ApiExceptionKind.Red,
            code = 0,
            title = "Error",
            detail = t.message ?: t.javaClass.simpleName,
        )
    }

    private fun fromHttpExceptionTyped(e: HttpException): ApiException {
        val code = e.code()
        val rawBody = try {
            e.response()?.errorBody()?.string()
        } catch (_: Throwable) {
            null
        }?.takeIf { it.isNotBlank() }

        val body = rawBody
            ?.let { runCatching { json.decodeFromString(ApiErrorEnvelope.serializer(), it) }.getOrNull() }
            ?.error

        val kind = when {
            code == 401 -> ApiExceptionKind.Red   // re-login
            code == 403 -> ApiExceptionKind.Red   // sin permiso
            code == 404 -> ApiExceptionKind.Orange // reintentar con otro input
            code == 409 -> ApiExceptionKind.Orange // conflicto
            code == 429 -> ApiExceptionKind.Orange // rate limit: reintentar luego
            code in 500..599 -> ApiExceptionKind.Red // error servidor
            else -> ApiExceptionKind.Orange
        }

        val (titleFallback, detailFallback) = when {
            code == 401 -> "Sesion expirada" to "Tu sesion expiro o es invalida. Inicia sesion de nuevo."
            code == 403 -> "Sin permiso" to "No tienes permiso para esta operacion."
            code == 404 -> "No encontrado" to "No se encontro el recurso solicitado."
            code == 409 -> "Conflicto" to "El recurso ya existe o no se puede modificar en este estado."
            code == 429 -> "Demasiados intentos" to "Espera un momento antes de volver a intentar."
            code in 500..599 -> "Error del servidor" to "El servidor tuvo un error (HTTP $code). Intentalo de nuevo."
            else -> "Error HTTP $code" to (e.message() ?: "sin detalle")
        }

        return ApiException(
            kind = kind,
            code = code,
            // `code` del backend es mas util que un titulo generico (ej: RATE_LIMITED).
            title = body?.code?.takeIf { it.isNotBlank() } ?: titleFallback,
            detail = body?.message?.takeIf { it.isNotBlank() } ?: detailFallback,
        )
    }
}

/**
 * Error tipado de la API. La UI mobile usa [kind] para decidir color/accion
 * y [detail] para el mensaje tecnico.
 *
 * Codigos HTTP relevantes en csae-cloud:
 * - 400 Bad Request: el body no valido o la regla de negocio no se cumple
 *   (comensal sin asignacion activa, servicio deshabilitado, un servicio por dia).
 * - 401 Unauthorized: token expirado o invalido.
 * - 403 Forbidden: el rol no tiene permiso (RBAC) o el token es de otra empresa.
 * - 404 Not Found: recurso inexistente.
 * - 409 Conflict: regla "un servicio por dia" o duplicado.
 * - 429 Too Many Requests: rate limit de login.
 */
data class ApiException(
    val kind: ApiExceptionKind,
    val code: Int,
    val title: String,
    val detail: String,
) {
    /** Mensaje legible para el operador del POS. Combina title + detail. */
    fun mensajeParaOperador(): String = if (title.isNotBlank() && detail.isNotBlank()) "$title: $detail" else detail

    /** Sugerencia de accion para la UI (segun el kind). */
    fun actionLabel(): String = when (kind) {
        ApiExceptionKind.Red -> "Cerrar sesion y volver a entrar"
        ApiExceptionKind.Orange -> "Volver a intentar"
    }
}

enum class ApiExceptionKind { Red, Orange }
