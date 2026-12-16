package th.top.hakhos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

/**
 * หมากฮอสไทย 8x8: เอนจิน alpha-beta (negamax) + transposition table.
 * กระดาน int[64], index = row*8+col (row 0 = บนสุด).
 * ค่า: 1 = หมากเรา, 2 = ฮอสเรา (เดินขึ้น), -1 = หมากเขา, -2 = ฮอสเขา (เดินลง)
 */
public final class Engine {
    public static final class Move {
        public final int from, to;
        public final int[] cap;

        public Move(int from, int to, int[] cap) {
            this.from = from;
            this.to = to;
            this.cap = cap;
        }
    }

    public static final class Result {
        public Move move;
        public int score;
        public int depth;
        public boolean forced;
        public boolean none;
        public long nodes;
        public List<Move> pv = new ArrayList<>();
    }

    public interface Progress {
        void onDepth(int depth, int score, Move best);
    }

    private static final class Jump {
        int mid;
        int[] lands;
    }

    public boolean backCap = false;
    public boolean maxCap = false;
    public boolean kingNear = true;
    public volatile boolean cancel = false;
    public boolean extend = true;   // ขยายการคิดในสายบังคับกิน
    /** ค้นแบบเร็ว: เรียงตาเดินด้วย killer/history + PVS + ลดความลึกตาท้ายๆ (LMR) = คิดลึกขึ้นในเวลาเท่าเดิม */
    public boolean fast = true;
    private final Move[][] killers = new Move[128][2];
    private final int[][] hist = new int[64][64];

    public static final int WIN = 100000;
    public static final int INF = 1000000;
    private static final int[] DR = {-1, -1, 1, 1};
    private static final int[] DC = {-1, 1, -1, 1};
    private static final int[] EMPTY = new int[0];
    private static final int TT_SIZE = 1 << 19;

    private final long[][] zob = new long[64][5];
    private final long zSide;
    /** ตารางจำผลที่คิดแล้ว ใช้ร่วมกันหลายเธรด (ตรวจความถูกต้องด้วย key ^ data กันข้อมูลชนกัน) */
    static final class Table {
        final long[] key = new long[TT_SIZE];
        final long[] data = new long[TT_SIZE];
        final Move[] mv = new Move[TT_SIZE];
    }

    private Table tt;
    /** จำนวนเธรดที่ใช้คิด (มือถือมีหลายแกน): เธรดเสริมคิดตำแหน่งเดียวกันแล้วแชร์ตารางจำ ทำให้เธรดหลักคิดได้ลึกขึ้น */
    public int threads = 1;
    private Engine[] helpers;
    private volatile boolean stopHelpers;

    private static long pack(int score, int depth, int flag) {
        return (score & 0xFFFFFFFFL) | ((long) (depth & 0xFF) << 32) | ((long) (flag & 0xFF) << 40);
    }
    private long nodes;
    private boolean timeUp;
    private long deadline;

    public Engine() {
        this(true);
    }

    /** withTable = false: ไม่จองตารางจำ (ใช้กับเธรดเสริมที่แชร์ตารางของเธรดหลัก / ตัวหาตาเดินอย่างเดียว) */
    public Engine(boolean withTable) {
        if (withTable) tt = new Table();
        SplittableRandom r = new SplittableRandom(0x9E3779B97F4A7C15L);
        for (int i = 0; i < 64; i++) for (int j = 0; j < 5; j++) zob[i][j] = r.nextLong();
        zSide = r.nextLong();
    }

    /* ---------- เลขช่องแบบในเกม <-> index ---------- */
    public static int sq(int idx) {
        int r = idx >> 3, c = idx & 7;
        int k = (r % 2 == 0) ? (c - 1) / 2 : c >> 1;
        return 32 - 4 * r - k;
    }

    public static int idx(int n) {
        int r = (32 - n) >> 2, k = (32 - n) % 4;
        return r * 8 + ((r % 2 == 0) ? 2 * k + 1 : 2 * k);
    }

    private static boolean inb(int r, int c) {
        return r >= 0 && r < 8 && c >= 0 && c < 8;
    }

