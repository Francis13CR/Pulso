package cr.pulso.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// High-contrast palette tuned for outdoor/sunlight readability.
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B4FC0),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001A41),
    secondary = Color(0xFF00687A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB8ECF7),
    onSecondaryContainer = Color(0xFF001F27),
    tertiary = Color(0xFF006E25),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC4F5CC),
    onTertiaryContainer = Color(0xFF00210A),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF101418),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101418),
    surfaceVariant = Color(0xFFE3E7EF),
    onSurfaceVariant = Color(0xFF3E444B),
    surfaceTint = Color(0xFF0B4FC0),
    inverseSurface = Color(0xFF2D3136),
    inverseOnSurface = Color(0xFFEFF0F7),
    inversePrimary = Color(0xFFADC6FF),
    outline = Color(0xFF6D737A),
    outlineVariant = Color(0xFFBDC3CC),
    scrim = Color(0xFF000000),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB3C8FF),
    onPrimary = Color(0xFF002E69),
    primaryContainer = Color(0xFF0E4399),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF9DD5E3),
    onSecondary = Color(0xFF00363F),
    secondaryContainer = Color(0xFF004E5B),
    onSecondaryContainer = Color(0xFFB8ECF7),
    tertiary = Color(0xFF8DD99C),
    onTertiary = Color(0xFF003912),
    tertiaryContainer = Color(0xFF00521E),
    onTertiaryContainer = Color(0xFFC4F5CC),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0C1015),
    onBackground = Color(0xFFEEF0F5),
    surface = Color(0xFF11151B),
    onSurface = Color(0xFFEEF0F5),
    surfaceVariant = Color(0xFF242A32),
    onSurfaceVariant = Color(0xFFC2C8D1),
    surfaceTint = Color(0xFFB3C8FF),
    inverseSurface = Color(0xFFE2E4EB),
    inverseOnSurface = Color(0xFF2A2E35),
    inversePrimary = Color(0xFF0B4FC0),
    outline = Color(0xFF8C929C),
    outlineVariant = Color(0xFF434A53),
    scrim = Color(0xFF000000),
)

/**
 * Large, bold numeric styles for the live workout screen and other big readouts.
 * Font features are tabular so digits don't jitter as values change.
 */
val PulsoNumberHuge: TextStyle = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 96.sp,
    lineHeight = 104.sp,
    fontFeatureSettings = "tnum",
)

val PulsoNumberLarge: TextStyle = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 56.sp,
    lineHeight = 62.sp,
    fontFeatureSettings = "tnum",
)

val PulsoNumberMedium: TextStyle = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 32.sp,
    lineHeight = 38.sp,
    fontFeatureSettings = "tnum",
)

private val PulsoTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 76.sp,
        lineHeight = 84.sp,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 54.sp,
        lineHeight = 62.sp,
        fontFeatureSettings = "tnum",
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 48.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 18.sp,
        lineHeight = 26.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun PulsoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PulsoTypography,
        content = content,
    )
}
