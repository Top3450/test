package th.top.hakhos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** ไพ่แคง และ ดัมมี่ (กติกามาตรฐานไทย) ไพ่ = rank*4 + suit แบบ PokerEval: rank 0='2' .. 8='10', 9=J, 10=Q, 11=K, 12=A; suit 0♠ 1♥ 2♦ 3♣ */
public final class CardGames {
    private CardGames() {
    }

    private static String n(int c) {
        return PokerEval.name(c);
    }

    private static String names(List<Integer> cs) {
        StringBuilder sb = new StringBuilder();
        for (int c : cs) sb.append(sb.length() > 0 ? " " : "").append(n(c));
        return sb.toString();
    }

    /* ---------------- จัดแถวไพ่บนจอ ---------------- */

    /** แบ่งไพ่เป็นแถว (ระดับเดียวกันและขนาดใกล้กัน) เรียงแถวจากบนลงล่าง ในแถวเรียงซ้ายไปขวา */
    public static List<List<PokerVision.Card>> rows(List<PokerVision.Card> all) {
        List<PokerVision.Card> left = new ArrayList<>(all);
        Collections.sort(left, (p, q) -> Float.compare(p.y + p.h / 2, q.y + q.h / 2));
        List<List<PokerVision.Card>> out = new ArrayList<>();
        while (!left.isEmpty()) {
            PokerVision.Card s = left.remove(0);
            List<PokerVision.Card> row = new ArrayList<>();
            row.add(s);
            boolean grew = true;
            while (grew) {
                grew = false;
                for (int i = 0; i < left.size(); i++) {
                    PokerVision.Card c = left.get(i);
                    for (PokerVision.Card o : row) {
                        float h = Math.max(o.h, c.h);
                        if (Math.abs((c.y + c.h / 2) - (o.y + o.h / 2)) <= 0.8f * h && Math.abs(c.x - o.x) <= 4f * h
                                && Math.abs(c.h - o.h) <= 0.35f * h) {
                            row.add(c);
                            left.remove(i--);
                            grew = true;
                            break;
                        }
                    }
                }
            }
            Collections.sort(row, (p, q) -> Float.compare(p.x, q.x));
            out.add(row);
        }
        Collections.sort(out, (a, b) -> Float.compare(a.get(0).y, b.get(0).y));
        return out;
    }

    /* ======================= ไพ่แคง ======================= */
    // แจก 5 ใบ แต้มรวมน้อยสุดชนะ · A=1, 2–10 ตามหน้า, J Q K = 10
    // ตาเดิน: แคง (เปิดตัดสิน) / จั๋ว (จั่ว 1 แล้วทิ้ง 1 หรือทิ้งคู่แต้มเดียวกัน) / ไหล (ทิ้งใบแต้มเดียวกับใบที่คนก่อนหน้าเพิ่งทิ้ง ไม่ต้องจั่ว)

    public static int kangValue(int c) {
        int r = c >> 2;
        if (r == 12) return 1;
        if (r >= 8) return 10;
        return r + 2;
    }

    public static int kangTotal(int[] h) {
        int s = 0;
        for (int c : h) s += kangValue(c);
        return s;
    }

    /** โอกาสชนะถ้าแคงตอนนี้: สุ่มไพ่คู่แข่งจากไพ่ที่ยังไม่เห็น (คู่แข่งทิ้งใบแต้มสูงไปแล้ว จึงเก็บใบต่ำไว้) */
    public static double kangCallWin(int[] hand, int[] seen, int opp, int oppCards, int iters, Random rnd) {
        boolean[] used = new boolean[52];
        for (int c : hand) used[c] = true;
        for (int c : seen) if (c >= 0) used[c] = true;
        int[] deck = new int[52];
        int nd = 0;
        for (int c = 0; c < 52; c++) if (!used[c]) deck[nd++] = c;
        int mine = kangTotal(hand), take = Math.min(oppCards + 2, 5);
        if (nd < opp * take) return 0.5;
        int wins = 0;
        int[] v = new int[5];
        for (int it = 0; it < iters; it++) {
            for (int i = 0; i < opp * take; i++) {
                int j = i + rnd.nextInt(nd - i);
                int t = deck[i];
                deck[i] = deck[j];
                deck[j] = t;
            }
            boolean win = true;
            for (int o = 0; o < opp && win; o++) {
                for (int k = 0; k < take; k++) v[k] = kangValue(deck[o * take + k]);
                java.util.Arrays.sort(v, 0, take);
                int s = 0;
                for (int k = 0; k < oppCards; k++) s += v[k];
                if (s <= mine) win = false;
            }
            if (win) wins++;
        }
        return wins / (double) iters;
    }

    public static String kangAdvice(int[] hand, int lastDiscard, int[] seen, int opp, Random rnd) {
        StringBuilder sb = new StringBuilder("มือ");
        for (int c : hand) sb.append(' ').append(n(c));
        int tot = kangTotal(hand);
        sb.append(" = ").append(tot).append(" แต้ม");
        // ไหล
        List<Integer> slide = new ArrayList<>();
        if (lastDiscard >= 0) for (int c : hand) if ((c >> 2) == (lastDiscard >> 2)) slide.add(c);
        // แคง
        double p = kangCallWin(hand, seen, opp, hand.length, 20000, rnd);
        // ทิ้งหลังจั๋ว: ใบเดียวที่แต้มสูงสุด หรือคู่/ตองแต้มเดียวกันที่รวมแล้วสูงกว่า
        List<Integer> drop = new ArrayList<>();
        int best = -1;
        for (int r = 0; r < 13; r++) {
            List<Integer> same = new ArrayList<>();
            for (int c : hand) if ((c >> 2) == r) same.add(c);
            if (same.isEmpty()) continue;
            int s = 0;
            for (int c : same) s += kangValue(c);
            List<Integer> opt = same.size() >= 2 ? same : same.subList(0, 1);
            int sv = same.size() >= 2 ? s : kangValue(same.get(0));
            if (sv > best) {
                best = sv;
                drop = new ArrayList<>(opt);
            }
        }
        sb.append(" · แคงตอนนี้ชนะ ~").append(Math.round(p * 100)).append("%");
        if (p >= 0.6) sb.append(" → แคงเลย");
        else if (!slide.isEmpty()) sb.append(" → ไหล ").append(names(slide)).append(" (ไม่ต้องจั่ว)");
        else sb.append(" → จั๋ว");
        if (hand.length >= 2) sb.append(" · ถ้าจั๋วแล้วทิ้ง ").append(names(drop));
        return sb.toString();
    }