    /* ---------- สร้างตาเดิน ---------- */
    private List<Jump> genJumps(int[] b, boolean[] capd, int side, boolean king, int r, int c) {
        List<Jump> js = new ArrayList<>(4);
        if (!king) {
            int[] drs = backCap ? new int[]{-1, 1} : new int[]{side == 1 ? -1 : 1};
            for (int dr : drs) {
                for (int dc = -1; dc <= 1; dc += 2) {
                    int lr = r + 2 * dr, lc = c + 2 * dc;
                    if (!inb(lr, lc)) continue;
                    int m = (r + dr) * 8 + c + dc;
                    if (b[m] * side < 0 && !capd[m] && b[lr * 8 + lc] == 0) {
                        Jump j = new Jump();
                        j.mid = m;
                        j.lands = new int[]{lr * 8 + lc};
                        js.add(j);
                    }
                }
            }
        } else {
            for (int d = 0; d < 4; d++) {
                int rr = r + DR[d], cc = c + DC[d];
                while (inb(rr, cc) && b[rr * 8 + cc] == 0) {
                    rr += DR[d];
                    cc += DC[d];
                }
                if (!inb(rr, cc)) continue;
                int m = rr * 8 + cc;
                if (b[m] * side >= 0 || capd[m]) continue;
                int lr = rr + DR[d], lc = cc + DC[d];
                int[] tmp = new int[8];
                int n = 0;
                while (inb(lr, lc) && b[lr * 8 + lc] == 0) {
                    tmp[n++] = lr * 8 + lc;
                    lr += DR[d];
                    lc += DC[d];
                }
                if (n > 0) {
                    if (kingNear) n = 1;
                    Jump j = new Jump();
                    j.mid = m;
                    j.lands = Arrays.copyOf(tmp, n);
                    js.add(j);
                }
            }
        }
        return js;
    }

    private void dfs(int[] b, boolean[] capd, int side, boolean king, int r, int c,
                     int[] cur, int n, List<Move> out, int from) {
        List<Jump> js = genJumps(b, capd, side, king, r, c);
        if (js.isEmpty()) {
            if (n > 0) out.add(new Move(from, r * 8 + c, Arrays.copyOf(cur, n)));
            return;
        }
        for (Jump j : js) {
            capd[j.mid] = true;
            cur[n] = j.mid;
            boolean[] has = null;
            boolean any = false;
            if (j.lands.length > 1) {
                has = new boolean[j.lands.length];
                for (int k = 0; k < j.lands.length; k++) {
                    int l = j.lands[k];
                    has[k] = !genJumps(b, capd, side, king, l >> 3, l & 7).isEmpty();
                    any |= has[k];
                }
            }
            for (int k = 0; k < j.lands.length; k++) {
                if (has != null && any && !has[k]) continue;
                int l = j.lands[k];
                dfs(b, capd, side, king, l >> 3, l & 7, cur, n + 1, out, from);
            }
            capd[j.mid] = false;
        }
    }

    public List<Move> genMoves(int[] board, int side) {
        List<Move> out = new ArrayList<>();
        int[] cur = new int[16];
        int[] b = board.clone();
        boolean[] capd = new boolean[64];
        for (int s = 0; s < 64; s++) {
            int v = board[s];
            if (v * side <= 0) continue;
            b[s] = 0;
            dfs(b, capd, side, Math.abs(v) == 2, s >> 3, s & 7, cur, 0, out, s);
            b[s] = v;
        }
        if (!out.isEmpty()) {
            if (maxCap) {
                int mx = 0;
                for (Move m : out) mx = Math.max(mx, m.cap.length);
                List<Move> f = new ArrayList<>();
                for (Move m : out) if (m.cap.length == mx) f.add(m);
                return f;
            }
            return out;
        }
        for (int s = 0; s < 64; s++) {
            int v = board[s];
            if (v * side <= 0) continue;
            int r = s >> 3, c = s & 7;
            if (Math.abs(v) == 1) {
                int dr = side == 1 ? -1 : 1;
                for (int dc = -1; dc <= 1; dc += 2) {
                    int rr = r + dr, cc = c + dc;
                    if (inb(rr, cc) && board[rr * 8 + cc] == 0) out.add(new Move(s, rr * 8 + cc, EMPTY));
                }
            } else {
                for (int d = 0; d < 4; d++) {
                    int rr = r + DR[d], cc = c + DC[d];
                    while (inb(rr, cc) && board[rr * 8 + cc] == 0) {
                        out.add(new Move(s, rr * 8 + cc, EMPTY));
                        rr += DR[d];
                        cc += DC[d];
                    }
                }
            }
        }
        return out;
    }

