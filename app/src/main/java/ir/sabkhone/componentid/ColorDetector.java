package ir.sabkhone.componentid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Band detection from a real phone photo, pure pixel math (no Android types,
 * unit-testable).
 *
 * v0.1.0 assumed the resistor was centered, horizontal, large in the frame and
 * lit brightly, and used absolute RGB thresholds — real photos were rejected
 * as "not enough light". This version instead:
 *  - normalizes brightness and white balance (dim / warm indoor light),
 *  - estimates the background from the whole image border (median, not one
 *    corner pixel) and segments foreground with an adaptive (Otsu) threshold,
 *  - finds the resistor body anywhere in the frame, at any orientation
 *    (connected component + PCA axis), small or off-center,
 *  - profiles colors along the body axis using per-column medians (robust to
 *    shadow, leads and background leaking into the profile),
 *  - segments bands with an adaptive threshold that is lowered until the
 *    expected band count is found, and classifies colors against
 *    illumination-scaled references with band-role priors (digit / multiplier /
 *    tolerance), trying both reading directions.
 * It only fails when no band-like structure exists at all; low light alone is
 * never a reason to reject — best-effort bands with confidence are returned
 * and the user can correct them manually.
 */
public final class ColorDetector {
    private ColorDetector() {}

    public static final class Detection {
        public final BandColor[] bands;      // digit-first reading order
        public final double[] confidence;    // 0..1 per band
        public final boolean reversedLikely; // tolerance end was first in the photo
        Detection(BandColor[] b, double[] c, boolean r) { bands = b; confidence = c; reversedLikely = r; }
    }

    private static int r(int px) { return (px >> 16) & 0xFF; }
    private static int g(int px) { return (px >> 8) & 0xFF; }
    private static int b(int px) { return px & 0xFF; }
    private static int clamp255(int v) { return v < 0 ? 0 : Math.min(255, v); }

