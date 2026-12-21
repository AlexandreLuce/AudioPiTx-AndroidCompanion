package fr.audiopitx.companion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Couleurs de la page web d'AudioPiTx (variables CSS de web/index.html). */
object Pal {
    val bg = Color(0xFF0A0F1C)
    val card = Color(0xFF131A29)
    val card2 = Color(0xFF1A2234)
    val line = Color(0x17FFFFFF)
    val ink = Color(0xFF070B15)
    val text = Color(0xFFE8ECF4)
    val muted = Color(0xFF8A94A8)
    val faint = Color(0xFF5D677C)
    val acc = Color(0xFF2DD4BF)
    val acc2 = Color(0xFF38BDF8)
    val ok = Color(0xFF22C55E)
    val lime = Color(0xFF84CC16)
    val warn = Color(0xFFEAB308)
    val orange = Color(0xFFF97316)
    val bad = Color(0xFFEF4444)
    val vban = Color(0xFF2DD4BF)
    val sendspin = Color(0xFFA78BFA)
    val dlna = Color(0xFFF472B6)
    val plugins = Color(0xFF60A5FA)
    val source = Color(0xFFFBBF24)
    val bands = listOf(Color(0xFFF59E0B), Color(0xFF84CC16), Color(0xFF38BDF8), Color(0xFFC084FC))
}

private val scheme = darkColorScheme(
    primary = Pal.acc, onPrimary = Pal.ink,
    primaryContainer = Color(0xFF0F3B39), onPrimaryContainer = Pal.acc,
    secondary = Pal.acc2, onSecondary = Pal.ink,
    secondaryContainer = Color(0xFF1C2A3F), onSecondaryContainer = Pal.text,
    background = Pal.bg, onBackground = Pal.text,
    surface = Pal.bg, onSurface = Pal.text,
    surfaceVariant = Pal.card2, onSurfaceVariant = Pal.muted,
    surfaceContainerLowest = Pal.bg, surfaceContainerLow = Pal.card,
    surfaceContainer = Pal.card, surfaceContainerHigh = Pal.card2, surfaceContainerHighest = Color(0xFF222B3F),
    outline = Color(0xFF2E3850), outlineVariant = Color(0xFF1F2738),
    error = Pal.bad, onError = Color.White,
)

/** Chiffres à largeur fixe (valeurs qui changent en direct) sans police à chasse fixe. */
val Mono = TextStyle(fontSize = 12.sp, fontFeatureSettings = "tnum")
val Code = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp)

@Composable
fun AudioPiTxTheme(content: @Composable () -> Unit) {
    val t = Typography()
    MaterialTheme(
        colorScheme = scheme,
        typography = t.copy(
            titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        ),
        content = content,
    )
}
