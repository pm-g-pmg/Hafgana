package il.hafgana.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import il.hafgana.app.R
import il.hafgana.engine.Status

/** Text colour, tinted background, and the solid colour used for map pins, for one status. */
@Immutable data class Tone(val ink: Color, val tint: Color, val solid: Color, val onSolid: Color)

/** Colours that Material has no slot for. */
@Immutable
data class Palette(
    val dark: Boolean,
    val live: Tone, val upcoming: Tone, val unclear: Tone, val ended: Tone, val good: Tone,
    /** Brand panel: summary header and onboarding. */
    val hero: Color, val onHero: Color, val onHeroSoft: Color, val heroLine: Color, val signal: Color,
    val sea: Color, val land: Color, val shore: Color, val road: Color, val mapInk: Color, val waterInk: Color,
) {
    fun of(s: Status) = when (s) { Status.LIVE -> live; Status.UPCOMING -> upcoming; Status.UNKNOWN -> unclear; Status.ENDED, Status.CANCELLED -> ended }
}

private val White = Color.White
internal val LightPalette = Palette(
    dark = false,
    live = Tone(Color(0xFFAD0F3C), Color(0xFFFDE4E9), Color(0xFFC2154A), White),
    upcoming = Tone(Color(0xFF2E47AE), Color(0xFFE5E9FC), Color(0xFF3C57C4), White),
    unclear = Tone(Color(0xFF735000), Color(0xFFF9ECCB), Color(0xFF8A6100), White),
    ended = Tone(Color(0xFF52605F), Color(0xFFE6EBEA), Color(0xFF61706E), White),
    good = Tone(Color(0xFF0F6148), Color(0xFFDDF2E8), Color(0xFF14755A), White),
    hero = Color(0xFF0C3F46), onHero = Color(0xFFF6F1E7), onHeroSoft = Color(0xFFB5D3D1), heroLine = Color(0xFF1F5D64), signal = Color(0xFF7BE3CF),
    sea = Color(0xFFCFE4E6), land = Color(0xFFF6F5EF), shore = Color(0xFF9FC3C6), road = Color(0xFFDCDCD0), mapInk = Color(0xFF3B4A4B), waterInk = Color(0xFF47767B),
)
internal val DarkPalette = Palette(
    dark = true,
    live = Tone(Color(0xFFFFAFBC), Color(0xFF511626), Color(0xFFFF8FA3), Color(0xFF3A0212)),
    upcoming = Tone(Color(0xFFBAC6FF), Color(0xFF26315F), Color(0xFFA3B3FF), Color(0xFF0E1A4C)),
    unclear = Tone(Color(0xFFF0C878), Color(0xFF43330D), Color(0xFFE6BA62), Color(0xFF2B1E00)),
    ended = Tone(Color(0xFFB1BDBB), Color(0xFF29363A), Color(0xFF93A19F), Color(0xFF10191A)),
    good = Tone(Color(0xFF8FDDBB), Color(0xFF143E30), Color(0xFF79CDA8), Color(0xFF00291B)),
    hero = Color(0xFF12383E), onHero = Color(0xFFF1EFE8), onHeroSoft = Color(0xFFA5C6C4), heroLine = Color(0xFF24555B), signal = Color(0xFF7BE3CF),
    sea = Color(0xFF0B2328), land = Color(0xFF1A2729), shore = Color(0xFF2C5157), road = Color(0xFF314244), mapInk = Color(0xFFC6D2D0), waterInk = Color(0xFF7FAEB3),
)

