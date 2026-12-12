package cl.csae.mobile.data.auth

import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **Port a csae-cloud (2026-10-21):** AuthRepository.
 *
 * ## Que cambio respecto del backend Azure
 *
 * El login del backend Azure era `{email, password}` y devolvia
 * `{token, expiresAt, userId, email, rol}`. csae-cloud usa un login
 * UNIFICADO:
 *
 * ```
 * POST /api/v1/auth/login { identifier, password }
 *   -> { token, expires_in, user_type: 'casino'|'empresa', user|empresa: {...} }
 * ```
 *
 * `identifier` acepta el email O el username.
 *
 * ## Lo que desaparece: las SUCURSALES
 *
 * El backend Azure tenia `POST /auth/cambiar-sucursal` y `/auth/me`
 * devolvia la lista de sucursales operables. csae-cloud NO tiene sucursales:
 * el CASINO sale del claim `casino_id` del token. Por eso desaparecen:
 *
 *  - la pantalla "Cambiar sucursal" y su ruta de navegacion,
 *  - `cambiarSucursal()`,
 *  - las keys `sucursalActivaId` / `sucursales` del TokenStore.
 *
 * El equivalente operativo es el **dispositivo** (`dispositivo_id`, string
 * libre en el backend), que ya existia en la app y queda en el TokenStore.
 */
@Singleton
class AuthRepository @Inject constructor(
    private val api: AuthApi,
    private val tokenStore: TokenStore,
) {

    /**
     * Login + bootstrap del perfil del usuario.
     *
     * 1) POST /auth/login -> token + perfil minimo
     * 2) Se guarda el token (para que /me lo use en su Authorization)
     * 3) GET /auth/me -> perfil autoritativo (rol, casino, nombre)
     *
     * Si el paso 3 falla (red intermitente, /me 500), el login igual es
     * exitoso: el token queda guardado y el operador puede seguir operando
     * (el catalogo en cache sigue sirviendo). Se reintenta en el proximo
     * arranque de la app.
     */
    suspend fun login(identifier: String, password: String, totp: String? = null): Result<LoginResponse> {
        return try {
            val response = api.login(LoginRequest(identifier.trim(), password, totp?.takeIf { it.isNotBlank() }))
            if (response.userType == "empresa") {
                // El POS es la API del CASINO. Una cuenta de empresa cliente
                // no tiene acceso a /api/v1/* (el backend lo bloquea con
                // 403), asi que se rechaza aca con un mensaje claro.
                return Result.failure(
                    RuntimeException("Esta cuenta es de empresa cliente. Ingresa con una cuenta de operador del casino."),
                )
            }

            val perfil = response.user
            // Guardamos primero el token para que /me lo use en su Authorization.
            tokenStore.save(
                jwt = response.token,
                email = perfil?.email ?: identifier.trim(),
                rol = perfil?.rol,
                casinoId = perfil?.casinoId,
                operadorNombre = perfil?.nombre,
            )

            // /me es la fuente autoritativa del perfil.
            val me = runCatching { api.me().data }.getOrNull()
            if (me != null) {
                tokenStore.save(
                    jwt = response.token,
                    email = me.email ?: perfil?.email ?: identifier.trim(),
                    rol = me.rol ?: perfil?.rol,
                    casinoId = me.casinoId ?: perfil?.casinoId,
                    operadorNombre = me.nombre ?: perfil?.nombre,
                )
            }

            Result.success(response)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun logout() {
        tokenStore.clear()
    }

    suspend fun isLoggedIn(): Boolean = !tokenStore.getToken().isNullOrEmpty()

    /** Rol actual del operador (claim `rol`). */
    suspend fun rolActual(): String? = tokenStore.rolFlow.first()
}
