package cl.csae.mobile.data.impresion

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

val Context.impresoraDataStore: DataStore<Preferences> by preferencesDataStore(name = "impresora")

/**
 * Configuracion de la impresora: que impresora usar y si es de 58 o 80 mm.
 *
 * La MAC se guarda porque el emparejamiento Bluetooth lo hace el sistema:
 * la app solo recuerda con cual de las emparejadas imprimir.
 */
@Singleton
class PreferenciasImpresora @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val keyMac = stringPreferencesKey("mac")
    private val keyAncho = stringPreferencesKey("ancho_mm")

    /** MAC de la impresora configurada (null si nunca se eligio una). */
    suspend fun mac(): String? = context.impresoraDataStore.data.first()[keyMac]

    suspend fun guardarMac(mac: String) {
        context.impresoraDataStore.edit { it[keyMac] = mac }
    }

    /** Ancho del papel en mm: 80 (default, PPT305BT) o 58. */
    suspend fun anchoMm(): Int =
        context.impresoraDataStore.data.first()[keyAncho]?.toIntOrNull() ?: 80

    suspend fun guardarAnchoMm(mm: Int) {
        context.impresoraDataStore.edit { it[keyAncho] = mm.toString() }
    }
}
