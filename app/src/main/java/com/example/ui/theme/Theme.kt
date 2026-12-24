package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class ArfinThemeOption(
    val id: String,
    val name: String,
    val category: String,
    val primary: Color,
    val secondary: Color,
    val bgLight: Color,
    val bgDark: Color
)

object ArfinThemeCatalog {
    val allThemes: List<ArfinThemeOption> = listOf(
        // 1-11: Ocean & Cyber Blues
        ArfinThemeOption("Cyan", "Sky Cyan", "Ocean", Color(0xFF2196F3), Color(0xFF00BCD4), Color(0xFFEAF4FF), Color(0xFF081421)),
        ArfinThemeOption("Sapphire", "Royal Sapphire", "Ocean", Color(0xFF1D4ED8), Color(0xFF38BDF8), Color(0xFFEFF6FF), Color(0xFF091124)),
        ArfinThemeOption("Arctic", "Arctic Ice", "Ocean", Color(0xFF0284C7), Color(0xFF67E8F9), Color(0xFFF0F9FF), Color(0xFF061520)),
        ArfinThemeOption("DeepSea", "Deep Sea", "Ocean", Color(0xFF0F766E), Color(0xFF2DD4BF), Color(0xFFF0FDFA), Color(0xFF051817)),
        ArfinThemeOption("Cobalt", "Neon Cobalt", "Ocean", Color(0xFF2563EB), Color(0xFF60A5FA), Color(0xFFEFF6FF), Color(0xFF070E20)),
        ArfinThemeOption("Glacier", "Glacier Blue", "Ocean", Color(0xFF0EA5E9), Color(0xFFBAE6FD), Color(0xFFF0F9FF), Color(0xFF081523)),
        ArfinThemeOption("Lagoon", "Blue Lagoon", "Ocean", Color(0xFF0891B2), Color(0xFF22D3EE), Color(0xFFECFEFF), Color(0xFF06171C)),
        ArfinThemeOption("Midnight", "Midnight Navy", "Ocean", Color(0xFF3B82F6), Color(0xFF818CF8), Color(0xFFEEF2FF), Color(0xFF050A18)),
        ArfinThemeOption("Aero", "Aero Steel", "Ocean", Color(0xFF475569), Color(0xFF38BDF8), Color(0xFFF1F5F9), Color(0xFF0B1120)),
        ArfinThemeOption("Aqua", "Crystal Aqua", "Ocean", Color(0xFF06B6D4), Color(0xFF34D399), Color(0xFFECFEFF), Color(0xFF05161A)),
        ArfinThemeOption("Nord", "Nord Frost", "Ocean", Color(0xFF5E81AC), Color(0xFF88C0D0), Color(0xFFECEFF4), Color(0xFF141821)),

        // 12-22: Emerald, Forest & Nature
        ArfinThemeOption("Emerald", "Emerald Pulse", "Nature", Color(0xFF10B981), Color(0xFF34D399), Color(0xFFECFDF5), Color(0xFF061A12)),
        ArfinThemeOption("Mint", "Fresh Mint", "Nature", Color(0xFF059669), Color(0xFF6EE7B7), Color(0xFFECFDF5), Color(0xFF051912)),
        ArfinThemeOption("Forest", "Pine Forest", "Nature", Color(0xFF15803D), Color(0xFF4ADE80), Color(0xFFF0FDF4), Color(0xFF07190E)),
        ArfinThemeOption("Lime", "Electric Lime", "Nature", Color(0xFF65A30D), Color(0xFFA3E635), Color(0xFFF7FEE7), Color(0xFF101A05)),
        ArfinThemeOption("Jade", "Imperial Jade", "Nature", Color(0xFF0D9488), Color(0xFF5EEAD4), Color(0xFFF0FDFA), Color(0xFF051816)),
        ArfinThemeOption("Sage", "Calm Sage", "Nature", Color(0xFF4D7C0F), Color(0xFF84CC16), Color(0xFFF7FEE7), Color(0xFF0E1608)),
        ArfinThemeOption("Olive", "Olive Garden", "Nature", Color(0xFF6B8E23), Color(0xFF9ACD32), Color(0xFFF6FBE9), Color(0xFF111608)),
        ArfinThemeOption("Moss", "Velvet Moss", "Nature", Color(0xFF16A34A), Color(0xFF22C55E), Color(0xFFF0FDF4), Color(0xFF071A0E)),
        ArfinThemeOption("Breeze", "Spring Breeze", "Nature", Color(0xFF14B8A6), Color(0xFF38BDF8), Color(0xFFF0FDFA), Color(0xFF06181A)),
        ArfinThemeOption("Matcha", "Soft Matcha", "Nature", Color(0xFF3F6212), Color(0xFFBEF264), Color(0xFFF7FEE7), Color(0xFF0F1707)),
        ArfinThemeOption("Tropical", "Tropical Leaf", "Nature", Color(0xFF047857), Color(0xFF2DD4BF), Color(0xFFECFDF5), Color(0xFF041711)),

        // 23-33: Violet, Sakura & Neon
        ArfinThemeOption("Indigo", "Cosmic Indigo", "Neon", Color(0xFF6366F1), Color(0xFFA5B4FC), Color(0xFFEEF2FF), Color(0xFF0B0C22)),
        ArfinThemeOption("Violet", "Royal Violet", "Neon", Color(0xFF7C3AED), Color(0xFFC084FC), Color(0xFFF5F3FF), Color(0xFF120822)),
        ArfinThemeOption("Lavender", "Soft Lavender", "Neon", Color(0xFF8B5CF6), Color(0xFFD8B4FE), Color(0xFFF5F3FF), Color(0xFF140D26)),
        ArfinThemeOption("Sakura", "Sakura Blossom", "Neon", Color(0xFFEC4899), Color(0xFFF9A8D4), Color(0xFFFDF2F8), Color(0xFF210916)),
        ArfinThemeOption("Rose", "Velvet Rose", "Neon", Color(0xFFE11D48), Color(0xFFFB7185), Color(0xFFFFF1F2), Color(0xFF210810)),
        ArfinThemeOption("Magenta", "Neon Magenta", "Neon", Color(0xFFC026D3), Color(0xFFE879F9), Color(0xFFFDF4FF), Color(0xFF1D0722)),
        ArfinThemeOption("Orchid", "Night Orchid", "Neon", Color(0xFFA855F7), Color(0xFFEC4899), Color(0xFFFAF5FF), Color(0xFF170824)),
        ArfinThemeOption("Cyberpunk", "Cyberpunk 2099", "Neon", Color(0xFFD946EF), Color(0xFF06B6D4), Color(0xFFFAF5FF), Color(0xFF0F0620)),
        ArfinThemeOption("Dracula", "Dracula Glow", "Neon", Color(0xFFBD93F9), Color(0xFFFF79C6), Color(0xFFF8F6FF), Color(0xFF191A2A)),
        ArfinThemeOption("Berry", "Wild Berry", "Neon", Color(0xFFBE185D), Color(0xFFF472B6), Color(0xFFFDF2F8), Color(0xFF200713)),
        ArfinThemeOption("Iris", "Digital Iris", "Neon", Color(0xFF4F46E5), Color(0xFF38BDF8), Color(0xFFEEF2FF), Color(0xFF090B24)),

        // 34-44: Sunset, Gold, Crimson & Classic
        ArfinThemeOption("Amber", "Solar Amber", "Warm", Color(0xFFF59E0B), Color(0xFFFCD34D), Color(0xFFFFFBEB), Color(0xFF1F1605)),
        ArfinThemeOption("Gold", "Luxury Gold", "Warm", Color(0xFFD97706), Color(0xFFFBBF24), Color(0xFFFFFBEB), Color(0xFF1C1304)),
        ArfinThemeOption("Sunflower", "Sunflower Gold", "Warm", Color(0xFFEAB308), Color(0xFFFACC15), Color(0xFFFEFCE8), Color(0xFF1E1A04)),
        ArfinThemeOption("Sunset", "Tropical Sunset", "Warm", Color(0xFFF97316), Color(0xFFFB7185), Color(0xFFFFF7ED), Color(0xFF220E06)),
        ArfinThemeOption("Coral", "Warm Coral", "Warm", Color(0xFFEA580C), Color(0xFFFDBA74), Color(0xFFFFF7ED), Color(0xFF200D06)),
        ArfinThemeOption("Crimson", "Crimson Fire", "Warm", Color(0xFFDC2626), Color(0xFFF87171), Color(0xFFFEF2F2), Color(0xFF210707)),
        ArfinThemeOption("Ruby", "Ruby Noir", "Warm", Color(0xFFB91C1C), Color(0xFFFB7185), Color(0xFFFEF2F2), Color(0xFF1D0608)),
        ArfinThemeOption("Copper", "Burnished Copper", "Warm", Color(0xFFC2410C), Color(0xFFF59E0B), Color(0xFFFFF7ED), Color(0xFF1F0D05)),
        ArfinThemeOption("Sepia", "Classic Sepia", "Warm", Color(0xFF92400E), Color(0xFFD97706), Color(0xFFFEF3C7), Color(0xFF1A120B)),
        ArfinThemeOption("Graphite", "Minimal Graphite", "Warm", Color(0xFF334155), Color(0xFF94A3B8), Color(0xFFF8FAFC), Color(0xFF0A0A0C)),
        ArfinThemeOption("Obsidian", "Pure Obsidian", "Warm", Color(0xFF64748B), Color(0xFF38BDF8), Color(0xFFF1F5F9), Color(0xFF000000))
    )

