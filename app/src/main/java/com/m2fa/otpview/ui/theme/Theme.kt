package com.m2fa.otpview.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.m2fa.otpview.data.ThemeMode

object OtpColors {
    val MintPrimary = Color(0xFF14D6A1)
    val MintPrimaryDark = Color(0xFF0EA67C)
    val MintOnPrimary = Color(0xFF04231A)
    val MintGlow = Color(0x3314D6A1)

    val DarkBg = Color(0xFF0D100F)
    val DarkSurface = Color(0xFF151918)
    val DarkCard = Color(0xFF1A1F1D)
    val DarkCardElevated = Color(0xFF222826)
    val DarkBorder = Color(0xFF29312E)
    val DarkTextPrimary = Color(0xFFF2F5F4)
    val DarkTextSecondary = Color(0xFF98A29F)
    val DarkTextMuted = Color(0xFF66706D)

    val LightBg = Color(0xFFF5F7F6)
    val LightSurface = Color(0xFFFFFFFF)
    val LightCard = Color(0xFFFFFFFF)
    val LightCardElevated = Color(0xFFEEF2F0)
    val LightBorder = Color(0xFFD9E1DE)
    val LightTextPrimary = Color(0xFF101513)
    val LightTextSecondary = Color(0xFF5A6562)
    val LightTextMuted = Color(0xFF8C9794)

    val DangerRed = Color(0xFFF0544F)
    val DangerContainerDark = Color(0xFF331918)
    val WarningAmber = Color(0xFFF2B63D)
    val WarningBgDark = Color(0xFF332810)
    val WarningBgLight = Color(0xFFFFF4DC)
    val WarningTextLight = Color(0xFF8A5D00)
    val BadgeNewBg = Color(0xFF154233)
    val BadgeNewText = Color(0xFF3BE3B1)
}

private val DarkScheme = darkColorScheme(
    primary = OtpColors.MintPrimary,
    onPrimary = OtpColors.MintOnPrimary,
    primaryContainer = Color(0xFF0F3D30),
    onPrimaryContainer = Color(0xFFA7F7DE),
    secondary = OtpColors.MintPrimary,
    onSecondary = OtpColors.MintOnPrimary,
    background = OtpColors.DarkBg,
    onBackground = OtpColors.DarkTextPrimary,
    surface = OtpColors.DarkSurface,
    onSurface = OtpColors.DarkTextPrimary,
    surfaceVariant = OtpColors.DarkCard,
    onSurfaceVariant = OtpColors.DarkTextSecondary,
    outline = OtpColors.DarkBorder,
    error = OtpColors.DangerRed,
    onError = Color.White,
    errorContainer = OtpColors.DangerContainerDark,
    onErrorContainer = Color(0xFFFFB4AB)
)

private val LightScheme = lightColorScheme(
    primary = OtpColors.MintPrimaryDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F7EB),
    onPrimaryContainer = Color(0xFF042B20),
    secondary = OtpColors.MintPrimaryDark,
    onSecondary = Color.White,
    background = OtpColors.LightBg,
    onBackground = OtpColors.LightTextPrimary,
    surface = OtpColors.LightSurface,
    onSurface = OtpColors.LightTextPrimary,
    surfaceVariant = OtpColors.LightCardElevated,
    onSurfaceVariant = OtpColors.LightTextSecondary,
    outline = OtpColors.LightBorder,
    error = OtpColors.DangerRed,
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

val OtpTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 1.5.sp
    )
)

@Composable
fun OtpViewTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (useDark) DarkScheme else LightScheme,
        typography = OtpTypography,
        content = content
    )
}
