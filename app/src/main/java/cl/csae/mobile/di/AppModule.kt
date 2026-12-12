package cl.csae.mobile.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import cl.csae.mobile.data.auth.AuthApi
import cl.csae.mobile.data.auth.AuthInterceptor
import cl.csae.mobile.data.auth.EncryptedSecureTokenStore
import cl.csae.mobile.data.auth.SecureTokenStore
import cl.csae.mobile.data.catalogo.AsignacionDao
import cl.csae.mobile.data.catalogo.CatalogoApi
import cl.csae.mobile.data.catalogo.ContratoDao
import cl.csae.mobile.data.catalogo.EmpresaDao
import cl.csae.mobile.data.comensales.ComensalDao
import cl.csae.mobile.data.comensales.CsaeDatabase
import cl.csae.mobile.data.consumos.ConsumoDao
import cl.csae.mobile.data.consumos.ConsumoSyncManager
import cl.csae.mobile.data.consumos.SyncScheduler
import cl.csae.mobile.data.kiosko.KioskoApi
import cl.csae.mobile.data.pos.PosApi
import cl.csae.mobile.data.servicios.ServicioDao
import cl.csae.pos.BuildConfig
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

// **Sprint F47 (2026-08-16, mobile replication):** registrado ConsumoDao
// (estaba la entity en Room pero el DAO no se inyectaba, lo que rompia
// la compilacion al agregarlo al CsaeDatabase).
//
// **Port a csae-cloud (2026-10-21):**
//  - La BASE_URL sale de `BuildConfig.API_BASE_URL` (buildConfigField por
//    buildType). Antes estaba HARCODEADA en "https://csae-dev-api.azurewebsites.net/",
//    que hoy responde HTTP 403 (la app esta vieja contra un backend muerto).
//  - Se eliminaron `ComensalApi`, `ServicioApi` y `DispositivosPosApi`:
//    csae-cloud tiene UN endpoint de catalogo (`GET /api/v1/sync/pull`) y NO
//    tiene registro de dispositivos POS (`dispositivo_id` es un string libre).
//  - Se agregaron `CatalogoApi` (pull), `KioskoApi` (portal-api/kiosko) y los
//    DAOs de asignaciones, empresas y contratos.
private val Context.authDataStore: DataStore<Preferences>
    by preferencesDataStore(name = "auth")

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * URL base de la API.
     *
     * La URL DEBE terminar en "/" (Retrofit lo exige para resolver rutas
     * relativas: "api/v1/comensales" -> "<base>/api/v1/comensales").
     */
    private val BASE_URL: String = BuildConfig.API_BASE_URL

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideAuthInterceptor(impl: AuthInterceptor): Interceptor = impl

    @Provides
    @Singleton
    fun provideOkHttpClient(authInterceptor: Interceptor): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        return OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides @Singleton fun provideAuthApi(r: Retrofit): AuthApi = r.create(AuthApi::class.java)
    @Provides @Singleton fun providePosApi(r: Retrofit): PosApi = r.create(PosApi::class.java)
    @Provides @Singleton fun provideConfigApi(r: Retrofit): cl.csae.mobile.data.config.ConfigApi =
        r.create(cl.csae.mobile.data.config.ConfigApi::class.java)
    /** Catalogo: un solo endpoint (pull) reemplaza /comensales + /servicios. */
    @Provides @Singleton fun provideCatalogoApi(r: Retrofit): CatalogoApi = r.create(CatalogoApi::class.java)
    /** Kiosco (Totem): vive bajo /portal-api/kiosko con token de comensal. */
    @Provides @Singleton fun provideKioskoApi(r: Retrofit): KioskoApi = r.create(KioskoApi::class.java)
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /**
     * v3 -> v4: se agrega `consumos.descartado`.
     *
     * Es ADITIVA (no toca datos): la cola de consumos pendientes sobrevive al
     * upgrade. Antes se usaba `fallbackToDestructiveMigration()`, que borra la
     * base entera en cada bump de version: se perdian en silencio los consumos
     * que estaban esperando para subirse (plata).
     */
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE consumos ADD COLUMN descartado INTEGER NOT NULL DEFAULT 0"
            )
        }
    }

    private const val TAG_DB = "CsaeDB"
    private const val NOMBRE_DB = "csae.db"

    private fun builder(context: Context) =
        Room.databaseBuilder(context, CsaeDatabase::class.java, NOMBRE_DB)
            .addMigrations(MIGRATION_3_4)
            // SIN fallbackToDestructiveMigration(): si una version futura no
            // trae su migracion, Room falla al abrir en vez de borrar la cola.
            // Perder consumos en silencio es peor que no poder abrir la app.

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        clave: cl.csae.mobile.data.db.ClaveBaseDatos,
    ): CsaeDatabase {
        val passphrase = clave.passphrase()
        if (passphrase == null) {
            // Sin Keystore no hay cifrado posible. Se abre la base tal cual: es
            // preferible a cifrarla con una clave que despues no se puede volver
            // a obtener (la app se quedaria sin datos para siempre).
            android.util.Log.w(TAG_DB, "Base local SIN cifrar: Keystore no disponible")
            return builder(context).build()
        }

        val factory = net.zetetic.database.sqlcipher.SupportOpenHelperFactory(passphrase)

        // La base que ya existia en el dispositivo esta en texto plano: SQLCipher
        // no la puede abrir, asi que se copia a una cifrada antes del primer uso.
        if (cl.csae.mobile.data.db.MigracionCifrado.hayBasePlana(context)) {
            val migrada = migrarACifrada(context, factory)
            if (migrada != null) return migrada
            android.util.Log.e(TAG_DB, "La migracion a cifrado fallo: se sigue con la base plana")
            return builder(context).build()
        }

        return builder(context).openHelperFactory(factory).build()
    }

    /**
     * Copia la base plana a una cifrada. Devuelve la base cifrada lista para
     * usar, o `null` si algo fallo (en cuyo caso la base plana queda restaurada
     * y el llamador abre la base sin cifrar).
     */
    private fun migrarACifrada(
        context: Context,
        factory: androidx.sqlite.db.SupportSQLiteOpenHelper.Factory,
    ): CsaeDatabase? {
        val migracion = cl.csae.mobile.data.db.MigracionCifrado

        val filas = try {
            migracion.leerBasePlana(context)
        } catch (e: Exception) {
            android.util.Log.e(TAG_DB, "No se pudo leer la base plana: ${e.message}")
            return null
        }
        if (!migracion.respaldar(context)) return null

        val db = try {
            builder(context).openHelperFactory(factory).build()
        } catch (e: Exception) {
            android.util.Log.e(TAG_DB, "No se pudo crear la base cifrada: ${e.message}")
            migracion.restaurar(context)
            return null
        }

        return try {
            val destino = db.openHelper.writableDatabase
            destino.beginTransaction()
            try {
                for ((tabla, lista) in filas) {
                    for (cv in lista) {
                        destino.insert(
                            tabla,
                            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
                            cv,
                        )
                    }
                }
                destino.setTransactionSuccessful()
            } finally {
                destino.endTransaction()
            }

            val faltantes = filas.filter { (tabla, lista) ->
                migracion.contar(destino, tabla) != lista.size
            }
            if (faltantes.isNotEmpty()) {
                throw IllegalStateException(
                    "Conteo distinto tras migrar en: " + faltantes.keys.joinToString()
                )
            }

            migracion.limpiarRespaldo(context)
            android.util.Log.w(
                TAG_DB,
                "Base local migrada a cifrada: ${filas.values.sumOf { it.size }} filas " +
                    filas.entries.joinToString(prefix = "(", postfix = ")") { "${it.key}=${it.value.size}" },
            )
            db
        } catch (e: Exception) {
            android.util.Log.e(TAG_DB, "Fallo la migracion a cifrado: ${e.message}")
            runCatching { db.close() }
            migracion.restaurar(context)
            null
        }
    }

    @Provides
    fun provideComensalDao(db: CsaeDatabase): ComensalDao = db.comensalDao()

    @Provides
    fun provideServicioDao(db: CsaeDatabase): ServicioDao = db.servicioDao()

    @Provides
    fun provideAsignacionDao(db: CsaeDatabase): AsignacionDao = db.asignacionDao()

    @Provides
    fun provideEmpresaDao(db: CsaeDatabase): EmpresaDao = db.empresaDao()

    @Provides
    fun provideContratoDao(db: CsaeDatabase): ContratoDao = db.contratoDao()

    @Provides
    fun provideConsumoDao(db: CsaeDatabase): ConsumoDao = db.consumoDao()
}

/** **F50f:** provider para el DataStore del TokenStore. */
@Module
@InstallIn(SingletonComponent::class)
object DataStoreModule {

    @Provides
    @Singleton
    fun provideAuthDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.authDataStore
}

/**
 * **Sprint F50f (2026-08-17, tests):** binding para que Hilt sepa
 * resolver `SyncScheduler` (interface) a su implementacion concreta
 * `ConsumoSyncManager`. Asi PosRepository puede depender de la
 * interface, y los tests inyectar un fake sin tocar WorkManager.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SyncModule {

    @Binds
    @Singleton
    abstract fun bindSyncScheduler(impl: ConsumoSyncManager): SyncScheduler
}

/**
 * **Sprint F53a (2026-08-17, release hardening):** binding para
 * [SecureTokenStore] (interface) a su implementacion de produccion
 * [EncryptedSecureTokenStore]. Asi TokenStore puede depender de la
 * interface, y los tests inyectar un fake en memoria.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class SecureTokenModule {

    @Binds
    @Singleton
    abstract fun bindSecureTokenStore(impl: EncryptedSecureTokenStore): SecureTokenStore
}
