package cl.csae.mobile.data.consumos

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

// **Sprint F50 (2026-08-17, mobile offline-queue + sync incremental):**
// helper para enqueue del ConsumoSyncWorker.
//
// Wrapper minimo sobre WorkManager. La idea:
//  - Cuando PosRepository.registrarConsumo() guarda un consumo offline
//    (sin red), llama a enqueueSyncIfNeeded().
//  - El worker solo corre si hay red (NetworkType.CONNECTED).
//  - Si ya hay un worker en cola, no encolamos otro (ExistingWorkPolicy.KEEP).
//  - Backoff exponencial (10s, 20s, 40s, ...) si el worker devuelve retry.
//
// Esto es OPTIMISTA: si el consumo se subio OK en el primer intento
// (online), no encolamos nada. Solo encolamos si quedo algo pendiente.
//
// **Sprint F50f (2026-08-17, tests):** implementa SyncScheduler para
// que PosRepository pueda inyectar un fake en tests.
@Singleton
class ConsumoSyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
) : SyncScheduler {
    /**
     * Encola el worker si hay consumos pendientes. Es seguro llamar
     * multiples veces: si ya hay un worker en cola, no se duplica
     * (ExistingWorkPolicy.KEEP).
     */
    override fun enqueueSyncIfNeeded() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<ConsumoSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                10,  // base 10 segundos
                TimeUnit.SECONDS,
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * Reintento PERIODICO: la cola se vacia sola aunque nadie registre un
     * consumo nuevo.
     *
     * Sin esto, un corte de red dejaba el backlog sin subir hasta que el
     * operador registrara OTRO consumo que tambien fallara por red (el unico
     * lugar desde donde se encolaba el worker).
     */
    fun schedulePeriodic() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<ConsumoSyncWorker>(
            15, // minimo que acepta WorkManager
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    companion object {
        const val UNIQUE_WORK_NAME = "consumo-sync-worker"
        const val UNIQUE_PERIODIC_NAME = "consumo-sync-periodico"
    }
}
