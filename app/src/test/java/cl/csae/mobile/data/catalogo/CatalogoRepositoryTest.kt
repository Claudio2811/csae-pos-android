package cl.csae.mobile.data.catalogo

import cl.csae.mobile.test.FakeAsignacionDao
import cl.csae.mobile.test.FakeComensalDao
import cl.csae.mobile.test.FakeContratoDao
import cl.csae.mobile.test.FakeEmpresaDao
import cl.csae.mobile.test.FakeServicioDao
import cl.csae.mobile.test.TestTokenStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
 * **Port a csae-cloud (2026-10-21):** tests del sync incremental del
 * catalogo contra `GET /api/v1/sync/pull`.
 *
 * Cubre:
 *  1. Pull completo (sin cursor): no manda `since`, upserta las tablas y
 *     guarda el `server_timestamp` como cursor.
 *  2. Pull incremental: manda `since=<cursor>` con el cursor guardado.
 *  3. `truncado: true`: hace un pull extra hasta que el servidor termine.
 *  4. Pull que falla (5xx): NO upserta y NO avanza el cursor.
 *  5. Mapeo DTO -> entidad (apellido paterno+materno, activo desde el
 *     estado, precio de la asignacion).
 *
 * **El cursor es texto UTC con espacio** ('YYYY-MM-DD HH:MM:SS'), NO ISO
 * con 'T': la comparacion del backend contra la columna `updated_at` es
 * textual, y el espacio (0x20) ordena antes que 'T' (0x54).
 */
class CatalogoRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var api: CatalogoApi
    private lateinit var comensalDao: FakeComensalDao
    private lateinit var servicioDao: FakeServicioDao
    private lateinit var asignacionDao: FakeAsignacionDao
    private lateinit var empresaDao: FakeEmpresaDao
    private lateinit var contratoDao: FakeContratoDao
    private lateinit var repo: CatalogoRepository
    private lateinit var tokenStoreHandle: cl.csae.mobile.test.TestTokenStoreHandle

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        api = retrofit.create(CatalogoApi::class.java)

        comensalDao = FakeComensalDao()
        servicioDao = FakeServicioDao()
        asignacionDao = FakeAsignacionDao()
        empresaDao = FakeEmpresaDao()
        contratoDao = FakeContratoDao()
        tokenStoreHandle = TestTokenStore.create()

        repo = CatalogoRepository(
            api = api,
            comensalDao = comensalDao,
            servicioDao = servicioDao,
            asignacionDao = asignacionDao,
            empresaDao = empresaDao,
            contratoDao = contratoDao,
            tokenStore = tokenStoreHandle.tokenStore,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        tokenStoreHandle.close()
    }

    // ====================================================================
    // 1. Pull completo
    // ====================================================================

    @Test
    fun `first sync pulls everything without since and saves the server timestamp as cursor`() = runTest {
        // El cursor arranca en null.
        assertNull(tokenStoreHandle.tokenStore.pullCursorFlow.first())

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "server_timestamp": "2026-10-21 12:00:00",
                    "since": "1970-01-01 00:00:00",
                    "casino": {"id":"casino-001","razon_social":"Casino del Norte","estado":"activo"},
                    "empresas": [
                      {"id":"emp-001","casino_id":"casino-001","razon_social":"Minera Salamanca","estado":"activa"}
                    ],
                    "servicios": [
                      {"id":"srv-001","casino_id":"casino-001","codigo":"DES","nombre":"Desayuno",
                       "descripcion":"Buffet","precio_base":3500.0,"iva_incluido":1,"estado":"activo"}
                    ],
                    "contratos": [
                      {"id":"cto-001","casino_id":"casino-001","empresa_id":"emp-001","numero":"CTO-2026-001","estado":"vigente"}
                    ],
                    "comensales": [
                      {"id":"com-001","casino_id":"casino-001","rut":"12345678-5","nombre":"Ana",
                       "apellido_paterno":"Perez","apellido_materno":"Diaz","estado":"activo"}
                    ],
                    "asignaciones": [
                      {"id":"asg-001","comensal_id":"com-001","servicio_id":"srv-001","empresa_id":"emp-001",
                       "contrato_id":"cto-001","casino_id":"casino-001","precio":3500.0,"estado":"activa",
                       "fecha_inicio":"2026-01-01"}
                    ],
                    "truncado": false
                  }
                }
                """.trimIndent(),
            ),
        )

        val result = repo.sync()
        val summary = result.getOrThrow()

        // La request NO lleva `since` en el primer pull.
        val request = server.takeRequest()
        assertEquals("/api/v1/sync/pull", request.path?.split("?")?.firstOrNull())
        val query = request.requestUrl?.query
        assertTrue("el primer pull no debe llevar since. query=$query",
            query == null || !query.contains("since"))

        // Upsert de todas las tablas.
        assertEquals(1, comensalDao.upsertAllCallCount)
        assertEquals(1, servicioDao.upsertAllCallCount)
        assertEquals(1, asignacionDao.upsertAllCallCount)

        assertEquals(1, summary.comensales)
        assertEquals(1, summary.servicios)
        assertEquals(1, summary.asignaciones)
        assertEquals(1, summary.pulls)
        assertFalse(summary.truncado)

        // El cursor guardado es EXACTAMENTE el server_timestamp (con espacio).
        assertEquals("2026-10-21 12:00:00", tokenStoreHandle.tokenStore.pullCursorFlow.first())
    }

    // ====================================================================
    // 2. Pull incremental
    // ====================================================================

    @Test
    fun `second sync sends the saved cursor as since`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"server_timestamp":"2026-10-21 12:00:00","comensales":[],"truncado":false}}""",
            ),
        )
        repo.sync()
        server.takeRequest()

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"server_timestamp":"2026-10-21 15:00:00","comensales":[],"truncado":false}}""",
            ),
        )
        repo.sync()

        val secondRequest = server.takeRequest()
        val secondQuery = secondRequest.requestUrl?.query
        assertTrue("el segundo pull debe llevar since. query=$secondQuery",
            secondQuery != null && secondQuery.contains("since"))
        // El cursor va con espacio (formato del backend), no con 'T'.
        assertEquals(
            "2026-10-21 12:00:00",
            secondRequest.requestUrl?.queryParameter("since"),
        )

        assertEquals("2026-10-21 15:00:00", tokenStoreHandle.tokenStore.pullCursorFlow.first())
    }

    // ====================================================================
    // 3. Truncado: pull en bucle
    // ====================================================================

    @Test
    fun `sync repeats the pull while the server reports truncado`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"server_timestamp":"2026-10-21 12:00:00","truncado":true}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"server_timestamp":"2026-10-21 12:30:00","truncado":true}}""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"server_timestamp":"2026-10-21 13:00:00","truncado":false}}""",
            ),
        )

        val summary = repo.sync().getOrThrow()

        assertEquals(3, summary.pulls)
        assertFalse(summary.truncado)
        assertEquals("2026-10-21 13:00:00", tokenStoreHandle.tokenStore.pullCursorFlow.first())
        assertEquals(3, server.requestCount)
    }

    // ====================================================================
    // 4. Pull que falla
    // ====================================================================

    @Test
    fun `sync when the API returns 500 does not upsert and does not advance the cursor`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(500).setBody(
                """{"error":{"code":"INTERNAL_ERROR","message":"boom"}}""",
            ),
        )

        val result = repo.sync()

        assertTrue("sync debe devolver Result.failure", result.isFailure)
        assertEquals(0, comensalDao.upsertAllCallCount)
        assertEquals(0, servicioDao.upsertAllCallCount)
        assertNull("el cursor no debe avanzar si el pull falla",
            tokenStoreHandle.tokenStore.pullCursorFlow.first())
    }

    // ====================================================================
    // 5. Mapeo DTO -> entidad
    // ====================================================================

    @Test
    fun `sync maps the pull payload into the local entities`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "server_timestamp": "2026-10-21 12:00:00",
                    "casino": {"id":"casino-001","razon_social":"Casino del Norte"},
                    "empresas": [
                      {"id":"emp-001","casino_id":"casino-001","razon_social":"Minera Salamanca","estado":"activa"}
                    ],
                    "servicios": [
                      {"id":"srv-001","casino_id":"casino-001","codigo":"DES","nombre":"Desayuno",
                       "precio_base":3500.0,"iva_incluido":0,"estado":"activo"},
                      {"id":"srv-002","casino_id":"casino-001","codigo":"ALM","nombre":"Almuerzo",
                       "precio_base":5500.0,"iva_incluido":1,"estado":"activo"}
                    ],
                    "contratos": [
                      {"id":"cto-001","casino_id":"casino-001","empresa_id":"emp-001","numero":"CTO-2026-001","estado":"vigente"}
                    ],
                    "comensales": [
                      {"id":"com-001","casino_id":"casino-001","rut":"12345678-5","nombre":"Ana",
                       "apellido_paterno":"Perez","apellido_materno":"Diaz","estado":"activo"},
                      {"id":"com-002","casino_id":"casino-001","rut":"87654321-2","nombre":"Luis",
                       "apellido_paterno":"Soto","estado":"inactivo"}
                    ],
                    "asignaciones": [
                      {"id":"asg-001","comensal_id":"com-001","servicio_id":"srv-001","empresa_id":"emp-001",
                       "contrato_id":"cto-001","casino_id":"casino-001","precio":3500.0,"estado":"activa"},
                      {"id":"asg-002","comensal_id":"com-001","servicio_id":"srv-002","empresa_id":"emp-001",
                       "contrato_id":"cto-001","casino_id":"casino-001","precio":null,"estado":"activa"}
                    ],
                    "truncado": false
                  }
                }
                """.trimIndent(),
            ),
        )

        repo.sync().getOrThrow()

        // Comensales: apellido unido, activo derivado del estado.
        val comensales = comensalDao.allItems()
        assertEquals(2, comensales.size)
        val ana = comensales.first { it.id == "com-001" }
        assertEquals("12345678-5", ana.rut)
        assertEquals("Perez Diaz", ana.apellido)
        assertTrue(ana.activo)
        val luis = comensales.first { it.id == "com-002" }
        assertEquals("Soto", luis.apellido)
        assertFalse(luis.activo)

        // Servicio: precio REAL -> Double, y `iva_incluido` INTEGER (0/1) ->
        // Boolean (si el serializer fuera estricto, el pull reventaba).
        val servicios = servicioDao.allItems()
        assertEquals(2, servicios.size)
        val desayuno = servicios.first { it.id == "srv-001" }
        assertEquals(3500.0, desayuno.precioBase, 0.0001)
        assertFalse("iva_incluido = 0 debe mapear a false", desayuno.ivaIncluido)
        val almuerzo = servicios.first { it.id == "srv-002" }
        assertTrue("iva_incluido = 1 debe mapear a true", almuerzo.ivaIncluido)
        assertTrue(desayuno.activo)

        // Asignaciones: precio nullable.
        val asignaciones = asignacionDao.allItems()
        assertEquals(2, asignaciones.size)
        assertEquals(3500.0, asignaciones.first { it.id == "asg-001" }.precio!!, 0.0001)
        assertNull("una asignacion sin precio debe quedar en null",
            asignaciones.first { it.id == "asg-002" }.precio)

        // Empresa y contrato.
        assertEquals("Minera Salamanca", empresaDao.allItems().single().razonSocial)
        assertEquals("CTO-2026-001", contratoDao.allItems().single().numero)

        // El nombre del casino se guarda para mostrarlo en la UI.
        assertEquals("Casino del Norte", tokenStoreHandle.tokenStore.casinoNombreFlow.first())
    }

    @Test
    fun `sync stores the comensal with the canonical rut including the dash`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"data":{"server_timestamp":"2026-10-21 12:00:00","comensales":[
                  {"id":"com-001","rut":"12345678-5","nombre":"Ana","estado":"activo"}
                ],"truncado":false}}
                """.trimIndent(),
            ),
        )

        repo.sync().getOrThrow()

        val comensal = comensalDao.allItems().single()
        assertEquals("12345678-5", comensal.rut)
        assertNotNull(comensalDao.findByRut("12345678-5"))
    }
}
