package cn.byr.bbs.byrclient

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
internal data class ForumExtendedColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val subtleSurface: Color,
    val aiActionContainer: Color,
    val onAiActionContainer: Color,
)

private val LightExtendedColors = ForumExtendedColors(
    success = Color(0xFF226456),
    successContainer = Color(0xFFE8F5EE),
    warning = Color(0xFF855300),
    warningContainer = Color(0xFFFFF3D8),
    subtleSurface = Color(0xFFEDF1F5),
    aiActionContainer = Color(0xFF255DA8),
    onAiActionContainer = Color.White,
)

private val DarkExtendedColors = ForumExtendedColors(
    success = Color(0xFF8BD6B3),
    successContainer = Color(0xFF20352D),
    warning = Color(0xFFF3CB80),
    warningContainer = Color(0xFF372E21),
    subtleSurface = Color(0xFF242D38),
    aiActionContainer = Color(0xFFA8C8FF),
    onAiActionContainer = Color(0xFF142B4B),
)

private val NailongLightExtendedColors = LightExtendedColors.copy(
    subtleSurface = Color(0xFFFFF4D1),
    aiActionContainer = Color(0xFFFFD34F),
    onAiActionContainer = Color(0xFF30240B),
)

private val NailongDarkExtendedColors = DarkExtendedColors.copy(
    subtleSurface = Color(0xFF203428),
    aiActionContainer = Color(0xFF9CD98C),
    onAiActionContainer = Color(0xFF102015),
)

internal val LocalForumColors = staticCompositionLocalOf { LightExtendedColors }

/**
 * Full Material 3 color scheme mapped directly from the shared Go appearance
 * palettes in `core/appearance/palette.go`. Every surface, container, outline
 * and error slot is explicitly populated so no default Material purple leaks
 * into cards, dividers, chips, chat bubbles or bars.
 *
 * For light `nailong-yellow`, `primary` uses the high-contrast ink (`#694B00`,
 * >7:1 on white) instead of raw yellow (`#FFD34F`, 1.46:1 on white) so text
 * buttons, links, focus outlines and indicators stay WCAG AA/AAA legible.
 */
internal fun forumColorScheme(scheme: String, dark: Boolean): ColorScheme {
    if (scheme == "nailong-yellow") {
        return if (dark) {
            darkColorScheme(
                primary = Color(0xFFA8E8A5),
                onPrimary = Color(0xFF102015),
                primaryContainer = Color(0xFF274432),
                onPrimaryContainer = Color(0xFFA8E8A5),
                secondary = Color(0xFF9CD98C),
                onSecondary = Color(0xFF102015),
                secondaryContainer = Color(0xFF274432),
                onSecondaryContainer = Color(0xFFF1F6EE),
                tertiary = Color(0xFFF3CB80),
                onTertiary = Color(0xFF372E21),
                background = Color(0xFF193526),
                onBackground = Color(0xFFF1F6EE),
                surface = Color(0xFF0E1511),
                onSurface = Color(0xFFF1F6EE),
                surfaceVariant = Color(0xFF203428),
                onSurfaceVariant = Color(0xFFC0D2BF),
                surfaceContainerLowest = Color(0xFF0A100D),
                surfaceContainerLow = Color(0xFF121C16),
                surfaceContainer = Color(0xFF16251D),
                surfaceContainerHigh = Color(0xFF1F3227),
                surfaceContainerHighest = Color(0xFF2B4231),
                outline = Color(0xFF819C87),
                outlineVariant = Color(0xFF364D3D),
                error = Color(0xFFFFB4AA),
                onError = Color(0xFF382628),
                errorContainer = Color(0xFF382628),
                onErrorContainer = Color(0xFFFFB4AA),
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF694B00),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFFFE7A0),
                onPrimaryContainer = Color(0xFF30240B),
                secondary = Color(0xFF694B00),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFFFE7A0),
                onSecondaryContainer = Color(0xFF30240B),
                tertiary = Color(0xFF855300),
                onTertiary = Color.White,
                background = Color(0xFFFFF2BE),
                onBackground = Color(0xFF302814),
                surface = Color.White,
                onSurface = Color(0xFF302814),
                surfaceVariant = Color(0xFFFFF4D1),
                onSurfaceVariant = Color(0xFF5F553A),
                surfaceContainerLowest = Color.White,
                surfaceContainerLow = Color(0xFFFFFBF0),
                surfaceContainer = Color(0xFFFFF6D6),
                surfaceContainerHigh = Color(0xFFFFF0C0),
                surfaceContainerHighest = Color(0xFFFFE9AA),
                outline = Color(0xFF857347),
                outlineVariant = Color(0xFFE4D7A9),
                error = Color(0xFFA32D29),
                onError = Color.White,
                errorContainer = Color(0xFFFCECEA),
                onErrorContainer = Color(0xFFA32D29),
            )
        }
    }

    return if (dark) {
        val (primary, onPrimary, selection) = when (scheme) {
            "pine" -> Triple(Color(0xFF94D9B5), Color(0xFF142B20), Color(0xFF243E33))
            "plum" -> Triple(Color(0xFFD4B5F4), Color(0xFF2A1A3D), Color(0xFF3C2B49))
            else -> Triple(Color(0xFFA8C8FF), Color(0xFF142B4B), Color(0xFF253954))
        }
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = selection,
            onPrimaryContainer = primary,
            secondary = primary,
            onSecondary = onPrimary,
            secondaryContainer = selection,
            onSecondaryContainer = Color(0xFFEDF1F6),
            tertiary = Color(0xFF8BD6B3),
            onTertiary = Color(0xFF142B20),
            background = Color(0xFF12161C),
            onBackground = Color(0xFFEDF1F6),
            surface = Color(0xFF1A2028),
            onSurface = Color(0xFFEDF1F6),
            surfaceVariant = Color(0xFF242D38),
            onSurfaceVariant = Color(0xFFBECADB),
            surfaceContainerLowest = Color(0xFF12161C),
            surfaceContainerLow = Color(0xFF171C23),
            surfaceContainer = Color(0xFF1E252E),
            surfaceContainerHigh = Color(0xFF242D38),
            surfaceContainerHighest = Color(0xFF303B49),
            outline = Color(0xFF77879A),
            outlineVariant = Color(0xFF30394A),
            error = Color(0xFFFFB4AA),
            onError = Color(0xFF382628),
            errorContainer = Color(0xFF382628),
            onErrorContainer = Color(0xFFFFB4AA),
        )
    } else {
        val (primary, selection) = when (scheme) {
            "pine" -> Color(0xFF26654C) to Color(0xFFE3F1E9)
            "plum" -> Color(0xFF68468B) to Color(0xFFF0E8F8)
            else -> Color(0xFF255DA8) to Color(0xFFE5EFFD)
        }
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = selection,
            onPrimaryContainer = primary,
            secondary = primary,
            onSecondary = Color.White,
            secondaryContainer = selection,
            onSecondaryContainer = primary,
            tertiary = Color(0xFF226456),
            onTertiary = Color.White,
            background = Color(0xFFF4F6F8),
            onBackground = Color(0xFF18212D),
            surface = Color.White,
            onSurface = Color(0xFF18212D),
            surfaceVariant = Color(0xFFEDF1F5),
            onSurfaceVariant = Color(0xFF46566A),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF8FAFC),
            surfaceContainer = Color(0xFFF1F4F8),
            surfaceContainerHigh = Color(0xFFEDF1F5),
            surfaceContainerHighest = Color(0xFFE1E7EF),
            outline = Color(0xFF75859A),
            outlineVariant = Color(0xFFDCE3EB),
            error = Color(0xFFA32D29),
            onError = Color.White,
            errorContainer = Color(0xFFFCECEA),
            onErrorContainer = Color(0xFFA32D29),
        )
    }
}

