package app.namiar.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// palette "Lagoon & Ember"
//  - Lagoon (deep teal) = brand, navigation, the sharing-on state
//  - Ember (coral) = accent and warnings
//  - backgrounds: cool white (light) and green-tinted graphite (dark)
object NamiarColors {
    val Deep = Color(0xFF042F32) // header gradient start
    val Brand = Color(0xFF0B7A75) // primary brand teal
    val Mint = Color(0xFF4FD1C5) // brand color in the dark theme
    val Ember = Color(0xFFFF6B4A) // accent
    val Live = Color(0xFF22C55E) // fresh / online dot
    val Late = Color(0xFFF5B301) // heartbeats missing
    val Idle = Color(0xFF9AA9A7) // stale / offline dot

    // colors assigned to people deterministically from the user id; all readable with white text
    val memberHex = listOf(
        "#0B7A75", "#FF6B4A", "#6C5CE7", "#D98E04", "#2D9CDB", "#D6336C", "#2F9E44", "#8D6E63",
    )
}

// stable color per user (same on the map marker and in the list)
fun memberColorHex(userId: String): String =
    NamiarColors.memberHex[(userId.hashCode() and Int.MAX_VALUE) % NamiarColors.memberHex.size]

fun memberColor(userId: String): Color = Color(android.graphics.Color.parseColor(memberColorHex(userId)))

// light and dark color schemes
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B7A75),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEFEA),
    onPrimaryContainer = Color(0xFF00302D),
    secondary = Color(0xFFFF6B4A),
    onSecondary = Color.White,
    background = Color(0xFFF4F7F6),
    onBackground = Color(0xFF10201F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF10201F),
    surfaceVariant = Color(0xFFE6EEEC),
    onSurfaceVariant = Color(0xFF4A5E5C),
    outline = Color(0xFFC5D3D0),
    error = Color(0xFFD93F3F),
    onError = Color.White,
    errorContainer = Color(0xFFFFE1DE),
    onErrorContainer = Color(0xFF5C0F0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FD1C5),
    onPrimary = Color(0xFF00322F),
    primaryContainer = Color(0xFF0E4C48),
    onPrimaryContainer = Color(0xFFBFF3EC),
    secondary = Color(0xFFFF8A6E),
    onSecondary = Color(0xFF3A0E05),
    background = Color(0xFF0A1415),
    onBackground = Color(0xFFE4F0EE),
    surface = Color(0xFF112022),
    onSurface = Color(0xFFE4F0EE),
    surfaceVariant = Color(0xFF1B3033),
    onSurfaceVariant = Color(0xFF9DB5B2),
    outline = Color(0xFF2C4548),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3A0A07),
    errorContainer = Color(0xFF5C1F1B),
    onErrorContainer = Color(0xFFFFDAD6),
)

// bold headings, compact body text
private val NamiarTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 36.sp, letterSpacing = (-0.8).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.3.sp),
)

// generously rounded corners
private val NamiarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

// app theme, follows the system light/dark setting
@Composable
fun NamiarTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = NamiarTypography,
        shapes = NamiarShapes,
        content = content,
    )
}