internal val LightColors = lightColorScheme(
    primary = Color(0xFF0D5660), onPrimary = White, primaryContainer = Color(0xFFCDEBE7), onPrimaryContainer = Color(0xFF00363D),
    secondary = Color(0xFF44615F), onSecondary = White, secondaryContainer = Color(0xFFD5E8E5), onSecondaryContainer = Color(0xFF0B3135),
    tertiary = Color(0xFF735000), onTertiary = White, tertiaryContainer = Color(0xFFF9ECCB), onTertiaryContainer = Color(0xFF3F2B00),
    error = Color(0xFFAD0F3C), onError = White, errorContainer = Color(0xFFFDE4E9), onErrorContainer = Color(0xFF5C0A22),
    background = Color(0xFFF3F6F5), onBackground = Color(0xFF142022), surface = Color(0xFFF3F6F5), onSurface = Color(0xFF142022),
    surfaceVariant = Color(0xFFE0E8E6), onSurfaceVariant = Color(0xFF4B5A59), outline = Color(0xFF6E7E7D), outlineVariant = Color(0xFFD3DDDB),
    surfaceContainerLowest = White, surfaceContainerLow = Color(0xFFFBFDFC), surfaceContainer = Color(0xFFEBF0EF), surfaceContainerHigh = Color(0xFFE5EBEA), surfaceContainerHighest = Color(0xFFDFE6E5),
    inverseSurface = Color(0xFF283436), inverseOnSurface = Color(0xFFEBF1F0), inversePrimary = Color(0xFF7BE3CF),
)
internal val DarkColors = darkColorScheme(
    primary = Color(0xFF7FDDCC), onPrimary = Color(0xFF00382F), primaryContainer = Color(0xFF134B50), onPrimaryContainer = Color(0xFFC5EFE8),
    secondary = Color(0xFFADCBC7), onSecondary = Color(0xFF173534), secondaryContainer = Color(0xFF21474B), onSecondaryContainer = Color(0xFFCDE8E4),
    tertiary = Color(0xFFF0C878), onTertiary = Color(0xFF3F2B00), tertiaryContainer = Color(0xFF43330D), onTertiaryContainer = Color(0xFFF9E3B4),
    error = Color(0xFFFFAFBC), onError = Color(0xFF5C0A22), errorContainer = Color(0xFF511626), onErrorContainer = Color(0xFFFFDCE2),
    background = Color(0xFF0D1517), onBackground = Color(0xFFE2EAE9), surface = Color(0xFF0D1517), onSurface = Color(0xFFE2EAE9),
    surfaceVariant = Color(0xFF2A383A), onSurfaceVariant = Color(0xFFAFBDBB), outline = Color(0xFF82918F), outlineVariant = Color(0xFF2E3D3F),
    surfaceContainerLowest = Color(0xFF172224), surfaceContainerLow = Color(0xFF141E20), surfaceContainer = Color(0xFF131D1F), surfaceContainerHigh = Color(0xFF1E2A2D), surfaceContainerHighest = Color(0xFF283538),
    inverseSurface = Color(0xFFE2EAE9), inverseOnSurface = Color(0xFF1C2729), inversePrimary = Color(0xFF0D5660),
)

/** Rubik was drawn for Hebrew and Latin together, so both languages have the same weight and height. */
internal val Rubik = FontFamily(
    Font(R.font.rubik_regular, FontWeight.Normal), Font(R.font.rubik_medium, FontWeight.Medium),
    Font(R.font.rubik_semibold, FontWeight.SemiBold), Font(R.font.rubik_bold, FontWeight.Bold))

private fun style(size: Int, line: Int, w: FontWeight = FontWeight.Normal, track: Double = 0.0) =
    TextStyle(fontFamily = Rubik, fontSize = size.sp, lineHeight = line.sp, fontWeight = w, letterSpacing = track.sp)
private val Type = Typography(
    displayLarge = style(52, 58, FontWeight.Bold, -1.0), displayMedium = style(42, 48, FontWeight.Bold, -0.8), displaySmall = style(34, 40, FontWeight.Bold, -0.5),
    headlineLarge = style(30, 36, FontWeight.Bold, -0.4), headlineMedium = style(26, 32, FontWeight.Bold, -0.3), headlineSmall = style(22, 28, FontWeight.SemiBold, -0.2),
    titleLarge = style(20, 26, FontWeight.SemiBold, -0.1), titleMedium = style(17, 23, FontWeight.SemiBold), titleSmall = style(15, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 23), bodyMedium = style(14, 20), bodySmall = style(13, 18),
    labelLarge = style(14, 20, FontWeight.Medium), labelMedium = style(12, 16, FontWeight.Medium), labelSmall = style(11, 15, FontWeight.Medium),
)
private val Corners = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp))

val LocalPalette = staticCompositionLocalOf { LightPalette }
val LocalHe = staticCompositionLocalOf { false }
/** Text in the language the user chose. */
@Composable @ReadOnlyComposable fun t(en: String, he: String) = if (LocalHe.current) he else en

@Composable
fun HafganaTheme(hebrew: Boolean, dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(if (dark) DarkColors else LightColors, Corners, Type) {
        CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette, LocalHe provides hebrew,
            LocalLayoutDirection provides if (hebrew) LayoutDirection.Rtl else LayoutDirection.Ltr, content = content)
    }
}
