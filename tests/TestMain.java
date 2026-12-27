import ir.sabkhone.componentid.*;

import java.util.Random;

/** Plain-assertion test runner (no JUnit dependency): java TestMain */
public class TestMain {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }
    static void eq(String name, double got, double want) {
        check(name + " got=" + got + " want=" + want, Math.abs(got - want) < 1e-9);
    }
    static void throwsFa(String name, Runnable r) {
        try { r.run(); check(name + " (should throw)", false); }
        catch (IllegalArgumentException e) { check(name, e.getMessage() != null && !e.getMessage().isEmpty()); }
    }

    public static void main(String[] args) {
        // ---- resistor 4-band ----
        ResistorCode.Result r = ResistorCode.decode(new BandColor[]{
                BandColor.BROWN, BandColor.BLACK, BandColor.RED, BandColor.GOLD});
        eq("4band 1k", r.ohms, 1000); eq("4band tol", r.tolerancePct, 5);
        eq("4band min", r.minOhms, 950); eq("4band max", r.maxOhms, 1050);

        r = ResistorCode.decode(new BandColor[]{BandColor.YELLOW, BandColor.VIOLET, BandColor.BROWN, BandColor.SILVER});
        eq("4band 470", r.ohms, 470); eq("silver tol", r.tolerancePct, 10);

        r = ResistorCode.decode(new BandColor[]{BandColor.RED, BandColor.RED, BandColor.GOLD, BandColor.GOLD});
        eq("gold mult 2.2", r.ohms, 2.2);

        r = ResistorCode.decode(new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.SILVER, BandColor.NONE});
        eq("silver mult 0.1", r.ohms, 0.1); eq("none tol 20", r.tolerancePct, 20);

        // ---- 5-band ----
        r = ResistorCode.decode(new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.BLACK,
                BandColor.BROWN, BandColor.BROWN});
        eq("5band 1k", r.ohms, 1000); eq("5band tol1", r.tolerancePct, 1);

        r = ResistorCode.decode(new BandColor[]{BandColor.ORANGE, BandColor.ORANGE, BandColor.BLACK,
                BandColor.RED, BandColor.RED});
        eq("5band 33k", r.ohms, 33000);

        // ---- 6-band ----
        r = ResistorCode.decode(new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.BLACK,
                BandColor.BROWN, BandColor.BROWN, BandColor.RED});
        eq("6band 1k", r.ohms, 1000);
        check("6band tempco 50", r.tempcoPpm != null && r.tempcoPpm == 50);

        // ---- invalid ----
        throwsFa("gold as digit", () -> ResistorCode.decode(new BandColor[]{
                BandColor.GOLD, BandColor.BLACK, BandColor.RED, BandColor.GOLD}));
        throwsFa("bad tolerance", () -> ResistorCode.decode(new BandColor[]{
                BandColor.BROWN, BandColor.BLACK, BandColor.RED, BandColor.ORANGE}));
        throwsFa("3 bands", () -> ResistorCode.decode(new BandColor[]{
                BandColor.BROWN, BandColor.BLACK, BandColor.RED}));

        // ---- SMD ----
        eq("smd 103", SmdCode.decode("103").ohms, 10000);
        eq("smd 472", SmdCode.decode("472").ohms, 4700);
        eq("smd 1002", SmdCode.decode("1002").ohms, 10000);
        eq("smd 4R7", SmdCode.decode("4R7").ohms, 4.7);
        eq("smd R47", SmdCode.decode("R47").ohms, 0.47);
        eq("smd 47R", SmdCode.decode("47R").ohms, 47);
        check("smd jumper", SmdCode.decode("0").jumper && SmdCode.decode("000").jumper);
        throwsFa("smd bad", () -> SmdCode.decode("12"));
        throwsFa("smd empty", () -> SmdCode.decode(" "));

        // ---- capacitor ----
        eq("cap 104", CapacitorCode.decode("104").picoFarad, 100000);
        eq("cap 103", CapacitorCode.decode("103").picoFarad, 10000);
        eq("cap 472", CapacitorCode.decode("472").picoFarad, 4700);
        eq("cap 47", CapacitorCode.decode("47").picoFarad, 47);
        check("cap tol K", CapacitorCode.decode("104K").toleranceFa != null);
        throwsFa("cap bad", () -> CapacitorCode.decode("1234"));

        // ---- version compare ----
        check("v newer", UpdateChecker.isNewer("v0.2.0", "0.1.0"));
        check("v same", !UpdateChecker.isNewer("v0.1.0", "0.1.0"));
        check("v older", !UpdateChecker.isNewer("0.0.9", "0.1.0"));
        check("v 1.0 > 0.9.9", UpdateChecker.isNewer("v1.0", "0.9.9"));
        check("v suffix", UpdateChecker.compareVersions("v0.2.0-beta", "0.2.0") == 0);
        check("v 10>9", UpdateChecker.isNewer("v0.10.0", "0.9.0"));

        // ---- release JSON parse ----
        String json = "{\"tag_name\":\"v0.2.0\",\"body\":\"تغییرات\\nخط دوم\",\"assets\":["
                + "{\"browser_download_url\":\"https://x/notes.txt\"},"
                + "{\"browser_download_url\":\"https://github.com/pouriasoft/component-identifier/releases/download/v0.2.0/app.apk\"}]}";
        UpdateChecker.Release rel = UpdateChecker.parseReleaseJson(json);
        check("json tag", rel != null && rel.tag.equals("v0.2.0"));
        check("json apk", rel != null && rel.apkUrl != null && rel.apkUrl.endsWith("app.apk"));
        check("json notes", rel != null && rel.notes.contains("خط دوم"));
        check("json null", UpdateChecker.parseReleaseJson("{}") == null);

        // ---- color detection on synthetic resistors ----
        testDetection(new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.RED, BandColor.GOLD}, 1.0, 0, "clean 1k");
        testDetection(new BandColor[]{BandColor.YELLOW, BandColor.VIOLET, BandColor.BROWN, BandColor.SILVER}, 1.0, 0, "clean 470");
        testDetection(new BandColor[]{BandColor.RED, BandColor.RED, BandColor.ORANGE, BandColor.GOLD}, 1.0, 0, "clean 22k");
        testDetection(new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.BLACK, BandColor.BROWN, BandColor.BROWN}, 1.0, 0, "clean 5band");
        testDetection(new BandColor[]{BandColor.GREEN, BandColor.BLUE, BandColor.BROWN, BandColor.GOLD}, 0.85, 0, "dim light");
        testDetection(new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.RED, BandColor.GOLD}, 1.0, 10, "noise");
        // reversed physical orientation: gold first in image
        testDetectionReversed();

        // ---- real-photo-like conditions (the v0.1.0 failure: every real photo rejected) ----
        BandColor[] k1 = {BandColor.BROWN, BandColor.BLACK, BandColor.RED, BandColor.GOLD};
        // small resistor, off-center, white background, portrait canvas
        testReal("small off-center portrait", k1, 900, 1400, 430, 420, 300, 54, 0, 242, 242, 240, 1.0, 1, 1, 1, 6, true);
        // dim indoor light
        testReal("dim 0.45", k1, 1000, 750, 500, 360, 420, 72, 0, 240, 240, 238, 0.45, 1, 1, 1, 8, true);
        // very dim + warm cast
        testReal("very dim warm", new BandColor[]{BandColor.YELLOW, BandColor.VIOLET, BandColor.BROWN, BandColor.GOLD},
                1000, 750, 470, 300, 380, 66, 0, 238, 232, 225, 0.38, 1.14, 1.0, 0.72, 10, true);
        // dark background
        testReal("dark background", k1, 1000, 750, 520, 430, 400, 70, 0, 38, 40, 48, 0.9, 1, 1, 1, 8, true);
        // slight rotation both ways
        testReal("rotated +6deg", k1, 1000, 750, 500, 375, 440, 74, 6, 242, 242, 240, 0.95, 1, 1, 1, 6, true);
        testReal("rotated -9deg dim warm", new BandColor[]{BandColor.RED, BandColor.RED, BandColor.ORANGE, BandColor.GOLD},
                1000, 750, 460, 330, 400, 68, -9, 240, 236, 228, 0.55, 1.12, 1.0, 0.76, 12, true);
        // heavy noise, no blur (grainy JPEG)
        testReal("noise 20", k1, 900, 700, 450, 350, 420, 72, 3, 242, 242, 240, 0.85, 1, 1, 1, 20, false);
        // 5-band, small, dim, warm, rotated, dark-ish desk
        testReal("5band hard", new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.BLACK, BandColor.BROWN, BandColor.BROWN},
                1100, 800, 400, 520, 360, 60, 5, 96, 84, 72, 0.6, 1.1, 1.0, 0.8, 12, true);
        // vertical resistor in a portrait photo
        testReal("vertical", k1, 800, 1200, 400, 560, 430, 72, 84, 242, 242, 240, 0.9, 1, 1, 1, 8, true);
        // blue body resistor (metal film) on white
        testReal("blue body", new BandColor[]{BandColor.BROWN, BandColor.BLACK, BandColor.BLACK, BandColor.BROWN, BandColor.BROWN},
                1000, 750, 500, 375, 430, 72, -4, 242, 242, 240, 0.8, 1.05, 1.0, 0.9, 8, true, 92, 132, 178);
        // no resistor at all -> must fail with a helpful message, not invent bands
        throwsFa("blank photo rejected", () -> {
            int[] px = new int[800 * 600];
            java.util.Arrays.fill(px, 0xFFF2F2F2);
            ColorDetector.detect(px, 800, 600, 4);
        });

        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    /** Draw a synthetic resistor: beige body on white, vertical bands, optional dimming/noise. */
    static int[] drawResistor(BandColor[] bands, double brightness, int noise, long seed) {
        int w = 800, h = 400;
        int[] px = new int[w * h];
        Random rnd = new Random(seed);
        int bodyL = 150, bodyR = 650, bodyT = 150, bodyB = 250;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int r = 245, g = 245, b = 245;                       // background
            if (y >= 195 && y <= 205) { r = 170; g = 170; b = 170; } // leads
            if (x >= bodyL && x <= bodyR && y >= bodyT && y <= bodyB) { r = 216; g = 184; b = 140; } // ceramic
            px[y * w + x] = shade(r, g, b, brightness, noise, rnd);
        }
        int n = bands.length;
        for (int i = 0; i < n; i++) {
            int cx = bodyL + (int) ((i + 1) * (bodyR - bodyL) / (double) (n + 1));
            int half = 16;
            int argb = bands[i].argb;
            int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
            for (int y = bodyT; y <= bodyB; y++) for (int x = cx - half; x <= cx + half; x++)
                px[y * w + x] = shade(r, g, b, brightness, noise, rnd);
        }
        return px;
    }

    static int shade(int r, int g, int b, double br, int noise, Random rnd) {
        int nr = clamp((int) (r * br) + (noise > 0 ? rnd.nextInt(noise * 2 + 1) - noise : 0));
        int ng = clamp((int) (g * br) + (noise > 0 ? rnd.nextInt(noise * 2 + 1) - noise : 0));
        int nb = clamp((int) (b * br) + (noise > 0 ? rnd.nextInt(noise * 2 + 1) - noise : 0));
        return 0xFF000000 | (nr << 16) | (ng << 8) | nb;
    }
    static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    static void testDetection(BandColor[] want, double br, int noise, String name) {
        int[] px = drawResistor(want, br, noise, 42);
        try {
            ColorDetector.Detection d = ColorDetector.detect(px, 800, 400, want.length);
            boolean ok = d.bands.length == want.length;
            if (ok) for (int i = 0; i < want.length; i++) if (d.bands[i] != want[i]) ok = false;
            check("detect " + name + " -> " + java.util.Arrays.toString(d.bands), ok);
        } catch (Exception e) {
            check("detect " + name + " threw: " + e.getMessage(), false);
        }
    }

    static void testDetectionReversed() {
        BandColor[] physical = {BandColor.GOLD, BandColor.RED, BandColor.BLACK, BandColor.BROWN};
        int[] px = drawResistor(physical, 1.0, 0, 7);
        try {
            ColorDetector.Detection d = ColorDetector.detect(px, 800, 400, 4);
            boolean ok = d.reversedLikely && d.bands[0] == BandColor.BROWN
                    && d.bands[3] == BandColor.GOLD;
            check("detect reversed -> " + java.util.Arrays.toString(d.bands), ok);
        } catch (Exception e) {
            check("detect reversed threw: " + e.getMessage(), false);
        }
    }

    static void testReal(String name, BandColor[] want, int w, int h, double cx, double cy,
                         double bodyLen, double bodyH, double angleDeg,
                         int bgR, int bgG, int bgB, double brightness,
                         double gainR, double gainG, double gainB, int noise, boolean blur) {
        testReal(name, want, w, h, cx, cy, bodyLen, bodyH, angleDeg, bgR, bgG, bgB,
                brightness, gainR, gainG, gainB, noise, blur, 216, 184, 140);
    }

    static void testReal(String name, BandColor[] want, int w, int h, double cx, double cy,
                         double bodyLen, double bodyH, double angleDeg,
                         int bgR, int bgG, int bgB, double brightness,
                         double gainR, double gainG, double gainB, int noise, boolean blur,
                         int bodyR, int bodyG, int bodyB) {
        int[] px = drawRealPhoto(want, w, h, cx, cy, bodyLen, bodyH, angleDeg,
                bgR, bgG, bgB, brightness, gainR, gainG, gainB, noise, blur, bodyR, bodyG, bodyB);
        try {
            ColorDetector.Detection d = ColorDetector.detect(px, w, h, want.length);
            boolean ok = d.bands.length == want.length;
            if (ok) for (int i = 0; i < want.length; i++) if (d.bands[i] != want[i]) ok = false;
            check("real " + name + " -> " + java.util.Arrays.toString(d.bands), ok);
        } catch (Exception e) {
            check("real " + name + " threw: " + e.getMessage(), false);
        }
    }

    /** Simulate a phone photo: rotated body + leads + shadow on a gradient background,
     *  cylindrical shading, brightness, warm color cast, blur and noise. */
    static int[] drawRealPhoto(BandColor[] bands, int w, int h, double cx, double cy,
                               double bodyLen, double bodyH, double angleDeg,
                               int bgR, int bgG, int bgB, double brightness,
                               double gainR, double gainG, double gainB, int noise, boolean blur,
                               int bodyR, int bodyG, int bodyB) {
        double ang = Math.toRadians(angleDeg);
        double cos = Math.cos(ang), sin = Math.sin(ang);
        int n = bands.length;
        double[] centers = new double[n];
        for (int i = 0; i < n - 1; i++) centers[i] = 0.15 + i * (0.42 / Math.max(1, n - 2));
        centers[n - 1] = 0.83; // tolerance band separated, as on real resistors
        double bandHalf = bodyLen * 0.028;
        int[][] raw = new int[w * h][3];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            double grad = 0.92 + 0.08 * y / (double) h; // background gradient / vignette
            double r = bgR * grad, g = bgG * grad, b = bgB * grad;
            double dx = x - cx, dy = y - cy;
            double lx = dx * cos + dy * sin;   // along resistor axis
            double ly = -dx * sin + dy * cos;  // across
            // soft shadow offset down-right
            double sx = lx - 7, sy = ly - 12;
            if (Math.abs(sx) < bodyLen / 2 + 8 && Math.abs(sy) < bodyH / 2 + 8) {
                double f = 0.78;
                r *= f; g *= f; b *= f;
            }
            // leads
            if (Math.abs(ly) < 2.2 && Math.abs(lx) >= bodyLen / 2 && Math.abs(lx) < bodyLen / 2 + bodyLen * 0.55) {
                r = 168; g = 170; b = 174;
            }
            // body with rounded-ish ends and cylindrical shading
            double endTaper = 1.0 - Math.pow(Math.abs(lx) / (bodyLen / 2), 12) * 0.35;
            if (Math.abs(lx) < bodyLen / 2 && Math.abs(ly) < bodyH / 2 * endTaper) {
                double shadeF = 0.80 + 0.20 * Math.cos(Math.PI * ly / bodyH);
                r = bodyR * shadeF; g = bodyG * shadeF; b = bodyB * shadeF;
                double frac = (lx + bodyLen / 2) / bodyLen;
                for (int i = 0; i < n; i++) {
                    if (Math.abs(frac - centers[i]) * bodyLen < bandHalf) {
                        int argb = bands[i].argb;
                        r = ((argb >> 16) & 0xFF) * shadeF;
                        g = ((argb >> 8) & 0xFF) * shadeF;
                        b = (argb & 0xFF) * shadeF;
                    }
                }
            }
            raw[y * w + x] = new int[]{(int) r, (int) g, (int) b};
        }
        if (blur) {
            int[][] src = raw;
            raw = new int[w * h][3];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int[] acc = new int[3]; int cnt = 0;
                for (int oy = -1; oy <= 1; oy++) for (int ox = -1; ox <= 1; ox++) {
                    int xx = x + ox, yy = y + oy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    int[] p = src[yy * w + xx];
                    acc[0] += p[0]; acc[1] += p[1]; acc[2] += p[2]; cnt++;
                }
                raw[y * w + x] = new int[]{acc[0] / cnt, acc[1] / cnt, acc[2] / cnt};
            }
        }
        int[] px = new int[w * h];
        Random rnd = new Random(1234);
        for (int i = 0; i < px.length; i++) {
            int r = clamp((int) (raw[i][0] * brightness * gainR) + (noise > 0 ? rnd.nextInt(noise * 2 + 1) - noise : 0));
            int g = clamp((int) (raw[i][1] * brightness * gainG) + (noise > 0 ? rnd.nextInt(noise * 2 + 1) - noise : 0));
            int b = clamp((int) (raw[i][2] * brightness * gainB) + (noise > 0 ? rnd.nextInt(noise * 2 + 1) - noise : 0));
            px[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return px;
    }
}
