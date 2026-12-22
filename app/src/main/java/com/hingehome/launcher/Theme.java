package com.hingehome.launcher;

/** Original color sets for the menu. Pick one in Settings. */
public final class Theme {

    public static final int COUNT = 5;

    public final String name;
    public final int bgTop;
    public final int bgBottom;
    public final int stripe;
    public final int tile;
    public final int tileEdge;
    public final int folderTile;
    public final int accent;
    public final int text;
    public final int subText;
    public final int bar;
    public final int barText;
    public final int panel;

    private Theme(String name, int bgTop, int bgBottom, int stripe, int tile, int tileEdge,
                  int folderTile, int accent, int text, int subText, int bar, int barText, int panel) {
        this.name = name;
        this.bgTop = bgTop;
        this.bgBottom = bgBottom;
        this.stripe = stripe;
        this.tile = tile;
        this.tileEdge = tileEdge;
        this.folderTile = folderTile;
        this.accent = accent;
        this.text = text;
        this.subText = subText;
        this.bar = bar;
        this.barText = barText;
        this.panel = panel;
    }

    private static final Theme[] ALL = {
            new Theme("Cloud", 0xFFF4F6F9, 0xFFDCE3EC, 0x14FFFFFF, 0xFFFFFFFF, 0xFFC9D2DE,
                    0xFFE9EEF5, 0xFF2BA8E0, 0xFF2E3440, 0xFF6B7585, 0xF0FFFFFF, 0xFF3B4252, 0xF8FFFFFF),
            new Theme("Night", 0xFF22262E, 0xFF14171C, 0x0FFFFFFF, 0xFF343A45, 0xFF1C2027,
                    0xFF2B313B, 0xFF4FC3F7, 0xFFF1F3F6, 0xFFA9B1BD, 0xF02A2F38, 0xFFE6E9EE, 0xF8303641),
            new Theme("Coral", 0xFFFFF3EE, 0xFFFFD9CC, 0x18FFFFFF, 0xFFFFFFFF, 0xFFF0C4B4,
                    0xFFFFE8E0, 0xFFF0644B, 0xFF3D2B26, 0xFF8A6A60, 0xF0FFFFFF, 0xFF5A3A31, 0xF8FFFFFF),
            new Theme("Mint", 0xFFF0FAF5, 0xFFCFEFDF, 0x18FFFFFF, 0xFFFFFFFF, 0xFFB9DCCB,
                    0xFFE3F5EC, 0xFF21B07A, 0xFF22362D, 0xFF5E7A6D, 0xF0FFFFFF, 0xFF2D4A3D, 0xF8FFFFFF),
            new Theme("Grape", 0xFFF6F1FD, 0xFFE0D3F7, 0x18FFFFFF, 0xFFFFFFFF, 0xFFCDBDE8,
                    0xFFEDE4FA, 0xFF8A5CF0, 0xFF30264A, 0xFF73668F, 0xF0FFFFFF, 0xFF43356A, 0xF8FFFFFF),
    };

    public static Theme get(int index) {
        return ALL[((index % COUNT) + COUNT) % COUNT];
    }
}
