package th.top.hakhos;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** วาดกรอบไฮไลต์ตาเดินทับเกม (วาดที่ขอบช่องเท่านั้น เพื่อไม่ให้รบกวนการอ่านสีหมาก) */
public class OverlayView extends View {
    private final Paint green = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint yellow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private float bl, bt, bs;
    private Engine.Move move;
    private String banner;
    private int[] seen;
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        green.setStyle(Paint.Style.STROKE);
        green.setColor(0xFFFF3DF0); // ชมพู: ไม่ชนกับกรอบเขียวของเกม
        green.setStrokeWidth(2.5f * dp);
        yellow.setStyle(Paint.Style.STROKE);
        yellow.setColor(0xFFFFD21F);
        yellow.setStrokeWidth(2.5f * dp);
        red.setStyle(Paint.Style.STROKE);
        red.setColor(0xFFFF4D3D);
        red.setStrokeWidth(3.5f * dp);
        bg.setColor(0xDD1B1410);
        tp.setColor(0xFFFFFFFF);
        tp.setTextSize(17f * dp);
        tp.setFakeBoldText(true);
        outline.setStyle(Paint.Style.STROKE);
        outline.setColor(0x9900E5FF);
        outline.setStrokeWidth(2f * dp);
    }

    /** ผลที่อ่านได้จากจอ: วาดจุดเล็กที่มุมช่อง (นอกบริเวณที่ใช้อ่านสี) */
    public void setSeen(int[] b) {
        seen = b;
        postInvalidate();
    }

    /* ---------- สนุกเกอร์ ---------- */
    private float tl, tt, tw, th;
    private PoolVision.Shot shot;
    private PoolVision.Ball cueBall;
    private boolean poolMode;

    public void setPool(float l, float t, float w, float h, PoolVision.Shot s, PoolVision.Ball cue, String text) {
        poolMode = true;
        trace = null;
        tl = l; tt = t; tw = w; th = h;
        shot = s;
        cueBall = cue;
        banner = text;
        move = null;
        seen = null;
        postInvalidate();
    }

    /* ---------- โป๊กเกอร์ ---------- */
    private boolean pokerMode;
    private float[][] pkBox;          // x, y, w, h, 1 = ไพ่ในมือ
    private String[] pkLab;
    private float[] pkFrame;          // กรอบค้นหา (null = ทั้งจอ)
    /** โป๊กเกอร์: ห้ามวางป้ายทับกลางโต๊ะ (ที่ไพ่กลางจะออก) และที่ไพ่ในมือ แม้ตอนนั้นยังไม่มีไพ่ */
    public boolean holdem;
    private final Paint pkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private java.util.List<int[]> pkAreas;

    public void setPoker(float[] frame, float[][] boxes, String[] labels, String text, java.util.List<int[]> areas) {
        pkAreas = areas;
        pokerMode = true;
        poolMode = false;
        pkFrame = frame;
        pkBox = boxes;
        pkLab = labels;
        banner = text;
        move = null;
        seen = null;
        postInvalidate();
    }

    public void clearPoker() {
        pokerMode = false;
        pkBox = null;
        postInvalidate();
    }

    private void drawPoker(Canvas cv) {
        if (pkFrame != null) cv.drawRect(pkFrame[0], pkFrame[1], pkFrame[0] + pkFrame[2], pkFrame[1] + pkFrame[3], outline);
        if (pkAreas != null) {
            // พื้นขาวที่แอพคิดว่าเป็นหน้าไพ่: เส้นเหลืองบาง ไว้ดูว่าแอพเห็นไพ่ไหม
            pkPaint.setStyle(Paint.Style.STROKE);
            pkPaint.setStrokeWidth(1.2f * dp);
            pkPaint.setColor(0xCCFFD21F);
            for (int[] a : pkAreas) cv.drawRect(a[0], a[1], a[0] + a[2], a[1] + a[3], pkPaint);
        }
        if (pkBox == null) return;
        pkPaint.setStyle(Paint.Style.STROKE);
        pkPaint.setStrokeWidth(2.5f * dp);
        for (int i = 0; i < pkBox.length; i++) {
            float[] b = pkBox[i];
            int col = b[4] > 0 ? 0xFFFF3DF0 : 0xFF00E5FF;
            float pad = Math.max(3f * dp, b[3] * 0.18f);   // ห่างจากตัวอักษรพอ ไม่ให้ภาพที่จับรอบหน้าเห็นเส้นติดตัวเลข
            pkPaint.setColor(col);
            cv.drawRoundRect(new RectF(b[0] - pad, b[1] - pad, b[0] + b[2] + pad, b[1] + b[3] + pad), 4f * dp, 4f * dp, pkPaint);
            // ป้ายชื่อไพ่: วางใต้มุมไพ่ (บนตัวไพ่ใบเดียวกัน) ไม่ทับมุมไพ่แถวอื่น
            String t = pkLab[i];
            float ts = Math.max(9f * dp, Math.min(13f * dp, b[3] * 0.45f));
            tp.setTextSize(ts);
            float tw = tp.measureText(t) + 6f * dp, x = b[0] - pad, y = b[1] + b[3] + pad + 2f * dp;
            cv.drawRoundRect(new RectF(x, y, x + tw, y + ts + 5f * dp), 4f * dp, 4f * dp, bg);
            tp.setColor(col);
            cv.drawText(t, x + 3f * dp, y + ts, tp);
        }
        tp.setColor(0xFFFFFFFF);
    }

    public void clearPool() {
        poolMode = false;
        shot = null;
        postInvalidate();
    }

    private PoolVision.Trace trace;

    private java.util.List<PoolVision.Ball> poolSeen;

    /** ลูกที่แอพอ่านได้ (วาดจุดเล็กเยื้องออกนอกลูก ไว้ดูว่าแอพเห็นลูกตรงไหน) */
    public void setPoolSeen(java.util.List<PoolVision.Ball> balls) {
        poolSeen = balls;
    }

    public void setTrace(float l, float t, float w, float h, PoolVision.Trace tr, PoolVision.Ball cue, String text) {
        poolMode = true;
        tl = l; tt = t; tw = w; th = h;
        trace = tr;
        shot = null;
        cueBall = cue;
        banner = text;
        move = null;
        seen = null;
        postInvalidate();
    }

    /** วาดเส้นทาง โดยเว้นช่วงแรกในรัศมีลูก (ห้ามทับตัวลูก ไม่งั้นแอพจะอ่านลูกตัวเองไม่ออกในเฟรมถัดไป) */
    private void poly(Canvas cv, java.util.List<float[]> pts, int color, float skip) {
        if (pts == null || pts.size() < 2) return;
        line.setColor(color);
        line.setStrokeWidth(2.5f * dp);
        line.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 1; i < pts.size(); i++) {
            float ax = pts.get(i - 1)[0], ay = pts.get(i - 1)[1], bx = pts.get(i)[0], by = pts.get(i)[1];
            if (i == 1) {
                float len = (float) Math.hypot(bx - ax, by - ay);
                if (len <= skip) continue;
                ax += (bx - ax) * skip / len;
                ay += (by - ay) * skip / len;
            }
            cv.drawLine(ax, ay, bx, by, line);
        }
    }

    private void drawPool(Canvas cv) {
        java.util.List<PoolVision.Ball> ps = poolSeen;
        if (ps != null) {
            Paint dp2 = new Paint(Paint.ANTI_ALIAS_FLAG);
            for (PoolVision.Ball b : ps) {
                float off = b.d * 0.62f;
                dp2.setColor(b.cue ? 0xFFFF00FF : 0xFF80FF00);
                cv.drawCircle(b.x + off * 0.7f, b.y - off * 0.7f, 3f * dp, dp2);   // จุดมุมขวาบนของลูก (นอกตัวลูก)
            }
        }
        if (trace != null && cueBall != null) {
            // ไม่ทับเส้นของเกม: เส้นลูกขาว→วงเล็ง และเส้นสั้นๆ ที่เกมวาดต่อจากจุดชน เกมวาดอยู่แล้ว เราต่อจากปลายเส้นนั้น
            float R = cueBall.d / 2f;
            java.util.List<float[]> cp = trace.cuePath;
            if (cp.size() > 2) poly(cv, cp.subList(1, cp.size()), 0xFF80FF00, trace.hit != null ? R * 2.6f : R * 1.4f);
            poly(cv, trace.objPath, 0xFFFF00FF, R * 2.6f);
            // ลูกที่ถูกชนต่อ: เส้นชมพูเส้นบาง เริ่มนอกตัวลูก
            for (int ci = 0; ci < trace.chain.size(); ci++) {
                line.setPathEffect(new android.graphics.DashPathEffect(new float[]{10f * dp, 6f * dp}, 0));
                poly(cv, trace.chain.get(ci), 0xFFFF00FF, R * 1.3f);
                line.setPathEffect(null);
                if (trace.chainPockets.get(ci) >= 0) {
                    java.util.List<float[]> cp2 = trace.chain.get(ci);
                    float[] q = cp2.get(cp2.size() - 1);
                    Paint rg = new Paint(Paint.ANTI_ALIAS_FLAG);
                    rg.setStyle(Paint.Style.STROKE);
                    rg.setStrokeWidth(3f * dp);
                    rg.setColor(0xFFFF00FF);
                    cv.drawCircle(q[0], q[1], R * 1.8f, rg);
                }
            }
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            // ลูกหยุดตรงไหน (เมื่อรู้แรงแล้ว): วงบางๆ ขนาดลูก
            ring.setStrokeWidth(2.5f * dp);
            if (trace.cueStop && cp.size() > 2) {
                float[] q = cp.get(cp.size() - 1);
                ring.setColor(0xFF80FF00);
                cv.drawCircle(q[0], q[1], R, ring);
            }
            if (trace.objStop && trace.objPath.size() > 1) {
                float[] q = trace.objPath.get(trace.objPath.size() - 1);
                ring.setColor(0xFFFF00FF);
                cv.drawCircle(q[0], q[1], R, ring);
            }
            if (trace.objPocket >= 0 && !trace.objPath.isEmpty()) {
                float[] q = trace.objPath.get(trace.objPath.size() - 1);
                ring.setColor(0xFF80FF00);
                ring.setStrokeWidth(4f * dp);
                cv.drawCircle(q[0], q[1], cueBall.d * 0.9f, ring);
            }
            if (trace.cuePocket >= 0 && !trace.cuePath.isEmpty()) {
                float[] q = trace.cuePath.get(trace.cuePath.size() - 1);
                ring.setColor(0xFFFF00FF);
                ring.setStrokeWidth(4f * dp);
                cv.drawCircle(q[0], q[1], cueBall.d * 0.9f, ring);
            }
            return;
        }
        // กรอบโต๊ะ: วาดเป็นมุม 4 มุมเท่านั้น (ไม่ลากเส้นทับขอบยางทั้งเส้น จะได้ไม่รบกวนการหาขอบโต๊ะรอบถัดไป)
        outline.setColor(0x9900E5FF);
        float cl = Math.min(tw, th) * 0.06f;
        cv.drawLine(tl, tt, tl + cl, tt, outline); cv.drawLine(tl, tt, tl, tt + cl, outline);
        cv.drawLine(tl + tw, tt, tl + tw - cl, tt, outline); cv.drawLine(tl + tw, tt, tl + tw, tt + cl, outline);
        cv.drawLine(tl, tt + th, tl + cl, tt + th, outline); cv.drawLine(tl, tt + th, tl, tt + th - cl, outline);
        cv.drawLine(tl + tw, tt + th, tl + tw - cl, tt + th, outline); cv.drawLine(tl + tw, tt + th, tl + tw, tt + th - cl, outline);
        if (shot == null || cueBall == null) return;
        float r = cueBall.d / 2f;
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeWidth(2.5f * dp);
        line.setColor(0xEEFFFFFF);                          // ลูกขาว -> ลูกเงา
        cv.drawLine(cueBall.x, cueBall.y, shot.gx, shot.gy, line);
        line.setColor(0xEEFFD21F);                          // ลูกเป้า -> หลุม
        cv.drawLine(shot.target.x, shot.target.y, shot.px, shot.py, line);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2f * dp);
        ring.setColor(0xEEFFFFFF);
        cv.drawCircle(shot.gx, shot.gy, r, ring);           // ลูกเงา: ให้ลูกขาวไปอยู่ตรงนี้ตอนชน
        ring.setColor(0xFFFF3DF0);
        cv.drawCircle(shot.target.x, shot.target.y, r * 1.35f, ring);
        ring.setColor(0xFFFFD21F);
        ring.setStrokeWidth(3f * dp);
        cv.drawCircle(shot.px, shot.py, r * 1.6f, ring);
    }

    public void setBoard(float l, float t, float s) {
        bl = l;
        bt = t;
        bs = s;
        postInvalidate();
    }

    public void show(Engine.Move m, String text) {
        move = m;
        banner = text;
        postInvalidate();
    }

    private final int[] loc = new int[2];

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        // พิกัดทั้งหมดเป็นพิกัดจอจริง (จากภาพที่จับ) แต่หน้าต่างลอยอาจไม่ได้เริ่มที่มุมจอ
        // (รอยบาก/แถบสถานะ/หมุนจอกลับด้าน) จึงเลื่อนการวาดตามตำแหน่งจริงของหน้าต่าง
        getLocationOnScreen(loc);
        cv.translate(-loc[0], -loc[1]);
        if (poolMode) {
            drawPool(cv);
            drawBanner(cv);
            return;
        }
        if (pokerMode) {
            drawPoker(cv);
            drawBanner(cv);
            return;
        }
        float cell = bs / 8f;
        if (cell > 0) {
            cv.drawRect(bl, bt, bl + bs, bt + bs, outline);
            if (seen != null) {
                for (int i = 0; i < 64; i++) {
                    if (seen[i] == 0) continue;
                    dot.setColor(seen[i] > 0 ? 0xFF00E5FF : 0xFFFF3B30);
                    float x = bl + (i & 7) * cell + cell * 0.9f, y = bt + (i >> 3) * cell + cell * 0.1f;
                    cv.drawCircle(x, y, cell * 0.06f, dot);
                    if (Math.abs(seen[i]) == 2) {   // แอพคิดว่าตัวนี้เป็นฮอส: วงแหวนรอบจุด
                        dot.setStyle(Paint.Style.STROKE);
                        dot.setStrokeWidth(cell * 0.025f);
                        cv.drawCircle(x, y, cell * 0.11f, dot);
                        dot.setStyle(Paint.Style.FILL);
                    }
                }
            }
        }
        if (move != null && cell > 0) {
            frame(cv, move.from, cell, green);
            for (int c : move.cap) corners(cv, c, cell);
            // เส้นทางกินทีละขั้น: ลงช่องถัดจากตัวที่โดนกิน 1 ช่อง แล้วกินต่อ
            int p = move.from;
            for (int k = 0; k < move.cap.length; k++) {
                int c = move.cap[k];
                int dr = Integer.signum((c >> 3) - (p >> 3)), dc = Integer.signum((c & 7) - (p & 7));
                int land = ((c >> 3) + dr) * 8 + (c & 7) + dc;
                if (k < move.cap.length - 1) {
                    frame(cv, land, cell, yellow);
                    step(cv, land, cell, k + 1);
                }
                arrow(cv, p, land, cell);
                p = land;
            }
            if (move.cap.length == 0) arrow(cv, move.from, move.to, cell);
            frame(cv, move.to, cell, yellow);
            if (move.cap.length > 1) step(cv, move.to, cell, move.cap.length);
        }
        drawBanner(cv);
    }

    /**
     * แถบข้อความ: ห้ามทับกระดาน/โต๊ะเด็ดขาด (ภาพที่จับจากจอมีแถบนี้ด้วย ถ้าทับ แอพจะอ่านกระดานพลาดเอง)
     * ลองวางเหนือ > ใต้ > ข้างที่กว้างกว่า ถ้าที่ไม่พอ ย่อตัวอักษร/แบ่งเป็น 2 บรรทัด
     */
    /** แถบข้อความไพ่: ตัดเป็นหลายบรรทัด แล้ววางในที่ที่ทับไพ่น้อยที่สุด */
    private void drawPokerBanner(Canvas cv) {
        float W = getWidth() + loc[0], H = getHeight() + loc[1], x0 = loc[0], y0 = loc[1];
        float m = 8f * dp, maxW = holdem ? Math.min((W - x0) * 0.42f, 380f * dp) : Math.min((W - x0) * 0.5f, 460f * dp);
        tp.setTextSize((holdem ? 14f : 15f) * dp);
        java.util.List<String> lines = new java.util.ArrayList<>();
        String cur = "";
        for (String part : banner.split(" · ")) {
            String t = cur.isEmpty() ? part : cur + " · " + part;
            if (!cur.isEmpty() && tp.measureText(t) + 24f * dp > maxW) { lines.add(cur); cur = part; }
            else cur = t;
        }
        if (!cur.isEmpty()) lines.add(cur);
        float lw = 0;
        for (String ln : lines) lw = Math.max(lw, tp.measureText(ln));
        float w = Math.min(lw + 24f * dp, W - x0 - 2 * m), lh = tp.getTextSize() * 1.35f, h = lh * lines.size() + 12f * dp;
        float[] xs = {W - w - m, x0 + m, (x0 + W - w) / 2f}, ys = {y0 + m, (y0 + H - h) / 2f, H - h - m};
        float bx = xs[0], by = ys[0], best = Float.MAX_VALUE;
        // โซนห้ามทับ (โป๊กเกอร์): กลางโต๊ะ = ไพ่กลาง, ล่างกลาง = ไพ่ในมือ (ป้ายที่ทับไพ่ทำให้แอพอ่านไพ่ใบนั้นไม่ได้)
        float fl = pkFrame != null ? pkFrame[0] : x0, ft = pkFrame != null ? pkFrame[1] : y0;
        float fw = pkFrame != null ? pkFrame[2] : W - x0, fh = pkFrame != null ? pkFrame[3] : H - y0;
        float[][] zones = holdem ? new float[][]{
                {fl + 0.2f * fw, ft + 0.28f * fh, fl + 0.8f * fw, ft + 0.68f * fh, 6},
                {fl + 0.38f * fw, ft + 0.6f * fh, fl + 0.78f * fw, ft + fh, 3}} : new float[0][];
        for (float yy : ys)
            for (float xx : xs) {
                float ov = 0;
                for (float[] z : zones) {
                    float iw = Math.min(z[2], xx + w) - Math.max(z[0], xx), ih = Math.min(z[3], yy + h) - Math.max(z[1], yy);
                    if (iw > 0 && ih > 0) ov += iw * ih * z[4];
                }
                if (pkBox != null) for (float[] b : pkBox) {
                    // ตัวไพ่ทั้งใบกว้าง/สูงกว่ามุมไพ่: กันพื้นที่ไว้ทั้งใบ
                    float l = b[0] - 4f * dp, t = b[1] - 4f * dp, r = b[0] + b[2] * 2.6f, btm = b[1] + b[3] * 2.4f;
                    float iw = Math.min(r, xx + w) - Math.max(l, xx), ih = Math.min(btm, yy + h) - Math.max(t, yy);
                    if (iw > 0 && ih > 0) ov += iw * ih;
                }
                if (ov < best - 1) { best = ov; bx = xx; by = yy; }
            }
        cv.drawRoundRect(new RectF(bx, by, bx + w, by + h), 12f * dp, 12f * dp, bg);
        float ty = by + 6f * dp + lh * 0.8f;
        for (String ln : lines) { cv.drawText(ln, bx + 12f * dp, ty, tp); ty += lh; }
    }

    private void drawBanner(Canvas cv) {
        if (banner == null) return;
        if (pokerMode) { drawPokerBanner(cv); return; }
        float W = getWidth() + loc[0], H = getHeight() + loc[1];   // พิกัดจอจริง (วาดหลัง translate แล้ว)
        float x0 = loc[0], y0 = loc[1];
        float rl, rt, rr, rb;
        if (poolMode) {   // โต๊ะ: กันขอบรางกับหลุมด้วย
            float pad = Math.min(tw, th) * 0.12f;
            rl = tl - pad; rt = tt - pad; rr = tl + tw + pad; rb = tt + th + pad;
        } else if (pokerMode) {   // ไม่ทับไพ่ที่เห็น (ไม่มีไพ่ = ไว้บนสุด)
            rl = Float.MAX_VALUE; rt = Float.MAX_VALUE; rr = -Float.MAX_VALUE; rb = -Float.MAX_VALUE;
            if (pkBox != null) for (float[] b : pkBox) {
                rl = Math.min(rl, b[0]); rt = Math.min(rt, b[1] - 24f * dp); rr = Math.max(rr, b[0] + b[2]); rb = Math.max(rb, b[1] + b[3]);
            }
            if (pkBox == null || pkBox.length == 0) { rl = x0; rr = W; rt = y0; rb = y0; }
        } else {
            rl = bl; rt = bt; rr = bl + bs; rb = bt + bs;
        }
        float m = 8f * dp, h1 = 40f * dp;
        tp.setTextSize(17f * dp);
        String[] lines = {banner};
        float avail, x, y;
        int where;   // 0 บน 1 ล่าง 2 ซ้าย 3 ขวา
        if (rt - y0 >= h1 + 2 * m) where = 0;
        else if (H - rb >= h1 + 2 * m) where = 1;
        else where = (rl - x0) >= (W - rr) ? 2 : 3;
        avail = where <= 1 ? (W - x0) - 2 * m : (where == 2 ? rl - x0 : W - rr) - 2 * m;
        avail = Math.max(avail, 60f * dp);
        float need = tp.measureText(banner) + 28f * dp;
        if (need > avail) {
            float size = 17f * dp * avail / need;
            if (size < 11f * dp) {
                // แบ่ง 2 บรรทัดที่ " · " ใกล้กลางที่สุด
                int mid = banner.length() / 2, cut = -1;
                for (int i = 0; i < banner.length() - 2; i++) {
                    if (banner.startsWith(" · ", i) && (cut < 0 || Math.abs(i - mid) < Math.abs(cut - mid))) cut = i;
                }
                if (cut < 0) cut = banner.lastIndexOf(' ', mid) > 0 ? banner.lastIndexOf(' ', mid) : mid;
                lines = new String[]{banner.substring(0, cut).trim(), banner.substring(cut).replaceFirst("^ · ", "").trim()};
                float lw = Math.max(tp.measureText(lines[0]), tp.measureText(lines[1])) + 28f * dp;
                size = lw > avail ? 17f * dp * avail / lw : 17f * dp;
            }
            tp.setTextSize(Math.max(9f * dp, size));
        }
        float lw = 0;
        for (String ln : lines) lw = Math.max(lw, tp.measureText(ln));
        float w = lw + 28f * dp, lh = tp.getTextSize() * 1.35f, h = Math.max(h1 * (tp.getTextSize() / (17f * dp)), lh * lines.length + 12f * dp);
        if (where == 0) { y = rt - h - m; x = Math.max(x0 + m, Math.min(W - w - m, (rl + rr - w) / 2f)); }
        else if (where == 1) { y = rb + m; x = Math.max(x0 + m, Math.min(W - w - m, (rl + rr - w) / 2f)); }
        else if (where == 2) { y = y0 + m; x = Math.max(x0 + m, rl - w - m); }
        else { y = y0 + m; x = Math.min(W - w - m, rr + m); }
        cv.drawRoundRect(new RectF(x, y, x + w, y + h), 12f * dp, 12f * dp, bg);
        float ty = y + (h - lh * lines.length) / 2f + lh * 0.78f;
        for (String ln : lines) { cv.drawText(ln, x + 14f * dp, ty, tp); ty += lh; }
    }

    private RectF cellRect(int idx, float cell) {
        int r = idx >> 3, c = idx & 7;
        float inset = green.getStrokeWidth() / 2f;
        return new RectF(bl + c * cell + inset, bt + r * cell + inset,
                bl + (c + 1) * cell - inset, bt + (r + 1) * cell - inset);
    }

    private void frame(Canvas cv, int idx, float cell, Paint p) {
        cv.drawRect(cellRect(idx, cell), p);
    }

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void arrow(Canvas cv, int a, int b, float cell) {
        line.setColor(0xCCFFD21F);
        line.setStrokeWidth(3f * dp);
        line.setStrokeCap(Paint.Cap.ROUND);
        float ax = bl + ((a & 7) + 0.5f) * cell, ay = bt + ((a >> 3) + 0.5f) * cell;
        float bx = bl + ((b & 7) + 0.5f) * cell, by = bt + ((b >> 3) + 0.5f) * cell;
        // ลากเส้นแค่ช่วงกลาง ไม่ทับกลางช่องที่ใช้อ่านหมาก
        float dx = bx - ax, dy = by - ay, len = (float) Math.hypot(dx, dy);
        if (len < 1) return;
        float off = cell * 0.42f;
        float sx = ax + dx / len * off, sy = ay + dy / len * off, ex = bx - dx / len * off, ey = by - dy / len * off;
        if ((ex - sx) * dx + (ey - sy) * dy <= 0) return;
        cv.drawLine(sx, sy, ex, ey, line);
    }

    private void step(Canvas cv, int idx, float cell, int n) {
        num.setColor(0xFFFFD21F);
        num.setTextSize(cell * 0.22f);
        num.setFakeBoldText(true);
        cv.drawText(String.valueOf(n), bl + (idx & 7) * cell + cell * 0.06f, bt + ((idx >> 3) + 1) * cell - cell * 0.06f, num);
    }

    private void corners(Canvas cv, int idx, float cell) {
        RectF r = cellRect(idx, cell);
        float L = 12f * dp;
        cv.drawLine(r.left, r.top, r.left + L, r.top, red);
        cv.drawLine(r.left, r.top, r.left, r.top + L, red);
        cv.drawLine(r.right, r.top, r.right - L, r.top, red);
        cv.drawLine(r.right, r.top, r.right, r.top + L, red);
        cv.drawLine(r.left, r.bottom, r.left + L, r.bottom, red);
        cv.drawLine(r.left, r.bottom, r.left, r.bottom - L, red);
        cv.drawLine(r.right, r.bottom, r.right - L, r.bottom, red);
        cv.drawLine(r.right, r.bottom, r.right, r.bottom - L, red);
    }
}
