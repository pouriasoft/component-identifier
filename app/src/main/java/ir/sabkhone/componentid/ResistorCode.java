package ir.sabkhone.componentid;

import java.util.Locale;

/** Pure resistor color-code math for 4/5/6 bands. No Android dependencies (unit-testable). */
public final class ResistorCode {
    private ResistorCode() {}

    public static final class Result {
        public final double ohms;
        public final double tolerancePct;
        public final double minOhms;
        public final double maxOhms;
        public final Integer tempcoPpm; // 6-band only, else null

        Result(double ohms, double tolerancePct, Integer tempcoPpm) {
            this.ohms = ohms;
            this.tolerancePct = tolerancePct;
            this.minOhms = ohms * (1 - tolerancePct / 100.0);
            this.maxOhms = ohms * (1 + tolerancePct / 100.0);
            this.tempcoPpm = tempcoPpm;
        }

        public String describeFa() {
            String s = formatOhms(ohms) + "  ±" + trimNum(tolerancePct) + "٪"
                    + "\nبازه واقعی: " + formatOhms(minOhms) + " تا " + formatOhms(maxOhms);
            if (tempcoPpm != null) s += "\nضریب دمایی: " + tempcoPpm + " ppm/°C";
            return s;
        }
    }

    private static int tempco(BandColor c) {
        switch (c) {
            case BLACK: return 250;
            case BROWN: return 100;
            case RED: return 50;
            case ORANGE: return 15;
            case YELLOW: return 25;
            case GREEN: return 20;
            case BLUE: return 10;
            case VIOLET: return 5;
            case GRAY: return 1;
            default: return -1;
        }
    }

    /**
     * bands ordered from the digit end toward the tolerance end.
     * 4: d d mult tol | 5: d d d mult tol | 6: d d d mult tol tempco
     * Throws IllegalArgumentException with a Persian message on invalid colors.
     */
    public static Result decode(BandColor[] bands) {
        if (bands == null || bands.length < 4 || bands.length > 6)
            throw new IllegalArgumentException("تعداد نوارها باید ۴، ۵ یا ۶ باشد.");
        int digitCount = (bands.length == 4) ? 2 : 3;
        long digits = 0;
        for (int i = 0; i < digitCount; i++) {
            if (!bands[i].isDigit())
                throw new IllegalArgumentException("نوار " + (i + 1) + " («" + bands[i].faName
                        + "») رقم نیست؛ طلایی و نقره‌ای فقط ضریب یا تلرانس‌اند.");
            digits = digits * 10 + bands[i].digit;
        }
        BandColor mult = bands[digitCount];
        if (mult == BandColor.NONE)
            throw new IllegalArgumentException("نوار ضریب نمی‌تواند خالی باشد.");
        BandColor tol = bands[digitCount + 1];
        if (!tol.isTolerance())
            throw new IllegalArgumentException("نوار تلرانس («" + tol.faName + "») معتبر نیست.");
        double ohms = digits * Math.pow(10, mult.multiplierExp);
        Integer tc = null;
        if (bands.length == 6) {
            int t = tempco(bands[5]);
            if (t < 0) throw new IllegalArgumentException("نوار ضریب دمایی («" + bands[5].faName + "») معتبر نیست.");
            tc = t;
        }
        return new Result(ohms, tol.tolerancePct, tc);
    }

    public static String formatOhms(double ohms) {
        if (ohms >= 1_000_000) return trimNum(ohms / 1_000_000) + " مگااهم";
        if (ohms >= 1_000) return trimNum(ohms / 1_000) + " کیلواهم";
        return trimNum(ohms) + " اهم";
    }

    static String trimNum(double v) {
        if (v == Math.floor(v) && Math.abs(v) < 1e15) return String.format(Locale.US, "%,d", (long) v);
        String s = String.format(Locale.US, "%.3f", v);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }
}
