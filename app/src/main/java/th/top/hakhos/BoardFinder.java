package th.top.hakhos;

/**
 * หากรอบกระดาน 8x8 อัตโนมัติจากภาพหน้าจอ
 * อาศัยว่าช่องสว่าง (ไม่มีหมากวางเลย) สีเดียวกันหมด และช่องเข้มมีมุมที่เห็นพื้นเสมอ
 * รอบหยาบหาขนาด/ตำแหน่งคร่าวๆ แล้วรอบละเอียดเลื่อนทีละ 1–2 พิกเซลให้ขอบตรง
 */
public final class BoardFinder {
    private BoardFinder() {
    }

    /** px = ภาพทั้งจอ (0xRRGGBB) ขนาด w*h. คืน {left, top, size} หรือ null */
    public static float[] find(int[] px, int w, int h) {
        return find(px, w, h, false);
    }

    /** chess = true: ช่องสว่างก็มีหมากวางได้ จึงสุ่มเฉพาะมุมช่องทุกช่อง */
    public static float[] find(int[] px, int w, int h, boolean chess) {
        lightPts = chess ? DARK_PTS : LIGHT_PTS_CHECKERS;
        int minDim = Math.min(w, h);
        float bestScore = -1, bestS = 0, bestL = 0, bestT = 0;
        int maxScore = 32 * lightPts.length + 32 * 3;
        // รอบหยาบ
        float[][] cand = new float[4096][];
        int nc = 0;
        for (float S = minDim * 0.40f; S <= minDim * 1.001f; S += minDim * 0.01f) {
            float st = S / 32f;
            for (float t = 0; t + S <= h + 0.5f; t += st) {
                for (float l = 0; l + S <= w + 0.5f; l += st) {
                    int sc = score(px, w, h, l, t, S, 0.15f);
                    if (sc > bestScore) bestScore = sc;
                    if (sc >= maxScore * 0.9f) {
                        if (nc < cand.length) cand[nc++] = new float[]{l, t, S, sc};
                    }
                }
            }
        }
        if (bestScore < maxScore * 0.9f) return null;
        // ใหญ่สุดที่คะแนนใกล้สูงสุด = กระดานเต็ม (กระดานย่อยข้างในก็ได้คะแนนเต็มเหมือนกัน)
        float[] pick = null;
        for (int i = 0; i < nc; i++) {
            float[] c = cand[i];
            if (c[3] < bestScore - 3) continue;
            if (pick == null || c[2] > pick[2] + 0.5f || (Math.abs(c[2] - pick[2]) <= 0.5f && c[3] > pick[3])) pick = c;
        }
        if (pick == null) return null;
        bestL = pick[0];
        bestT = pick[1];
        bestS = pick[2];
        // รอบละเอียด
        float span = bestS / 16f;
        int fineBest = -1;
        float fl = bestL, ft = bestT, fs = bestS;
        for (float S = bestS - span; S <= bestS + span; S += 2f) {
            if (S > minDim + 1) continue;
            for (float t = bestT - span; t <= bestT + span; t += 2f) {
                for (float l = bestL - span; l <= bestL + span; l += 2f) {
                    if (l < -2 || t < -2 || l + S > w + 2 || t + S > h + 2) continue;
                    int sc = score(px, w, h, l, t, S, 0.04f);
                    if (sc > fineBest || (sc == fineBest && S > fs)) {
                        fineBest = sc;
                        fl = l;
                        ft = t;
                        fs = S;
                    }
                }
            }
        }
        if (fineBest < maxScore * 0.85f) return null;
        return new float[]{Math.max(0, fl), Math.max(0, ft), Math.min(fs, minDim)};
    }

    private static int at(int[] px, int w, int h, float x, float y) {
        int xi = Math.round(x), yi = Math.round(y);
        if (xi < 0) xi = 0;
        if (yi < 0) yi = 0;
        if (xi >= w) xi = w - 1;
        if (yi >= h) yi = h - 1;
        return px[yi * w + xi];
    }

