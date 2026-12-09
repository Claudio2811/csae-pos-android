package cl.csae.mobile.data.catalogo

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

// **Port a csae-cloud (2026-10-21):** la ASIGNACION es el objeto que
// reemplaza a la "membresia" del backend Azure.
//
// En el backend viejo, el POS mandaba `membresiaId` y el backend resolvia el
// contrato. En csae-cloud el consumo se identifica por la TRIPLA
// (comensal, servicio, contrato) y la empresa sale de la asignacion:
//   asignacion_servicio(comensal_id, servicio_id, contrato_id, empresa_id, precio)
//
// Por eso esta tabla es OBLIGATORIA para registrar un consumo: sin ella el
// POS no sabe que empresa y que contrato facturan el servicio, y el backend
// los exige en POST /api/v1/sync/push.
//
// El precio que se guarda es el OFICIAL (el de la asignacion). El backend
// ignora el precio que manda el dispositivo: manda el suyo.
//
// La tabla se llena desde GET /api/v1/sync/pull (ver CatalogoRepository).
@Entity(tableName = "asignaciones")
data class AsignacionEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "comensal_id") val comensalId: String,
    @ColumnInfo(name = "servicio_id") val servicioId: String,
    @ColumnInfo(name = "empresa_id") val empresaId: String,
    @ColumnInfo(name = "contrato_id") val contratoId: String,
    @ColumnInfo(name = "casino_id") val casinoId: String,
    /** Precio oficial del servicio para esta empresa (CLP).
     *  NULL en el schema: cuando es null manda el precio del catalogo
     *  (`servicio.precio_base`). La app lo guarda como null para poder
     *  distinguir "no definido" de "precio 0". */
    @ColumnInfo(name = "precio") val precio: Double?,
    /** 'activa' | 'inactiva' | 'suspendida'. Solo las activas se pueden consumir. */
    @ColumnInfo(name = "estado") val estado: String,
    @ColumnInfo(name = "fecha_inicio") val fechaInicio: String? = null,
    @ColumnInfo(name = "fecha_fin") val fechaFin: String? = null,
)
