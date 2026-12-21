package com.wytness.app.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.wytness.app.R

val Navy = Color(0xFF0A1628); val Panel = Color(0xFF13233D); val Teal = Color(0xFF2BC4A9); val Red = Color(0xFFE5484D)
val Ink = Color(0xFFF4F6FA); val Mute = Color(0xFFA9B4C7); val Line = Color(0xFF22385A); val SoftRed = Color(0xFFFF8A8E); val Amber = Color(0xFFFFC56B)

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int, vararg w: Int) = FontFamily(w.map { Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
val Head = family(R.font.space_grotesk, 600, 700); val Body = family(R.font.inter, 400, 500, 600, 700)

@Composable fun WytnessTheme(content: @Composable () -> Unit) {
    fun h(s: Int) = TextStyle(fontFamily = Head, fontWeight = FontWeight.Bold, fontSize = s.sp, lineHeight = (s * 1.15).sp)
    fun b(s: Int, w: Int = 400) = TextStyle(fontFamily = Body, fontWeight = FontWeight(w), fontSize = s.sp, lineHeight = (s * 1.45).sp)
    MaterialTheme(
        darkColorScheme(primary = Teal, onPrimary = Color(0xFF062019), background = Navy, onBackground = Ink, surface = Navy, onSurface = Ink, secondary = Teal, onSecondary = Color(0xFF062019), secondaryContainer = Color(0xFF17443F), onSecondaryContainer = Teal, surfaceVariant = Panel, onSurfaceVariant = Mute, surfaceContainerHigh = Panel, surfaceContainer = Panel, outline = Mute, error = SoftRed),
        typography = Typography(displaySmall = h(34), headlineMedium = h(28), titleLarge = h(22), titleMedium = b(16, 600), bodyLarge = b(16), bodyMedium = b(14), bodySmall = b(13), labelLarge = b(15, 600))) { CompositionLocalProvider(LocalContentColor provides Ink, content = content) } // screens without a Surface would otherwise get black text
}
