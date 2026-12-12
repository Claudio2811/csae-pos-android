package cl.csae.mobile.data.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

// **Port a csae-cloud (2026-10-21):** DTOs del login unificado.
//
// El backend Azure devolvia { token, expiresAt, userId, email, rol } y el
// POS elegia la sucursal con POST /auth/cambiar-sucursal. csae-cloud no
// tiene sucursales: el CASINO sale del claim `casino_id` del token, asi que
// esa pantalla y ese endpoint desaparecen (ver el port de la UI).
//
// Shape de csae-cloud (src/routes/auth.ts):
//   POST /api/v1/auth/login { identifier, password }
//     -> { token, expires_in, user_type: 'casino'|'empresa', user|empresa: {...} }
//   GET  /api/v1/auth/me
//     -> { data: { id, casino_id, username, email, nombre, rol, estado, ... } }
//
// `identifier` acepta el email O el username.

@Serializable
data class LoginRequest(
    /** Email o username del operador. csae-cloud acepta ambos. */
    val identifier: String,
    val password: String,
    /** Codigo TOTP de 6 digitos: solo si la cuenta tiene 2FA activo. */
    val totp: String? = null,
)

@Serializable
data class LoginResponse(
    val token: String,
    /** Segundos de vida del token (86400 en csae-cloud). */
    @SerialName("expires_in") val expiresIn: Long? = null,
    /** 'casino' | 'empresa'. El POS solo usa cuentas de casino. */
    @SerialName("user_type") val userType: String = "casino",
    val user: UsuarioLoginDto? = null,
    val empresa: EmpresaLoginDto? = null,
)

@Serializable
data class UsuarioLoginDto(
    val id: String,
    val username: String? = null,
    val email: String? = null,
    val nombre: String? = null,
    val rol: String? = null,
    @SerialName("casino_id") val casinoId: String? = null,
)

@Serializable
data class EmpresaLoginDto(
    val id: String,
    @SerialName("razon_social") val razonSocial: String? = null,
    @SerialName("casino_id") val casinoId: String? = null,
    val email: String? = null,
)

@Serializable
data class MeResponse(
    val data: UsuarioMeDto,
)

@Serializable
data class UsuarioMeDto(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val username: String? = null,
    val email: String? = null,
    val nombre: String? = null,
    val rol: String? = null,
    val estado: String? = null,
    @SerialName("ultimo_login") val ultimoLogin: String? = null,
)

interface AuthApi {
    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse

    /** Perfil del usuario autenticado (rol, casino, nombre). */
    @GET("api/v1/auth/me")
    suspend fun me(): MeResponse
}
