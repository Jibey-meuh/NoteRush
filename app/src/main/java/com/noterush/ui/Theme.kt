package com.noterush.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.noterush.R

/**
 * Style inspiré de la page « Accompagnement à la flûte » :
 * safran et prune, papier crème, rouge vif pour l'action, polices Baloo 2 (titres) et Mukta (texte).
 * Polices sous licence SIL Open Font License (Google Fonts).
 */
@Immutable
data class NoteRushColors(
    val bg: Color,        // fond de page (safran / prune la nuit)
    val ink: Color,       // texte principal
    val paper: Color,     // papier de la partition
    val cell: Color,      // cartes
    val track: Color,     // fond des boutons segmentés
    val selected: Color,  // segment choisi
    val hot: Color,       // rouge d'action (repère, bouton Jouer)
    val num: Color,       // chiffres mis en avant
    val line: Color,      // traits fins
)

val LightNoteRush = NoteRushColors(
    bg = Color(0xFFF4BF45), ink = Color(0xFF2D0F2A), paper = Color(0xFFFFFAF0), cell = Color(0xFFFCE6BB),
    track = Color(0xFFD6A140), selected = Color(0xFFFFFAF0), hot = Color(0xFFD8341C), num = Color(0xFFC92F18),
    line = Color(0xFFD9B66A),
)
val DarkNoteRush = NoteRushColors(
    bg = Color(0xFF23101F), ink = Color(0xFFFBE9C4), paper = Color(0xFF2F172B), cell = Color(0xFF4C2A46),
    track = Color(0xFF45263F), selected = Color(0xFFFBE9C4), hot = Color(0xFFD8341C), num = Color(0xFFFFB62E),
    line = Color(0xFF5D3A56),
)

/**
 * Couleurs arc-en-ciel des trous, de l'embouchure vers le bas (comme sur la flûte dessinée).
 * Le trou du bas, qui donne les notes les plus graves, est rouge ; celui de l'embouchure tire vers le violet.
 * La pastille d'une note prend la couleur de son dernier trou bouché : grave = chaud, aigu = froid.
 */
val HoleRainbow = listOf(
    Color(0xFF8E24AA), Color(0xFF3949AB), Color(0xFF1E88E5), Color(0xFF43A047),
    Color(0xFFFDD835), Color(0xFFFB8C00), Color(0xFFE53935), Color(0xFFD81B60),
)
/** Couleur du texte lisible sur chaque couleur de trou. */
val HoleRainbowText = listOf(
    Color.White, Color.White, Color.White, Color.White, Color(0xFF2D0F2A), Color(0xFF2D0F2A), Color.White, Color.White,
)

fun holeColor(i: Int) = HoleRainbow[Math.floorMod(i, HoleRainbow.size)]

val LocalNoteRush = staticCompositionLocalOf { LightNoteRush }

@OptIn(ExperimentalTextApi::class)
val Baloo = FontFamily(
    Font(R.font.baloo2, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.baloo2, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)
val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_semibold, FontWeight.SemiBold),
    Font(R.font.mukta_bold, FontWeight.Bold),
)

private fun typography(): Typography {
    val t = Typography()
    fun h(s: TextStyle) = s.copy(fontFamily = Baloo, fontWeight = FontWeight.Bold)
    fun b(s: TextStyle) = s.copy(fontFamily = Mukta)
    return Typography(
        displayLarge = h(t.displayLarge), displayMedium = h(t.displayMedium), displaySmall = h(t.displaySmall),
        headlineLarge = h(t.headlineLarge), headlineMedium = h(t.headlineMedium),
        headlineSmall = h(t.headlineSmall.copy(fontSize = 28.sp)),
        titleLarge = h(t.titleLarge), titleMedium = h(t.titleMedium), titleSmall = h(t.titleSmall),
        bodyLarge = b(t.bodyLarge), bodyMedium = b(t.bodyMedium), bodySmall = b(t.bodySmall.copy(fontSize = 13.sp)),
        labelLarge = b(t.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp)),
        labelMedium = b(t.labelMedium), labelSmall = b(t.labelSmall),
    )
}

@Composable
fun NoteRushTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val c = if (dark) DarkNoteRush else LightNoteRush
    val scheme = if (dark) darkColorScheme(
        primary = c.num, onPrimary = Color(0xFF2D0F2A), secondary = c.hot, onSecondary = Color.White,
        background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink,
        surfaceVariant = c.cell, onSurfaceVariant = c.ink, surfaceContainer = c.cell, surfaceContainerHigh = c.cell,
        surfaceContainerHighest = c.cell, surfaceContainerLow = c.paper, outline = c.line, error = Color(0xFFFF8A65),
        secondaryContainer = c.track, onSecondaryContainer = c.ink,
    ) else lightColorScheme(
        primary = c.hot, onPrimary = Color.White, secondary = Color(0xFF3B1437), onSecondary = Color(0xFFFDEBC6),
        background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink,
        surfaceVariant = c.cell, onSurfaceVariant = c.ink, surfaceContainer = c.cell, surfaceContainerHigh = c.cell,
        surfaceContainerHighest = c.cell, surfaceContainerLow = c.paper, outline = c.ink.copy(alpha = 0.5f), error = c.hot,
        secondaryContainer = c.track, onSecondaryContainer = c.ink,
    )
    CompositionLocalProvider(LocalNoteRush provides c) {
        MaterialTheme(colorScheme = scheme, typography = typography(), content = content)
    }
}
