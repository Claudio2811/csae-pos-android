package cl.csae.mobile.ui.scan

import android.annotation.SuppressLint
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/**
 * **Sprint F52 (2026-08-17, QR scanning):** analyzer de CameraX
 * que delega a ML Kit Barcode Scanner. Cuando detecta un codigo,
 * toma el primero (el operador quiere escanear UN QR a la vez) y
 * llama al callback [onQrDetectado].
 *
 * **Por que InputImage.fromMediaImage:** ML Kit necesita el bitmap
 * rotado segun la orientacion del device. Con CameraX podemos usar
 * `imageProxy.image` (que es un `Image` de Camera2) y ML Kit lo
 * rota automaticamente via `setRotation()`.
 *
 * **Threading:** el analyzer corre en un thread de CameraX (no en
 * el main thread). ML Kit es sincrono pero rapido (~10ms por frame).
 * Cerramos el imageProxy en finally para evitar leak de buffers.
 */
class QrScanAnalyzer(
    private val barcodeScanner: BarcodeScanner,
    private val onQrDetectado: (String) -> Unit,
) : ImageAnalysis.Analyzer {

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        barcodeScanner.process(image)
            .addOnSuccessListener { barcodes ->
                // Tomamos el primer barcode detectado. El operador
                // deberia apuntar la camara a UN QR a la vez; si hay
                // varios, ML Kit devuelve todos, pero nos quedamos
                // con el primero.
                val first = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }
                if (first != null) {
                    onQrDetectado(first.rawValue!!)
                }
            }
            .addOnCompleteListener {
                // Siempre cerramos el imageProxy para no leakear buffers.
                imageProxy.close()
            }
    }
}
