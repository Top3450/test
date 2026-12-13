package th.top.hakhos;

import java.util.ArrayList;
import java.util.List;

/**
 * ฟิสิกส์ที่ "เรียน" จากช็อตจริงในเกม + อ่านสปินและแรงจากหน้าจอ
 *
 * - e  : การคืนตัวของราง (ความเร็วแนวตั้งฉากหลังเด้ง / ก่อนเด้ง) 1 = มุมสะท้อนเท่ามุมตกกระทบ
 * - s0 : สปินบน/ล่างของลูกขาวตอนชน เมื่อจุดแดงอยู่กลางวง (0 = ลูกขาวไปตามเส้นตั้งฉาก, 1 = กลิ้งตามธรรมชาติ)
 * - K  : ระยะวิ่งรวม (พิกเซล) ต่อ (แรง)^2 — แรงวัดจากระยะที่ไม้คิวถอยห่างจากลูกขาว (หน่วยรัศมีลูก)
 *
 * ค่าเริ่มต้นให้ผลเหมือนเดิมทุกอย่าง (เส้นสะท้อนตรง, ลูกขาวไปตามเส้นตั้งฉาก, เส้นยาวเต็ม)
 * แล้วค่อยๆ ปรับตามที่เห็นลูกวิ่งจริงหลังแทงแต่ละครั้ง
 */
public final class PoolPhysics {
    private PoolPhysics() {}

    public static float e = 1f;
    public static int eN = 0;
    public static float s0 = 0f;
    public static int sN = 0;
    public static float K = 0f;
    public static int kN = 0;
    public static final float SPIN_GAIN = 1.6f;
    /** ระยะไม้คิว-ขอบลูกขาว ตอนไม่ดึงแรง (พิกเซล) */
    public static float gapMin = Float.NaN;

    /* ======================= สปิน (จุดแดงในวงขาวมุมจอ) ======================= */
    public static volatile float spinX, spinY;
    public static volatile boolean spinOk;
    private static float scx = -1, scy, scr;
    private static int spinMiss, locateWait;

    private static boolean pinkRed(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        return R >= 200 && R - G >= 60 && R - B >= 60;
    }

    /** จุดแดงหรือขอบเบลอของจุดแดง */
    private static boolean dotish(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        return R >= 170 && R - G >= 25 && R - B >= 25;
    }

    private static boolean light(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
        return mx >= 140 && mx - mn <= 45;
    }

    public static void resetSpin() {
        scx = -1;
        spinOk = false;
        locateWait = 0;
    }

    /** อ่านตำแหน่งจุดแดงในวงสปิน: spinX ขวา+, spinY ล่าง+ (ช่วง -1..1) */
    public static void readSpin(BoardReader.Pixels px, int W, int H, float l, float t, float w, float h) {
        if (scx < 0) {
            if (locateWait-- > 0) { spinOk = false; return; }
            if (!locate(px, W, H, l, t, w, h)) { spinOk = false; locateWait = 20; return; }
        }
        int r = Math.round(scr);
        long sx = 0, sy = 0;
        int n = 0;
        for (int y = Math.round(scy) - r; y <= scy + r; y++) {
            for (int x = Math.round(scx) - r; x <= scx + r; x++) {
                if ((x - scx) * (x - scx) + (y - scy) * (y - scy) > scr * scr * 0.9f) continue;
                if (pinkRed(px.rgb(x, y))) { sx += x; sy += y; n++; }
            }
        }
        if (n < 20) {
            spinOk = false;
            if (++spinMiss > 15) { scx = -1; spinMiss = 0; }
            return;
        }
        spinMiss = 0;
        float dr = (float) Math.sqrt(n / Math.PI);
        float range = Math.max(scr * 0.3f, scr - dr);
        float fx = (sx / (float) n - scx) / range, fy = (sy / (float) n - scy) / range;
        spinX = Math.max(-1, Math.min(1, fx));
        spinY = Math.max(-1, Math.min(1, fy));
        spinOk = true;
    }

