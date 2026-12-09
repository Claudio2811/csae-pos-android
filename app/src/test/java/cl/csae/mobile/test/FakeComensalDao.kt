package cl.csae.mobile.test

import cl.csae.mobile.data.comensales.ComensalDao
import cl.csae.mobile.data.comensales.ComensalEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * **Sprint F50f (2026-08-17, tests del flujo offline->online):**
 * implementacion fake de [ComensalDao] para tests. Backed por un
 * MutableStateFlow (no usamos Room in-memory porque requiere Context).
 *
 * Tracking de llamadas:
 *  - upsertAllCallCount: cuantas veces se llamo upsertAll.
 *  - lastUpsertedItems: la ultima lista pasada a upsertAll.
 */
class FakeComensalDao : ComensalDao {
    private val itemsFlow = MutableStateFlow<List<ComensalEntity>>(emptyList())

    var upsertAllCallCount = 0
        private set
    var lastUpsertedItems: List<ComensalEntity> = emptyList()
        private set

    /** **Port a csae-cloud:** acceso a los items cacheados (para los tests
     *  que verifican el mapeo del pull). */
    fun allItems(): List<ComensalEntity> = itemsFlow.value

    fun setItems(items: List<ComensalEntity>) {
        itemsFlow.value = items
    }

    override fun readAllAsFlow(): Flow<List<ComensalEntity>> = itemsFlow

    override suspend fun search(q: String): List<ComensalEntity> =
        itemsFlow.value.filter {
            it.nombre.contains(q.trim('%'), ignoreCase = true) ||
            it.apellido.contains(q.trim('%'), ignoreCase = true) ||
            it.rut.contains(q.trim('%'), ignoreCase = true)
        }

    override suspend fun findByRut(rut: String): ComensalEntity? =
        itemsFlow.value.firstOrNull { it.rut == rut }

    /** **Port a csae-cloud:** el DAO ahora tiene findById (el push exige
     *  `comensal_id`, que es el id del servidor, no el RUT). */
    override suspend fun findById(id: String): ComensalEntity? =
        itemsFlow.value.firstOrNull { it.id == id }

    override suspend fun upsertAll(items: List<ComensalEntity>) {
        upsertAllCallCount++
        lastUpsertedItems = items
        val byRut = itemsFlow.value.associateBy { it.rut }.toMutableMap()
        for (item in items) byRut[item.rut] = item
        itemsFlow.value = byRut.values.toList()
    }

    override suspend fun clear() {
        itemsFlow.value = emptyList()
    }

    override suspend fun count(): Int = itemsFlow.value.size

    override suspend fun replaceAll(items: List<ComensalEntity>) {
        clear()
        upsertAll(items)
    }
}