/** Preview swatch shown in Settings for each selectable color scheme. */
internal fun forumSchemeSwatchColor(scheme: String, dark: Boolean): Color = when (scheme) {
    "pine" -> if (dark) Color(0xFF94D9B5) else Color(0xFF26654C)
    "plum" -> if (dark) Color(0xFFD4B5F4) else Color(0xFF68468B)
    "nailong-yellow" -> if (dark) Color(0xFF9CD98C) else Color(0xFFFFD34F)
    else -> if (dark) Color(0xFFA8C8FF) else Color(0xFF255DA8)
}

/**
 * Chinese-reading friendly typography scale aligned with the cross-platform
 * reading spec (`docs/客户端/跨端界面与阅读体验.md`): generous line heights for
 * dense CJK paragraphs and crisp title weights.
 */
internal val ForumTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    headlineSmall = TextStyle(
        fontSize = 21.sp,
        lineHeight = 29.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Medium,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
)

@Composable
internal fun ForumTheme(
    scheme: String,
    dark: Boolean,
    content: @Composable () -> Unit,
) {
    val extended = when {
        scheme == "nailong-yellow" && dark -> NailongDarkExtendedColors
        scheme == "nailong-yellow" -> NailongLightExtendedColors
        scheme == "pine" && dark -> DarkExtendedColors.copy(
            aiActionContainer = Color(0xFF94D9B5),
            onAiActionContainer = Color(0xFF142B20),
        )
        scheme == "pine" -> LightExtendedColors.copy(
            aiActionContainer = Color(0xFF26654C),
            onAiActionContainer = Color.White,
        )
        scheme == "plum" && dark -> DarkExtendedColors.copy(
            aiActionContainer = Color(0xFFD4B5F4),
            onAiActionContainer = Color(0xFF2A1A3D),
        )
        scheme == "plum" -> LightExtendedColors.copy(
            aiActionContainer = Color(0xFF68468B),
            onAiActionContainer = Color.White,
        )
        dark -> DarkExtendedColors
        else -> LightExtendedColors
    }
    CompositionLocalProvider(LocalForumColors provides extended) {
        MaterialTheme(
            colorScheme = forumColorScheme(scheme, dark),
            typography = ForumTypography,
            content = content,
        )
    }
}
