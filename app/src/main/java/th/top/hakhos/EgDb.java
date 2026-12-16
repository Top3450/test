package th.top.hakhos;

import java.util.List;

/**
 * ฐานข้อมูลท้ายเกมหมากฮอส: ทุกตำแหน่งที่มีหมากรวม ≤ 4 ตัว (กติกาค่าเริ่มต้น: ฮอสกินแล้วลงถัด 1 ช่อง,
 * หมากธรรมดากินไปข้างหน้าเท่านั้น, ไม่บังคับกินมากสุด)
 * เก็บเฉพาะตำแหน่งที่ "ฝั่ง +1 (เดินขึ้น) เป็นตาเดิน" แล้วใช้การหมุนกระดาน+สลับสีแทนอีกฝั่ง
 * ค่าในตาราง: 0 = เสมอ/ไม่รู้, 1..127 = ฝั่งที่เดินชนะภายใน n ตา (ply), 128+n = แพ้ภายใน n ตา
 */
public final class EgDb {
    public static final int MAX_PIECES = 4;
    private static final int[][] C = new int[33][6];
    private static final int[] BASE = new int[MAX_PIECES + 1];
    private static final int SIZE;

    static {
        for (int n = 0; n <= 32; n++) {
            C[n][0] = 1;
            for (int k = 1; k <= 5; k++) C[n][k] = n == 0 ? 0 : C[n - 1][k - 1] + C[n - 1][k];
        }
        int off = 0;
        for (int k = 1; k <= MAX_PIECES; k++) {
            BASE[k] = off;
            off += C[32][k] * (1 << (2 * k));
        }
        SIZE = off;
    }

    public final byte[] t;
    /** ตำรา 5 ตัว: รู้แค่ ชนะ/เสมอ/แพ้ (2 บิตต่อตำแหน่ง, เปิดจากไฟล์แบบ map ไม่กินหน่วยความจำแอพ) */
    public volatile java.nio.ByteBuffer w5;
    public static final int W5_BYTES = 201376 * 1024 / 4;

    public EgDb(byte[] t) {
        this.t = t;
    }

    public static int size() {
        return SIZE;
    }

    private static int dark(int idx) {
        return (idx >> 3) * 4 + ((idx & 7) >> 1);
    }

    /** ดัชนีของกระดาน (ฝั่ง +1 เป็นตาเดิน) หรือ -1 ถ้าเกิน 4 ตัว */
    public static int index(int[] b) {
        int k = 0;
        int[] sq = new int[MAX_PIECES], ty = new int[MAX_PIECES];
        for (int i = 0; i < 64; i++) {
            int v = b[i];
            if (v == 0) continue;
            if (k == MAX_PIECES) return -1;
            sq[k] = dark(i);
            ty[k] = v == 1 ? 0 : v == 2 ? 1 : v == -1 ? 2 : 3;
            k++;
        }
        if (k == 0) return -1;
        int rank = 0, types = 0;
        for (int j = 0; j < k; j++) {
            rank += C[sq[j]][j + 1];   // combinadic (sq เรียงจากน้อยไปมากอยู่แล้ว)
            types = types * 4 + ty[j];
        }
        return BASE[k] + rank * (1 << (2 * k)) + types;
    }

    public static int count(int[] b) {
        int n = 0;
        for (int v : b) if (v != 0) n++;
        return n;
    }

    /** หมุน 180° และสลับสี: ตำแหน่งที่ฝั่ง -1 เดิน กลายเป็นฝั่ง +1 เดิน */
    public static int[] flip(int[] b) {
        int[] o = new int[64];
        for (int i = 0; i < 64; i++) o[63 - i] = -b[i];
        return o;
    }

    /** ค่าจากมุมมองฝั่ง side ที่เป็นตาเดิน; คืน -1 ถ้าไม่อยู่ในฐาน */
    public int probe(int[] b, int side) {
        int[] p = side == 1 ? b : flip(b);
        int ix = index(p);
        if (ix < 0) return -1;
        return t[ix] & 255;
    }

    public int maxPieces() {
        return w5 != null ? 5 : MAX_PIECES;
    }

    /** ตำแหน่ง 5 ตัวพอดี จากมุมฝั่ง side ที่เป็นตาเดิน: 0 เสมอ, 1 ชนะ, 2 แพ้, -1 ไม่มีข้อมูล */
    public int probe5(int[] b, int side) {
        java.nio.ByteBuffer w = w5;
        if (w == null) return -1;
        int k = 0, rank = 0, types = 0;
        for (int n = 0; n < 64; n++) {
            int i = side == 1 ? n : 63 - n;
            int v = side == 1 ? b[i] : -b[i];
            if (v == 0) continue;
            if (k == 5) return -1;
            rank += C[dark(n)][k + 1];
            types = types * 4 + (v == 1 ? 0 : v == 2 ? 1 : v == -1 ? 2 : 3);
            k++;
        }
        if (k != 5) return -1;
        int rel = rank * 1024 + types;
        return (w.get(rel >> 2) >> ((rel & 3) * 2)) & 3;
    }

