package cl.csae.mobile.ui.comensales

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.csae.mobile.data.comensales.ComensalEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// **Sprint Mobile 1 (2026-08-16):** ComensalesScreen.
// Lista offline-first con busqueda local + boton refresh.
//
// **Sprint F52 (2026-08-17, QR scanning):** agrega el boton "Escanear
// QR" debajo del search bar. Al tocar, navega al QrScanScreen. Si
// se detecta un RUT, vuelve y pre-llena el search bar con ese RUT
// + dispara la busqueda automaticamente. La coordinacion con el QR
// se hace via un StateFlow<String?> compartido (ver AppNavGraph).
@Composable
fun ComensalesScreen(
    onEscanearQr: () -> Unit = {},
    rutPendiente: StateFlow<String?> = MutableStateFlow(null).asStateFlow(),
    onConsumirRutPendiente: () -> Unit = {},
    viewModel: ComensalesViewModel = hiltViewModel(),
) {
    val comensales by viewModel.comensales.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val rutFromQr by rutPendiente.collectAsStateWithLifecycle()

    // **F52:** si volvimos del scanner con un RUT, pre-llenamos el
    // input y disparamos la busqueda. Despues limpiamos el pendiente
    // para que no se re-dispare en re-composiciones.
    LaunchedEffect(rutFromQr) {
        rutFromQr?.let { rut ->
            viewModel.setQuery(rut)
            onConsumirRutPendiente()
        }
    }

    // **Port a csae-cloud (2026-10-22):** la lista YA viene filtrada por el
    // ViewModel (catalogo completo o resultados de `buscarLocal`).
    LaunchedEffect(syncState) {
        when (val s = syncState) {
            is ComensalesViewModel.SyncState.Done -> {
                snackbar.showSnackbar(
                    "Catalogo actualizado: ${s.summary.comensales} comensales, " +
                        "${s.summary.servicios} servicios, ${s.summary.asignaciones} asignaciones",
                )
                viewModel.clearSyncMessage()
            }
            is ComensalesViewModel.SyncState.Error -> {
                snackbar.showSnackbar(s.message)
                viewModel.clearSyncMessage()
            }
            else -> Unit
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Header: busqueda + refresh.
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::setQuery,
                    placeholder = { Text("Buscar por RUT o nombre...") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { viewModel.sync() },
                    enabled = syncState !is ComensalesViewModel.SyncState.Loading,
                ) {
                    if (syncState is ComensalesViewModel.SyncState.Loading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "Sincronizar")
                    }
                }
            }
            // **F52:** boton "Escanear QR" debajo del search bar.
            FilledTonalButton(
                onClick = onEscanearQr,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 8.dp),
            ) {
                Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                Text("Escanear QR del comensal")
            }

            if (comensales.isEmpty()) {
                EmptyState(query)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(comensales, key = { it.rut }) { comensal ->
                        ComensalCard(comensal)
                    }
                }
            }
        }
    }
}

@Composable
private fun ComensalCard(c: ComensalEntity) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = "${c.nombre} ${c.apellido}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = formatRut(c.rut),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!c.email.isNullOrBlank()) {
                    Text(
                        text = c.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(query: String) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (query.isBlank()) "Sin comensales" else "Sin resultados",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (query.isBlank())
                    "Pulsa Refresh para sincronizar con el servidor"
                else
                    "Prueba con otro termino de busqueda",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Formatea un RUT canonico (12345678-9) a display (12.345.678-9).
 * Replica la logica del backend (CSAE.Domain.ValueObjects.Rut.ToDisplayString()).
 */
private fun formatRut(canonical: String): String {
    val parts = canonical.split("-")
    if (parts.size != 2) return canonical
    val numero = parts[0]
    val dv = parts[1]
    if (numero.isEmpty()) return canonical
    val sb = StringBuilder()
    for ((i, c) in numero.withIndex()) {
        if (i > 0 && (numero.length - i) % 3 == 0) sb.append('.')
        sb.append(c)
    }
    return "$sb-$dv"
}
