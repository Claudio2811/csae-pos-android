package cl.csae.mobile.data.pos

import cl.csae.mobile.data.catalogo.AsignacionEntity
import cl.csae.mobile.data.catalogo.CatalogoApi
import cl.csae.mobile.data.catalogo.CatalogoRepository
import cl.csae.mobile.data.catalogo.ContratoEntity
import cl.csae.mobile.data.catalogo.EmpresaEntity
import cl.csae.mobile.data.comensales.ComensalEntity
import cl.csae.mobile.data.consumos.SyncScheduler
import cl.csae.mobile.data.servicios.ServicioEntity
import cl.csae.mobile.test.FakeAsignacionDao
import cl.csae.mobile.test.FakeComensalDao
import cl.csae.mobile.test.FakeConsumoDao
import cl.csae.mobile.test.FakeContratoDao
import cl.csae.mobile.test.FakeEmpresaDao
import cl.csae.mobile.test.FakeServicioDao
import cl.csae.mobile.test.TestTokenStore
import cl.csae.mobile.util.NegocioClock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * **Port a csae-cloud (2026-10-21):** tests del flujo offline-first de
 * [PosRepository] contra csae-cloud.
 *
 * Cubre los caminos que importan:
 *
 *  1. **Push OK**: el backend responde `results[].status = "created"` ->
 *     el consumo queda local, se marca `synced` y se devuelve
 *     [RegistrarConsumoResult.Confirmado].
 *  2. **Idempotencia**: `status = "created"` con `duplicate = true` ->
 *     el backend ya tenia el consumo (reintento): NO se duplica.
 *  3. **Conflict**: `status = "conflict"` (regla "un servicio por dia") ->
 *     el backend NO lo acepto: se borra el row local, NO se reintenta.
 *  4. **Error**: `status = "error"` (referencias invalidas) -> igual que
 *     conflict, pero con code 400.
 *  5. **Sin red / 5xx**: el consumo queda pendiente en la cola local y se
 *     encola el worker -> [RegistrarConsumoResult.Pendiente].
 *  6. **Regla local de un servicio por dia**: si ya hay un consumo local
 *     para (comensal, servicio, dia), NO se llama al backend.
 *  7. **El precio lo manda el backend**: el `precio` viaja en null.
 *  8. **Validar / cobrar ticket**: leer el consumo por id y cobrarlo.
 */
class PosRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var api: PosApi
    private lateinit var consumoDao: FakeConsumoDao
    private lateinit var syncScheduler: FakeSyncScheduler
    private lateinit var catalogo: CatalogoRepository
    private lateinit var repo: PosRepository
    private lateinit var tokenStoreHandle: cl.csae.mobile.test.TestTokenStoreHandle

    private lateinit var comensalDao: FakeComensalDao
    private lateinit var servicioDao: FakeServicioDao
    private lateinit var asignacionDao: FakeAsignacionDao
    private lateinit var empresaDao: FakeEmpresaDao
    private lateinit var contratoDao: FakeContratoDao

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        // MISMOS flags que la app en produccion (ver di/AppModule.kt):
        // `explicitNulls = false` es lo que hace que un campo null NO se
        // mande en el body. Sin esto, el push mandaria "precio": null y el
        // backend responderia 422 (el schema Zod es
        // `z.number().int().nonnegative().optional()` y .optional() NO
        // acepta null).
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        api = retrofit.create(PosApi::class.java)
        val catalogoApi = retrofit.create(CatalogoApi::class.java)

        consumoDao = FakeConsumoDao()
        syncScheduler = FakeSyncScheduler()
        tokenStoreHandle = TestTokenStore.create()

        comensalDao = FakeComensalDao()
        servicioDao = FakeServicioDao()
        asignacionDao = FakeAsignacionDao()
        empresaDao = FakeEmpresaDao()
        contratoDao = FakeContratoDao()

        catalogo = CatalogoRepository(
            api = catalogoApi,
            comensalDao = comensalDao,
            servicioDao = servicioDao,
            asignacionDao = asignacionDao,
            empresaDao = empresaDao,
            contratoDao = contratoDao,
            tokenStore = tokenStoreHandle.tokenStore,
        )

        repo = PosRepository(
            api = api,
            catalogo = catalogo,
            consumoDao = consumoDao,
            syncScheduler = syncScheduler,
            tokenStore = tokenStoreHandle.tokenStore,
        )

        // El @Before no es suspend: se envuelve el seed en runBlocking.
        kotlinx.coroutines.runBlocking { seedCatalogo() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        tokenStoreHandle.close()
    }

    /** Catalogo minimo: comensal com-001 con el servicio srv-001. */
    private suspend fun seedCatalogo() {
        comensalDao.upsertAll(
            listOf(
                ComensalEntity(
                    rut = "12345678-5",
                    id = "com-001",
                    nombre = "Ana",
                    apellido = "Perez Diaz",
                    activo = true,
                ),
            ),
        )
        servicioDao.upsertAll(
            listOf(
                ServicioEntity(
                    id = "srv-001",
                    casinoId = "casino-001",
                    codigo = "DES",
                    nombre = "Desayuno",
                    descripcion = "Desayuno buffet",
                    precioBase = 3500.0,
                    ivaIncluido = true,
                    estado = "activo",
                ),
            ),
        )
        asignacionDao.upsertAll(
            listOf(
                AsignacionEntity(
                    id = "asg-001",
                    comensalId = "com-001",
                    servicioId = "srv-001",
                    empresaId = "emp-001",
                    contratoId = "cto-001",
                    casinoId = "casino-001",
                    precio = 3500.0,
                    estado = "activa",
                    fechaInicio = "2026-01-01",
                ),
            ),
        )
        empresaDao.setItems(
            listOf(
                EmpresaEntity(
                    id = "emp-001",
                    casinoId = "casino-001",
                    razonSocial = "Minera Salamanca",
                ),
            ),
        )
        contratoDao.setItems(
            listOf(
                ContratoEntity(
                    id = "cto-001",
                    casinoId = "casino-001",
                    empresaId = "emp-001",
                    numero = "CTO-2026-001",
                ),
            ),
        )
    }

    private fun servicioDePrueba() = ServicioPOS(
        servicioId = "srv-001",
        codigo = "DES",
        nombre = "Desayuno",
        descripcion = "Desayuno buffet",
        precio = 3500L,
        ivaIncluido = true,
        empresaId = "emp-001",
        empresaRazonSocial = "Minera Salamanca",
        contratoId = "cto-001",
        contratoNumero = "CTO-2026-001",
        yaConsumido = false,
    )

    // ====================================================================
    // 1. Push OK
    // ====================================================================

    @Test
    fun `registrarConsumo when push returns created marks synced and returns Confirmado`() = runTest {
        val dispatcher = PushDispatcher(status = "created", serverId = "csm-abc")
        server.dispatcher = dispatcher

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        val reg = result.getOrThrow()
        assertTrue("Expected Confirmado but got: $reg", reg is RegistrarConsumoResult.Confirmado)
        val confirmado = reg as RegistrarConsumoResult.Confirmado
        assertEquals("csm-abc", confirmado.consumoId)
        assertFalse(confirmado.duplicado)

        // Se guardo local y se marco synced.
        assertEquals(1, consumoDao.upsertCallCount)
        assertEquals(1, consumoDao.markSyncedCallCount)
        assertEquals(confirmado.localId, consumoDao.lastSyncedId)
        assertEquals("csm-abc", consumoDao.lastSyncedServerId)

        // El worker NO se encola (la subida fue OK).
        assertEquals(0, syncScheduler.enqueueCallCount)
        assertEquals(0, consumoDao.markSyncAttemptFailedCallCount)
    }

    // ====================================================================
    // 2. Idempotencia: el backend ya tenia el consumo
    // ====================================================================

    @Test
    fun `registrarConsumo when push returns duplicate keeps the same server id`() = runTest {
        server.dispatcher = PushDispatcher(status = "created", serverId = "csm-abc", duplicate = true)

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        val confirmado = result.getOrThrow() as RegistrarConsumoResult.Confirmado
        assertEquals("csm-abc", confirmado.consumoId)
        assertTrue("duplicate debe ser true", confirmado.duplicado)
        // Se marca synced igual (no queda en la cola para siempre).
        assertEquals(1, consumoDao.markSyncedCallCount)
    }

    // ====================================================================
    // 3. Conflict: regla de negocio incumplida
    // ====================================================================

    @Test
    fun `registrarConsumo when push returns conflict rejects and deletes the local row`() = runTest {
        server.dispatcher = PushDispatcher(
            status = "conflict",
            error = "El comensal ya consumio este servicio hoy.",
        )

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        assertTrue("Expected failure but got: $result", result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue("Expected PosConsumoRechazadoException but got: ${ex?.javaClass?.simpleName}",
            ex is PosConsumoRechazadoException)
        assertEquals(409, (ex as PosConsumoRechazadoException).code)

        // El row local se borro (no queda pendiente para reintentar).
        assertEquals(0, consumoDao.allItems().size)
        // El worker NO se encolo (el rechazo es definitivo).
        assertEquals(0, syncScheduler.enqueueCallCount)
    }

    // ====================================================================
    // 4. Error: referencias invalidas
    // ====================================================================

    @Test
    fun `registrarConsumo when push returns error rejects with 400`() = runTest {
        server.dispatcher = PushDispatcher(status = "error", error = "La asignacion no existe.")

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        assertTrue(result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue(ex is PosConsumoRechazadoException)
        assertEquals(400, (ex as PosConsumoRechazadoException).code)
        assertEquals(0, consumoDao.allItems().size)
        assertEquals(0, syncScheduler.enqueueCallCount)
    }

    // ====================================================================
    // 5. Sin red: queda pendiente
    // ====================================================================

    @Test
    fun `registrarConsumo when network fails leaves pending and enqueues the worker`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        val reg = result.getOrThrow()
        assertTrue("Expected Pendiente but got: $reg", reg is RegistrarConsumoResult.Pendiente)
        val pendiente = reg as RegistrarConsumoResult.Pendiente

        val persisted = consumoDao.allItems().singleOrNull { it.id == pendiente.localId }
        assertNotNull("el consumo debe quedar en la cola local", persisted)
        assertFalse(persisted!!.synced)
        assertNotNull("lastSyncError debe estar set", persisted.lastSyncError)

        // El worker se encolo.
        assertEquals(1, syncScheduler.enqueueCallCount)
        assertEquals(0, consumoDao.markSyncedCallCount)
    }

    // ====================================================================
    // 5b. 5xx: error transitorio del servidor
    // ====================================================================

    @Test
    fun `registrarConsumo when API returns 500 leaves pending and enqueues the worker`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("""{"error":{"code":"INTERNAL_ERROR","message":"boom"}}"""),
        )

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        val reg = result.getOrThrow()
        assertTrue("Expected Pendiente but got: $reg", reg is RegistrarConsumoResult.Pendiente)
        assertEquals(1, consumoDao.upsertCallCount)
        assertEquals(1, syncScheduler.enqueueCallCount)
        assertEquals(0, consumoDao.markSyncedCallCount)
    }

    // ====================================================================
    // 6. Regla local de un servicio por dia
    // ====================================================================

    @Test
    fun `registrarConsumo when the service was already consumed today does not call the API`() = runTest {
        // Consumo local de HOY para el mismo (comensal, servicio).
        consumoDao.setItems(
            listOf(
                consumoLocal(
                    id = "local-1",
                    comensalId = "com-001",
                    servicioId = "srv-001",
                    fecha = NegocioClock.diaDeNegocio(),
                ),
            ),
        )

        val result = repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        assertTrue("Expected failure but got: $result", result.isFailure)
        val ex = result.exceptionOrNull()
        assertTrue(ex is PosConsumoRechazadoException)
        assertEquals(409, (ex as PosConsumoRechazadoException).code)

        // NO se llamo al backend (server.requestCount == 0).
        assertEquals(0, server.requestCount)
        // Y no se toco la cola.
        assertEquals(0, consumoDao.upsertCallCount)
        assertEquals(0, syncScheduler.enqueueCallCount)
    }

    // ====================================================================
    // 7. El precio lo manda el backend
    // ====================================================================

    @Test
    fun `registrarConsumo sends the price as null because the backend owns it`() = runTest {
        val dispatcher = PushDispatcher(status = "created", serverId = "csm-abc")
        server.dispatcher = dispatcher

        repo.registrarConsumo(
            comensalId = "com-001",
            comensalRut = "12345678-5",
            servicio = servicioDePrueba(),
            fechaConsumoUtc = "2026-10-21T12:00:00Z",
        )

        val body = dispatcher.lastBody ?: error("no se capturo el body del push")
        assertTrue(
            "el precio del dispositivo no debe enviarse. body=$body",
            !body.contains("\"precio\""),
        )
        // Y los identificadores de la asignacion SI van.
        assertTrue(body.contains("\"empresa_id\":\"emp-001\""))
        assertTrue(body.contains("\"contrato_id\":\"cto-001\""))
        assertTrue(body.contains("\"comensal_id\":\"com-001\""))
        assertTrue(body.contains("\"servicio_id\":\"srv-001\""))
    }

    // ====================================================================
    // 8. Validar ticket
    // ====================================================================

    @Test
    fun `validarTicket when the consumo is registrado returns a valid ticket`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":{"id":"csm-abc","comensal_id":"com-001","servicio_id":"srv-001",
                 "empresa_id":"emp-001","contrato_id":"cto-001","precio":3500,
                 "fecha_consumo":"2026-10-21 09:00:00","estado":"registrado"}}
                """.trimIndent(),
            ),
        )

        val info = repo.validarTicket("csm-abc").getOrThrow()

        assertTrue("el ticket debe ser valido", info.valido)
        assertEquals("registrado", info.estado)
        assertEquals(3500L, info.precio)
        assertEquals("Ticket valido.", info.mensaje)
    }

    @Test
    fun `validarTicket when the consumo was already cobrado returns an invalid ticket`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":{"id":"csm-abc","comensal_id":"com-001","servicio_id":"srv-001",
                 "empresa_id":"emp-001","contrato_id":"cto-001","precio":3500,
                 "fecha_consumo":"2026-10-21 09:00:00","estado":"consumido"}}
                """.trimIndent(),
            ),
        )

        val info = repo.validarTicket("csm-abc").getOrThrow()

        assertFalse("el ticket NO debe ser valido", info.valido)
        assertEquals("consumido", info.estado)
        assertEquals("Este ticket ya fue cobrado.", info.mensaje)
    }

    // ====================================================================
    // 9. Cobrar ticket
    // ====================================================================

    @Test
    fun `cobrarTicket marks the consumo as consumed`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":{"id":"csm-abc","comensal_id":"com-001","servicio_id":"srv-001",
                 "empresa_id":"emp-001","contrato_id":"cto-001","precio":3500,
                 "fecha_consumo":"2026-10-21 09:00:00","estado":"consumido",
                 "cobrado_at":"2026-10-21 13:00:00"}}
                """.trimIndent(),
            ),
        )

        val cobrado = repo.cobrarTicket("csm-abc", dispositivoCobro = "disp-1").getOrThrow()

        assertEquals("csm-abc", cobrado.consumoId)
        assertEquals("consumido", cobrado.estado)
        assertEquals(3500L, cobrado.precio)
        assertEquals("Ticket cobrado.", cobrado.mensaje)

        // La request debe ir a /api/v1/consumos/:id/cobrar.
        val request = server.takeRequest()
        assertEquals("/api/v1/consumos/csm-abc/cobrar", request.path)
        assertEquals("POST", request.method)
    }

    @Test
    fun `cobrarTicket when the ticket was already paid is idempotent`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400).setBody(
                """{"error":{"code":"BAD_REQUEST","message":"El consumo ya fue cobrado."}}""",
            ),
        )

        val cobrado = repo.cobrarTicket("csm-abc").getOrThrow()

        assertEquals("consumido", cobrado.estado)
        assertEquals("El ticket ya estaba cobrado.", cobrado.mensaje)
    }

    // ====================================================================
    // 10. Buscar comensal desde el cache local
    // ====================================================================

    @Test
    fun `buscarComensal from the local cache returns the comensal with its services`() = runTest {
        val result = repo.buscarComensal("12345678-5").getOrThrow()

        assertEquals("com-001", result.id)
        assertEquals("12345678-5", result.rut)
        assertEquals("Ana Perez Diaz", result.nombreCompleto)
        assertTrue(result.activo)

        assertEquals(1, result.servicios.size)
        val srv = result.servicios.first()
        assertEquals("srv-001", srv.servicioId)
        assertEquals("Desayuno", srv.nombre)
        assertEquals(3500L, srv.precio)
        assertEquals("Minera Salamanca", srv.empresaRazonSocial)
        assertEquals("CTO-2026-001", srv.contratoNumero)
        assertFalse(srv.yaConsumido)

        // El RUT se canoniza: "12.345.678-5" debe encontrarlo igual.
        val porPuntos = repo.buscarComensal("12.345.678-5").getOrThrow()
        assertEquals("com-001", porPuntos.id)
    }

    @Test
    fun `buscarComensal marks the service as already consumed when there is a local consumption today`() = runTest {
        consumoDao.setItems(
            listOf(
                consumoLocal(
                    id = "local-1",
                    comensalId = "com-001",
                    servicioId = "srv-001",
                    fecha = NegocioClock.diaDeNegocio(),
                ),
            ),
        )

        val result = repo.buscarComensal("12345678-5").getOrThrow()

        assertTrue(result.servicios.first().yaConsumido)
    }

    @Test
    fun `buscarComensal when the comensal does not exist fails with ComensalNoEncontradoException`() = runTest {
        // No hay nada en el cache: se consulta al backend, que responde 200
        // con la lista vacia.
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":[],"pagination":{"limit":5,"offset":0,"total":0}}""",
            ),
        )

        val result = repo.buscarComensal("99999999-9")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ComensalNoEncontradoException)
    }

    /** Consumo local de ejemplo. */
    private fun consumoLocal(
        id: String,
        comensalId: String,
        servicioId: String,
        fecha: String,
    ) = cl.csae.mobile.data.consumos.ConsumoEntity(
        id = id,
        comensalId = comensalId,
        comensalRut = "12345678-5",
        servicioId = servicioId,
        servicioNombre = "Desayuno",
        empresaId = "emp-001",
        empresaNombre = "Minera Salamanca",
        contratoId = "cto-001",
        precio = 3500L,
        fechaConsumoUtc = "2026-10-21T12:00:00Z",
        fecha = fecha,
        synced = false,
    )
}

