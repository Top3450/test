package th.top.hakhos;

/**
 * ป๊อกเด้ง: ไพ่ = rank*4 + suit แบบเดียวกับ PokerEval (rank 0='2' .. 8='10', 9=J, 10=Q, 11=K, 12=A)
 * แต้ม = ผลรวมหลักหน่วย (A=1, 10/J/Q/K=0) · ป๊อก = 2 ใบได้ 8 หรือ 9
 * เด้ง: 2 ใบคู่หรือดอกเดียวกัน = 2 · 3 ใบดอกเดียวกัน = 3 · ตอง = 5 · เรียง/สามเหลือง = 3 · เรียงดอกเดียวกัน = 5
 * ไพ่พิเศษ 3 ใบ (ตอง > เรียง > สามเหลือง) ชนะแต้มธรรมดา · ป๊อกชนะทุกอย่าง
 */
public final class PokDeng {
    private PokDeng() {
    }

    public static int value(int card) {
        int r = card >> 2;
        if (r == 12) return 1;
        if (r >= 8) return 0;
        return r + 2;
    }

    public static int points(int[] c, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) s += value(c[i]);
        return s % 10;
    }

    /** ลำดับไพ่สำหรับเรียง: A ใช้ได้ทั้งต่ำ (A-2-3) และสูง (Q-K-A) */
    private static boolean straight(int[] c) {
        int[] r = {c[0] >> 2, c[1] >> 2, c[2] >> 2};
        java.util.Arrays.sort(r);
        if (r[1] == r[0] + 1 && r[2] == r[1] + 1) return true;
        return r[0] == 0 && r[1] == 1 && r[2] == 12;   // A-2-3
    }

    /** คะแนนเปรียบเทียบ: ป๊อก 300+, พิเศษ 200+, ธรรมดา = แต้ม */
    public static int rank(int[] c, int n) {
        if (n == 2) {
            int p = points(c, 2);
            return p >= 8 ? 300 + p : p;
        }
        boolean tong = (c[0] >> 2) == (c[1] >> 2) && (c[1] >> 2) == (c[2] >> 2);
        if (tong) return 260 + (c[0] >> 2);
        boolean st = straight(c);
        if (st) {
            int mx = Math.max(c[0] >> 2, Math.max(c[1] >> 2, c[2] >> 2));
            boolean low = (c[0] >> 2) == 12 || (c[1] >> 2) == 12 || (c[2] >> 2) == 12;
            if (low && Math.min(c[0] >> 2, Math.min(c[1] >> 2, c[2] >> 2)) == 0) mx = 1;   // A-2-3 นับสูงสุด 3
            return 230 + mx;
        }
        boolean face = true;
        for (int i = 0; i < 3; i++) {
            int r = c[i] >> 2;
            if (r < 9 || r > 11) face = false;
        }
        if (face) return 210;
        return points(c, 3);
    }

    public static int deng(int[] c, int n) {
        if (n == 2) return ((c[0] >> 2) == (c[1] >> 2) || (c[0] & 3) == (c[1] & 3)) ? 2 : 1;
        boolean flush = (c[0] & 3) == (c[1] & 3) && (c[1] & 3) == (c[2] & 3);
        int rk = rank(c, 3);
        if (rk >= 260) return 5;
        if (rk >= 230) return flush ? 5 : 3;
        if (rk >= 210) return 3;
        return flush ? 3 : 1;
    }

    public static String describe(int[] c, int n) {
        int rk = rank(c, n);
        String s;
        if (rk >= 300) s = "ป๊อก " + (rk - 300);
        else if (rk >= 260) s = "ตอง";
        else if (rk >= 230) s = "เรียง";
        else if (rk >= 210) s = "สามเหลือง";
        else s = rk + " แต้ม";
        int d = deng(c, n);
        return d > 1 ? s + " " + d + " เด้ง" : s;
    }

    /** ผลต่อเดิมพัน 1 หน่วยของผู้เล่น */
    private static int settle(int[] p, int pn, int[] d, int dn) {
        int a = rank(p, pn), b = rank(d, dn);
        if (a > b) return deng(p, pn);
        if (a < b) return -deng(d, dn);
        return 0;
    }

    public static final class Ev {
        public double stay, draw = Double.NaN;          // ได้/เสียเฉลี่ย (เท่าของเดิมพัน)
        public double winStay, loseStay, winDraw, loseDraw;
    }

    /**
     * คำนวณทุกกรณีของไพ่เจ้ามือ (ตัดกรณีเจ้ามือป๊อกออก เพราะถ้าป๊อกจะเปิดไปแล้ว)
     * เจ้ามือจั่วใบที่ 3 เมื่อแต้ม <= dealerDraw
     */
    public static Ev ev(int[] hand, int dealerDraw) {
        boolean[] used = new boolean[52];
        used[hand[0]] = true;
        used[hand[1]] = true;
        Ev e = new Ev();
        double[] st = dealerOutcomes(new int[]{hand[0], hand[1]}, 2, used, dealerDraw);
        e.stay = st[0];
        e.winStay = st[1];
        e.loseStay = st[2];
        if (rank(hand, 2) >= 300) return e;   // ป๊อกแล้วจั่วไม่ได้
        double sum = 0, w = 0, l = 0;
        int n = 0;
        for (int c = 0; c < 52; c++) {
            if (used[c]) continue;
            used[c] = true;
            double[] o = dealerOutcomes(new int[]{hand[0], hand[1], c}, 3, used, dealerDraw);
            used[c] = false;
            sum += o[0];
            w += o[1];
            l += o[2];
            n++;
        }
        e.draw = sum / n;
        e.winDraw = w / n;
        e.loseDraw = l / n;
        return e;
    }

    private static double[] dealerOutcomes(int[] p, int pn, boolean[] used, int dealerDraw) {
        double sum = 0, win = 0, lose = 0, total = 0;
        int[] d = new int[3];
        for (int a = 0; a < 52; a++) {
            if (used[a]) continue;
            for (int b = a + 1; b < 52; b++) {
                if (used[b]) continue;
                d[0] = a;
                d[1] = b;
                int dp = points(d, 2);
                if (dp >= 8) continue;   // เจ้ามือป๊อก: เปิดก่อนเราได้ตัดสินใจ
                if (dp <= dealerDraw) {
                    int cnt = 0;
                    double s = 0, ww = 0, ll = 0;
                    for (int c = 0; c < 52; c++) {
                        if (used[c] || c == a || c == b) continue;
                        d[2] = c;
                        int r = settle(p, pn, d, 3);
                        s += r;
                        if (r > 0) ww++;
                        else if (r < 0) ll++;
                        cnt++;
                    }
                    sum += s / cnt;
                    win += ww / cnt;
                    lose += ll / cnt;
                } else {
                    int r = settle(p, pn, d, 2);
                    sum += r;
                    if (r > 0) win++;
                    else if (r < 0) lose++;
                }
                total++;
            }
        }
        return new double[]{sum / total, win / total, lose / total};
    }
}
