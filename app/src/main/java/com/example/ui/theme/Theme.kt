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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.domain.model.ThemeMode

@Immutable
data class FusionSemanticColors(
    val accountA: Color,
    val accountAContainer: Color,
    val accountB: Color,
    val accountBContainer: Color,
    val ratingAgain: Color,
    val ratingHard: Color,
    val ratingGood: Color,
    val ratingEasy: Color
)

val LocalFusionColors = staticCompositionLocalOf {
    FusionSemanticColors(
        accountA = AccountAColorLight,
        accountAContainer = AccountAContainerLight,
        accountB = AccountBColorLight,
        accountBContainer = AccountBContainerLight,
        ratingAgain = RatingAgainColor,
        ratingHard = RatingHardColor,
        ratingGood = RatingGoodColor,
        ratingEasy = RatingEasyColor
    )
}

private val LightColorScheme = lightColorScheme(
    primary = CobaltPrimaryLight,
    onPrimary = CobaltOnPrimaryLight,
    primaryContainer = CobaltContainerLight,
    onPrimaryContainer = CobaltOnContainerLight,
    secondary = AmberSecondaryLight,
    onSecondary = AmberOnSecondaryLight,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = AmberOnContainerLight,
    tertiary = TealTertiaryLight,
    onTertiary = TealOnTertiaryLight,
    tertiaryContainer = TealContainerLight,
    onTertiaryContainer = TealOnContainerLight,
    background = PaperBackgroundLight,
    onBackground = SlateInkLight,
    surface = PaperSurfaceLight,
    onSurface = SlateInkLight,
    surfaceVariant = PaperSurfaceVariantLight,
    onSurfaceVariant = SlateMutedLight,
    outline = OutlineLight
)

private val DarkColorScheme = darkColorScheme(
    primary = CobaltPrimaryDark,
    onPrimary = CobaltOnPrimaryDark,
    primaryContainer = CobaltContainerDark,
    onPrimaryContainer = CobaltOnContainerDark,
    secondary = AmberSecondaryDark,
    onSecondary = AmberOnSecondaryDark,
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = AmberOnContainerDark,
    tertiary = TealTertiaryDark,
    onTertiary = TealOnTertiaryDark,
    tertiaryContainer = TealContainerDark,
    onTertiaryContainer = TealOnContainerDark,
    background = ObsidianBackgroundDark,
    onBackground = ChalkInkDark,
    surface = ObsidianSurfaceDark,
    onSurface = ChalkInkDark,
    surfaceVariant = ObsidianSurfaceVariantDark,
    onSurfaceVariant = ChalkMutedDark,
    outline = OutlineDark
)

private val AnkiFusionShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun AnkiFusionTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val fusionColors = if (darkTheme) {
        FusionSemanticColors(
            accountA = AccountAColorDark,
            accountAContainer = AccountAContainerDark,
            accountB = AccountBColorDark,
            accountBContainer = AccountBContainerDark,
            ratingAgain = RatingAgainColor,
            ratingHard = RatingHardColor,
            ratingGood = RatingGoodColor,
            ratingEasy = RatingEasyColor
        )
    } else {
        FusionSemanticColors(
            accountA = AccountAColorLight,
            accountAContainer = AccountAContainerLight,
            accountB = AccountBColorLight,
            accountBContainer = AccountBContainerLight,
            ratingAgain = RatingAgainColor,
            ratingHard = RatingHardColor,
            ratingGood = RatingGoodColor,
            ratingEasy = RatingEasyColor
        )
    }

    CompositionLocalProvider(LocalFusionColors provides fusionColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AnkiFusionTypography,
            shapes = AnkiFusionShapes,
            content = content
        )
    }
}
