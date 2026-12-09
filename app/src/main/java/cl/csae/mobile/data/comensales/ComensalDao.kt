package cl.csae.mobile.data.comensales

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * **Port a csae-cloud (2026-10-21):** DAO de Comensal.
 * Estrategia offline-first:
 *  - readAllAsFlow() emite la lista cacheada (reactivo, instantaneo).
 *  - upsertAll() guarda lo que llega del pull.
 *  - search() filtra por nombre/RUT local (funciona offline).
 */
@Dao
interface ComensalDao {
    @Query("SELECT * FROM comensales WHERE activo = 1 ORDER BY nombre, apellido")
    fun readAllAsFlow(): Flow<List<ComensalEntity>>

    @Query("SELECT * FROM comensales WHERE activo = 1 AND (rut LIKE :q OR nombre LIKE :q OR apellido LIKE :q) ORDER BY nombre, apellido LIMIT 50")
    suspend fun search(q: String): List<ComensalEntity>

    /** Busca por RUT canonico (con guion: '12345678-5'). */
    @Query("SELECT * FROM comensales WHERE rut = :rut LIMIT 1")
    suspend fun findByRut(rut: String): ComensalEntity?

    /** Busca por id del servidor. Necesario para el push (exige `comensal_id`). */
    @Query("SELECT * FROM comensales WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ComensalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ComensalEntity>)

    @Query("DELETE FROM comensales")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(items: List<ComensalEntity>) {
        clear()
        upsertAll(items)
    }

    @Query("SELECT COUNT(*) FROM comensales")
    suspend fun count(): Int
}
