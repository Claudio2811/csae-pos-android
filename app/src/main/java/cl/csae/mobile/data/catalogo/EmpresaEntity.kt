package cl.csae.mobile.data.catalogo

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * **Port a csae-cloud (2026-10-21):** empresa cliente del casino.
 *
 * Se cachea para poder mostrar la RAZON SOCIAL en el ticket sin pegarle al
 * backend: el endpoint `GET /api/v1/consumos/:id` devuelve la fila cruda del
 * consumo (sin JOINs), asi que la empresa y el contrato no vienen ahi.
 *
 * La razon social es el dato que el operador necesita ver en la pantalla de
 * cobro para confirmar a quien se le esta imputando.
 */
@Entity(tableName = "empresas")
data class EmpresaEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "casino_id") val casinoId: String,
    @ColumnInfo(name = "rut") val rut: String? = null,
    @ColumnInfo(name = "razon_social") val razonSocial: String,
    @ColumnInfo(name = "nombre_fantasia") val nombreFantasia: String? = null,
    /** 'activa' | 'inactiva' | 'bloqueada'. */
    @ColumnInfo(name = "estado") val estado: String = "activa",
    @ColumnInfo(name = "synced_at") val syncedAt: Long = System.currentTimeMillis(),
)