    public static int[] applyMove(int[] src, Move m) {
        int[] d = src.clone();
        int p = d[m.from];
        d[m.from] = 0;
        for (int c : m.cap) d[c] = 0;
        int tr = m.to >> 3;
        if (p == 1 && tr == 0) p = 2;
        else if (p == -1 && tr == 7) p = -2;
        d[m.to] = p;
        return d;
    }

    /* ---------- ประเมินตำแหน่ง (มุมมองฝั่ง +1) ---------- */
    /**
     * คุณลักษณะของกระดาน (ฝั่ง +1 ลบฝั่ง -1) 25 ค่า:
     * 0 หมาก, 1 ฮอส, 2-7 หมากที่ก้าวหน้า 1..6 แถว, 8-11 เฝ้าแถวหลังแต่ละช่อง, 12 หมากกลาง, 13 หมากริม,
     * 14 ฮอสริม, 15 ฮอสบนทแยงหลัก, 16 หมากมีเพื่อนคุ้มหลัง, 17 หมากโดนกินได้ทันที, 18 หมากวิ่งเข้าฮอสได้ไม่มีใครขวาง,
     * 19 ช่องเดินของหมาก, 20 ช่องเดินของฮอส, 21 นำแล้วแลกหมาก, 22 ฮอสกลางกระดาน, 23 มีฮอสฝ่ายเดียว, 24 หมากเดินไม่ได้
     */
    public static final int NF = 25;
    // น้ำหนักหน่วย 1/4 ของ 1% หมาก (หมาก = 400)
    // จูนจาก 1,083,630 ตำแหน่งในเกมเล่นกับตัวเอง 30,000 เกม: ชนะชุดเดิม 58% (300 เกม ลึก 5)
    public static final int[] DEFAULT_W = {400, 755, 41, 11, 17, 35, 127, 172, -31, 165, 138, 187, 65, -47,
            85, 11, 13, -78, 302, 5, 29, -2, -8, 274, -25};   // เทรนเพิ่ม 10,000 เกมไม่ซ้ำ (เปิดเกมสุ่ม 10 ตา) + ตำแหน่งเดิม 1.08 ล้าน
    /** น้ำหนัก 25 ค่าที่เทรนคู่กับตารางรูปแบบ (80,000 เกม, 2 ล้านตำแหน่ง) ใช้เมื่อโหลดตารางรูปแบบได้ */
    public static final int[] PAT_W = {400, 957, 7, -6, 16, 35, 162, 342, 47, 136, 29, 192, 74, -37, 103, -40, 50, -183,
            145, 31, 37, 12, 17, 78, -114};
    public int[] w = DEFAULT_W.clone();
    public static volatile EgDb db;
    private final int[] fbuf = new int[NF];

