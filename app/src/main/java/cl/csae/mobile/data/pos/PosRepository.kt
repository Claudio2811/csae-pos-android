package cl.csae.mobile.data.pos

import cl.csae.mobile.data.api.ApiErrorExtractor
import cl.csae.mobile.data.auth.TokenStore
import cl.csae.mobile.data.catalogo.CatalogoRepository
import cl.csae.mobile.data.consumos.ConsumoDao
import cl.csae.mobile.data.consumos.ConsumoEntity
import cl.csae.mobile.data.consumos.SyncScheduler
import cl.csae.mobile.util.NegocioClock
import cl.csae.mobile.util.RutHelper
import kotlinx.coroutines.flow.first
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **Port a csae-cloud (2026-10-21):** logica del POS.
 *
 * ## Que cambia respecto del backend Azure
 *
 * 1. **El consumo se identifica por la TRIPLA** (comensal, servicio,
 *    contrato), no por una membresia. La empresa y el contrato salen de la
 *    ASIGNACION, que es lo que el POS cachea en Room.
 *
 * 2. **El precio lo manda el backend.** La app muestra el precio oficial de
 *    la asignacion, pero el `precio` que viaja en el push se ignora
 *    (salvo que el rol sea admin_casino/super_admin via API). Por eso la app
 *    NO lo manda: no tiene sentido.
 *
 * 3. **El push es un BATCH** (`POST /api/v1/sync/push`) y responde HTTP 200
 *    aunque un item falle. Hay que leer `results[].status` de cada uno:
 *    `created` (ok, quizá `duplicate`), `conflict` (regla "un servicio por
 *    dia") o `error` (referencias invalidas). Un `conflict` NO es un error
 *    HTTP: es el resultado de negocio.
 *
 * 4. **La idempotencia la da el `client_id`**, que es el id local del
 *    consumo. Si la red se cae y el worker reintenta, el backend devuelve el
 *    mismo consumo (`duplicate: true`), no uno nuevo.
 *
 * 5. **Offline-first**: el POS lee SIEMPRE del cache local (funciona sin
 *    red) y solo el push necesita conexion.
 */
@Singleton
class PosRepository @Inject constructor(
    private val api: PosApi,
    private val catalogo: CatalogoRepository,
    private val consumoDao: ConsumoDao,
    private val syncScheduler: SyncScheduler,
    private val tokenStore: TokenStore,
) {

    /**
     * Busca el comensal por RUT y devuelve la ficha con sus servicios.
     *
     * Primero mira el cache local (offline-first). Si no lo tiene, le
     * pregunta al servidor (el cache puede estar viejo: el comensal se dio
     * de alta hace un rato y la tablet no ha sincronizado).
     */
    suspend fun buscarComensal(rut: String): Result<ComensalPOS> {
        return try {
            Result.success(buscarComensalInternal(rut))
        } catch (e: ComensalNoEncontradoException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
        }
    }

    private suspend fun buscarComensalInternal(rut: String): ComensalPOS {
        val canonico = RutHelper.canonizarConDv(rut)
        if (canonico.isBlank()) throw ComensalNoEncontradoException(rut)

        val local = catalogo.findComensalPorRut(canonico)
        if (local != null) {
            return armarFicha(
                id = local.id,
                rut = local.rut,
                nombre = local.nombre,
                apellido = local.apellido,
                estado = if (local.activo) "activo" else "inactivo",
                asignaciones = catalogo.asignacionesDe(local.id).map { a ->
                    AsignacionLocal(
                        servicioId = a.servicioId,
                        precio = a.precio,
                        empresaId = a.empresaId,
                        contratoId = a.contratoId,
                    )
                },
            )
        }

        // Fallback remoto: el comensal no esta en el cache.
        val remoto = api.comensales(canonico).data.firstOrNull()
            ?: throw ComensalNoEncontradoException(canonico)
        val asignaciones = api.asignaciones(comensalId = remoto.id, estado = "activa").data.map { a ->
            AsignacionLocal(
                servicioId = a.servicioId,
                precio = a.precio,
                empresaId = a.empresaId,
                contratoId = a.contratoId,
            )
        }
        return armarFicha(
            id = remoto.id,
            rut = remoto.rut,
            nombre = remoto.nombre,
            apellido = listOfNotNull(
                remoto.apellidoPaterno?.takeIf { it.isNotBlank() },
                remoto.apellidoMaterno?.takeIf { it.isNotBlank() },
            ).joinToString(" "),
            estado = remoto.estado ?: "activo",
            asignaciones = asignaciones,
        )
    }

    /**
     * Registra un consumo.
     *
     * @param servicio el servicio elegido (trae empresa, contrato y precio).
     * @param fechaConsumoUtc instante ISO-8601 UTC. Si va null, se usa ahora.
     */
    suspend fun registrarConsumo(
        comensalId: String,
        comensalRut: String,
        servicio: ServicioPOS,
        fechaConsumoUtc: String? = null,
        observaciones: String? = null,
        dispositivoId: String? = null,
    ): Result<RegistrarConsumoResult> {
        return try {
            Result.success(
                registrarConsumoInternal(
                    comensalId = comensalId,
                    comensalRut = comensalRut,
                    servicio = servicio,
                    fechaConsumoUtc = fechaConsumoUtc,
                    observaciones = observaciones,
                    dispositivoId = dispositivoId,
                ),
            )
        } catch (e: PosConsumoRechazadoException) {
            // El backend rechazo la operacion: NO se reintenta. La UI
            // distingue este caso (mensaje al operador) del de red (queda
            // en la cola), asi que la excepcion se preserva.
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
        }
    }

    private suspend fun registrarConsumoInternal(
        comensalId: String,
        comensalRut: String,
        servicio: ServicioPOS,
        fechaConsumoUtc: String?,
        observaciones: String?,
        dispositivoId: String?,
    ): RegistrarConsumoResult {
        val instante = fechaConsumoUtc ?: NegocioClock.instanteUtc()
        val dia = NegocioClock.diaDeNegocio()

        // Regla "un servicio por dia" (Chequeo LOCAL, para feedback inmediato).
        // El backend la vuelve a validar: es la que manda.
        val yaConsumido = consumoDao.countForComensalServicioFecha(
            comensalId = comensalId,
            servicioId = servicio.servicioId,
            fecha = dia,
        ) > 0
        if (yaConsumido) {
            throw PosConsumoRechazadoException(
                mensaje = "El comensal ya consumio ${servicio.nombre} hoy.",
                code = 409,
                detail = "Regla un-servicio-por-dia.",
            )
        }

        // 1) Insert local (synced=false). Es la fuente de verdad para el
        //    operador: el consumo "se registro", aunque todavia no subio.
        val localId = UUID.randomUUID().toString()
        consumoDao.upsert(
            ConsumoEntity(
                id = localId,
                comensalId = comensalId,
                comensalRut = comensalRut,
                servicioId = servicio.servicioId,
                servicioNombre = servicio.nombre,
                empresaId = servicio.empresaId,
                empresaNombre = servicio.empresaRazonSocial,
                contratoId = servicio.contratoId,
                precio = servicio.precio,
                fechaConsumoUtc = instante,
                fecha = dia,
                synced = false,
                dispositivoId = dispositivoId,
                observaciones = observaciones,
            ),
        )

        // 2) Intentar subir al server.
        return try {
            val response = api.pushConsumos(
                PushRequest(
                    consumos = listOf(
                        PushItem(
                            clientId = localId,
                            comensalId = comensalId,
                            servicioId = servicio.servicioId,
                            empresaId = servicio.empresaId,
                            contratoId = servicio.contratoId,
                            // El precio lo pone el backend: no lo mandamos.
                            precio = null,
                            fechaConsumo = instante,
                            dispositivoId = dispositivoId,
                            observaciones = observaciones,
                        ),
                    ),
                ),
            )
            val resultado = response.data.results.firstOrNull { it.clientId == localId }
                ?: throw IllegalStateException("El backend no devolvio resultado para el consumo enviado.")

            when {
                resultado.esCreated -> {
                    val serverId = resultado.serverId ?: localId
                    consumoDao.markSynced(localId, serverId)
                    RegistrarConsumoResult.Confirmado(
                        consumoId = serverId,
                        localId = localId,
                        precio = servicio.precio,
                        fechaConsumo = instante,
                        duplicado = resultado.duplicate == true,
                    )
                }
                // Regla de negocio incumplida (un servicio por dia) o referencias
                // invalidas: NO se reintenta. Se borra el row local.
                resultado.esConflict || resultado.esError -> {
                    consumoDao.delete(localId)
                    throw PosConsumoRechazadoException(
                        mensaje = resultado.error ?: "El backend rechazo el consumo.",
                        code = if (resultado.esConflict) 409 else 400,
                        detail = resultado.error ?: resultado.status,
                    )
                }
                else -> {
                    // Estado desconocido: NO se borra el consumo. Borrarlo seria
                    // perder la venta por un estado que no sabemos interpretar.
                    // Queda en la cola y se reintenta.
                    consumoDao.markSyncAttemptFailed(
                        id = localId,
                        attemptAt = System.currentTimeMillis(),
                        error = "Estado inesperado del push: ${resultado.status}",
                    )
                    syncScheduler.enqueueSyncIfNeeded()
                    throw IllegalStateException("Estado inesperado del push: ${resultado.status}")
                }
            }
        } catch (e: PosConsumoRechazadoException) {
            throw e
        } catch (e: Exception) {
            // 5xx o red: dejar pending + encolar el worker (comportamiento offline).
            val apiEx = ApiErrorExtractor.extractTyped(e)
            if (apiEx.code == 401 || apiEx.code == 403) {
                // Token expirado o sin permiso: NO es un rechazo del consumo.
                // Antes se borraba la fila local y la venta se perdia: ni en la
                // cola ni en el servidor. Queda pendiente y se sube sola cuando
                // el operador vuelva a iniciar sesion.
                consumoDao.markSyncAttemptFailed(
                    id = localId,
                    attemptAt = System.currentTimeMillis(),
                    error = "Sesion expirada (HTTP ${apiEx.code})",
                )
                syncScheduler.enqueueSyncIfNeeded()
                throw PosConsumoRechazadoException(
                    mensaje = "Tu sesion expiro. Vuelve a iniciar sesion: el consumo quedo " +
                        "guardado y se subira solo.",
                    code = apiEx.code,
                    detail = apiEx.detail,
                )
            }
            if (apiEx.code != 0 && apiEx.code in 400..499) {
                // 4xx DEFINITIVO (400/409/422): el backend rechazo el body entero.
                consumoDao.delete(localId)
                throw PosConsumoRechazadoException(
                    mensaje = apiEx.mensajeParaOperador(),
                    code = apiEx.code,
                    detail = apiEx.detail,
                )
            }
            val errorMsg = apiEx.mensajeParaOperador()
            consumoDao.markSyncAttemptFailed(
                id = localId,
                attemptAt = System.currentTimeMillis(),
                error = errorMsg,
            )
            syncScheduler.enqueueSyncIfNeeded()
            RegistrarConsumoResult.Pendiente(
                localId = localId,
                mensaje = "Consumo guardado localmente. Se sincronizara automaticamente cuando haya red.\n\nDetalle: $errorMsg",
            )
        }
    }

    /**
     * Valida un ticket: lee el consumo por id.
     *
     * Un ticket valido es un consumo en estado 'registrado' (emitido pero no
     * cobrado). Si ya esta 'consumido', se devuelve con `valido=false` para
     * que el operador no cobre dos veces.
     */
    suspend fun validarTicket(consumoId: String): Result<TicketInfo> {
        return try {
            val row = api.consumo(consumoId).data
            Result.success(
                TicketInfo(
                    consumoId = row.id,
                    comensalId = row.comensalId,
                    servicioId = row.servicioId,
                    empresaId = row.empresaId,
                    contratoId = row.contratoId,
                    precio = row.precio.toLong(),
                    fechaConsumo = row.fechaConsumo.orEmpty(),
                    estado = row.estado,
                    valido = row.estado == "registrado",
                    mensaje = when (row.estado) {
                        "registrado" -> "Ticket valido."
                        "consumido" -> "Este ticket ya fue cobrado."
                        "anulado" -> "Este ticket fue anulado."
                        "revertido" -> "Este ticket fue revertido."
                        else -> "Estado desconocido: ${row.estado}"
                    },
                ),
            )
        } catch (e: Exception) {
            Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
        }
    }

    /**
     * Cobra el ticket: `POST /api/v1/consumos/:id/cobrar`.
     *
     * El backend responde 400 si el consumo ya estaba cobrado. Eso NO es un
     * error de la app: el ticket ya estaba pagado. Por eso se trata el 400
     * con el mensaje "ya fue cobrado" como un exito idempotente.
     */
    suspend fun cobrarTicket(consumoId: String, dispositivoCobro: String? = null): Result<TicketCobrado> {
        return try {
            val row = api.cobrarConsumo(
                id = consumoId,
                body = CobrarRequest(
                    dispositivoCobro = dispositivoCobro ?: dispositivoPorDefecto(),
                    observaciones = null,
                ),
            ).data
            Result.success(
                TicketCobrado(
                    consumoId = row.id,
                    precio = row.precio.toLong(),
                    estado = row.estado,
                    cobradoAt = row.cobradoAt,
                    mensaje = "Ticket cobrado.",
                ),
            )
        } catch (e: Exception) {
            val apiEx = ApiErrorExtractor.extractTyped(e)
            if (apiEx.code == 400 && apiEx.detail.contains("ya fue cobrado", ignoreCase = true)) {
                // Idempotente: el ticket ya estaba pagado.
                Result.success(
                    TicketCobrado(
                        consumoId = consumoId,
                        precio = 0L,
                        estado = "consumido",
                        cobradoAt = null,
                        mensaje = "El ticket ya estaba cobrado.",
                    ),
                )
            } else {
                Result.failure(RuntimeException(ApiErrorExtractor.extract(e), e))
            }
        }
    }

    /** UUID del dispositivo POS (para el reporte del casino). */
    suspend fun dispositivoPorDefecto(): String? = tokenStore.dispositivoActivoFlow.first()

    /**
     * Arma la ficha del comensal con sus servicios, cruzando el catalogo
     * local (nombres, precios, empresas y contratos).
     */
    private suspend fun armarFicha(
        id: String,
        rut: String,
        nombre: String,
        apellido: String,
        estado: String,
        asignaciones: List<AsignacionLocal>,
    ): ComensalPOS {
        val hoy = NegocioClock.diaDeNegocio()
        val consumosHoy = consumoDao.findByComensalYFecha(id, hoy)
        val servicios = mutableListOf<ServicioPOS>()

        for (a in asignaciones) {
            val srv = catalogo.findServicio(a.servicioId) ?: continue
            val empresa = catalogo.findEmpresa(a.empresaId)
            val contrato = catalogo.findContrato(a.contratoId)
            // El precio del backend es REAL: truncar con toLong() mostraria
            // 3.500,5 como 3.500 y el ticket imprimiria un monto distinto del
            // que se cobra. Se redondea.
            val precio = a.precio?.let { Math.round(it) } ?: Math.round(srv.precioBase)
            servicios += ServicioPOS(
                servicioId = a.servicioId,
                codigo = srv.codigo,
                nombre = srv.nombre,
                descripcion = srv.descripcion,
                precio = precio,
                ivaIncluido = srv.ivaIncluido,
                empresaId = a.empresaId,
                empresaRazonSocial = empresa?.razonSocial,
                contratoId = a.contratoId,
                contratoNumero = contrato?.numero,
                yaConsumido = consumosHoy.any { it.servicioId == a.servicioId },
            )
        }

        return ComensalPOS(
            id = id,
            rut = rut,
            nombre = nombre,
            apellido = apellido,
            nombreCompleto = listOf(nombre, apellido).filter { it.isNotBlank() }.joinToString(" "),
            estado = estado,
            activo = estado == "activo",
            servicios = servicios.sortedBy { it.nombre },
        )
    }

    /** Asignacion resumida (lo que el repositorio necesita del catalogo). */
    private data class AsignacionLocal(
        val servicioId: String,
        val precio: Double?,
        val empresaId: String,
        val contratoId: String,
    )
}

/** Ficha de un ticket (un consumo en estado 'registrado'). */
data class TicketInfo(
    val consumoId: String,
    val comensalId: String,
    val servicioId: String,
    val empresaId: String,
    val contratoId: String,
    val precio: Long,
    val fechaConsumo: String,
    /** 'registrado' | 'consumido' | 'anulado' | 'revertido'. */
    val estado: String,
    val valido: Boolean,
    val mensaje: String,
)

/** Resultado de cobrar un ticket. */
data class TicketCobrado(
    val consumoId: String,
    val precio: Long,
    val estado: String,
    val cobradoAt: String?,
    val mensaje: String,
)
