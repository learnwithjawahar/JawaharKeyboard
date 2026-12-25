package com.custom.rainbowwavekeyboard

/** Unicode fancy font transformer (works across WhatsApp, Instagram, YouTube, etc. — leaves Devanagari untouched). */
enum class FontStyle(val label: String, val preview: String) {
    NORMAL("Normal", "Abc"),
    BOLD("Bold", "𝐀𝐛𝐜"),
    ITALIC("Italic", "𝐴𝑏𝑐"),
    BOLD_ITALIC("Bold Italic", "𝑨𝒃𝒄"),
    SANS_BOLD("Sans Bold", "𝗔𝗯𝗰"),
    SANS_ITALIC("Sans Italic", "𝘈𝘣𝘤"),
    SCRIPT("Script", "𝒜𝒷𝒸"),
    BOLD_SCRIPT("Fancy", "𝓐𝓫𝓬"),
    DOUBLE_STRUCK("Outline", "𝔸𝕓𝕔"),
    MONOSPACE("Mono", "𝙰𝚋𝚌"),
    FRAKTUR("Gothic", "𝔄𝔟𝔠"),
    BUBBLE("Bubble", "Ⓐⓑⓒ"),
    WIDE("Wide", "Ａｂｃ"),
    SMALL_CAPS("Small", "ᴀʙᴄ");

    fun transform(input: String): String {
        if (this == NORMAL || input.isEmpty()) return input
        val sb = StringBuilder(input.length * 2)
        for (ch in input) sb.append(mapChar(ch))
        return sb.toString()
    }

    private fun cp(codePoint: Int): String = String(Character.toChars(codePoint))

    private fun mapChar(c: Char): String = when (this) {
        NORMAL -> c.toString()
        BOLD -> when (c) {
            in 'A'..'Z' -> cp(0x1D400 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D41A + (c - 'a'))
            in '0'..'9' -> cp(0x1D7CE + (c - '0'))
            else -> c.toString()
        }
        ITALIC -> when (c) {
            in 'A'..'Z' -> cp(0x1D434 + (c - 'A'))
            'h' -> "\u210E"
            in 'a'..'z' -> cp(0x1D44E + (c - 'a'))
            else -> c.toString()
        }
        BOLD_ITALIC -> when (c) {
            in 'A'..'Z' -> cp(0x1D468 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D482 + (c - 'a'))
            else -> c.toString()
        }
        SANS_BOLD -> when (c) {
            in 'A'..'Z' -> cp(0x1D5D4 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D5EE + (c - 'a'))
            in '0'..'9' -> cp(0x1D7EC + (c - '0'))
            else -> c.toString()
        }
        SANS_ITALIC -> when (c) {
            in 'A'..'Z' -> cp(0x1D608 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D622 + (c - 'a'))
            else -> c.toString()
        }
        SCRIPT -> when (c) {
            'B' -> "ℬ"; 'E' -> "ℰ"; 'F' -> "ℱ"; 'H' -> "ℋ"; 'I' -> "ℐ"; 'L' -> "ℒ"; 'M' -> "ℳ"; 'R' -> "ℛ"
            'e' -> "ℯ"; 'g' -> "ℊ"; 'o' -> "ℴ"
            in 'A'..'Z' -> cp(0x1D49C + (c - 'A'))
            in 'a'..'z' -> cp(0x1D4B6 + (c - 'a'))
            else -> c.toString()
        }
        BOLD_SCRIPT -> when (c) {
            in 'A'..'Z' -> cp(0x1D4D0 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D4EA + (c - 'a'))
            else -> c.toString()
        }
        DOUBLE_STRUCK -> when (c) {
            'C' -> "ℂ"; 'H' -> "ℍ"; 'N' -> "ℕ"; 'P' -> "ℙ"; 'Q' -> "ℚ"; 'R' -> "ℝ"; 'Z' -> "ℤ"
            in 'A'..'Z' -> cp(0x1D538 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D552 + (c - 'a'))
            in '0'..'9' -> cp(0x1D7D8 + (c - '0'))
            else -> c.toString()
        }
        MONOSPACE -> when (c) {
            in 'A'..'Z' -> cp(0x1D670 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D68A + (c - 'a'))
            in '0'..'9' -> cp(0x1D7F6 + (c - '0'))
            else -> c.toString()
        }
        FRAKTUR -> when (c) {
            'C' -> "ℭ"; 'H' -> "ℌ"; 'I' -> "ℑ"; 'R' -> "ℜ"; 'Z' -> "ℨ"
            in 'A'..'Z' -> cp(0x1D504 + (c - 'A'))
            in 'a'..'z' -> cp(0x1D51E + (c - 'a'))
            else -> c.toString()
        }
        BUBBLE -> when (c) {
            in 'A'..'Z' -> cp(0x24B6 + (c - 'A'))
            in 'a'..'z' -> cp(0x24D0 + (c - 'a'))
            '0' -> "⓪"
            in '1'..'9' -> cp(0x2460 + (c - '1'))
            else -> c.toString()
        }
        WIDE -> when (c) {
            in '!'..'~' -> cp(0xFF01 + (c - '!'))
            ' ' -> "\u3000"
            else -> c.toString()
        }
        SMALL_CAPS -> {
            val idx = if (c in 'A'..'Z') c - 'A' else if (c in 'a'..'z') c - 'a' else -1
            if (idx in 0..25) SMALL_CAPS_MAP[idx].toString() else c.toString()
        }
    }

    companion object {
        private const val SMALL_CAPS_MAP = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ"
    }
}
