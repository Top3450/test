package th.top.hakhos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * สนุกเกอร์/พูล: หาโต๊ะ, หาลูกจากสีที่ต่างจากผ้า, แล้วคำนวณช็อตแทงลงหลุมที่ง่ายที่สุด
 * ใช้ได้ทุกเกมที่มองโต๊ะจากด้านบน (กรอบโต๊ะปรับเองได้เหมือนหมากฮอส)
 */
public final class PoolVision {
    public static final class Ball {
        public float x, y, d;       // พิกัดจอ, เส้นผ่านศูนย์กลาง
        public int rgb;
        public String name;         // ชื่อสี
        public boolean cue, cluster;
        public float satFrac;
        public float localR;        // รัศมีที่วัดได้ของลูกนี้ (แม่นเมื่อลูกอยู่เดี่ยว)
        public float whiteFrac;     // สัดส่วนข้างในที่เป็นสีขาว
        public float score;
    }

    public static final class Shot {
        public Ball target;
        public float gx, gy;        // ตำแหน่งลูกเงา (จุดที่ลูกขาวต้องไปชน)
        public float px, py;        // หลุม
        public int pocket;          // 0-5
        public float cutDeg, score, dist;
    }

    public static final String[] POCKETS = {"มุมซ้ายบน", "กลางบน", "มุมขวาบน", "มุมซ้ายล่าง", "กลางล่าง", "มุมขวาล่าง"};

    public static boolean DEBUG = false;

    private PoolVision() {
    }

    public static int cd(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    public static float[] hsv(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
        float h = 0, d = mx - mn;
        if (d > 0) {
            if (mx == R) h = ((G - B) / d) % 6f;
            else if (mx == G) h = (B - R) / d + 2f;
            else h = (R - G) / d + 4f;
            h *= 60f;
            if (h < 0) h += 360f;
        }
        return new float[]{h, mx == 0 ? 0 : d / mx, mx / 255f};
    }

    public static String colorName(int p) {
        float[] h = hsv(p);
        if (h[2] < 0.22f) return "ดำ";
        if (h[1] < 0.22f) return h[2] > 0.7f ? "ขาว" : "เทา";
        float hu = h[0];
        if (hu < 15 || hu >= 340) return h[1] < 0.55f && h[2] > 0.7f ? "ชมพู" : "แดง";
        if (hu < 40) return h[2] < 0.55f ? "น้ำตาล" : "ส้ม";
        if (hu < 70) return "เหลือง";
        if (hu < 170) return "เขียว";
        if (hu < 260) return "น้ำเงิน";
        if (hu < 340) return h[2] > 0.7f ? "ชมพู" : "ม่วง";
        return "แดง";
    }

    /* ---------------- หาโต๊ะอัตโนมัติ: ก้อนสีผ้าที่ใหญ่ที่สุด ---------------- */

    /** คืน {left, top, width, height} ของพื้นผ้า หรือ null */
    public static float[] findTable(int[] px, int w, int h) {
        return findTable((x, y) -> px[clampI(y, h) * w + clampI(x, w)], w, h);
    }

    /** หากรอบผ้า (เส้นจมูกยางทั้ง 4 ด้าน) จากภาพทั้งจอ */
    public static float[] findTable(BoardReader.Pixels px, int w, int h) {
        int st = Math.max(2, Math.min(w, h) / 200);
        int gw = w / st, gh = h / st;
        // สีผ้า = สีสดที่พบบ่อยสุดบริเวณกลางจอ (โต๊ะอยู่กลางจอเสมอ; ขอบจอมักเป็นพื้นไม้/ฉาก)
        int[] hist = new int[36];
        for (int y = gh * 3 / 10; y < gh * 7 / 10; y++) {
            for (int x = gw * 3 / 10; x < gw * 7 / 10; x++) {
                float[] hv = hsv(px.rgb(x * st, y * st));
                if (hv[1] < 0.35f || hv[2] < 0.25f) continue;
                hist[Math.min(35, (int) (hv[0] / 10))]++;
            }
        }
        int best = 0;
        for (int i = 1; i < 36; i++) if (hist[i] > hist[best]) best = i;
        if (hist[best] == 0) return null;
        // ละเอียดขึ้น: ค่ากลางของ hue ในช่องที่ชนะ ±1 ช่อง
        float hsum = 0; int hn = 0;
        for (int y = gh * 3 / 10; y < gh * 7 / 10; y++) for (int x = gw * 3 / 10; x < gw * 7 / 10; x++) {
            float[] hv = hsv(px.rgb(x * st, y * st));
            if (hv[1] < 0.35f || hv[2] < 0.25f) continue;
            float d = hv[0] - (best * 10 + 5);
            if (d > 180) d -= 360; if (d < -180) d += 360;
            if (Math.abs(d) <= 15) { hsum += d; hn++; }
        }
        float hue = best * 10 + 5 + (hn > 0 ? hsum / hn : 0);
        boolean[] m = new boolean[gw * gh];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            float[] hv = hsv(px.rgb(x * st, y * st));
            float d = Math.abs(hv[0] - hue);
            if (d > 180) d = 360 - d;
            m[y * gw + x] = d < 16 && hv[1] > 0.35f && hv[2] > 0.3f;   // ผ้าทั้งผืน (ไล่สีได้) + ยางขอบสีเดียวกัน
        }
        // ก้อนที่ใหญ่ที่สุดที่แตะกลางจอ
        int[] lab = new int[gw * gh];
        int[] stack = new int[gw * gh];
        int bestN = 0, bx0 = 0, by0 = 0, bx1 = 0, by1 = 0, id = 0;
        for (int i = 0; i < gw * gh; i++) {
            if (!m[i] || lab[i] != 0) continue;
            id++;
            int sp = 0, n = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            boolean center = false;
            stack[sp++] = i;
            lab[i] = id;
            while (sp > 0) {
                int k = stack[--sp], x = k % gw, y = k / gw;
                n++;
                if (x > gw * 0.35f && x < gw * 0.65f && y > gh * 0.35f && y < gh * 0.65f) center = true;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                if (x > 0 && m[k - 1] && lab[k - 1] == 0) { lab[k - 1] = id; stack[sp++] = k - 1; }
                if (x < gw - 1 && m[k + 1] && lab[k + 1] == 0) { lab[k + 1] = id; stack[sp++] = k + 1; }
                if (y > 0 && m[k - gw] && lab[k - gw] == 0) { lab[k - gw] = id; stack[sp++] = k - gw; }
                if (y < gh - 1 && m[k + gw] && lab[k + gw] == 0) { lab[k + gw] = id; stack[sp++] = k + gw; }
            }
            if (center && n > bestN) { bestN = n; bx0 = x0; by0 = y0; bx1 = x1; by1 = y1; }
        }
        float L = bx0 * st, T = by0 * st, R = (bx1 + 1) * st, B = (by1 + 1) * st;
        if (bestN < gw * gh * 0.08f || R - L < 100 || B - T < 60) return null;
        // ขอบยาง (cushion) อยู่ในก้อนเดียวกับผ้า: หาเส้นจมูกยาง = จุดที่สว่าง→มืดลงชัดๆ ด้านในสุดของแถบขอบ
        float nl = nose(px, w, h, L, T, R, B, 0), nr = nose(px, w, h, L, T, R, B, 1);
        float nt = nose(px, w, h, L, T, R, B, 2), nb = nose(px, w, h, L, T, R, B, 3);
        if (nl > 0) L = nl;
        if (nr > 0) R = nr;
        if (nt > 0) T = nt;
        if (nb > 0) B = nb;
        return new float[]{L, T, R - L, B - T};
    }

