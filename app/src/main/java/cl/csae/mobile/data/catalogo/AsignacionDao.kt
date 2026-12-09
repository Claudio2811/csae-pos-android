package cl.csae.mobile.data.catalogo

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// **Port a csae-cloud (2026-10-21):** DAO de las asignaciones.
//
// `findActivaPara` es la consulta clave del POS: dado un comensal y un
// servicio devuelve la asignacion vigente, de la que salen el
// empresa_id, el contrato_id y el PRECIO OFICIAL que pide el backend en
// POST /api/v1/sync/push.
//
// OJO con el precio: la columna `precio` de `asignacion_servicio` es REAL y
// nullable en el schema. Si viene null, el backend usa el precio del
// catalogo del servicio; la app guarda 0.0 en ese caso y el backend lo
// resuelve (el precio del dispositivo SIEMPRE se ignora).
@Dao
interface AsignacionDao {

    @Query("SELECT * FROM asignaciones WHERE comensal_id = :comensalId AND estado = 'activa'")
    suspend fun findActivasDeComensal(comensalId: String): List<AsignacionEntity>

    @Query(
        "SELECT * FROM asignaciones " +
            "WHERE comensal_id = :comensalId AND servicio_id = :servicioId AND estado = 'activa' " +
            "ORDER BY fecha_inicio DESC LIMIT 1"
    )
    suspend fun findActivaPara(comensalId: String, servicioId: String): AsignacionEntity?

    @Query("SELECT * FROM asignaciones WHERE estado = 'activa'")
    fun observeActivas(): Flow<List<AsignacionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AsignacionEntity>)

    @Query("DELETE FROM asignaciones")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM asignaciones")
    suspend fun count(): Int
}
