package cl.csae.mobile.data.catalogo

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * **Port a csae-cloud (2026-10-21):** contrato entre la empresa cliente y el
 * casino. La asignacion de servicio apunta a un contrato, asi que el numero
 * de contrato se muestra en el ticket para que el operador y la empresa
 * coincidan en el periodo facturado.
 */
@Entity(tableName = "contratos")
data class ContratoEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "casino_id") val casinoId: String,
    @ColumnInfo(name = "empresa_id") val empresaId: String,
    @ColumnInfo(name = "numero") val numero: String,
    @ColumnInfo(name = "fecha_inicio") val fechaInicio: String? = null,
    @ColumnInfo(name = "fecha_fin") val fechaFin: String? = null,
    /** 'vigente' | 'vencido' | 'terminado' | 'suspendido'. */
    @ColumnInfo(name = "estado") val estado: String = "vigente",
    @ColumnInfo(name = "synced_at") val syncedAt: Long = System.currentTimeMillis(),
)