    /** หาวงสปิน: จุดแดงเล็กๆ กลางแผ่นกลมสีขาว/เทาอ่อน นอกตัวโต๊ะ */
    private static boolean locate(BoardReader.Pixels px, int W, int H, float l, float t, float w, float h) {
        float ex0 = l - w * 0.1f, ex1 = l + w * 1.1f, ey0 = t - h * 0.2f, ey1 = t + h * 1.2f;
        int cell = 40, cw = W / cell + 1, ch = H / cell + 1;
        int[] cnt = new int[cw * ch];
        long[] cxs = new long[cw * ch], cys = new long[cw * ch];
        for (int y = 0; y < H; y += 3) {
            for (int x = 0; x < W; x += 3) {
                if (x > ex0 && x < ex1 && y > ey0 && y < ey1) continue;
                if (!pinkRed(px.rgb(x, y))) continue;
                int k = (y / cell) * cw + x / cell;
                cnt[k]++; cxs[k] += x; cys[k] += y;
            }
        }
        float bestR = 0;
        for (int k = 0; k < cnt.length; k++) {
            if (cnt[k] < 3) continue;
            float cx = cxs[k] / (float) cnt[k], cy = cys[k] / (float) cnt[k];
            // รัศมีแผ่นขาวใน 8 ทิศ
            float[] rr = new float[8];
            for (int a = 0; a < 8; a++) {
                double an = a * Math.PI / 4;
                float ux = (float) Math.cos(an), uy = (float) Math.sin(an);
                float r = 6;
                while (r < 260) {
                    int p = px.rgb(Math.round(cx + ux * r), Math.round(cy + uy * r));
                    if (!light(p) && !dotish(p)) break;
                    r += 2;
                }
                rr[a] = r;
            }
            float[] so = rr.clone();
            java.util.Arrays.sort(so);
            float med = (so[3] + so[4]) / 2;
            if (med < 35 || med > 250) continue;
            // ศูนย์กลางแผ่น: จุดกึ่งกลางของขอบคู่ตรงข้าม
            float ox = 0, oy = 0;
            for (int a = 0; a < 4; a++) {
                double an = a * Math.PI / 4;
                float d = (rr[a] - rr[a + 4]) / 2;
                ox += (float) Math.cos(an) * d;
                oy += (float) Math.sin(an) * d;
            }
            float ccx = cx + ox / 4 * 2, ccy = cy + oy / 4 * 2;
            // ตรวจว่ากลมจริง: ระยะจากศูนย์กลางใหม่ถึงขอบใกล้เคียงกันทุกทิศ
            int ok = 0;
            float sum = 0;
            for (int a = 0; a < 16; a++) {
                double an = a * Math.PI / 8;
                float ux = (float) Math.cos(an), uy = (float) Math.sin(an);
                float r = 6;
                while (r < 260) {
                    int p = px.rgb(Math.round(ccx + ux * r), Math.round(ccy + uy * r));
                    if (!light(p) && !dotish(p)) break;
                    r += 2;
                }
                sum += r;
                if (Math.abs(r - med) < med * 0.18f) ok++;
            }
            if (ok < 12) continue;
            float rad = sum / 16;
            if (rad > bestR) { bestR = rad; scx = ccx; scy = ccy; scr = rad; }
        }
        return bestR > 0;
    }

    /* ======================= แรง (ไม้คิวถอยห่างลูกขาว) ======================= */

    /** สีเนื้อไม้คิว (น้ำตาล/เหลืองไม้) */
    private static boolean wood(int p) {
        float[] hv = PoolVision.hsv(p);
        return hv[0] >= 15 && hv[0] <= 50 && hv[1] > 0.3f && hv[2] > 0.3f;
    }

    /** ปลายไม้ (ปลอกขาว/เทาอ่อน) หรือเนื้อไม้ */
    private static boolean stickish(int p) {
        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
        int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
        return wood(p) || (mx >= 140 && mx - mn <= 40 && !PoolVision.lineWhiteP(p));
    }