    public static void features(int[] b, int[] f) {
        java.util.Arrays.fill(f, 0);
        int wm = 0, wk = 0, bm = 0, bk = 0;
        for (int i = 0; i < 64; i++) {
            int v = b[i];
            if (v == 0) continue;
            int sg = v > 0 ? 1 : -1;
            int r = i >> 3, c = i & 7;
            if (Math.abs(v) == 1) {
                if (sg > 0) wm++; else bm++;
                f[0] += sg;
                int adv = sg > 0 ? 7 - r : r;
                if (adv >= 1 && adv <= 6) f[1 + adv] += sg;
                if (adv == 0) {
                    int cc = sg > 0 ? c : 7 - c;   // มองจากฝั่งตัวเอง
                    f[8 + (cc >> 1)] += sg;
                }
                if (c >= 2 && c <= 5) f[12] += sg;
                if (c == 0 || c == 7) f[13] += sg;
                int fr = r - sg, br = r + sg;      // แถวหน้า/หลัง
                if (br >= 0 && br < 8 && ((c > 0 && b[br * 8 + c - 1] * sg > 0) || (c < 7 && b[br * 8 + c + 1] * sg > 0))) f[16] += sg;
                int mob = 0;
                boolean hang = false;
                if (fr >= 0 && fr < 8) {
                    for (int dc = -1; dc <= 1; dc += 2) {
                        int fc = c + dc;
                        if (fc < 0 || fc > 7) continue;
                        if (b[fr * 8 + fc] == 0) mob++;
                    }
                }
                // ศัตรู (หมากธรรมดา) อยู่ทแยงหน้า และช่องหลังเราว่าง = โดนกินได้
                for (int dc = -1; dc <= 1; dc += 2) {
                    int ec = c + dc, lc = c - dc;
                    if (fr < 0 || fr > 7 || br < 0 || br > 7 || ec < 0 || ec > 7 || lc < 0 || lc > 7) continue;
                    if (b[fr * 8 + ec] * sg < 0 && b[br * 8 + lc] == 0) hang = true;
                }
                if (hang) f[17] += sg;
                f[19] += sg * mob;
                if (mob == 0) f[24] += sg;
                // วิ่งเข้าฮอส: ไม่มีศัตรูในกรวยด้านหน้า
                boolean clear = true;
                for (int rr = r - sg, d = 1; rr >= 0 && rr < 8 && clear; rr -= sg, d++) {
                    for (int cc = Math.max(0, c - d); cc <= Math.min(7, c + d); cc++) if (b[rr * 8 + cc] * sg < 0) { clear = false; break; }
                }
                if (clear) f[18] += sg;
            } else {
                if (sg > 0) wk++; else bk++;
                f[1] += sg;
                if (c == 0 || c == 7 || r == 0 || r == 7) f[14] += sg;
                if (r == c || r + c == 7) f[15] += sg;
                if (r >= 2 && r <= 5 && c >= 2 && c <= 5) f[22] += sg;
                int mob = 0;
                for (int d = 0; d < 4; d++) {
                    int rr = r + DR[d], cc = c + DC[d];
                    while (rr >= 0 && rr < 8 && cc >= 0 && cc < 8 && b[rr * 8 + cc] == 0) { mob++; rr += DR[d]; cc += DC[d]; }
                }
                f[20] += sg * mob;
            }
        }
        float mat = (wm - bm) + 2.5f * (wk - bk);
        int total = wm + wk + bm + bk;
        f[21] = (int) Math.signum(mat) * (16 - Math.min(16, total));
        f[23] = (wk > 0 && bk == 0 ? 1 : 0) - (bk > 0 && wk == 0 ? 1 : 0);
    }

    private int evalW(int[] b) {
        features(b, fbuf);
        int s = 0;
        for (int i = 0; i < NF; i++) s += w[i] * fbuf[i];
        s >>= 2;
        short[] p = pat;
        if (p != null) s += patScore(b, p);
        return s;
    }

    /* ---------- รูปแบบหมากเฉพาะที่ (เทรนจากเกม): หมากกลาง + 4 ช่องทแยงรอบตัว ที่ 18 จุดในกระดาน ---------- */
    public static final int NPC = 18, NPS = 243;
    public static final int[][] PQ = new int[NPC][5];
    /** ตารางคะแนนรูปแบบ (null = ไม่ใช้) */
    public static volatile short[] DEFAULT_PAT;
    public short[] pat = DEFAULT_PAT;

    static {
        int n = 0;
        for (int r = 1; r <= 6; r++)
            for (int c = 1; c <= 6; c++) {
                if (((r + c) & 1) == 0) continue;
                int i = r * 8 + c;
                PQ[n++] = new int[]{i, i - 9, i - 7, i + 7, i + 9};
            }
    }

    /** ดัชนีรูปแบบจากมุมฝั่ง +1 (ip) และฝั่ง -1 (im, หมุนกระดาน) ของจุดที่ c */
    public static int patIndex(int[] b, int c, int side) {
        int[] q = PQ[c];
        int ix = 0;
        for (int j = 0; j < 5; j++) {
            int v = side == 1 ? b[q[j]] : -b[63 - q[j]];
            ix = ix * 3 + (v == 0 ? 0 : v > 0 ? 1 : 2);
        }
        return c * NPS + ix;
    }

    public static int patScore(int[] b, short[] p) {
        int s = 0;
        for (int c = 0; c < NPC; c++) s += p[patIndex(b, c, 1)] - p[patIndex(b, c, -1)];
        return s;
    }

    private boolean defaultRules() {
        return !backCap && !maxCap && kingNear;
    }

    public static final int DB_WIN = 50000;
    public static final int TB5 = 30000;

    private long hashOf(int[] b, int side) {
        long h = 0;
        for (int i = 0; i < 64; i++) if (b[i] != 0) h ^= zob[i][b[i] + 2];
        if (side == -1) h ^= zSide;
        return h;
    }

