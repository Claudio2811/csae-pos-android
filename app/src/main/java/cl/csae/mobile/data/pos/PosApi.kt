package cl.csae.mobile.data.pos

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

// **Port a csae-cloud (2026-10-21):** endpoints del POS.
//
// El backend Azure tenia un controller `/api/v1/pos/*` propio
// (`pos/comensales/buscar`, `pos/consumos`, `pos/totem/consumir`,
// `pos/tickets/validar`, `pos/tickets/consumir`). csae-cloud no tiene esa
// superficie: el POS usa las rutas genericas del casino.
//
//   GET  /api/v1/comensales?rut=...          -> ficha del comensal
//   GET  /api/v1/asignaciones?comensal_id=   -> que servicios puede pedir
//   POST /api/v1/sync/push                   -> registra consumos (batch)
//   GET  /api/v1/consumos/:id                -> valida un ticket
//   POST /api/v1/consumos/:id/cobrar         -> cobra un ticket
//
// El ticket ES un consumo en estado 'registrado': no hay tabla de tickets.

// =====================================================
// Comensales
// =====================================================

@Serializable
data class ComensalesListResponse(
    val data: List<ComensalRow> = emptyList(),
    val pagination: PaginationDto? = null,
)

@Serializable
data class PaginationDto(
    val limit: Int = 0,
    val offset: Int = 0,
    val total: Int = 0,
)

@Serializable
data class ComensalRow(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val rut: String,
    val nombre: String,
    @SerialName("apellido_paterno") val apellidoPaterno: String? = null,
    @SerialName("apellido_materno") val apellidoMaterno: String? = null,
    val email: String? = null,
    val telefono: String? = null,
    val estado: String? = null,
)

// =====================================================
// Asignaciones (que servicios tiene el comensal, en que empresa y contrato)
// =====================================================

@Serializable
data class AsignacionesResponse(
    val data: List<AsignacionRowDto> = emptyList(),
)

@Serializable
data class AsignacionRowDto(
    val id: String,
    @SerialName("comensal_id") val comensalId: String,
    @SerialName("empresa_id") val empresaId: String,
    @SerialName("servicio_id") val servicioId: String,
    @SerialName("contrato_id") val contratoId: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val precio: Double? = null,
    val estado: String? = null,
    @SerialName("fecha_inicio") val fechaInicio: String? = null,
    @SerialName("fecha_fin") val fechaFin: String? = null,
    @SerialName("servicio_nombre") val servicioNombre: String? = null,
    @SerialName("servicio_codigo") val servicioCodigo: String? = null,
    @SerialName("contrato_numero") val contratoNumero: String? = null,
    @SerialName("empresa_nombre") val empresaNombre: String? = null,
    @SerialName("comensal_nombre") val comensalNombre: String? = null,
    @SerialName("comensal_apellido") val comensalApellido: String? = null,
    @SerialName("comensal_rut") val comensalRut: String? = null,
)

// =====================================================
// Push de consumos (sync/push)
// =====================================================

@Serializable
data class PushRequest(
    val consumos: List<PushItem>,
)

@Serializable
data class PushItem(
    /** UUID local. Es la clave de idempotencia: si el dispositivo reintenta,
     *  el backend devuelve el MISMO consumo (duplicate=true). */
    @SerialName("client_id") val clientId: String,
    @SerialName("comensal_id") val comensalId: String,
    @SerialName("servicio_id") val servicioId: String,
    @SerialName("empresa_id") val empresaId: String,
    @SerialName("contrato_id") val contratoId: String,
    /** El backend IGNORA el precio del dispositivo: manda el de la asignacion. */
    val precio: Double? = null,
    /** ISO 8601 UTC con 'Z'. El backend lo convierte a hora de Chile. */
    @SerialName("fecha_consumo") val fechaConsumo: String,
    @SerialName("dispositivo_id") val dispositivoId: String? = null,
    val observaciones: String? = null,
)

@Serializable
data class PushResponse(
    val data: PushData,
)

@Serializable
data class PushData(
    @SerialName("server_timestamp") val serverTimestamp: String? = null,
    val results: List<PushResult> = emptyList(),
    val summary: PushSummaryDto? = null,
)

@Serializable
data class PushResult(
    @SerialName("client_id") val clientId: String,
    /** 'created' | 'conflict' | 'error'. */
    val status: String,
    @SerialName("server_id") val serverId: String? = null,
    /** true si el consumo ya existia (reintento idempotente). */
    val duplicate: Boolean? = null,
    val error: String? = null,
) {
    val esCreated: Boolean get() = status == "created"
    val esConflict: Boolean get() = status == "conflict"
    val esError: Boolean get() = status == "error"
}

@Serializable
data class PushSummaryDto(
    val total: Int = 0,
    val created: Int = 0,
    val conflicts: Int = 0,
    val errors: Int = 0,
)

// =====================================================
// Consumos (el ticket)
// =====================================================

@Serializable
data class ConsumoResponse(
    val data: ConsumoRow,
)

@Serializable
data class ConsumoRow(
    val id: String,
    @SerialName("comensal_id") val comensalId: String,
    @SerialName("servicio_id") val servicioId: String,
    @SerialName("empresa_id") val empresaId: String,
    @SerialName("contrato_id") val contratoId: String,
    @SerialName("casino_id") val casinoId: String? = null,
    @SerialName("dispositivo_id") val dispositivoId: String? = null,
    val precio: Double = 0.0,
    @SerialName("fecha_consumo") val fechaConsumo: String? = null,
    /** 'registrado' | 'consumido' | 'anulado' | 'revertido'. */
    val estado: String = "registrado",
    @SerialName("cobrado_at") val cobradoAt: String? = null,
    @SerialName("cobrado_por") val cobradoPor: String? = null,
    @SerialName("dispositivo_cobro") val dispositivoCobro: String? = null,
    val observaciones: String? = null,
)

@Serializable
data class CobrarRequest(
    @SerialName("dispositivo_cobro") val dispositivoCobro: String? = null,
    val observaciones: String? = null,
)

interface PosApi {
    /** Ficha del comensal por RUT. El RUT se compara LITERAL (con guion). */
    @GET("api/v1/comensales")
    suspend fun comensales(
        @Query("rut") rut: String,
        @Query("limit") limit: Int = 5,
    ): ComensalesListResponse

    /** Servicios habilitados del comensal, con empresa, contrato y precio. */
    @GET("api/v1/asignaciones")
    suspend fun asignaciones(
        @Query("comensal_id") comensalId: String,
        @Query("estado") estado: String? = "activa",
        @Query("limit") limit: Int = 200,
        // Solo lo que el casino habilito para esa empresa: el backend rechaza
        // lo demas al registrar y el operador no debe poder ofrecerlo.
        @Query("solo_habilitados") soloHabilitados: Boolean = true,
    ): AsignacionesResponse

    /** Registra consumos (batch). HTTP 200 aunque un item falle: hay que
     *  leer `results[].status` de cada uno. */
    @POST("api/v1/sync/push")
    suspend fun pushConsumos(@Body request: PushRequest): PushResponse

    /** Valida un ticket: lee el consumo por id. */
    @GET("api/v1/consumos/{id}")
    suspend fun consumo(@Path("id") id: String): ConsumoResponse

    /** Cobra el ticket: pasa el consumo a 'consumido'. */
    @POST("api/v1/consumos/{id}/cobrar")
    suspend fun cobrarConsumo(
        @Path("id") id: String,
        @Body body: CobrarRequest,
    ): ConsumoResponse
}
