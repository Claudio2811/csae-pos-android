package cl.csae.mobile.data.consumos

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

// **Port a csae-cloud (2026-10-21):** Consumo = un comensal consumio un
// servicio. QUE VERSION 3.
//
// Que cambio y por que (del backend Azure a csae-cloud):
//
//  - `membresia_id` OUT, `comensal_id` + `empresa_id` + `contrato_id` IN.
//    En csae-cloud el consumo se identifica por la TRIPLA
//    (comensal, servicio, contrato) y la empresa sale de la asignacion.
//    La "membresia" (membresia_comensal) ya no participa del consumo.
//
//  - `id` es a la vez el id local Y el `client_id` que se manda al backend.
//    El backend usa `consumo_sync.client_id` como lock de idempotencia: si
//    el dispositivo reintenta el push, devuelve el MISMO consumo
//    (`duplicate: true`) en vez de duplicarlo. Antes eran dos campos
//    (id + idempotencyKey) que siempre viajaban juntos: un solo UUID es
//    menos estado que puede desincronizarse.
//
//  - `fecha_consumo_utc` es el instante ISO-8601 UTC que se manda al
//    backend ('2026-10-21T15:30:00Z'). `fecha` es el DIA DE NEGOCIO en hora
//    de Chile ('2026-10-21'): es con el que se enforce "un servicio por dia"
//    y con el que el backend cuenta.
//
//  - `servicio_nombre` y `empresa_nombre` se guardan desnormalizados para
//    que el operador vea el ticket SIN red (el backend no manda el nombre
//    del servicio en la fila cruda del consumo).
//
//  - `generar_ticket` OUT: en csae-cloud el ticket ES el consumo en estado
//    'registrado'. No hay ticket que generar.
@Entity(tableName = "consumos")
data class ConsumoEntity(
    /** UUID local. Se manda como `client_id` (clave de idempotencia). */
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "comensal_id") val comensalId: String,
    @ColumnInfo(name = "comensal_rut") val comensalRut: String,
    @ColumnInfo(name = "servicio_id") val servicioId: String,
    /** Nombre del servicio (desnormalizado para mostrarlo offline). */
    @ColumnInfo(name = "servicio_nombre") val servicioNombre: String,
    @ColumnInfo(name = "empresa_id") val empresaId: String,
    /** Razon social de la empresa (desnormalizado para mostrarlo offline). */
    @ColumnInfo(name = "empresa_nombre") val empresaNombre: String? = null,
    @ColumnInfo(name = "contrato_id") val contratoId: String,
    /** Precio oficial mostrado al operador (CLP). */
    @ColumnInfo(name = "precio") val precio: Long,
    /** Instante ISO-8601 UTC que se manda al backend. */
    @ColumnInfo(name = "fecha_consumo_utc") val fechaConsumoUtc: String,
    /** Dia de negocio en Chile ('YYYY-MM-DD'). */
    @ColumnInfo(name = "fecha") val fecha: String,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    /** true si ya se subio al backend, false si esta pendiente (modo offline). */
    @ColumnInfo(name = "synced") val synced: Boolean = false,
    /** id del consumo en el backend (cuando synced). */
    @ColumnInfo(name = "server_id") val serverId: String? = null,
    /** UUID del dispositivo POS fisico. */
    @ColumnInfo(name = "dispositivo_id") val dispositivoId: String? = null,
    /** Epoch millis del ultimo intento de sync. */
    @ColumnInfo(name = "last_sync_attempt_at") val lastSyncAttemptAt: Long? = null,
    /** Mensaje de error del ultimo intento fallido. */
    @ColumnInfo(name = "last_sync_error") val lastSyncError: String? = null,
    /**
     * true si el backend lo rechazo de forma DEFINITIVA (conflicto de reglas o
     * referencia invalida). No se reintenta mas: queda fuera de `findPending()`.
     *
     * No se borra la fila (antes se borraba): el operador tiene que poder ver
     * que el consumo existio y por que no entro, y una fila "envenenada" que se
     * reenvia eternamente bloquea la cola.
     */
    @ColumnInfo(name = "descartado") val descartado: Boolean = false,
    @ColumnInfo(name = "observaciones") val observaciones: String? = null,
)
