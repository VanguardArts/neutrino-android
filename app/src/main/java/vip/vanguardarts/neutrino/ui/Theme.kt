package vip.vanguardarts.neutrino.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/*
 * "Machined graphite", as on the desktop: a graphite base, thin lines, and one
 * violet accent kept for what matters. The values are the desktop theme's.
 */

private fun scheme(
    dark: Boolean,
    background: Long,
    foreground: Long,
    card: Long,
    raised: Long,
    primary: Long,
    onPrimary: Long,
    secondary: Long,
    mutedText: Long,
    error: Long,
    onError: Long,
    border: Long,
    strongBorder: Long,
) = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = Color(primary),
    onPrimary = Color(onPrimary),
    primaryContainer = Color(secondary),
    onPrimaryContainer = Color(primary),
    secondary = Color(primary),
    onSecondary = Color(onPrimary),
    secondaryContainer = Color(secondary),
    onSecondaryContainer = Color(primary),
    tertiary = Color(primary),
    onTertiary = Color(onPrimary),
    background = Color(background),
    onBackground = Color(foreground),
    surface = Color(background),
    onSurface = Color(foreground),
    surfaceVariant = Color(secondary),
    onSurfaceVariant = Color(mutedText),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color(background),
    surfaceContainerLow = Color(raised),
    surfaceContainer = Color(card),
    surfaceContainerHigh = Color(raised),
    surfaceContainerHighest = Color(secondary),
    inverseSurface = Color(foreground),
    inverseOnSurface = Color(background),
    inversePrimary = Color(if (dark) 0xFF6158BB else 0xFF9B98F3),
    error = Color(error),
    onError = Color(onError),
    outline = Color(strongBorder),
    outlineVariant = Color(border),
)

private val Light = scheme(
    dark = false,
    background = 0xFFF4F6F8, foreground = 0xFF16181C, card = 0xFFFAFBFC, raised = 0xFFFBFCFD,
    primary = 0xFF6158BB, onPrimary = 0xFFF9FAFB, secondary = 0xFFE8EAEC, mutedText = 0xFF575B61,
    error = 0xFFB7162D, onError = 0xFFF9FAFB, border = 0xFFD7D9DC, strongBorder = 0xFFBBBEC2,
)

private val Dark = scheme(
    dark = true,
    background = 0xFF121314, foreground = 0xFFEBEDEF, card = 0xFF17181B, raised = 0xFF1A1C1E,
    primary = 0xFF9B98F3, onPrimary = 0xFF101214, secondary = 0xFF212325, mutedText = 0xFFA1A5AA,
    error = 0xFFE85F61, onError = 0xFF0E1012, border = 0xFF2B2D2F, strongBorder = 0xFF404246,
)

/** Small capitals in a fixed width, for headings like those on an instrument. */
val Caption = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.08.em,
)

/** Times and counts, whose digits should not dance. */
val Digits = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)

@Composable
fun NeutrinoTheme(dark: Boolean, content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = base.copy(
            titleLarge = base.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
            headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(6.dp),
            medium = RoundedCornerShape(8.dp),
            large = RoundedCornerShape(12.dp),
            extraLarge = RoundedCornerShape(16.dp),
        ),
        content = content,
    )
}
