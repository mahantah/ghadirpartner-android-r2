package ir.ghadirpartner.nativeapp

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import android.os.Build
import androidx.compose.ui.unit.dp

val Navy = Color(0xFF0B2545)
val NavyDeep get() = AppInk
val NavySoft get() = AppInk
val Orange get() = if(AppAppearance.dark) ApprovedPalette.highlight else ApprovedPalette.accent
val OrangeSoft get() = AppSecondary
val Canvas get() = AppBackground
val CardWhite get() = AppSurface
val Muted get() = if(AppAppearance.dark) Color(0xFFA4B1C2) else ApprovedPalette.muted
val Border get() = if(AppAppearance.dark) Color(0xFF33404F) else ApprovedPalette.border
val Success get() = if(AppAppearance.dark) Color(0xFF8DE3B3) else ApprovedPalette.success
val Danger get() = if(AppAppearance.dark) Color(0xFFFFA7B2) else ApprovedPalette.danger
val Warning get() = if(AppAppearance.dark) Color(0xFFFFCB9A) else ApprovedPalette.warning

@OptIn(ExperimentalTextApi::class)
private val GhadirFont = if(Build.VERSION.SDK_INT>=26) FontFamily(
    Font(R.font.vazirmatn, FontWeight.Normal, variationSettings=FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.vazirmatn, FontWeight.Medium, variationSettings=FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.vazirmatn, FontWeight.Bold, variationSettings=FontVariation.Settings(FontVariation.weight(700)))
) else FontFamily(Font(R.font.vazirmatn))
private val BaseTypography = Typography()
private val GhadirTypography = with(BaseTypography) {
    copy(displayLarge=displayLarge.copy(fontFamily=GhadirFont), displayMedium=displayMedium.copy(fontFamily=GhadirFont), displaySmall=displaySmall.copy(fontFamily=GhadirFont),
        headlineLarge=headlineLarge.copy(fontFamily=GhadirFont), headlineMedium=headlineMedium.copy(fontFamily=GhadirFont), headlineSmall=headlineSmall.copy(fontFamily=GhadirFont),
        titleLarge=titleLarge.copy(fontFamily=GhadirFont), titleMedium=titleMedium.copy(fontFamily=GhadirFont), titleSmall=titleSmall.copy(fontFamily=GhadirFont),
        bodyLarge=bodyLarge.copy(fontFamily=GhadirFont), bodyMedium=bodyMedium.copy(fontFamily=GhadirFont), bodySmall=bodySmall.copy(fontFamily=GhadirFont),
        labelLarge=labelLarge.copy(fontFamily=GhadirFont), labelMedium=labelMedium.copy(fontFamily=GhadirFont), labelSmall=labelSmall.copy(fontFamily=GhadirFont))
}

@Composable
fun GhadirTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (AppAppearance.dark) darkColorScheme(primary=Orange,onPrimary=Navy,secondary=Orange,onSecondary=Navy,background=AppBackground,surface=AppSurface,onSurface=AppInk,onBackground=AppInk,surfaceVariant=AppSecondary,onSurfaceVariant=Muted,outline=Border,error=Danger) else lightColorScheme(primary=ApprovedPalette.accent,onPrimary=Color.White,secondary=ApprovedPalette.complement,tertiary=ApprovedPalette.highlight,onSecondary=Navy,background=AppBackground,surface=AppSurface,onSurface=AppInk,onBackground=AppInk,surfaceVariant=AppSecondary,onSurfaceVariant=Muted,outline=Border,error=Danger),
        typography = GhadirTypography,
        shapes = Shapes(small=RoundedCornerShape(12.dp), medium=RoundedCornerShape(20.dp), large=RoundedCornerShape(20.dp)),
        content = content
    )
}
