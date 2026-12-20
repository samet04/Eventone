package com.example.equalizer.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.example.equalizer.ui.GlassStyle
import com.example.equalizer.ui.LocalGlass

private val DarkScheme = darkColorScheme(
    primary = Amber,
    onPrimary = OnAmber,
    primaryContainer = AmberContainer,
    onPrimaryContainer = Amber,
    secondary = Amber,
    onSecondary = OnAmber,
    tertiary = Sky,
    onTertiary = OnSky,
    background = Ink,
    onBackground = Text,
    surface = Ink,
    onSurface = Text,
    surfaceVariant = PanelHigh,
    onSurfaceVariant = TextMuted,
    surfaceContainer = Panel,
    surfaceContainerHighest = PanelHigh,
    outline = TextMuted,
    outlineVariant = Line,
    error = Alert,
)

private val LightScheme = lightColorScheme(
    primary = AmberDeep,
    onPrimary = Paper,
    primaryContainer = AmberPale,
    onPrimaryContainer = OnAmberPale,
    secondary = AmberDeep,
    onSecondary = Paper,
    tertiary = SkyDeep,
    onTertiary = Paper,
    background = Paper,
    onBackground = InkText,
    surface = Paper,
    onSurface = InkText,
    surfaceVariant = PaperPanelHigh,
    onSurfaceVariant = InkMuted,
    surfaceContainer = PaperPanel,
    surfaceContainerHighest = PaperPanelHigh,
    outline = InkMuted,
    outlineVariant = LineLight,
    error = AlertDeep,
)

/** Material You needs Android 12; older versions keep the app's own palette. */
val supportsDynamicColor get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun EqualizerTheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    liquidGlass: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && supportsDynamicColor ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        darkTheme -> DarkScheme
        else -> LightScheme
    }
    val glass = remember(colorScheme, darkTheme, liquidGlass) {
        if (liquidGlass) GlassStyle(colorScheme, darkTheme) else null
    }
    MaterialTheme(
        // Lines and secondary text must stay readable over the changing colors behind the glass.
        colorScheme = if (glass == null) colorScheme else colorScheme.copy(
            primary = glass.accent,
            onPrimary = glass.onAccent,
            outlineVariant = colorScheme.onSurface.copy(alpha = 0.28f),
            onSurfaceVariant = colorScheme.onSurface.copy(alpha = 0.82f),
        ),
        typography = Typography,
    ) {
        CompositionLocalProvider(LocalGlass provides glass, content = content)
    }
}