    /** ระยะจากขอบลูกขาวถึงปลายไม้คิว (พิกเซล) หรือ NaN ถ้าไม่เห็นไม้ */
    public static float readGap(BoardReader.Pixels px, PoolVision.Ball cue, float dx, float dy, float R, float[] cl) {
        for (float s = R * 1.15f; s < R * 16f; s += 1f) {
            float x = cue.x - dx * s, y = cue.y - dy * s;
            int p = px.rgb(Math.round(x), Math.round(y));
            if (PoolVision.ours(p) || PoolVision.clothLike(p, cl) || !stickish(p)) continue;   // ผ้าสีไม้ (โต๊ะสีแทน) ไม่ใช่ไม้คิว
            // ไม้คิว = เนื้อไม้ต่อเนื่องไปข้างหลังตามแนวเล็ง
            int along = 0, na = 0;
            for (float k = 4; k <= R * 4; k += 2) {
                int q = px.rgb(Math.round(x - dx * k), Math.round(y - dy * k));
                if (PoolVision.ours(q)) continue;
                na++;
                if (wood(q) && !PoolVision.clothLike(q, cl)) along++;
            }
            if (na < 8 || along < na * 0.7f) continue;
            return s - R;
        }
        return Float.NaN;
    }

    /** แรงดิบ (หน่วยรัศมีลูก) จากระยะไม้คิว; อัปเดตค่าศูนย์ (ไม่ดึง) ไปด้วย */
    private static final float[] gapHist = new float[80];
    private static int gapN;

    public static float power(float gap, float R) {
        if (Float.isNaN(gap) || R <= 0) return Float.NaN;
        // ระยะตอนไม่ดึง = ค่าต่ำช่วง 25% ของที่อ่านได้ล่าสุด (กันอ่านพลาดครั้งเดียวแล้วค่าศูนย์เพี้ยน)
        gapHist[gapN % gapHist.length] = gap;
        gapN++;
        int n = Math.min(gapN, gapHist.length);
        if (n >= 8) {
            float[] c = java.util.Arrays.copyOf(gapHist, n);
            java.util.Arrays.sort(c);
            gapMin = c[n / 4];
        } else if (Float.isNaN(gapMin)) return Float.NaN;
        return Math.max(0, (gap - gapMin) / R);
    }

    /* ======================= ทิศลูกขาวหลังชนตามสปิน ======================= */

    /** สปินบน/ล่างตอนชน: + ตาม, - ดึงกลับ */
    public static float spinS() {
        float sy = spinOk ? spinY : 0;
        if (Math.abs(sy) < 0.18f) sy = 0;   // จุดแดงอยู่กลาง (คลาดนิดหน่อยจากการอ่าน) = ไม่มีสปิน
        return s0 + SPIN_GAIN * (-sy);
    }

    /**
     * ความเร็วลูกขาวหลังชน (เทียบกับก่อนชน) = (5/7)·sinθ·t̂ + (2/7)·s·d̂
     * (ส่วนตามแนวสัมผัส + แรงสปินที่ดึงไปตามทิศแทงเดิม เมื่อลูกกลับมากลิ้ง)
     */
    public static float[] cueAfter(float dx, float dy, float nx, float ny, float s) {
        float dot = dx * nx + dy * ny;
        float tx = dx - dot * nx, ty = dy - dot * ny;   // = sinθ·t̂
        float vx = (5f / 7f) * tx + (2f / 7f) * s * dx, vy = (5f / 7f) * ty + (2f / 7f) * s * dy;
        return new float[]{vx, vy};
    }

    /* ======================= ดูช็อตจริงแล้วเรียน ======================= */

    public static final class Shot {
        public long t0, last;
        public float R, cx, cy, dx, dy, gx, gy;
        public boolean hasObj;
        public float ox, oy, nx, ny;
        public int objRgb;
        public float pr = Float.NaN, spinY;
        public boolean spinOk;
        public float l, t, w, h;
        public final List<float[]> before = new ArrayList<>();
        public final List<float[]> cueTrk = new ArrayList<>(), objTrk = new ArrayList<>();
        int still;
        boolean cueMoved, objMoved, objLost, cueLost;
        int objMiss, cueMiss;
    }

