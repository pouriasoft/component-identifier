package ir.sabkhone.componentid;

/** Resistor band colors with digit, multiplier exponent and tolerance. */
public enum BandColor {
    BLACK("مشکی", 0, 0, -1, 0xFF1A1A1A),
    BROWN("قهوه‌ای", 1, 1, 1.0, 0xFF7B3F16),
    RED("قرمز", 2, 2, 2.0, 0xFFD32F2F),
    ORANGE("نارنجی", 3, 3, -1, 0xFFF57C00),
    YELLOW("زرد", 4, 4, -1, 0xFFFBC02D),
    GREEN("سبز", 5, 5, 0.5, 0xFF388E3C),
    BLUE("آبی", 6, 6, 0.25, 0xFF1976D2),
    VIOLET("بنفش", 7, 7, 0.1, 0xFF7B1FA2),
    GRAY("خاکستری", 8, 8, 0.05, 0xFF757575),
    WHITE("سفید", 9, 9, -1, 0xFFF5F5F5),
    GOLD("طلایی", -1, -1, 5.0, 0xFFC9A227),
    SILVER("نقره‌ای", -1, -2, 10.0, 0xFFBDBDBD),
    NONE("بدون نوار", -1, 0, 20.0, 0xFFD7CCC8);

    public final String faName;
    public final int digit;          // -1 = not a digit color
    public final int multiplierExp;  // value = digits * 10^exp
    public final double tolerancePct; // -1 = not a tolerance color
    public final int argb;           // reference color for UI + detection

    BandColor(String faName, int digit, int multiplierExp, double tolerancePct, int argb) {
        this.faName = faName;
        this.digit = digit;
        this.multiplierExp = multiplierExp;
        this.tolerancePct = tolerancePct;
        this.argb = argb;
    }

    public boolean isDigit() { return digit >= 0; }
    public boolean isTolerance() { return tolerancePct > 0; }

    /** Nearest band color to an RGB sample (weighted distance, gold/silver aware). */
    public static BandColor nearest(int r, int g, int b) {
        BandColor best = BLACK;
        double bestD = Double.MAX_VALUE;
        for (BandColor c : values()) {
            if (c == NONE) continue;
            int cr = (c.argb >> 16) & 0xFF, cg = (c.argb >> 8) & 0xFF, cb = c.argb & 0xFF;
            // redmean approximation
            double rm = (r + cr) / 2.0;
            double dr = r - cr, dg = g - cg, db = b - cb;
            double d = (2 + rm / 256) * dr * dr + 4 * dg * dg + (2 + (255 - rm) / 256) * db * db;
            if (d < bestD) { bestD = d; best = c; }
        }
        return best;
    }

    public static double distanceTo(BandColor c, int r, int g, int b) {
        int cr = (c.argb >> 16) & 0xFF, cg = (c.argb >> 8) & 0xFF, cb = c.argb & 0xFF;
        double rm = (r + cr) / 2.0;
        double dr = r - cr, dg = g - cg, db = b - cb;
        return Math.sqrt((2 + rm / 256) * dr * dr + 4 * dg * dg + (2 + (255 - rm) / 256) * db * db);
    }
}
