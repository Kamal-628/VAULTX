package com.vaultx.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.vaultx.app.data.ThemeMode

@Immutable
data class VaultXPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val card: Color,
    val cardElevated: Color,
    val searchField: Color,
    val segmentTrack: Color,
    val segmentThumb: Color,
    val outlineSubtle: Color,
    val separator: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val textTertiary: Color,
    val accentViolet: Color,
    val accentVioletSolid: Color,
    val accentVioletSoft: Color,
    val glassFillTop: Color,
    val glassFillBottom: Color,
    val glassBorderTop: Color,
    val glassBorderMid: Color,
    val glassBorderBottom: Color,
    val auraPrimary: Color,
    val auraSecondary: Color,
    val accentBlue: Color,
    val accentMint: Color,
    val accentAmber: Color,
    val accentIndigo: Color,
    val accentTeal: Color,
    val accentYellow: Color,
    val dangerRed: Color,
    val bottomBar: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    val heroBorder: Color,
    val heroText: Color,
    val heroSubtext: Color,
    val scrim: Color
)

private val DarkPalette = VaultXPalette(
    isDark = true,
    background = Color(0xFF000000),
    surface = Color(0xFF0E0D16),
    card = Color(0xCC141320),
    cardElevated = Color(0xFF1D1B2C),
    searchField = Color(0xC2171525),
    segmentTrack = Color(0xC7151322),
    segmentThumb = Color(0xFF2E2945),
    outlineSubtle = Color(0xFF2D2A40),
    separator = Color(0xFF29263B),
    textPrimary = Color(0xFFFFFFFF),
    textMuted = Color(0xFFB2B0C9),
    textTertiary = Color(0xFF9693AD),
    accentViolet = Color(0xFF9D7BFF),
    accentVioletSolid = Color(0xFF7C3AED),
    accentVioletSoft = Color(0xFFC4B5FD),
    glassFillTop = Color(0xD61D1A2E),
    glassFillBottom = Color(0xC40E0D18),
    glassBorderTop = Color(0x4DFFFFFF),
    glassBorderMid = Color(0x38A855F7),
    glassBorderBottom = Color(0x1CFFFFFF),
    auraPrimary = Color(0x337C3AED),
    auraSecondary = Color(0x242563EB),
    accentBlue = Color(0xFF60A5FA),
    accentMint = Color(0xFF34D399),
    accentAmber = Color(0xFFFBBF24),
    accentIndigo = Color(0xFF818CF8),
    accentTeal = Color(0xFF22D3EE),
    accentYellow = Color(0xFFFACC15),
    dangerRed = Color(0xFFF87171),
    bottomBar = Color(0xE608070E),
    heroStart = Color(0xFF251A42),
    heroMid = Color(0xFF161326),
    heroEnd = Color(0xFF0E0C18),
    heroBorder = Color(0x3DC4B5FD),
    heroText = Color(0xFFFFFFFF),
    heroSubtext = Color(0xFFC8C3E6),
    scrim = Color(0xCC000000)
)

private val LightPalette = VaultXPalette(
    isDark = false,
    background = Color(0xFFF3F2FA),
    surface = Color(0xFFFFFFFF),
    card = Color(0xE6FFFFFF),
    cardElevated = Color(0xFFE7E4F4),
    searchField = Color(0xE0E8E5F5),
    segmentTrack = Color(0xFFE6E3F2),
    segmentThumb = Color(0xFFFFFFFF),
    outlineSubtle = Color(0xFFDCD8EB),
    separator = Color(0xFFCFCBE0),
    textPrimary = Color(0xFF110E1E),
    textMuted = Color(0xFF57536E),
    textTertiary = Color(0xFF5E5A75),
    accentViolet = Color(0xFF6D28D9),
    accentVioletSolid = Color(0xFF6D28D9),
    accentVioletSoft = Color(0xFF6D28D9),
    glassFillTop = Color(0xF0FFFFFF),
    glassFillBottom = Color(0xD8F8F7FC),
    glassBorderTop = Color(0xFFFFFFFF),
    glassBorderMid = Color(0x286D28D9),
    glassBorderBottom = Color(0x18110E1E),
    auraPrimary = Color(0x1E8B5CF6),
    auraSecondary = Color(0x163B82F6),
    accentBlue = Color(0xFF2563EB),
    accentMint = Color(0xFF047857),
    accentAmber = Color(0xFF9A4606),
    accentIndigo = Color(0xFF4F46E5),
    accentTeal = Color(0xFF0891B2),
    accentYellow = Color(0xFFCA8A04),
    dangerRed = Color(0xFFDC2626),
    bottomBar = Color(0xF0F6F5FC),
    heroStart = Color(0xFF241744),
    heroMid = Color(0xFF18122E),
    heroEnd = Color(0xFF100C20),
    heroBorder = Color(0x22FFFFFF),
    heroText = Color(0xFFFFFFFF),
    heroSubtext = Color(0xFFD2CDEC),
    scrim = Color(0x99080610)
)