    private static boolean same(Move a, Move b) {
        return a.from == b.from && a.to == b.to && a.cap.length == b.cap.length;
    }

    private int search(int[] b, int side, int depth, int alpha, int beta, int ply) {
        if ((++nodes & 2047) == 0 && (System.nanoTime() > deadline || cancel || stopHelpers)) timeUp = true;
        if (timeUp) return 0;
        EgDb d = db;
        if (d != null && ply > 0 && defaultRules()) {
            int cnt = EgDb.count(b);
            if (cnt <= EgDb.MAX_PIECES) {
                int v = d.probe(b, side);
                if (v >= 0) {
                    if (v == 0) return 0;
                    if (v < 128) return DB_WIN - ply - v;
                    return -(DB_WIN - ply - (v - 128));
                }
            } else if (cnt == 5) {
                int v = d.probe5(b, side);
                if (v == 0) return 0;
                if (v > 0) {
                    // ตำรา 5 ตัวรู้แค่แพ้/ชนะ: บวกคะแนนกระดานไว้ ให้ฝั่งชนะไล่แลก/เข้าฮอสจนลงตำรา 4 ตัวที่รู้ระยะชนะแน่นอน
                    int se = Math.max(-5000, Math.min(5000, side * evalW(b)));
                    return v == 1 ? TB5 - ply + se : -(TB5 - ply) + se;
                }
            }
        }
        List<Move> mv = genMoves(b, side);
        if (mv.isEmpty()) return -(WIN - ply);
        if (ply >= 80) return side * evalW(b);
        if (depth <= 0 && (mv.get(0).cap.length == 0 || depth < -24)) return side * evalW(b);
        // ตาบังคับ (มีทางเดินเดียว เช่นโดนบังคับกิน) ไม่นับเป็นความลึก: มองทะลุคอมโบ "ยอมเสีย 1 กิน 2" ได้ถึงปลายสาย
        if (extend && depth > 0 && mv.size() == 1 && ply < 40) depth++; // ไล่ดูการกินต่อเนื่องจนจบ (สูงสุด 24 ตา)
        int alpha0 = alpha, beta0 = beta;
        long key = hashOf(b, side);
        int ix = (int) (key & (TT_SIZE - 1));
        long td = tt.data[ix];
        boolean hit = (tt.key[ix] ^ td) == key;
        if (hit && depth > 0) {
            if ((int) ((td >>> 32) & 0xFF) >= depth) {
                int f = (int) ((td >>> 40) & 0xFF), sc = (int) td;
                if (f == 0) return sc;
                if (f == 1) alpha = Math.max(alpha, sc);
                else beta = Math.min(beta, sc);
                if (alpha >= beta) return sc;
            }
            Move t = tt.mv[ix];
            if (t != null) {
                for (int i = 0; i < mv.size(); i++) {
                    if (same(mv.get(i), t)) {
                        Collections.swap(mv, 0, i);
                        break;
                    }
                }
            }
        }
        boolean quiet = mv.get(0).cap.length == 0;
        if (fast && quiet && mv.size() > 2) orderQuiet(mv, ply, hit ? tt.mv[ix] : null);
        int best = -INF;
        Move bm = mv.get(0);
        for (int i = 0; i < mv.size(); i++) {
            Move m = mv.get(i);
            int[] nb = applyMove(b, m);
            int sc;
            if (!fast || i == 0) {
                sc = -search(nb, -side, depth - 1, -beta, -alpha, ply + 1);
            } else {
                // ตาท้ายๆ ที่เงียบ (ไม่กิน) คิดตื้นลงก่อน ถ้าดูดีค่อยคิดเต็ม
                int red = 0;
                if (quiet && depth >= 3 && i >= 3 && !isKiller(m, ply)) red = (depth >= 6 && i >= 8) ? 2 : 1;
                sc = -search(nb, -side, depth - 1 - red, -alpha - 1, -alpha, ply + 1);
                if (!timeUp && sc > alpha && red > 0) sc = -search(nb, -side, depth - 1, -alpha - 1, -alpha, ply + 1);
                if (!timeUp && sc > alpha && sc < beta) sc = -search(nb, -side, depth - 1, -beta, -alpha, ply + 1);
            }
            if (timeUp) return 0;
            if (sc > best) {
                best = sc;
                bm = m;
            }
            if (best > alpha) alpha = best;
            if (alpha >= beta) {
                if (fast && quiet && ply < 128) {
                    if (killers[ply][0] == null || !same(killers[ply][0], m)) { killers[ply][1] = killers[ply][0]; killers[ply][0] = m; }
                    hist[m.from][m.to] += depth * depth;
                    if (hist[m.from][m.to] > 1 << 24) for (int[] hr : hist) for (int q = 0; q < 64; q++) hr[q] >>= 1;
                }
                break;
            }
        }
        if (depth > 0) {
            long pd = pack(best, depth, best <= alpha0 ? 2 : (best >= beta0 ? 1 : 0));
            tt.mv[ix] = bm;
            tt.data[ix] = pd;
            tt.key[ix] = key ^ pd;
        }
        return best;
    }

