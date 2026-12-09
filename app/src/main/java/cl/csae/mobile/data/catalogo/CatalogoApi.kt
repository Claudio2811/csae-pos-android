package cl.csae.mobile.data.catalogo

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

// **Port a csae-cloud (2026-10-21):** API del CATALOGO.
//
// En el backend Azure el POS bajaba /comensales y /servicios por separado,
// con paginacion y ?modifiedSince. En csae-cloud hay UN endpoint para eso:
// GET /api/v1/sync/pull, que devuelve el delta de TODAS las tablas del
// casino desde un cursor.
//
// El cursor (`server_timestamp`) va en UTC con formato 'YYYY-MM-DD HH:MM:SS'
// (NO ISO con 'T'): es el mismo formato de la columna updated_at con la que
// el backend compara, asi que la comparacion textual funciona. Si el app
// mandara un ISO, el backend no encontraria los cambios del mismo dia.
//
// `truncado: true` significa que alguna tabla lleno su limite de 1000 filas:
// el proximo pull sigue desde el cursor y no se pierde nada.

@Serializable
data class PullResponse(
    val data: PullData,
)

@Serializable
data class PullData(
    /** Cursor del servidor: 'YYYY-MM-DD HH:MM:SS' en UTC. */
    @SerialName("server_timestamp") val serverTimestamp: String,
    @SerialName("since") val since: String? = null,
    @SerialName("casino") val casino: CasinoPullDto? = null,
    @SerialName("empresas") val empresas: List<EmpresaPullDto> = emptyList(),
    @SerialName("servicios") val servicios: List<ServicioPullDto> = emptyList(),
    @SerialName("contratos") val contratos: List<ContratoPullDto> = emptyList(),
    @SerialName("comensales") val comensales: List<ComensalPullDto> = emptyList(),
    @SerialName("membresias") val membresias: List<MembresiaPullDto> = emptyList(),
    @SerialName("asignaciones") val asignaciones: List<AsignacionPullDto> = emptyList(),
    @SerialName("turnos") val turnos: List<TurnoPullDto> = emptyList(),
    /** true = alguna tabla lleno el limite; hay que volver a pull con el cursor. */
    @SerialName("truncado") val truncado: Boolean = false,
)

@Serializable
data class CasinoPullDto(
    val id: String,
    @SerialName("razon_social") val razonSocial: String? = null,
    @SerialName("nombre_fantasia") val nombreFantasia: String? = null,
    val rut: String? = null,
    val estado: String? = null,
)

@Serializable
data class EmpresaPullDto(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val rut: String? = null,
    @SerialName("razon_social") val razonSocial: String? = null,
    @SerialName("nombre_fantasia") val nombreFantasia: String? = null,
    val estado: String? = null,
)

@Serializable
data class ServicioPullDto(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val codigo: String? = null,
    val nombre: String,
    val descripcion: String? = null,
    /** precio_base es REAL en el schema: puede venir "3500.0". */
    @SerialName("precio_base") val precioBase: Double? = null,
    /**
     * `iva_incluido` es INTEGER en SQLite (0/1), NO booleano JSON. Por eso
     * usa un serializer tolerante: con el deserializer estricto de
     * kotlinx, un `1` reventaba el parseo de TODO el pull.
     */
    @Serializable(with = FlexibleBooleanSerializer::class)
    @SerialName("iva_incluido") val ivaIncluido: Boolean? = null,
    val estado: String? = null,
)

@Serializable
data class ContratoPullDto(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    @SerialName("empresa_id") val empresaId: String? = null,
    val numero: String? = null,
    @SerialName("fecha_inicio") val fechaInicio: String? = null,
    @SerialName("fecha_fin") val fechaFin: String? = null,
    val estado: String? = null,
)

@Serializable
data class ComensalPullDto(
    val id: String,
    @SerialName("casino_id") val casinoId: String? = null,
    val rut: String,
    val nombre: String,
    @SerialName("apellido_paterno") val apellidoPaterno: String? = null,
    @SerialName("apellido_materno") val apellidoMaterno: String? = null,
    val estado: String? = null,
)

@Serializable
data class MembresiaPullDto(
    val id: String,
    @SerialName("comensal_id") val comensalId: String,
    @SerialName("empresa_id") val empresaId: String,
    val estado: String? = null,
    @SerialName("fecha_inicio") val fechaInicio: String? = null,
    @SerialName("fecha_fin") val fechaFin: String? = null,
)

@Serializable
data class AsignacionPullDto(
    val id: String,
    @SerialName("comensal_id") val comensalId: String,
    @SerialName("servicio_id") val servicioId: String,
    @SerialName("empresa_id") val empresaId: String,
    @SerialName("contrato_id") val contratoId: String,
    @SerialName("casino_id") val casinoId: String? = null,
    /** REAL en el schema (puede venir "3500.0"). */
    val precio: Double? = null,
    val estado: String? = null,
    @SerialName("fecha_inicio") val fechaInicio: String? = null,
    @SerialName("fecha_fin") val fechaFin: String? = null,
)

@Serializable
data class TurnoPullDto(
    val id: String,
    @SerialName("comensal_id") val comensalId: String,
    @SerialName("casino_id") val casinoId: String? = null,
    @SerialName("fecha_inicio") val fechaInicio: String? = null,
    @SerialName("fecha_fin") val fechaFin: String? = null,
    @SerialName("hora_inicio") val horaInicio: String? = null,
    @SerialName("hora_fin") val horaFin: String? = null,
    @SerialName("dias_semana") val diasSemana: String? = null,
    val estado: String? = null,
)

interface CatalogoApi {
    /**
     * Delta del catalogo del casino desde `since`.
     *
     * `since` = el `server_timestamp` del pull anterior. La primera vez va
     * en null (pull completo).
     */
    @GET("api/v1/sync/pull")
    suspend fun pull(
        @Query("since") since: String? = null,
    ): PullResponse
}
