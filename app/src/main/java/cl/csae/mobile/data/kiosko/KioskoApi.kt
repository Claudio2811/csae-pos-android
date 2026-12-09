package cl.csae.mobile.data.kiosko

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

// **Port a csae-cloud (2026-10-21):** API del kiosco (Totem).
//
// El backend Azure tenia `POST /api/v1/pos/totem/consumir` con el token del
// OPERADOR del totem. csae-cloud tiene una superficie propia y mejor:
//
//   POST /portal-api/kiosko/login   {rut, pin} -> {token, comensal}
//   GET  /portal-api/kiosko/me      -> {data:{comensal, servicios[]}}
//   POST /portal-api/kiosko/consumir {servicio_id, contrato_id, empresa_id}
//
// ## El token del kiosco es del COMENSAL, no del operador
//
// El login del kiosco autentica al COMENSAL con su RUT + PIN (el PIN es
// derivado del RUT: ultimos 4 digitos del cuerpo). El token que devuelve
// es `rol=comensal` y SOLO sirve para /portal-api/kiosko/*.
//
// Por eso estas llamadas pasan el header Authorization EXPLICITO: el
// AuthInterceptor global agrega el token del operador POS, que en esta
// pantalla es otro actor distinto. (El interceptor no pisa un header
// Authorization ya presente.)
interface KioskoApi {

    @POST("portal-api/kiosko/login")
    suspend fun login(@Body request: KioskoLoginRequest): KioskoLoginResponse

    @GET("portal-api/kiosko/me")
    suspend fun me(@Header("Authorization") authorization: String): KioskoMeResponse

    @POST("portal-api/kiosko/consumir")
    suspend fun consumir(
        @Header("Authorization") authorization: String,
        @Body request: KioskoConsumirRequest,
    ): KioskoConsumirResponse
}

@Serializable
data class KioskoLoginRequest(
    val rut: String,
    val pin: String,
)

@Serializable
data class KioskoLoginResponse(
    val token: String,
    val comensal: KioskoComensal? = null,
)

@Serializable
data class KioskoComensal(
    val id: String,
    val nombre: String,
    @SerialName("casino_id") val casinoId: String? = null,
)

@Serializable
data class KioskoMeResponse(
    val data: KioskoMeData,
)

@Serializable
data class KioskoMeData(
    val comensal: KioskoComensalDetalle? = null,
    val servicios: List<KioskoServicio> = emptyList(),
)

@Serializable
data class KioskoComensalDetalle(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val rut: String? = null,
    val nombre: String,
    @SerialName("apellido_paterno") val apellidoPaterno: String? = null,
    @SerialName("apellido_materno") val apellidoMaterno: String? = null,
    val estado: String? = null,
)

@Serializable
data class KioskoServicio(
    @SerialName("servicio_id") val servicioId: String,
    @SerialName("servicio_codigo") val servicioCodigo: String? = null,
    @SerialName("servicio_nombre") val servicioNombre: String? = null,
    @SerialName("servicio_descripcion") val servicioDescripcion: String? = null,
    @SerialName("contrato_id") val contratoId: String,
    @SerialName("contrato_numero") val contratoNumero: String? = null,
    @SerialName("empresa_id") val empresaId: String,
    @SerialName("empresa_nombre") val empresaNombre: String? = null,
    val precio: Double? = null,
)

@Serializable
data class KioskoConsumirRequest(
    @SerialName("servicio_id") val servicioId: String,
    @SerialName("contrato_id") val contratoId: String,
    @SerialName("empresa_id") val empresaId: String,
    @SerialName("dispositivo_id") val dispositivoId: String? = null,
)

@Serializable
data class KioskoConsumirResponse(
    val data: KioskoConsumirData,
)

@Serializable
data class KioskoConsumirData(
    val id: String,
    val precio: Double = 0.0,
    @SerialName("fecha_consumo") val fechaConsumo: String? = null,
    val mensaje: String? = null,
)
