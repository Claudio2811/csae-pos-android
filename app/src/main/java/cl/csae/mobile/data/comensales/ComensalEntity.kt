package cl.csae.mobile.data.comensales

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

// **Port a csae-cloud (2026-10-21):** el cache local de comensales.
//
// El backend Azure exponia nombre/apellido/email/telefono/activo. csae-cloud
// expone id, casino_id, rut, nombre, apellido_paterno, apellido_materno y
// estado. Se adapta la entidad al shape nuevo conservando lo que la UI usa:
//   - `apellido` pasa a ser "apellido_paterno apellido_materno" (la UI lo
//     muestra como un solo campo).
//   - `activo` se deriva de `estado == 'activo'`.
//   - email/telefono quedan en null: el pull no los trae (no estan en la
//     allowlist de sync) y la UI no los usa.
//
// Por que el RUT es la PK y no el id:
//   - El POS busca por RUT (codigo de barras del PIN o tipeo).
//   - El RUT es estable; el id interno puede cambiar si se migra la BD.
//   - El id del servidor tambien se guarda, asi que no se pierde (y hace
//     falta para POST /api/v1/sync/push, que exige `comensal_id`).
@Entity(tableName = "comensales")
data class ComensalEntity(
    @PrimaryKey @ColumnInfo(name = "rut") val rut: String,
    @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "nombre") val nombre: String,
    @ColumnInfo(name = "apellido") val apellido: String,
    @ColumnInfo(name = "email") val email: String? = null,
    @ColumnInfo(name = "telefono") val telefono: String? = null,
    @ColumnInfo(name = "activo") val activo: Boolean = true,
    @ColumnInfo(name = "synced_at") val syncedAt: Long = System.currentTimeMillis(),
)
