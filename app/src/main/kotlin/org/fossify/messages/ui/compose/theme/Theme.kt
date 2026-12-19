package org.fossify.messages.ui.compose.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// 经典品牌极简绿调 (MIUI / 微信绿体系)
val ClassicGreen = Color(0xFF14365E)
val ClassicFabGreen = Color(0xFF14365E)
val ClassicBadgeGreen = Color(0xFFB7791F)

val LocalGatewayDark = androidx.compose.runtime.staticCompositionLocalOf { false }

// Modern High-Fidelity Design Tokens
val BrandGreen
    @Composable get() = MaterialTheme.colorScheme.primary
val BrandGreenDark
    @Composable get() = MaterialTheme.colorScheme.primary
val BrandGreenSoft
    @Composable get() = MaterialTheme.colorScheme.primaryContainer
val AppBackground
    @Composable get() = MaterialTheme.colorScheme.background
val SurfaceCard
    @Composable get() = MaterialTheme.colorScheme.surface
val TextPrimary
    @Composable get() = MaterialTheme.colorScheme.onSurface
val TextSecondary
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val TextTertiary
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val OutlineSoft
    @Composable get() = MaterialTheme.colorScheme.outlineVariant
val RefreshIconBlue = Color(0xFF3A7698)

// Gateway Industrial Colors
val GatewayGreen = Color(0xFF1B7A5A)
val GatewayBlue = Color(0xFF14365E)
val GatewayOrange = Color(0xFFD97706)
val GatewayRed = Color(0xFFC62828)

// Dark-surface readable variants of the gateway accent colors. The light-theme
// ink/green/red above are near-invisible as text on the dark cards, so any
// accent used as *text* (badges, metric values, status labels) must switch
// to these in dark mode. Backgrounds/tints keep using the base colors.
val GatewayGreenOnDark = Color(0xFF5FD3A5)
val GatewayBlueOnDark = Color(0xFF9DBEDE)
val GatewayOrangeOnDark = Color(0xFFF2C14E)
val GatewayRedOnDark = Color(0xFFFF8A80)
val GatewayPurpleOnDark = Color(0xFFCE93D8)
val GatewayPurple = Color(0xFF6A1B9A)

// Dark Palette (还原原有深色体系)
val DarkPrimary = Color(0xFF9DBEDE)
val DarkOnPrimary = Color(0xFF0A2239)
val DarkPrimaryContainer = Color(0xFF1D3E5F)
val DarkOnPrimaryContainer = Color(0xFFD6E4F2)
val DarkSecondary = Color(0xFFC9BBA3)
val DarkBackground = Color(0xFF0B1017)
val DarkSurface = Color(0xFF141C26)
val DarkSurfaceVariant = Color(0xFF2A3542)
val DarkOutline = Color(0xFF8A94A3)

// Light Palette (底色与卡片完全还原回原有层次体系，主品牌色保留经典翡翠绿)
val LightPrimary = Color(0xFF14365E)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFD6E4F2)
val LightOnPrimaryContainer = Color(0xFF0A2239)
val LightSecondary = Color(0xFF6B5D43)
val LightBackground = Color(0xFFF5F1E8)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFE7DFCF)
val LightOutline = Color(0xFF7A7466)

private val DarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    tertiary = Color(0xFFF2C14E),
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF57420A),
    onTertiaryContainer = Color(0xFFFFE3A3),
    background = DarkBackground,
    onBackground = Color(0xFFE8E4D8),
    onSurface = Color(0xFFE8E4D8),
    onSurfaceVariant = Color(0xFFB8B2A4),
    surfaceContainer = Color(0xFF111927),
    surfaceContainerHigh = Color(0xFF1B2635),
    outlineVariant = Color(0xFF2A3542),
    error = Color(0xFFFFB4AB),
    surface = DarkSurface,
    surfaceVariant = DarkSurfaceVariant,
    outline = DarkOutline
)

