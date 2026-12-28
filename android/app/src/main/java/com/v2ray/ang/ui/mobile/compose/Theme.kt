package com.v2ray.ang.ui.mobile.compose

import android.app.Activity
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppBackground
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.ImageColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Palette of the pixel look: cream windows with plum ink by day, midnight blue windows by night.
private val Ink = Color(0xFF3B2A4A)
private val Cream = Color(0xFFFFF7E3)
private val Gold = Color(0xFFFFD34D)
private val Pink = Color(0xFFFF9CC2)
private val Mint = Color(0xFF6FF0B4)
private val OnAccent = Color(0xFF3B2310)

private val LightColor = lightColorScheme(
    primary = Color(0xFF8A3A66),
    onPrimary = Cream,
    primaryContainer = Color(0xFFFFE9A8),
    onPrimaryContainer = OnAccent,
    secondary = Color(0xFFB4406F),
    onSecondary = Cream,
    secondaryContainer = Color(0xFFFFD6E5),
    onSecondaryContainer = Color(0xFF4A1131),
    tertiary = Color(0xFF14704A),
    onTertiary = Cream,
    tertiaryContainer = Mint,
    onTertiaryContainer = Color(0xFF0B3B27),
    error = Color(0xFFA51931),
    errorContainer = Color(0xFFFFD5D5),
    onError = Cream,
    onErrorContainer = Color(0xFF4A0A14),
    background = Color(0xFFD9ECFF),
    onBackground = Ink,
    surface = Cream,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEFE0D2),
    onSurfaceVariant = Color(0xFF6B5272),
    outline = Color(0xFF7D6583),
    outlineVariant = Color(0xFFCDB9C4),
    inverseSurface = Ink,
    inverseOnSurface = Cream,
    inversePrimary = Gold,
    scrim = Color(0xFF000000),
    surfaceTint = Cream,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFAEE),
    surfaceContainer = Cream,
    surfaceContainerHigh = Color(0xFFFCEFD4),
    surfaceContainerHighest = Color(0xFFE9DACB),
)

private val DarkColor = darkColorScheme(
    primary = Gold,
    onPrimary = OnAccent,
    primaryContainer = Color(0xFF4A4390),
    onPrimaryContainer = Color(0xFFFFF1A8),
    secondary = Pink,
    onSecondary = Color(0xFF4A1131),
    secondaryContainer = Color(0xFF6B2F59),
    onSecondaryContainer = Color(0xFFFFD6E5),
    tertiary = Mint,
    onTertiary = Color(0xFF0B3B27),
    tertiaryContainer = Color(0xFF1C6A4B),
    onTertiaryContainer = Color(0xFFC6FFE4),
    error = Color(0xFFFF8A9B),
    errorContainer = Color(0xFF7A1D33),
    onError = Color(0xFF4A0A14),
    onErrorContainer = Color(0xFFFFD5D5),
    background = Color(0xFF1A1F4B),
    onBackground = Cream,
    surface = Color(0xFF2A2F6B),
    onSurface = Cream,
    surfaceVariant = Color(0xFF3A3F80),
    onSurfaceVariant = Color(0xFFBFC3EE),
    outline = Color(0xFF8E93CF),
    outlineVariant = Color(0xFF4B5099),
    inverseSurface = Cream,
    inverseOnSurface = Ink,
    inversePrimary = Color(0xFF8A3A66),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF2A2F6B),
    surfaceContainerLowest = Color(0xFF151A40),
    surfaceContainerLow = Color(0xFF232859),
    surfaceContainer = Color(0xFF2A2F6B),
    surfaceContainerHigh = Color(0xFF333878),
    surfaceContainerHighest = Color(0xFF3F4488),
)

/** Accents that Material's roles do not cover. The accents carry dark text in both themes. */
data class PixelColors(
    val ink: Color,
    val shadow: Color,
    val shine: Color,
    val gold: Color = Gold,
    val pink: Color = Pink,
    val mint: Color = Mint,
    val sky: Color = Color(0xFF8FD3FF),
    val red: Color = Color(0xFFFF8A9B),
    val onAccent: Color = OnAccent,
    val ping: Color,
    val pingBad: Color,
    val accentText: Color,
    val divider: Color,
    /** The page colour itself; the scheme's background is clear while a picture is behind it. */
    val page: Color,
)

private val LightPixelColors = PixelColors(
    ink = Ink,
    shadow = Color(0x553B2A4A),
    shine = Color(0x99FFFFFF),
    ping = Color(0xFF14704A),
    pingBad = Color(0xFFA51931),
    accentText = Color(0xFF9A4F00),
    divider = Color(0xFFCDB9C4),
    page = Color(0xFFD9ECFF),
)

