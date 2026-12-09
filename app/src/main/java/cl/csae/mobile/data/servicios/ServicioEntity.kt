package cl.csae.mobile.data.servicios

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * **Port a csae-cloud (2026-10-21):** catalogo de servicios del casino.
 *
 * El backend Azure exponia `tipo: Int`, `tipoNombre`, `unicoPorDia` e
 * `iconoUrl`. csae-cloud no tiene nada de eso: la tabla `servicio` es
 * (id, casino_id, codigo, nombre, descripcion, precio_base, iva_incluido,
 * estado).
 *
 * El campo `precio_base` es REAL en el schema: puede venir "3500.0".
 *
 * La regla "un servicio por dia" ya NO es una columna del servicio: en
 * csae-cloud la regla es global (un comensal no repite el mismo servicio
 * el mismo dia, sin importar el servicio). La aplica el backend en
 * `src/lib/consumo.ts`.
 */
@Entity(tableName = "servicios")
data class ServicioEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "casino_id") val casinoId: String,
    /** Codigo corto del servicio (DES, ALM, CEN, COL). */
    @ColumnInfo(name = "codigo") val codigo: String,
    @ColumnInfo(name = "nombre") val nombre: String,
    @ColumnInfo(name = "descripcion") val descripcion: String? = null,
    /** Precio base del catalogo del casino (CLP). */
    @ColumnInfo(name = "precio_base") val precioBase: Double = 0.0,
    @ColumnInfo(name = "iva_incluido") val ivaIncluido: Boolean = true,
    /** 'activo' | 'inactivo'. */
    @ColumnInfo(name = "estado") val estado: String = "activo",
    @ColumnInfo(name = "synced_at") val syncedAt: Long = System.currentTimeMillis(),
) {
    /** Solo los servicios activos se pueden consumir. */
    val activo: Boolean get() = estado == "activo"
}
