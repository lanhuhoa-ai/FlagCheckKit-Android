package com.flagcheck.kit

import android.content.Context
import android.content.res.Configuration
import android.util.TypedValue
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/** How the agent looks inside your app. */
sealed interface FlagCheckTheme {
    /**
     * Picks up your app's look automatically: your Activity theme's primary color, background and
     * light or dark mode, or your Compose `MaterialTheme` when you use [FlagCheckAgentSheet].
     */
    data object AutoMatchParentApp : FlagCheckTheme

    /** FlagCheck's own dark look. */
    data object FlagCheck : FlagCheckTheme

    /** Full control. Colors are ARGB ints, for example `0xFF6750A4.toInt()`. */
    data class Custom(
        val accent: Int,
        val background: Int? = null,
        val surface: Int? = null,
        val dark: Boolean? = null,
        val cornerRadiusDp: Int = 20,
    ) : FlagCheckTheme
}

internal data class ResolvedTheme(val colors: ColorScheme, val cornerRadiusDp: Int = 20) {
    val positive = Color(0xFF2E9E5B)
    val caution = Color(0xFFD98A00)
    val danger = Color(0xFFD64545)

    fun scoreColor(score: Int): Color = if (score >= 70) positive else if (score >= 40) caution else danger
}

internal object ThemeResolver {
    /** From a classic Activity theme (XML). */
    fun fromContext(theme: FlagCheckTheme, context: Context, forceDark: Boolean? = null, radius: Int = 20): ResolvedTheme = when (theme) {
        FlagCheckTheme.AutoMatchParentApp -> {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val accent = context.themeColor(android.R.attr.colorPrimary) ?: context.themeColor(android.R.attr.colorAccent)
            val background = context.themeColor(android.R.attr.colorBackground)
            // Trust the theme's own background to decide light or dark when it has one.
            val hostDark = background?.let { Color(it).luminance() < 0.5f } ?: night
            if (forceDark != null && forceDark != hostDark) {
                // The saved setting asks for the other mode: keep the host's accent, use standard surfaces.
                build(accent?.let { Color(it) }, null, null, forceDark, radius)
            } else {
                build(accent?.let { Color(it) }, background?.let { Color(it) }, null, hostDark, radius)
            }
        }
        else -> fixed(theme, radius.takeIf { theme is FlagCheckTheme.FlagCheck })
    }

    /** From the host's Compose MaterialTheme. */
    @Composable
    fun fromCompose(theme: FlagCheckTheme, radius: Int = 20): ResolvedTheme = when (theme) {
        FlagCheckTheme.AutoMatchParentApp -> ResolvedTheme(MaterialTheme.colorScheme, radius)
        else -> fixed(theme, radius.takeIf { theme is FlagCheckTheme.FlagCheck })
    }

    private fun fixed(theme: FlagCheckTheme, radiusOverride: Int? = null): ResolvedTheme = when (theme) {
        is FlagCheckTheme.Custom -> {
            val background = theme.background?.let { Color(it) }
            val dark = theme.dark ?: (background?.let { it.luminance() < 0.5f } ?: false)
            build(Color(theme.accent), background, theme.surface?.let { Color(it) }, dark, theme.cornerRadiusDp)
        }
        else -> build(Color(0xFFFF5C85), Color(0xFF0D0D17), Color(0xFF1B1B25), true, 20)
    }.let { resolved -> if (theme is FlagCheckTheme.FlagCheck && radiusOverride != null) resolved.copy(cornerRadiusDp = radiusOverride) else resolved }

    private fun build(accent: Color?, background: Color?, surface: Color?, dark: Boolean, radius: Int): ResolvedTheme {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        val primary = accent ?: base.primary
        val bg = background ?: base.background
        val onBg = if (bg.luminance() > 0.5f) Color(0xFF1B1B1F) else Color(0xFFF2F2F5)
        val card = surface ?: onBg.copy(alpha = if (dark) 0.08f else 0.05f).compositeOver(bg)
        return ResolvedTheme(
            base.copy(
                primary = primary,
                onPrimary = if (primary.luminance() > 0.6f) Color.Black else Color.White,
                background = bg,
                onBackground = onBg,
                surface = bg,
                onSurface = onBg,
                surfaceVariant = card,
                onSurfaceVariant = onBg.copy(alpha = 0.68f),
                outline = onBg.copy(alpha = 0.18f),
            ),
            radius,
        )
    }

    private fun Context.themeColor(attr: Int): Int? {
        val value = TypedValue()
        if (!theme.resolveAttribute(attr, value, true)) return null
        return when {
            value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT -> value.data
            value.resourceId != 0 -> runCatching { getColor(value.resourceId) }.getOrNull()
            else -> null
        }
    }
}
