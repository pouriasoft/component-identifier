package ir.sabkhone.componentid;

import java.util.Locale;

/** Ceramic capacitor code decoder: 104 -> 100nF. Value in pF, optional tolerance letter. Typed entry (v0.1). */
public final class CapacitorCode {
    private CapacitorCode() {}

    public static final class Result {
        public final double picoFarad;
        public final String toleranceFa; // may be null
        Result(double pf, String tol) { this.picoFarad = pf; this.toleranceFa = tol; }
        public String describeFa() {
            String s = format(picoFarad);
            if (toleranceFa != null) s += "  (تلرانس " + toleranceFa + ")";
            return s;
        }
        public static String format(double pf) {
            if (pf >= 1_000_000) return ResistorCode.trimNum(pf / 1_000_000) + " میکروفاراد (µF)";
            if (pf >= 1_000) return ResistorCode.trimNum(pf / 1_000) + " نانوفاراد (nF)";
            return ResistorCode.trimNum(pf) + " پیکوفاراد (pF)";
        }
    }

    private static String toleranceLetter(char c) {
        switch (c) {
            case 'B': return "±۰٫۱ پیکوفاراد";
            case 'C': return "±۰٫۲۵ پیکوفاراد";
            case 'D': return "±۰٫۵ پیکوفاراد";
            case 'F': return "±۱٪";
            case 'G': return "±۲٪";
            case 'J': return "±۵٪";
            case 'K': return "±۱۰٪";
            case 'M': return "±۲۰٪";
            case 'Z': return "+۸۰٪ / −۲۰٪";
            default: return null;
        }
    }

    public static Result decode(String raw) {
        if (raw == null) throw new IllegalArgumentException("کد را وارد کن.");
        String s = raw.trim().toUpperCase(Locale.US).replace(" ", "");
        if (s.isEmpty()) throw new IllegalArgumentException("کد را وارد کن.");
        String tol = null;
        char last = s.charAt(s.length() - 1);
        if (Character.isLetter(last)) {
            tol = toleranceLetter(last);
            if (tol == null) throw new IllegalArgumentException("حرف تلرانس «" + last + "» شناخته‌شده نیست.");
            s = s.substring(0, s.length() - 1);
        }
        if (s.matches("\\d{1,2}")) {
            // printed directly in pF, e.g. 47 -> 47pF
            return new Result(Double.parseDouble(s), tol);
        }
        if (!s.matches("\\d{3}"))
            throw new IllegalArgumentException("کد خازن سرامیکی باید ۳ رقم باشد (مثل 104)؛ رقم سوم تعداد صفرهاست.");
        int digits = Integer.parseInt(s.substring(0, 2));
        int zeros = s.charAt(2) - '0';
        // 8/9 as third digit are special (x0.01 / x0.1) on some ceramics
        double pf;
        if (zeros == 8) pf = digits * 0.01;
        else if (zeros == 9) pf = digits * 0.1;
        else pf = digits * Math.pow(10, zeros);
        return new Result(pf, tol);
    }
}