    private static final float[][] LIGHT_PTS_CHECKERS = {{0.5f, 0.5f}, {0, 0.5f}, {1, 0.5f}, {0.5f, 0}, {0.5f, 1}};
    private static float[][] lightPts = LIGHT_PTS_CHECKERS;
    private static final float[][] DARK_PTS = {{0, 0}, {0, 1}, {1, 1}};

    /** คะแนน = จำนวนจุดสุ่มที่สีเข้ากับสีช่องสว่าง/ช่องเข้มเฉลี่ย */
    static int score(int[] px, int w, int h, float l, float t, float S, float o) {
        float c = S / 8f;
        int[] lr = new int[160], lg = new int[160], lb = new int[160];
        int[] dr = new int[96], dg = new int[96], db = new int[96];
        int nl = 0, nd = 0;
        long sLr = 0, sLg = 0, sLb = 0, sDr = 0, sDg = 0, sDb = 0;
        for (int r = 0; r < 8; r++) {
            for (int q = 0; q < 8; q++) {
                float x0 = l + q * c, y0 = t + r * c;
                boolean light = ((r + q) & 1) == 0;
                float[][] pts = light ? lightPts : DARK_PTS;
                for (float[] p : pts) {
                    float fx = p[0] == 0 ? o : p[0] == 1 ? 1 - o : p[0];
                    float fy = p[1] == 0 ? o : p[1] == 1 ? 1 - o : p[1];
                    int v = at(px, w, h, x0 + fx * c, y0 + fy * c);
                    int R = (v >> 16) & 255, G = (v >> 8) & 255, B = v & 255;
                    if (light) {
                        lr[nl] = R; lg[nl] = G; lb[nl] = B; nl++;
                        sLr += R; sLg += G; sLb += B;
                    } else {
                        dr[nd] = R; dg[nd] = G; db[nd] = B; nd++;
                        sDr += R; sDg += G; sDb += B;
                    }
                }
            }
        }
        float mLr = sLr / (float) nl, mLg = sLg / (float) nl, mLb = sLb / (float) nl;
        float mDr = sDr / (float) nd, mDg = sDg / (float) nd, mDb = sDb / (float) nd;
        float contrast = Math.abs(mLr - mDr) + Math.abs(mLg - mDg) + Math.abs(mLb - mDb);
        if (contrast < 60) return 0;
        if (mLr + mLg + mLb <= mDr + mDg + mDb + 30) return 0; // ช่องมุมซ้ายบนต้องเป็นช่องสว่าง
        float tol = Math.max(45f, contrast * 0.4f);
        int sc = 0;
        for (int i = 0; i < nl; i++) {
            if (Math.abs(lr[i] - mLr) + Math.abs(lg[i] - mLg) + Math.abs(lb[i] - mLb) < tol) sc++;
        }
        for (int i = 0; i < nd; i++) {
            if (Math.abs(dr[i] - mDr) + Math.abs(dg[i] - mDg) + Math.abs(db[i] - mDb) < tol) sc++;
        }
        return sc;
    }