    fun resolve(accentTheme: String): ArfinThemeOption =
        allThemes.firstOrNull { it.id.equals(accentTheme, ignoreCase = true) || it.name.equals(accentTheme, ignoreCase = true) }
            ?: allThemes.first()
}

val ArfinShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp)
)

@Composable
fun ArfinAiTheme(
    themeMode: String = "Light",
    accentTheme: String = "Cyan",
    content: @Composable () -> Unit
) {
    val isAmoledBlack = themeMode.equals("Black", ignoreCase = true)
    val useDark = when {
        isAmoledBlack -> true
        themeMode.equals("Dark", ignoreCase = true) -> true
        themeMode.equals("System", ignoreCase = true) -> isSystemInDarkTheme()
        else -> false
    }

    val opt = ArfinThemeCatalog.resolve(accentTheme)

    val colorScheme = if (useDark) {
        val bg = if (isAmoledBlack) Color(0xFF000000) else opt.bgDark.copy(
            red = (opt.bgDark.red * 0.72f).coerceIn(0f, 1f),
            green = (opt.bgDark.green * 0.72f).coerceIn(0f, 1f),
            blue = (opt.bgDark.blue * 0.78f).coerceIn(0f, 1f)
        )
        val surface = if (isAmoledBlack) Color(0xFF0A0B10) else Color(
            red = (opt.bgDark.red + 0.045f).coerceIn(0f, 1f),
            green = (opt.bgDark.green + 0.05f).coerceIn(0f, 1f),
            blue = (opt.bgDark.blue + 0.08f).coerceIn(0f, 1f)
        )
        val surfaceVar = if (isAmoledBlack) Color(0xFF14161F) else Color(
            red = (opt.bgDark.red + 0.085f).coerceIn(0f, 1f),
            green = (opt.bgDark.green + 0.095f).coerceIn(0f, 1f),
            blue = (opt.bgDark.blue + 0.14f).coerceIn(0f, 1f)
        )
        val surfaceHighest = if (isAmoledBlack) Color(0xFF1C202B) else Color(
            red = (opt.bgDark.red + 0.12f).coerceIn(0f, 1f),
            green = (opt.bgDark.green + 0.135f).coerceIn(0f, 1f),
            blue = (opt.bgDark.blue + 0.19f).coerceIn(0f, 1f)
        )
        val glowBorder = if (isAmoledBlack) opt.primary.copy(alpha = 0.28f) else opt.secondary.copy(alpha = 0.26f)
        darkColorScheme(
            primary = opt.primary,
            onPrimary = Color.White,
            primaryContainer = opt.primary.copy(alpha = 0.22f),
            onPrimaryContainer = opt.secondary,
            secondary = opt.secondary,
            onSecondary = Color(0xFF05080F),
            secondaryContainer = surfaceVar,
            onSecondaryContainer = TextPrimaryDark,
            tertiary = opt.secondary,
            background = bg,
            onBackground = TextPrimaryDark,
            surface = surface,
            onSurface = TextPrimaryDark,
            surfaceVariant = surfaceVar,
            onSurfaceVariant = TextSecondaryDark,
            surfaceContainerLowest = bg,
            surfaceContainerLow = surface,
            surfaceContainer = surface,
            surfaceContainerHigh = surfaceVar,
            surfaceContainerHighest = surfaceHighest,
            outline = glowBorder,
            outlineVariant = if (isAmoledBlack) Color(0xFF232836) else ArfinBorderDark.copy(alpha = 0.72f),
            error = ArfinCoral
        )
    } else {
        lightColorScheme(
            primary = opt.primary,
            onPrimary = Color.White,
            primaryContainer = opt.primary.copy(alpha = 0.14f),
            onPrimaryContainer = MayaNavyText,
            secondary = opt.secondary,
            onSecondary = Color.White,
            secondaryContainer = MayaCardElevated,
            onSecondaryContainer = MayaNavyText,
            tertiary = opt.secondary,
            background = opt.bgLight,
            onBackground = MayaNavyText,
            surface = Color.White,
            onSurface = MayaNavyText,
            surfaceVariant = MayaRecessedBg,
            onSurfaceVariant = MayaSlateText,
            outline = MayaBorderSoft,
            error = ArfinCoral
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ArfinShapes,
        content = content
    )
}
