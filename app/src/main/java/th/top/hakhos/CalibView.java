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
        void onDone(float left, float top, float size);
    }

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private final Done done;
    private float l, t, s;
    private int mode = 0; // 0 ไม่มี, 1 ย้าย, 2 ปรับขนาด, 3 กดตกลง
    private float lx, ly;
    private final RectF ok = new RectF();

    public CalibView(Context c, float l, float t, float s, Done done) {
        super(c);
        this.l = l;
        this.t = t;
        this.s = s;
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
        cv.drawRect(l, t, l + s, t + s, line);
        float c = s / 8f;
        for (int i = 1; i < 8; i++) {
            cv.drawLine(l + i * c, t, l + i * c, t + s, grid);
            cv.drawLine(l, t + i * c, l + s, t + i * c, grid);
        }
        fill.setColor(0xFF00E5FF);
        cv.drawCircle(l + s, t + s, 22f * dp, fill);
        float w = getWidth();
        fill.setColor(0xDD1B1410);
        cv.drawRoundRect(new RectF(12f * dp, 40f * dp, w - 12f * dp, 112f * dp), 12f * dp, 12f * dp, fill);
        cv.drawText("ลากกรอบให้ทับกระดาน 8x8 พอดี", w / 2f, 68f * dp, tp);
        cv.drawText("ลากจุดฟ้ามุมขวาล่างเพื่อปรับขนาด", w / 2f, 94f * dp, tp);
        ok.set(w / 2f - 90f * dp, getHeight() - 130f * dp, w / 2f + 90f * dp, getHeight() - 70f * dp);
        fill.setColor(0xFF2BD66B);
        cv.drawRoundRect(ok, 14f * dp, 14f * dp, fill);
        tp.setColor(0xFF06210F);
        cv.drawText("ตกลง", w / 2f, ok.centerY() + 6f * dp, tp);
        tp.setColor(0xFFFFFFFF);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lx = x;
                ly = y;
                if (ok.contains(x, y)) mode = 3;
                else if (Math.hypot(x - (l + s), y - (t + s)) < 44f * dp) mode = 2;
                else if (x >= l && x <= l + s && y >= t && y <= t + s) mode = 1;
                else mode = 0;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == 1) {
                    l += x - lx;
                    t += y - ly;
                } else if (mode == 2) {
                    s = Math.max(120f * dp, Math.max(x - l, y - t));
                }
                lx = x;
                ly = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (mode == 3 && ok.contains(x, y)) done.onDone(l, t, s);
                mode = 0;
                return true;
            default:
                return true;
        }
    }
}