    /* ======================= ดัมมี่ ======================= */
    // 2–9 = 5, 10–K = 10, A = 15, 2♣ และ Q♠ (สเปโต) = 50 · ชุด = ตอง 3–4 ใบ หรือเรียงดอกเดียวกัน 3 ใบขึ้นไป (A ต่อได้ทั้ง A-2-3 และ Q-K-A)
    // เก็บจากกองได้ทุกใบ แต่ต้องเอาใบที่ทิ้งหลังจากนั้นมาด้วย และต้องลงใบที่เก็บเป็นชุดทันที

    public static final int SPETO_2C = 3, SPETO_QS = 40;

    public static int dummyValue(int c) {
        if (c == SPETO_2C || c == SPETO_QS) return 50;
        int r = c >> 2;
        if (r == 12) return 15;
        if (r >= 8) return 10;
        return 5;
    }

    /** ตำแหน่งในลำดับเรียง: A = 0 หรือ 13 (ต่อได้สองฝั่ง), 2 = 1 .. K = 12 */
    private static int seq(int c) {
        int r = c >> 2;
        return r == 12 ? 0 : r + 1;
    }

    /** ชุดทั้งหมดที่ทำได้จากไพ่ชุดนี้ (bitmask ของตำแหน่งใน cards) */
    private static List<Integer> melds(int[] cards) {
        int n = cards.length;
        List<Integer> out = new ArrayList<>();
        for (int r = 0; r < 13; r++) {
            List<Integer> idx = new ArrayList<>();
            for (int i = 0; i < n; i++) if ((cards[i] >> 2) == r) idx.add(i);
            if (idx.size() < 3) continue;
            int k = idx.size();
            for (int m = 0; m < (1 << k); m++) {
                if (Integer.bitCount(m) < 3) continue;
                int mask = 0;
                for (int j = 0; j < k; j++) if ((m & (1 << j)) != 0) mask |= 1 << idx.get(j);
                out.add(mask);
            }
        }
        for (int s = 0; s < 4; s++) {
            int[] at = new int[14];
            java.util.Arrays.fill(at, -1);
            for (int i = 0; i < n; i++) {
                if ((cards[i] & 3) != s) continue;
                int q = seq(cards[i]);
                at[q] = i;
                if (q == 0) at[13] = i;   // A สูง
            }
            for (int a = 0; a < 14; a++)
                for (int b = a + 2; b < 14; b++) {
                    int mask = 0;
                    boolean ok = true;
                    for (int q = a; q <= b; q++) {
                        if (at[q] < 0) { ok = false; break; }
                        mask |= 1 << at[q];
                    }
                    if (!ok) break;
                    if (Integer.bitCount(mask) == b - a + 1) out.add(mask);
                }
        }
        return out;
    }

    /** จัดชุดให้ได้แต้มลงมากที่สุด: คืน [แต้มที่ลงได้, mask ที่ลง] */
    private static final ThreadLocal<int[]> TLS = ThreadLocal.withInitial(() -> new int[]{-1, -1, -1, 0});   // handMask, ใบที่เก็บ, ใบที่ทิ้ง, ลุ้นน็อคมืด

    /** น้ำหนักการตัดสินใจดัมมี่ (เทรนจากการเล่นจำลอง) */
    public static final double[] DW = {0.667, 50, 50, 0.4, 0.9, 300, 120, 120, 25, 20, 50, 10, 30, 45, 0.5, -10};   // เทรน 1000 เกม: เก็บจากกองง่ายขึ้นเล็กน้อย
    public static final ThreadLocal<double[]> DWT = ThreadLocal.withInitial(DW::clone);
    public static boolean NO_ROLLOUT, PICK_ROLLOUT = true, NO_INFER = true, NO_CRN, HOLD_DARK;
    public static int MAX_CANDS = 4;

    public static int lastPick() { return TLS.get()[1]; }

    public static int lastDiscard() { return TLS.get()[2]; }

    public static boolean lastHold() { return TLS.get()[3] == 1; }

    static int[] bestMelds(int[] cards, int mustIdx) {
        int n = cards.length;
        List<Integer> ms = melds(cards);
        int full = (1 << n) - 1;
        int[] best = new int[1 << n], pick = new int[1 << n];
        java.util.Arrays.fill(best, Integer.MIN_VALUE);
        best[0] = 0;
        // best[mask] = แต้มลงสูงสุดจากไพ่ใน mask
        for (int mask = 1; mask <= full; mask++) {
            int low = Integer.numberOfTrailingZeros(mask);
            int b = best[mask & ~(1 << low)];   // ใบนี้ไม่ลง
            int p = 0;
            for (int m : ms) {
                if ((m & (1 << low)) == 0 || (m & mask) != m) continue;
                int v = best[mask & ~m];
                if (v == Integer.MIN_VALUE) continue;
                for (int i = 0; i < n; i++) if ((m & (1 << i)) != 0) v += dummyValue(cards[i]);
                if (v > b) { b = v; p = m; }
            }
            best[mask] = b;
            pick[mask] = p;
        }
        // ไล่กลับหาว่าลงใบไหนบ้าง
        int used = 0, mask = full;
        while (mask != 0) {
            int low = Integer.numberOfTrailingZeros(mask);
            if (pick[mask] != 0) { used |= pick[mask]; mask &= ~pick[mask]; }
            else mask &= ~(1 << low);
        }
        if (mustIdx >= 0) {
            // ใบที่เก็บต้องลงทันที: หาชุดที่มีใบนี้แล้วจัดส่วนที่เหลือ
            int bestV = Integer.MIN_VALUE, bestU = 0;
            for (int m : ms) {
                if ((m & (1 << mustIdx)) == 0) continue;
                if (Integer.bitCount(m & TLS.get()[0]) < 2) continue;   // ใบที่เก็บต้องลงคู่กับไพ่ในมืออย่างน้อย 2 ใบ
                int rest = full & ~m;
                int v = best[rest];
                for (int i = 0; i < n; i++) if ((m & (1 << i)) != 0) v += dummyValue(cards[i]);
                if (v > bestV) {
                    bestV = v;
                    int u = m, mk = rest;
                    while (mk != 0) {
                        int low = Integer.numberOfTrailingZeros(mk);
                        if (pick[mk] != 0) { u |= pick[mk]; mk &= ~pick[mk]; }
                        else mk &= ~(1 << low);
                    }
                    bestU = u;
                }
            }
            if (bestV == Integer.MIN_VALUE) return new int[]{-1, 0};
            return new int[]{bestV, bestU};
        }
        return new int[]{best[full], used};
    }

    private static boolean neighbour(int a, int b) {
        if ((a >> 2) == (b >> 2)) return true;
        if ((a & 3) != (b & 3)) return false;
        int d = Math.abs(seq(a) - seq(b));
        int da = Math.abs((seq(a) == 0 ? 13 : seq(a)) - (seq(b) == 0 ? 13 : seq(b)));
        return Math.min(d, da) <= 2;
    }

