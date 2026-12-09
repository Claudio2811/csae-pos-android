package cl.csae.mobile.ui.scan

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.csae.mobile.data.pos.TicketCobrado
import cl.csae.mobile.data.pos.TicketInfo

/**
 * **Port a csae-cloud (2026-10-22):** pantalla de validacion/cobro del
 * CONSUMO (el "ticket"). Despues de escanear el QR (`csae:consumir:<id>`)
 * se muestra la ficha del consumo y se cobra.
 *
 * Flujo:
 *  1. `validar(consumoId)` -> `GET /api/v1/consumos/:id`
 *  2. Si `valido`, muestra la ficha + boton "Cobrar".
 *  3. "Cobrar" -> `POST /api/v1/consumos/:id/cobrar` -> pantalla de exito.
 *  4. Si `valido == false`, muestra el mensaje del backend y no habilita cobrar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TicketConsumeScreen(
    consumoId: String,
    onVolver: () -> Unit,
    onConsumido: () -> Unit,
    viewModel: TicketConsumeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(consumoId) {
        viewModel.validar(consumoId)
    }

    LaunchedEffect(state) {
        if (state is TicketConsumeViewModel.UiState.Cobrado) {
            snackbarHostState.showSnackbar("Consumo cobrado")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Validar consumo") },
                navigationIcon = {
                    IconButton(onClick = onVolver) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (val s = state) {
                is TicketConsumeViewModel.UiState.Loading -> LoadingPanel()
                is TicketConsumeViewModel.UiState.Invalido -> InvalidoPanel(
                    mensaje = s.mensaje,
                    onVolver = onVolver,
                )
                is TicketConsumeViewModel.UiState.Valido -> TicketInfoPanel(
                    ticket = s.ticket,
                    procesando = s.procesando,
                    error = s.error,
                    onCobrar = { viewModel.cobrar(consumoId) },
                    onVolver = onVolver,
                )
                is TicketConsumeViewModel.UiState.Cobrado -> SuccessPanel(
                    cobro = s.cobro,
                    onListo = onConsumido,
                )
                is TicketConsumeViewModel.UiState.Error -> ErrorPanel(
                    mensaje = s.mensaje,
                    onVolver = onVolver,
                )
            }
        }
    }
}

@Composable
private fun LoadingPanel() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(64.dp), strokeWidth = 4.dp)
        Spacer(Modifier.height(16.dp))
        Text("Validando consumo...", style = MaterialTheme.typography.titleMedium)
    }
}

/** Ficha del consumo + boton de cobro. */
@Composable
private fun TicketInfoPanel(
    ticket: TicketInfo,
    procesando: Boolean,
    error: String?,
    onCobrar: () -> Unit,
    onVolver: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            Icons.Filled.QrCode2,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "Consumo por cobrar",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        Card(
            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InfoRow("Consumo", ticket.consumoId)
                InfoRow("Comensal", ticket.comensalId)
                InfoRow("Servicio", ticket.servicioId)
                InfoRow("Empresa", ticket.empresaId)
                InfoRow("Contrato", ticket.contratoId)
                InfoRow("Estado", ticket.estado)
                InfoRow("Monto", "$ ${ticket.precio} CLP")
                InfoRow("Fecha", ticket.fechaConsumo)
            }
        }

        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = onCobrar,
            enabled = !procesando,
            modifier = Modifier.fillMaxWidth().height(72.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
            ),
        ) {
            if (procesando) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(12.dp))
                Text("Cobrando...", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            } else {
                Icon(Icons.Filled.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text("COBRAR", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onVolver,
            enabled = !procesando,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
            ),
        ) {
            Icon(Icons.Filled.Cancel, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text("VOLVER", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(90.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun InvalidoPanel(mensaje: String, onVolver: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.Cancel,
            contentDescription = null,
            modifier = Modifier.size(96.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Consumo no valido",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = mensaje,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onVolver, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("VOLVER AL SCANNER", fontSize = 16.sp)
        }
    }
}

@Composable
private fun SuccessPanel(cobro: TicketCobrado, onListo: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(120.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Consumo cobrado",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = cobro.consumoId,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "$ ${cobro.precio} CLP",
            style = MaterialTheme.typography.titleLarge,
        )
        if (cobro.mensaje.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = cobro.mensaje,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(32.dp))
        Button(onClick = onListo, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("VOLVER AL SCANNER", fontSize = 16.sp)
        }
    }
}

@Composable
private fun ErrorPanel(mensaje: String, onVolver: () -> Unit) {
    InvalidoPanel(mensaje, onVolver)
}