    /**
     * side 0=ซ้าย 1=ขวา 2=บน 3=ล่าง: ตำแหน่งจมูกยาง หรือ -1
     * เดินจากขอบนอกเข้าใน หา "สว่าง→มืด" ที่ชันที่สุดอันในสุดของแถบขอบ ละเอียดระดับเศษพิกเซล แล้วเอามัธยฐาน 12 แนว (เว้นหลุม)
     */
    private static float nose(BoardReader.Pixels px, int w, int h, float L, float T, float R, float B, int side) {
        boolean horiz = side < 2;
        float span = horiz ? R - L : B - T;
        int band = Math.round(span * 0.12f);
        float[] f = {0.12f, 0.18f, 0.25f, 0.31f, 0.37f, 0.43f, 0.57f, 0.63f, 0.69f, 0.75f, 0.82f, 0.88f};
        float[] found = new float[f.length];
        int n = 0;
        int[] v = new int[band + 8];
        for (float fr : f) {
            int fixed = Math.round(horiz ? T + (B - T) * fr : L + (R - L) * fr);
            int start = Math.round(side == 0 ? L : side == 1 ? R - 1 : side == 2 ? T : B - 1);
            int step = (side == 0 || side == 2) ? 1 : -1;
            for (int k = 0; k < band + 8; k++) {
                int a = start + step * k;
                int p = horiz ? px.rgb(clampI(a, w), clampI(fixed, h)) : px.rgb(clampI(fixed, w), clampI(a, h));
                v[k] = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255));
            }
            int inner = -1;
            for (int k = 0; k < band; k++) {
                int d = v[k] - v[k + 4];
                if (d > Math.max(35, v[k] / 4)) inner = k;
            }
            if (inner < 0) continue;
            // จุดชันสุดรอบๆ (ความต่างทีละ 1 พิกเซล) + พาราโบลาหาเศษพิกเซล
            int bk = inner;
            int bd = -999;
            for (int k = Math.max(0, inner - 1); k <= inner + 5 && k + 1 < v.length; k++) {
                int d = v[k] - v[k + 1];
                if (d > bd) { bd = d; bk = k; }
            }
            float sub = 0.5f;
            if (bk > 0 && bk + 2 < v.length) {
                float dm = v[bk - 1] - v[bk], d0 = v[bk] - v[bk + 1], dp = v[bk + 1] - v[bk + 2];
                float den = dm - 2 * d0 + dp;
                if (Math.abs(den) > 1e-3f) sub = 0.5f + Math.max(-0.5f, Math.min(0.5f, 0.5f * (dm - dp) / den));
            }
            found[n++] = start + step * (bk + sub);
        }
        if (n < 4) return -1;
        Arrays.sort(found, 0, n);
        return n % 2 == 1 ? found[n / 2] : (found[n / 2 - 1] + found[n / 2]) / 2;
    }

    private static int clampI(int v, int n) {
        return v < 0 ? 0 : v >= n ? n - 1 : v;
    }

    /* ---------------- หาลูก ---------------- */

    public static List<Ball> balls(BoardReader.Pixels px, float l, float t, float w, float h) {
        return balls(px, l, t, w, h, null);
    }

    /** ignore = {x, y, w, h} บริเวณที่ไม่ต้องอ่าน (ปุ่มลอยของแอพเอง) */
    public static List<Ball> balls(BoardReader.Pixels px, float l, float t, float w, float h, float[] ignore) {
        float shortSide = Math.min(w, h);
        int st = Math.max(1, Math.round(shortSide / 400f));
        int gw = Math.max(16, (int) (w / st)), gh = Math.max(16, (int) (h / st));
        int n = gw * gh;
        int[] g = new int[n];
        boolean[] om = new boolean[n];
        for (int y = 0; y < gh; y++) {
            int sy = Math.round(t + y * st);
            for (int x = 0; x < gw; x++) {
                int sx = Math.round(l + x * st), i = y * gw + x;
                boolean skip = ignore != null && sx >= ignore[0] && sx < ignore[0] + ignore[2] && sy >= ignore[1] && sy < ignore[1] + ignore[3];
                int p = skip ? 0 : px.rgb(sx, sy);
                om[i] = skip || ours(p);
                g[i] = p;
            }
        }
        // เส้น/จุดที่แอพวาดเอง (รวมขอบเบลอรอบๆ): เติมด้วยสีข้างๆ ไม่ให้เกิดขอบ
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                int i = y * gw + x;
                boolean near = om[i] || (x > 0 && om[i - 1]) || (x < gw - 1 && om[i + 1]) || (y > 0 && om[i - gw]) || (y < gh - 1 && om[i + gw]);
                if (near) g[i] = x > 0 ? g[i - 1] : (y > 0 ? g[i - gw] : g[i]);
            }
        }
        // สีผ้าเฉพาะที่ (ผ้าไล่สี กลางสว่าง ขอบมืด): มัธยฐานแต่ละบล็อก
        int bx = 12, by = Math.max(4, Math.round(12f * gh / gw));
        int[] bgc = new int[bx * by];
        int[] cr = new int[4096], cg = new int[4096], cb = new int[4096];
        for (int j = 0; j < by; j++) {
            for (int i = 0; i < bx; i++) {
                int x0 = i * gw / bx, x1 = (i + 1) * gw / bx, y0 = j * gh / by, y1 = (j + 1) * gh / by, c = 0;
                for (int y = y0; y < y1; y += 2) for (int x = x0; x < x1; x += 2) {
                    if (c >= 4096) break;
                    int p = g[y * gw + x];
                    cr[c] = (p >> 16) & 255; cg[c] = (p >> 8) & 255; cb[c] = p & 255; c++;
                }
                if (c == 0) continue;
                Arrays.sort(cr, 0, c); Arrays.sort(cg, 0, c); Arrays.sort(cb, 0, c);
                bgc[j * bx + i] = cr[c / 2] << 16 | cg[c / 2] << 8 | cb[c / 2];
            }
        }
        BG bgm = new BG(bgc, bx, by, l, t, w, h);
        // ขอบ (Sobel ทุกช่องสี เลือกช่องที่แรงสุด)
        int ne = 0;
        float[] ex = new float[n / 2], ey = new float[n / 2], eu = new float[n / 2], ev = new float[n / 2];
        for (int y = 1; y < gh - 1 && ne < ex.length; y++) {
            for (int x = 1; x < gw - 1 && ne < ex.length; x++) {
                int i = y * gw + x;
                int bm = 0, bgx = 0, bgy = 0;
                for (int sh = 16; sh >= 0; sh -= 8) {
                    int a00 = (g[i - gw - 1] >> sh) & 255, a01 = (g[i - gw] >> sh) & 255, a02 = (g[i - gw + 1] >> sh) & 255;
                    int a10 = (g[i - 1] >> sh) & 255, a12 = (g[i + 1] >> sh) & 255;
                    int a20 = (g[i + gw - 1] >> sh) & 255, a21 = (g[i + gw] >> sh) & 255, a22 = (g[i + gw + 1] >> sh) & 255;
                    int sx = (a02 + 2 * a12 + a22) - (a00 + 2 * a10 + a20);
                    int sy = (a20 + 2 * a21 + a22) - (a00 + 2 * a01 + a02);
                    int m = sx * sx + sy * sy;
                    if (m > bm) { bm = m; bgx = sx; bgy = sy; }
                }
                if (bm < 110 * 110) continue;
                float m = (float) Math.sqrt(bm);
                ex[ne] = x; ey[ne] = y; eu[ne] = bgx / m; ev[ne] = bgy / m; ne++;
            }
        }
        float[] acc = new float[n], S = new float[n];
        // ขนาดลูก: ใช้ที่จำไว้ถ้าสมเหตุสมผล ไม่งั้นหาเอง (ลองหลายรัศมี เลือกที่วงกลมคมสุด)
        float Rf = knownR;
        boolean valid = Rf >= shortSide / 70f && Rf <= shortSide / 20f;
        // วัดขนาดลูกใหม่เป็นระยะ (กันค่าที่จำไว้ผิดค้างตลอด)
        boolean est = !valid || (++ballCalls % 20 == 0);
        float R;
        if (est) {
            float r0 = Math.max(3f, shortSide / 70f / st), r1 = shortSide / 22f / st;
            float bestSc = 0;
            R = -1;
            float[] rads = new float[64];
            int nr = 0;
            for (float r = r0; r <= r1 && nr < 60; r += 1f) rads[nr++] = r;
            float Rc = -1;
            for (int ri = 0; ri < nr + 2; ri++) {
                float r;
                if (ri < nr) r = rads[ri];
                else {
                    if (ri == nr) Rc = R;
                    if (Rc < 0) break;
                    r = ri == nr ? Rc - 0.5f : Rc + 0.5f;   // ปรับละเอียดรอบค่าที่ดีสุด
                }
                if (r < 2) continue;
                Arrays.fill(acc, 0);
                vote(acc, gw, gh, ex, ey, eu, ev, ne, r);
                box3(acc, S, gw, gh);
                float[] top = topPeaks(S, gw, gh, r, 10, l, t, w, h, st);
                float sc = 0;
                for (int k = 0; k < top.length; k += 3) {
                    // วงเลขบนลูกก็กลม: นับเฉพาะวงที่ข้างนอกเป็นผ้า (ลูกจริง)
                    int cl = 0;
                    for (int q = 0; q < 16; q++) {
                        double a = q * Math.PI / 8;
                        int xx = Math.round(top[k] + (float) Math.cos(a) * r * 1.4f), yy = Math.round(top[k + 1] + (float) Math.sin(a) * r * 1.4f);
                        if (xx < 0 || yy < 0 || xx >= gw || yy >= gh) continue;
                        if (cd(g[yy * gw + xx], bgm.at(l + xx * st, t + yy * st)) < 45) cl++;
                    }
                    sc += top[k + 2] * (0.15f + cl / 16f);
                }
                sc /= (float) (2 * Math.PI * r);
                if (sc > bestSc) { bestSc = sc; R = r; }
            }
            if (valid && R > 0 && Math.abs(R * st - Rf) < Rf * 0.12f) R = Rf / st;   // ค่าที่จำไว้ยังถูก: ใช้ต่อ (นิ่งกว่า)
            if (R < 0) { lastInfo = "no-edge e" + ne; return new ArrayList<>(); }
        } else {
            R = Rf / st;
        }
        Arrays.fill(acc, 0);
        for (float dr = -1f; dr <= 1.01f; dr += 0.5f) vote(acc, gw, gh, ex, ey, eu, ev, ne, R + dr);
        box3(acc, S, gw, gh);
        float norm = (float) (2 * Math.PI * R) * 5f;
        float[] peaks = topPeaks(S, gw, gh, R, 40, l, t, w, h, st);
        float RF = R * st;
        List<Ball> out = new ArrayList<>();
        List<float[]> scored = new ArrayList<>();
        for (int k = 0; k < peaks.length; k += 3) {
            float sc = peaks[k + 2] / norm;
            if (sc < 0.5f) continue;
            float cx = l + peaks[k] * st, cy = t + peaks[k + 1] * st;
            // ปรับจุดศูนย์กลางให้แม่นที่ความละเอียดเต็ม: ขอบวงกลมคมที่สุด
            float bestE = -1, fx = cx, fy = cy;
            for (int dy = -st; dy <= st; dy++) for (int dx = -st; dx <= st; dx++) {
                float e = ringEdge(px, cx + dx, cy + dy, RF, 24, null);
                if (e > bestE) { bestE = e; fx = cx + dx; fy = cy + dy; }
            }
            cx = fx; cy = fy;
            if (!insidePlay(cx, cy, RF, l, t, w, h)) continue;
            if (ignore != null && cx > ignore[0] - RF && cx < ignore[0] + ignore[2] + RF && cy > ignore[1] - RF && cy < ignore[1] + ignore[3] + RF) continue;
            float[] sup = new float[1];
            ringEdge(px, cx, cy, RF, 24, sup);
            Ball b = describe(px, cx, cy, RF, bgm);
            if (b == null) continue;              // ข้างในเป็นผ้า = วงเล็ง/วงไฮไลต์ของเกม ไม่ใช่ลูก
            if (sup[0] < 0.35f) continue;
            scored.add(new float[]{sc + sup[0] * 0.5f, out.size()});
            b.score = sc;
            out.add(b);
        }
        scored.sort((p, q) -> Float.compare(q[0], p[0]));
        List<Ball> res = new ArrayList<>();
        for (float[] s : scored) {
            Ball b = out.get((int) s[1]);
            boolean dup = false;
            for (Ball o : res) if (Math.hypot(o.x - b.x, o.y - b.y) < RF * 1.6f) { dup = true; break; }
            if (!dup) res.add(b);
            if (res.size() >= 22) break;
        }
        // ขนาดลูกจริง: วัดจากลูกที่อยู่เดี่ยวๆ
        List<Float> rs = new ArrayList<>();
        for (Ball b : res) {
            float near = Float.MAX_VALUE;
            for (Ball o : res) if (o != b) near = Math.min(near, (float) Math.hypot(o.x - b.x, o.y - b.y));
            if (near < RF * 2.8f) continue;
            float lr = measureR(px, b.x, b.y, RF);
            if (lr > 0) { b.localR = lr; rs.add(lr); }
        }
        lastInfo = "R" + Math.round(RF) + (est ? "?" : "") + " e" + ne + " p" + peaks.length / 3;
        if (!est && res.size() < 3) {
            // ขนาดที่จำไว้ใช้ไม่ได้กับภาพนี้ (เช่นค่าเก่าผิด/เปลี่ยนเกม): วัดใหม่จากภาพ
            knownR = 0;
            return balls(px, l, t, w, h, ignore);
        }
        if (rs.size() >= (est ? 2 : 3)) {
            java.util.Collections.sort(rs);
            float rr = rs.get(rs.size() / 2);
            if ((est || Math.abs(rr - RF) > RF * 0.12f) && rr >= shortSide / 70f && rr <= shortSide / 20f) knownR = rr;
        } else if (est && res.size() >= 2) {
            knownR = RF;
        }
        return res;
    }

    private static int ballCalls;

    /** ข้อมูลวินิจฉัยของการอ่านลูกครั้งล่าสุด (แสดงบนแถบข้อความเมื่อไม่เห็นลูก) */
    public static volatile String lastInfo = "";

    /** สีผ้าเฉพาะที่ แบบไล่ระดับ (bilinear ระหว่างบล็อก) */
    private static final class BG {
        final int[] c; final int bx, by; final float l, t, w, h;
        BG(int[] c, int bx, int by, float l, float t, float w, float h) { this.c = c; this.bx = bx; this.by = by; this.l = l; this.t = t; this.w = w; this.h = h; }
        int at(float x, float y) {
            float fx = (x - l) / w * bx - 0.5f, fy = (y - t) / h * by - 0.5f;
            int x0 = Math.max(0, Math.min(bx - 1, (int) Math.floor(fx))), y0 = Math.max(0, Math.min(by - 1, (int) Math.floor(fy)));
            int x1 = Math.min(bx - 1, x0 + 1), y1 = Math.min(by - 1, y0 + 1);
            float ax = Math.max(0, Math.min(1, fx - x0)), ay = Math.max(0, Math.min(1, fy - y0));
            int out = 0;
            for (int sh = 16; sh >= 0; sh -= 8) {
                float v = ((c[y0 * bx + x0] >> sh) & 255) * (1 - ax) * (1 - ay) + ((c[y0 * bx + x1] >> sh) & 255) * ax * (1 - ay)
                        + ((c[y1 * bx + x0] >> sh) & 255) * (1 - ax) * ay + ((c[y1 * bx + x1] >> sh) & 255) * ax * ay;
                out |= Math.round(v) << sh;
            }
            return out;
        }
    }

    private static void vote(float[] acc, int gw, int gh, float[] ex, float[] ey, float[] eu, float[] ev, int ne, float r) {
        for (int k = 0; k < ne; k++) {
            int x1 = Math.round(ex[k] + eu[k] * r), y1 = Math.round(ey[k] + ev[k] * r);
            if (x1 >= 0 && y1 >= 0 && x1 < gw && y1 < gh) acc[y1 * gw + x1] += 1;
            int x2 = Math.round(ex[k] - eu[k] * r), y2 = Math.round(ey[k] - ev[k] * r);
            if (x2 >= 0 && y2 >= 0 && x2 < gw && y2 < gh) acc[y2 * gw + x2] += 1;
        }
    }

    private static void box3(float[] a, float[] s, int gw, int gh) {
        Arrays.fill(s, 0);
        for (int y = 1; y < gh - 1; y++) for (int x = 1; x < gw - 1; x++) {
            int i = y * gw + x;
            s[i] = a[i - gw - 1] + a[i - gw] + a[i - gw + 1] + a[i - 1] + a[i] + a[i + 1] + a[i + gw - 1] + a[i + gw] + a[i + gw + 1];
        }
    }

    /** จุดยอดสูงสุด k จุด (ห่างกัน ≥ 1.5r) ที่อยู่ในพื้นที่เล่นได้ คืน {x,y,v,...} ในพิกัดกริด */
    private static float[] topPeaks(float[] S, int gw, int gh, float r, int k, float l, float t, float w, float h, int st) {
        float[] px = new float[k], py = new float[k], pv = new float[k];
        int cnt = 0;
        float min2 = (1.5f * r) * (1.5f * r);
        for (int y = 1; y < gh - 1; y++) {
            for (int x = 1; x < gw - 1; x++) {
                int i = y * gw + x;
                float v = S[i];
                if (v <= 0 || (cnt == k && v <= pv[k - 1])) continue;
                if (v < S[i - 1] || v < S[i + 1] || v < S[i - gw] || v < S[i + gw] || v < S[i - gw - 1] || v < S[i + gw + 1] || v < S[i - gw + 1] || v < S[i + gw - 1]) continue;
                if (!insidePlay(l + x * st, t + y * st, r * st, l, t, w, h)) continue;
                // ใกล้ยอดเดิม: เก็บอันที่สูงกว่า
                int j = -1;
                for (int q = 0; q < cnt; q++) { float dx = px[q] - x, dy = py[q] - y; if (dx * dx + dy * dy < min2) { j = q; break; } }
                if (j >= 0) {
                    if (pv[j] >= v) continue;
                    for (int q = j; q < cnt - 1; q++) { px[q] = px[q + 1]; py[q] = py[q + 1]; pv[q] = pv[q + 1]; }
                    cnt--;
                }
                int pos = cnt < k ? cnt : k - 1;
                while (pos > 0 && pv[pos - 1] < v) { if (pos < k) { px[pos] = px[pos - 1]; py[pos] = py[pos - 1]; pv[pos] = pv[pos - 1]; } pos--; }
                px[pos] = x; py[pos] = y; pv[pos] = v;
                if (cnt < k) cnt++;
            }
        }
        float[] o = new float[cnt * 3];
        for (int q = 0; q < cnt; q++) { o[q * 3] = px[q]; o[q * 3 + 1] = py[q]; o[q * 3 + 2] = pv[q]; }
        return o;
    }

    /** จุดศูนย์กลางลูกต้องอยู่ในพื้นที่เล่น และไม่อยู่ในปากหลุม */
    private static boolean insidePlay(float x, float y, float R, float l, float t, float w, float h) {
        if (x < l + R * 0.7f || x > l + w - R * 0.7f || y < t + R * 0.7f || y > t + h - R * 0.7f) return false;
        float[][] P = pockets(l, t, w, h);
        for (int i = 0; i < 6; i++) {
            float lim = (i == 1 || i == 4) ? R * 1.25f : R * 1.7f;
            if (Math.hypot(x - P[i][0], y - P[i][1]) < lim) return false;
        }
        return true;
    }

    /** ความคมของขอบวงกลมรัศมี R (สีข้างในต่างจากข้างนอก) — sup[0] = สัดส่วนทิศที่มีขอบชัด */
    private static float ringEdge(BoardReader.Pixels px, float cx, float cy, float R, int k, float[] sup) {
        float s = 0;
        int c = 0;
        for (int i = 0; i < k; i++) {
            double a = i * 2 * Math.PI / k;
            float u = (float) Math.cos(a), v = (float) Math.sin(a);
            int pi = px.rgb(Math.round(cx + u * R * 0.8f), Math.round(cy + v * R * 0.8f));
            int po = px.rgb(Math.round(cx + u * R * 1.25f), Math.round(cy + v * R * 1.25f));
            if (ours(po)) continue;
            int d = cd(pi, po);
            s += Math.min(d, 200);
            if (d > 60) c++;
        }
        if (sup != null) sup[0] = c / (float) k;
        return s;
    }

    /** อ่านสีลูกจากข้างในวง: null ถ้าข้างในเป็นผ้า (วงกลวง) */
    private static Ball describe(BoardReader.Pixels px, float cx, float cy, float R, BG bgm) {
        int cloth = bgm.at(cx, cy);
        int non = 0, tot = 0, white = 0, sat = 0;
        long sr = 0, sg = 0, sb = 0, ar = 0, ag = 0, ab = 0;
        int ns = 0;
        for (int ring = 0; ring <= 3; ring++) {
            float rr = R * 0.2f * ring;
            int m = ring == 0 ? 1 : ring * 6;
            for (int i = 0; i < m; i++) {
                double a = i * 2 * Math.PI / m + ring * 0.3;
                int p = px.rgb(Math.round(cx + (float) Math.cos(a) * rr), Math.round(cy + (float) Math.sin(a) * rr));
                if (ours(p)) continue;
                tot++;
                int R0 = (p >> 16) & 255, G0 = (p >> 8) & 255, B0 = p & 255;
                int mx = Math.max(R0, Math.max(G0, B0)), mn = Math.min(R0, Math.min(G0, B0));
                if (cd(p, cloth) > 45) non++;
                ar += R0; ag += G0; ab += B0;
                if (mx >= 175 && mx - mn <= 0.3f * mx) white++;
                else { sr += R0; sg += G0; sb += B0; ns++; if (mx > 70 && mx - mn > 0.4f * mx) sat++; }
            }
        }
        if (tot < 10 || non < tot * 0.5f) return null;
        Ball b = new Ball();
        b.x = cx; b.y = cy; b.d = 2 * R; b.localR = R;
        b.whiteFrac = white / (float) tot;
        b.satFrac = sat / (float) tot;
        if (ns >= tot * 0.3f) b.rgb = (int) (sr / ns) << 16 | (int) (sg / ns) << 8 | (int) (sb / ns);
        else b.rgb = (int) (ar / tot) << 16 | (int) (ag / tot) << 8 | (int) (ab / tot);
        b.name = b.whiteFrac > 0.75f ? "ขาว" : colorName(b.rgb);
        return b;
    }

    /** รัศมีจริงของลูกเดี่ยว: ระยะที่สีเปลี่ยนแรงสุดตามแนวรัศมี (มัธยฐาน 24 ทิศ) */
    private static float measureR(BoardReader.Pixels px, float cx, float cy, float R) {
        float[] rs = new float[24];
        int n = 0;
        for (int i = 0; i < 24; i++) {
            double a = i * Math.PI / 12;
            float u = (float) Math.cos(a), v = (float) Math.sin(a);
            float best = 0, br = -1;
            int prev = px.rgb(Math.round(cx + u * R * 0.6f), Math.round(cy + v * R * 0.6f));
            for (float r = R * 0.6f + 1; r <= R * 1.5f; r += 1f) {
                int p = px.rgb(Math.round(cx + u * r), Math.round(cy + v * r));
                if (ours(p)) { br = -1; break; }
                int d = cd(p, prev);
                if (d > best) { best = d; br = r - 0.5f; }
                prev = p;
            }
            if (br > 0 && best > 50) rs[n++] = br;
        }
        if (n < 12) return -1;
        Arrays.sort(rs, 0, n);
        return rs[n / 2];
    }
    /* ---------------- เส้นเล็งเรียลไทม์ ---------------- */

    /** สีที่แอพใช้วาดเส้นเอง (ต้องไม่เอาไปนับเป็นเส้นของเกม/เป็นลูก) */
    public static final int OUR_CUE = 0x00FFFF, OUR_OBJ = 0xFF00FF;

    public static float lastAimScore;
    /** เรียนจากตอนเปิดเกม (ลูกขาววางเดี่ยว ลูกที่เหลือกองรวมกัน): รัศมีลูกจริง (พิกเซล) และสีลูกขาว */
    public static volatile float knownR = 0;
    public static volatile int knownCue = -1;
    /** เส้นที่แอพวาดเองในเฟรมก่อน {x1,y1,x2,y2} — ไม่เอาไปนับเป็นลูกหรือเส้นของเกม */
    public static volatile List<float[]> ignoreSegs = new ArrayList<>();

    private static boolean nearOurs(float x, float y, float tol) {
        for (float[] sgm : ignoreSegs) if (segDist(sgm[0], sgm[1], sgm[2], sgm[3], x, y) < tol) return true;
        return false;
    }

    /**
     * เลือกลูกขาวจริง: ไม้คิวและเส้นเล็งของเกมยื่นออกจากลูกขาวเสมอ
     * ลองกับลูกสีจางทุกลูก แล้วเลือกลูกที่มีเส้นยื่นออกชัดที่สุด (ลูกลายที่ด้านขาวหันขึ้นจะไม่มีเส้น)
     */
    public static Ball pickCue(BoardReader.Pixels px, List<Ball> balls, float l, float t, float w, float h, float[] dirOut) {
        Ball best = null;
        float bestScore = 0;
        for (Ball b : balls) b.cue = false;
        List<Ball> cands = new ArrayList<>();
        for (Ball b : balls) {
            float[] hv = hsv(b.rgb);
            if (hv[2] >= 0.55f && hv[1] <= 0.35f && b.satFrac <= 0.4f) cands.add(b);
        }
        cands.sort((p, q) -> {
            float[] a1 = hsv(p.rgb), a2 = hsv(q.rgb);
            return Float.compare(a2[2] - a2[1] - q.satFrac, a1[2] - a1[1] - p.satFrac);   // ขาวสุดก่อน
        });
        if (cands.size() > 4) cands = cands.subList(0, 4);
        for (Ball b : cands) {
            float[] hv = hsv(b.rgb);
            float[] d = aim(px, b, balls, l, t, w, h);
            if (d == null) continue;
            float sc = lastAimScore * (1 - 2 * hv[1]) * (1 - b.satFrac);   // เส้นยื่นชัด × ขาวจริง
            if (knownCue >= 0) sc *= Math.max(0.2f, 1 - cd(b.rgb, knownCue) / 200f);  // สีตรงกับลูกขาวที่จำไว้
            if (sc > bestScore) {
                bestScore = sc;
                best = b;
                if (dirOut != null) { dirOut[0] = d[0]; dirOut[1] = d[1]; }
            }
        }
        if (best != null) {
            best.cue = true;
            best.name = "ขาว";
            // ลูกจริงซ้อนลูกขาวไม่ได้: สิ่งที่ซ้อนอยู่คือวงเล็ง/ไม้คิวของเกม ตัดทิ้ง
            for (java.util.Iterator<Ball> it = balls.iterator(); it.hasNext(); ) {
                Ball b = it.next();
                if (b != best && Math.hypot(b.x - best.x, b.y - best.y) < best.d * 1.1f) it.remove();
            }
        }
        return best;
    }

    /** สีที่แอพวาดเอง (เขียวมะนาว/ชมพูบานเย็น ผ่านความโปร่ง 80%) — ห้ามนับเป็นลูกหรือเส้นของเกม */
    public static boolean ours(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        if (G >= 170 && G - R >= 60 && G - B >= 100) return true;
        return R >= 170 && B >= 170 && G <= 100;
    }

    /**
     * หาทิศที่กำลังเล็ง: สแกนรอบลูกขาว หาเส้นบางที่ยื่นออกไป (เส้นเล็งสีขาวของเกม = ทิศแทง, ไม้คิว = กลับทิศ)
     * คืน {dx, dy} หน่วยเวกเตอร์ หรือ null
     */
    public static float[] aim(BoardReader.Pixels px, Ball cue, List<Ball> balls, float l, float t, float w, float h) {
        float D = cue.d;
        float r0 = D * 0.62f, r1 = D * 6f;
        int cloth = clothNear(px, cue, D);
        float bestS = 0, bestA = 0, bestWhite = 0;
        float bestGS = 0, bestGA = 0;   // เส้นสีขาว (เส้นเล็งของเกม)
        for (int ai = 0; ai < 720; ai++) {
            double a = ai * Math.PI / 360;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            int hit = 0, tot = 0;
            float white = 0;
            for (float r = r0; r <= r1; r += 2f) {
                float x = cue.x + dx * r, y = cue.y + dy * r;
                if (x < l || y < t || x > l + w || y > t + h) break;
                boolean inBall = false;
                for (Ball b : balls) if (b != cue && Math.hypot(b.x - x, b.y - y) < b.d * 0.55f) { inBall = true; break; }
                if (inBall) continue;
                if (nearOurs(x, y, 5)) continue;
                int p = px.rgb(Math.round(x), Math.round(y));
                tot++;
                if (ours(p) || cd(p, cloth) < 60) continue;
                hit++;
                float[] hv = hsv(p);
                white += hv[2] - hv[1];
            }
            if (tot < 8) continue;
            float sc = hit / (float) tot;
            float wv = hit == 0 ? 0 : white / hit;
            if (sc > bestS) { bestS = sc; bestA = (float) a; bestWhite = wv; }
            if (wv > 0.6f && sc > bestGS) { bestGS = sc; bestGA = (float) a; }
        }
        float a;
        if (bestGS > 0.35f) a = bestGA;                     // เส้นเล็งสีขาวของเกม
        else if (bestS > 0.45f) a = bestA + (float) Math.PI; // ไม้คิว: แทงไปทางตรงข้าม
        else return null;
        // ปรับให้แม่น: เก็บจุดของเส้นในแถบแคบรอบมุมหยาบ แล้วหาทิศเส้นตรงที่พอดีที่สุด (ระยะไกลคลาดนิดเดียวก็พลาด)
        float base = bestGS > 0.35f ? bestGA : bestA;
        float bx = (float) Math.cos(base), by = (float) Math.sin(base);
        double sxx = 0, sxy = 0, syy = 0, mx = 0, my = 0;
        int nn = 0;
        java.util.List<float[]> pts = new ArrayList<>();
        for (float r = r0; r <= r1; r += 1.5f) {
            for (float off = -D * 0.25f; off <= D * 0.25f; off += 1.5f) {
                float x = cue.x + bx * r - by * off, y = cue.y + by * r + bx * off;
                if (x < l || y < t || x > l + w || y > t + h) continue;
                boolean inBall = false;
                for (Ball b2 : balls) if (b2 != cue && Math.hypot(b2.x - x, b2.y - y) < b2.d * 0.55f) { inBall = true; break; }
                if (inBall || nearOurs(x, y, 5)) continue;
                int p = px.rgb(Math.round(x), Math.round(y));
                if (ours(p) || cd(p, cloth) < 60) continue;
                if (bestGS > 0.35f) { float[] hv = hsv(p); if (hv[2] - hv[1] < 0.5f) continue; }
                pts.add(new float[]{x, y});
                mx += x; my += y; nn++;
            }
        }
        float ang = base;
        if (nn >= 6) {
            mx /= nn; my /= nn;
            for (float[] q : pts) { double ux = q[0] - mx, uy = q[1] - my; sxx += ux * ux; sxy += ux * uy; syy += uy * uy; }
            double th = 0.5 * Math.atan2(2 * sxy, sxx - syy);
            float fx = (float) Math.cos(th), fy = (float) Math.sin(th);
            if (fx * bx + fy * by < 0) { fx = -fx; fy = -fy; }
            // เส้นต้องเริ่มที่ลูกขาว: ใช้ทิศจากลูกขาวไปจุดกึ่งกลางของจุดเส้น ผสมกับทิศเส้น
            float cx = (float) mx - cue.x, cy = (float) my - cue.y, cl = (float) Math.hypot(cx, cy);
            if (cl > 1) { fx = fx + cx / cl; fy = fy + cy / cl; float fl = (float) Math.hypot(fx, fy); fx /= fl; fy /= fl; }
            ang = (float) Math.atan2(fy, fx);
        }
        a = ang + (bestGS > 0.35f ? 0 : (float) Math.PI);
        lastAimScore = Math.max(bestS, bestGS);
        return new float[]{(float) Math.cos(a), (float) Math.sin(a)};
    }

    private static int clothNear(BoardReader.Pixels px, Ball cue, float D) {
        int[] r = new int[16], g = new int[16], b = new int[16];
        int n = 0;
        for (int k = 0; k < 16; k++) {
            double a = k * Math.PI / 8;
            int p = px.rgb(Math.round(cue.x + (float) Math.cos(a) * D * 1.6f), Math.round(cue.y + (float) Math.sin(a) * D * 1.6f));
            r[n] = (p >> 16) & 255; g[n] = (p >> 8) & 255; b[n] = p & 255; n++;
        }
        Arrays.sort(r); Arrays.sort(g); Arrays.sort(b);
        return r[8] << 16 | g[8] << 8 | b[8];
    }

    /** ผลจำลอง: เส้นทางลูกขาว, เส้นทางลูกที่ถูกชน, ลูกที่ถูกชน, หลุมที่ลง (-1 = ไม่ลง) */
    public static final class Trace {
        public final List<float[]> cuePath = new ArrayList<>(), objPath = new ArrayList<>();
        public Ball hit;
        public int cuePocket = -1, objPocket = -1;
        public float gx, gy;
        public Ball cueSecond;      // ลูกขาวไปชนต่อ (หลังเด้งราง/หลังชนลูกแรก)
        public boolean cueStop, objStop;   // เส้นจบเพราะลูกหยุด (รู้แรงแล้ว)
        public boolean weak;               // แรงน่าจะไม่ถึงจุดชน
        public final List<List<float[]>> chain = new ArrayList<>();   // ลูกที่ถูกชนต่อ วิ่งไปไหน
        public final List<Ball> chainBalls = new ArrayList<>();
        public final List<Integer> chainPockets = new ArrayList<>();
    }

    /* ---------- ปากหลุมจริง: ช่องที่ไม่มียางขอบ (วัดจากภาพ) ---------- */
    /** ช่วงบนแนวราง (พิกัดตามแนวราง) ที่ศูนย์กลางลูกผ่านแล้วลงหลุม: gaps[ราง] = {u0,u1,หลุม, ...}; ราง 0=บน 1=ล่าง 2=ซ้าย 3=ขวา */
    public static volatile float[][] gaps;

    public static void resetMouths() {
        gaps = null;
    }

    /** ตำแหน่งที่ศูนย์กลางลูกไปถึงแนวราง ตรงปากหลุมไหม: คืนเลขหลุม หรือ -1 */
    private static int mouthAt(float x, float y, boolean vert, float r, float l, float t, float w, float h) {
        float[][] g = gaps;
        if (g == null) return -1;
        int side = vert ? (x < l + w / 2 ? 2 : 3) : (y < t + h / 2 ? 0 : 1);
        float u = vert ? y : x;
        float[] a = g[side];
        for (int i = 0; i + 2 < a.length; i += 3) if (u >= a[i] && u <= a[i + 1]) return (int) a[i + 2];
        return -1;
    }

    /** วัดปากหลุมทั้ง 6 จากแถบยางขอบ (ด้านนอกเส้นจมูกยางเล็กน้อย) */
    public static boolean findMouths(BoardReader.Pixels px, float l, float t, float w, float h, float R) {
        float[] cl = clothRef(px, l, t, w, h);
        boolean horiz = w >= h;
        float off = Math.max(4f, R * 0.3f);
        float[][] out = new float[4][];
        float[][] P = pockets(l, t, w, h);
        for (int side = 0; side < 4; side++) {
            boolean vert = side >= 2;
            int n = Math.round(vert ? h : w);
            boolean[] cu = new boolean[n];
            float[] vv = new float[n];
            float[] vs = new float[n];
            int nv = 0;
            for (int i = 0; i < n; i++) {
                float x = vert ? (side == 2 ? l - off : l + w + off) : l + i;
                float y = vert ? t + i : (side == 0 ? t - off : t + h + off);
                int p = px.rgb(Math.round(x), Math.round(y));
                boolean o = ours(p);
                cu[i] = o || clothLike(p, cl);
                vv[i] = o ? -1 : hsv(p)[2];
                if (cu[i] && !o) vs[nv++] = vv[i];
            }
            // ยางขอบสว่างสม่ำเสมอทั้งราง; ผ้าตรงปากหลุมมืดกว่า (เงา) -> ไม่นับเป็นยาง
            if (nv < n / 2) return false;
            Arrays.sort(vs, 0, nv);
            float vMed = vs[nv / 2];
            for (int i = 0; i < n; i++) if (cu[i] && vv[i] >= 0 && vv[i] < vMed * 0.85f) cu[i] = false;
            int run = Math.max(3, Math.round(R));
            int g0 = firstRun(cu, 0, 1, run), g1 = firstRun(cu, n - 1, -1, run);
            if (g0 < R * 0.6f || g0 > R * 4.5f || g1 < R * 0.6f || g1 > R * 4.5f) return false;
            // หลุมมุม: ปลายสองข้างของรางนี้
            int pA, pB, pM = -1;
            if (side == 0) { pA = 0; pB = 2; if (horiz) pM = 1; }
            else if (side == 1) { pA = 3; pB = 5; if (horiz) pM = 4; }
            else if (side == 2) { pA = horiz ? 0 : 0; pB = horiz ? 3 : 2; if (!horiz) pM = 1; }
            else { pA = horiz ? 2 : 3; pB = horiz ? 5 : 5; if (!horiz) pM = 4; }
            float base = vert ? t : l;
            float sh = R * 0.2f;
            List<Float> iv = new ArrayList<>();
            iv.add(base - R * 4); iv.add(base + g0 - sh); iv.add((float) pA);
            iv.add(base + n - g1 + sh); iv.add(base + n + R * 4); iv.add((float) pB);
            if (pM >= 0) {
                int c = n / 2;
                int a = c, b = c;
                while (a > 0 && !runAt(cu, a, -1, run)) a--;
                while (b < n - 1 && !runAt(cu, b, 1, run)) b++;
                float gw = b - a;
                if (gw < R * 1.5f || gw > R * 7f) return false;
                iv.add(base + a + sh); iv.add(base + b - sh); iv.add((float) pM);
            }
            float[] arr = new float[iv.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = iv.get(i);
            out[side] = arr;
        }
        gaps = out;
        return true;
    }

    /** ตำแหน่งแรก (เดินจาก start ทีละ step) ที่มียางต่อเนื่องยาว ≥ run */
    private static int firstRun(boolean[] cu, int start, int step, int run) {
        int c = 0;
        for (int i = start; i >= 0 && i < cu.length; i += step) {
            if (cu[i]) { if (++c >= run) return Math.abs(i - start) - run + 1; }
            else c = 0;
        }
        return cu.length;
    }

    private static boolean runAt(boolean[] cu, int i, int step, int run) {
        for (int k = 0; k < run; k++) {
            int j = i + step * k;
            if (j < 0 || j >= cu.length || !cu[j]) return false;
        }
        return true;
    }

    private static float[][] pockets(float l, float t, float w, float h) {
        boolean horiz = w >= h;
        return horiz ? new float[][]{{l, t}, {l + w / 2, t}, {l + w, t}, {l, t + h}, {l + w / 2, t + h}, {l + w, t + h}}
                : new float[][]{{l, t}, {l, t + h / 2}, {l, t + h}, {l + w, t}, {l + w, t + h / 2}, {l + w, t + h}};
    }

    /**
     * วิ่งลูกจาก (x,y) ทิศ (dx,dy): เด้งราง (มุมตกกระทบ = มุมสะท้อน) จนชนลูก ลงหลุม หรือครบระยะ
     * คืนลูกที่ชน (และใส่จุดชนไว้ท้าย path) หรือ null
     */
    private static Ball run(float x, float y, float dx, float dy, Ball self, List<Ball> balls, float l, float t, float w, float h,
                            float maxLen, List<float[]> path, int[] pocketOut) {
        float D = self.d, r = D / 2;
        float minX = l + r, maxX = l + w - r, minY = t + r, maxY = t + h - r;
        if (!Float.isNaN(wMinX) && Math.abs(wMinX - minX) < r * 0.6f) minX = wMinX;
        if (!Float.isNaN(wMaxX) && Math.abs(wMaxX - maxX) < r * 0.6f) maxX = wMaxX;
        if (!Float.isNaN(wMinY) && Math.abs(wMinY - minY) < r * 0.6f) minY = wMinY;
        if (!Float.isNaN(wMaxY) && Math.abs(wMaxY - maxY) < r * 0.6f) maxY = wMaxY;
        float[][] P = pockets(l, t, w, h);
        path.add(new float[]{x, y});
        float left = maxLen;
        for (int bounce = 0; bounce < 6 && left > 1; bounce++) {
            // ชนลูกก่อนไหม
            float tBall = Float.MAX_VALUE;
            Ball hit = null;
            for (Ball b : balls) {
                if (b == self) continue;
                float ox = b.x - x, oy = b.y - y;
                float proj = ox * dx + oy * dy;
                if (proj <= 0) continue;
                float perp2 = ox * ox + oy * oy - proj * proj;
                float rr = (self.d + b.d) / 2;
                if (perp2 >= rr * rr) continue;
                float tt = proj - (float) Math.sqrt(rr * rr - perp2);
                if (tt > 0.5f && tt < tBall) { tBall = tt; hit = b; }
            }
            // ชนรางเมื่อไร
            float tx = dx > 1e-6 ? (maxX - x) / dx : dx < -1e-6 ? (minX - x) / dx : Float.MAX_VALUE;
            float ty = dy > 1e-6 ? (maxY - y) / dy : dy < -1e-6 ? (minY - y) / dy : Float.MAX_VALUE;
            float tWall = Math.max(0, Math.min(tx, ty));
            float tEnd = Math.min(Math.min(tBall, tWall), left);
            // ผ่านปากหลุมไหม (ถ้ารู้ปากหลุมจริงจากภาพแล้ว ไปเช็คตอนถึงแนวรางแทน)
            for (int pi = 0; pi < 6 && gaps == null; pi++) {
                float qx = P[pi][0] - x, qy = P[pi][1] - y;
                float u = Math.max(0, Math.min(tEnd + D, qx * dx + qy * dy));
                float cx = x + dx * u - P[pi][0], cy = y + dy * u - P[pi][1];
                float cap = (pi == 1 || pi == 4) ? D * 0.85f : D * 1.05f;
                if (cx * cx + cy * cy < cap * cap && u <= tEnd + D * 0.6f) {
                    path.add(new float[]{P[pi][0], P[pi][1]});
                    pocketOut[0] = pi;
                    return null;
                }
            }
            x += dx * tEnd;
            y += dy * tEnd;
            path.add(new float[]{x, y});
            left -= tEnd;
            if (hit != null && tEnd == tBall) return hit;
            if (left <= 0.01f && tEnd < tWall) {   // หมดแรง ลูกหยุดตรงนี้
                if (pocketOut.length > 1) pocketOut[1] = 1;
                break;
            }
            boolean vert = tx <= ty;
            int mp = mouthAt(x, y, vert, r, l, t, w, h);
            if (mp >= 0) {
                path.add(new float[]{P[mp][0], P[mp][1]});
                pocketOut[0] = mp;
                return null;
            }
            if (Math.abs(tx - ty) < 0.5f) { dx = -dx; dy = -dy; }
            else {
                float[] dir = {dx, dy};
                left *= PoolPhysics.bounce(dir, vert);
                dx = dir[0]; dy = dir[1];
            }
        }
        return null;
    }

    public static Trace trace(Ball cue, float[] dir, List<Ball> balls, float l, float t, float w, float h) {
        Trace tr = new Trace();
        float L = Math.max(w, h);
        int[] pk = {-1};
        Ball hit = run(cue.x, cue.y, dir[0], dir[1], cue, balls, l, t, w, h, L * 2.5f, tr.cuePath, pk);
        tr.cuePocket = pk[0];
        if (hit == null) return tr;
        tr.hit = hit;
        float[] c = tr.cuePath.get(tr.cuePath.size() - 1);   // ตำแหน่งลูกขาวตอนชน
        tr.gx = c[0];
        tr.gy = c[1];
        // ลูกเป้าวิ่งตามแนวเส้นเชื่อมจุดศูนย์กลาง
        float nx = hit.x - c[0], ny = hit.y - c[1], nl = (float) Math.hypot(nx, ny);
        nx /= nl; ny /= nl;
        int[] pk2 = {-1};
        run(hit.x, hit.y, nx, ny, hit, balls, l, t, w, h, L * 2f, tr.objPath, pk2);
        tr.objPocket = pk2[0];
        // ลูกขาวเบี่ยงออกตามแนวสัมผัส (กฎ 90°)
        float dot = dir[0] * nx + dir[1] * ny;
        float txv = dir[0] - dot * nx, tyv = dir[1] - dot * ny, tl = (float) Math.hypot(txv, tyv);
        if (tl > 0.08f) {
            List<float[]> after = new ArrayList<>();
            int[] pk3 = {-1};
            run(c[0], c[1], txv / tl, tyv / tl, cue, balls, l, t, w, h, L * 0.9f * tl, after, pk3);
            for (int i = 1; i < after.size(); i++) tr.cuePath.add(after.get(i));
            if (pk3[0] >= 0) tr.cuePocket = pk3[0];
        }
        return tr;
    }

    /**
     * จำจากตอนเปิดเกม: ลูกส่วนใหญ่กองรวมกัน มีลูกขาวลูกเดียวอยู่ห่าง
     * คืนลูกขาว (และตั้ง knownR/knownCue) หรือ null ถ้าภาพไม่ใช่ตอนเปิดเกม
     */
    public static Ball learnFromBreak(List<Ball> balls) {
        if (balls.size() < 8) return null;
        Ball best = null;
        int lonely = 0;
        for (Ball b : balls) {
            float nearest = Float.MAX_VALUE;
            for (Ball o : balls) if (o != b) nearest = Math.min(nearest, (float) Math.hypot(o.x - b.x, o.y - b.y));
            if (nearest > b.d * 3) {
                lonely++;
                float[] hv = hsv(b.rgb);
                if (hv[2] > 0.55f && hv[1] < 0.35f) best = b;
            }
        }
        if (best == null || lonely > 2) return null;
        knownR = best.localR;
        knownCue = best.rgb;
        return best;
    }

    /**
     * หาวงเล็งของเกม (วงกลมขาวกลวง ณ จุดที่ลูกขาวจะไปชน) ตามแนวเล็ง
     * ใช้วงของเกมเองเป็นจุดชน = ตรงกับฟิสิกส์ของเกมแน่นอน แล้วเราแค่ "ต่อเส้น" ให้ยาวขึ้น
     * คืน {cx, cy, r} หรือ null
     */
    public static float[] findGhost(BoardReader.Pixels px, Ball cue, float[] dir, float l, float t, float w, float h) {
        float r0 = cue.d / 2f;
        float best = 0, bx = 0, by = 0, br = 0;
        float maxS = Math.max(w, h) * 1.2f;
        for (float sDist = r0 * 1.5f; sDist < maxS; sDist += 2.5f) {
            float cx = cue.x + dir[0] * sDist, cy = cue.y + dir[1] * sDist;
            if (cx < l || cy < t || cx > l + w || cy > t + h) break;
            for (float rr = r0 * 0.75f; rr <= r0 * 1.3f; rr += r0 * 0.08f) {
                int wn = 0, n = 0;
                for (int k = 0; k < 40; k++) {
                    double a = k * Math.PI / 20;
                    float x = cx + (float) Math.cos(a) * rr, y = cy + (float) Math.sin(a) * rr;
                    if (nearOurs(x, y, 3)) continue;
                    int p = px.rgb(Math.round(x), Math.round(y));
                    float[] hv = hsv(p);
                    n++;
                    if (hv[2] > 0.72f && hv[1] < 0.3f) wn++;
                }
                if (n < 20) continue;
                float f = wn / (float) n;
                if (f > best) {
                    // ข้างในวงต้องไม่ใช่ลูก (วงกลวง): จุดกลางเยื้องออกจากเส้นเล็งต้องเป็นผ้า/ไม่ขาว
                    float ox = cx - dir[1] * rr * 0.5f, oy = cy + dir[0] * rr * 0.5f;
                    float[] hin = hsv(px.rgb(Math.round(ox), Math.round(oy)));
                    if (hin[2] > 0.72f && hin[1] < 0.3f) continue;
                    best = f; bx = cx; by = cy; br = rr;
                }
            }
        }
        if (best < 0.55f) return null;
        return new float[]{bx, by, br};
    }

    /** ต่อเส้นจากวงเล็งของเกม: ลูกเป้าวิ่งตามแนวเชื่อมศูนย์กลาง, ลูกขาวเบี่ยงตามแนวสัมผัส, เด้งราง */
    public static Trace traceFromGhost(Ball cue, float[] g, List<Ball> balls, float l, float t, float w, float h) {
        Trace tr = new Trace();
        float r = g[2];
        Ball cueR = new Ball();
        cueR.x = cue.x; cueR.y = cue.y; cueR.d = 2 * r; cueR.cue = true; cueR.rgb = cue.rgb; cueR.name = cue.name;
        tr.cuePath.add(new float[]{cue.x, cue.y});
        tr.cuePath.add(new float[]{g[0], g[1]});
        tr.gx = g[0];
        tr.gy = g[1];
        // ลูกเป้า = ลูกที่แตะวงพอดี (ห่างจากกลางวง ≈ 2r)
        Ball obj = null;
        float bestErr = r * 0.7f;
        for (Ball b : balls) {
            if (b == cue) continue;
            float err = Math.abs((float) Math.hypot(b.x - g[0], b.y - g[1]) - 2 * r);
            if (err < bestErr) { bestErr = err; obj = b; }
        }
        float L = Math.max(w, h);
        float dx = g[0] - cue.x, dy = g[1] - cue.y, dl = (float) Math.hypot(dx, dy);
        dx /= dl; dy /= dl;
        if (obj == null) return tr;   // วงอยู่ที่ราง/ไม่มีลูก: แสดงแค่เส้นถึงวง
        tr.hit = obj;
        Ball objR = new Ball();
        objR.x = obj.x; objR.y = obj.y; objR.d = 2 * r; objR.rgb = obj.rgb; objR.name = obj.name;
        List<Ball> others = new ArrayList<>();
        for (Ball b : balls) if (b != obj && b != cue) others.add(b);
        float nx = obj.x - g[0], ny = obj.y - g[1], nl = (float) Math.hypot(nx, ny);
        nx /= nl; ny /= nl;
        List<Ball> objWorld = new ArrayList<>(others);
        objWorld.add(objR);
        int[] pk = {-1};
        run(obj.x, obj.y, nx, ny, objR, objWorld, l, t, w, h, L * 2f, tr.objPath, pk);
        tr.objPocket = pk[0];
        float dot = dx * nx + dy * ny;
        float txv = dx - dot * nx, tyv = dy - dot * ny, tl = (float) Math.hypot(txv, tyv);
        if (tl > 0.08f) {
            Ball cg = new Ball();
            cg.x = g[0]; cg.y = g[1]; cg.d = 2 * r; cg.cue = true;
            List<Ball> cueWorld = new ArrayList<>(others);
            cueWorld.add(objR);
            cueWorld.add(cg);
            int[] pk3 = {-1};
            List<float[]> ap = new ArrayList<>();
            run(g[0], g[1], txv / tl, tyv / tl, cg, cueWorld, l, t, w, h, L * 0.9f * tl, ap, pk3);
            for (int i = 1; i < ap.size(); i++) tr.cuePath.add(ap.get(i));
            if (pk3[0] >= 0) tr.cuePocket = pk3[0];
        }
        return tr;
    }

    /* ---------------- อ่านเส้นเล็งของเกมเอง ---------------- */

    /** ผลการอ่านเส้นเล็งของเกม: ลูกขาว ทิศ ปลายเส้น และวงเล็ง (จุดที่ลูกขาวจะไปถึง) */
    public static final class Aim {
        public Ball cue;
        public float dx, dy;        // ทิศแทง
        public float gx, gy;        // ศูนย์กลางวงเล็ง (ลูกขาวตอนชน)
        public boolean ring;        // เจอวงเล็งจริง
        public float ox = Float.NaN, oy;   // ทิศลูกเป้าที่เกมวาด (ถ้าเจอ)
        public float len;           // ความยาวเส้น
        public float objLen;        // ความยาวเส้นลูกเป้าที่ฟิตได้
        BoardReader.Pixels px;      // ภาพเฟรมนี้ (ไว้ฟิตเส้นสั้นของเกมตอนคำนวณทาง)
        public float pr = Float.NaN;  // แรงที่ดึง (หน่วยรัศมีลูก) ถ้าอ่านได้
    }

    /** สีผ้าโดยรวม {hue, sat}: มัธยฐานจากตารางจุดทั่วโต๊ะ */
    public static float[] clothRef(BoardReader.Pixels px, float l, float t, float w, float h) {
        float[] hs = new float[81], ss = new float[81];
        int n = 0;
        for (int j = 1; j <= 9; j++) for (int i = 1; i <= 9; i++) {
            float[] hv = hsv(px.rgb(Math.round(l + w * i / 10f), Math.round(t + h * j / 10f)));
            hs[n] = hv[0]; ss[n] = hv[1]; n++;
        }
        Arrays.sort(hs, 0, n); Arrays.sort(ss, 0, n);
        return new float[]{hs[n / 2], ss[n / 2]};
    }

    public static boolean clothLike(int p, float[] cl) {
        if (lineWhite(p) || ours(p)) return false;
        float[] hv = hsv(p);
        float dh = Math.abs(hv[0] - cl[0]);
        if (dh > 180) dh = 360 - dh;
        return dh < 20 && hv[1] > cl[1] * 0.6f && hv[2] > 0.15f;
    }

    public static boolean lineWhiteP(int p) {
        return lineWhite(p);
    }

    private static boolean lineWhite(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
        return mx >= 200 && mx - mn <= 45;
    }

    private static boolean whiteNear(BoardReader.Pixels px, float x, float y, float nx, float ny, float half) {
        return whiteNear3(px, x, y, nx, ny, half) == 1;
    }

    /** 1 = มีเส้นขาว, 0 = ไม่มี, 2 = ถูกเส้นของแอพเองบัง (ไม่นับทั้งเจอและขาด) */
    private static int whiteNear3(BoardReader.Pixels px, float x, float y, float nx, float ny, float half) {
        boolean o2 = false;
        for (float o = -half; o <= half + 0.01f; o += 1.5f) {
            int p = px.rgb(Math.round(x + nx * o), Math.round(y + ny * o));
            if (lineWhite(p)) return 1;
            if (ours(p)) o2 = true;
        }
        return o2 ? 2 : 0;
    }

    /** ความยาวของเส้นขาวต่อเนื่องที่เริ่มจากขอบลูก (พิกเซล) */
    private static float whiteRun(BoardReader.Pixels px, float cx, float cy, float dx, float dy, float R, float maxLen, float half,
                                  float l, float t, float w, float h) {
        float s0 = R * 1.08f, last = -1;
        int gap = 0;
        for (float s = s0; s < s0 + maxLen; s += 2f) {
            float x = cx + dx * s, y = cy + dy * s;
            if (x < l - R || y < t - R || x > l + w + R || y > t + h + R) break;
            int wv = whiteNear3(px, x, y, -dy, dx, half);
            if (wv == 2) continue;
            if (wv == 1) { last = s; gap = 0; }
            // ช่องว่างสั้นๆ (เส้นของแอพตัดผ่าน ขอบเบลอ) ยอมได้ เมื่อเส้นยาวพอแล้ว
            else if (last < 0 ? s - s0 > 8 : ++gap > (last - s0 > R * 2 ? 5 : 2)) break;
        }
        return last < 0 ? 0 : last - s0;
    }

    /**
     * เส้นเล็งสีขาวของเกม: เริ่มที่ขอบลูกขาว ไปจบที่วงเล็ง (วงกลมขาวกลวงขนาดเท่าลูก)
     * prefer = ลูกขาวเฟรมก่อน (ลองก่อน เร็วกว่า)
     */
    public static Aim gameAim(BoardReader.Pixels px, List<Ball> balls, float l, float t, float w, float h, Ball prefer) {
        if (balls.isEmpty()) return null;
        float R = balls.get(0).d / 2;
        List<Ball> cands = new ArrayList<>();
        for (Ball b : balls) if (b.whiteFrac >= 0.4f) cands.add(b);
        cands.sort((p, q) -> Float.compare(q.whiteFrac, p.whiteFrac));
        if (prefer != null) {
            for (Ball b : balls) if (Math.hypot(b.x - prefer.x, b.y - prefer.y) < R * 0.6f) { cands.remove(b); cands.add(0, b); break; }
        }
        if (cands.size() > 5) cands = cands.subList(0, 5);
        Ball cue = null;
        float bestRun = R * 2.5f, bestA = 0;
        for (Ball b : cands) {
            for (int ai = 0; ai < 360; ai++) {
                double a = ai * Math.PI / 180;
                float run = whiteRun(px, b.x, b.y, (float) Math.cos(a), (float) Math.sin(a), R, R * 12, 2.5f, l, t, w, h);
                if (run > bestRun) { bestRun = run; bestA = (float) a; cue = b; }
            }
            if (cue == b && b == cands.get(0) && bestRun > R * 6) break;   // ลูกแรกมีเส้นยาวชัด: พอแล้ว
        }
        if (cue == null) return null;
        // ปรับทิศละเอียด: กึ่งกลางเส้นทีละช่วง แล้วหาเส้นตรงที่พอดีสุด (PCA)
        float dx = (float) Math.cos(bestA), dy = (float) Math.sin(bestA);
        float maxLen = Math.max(w, h) * 1.3f;
        float lx = cue.x, ly = cue.y;     // จุดหนึ่งบนเส้นเล็งจริง (เส้นของเกมผ่านศูนย์กลางลูกขาวจริง)
        for (int pass = 0; pass < 2; pass++) {
            float run = whiteRun(px, cue.x, cue.y, dx, dy, R, maxLen, pass == 0 ? 3f : 2f, l, t, w, h);
            List<float[]> pts = new ArrayList<>();
            for (float s = R * 1.2f; s < R * 1.08f + run; s += 3f) {
                float x = cue.x + dx * s, y = cue.y + dy * s;
                float so = 0;
                int c = 0;
                for (float o = -6; o <= 6; o += 1f) {
                    if (lineWhite(px.rgb(Math.round(x - dy * o), Math.round(y + dx * o)))) { so += o; c++; }
                }
                if (c >= 2 && c <= 10) pts.add(new float[]{x - dy * so / c, y + dx * so / c});
            }
            if (pts.size() < 5) break;
            double mx = 0, my = 0;
            for (float[] q : pts) { mx += q[0]; my += q[1]; }
            mx /= pts.size(); my /= pts.size();
            double sxx = 0, sxy = 0, syy = 0;
            for (float[] q : pts) { double ux = q[0] - mx, uy = q[1] - my; sxx += ux * ux; sxy += ux * uy; syy += uy * uy; }
            double th = 0.5 * Math.atan2(2 * sxy, sxx - syy);
            float fx = (float) Math.cos(th), fy = (float) Math.sin(th);
            if (fx * dx + fy * dy < 0) { fx = -fx; fy = -fy; }
            if (fx * dx + fy * dy < 0.995f) break;   // เพี้ยนเกิน: ใช้ทิศหยาบ
            dx = fx; dy = fy;
            lx = (float) mx; ly = (float) my;
        }
        // ศูนย์กลางลูกขาวที่อ่านได้อาจเหลื่อมไม่กี่พิกเซล: ยึดเส้นของเกมแทน (ฉายลงบนเส้น)
        float cpj = (cue.x - lx) * dx + (cue.y - ly) * dy;
        float bx0 = lx + dx * cpj, by0 = ly + dy * cpj;
        if (Math.hypot(bx0 - cue.x, by0 - cue.y) < R * 0.4f) { cue.x = bx0; cue.y = by0; }
        float run = whiteRun(px, cue.x, cue.y, dx, dy, R, maxLen, 3f, l, t, w, h);
        float ex = cue.x + dx * (R * 1.08f + run), ey = cue.y + dy * (R * 1.08f + run);
        Aim A = new Aim();
        A.px = px;
        A.cue = cue;
        A.dx = dx; A.dy = dy;
        A.len = run;
        // วงเล็ง: วงขาวกลวงรัศมี ≈ R ที่ศูนย์กลางอยู่บนแนวเล็ง — เอาวงแรกที่เจอนับจากลูกขาว
        // (วงไฮไลต์รอบลูกของเกมข้างในเป็นลูก ไม่ใช่ผ้า จึงไม่นับ)
        float[] cl = clothRef(px, l, t, w, h);
        float best = 0, gx = ex + dx * R, gy = ey + dy * R;
        for (float sd = R * 2f; sd <= R * 2.2f + run && best < 0.6f; sd += 1.5f) {
            for (float o = -2f; o <= 2.01f; o += 2f) {
                float cx = cue.x + dx * sd - dy * o, cy = cue.y + dy * sd + dx * o;
                for (float rr = R * 0.8f; rr <= R * 1.2f; rr += 1.5f) {
                    int wn = 0;
                    for (int i = 0; i < 32; i++) {
                        double a2 = i * Math.PI / 16;
                        if (lineWhite(px.rgb(Math.round(cx + (float) Math.cos(a2) * rr), Math.round(cy + (float) Math.sin(a2) * rr)))) wn++;
                    }
                    float f = wn / 32f;
                    if (f < 0.6f || f <= best) continue;
                    int in = 0, inN = 0;
                    for (int i = 0; i < 12; i++) {
                        double a2 = i * Math.PI / 6 + 0.26;
                        float ux = (float) Math.cos(a2), uy = (float) Math.sin(a2);
                        if (Math.abs(ux * dx + uy * dy) > 0.8f) continue;   // ข้ามแนวเส้นเล็ง
                        int ip = px.rgb(Math.round(cx + ux * rr * 0.5f), Math.round(cy + uy * rr * 0.5f));
                        if (ours(ip)) continue;
                        inN++;
                        if (clothLike(ip, cl)) in++;
                    }
                    if (inN < 3 || in < inN * 0.6f) continue;
                    best = f; gx = cx; gy = cy;
                }
            }
        }
        A.ring = best >= 0.6f;
        if (!A.ring) { gx = ex + dx * R; gy = ey + dy * R; }
        // ให้วงอยู่บนแนวเล็งพอดี (ลูกขาววิ่งตรง)
        float proj = (gx - cue.x) * dx + (gy - cue.y) * dy;
        A.gx = cue.x + dx * proj; A.gy = cue.y + dy * proj;
        // เส้นสั้นสีขาวของเกมที่ชี้ทิศลูกเป้า: ออกจากลูกเป้า (ห่างจากวง 2R) ไปทางเดียวกับแนวศูนย์กลาง
        float bestW = 0;
        for (int ai = 0; ai < 360; ai++) {
            double a = ai * Math.PI / 180;
            float ux = (float) Math.cos(a), uy = (float) Math.sin(a);
            if (ux * dx + uy * dy < 0.05f) continue;        // ลูกเป้าต้องอยู่ข้างหน้า
            int c = 0, n = 0;
            if (!insidePlay(A.gx + ux * 2 * R, A.gy + uy * 2 * R, R * 1.4f, l, t, w, h)) continue;
            for (float s = R * 3.25f; s <= R * 4.2f; s += 2f) {
                float x = A.gx + ux * s, y = A.gy + uy * s;
                if (x < l || y < t || x > l + w || y > t + h) continue;
                boolean inBall = false;
                for (Ball b : balls) if (Math.hypot(b.x - x, b.y - y) < R * 1.15f) { inBall = true; break; }
                if (inBall) continue;
                n++;
                // เส้นบาง: กลางขาว สองข้างไม่ขาว
                if (whiteNear(px, x, y, -uy, ux, 1.5f) && !lineWhite(px.rgb(Math.round(x - uy * 7), Math.round(y + ux * 7)))
                        && !lineWhite(px.rgb(Math.round(x + uy * 7), Math.round(y - ux * 7)))) c++;
            }
            if (n < 4) continue;
            float f = c / (float) n;
            if (f > bestW) { bestW = f; A.ox = ux; A.oy = uy; }
        }
        if (bestW < 0.7f) A.ox = Float.NaN;
        // ทิศละเอียด: ฟิตเส้นสั้นของเกมทั้งเส้น โดยยึดจุดศูนย์กลางวงเล็งเป็นจุดหมุน (คานยาว = มุมแม่น)
        if (!Float.isNaN(A.ox)) {
            float[] f = fitFrom(px, A.gx, A.gy, A.ox, A.oy, R * 3.15f, R * 9f, balls, R, l, t, w, h);
            if (f != null) { A.ox = f[0]; A.oy = f[1]; A.objLen = f[2]; }
        }
        return A;
    }

    /**
     * ฟิตเส้นขาวที่ออกจากจุด (ax,ay) ไปทางประมาณ (ux,uy) ช่วงระยะ [s0,s1]: เส้นตรงที่ผ่าน (ax,ay) พอดีที่สุด
     * คืน {ux, uy, ความยาวที่เห็น} หรือ null
     */
    private static float[] fitFrom(BoardReader.Pixels px, float ax, float ay, float ux, float uy, float s0, float s1,
                                   List<Ball> balls, float R, float l, float t, float w, float h) {
        double sxx = 0, sxy = 0, syy = 0;
        int n = 0, miss = 0;
        float last = 0;
        for (float s = s0; s <= s1; s += 1.5f) {
            float x = ax + ux * s, y = ay + uy * s;
            if (x < l || y < t || x > l + w || y > t + h) break;
            boolean inBall = false;
            for (Ball b : balls) if (Math.hypot(b.x - x, b.y - y) < R * 1.4f) { inBall = true; break; }   // รวมวงไฮไลต์รอบลูก
            if (inBall) { if (n > 0) break; else continue; }
            float so = 0;
            int c = 0;
            for (float o = -6; o <= 6.01f; o += 1f) {
                if (lineWhite(px.rgb(Math.round(x - uy * o), Math.round(y + ux * o)))) { so += o; c++; }
            }
            if (c < 2 || c > 10) { if (n > 0 && ++miss > 3) break; continue; }
            miss = 0;
            float cx = x - uy * so / c - ax, cy = y + ux * so / c - ay;
            sxx += cx * cx; sxy += cx * cy; syy += cy * cy;
            n++;
            last = s;
        }
        if (n < 6) return null;
        double th = 0.5 * Math.atan2(2 * sxy, sxx - syy);
        float fx = (float) Math.cos(th), fy = (float) Math.sin(th);
        if (fx * ux + fy * uy < 0) { fx = -fx; fy = -fy; }
        if (fx * ux + fy * uy < 0.9994f) return null;   // ห่างจากทิศหยาบเกิน 2° = อ่านผิด
        return new float[]{fx, fy, last};
    }

    /* ---------- รางที่เรียนจากเกม: วงเล็งชนรางตรงไหน = ขอบที่ศูนย์กลางลูกไปได้จริง ---------- */
    private static float wMinX = Float.NaN, wMaxX = Float.NaN, wMinY = Float.NaN, wMaxY = Float.NaN;

    public static void resetWalls() {
        wMinX = wMaxX = wMinY = wMaxY = Float.NaN;
    }

    /** โต๊ะเลื่อนบนจอ (ขนาดเท่าเดิม): เลื่อนรางที่เรียนไว้และปากหลุมตามไปด้วย */
    public static void shiftTable(float dx, float dy) {
        if (!Float.isNaN(wMinX)) wMinX += dx;
        if (!Float.isNaN(wMaxX)) wMaxX += dx;
        if (!Float.isNaN(wMinY)) wMinY += dy;
        if (!Float.isNaN(wMaxY)) wMaxY += dy;
        float[][] g = gaps;
        if (g != null) {
            float[][] n = new float[4][];
            for (int side = 0; side < 4; side++) {
                float d = side >= 2 ? dy : dx;
                n[side] = g[side].clone();
                for (int i = 0; i + 2 < n[side].length; i += 3) { n[side][i] += d; n[side][i + 1] += d; }
            }
            gaps = n;
        }
    }

    private static float learn(float old, float v) {
        return Float.isNaN(old) ? v : old * 0.7f + v * 0.3f;
    }

    /** ต่อเส้นจากที่เกมวาด: ลูกเป้าวิ่งตามแนวศูนย์กลาง (เด้งราง), ลูกขาวเบี่ยงตามแนวสัมผัส หรือเด้งรางถ้าไม่โดนลูก */
    public static Trace traceGame(Aim A, List<Ball> balls, float l, float t, float w, float h) {
        Trace tr = new Trace();
        Ball cue = A.cue;
        float R = cue.d / 2, L = Math.max(w, h);
        tr.cuePath.add(new float[]{cue.x, cue.y});
        tr.cuePath.add(new float[]{A.gx, A.gy});
        tr.gx = A.gx; tr.gy = A.gy;
        // งบระยะจากแรงที่ดึง (เมื่อเรียนจากช็อตจริงแล้ว): ระยะรวม = K·แรง² ; ใช้ไปแล้วช่วงลูกขาว→จุดชน
        // ใช้แรงตัดความยาวเส้นเฉพาะตอนกำลังดึงไม้จริง (ยังไม่ดึง = แสดงเส้นเต็มเสมอ)
        boolean pw = PoolPhysics.kN >= 2 && !Float.isNaN(A.pr) && A.pr >= 0.6f;
        float bc = pw ? PoolPhysics.K * A.pr * A.pr - (float) Math.hypot(A.gx - cue.x, A.gy - cue.y) : 0;
        if (pw && bc <= R * 2) { tr.weak = true; pw = false; }   // แรงไม่ถึง: ยังวาดเส้นเต็ม แค่เตือน
        // วงเล็งที่ถูกอ่านเป็นลูก: ตัดทิ้ง
        List<Ball> bl = new ArrayList<>();
        for (Ball b : balls) if (b == cue || Math.hypot(b.x - A.gx, b.y - A.gy) > R * 1.2f) bl.add(b);
        balls = bl;
        // ลูกเป้า: ลูกที่ห่างจากวง ≈ 2R ข้างหน้า; ไม่เจอแต่เกมวาดทิศลูกเป้า = ใช้ตำแหน่งจากทิศนั้น
        Ball obj = null;
        float bestErr = R * 0.5f;
        for (Ball b : balls) {
            if (b == cue) continue;
            float vx = b.x - A.gx, vy = b.y - A.gy;
            if (vx * A.dx + vy * A.dy <= 0) continue;
            float err = Math.abs((float) Math.hypot(vx, vy) - 2 * R);
            if (err < bestErr) { bestErr = err; obj = b; }
        }
        if (obj != null && !Float.isNaN(A.ox)) {
            float vx = obj.x - A.gx, vy = obj.y - A.gy, vl = (float) Math.hypot(vx, vy);
            if ((vx * A.ox + vy * A.oy) / vl < 0.94f) A.ox = Float.NaN;   // เส้นที่เจอไม่ตรงกับลูกเป้า = อ่านผิด
        }
        float nx, ny;
        if (!Float.isNaN(A.ox)) {
            nx = A.ox; ny = A.oy;     // ทิศที่เกมวาดเอง = แม่นสุด
            if (obj == null) {
                obj = new Ball();
                obj.x = A.gx + nx * 2 * R; obj.y = A.gy + ny * 2 * R; obj.d = 2 * R; obj.rgb = 0x808080; obj.name = "เป้า";
            }
        } else if (obj != null) {
            nx = obj.x - A.gx; ny = obj.y - A.gy;
            float nl = (float) Math.hypot(nx, ny);
            nx /= nl; ny /= nl;
        } else {
            // ไม่โดนลูก: วงอยู่ที่ราง -> ลูกขาวเด้งราง
            Ball cg = new Ball();
            cg.x = A.gx; cg.y = A.gy; cg.d = 2 * R; cg.cue = true;
            float dx = A.dx, dy = A.dy;
            float dl = A.gx - (l + R), dr = (l + w - R) - A.gx, dt = A.gy - (t + R), db = (t + h - R) - A.gy;
            float m = Math.min(Math.min(dl, dr), Math.min(dt, db));
            if (m > R * 0.8f) return tr;   // ไม่รู้ว่าชนอะไร: แสดงแค่ถึงวง
            if (A.ring && Math.abs(m) < R * 0.6f) {     // เรียนตำแหน่งรางจริงจากวงเล็งของเกม
                if (m == dl) wMinX = learn(wMinX, A.gx);
                else if (m == dr) wMaxX = learn(wMaxX, A.gx);
                else if (m == dt) wMinY = learn(wMinY, A.gy);
                else wMaxY = learn(wMaxY, A.gy);
            }
            List<Ball> others = new ArrayList<>();
            for (Ball b : balls) if (b != cue) others.add(b);
            List<float[]> ap = new ArrayList<>();
            int[] pk = {-1, 0};
            float[] dir = {A.dx, A.dy};
            float keep = PoolPhysics.bounce(dir, m == dl || m == dr);   // เด้งตามที่เรียนมา
            dx = dir[0]; dy = dir[1];
            Ball hit = run(A.gx, A.gy, dx, dy, cg, others, l, t, w, h, pw ? Math.max(0, bc) * keep : L * 1.5f, ap, pk);
            for (int i = 1; i < ap.size(); i++) tr.cuePath.add(ap.get(i));
            tr.cuePocket = pk[0];
            tr.cueStop = pw && pk[1] == 1;
            tr.hit = null;
            if (hit != null) tr.cueSecond = hit;
            return tr;
        }
        tr.hit = obj;
        // เส้นสั้นของเกมที่บอกทิศลูกขาวหลังชน (ตั้งฉากกับลูกเป้า): ถ้าเห็น ใช้ช่วยปรับทิศให้แม่นขึ้น
        float dot0 = A.dx * nx + A.dy * ny;
        float t0x = A.dx - dot0 * nx, t0y = A.dy - dot0 * ny, t0l = (float) Math.hypot(t0x, t0y);
        if (t0l > 0.15f && A.px != null) {
            List<Ball> nb = new ArrayList<>(balls);
            nb.remove(cue);
            float[] tf = fitFrom(A.px, A.gx, A.gy, t0x / t0l, t0y / t0l, R * 1.3f, R * 7f, nb, R, l, t, w, h);
            if (tf != null) {
                // ทิศลูกเป้า = ตั้งฉากกับเส้นลูกขาว (ฝั่งเดียวกับเดิม) — เฉลี่ยกับที่อ่านได้ ถ่วงตามความยาวเส้น
                float px1 = -tf[1], py1 = tf[0];
                if (px1 * nx + py1 * ny < 0) { px1 = -px1; py1 = -py1; }
                float wo = Float.isNaN(A.ox) ? 0.3f : Math.max(0.3f, A.objLen / R), wt = tf[2] / R;
                float mx = nx * wo + px1 * wt, my = ny * wo + py1 * wt, ml = (float) Math.hypot(mx, my);
                if (ml > 0 && (mx * nx + my * ny) / ml > 0.996f) { nx = mx / ml; ny = my / ml; }
            }
        }
        Ball objR = new Ball();
        objR.x = obj.x; objR.y = obj.y; objR.d = 2 * R; objR.rgb = obj.rgb; objR.name = obj.name;
        List<Ball> others = new ArrayList<>();
        for (Ball b : balls) if (b != obj && b != cue) others.add(b);
        int[] pk = {-1, 0};
        float dotN = A.dx * nx + A.dy * ny;
        float objBudget = pw ? Math.max(0, bc) * dotN * dotN : L * 2f;
        Ball b2 = run(obj.x, obj.y, nx, ny, objR, others, l, t, w, h, objBudget, tr.objPath, pk);
        tr.objPocket = pk[0];
        tr.objStop = pw && pk[1] == 1;
        if (b2 != null) {
            float used = pathLen(tr.objPath);
            chain(tr, b2, tr.objPath.get(tr.objPath.size() - 1), objR, others, R, l, t, w, h, pw ? Math.max(0, objBudget - used) : L * 1.2f);
        }
        // ลูกขาวหลังชน: ตามแนวสัมผัส + ผลสปินบน/ล่าง (จุดแดง) ที่เรียนจากช็อตจริง
        float[] va = PoolPhysics.cueAfter(A.dx, A.dy, nx, ny, PoolPhysics.spinS());
        float txv = va[0], tyv = va[1], tl = (float) Math.hypot(txv, tyv);
        if (tl > 0.057f) {
            Ball cg = new Ball();
            cg.x = A.gx; cg.y = A.gy; cg.d = 2 * R; cg.cue = true;
            List<Ball> cw = new ArrayList<>(others);
            cw.add(objR);
            int[] pk3 = {-1};
            List<float[]> ap = new ArrayList<>();
            float cueBudget = pw ? Math.max(0, bc) * tl * tl * (49f / 25f) : L * 0.9f * tl * 1.4f;
            int[] pk3s = {-1, 0};
            Ball c2 = run(A.gx, A.gy, txv / tl, tyv / tl, cg, cw, l, t, w, h, cueBudget, ap, pk3s);
            for (int i = 1; i < ap.size(); i++) tr.cuePath.add(ap.get(i));
            if (pk3s[0] >= 0) tr.cuePocket = pk3s[0];
            tr.cueStop = pw && pk3s[1] == 1;
            if (c2 != null && c2 != objR) {
                tr.cueSecond = c2;
                chain(tr, c2, ap.get(ap.size() - 1), cg, cw, R, l, t, w, h, pw ? Math.max(0, cueBudget - pathLen(ap)) : L * 1.2f);
            }
        }
        return tr;
    }

    private static float pathLen(List<float[]> p) {
        float s = 0;
        for (int i = 1; i < p.size(); i++) s += (float) Math.hypot(p.get(i)[0] - p.get(i - 1)[0], p.get(i)[1] - p.get(i - 1)[1]);
        return s;
    }

    /** ลูกที่ถูกชนต่อ: วิ่งตามแนวศูนย์กลางจากจุดชน (ทอดต่ออีกหนึ่งทอด) */
    private static void chain(Trace tr, Ball b, float[] contact, Ball hitter, List<Ball> pool, float R,
                              float l, float t, float w, float h, float budget) {
        float vx = b.x - contact[0], vy = b.y - contact[1], vl = (float) Math.hypot(vx, vy);
        if (vl < 1 || budget < R) return;
        // ส่งแรงต่อตามมุมชน: cos²
        if (contact.length >= 2 && tr != null) {
            float[] pv = null;
            List<float[]> src = tr.objPath.contains(contact) ? tr.objPath : null;
            if (src != null && src.size() >= 2) pv = src.get(src.size() - 2);
            if (pv != null) {
                float ix = contact[0] - pv[0], iy = contact[1] - pv[1], il = (float) Math.hypot(ix, iy);
                if (il > 0) { float c = (ix * vx + iy * vy) / (il * vl); budget *= c * c; }
            }
        }
        float L = budget;
        Ball bb = new Ball();
        bb.x = b.x; bb.y = b.y; bb.d = 2 * R; bb.name = b.name; bb.rgb = b.rgb;
        List<Ball> o2 = new ArrayList<>();
        for (Ball q : pool) if (q != b && q != hitter) o2.add(q);
        List<float[]> p2 = new ArrayList<>();
        int[] pk = {-1};
        run(b.x, b.y, vx / vl, vy / vl, bb, o2, l, t, w, h, L, p2, pk);
        tr.chain.add(p2);
        tr.chainBalls.add(b);
        tr.chainPockets.add(pk[0]);
    }

    /* ---------------- คำนวณช็อต ---------------- */

    private static float segDist(float ax, float ay, float bx, float by, float px, float py) {
        float vx = bx - ax, vy = by - ay, wx = px - ax, wy = py - ay;
        float L2 = vx * vx + vy * vy;
        float u = L2 == 0 ? 0 : Math.max(0, Math.min(1, (wx * vx + wy * vy) / L2));
        float dx = ax + u * vx - px, dy = ay + u * vy - py;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** filter: null = ทุกลูก, "แดง" = เฉพาะแดง, "สี" = ทุกลูกที่ไม่ใช่แดง */
    public static List<Shot> shots(List<Ball> balls, float l, float t, float w, float h, String filter) {
        List<Shot> out = new ArrayList<>();
        Ball cue = null;
        for (Ball b : balls) if (b.cue) cue = b;
        if (cue == null) return out;
        boolean horiz = w >= h;
        float[][] P = horiz
                ? new float[][]{{l, t}, {l + w / 2, t}, {l + w, t}, {l, t + h}, {l + w / 2, t + h}, {l + w, t + h}}
                : new float[][]{{l, t}, {l, t + h / 2}, {l, t + h}, {l + w, t}, {l + w, t + h / 2}, {l + w, t + h}};
        float D = cue.d;
        for (Ball o : balls) {
            if (o.cue) continue;
            if ("แดง".equals(filter) && !o.name.equals("แดง")) continue;
            if ("สี".equals(filter) && o.name.equals("แดง")) continue;
            for (int pi = 0; pi < 6; pi++) {
                float ppx = P[pi][0], ppy = P[pi][1];
                float ox = ppx - o.x, oy = ppy - o.y, dop = (float) Math.hypot(ox, oy);
                if (dop < D) continue;
                float ux = ox / dop, uy = oy / dop;
                boolean middle = pi == 1 || pi == 4;
                if (middle) {
                    // หลุมกลาง: ต้องวิ่งเข้าหาหลุมค่อนข้างตรง (ทำมุมกับขอบโต๊ะไม่แคบเกิน)
                    float normal = horiz ? Math.abs(uy) : Math.abs(ux);
                    if (normal < 0.55f) continue;
                }
                float gx = o.x - ux * D, gy = o.y - uy * D;
                float cx = gx - cue.x, cy = gy - cue.y, dcg = (float) Math.hypot(cx, cy);
                if (dcg < D * 0.5f) continue;
                float cos = (cx * ux + cy * uy) / dcg;
                if (cos < 0.26f) continue;                                  // มุมตัดเกิน ~75°
                boolean blocked = false;
                for (Ball b : balls) {
                    if (b == cue || b == o) continue;
                    if (segDist(cue.x, cue.y, gx, gy, b.x, b.y) < D * 0.98f) { blocked = true; break; }
                    if (segDist(o.x, o.y, ppx, ppy, b.x, b.y) < D * 0.98f) { blocked = true; break; }
                }
                if (blocked) continue;
                Shot s = new Shot();
                s.target = o;
                s.gx = gx; s.gy = gy; s.px = ppx; s.py = ppy; s.pocket = pi;
                s.cutDeg = (float) Math.toDegrees(Math.acos(Math.min(1, cos)));
                s.dist = dcg + dop;
                // ง่าย = มุมตัดน้อย + ระยะสั้น (ระยะลูกเป้า→หลุมสำคัญกว่า)
                s.score = (float) (Math.pow(cos, 2) / (1 + 0.6f * dcg / D / 20f + 1.2f * dop / D / 20f)) * (middle ? 0.8f : 1f);
                out.add(s);
            }
        }
        out.sort((a, b) -> Float.compare(b.score, a.score));
        return out;
    }
}
