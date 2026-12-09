package cl.csae.mobile.data.catalogo

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** **Port a csae-cloud (2026-10-21):** DAO de empresas cliente. */
@Dao
interface EmpresaDao {
    @Query("SELECT * FROM empresas WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): EmpresaEntity?

    @Query("SELECT * FROM empresas ORDER BY razon_social")
    fun observeAll(): Flow<List<EmpresaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<EmpresaEntity>)

    @Query("DELETE FROM empresas")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM empresas")
    suspend fun count(): Int
}
