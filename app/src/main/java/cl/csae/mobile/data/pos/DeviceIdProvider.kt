package cl.csae.mobile.data.pos

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// **Sprint F47 (2026-08-16, mobile replication):** DeviceIdProvider.
//
// Genera un UUID unico la primera vez que se instancia y lo persiste en
// SharedPreferences. Asi, si el operador reinstala o limpia cache pero
// conserva la app data, el dispositivo sigue siendo identificable.
//
// **Por que UUID y no AndroidId (Settings.Secure.ANDROID_ID)?**
//   - ANDROID_ID cambia al factory reset o al cambiar de usuario.
//   - Un UUID nuestro persistido en SharedPreferences es estable
//     indefinidamente (a menos que el usuario borre la app data).
//   - El reporte del AdminCasino puede filtrar consumos por este UUID
//     para ver que POS fisico registro cada consumo.
//
// **Sprint F47 (alcance acordado):** "Sucursal derivada del dispositivo POS".
// Esto es el primer paso: identificar el dispositivo. La asignacion
// dispositivo -> sucursal se hara en v1.1 (admin del casino podra
// registrar dispositivos y asignarles una sucursal). Por ahora, el
// dispositivo solo se envia como metadata del consumo.
@Singleton
class DeviceIdProvider @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val deviceId: String by lazy { ensureDeviceId() }

    private fun ensureDeviceId(): String {
        val existente = prefs.getString(KEY_DEVICE_ID, null)
        if (!existente.isNullOrBlank()) return existente
        val nuevo = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, nuevo).apply()
        return nuevo
    }

    companion object {
        private const val PREFS_NAME = "csae_device"
        private const val KEY_DEVICE_ID = "device_id"
    }
}
