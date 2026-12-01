package com.flowzx.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ConduitColors(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val line: Color,
    val hair: Color,
    val fg: Color,
    val fgDim: Color,
    val fgFaint: Color,
    val flow: Color,
    val flowHi: Color,
    val flowWeak: Color,
    val ok: Color,
    val okWeak: Color,
    val warn: Color,
    val warnWeak: Color,
    val err: Color,
    val errWeak: Color,
    val dn: Color,
    val up: Color
)

val ConduitLightColors = ConduitColors(
    bg = Color(0xFFF2F5F8),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFE9EFF5),
    surface3 = Color(0xFFDCE3EB),
    line = Color(0xFFD9DFE7),
    hair = Color(0xFFCDD6E0),
    fg = Color(0xFF1A222E),
    fgDim = Color(0xFF596473),
    fgFaint = Color(0xFF8591A0),
    flow = Color(0xFF22828A),
    flowHi = Color(0xFF0E7781),
    flowWeak = Color(0xFFE0F4F5),
    ok = Color(0xFF218C63),
    okWeak = Color(0xFFE2F5EE),
    warn = Color(0xFFC27613),
    warnWeak = Color(0xFFFBF0DA),
    err = Color(0xFFD42B30),
    errWeak = Color(0xFFFDECEE),
    dn = Color(0xFF178BB9),
    up = Color(0xFF7456C1)
)

val ConduitDarkColors = ConduitColors(
    bg = Color(0xFF0E131A),
    surface = Color(0xFF161C24),
    surface2 = Color(0xFF1F262E),
    surface3 = Color(0xFF2B333D),
    line = Color(0xFF2E3640),
    hair = Color(0xFF37404A),
    fg = Color(0xFFE9EDF1),
    fgDim = Color(0xFF98A2B0),
    fgFaint = Color(0xFF687382),
    flow = Color(0xFF40B6BF),
    flowHi = Color(0xFF57CFDB),
    flowWeak = Color(0xFF1E333E),
    ok = Color(0xFF34C78A),
    okWeak = Color(0xFF163327),
    warn = Color(0xFFF0A43A),
    warnWeak = Color(0xFF3A2B14),
    err = Color(0xFFF05257),
    errWeak = Color(0xFF3B1A1D),
    dn = Color(0xFF38BDF8),
    up = Color(0xFFA78BFA)
)

val ConduitAmoledColors = ConduitDarkColors.copy(
    bg = Color(0xFF000000),
    surface = Color(0xFF0B0F14),
    surface2 = Color(0xFF141A22),
    surface3 = Color(0xFF1E2630),
    line = Color(0xFF222A34),
    hair = Color(0xFF2B3440)
)

val LocalConduitColors = staticCompositionLocalOf { ConduitLightColors }

@Composable
fun FlowzxConduitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoled: Boolean = false,
    content: @Composable () -> Unit
) {
    val c = when {
        amoled -> ConduitAmoledColors
        darkTheme -> ConduitDarkColors
        else -> ConduitLightColors
    }
    val useDarkScheme = darkTheme || amoled
    val m3Scheme = if (useDarkScheme) {
        darkColorScheme(
            primary = c.flow,
            onPrimary = Color.White,
            secondary = c.surface2,
            onSecondary = c.fgDim,
            background = c.bg,
            onBackground = c.fg,
            surface = c.surface,
            onSurface = c.fg,
            surfaceVariant = c.surface2,
            onSurfaceVariant = c.fgDim,
            outline = c.line,
            error = c.err,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = c.flow,
            onPrimary = Color.White,
            secondary = c.surface2,
            onSecondary = c.fgDim,
            background = c.bg,
            onBackground = c.fg,
            surface = c.surface,
            onSurface = c.fg,
            surfaceVariant = c.surface2,
            onSurfaceVariant = c.fgDim,
            outline = c.line,
            error = c.err,
            onError = Color.White
        )
    }

    CompositionLocalProvider(LocalConduitColors provides c) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content
        )
    }
}
