package app.memepocket.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Sticker-scrapbook palette: cream paper, ink outlines, sunny/coral/teal. */
object PocketColors {
    val Cream = Color(0xFFFFF6E5)
    val Paper = Color(0xFFFFFBF0)
    val Ink = Color(0xFF1A1A1A)
    val Sunny = Color(0xFFFFD028)
    val Coral = Color(0xFFFF5A4E)
    val CoralSoft = Color(0xFFFFE3E0)
    val Teal = Color(0xFF14B8A6)
    val TealSoft = Color(0xFFB9F0E7)
    val Muted = Color(0xFF5A5348)
    val Green = Color(0xFF2E9E5B)
    val GreenSoft = Color(0xFFD9F2E2)
    val AmberSoft = Color(0xFFFFEFC2)
}

private val PocketScheme = lightColorScheme(
    primary = PocketColors.Coral,
    onPrimary = Color.White,
    secondary = PocketColors.Teal,
    onSecondary = Color.White,
    tertiary = PocketColors.Sunny,
    background = PocketColors.Cream,
    onBackground = PocketColors.Ink,
    surface = PocketColors.Paper,
    onSurface = PocketColors.Ink,
    surfaceVariant = PocketColors.AmberSoft,
    onSurfaceVariant = PocketColors.Ink,
    outline = PocketColors.Ink,
)

@Composable
fun MemePocketTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PocketScheme, content = content)
}

/** Chunky sticker card: paper fill, ink border, generous corners. */
fun Modifier.stickerCard(
    background: Color = PocketColors.Paper,
    cornerDp: Int = 20,
): Modifier = this
    .background(background, RoundedCornerShape(cornerDp.dp))
    .border(2.dp, PocketColors.Ink, RoundedCornerShape(cornerDp.dp))