    /** ใบนี้ต่อชุดบนโต๊ะได้ไหม (ตองเดียวกัน หรือหัว/ท้ายเรียง) */
    private static boolean fitsTable(int c, int[] table) {
        for (int t : table) {
            if ((t >> 2) == (c >> 2)) return true;
            if ((t & 3) == (c & 3)) {
                int d = Math.abs(seq(t) - seq(c)), da = Math.abs((seq(t) == 0 ? 13 : seq(t)) - (seq(c) == 0 ? 13 : seq(c)));
                if (Math.min(d, da) == 1) return true;
            }
        }
        return false;
    }

    /* ---------- อ่านโต๊ะ: กองทิ้ง (ไพ่ห่างกันเต็มใบ) กับชุดที่ลงแล้ว (ไพ่ซ้อนกันแน่น แบ่งเป็นกลุ่มตามช่องว่าง) ---------- */

    private static float medianGap(List<PokerVision.Card> row) {
        if (row.size() < 2) return -1;
        float[] g = new float[row.size() - 1];
        for (int i = 1; i < row.size(); i++) g[i - 1] = row.get(i).x - row.get(i - 1).x;
        java.util.Arrays.sort(g);
        return g[g.length / 2];
    }

    /** กองทิ้ง = แถวที่ไพ่วางเรียงไม่ซ้อนกัน (ห่างกันเกือบเต็มใบ) และเกมนี้วางกองทิ้งใบใหญ่กว่าชุดบนโต๊ะ */
    public static List<PokerVision.Card> pileRow(List<List<PokerVision.Card>> rows) {
        List<PokerVision.Card> best = null;
        float bestH = 0;
        for (List<PokerVision.Card> row : rows) {
            float h = medianH(row);
            if (row.size() >= 2) {
                float minG = Float.MAX_VALUE;
                for (int i = 1; i < row.size(); i++) minG = Math.min(minG, row.get(i).x - row.get(i - 1).x);
                if (minG < 0.9f * h) continue;   // ซ้อนกัน = ชุดที่ลงแล้ว
            } else {
                // ใบเดียว: ต้องใหญ่กว่าแถวอื่นชัดเจน (กองทิ้งใบแรก) ไม่งั้นอาจเป็นชุดที่อ่านได้ใบเดียว
                int bigger = 0, others = 0;
                for (List<PokerVision.Card> o : rows) {
                    if (o == row) continue;
                    others++;
                    if (h >= 1.25f * medianH(o)) bigger++;
                }
                if (others > 0 && bigger < others) continue;
            }
            if (best == null || h > bestH * 1.1f || (h > bestH * 0.9f && row.size() > best.size())) {
                best = row;
                bestH = h;
            }
        }
        return best;
    }

    private static float medianH(List<PokerVision.Card> row) {
        float[] h = new float[row.size()];
        for (int i = 0; i < h.length; i++) h[i] = row.get(i).h;
        java.util.Arrays.sort(h);
        return h[h.length / 2];
    }

    /** แบ่งแถวชุดบนโต๊ะเป็นชุด ๆ ตามช่องว่าง แล้วเติมใบที่อ่านไม่ออกจากรูปแบบของชุด (ตอง/เรียง) */
    public static List<int[]> melds(List<List<PokerVision.Card>> rows, List<PokerVision.Card> pile) {
        List<int[]> out = new ArrayList<>();
        used = new boolean[52];
        for (List<PokerVision.Card> row : rows) for (PokerVision.Card c : row) used[c.card()] = true;
        for (List<PokerVision.Card> row : rows) {
            if (row == pile) continue;
            float minGap = Float.MAX_VALUE;
            for (int i = 1; i < row.size(); i++) minGap = Math.min(minGap, row.get(i).x - row.get(i - 1).x);
            List<Integer> cur = new ArrayList<>();
            for (int i = 0; i < row.size(); i++) {
                int c = row.get(i).card();
                if (i > 0) {
                    float g = row.get(i).x - row.get(i - 1).x;
                    int slots = Math.round(g / minGap);
                    List<Integer> tryG = new ArrayList<>(cur);
                    if (slots == 2) tryG.add(-1);   // เว้นไว้หนึ่งใบที่มองไม่ออก
                    tryG.add(c);
                    // ช่องกว้างมาก หรือใส่แล้วไม่เป็นชุดเดียวกัน (ไม่ใช่ตอง/เรียงเดียวกัน) = เริ่มชุดใหม่
                    if (slots >= 3 || !consistent(tryG)) {
                        out.add(fill(cur));
                        cur.clear();
                    } else {
                        cur = tryG;
                        continue;
                    }
                }
                cur.add(c);
            }
            if (!cur.isEmpty()) out.add(fill(cur));
        }
        return out;
    }

    private static boolean[] used;

    private static boolean consistent(List<Integer> g) {
        List<Integer> known = new ArrayList<>();
        for (int c : g) if (c >= 0) known.add(c);
        if (known.size() <= 1) return true;
        boolean set = true;
        for (int c : known) if ((c >> 2) != (known.get(0) >> 2)) set = false;
        if (set) return g.size() <= 4;
        for (int c : known) if ((c & 3) != (known.get(0) & 3)) return false;
        for (int startA = 0; startA < 2; startA++) {
            int off = Integer.MIN_VALUE;
            boolean ok = true;
            for (int i = 0; i < g.size() && ok; i++) {
                int c = g.get(i);
                if (c < 0) continue;
                int q = seq(c);
                if (q == 0 && startA == 1) q = 13;
                if (off == Integer.MIN_VALUE) off = q - i;
                else if (q - i != off) ok = false;
            }
            if (ok && off >= 0 && off + g.size() - 1 <= 13) return true;
        }
        return false;
    }