    private boolean isKiller(Move m, int ply) {
        if (ply >= 128) return false;
        Move a = killers[ply][0], c = killers[ply][1];
        return (a != null && same(a, m)) || (c != null && same(c, m));
    }

    /** เรียงตาเงียบ: ตาจากตาราง > killer > history */
    private void orderQuiet(List<Move> mv, int ply, Move ttm) {
        int n = mv.size();
        int[] sc = new int[n];
        for (int i = 0; i < n; i++) {
            Move m = mv.get(i);
            if (ttm != null && same(m, ttm)) sc[i] = Integer.MAX_VALUE;
            else if (ply < 128 && killers[ply][0] != null && same(killers[ply][0], m)) sc[i] = Integer.MAX_VALUE - 2;
            else if (ply < 128 && killers[ply][1] != null && same(killers[ply][1], m)) sc[i] = Integer.MAX_VALUE - 3;
            else sc[i] = hist[m.from][m.to];
        }
        for (int i = 1; i < n; i++) {
            Move m = mv.get(i);
            int v = sc[i], j = i - 1;
            while (j >= 0 && sc[j] < v) { mv.set(j + 1, mv.get(j)); sc[j + 1] = sc[j]; j--; }
            mv.set(j + 1, m);
            sc[j + 1] = v;
        }
    }

    private List<Move> pvOf(int[] b, int side, Move first) {
        List<Move> pv = new ArrayList<>();
        pv.add(first);
        int[] cur = applyMove(b, first);
        int s = -side;
        for (int i = 0; i < 11; i++) {
            long key = hashOf(cur, s);
            int ix = (int) (key & (TT_SIZE - 1));
            if ((tt.key[ix] ^ tt.data[ix]) != key || tt.mv[ix] == null) break;
            Move found = null;
            for (Move x : genMoves(cur, s)) {
                if (same(x, tt.mv[ix])) {
                    found = x;
                    break;
                }
            }
            if (found == null) break;
            pv.add(found);
            cur = applyMove(cur, found);
            s = -s;
        }
        return pv;
    }

    /**
     * คิดตาเดินให้ฝั่ง side. softMs = เวลาที่ตั้งไว้, minDepth > 0 = บังคับคิดให้ลึกอย่างน้อยเท่านี้
     * (ใช้เวลาได้ถึง hardMs). ตรวจ cancel ระหว่างคิด
     */
    public Result run(int[] board, int side, long softMs, int minDepth, long hardMs, Progress cb) {
        if (threads <= 1 || genMoves(board, side).size() <= 1) return runMain(board, side, softMs, minDepth, hardMs, cb, 0);
        if (helpers == null || helpers.length != threads - 1) {
            helpers = new Engine[threads - 1];
            for (int i = 0; i < helpers.length; i++) helpers[i] = new Engine(false);
        }
        Arrays.fill(tt.key, 0L);
        Arrays.fill(tt.data, 0L);
        Thread[] ts = new Thread[helpers.length];
        for (int i = 0; i < helpers.length; i++) {
            Engine h = helpers[i];
            h.tt = tt;
            h.w = w;
            h.pat = pat;
            h.backCap = backCap; h.maxCap = maxCap; h.kingNear = kingNear; h.extend = extend; h.fast = fast;
            h.threads = 1;
            h.stopHelpers = false;
            final int off = i + 1;
            ts[i] = new Thread(() -> h.runMain(board, side, Math.max(softMs, hardMs) * 2 + 1000, 0, Math.max(softMs, hardMs) * 2 + 1000, null, off));
            ts[i].setPriority(Thread.NORM_PRIORITY - 1);
            ts[i].start();
        }
        Result r;
        try {
            r = runMain(board, side, softMs, minDepth, hardMs, cb, -1);
        } finally {
            for (Engine h : helpers) h.stopHelpers = true;
            for (Thread t : ts) { try { t.join(200); } catch (InterruptedException ignored) { } }
        }
        long total = r.nodes;
        for (Engine h : helpers) total += h.nodes;
        r.nodes = total;
        return r;
    }

