package cl.csae.mobile.ui.totem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.csae.mobile.data.impresion.Comprobante
import cl.csae.mobile.data.impresion.formatearRut
import cl.csae.mobile.data.kiosko.KioskoServicio
import cl.csae.mobile.ui.impresion.ConfigImpresoraDialog
import cl.csae.mobile.ui.impresion.formatearFechaComprobante
import kotlinx.coroutines.delay

/**
 * **F73 (2026-08-25, Totem/Kiosko):** pantalla fullscreen del Totem.
 *
 * UI estilo kiosko (sin top bar, sin back button, sin bottom nav):
 *  - **RutInput**: input de RUT + teclado numerico virtual.
 *  - **PinInput**: input de PIN (autocompletado con el derivado del RUT).
 *  - **ServiceSelect**: grid de botones grandes (uno por servicio).
 *  - **Processing**: spinner + texto.
 *  - **Success**: check verde + mensaje del backend. Auto-reset 5s.
 *  - **Error**: X roja + mensaje + boton VOLVER.
 *
 * Botones de 80dp+ de alto, texto 24sp+ para que un comensal adulto
 * pueda usar el kiosko con luz directa o guantes.
 *
 * **Port a csae-cloud (2026-10-22):** el comensal se autentica con
 * RUT + PIN contra el portal del kiosco (`/portal-api/kiosko`). Los servicios
 * son los del
 * comensal (no el catalogo del casino) y el consumo se registra en el
 * backend. Ya no hay `ticketNumero`: el identificador es el id del consumo.
 */
