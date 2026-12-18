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
    static int handMask = -1;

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
                if (Integer.bitCount(m & handMask) < 2) continue;   // ใบที่เก็บต้องลงคู่กับไพ่ในมืออย่างน้อย 2 ใบ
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

    /** กองทิ้ง = แถวที่ไพ่วางห่างกันประมาณหนึ่งใบ (ไม่ซ้อน) มากที่สุด ถ้าไม่มี ใช้แถวบนสุด */
    public static List<PokerVision.Card> pileRow(List<List<PokerVision.Card>> rows) {
        List<PokerVision.Card> best = null;
        for (List<PokerVision.Card> row : rows) {
            if (row.size() < 2) continue;
            float[] ws = new float[row.size()];
            for (int i = 0; i < ws.length; i++) ws[i] = row.get(i).w;
            java.util.Arrays.sort(ws);
            // กองทิ้งวางห่างกันเกือบเต็มใบ (ระยะ > 2 เท่าความกว้างมุมไพ่) ส่วนชุดที่ลงจะซ้อนกันแน่น
            float minG = Float.MAX_VALUE;
            for (int i = 1; i < row.size(); i++) minG = Math.min(minG, row.get(i).x - row.get(i - 1).x);
            if (minG < 2.0f * ws[ws.length / 2]) continue;
            if (best == null || row.size() > best.size()) best = row;
        }
        // ต้นเกมกองทิ้งมีใบเดียว (หัว): แถวบนสุดที่มีใบเดียว
        if (best == null && !rows.isEmpty() && rows.get(0).size() == 1) best = rows.get(0);
        // เกมนี้วางกองทิ้งใบใหญ่กว่าชุดบนโต๊ะ: ถ้าแถวที่เลือกขนาดพอ ๆ กับแถวอื่น น่าจะเป็นชุดที่อ่านไม่ครบ
        if (best != null) {
            float bh = medianH(best);
            int smaller = 0, similar = 0;
            for (List<PokerVision.Card> row : rows) {
                if (row == best) continue;
                float h = medianH(row);
                if (h < 0.8f * bh) smaller++;
                else if (h < 1.2f * bh) similar++;
            }
            if (similar > 0 && smaller == 0) best = null;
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
        StringBuilder sb = new StringBuilder();
        int handPts = 0;
        for (int c : hand) handPts += dummyValue(c);
        int[] cur = hand.length <= 14 ? bestMelds(hand, -1) : new int[]{0, 0};
        int head = headInPile && pile.length > 0 ? pile[0] : -1;
        // 1) เก็บจากกอง: ใบที่ i (เอาใบที่ใหม่กว่ามาด้วย) ต้องลงเป็นชุดได้ทันที
        int bestGain = 0, bestI = -1;
        int[] bestRes = null, bestCards = null;
        for (int i = 0; i < pile.length; i++) {
            int take = pile.length - i;
            if (hand.length + take > 14) continue;
            int[] all = new int[hand.length + take];
            System.arraycopy(hand, 0, all, 0, hand.length);
            System.arraycopy(pile, i, all, hand.length, take);
            handMask = (1 << hand.length) - 1;
            int[] res = bestMelds(all, hand.length);
            handMask = -1;
            if (res[0] < 0) continue;
            int left = 0;
            for (int k = 0; k < all.length; k++) if ((res[1] & (1 << k)) == 0) left += dummyValue(all[k]);
            int gain = (res[0] - cur[0]) - (left - (handPts - cur[0])) * 2 / 3;
            if (pile[i] == head) gain += 50;   // เกิดหัว
            for (int k = hand.length; k < all.length; k++)
                if ((all[k] == SPETO_2C || all[k] == SPETO_QS) && (res[1] & (1 << k)) != 0) gain += 50;   // เก็บสเปโตลงชุด
            if (gain > bestGain) {
                bestGain = gain;
                bestI = i;
                bestRes = res;
                bestCards = all;
            }
        }
        int[] after = hand, afterRes = cur;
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
        } else sb.append("① จั่วกอง (ไม่มีใบในกองที่ลงคู่กับไพ่ในมือได้)");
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
                    layPts += dummyValue(c) + ((c == SPETO_2C || c == SPETO_QS) ? 50 : 0);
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
            layPts -= dummyValue(low) + ((low == SPETO_2C || low == SPETO_QS) ? 50 : 0);
            rest.add(low);
        }
        if (!laid.isEmpty()) sb.append(" · ③ ฝาก ").append(names(laid)).append(" (+").append(layPts).append(")");
        // 4) น็อค หรือ ทิ้งใบที่ปลอดภัยที่สุด
        if (rest.size() == 1) {
            if (bestI >= 0) sb.append(" · ④ น็อค! ทิ้ง ").append(n(rest.get(0))).append(" (+50)");
            else sb.append(" · ④ ถ้าใบที่จั่วมาลงหรือฝากได้ = น็อค! ทิ้ง ").append(n(rest.get(0))).append(" (+50) ถ้าไม่ได้ ทิ้งใบที่จั่วมา");
            return sb.toString();
        }
        if (rest.isEmpty()) return sb.append(" · ลงหมดแล้ว ต้องเหลือ 1 ใบไว้ทิ้งน็อค").toString();
        int top = pile.length > 0 ? pile[pile.length - 1] : -1;
        int bestD = -1;
        double bestS = Double.MAX_VALUE;
        String why = "";
        for (int c : rest) {
            double s = -0.4 * dummyValue(c);   // ใบแต้มสูงค้างมือ = ติดลบมาก ทิ้งก่อน
            String w = "";
            if (c == SPETO_2C || c == SPETO_QS) { s += 300; w = "สเปโต"; }
            if (head >= 0 && neighbour(c, head)) { s += 120; w = "ปี้หัว"; }
            if (completesPile(c, pile)) { s += 120; w = "เต็ม"; }
            for (int[] m : ms) if (canLay(c, m)) { s += 60; w = "ต่อชุดบนโต๊ะได้"; break; }
            if (top >= 0 && neighbour(c, top)) s += 30;
            for (int o : rest) if (o != c && neighbour(c, o)) s += 35;   // เก็บไว้รอเข้าชุด
            if (s < bestS) { bestS = s; bestD = c; why = w; }
        }
        sb.append(" · ④ ทิ้ง ").append(n(bestD));
        if (!why.isEmpty()) sb.append(" (ระวัง: ").append(why).append(")");
        int restPts = 0;
        for (int c : rest) if (c != bestD) restPts += dummyValue(c);
        sb.append(" · ค้างมือ ").append(restPts);
        if (rest.size() == 2) sb.append(" · ตาหน้าน็อคได้ถ้าได้ใบเข้าชุด");
        return sb.toString();
    }
}
