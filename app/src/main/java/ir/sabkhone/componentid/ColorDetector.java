package ir.sabkhone.componentid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Band detection from a photo, pure pixel math (no Android types, unit-testable).
 * Assumption (stated in the UI): resistor lies roughly horizontal, centered,
 * on a contrasting background, bands vertical.
 *
 * Method: average the middle rows into a 1-D column profile; find the body span
 * (columns differing from the corner background); take the body's dominant color
 * as the ceramic base; columns far from the base form band segments; classify
 * each segment's median color to the nearest band color.
 */
public final class ColorDetector {
    private ColorDetector() {}

    public static final class Detection {
        public final BandColor[] bands;      // left-to-right as seen in the image
        public final double[] confidence;    // 0..1 per band (color-distance based)
        public final boolean reversedLikely; // tolerance-colored band on the left
        Detection(BandColor[] b, double[] c, boolean r) { bands = b; confidence = c; reversedLikely = r; }
    }

    private static int r(int px) { return (px >> 16) & 0xFF; }
    private static int g(int px) { return (px >> 8) & 0xFF; }
    private static int b(int px) { return px & 0xFF; }

    private static int[] avgPixel(int[] pixels, int w, int x, int y) {
        int px = pixels[y * w + x];
        return new int[]{r(px), g(px), b(px)};
    }