/**
 * Dispatcher que responde al push echoing el `client_id` que recibio.
 *
 * Hace falta porque el `client_id` es un UUID generado por la app (no lo
 * conoce el test de antemano): el dispatcher lo lee del body de la request
 * y lo devuelve en `results[].client_id`.
 */
private class PushDispatcher(
    private val status: String,
    private val serverId: String = "csm-server",
    private val duplicate: Boolean = false,
    private val error: String? = null,
) : Dispatcher() {

    var lastBody: String? = null
        private set

    override fun dispatch(request: RecordedRequest): MockResponse {
        val body = request.body.readUtf8()
        lastBody = body
        val clientId = Regex("\"client_id\"\\s*:\\s*\"([^\"]+)\"")
            .find(body)?.groupValues?.get(1) ?: ""

        val errorJson = if (error == null) "null" else "\"$error\""
        val created = if (status == "created") 1 else 0
        val conflicts = if (status == "conflict") 1 else 0
        val errors = if (status == "error") 1 else 0

        return MockResponse().setResponseCode(200).setBody(
            """
            {
              "data": {
                "server_timestamp": "2026-10-21 12:00:00",
                "results": [
                  {
                    "client_id": "$clientId",
                    "status": "$status",
                    "server_id": "$serverId",
                    "duplicate": $duplicate,
                    "error": $errorJson
                  }
                ],
                "summary": {"total":1,"created":$created,"conflicts":$conflicts,"errors":$errors}
              }
            }
            """.trimIndent(),
        )
    }
}

/** Fake SyncScheduler que solo cuenta las llamadas. */
private class FakeSyncScheduler : SyncScheduler {
    var enqueueCallCount = 0
        private set

    override fun enqueueSyncIfNeeded() {
        enqueueCallCount++
    }
}
