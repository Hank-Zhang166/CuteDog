package com.cutedog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.content.SharedPreferences
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF70432D), onPrimary = Color(0xFFFFFAF4),
    primaryContainer = Color(0xFFF2E3D2), onPrimaryContainer = Color(0xFF502F1D),
    secondary = Color(0xFF895634), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF4E6D6), onSecondaryContainer = Color(0xFF633B23),
    tertiary = Color(0xFF94592C), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF8DFC4), onTertiaryContainer = Color(0xFF5C3319),
    background = Color(0xFFFAF5ED), onBackground = Color(0xFF39261C),
    surface = Color(0xFFFFFCF8), onSurface = Color(0xFF39261C),
    surfaceVariant = Color(0xFFF3E9DF), onSurfaceVariant = Color(0xFF786153),
    surfaceDim = Color(0xFFEBDED3), surfaceBright = Color(0xFFFFFDFA),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFAF4),
    surfaceContainer = Color(0xFFFAF1E7), surfaceContainerHigh = Color(0xFFF6EDE3),
    surfaceContainerHighest = Color(0xFFEEE1D5), surfaceTint = Color(0xFF70432D),
    outline = Color(0xFFA38A76), outlineVariant = Color(0xFFE9DBCC),
    inverseSurface = Color(0xFF41291E), inverseOnSurface = Color(0xFFFFF7EE), inversePrimary = Color(0xFFFFD0A7),
    error = Color(0xFFA03F28), errorContainer = Color(0xFFFFE6DC),
    onError = Color.White, onErrorContainer = Color(0xFF712615)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFFF1C099), onPrimary = Color(0xFF3C2519),
    primaryContainer = Color(0xFF583B2A), onPrimaryContainer = Color(0xFFFFE6D4),
    secondary = Color(0xFFE7B890), onSecondary = Color(0xFF3A2213),
    secondaryContainer = Color(0xFF4D372A), onSecondaryContainer = Color(0xFFFFE6D4),
    tertiary = Color(0xFFF2BD89), onTertiary = Color(0xFF3C2519),
    tertiaryContainer = Color(0xFF583725), onTertiaryContainer = Color(0xFFFFE5CE),
    background = Color(0xFF211913), onBackground = Color(0xFFFCF1E5),
    surface = Color(0xFF30241D), onSurface = Color(0xFFFCF1E5),
    surfaceVariant = Color(0xFF40332A), onSurfaceVariant = Color(0xFFD4BEAB),
    surfaceDim = Color(0xFF201813), surfaceBright = Color(0xFF483830),
    surfaceContainerLowest = Color(0xFF1A120E), surfaceContainerLow = Color(0xFF291F19),
    surfaceContainer = Color(0xFF342820), surfaceContainerHigh = Color(0xFF3A2C24),
    surfaceContainerHighest = Color(0xFF48372B), surfaceTint = Color(0xFFE9BD96),
    outline = Color(0xFFAB907C), outlineVariant = Color(0xFF594536),
    inverseSurface = Color(0xFFFFF5EC), inverseOnSurface = Color(0xFF38261D), inversePrimary = Color(0xFF70432D),
    error = Color(0xFFFFB49D), errorContainer = Color(0xFF602B1D), onErrorContainer = Color(0xFFFFE6DC)
)

@Composable
internal fun Modifier.creamCard(radius: Dp = 22.dp): Modifier {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(radius)
    val dark = scheme.surface.luminance() < .35f
    val warm = if (dark) Color.Black else Color(0xFF794528)
    val edge = if (dark) Color.White.copy(alpha = .13f) else Color.White
    return shadow(10.dp, shape, clip = false, ambientColor = warm.copy(alpha = .36f), spotColor = warm.copy(alpha = .43f))
        .clip(shape)
        .background(Brush.linearGradient(0f to scheme.surfaceBright, .55f to scheme.surface,
            1f to lerp(scheme.surface, scheme.surfaceContainerHighest, .45f)))
        .border(1.dp, Brush.linearGradient(0f to edge, .46f to edge.copy(alpha = if (dark) .06f else .7f),
            1f to scheme.outline.copy(alpha = .23f)), shape)
}

@Composable
internal fun Modifier.coffeeButton(radius: Dp = 18.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    val c = MaterialTheme.colorScheme.primary
    return shadow(6.dp, shape, clip = false, ambientColor = Color(0x80654A31), spotColor = Color(0x99674126))
        .clip(shape)
        .background(Brush.linearGradient(0f to lerp(c, Color.White, .22f), .42f to c, 1f to lerp(c, Color.Black, .18f)))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = .44f), Color.Transparent,
            Color.Black.copy(alpha = .15f))), shape)
}

internal val LocalQuietMotion = compositionLocalOf { false }

@Composable
fun CuteDogTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("pet", 0) }
    var quiet by remember { mutableStateOf(prefs.getBoolean("reducedMotion", false)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "reducedMotion") quiet = p.getBoolean(key, false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp)),
        typography = Typography(
            headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 39.sp),
            headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 34.sp),
            titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 29.sp),
            titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
            bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
            labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
            labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
        ),
        content = { CompositionLocalProvider(LocalQuietMotion provides quiet, content = content) }
    )
}
