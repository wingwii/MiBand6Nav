private fun buildDirectionToken(input: String): String {
        val lower = input.lowercase()
        val isRoundabout = lower.contains("vòng xoay") ||
                lower.contains("bùng binh") ||
                lower.contains("roundabout") ||
                lower.contains("lối ra") ||
                lower.contains("exit")

        if (isRoundabout) {
            val exitNum = parseRoundaboutExitNumber(lower)
            return if (exitNum != null) "↻$exitNum (O$exitNum)" else "↻ (O)"
        }

        return when {
            lower.contains("quay đầu") || lower.contains("u-turn") -> "↶ [U]"
            lower.contains("chếch sang trái") || lower.contains("slight left") || lower.contains("keep left") || lower.contains("giữ bên trái") -> "↖ <^"
            lower.contains("chếch sang phải") || lower.contains("slight right") || lower.contains("keep right") || lower.contains("giữ bên phải") -> "↗ ^>"
            lower.contains("rẽ trái") || lower.contains("ngoặt trái") || lower.contains("turn left") || lower.contains("sharp left") || lower.contains("bên trái") -> "↰ <--"
            lower.contains("rẽ phải") || lower.contains("ngoặt phải") || lower.contains("turn right") || lower.contains("sharp right") || lower.contains("bên phải") -> "↱ -->"
            lower.contains("đích") || lower.contains("điểm đến") || lower.contains("destination") -> "⚑ [*]"
            else -> "↑ ^"
        }
    }
