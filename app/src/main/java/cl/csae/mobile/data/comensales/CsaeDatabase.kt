package cl.csae.mobile.data.comensales

import androidx.room.Database
import androidx.room.RoomDatabase
import cl.csae.mobile.data.catalogo.AsignacionDao
import cl.csae.mobile.data.catalogo.AsignacionEntity
import cl.csae.mobile.data.catalogo.ContratoDao
import cl.csae.mobile.data.catalogo.ContratoEntity
import cl.csae.mobile.data.catalogo.EmpresaDao
import cl.csae.mobile.data.catalogo.EmpresaEntity
import cl.csae.mobile.data.consumos.ConsumoEntity
import cl.csae.mobile.data.servicios.ServicioDao
import cl.csae.mobile.data.servicios.ServicioEntity

// **Sprint F47 (2026-08-16, mobile replication):** version 1 -> 2.
// Agregada columna `dispositivo_id` (TEXT, nullable) a la tabla `consumos`.
//
// **Port a csae-cloud (2026-10-21):** version 2 -> 3.
// Tablas del cache local del catalogo mas el consumo.
//
//  - `asignaciones`: NUEVA. Es la tabla que habilita el consumo (comensal +
//    servicio + contrato + empresa + precio oficial). Sin ella el POS no
//    puede armar el push de `sync/push`.
//  - `empresas` y `contratos`: NUEVAS. El endpoint `GET /api/v1/consumos/:id`
//    devuelve la fila CRUDA del consumo (sin JOINs), asi que para mostrar la
//    razon social y el numero de contrato en la pantalla de cobro hay que
//    resolverlos localmente.
//  - `servicios`: cambio de shape (ya no hay `tipo`/`unico_por_dia`, el
//    precio es REAL y el estado es textual).
//  - `comensales`: la PK pasa a ser el RUT canonico CON guion (el backend
//    compara el RUT literal) y `apellido` junta paterno+materno.
//  - `consumos`: v3 (comensal_id + empresa_id + contrato_id en vez de
//    membresia_id; el id local es el client_id de idempotencia).
//
// El DatabaseModule usa `fallbackToDestructiveMigration()`: Room borra y
// recrea la BD al detectar el schema mismatch. Esto esta OK porque TODO el
// cache es reproducible (se baja del backend con GET /api/v1/sync/pull).
// OJO: al bumpear la version se borra la cola local de consumos pendientes
// (synced=0). Es aceptable en un port, pero hay que decirlo.
@Database(
    entities = [
        ComensalEntity::class,
        ServicioEntity::class,
        AsignacionEntity::class,
        EmpresaEntity::class,
        ContratoEntity::class,
        ConsumoEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class CsaeDatabase : RoomDatabase() {
    abstract fun comensalDao(): ComensalDao
    abstract fun servicioDao(): ServicioDao
    abstract fun asignacionDao(): AsignacionDao
    abstract fun empresaDao(): EmpresaDao
    abstract fun contratoDao(): ContratoDao
    abstract fun consumoDao(): cl.csae.mobile.data.consumos.ConsumoDao
}