    private static double dist(int[] a, int[] c) {
        double dr = a[0] - c[0], dg = a[1] - c[1], db = a[2] - c[2];
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    static final String FAIL_FA =
            "نوارهای رنگی پیدا نشدند. مقاومت را نزدیک‌تر و افقی، روی پس‌زمینه ساده و یکدست بگذار "
            + "تا بیشتر کادر را پر کند، بعد دوباره عکس بگیر؛ یا رنگ‌ها را دستی انتخاب کن.";

    public static Detection detect(int[] pixels, int w, int h, int expectedBands) {
        if (pixels == null || w < 40 || h < 20 || pixels.length < w * h)
            throw new IllegalArgumentException("عکس خیلی کوچک است؛ نزدیک‌تر عکس بگیر.");
        int expected = Math.max(4, Math.min(6, expectedBands));

        int[] img = normalize(pixels, w, h);
        int[] bg = borderMedian(img, w, h);
        int[] distMap = new int[w * h];
        int[] hist = new int[442];
        for (int i = 0; i < w * h; i++) {
            int px = img[i];
            int dr = r(px) - bg[0], dg = g(px) - bg[1], db = b(px) - bg[2];
            int d = (int) Math.sqrt(dr * dr + dg * dg + db * db);
            distMap[i] = d;
            hist[Math.min(441, d)]++;
        }
        double otsu = otsuThreshold(hist, w * h);
        double baseThr = Math.max(14, Math.min(55, otsu));

        Detection best = null;
        double bestScore = -1;
        double[] factors = {1.0, 0.55, 1.7};
        for (double f : factors) {
            Detection d = tryThreshold(img, distMap, w, h, baseThr * f, expected, bg);
            if (d != null) {
                double score = score(d, expected);
                if (score > bestScore) { bestScore = score; best = d; }
                if (d.bands.length == expected && avgConf(d) > 0.45) break;
            }
        }
        if (best == null || best.bands.length < 3)
            throw new IllegalArgumentException(FAIL_FA);
        return best;
    }

    private static double avgConf(Detection d) {
        double s = 0;
        for (double c : d.confidence) s += c;
        return d.confidence.length == 0 ? 0 : s / d.confidence.length;
    }

    private static double score(Detection d, int expected) {
        double countScore = 1.0 - Math.abs(d.bands.length - expected) * 0.25;
        return countScore + avgConf(d);
    }

    // ---------- illumination normalization ----------
    /** Brightness stretch + white balance from bright, near-neutral pixels. */
    private static int[] normalize(int[] pixels, int w, int h) {
        int[][] chHist = new int[3][256];
        int[] lumHist = new int[256];
        int step = Math.max(1, (w * h) / 200000);
        int n = 0;
        for (int i = 0; i < w * h; i += step) {
            int px = pixels[i];
            chHist[0][r(px)]++; chHist[1][g(px)]++; chHist[2][b(px)]++;
            lumHist[(r(px) * 299 + g(px) * 587 + b(px) * 114) / 1000]++;
            n++;
        }
        int p99lum = percentile(lumHist, n, 0.99);
        int[] p95 = {percentile(chHist[0], n, 0.95), percentile(chHist[1], n, 0.95),
                percentile(chHist[2], n, 0.95)};
        int[] bgRaw = borderMedian(pixels, w, h);
        int bgLum = (bgRaw[0] * 299 + bgRaw[1] * 587 + bgRaw[2] * 114) / 1000;
        double[] gain = {1, 1, 1};
        double scale;
        if (bgLum >= 90) {
            // bright background (paper/desk): it is the illumination reference.
            // White-balance from it when near-neutral (warm light on white paper).
            int mx = Math.max(bgRaw[0], Math.max(bgRaw[1], bgRaw[2]));
            int mn = Math.min(bgRaw[0], Math.min(bgRaw[1], bgRaw[2]));
            if ((mx - mn) / (double) mx < 0.30) {
                double avg = (bgRaw[0] + bgRaw[1] + bgRaw[2]) / 3.0;
                for (int c = 0; c < 3; c++)
                    gain[c] = Math.max(0.72, Math.min(1.40, avg / Math.max(1, bgRaw[c])));
            }
            scale = Math.max(0.85, Math.min(2.4, 232.0 / bgLum));
        } else {
            // dark background: the bright end is the resistor itself, so only a
            // modest stretch — aggressive brightening clips band hues to white
            int mx = Math.max(p95[0], Math.max(p95[1], p95[2]));
            int mn = Math.min(p95[0], Math.min(p95[1], p95[2]));
            if (mx > 60 && (mx - mn) / (double) mx < 0.30) {
                double avg = (p95[0] + p95[1] + p95[2]) / 3.0;
                for (int c = 0; c < 3; c++)
                    gain[c] = Math.max(0.72, Math.min(1.40, avg / Math.max(1, p95[c])));
            }
            scale = p99lum > 20
                    ? Math.max(0.9, Math.min(1.35, 215.0 / p99lum)) : 1.35;
        }
        int[] out = new int[w * h];
        for (int i = 0; i < w * h; i++) {
            int px = pixels[i];
            int nr = clamp255((int) (r(px) * gain[0] * scale));
            int ng = clamp255((int) (g(px) * gain[1] * scale));
            int nb = clamp255((int) (b(px) * gain[2] * scale));
            out[i] = 0xFF000000 | (nr << 16) | (ng << 8) | nb;
        }
        return out;
    }

    private static int percentile(int[] hist, int n, double q) {
        int target = (int) (n * q);
        int acc = 0;
        for (int i = 0; i < hist.length; i++) {
            acc += hist[i];
            if (acc >= target) return i;
        }
        return hist.length - 1;
    }

    private static int[] borderMedian(int[] img, int w, int h) {
        int[][] hist = new int[3][256];
        int n = 0;
        int ring = Math.max(2, Math.min(w, h) / 60);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (x >= ring && x < w - ring && y >= ring && y < h - ring) continue;
                int px = img[y * w + x];
                hist[0][r(px)]++; hist[1][g(px)]++; hist[2][b(px)]++;
                n++;
            }
        }
        return new int[]{percentile(hist[0], n, 0.5), percentile(hist[1], n, 0.5),
                percentile(hist[2], n, 0.5)};
    }

    private static double otsuThreshold(int[] hist, int total) {
        double sum = 0;
        for (int i = 0; i < hist.length; i++) sum += (double) i * hist[i];
        double sumB = 0;
        int wB = 0;
        double bestVar = -1;
        int best = 30;
        for (int t = 0; t < hist.length; t++) {
            wB += hist[t];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += (double) t * hist[t];
            double mB = sumB / wB;
            double mF = (sum - sumB) / wF;
            double var = (double) wB * wF * (mB - mF) * (mB - mF);
            if (var > bestVar) { bestVar = var; best = t; }
        }
        return best;
    }

    // ---------- component search ----------
    private static final class Comp {
        int id, area, minX, minY, maxX, maxY;
        double sumX, sumY, sxx, sxy, syy;
    }

    private static Detection tryThreshold(int[] img, int[] distMap, int w, int h,
                                          double thr, int expected, int[] bg) {
        int[] label = new int[w * h];
        List<Comp> comps = new ArrayList<>();
        int[] queue = new int[w * h];
        for (int start = 0; start < w * h; start++) {
            if (label[start] != 0 || distMap[start] <= thr) continue;
            Comp c = new Comp();
            c.id = comps.size() + 1;
            c.minX = c.maxX = start % w;
            c.minY = c.maxY = start / w;
            int qh = 0, qt = 0;
            queue[qt++] = start;
            label[start] = c.id;
            while (qh < qt) {
                int cur = queue[qh++];
                int x = cur % w, y = cur / w;
                c.area++;
                c.sumX += x; c.sumY += y;
                c.sxx += (double) x * x; c.sxy += (double) x * y; c.syy += (double) y * y;
                if (x < c.minX) c.minX = x;
                if (x > c.maxX) c.maxX = x;
                if (y < c.minY) c.minY = y;
                if (y > c.maxY) c.maxY = y;
                if (x > 0 && label[cur - 1] == 0 && distMap[cur - 1] > thr) {
                    label[cur - 1] = c.id; queue[qt++] = cur - 1;
                }
                if (x < w - 1 && label[cur + 1] == 0 && distMap[cur + 1] > thr) {
                    label[cur + 1] = c.id; queue[qt++] = cur + 1;
                }
                if (y > 0 && label[cur - w] == 0 && distMap[cur - w] > thr) {
                    label[cur - w] = c.id; queue[qt++] = cur - w;
                }
                if (y < h - 1 && label[cur + w] == 0 && distMap[cur + w] > thr) {
                    label[cur + w] = c.id; queue[qt++] = cur + w;
                }
            }
            comps.add(c);
        }

        int maxDim = Math.max(w, h);
        List<Comp> candidates = new ArrayList<>();
        for (Comp c : comps) {
            int bw = c.maxX - c.minX + 1, bh = c.maxY - c.minY + 1;
            if (c.area < Math.max(150, w * h / 4000)) continue;
            if (Math.max(bw, bh) < maxDim * 0.07) continue;
            double elong = elongation(c);
            if (elong < 1.7 && Math.max(bw, bh) < 1.8 * Math.min(bw, bh)) continue;
            candidates.add(c);
        }
        candidates.sort((a, b2) -> Double.compare(
                b2.area * Math.sqrt(Math.min(6, elongation(b2))),
                a.area * Math.sqrt(Math.min(6, elongation(a)))));

        Detection best = null;
        double bestScore = -1;
        for (int i = 0; i < Math.min(4, candidates.size()); i++) {
            Detection d = fromComponent(img, label, w, h, candidates.get(i), expected, bg);
            if (d != null && score(d, expected) > bestScore) {
                bestScore = score(d, expected);
                best = d;
            }
        }
        return best;
    }

    private static double elongation(Comp c) {
        double mx = c.sumX / c.area, my = c.sumY / c.area;
        double cxx = c.sxx / c.area - mx * mx;
        double cyy = c.syy / c.area - my * my;
        double cxy = c.sxy / c.area - mx * my;
        double tr = cxx + cyy;
        double det = Math.sqrt(Math.max(0, (cxx - cyy) * (cxx - cyy) / 4 + cxy * cxy));
        double l1 = tr / 2 + det, l2 = Math.max(1e-6, tr / 2 - det);
        return Math.sqrt(l1 / l2);
    }

    // ---------- profile along the body axis ----------
    private static Detection fromComponent(int[] img, int[] label, int w, int h,
                                           Comp c, int expected, int[] bg) {
        double mx = c.sumX / c.area, my = c.sumY / c.area;
        double cxx = c.sxx / c.area - mx * mx;
        double cyy = c.syy / c.area - my * my;
        double cxy = c.sxy / c.area - mx * my;
        double ang = 0.5 * Math.atan2(2 * cxy, cxx - cyy);
        double ux = Math.cos(ang), uy = Math.sin(ang);
        if (ux < 0 || (ux == 0 && uy < 0)) { ux = -ux; uy = -uy; }
        double vx = -uy, vy = ux;

        double minU = 1e9, maxU = -1e9, minV = 1e9, maxV = -1e9;
        for (int y = c.minY; y <= c.maxY; y++) {
            for (int x = c.minX; x <= c.maxX; x++) {
                if (label[y * w + x] != c.id) continue;
                double dx = x - mx, dy = y - my;
                double u = dx * ux + dy * uy;
                double v = dx * vx + dy * vy;
                if (u < minU) minU = u;
                if (u > maxU) maxU = u;
                if (v < minV) minV = v;
                if (v > maxV) maxV = v;
            }
        }
        int gu = (int) Math.ceil(maxU - minU) + 1;
        int gv = (int) Math.ceil(maxV - minV) + 1;
        if (gu < 36 || gv < 8) return null;
        int[] colCount = new int[gu];
        int[] rowCount = new int[gv];
        for (int y = c.minY; y <= c.maxY; y++) {
            for (int x = c.minX; x <= c.maxX; x++) {
                if (label[y * w + x] != c.id) continue;
                double dx = x - mx, dy = y - my;
                int iu = (int) (dx * ux + dy * uy - minU);
                int iv = (int) (dx * vx + dy * vy - minV);
                if (iu >= 0 && iu < gu) colCount[iu]++;
                if (iv >= 0 && iv < gv) rowCount[iv]++;
            }
        }
        // body span: columns/rows with substantial fill (leads are thin, so their
        // columns fall below the threshold; the thick body stays above it)
        int[] uSpan = longestRunAbove(colCount, 0.32);
        int[] vSpan = longestRunAbove(rowCount, 0.35);
        if (uSpan == null || vSpan == null) return null;
        int bodyLen = uSpan[1] - uSpan[0] + 1;
        int bodyH = vSpan[1] - vSpan[0] + 1;
        if (bodyLen < 36 || bodyH < 8) return null;
        if (bodyLen < 1.6 * bodyH) return null; // not a resistor-like body

        int vInset = Math.max(1, (int) (bodyH * 0.18));
        int vLo = vSpan[0] + vInset, vHi = vSpan[1] - vInset;
        if (vHi < vLo) { vLo = vSpan[0]; vHi = vSpan[1]; }

        // per-column median color over the body's central strip
        int[][][] hist = new int[bodyLen][3][256];
        int[] cnt = new int[bodyLen];
        for (int y = c.minY; y <= c.maxY; y++) {
            for (int x = c.minX; x <= c.maxX; x++) {
                int idx = y * w + x;
                if (label[idx] != c.id) continue;
                double dx = x - mx, dy = y - my;
                int iu = (int) (dx * ux + dy * uy - minU) - uSpan[0];
                int iv = (int) (dx * vx + dy * vy - minV);
                if (iu < 0 || iu >= bodyLen || iv < vLo || iv > vHi) continue;
                int px = img[idx];
                hist[iu][0][r(px)]++;
                hist[iu][1][g(px)]++;
                hist[iu][2][b(px)]++;
                cnt[iu]++;
            }
        }
        int[][] col = new int[bodyLen][3];
        for (int i = 0; i < bodyLen; i++) {
            if (cnt[i] == 0) { col[i] = null; continue; }
            for (int ch = 0; ch < 3; ch++)
                col[i][ch] = percentile(hist[i][ch], cnt[i], 0.5);
        }
        // fill gaps by nearest neighbor, then light smoothing
        int last = -1;
        for (int i = 0; i < bodyLen; i++) {
            if (col[i] != null) {
                if (last >= 0 && i - last > 1)
                    for (int j = last + 1; j < i; j++) col[j] = col[last];
                last = i;
            }
        }
        if (last < 0) return null;
        for (int i = 0; i < bodyLen; i++) if (col[i] == null) col[i] = col[last];
        col = smooth(col, Math.max(1, bodyLen / 160));

        return segmentAndClassify(col, expected, bg);
    }

    private static int[] longestRunAbove(int[] counts, double fracOfMax) {
        int max = 0;
        for (int v : counts) max = Math.max(max, v);
        if (max == 0) return null;
        double thr = max * fracOfMax;
        int bestStart = -1, bestLen = 0, start = -1, gap = 0;
        for (int i = 0; i <= counts.length; i++) {
            boolean on = i < counts.length && counts[i] > thr;
            if (on) {
                if (start < 0) start = i;
                gap = 0;
            } else if (start >= 0) {
                gap++;
                if (gap > 3 || i == counts.length) {
                    int end = i - gap;
                    if (end - start + 1 > bestLen) { bestLen = end - start + 1; bestStart = start; }
                    start = -1; gap = 0;
                }
            }
        }
        if (bestStart < 0) return null;
        return new int[]{bestStart, bestStart + bestLen - 1};
    }

    private static int[][] smooth(int[][] col, int radius) {
        int n = col.length;
        int[][] out = new int[n][3];
        for (int i = 0; i < n; i++) {
            long[] s = new long[3];
            int cnt = 0;
            for (int j = Math.max(0, i - radius); j <= Math.min(n - 1, i + radius); j++) {
                s[0] += col[j][0]; s[1] += col[j][1]; s[2] += col[j][2]; cnt++;
            }
            out[i][0] = (int) (s[0] / cnt);
            out[i][1] = (int) (s[1] / cnt);
            out[i][2] = (int) (s[2] / cnt);
        }
        return out;
    }

    // ---------- band segmentation + classification ----------
    private static Detection segmentAndClassify(int[][] col, int expected, int[] bg) {
        int n = col.length;
        int[] base = dominantColor(col);
        double[] d = new double[n];
        for (int i = 0; i < n; i++) d[i] = dist(col[i], base);
        double[] sorted = d.clone();
        Arrays.sort(sorted);
        double p92 = sorted[(int) (n * 0.92)];

        List<int[]> bestSegs = null;
        double thr = Math.max(16, Math.min(52, 0.38 * p92));
        while (true) {
            List<int[]> segs = segmentsAt(d, thr, n);
            if (segs.size() == expected) { bestSegs = segs; break; }
            if (bestSegs == null || betterCount(segs.size(), bestSegs.size(), expected))
                bestSegs = segs;
            if (thr <= 11) break;
            thr = Math.max(11, thr * 0.75);
        }
        if (bestSegs == null || bestSegs.size() < 3) return null;
        List<int[]> segs = bestSegs;
        if (segs.size() > 6) {
            // keep the six strongest (peak distance), restore order
            List<int[]> byPeak = new ArrayList<>(segs);
            byPeak.sort((a, b2) -> Double.compare(peak(d, b2), peak(d, a)));
            segs = new ArrayList<>(byPeak.subList(0, 6));
            segs.sort((a, b2) -> a[0] - b2[0]);
        }

        int m = segs.size();
        int[][] segColors = new int[m][];
        for (int i = 0; i < m; i++) {
            int[] seg = segs.get(i);
            int wSeg = seg[1] - seg[0] + 1;
            int lo = seg[0] + wSeg / 5, hi = seg[1] - wSeg / 5;
            if (hi < lo) { lo = seg[0]; hi = seg[1]; }
            segColors[i] = medianColor(col, lo, hi);
        }
        return classify(segColors, m >= 4 && m <= 6);
    }

    private static boolean betterCount(int a, int b, int expected) {
        int da = Math.abs(a - expected), db = Math.abs(b - expected);
        if (da != db) return da < db;
        return a > b; // prefer finding more bands over fewer at equal distance
    }

    private static double peak(double[] d, int[] seg) {
        double p = 0;
        for (int i = seg[0]; i <= seg[1]; i++) p = Math.max(p, d[i]);
        return p;
    }

    private static List<int[]> segmentsAt(double[] d, double thr, int n) {
        List<int[]> raw = new ArrayList<>();
        int s = -1;
        for (int i = 0; i <= n; i++) {
            boolean on = i < n && d[i] > thr;
            if (on && s < 0) s = i;
            if (!on && s >= 0) { raw.add(new int[]{s, i - 1}); s = -1; }
        }
        int mergeGap = Math.max(2, n / 90);
        List<int[]> merged = new ArrayList<>();
        for (int[] seg : raw) {
            if (!merged.isEmpty() && seg[0] - merged.get(merged.size() - 1)[1] <= mergeGap)
                merged.get(merged.size() - 1)[1] = seg[1];
            else merged.add(seg);
        }
        int minWidth = Math.max(2, n / 140);
        merged.removeIf(seg -> seg[1] - seg[0] + 1 < minWidth);
        merged.removeIf(seg -> seg[1] - seg[0] + 1 > n * 0.30);
        // bands are inset from the body ends; segments glued to an edge are
        // end shading / shadow, not bands
        merged.removeIf(seg -> seg[0] <= 2 || seg[1] >= n - 3);
        return merged;
    }

    private static int[] dominantColor(int[][] col) {
        java.util.Map<Integer, long[]> buckets = new java.util.HashMap<>();
        int margin = col.length / 33;
        for (int x = margin; x < col.length - margin; x++) {
            int key = ((col[x][0] >> 5) << 6) | ((col[x][1] >> 5) << 3) | (col[x][2] >> 5);
            long[] a = buckets.computeIfAbsent(key, k -> new long[4]);
            a[0] += col[x][0]; a[1] += col[x][1]; a[2] += col[x][2]; a[3]++;
        }
        long[] best = null;
        for (long[] a : buckets.values()) if (best == null || a[3] > best[3]) best = a;
        return new int[]{(int) (best[0] / best[3]), (int) (best[1] / best[3]),
                (int) (best[2] / best[3])};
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

    /** Color distance at a given illumination scalar: a band in shade (or in
     *  bright light after normalization) is a scaled copy of its reference.
     *  The scalar is estimated jointly for all bands — per-band freedom would
     *  make brown indistinguishable from orange and black from gray. */
    private static double scaledDistance(BandColor c, int[] rgb, double s) {
        int cr = (c.argb >> 16) & 0xFF, cg = (c.argb >> 8) & 0xFF, cb = c.argb & 0xFF;
        double rm = (rgb[0] + cr * s) / 2.0;
        double dr = rgb[0] - cr * s, dg = rgb[1] - cg * s, db = rgb[2] - cb * s;
        return Math.sqrt((2 + rm / 256) * dr * dr + 4 * dg * dg
                + (2 + (255 - rm) / 256) * db * db);
    }

    private static double rolePenalty(BandColor c, int pos, int count) {
        int digits = count == 4 ? 2 : 3;
        if (pos < digits) {                       // digit band
            if (c == BandColor.GOLD || c == BandColor.SILVER) return 80;
            if (pos == 0 && c == BandColor.BLACK) return 25;
            return 0;
        }
        if (pos == digits) return 0;              // multiplier: any color
        if (pos == digits + 1)                    // tolerance band
            return c.isTolerance() ? 0 : 80;
        // temperature-coefficient band (6-band)
        return (c == BandColor.GOLD || c == BandColor.SILVER || c == BandColor.WHITE
                || c == BandColor.YELLOW || c == BandColor.ORANGE) ? 60 : 0;
    }

    private static Detection classify(int[][] segColors, boolean useRoles) {
        int m = segColors.length;
        // evaluate both reading directions; the tolerance end decides
        BandColor[] fwd = new BandColor[m];
        double[] fwdConf = new double[m];
        double fwdCost = classifyDir(segColors, false, useRoles, fwd, fwdConf);
        BandColor[] rev = new BandColor[m];
        double[] revConf = new double[m];
        double revCost = classifyDir(segColors, true, useRoles, rev, revConf);
        if (useRoles && revCost < fwdCost - 1e-9)
            return new Detection(rev, revConf, true);
        return new Detection(fwd, fwdConf, false);
    }

    private static double classifyDir(int[][] segColors, boolean reversed, boolean useRoles,
                                      BandColor[] out, double[] conf) {
        int m = segColors.length;
        // joint illumination estimate: the scalar that best explains all bands
        double bestS = 1.0, bestTotal = Double.MAX_VALUE;
        for (double s = 0.45; s <= 1.51; s += 0.05) {
            double total = 25 * Math.abs(Math.log(s / 0.95)); // mild prior
            for (int pos = 0; pos < m; pos++) {
                int idx = reversed ? m - 1 - pos : pos;
                double bc = Double.MAX_VALUE;
                for (BandColor c : BandColor.values()) {
                    if (c == BandColor.NONE) continue;
                    double cost = scaledDistance(c, segColors[idx], s)
                            + (useRoles ? rolePenalty(c, pos, m) : 0);
                    if (cost < bc) bc = cost;
                }
                total += bc;
            }
            if (total < bestTotal) { bestTotal = total; bestS = s; }
        }
        double total = 0;
        for (int pos = 0; pos < m; pos++) {
            int idx = reversed ? m - 1 - pos : pos;
            int[] rgb = segColors[idx];
            BandColor best = BandColor.BLACK;
            double bestCost = Double.MAX_VALUE, secondCost = Double.MAX_VALUE;
            for (BandColor c : BandColor.values()) {
                if (c == BandColor.NONE) continue;
                double cost = scaledDistance(c, rgb, bestS)
                        + (useRoles ? rolePenalty(c, pos, m) : 0);
                if (cost < bestCost) { secondCost = bestCost; bestCost = cost; best = c; }
                else if (cost < secondCost) secondCost = cost;
            }
            out[pos] = best;
            double rawDist = scaledDistance(best, rgb, bestS);
            double margin = Math.min(1, (secondCost - bestCost) / 60.0);
            conf[pos] = Math.max(0.05, Math.min(0.98,
                    (1 - rawDist / 200.0) * (0.55 + 0.45 * margin)));
            total += bestCost;
        }
        return total;
    }
}