    private static double dist(int[] a, int[] c) {
        double dr = a[0] - c[0], dg = a[1] - c[1], db = a[2] - c[2];
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    public static Detection detect(int[] pixels, int w, int h, int expectedBands) {
        if (pixels == null || w < 40 || h < 20 || pixels.length < w * h)
            throw new IllegalArgumentException("عکس خیلی کوچک است؛ نزدیک‌تر عکس بگیر.");

        // 1) locate body rows first: scan the center column band for non-background rows,
        //    so the column profile averages only rows inside the resistor body.
        int[] bgPx = avgPixel(pixels, w, 0, 0);
        int cx0 = (int) (w * 0.45), cx1 = (int) (w * 0.55);
        int bodyTop = -1, bodyBottom = -1, runStartY = -1, bestRunY = 0;
        for (int y = 0; y <= h; y++) {
            boolean on = false;
            if (y < h) {
                long sr = 0, sg = 0, sb = 0; int n = 0;
                for (int x = cx0; x < cx1; x += 4) {
                    int px = pixels[y * w + x];
                    sr += r(px); sg += g(px); sb += b(px); n++;
                }
                int[] avg = {(int) (sr / n), (int) (sg / n), (int) (sb / n)};
                on = dist(avg, bgPx) > 45;
            }
            if (on && runStartY < 0) runStartY = y;
            if (!on && runStartY >= 0) {
                if (y - runStartY > bestRunY) { bestRunY = y - runStartY; bodyTop = runStartY; bodyBottom = y - 1; }
                runStartY = -1;
            }
        }
        int y0, y1;
        if (bodyTop >= 0 && bestRunY > h * 0.08) {
            int inset = Math.max(2, bestRunY / 5);
            y0 = bodyTop + inset; y1 = bodyBottom - inset;
            if (y1 <= y0) { y0 = bodyTop; y1 = bodyBottom + 1; }
        } else {
            y0 = (int) (h * 0.40); y1 = (int) (h * 0.60);
        }
        int[][] col = new int[w][3];
        for (int x = 0; x < w; x++) {
            long sr = 0, sg = 0, sb = 0; int n = 0;
            for (int y = y0; y < y1; y++) {
                int px = pixels[y * w + x];
                sr += r(px); sg += g(px); sb += b(px); n++;
            }
            col[x][0] = (int) (sr / n); col[x][1] = (int) (sg / n); col[x][2] = (int) (sb / n);
        }

        // 2) background = average of the four corners' columns
        int[] bg = new int[3];
        int[][] corners = {col[0], col[Math.min(3, w - 1)], col[w - 1], col[Math.max(0, w - 4)]};
        for (int[] c : corners) { bg[0] += c[0]; bg[1] += c[1]; bg[2] += c[2]; }
        bg[0] /= 4; bg[1] /= 4; bg[2] /= 4;

        // 3) body span: longest run of columns far from background
        boolean[] inBody = new boolean[w];
        for (int x = 0; x < w; x++) inBody[x] = dist(col[x], bg) > 45;
        int bestStart = -1, bestLen = 0, runStart = -1;
        for (int x = 0; x <= w; x++) {
            boolean on = x < w && inBody[x];
            if (on && runStart < 0) runStart = x;
            if (!on && runStart >= 0) {
                if (x - runStart > bestLen) { bestLen = x - runStart; bestStart = runStart; }
                runStart = -1;
            }
        }
        if (bestStart < 0 || bestLen < w * 0.15)
            throw new IllegalArgumentException("بدنه مقاومت پیدا نشد؛ مقاومت را افقی و وسط کادر، روی پس‌زمینه ساده بگذار.");
        int bodyL = bestStart, bodyR = bestStart + bestLen - 1;

        // 4) base (ceramic) color = dominant quantized color inside body
        int[] base = dominantColor(col, bodyL, bodyR);

        // 5) band segments: columns far from base, merged across small gaps
        double threshold = 55;
        List<int[]> segs = new ArrayList<>(); // [start,end]
        int s = -1;
        for (int x = bodyL; x <= bodyR + 1; x++) {
            boolean on = x <= bodyR && dist(col[x], base) > threshold;
            if (on && s < 0) s = x;
            if (!on && s >= 0) { segs.add(new int[]{s, x - 1}); s = -1; }
        }
        // merge segments separated by tiny gaps, drop slivers
        int minWidth = Math.max(2, bestLen / 80);
        List<int[]> merged = new ArrayList<>();
        for (int[] seg : segs) {
            if (!merged.isEmpty() && seg[0] - merged.get(merged.size() - 1)[1] <= minWidth) {
                merged.get(merged.size() - 1)[1] = seg[1];
            } else merged.add(seg);
        }
        merged.removeIf(seg -> seg[1] - seg[0] + 1 < minWidth);
        // ignore segments glued to the very edges (leads / shadow)
        merged.removeIf(seg -> seg[0] <= bodyL + 1 || seg[1] >= bodyR - 1);

        if (merged.size() < 3)
            throw new IllegalArgumentException("نوارهای رنگی واضح دیده نشدند؛ نور بهتر و عکس نزدیک‌تر بگیر، یا رنگ‌ها را دستی انتخاب کن.");

        // 6) if too many, keep the widest expectedBands, restore left-to-right order
        if (merged.size() > expectedBands) {
            List<int[]> byWidth = new ArrayList<>(merged);
            byWidth.sort((a, c) -> (c[1] - c[0]) - (a[1] - a[0]));
            merged = new ArrayList<>(byWidth.subList(0, expectedBands));
            merged.sort((a, c) -> a[0] - c[0]);
        }

        BandColor[] bands = new BandColor[merged.size()];
        double[] conf = new double[merged.size()];
        for (int i = 0; i < merged.size(); i++) {
            int[] seg = merged.get(i);
            int[] med = medianColor(col, seg[0], seg[1]);
            bands[i] = BandColor.nearest(med[0], med[1], med[2]);
            double d = BandColor.distanceTo(bands[i], med[0], med[1], med[2]);
            conf[i] = Math.max(0, Math.min(1, 1 - d / 220.0));
        }

        boolean reversed = bands.length >= 4
                && (bands[0] == BandColor.GOLD || bands[0] == BandColor.SILVER)
                && bands[bands.length - 1].isDigit();
        if (reversed) {
            // tolerance end was on the left: flip to digit-first order
            for (int i = 0, j = bands.length - 1; i < j; i++, j--) {
                BandColor t = bands[i]; bands[i] = bands[j]; bands[j] = t;
                double tc = conf[i]; conf[i] = conf[j]; conf[j] = tc;
            }
        }
        return new Detection(bands, conf, reversed);
    }

    private static int[] dominantColor(int[][] col, int l, int r) {
        // quantize to 32-step buckets, pick the most frequent bucket's average
        java.util.Map<Integer, long[]> buckets = new java.util.HashMap<>();
        for (int x = l; x <= r; x++) {
            int key = ((col[x][0] >> 5) << 6) | ((col[x][1] >> 5) << 3) | (col[x][2] >> 5);
            long[] a = buckets.computeIfAbsent(key, k -> new long[4]);
            a[0] += col[x][0]; a[1] += col[x][1]; a[2] += col[x][2]; a[3]++;
        }
        long[] best = null;
        for (long[] a : buckets.values()) if (best == null || a[3] > best[3]) best = a;
        return new int[]{(int) (best[0] / best[3]), (int) (best[1] / best[3]), (int) (best[2] / best[3])};
    }

    private static int[] medianColor(int[][] col, int l, int r) {
        int n = r - l + 1;
        int[] out = new int[3];
        for (int ch = 0; ch < 3; ch++) {
            int[] vals = new int[n];
            for (int i = 0; i < n; i++) vals[i] = col[l + i][ch];
            Arrays.sort(vals);
            out[ch] = vals[n / 2];
        }
        return out;
    }
}
