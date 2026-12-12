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
    }

    public static final class Shot {
        public Ball target;
        public float gx, gy;        // ตำแหน่งลูกเงา (จุดที่ลูกขาวต้องไปชน)
        public float px, py;        // หลุม
        public int pocket;          // 0-5
        public float cutDeg, score, dist;
    }

    public static final String[] POCKETS = {"มุมซ้ายบน", "กลางบน", "มุมขวาบน", "มุมซ้ายล่าง", "กลางล่าง", "มุมขวาล่าง"};

    private PoolVision() {
    }

    private static int cd(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    private static float[] hsv(int p) {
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
        int st = Math.max(2, Math.min(w, h) / 200);
        int gw = w / st, gh = h / st;
        // สีผ้า = สีอิ่มตัวที่พบบ่อยสุด (ฮิสโตแกรมสีหยาบ)
        int[] hist = new int[4096];
        for (int y = 0; y < gh; y++) {
            for (int x = 0; x < gw; x++) {
                int p = px[(y * st) * w + x * st];
                float[] hv = hsv(p);
                if (hv[1] < 0.25f || hv[2] < 0.15f) continue;
                hist[((p >> 20) & 15) << 8 | ((p >> 12) & 15) << 4 | ((p >> 4) & 15)]++;
            }
        }
        int best = 0;
        for (int i = 1; i < 4096; i++) if (hist[i] > hist[best]) best = i;
        if (hist[best] == 0) return null;
        int cloth = (((best >> 8) & 15) * 16 + 8) << 16 | (((best >> 4) & 15) * 16 + 8) << 8 | ((best & 15) * 16 + 8);
        boolean[] m = new boolean[gw * gh];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) m[y * gw + x] = cd(px[(y * st) * w + x * st], cloth) < 70;
        // ก้อนใหญ่สุด
        int[] lab = new int[gw * gh];
        int[] stack = new int[gw * gh];
        int bestN = 0, bx0 = 0, by0 = 0, bx1 = 0, by1 = 0, id = 0;
        for (int i = 0; i < gw * gh; i++) {
            if (!m[i] || lab[i] != 0) continue;
            id++;
            int sp = 0, n = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            stack[sp++] = i;
            lab[i] = id;
            while (sp > 0) {
                int k = stack[--sp], x = k % gw, y = k / gw;
                n++;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                if (x > 0 && m[k - 1] && lab[k - 1] == 0) { lab[k - 1] = id; stack[sp++] = k - 1; }
                if (x < gw - 1 && m[k + 1] && lab[k + 1] == 0) { lab[k + 1] = id; stack[sp++] = k + 1; }
                if (y > 0 && m[k - gw] && lab[k - gw] == 0) { lab[k - gw] = id; stack[sp++] = k - gw; }
                if (y < gh - 1 && m[k + gw] && lab[k + gw] == 0) { lab[k + gw] = id; stack[sp++] = k + gw; }
            }
            if (n > bestN) { bestN = n; bx0 = x0; by0 = y0; bx1 = x1; by1 = y1; }
        }
        float bw = (bx1 - bx0 + 1) * st, bh = (by1 - by0 + 1) * st;
        if (bestN < gw * gh * 0.08f || bw < 100 || bh < 60) return null;
        return new float[]{bx0 * st, by0 * st, bw, bh};
    }

    /* ---------------- หาลูก ---------------- */

    public static List<Ball> balls(BoardReader.Pixels px, float l, float t, float w, float h) {
        float shortSide = Math.min(w, h);
        int st = Math.max(1, Math.round(shortSide / 180f));
        int gw = Math.max(1, Math.round(w / st)), gh = Math.max(1, Math.round(h / st));
        int[] g = new int[gw * gh];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) g[y * gw + x] = px.rgb(Math.round(l + x * st), Math.round(t + y * st));
        // สีผ้า = มัธยฐาน
        int[] rs = new int[g.length], gs = new int[g.length], bs = new int[g.length];
        for (int i = 0; i < g.length; i++) { rs[i] = (g[i] >> 16) & 255; gs[i] = (g[i] >> 8) & 255; bs[i] = g[i] & 255; }
        Arrays.sort(rs); Arrays.sort(gs); Arrays.sort(bs);
        int cloth = rs[g.length / 2] << 16 | gs[g.length / 2] << 8 | bs[g.length / 2];
        boolean[] m = new boolean[g.length];
        int edge = Math.max(1, Math.round(gh * 0.015f));
        for (int y = edge; y < gh - edge; y++) for (int x = edge; x < gw - edge; x++) m[y * gw + x] = cd(g[y * gw + x], cloth) > 75;
        int[] lab = new int[g.length], stack = new int[g.length];
        List<int[]> comps = new ArrayList<>();   // {n, x0,y0,x1,y1, sx, sy}
        List<long[]> colAcc = new ArrayList<>();
        int id = 0;
        for (int i = 0; i < g.length; i++) {
            if (!m[i] || lab[i] != 0) continue;
            id++;
            int sp = 0, n = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            long sx = 0, sy = 0, cr = 0, cg = 0, cb = 0;
            stack[sp++] = i;
            lab[i] = id;
            while (sp > 0) {
                int k = stack[--sp], x = k % gw, y = k / gw;
                n++; sx += x; sy += y;
                cr += (g[k] >> 16) & 255; cg += (g[k] >> 8) & 255; cb += g[k] & 255;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                if (x > 0 && m[k - 1] && lab[k - 1] == 0) { lab[k - 1] = id; stack[sp++] = k - 1; }
                if (x < gw - 1 && m[k + 1] && lab[k + 1] == 0) { lab[k + 1] = id; stack[sp++] = k + 1; }
                if (y > 0 && m[k - gw] && lab[k - gw] == 0) { lab[k - gw] = id; stack[sp++] = k - gw; }
                if (y < gh - 1 && m[k + gw] && lab[k + gw] == 0) { lab[k + gw] = id; stack[sp++] = k + gw; }
            }
            comps.add(new int[]{n, x0, y0, x1, y1, (int) (sx / n), (int) (sy / n)});
            colAcc.add(new long[]{cr / n, cg / n, cb / n});
        }
        // ขนาดลูก: มัธยฐานของก้อนที่กลมและขนาดสมเหตุสมผล
        float minD = shortSide / 45f / st, maxD = shortSide / 12f / st;
        List<Float> ds = new ArrayList<>();
        for (int[] c : comps) {
            int bw = c[3] - c[1] + 1, bh = c[4] - c[2] + 1;
            float d = (float) Math.sqrt(4 * c[0] / Math.PI);
            float asp = bw / (float) bh, fill = c[0] / (float) (bw * bh);
            if (d >= minD && d <= maxD && asp > 0.6f && asp < 1.6f && fill > 0.55f) ds.add(d);
        }
        float D;
        if (ds.isEmpty()) D = shortSide / 28f / st;
        else { java.util.Collections.sort(ds); D = ds.get(ds.size() / 2); }
        List<Ball> out = new ArrayList<>();
        for (int ci = 0; ci < comps.size(); ci++) {
            int[] c = comps.get(ci);
            long[] cc = colAcc.get(ci);
            int bw = c[3] - c[1] + 1, bh = c[4] - c[2] + 1;
            float area1 = (float) (Math.PI * D * D / 4);
            float fill = c[0] / (float) (bw * bh), asp = bw / (float) bh;
            int rgb = (int) cc[0] << 16 | (int) cc[1] << 8 | (int) cc[2];
            if (c[0] < area1 * 0.45f) continue;                         // เส้น, จุดเล็ก
            if (c[0] <= area1 * 1.6f) {
                if (asp < 0.55f || asp > 1.8f || fill < 0.5f) continue;   // ไม่กลม (ไม้คิว, เส้นเล็ง)
                Ball b = new Ball();
                b.x = l + (c[1] + c[3]) / 2f * st;
                b.y = t + (c[2] + c[4]) / 2f * st;
                b.d = D * st;
                b.rgb = rgb;
                b.name = colorName(rgb);
                out.add(b);
            } else if (fill > 0.35f) {
                // ลูกติดกันเป็นกลุ่ม (เช่นกองแดงตอนเปิด): วางลูกประมาณบนตาข่ายหกเหลี่ยม
                for (float yy = c[2] + D / 2f; yy <= c[4]; yy += D * 0.87f) {
                    for (float xx = c[1] + D / 2f; xx <= c[3]; xx += D) {
                        int k = Math.round(yy) * gw + Math.round(xx);
                        if (k < 0 || k >= lab.length || lab[k] != ci + 1) continue;
                        Ball b = new Ball();
                        b.x = l + xx * st;
                        b.y = t + yy * st;
                        b.d = D * st;
                        b.rgb = g[k];
                        b.name = colorName(rgb);
                        b.cluster = true;
                        out.add(b);
                    }
                }
            }
        }
        // ลูกขาว = ลูกเดี่ยวที่สว่างและสีจางที่สุด
        Ball cue = null;
        float bestW = -1;
        for (Ball b : out) {
            if (b.cluster) continue;
            float[] hv = hsv(b.rgb);
            float wscore = hv[2] - hv[1];
            if (wscore > bestW) { bestW = wscore; cue = b; }
        }
        if (cue != null && bestW > 0.45f) {
            cue.cue = true;
            cue.name = "ขาว";
        }
        return out;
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