    /** ใส่เฟรมใหม่ระหว่างลูกวิ่ง คืน true เมื่อทุกลูกหยุด/หมดเวลา */
    public static boolean feed(Shot s, List<PoolVision.Ball> balls, long now) {
        float R = s.R;
        float dt = Math.max(0.05f, (now - s.last) / 1000f);
        s.last = now;
        float maxStep = R * 6 + 3000f * dt;
        boolean[] used = new boolean[balls.size()];
        float[] cl = s.cueTrk.isEmpty() ? new float[]{s.cx, s.cy} : s.cueTrk.get(s.cueTrk.size() - 1);
        int ci = -1;
        float best = maxStep;
        for (int i = 0; i < balls.size(); i++) {
            PoolVision.Ball b = balls.get(i);
            if (b.whiteFrac < 0.55f) continue;
            float d = (float) Math.hypot(b.x - cl[0], b.y - cl[1]);
            if (d < best) { best = d; ci = i; }
        }
        float moveC = 0, moveO = 0;
        if (ci >= 0) {
            used[ci] = true;
            PoolVision.Ball b = balls.get(ci);
            moveC = best;
            s.cueTrk.add(new float[]{b.x, b.y, now - s.t0});
            if (Math.hypot(b.x - s.cx, b.y - s.cy) > R * 1.5f) s.cueMoved = true;
            s.cueMiss = 0;
        } else if (++s.cueMiss > 6) s.cueLost = true;
        if (s.hasObj) {
            float[] ol = s.objTrk.isEmpty() ? new float[]{s.ox, s.oy} : s.objTrk.get(s.objTrk.size() - 1);
            int oi = -1;
            float bo = maxStep;
            for (int i = 0; i < balls.size(); i++) {
                if (used[i]) continue;
                PoolVision.Ball b = balls.get(i);
                if (PoolVision.cd(b.rgb, s.objRgb) > 110) continue;
                float d = (float) Math.hypot(b.x - ol[0], b.y - ol[1]);
                // ลูกนิ่งลูกอื่นที่อยู่ที่เดิม ไม่ใช่ลูกเป้า
                boolean stationaryOther = false;
                for (float[] q : s.before) {
                    if (Math.hypot(q[0] - s.ox, q[1] - s.oy) < R * 0.5f) continue;
                    if (Math.hypot(q[0] - b.x, q[1] - b.y) < R * 0.4f) { stationaryOther = true; break; }
                }
                if (stationaryOther) continue;
                if (d < bo) { bo = d; oi = i; }
            }
            if (oi >= 0) {
                PoolVision.Ball b = balls.get(oi);
                moveO = bo;
                s.objTrk.add(new float[]{b.x, b.y, now - s.t0});
                if (Math.hypot(b.x - s.ox, b.y - s.oy) > R * 1.5f) s.objMoved = true;
                s.objMiss = 0;
            } else if (++s.objMiss > 6) s.objLost = true;
        }
        boolean movedAny = s.cueMoved || s.objMoved;
        if (movedAny && moveC < R * 0.3f && moveO < R * 0.3f) s.still++;
        else s.still = 0;
        return (movedAny && s.still >= 4) || now - s.t0 > 8000 || (s.cueLost && (!s.hasObj || s.objLost));
    }