    /* ---------------- สร้างฐานข้อมูล (รันบนคอมพิวเตอร์ ไม่ใช่ในมือถือ) ---------------- */

    public static byte[] build(Engine rules, java.io.PrintStream log, int maxK) {
        byte[] t = new byte[SIZE];
        for (int k = 2; k <= maxK; k++) {
            // รวบรวมตำแหน่งที่ถูกต้องของ k ตัว
            int[] boards = enumerate(k);
            int n = boards.length;
            boolean[] done = new boolean[n];
            int remaining = n, pass = 0;
            while (true) {
                int changed = 0;
                for (int j = 0; j < n; j++) {
                    if (done[j]) continue;
                    int ix = boards[j];
                    int[] b = decode(ix, k);
                    int v = solve(rules, t, b);
                    if (v >= 0) {
                        t[ix] = (byte) v;
                        done[j] = true;
                        changed++;
                    }
                }
                remaining -= changed;
                pass++;
                if (log != null) log.println("k=" + k + " pass " + pass + " resolved " + changed + " left " + remaining);
                if (changed == 0) break;
            }
        }
        return t;
    }

    /** ค่าของตำแหน่งจากลูก: -1 = ยังสรุปไม่ได้ */
    private static int solve(Engine rules, byte[] t, int[] b) {
        List<Engine.Move> mv = rules.genMoves(b, 1);
        if (mv.isEmpty()) return 128;                        // เดินไม่ได้ = แพ้
        int bestWin = Integer.MAX_VALUE, worstLoss = -1;
        boolean allLose = true;
        for (Engine.Move m : mv) {
            int[] nb = Engine.applyMove(b, m);
            int[] f = flip(nb);
            boolean oppHas = false;
            for (int v : f) if (v > 0) { oppHas = true; break; }
            if (!oppHas) return 1;                           // กินหมดกระดาน
            int ix = index(f);
            int v = t[ix] & 255;
            if (v >= 128) {                                  // คู่แข่งแพ้ใน v-128
                bestWin = Math.min(bestWin, v - 128 + 1);
                allLose = false;
            } else if (v > 0) {                              // คู่แข่งชนะใน v
                worstLoss = Math.max(worstLoss, v + 1);
            } else {
                allLose = false;                              // ยังไม่รู้ / เสมอ
            }
        }
        if (bestWin != Integer.MAX_VALUE) return Math.min(bestWin, 127);
        if (allLose) return 128 + Math.min(worstLoss, 127);
        return -1;
    }

    private static int[] enumerate(int k) {
        int[] tmp = new int[C[32][k] * (1 << (2 * k))];
        int n = 0;
        int[] s = new int[k];
        for (int i = 0; i < k; i++) s[i] = i;
        while (true) {
            for (int types = 0; types < (1 << (2 * k)); types++) {
                int[] ty = new int[k];
                int tt = types;
                for (int j = k - 1; j >= 0; j--) { ty[j] = tt & 3; tt >>= 2; }
                boolean w = false, bl = false, ok = true;
                for (int j = 0; j < k; j++) {
                    int row = s[j] / 4;
                    if (ty[j] < 2) w = true; else bl = true;
                    if (ty[j] == 0 && row == 0) ok = false;   // หมากเราอยู่แถวเข้าฮอสไม่ได้
                    if (ty[j] == 2 && row == 7) ok = false;
                }
                if (!ok || !w || !bl) continue;
                int rank = 0;
                for (int j = 0; j < k; j++) rank += C[s[j]][j + 1];
                tmp[n++] = BASE[k] + rank * (1 << (2 * k)) + types;
            }
            int i = k - 1;
            while (i >= 0 && s[i] == 32 - k + i) i--;
            if (i < 0) break;
            s[i]++;
            for (int j = i + 1; j < k; j++) s[j] = s[j - 1] + 1;
        }
        return java.util.Arrays.copyOf(tmp, n);
    }

    private static int[] decode(int ix, int k) {
        int rel = ix - BASE[k];
        int types = rel % (1 << (2 * k)), rank = rel / (1 << (2 * k));
        int[] sq = new int[k];
        for (int j = k - 1; j >= 0; j--) {
            int x = j;
            while (C[x + 1][j + 1] <= rank) x++;
            sq[j] = x;
            rank -= C[x][j + 1];
        }
        int[] b = new int[64];
        for (int j = k - 1; j >= 0; j--) {
            int ty = types & 3;
            types >>= 2;
            int r = sq[j] / 4, c = (sq[j] % 4) * 2 + ((r % 2 == 0) ? 1 : 0);
            b[r * 8 + c] = ty == 0 ? 1 : ty == 1 ? 2 : ty == 2 ? -1 : -2;
        }
        return b;
    }
}
