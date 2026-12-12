package cl.csae.mobile.data.consumos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// **Port a csae-cloud (2026-10-21):** DAO de Consumo.
//
// La cola de pendientes (`synced = 0`) es lo que consume el
// ConsumoSyncWorker. El `id` local es el `client_id` de idempotencia.
@Dao
interface ConsumoDao {
    /** Consumos del dia de negocio para un comensal. */
    @Query("SELECT * FROM consumos WHERE comensal_id = :comensalId AND fecha = :fecha")
    suspend fun findByComensalYFecha(comensalId: String, fecha: String): List<ConsumoEntity>

    /** Consumos pendientes de subir al backend (synced=0 y no descartados). */
    @Query("SELECT * FROM consumos WHERE synced = 0 AND descartado = 0 ORDER BY created_at ASC")
    suspend fun findPending(): List<ConsumoEntity>

    @Query("SELECT COUNT(*) FROM consumos WHERE comensal_id = :comensalId AND servicio_id = :servicioId AND fecha = :fecha")
    suspend fun countForComensalServicioFecha(
        comensalId: String,
        servicioId: String,
        fecha: String,
    ): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ConsumoEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ConsumoEntity>)

    /** Marca un consumo como subido al backend. */
    @Query("UPDATE consumos SET synced = 1, server_id = :serverId, last_sync_error = NULL WHERE id = :id")
    suspend fun markSynced(id: String, serverId: String)

    /** Registra un intento de sync fallido (transitorio: se reintenta). */
    @Query("UPDATE consumos SET last_sync_attempt_at = :attemptAt, last_sync_error = :error WHERE id = :id")
    suspend fun markSyncAttemptFailed(id: String, attemptAt: Long, error: String)

    /**
     * Marca un consumo como rechazado de forma DEFINITIVA por el backend
     * (conflicto de reglas o referencia invalida). Sale de `findPending()` para
     * que no se reenvie eternamente, pero la fila NO se borra: el operador
     * tiene que poder ver que el consumo existio y por que no entro.
     */
    @Query("UPDATE consumos SET descartado = 1, last_sync_attempt_at = :attemptAt, last_sync_error = :error WHERE id = :id")
    suspend fun markDescartado(id: String, attemptAt: Long, error: String)

    /** Busca un consumo por id local (= client_id). */
    @Query("SELECT * FROM consumos WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ConsumoEntity?

    /** Cuenta cuantos consumos pendientes hay (los descartados no cuentan). */
    @Query("SELECT COUNT(*) FROM consumos WHERE synced = 0 AND descartado = 0")
    suspend fun countPending(): Int

    @Query("SELECT * FROM consumos WHERE comensal_id = :comensalId ORDER BY created_at DESC LIMIT 20")
    fun observeByComensal(comensalId: String): Flow<List<ConsumoEntity>>

    /** Todos los consumos locales, del mas nuevo al mas viejo. */
    @Query("SELECT * FROM consumos ORDER BY created_at DESC")
    fun observeAll(): Flow<List<ConsumoEntity>>

    /** Borra un consumo local (cuando el backend lo rechazo con 4xx). */
    @Query("DELETE FROM consumos WHERE id = :id")
    suspend fun delete(id: String)
}
