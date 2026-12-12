package cl.csae.mobile.data.consumos

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cl.csae.mobile.data.pos.PosApi
import cl.csae.mobile.data.pos.PushItem
import cl.csae.mobile.data.pos.PushRequest
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

/**
 * **Port a csae-cloud (2026-10-21):** sincroniza la cola de consumos
 * pendientes (synced=0) cuando hay red.
 *
 * ## Que cambio respecto del backend Azure
 *
 *  - El push ahora es un **BATCH**: `POST /api/v1/sync/push` con hasta 500
 *    consumos. Antes la app mandaba un consumo por request.
 *
 *  - La respuesta es **HTTP 200 aunque un item falle**. Por eso NO se puede
 *    mirar el status HTTP: hay que leer `results[].status` de cada item:
 *
 *      - `created` -> el consumo existe en el backend. Si trae
 *        `duplicate: true`, es que ya existia (reintento idempotente) y el
 *        `server_id` es el del primer envio. Se marca como sincronizado.
 *      - `conflict` -> regla de negocio incumplida (un servicio por dia).
 *        NO se reintenta: se deja el row con el error y se sigue.
 *      - `error` -> referencias invalidas (comensal, servicio, empresa o
 *        contrato que no existen). NO se reintenta.
 *
 *  - La **idempotencia** la da el `client_id` (= id local del consumo). Si
 *    la respuesta se pierde y el worker reintenta, el backend devuelve el
 *    MISMO consumo. Por eso `markSynced` es seguro de repetir.
 *
 * ## Politica de reintento
 *
 *  - Error transitorio (5xx, 408, 429, IOException): `Result.retry()` con
 *    backoff exponencial.
 *  - Errores de negocio (conflict/error): NO se reintentan, pero tampoco
 *    bloquean la cola: el worker sigue con el siguiente item.
 */
@HiltWorker
class ConsumoSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val consumoDao: ConsumoDao,
    private val posApi: PosApi,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val pending = consumoDao.findPending()
        if (pending.isEmpty()) {
            Log.d(TAG, "no hay consumos pendientes, nada que sync")
            return Result.success()
        }

        Log.d(TAG, "sincronizando ${pending.size} consumos pendientes")
        val now = System.currentTimeMillis()
        var hasTransientFailure = false

        for (lote in pending.chunked(LOTE_MAX)) {
            try {
                val response = posApi.pushConsumos(
                    PushRequest(
                        consumos = lote.map { c ->
                            PushItem(
                                clientId = c.id,
                                comensalId = c.comensalId,
                                servicioId = c.servicioId,
                                empresaId = c.empresaId,
                                contratoId = c.contratoId,
                                // El precio lo pone el backend (el de la
                                // asignacion). El del dispositivo se ignora.
                                precio = null,
                                fechaConsumo = c.fechaConsumoUtc,
                                dispositivoId = c.dispositivoId,
                                observaciones = c.observaciones,
                            )
                        },
                    ),
                )

                for (resultado in response.data.results) {
                    when {
                        resultado.esCreated -> {
                            val serverId = resultado.serverId ?: resultado.clientId
                            consumoDao.markSynced(resultado.clientId, serverId)
                            Log.d(
                                TAG,
                                "consumo ${resultado.clientId} sincronizado -> serverId=$serverId" +
                                    if (resultado.duplicate == true) " (duplicado)" else "",
                            )
                        }
                        resultado.esConflict -> {
                            // Rechazo DEFINITIVO (regla de negocio): no se
                            // reintenta mas. Antes se dejaba la fila en
                            // `synced=0` y se reenviaba en cada corrida para
                            // siempre, bloqueando la cola.
                            consumoDao.markDescartado(
                                resultado.clientId, now, resultado.error ?: "conflicto de reglas de negocio",
                            )
                            Log.w(TAG, "consumo ${resultado.clientId} descartado por conflicto: ${resultado.error}")
                        }
                        resultado.esError -> {
                            consumoDao.markDescartado(
                                resultado.clientId, now, resultado.error ?: "error al registrar el consumo",
                            )
                            Log.w(TAG, "consumo ${resultado.clientId} descartado por error: ${resultado.error}")
                        }
                        else -> {
                            consumoDao.markSyncAttemptFailed(
                                resultado.clientId, now, "estado desconocido: ${resultado.status}",
                            )
                            hasTransientFailure = true
                        }
                    }
                }
            } catch (e: HttpException) {
                val code = e.code()
                val errorMsg = "HTTP $code: ${e.message()}"
                Log.w(TAG, "lote de ${lote.size} consumos fallo sync: $errorMsg")
                for (c in lote) consumoDao.markSyncAttemptFailed(c.id, now, errorMsg)
                // 401/403 = token expirado o sin permiso: es TRANSITORIO, se
                // reintenta cuando el operador vuelve a loguearse. Antes se
                // devolvia success() y WorkManager no volvia a intentarlo nunca.
                if (code in 500..599 || code == 408 || code == 429 || code == 401 || code == 403) {
                    hasTransientFailure = true
                }
            } catch (e: IOException) {
                Log.w(TAG, "lote de ${lote.size} consumos fallo sync (red): ${e.message}")
                for (c in lote) consumoDao.markSyncAttemptFailed(c.id, now, e.message ?: "network error")
                hasTransientFailure = true
            } catch (e: Exception) {
                Log.e(TAG, "error inesperado en el sync de ${lote.size} consumos", e)
                for (c in lote) consumoDao.markSyncAttemptFailed(c.id, now, e.message ?: e.javaClass.simpleName)
                // No marcamos transient; dejamos que el operador investigue.
            }
        }

        return if (hasTransientFailure) {
            Log.w(TAG, "quedan consumos con error transitorio, reintentar")
            Result.retry()
        } else {
            Log.d(TAG, "sync completo (puede haber dejado algunos con error 4xx)")
            Result.success()
        }
    }

    companion object {
        private const val TAG = "ConsumoSyncWorker"

        /** El backend acepta hasta 500 consumos por push. */
        const val LOTE_MAX = 100
    }
}
