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

    public static final int WIN = 100000;
    public static final int INF = 1000000;
    private static final int[] DR = {-1, -1, 1, 1};
    private static final int[] DC = {-1, 1, -1, 1};
    private static final int[] EMPTY = new int[0];
    private static final int TT_SIZE = 1 << 19;

    private final long[][] zob = new long[64][5];
    private final long zSide;
    private final long[] tKey = new long[TT_SIZE];
    private final int[] tScore = new int[TT_SIZE];
    private final byte[] tDepth = new byte[TT_SIZE];
    private final byte[] tFlag = new byte[TT_SIZE];
    private final Move[] tMv = new Move[TT_SIZE];
    private long nodes;
    private boolean timeUp;
    private long deadline;

    public Engine() {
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

    /* ---------- ประเมินตำแหน่ง (มุมมองฝั่งเรา) ---------- */
    /**
     * น้ำหนักการประเมิน (ปรับจูนด้วยการให้เอนจินเล่นกับตัวเอง):
     * 0 ก้าวหน้าต่อแถว, 1 รักษาแถวหลัง, 2 คุมกลาง, 3 ค่าฮอส, 4 หมากริมกระดาน,
     * 5 ใกล้เข้าฮอส (แถวที่ 2 จากฝั่งเขา), 6 ฮอสอยู่เส้นทแยงยาว, 7 หมากมีเพื่อนคุ้มหลัง
     */
    // จูนด้วยการเล่นกับตัวเอง: รอบแรก 8,000 เกม (ชนะค่าตั้งต้น 73%), รอบสอง 50,000 เกม (ชนะรอบแรก 56% จาก 300 เกม ลึก 5)
    public static final int[] DEFAULT_W = {2, 42, 8, 249, -20, 65, -4, -2};
    public int[] w = DEFAULT_W.clone();

    private int evalW(int[] b) {
        int s = 0;
        for (int i = 0; i < 64; i++) {
            int v = b[i];
            if (v == 0) continue;
            int r = i >> 3, c = i & 7, val;
            if (Math.abs(v) == 1) {
                int adv = v == 1 ? 7 - r : r;
                val = 100 + w[0] * adv;
                if (v == 1 && r == 7) val += w[1];
                if (v == -1 && r == 0) val += w[1];
                if (c >= 2 && c <= 5) val += w[2];
                if (c == 0 || c == 7) val += w[4];
                if (adv == 6) val += w[5];
                int br = r + (v == 1 ? 1 : -1);
                if (br >= 0 && br < 8) {
                    if ((c > 0 && b[br * 8 + c - 1] == v) || (c < 7 && b[br * 8 + c + 1] == v)) val += w[7];
                }
            } else {
                val = w[3];
                if (r == c || r + c == 7) val += w[6];
            }
            s += v > 0 ? val : -val;
        }
        return s;
    }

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
        if ((++nodes & 2047) == 0 && (System.nanoTime() > deadline || cancel)) timeUp = true;
        if (timeUp) return 0;
        List<Move> mv = genMoves(b, side);
        if (mv.isEmpty()) return -(WIN - ply);
        if (ply >= 80) return side * evalW(b);
        if (depth <= 0 && (mv.get(0).cap.length == 0 || depth < -8)) return side * evalW(b);
        int alpha0 = alpha, beta0 = beta;
        long key = hashOf(b, side);
        int ix = (int) (key & (TT_SIZE - 1));
        if (tKey[ix] == key && depth > 0) {
            if (tDepth[ix] >= depth) {
                int f = tFlag[ix], sc = tScore[ix];
                if (f == 0) return sc;
                if (f == 1) alpha = Math.max(alpha, sc);
                else beta = Math.min(beta, sc);
                if (alpha >= beta) return sc;
            }
            Move t = tMv[ix];
            if (t != null) {
                for (int i = 0; i < mv.size(); i++) {
                    if (same(mv.get(i), t)) {
                        Collections.swap(mv, 0, i);
                        break;
                    }
                }
            }
        }
        int best = -INF;
        Move bm = mv.get(0);
        for (int i = 0; i < mv.size(); i++) {
            Move m = mv.get(i);
            int sc = -search(applyMove(b, m), -side, depth - 1, -beta, -alpha, ply + 1);
            if (timeUp) return 0;
            if (sc > best) {
                best = sc;
                bm = m;
            }
            if (best > alpha) alpha = best;
            if (alpha >= beta) break;
        }
        if (depth > 0) {
            tKey[ix] = key;
            tScore[ix] = best;
            tMv[ix] = bm;
            tDepth[ix] = (byte) depth;
            tFlag[ix] = (byte) (best <= alpha0 ? 2 : (best >= beta0 ? 1 : 0));
        }
        return best;
    }

    private List<Move> pvOf(int[] b, int side, Move first) {
        List<Move> pv = new ArrayList<>();
        pv.add(first);
        int[] cur = applyMove(b, first);
        int s = -side;
        for (int i = 0; i < 11; i++) {
            long key = hashOf(cur, s);
            int ix = (int) (key & (TT_SIZE - 1));
            if (tKey[ix] != key || tMv[ix] == null) break;
            Move found = null;
            for (Move x : genMoves(cur, s)) {
                if (same(x, tMv[ix])) {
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
        Arrays.fill(tKey, 0L);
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
        for (int d = 1; d <= 60; d++) {
            int alpha = -INF, best = -INF;
            Move bm = root.get(0);
            boolean aborted = false;
            for (int i = 0; i < root.size(); i++) {
                int sc = -search(applyMove(board, root.get(i)), -side, d - 1, -INF, -alpha, 1);
                if (timeUp) {
                    aborted = true;
                    break;
                }
                if (sc > best) {
                    best = sc;
                    bm = root.get(i);
                }
                if (best > alpha) alpha = best;
            }
            if (aborted) break;
            bestMove = bm;
            bestScore = best;
            doneDepth = d;
            root.remove(bm);
            root.add(0, bm);
            if (cb != null) cb.onDepth(d, best, bm);
            if (Math.abs(best) > WIN - 100) break;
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
