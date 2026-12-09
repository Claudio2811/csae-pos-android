package cl.csae.mobile.ui.common

import cl.csae.mobile.data.api.ApiErrorExtractor

/**
 * **Port a csae-cloud (2026-10-22):** mensaje de error para el operador.
 *
 * csae-cloud responde los errores con el envelope `{error:{code,message}}`:
 * - los errores HTTP (401/403/404/409/...) se muestran como
 *   "titulo: detalle" (ej: "INVALID_CREDENTIALS: Credenciales invalidas").
 * - los errores locales (sin codigo HTTP) se muestran tal cual llegan, para
 *   no duplicar prefijos (ej: "Esta cuenta es de empresa cliente...").
 *
 * Los repositorios de la capa de datos ya envuelven los errores genericos en
 * `RuntimeException(ApiErrorExtractor.extract(e), e)`, asi que en ese caso el
 * mensaje ya viene listo y solo se conserva.
 */
fun mensajeDeError(ex: Throwable): String {
    val typed = ApiErrorExtractor.extractTyped(ex)
    return if (typed.code != 0) {
        typed.mensajeParaOperador()
    } else {
        typed.detail.ifBlank { typed.mensajeParaOperador() }
    }
}