    /** สรุปช็อต: ปรับ e / s0 / K ถ้าข้อมูลน่าเชื่อ; คืนข้อความสั้นๆ ว่าเรียนอะไรได้ (หรือ null) */
    public static String finish(Shot s) {
        StringBuilder msg = new StringBuilder();
        float R = s.R;
        float minX = s.l + R, maxX = s.l + s.w - R, minY = s.t + R, maxY = s.t + s.h - R;
        // ---- ราง: ลูกเป้า (หรือลูกขาวถ้าไม่โดนลูก) ชนรางแรกแล้วออกไปทางไหน ----
        List<float[]> trk = s.hasObj ? s.objTrk : s.cueTrk;
        float sx = s.hasObj ? s.ox : s.gx, sy = s.hasObj ? s.oy : s.gy;
        float ix = s.hasObj ? s.nx : s.dx, iy = s.hasObj ? s.ny : s.dy;
        if (!s.hasObj) {
            // วงเล็งอยู่ที่ราง: ทิศเข้า = ทิศแทง, จุดเด้ง = วงเล็ง
            sx = s.gx - ix * 0.01f; sy = s.gy - iy * 0.01f;
        }
        float[] hit = wallHit(sx, sy, ix, iy, minX, maxX, minY, maxY);
        if (hit != null && trk.size() >= 2) {
            float bx = hit[0], by = hit[1];
            boolean vertWall = hit[2] > 0;   // ชนรางซ้าย/ขวา
            // ก่อนเด้ง ต้องอยู่บนแนวที่ทำนายไว้ (ไม่ได้ชนลูกอื่นกลางทาง)
            boolean onLine = true;
            int bi = -1;
            float bd = Float.MAX_VALUE;
            for (int i = 0; i < trk.size(); i++) {
                float[] p = trk.get(i);
                float d = (float) Math.hypot(p[0] - bx, p[1] - by);
                if (d < bd) { bd = d; bi = i; }
            }
            for (int i = 0; i < bi; i++) {
                float[] p = trk.get(i);
                float vx = p[0] - sx, vy = p[1] - sy;
                float perp = Math.abs(vx * iy - vy * ix);
                if (perp > R * 1.2f) { onLine = false; break; }
            }
            // จุดแรกหลังเด้ง: ออกจากแนวขาเข้าแล้ว และห่างจุดเด้งพอ (ใช้ 1-2 เฟรมแรกหลังเด้ง กันนับเด้งที่สอง)
            List<float[]> post = new ArrayList<>();
            for (int i = Math.max(0, bi - 1); i < trk.size(); i++) {
                float[] p = trk.get(i);
                float vx = p[0] - sx, vy = p[1] - sy;
                float perp = Math.abs(vx * iy - vy * ix);
                if (perp < R * 1.2f || Math.hypot(p[0] - bx, p[1] - by) < R * 2.5f) continue;
                post.add(p);
                if (post.size() >= 2) break;
            }
            if (post.size() == 2) {
                // จุดที่สองต้องอยู่แนวเดียวกับจุดแรก (ยังไม่เด้งรางถัดไป)
                float[] p1 = post.get(0), p2 = post.get(1);
                float ax = p1[0] - bx, ay = p1[1] - by, al = (float) Math.hypot(ax, ay);
                float perp2 = Math.abs((p2[0] - bx) * ay - (p2[1] - by) * ax) / al;
                if (perp2 > R * 0.8f || (p2[0] - bx) * ax + (p2[1] - by) * ay < al * al) post.remove(1);
            }
            if (onLine && bd < R * 4 && !post.isEmpty()) {
                float ux = 0, uy = 0;
                for (float[] p : post) {
                    float vx = p[0] - bx, vy = p[1] - by, vl = (float) Math.hypot(vx, vy);
                    ux += vx / vl; uy += vy / vl;
                }
                float ul = (float) Math.hypot(ux, uy);
                ux /= ul; uy /= ul;
                // มุมกับแนวตั้งฉากราง
                float inT = vertWall ? Math.abs(iy) : Math.abs(ix), inN = vertWall ? Math.abs(ix) : Math.abs(iy);
                float outT = vertWall ? Math.abs(uy) : Math.abs(ux), outN = vertWall ? Math.abs(ux) : Math.abs(uy);
                // ทิศหลังเด้งต้องไปทางเดียวกันตามแนวราง และออกจากราง
                boolean sameT = vertWall ? Math.signum(uy) == Math.signum(iy) : Math.signum(ux) == Math.signum(ix);
                boolean away = vertWall ? Math.signum(ux) == -Math.signum(ix) : Math.signum(uy) == -Math.signum(iy);
                double aIn = Math.toDegrees(Math.atan2(inT, inN)), aOut = Math.toDegrees(Math.atan2(outT, outN));
                if (sameT && away && aIn > 12 && aIn < 70 && aOut > 8 && aOut < 82) {
                    float eo = (inT / inN) / (outT / outN);
                    eo = Math.max(0.55f, Math.min(1.15f, eo));
                    e = eN < 5 ? (e * eN + eo) / (eN + 1) : e * 0.8f + eo * 0.2f;
                    eN++;
                    msg.append(String.format(java.util.Locale.US, "ราง %.2f", e));
                }
            }
        }
        // ---- สปิน: ลูกขาวหลังชนลูกเป้าไปทางไหน ----
        if (s.hasObj) {
            float dot = s.dx * s.nx + s.dy * s.ny;
            float sinT = (float) Math.sqrt(Math.max(0, 1 - dot * dot));
            if (dot > 0.25f && sinT > 0.17f) {
                List<float[]> post = new ArrayList<>();
                // หาเฟรมที่ลูกขาวอยู่ใกล้จุดชนที่สุด แล้วเอาเฟรมหลังจากนั้นที่ยังวิ่งเป็นแนวตรง
                int ci = -1;
                float cdm = Float.MAX_VALUE;
                for (int i = 0; i < s.cueTrk.size(); i++) {
                    float[] p = s.cueTrk.get(i);
                    float d = (float) Math.hypot(p[0] - s.gx, p[1] - s.gy);
                    if (d < cdm) { cdm = d; ci = i; }
                }
                if (ci >= 0 && cdm < R * 6) {
                    for (int i = ci; i < s.cueTrk.size(); i++) {
                        float[] p = s.cueTrk.get(i);
                        if (Math.hypot(p[0] - s.gx, p[1] - s.gy) < R * 4) continue;
                        if ((p[0] - s.gx) * s.dx + (p[1] - s.gy) * s.dy < -R * 3 && post.isEmpty() && i == ci) continue;
                        if (!post.isEmpty()) {
                            float[] a0 = post.get(0);
                            float ax = a0[0] - s.gx, ay = a0[1] - s.gy, al = (float) Math.hypot(ax, ay);
                            float perp2 = Math.abs((p[0] - s.gx) * ay - (p[1] - s.gy) * ax) / al;
                            if (perp2 > R * 0.8f || (p[0] - s.gx) * ax + (p[1] - s.gy) * ay < al * al) break;   // เด้งราง/ชนลูกแล้ว
                        }
                        post.add(p);
                        if (post.size() >= 3) break;
                    }
                }
                if (!post.isEmpty()) {
                    float ux, uy;
                    float[] a = post.get(0), b = post.get(post.size() - 1);
                    if (post.size() >= 2 && Math.hypot(b[0] - a[0], b[1] - a[1]) > R * 4) { ux = b[0] - a[0]; uy = b[1] - a[1]; }
                    else { ux = a[0] - s.gx; uy = a[1] - s.gy; }
                    float ul = (float) Math.hypot(ux, uy);
                    ux /= ul; uy /= ul;
                    float tx = s.dx - dot * s.nx, ty = s.dy - dot * s.ny;   // sinθ·t̂
                    float A = 5f / 7f, B = 2f / 7f;
                    float uxt = ux * ty - uy * tx, uxd = ux * s.dy - uy * s.dx;
                    if (Math.abs(uxd) > 0.15f) {
                        float so = -A * uxt / (B * uxd);
                        float vx = A * tx + B * so * s.dx, vy = A * ty + B * so * s.dy;
                        if (vx * ux + vy * uy > 0) {
                            float spy = s.spinOk && Math.abs(s.spinY) >= 0.18f ? s.spinY : 0;
                            float s0o = so - SPIN_GAIN * (-spy);
                            s0o = Math.max(-1.5f, Math.min(1.5f, s0o));
                            s0 = sN < 5 ? (s0 * sN + s0o) / (sN + 1) : s0 * 0.8f + s0o * 0.2f;
                            sN++;
                            if (msg.length() > 0) msg.append(" · ");
                            msg.append(String.format(java.util.Locale.US, "สปิน %.2f", s0));
                        }
                    }
                }
            }
        }
        // ---- แรง: ลูกเป้าวิ่งไกลแค่ไหนเมื่อเทียบกับแรงที่ดึง ----
        if (!Float.isNaN(s.pr) && s.pr > 0.4f) {
            List<float[]> trk2 = s.hasObj ? s.objTrk : s.cueTrk;
            float sx2 = s.hasObj ? s.ox : s.cx, sy2 = s.hasObj ? s.oy : s.cy;
            boolean stopped = !trk2.isEmpty() && (s.hasObj ? !s.objLost : !s.cueLost);
            if (stopped && trk2.size() >= 3) {
                float T = 0, px0 = sx2, py0 = sy2;
                for (float[] p : trk2) { T += (float) Math.hypot(p[0] - px0, p[1] - py0); px0 = p[0]; py0 = p[1]; }
                float dCG = (float) Math.hypot(s.gx - s.cx, s.gy - s.cy);
                float cos2 = 1;
                if (s.hasObj) { float dot = s.dx * s.nx + s.dy * s.ny; cos2 = dot * dot; }
                if (T > R * 3 && cos2 > 0.2f) {
                    // ถอดผลขาดทุนที่รางออก (ทำนายตามเส้นที่วาด)
                    float[] endP = trk2.get(trk2.size() - 1);
                    float[] pred = posAt(T, sx2, sy2, s.hasObj ? s.nx : s.dx, s.hasObj ? s.ny : s.dy, minX, maxX, minY, maxY);
                    if (Math.hypot(pred[0] - endP[0], pred[1] - endP[1]) > R * 2.5f) cos2 = -1;   // ไปชนลูกอื่น/อ่านผิด: ไม่เรียน
                    float B = invertBudget(T, sx2, sy2, s.hasObj ? s.nx : s.dx, s.hasObj ? s.ny : s.dy, minX, maxX, minY, maxY);
                    float Ko = s.hasObj ? (B / cos2 + dCG) / (s.pr * s.pr) : B / (s.pr * s.pr);
                    if (cos2 > 0 && Ko > R && Ko < R * 2000) {
                        K = kN < 5 ? (K * kN + Ko) / (kN + 1) : K * 0.8f + Ko * 0.2f;
                        kN++;
                        if (msg.length() > 0) msg.append(" · ");
                        msg.append("แรง ").append(kN);
                    }
                }
            }
        }
        return msg.length() == 0 ? null : msg.toString();
    }

