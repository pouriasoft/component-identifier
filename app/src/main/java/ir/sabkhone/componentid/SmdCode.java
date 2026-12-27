package ir.sabkhone.componentid;

import java.util.Locale;

/** SMD resistor code decoder: 103, 1002, 4R7, R47, 0/00 jumper. Typed entry (v0.1). */
public final class SmdCode {
    private SmdCode() {}

    public static final class Result {
        public final double ohms;
        public final boolean jumper;
        Result(double ohms, boolean jumper) { this.ohms = ohms; this.jumper = jumper; }
        public String describeFa() {
            if (jumper) return "جامپر (۰ اهم) — اتصال مستقیم";
            return ResistorCode.formatOhms(ohms);
        }
    }

    public static Result decode(String raw) {
        if (raw == null) throw new IllegalArgumentException("کد را وارد کن.");
        String s = raw.trim().toUpperCase(Locale.US).replace("Ω", "").replace("OHM", "").trim();
        if (s.isEmpty()) throw new IllegalArgumentException("کد را وارد کن.");
        if (s.equals("0") || s.equals("00") || s.equals("000") || s.equals("0000"))
            return new Result(0, true);
        if (s.contains("R")) {
            // R acts as decimal point: 4R7=4.7, R47=0.47, 47R=47
            String[] p = s.split("R", -1);
            if (p.length != 2) throw new IllegalArgumentException("کد معتبر نیست.");
            String whole = p[0].isEmpty() ? "0" : p[0];
            String frac = p[1].isEmpty() ? "0" : p[1];
            if (!whole.matches("\\d+") || !frac.matches("\\d+"))
                throw new IllegalArgumentException("کد معتبر نیست.");
            return new Result(Double.parseDouble(whole + "." + frac), false);
        }
        if (!s.matches("\\d{3,4}"))
            throw new IllegalArgumentException("کد SMD باید ۳ یا ۴ رقم باشد (مثل 103 یا 1002) یا R داشته باشد (مثل 4R7).");
        int multDigit = s.charAt(s.length() - 1) - '0';
        long digits = Long.parseLong(s.substring(0, s.length() - 1));
        return new Result(digits * Math.pow(10, multDigit), false);
    }
}