@Composable
fun TotemScreen(
    onVolverInicio: () -> Unit = {},
    viewModel: TotemViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val casinoNombre by viewModel.casinoNombre.collectAsStateWithLifecycle()

    // **Impresion de tickets (2026-10-22):** comprobante del consumo que se
    // va a imprimir. null = dialogo cerrado.
    var comprobante by remember { mutableStateOf<Comprobante?>(null) }

    // Auto-reset: despues del exito volvemos al inicio para el siguiente
    // comensal (el kiosko es de autoservicio). Se pausa mientras el dialogo
    // de impresion esta abierto, para que el ticket no desaparezca de la
    // pantalla mientras el operador imprime.
    LaunchedEffect(state, comprobante) {
        if (state is TotemViewModel.TotemState.Success && comprobante == null) {
            delay(5_000)
            viewModel.reiniciar()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.primary,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TotemHeader(onVolverInicio = onVolverInicio)
            Spacer(Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                when (val s = state) {
                    is TotemViewModel.TotemState.RutInput -> RutInputPanel(
                        onAvanzar = viewModel::onRutIngresado,
                    )
                    is TotemViewModel.TotemState.PinInput -> PinInputPanel(
                        rut = s.rutActual,
                        pinSugerido = s.pinSugerido,
                        onAvanzar = viewModel::onPinIngresado,
                        onCancelar = viewModel::cancelar,
                    )
                    is TotemViewModel.TotemState.ServiceSelect -> ServiceSelectPanel(
                        servicios = s.servicios,
                        onElegir = viewModel::onServicioElegido,
                        onCancelar = viewModel::cancelar,
                    )
                    is TotemViewModel.TotemState.Processing -> ProcessingPanel()
                    is TotemViewModel.TotemState.Success -> SuccessPanel(
                        mensaje = s.mensaje,
                        precio = s.precio,
                        onListo = viewModel::reiniciar,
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
                                precio = s.precio.toLong(),
                                ivaIncluido = s.ivaIncluido,
                            )
                        },
                    )
                    is TotemViewModel.TotemState.Error -> ErrorPanel(
                        titulo = s.titulo,
                        detalle = s.detalle,
                        onVolver = viewModel::reiniciar,
                    )
                }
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

/** Header del totem: nombre de la app + boton discreto "salir del kiosko". */
@Composable
private fun TotemHeader(onVolverInicio: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Restaurant,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(36.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "CSAE Totem",
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Pasa tu RUT para comenzar",
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        // Boton discreto (NO es visible para el comensal, solo para el operador
        // si necesita salir del kiosko). Lo dejamos chico para que no se
        // active por accidente.
        OutlinedButton(
            onClick = onVolverInicio,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Text("Salir", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/**
 * **F73/F75c:** input de RUT con teclado numerico custom (incluye K),
 * validacion regex y formato en vivo.
 *
 * Formato RUT chileno: 1-8 digitos + guion + 1 digito o K.
 *  - Aceptamos ingreso con o sin guion: "123456789" -> "12345678-9".
 *  - Insertamos el guion automaticamente antes del ultimo caracter.
 *  - Validamos con regex `^(\d{1,8})-?([0-9K])$` antes de habilitar SIGUIENTE.
 *  - El teclado custom (NumPad) incluye la K necesaria para el DV.
 */
@Composable
private fun RutInputPanel(onAvanzar: (String) -> Unit) {
    var rut by remember { mutableStateOf("") }
    val puedeAvanzar = rut.matches(Regex("^\\d{1,8}-[0-9K]$"))

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            Icons.Filled.Person,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = "Ingresa tu RUT",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Toca los numeros. La K es para el digito verificador.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )

        // Display del RUT (solo lectura, grande).
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (rut.isEmpty()) "1.234.567-8" else rut,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (rut.isEmpty())
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                    else
                        MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        // Teclado custom con K.
        cl.csae.mobile.ui.components.NumPad(
            onKey = { key ->
                rut = formatRutWithKey(rut, key)
            },
            onBackspace = {
                if (rut.isNotEmpty()) {
                    // Borramos el ultimo caracter (o los 2 ultimos si es el guion).
                    rut = if (rut.endsWith("-")) rut.dropLast(2) else rut.dropLast(1)
                }
            },
        )

        Spacer(Modifier.height(4.dp))

        Button(
            onClick = { onAvanzar(rut) },
            enabled = puedeAvanzar,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("SIGUIENTE", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * **F75c:** inserta un caracter en el RUT aplicando formato automatico
 * (guion antes del DV). Maximo 9 caracteres (8 digitos + 1 DV).
 * Si la K es el primer caracter, no se acepta.
 */
private fun formatRutWithKey(rutActual: String, key: String): String {
    if (rutActual.isEmpty() && key == "K") return rutActual // no K al inicio
    val raw = rutActual.replace("-", "")
    if (raw.length >= 9) return rutActual // maximo 8 digitos + DV
    val nuevo = raw + key
    // Formato: NNNNNNNN-D o NNNNNNNN-K
    if (nuevo.length == 1) return nuevo
    val cuerpo = nuevo.dropLast(1)
    val dv = nuevo.last()
    return "$cuerpo-$dv"
}

/**
 * **F74b:** input de PIN. El PIN se auto-rellena con el derivado del RUT
 * (ultimos 4 digitos antes del DV). El comensal usualmente solo confirma,
 * pero puede editarlo si quiere.
 */
@Composable
private fun PinInputPanel(
    rut: String,
    pinSugerido: String,
    onAvanzar: (String) -> Unit,
    onCancelar: () -> Unit,
) {
    // **F74b:** pre-llenamos con el PIN sugerido derivado del RUT.
    var pin by remember(pinSugerido) { mutableStateOf(pinSugerido) }
    val puedeAvanzar = pin.length == 4

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            Icons.Filled.Numbers,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp),
        )
        Text(
            text = "Confirma tu clave",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "RUT $rut. Son los ultimos 4 digitos de tu RUT, sin el digito verificador",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        OutlinedTextField(
            value = pin,
            onValueChange = { v -> pin = v.filter { c -> c.isDigit() }.take(4) },
            placeholder = { Text("----", fontSize = 28.sp) },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
            ),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
        )
        Button(
            onClick = { onAvanzar(pin) },
            enabled = puedeAvanzar,
            modifier = Modifier.fillMaxWidth().height(72.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("CONTINUAR", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        OutlinedButton(
            onClick = onCancelar,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("CANCELAR", fontSize = 16.sp)
        }
    }
}

/** **F73:** grid 2xN de botones grandes con los servicios del comensal. */
@Composable
private fun ServiceSelectPanel(
    servicios: List<KioskoServicio>,
    onElegir: (KioskoServicio) -> Unit,
    onCancelar: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Elige tu servicio",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        if (servicios.isEmpty()) {
            Spacer(Modifier.height(32.dp))
            Text(
                text = "No tienes servicios habilitados.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 220.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(8.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                items(servicios, key = { "${it.servicioId}-${it.empresaId}" }) { servicio ->
                    ServiceButton(
                        servicio = servicio,
                        onClick = { onElegir(servicio) },
                    )
                }
            }
        }
        OutlinedButton(
            onClick = onCancelar,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("CANCELAR", fontSize = 16.sp)
        }
    }
}

/** Boton gigante por servicio. Para el kiosko (touch grande, texto legible). */
@Composable
private fun ServiceButton(servicio: KioskoServicio, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Filled.Restaurant,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = servicio.servicioNombre ?: servicio.servicioCodigo ?: servicio.servicioId,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            if (!servicio.empresaNombre.isNullOrBlank()) {
                Text(
                    text = servicio.empresaNombre,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                )
            }
            if (!servicio.contratoNumero.isNullOrBlank()) {
                Text(
                    text = "Contrato ${servicio.contratoNumero}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                )
            }
            if (servicio.precio != null) {
                Text(
                    text = formatClpKiosko(servicio.precio),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

/** **F73:** spinner mientras el backend procesa. */
@Composable
private fun ProcessingPanel() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(96.dp),
            strokeWidth = 6.dp,
        )
        Text(
            text = "Procesando...",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Validando tu PIN y registrando el consumo",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}

/**
 * **Port a csae-cloud (2026-10-22):** ya no hay `ticketNumero`: se muestra
 * el mensaje del backend y el monto. Auto-reset en 5s.
 */
@Composable
private fun SuccessPanel(
    mensaje: String?,
    precio: Double,
    onListo: () -> Unit,
    onImprimir: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(120.dp),
        )
        Text(
            text = "Listo!",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Card(
            modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = mensaje?.takeIf { it.isNotBlank() } ?: "Consumo registrado",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = formatClpKiosko(precio),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Text(
            text = "Volvemos al inicio en unos segundos...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
        // **Impresion de tickets (2026-10-22):** abre el dialogo de impresora
        // con el comprobante de este consumo.
        OutlinedButton(
            onClick = onImprimir,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("Imprimir ticket", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Button(
            onClick = onListo,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text("SIGUIENTE", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** **F73:** error con detail. Boton VOLVER para reintentar. */
@Composable
private fun ErrorPanel(
    titulo: String,
    detalle: String,
    onVolver: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            Icons.Filled.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(96.dp),
        )
        Text(
            text = titulo.ifBlank { "No se pudo procesar" },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = detalle,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onVolver,
            modifier = Modifier.fillMaxWidth().height(64.dp),
        ) {
            Text("VOLVER", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Formatea un monto en pesos chilenos con separador de miles (ej: $3.500).
 * El kiosko recibe el precio como Double (lo devuelve la API del portal).
 */
internal fun formatClpKiosko(monto: Double): String {
    val redondeado = kotlin.math.round(monto).toLong()
    val negativo = redondeado < 0
    val digitos = kotlin.math.abs(redondeado).toString()
    val sb = StringBuilder()
    for ((i, c) in digitos.withIndex()) {
        if (i > 0 && (digitos.length - i) % 3 == 0) sb.append('.')
        sb.append(c)
    }
    return (if (negativo) "-$" else "$") + sb
}
