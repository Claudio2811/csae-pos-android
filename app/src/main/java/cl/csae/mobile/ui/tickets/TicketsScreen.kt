package cl.csae.mobile.ui.tickets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.csae.mobile.data.impresion.Comprobante
import cl.csae.mobile.data.impresion.formatearRut
import cl.csae.mobile.data.pos.ComensalPOS
import cl.csae.mobile.data.pos.ServicioPOS
import cl.csae.mobile.ui.impresion.ConfigImpresoraDialog
import cl.csae.mobile.ui.impresion.formatearFechaComprobante
import cl.csae.mobile.ui.qr.QrCodeImage
import cl.csae.mobile.ui.qr.consumoQrPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// **Sprint Mobile 2 (2026-08-16):** TicketsScreen = POS flujo basico.
// 3 estados principales:
//  1. Idle: input RUT + boton Buscar.
//  2. ComensalCargado: lista de servicios con "ya consumido" disabled.
//  3. ConsumoRegistrado: muestra el consumo con su QR + "Nuevo comensal".
//
// **Port a csae-cloud (2026-10-22):** el ticket ES un consumo en estado
// `registrado`. Se muestra el id del consumo, el precio y el QR con el
// payload `csae:consumir:<consumoId>` (no hay `ticketNumero` ni `qrToken`).
// El comensal se puede buscar por RUT tipeado o escaneando su QR.
@Composable
fun TicketsScreen(
    onEscanearQr: () -> Unit = {},
    rutPendiente: StateFlow<String?> = MutableStateFlow(null).asStateFlow(),
    onConsumirRutPendiente: () -> Unit = {},
    viewModel: TicketsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val rutInput by viewModel.rutInput.collectAsStateWithLifecycle()
    val casinoNombre by viewModel.casinoNombre.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val rutFromQr by rutPendiente.collectAsStateWithLifecycle()

    // **Impresion de tickets (2026-10-22):** comprobante del consumo que se
    // va a imprimir. null = dialogo cerrado.
    var comprobante by remember { mutableStateOf<Comprobante?>(null) }

    // **Port a csae-cloud:** si volvemos del scanner con un RUT, buscamos al
    // comensal directo (el ticket ES el consumo: aca se registra).
    LaunchedEffect(rutFromQr) {
        rutFromQr?.let { rut ->
            viewModel.setRut(rut)
            viewModel.buscarComensal(rut)
            onConsumirRutPendiente()
        }
    }

    LaunchedEffect(state) {
        when (val s = state) {
            is TicketsViewModel.UiState.Error -> {
                snackbar.showSnackbar(s.message)
                // Volvemos a Idle (el RUT tipeado se conserva) para que no se
                // quede mostrando el error.
                viewModel.clearError()
            }
            else -> Unit
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { DeviceHeader(deviceId = viewModel.deviceId) },
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
        ) {
            when (val s = state) {
                is TicketsViewModel.UiState.Idle,
                is TicketsViewModel.UiState.Buscando,
                is TicketsViewModel.UiState.Error,
                -> BuscarRutSection(
                    rutInput = rutInput,
                    onRutChange = viewModel::setRut,
                    onBuscar = { viewModel.buscarComensal(rutInput) },
                    onEscanearQr = onEscanearQr,
                    isLoading = s is TicketsViewModel.UiState.Buscando,
                )

                is TicketsViewModel.UiState.ComensalCargado -> ComensalSection(
                    comensal = s.comensal,
                    onRegistrar = { viewModel.registrarConsumo(s.comensal, it) },
                    onVolver = { viewModel.nuevaBusqueda() },
                )

                is TicketsViewModel.UiState.Generando -> GenerandoSection(
                    comensal = s.comensal,
                    servicio = s.servicio,
                )

                is TicketsViewModel.UiState.ConsumoRegistrado -> ConsumoRegistradoSection(
                    consumoId = s.consumoId,
                    precio = s.precio,
                    pendienteSync = s.pendienteSync,
                    mensaje = s.mensaje,
                    onNueva = { viewModel.nuevaBusqueda() },
                    onImprimir = {
                        comprobante = Comprobante(
                            consumoId = s.consumoId,
                            fecha = formatearFechaComprobante(s.fechaConsumo),
                            casinoNombre = casinoNombre?.takeIf { it.isNotBlank() } ?: "CSAE",
                            comensalNombre = s.comensalNombre,
                            comensalRut = formatearRut(s.comensalRut),
                            empresaNombre = s.empresaNombre,
                            contratoNumero = s.contratoNumero,
                            servicioNombre = s.servicioNombre,
                            precio = s.precio,
                            ivaIncluido = s.ivaIncluido,
                        )
                    },
                )

                is TicketsViewModel.UiState.Rechazado -> RechazadoSection(
                    mensaje = s.mensaje,
                    onVolver = { viewModel.nuevaBusqueda() },
                )
            }
        }
    }

    // **Impresion de tickets (2026-10-22):** dialogo de impresora (elegir,
    // probar e imprimir el comprobante).
    comprobante?.let { c ->
        ConfigImpresoraDialog(
            comprobante = c,
            onCerrar = { comprobante = null },
        )
    }
}

