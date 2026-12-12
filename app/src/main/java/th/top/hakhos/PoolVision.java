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

    public static boolean DEBUG = false;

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
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) m[y * gw + x] = cd(px[(y * st) * w + x * st], cloth) < 45; // แคบ: แยกผ้าออกจากราง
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
        return balls(px, l, t, w, h, null);
    }

    /** ignore = {x, y, w, h} บริเวณที่ไม่ต้องอ่าน (ปุ่มลอยของแอพเอง) */
    public static List<Ball> balls(BoardReader.Pixels px, float l, float t, float w, float h, float[] ignore) {
        float shortSide = Math.min(w, h);
        int st = Math.max(1, Math.round(shortSide / 180f));
        int gw = Math.max(1, Math.round(w / st)), gh = Math.max(1, Math.round(h / st));
        int n = gw * gh;
        int[] g = new int[n];
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) g[y * gw + x] = px.rgb(Math.round(l + x * st), Math.round(t + y * st));
        // สีผ้าเฉพาะที่ (ผ้าหลายเกมไล่สีสว่างตรงกลาง มืดที่ขอบ): มัธยฐานของแต่ละบล็อก
        int bx = 12, by = Math.max(4, Math.round(12f * gh / gw));
        int[] bg = new int[bx * by];
        for (int j = 0; j < by; j++) {
            for (int i = 0; i < bx; i++) {
                int x0 = i * gw / bx, x1 = (i + 1) * gw / bx, y0 = j * gh / by, y1 = (j + 1) * gh / by;
                int cnt = Math.max(1, (x1 - x0) * (y1 - y0));
                int[] r = new int[cnt], gg = new int[cnt], bb = new int[cnt];
                int k = 0;
                for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                    int p = g[y * gw + x];
                    r[k] = (p >> 16) & 255; gg[k] = (p >> 8) & 255; bb[k] = p & 255; k++;
                }
                if (k == 0) continue;
                Arrays.sort(r, 0, k); Arrays.sort(gg, 0, k); Arrays.sort(bb, 0, k);
                bg[j * bx + i] = r[k / 2] << 16 | gg[k / 2] << 8 | bb[k / 2];
            }
        }
        boolean[] m = new boolean[n];
        int edge = Math.max(1, Math.round(gh * 0.012f));
        for (int y = edge; y < gh - edge; y++) {
            for (int x = edge; x < gw - edge; x++) {
                int bi = Math.min(by - 1, y * by / gh) * bx + Math.min(bx - 1, x * bx / gw);
                m[y * gw + x] = cd(g[y * gw + x], bg[bi]) > 38;
            }
        }
        // ระยะถึงขอบก้อน (chamfer): กลางลูกมีค่าสูงสุด ≈ รัศมี, เส้นบางๆ (เส้นเล็ง/ไม้คิว) มีค่าต่ำ
        int[] dt = new int[n];
        final int INF = 1 << 20;
        for (int i = 0; i < n; i++) dt[i] = m[i] ? INF : 0;
        for (int y = 0; y < gh; y++) for (int x = 0; x < gw; x++) {
            int i = y * gw + x;
            if (dt[i] == 0) continue;
            int v = dt[i];
            if (x > 0) v = Math.min(v, dt[i - 1] + 3);
            if (y > 0) {
                v = Math.min(v, dt[i - gw] + 3);
                if (x > 0) v = Math.min(v, dt[i - gw - 1] + 4);
                if (x < gw - 1) v = Math.min(v, dt[i - gw + 1] + 4);
            }
            if (x == 0 || y == 0 || x == gw - 1 || y == gh - 1) v = Math.min(v, 3);
            dt[i] = v;
        }
        for (int y = gh - 1; y >= 0; y--) for (int x = gw - 1; x >= 0; x--) {
            int i = y * gw + x;
            if (dt[i] == 0) continue;
            int v = dt[i];
            if (x < gw - 1) v = Math.min(v, dt[i + 1] + 3);
            if (y < gh - 1) {
                v = Math.min(v, dt[i + gw] + 3);
                if (x < gw - 1) v = Math.min(v, dt[i + gw + 1] + 4);
                if (x > 0) v = Math.min(v, dt[i + gw - 1] + 4);
            }
            dt[i] = v;
        }
        // ขนาดลูก: มัธยฐานของยอด DT
        List<Integer> peaks = new ArrayList<>();
        for (int y = 1; y < gh - 1; y++) for (int x = 1; x < gw - 1; x++) {
            int i = y * gw + x, v = dt[i];
            if (v < 9) continue;   // < 3 จุด
            if (v >= dt[i - 1] && v >= dt[i + 1] && v >= dt[i - gw] && v >= dt[i + gw] && v > dt[i - gw - 1] && v > dt[i + gw + 1]) peaks.add(v);
        }
        // ขนาดลูก: ลองหลายค่าจากยอด DT แล้วเลือกค่าที่ได้ลูกกลมมากที่สุด (ทนต่อตัวหนังสือ/เอฟเฟกต์บนโต๊ะ)
        List<Ball> out = new ArrayList<>();
        if (peaks.isEmpty()) return out;
        java.util.Collections.sort(peaks);
        float minR = shortSide / 90f / st;
        float lastR = -1, bestScore = 0;
        float maxR = Math.min(shortSide / 10f / st, peaks.get(peaks.size() - 1) / 3f);
        List<List<Ball>> runs = new ArrayList<>();
        for (float R = minR; R <= maxR + 0.01f; R *= 1.12f) runs.add(centersFor(R, dt, m, g, gw, gh, l, t, st, ignore));
        // ไล่จากขนาดใหญ่ลงเล็ก: จำนวนลูกจะคงที่ช่วงขนาดลูกจริง แล้วกระโดดขึ้นเมื่อเริ่มนับจุดรบกวน → เอาก่อนกระโดด
        int prev = -1;
        for (int i = runs.size() - 1; i >= 0; i--) {
            int c = runs.get(i).size();
            if (DEBUG) System.out.println("run " + i + " n=" + c);
            if (prev >= 2 && c > prev * 1.4f + 1) break;
            if (c >= Math.max(1, prev)) out = runs.get(i);
            if (c >= 2) prev = Math.max(prev, c);
        }
        // ลูกขาว = สว่างและสีจางที่สุด (ลูกลายครึ่งขาวจะจางน้อยกว่าลูกขาวล้วน)
        Ball cue = null;
        float bestW = -1;
        for (Ball b : out) {
            float[] hv = hsv(b.rgb);
            float ws = hv[2] - 1.5f * hv[1];
            if (ws > bestW) { bestW = ws; cue = b; }
        }
        if (cue != null && bestW > 0.45f) {
            cue.cue = true;
            cue.name = "ขาว";
        }
        return out;
    }

    private static List<Ball> centersFor(float R, int[] dt, boolean[] m, int[] g, int gw, int gh, float l, float t, int st, float[] ignore) {
        List<Ball> out = new ArrayList<>();
        // จุดศูนย์กลางลูก: DT สูง (≥0.66R) แต่ไม่เกินลูกจริงมาก (ตัดก้อนใหญ่อย่างเอฟเฟกต์) + ไม่ซ้อนกัน
        List<int[]> cand = new ArrayList<>();
        for (int y = 1; y < gh - 1; y++) for (int x = 1; x < gw - 1; x++) {
            int v = dt[y * gw + x];
            if (v >= 3 * R * 0.66f && v <= 3 * R * 1.6f) cand.add(new int[]{v, x, y});
        }
        cand.sort((p, q) -> q[0] - p[0]);
        List<float[]> acc = new ArrayList<>();
        for (int[] c : cand) {
            boolean near = false;
            for (float[] a2 : acc) if (Math.hypot(a2[0] - c[1], a2[1] - c[2]) < R * 1.6f) { near = true; break; }
            if (near) continue;
            // ต้องกลม: ในรัศมี 0.9R เป็นเนื้อลูกเกือบทั้งหมด
            int in = 0, tot = 0;
            long cr = 0, cg = 0, cb = 0;
            int cn = 0;
            for (int dy = -Math.round(R); dy <= Math.round(R); dy++) {
                for (int dx = -Math.round(R); dx <= Math.round(R); dx++) {
                    float rr = (float) Math.hypot(dx, dy);
                    int xx = c[1] + dx, yy = c[2] + dy;
                    if (xx < 0 || yy < 0 || xx >= gw || yy >= gh) continue;
                    int k = yy * gw + xx;
                    if (rr <= R * 0.9f) { tot++; if (m[k]) in++; }
                    if (rr <= R * 0.7f) {
                        int p = g[k];
                        cr += (p >> 16) & 255; cg += (p >> 8) & 255; cb += p & 255; cn++;
                    }
                }
            }
            if (tot == 0 || in < tot * 0.8f || cn == 0) continue;
            // วงรอบนอก (1.2R–1.5R) ต้องเป็นผ้าเป็นส่วนใหญ่: ตัดแถบยาว (ขอบราง, ไม้คิว) และก้อนเอฟเฟกต์
            int ro = 0, rt = 0;
            for (int dy = -Math.round(R * 1.5f); dy <= Math.round(R * 1.5f); dy++) {
                for (int dx = -Math.round(R * 1.5f); dx <= Math.round(R * 1.5f); dx++) {
                    float rr = (float) Math.hypot(dx, dy);
                    if (rr < R * 1.2f || rr > R * 1.5f) continue;
                    int xx = c[1] + dx, yy = c[2] + dy;
                    if (xx < 0 || yy < 0 || xx >= gw || yy >= gh) continue;
                    rt++;
                    if (m[yy * gw + xx]) ro++;
                }
            }
            if (rt > 0 && ro > rt * 0.55f) continue;
            float wx = l + c[1] * st, wy = t + c[2] * st;
            if (ignore != null && wx > ignore[0] - R * st && wx < ignore[0] + ignore[2] + R * st
                    && wy > ignore[1] - R * st && wy < ignore[1] + ignore[3] + R * st) continue;
            acc.add(new float[]{c[1], c[2]});
            Ball b = new Ball();
            b.x = l + c[1] * st;
            b.y = t + c[2] * st;
            b.d = 2 * R * st;
            b.rgb = (int) (cr / cn) << 16 | (int) (cg / cn) << 8 | (int) (cb / cn);
            b.name = colorName(b.rgb);
            out.add(b);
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