private val DarkPixelColors = PixelColors(
    ink = Color(0xFF0D1030),
    shadow = Color(0x80060820),
    shine = Color(0x26FFFFFF),
    ping = Mint,
    pingBad = Color(0xFFFF8A9B),
    accentText = Gold,
    divider = Color(0xFF4B5099),
    page = Color(0xFF1A1F4B),
)

private fun hue(h: Float, s: Float, luminance: Float) = Color(ImageColors.ofLuminance(h, s, luminance))

/** The day and night palettes with the colour of a picture in place of pink and gold. */
internal fun imageScheme(seed: Int, dark: Boolean): Pair<ColorScheme, PixelColors> {
    val c = ImageColors.toHsl(seed)
    val h = c.h
    val s = c.s.coerceIn(0.35f, 0.85f)
    // A neighbour on the colour wheel for the second accent.
    val h2 = h + 38f
    val gold = hue(h, s.coerceAtLeast(0.6f), 0.55f)
    val pink = hue(h2, s.coerceAtLeast(0.6f), 0.50f)
    return if (dark) {
        val page = hue(h, s * 0.6f, 0.018f)
        DarkColor.copy(
            primary = gold,
            primaryContainer = hue(h, s * 0.8f, 0.085f),
            onPrimaryContainer = hue(h, 0.9f, 0.86f),
            secondary = pink,
            secondaryContainer = hue(h2, s * 0.7f, 0.07f),
            onSecondaryContainer = hue(h2, 0.9f, 0.78f),
            background = page,
            surface = hue(h, s * 0.55f, 0.035f),
            surfaceVariant = hue(h, s * 0.5f, 0.06f),
            onSurfaceVariant = hue(h, s * 0.5f, 0.56f),
            outline = hue(h, s * 0.5f, 0.30f),
            outlineVariant = hue(h, s * 0.5f, 0.09f),
            surfaceTint = hue(h, s * 0.55f, 0.035f),
            surfaceContainerLowest = page,
            surfaceContainerLow = hue(h, s * 0.55f, 0.027f),
            surfaceContainer = hue(h, s * 0.55f, 0.035f),
            surfaceContainerHigh = hue(h, s * 0.55f, 0.048f),
            surfaceContainerHighest = hue(h, s * 0.5f, 0.065f),
        ) to DarkPixelColors.copy(
            ink = hue(h, s * 0.6f, 0.006f), gold = gold, pink = pink,
            accentText = gold, divider = hue(h, s * 0.5f, 0.09f), page = page,
        )
    } else {
        val page = hue(h, s, 0.80f)
        val deep = hue(h, s, 0.09f)
        LightColor.copy(
            primary = deep,
            primaryContainer = hue(h, s, 0.74f),
            secondary = hue(h2, s, 0.12f),
            secondaryContainer = hue(h2, s, 0.74f),
            background = page,
            surface = hue(h, s * 0.6f, 0.93f),
            surfaceVariant = hue(h, s * 0.4f, 0.77f),
            onSurfaceVariant = hue(h, s * 0.4f, 0.10f),
            outline = hue(h, s * 0.4f, 0.16f),
            outlineVariant = hue(h, s * 0.4f, 0.55f),
            surfaceTint = hue(h, s * 0.6f, 0.93f),
            surfaceContainerLow = hue(h, s * 0.6f, 0.95f),
            surfaceContainer = hue(h, s * 0.6f, 0.93f),
            surfaceContainerHigh = hue(h, s * 0.6f, 0.86f),
            surfaceContainerHighest = hue(h, s * 0.5f, 0.74f),
        ) to LightPixelColors.copy(
            ink = hue(h, s * 0.7f, 0.022f), gold = gold, pink = pink,
            accentText = deep, divider = hue(h, s * 0.4f, 0.55f), page = page,
        )
    }
}

val LocalPixelColors = staticCompositionLocalOf { LightPixelColors }

/** The fonts the user can choose from. All but the first belong to the phone. */
enum class AppFont(@StringRes val label: Int, val family: FontFamily, val scale: Float = 0.78f) {
    PIXEL(R.string.font_pixel, FontFamily(Font(R.font.vt323)), 1f),
    ROUND(R.string.font_plain, FontFamily.SansSerif),
    SERIF(R.string.font_serif, FontFamily.Serif),
    MONO(R.string.font_mono, FontFamily.Monospace, 0.72f),
    HAND(R.string.font_hand, FontFamily.Cursive, 0.95f),
}

