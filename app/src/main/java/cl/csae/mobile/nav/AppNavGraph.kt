package cl.csae.mobile.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import cl.csae.mobile.ui.home.HomeShell
import cl.csae.mobile.ui.login.LoginScreen
import cl.csae.mobile.ui.login.LoginViewModel
import cl.csae.mobile.ui.scan.QrScanScreen
import cl.csae.mobile.ui.scan.TicketConsumeScreen
import cl.csae.mobile.ui.totem.OperatorLoginScreen
import cl.csae.mobile.ui.totem.OperatorLoginViewModel
import cl.csae.mobile.ui.totem.TotemScreen
import kotlinx.coroutines.flow.MutableStateFlow

// **Sprint Mobile 1 (2026-08-16):** NavGraph principal.
// Decisiones:
//  - startDestination: dependemos de si hay token. Si no hay -> Login.
//    Si hay -> Home. Lo decidimos con un LaunchedEffect en el root.
//  - Home es un Shell con bottom navigation.
//  - El LoginViewModel expone isLoggedIn (Flow). Cuando cambia a true,
//    navegamos a Home y poppeamos el backstack para que el back no
//    vuelva al login.
//
// **Port a csae-cloud (2026-10-22):** se eliminan las rutas /cambiar-sucursal
// y /seleccionar-dispositivo (csae-cloud no tiene sucursales ni registro de
// dispositivos). El kiosco se abre desde la accion "Kiosko" del top bar,
// que pasa por el login del operador del totem.
@Composable
fun AppNavGraph(
    navController: NavHostController = rememberNavController(),
    loginViewModel: LoginViewModel = hiltViewModel(),
) {
    val isLoggedIn by loginViewModel.isLoggedIn.collectAsStateWithLifecycle(initialValue = null)
    var startDestination by remember { mutableStateOf<String?>(null) }

    // **F52:** estado compartido para pasar el RUT escaneado desde
    // QrScanScreen al ComensalesScreen/TicketsScreen. Usamos un
    // MutableStateFlow global (no SavedStateHandle) por simplicidad. La
    // pantalla activa lo lee y limpia el valor despues de consumir.
    val comensalRutPendiente = remember { MutableStateFlow<String?>(null) }

    LaunchedEffect(isLoggedIn) {
        // Primer arranque (null) -> no hacemos nada, mantenemos el placeholder.
        // Despues del primer read, decidimos el start.
        if (isLoggedIn == true) {
            startDestination = Routes.HOME
        } else if (isLoggedIn == false) {
            startDestination = Routes.LOGIN
        }
    }

    val destination = startDestination ?: return
    NavHost(
        navController = navController,
        startDestination = destination,
    ) {
        composable(Routes.LOGIN) {
            LoginScreen(
                viewModel = loginViewModel,
                onLoginSuccess = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.HOME) {
            HomeShell(
                onLogout = {
                    // **Port a csae-cloud (2026-10-22):** el logout lo
                    // ejecuta el HomeViewModel (borra el token del
                    // TokenStore); aca solo navegamos al login.
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(Routes.HOME) { inclusive = true }
                    }
                },
                onAbrirOperatorLogin = {
                    // **Port a csae-cloud (2026-10-22):** el kiosko se abre
                    // desde la accion del top bar. Primero el operador del
                    // totem se autentica (rol=totem) y recien despues se
                    // entra al TotemScreen.
                    navController.navigate(Routes.OPERATOR_LOGIN) {
                        popUpTo(Routes.HOME) { inclusive = true }
                    }
                },
                onEscanearQr = {
                    navController.navigate(Routes.QR_SCAN)
                },
                comensalRutPendiente = comensalRutPendiente,
                onConsumirRutPendiente = { comensalRutPendiente.value = null },
            )
        }
        composable(Routes.QR_SCAN) {
            // **F52:** scanner QR. Al detectar un Comensal valido,
            // guardamos el RUT en comensalRutPendiente y hacemos pop.
            // La pantalla activa (Comensales o Tickets) lo lee via flow.
            // **Port a csae-cloud (2026-10-22):** al detectar un QR de
            // consumo (csae:consumir:<id>) navegamos a TICKET_CONSUME con
            // el id del consumo para validarlo/cobrarlo.
            QrScanScreen(
                onVolver = { navController.popBackStack() },
                onComensalDetectado = { rutCanonico ->
                    comensalRutPendiente.value = rutCanonico
                    navController.popBackStack()
                },
                onConsumoDetectado = { consumoId ->
                    navController.navigate(Routes.ticketConsume(consumoId)) {
                        popUpTo(Routes.QR_SCAN) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.TOTEM) {
            // **F73 (2026-08-25):** pantalla fullscreen del Totem/Kiosko.
            // El comensal tipea RUT + PIN + servicio y el consumo se registra
            // sin intervencion humana.
            TotemScreen(
                onVolverInicio = {
                    // **Port a csae-cloud (2026-10-22):** no hay selector de
                    // dispositivo: el operador sale del kiosko y vuelve al
                    // HomeShell normal.
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.TOTEM) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.OPERATOR_LOGIN) {
            // **F74a (2026-08-25):** login del operador del Totem.
            // Al hacer login OK, vamos al TotemScreen.
            val opVm: OperatorLoginViewModel = hiltViewModel()
            OperatorLoginScreen(
                viewModel = opVm,
                onLoginSuccess = {
                    navController.navigate(Routes.TOTEM) {
                        popUpTo(Routes.OPERATOR_LOGIN) { inclusive = true }
                    }
                },
            )
        }
        composable(
            Routes.TICKET_CONSUME,
            arguments = listOf(navArgument("consumoId") { type = NavType.StringType }),
            deepLinks = listOf(
                // **Port a csae-cloud (2026-10-22):** deep link
                // csae://consumir/<consumoId> -> abre directo la pantalla
                // de validar/cobrar. El QR del consumo lleva el payload
                // `csae:consumir:<id>` (lo lee el scanner ML Kit); este
                // link es lo mismo en formato URI, para abrir el cobro
                // desde un QR impreso o un link del portal.
                navDeepLink { uriPattern = "csae://consumir/{consumoId}" },
            ),
        ) { backStackEntry ->
            // **Port a csae-cloud (2026-10-22):** pantalla de validacion y
            // cobro del CONSUMO (el "ticket"). Despues de escanear el QR
            // (csae:consumir:<id>) se ve la ficha del consumo y se cobra.
            val consumoId = backStackEntry.arguments?.getString("consumoId").orEmpty()
            TicketConsumeScreen(
                consumoId = consumoId,
                onVolver = { navController.popBackStack() },
                onConsumido = { navController.popBackStack() },
            )
        }
    }
}
