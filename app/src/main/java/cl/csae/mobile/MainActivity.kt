package cl.csae.mobile

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import cl.csae.mobile.nav.AppNavGraph
import cl.csae.mobile.nav.Routes
import cl.csae.mobile.ui.theme.CsaeTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * **Sprint Mobile 1 (2026-08-16):** Activity principal.
 * Usa ComponentActivity (no AppCompatActivity) porque es full Compose.
 * @AndroidEntryPoint para que Hilt pueda inyectar ViewModels.
 *
 * **Sprint F51 (2026-08-17, modo kiosko):** la Activity opera en
 * fullscreen (status + navigation bars ocultas via
 * WindowInsetsControllerCompat).
 *
 * **2026-10-22 (port a csae-cloud):** el pineo (screen pinning) se
 * elimino por completo. Antes, `onPostResume` llamaba `startLockTask()`
 * en cada arranque, y en MIUI eso:
 *   - mostraba el aviso del sistema de "pantalla fijada" CADA vez que
 *     se abria la app (molesto para el operador del POS);
 *   - hacia fallar la instalacion por adb (`INSTALL_FAILED_USER_RESTRICTED:
 *     Install canceled by user`) sin mostrar el dialogo, porque MIUI
 *     cancela la instalacion mientras la app esta pineada.
 * Decision del usuario: **la app no se fija nunca**, ni en el POS ni en
 * el Totem. El kiosco del comedor se controla solo con la app: el
 * dialog de "Salir del modo kiosko" (PIN admin) intercepta el boton
 * back en la ruta Totem, de modo que el comensal no puede salir del
 * kiosco ni llegar al POS. Ese dialog es propio de la app, asi que no
 * produce ningun aviso del sistema.
 *
 * Para salir del kiosco: PIN admin (KIOSKO_ADMIN_PIN). En el resto de la
 * app, el boton back se comporta como el del sistema.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var kioskoPin: cl.csae.mobile.data.config.KioskoPinRepository

    private var showExitDialog by mutableStateOf(false)
    private var pinError by mutableStateOf<String?>(null)

    /**
     * Referencia al NavController para procesar un deep link que llega
     * con la app YA abierta (onNewIntent). Sin esto, el deep link solo
     * funciona en arranque en frio.
     */
    private var navControllerRef: NavHostController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyKioskoFullscreen()

        // El PIN de salida del kiosco lo define el casino en el backend: se
        // trae el hash (y queda cacheado para funcionar sin red). El PIN en
        // claro NO vive en la app.
        lifecycleScope.launch {
            kioskoPin.cargarDeCache()
            kioskoPin.refrescar()
        }

        setContent {
            CsaeTheme {
                // Track current route via NavController. El MainActivity
                // observa el backstack para decidir si interceptar el
                // back button (Totem) o dejar que el sistema lo maneje
                // (en el resto, back cierra la app naturalmente).
                val navController = rememberNavController()
                // Guardamos la referencia para procesar deep links en caliente.
                SideEffect { navControllerRef = navController }
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = backStackEntry?.destination?.route
                val isOnTotem = currentRoute == Routes.TOTEM

                // **2026-10-22:** el modo kiosko (dialog con PIN) es SOLO
                // del Totem: el comensal no debe poder salir del kiosco
                // con el boton back ni llegar al POS. En el resto de la
                // app, el back se comporta como el del sistema.
                // (El pineo del sistema se elimino: ver el KDoc de la clase.)
                if (isOnTotem) {
                    BackHandler {
                        showExitDialog = true
                    }
                }

                AppNavGraph(navController = navController)

                // Overlay de "Salir" si el operador presiono back.
                if (showExitDialog) {
                    ExitKioskoDialog(
                        error = pinError,
                        onDismiss = {
                            showExitDialog = false
                            pinError = null
                        },
                        onConfirm = { enteredPin ->
                            when {
                                !kioskoPin.estaConfigurado() -> {
                                    pinError = "El casino todavia no configuro el PIN de salida. " +
                                        "Definilo en el dashboard (Configuracion > Kiosco)."
                                }
                                kioskoPin.verificar(enteredPin) -> {
                                    showExitDialog = false
                                    pinError = null
                                    // Cerramos la app. El operador tiene que
                                    // reabrir desde el launcher.
                                    finish()
                                }
                                else -> pinError = "PIN incorrecto."
                            }
                        },
                    )
                }
            }
        }
    }

    /**
     * **Port a csae-cloud (2026-10-22):** deep link con la app YA abierta.
     *
     * En arranque en frio, Compose Navigation resuelve solo el deep link
     * del intent de arranque. Si la app ya esta corriendo, el intent llega
     * por onNewIntent y hay que pasarselo al NavController explicitamente.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        navControllerRef?.handleDeepLink(intent)
    }

    override fun onPostResume() {
        super.onPostResume()
        // Re-aplicar fullscreen despues de un resume (ej: dialog de
        // permisos del sistema, o el operador volvio de la pantalla
        // de recents).
        applyKioskoFullscreen()
    }

    /**
     * **F51:** oculta las barras de status + navigation via
     * WindowInsetsControllerCompat. Se llama en onCreate y onPostResume
     * (porque el sistema las restaura despues de un resume).
     */
    private fun applyKioskoFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        // Mantener la pantalla encendida mientras la app esta al frente.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

/**
 * **F51:** dialog de "Salir del modo kiosko". Pide el PIN admin.
 * Si es correcto, cierra la app. Si no, muestra error.
 */
@Composable
private fun ExitKioskoDialog(
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salir del modo kiosko") },
        text = {
            Column {
                Text(
                    "Ingresa el PIN de administrador para cerrar la app.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8) pin = it },
                    label = { Text("PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword,
                    ),
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pin) }, enabled = pin.length >= 4) {
                Text("Salir")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}