/** VT323 draws small for its size, so every style is a few sp above the Material default. Other fonts are scaled back. */
private fun appTypography(font: AppFont, percent: Int): Typography {
    fun pixelStyle(size: Int, line: Int) = (font.scale * percent / 100f).let {
        // The phone's fonts stand taller than VT323, so their lines shrink less.
        val lineScale = (it * if (font == AppFont.PIXEL) 1f else 1.1f)
        TextStyle(fontFamily = font.family, fontWeight = FontWeight.Normal, fontSize = (size * it).sp, lineHeight = (line * lineScale).sp)
    }
    return Typography(
        displayLarge = pixelStyle(60, 64),
        displayMedium = pixelStyle(50, 54),
        displaySmall = pixelStyle(42, 46),
        headlineLarge = pixelStyle(38, 42),
        headlineMedium = pixelStyle(34, 38),
        headlineSmall = pixelStyle(28, 32),
        titleLarge = pixelStyle(28, 32),
        titleMedium = pixelStyle(22, 26),
        titleSmall = pixelStyle(21, 25),
        bodyLarge = pixelStyle(21, 24),
        bodyMedium = pixelStyle(19, 22),
        bodySmall = pixelStyle(18, 20),
        labelLarge = pixelStyle(21, 24),
        labelMedium = pixelStyle(18, 20),
        labelSmall = pixelStyle(17, 19),
    )
}

private val PixelShapes = PixelShape().let { Shapes(it, it, it, it, it) }

// Semantic colors
val colorPing: Color
    @Composable @ReadOnlyComposable get() = LocalPixelColors.current.ping
val colorPingRed: Color
    @Composable @ReadOnlyComposable get() = LocalPixelColors.current.pingBad
val colorConfigType: Color
    @Composable @ReadOnlyComposable get() = LocalPixelColors.current.accentText
val colorFabActive = Gold

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, AppConfig.DEFAULT_DYNAMIC_COLOR)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    private val _font = MutableStateFlow(storedFont())
    val font: StateFlow<AppFont> = _font.asStateFlow()

    /** In percent. */
    private val _textSize = MutableStateFlow(storedTextSize())
    val textSize: StateFlow<Int> = _textSize.asStateFlow()

    private fun storedFont() = MmkvManager.decodeSettingsString(AppConfig.PREF_FONT, "").let { name -> AppFont.entries.find { it.name == name } } ?: AppFont.PIXEL
    private fun storedTextSize() = MmkvManager.decodeSettingsInt(AppConfig.PREF_TEXT_SIZE, 100).takeIf { it in TEXT_SIZES } ?: 100

    val TEXT_SIZES get() = listOf(90, 100, 110, 125)

    fun setFont(font: AppFont) {
        MmkvManager.encodeSettings(AppConfig.PREF_FONT, font.name)
        _font.value = font
    }

    fun setTextSize(percent: Int) {
        MmkvManager.encodeSettings(AppConfig.PREF_TEXT_SIZE, percent)
        _textSize.value = percent
    }

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
        // Only one of the two can give the colours; the one switched on last does.
        if (enabled) AppBackground.setUseImageColor(false)
    }

    fun refresh() {
        _font.value = storedFont()
        _textSize.value = storedTextSize()
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, AppConfig.DEFAULT_DYNAMIC_COLOR)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val picture by AppBackground.state.collectAsState()
    // The main colour of the phone's wallpaper as Android found it, or of the picture behind the app.
    val seed = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> context.getColor(android.R.color.system_accent1_500)
        picture.useImageColor && picture.file != null -> picture.seed
        else -> null
    }
    val (baseScheme, pixelColors) = remember(seed, darkTheme) {
        when {
            seed != null -> imageScheme(seed, darkTheme)
            darkTheme -> DarkColor to DarkPixelColors
            else -> LightColor to LightPixelColors
        }
    }
    // Pages turn see-through over the picture; windows stay partly solid so that text is readable.
    val colorScheme = if (picture.file != null) baseScheme.copy(background = Color.Transparent) else baseScheme
    val panelAlpha = if (picture.file != null) 0.72f + 0.28f * picture.dim / 100f else 1f
    val font by ThemeManager.font.collectAsState()
    val textSize by ThemeManager.textSize.collectAsState()
    val typography = remember(font, textSize) { appTypography(font, textSize) }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val pictureLayer = rememberGraphicsLayer()
    CompositionLocalProvider(
        LocalPictureLayer provides pictureLayer.takeIf { picture.file != null },
        LocalDarkTheme provides darkTheme,
        LocalPixelColors provides pixelColors,
        LocalPanelAlpha provides panelAlpha,
        LocalAppNotification provides AppNotificationManager
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = PixelShapes,
            typography = typography
        ) {
            Box(modifier = Modifier.fillMaxSize().touchSounds()) {
                picture.file?.let { AppBackgroundImage(it, pixelColors.page, picture.dim / 100f, Modifier.fillMaxSize().keepIn(pictureLayer)) }
                AppNotificationBridge()
                content()
            }
        }
    }
}