    /** จุดชนรางแรกจาก (x,y) ทิศ (dx,dy): {x, y, 1=รางซ้าย/ขวา 0=บน/ล่าง} */
    private static float[] wallHit(float x, float y, float dx, float dy, float minX, float maxX, float minY, float maxY) {
        float tx = dx > 1e-6 ? (maxX - x) / dx : dx < -1e-6 ? (minX - x) / dx : Float.MAX_VALUE;
        float ty = dy > 1e-6 ? (maxY - y) / dy : dy < -1e-6 ? (minY - y) / dy : Float.MAX_VALUE;
        float tt = Math.min(tx, ty);
        if (tt == Float.MAX_VALUE || tt < 0) return null;
        return new float[]{x + dx * tt, y + dy * tt, tx < ty ? 1 : 0};
    }

    /** ตำแหน่งหลังวิ่งไปตามเส้น (เด้งรางตาม e) เป็นระยะ T */
    private static float[] posAt(float T, float x, float y, float dx, float dy, float minX, float maxX, float minY, float maxY) {
        float rem = T;
        for (int k = 0; k < 8; k++) {
            float[] hit = wallHit(x, y, dx, dy, minX, maxX, minY, maxY);
            if (hit == null) break;
            float seg = (float) Math.hypot(hit[0] - x, hit[1] - y);
            if (rem <= seg) return new float[]{x + dx * rem, y + dy * rem};
            rem -= seg;
            float[] d = {dx, dy};
            bounce(d, hit[2] > 0);
            dx = d[0]; dy = d[1];
            x = hit[0] + dx * 0.01f; y = hit[1] + dy * 0.01f;
        }
        return new float[]{x, y};
    }

