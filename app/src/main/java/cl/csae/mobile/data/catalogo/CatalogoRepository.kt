package cl.csae.mobile.data.catalogo

import cl.csae.mobile.data.auth.TokenStore
import cl.csae.mobile.data.comensales.ComensalDao
import cl.csae.mobile.data.comensales.ComensalEntity
import cl.csae.mobile.data.servicios.ServicioDao
import cl.csae.mobile.data.servicios.ServicioEntity
import cl.csae.mobile.util.RutHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **Port a csae-cloud (2026-10-21):** repositorio del CATALOGO.
 *
 * En el backend Azure el POS bajaba `/comensales` y `/servicios` por
 * separado, con paginacion y `?modifiedSince`. csae-cloud tiene UN solo
 * endpoint para todo eso:
 *
 * ```
 * GET /api/v1/sync/pull?since=<cursor>
 * ```
 *
 * que devuelve el delta de empresas, servicios, contratos, comensales,
 * membresias, asignaciones y turnos del casino, mas un `server_timestamp`
 * que es el cursor del proximo pull.
 *
 * ## El cursor
 *
 * `server_timestamp` va en UTC con formato `'YYYY-MM-DD HH:MM:SS'` (NO ISO
 * con 'T'): es exactamente el formato de la columna `updated_at` con la que
 * el backend compara, y la comparacion es TEXTUAL. Si el app mandara un ISO
 * con 'T', el espacio (0x20) es menor que 'T' (0x54) y el cliente NUNCA
 * veria los cambios del mismo dia.
 *
 * ## Truncado
 *
 * `truncado: true` significa que alguna tabla lleno su limite de 1000 filas:
 * el proximo pull sigue desde el cursor y no se pierde nada. El repositorio
 * hace el pull en bucle hasta que el servidor deje de truncar.
 *
 * ## Offline
 *
 * Todo el catalogo queda en Room. El POS lee SIEMPRE del cache local
 * (funciona sin red) y solo el push de consumos necesita conexion.
 */
@Singleton
class CatalogoRepository @Inject constructor(
    private val api: CatalogoApi,
    private val comensalDao: ComensalDao,
    private val servicioDao: ServicioDao,
    private val asignacionDao: AsignacionDao,
    private val empresaDao: EmpresaDao,
    private val contratoDao: ContratoDao,
    private val tokenStore: TokenStore,
) {

    /** Comensales del casino (cache local, reactivo). */
    fun observeComensales(): Flow<List<ComensalEntity>> = comensalDao.readAllAsFlow()

    /** Catalogo de servicios (cache local, reactivo). */
    fun observeServicios(): Flow<List<ServicioEntity>> = servicioDao.observeActivos()

    /** Busca un comensal por RUT en el cache local (acepta cualquier formato). */
    suspend fun findComensalPorRut(rut: String): ComensalEntity? =
        comensalDao.findByRut(RutHelper.canonizarConDv(rut))

    /** Busqueda local por nombre/apellido/RUT (funciona offline). */
    suspend fun buscarLocal(query: String): List<ComensalEntity> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return comensalDao.search("%${q}%")
    }

    /** Asignaciones activas de un comensal: de salen empresa, contrato y precio. */
    suspend fun asignacionesDe(comensalId: String): List<AsignacionEntity> =
        asignacionDao.findActivasDeComensal(comensalId)

    /** Asignacion activa de un comensal para un servicio (la que habilita el consumo). */
    suspend fun findAsignacion(comensalId: String, servicioId: String): AsignacionEntity? =
        asignacionDao.findActivaPara(comensalId, servicioId)

    suspend fun findEmpresa(id: String): EmpresaEntity? = empresaDao.findById(id)

    suspend fun findContrato(id: String): ContratoEntity? = contratoDao.findById(id)

    suspend fun findServicio(id: String): ServicioEntity? = servicioDao.findById(id)

    /**
     * Baja el delta del catalogo y lo guarda en el cache local.
     *
     * El cursor se guarda SIEMPRE despues de cada pull (incluso si vino
     * truncado): asi, si la app se muere a mitad de camino, el proximo pull
     * sigue desde donde quedo y no se pierde ni se duplica.
     */
    suspend fun sync(): Result<PullSummary> = runCatching {
        var cursor = tokenStore.pullCursorFlow.first()
        var pulls = 0
        var comensales = 0
        var servicios = 0
        var asignaciones = 0
        var truncado = false
        var casinoNombre: String? = null

        do {
            val response = api.pull(cursor)
            val data = response.data

            if (!data.casino?.razonSocial.isNullOrBlank()) casinoNombre = data.casino?.razonSocial

            if (data.comensales.isNotEmpty()) {
                comensalDao.upsertAll(data.comensales.map { it.toEntity() })
                comensales += data.comensales.size
            }
            if (data.servicios.isNotEmpty()) {
                servicioDao.upsertAll(data.servicios.map { it.toEntity() })
                servicios += data.servicios.size
            }
            if (data.asignaciones.isNotEmpty()) {
                asignacionDao.upsertAll(data.asignaciones.map { it.toEntity() })
                asignaciones += data.asignaciones.size
            }
            if (data.empresas.isNotEmpty()) {
                empresaDao.upsertAll(data.empresas.map { it.toEntity() })
            }
            if (data.contratos.isNotEmpty()) {
                contratoDao.upsertAll(data.contratos.map { it.toEntity() })
            }

            cursor = data.serverTimestamp
            tokenStore.setPullCursor(cursor)
            truncado = data.truncado
            pulls++
        } while (truncado && pulls < MAX_PULLS_POR_LLAMADA)

        if (!casinoNombre.isNullOrBlank()) tokenStore.setCasinoNombre(casinoNombre)
        PullSummary(
            comensales = comensales,
            servicios = servicios,
            asignaciones = asignaciones,
            pulls = pulls,
            truncado = truncado,
        )
    }

    companion object {
        /** Tope de pulls encadenados cuando el servidor trunca. */
        const val MAX_PULLS_POR_LLAMADA = 10
    }
}

