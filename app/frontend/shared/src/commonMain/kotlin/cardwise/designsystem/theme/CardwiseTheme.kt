package cardwise.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private val LocalColors = staticCompositionLocalOf { GlacierColors }
private val LocalTypography = staticCompositionLocalOf { DefaultTypography }
private val LocalShapes = staticCompositionLocalOf { CardwiseShapes() }

/**
 * Entry point of the Cardwise design system.
 * Our components read from [CardwiseTheme]. MaterialTheme is only set so that
 * Material components (e.g. ModalBottomSheet) match our colors.
 *
 * @param theme the color theme the user picked; Glacier is the default.
 */
@Composable
fun CardwiseTheme(
    theme: CardwiseColorTheme = CardwiseColorTheme.Glacier,
    content: @Composable () -> Unit,
) {
    val colors = theme.colors
    CompositionLocalProvider(
        LocalColors provides colors,
        LocalTypography provides DefaultTypography,
        LocalShapes provides CardwiseShapes(),
    ) {
        MaterialTheme(
            colorScheme = colors.toMaterialColorScheme(),
            content = content,
        )
    }
}

private fun CardwiseColors.toMaterialColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = blue,
        onPrimary = surface,
        primaryContainer = blueSoft,
        onPrimaryContainer = blue,
        background = screen,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surface2,
        onSurfaceVariant = muted,
        outline = line,
        outlineVariant = line,
        error = danger,
    )
}

object CardwiseTheme {
    val colors: CardwiseColors
        @Composable @ReadOnlyComposable get() = LocalColors.current
    val typography: CardwiseTypography
        @Composable @ReadOnlyComposable get() = LocalTypography.current
    val shapes: CardwiseShapes
        @Composable @ReadOnlyComposable get() = LocalShapes.current
}
