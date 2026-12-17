package com.hjz.padagent;

/** 平板端主题调色盘：与手机端一一对应（随手机端同步切换）。 */
final class ThemePalette {
    final String name;
    final int top, mid, bot;
    final int card, stroke;
    final int text, sub;
    final int inputBg, inputStroke;
    final int accent, accent2, accent3;
    final int logText;
    final boolean dark;

    private ThemePalette(String name, int top, int mid, int bot, int card, int stroke,
                         int text, int sub, int inputBg, int inputStroke,
                         int accent, int accent2, int accent3, int logText, boolean dark) {
        this.name = name;
        this.top = top;
        this.mid = mid;
        this.bot = bot;
        this.card = card;
        this.stroke = stroke;
        this.text = text;
        this.sub = sub;
        this.inputBg = inputBg;
        this.inputStroke = inputStroke;
        this.accent = accent;
        this.accent2 = accent2;
        this.accent3 = accent3;
        this.logText = logText;
        this.dark = dark;
    }

    static final ThemePalette[] ALL = new ThemePalette[]{
            new ThemePalette("元气橙", 0xFFFFF3E0, 0xFFFFECF3, 0xFFE3F2FD,
                    0xFFFFFFFF, 0xFFF3E3DA, 0xFF1F2937, 0xFF4B5563,
                    0xFFF8FAFC, 0xFFE2E8F0, 0xFFFF6B4A, 0xFF3B82F6, 0xFF8B5CF6, 0xFF6B7280, false),
            new ThemePalette("薄荷夏", 0xFFE6FBF3, 0xFFDFF7F5, 0xFFE0F2FE,
                    0xFFFFFFFF, 0xFFD5EFE6, 0xFF1F2937, 0xFF4B5563,
                    0xFFF7FEFB, 0xFFCDEBDD, 0xFF0D9488, 0xFF0EA5E9, 0xFFF59E0B, 0xFF6B7280, false),
            new ThemePalette("樱花粉", 0xFFFFF0F6, 0xFFFDE7F3, 0xFFF3E8FF,
                    0xFFFFFFFF, 0xFFF6D9E7, 0xFF1F2937, 0xFF4B5563,
                    0xFFFFFAFD, 0xFFF3D3E3, 0xFFEC4899, 0xFFA855F7, 0xFFF59E0B, 0xFF6B7280, false),
            new ThemePalette("晴空蓝", 0xFFE0F2FE, 0xFFDBEAFE, 0xFFEDE9FE,
                    0xFFFFFFFF, 0xFFD6E2F5, 0xFF1F2937, 0xFF4B5563,
                    0xFFF7FAFF, 0xFFD3E0F0, 0xFF3B82F6, 0xFF6366F1, 0xFF06B6D4, 0xFF6B7280, false),
            new ThemePalette("柠檬气泡", 0xFFFEFCE8, 0xFFFEF9C3, 0xFFECFCCB,
                    0xFFFFFFFF, 0xFFEFE6C3, 0xFF1F2937, 0xFF4B5563,
                    0xFFFFFEF5, 0xFFEDE6C7, 0xFFF59E0B, 0xFF84CC16, 0xFF0EA5E9, 0xFF6B7280, false),
            new ThemePalette("葡萄汽水", 0xFFF3E8FF, 0xFFEDE9FE, 0xFFE0E7FF,
                    0xFFFFFFFF, 0xFFE4D9F5, 0xFF1F2937, 0xFF4B5563,
                    0xFFFBF8FF, 0xFFE2D7F2, 0xFF8B5CF6, 0xFF6366F1, 0xFFF472B6, 0xFF6B7280, false),
            new ThemePalette("暗夜霓虹", 0xFF0B0F17, 0xFF101624, 0xFF1E1B4B,
                    0xFF131A24, 0xFF1F2A3A, 0xFFE8EEF7, 0xFF8A97A8,
                    0xFF0E141D, 0xFF263447, 0xFF7C5CFF, 0xFF22D3EE, 0xFFF472B6, 0xFFA9B4C4, true)
    };

    static int clamp(int i) {
        return Math.max(0, Math.min(ALL.length - 1, i));
    }

    static int tint(int color, float alpha) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int a = Math.max(0, Math.min(255, (int) (alpha * 255f + 0.5f)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
