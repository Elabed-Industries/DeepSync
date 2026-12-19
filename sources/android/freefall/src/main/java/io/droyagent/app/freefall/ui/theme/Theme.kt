package io.droyagent.app.freefall.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.droyagent.app.freefall.R

val PlusJakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
)

@Immutable
data class FreefallColors(
    val canopy: Color,
    val canopyHi: Color,
    val canopyDeep: Color,
    val canopySoft: Color,
    val sky: Color,
    val hold: Color,
    val holdDeep: Color,
    val cutaway: Color,
    val landed: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val surface: Color,
    val surfaceSunken: Color,
    val stratos: Color,
    val altitudeTop: Color,
    val altitudeMid1: Color,
    val altitudeMid2: Color,
    val altitudeBottom: Color,
)

private val LightFreefallColors = FreefallColors(
    canopy = Color(0xFFFF6233),
    canopyHi = Color(0xFFFF8F61),
    canopyDeep = Color(0xFFE34A1C),
    canopySoft = Color(0x1FFF6233),
    sky = Color(0xFF5E9BFF),
    hold = Color(0xFFF2A600),
    holdDeep = Color(0xFFD48A00),
    cutaway = Color(0xFFE3365A),
    landed = Color(0xFF1FA971),
    ink = Color(0xFF15171C),
    ink2 = Color(0xFF5A606C),
    ink3 = Color(0xFF8C919C),
    hairline = Color(0x1A15171C),
    hairlineStrong = Color(0x2915171C),
    surface = Color(0xFFFFFFFF),
    surfaceSunken = Color(0xFFF2F3F5),
    stratos = Color(0xFF0E1222),
    altitudeTop = Color(0xFF8DB3EC),
    altitudeMid1 = Color(0xFFC9D3EA),
    altitudeMid2 = Color(0xFFF6C9A8),
    altitudeBottom = Color(0xFFF4A27C),
)

private val DarkFreefallColors = FreefallColors(
    canopy = Color(0xFFFF7246),
    canopyHi = Color(0xFFFF9C73),
    canopyDeep = Color(0xFFF0582B),
    canopySoft = Color(0x29FF7246),
    sky = Color(0xFF7EAFFF),
    hold = Color(0xFFFFBB2E),
    holdDeep = Color(0xFFE8A010),
    cutaway = Color(0xFFFF5577),
    landed = Color(0xFF38C98B),
    ink = Color(0xFFF3F4F7),
    ink2 = Color(0xFFA4A9B5),
    ink3 = Color(0xFF6D7380),
    hairline = Color(0x17FFFFFF),
    hairlineStrong = Color(0x29FFFFFF),
    surface = Color(0xFF1D1F26),
    surfaceSunken = Color(0xFF15171C),
    stratos = Color(0xFF0E1222),
    altitudeTop = Color(0xFF233050),
    altitudeMid1 = Color(0xFF2D2C45),
    altitudeMid2 = Color(0xFF4B3038),
    altitudeBottom = Color(0xFF5A332A),
)

private val LightColorScheme: ColorScheme = lightColorScheme(
    primary = LightFreefallColors.canopy,
    onPrimary = Color.White,
    primaryContainer = LightFreefallColors.canopySoft,
    onPrimaryContainer = LightFreefallColors.canopyDeep,
    secondary = LightFreefallColors.sky,
    onSecondary = Color.White,
    tertiary = LightFreefallColors.landed,
    background = Color(0xFFF7F8FA),
    onBackground = LightFreefallColors.ink,
    surface = LightFreefallColors.surface,
    onSurface = LightFreefallColors.ink,
    surfaceVariant = LightFreefallColors.surfaceSunken,
    onSurfaceVariant = LightFreefallColors.ink2,
    outline = LightFreefallColors.hairlineStrong,
    outlineVariant = LightFreefallColors.hairline,
    error = LightFreefallColors.cutaway,
    onError = Color.White,
)

private val DarkColorScheme: ColorScheme = darkColorScheme(
    primary = DarkFreefallColors.canopy,
    onPrimary = Color.White,
    primaryContainer = DarkFreefallColors.canopySoft,
    onPrimaryContainer = DarkFreefallColors.canopyHi,
    secondary = DarkFreefallColors.sky,
    onSecondary = Color(0xFF0E1222),
    tertiary = DarkFreefallColors.landed,
    background = Color(0xFF111318),
    onBackground = DarkFreefallColors.ink,
    surface = DarkFreefallColors.surface,
    onSurface = DarkFreefallColors.ink,
    surfaceVariant = DarkFreefallColors.surfaceSunken,
    onSurfaceVariant = DarkFreefallColors.ink2,
    outline = DarkFreefallColors.hairlineStrong,
    outlineVariant = DarkFreefallColors.hairline,
    error = DarkFreefallColors.cutaway,
    onError = Color.White,
)

val FreefallTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSans,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMono,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val FreefallShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

val LocalFreefallColors = staticCompositionLocalOf { LightFreefallColors }

object FreefallThemeTokens {
    val colors: FreefallColors
        @Composable get() = LocalFreefallColors.current
}

@Composable
fun FreefallTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkFreefallColors else LightFreefallColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalFreefallColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FreefallTypography,
            shapes = FreefallShapes,
            content = content,
        )
    }
}
