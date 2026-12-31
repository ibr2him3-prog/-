package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// Warm Editorial Stationery Palette matching launcher icon (#0E4E4D)
val TealPrimary = Color(0xFF0E4E4D)
val TealOnPrimary = Color(0xFFFAF7F2)
val TealPrimaryContainer = Color(0xFFCFE3DF)
val TealOnPrimaryContainer = Color(0xFF072B2A)

val AmberSecondary = Color(0xFFC98A1C)
val AmberOnSecondary = Color(0xFFFFFFFF)
val AmberSecondaryContainer = Color(0xFFFBE9C6)
val AmberOnSecondaryContainer = Color(0xFF3E2600)

val TerracottaAlert = Color(0xFFB83B35)
val TerracottaOnAlert = Color(0xFFFFFFFF)
val TerracottaAlertContainer = Color(0xFFFBE2DF)
val TerracottaOnAlertContainer = Color(0xFF410E0B)

val ParchmentBackground = Color(0xFFFAF7F2)
val CrispPaperSurface = Color(0xFFFFFDF9)
val LinenSurfaceVariant = Color(0xFFF2EDE4)
val WarmStoneOutline = Color(0xFF817A70)
val WarmStoneOutlineVariant = Color(0xFFE2DAD0)
val DeepInk = Color(0xFF182322)
val MutedSlate = Color(0xFF52605E)

// Dark mode palette
val DarkCanvas = Color(0xFF0D1514)
val DarkSurface = Color(0xFF15201F)
val DarkSurfaceVariant = Color(0xFF202F2D)
val DarkTealPrimary = Color(0xFF6BC4BE)
val DarkOnTealPrimary = Color(0xFF062C2B)
val DarkTealContainer = Color(0xFF174543)
val DarkOnTealContainer = Color(0xFFCFE3DF)
val DarkAmberSecondary = Color(0xFFF5B747)
val DarkAmberContainer = Color(0xFF4E3405)
val DarkAlert = Color(0xFFFF8980)
val DarkAlertContainer = Color(0xFF5D1B17)
val DarkInk = Color(0xFFF2EFE9)
val DarkMuted = Color(0xFFA8B5B3)
val DarkOutlineVariant = Color(0xFF2C3B39)

data class NoteSwatch(
    val nameAr: String,
    val hex: String,
)

object NoteColorPalette {
    const val DEFAULT_HEX = "#FAF7F2"

    val swatches: List<NoteSwatch> = listOf(
        NoteSwatch("عاجي", "#FAF7F2"),
        NoteSwatch("مريمي", "#DCEAE3"),
        NoteSwatch("عنبر", "#FCE8C3"),
        NoteSwatch("مرجاني", "#F8DCD4"),
        NoteSwatch("سماوي", "#DCE8F4"),
        NoteSwatch("خزامى", "#E8E1F4"),
        NoteSwatch("وردي", "#F9DCE6"),
        NoteSwatch("نعناع", "#D6EFEA"),
        NoteSwatch("مشمشي", "#FDE4CE"),
        NoteSwatch("ليموني", "#F3F0C8"),
        NoteSwatch("حجري", "#E7ECEB"),
        NoteSwatch("أخضر داكن", "#164A48"),
    )

    fun parseColor(hex: String): Color {
        return try {
            val cleaned = hex.trim().removePrefix("#")
            val parsed = cleaned.toLong(16)
            Color(0xFF000000L or parsed)
        } catch (_: Exception) {
            ParchmentBackground
        }
    }

    fun toHex(color: Color): String {
        val r = (color.red * 255f).toInt().coerceIn(0, 255)
        val g = (color.green * 255f).toInt().coerceIn(0, 255)
        val b = (color.blue * 255f).toInt().coerceIn(0, 255)
        return String.format("#%02X%02X%02X", r, g, b)
    }

    fun isValidHex(hex: String): Boolean = Regex("^#[0-9A-Fa-f]{6}$").matches(hex)

    /** Ensures crisp readability on ANY custom color chosen by the user. */
    fun contentColorFor(background: Color): Color =
        if (background.luminance() > 0.36f) Color(0xFF182322) else Color(0xFFFAF7F2)

    fun secondaryContentColorFor(background: Color): Color =
        if (background.luminance() > 0.36f) Color(0xFF475654) else Color(0xFFD5DFDD)

    fun subtleOverlayFor(background: Color): Color =
        if (background.luminance() > 0.36f) Color(0x140E4E4D) else Color(0x26FFFFFF)

    fun borderColorFor(background: Color): Color =
        if (background.luminance() > 0.36f) Color(0x1F182322) else Color(0x33FFFFFF)
}
