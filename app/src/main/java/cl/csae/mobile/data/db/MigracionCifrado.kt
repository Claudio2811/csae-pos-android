package cl.csae.mobile.data.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File

/**
 * Migracion de una base local en texto plano a una cifrada con SQLCipher.
 *
 * SQLCipher NO puede abrir una base plana: si se cambia el motor sin migrar, la
 * app se queda sin padron y sin la cola de consumos pendientes.
 *
 * El orden importa y esta pensado para que un fallo NO borre datos:
 *
 *  1. `leerBasePlana` abre la base vieja, fuerza el checkpoint del WAL y lee
 *     TODAS las filas a memoria. Si algo falla aqui, no se toca el archivo.
 *  2. `respaldar` renombra `csae.db` a `csae-plano.bak` (la base vieja queda
 *     intacta en disco).
 *  3. El llamador crea la base cifrada con Room e inserta las filas.
 *  4. Se compara el conteo de filas por tabla. Si coincide, `limpiarRespaldo`
 *     borra el `.bak`. Si no coincide, `restaurar` devuelve el `.bak` a su
 *     nombre y la app abre la base plana de siempre.
 *
 * Nunca se borra la base original antes de tener la copia cifrada verificada.
 */
object MigracionCifrado {

    private const val TAG = "MigracionCifrado"
    private const val NOMBRE_DB = "csae.db"
    private const val NOMBRE_RESPALDO = "csae-plano.bak"

    /** Las 6 tablas del esquema local (ver @Entity de cada entity). */
    private val TABLAS = listOf(
        "comensales", "servicios", "empresas", "contratos", "asignaciones", "consumos",
    )

    private fun archivo(context: Context): File = context.getDatabasePath(NOMBRE_DB)

    private fun respaldo(context: Context): File =
        File(archivo(context).parentFile, NOMBRE_RESPALDO)

    /** true si en el dispositivo hay una base SQLite SIN cifrar. */
    fun hayBasePlana(context: Context): Boolean {
        val db = archivo(context)
        if (!db.exists() || db.length() < 16L) return false
        return try {
            val cabecera = ByteArray(16)
            val leidos = db.inputStream().use { it.read(cabecera) }
            leidos == 16 && String(cabecera, Charsets.US_ASCII).startsWith("SQLite format 3")
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo leer la cabecera de la base: ${e.message}")
            false
        }
    }

    /**
     * Lee todas las filas de la base plana. Lanza si no puede: el llamador
     * aborta la migracion y deja el archivo como estaba.
     */
    fun leerBasePlana(context: Context): Map<String, List<ContentValues>> {
        val db = archivo(context)
        // READWRITE (y no READONLY): la base puede estar en modo WAL y hay que
        // poder recuperarlo antes de leer.
        val origen = SQLiteDatabase.openDatabase(
            db.path, null, SQLiteDatabase.OPEN_READWRITE,
        )
        origen.use { base ->
            // El WAL se pliega al archivo principal: asi el `.bak` que queda en
            // disco esta completo y no depende de un `-wal` huerfano.
            runCatching { base.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { } }
            return TABLAS.associateWith { tabla -> leerTabla(base, tabla) }
        }
    }

    /** Renombra la base plana a `.bak`. false si no se pudo. */
    fun respaldar(context: Context): Boolean {
        val db = archivo(context)
        val bak = respaldo(context)
        if (bak.exists() && !bak.delete()) {
            Log.e(TAG, "Hay un respaldo viejo que no se puede borrar: se aborta")
            return false
        }
        if (!db.renameTo(bak)) {
            Log.e(TAG, "No se pudo respaldar la base plana: se aborta")
            return false
        }
        // Las filas ya estan en memoria: estos sobrantes no aportan datos.
        archivo(context).let { base ->
            File(base.parentFile, "$NOMBRE_DB-wal").delete()
            File(base.parentFile, "$NOMBRE_DB-shm").delete()
        }
        return true
    }

    /** Devuelve el `.bak` a `csae.db` (camino de vuelta si la migracion fallo). */
    fun restaurar(context: Context): Boolean {
        val db = archivo(context)
        val bak = respaldo(context)
        if (!bak.exists()) {
            // Sin respaldo no hay nada que restaurar: NO se borra lo que haya en
            // `csae.db`, que podria ser una base cifrada a medio llenar.
            Log.e(TAG, "No hay respaldo que restaurar: se deja csae.db como esta")
            return false
        }
        db.delete()
        File(db.parentFile, "$NOMBRE_DB-wal").delete()
        File(db.parentFile, "$NOMBRE_DB-shm").delete()
        return bak.renameTo(db)
    }

    /** Borra el `.bak` cuando la base cifrada ya quedo verificada. */
    fun limpiarRespaldo(context: Context) {
        val bak = respaldo(context)
        if (bak.exists() && !bak.delete()) {
            Log.w(TAG, "No se pudo borrar el respaldo: quedara plaintext en disco")
        }
    }

    /** Cuenta filas de una tabla en la base destino (para verificar la copia). */
    fun contar(db: SupportSQLiteDatabase, tabla: String): Int =
        db.query("SELECT COUNT(*) FROM $tabla").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun leerTabla(db: SQLiteDatabase, tabla: String): List<ContentValues> {
        val filas = mutableListOf<ContentValues>()
        val cursor = db.rawQuery("SELECT * FROM $tabla", null)
        cursor.use { c ->
            val columnas = c.columnNames
            while (c.moveToNext()) {
                val cv = ContentValues()
                for (i in columnas.indices) {
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> cv.putNull(columnas[i])
                        Cursor.FIELD_TYPE_INTEGER -> cv.put(columnas[i], c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> cv.put(columnas[i], c.getDouble(i))
                        Cursor.FIELD_TYPE_STRING -> cv.put(columnas[i], c.getString(i))
                        Cursor.FIELD_TYPE_BLOB -> cv.put(columnas[i], c.getBlob(i))
                        else -> cv.putNull(columnas[i])
                    }
                }
                filas += cv
            }
        }
        return filas
    }
}
