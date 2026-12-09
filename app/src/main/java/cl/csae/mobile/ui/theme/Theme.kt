package cl.csae.mobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// **Sprint Mobile 1 (2026-08-16):** paleta de colores Material 3.
// Sprint 2: leer el colorPrimario del casino desde el JWT/endpoint
// `/api/v1/casino` y setear `primary` por composable, igual que la web.
private val CsaePrimary = Color(0xFF1976D2)
private val CsaePrimaryDark = Color(0xFF0D47A1)
private val CsaeSecondary = Color(0xFF03A9F4)
private val CsaeTertiary = Color(0xFF4CAF50)
private val CsaeError = Color(0xFFD32F2F)
private val CsaeBackground = Color(0xFFF5F7FA)
private val CsaeSurface = Color(0xFFFFFFFF)
private val CsaeOnPrimary = Color(0xFFFFFFFF)
private val CsaeOnSurface = Color(0xFF1F2937)

private val LightColors = lightColorScheme(
    primary = CsaePrimary,
    onPrimary = CsaeOnPrimary,
    primaryContainer = CsaePrimaryDark,
    secondary = CsaeSecondary,
    tertiary = CsaeTertiary,
    error = CsaeError,
    background = CsaeBackground,
    surface = CsaeSurface,
    onBackground = CsaeOnSurface,
    onSurface = CsaeOnSurface,
)

private val DarkColors = darkColorScheme(
    primary = CsaeSecondary,
    onPrimary = CsaeOnPrimary,
    primaryContainer = CsaePrimary,
    secondary = CsaePrimary,
    tertiary = CsaeTertiary,
    error = CsaeError,
    background = Color(0xFF121212),
    surface = Color(0xFF1E1E1E),
    onBackground = Color.White,
    onSurface = Color.White,
)

@Composable
fun CsaeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = CsaeTypography,
        content = content
    )
}