val LocalVaultXPalette = staticCompositionLocalOf { LightPalette }

val VXColors: VaultXPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalVaultXPalette.current

// Semantic aliases so all existing screens adopt the exact Apple-Passwords / Vaultly palette automatically.
val Ink: Color @Composable @ReadOnlyComposable get() = VXColors.background
val SurfaceDark: Color @Composable @ReadOnlyComposable get() = VXColors.surface
val CardDark: Color @Composable @ReadOnlyComposable get() = VXColors.card
val CardElevated: Color @Composable @ReadOnlyComposable get() = VXColors.cardElevated
val OutlineSubtle: Color @Composable @ReadOnlyComposable get() = VXColors.outlineSubtle
val TextPrimary: Color @Composable @ReadOnlyComposable get() = VXColors.textPrimary
val TextMuted: Color @Composable @ReadOnlyComposable get() = VXColors.textMuted
val AccentBlue: Color @Composable @ReadOnlyComposable get() = VXColors.accentBlue
val AccentMint: Color @Composable @ReadOnlyComposable get() = VXColors.accentMint
val AccentAmber: Color @Composable @ReadOnlyComposable get() = VXColors.accentAmber
val DangerRed: Color @Composable @ReadOnlyComposable get() = VXColors.dangerRed

private val VaultXDarkScheme = darkColorScheme(
    primary = DarkPalette.accentVioletSolid,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2B1C54),
    onPrimaryContainer = Color(0xFFE9D5FF),
    secondary = DarkPalette.accentMint,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF133822),
    onSecondaryContainer = Color(0xFFB7F7C8),
    background = DarkPalette.background,
    onBackground = DarkPalette.textPrimary,
    surface = DarkPalette.surface,
    onSurface = DarkPalette.textPrimary,
    surfaceVariant = DarkPalette.cardElevated,
    onSurfaceVariant = DarkPalette.textMuted,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = DarkPalette.surface,
    surfaceContainer = DarkPalette.surface,
    surfaceContainerHigh = DarkPalette.cardElevated,
    surfaceContainerHighest = Color(0xFF3A3A3C),
    outline = DarkPalette.separator,
    outlineVariant = DarkPalette.outlineSubtle,
    error = DarkPalette.dangerRed,
    onError = Color.White,
    errorContainer = Color(0xFF4B1A18),
    onErrorContainer = Color(0xFFFFD6D3)
)

private val VaultXLightScheme = lightColorScheme(
    primary = LightPalette.accentVioletSolid,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE9FE),
    onPrimaryContainer = Color(0xFF4C1D95),
    secondary = LightPalette.accentMint,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F7E1),
    onSecondaryContainer = Color(0xFF0D4D1F),
    background = LightPalette.background,
    onBackground = LightPalette.textPrimary,
    surface = LightPalette.surface,
    onSurface = LightPalette.textPrimary,
    surfaceVariant = LightPalette.cardElevated,
    onSurfaceVariant = LightPalette.textMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = LightPalette.card,
    surfaceContainerHigh = LightPalette.cardElevated,
    surfaceContainerHighest = Color(0xFFDCDCE2),
    outline = LightPalette.separator,
    outlineVariant = LightPalette.outlineSubtle,
    error = LightPalette.dangerRed,
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E3),
    onErrorContainer = Color(0xFF7D1610)
)

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

private val VaultXTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.7).sp
    ),
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun VaultXTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (isDark) DarkPalette else LightPalette
    val scheme = if (isDark) VaultXDarkScheme else VaultXLightScheme

    CompositionLocalProvider(LocalVaultXPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = VaultXTypography,
            content = content
        )
    }
}