/** Resumen de una sincronizacion del catalogo. */
data class PullSummary(
    val comensales: Int,
    val servicios: Int,
    val asignaciones: Int,
    val pulls: Int,
    val truncado: Boolean,
)

// =====================================================
// Mapeos DTO -> entidad Room
// =====================================================

private fun ComensalPullDto.toEntity() = ComensalEntity(
    // La PK local es el RUT canonico CON guion (es lo que usa el POS para buscar).
    rut = rut,
    id = id,
    nombre = nombre,
    apellido = listOfNotNull(
        apellidoPaterno?.takeIf { it.isNotBlank() },
        apellidoMaterno?.takeIf { it.isNotBlank() },
    ).joinToString(" "),
    email = null,
    telefono = null,
    activo = (estado ?: "activo") == "activo",
)

private fun ServicioPullDto.toEntity() = ServicioEntity(
    id = id,
    casinoId = casinoId.orEmpty(),
    codigo = codigo.orEmpty(),
    nombre = nombre,
    descripcion = descripcion,
    precioBase = precioBase ?: 0.0,
    ivaIncluido = ivaIncluido ?: true,
    estado = estado ?: "activo",
)

private fun AsignacionPullDto.toEntity() = AsignacionEntity(
    id = id,
    comensalId = comensalId,
    servicioId = servicioId,
    empresaId = empresaId,
    contratoId = contratoId,
    casinoId = casinoId.orEmpty(),
    precio = precio,
    estado = estado ?: "activa",
    fechaInicio = fechaInicio,
    fechaFin = fechaFin,
)

private fun EmpresaPullDto.toEntity() = EmpresaEntity(
    id = id,
    casinoId = casinoId.orEmpty(),
    rut = rut,
    razonSocial = razonSocial.orEmpty(),
    nombreFantasia = nombreFantasia,
    estado = estado ?: "activa",
)

private fun ContratoPullDto.toEntity() = ContratoEntity(
    id = id,
    casinoId = casinoId.orEmpty(),
    empresaId = empresaId.orEmpty(),
    numero = numero.orEmpty(),
    fechaInicio = fechaInicio,
    fechaFin = fechaFin,
    estado = estado ?: "vigente",
)
