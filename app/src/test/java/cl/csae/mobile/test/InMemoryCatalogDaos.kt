package cl.csae.mobile.test

import cl.csae.mobile.data.catalogo.AsignacionDao
import cl.csae.mobile.data.catalogo.AsignacionEntity
import cl.csae.mobile.data.catalogo.ContratoDao
import cl.csae.mobile.data.catalogo.ContratoEntity
import cl.csae.mobile.data.catalogo.EmpresaDao
import cl.csae.mobile.data.catalogo.EmpresaEntity
import cl.csae.mobile.data.servicios.ServicioDao
import cl.csae.mobile.data.servicios.ServicioEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * **Port a csae-cloud (2026-10-21):** fakes in-memory de los DAOs del
 * catalogo (servicios, asignaciones, empresas, contratos).
 *
 * No usamos Room in-memory porque requiere Context; estos fakes son
 * MutableStateFlow puros, igual que [FakeComensalDao] y [FakeConsumoDao].
 *
 * Sirven para armar un [cl.csae.mobile.data.catalogo.CatalogoRepository]
 * REAL en los tests: asi se prueba tambien el mapeo DTO -> entidad.
 */

/** **Port a csae-cloud:** el DAO de servicios cambio de shape. */
class FakeServicioDao : ServicioDao {
    private val itemsFlow = MutableStateFlow<List<ServicioEntity>>(emptyList())

    var upsertAllCallCount = 0
        private set
    var lastUpsertedItems: List<ServicioEntity> = emptyList()
        private set

    fun setItems(items: List<ServicioEntity>) {
        itemsFlow.value = items
    }

    fun allItems(): List<ServicioEntity> = itemsFlow.value

    override fun observeActivos(): Flow<List<ServicioEntity>> =
        itemsFlow.map { list -> list.filter { it.activo } }

    override suspend fun findById(id: String): ServicioEntity? =
        itemsFlow.value.firstOrNull { it.id == id }

    override suspend fun upsertAll(items: List<ServicioEntity>) {
        upsertAllCallCount++
        lastUpsertedItems = items
        val byId = itemsFlow.value.associateBy { it.id }.toMutableMap()
        for (item in items) byId[item.id] = item
        itemsFlow.value = byId.values.toList()
    }

    override suspend fun clear() {
        itemsFlow.value = emptyList()
    }

    override suspend fun count(): Int = itemsFlow.value.size
}

/** **Port a csae-cloud:** DAO nuevo (tabla `asignaciones`). */
class FakeAsignacionDao : AsignacionDao {
    private val itemsFlow = MutableStateFlow<List<AsignacionEntity>>(emptyList())

    var upsertAllCallCount = 0
        private set
    var lastUpsertedItems: List<AsignacionEntity> = emptyList()
        private set

    fun setItems(items: List<AsignacionEntity>) {
        itemsFlow.value = items
    }

    fun allItems(): List<AsignacionEntity> = itemsFlow.value

    override suspend fun findActivasDeComensal(comensalId: String): List<AsignacionEntity> =
        itemsFlow.value.filter { it.comensalId == comensalId && it.estado == "activa" }

    override suspend fun findActivaPara(comensalId: String, servicioId: String): AsignacionEntity? =
        itemsFlow.value
            .filter { it.comensalId == comensalId && it.servicioId == servicioId && it.estado == "activa" }
            .maxByOrNull { it.fechaInicio ?: "" }

    override fun observeActivas(): Flow<List<AsignacionEntity>> =
        itemsFlow.map { list -> list.filter { it.estado == "activa" } }

    override suspend fun upsertAll(items: List<AsignacionEntity>) {
        upsertAllCallCount++
        lastUpsertedItems = items
        val byId = itemsFlow.value.associateBy { it.id }.toMutableMap()
        for (item in items) byId[item.id] = item
        itemsFlow.value = byId.values.toList()
    }

    override suspend fun clear() {
        itemsFlow.value = emptyList()
    }

    override suspend fun count(): Int = itemsFlow.value.size
}

/** **Port a csae-cloud:** DAO nuevo (tabla `empresas`). */
class FakeEmpresaDao : EmpresaDao {
    private val itemsFlow = MutableStateFlow<List<EmpresaEntity>>(emptyList())

    fun setItems(items: List<EmpresaEntity>) {
        itemsFlow.value = items
    }

    fun allItems(): List<EmpresaEntity> = itemsFlow.value

    override suspend fun findById(id: String): EmpresaEntity? =
        itemsFlow.value.firstOrNull { it.id == id }

    override fun observeAll(): Flow<List<EmpresaEntity>> = itemsFlow

    override suspend fun upsertAll(items: List<EmpresaEntity>) {
        val byId = itemsFlow.value.associateBy { it.id }.toMutableMap()
        for (item in items) byId[item.id] = item
        itemsFlow.value = byId.values.toList()
    }

    override suspend fun clear() {
        itemsFlow.value = emptyList()
    }

    override suspend fun count(): Int = itemsFlow.value.size
}

/** **Port a csae-cloud:** DAO nuevo (tabla `contratos`). */
class FakeContratoDao : ContratoDao {
    private val itemsFlow = MutableStateFlow<List<ContratoEntity>>(emptyList())

    fun setItems(items: List<ContratoEntity>) {
        itemsFlow.value = items
    }

    fun allItems(): List<ContratoEntity> = itemsFlow.value

    override suspend fun findById(id: String): ContratoEntity? =
        itemsFlow.value.firstOrNull { it.id == id }

    override fun observeAll(): Flow<List<ContratoEntity>> = itemsFlow

    override suspend fun upsertAll(items: List<ContratoEntity>) {
        val byId = itemsFlow.value.associateBy { it.id }.toMutableMap()
        for (item in items) byId[item.id] = item
        itemsFlow.value = byId.values.toList()
    }

    override suspend fun clear() {
        itemsFlow.value = emptyList()
    }

    override suspend fun count(): Int = itemsFlow.value.size
}