/** Header sutil con el UUID del dispositivo POS (soporte tecnico). */
@Composable
private fun DeviceHeader(deviceId: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Store,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "POS $deviceId",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BuscarRutSection(
    rutInput: String,
    onRutChange: (String) -> Unit,
    onBuscar: () -> Unit,
    onEscanearQr: () -> Unit,
    isLoading: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Person,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "POS - Registrar consumo",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = "Ingresa el RUT del comensal",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = rutInput,
            onValueChange = onRutChange,
            label = { Text("RUT (12345678-9)") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Search,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onBuscar,
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text("Buscar comensal")
        }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onEscanearQr,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Escanear QR del comensal")
        }
    }
}

@Composable
private fun ComensalSection(
    comensal: ComensalPOS,
    onRegistrar: (ServicioPOS) -> Unit,
    onVolver: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = comensal.nombreParaMostrar,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "RUT: ${formatRutDisplay(comensal.rut)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Estado: ${comensal.estado}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Servicios disponibles (${comensal.servicios.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        if (comensal.servicios.isEmpty()) {
            Text(
                text = "Este comensal no tiene servicios habilitados en su contrato.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(comensal.servicios, key = { "${it.servicioId}-${it.empresaId}" }) { servicio ->
                    ServicioCard(
                        servicio = servicio,
                        onRegistrar = { onRegistrar(servicio) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onVolver,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Buscar otro comensal") }
    }
}

@Composable
private fun ServicioCard(
    servicio: ServicioPOS,
    onRegistrar: () -> Unit,
) {
    val deshabilitado = servicio.yaConsumido
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Restaurant,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = servicio.nombre,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = formatClp(servicio.precio),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = servicio.empresaRazonSocial ?: "Sin empresa",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Contrato: ${servicio.contratoNumero ?: "(s/n)"}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (deshabilitado) {
                    Spacer(Modifier.height(4.dp))
                    AssistChip(
                        onClick = {},
                        label = { Text("Ya consumido hoy") },
                        leadingIcon = {
                            Icon(Icons.Filled.CheckCircle, null, modifier = Modifier.size(16.dp))
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    )
                }
            }
            Button(
                onClick = onRegistrar,
                enabled = !deshabilitado,
            ) { Text(if (deshabilitado) "Hecho" else "Registrar") }
        }
    }
}

@Composable
private fun GenerandoSection(
    comensal: ComensalPOS,
    servicio: ServicioPOS,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(modifier = Modifier.size(64.dp))
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Registrando consumo para",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = comensal.nombreParaMostrar,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = servicio.nombre,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * **Port a csae-cloud (2026-10-22):** el ticket es el CONSUMO. Se muestra el
 * `consumoId`, el precio y el QR con el payload `csae:consumir:<consumoId>`
 * que despues escanean para validar/cobrar.
 */
@Composable
private fun ConsumoRegistradoSection(
    consumoId: String,
    precio: Long,
    pendienteSync: Boolean,
    mensaje: String?,
    onNueva: () -> Unit,
    onImprimir: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(96.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (pendienteSync) "Consumo en cola" else "Consumo registrado",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Consumo:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = consumoId,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Monto: ${formatClp(precio)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                QrCodeImage(
                    texto = consumoQrPayload(consumoId),
                    tamano = 200.dp,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = consumoQrPayload(consumoId),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!mensaje.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = mensaje,
                style = MaterialTheme.typography.bodyMedium,
                color = if (pendienteSync) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onNueva, modifier = Modifier.fillMaxWidth()) {
            Text("Nuevo comensal")
        }
        Spacer(Modifier.height(12.dp))
        // **Impresion de tickets (2026-10-22):** abre el dialogo de impresora
        // con el comprobante de este consumo.
        OutlinedButton(
            onClick = onImprimir,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Filled.Print, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Imprimir")
        }
    }
}

/**
 * **Port a csae-cloud (2026-10-22):** el backend rechazo el consumo (por
 * ejemplo la regla "un servicio por dia"). NO se reintenta: se muestra el
 * mensaje del backend y el operador vuelve a elegir.
 */
@Composable
private fun RechazadoSection(
    mensaje: String,
    onVolver: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Error,
            contentDescription = null,
            modifier = Modifier.size(96.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "No se pudo registrar",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = mensaje,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onVolver,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("Registrar otro consumo")
        }
    }
}

/**
 * Formatea un monto en pesos chilenos con separador de miles (ej: $3.500).
 */
internal fun formatClp(monto: Long): String {
    val negativo = monto < 0
    val digitos = kotlin.math.abs(monto).toString()
    val sb = StringBuilder()
    for ((i, c) in digitos.withIndex()) {
        if (i > 0 && (digitos.length - i) % 3 == 0) sb.append('.')
        sb.append(c)
    }
    return (if (negativo) "-$" else "$") + sb
}

/** Formatea un RUT canonico (12345678-9) a display (12.345.678-9). */
private fun formatRutDisplay(canonical: String): String {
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
