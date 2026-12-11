package cl.csae.mobile.ui.impresion

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.csae.mobile.data.impresion.Comprobante
import cl.csae.mobile.data.impresion.Impresora

/**
 * **Impresion de tickets (2026-10-22, ADR-004):** dialogo de configuracion de
 * la impresora termica Bluetooth.
 *
 * ## Que hace el operador aca
 *
 *  1. Si falta el permiso de Bluetooth, aprieta "Dar permiso" (se pide en
 *     runtime, solo cuando hace falta).
 *  2. Si no hay impresoras emparejadas, empareja una en Ajustes → Bluetooth
 *     del dispositivo y aprieta "Actualizar".
 *  3. Toca "Usar esta" en la impresora que va a usar (queda configurada).
 *  4. Puede apretar "Probar impresión" para verificar la conexion sin gastar
 *     un consumo real.
 *  5. Aprieta "Imprimir ticket" para imprimir el comprobante.
 *
 * El dialogo NO se cierra al imprimir: el operador ve el resultado (ok o
 * error) y decide que hacer.
 */
@Composable
fun ConfigImpresoraDialog(
    comprobante: Comprobante,
    onCerrar: () -> Unit,
    viewModel: ImpresionViewModel = hiltViewModel(),
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    val impresoras by viewModel.impresoras.collectAsStateWithLifecycle()
    val macConfigurada by viewModel.macConfigurada.collectAsStateWithLifecycle()
    val permisoFalta by viewModel.permisoFalta.collectAsStateWithLifecycle()

    val launcherPermiso = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { concedido ->
        viewModel.cargar()
        if (!concedido) viewModel.permisoDenegado()
    }

    // Al abrir el dialogo: estado limpio + lista de impresoras al dia.
    LaunchedEffect(Unit) {
        viewModel.reset()
        viewModel.cargar()
    }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Impresora de tickets") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (permisoFalta) {
                    Text(
                        text = "Falta el permiso de Bluetooth. Sin el permiso la app no puede " +
                            "ver ni usar la impresora.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { launcherPermiso.launch(viewModel.permisoRequerido) },
                    ) {
                        Text("Dar permiso")
                    }
                } else if (impresoras.isEmpty()) {
                    Text(
                        text = "No hay impresoras emparejadas. Empareja la impresora en " +
                            "Ajustes → Bluetooth y vuelve a abrir esta pantalla.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(onClick = { viewModel.cargar() }) {
                        Text("Actualizar")
                    }
                } else {
                    Text(
                        text = "Impresoras emparejadas",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    impresoras.forEach { impresora ->
                        ImpresoraFila(
                            impresora = impresora,
                            configurada = impresora.mac == macConfigurada,
                            onElegir = { viewModel.elegirImpresora(impresora.mac) },
                            onProbar = { viewModel.imprimirPrueba(impresora.mac) },
                        )
                    }
                    if (macConfigurada == null) {
                        Text(
                            text = "La app detecta sola cual es la impresora conectada: no hace " +
                                "falta elegir una. \"Usar esta\" solo fija una como preferida.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                ResultadoImpresion(estado)
            }
        },
        confirmButton = {
            Button(
                onClick = { viewModel.imprimir(comprobante) },
                enabled = !permisoFalta && impresoras.isNotEmpty() &&
                    estado !is ImpresionViewModel.Estado.Imprimiendo,
            ) {
                Text("Imprimir ticket")
            }
        },
        dismissButton = {
            TextButton(onClick = onCerrar) { Text("Cerrar") }
        },
    )
}

/** Fila de una impresora emparejada: nombre, MAC, "usar esta" y "probar". */
@Composable
private fun ImpresoraFila(
    impresora: Impresora,
    configurada: Boolean,
    onElegir: () -> Unit,
    onProbar: () -> Unit,
) {
    Surface(
        color = if (configurada) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = impresora.nombre,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = impresora.mac,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (configurada) {
                    Text(
                        text = "En uso",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onElegir, enabled = !configurada) {
                    Text("Usar esta")
                }
                OutlinedButton(onClick = onProbar) {
                    Text("Probar impresión")
                }
            }
        }
    }
}

/** Resultado de la ultima operacion (ok, error o progreso). */
@Composable
private fun ResultadoImpresion(estado: ImpresionViewModel.Estado) {
    when (estado) {
        is ImpresionViewModel.Estado.Imprimiendo -> Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Imprimiendo...",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        is ImpresionViewModel.Estado.Exito -> Text(
            text = estado.mensaje,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )

        is ImpresionViewModel.Estado.Error -> Text(
            text = estado.mensaje,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )

        is ImpresionViewModel.Estado.Idle -> Text(
            text = "La app usa la impresora que detecte conectada.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        is ImpresionViewModel.Estado.PidiendoPermiso -> Unit
    }
}
