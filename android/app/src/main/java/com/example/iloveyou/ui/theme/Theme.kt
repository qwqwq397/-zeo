package com.example.iloveyou.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.example.iloveyou.R

val BrushFont = FontFamily(Font(R.font.mashanzheng))
private val colors = lightColorScheme(
    primary = Rose, onPrimary = Color.White, primaryContainer = Blush, onPrimaryContainer = Rose,
    secondary = Pine, onSecondary = Color.White, secondaryContainer = Mint, onSecondaryContainer = Pine,
    background = Paper, onBackground = Ink, onSurface = Ink, surface = Milk, surfaceTint = Paper,
    outline = Quiet, outlineVariant = Rule, surfaceVariant = Color(0xFFF3EAE3), onSurfaceVariant = Quiet,
    surfaceContainer = Paper, surfaceContainerLow = Paper, surfaceContainerHigh = Milk,
    surfaceContainerHighest = Color(0xFFF4ECE6), inverseSurface = Ink, inverseOnSurface = Paper
)

@Composable
fun ILoveYouTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = Typography, content = content)
}
