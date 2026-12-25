package io.github.richardyusan.a7znext.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.Settings

/** Colors and shapes that Material 3 has no roles for */
@Immutable
class Look(
    val isDark: Boolean,
    val isClassic: Boolean,
    /** background of the window */
    val window: Color,
    /** background of list, text fields */
    val field: Color,
    val card: Color,
    val border: Color,
    val gridLine: Color,
    val selection: Color,
    val focus: Color,
    val text: Color,
    val dimText: Color,
    val accent: Color,
    val onAccent: Color,
    val rootAccent: Color,
    val corner: Dp,
) {
    val shape = RoundedCornerShape(corner)
    val smallShape = RoundedCornerShape(if (isClassic) 2.dp else 10.dp)
}

private val zipLight = Look(
    isDark = false, isClassic = false,
    window = Color(0xFFFFF7EC), field = Color.White, card = Color.White, border = Color(0xFFEBDCC6), gridLine = Color(0xFFF3EADC),
    selection = Color(0xFFFFE3B3), focus = Color(0xFFE07800), text = Color(0xFF1B2140), dimText = Color(0xFF6A6C80),
    accent = Color(0xFFE07800), onAccent = Color.White, rootAccent = Color(0xFFC62828), corner = 18.dp,
)
private val zipDark = Look(
    isDark = true, isClassic = false,
    window = Color(0xFF14151C), field = Color(0xFF1D1F29), card = Color(0xFF1D1F29), border = Color(0xFF34374A), gridLine = Color(0xFF282B39),
    selection = Color(0xFF5A4215), focus = Color(0xFFFFB74D), text = Color(0xFFEDEEF6), dimText = Color(0xFFA5A8BC),
    accent = Color(0xFFFFB74D), onAccent = Color(0xFF2B1B00), rootAccent = Color(0xFFFF8A80), corner = 18.dp,
)
private val classicLight = Look(
    isDark = false, isClassic = true,
    window = Color(0xFFF0F0F0), field = Color.White, card = Color.White, border = Color(0xFFB4B4B4), gridLine = Color(0xFFE6E6E6),
    selection = Color(0xFFCCE8FF), focus = Color(0xFF0078D7), text = Color(0xFF000000), dimText = Color(0xFF5A5A5A),
    accent = Color(0xFF0067C0), onAccent = Color.White, rootAccent = Color(0xFFC62828), corner = 3.dp,
)
private val classicDark = Look(
    isDark = true, isClassic = true,
    window = Color(0xFF202020), field = Color(0xFF191919), card = Color(0xFF191919), border = Color(0xFF4A4A4A), gridLine = Color(0xFF2B2B2B),
    selection = Color(0xFF1F4B70), focus = Color(0xFF4CC2FF), text = Color(0xFFF2F2F2), dimText = Color(0xFFAFAFAF),
    accent = Color(0xFF4CC2FF), onAccent = Color(0xFF002033), rootAccent = Color(0xFFFF8A80), corner = 3.dp,
)

val LocalLook = staticCompositionLocalOf { zipLight }
val look: Look @Composable @ReadOnlyComposable get() = LocalLook.current

private fun dynamicLook(c: ColorScheme, dark: Boolean) = Look(
    isDark = dark, isClassic = false,
    window = c.surfaceContainer, field = c.surface, card = c.surface, border = c.outlineVariant,
    gridLine = c.outlineVariant.copy(alpha = .5f), selection = c.primaryContainer, focus = c.primary, text = c.onSurface,
    dimText = c.onSurfaceVariant, accent = c.primary, onAccent = c.onPrimary, rootAccent = c.error, corner = 18.dp,
)

private fun schemeOf(l: Look): ColorScheme {
    val base = if (l.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = l.accent, onPrimary = l.onAccent, primaryContainer = l.selection, onPrimaryContainer = l.text,
        secondary = l.accent, onSecondary = l.onAccent, secondaryContainer = l.selection, onSecondaryContainer = l.text,
        tertiary = l.accent, background = l.window, onBackground = l.text, surface = l.card, onSurface = l.text,
        surfaceVariant = l.window, onSurfaceVariant = l.dimText, surfaceTint = l.accent, outline = l.border, outlineVariant = l.border,
        surfaceContainerLowest = l.field, surfaceContainerLow = l.card, surfaceContainer = l.card,
        surfaceContainerHigh = l.card, surfaceContainerHighest = l.window,
    )
}

@Composable
fun AppTheme(app: App, content: @Composable () -> Unit) {
    val dark = isDarkTheme(app)
    val context = LocalContext.current
    val theme = app.settings.theme
    val dynamic = theme == Settings.Theme.SYSTEM && Build.VERSION.SDK_INT >= 31
    val l = remember(theme, dark, dynamic) {
        when {
            dynamic -> dynamicLook(if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context), dark)
            theme == Settings.Theme.CLASSIC -> if (dark) classicDark else classicLight
            else -> if (dark) zipDark else zipLight
        }
    }
    val scheme = remember(l) { schemeOf(l) }
    val shapes = remember(l) {
        Shapes(
            extraSmall = RoundedCornerShape(if (l.isClassic) 2.dp else 12.dp), small = l.smallShape,
            medium = l.shape, large = l.shape, extraLarge = RoundedCornerShape(if (l.isClassic) 4.dp else 24.dp),
        )
    }
    CompositionLocalProvider(
        LocalLook provides l,
        LocalLayoutDirection provides if (Lang.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        MaterialTheme(scheme, shapes, TYPOGRAPHY) {
            CompositionLocalProvider(LocalTextStyle provides TYPOGRAPHY.bodyLarge, content = content)
        }
    }
}

/** The lists of files need compact text */
private val TYPOGRAPHY = Typography().run {
    copy(bodyLarge = bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = bodyMedium.copy(letterSpacing = 0.sp), labelLarge = labelLarge.copy(letterSpacing = 0.sp))
}

@Composable
fun isDarkTheme(app: App): Boolean = when (app.settings.darkMode) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}
