package com.alicia.cloudstorage.phone.ui

import androidx.compose.foundation.Indication
import androidx.compose.foundation.IndicationInstance
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object AliciaDesign {
    val Background = Color(0xFFF4F6FC)
    val Surface = Color.White
    val Ink = Color(0xFF141A2B)
    val Muted = Color(0xFF546278)
    val Line = Color(0xFFE8EDF6)
    val FormOutline = Color(0xFFDFE7F4)
    val FormHint = Color(0xFF687793)
    val DisabledInk = Color(0xFF8290A5)
    val Brand = Color(0xFF185BD3)
    val Action = Color(0xFF076BF1)
    val Selected = Color(0xFFEDF4FF)
    val Neutral = Color(0xFFEDF0F7)
    val OutlinedSelection = Color(0xFFE7F0FF)
    val OutlinedSelectionLine = Color(0xFFD7E5FF)
    val Error = Color(0xFFB04449)
    val InactiveProgress = Color(0xFF8797B1)
    val CapacityStart = Color(0xFF0B5CD5)
    val CapacityMiddle = Color(0xFF294CCC)
    val CapacityEnd = Color(0xFF623BD0)
    val CapacityFill = Color(0xFF87F3ED)
}

internal val ScreenBackground = AliciaDesign.Background
internal val PanelWhite = AliciaDesign.Surface
internal val PrimaryBlue = AliciaDesign.Action
internal val PrimaryBlueDeep = AliciaDesign.Brand
internal val Ink = AliciaDesign.Ink
internal val Muted = AliciaDesign.Muted
internal val SoftLine = AliciaDesign.Line
internal val SoftBlue = AliciaDesign.Selected
internal val Danger = AliciaDesign.Error

private val LightColors = lightColorScheme(
    primary = AliciaDesign.Brand,
    onPrimary = Color.White,
    primaryContainer = AliciaDesign.Selected,
    onPrimaryContainer = AliciaDesign.Brand,
    secondary = AliciaDesign.Muted,
    onSecondary = Color.White,
    tertiary = Color(0xFFFF8B5B),
    onTertiary = Color.White,
    background = AliciaDesign.Background,
    onBackground = AliciaDesign.Ink,
    surface = AliciaDesign.Surface,
    onSurface = AliciaDesign.Ink,
    surfaceVariant = AliciaDesign.Neutral,
    onSurfaceVariant = AliciaDesign.Muted,
    outline = AliciaDesign.Line,
    error = AliciaDesign.Error,
)

private val AliciaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
)

private val AliciaTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

private object StaticIndication : Indication {
    private object Instance : IndicationInstance {
        override fun ContentDrawScope.drawIndication() {
            drawContent()
        }
    }

    @Composable
    override fun rememberUpdatedInstance(interactionSource: InteractionSource): IndicationInstance =
        remember { Instance }
}

@Composable
fun AliciaCloudTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = AliciaTypography,
        shapes = AliciaShapes,
    ) {
        CompositionLocalProvider(LocalIndication provides StaticIndication) {
            content()
        }
    }
}
