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
}
