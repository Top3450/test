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

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float cell = bs / 8f;
        if (cell > 0) {
            cv.drawRect(bl, bt, bl + bs, bt + bs, outline);
            if (seen != null) {
                for (int i = 0; i < 64; i++) {
                    if (seen[i] == 0) continue;
                    dot.setColor(seen[i] > 0 ? 0xFF00E5FF : 0xFFFF3B30);
                    float x = bl + (i & 7) * cell + cell * 0.9f, y = bt + (i >> 3) * cell + cell * 0.1f;
                    cv.drawCircle(x, y, cell * 0.06f, dot);
                }
            }
        }
        if (move != null && cell > 0) {
            frame(cv, move.from, cell, green);
            frame(cv, move.to, cell, yellow);
            for (int c : move.cap) corners(cv, c, cell);
        }
        if (banner != null) {
            float w = tp.measureText(banner) + 28f * dp;
            float h = 40f * dp;
            float y = bt - h - 10f * dp;
            if (y < 8f * dp) y = bt + bs + 10f * dp;
            float x = Math.max(8f * dp, (getWidth() - w) / 2f);
            if (y + h > getHeight() - 8f * dp) { // แนวนอน: วางข้างกระดาน
                y = 8f * dp;
                x = bl > w + 16f * dp ? bl - w - 8f * dp : Math.min(getWidth() - w - 8f * dp, bl + bs + 8f * dp);
            }
            cv.drawRoundRect(new RectF(x, y, x + w, y + h), 12f * dp, 12f * dp, bg);
            cv.drawText(banner, x + 14f * dp, y + h * 0.68f, tp);
        }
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
