package com.lifemobilecenter.lifeplaylist.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lifemobilecenter.lifeplaylist.R
import com.lifemobilecenter.lifeplaylist.data.ThemeMode

val BrandRed = Color(0xFFE11D2E)
val BrandBlack = Color(0xFF0B0B0D)

private val Dark = darkColorScheme(
    primary = BrandRed, onPrimary = Color.White,
    primaryContainer = Color(0xFF3A1014), onPrimaryContainer = Color(0xFFFFDAD8),
    secondary = Color(0xFFFF7A80), onSecondary = Color(0xFF3B0508),
    secondaryContainer = Color(0xFF3A1014), onSecondaryContainer = Color(0xFFFFDAD8),
    background = BrandBlack, onBackground = Color(0xFFF7F6F7),
    surface = BrandBlack, onSurface = Color(0xFFF7F6F7),
    surfaceVariant = Color(0xFF242428), onSurfaceVariant = Color(0xFFB6B4BA),
    surfaceContainerLowest = Color(0xFF070708), surfaceContainerLow = Color(0xFF131316),
    surfaceContainer = Color(0xFF17171A), surfaceContainerHigh = Color(0xFF1F1F23), surfaceContainerHighest = Color(0xFF29292E),
    outline = Color(0xFF6B6970), outlineVariant = Color(0xFF303036),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private val Light = lightColorScheme(
    primary = Color(0xFFC91325), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3E2), onPrimaryContainer = Color(0xFF5E0710),
    secondary = Color(0xFFA91020), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE3E2), onSecondaryContainer = Color(0xFF5E0710),
    background = Color.White, onBackground = Color(0xFF141316),
    surface = Color.White, onSurface = Color(0xFF141316),
    surfaceVariant = Color(0xFFECEBEE), onSurfaceVariant = Color(0xFF57555C),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F6F8),
    surfaceContainer = Color(0xFFF3F2F4), surfaceContainerHigh = Color(0xFFEDECEF), surfaceContainerHighest = Color(0xFFE6E5E9),
    outline = Color(0xFF85838A), outlineVariant = Color(0xFFDAD8DE),
)

private val Poppins = FontFamily(
    Font(R.font.poppins_regular, FontWeight.Normal),
    Font(R.font.poppins_medium, FontWeight.Medium),
    Font(R.font.poppins_bold, FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontFamily = Poppins, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val Type = Typography(
    headlineMedium = style(26, 32, FontWeight.Bold),
    headlineSmall = style(22, 28, FontWeight.Bold),
    titleLarge = style(20, 26, FontWeight.Bold),
    titleMedium = style(16, 22, FontWeight.Medium),
    titleSmall = style(14, 20, FontWeight.Medium),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 21, FontWeight.Normal),
    bodySmall = style(12, 18, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.Medium),
    labelMedium = style(12, 16, FontWeight.Medium),
    labelSmall = style(11, 16, FontWeight.Medium),
)

private val Rounded = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

@Composable
fun LifePlaylistTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Rounded, content = content)
