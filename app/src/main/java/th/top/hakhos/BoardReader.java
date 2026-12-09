package th.top.hakhos;

import java.util.ArrayList;
import java.util.List;

/** อ่านกระดานจากภาพหน้าจอ (ฟังก์ชันล้วน ไม่พึ่ง Android) */
public final class BoardReader {
    public interface Pixels {
        /** คืนค่าสี 0xRRGGBB ที่พิกเซล (x, y) */
        int rgb(int x, int y);
    }

    private BoardReader() {
    }

    /**
     * @param left,top,size กรอบกระดานสี่เหลี่ยมจัตุรัสเป็นพิกเซล
     * @return int[64] (1 หมากเรา, 2 ฮอสเรา, -1 หมากเขา, -2 ฮอสเขา) หรือ null ถ้าไม่ใช่หน้ากระดาน
     */
    public static int[] read(Pixels px, float left, float top, float size) {
        float s = size / 8f;
        int[] b = new int[64];
        int mine = 0, opp = 0, empty = 0, woodEmpty = 0;
        int step = Math.max(1, Math.round(s / 22f));
        float half = s * 0.35f;
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                if (((r + c) & 1) == 0) continue;
                float cx = left + (c + 0.5f) * s, cy = top + (r + 0.5f) * s;
                int n = 0, o = 0, g = 0, gold = 0;
                long sr = 0, sg = 0, sb = 0;
                for (float y = cy - half; y <= cy + half; y += step) {
                    for (float x = cx - half; x <= cx + half; x += step) {
                        int p = px.rgb(Math.round(x), Math.round(y));
                        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
                        int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
                        float v = mx / 255f;
                        float sat = mx == 0 ? 0 : (mx - mn) / (float) mx;
                        float h = 0;
                        if (mx != mn) {
                            float d = mx - mn;
                            if (mx == R) h = ((G - B) / d) % 6f;
                            else if (mx == G) h = (B - R) / d + 2f;
                            else h = (R - G) / d + 4f;
                            h *= 60f;
                            if (h < 0) h += 360f;
                        }
                        n++;
                        sr += R;
                        sg += G;
                        sb += B;
                        if (sat > 0.72f && v > 0.8f && h >= 8 && h <= 45) o++;
                        if (sat < 0.22f && v > 0.5f) g++;
                        if (sat > 0.5f && v > 0.7f && h > 46 && h <= 70) gold++;
                    }
                }
                if (n == 0) return null;
                float of = o / (float) n, gf = g / (float) n, goldf = gold / (float) n;
                int i = r * 8 + c;
                if (of >= 0.05f) {
                    b[i] = goldf >= 0.08f ? -2 : -1;
                    opp++;
                } else if (gf >= 0.30f) {
                    b[i] = goldf >= 0.08f ? 2 : 1;
                    mine++;
                } else {
                    empty++;
                    long mr = sr / n, mg = sg / n, mb = sb / n;
                    if (Math.abs(mr - 175) + Math.abs(mg - 113) + Math.abs(mb - 74) < 110) woodEmpty++;
                }
            }
        }
        if (mine + opp == 0 || mine > 12 || opp > 12) return null;
        if (empty > 0 && woodEmpty < 0.6f * empty) return null;
        return b;
    }

    public static int[] sign(int[] b) {
        int[] o = new int[64];
        for (int i = 0; i < 64; i++) o[i] = Integer.signum(b[i]);
        return o;
    }

    public static boolean sameSide(int[] a, int[] b, int side) {
        for (int i = 0; i < 64; i++) {
            if ((Integer.signum(a[i]) == side) != (Integer.signum(b[i]) == side)) return false;
        }
        return true;
    }

    /**
     * ตามรอยฮอสจากกระดานก่อนหน้า: ฮอสที่ย้ายตำแหน่งยังเป็นฮอส, หมากถึงแถวสุดท้ายกลายเป็นฮอส
     */
    public static int[] trackKings(int[] prev, int[] cur) {
        int[] out = cur.clone();
        if (prev != null) {
            for (int side = -1; side <= 1; side += 2) {
                List<Integer> appeared = new ArrayList<>(), gone = new ArrayList<>();
                for (int i = 0; i < 64; i++) {
                    boolean pc = Integer.signum(cur[i]) == side, pp = Integer.signum(prev[i]) == side;
                    if (pc && !pp) appeared.add(i);
                    if (!pc && pp) gone.add(i);
                }
                if (appeared.size() == 1 && gone.size() == 1 && Math.abs(prev[gone.get(0)]) == 2) {
                    out[appeared.get(0)] = 2 * side;
                }
            }
            for (int i = 0; i < 64; i++) {
                if (cur[i] != 0 && Integer.signum(cur[i]) == Integer.signum(prev[i]) && Math.abs(prev[i]) == 2) {
                    out[i] = 2 * Integer.signum(cur[i]);
                }
            }
        }
        for (int i = 0; i < 64; i++) {
            if (out[i] == 1 && (i >> 3) == 0) out[i] = 2;
            if (out[i] == -1 && (i >> 3) == 7) out[i] = -2;
        }
        return out;
    }
}
