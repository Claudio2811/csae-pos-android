package cl.csae.mobile

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * **Sprint Mobile 1 (2026-08-16):** Application class.
 * Hilt genera el grafo de dependencias en `@HiltAndroidApp`.
 * Registrar en AndroidManifest como `android:name=".CsaeApp"`.
 *
 * **Sprint F50 (2026-08-17, mobile offline-queue):** implementa
 * Configuration.Provider para que WorkManager use el HiltWorkerFactory.
 * Asi el ConsumoSyncWorker puede inyectar ConsumoDao + PosApi.
 * Importante: NO usamos el WorkManagerInitializer por default
 * (ver AndroidManifest con `tools:node="remove"`); dejamos que Hilt
 * lo cree on-demand con la factory.
 */
@HiltAndroidApp
class CsaeApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var syncManager: cl.csae.mobile.data.consumos.ConsumoSyncManager

    override fun onCreate() {
        super.onCreate()
        // SQLCipher: la libreria nativa hay que cargarla antes de abrir la base.
        try {
            System.loadLibrary("sqlcipher")
        } catch (e: UnsatisfiedLinkError) {
            android.util.Log.e("CsaeApp", "No se pudo cargar sqlcipher: ${e.message}")
        }
        // La cola de consumos se vacia sola: sin esto solo se reintentaba
        // cuando el operador registraba otro consumo que tambien fallaba.
        syncManager.schedulePeriodic()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()
}