    /**
     * กระดานสีเดียวมีเส้นตาราง (เช่นหมากรุกไทย): หาเส้นมืดบางๆ 9 เส้นที่ห่างเท่ากันทั้งแนวตั้งและแนวนอน
     * คืน {ซ้าย, บน, ขนาด} หรือ null
     */
    public static float[] findGrid(int[] px, int w, int h) {
        int[] lum = new int[w * h];
        for (int i = 0; i < w * h; i++) {
            int p = px[i];
            lum[i] = (((p >> 16) & 255) * 30 + ((p >> 8) & 255) * 59 + (p & 255) * 11) / 100;
        }
        // คะแนนเส้น: จุดนั้นมืดกว่าสองข้าง (±3 px) — มัธยฐานตามแนวเส้น (กันหมากบัง)
        float[] colS = lineScore(lum, w, h, true), rowS = lineScore(lum, w, h, false);
        int minSide = Math.min(w, h);
        float best = 0;
        float[] res = null;
        for (float s = minSide * 0.45f / 8f; s <= minSide * 1.02f / 8f; s += 0.25f) {
            float[] bx = bestOffset(colS, s), by = bestOffset(rowS, s);
            if (bx == null || by == null) continue;
            float sc = bx[1] + by[1];
            if (sc > best) { best = sc; res = new float[]{bx[0], by[0], s * 8}; }
        }
        if (res == null || best < 7 * 2 * 8f) return null;   // เส้นต้องชัดพอ
        // ละเอียดขึ้น: หาจุดกลางของเส้นในทั้ง 7 เส้น (ถ่วงด้วยคะแนน) แล้วฟิตเส้นตรง x = o + k·s
        float[] fx = refine(colS, res[0], res[2] / 8f), fy = refine(rowS, res[1], res[2] / 8f);
        float sAvg = (fx[1] + fy[1]) / 2f;
        return new float[]{fx[0], fy[0], sAvg * 8f};
    }

    private static float[] refine(float[] sc, float o, float s) {
        double sk = 0, sx = 0, skk = 0, skx = 0;
        int n = 0;
        for (int k = 1; k <= 7; k++) {
            int c = Math.round(o + k * s);
            double ws = 0, wx = 0;
            for (int d = -5; d <= 5; d++) {
                int x = c + d;
                if (x < 0 || x >= sc.length) continue;
                ws += sc[x];
                wx += sc[x] * x;
            }
            if (ws <= 0) continue;
            double xc = wx / ws;
            sk += k; sx += xc; skk += k * k; skx += k * xc;
            n++;
        }
        if (n < 4) return new float[]{o, s};
        double den = n * skk - sk * sk;
        double ss = (n * skx - sk * sx) / den, oo = (sx - ss * sk) / n;
        return new float[]{(float) oo, (float) ss};
    }

    private static float[] lineScore(int[] lum, int w, int h, boolean vertical) {
        int n = vertical ? w : h, m = vertical ? h : w;
        float[] out = new float[n];
        int[] buf = new int[m / 4 + 1];
        for (int a = 6; a < n - 6; a++) {
            int k = 0;
            for (int b = 0; b < m; b += 4) {
                int c = vertical ? lum[b * w + a] : lum[a * w + b];
                int l = vertical ? lum[b * w + a - 6] : lum[(a - 6) * w + b];
                int r = vertical ? lum[b * w + a + 6] : lum[(a + 6) * w + b];
                if (k < buf.length) buf[k++] = Math.min(l, r) - c;
            }
            java.util.Arrays.sort(buf, 0, k);
            out[a] = Math.max(0, buf[(int) (k * 0.7f)]);   // กระดานกว้างไม่เต็มจอ: ใช้เปอร์เซ็นไทล์ 70 แทนมัธยฐาน
        }
        return out;
    }

    /** ออฟเซ็ตที่ทำให้ 9 เส้นห่าง s ได้คะแนนรวมสูงสุด (ทุกเส้นต้องมีคะแนน) */
    private static float[] bestOffset(float[] sc, float s) {
        float best = -1, bo = -1;
        for (int o = 0; o + 8 * s < sc.length - 1; o++) {
            float tot = 0, mn = Float.MAX_VALUE;
            for (int k = 0; k <= 8; k++) {
                int x = Math.round(o + k * s);
                float v = 0;
                for (int d = -2; d <= 2; d++) v = Math.max(v, sc[Math.max(0, Math.min(sc.length - 1, x + d))]);
                if (k > 0 && k < 8) { tot += v; mn = Math.min(mn, v); }   // นับแค่เส้นใน 7 เส้น (ขอบนอกอาจเป็นกรอบสีอื่น)
            }
            if (mn < 4) continue;
            if (tot > best) { best = tot; bo = o; }
        }
        return bo < 0 ? null : new float[]{bo, best};
    }
}
