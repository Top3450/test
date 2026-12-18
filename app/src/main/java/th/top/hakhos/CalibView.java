package th.top.hakhos;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** หน้าจอตั้งกรอบกระดาน: ลากกรอบให้ทับกระดาน แล้วกด ตกลง */
public class CalibView extends View {
    public interface Done {
        void onDone(float left, float top, float width, float height);
    }

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Done done;
    private float l, t, w, h;
    private final boolean rect;   // true = สี่เหลี่ยมผืนผ้า (โต๊ะสนุกเกอร์), false = จัตุรัส (กระดาน)
    private int mode = 0; // 0 ไม่มี, 1 ย้าย, 2 ปรับขนาด, 3 กดตกลง
    private float lx, ly;
    private final RectF ok = new RectF();
    /** ข้อความบอกวิธีลากกรอบ (null = ใช้ของกระดาน/โต๊ะ) */
    public String hint;

    public CalibView(Context c, float l, float t, float s, Done done) {
        this(c, l, t, s, s, false, done);
    }

    public CalibView(Context c, float l, float t, float w, float h, boolean rect, Done done) {
        super(c);
        this.l = l;
        this.t = t;
        this.w = w;
        this.h = h;
        this.rect = rect;
        this.done = done;
        dp = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setColor(0xFF00E5FF);
        line.setStrokeWidth(3f * dp);
        grid.setStyle(Paint.Style.STROKE);
        grid.setColor(0xAA00E5FF);
        grid.setStrokeWidth(1f * dp);
        tp.setColor(0xFFFFFFFF);
        tp.setTextSize(16f * dp);
        tp.setFakeBoldText(true);
        tp.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onDraw(Canvas cv) {
        cv.drawColor(0x33000000);
        // กรอบเก็บเป็นพิกัดจอจริง (ตรงกับภาพที่จับ) — หน้าต่างอาจไม่ได้เริ่มที่มุมจอ จึงเลื่อนตอนวาด
        getLocationOnScreen(loc);
        cv.save();
        cv.translate(-loc[0], -loc[1]);
        cv.drawRect(l, t, l + w, t + h, line);
        if (!rect) {
            float c = w / 8f;
            for (int i = 1; i < 8; i++) {
                cv.drawLine(l + i * c, t, l + i * c, t + h, grid);
                cv.drawLine(l, t + i * c, l + w, t + i * c, grid);
            }
        } else if (hint == null) {
            // จุดหลุม 6 จุด ช่วยเล็งกรอบให้ตรงขอบผ้า
            boolean horiz = w >= h;
            float[][] P = horiz ? new float[][]{{l, t}, {l + w / 2, t}, {l + w, t}, {l, t + h}, {l + w / 2, t + h}, {l + w, t + h}}
                    : new float[][]{{l, t}, {l, t + h / 2}, {l, t + h}, {l + w, t}, {l + w, t + h / 2}, {l + w, t + h}};
            for (float[] q : P) cv.drawCircle(q[0], q[1], 10f * dp, grid);
        }
        fill.setColor(0xFF00E5FF);
        cv.drawCircle(l + w, t + h, 22f * dp, fill);
        cv.restore();
        float W = getWidth();
        fill.setColor(0xDD1B1410);
        cv.drawRoundRect(new RectF(12f * dp, 40f * dp, W - 12f * dp, 112f * dp), 12f * dp, 12f * dp, fill);
        cv.drawText(hint != null ? hint : rect ? "ลากกรอบให้ทับพื้นผ้าโต๊ะพอดี (ขอบในของราง)" : "ลากกรอบให้ทับกระดาน 8x8 พอดี", W / 2f, 68f * dp, tp);
        cv.drawText("ลากจุดฟ้ามุมขวาล่างเพื่อปรับขนาด", W / 2f, 94f * dp, tp);
        ok.set(W / 2f - 90f * dp, getHeight() - 130f * dp, W / 2f + 90f * dp, getHeight() - 70f * dp);
        fill.setColor(0xFF2BD66B);
        cv.drawRoundRect(ok, 14f * dp, 14f * dp, fill);
        tp.setColor(0xFF06210F);
        cv.drawText("ตกลง", W / 2f, ok.centerY() + 6f * dp, tp);
        tp.setColor(0xFFFFFFFF);
    }

    private final int[] loc = new int[2];

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float wx = e.getX(), wy = e.getY();          // พิกัดในหน้าต่าง (ปุ่มตกลง)
        getLocationOnScreen(loc);
        float x = wx + loc[0], y = wy + loc[1];      // พิกัดจอจริง (กรอบ)
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lx = x;
                ly = y;
                if (ok.contains(wx, wy)) mode = 3;
                else if (Math.hypot(x - (l + w), y - (t + h)) < 44f * dp) mode = 2;
                else if (x >= l && x <= l + w && y >= t && y <= t + h) mode = 1;
                else mode = 0;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == 1) {
                    l += x - lx;
                    t += y - ly;
                } else if (mode == 2) {
                    if (rect) {
                        w = Math.max(120f * dp, x - l);
                        h = Math.max(60f * dp, y - t);
                    } else {
                        w = h = Math.max(120f * dp, Math.max(x - l, y - t));
                    }
                }
                lx = x;
                ly = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (mode == 3 && ok.contains(wx, wy)) done.onDone(l, t, w, h);
                mode = 0;
                return true;
            default:
                return true;
        }
    }
}