private val LightColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    tertiary = Color(0xFFB7791F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE3A3),
    onTertiaryContainer = Color(0xFF3A2A00),
    background = LightBackground,
    onBackground = Color(0xFF1A1E26),
    onSurface = Color(0xFF1A1E26),
    onSurfaceVariant = Color(0xFF5C574C),
    surfaceContainer = Color(0xFFEDE6D6),
    surfaceContainerHigh = Color(0xFFE7DFCF),
    outlineVariant = Color(0xFFD8CFBB),
    error = Color(0xFFBA1A1A),
    surface = LightSurface,
    surfaceVariant = LightSurfaceVariant,
    outline = LightOutline
)

@Composable
fun GatewayTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember(context) { context.getSharedPreferences("gateway_appearance", 0) }
    val state = androidx.compose.runtime.remember(prefs) {
        val migratedV2 = prefs.getBoolean("aesthetic_v2_migrated", false)
        val rawKeyColor = prefs.getInt("key_color", DEFAULT_AESTHETIC_KEY_COLOR)
        if (!migratedV2 && (rawKeyColor == 0 || rawKeyColor == 0xFF009688.toInt() || rawKeyColor == 0xFF00696D.toInt())) {
            prefs.edit()
                .putInt("key_color", DEFAULT_AESTHETIC_KEY_COLOR)
                .putInt("accent", 0)
                .putBoolean("aesthetic_v2_migrated", true)
                .apply()
        } else if (!migratedV2) {
            prefs.edit().putBoolean("aesthetic_v2_migrated", true).apply()
        }
        androidx.compose.runtime.mutableStateOf(
            loadAppearanceFromPrefs(context)
        )
    }
    val saved = state.value
    val settings = if (saved.dynamic && Build.VERSION.SDK_INT < 31) saved.copy(dynamic = false) else saved
    val dark = when (settings.mode) { 1 -> false; 2 -> true; else -> darkTheme }
    val activity = androidx.activity.compose.LocalActivity.current
    androidx.compose.runtime.SideEffect {
        activity?.window?.let { window ->
            androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    // Keep the saved Monet configuration, but do not apply it while its switch is off.
    val fallbackAccent = when (settings.accent) {
        1 -> Color(0xFF0F8A5F)
        2 -> Color(0xFF5B5BD6)
        3 -> Color(0xFFD97706)
        else -> Color(DEFAULT_AESTHETIC_KEY_COLOR)
    }
    val accent = if (settings.keyColor != 0) Color(settings.keyColor) else fallbackAccent
    val neutralPage = when {
        dark && settings.amoled -> Color.Black
        dark -> Color(0xFF0B1017)
        settings.coui -> Color(0xFFF0F1F3)
        else -> Color(0xFFF5F1E8)
    }
    val neutralCard = when {
        !dark -> Color.White
        settings.amoled -> Color(0xFF12151A)
        else -> Color(0xFF141C26)
    }
    val colorScheme = if (settings.dynamic && Build.VERSION.SDK_INT >= 31) {
        // Keep all paired system roles; never mix a previous manual seed into Monet containers.
        if (dark) androidx.compose.material3.dynamicDarkColorScheme(context) else androidx.compose.material3.dynamicLightColorScheme(context)
    } else {
        val activePrimary = androidx.compose.runtime.remember(accent, dark, neutralPage, neutralCard) {
            val seed = if (dark) lerp(accent, Color.White, 0.36f) else accent
            readableAccent(seed, if (dark) neutralCard else neutralPage)
        }
        val activeContainer = lerp(accent, if (dark) Color(0xFF0F1216) else Color.White, if (dark) 0.78f else 0.88f)
        val onActiveContainer = readableAccent(activePrimary, activeContainer)
        val onPrimary = contrastForeground(activePrimary)
        (if (dark) DarkColorScheme else LightColorScheme).copy(
            primary = activePrimary,
            onPrimary = onPrimary,
            primaryContainer = activeContainer,
            onPrimaryContainer = onActiveContainer,
            secondary = activePrimary,
            onSecondary = onPrimary,
            secondaryContainer = activeContainer,
            onSecondaryContainer = onActiveContainer,
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAppearance provides settings,
        LocalGatewayDark provides dark,
        LocalSetAppearance provides { next ->
            val previous = state.value
            state.value = next
            prefs.edit().putInt("mode", next.mode).putBoolean("dynamic", next.dynamic)
                .putInt("accent", next.accent).putBoolean("amoled", next.amoled).putBoolean("blur", next.blur).putInt("key_color", next.keyColor)
                .putString("palette", next.palette).putBoolean("spec2025", next.spec2025).putBoolean("floating", next.floating)
                .putBoolean("coui", next.coui).putBoolean("show_badge", next.showBadge)
                .putString("card_order", next.cardOrder.joinToString(",") { it.name })
                .putLong("wallpaper_revision", next.wallpaper).putInt("wallpaper_opacity", next.wallpaperOpacity)
                .putString("font", next.font).putLong("font_revision", next.fontRevision)
                .putString("dashboard_layout", next.dashboardLayout.name)
                .putBoolean("material", next.material).putBoolean("aesthetic_v2_migrated", true).apply()
            if (previous.wallpaper != 0L && next.wallpaper == 0L) GatewayAsset.WALLPAPER.file(context).delete()
            if (previous.fontRevision != 0L && next.fontRevision == 0L) GatewayAsset.FONT.file(context).delete()
        }
    ) {
        top.yukonga.miuix.kmp.theme.MiuixTheme(
            controller = top.yukonga.miuix.kmp.theme.ThemeController(
                if (dark) top.yukonga.miuix.kmp.theme.ColorSchemeMode.MonetDark else top.yukonga.miuix.kmp.theme.ColorSchemeMode.MonetLight,
                keyColor = if (settings.dynamic) colorScheme.primary else accent,
                isDark = dark,
                paletteStyle = runCatching { top.yukonga.miuix.kmp.theme.ThemePaletteStyle.valueOf(settings.palette) }
                    .getOrDefault(top.yukonga.miuix.kmp.theme.ThemePaletteStyle.TonalSpot),
                colorSpec = if (settings.spec2025) top.yukonga.miuix.kmp.theme.ThemeColorSpec.Spec2025
                    else top.yukonga.miuix.kmp.theme.ThemeColorSpec.Spec2021
            )
        ) {
            val generated = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
            val neutralText = if (dark) Color(0xFFE8E4D8) else Color(0xFF1A1E26)
            val miuix = generated.copy(
                primary = colorScheme.primary,
                surface = neutralPage,
                background = neutralPage,
                surfaceContainer = neutralCard,
                surfaceVariant = neutralCard,
                onBackground = neutralText,
                onSurface = neutralText,
                onSurfaceContainer = neutralText
            )
            top.yukonga.miuix.kmp.theme.MiuixTheme(colors = miuix) {
            MaterialTheme(typography = gatewayTypography(settings), shapes = androidx.compose.material3.Shapes(
                extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10),
                small = androidx.compose.foundation.shape.RoundedCornerShape(14),
                medium = androidx.compose.foundation.shape.RoundedCornerShape(20),
                large = androidx.compose.foundation.shape.RoundedCornerShape(28),
                extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(36)
            ), colorScheme = colorScheme.copy(
                background = neutralPage,
                surface = neutralCard,
                surfaceBright = neutralCard,
                surfaceContainer = neutralPage,
                outlineVariant = if (dark) Color(0xFF26303E) else Color(0xFFE3DAC6),
                onBackground = neutralText,
                onSurface = neutralText,
                onSurfaceVariant = if (dark) Color(0xFFA8A294) else Color(0xFF6B6557)
            )) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides neutralText,
                    top.yukonga.miuix.kmp.theme.LocalContentColor provides neutralText,
                    content = content
                )
            }
            }
        }
    }
}

// ===== 2026 redesign tokens: Ink & Amber =====
val InkNavy = Color(0xFF0E2A47)
val InkNavyDeep = Color(0xFF081C33)
val AmberAccent = Color(0xFFF2A900)
val AmberSoft = Color(0xFFFFE3A3)
val WarmPaper = Color(0xFFF5F1E8)
val SuccessGreen = Color(0xFF1B7A5A)
