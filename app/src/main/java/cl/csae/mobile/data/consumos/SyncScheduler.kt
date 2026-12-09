package cl.csae.mobile.data.consumos

// **Sprint F50f (2026-08-17, tests):** interface para desacoplar
// PosRepository de la implementacion concreta de WorkManager. Asi
// los tests pueden inyectar un fake que solo cuente las llamadas
// (sin tocar WorkManager, que requiere Context y un WorkerFactory).
interface SyncScheduler {
    fun enqueueSyncIfNeeded()
}
