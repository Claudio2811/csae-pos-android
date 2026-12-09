package cl.csae.mobile.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.csae.mobile.data.catalogo.PullSummary
import cl.csae.mobile.ui.comensales.ComensalesScreen
import cl.csae.mobile.ui.tickets.TicketsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// **Sprint Mobile 2 (2026-08-16):** HomeShell con bottom navigation.
// 2 tabs: Comensales + Tickets (POS).
//
// **Port a csae-cloud (2026-10-22):** desaparecen el chip de sucursal y el
// de dispositivo (csae-cloud no tiene sucursales ni registro de dispositivos).
// El top bar muestra operador + casino + el UUID del dispositivo local, y
// agrega la accion "Sincronizar catalogo".
private enum class HomeTab(val title: String) {
    Comensales("Comensales"),
    Tickets("Tickets"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeShell(
    onLogout: () -> Unit = {},
    onAbrirOperatorLogin: () -> Unit = {},
    onEscanearQr: () -> Unit = {},
    comensalRutPendiente: StateFlow<String?> = MutableStateFlow(null).asStateFlow(),
    onConsumirRutPendiente: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    var tab by remember { mutableStateOf(HomeTab.Comensales) }
    val operadorNombre by viewModel.operadorNombre.collectAsStateWithLifecycle()
    val casinoNombre by viewModel.casinoNombre.collectAsStateWithLifecycle()
    val casinoId by viewModel.casinoId.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Resultado de la sincronizacion del catalogo.
    LaunchedEffect(syncState) {
        when (val s = syncState) {
            is HomeViewModel.SyncState.Done -> {
                snackbar.showSnackbar(mensajeSync(s.summary))
                viewModel.clearSyncMessage()
            }
            is HomeViewModel.SyncState.Error -> {
                snackbar.showSnackbar(s.message)
                viewModel.clearSyncMessage()
            }
            else -> Unit
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("CSAE Mobile")
                        CasinoHeader(
                            casino = casinoNombre?.takeIf { it.isNotBlank() } ?: casinoId,
                            operador = operadorNombre,
                        )
                        DispositivoHeader(dispositivoId = viewModel.dispositivoId)
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.sincronizarCatalogo() },
                        enabled = syncState !is HomeViewModel.SyncState.Loading,
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "Sincronizar catalogo",
                        )
                    }
                    IconButton(onClick = onAbrirOperatorLogin) {
                        Icon(
                            Icons.Filled.TouchApp,
                            contentDescription = "Abrir kiosco",
                        )
                    }
                    IconButton(onClick = {
                        viewModel.logout()
                        onLogout()
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Cerrar sesion",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
        bottomBar = {
            NavigationBar {
                HomeTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tab = item },
                        icon = {
                            Icon(
                                imageVector = when (item) {
                                    HomeTab.Comensales -> Icons.Filled.People
                                    HomeTab.Tickets -> Icons.Filled.Receipt
                                },
                                contentDescription = item.title,
                            )
                        },
                        label = { Text(item.title) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                HomeTab.Comensales -> ComensalesScreen(
                    onEscanearQr = onEscanearQr,
                    rutPendiente = comensalRutPendiente,
                    onConsumirRutPendiente = onConsumirRutPendiente,
                )
                HomeTab.Tickets -> TicketsScreen(
                    onEscanearQr = onEscanearQr,
                    rutPendiente = comensalRutPendiente,
                    onConsumirRutPendiente = onConsumirRutPendiente,
                )
            }
        }
    }
}

/**
 * **Port a csae-cloud (2026-10-22):** cabecera con el CASINO y el operador.
 * El casino sale del claim `casino_id` o del nombre que carga el pull.
 */
@Composable
private fun CasinoHeader(casino: String?, operador: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Filled.Store,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onPrimary,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = buildCasinoLabel(casino, operador),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Texto de la cabecera: "casino · operador". */
internal fun buildCasinoLabel(casino: String?, operador: String?): String {
    val nombreCasino = casino?.takeIf { it.isNotBlank() } ?: "Sin casino"
    val nombreOperador = operador?.takeIf { it.isNotBlank() }
    return if (nombreOperador != null) "$nombreCasino · $nombreOperador" else nombreCasino
}

/**
 * **Port a csae-cloud (2026-10-22):** identificador del dispositivo local.
 * csae-cloud no registra dispositivos: es un UUID estable por instalacion
 * que se manda como metadata del consumo.
 */
@Composable
private fun DispositivoHeader(dispositivoId: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Filled.PhoneAndroid,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onPrimary,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = buildDispositivoLabel(dispositivoId),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Texto del chip de dispositivo: UUID corto (8 primeros chars). */
internal fun buildDispositivoLabel(dispositivoId: String): String {
    val corto = dispositivoId.take(8)
    return "Dispositivo $corto"
}

/**
 * **Port a csae-cloud (2026-10-22):** mensaje del resultado del pull.
 * Si el pull vino truncado, el catalogo esta completo pero se descargo en
 * varias tandas.
 */
internal fun mensajeSync(summary: PullSummary): String {
    val base = "Catalogo actualizado: ${summary.comensales} comensales, " +
        "${summary.servicios} servicios, ${summary.asignaciones} asignaciones"
    return if (summary.truncado) {
        "$base. El catalogo esta completo, se descargo en varias tandas."
    } else {
        "$base."
    }
}