    /** เติมใบที่อ่านไม่ออก (-1): ตอง = เลขเดียวกันดอกที่ยังไม่มี, เรียง = ดอกเดียวกันลำดับต่อกัน */
    private static int[] fill(List<Integer> g) {
        List<Integer> known = new ArrayList<>();
        for (int c : g) if (c >= 0) known.add(c);
        if (known.size() == g.size() || known.isEmpty()) return toArr(known);
        boolean set = true, suit = true;
        for (int c : known) {
            if ((c >> 2) != (known.get(0) >> 2)) set = false;
            if ((c & 3) != (known.get(0) & 3)) suit = false;
        }
        List<Integer> res = new ArrayList<>();
        if (set && !suit) {
            boolean[] has = new boolean[4];
            for (int c : known) has[c & 3] = true;
            int rk = known.get(0) >> 2;
            if (used != null) for (int s2 = 0; s2 < 4; s2++) if (used[rk * 4 + s2]) has[s2] = true;   // ใบที่เห็นที่อื่นแล้วไม่ใช่ใบนี้
            for (int c : g) {
                if (c >= 0) { res.add(c); continue; }
                for (int s = 0; s < 4; s++) if (!has[s]) { has[s] = true; res.add((known.get(0) >> 2) * 4 + s); break; }
            }
            return toArr(res);
        }
        if (suit) {
            // หาตำแหน่งเริ่มของเรียงจากใบที่อ่านได้ (A ใช้ได้ทั้ง 0 และ 13)
            for (int startA = 0; startA < 2; startA++) {
                int off = Integer.MIN_VALUE;
                boolean ok = true;
                for (int i = 0; i < g.size() && ok; i++) {
                    int c = g.get(i);
                    if (c < 0) continue;
                    int q = seq(c);
                    if (q == 0 && startA == 1) q = 13;
                    if (off == Integer.MIN_VALUE) off = q - i;
                    else if (q - i != off) ok = false;
                }
                if (!ok || off < 0 || off + g.size() - 1 > 13) continue;
                for (int i = 0; i < g.size(); i++) {
                    int q = off + i, r = q == 0 || q == 13 ? 12 : q - 1;
                    res.add(r * 4 + (known.get(0) & 3));
                }
                return toArr(res);
            }
        }
        return toArr(known);
    }

    private static int[] toArr(List<Integer> l) {
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    /** ใบ c ฝากเข้าชุด m ได้ไหม (ตองยังไม่ครบ 4 / ต่อหัวหรือท้ายเรียงดอกเดียวกัน) */
    private static boolean canLay(int c, int[] m) {
        if (m.length < 2) return false;   // อ่านได้ใบเดียว ไม่รู้ว่าเป็นตองหรือเรียง
        boolean set = true;
        for (int x : m) if ((x >> 2) != (m[0] >> 2)) set = false;
        if (set) return m.length < 4 && (c >> 2) == (m[0] >> 2);
        for (int x : m) if ((x & 3) != (c & 3)) return false;
        int lo = 99, hi = -1;
        boolean hasA = false;
        for (int x : m) {
            int q = seq(x);
            if (q == 0) { hasA = true; continue; }
            lo = Math.min(lo, q);
            hi = Math.max(hi, q);
        }
        if (hasA) { if (lo == 1 || lo == 99) lo = 0; else hi = 13; }   // A อยู่ต้น (A-2-3) หรือท้าย (Q-K-A)
        int q = seq(c);
        if (q == 0) return lo == 1 || hi == 12;
        return q == lo - 1 || q == hi + 1;
    }

    public static boolean canLayPublic(int c, int[] m) {
        return canLay(c, m);
    }

    private static int[] plus(int[] m, int c) {
        int[] o = java.util.Arrays.copyOf(m, m.length + 1);
        o[m.length] = c;
        return o;
    }

    /** ใบ c + ไพ่ 2 ใบในกองทิ้ง เป็นชุดได้ = ทิ้งเต็ม (คนถัดไปเก็บได้ทั้งชุด) */
    private static boolean completesPile(int c, int[] pile) {
        for (int i = 0; i < pile.length; i++)
            for (int j = i + 1; j < pile.length; j++) {
                int[] t = {c, pile[i], pile[j]};
                if (melds(t).size() > 0) return true;
            }
        return false;
    }

    /**
     * hand = ไพ่ในมือ, pile = กองทิ้งเรียงจากเก่า→ใหม่ (ใบแรกคือหัวถ้ายังไม่มีใครเก็บ), table = ชุดที่ลงบนโต๊ะแล้ว
     * เป้าหมาย: แต้มลง+ฝากมากสุด, ไพ่ค้างมือแต้มน้อยสุด, น็อคให้เร็ว, ไม่ทิ้งให้โดนปรับ
     */
    public static String dummyAdvice(int[] hand, int[] pile, List<int[]> table, boolean headInPile) {
        return dummyAdvice(hand, pile, table, headInPile, null, 2, 1);
    }

    /** จำนวนใบที่ยังไม่เห็นที่ทำให้ a กับ b เป็นชุดได้ (0 = ใบที่ต้องการออกไปหมดแล้ว รอไปก็ไม่มีประโยชน์) */
    private static int live(int a, int b, boolean[] gone) {
        if ((a >> 2) == (b >> 2)) {
            int n = 0;
            for (int s = 0; s < 4; s++) {
                int c = (a >> 2) * 4 + s;
                if (c != a && c != b && !gone[c]) n++;
            }
            return n;
        }
        if ((a & 3) != (b & 3)) return 0;
        int qa = seq(a), qb = seq(b);
        int lo = Math.min(qa, qb), hi = Math.max(qa, qb), n = 0;
        int[] need = hi - lo == 1 ? new int[]{lo - 1, hi + 1} : hi - lo == 2 ? new int[]{lo + 1} : new int[0];
        for (int q : need) {
            if (q < 0 || q > 13) continue;
            int r = q == 0 || q == 13 ? 12 : q - 1, c = r * 4 + (a & 3);
            if (!gone[c]) n++;
        }
        return n;
    }

    /** แต้มสุดท้ายของไพ่ชุดนี้ถ้าจบตอนนี้: ลงได้ + ฝากได้ − ค้างมือ */
    private static int future(int[] cards, List<int[]> ms) {
        int[] r = bestMelds(cards, -1);
        int v = r[0];
        for (int k = 0; k < cards.length; k++) {
            if ((r[1] & (1 << k)) != 0) continue;
            boolean lay = false;
            for (int[] m : ms) if (canLay(cards[k], m)) { lay = true; break; }
            v += lay ? dummyValue(cards[k]) : -dummyValue(cards[k]);
        }
        return v;
    }

    /** คู่แข่งมีไพ่ 2 ใบที่เอาใบ c ไปลงเป็นชุดได้ไหม (= เก็บใบที่เราทิ้งได้) */
    private static boolean oppUses(int c, int[] opp, int n) {
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++) {
                int[] t = {c, opp[i], opp[j]};
                if (!melds(t).isEmpty()) return true;
            }
        return false;
    }

    private static final long CRN_SEED = 0x5eed_0000L;

    /** โอกาสชนะตานี้มีค่าเท่ากับกี่แต้ม (ยิ่งนำยิ่งเล่นเซฟ ยิ่งตามยิ่งเล่นเสี่ยง) */
    public static double WIN_K = 0;