    /** helper >= 1 = เธรดเสริม (เริ่มคิดเยื้องความลึก), 0 = เธรดเดียว, -1 = เธรดหลักที่มีเธรดเสริม (ไม่ล้างตาราง) */
    private Result runMain(int[] board, int side, long softMs, int minDepth, long hardMs, Progress cb, int helper) {
        if (helper == 0) {
            Arrays.fill(tt.key, 0L);
            Arrays.fill(tt.data, 0L);
        }
        for (Move[] k : killers) { k[0] = null; k[1] = null; }
        for (int[] hr : hist) Arrays.fill(hr, 0);
        nodes = 0;
        timeUp = false;
        cancel = false;
        long t0 = System.nanoTime();
        deadline = t0 + (minDepth > 0 ? Math.max(softMs, hardMs) : softMs) * 1_000_000L;
        Result res = new Result();
        List<Move> root = genMoves(board, side);
        if (root.isEmpty()) {
            res.none = true;
            return res;
        }
        if (root.size() == 1) {
            res.move = root.get(0);
            res.forced = true;
            res.pv.add(res.move);
            return res;
        }
        Move bestMove = root.get(0);
        int bestScore = 0, doneDepth = 0;
        boolean havePrev = false;
        int prev = 0;
        for (int d = helper > 0 ? 1 + (helper & 1) : 1; d <= 60; d++) {
            if (helper > 0 && stopHelpers) break;
            int best = -INF;
            Move bm = root.get(0);
            boolean aborted = false;
            // หน้าต่างแคบรอบคะแนนรอบก่อน (คิดเร็วขึ้น) ถ้าหลุดค่อยขยาย
            int win = fast && havePrev && d >= 4 && Math.abs(prev) < WIN - 1000 ? 60 : INF;
            int lo = win == INF ? -INF : prev - win, hi = win == INF ? INF : prev + win;
            while (true) {
                int alpha = lo;
                best = -INF;
                bm = root.get(0);
                for (int i = 0; i < root.size(); i++) {
                    int[] nb = applyMove(board, root.get(i));
                    int sc;
                    if (!fast || i == 0) sc = -search(nb, -side, d - 1, -hi, -alpha, 1);
                    else {
                        sc = -search(nb, -side, d - 1, -alpha - 1, -alpha, 1);
                        if (!timeUp && sc > alpha && sc < hi) sc = -search(nb, -side, d - 1, -hi, -alpha, 1);
                    }
                    if (timeUp) {
                        aborted = true;
                        break;
                    }
                    if (sc > best) {
                        best = sc;
                        bm = root.get(i);
                    }
                    if (best > alpha) alpha = best;
                    if (alpha >= hi) break;
                }
                if (aborted) break;
                if (best <= lo && lo > -INF) { lo = -INF; continue; }   // ต่ำกว่าหน้าต่าง: คิดใหม่แบบเต็ม
                if (best >= hi && hi < INF) { hi = INF; continue; }
                break;
            }
            if (aborted) break;
            bestMove = bm;
            bestScore = best;
            doneDepth = d;
            root.remove(bm);
            root.add(0, bm);
            if (cb != null) cb.onDepth(d, best, bm);
            if (Math.abs(best) > WIN - 100) break;
            if (db != null && defaultRules() && EgDb.count(board) <= EgDb.MAX_PIECES && d >= 2) break; // ฐานข้อมูลตอบแน่นอนแล้ว
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            if (minDepth > 0 && elapsedMs >= softMs && doneDepth >= minDepth
                    && !(havePrev && best < prev - 60)) break;
            prev = best;
            havePrev = true;
        }
        res.move = bestMove;
        res.score = bestScore;
        res.depth = doneDepth;
        res.nodes = nodes;
        res.pv = pvOf(board, side, bestMove);
        return res;
    }
}
