package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val PulseDarkColorScheme = darkColorScheme(
    primary = PulseMint,
    onPrimary = Color(0xFF002018),
    primaryContainer = PulseMintContainerDark,
    onPrimaryContainer = PulseMintOnContainerDark,
    secondary = SignalIndigo,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = SignalIndigoContainerDark,
    onSecondaryContainer = SignalIndigoOnContainerDark,
    tertiary = PulseCoral,
    onTertiary = Color(0xFF3B0014),
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianSurfaceVariant,
    outline = ObsidianOutline,
    error = ErrorRed,
    onError = Color(0xFF38000F),
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFFD9DF)
)

private val PulseLightColorScheme = lightColorScheme(
    primary = MintPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = MintContainerLight,
    onPrimaryContainer = MintOnContainerLight,
    secondary = IndigoSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainerLight,
    onSecondaryContainer = IndigoOnContainerLight,
    tertiary = PulseCoral,
    onTertiary = Color.White,
    background = CrispBg,
    onBackground = TextPrimaryLight,
    surface = CrispSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = CrispSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLow = CrispSurface,
    surfaceContainer = Color(0xFFF0F4FA),
    surfaceContainerHigh = CrispSurfaceVariant,
    outline = CrispOutline,
    error = Color(0xFFBA1A3A),
    onError = Color.White
)

val PulseShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun PulseChatTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> PulseDarkColorScheme
        else -> PulseLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PulseTypography,
        shapes = PulseShapes,
        content = content
    )
}
