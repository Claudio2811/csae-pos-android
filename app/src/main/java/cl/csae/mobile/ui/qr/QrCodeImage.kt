package cl.csae.mobile.ui.qr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cl.csae.mobile.data.qr.QrEncoder
import kotlin.math.floor
import kotlin.math.min

/**
 * **Port a csae-cloud (2026-10-22):** dibuja el QR de un texto.
 *
 * El QR del ticket lleva el payload `csae:consumir:<consumoId>`: es lo que
 * escanean despues para validar/cobrar el consumo.
 *
 * La matriz se calcula en [QrEncoder] (sin dependencias externas) y se pinta
 * con `Canvas`. Se incluye la zona de silencio (4 modulos) que exige el
 * estandar, si no los lectores fallan.
 *
 * @param texto payload a codificar.
 * @param tamano ancho del QR en dp (se dibuja cuadrado).
 * @param ecc nivel de correccion de error del simbolo.
 */
@Composable
fun QrCodeImage(
    texto: String,
    modifier: Modifier = Modifier,
    tamano: Dp = 220.dp,
    ecc: QrEncoder.Ecc = QrEncoder.Ecc.MEDIUM,
    foreground: Color = Color.Black,
    background: Color = Color.White,
) {
    // remember: la matriz solo se recalcula si cambian el texto o el nivel.
    val matrix = remember(texto, ecc) {
        runCatching { QrEncoder.encode(texto, ecc) }.getOrNull()
    }

    Box(
        modifier = modifier
            .size(tamano)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        if (matrix == null) return@Box
        Canvas(modifier = Modifier.size(tamano)) {
            val modulos = matrix.size
            val zonaSilencio = 4
            val total = modulos + zonaSilencio * 2
            val lado = floor(min(size.width, size.height) / total)
            if (lado < 1f) return@Canvas
            val offsetX = (size.width - lado * total) / 2f
            val offsetY = (size.height - lado * total) / 2f
            for (y in 0 until modulos) {
                for (x in 0 until modulos) {
                    if (matrix.isDark(x, y)) {
                        drawRect(
                            color = foreground,
                            topLeft = Offset(offsetX + (x + zonaSilencio) * lado, offsetY + (y + zonaSilencio) * lado),
                            size = Size(lado, lado),
                        )
                    }
                }
            }
        }
    }
}
