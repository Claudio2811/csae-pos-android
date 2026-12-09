package cl.csae.mobile.data.catalogo

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** **Port a csae-cloud (2026-10-21):** DAO de contratos. */
@Dao
interface ContratoDao {
    @Query("SELECT * FROM contratos WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ContratoEntity?

    @Query("SELECT * FROM contratos ORDER BY numero")
    fun observeAll(): Flow<List<ContratoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ContratoEntity>)

    @Query("DELETE FROM contratos")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM contratos")
    suspend fun count(): Int
}
