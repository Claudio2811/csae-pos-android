package cl.csae.mobile.data.config

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET

/** Respuesta de `GET /api/v1/casinos/mi/kiosko-pin`. */
@Serializable
data class KioskoPinDto(
    @SerialName("configurado") val configurado: Boolean = false,
    /** PBKDF2 "salt_hex:hash_hex". El PIN en claro NUNCA viaja a la app. */
    @SerialName("pin_hash") val pinHash: String? = null,
)

@Serializable
data class KioskoPinResponse(
    @SerialName("data") val data: KioskoPinDto? = null,
)

interface ConfigApi {
    /**
     * PIN de salida del kiosco del casino del token.
     *
     * Antes estaba hardcodeado en la app ("1234", el mismo valor que el PIN de
     * los comensales): cualquiera podia salir del kiosco y llegar al POS.
     */
    @GET("api/v1/casinos/mi/kiosko-pin")
    suspend fun kioskoPin(): KioskoPinResponse
}