    /**
     * ค่าคาดหวังของการกระทำตานี้: cards = ไพ่หลังเก็บ (res = ชุดที่ลงได้) หรือ null = จั่ว (สุ่มใบที่จั่วได้)
     * = ผลต่างแต้มทั้งเกมเฉลี่ย (จำลองจนจบ) · out[0] = โอกาสชนะ
     */
    private static double evalAction(int[] cards, int[] res, List<int[]> table, int[] pool, int np, DummySim.Ctx base,
                                     DummyMemory mem, java.util.Random rnd, int samples, double[] out) {
        int need = 1;
        for (int z : base.oppSizes) need += z;
        out[0] = 0.5;
        if (np <= need) return 0;
        DummySim.Ctx x = base.copy();
        double sum = 0, wins = 0;
        // สุ่มแบบจับคู่: ทุกทางเลือกเจอไพ่ชุดเดียวกันในรอบที่เท่ากัน เทียบกันแฟร์ขึ้น (ความคลาดเคลื่อนลดลงมาก)
        int[] pristine = java.util.Arrays.copyOf(pool, np);
        if (!NO_CRN) pool = new int[np];
        for (int sIt = 0; sIt < samples; sIt++) {
            if (!NO_CRN) { System.arraycopy(pristine, 0, pool, 0, np); rnd.setSeed(CRN_SEED + sIt); }
            List<Integer> h = new ArrayList<>();
            List<int[]> tbl = new ArrayList<>(table);
            int n = np;
            int tb0 = tbl.size();
            double banked = 0;
            int laidSuits = 0;
            if (res == null) {
                for (int c : cards) h.add(c);
                int j = rnd.nextInt(n);
                int drawn = pool[j];
                pool[j] = pool[n - 1];
                pool[n - 1] = drawn;
                n--;
                h.add(drawn);
            } else {
                List<Integer> md = new ArrayList<>();
                for (int k = 0; k < cards.length; k++) {
                    if ((res[1] & (1 << k)) != 0) { md.add(cards[k]); banked += dummyValue(cards[k]); laidSuits |= 1 << (cards[k] & 3); }
                    else h.add(cards[k]);
                }
                DummySim.meld(md, tbl);   // แบ่งเป็นชุดลงโต๊ะ
            }
            List<Integer> before = new ArrayList<>(h);
            banked += DummySim.meld(h, tbl) + DummySim.lay(h, tbl);
            for (int c : before) if (!h.contains(c)) laidSuits |= 1 << (c & 3);
            boolean laidNow = laidSuits != 0;
            double r;
            if (h.size() <= 1) {
                double knock = DummySim.knockBonus(base, base.myLaid, base.mySuits | laidSuits);
                int zmin = 99;
                for (int z : base.oppSizes) zmin = Math.min(zmin, z);
                r = base.myPts0 + banked + knock - (base.botPts0 - zmin * 7);   // น็อคตานี้เลย (บอทติดไพ่ในมือใบละ ~7)
            } else {
                int d = DummySim.discard(h);
                h.remove((Integer) d);
                x.pickProb = mem != null ? mem.pickProb(d) : 0.8;
                x.myPts0 = base.myPts0 + banked;
                x.myLaid = base.myLaid || laidNow;
                x.mySuits = base.mySuits | laidSuits;
                x.deckLeft = Math.max(0, base.deckLeft - (res == null ? 1 : 0));
                r = DummySim.rollout(h, d, pool, n, tbl, x, rnd);
            }
            sum += r;
            if (r > 0) wins++;
            else if (r == 0) wins += 0.5;
        }
        out[0] = wins / samples;
        return sum / samples;
    }

    /** สถานะเกมสำหรับจำลอง: จำนวนไพ่บอทแต่ละตัว แต้มที่ลงไปแล้ว น็อคมืด/สี และการเดาไพ่บอท */
    /** จำนวนบอท: นับจากไพ่หลังเล็กข้างจอ > เดาจากตอนแจกไพ่ (11 ใบ = 2 คน, 7 ใบ = 3–4 คนดูจากกองจั่ว) > ที่ตั้งไว้ */
    static int bots(DummyMemory mem, int players) {
        if (mem != null) {
            if (mem.botCards != null && mem.botCards.length > 0) return mem.botCards.length;
            if (mem.botCount > 0) return mem.botCount;
            if (mem.estBots > 0) return mem.estBots;
        }
        return Math.max(1, players - 1);
    }

    private static DummySim.Ctx baseCtx(int[] hand, int[] pile, List<int[]> table, DummyMemory mem, int players, int np) {
        DummySim.Ctx x = new DummySim.Ctx();
        int opp = bots(mem, players);
        int[] sizes;
        if (mem != null && mem.botCards != null && mem.botCards.length > 0) {
            sizes = new int[mem.botCards.length];
            for (int i = 0; i < sizes.length; i++) sizes[i] = Math.max(1, mem.botCards[i]);
            opp = sizes.length;
        } else {
            int oppT = mem != null ? mem.oppTotal(hand, pile, table) : -1;
            int each = oppT >= 0 ? Math.max(1, Math.min(14, Math.round(oppT / (float) opp))) : Math.min(Math.max(3, hand.length), 11);
            sizes = new int[opp];
            java.util.Arrays.fill(sizes, each);
        }
        x.oppSizes = sizes;
        int tot = 0;
        for (int z : sizes) tot += z;
        x.deckLeft = mem != null && mem.deck >= 0 ? mem.deck : Math.max(0, np - tot);
        if (mem != null) {
            x.w = NO_INFER ? null : mem.inferWeights(table);
            x.myPts0 = mem.myPoints();
            int others = mem.othersPoints(table);
            x.botPts0 = others / (double) opp;
            x.myLaid = mem.myLaidAny();
            x.mySuits = mem.mySuits();
            int bs = 0;
            for (int[] m : table) for (int c : m) if (!mem.mine[c]) bs |= 1 << (c & 3);
            x.botLaid = bs != 0 || !mem.watchedStart;
            x.botSuits = bs == 0 ? 0 : opp == 1 && mem.watchedStart ? bs : 15;
            x.darkSuit = mem.darkSuit;
        }
        return x;
    }

