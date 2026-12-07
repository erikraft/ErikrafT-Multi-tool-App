package com.erikraft.desktop.ui;

import java.awt.Color;

/** Colour tokens mirroring the Android Material 3 dark/neon identity. */
public final class Theme {
    private Theme() {}

    public static final Color NEON_GREEN = new Color(0xFF39FF14);
    public static final Color NEON_CYAN = new Color(0xFF00F0FF);
    public static final Color NEON_MAGENTA = new Color(0xFFFF2BD6);
    public static final Color AMBER = new Color(0xFFFFB020);
    public static final Color RED = new Color(0xFFFF3B30);

    public static boolean dark = true;
    public static Color accent = NEON_GREEN;

    // Dark palette
    private static final Color D_BG = new Color(0xFF0E1116);
    private static final Color D_SURFACE = new Color(0xFF161B22);
    private static final Color D_SURFACE_HIGH = new Color(0xFF1E252E);
    private static final Color D_BORDER = new Color(0xFF2A333D);
    private static final Color D_TEXT = new Color(0xFFE6EDF3);
    private static final Color D_TEXT_DIM = new Color(0xFF9AA4AE);

    // Light palette
    private static final Color L_BG = new Color(0xFFF4F6FA);
    private static final Color L_SURFACE = new Color(0xFFFFFFFF);
    private static final Color L_SURFACE_HIGH = new Color(0xFFEAEEF4);
    private static final Color L_BORDER = new Color(0xFFD3DAE3);
    private static final Color L_TEXT = new Color(0xFF14181D);
    private static final Color L_TEXT_DIM = new Color(0xFF5A6169);

    public static Color background() { return dark ? D_BG : L_BG; }
    public static Color surface() { return dark ? D_SURFACE : L_SURFACE; }
    public static Color surfaceHigh() { return dark ? D_SURFACE_HIGH : L_SURFACE_HIGH; }
    public static Color border() { return dark ? D_BORDER : L_BORDER; }
    public static Color text() { return dark ? D_TEXT : L_TEXT; }
    public static Color textDim() { return dark ? D_TEXT_DIM : L_TEXT_DIM; }
    public static Color accent() { return accent; }
}
