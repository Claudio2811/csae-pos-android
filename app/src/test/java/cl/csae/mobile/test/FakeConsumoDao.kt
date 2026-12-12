package cl.csae.mobile.test

import cl.csae.mobile.data.consumos.ConsumoDao
import cl.csae.mobile.data.consumos.ConsumoEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * **Port a csae-cloud (2026-10-21):** fake in-memory de [ConsumoDao].
 *
 * Backed por un MutableStateFlow (no usamos Room in-memory porque requiere
 * Context).
 *
 * Tracking de llamadas:
 *  - upsertCallCount, lastUpsertedItem
 *  - markSyncedCallCount, lastSyncedId, lastSyncedServerId
 *  - markSyncAttemptFailedCallCount, lastFailedId, lastFailedError
 *  - findPendingCallCount
 */
class FakeConsumoDao : ConsumoDao {
    private val itemsFlow = MutableStateFlow<List<ConsumoEntity>>(emptyList())

    var upsertCallCount = 0
        private set
    var lastUpsertedItem: ConsumoEntity? = null
        private set
    var markSyncedCallCount = 0
        private set
    var lastSyncedId: String? = null
        private set
    var lastSyncedServerId: String? = null
        private set
    var markSyncAttemptFailedCallCount = 0
        private set
    var lastFailedId: String? = null
        private set
    var lastFailedError: String? = null
        private set
    var findPendingCallCount = 0
        private set
    var deleteCallCount = 0
        private set

    fun setItems(items: List<ConsumoEntity>) {
        itemsFlow.value = items
    }

    fun allItems(): List<ConsumoEntity> = itemsFlow.value

    override suspend fun findByComensalYFecha(comensalId: String, fecha: String): List<ConsumoEntity> =
        itemsFlow.value.filter { it.comensalId == comensalId && it.fecha == fecha }

    override suspend fun findPending(): List<ConsumoEntity> {
        findPendingCallCount++
        return itemsFlow.value.filter { !it.synced && !it.descartado }
    }

    override suspend fun countForComensalServicioFecha(
        comensalId: String,
        servicioId: String,
        fecha: String,
    ): Int = itemsFlow.value.count {
        it.comensalId == comensalId && it.servicioId == servicioId && it.fecha == fecha
    }

    override suspend fun upsert(item: ConsumoEntity) {
        upsertCallCount++
        lastUpsertedItem = item
        val byId = itemsFlow.value.associateBy { it.id }.toMutableMap()
        byId[item.id] = item
        itemsFlow.value = byId.values.toList()
    }

    override suspend fun upsertAll(items: List<ConsumoEntity>) {
        for (item in items) upsert(item)
    }

    override suspend fun markSynced(id: String, serverId: String) {
        markSyncedCallCount++
        lastSyncedId = id
        lastSyncedServerId = serverId
        itemsFlow.value = itemsFlow.value.map {
            if (it.id == id) it.copy(synced = true, serverId = serverId, lastSyncError = null)
            else it
        }
    }

    override suspend fun markSyncAttemptFailed(id: String, attemptAt: Long, error: String) {
        markSyncAttemptFailedCallCount++
        lastFailedId = id
        lastFailedError = error
        itemsFlow.value = itemsFlow.value.map {
            if (it.id == id) it.copy(lastSyncAttemptAt = attemptAt, lastSyncError = error)
            else it
        }
    }

    var markDescartadoCallCount = 0
        private set

    override suspend fun markDescartado(id: String, attemptAt: Long, error: String) {
        markDescartadoCallCount++
        itemsFlow.value = itemsFlow.value.map {
            if (it.id == id) it.copy(descartado = true, lastSyncAttemptAt = attemptAt, lastSyncError = error)
            else it
        }
    }

    override suspend fun findById(id: String): ConsumoEntity? =
        itemsFlow.value.firstOrNull { it.id == id }

    override suspend fun countPending(): Int = itemsFlow.value.count { !it.synced && !it.descartado }

    override fun observeByComensal(comensalId: String): Flow<List<ConsumoEntity>> =
        MutableStateFlow(itemsFlow.value.filter { it.comensalId == comensalId })

    override fun observeAll(): Flow<List<ConsumoEntity>> = itemsFlow

    override suspend fun delete(id: String) {
        deleteCallCount++
        itemsFlow.value = itemsFlow.value.filter { it.id != id }
    }
}