    /** phase: 1 = ยังไม่จั่ว (เห็นปุ่มเก็บ/จั่ว), 0 = จั่วแล้วหรือรอตาบอท */
    public static String dummyAdvice(int[] hand, int[] pile, List<int[]> table, boolean headInPile, DummyMemory mem, int players, int phase) {
        StringBuilder sb = new StringBuilder();
        double[] W = DWT.get();
        TLS.get()[1] = -1;
        TLS.get()[2] = -1;
        TLS.get()[3] = 0;
        int handPts = 0;
        for (int c : hand) handPts += dummyValue(c);
        int[] cur = hand.length <= 14 ? bestMelds(hand, -1) : new int[]{0, 0};
        // หัว: ใช้ใบที่รู้แน่ (ป้าย 50 / จำจากต้นเกม) ถ้าไม่รู้ = ใบแรกของกองทิ้ง
        int head = -1;
        if (mem != null && mem.headCard >= 0) {
            if (!mem.headGone) for (int c : pile) if (c == mem.headCard) head = c;
        } else if (headInPile && pile.length > 0) head = pile[0];
        // 1) เก็บจากกอง: ใบที่ i (เอาใบที่ใหม่กว่ามาด้วย) ต้องลงเป็นชุดได้ทันที
        double bestGain = W[15];
        int bestI = -1;
        int[] bestRes = null, bestCards = null;
        for (int i = 0; i < pile.length && phase == 1; i++) {
            int take = pile.length - i;
            if (hand.length + take > 14) continue;
            int[] all = new int[hand.length + take];
            System.arraycopy(hand, 0, all, 0, hand.length);
            System.arraycopy(pile, i, all, hand.length, take);
            TLS.get()[0] = (1 << hand.length) - 1;
            int[] res = bestMelds(all, hand.length);
            TLS.get()[0] = -1;
            if (res[0] < 0) continue;
            int left = 0;
            for (int k = 0; k < all.length; k++) if ((res[1] & (1 << k)) == 0) left += dummyValue(all[k]);
            double gain = (res[0] - cur[0]) - (left - (handPts - cur[0])) * W[0];
            if (pile[i] == head) gain += W[1];   // เกิดหัว
            for (int k = hand.length; k < all.length; k++)
                if ((all[k] == SPETO_2C || all[k] == SPETO_QS) && (res[1] & (1 << k)) != 0) gain += W[2];   // เก็บสเปโตลงชุด
            if (gain > bestGain) {
                bestGain = gain;
                bestI = i;
                bestRes = res;
                bestCards = all;
            }
        }
        // จำลองจนจบเกมเพื่อเลือกระหว่าง จั่ว กับ เก็บแต่ละใบ (ไม่ใช่ดูแค่แต้มที่ได้ตอนนี้)
        double pickWin = -1;
        if (phase == 1 && !NO_ROLLOUT && PICK_ROLLOUT) {
            boolean[] gone0 = new boolean[52];
            if (mem != null) for (int c = 0; c < 52; c++) gone0[c] = mem.seen[c];
            for (int c : pile) gone0[c] = true;
            for (int[] m : table) for (int c : m) gone0[c] = true;
            for (int c : hand) gone0[c] = true;
            int[] pool0 = new int[52];
            int np0 = 0;
            for (int c = 0; c < 52; c++) if (!gone0[c]) pool0[np0++] = c;
            DummySim.Ctx bc = baseCtx(hand, pile, table, mem, players, np0);
            java.util.Random rr = new java.util.Random(777);
            double[] wo = new double[1];
            double bestEv = evalAction(hand, null, table, pool0, np0, bc, mem, rr, 120, wo) + WIN_K * wo[0];   // จั่ว
            pickWin = wo[0];
            int pickI = -1;
            for (int i = 0; i < pile.length; i++) {
                int take = pile.length - i;
                if (hand.length + take > 14) continue;
                int[] all = new int[hand.length + take];
                System.arraycopy(hand, 0, all, 0, hand.length);
                System.arraycopy(pile, i, all, hand.length, take);
                TLS.get()[0] = (1 << hand.length) - 1;
                int[] res = bestMelds(all, hand.length);
                TLS.get()[0] = -1;
                if (res[0] < 0) continue;   // เก็บไม่ได้ตามกติกา
                DummySim.Ctx hc = bc;
                if (pile[i] == head) { hc = bc.copy(); hc.myPts0 += 50; }   // เกิดหัว
                double ev = evalAction(all, res, table, pool0, np0, hc, mem, rr, 120, wo) + WIN_K * wo[0];
                if (ev > bestEv) { bestEv = ev; pickI = i; bestRes = res; bestCards = all; pickWin = wo[0]; }
            }
            bestI = pickI;
        }
        int[] after = hand, afterRes = cur;
        TLS.get()[1] = bestI;
        if (bestI >= 0) {
            sb.append("① เก็บ ").append(n(pile[bestI]));
            if (pile.length - bestI > 1) {
                List<Integer> got = new ArrayList<>();
                for (int k = bestI; k < pile.length; k++) got.add(pile[k]);
                sb.append(" (ได้มาด้วย ").append(names(got.subList(1, got.size()))).append(")");
            }
            if (pile[bestI] == head) sb.append(" เกิดหัว +50");
            after = bestCards;
            afterRes = bestRes;
        } else if (phase == 1) sb.append("① จั่วกอง (ไม่มีใบในกองที่ลงคู่กับไพ่ในมือได้)");
        else sb.append("ตาเรา (จั่วแล้ว)");
        // บอทใกล้น็อค: ไพ่ในมือบอทเฉลี่ยเหลือน้อย = เล่นป้องกัน
        int oppT = mem != null ? mem.oppTotal(hand, pile, table) : -1;
        double oppAvg = oppT >= 0 ? oppT / (double) bots(mem, players) : -1;
        int botMin = -1;
        if (mem != null && mem.botCards != null && mem.botCards.length > 0) { botMin = 99; for (int z : mem.botCards) botMin = Math.min(botMin, z); }
        boolean defend = botMin >= 0 ? botMin <= 3 : oppAvg >= 0 && oppAvg <= 3.0;
        if (defend && botMin >= 0) sb.append(" · ⚠ บอทเหลือ ").append(botMin).append(" ใบ เล่นป้องกัน");
        else if (defend) sb.append(" · ⚠ บอทเหลือไพ่เฉลี่ย ").append(String.format(java.util.Locale.US, "%.1f", oppAvg)).append(" ใบ เล่นป้องกัน");
        // 2) ลงชุด
        List<Integer> melded = new ArrayList<>(), rest = new ArrayList<>();
        for (int k = 0; k < after.length; k++) ((afterRes[1] & (1 << k)) != 0 ? melded : rest).add(after[k]);
        int meldPts = afterRes[0];
        if (!melded.isEmpty()) sb.append(" · ② ลง ").append(names(melded)).append(" (+").append(meldPts).append(")");
        // 3) ฝากเข้าชุดบนโต๊ะ (รวมชุดที่เพิ่งลง) ไล่ฝากแต้มสูงก่อน
        List<int[]> ms = new ArrayList<>(table);
        List<Integer> laid = new ArrayList<>();
        int layPts = 0;
        rest.sort((x, y) -> dummyValue(y) - dummyValue(x));
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < rest.size(); i++) {
                int c = rest.get(i);
                for (int j = 0; j < ms.size(); j++) {
                    if (!canLay(c, ms.get(j))) continue;
                    ms.set(j, plus(ms.get(j), c));
                    laid.add(c);
                    layPts += dummyValue(c);
                    rest.remove(i--);
                    changed = true;
                    break;
                }
            }
        }
        // ต้องเหลือไว้ทิ้ง 1 ใบเสมอ: ถ้าฝากหมด เก็บใบแต้มต่ำสุดที่ฝากไว้ทิ้งน็อค
        if (rest.isEmpty() && !laid.isEmpty()) {
            int low = laid.get(laid.size() - 1);
            laid.remove(laid.size() - 1);
            layPts -= dummyValue(low);
            rest.add(low);
        }
        if (!laid.isEmpty()) sb.append(" · ③ ฝาก ").append(names(laid)).append(" (+").append(layPts).append(")");
        // 4) น็อค หรือ ทิ้งใบที่ปลอดภัยที่สุด
        // โบนัสน็อค: น็อคมืด (ยังไม่เคยลงเลย) ×2 · น็อคสี (ลงดอกเดียวทั้งเกม) ×2
        int kb = 50;
        String kt = "";
        if (mem != null && mem.darkSuit) {
            if (!mem.myLaidAny()) { kb *= 2; kt += " น็อคมืด"; }
            int ks = mem.mySuits();
            for (int c : melded) ks |= 1 << (c & 3);
            for (int c : laid) ks |= 1 << (c & 3);
            if (Integer.bitCount(ks) == 1) { kb *= 2; kt += " น็อคสี"; }
        }
        String kn = "น็อค" + (kt.isEmpty() ? "" : " (" + kt.trim() + ")") + "! ทิ้ง ";
        if (rest.size() == 1 && phase == 0 && hand.length == 1) {
            // ในมือใบเดียวและไม่มีปุ่ม = ตาบอทอยู่ (ถ้าจั่วแล้วต้องมีอย่างน้อย 2 ใบ)
            return "รอตาบอท · ตาหน้า ถ้าใบที่จั่วมาลงหรือฝากได้ = " + kn + n(rest.get(0)) + " (+" + kb + ")";
        }
        if (rest.size() == 1) {
            if (bestI >= 0 || phase == 0) sb.append(" · ④ ").append(kn).append(n(rest.get(0))).append(" (+").append(kb).append(")");
            else sb.append(" · ④ ถ้าใบที่จั่วมาลงหรือฝากได้ = ").append(kn).append(n(rest.get(0))).append(" (+").append(kb).append(") ถ้าไม่ได้ ทิ้งใบที่จั่วมา");
            return sb.toString();
        }
        if (rest.isEmpty()) return sb.append(" · ลงหมดแล้ว ต้องเหลือ 1 ใบไว้ทิ้งน็อค").toString();
        int top = pile.length > 0 ? pile[pile.length - 1] : -1;
        // ไพ่ที่รู้แล้วว่าไม่อยู่ในกองจั่ว/มือบอท: เห็นบนโต๊ะ กองทิ้ง หรืออยู่ในมือเรา
        boolean[] gone = new boolean[52];
        if (mem != null) for (int c = 0; c < 52; c++) gone[c] = mem.seen[c];
        for (int c : pile) gone[c] = true;
        for (int[] m : table) for (int c : m) gone[c] = true;
        for (int c : after) gone[c] = true;
        boolean late = mem != null && mem.deck >= 0 && mem.deck <= 6;   // กองจั่วใกล้หมด: รีบทิ้งใบแต้มสูง
        double[] heur = new double[rest.size()];
        String[] whyAll = new String[rest.size()];
        for (int i = 0; i < rest.size(); i++) {
            int c = rest.get(i);
            double sc = -(late ? W[4] : W[3]) * dummyValue(c);
            String w = "";
            if (c == SPETO_2C || c == SPETO_QS) { sc += W[5]; w = "สเปโต"; }
            if (head >= 0 && neighbour(c, head)) { sc += W[6]; w = "ปี้หัว"; }
            if (completesPile(c, pile)) { sc += W[7]; w = "เต็ม"; }
            for (int[] m : ms) if (canLay(c, m)) { sc += W[8]; if (w.isEmpty()) w = "ต่อชุดบนโต๊ะได้"; break; }
            if (top >= 0 && neighbour(c, top)) sc += W[9];
            if (mem != null) {
                for (int x = 0; x < 52; x++) {
                    if (!mem.oppPicked[x]) continue;
                    if ((x >> 2) == (c >> 2) || ((x & 3) == (c & 3) && Math.abs(seq(x) - seq(c)) <= 2)) { sc += W[10]; w = "บอทเก็บใบแบบนี้อยู่"; break; }
                }
                for (int x = 0; x < 52; x++) if (mem.oppDiscard[x] && (x >> 2) == (c >> 2)) { sc -= W[11]; break; }   // บอทเพิ่งทิ้งเลขนี้ = ไม่ต้องการ
            }
            // เก็บไว้รอเข้าชุดเฉพาะเมื่อใบที่ต้องการยังมีเหลือ
            for (int o : rest) if (o != c && neighbour(c, o)) { int lv = live(c, o, gone); if (lv > 0) sc += lv >= 2 ? W[13] : W[12]; }
            heur[i] = sc;
            whyAll[i] = w;
        }
        // จำลองล่วงหน้า: สุ่มไพ่ที่ยังไม่เห็น ให้เราจั่วต่อ และให้บอทถือไพ่ แล้วดูว่าทิ้งใบไหนได้แต้มเฉลี่ยมากสุด
        Integer[] order = new Integer[rest.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (x, y) -> Double.compare(heur[x], heur[y]));
        int[] pool = new int[52];
        int np = 0;
        for (int c = 0; c < 52; c++) if (!gone[c]) pool[np++] = c;
        DummySim.Ctx bc = baseCtx(hand, pile, table, mem, players, np);
        if (head >= 0 && bestI >= 0 && pile[bestI] == head) bc.myPts0 += 50;
        bc.myPts0 += meldPts + layPts;
        int laidS = 0;
        for (int c : melded) laidS |= 1 << (c & 3);
        for (int c : laid) laidS |= 1 << (c & 3);
        boolean laidNow = laidS != 0;
        boolean myLaid0 = bc.myLaid;
        bc.myLaid = bc.myLaid || laidNow;
        bc.mySuits |= laidS;
        int need = 1;
        for (int z : bc.oppSizes) need += z;
        int cands = Math.min(MAX_CANDS, order.length), samples = NO_ROLLOUT ? 0 : 250;
        java.util.Random rnd = new java.util.Random(12345);
        double[] evs = new double[cands], winP = new double[cands];
        int[] pristine = java.util.Arrays.copyOf(pool, np), work = new int[np];
        boolean[] simd = new boolean[cands];
        double minEv = Double.MAX_VALUE;
        for (int oi = 0; oi < cands; oi++) {
            int idx = order[oi], c = rest.get(idx);
            if (samples > 0 && np >= need && heur[idx] < 150) {
                // จำลองจนจบเกม: บอทเก็บ/ลง/ฝาก/น็อค ตามนิสัยที่จำไว้ มือบอทสุ่มตามที่เดาไว้
                List<Integer> keep = new ArrayList<>();
                for (int o : rest) if (o != c) keep.add(o);
                bc.pickProb = mem != null ? mem.pickProb(c) : 0.8;
                double ev = 0, wn = 0;
                for (int sIt = 0; sIt < samples; sIt++) {
                    if (!NO_CRN) { System.arraycopy(pristine, 0, work, 0, np); rnd.setSeed(CRN_SEED + sIt); }
                    double r = DummySim.rollout(keep, c, NO_CRN ? pool : work, np, ms, bc, rnd);
                    ev += r;
                    wn += r > 0 ? 1 : r == 0 ? 0.5 : 0;
                }
                evs[oi] = ev / samples;
                winP[oi] = wn / samples;
                simd[oi] = true;
                minEv = Math.min(minEv, evs[oi]);
            }
        }
        int bestD = rest.get(order[0]);
        String why = whyAll[order[0]];
        double bestS = Double.MAX_VALUE, bestWin = -1;
        double[] scs = new double[cands];
        for (int oi = 0; oi < cands; oi++) {
            int idx = order[oi], c = rest.get(idx);
            double val = simd[oi] ? evs[oi] + WIN_K * winP[oi] : minEv == Double.MAX_VALUE ? 0 : minEv - 50;
            // คะแนน = เสี่ยง/เสียของ − (แต้มที่คาดว่าจะได้ + ค่าโอกาสชนะ)
            double sc = heur[idx] * (defend ? Math.min(1, W[14] * 1.6) : W[14]) - val;
            scs[oi] = sc;
            if (sc < bestS) { bestS = sc; bestD = c; why = whyAll[idx]; bestWin = simd[oi] ? winP[oi] : -1; }
        }
        // ลุ้นน็อคมืด: ยังไม่เคยลงเลย และตานี้ไม่ได้เก็บกอง ลองไม่ลงแล้วเก็บไว้ลงทีเดียวตอนน็อค (×2)
        String holdTxt = null;
        int holdD = -1;
        if (HOLD_DARK && phase == 0 && samples > 0 && bestI < 0 && laidNow && !myLaid0 && bc.darkSuit && rest.size() >= 2 && np >= need && after.length >= 3) {
            List<Integer> hh = new ArrayList<>();
            for (int c : after) hh.add(c);
            int d = DummySim.discard(hh);
            if (d >= 0 && d != SPETO_2C && d != SPETO_QS) {
                hh.remove((Integer) d);
                DummySim.Ctx hc = bc.copy();
                hc.myPts0 -= meldPts + layPts;
                hc.myLaid = false;
                hc.mySuits = mem != null ? mem.mySuits() : 0;
                hc.holdDark = true;
                hc.pickProb = mem != null ? mem.pickProb(d) : 0.8;
                double ev = 0, wn = 0;
                for (int sIt = 0; sIt < samples; sIt++) {
                    if (!NO_CRN) { System.arraycopy(pristine, 0, work, 0, np); rnd.setSeed(CRN_SEED + sIt); }
                    double r = DummySim.rollout(hh, d, NO_CRN ? pool : work, np, table, hc, rnd);
                    ev += r;
                    wn += r > 0 ? 1 : r == 0 ? 0.5 : 0;
                }
                ev /= samples;
                wn /= samples;
                double holdS = -(ev + WIN_K * wn);
                for (int i = 0; i < rest.size(); i++) if (rest.get(i) == d) holdS += heur[i] * W[14];
                if (holdS + 5 < bestS) {
                    TLS.get()[3] = 1;
                    holdD = d;
                    bestD = d;
                    bestWin = wn;
                    why = "";
                    holdTxt = "② ยังไม่ลง เก็บชุดไว้ลุ้นน็อคมืด ×2 (โอกาสชนะ " + Math.round(wn * 100) + "%)";
                }
            }
        }
        if (holdTxt != null) {
            // ตัดขั้น ②③ เดิมออก
            String t = sb.toString();
            int cut = t.indexOf(" · ②");
            if (cut < 0) cut = t.indexOf(" · ③");
            if (cut >= 0) { sb.setLength(0); sb.append(t, 0, cut); }
            sb.append(" · ").append(holdTxt);
            rest.clear();
            for (int c : after) rest.add(c);
        }
        TLS.get()[2] = bestD;
        sb.append(" · ④ ทิ้ง ").append(n(bestD));
        if (!why.isEmpty()) sb.append(" (ระวัง: ").append(why).append(")");
        double showWin = bestWin >= 0 ? bestWin : pickWin;
        if (showWin >= 0) sb.append(" · โอกาสชนะตานี้ ~").append(Math.round(showWin * 100)).append("%");
        if (holdD < 0) {
            // ใบอื่นที่ดีรองลงมา (เทียบโอกาสชนะ)
            StringBuilder alt = new StringBuilder();
            Integer[] ord2 = new Integer[cands];
            for (int i = 0; i < cands; i++) ord2[i] = i;
            java.util.Arrays.sort(ord2, (a, b) -> Double.compare(scs[a], scs[b]));
            int shown = 0;
            for (int oi : ord2) {
                int c = rest.get(order[oi]);
                if (c == bestD || !simd[oi] || shown >= 2) continue;
                alt.append(shown == 0 ? "" : ", ").append(n(c)).append(" ").append(Math.round(winP[oi] * 100)).append("%");
                shown++;
            }
            if (shown > 0) sb.append(" · ใบอื่น: ").append(alt);
        }
        if (mem != null && mem.deck >= 0) sb.append(" · กองจั่วเหลือ ").append(mem.deck).append(late ? " รีบทิ้งใบแต้มสูง" : "");
        int restPts = 0;
        for (int c : rest) if (c != bestD) restPts += dummyValue(c);
        sb.append(" · ค้างมือ ").append(restPts);
        if (rest.size() == 2) sb.append(" · ตาหน้าน็อคได้ถ้าได้ใบเข้าชุด");
        return sb.toString();
    }
}
