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
}