    /** ระยะที่ลูกวิ่งได้จริง T -> งบระยะตั้งต้น (ถอดการเสียความเร็วตอนเด้งรางตาม e) */
    private static float invertBudget(float T, float x, float y, float dx, float dy, float minX, float maxX, float minY, float maxY) {
        float rem = T, B = 0, mult = 1;
        for (int k = 0; k < 6; k++) {
            float[] hit = wallHit(x, y, dx, dy, minX, maxX, minY, maxY);
            if (hit == null) return B + rem / mult;
            float seg = (float) Math.hypot(hit[0] - x, hit[1] - y);
            if (rem <= seg) return B + rem / mult;
            B += seg / mult;
            rem -= seg;
            float[] d = {dx, dy};
            mult *= bounce(d, hit[2] > 0);
            dx = d[0]; dy = d[1];
            x = hit[0] + dx * 0.01f; y = hit[1] + dy * 0.01f;
        }
        return B + rem / mult;
    }

    /** ทิศหลังเด้งรางตาม e: แนวรางคงเดิม, แนวตั้งฉากกลับทิศและคูณ e; คืนตัวคูณงบระยะที่เหลือ */
    public static float bounce(float[] dir, boolean vertWall) {
        float dx = dir[0], dy = dir[1];
        float n2 = vertWall ? dx * dx : dy * dy;
        if (vertWall) dx = -dx * e; else dy = -dy * e;
        float l = (float) Math.hypot(dx, dy);
        dir[0] = dx / l;
        dir[1] = dy / l;
        return (1 - n2) + e * e * n2;
    }
}
