package cl.csae.mobile.data.servicios

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * **Port a csae-cloud (2026-10-21):** DAO del catalogo de servicios.
 * El cache local se llena desde GET /api/v1/sync/pull (no hay un endpoint
 * `/servicios` propio en el flujo offline de la app).
 */
@Dao
interface ServicioDao {
    @Query("SELECT * FROM servicios WHERE estado = 'activo' ORDER BY nombre")
    fun observeActivos(): Flow<List<ServicioEntity>>

    @Query("SELECT * FROM servicios WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ServicioEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ServicioEntity>)

    @Query("DELETE FROM servicios")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM servicios")
    suspend fun count(): Int
}
