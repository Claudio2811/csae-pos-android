package cl.csae.mobile.ui.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cl.csae.mobile.data.qr.QrPayload
import java.util.concurrent.Executors

/**
 * **Sprint F52 (2026-08-17, QR scanning):** pantalla del scanner QR.
 *
 * Flujo:
 *  1. Usuario entra a la pantalla.
 *  2. Pedimos permiso de camara (si no lo tiene). Si lo rechaza,
 *     mostramos un mensaje + boton para reabrir settings.
 *  3. Si tiene permiso, abrimos la camara con CameraX + ML Kit.
 *  4. ML Kit detecta QR; el analyzer llama a
 *     [QrScanViewModel.onQrDetectado].
 *  5. El ViewModel parsea el payload. Si es [QrPayload.Comensal],
 *     emitimos el evento Detectado y la UI navega al POS con el
 *     RUT pre-llenado. Si es [QrPayload.Consumo] (el "ticket"), la UI
 *     navega a la pantalla de validar/cobrar ese consumo.
 *  6. Si es Desconocido, mostramos un snackbar y seguimos.
 *
 * **Por que ML Kit bundled (no Play Services):** queremos que la app
 * funcione sin Play Store, en tablets industriales viejas. El modelo
 * agrega ~3MB al APK pero vale la pena por la portabilidad.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScanScreen(
    onVolver: () -> Unit,
    onComensalDetectado: (String) -> Unit,  // recibe el RUT canonico
    onConsumoDetectado: (String) -> Unit = {},  // recibe el id del consumo
    viewModel: QrScanViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Permiso de camara (request al primer compose si no lo tiene).
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Reaccion a cambios de estado del ViewModel: navegar al POS
    // cuando se detecta un Comensal, a la pantalla de cobro cuando se
    // detecta un Consumo, o mostrar snackbar si es invalido.
    LaunchedEffect(state) {
        when (val s = state) {
            is QrScanViewModel.ScanState.Detectado -> {
                when (val p = s.payload) {
                    is QrPayload.Comensal -> {
                        onComensalDetectado(p.rutCanonico)
                        viewModel.onConsumido()
                    }
                    is QrPayload.Consumo -> {
                        // **Port a csae-cloud (2026-10-22):** el "ticket"
                        // es un consumo: escaneamos el QR para validar/cobrar
                        // ese consumo (el id va en la ruta).
                        onConsumoDetectado(p.consumoId)
                        viewModel.onConsumido()
                    }
                    is QrPayload.Desconocido -> {
                        // No deberia pasar (Desconocido no llega a Detectado),
                        // pero por seguridad.
                    }
                }
            }
            is QrScanViewModel.ScanState.Invalido -> {
                snackbarHostState.showSnackbar(
                    "QR no reconocido. Acerca el QR del comensal o del consumo a la camara."
                )
                viewModel.onConsumido()
            }
            else -> Unit
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Escanear QR") },
                navigationIcon = {
                    IconButton(onClick = onVolver) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver",
                        )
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
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                !hasCameraPermission -> CameraPermissionDenied(onRequestAgain = {
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                })
                else -> CameraPreview(
                    context = context,
                    lifecycleOwner = lifecycleOwner,
                    onQrDetectado = viewModel::onQrDetectado,
                )
            }
            // Overlay guia: rectangulo de enfoque donde el operador
            // debe apuntar el QR. Lo dibujamos encima de la preview.
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                QrGuideFrame()
            }
            // Mensaje inferior: instruccion al operador.
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text(
                        text = "Acerca el QR del comensal o el QR del consumo",
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

/**
 * **F52:** preview de la camara con ImageAnalysis que delega a
 * ML Kit. Usamos un Executor dedicado para el analyzer (no el main
 * thread, no el IO global).
 */
@Composable
private fun CameraPreview(
    context: Context,
    lifecycleOwner: LifecycleOwner,
    onQrDetectado: (String) -> Unit,
) {
    // Scanner de ML Kit (modelo bundled). Lo creamos una vez y lo
    // cerramos al DisposableEffect.onDispose para evitar leak.
    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        BarcodeScanning.getClient(options)
    }
    DisposableEffect(Unit) {
        onDispose { barcodeScanner.close() }
    }

    val previewView = remember { PreviewView(context) }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    // Se guarda la instancia para poder soltar la camara al salir de la pantalla.
    val cameraProvider = remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            // Sin esto la camara queda ligada y ENCENDIDA al salir del escaner:
            // antes solo se cerraban el scanner de ML Kit y el executor.
            try {
                cameraProvider.value?.unbindAll()
            } catch (e: Exception) {
                android.util.Log.w("QrScan", "No se pudo soltar la camara: ${e.message}")
            }
            cameraExecutor.shutdown()
        }
    }

    LaunchedEffect(previewView) {
        try {
            // `get()` bloquea: se resuelve fuera del hilo principal para no
            // congelar la UI (y arriesgar un ANR) al abrir el escaner.
            val provider = withContext(Dispatchers.IO) {
                ProcessCameraProvider.getInstance(context).get()
            }
            cameraProvider.value = provider
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(cameraExecutor, QrScanAnalyzer(barcodeScanner, onQrDetectado)) }

            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                analyzer,
            )
        } catch (e: Exception) {
            // Loggeamos pero no crasheamos. La UI mostrara un fondo
            // vacio, pero el resto de la app sigue funcionando.
            android.util.Log.e("QrScan", "Camera init failed: ${e.message}")
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * **F52:** rectangulo guia de enfoque. Lo dibujamos con un Box
 * vacio que tiene solo el border, superpuesto al preview.
 */
@Composable
private fun QrGuideFrame() {
    Surface(
        modifier = Modifier.size(240.dp),
        color = Color.Transparent,
        shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(3.dp, Color.White),
        content = {},
    )
}

/**
 * **F52:** UI cuando el usuario rechazo el permiso de camara.
 * Mostramos un mensaje y un boton para volver a pedirlo (Android
 * no permite re-preguntar si rechazo 2 veces; el operador tendra
 * que ir a Settings y otorgarlo manualmente).
 */
@Composable
private fun CameraPermissionDenied(onRequestAgain: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Sin permiso de camara",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "La app necesita acceso a la camara para escanear el QR del comensal.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequestAgain) {
            Text("Volver a pedir permiso")
        }
    }
}
