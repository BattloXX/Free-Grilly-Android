package org.battlo.freegrilly.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import org.battlo.freegrilly.data.AppTheme

// ---------------------------------------------------------------------------
// Custom semantic colors not covered by Material3 ColorScheme
// ---------------------------------------------------------------------------

@Immutable
data class GrillyColors(
    /** Ember orange — primary brand accent (#FF5F00). */
    val emberOrange: Color = EmberOrange,
    val onEmberOrange: Color = OnEmber,
    val accentText: Color = EmberOrange,
    /** Success / "in target range" state (#00E676). */
    val successGreen: Color = SuccessGreen,
    /** Alarm / danger state. */
    val criticalRed: Color = CriticalRed,
    /** Warning / approaching limit state (#FFB300). */
    val warningAmber: Color = WarningAmber,
    /** Probe slot with no active probe. */
    val probeInactive: Color = ProbeInactive,
    /** Neutral temperature readout foreground. */
    val tempDisplay: Color = TempDisplay,
)

val LocalGrillyColors = staticCompositionLocalOf { GrillyColors() }

// ---------------------------------------------------------------------------
// Material3 dark color scheme
// ---------------------------------------------------------------------------

internal val DarkColorScheme: ColorScheme = darkColorScheme(
    primary = Ember,
    onPrimary = OnEmber,
    primaryContainer = EmberContainer,
    onPrimaryContainer = OnEmberContainer,

    secondary = Secondary,
    onSecondary = OnSecondary,
    secondaryContainer = SecondaryContainer,
    onSecondaryContainer = OnSecondaryContainer,

    tertiary = Tertiary,
    onTertiary = OnTertiary,
    tertiaryContainer = TertiaryContainer,
    onTertiaryContainer = OnTertiaryContainer,

    error = CriticalRed,
    onError = OnCriticalRed,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,

    background = Background,
    onBackground = OnBackground,

    surface = Surface,
    onSurface = OnSurface,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = OnSurfaceVariant,

    outline = Outline,
    outlineVariant = OutlineVariant,

    inverseSurface = InverseSurface,
    inverseOnSurface = InverseOnSurface,
    inversePrimary = InversePrimary,

    surfaceTint = SurfaceTint,
    scrim = Scrim,

    surfaceContainer = SurfaceContainer,
    surfaceContainerHigh = SurfaceContainerHigh,
    surfaceContainerHighest = SurfaceContainerHighest,
    surfaceContainerLow = SurfaceContainerLow,
    surfaceContainerLowest = SurfaceContainerLowest,
)

internal val DarkGrillyColors = GrillyColors()

internal val LightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFFC94D00),
    onPrimary = OnEmber,
    primaryContainer = Color(0xFFFFDBCB),
    onPrimaryContainer = Color(0xFF3D1600),
    secondary = Color(0xFF835040),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBCB),
    onSecondaryContainer = Color(0xFF341106),
    tertiary = Color(0xFF6D5E28),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF6E3A7),
    onTertiaryContainer = Color(0xFF241A00),
    error = Color(0xFFB3261E),
    onError = Color.White,
    background = Color(0xFFFFFDFB),
    onBackground = Color(0xFF241A16),
    surface = Color(0xFFFFFDFB),
    onSurface = Color(0xFF241A16),
    surfaceVariant = Color(0xFFF5E1D8),
    onSurfaceVariant = Color(0xFF53433D),
    outline = Color(0xFF816B61),
    outlineVariant = Color(0xFFD8BEB3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF4ED),
    surfaceContainer = Color(0xFFF8EFE9),
    surfaceContainerHigh = Color(0xFFF2E9E4),
    surfaceContainerHighest = Color(0xFFEDE3DD),
)

internal val LightGrillyColors = GrillyColors(
    accentText = Color(0xFF9D3A00),
    successGreen = Color(0xFF176B39),
    criticalRed = LightColorScheme.error,
    warningAmber = Color(0xFF805800),
    probeInactive = Color(0xFF665F5B),
    tempDisplay = LightColorScheme.onSurface,
)

@Composable
fun FreeGrillyTheme(
    theme: AppTheme = AppTheme.DARK,
    content: @Composable () -> Unit,
) {
    val dark = when (theme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
            // Transparent status bar; let our background show through.
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(
        LocalGrillyColors provides if (dark) DarkGrillyColors else LightGrillyColors,
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkColorScheme else LightColorScheme,
            typography = GrillyTypography,
            shapes = GrillyShapes,
            content = { Surface(Modifier.fillMaxSize(), content = content) },
        )
    }
}

// ---------------------------------------------------------------------------
// Convenience extension on MaterialTheme
// ---------------------------------------------------------------------------

/** Shortcut to access [GrillyColors] from any composable inside [FreeGrillyTheme]. */
val MaterialTheme.grillyColors: GrillyColors
    @Composable
    get() = LocalGrillyColors.current
