package io.github.intelgigabyte.xiaomitool.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.intelgigabyte.xiaomitool.data.ThemeMode

private val XiaomiOrange = Color(0xFFFF6700)
private val XiaomiOrangeDark = Color(0xFFFFB596)

private val LightColors = lightColorScheme(
    primary = XiaomiOrange,
    onPrimary = Color.White,
    secondary = Color(0xFF5D5F5F),
    tertiary = Color(0xFF006494),
)

private val DarkColors = darkColorScheme(
    primary = XiaomiOrangeDark,
    onPrimary = Color(0xFF521E00),
    secondary = Color(0xFFC5C7C7),
    tertiary = Color(0xFF8ECDFF),
)

@Composable
fun XiaomiToolTheme(
    themeMode: ThemeMode,
    useDynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
