package th.top.hakhos;

import java.util.Random;

/** เท็กซัสโฮลเด็ม: ประเมินมือ 5–7 ใบ และหาโอกาสชนะด้วยการสุ่มไพ่ที่เหลือ */
public final class PokerEval {
    /** ไพ่ = rank*4 + suit, rank 0='2' .. 12='A', suit 0♠ 1♥ 2♦ 3♣ */
    public static final String RANK_CH = "23456789TJQKA";
    public static final String SUIT_CH = "♠♥♦♣";
    private static final String[] RANK_TH = {"2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A"};

    private PokerEval() {
    }

    public static String name(int card) {
        return RANK_TH[card >> 2] + SUIT_CH.charAt(card & 3);
    }

    /** คะแนนมือ (มากกว่า = ดีกว่า): ประเภท << 20 | ตัวตัดสินเสมอ 5 ตัว ตัวละ 4 บิต */
    public static int eval(int[] cards, int n) {
        int[] cnt = new int[13];
        int[] suitMask = new int[4];
        int[] suitCnt = new int[4];
        int all = 0;
        for (int i = 0; i < n; i++) {
            int r = cards[i] >> 2, s = cards[i] & 3;
            cnt[r]++;
            suitMask[s] |= 1 << r;
            suitCnt[s]++;
            all |= 1 << r;
        }
        for (int s = 0; s < 4; s++) {
            if (suitCnt[s] < 5) continue;
            int sf = straightTop(suitMask[s]);
            if (sf >= 0) return (8 << 20) | (sf << 16);
            return (5 << 20) | topBits(suitMask[s], 5);
        }
        int quad = -1, trip = -1, pair1 = -1, pair2 = -1;
        for (int r = 12; r >= 0; r--) {
            if (cnt[r] == 4 && quad < 0) quad = r;
            else if (cnt[r] == 3) {
                if (trip < 0) trip = r;
                else if (pair1 < 0) pair1 = r;          // ตองสองชุด: ชุดล่างใช้เป็นคู่
            } else if (cnt[r] == 2) {
                if (pair1 < 0) pair1 = r;
                else if (pair2 < 0) pair2 = r;
            }
        }
        if (quad >= 0) return (7 << 20) | (quad << 16) | (topBits(all & ~(1 << quad), 1) >> 4);
        if (trip >= 0 && pair1 >= 0) return (6 << 20) | (trip << 16) | (pair1 << 12);
        int st = straightTop(all);
        if (st >= 0) return (4 << 20) | (st << 16);
        if (trip >= 0) return (3 << 20) | (trip << 16) | (topBits(all & ~(1 << trip), 2) >> 4);
        if (pair1 >= 0 && pair2 >= 0)
            return (2 << 20) | (pair1 << 16) | (pair2 << 12) | (topBits(all & ~(1 << pair1) & ~(1 << pair2), 1) >> 8);
        if (pair1 >= 0) return (1 << 20) | (pair1 << 16) | (topBits(all & ~(1 << pair1), 3) >> 4);
        return topBits(all, 5);
    }

    /** rank สูงสุด k ตัวจาก mask เรียงเป็นตัวละ 4 บิต เริ่มที่บิต 16 */
    private static int topBits(int mask, int k) {
        int v = 0, sh = 16;
        for (int r = 12; r >= 0 && k > 0; r--) {
            if ((mask & (1 << r)) == 0) continue;
            v |= r << sh;
            sh -= 4;
            k--;
        }
        return v;
    }

    /** ไพ่สูงสุดของสเตรท (A-2-3-4-5 นับ 5 สูงสุด = rank 3) หรือ -1 */
    private static int straightTop(int m) {
        for (int top = 12; top >= 4; top--) {
            int need = 0x1F << (top - 4);
            if ((m & need) == need) return top;
        }
        int wheel = (1 << 12) | 0xF;
        return (m & wheel) == wheel ? 3 : -1;
    }

    public static String handName(int score) {
        int cat = score >> 20, r = (score >> 16) & 15;
        switch (cat) {
            case 8: return r == 12 ? "รอยัลฟลัช" : "สเตรทฟลัช";
            case 7: return "โฟร์การ์ด " + RANK_TH[r];
            case 6: return "ฟูลเฮาส์";
            case 5: return "ฟลัช";
            case 4: return "สเตรท";
            case 3: return "ตอง " + RANK_TH[r];
            case 2: return "สองคู่";
            case 1: return "คู่ " + RANK_TH[r];
            default: return "ไพ่สูง " + RANK_TH[r];
        }
    }

    /** โอกาสชนะ (นับเสมอเป็นส่วนแบ่ง) เทียบคู่แข่ง opp คน ที่ถือไพ่ไม่รู้หน้า */
    public static double equity(int[] hand, int[] board, int opp, int iters, Random rnd) {
        boolean[] used = new boolean[52];
        for (int c : hand) used[c] = true;
        for (int c : board) used[c] = true;
        int[] deck = new int[52];
        int nd = 0;
        for (int c = 0; c < 52; c++) if (!used[c]) deck[nd++] = c;
        int needBoard = 5 - board.length;
        int need = needBoard + 2 * opp;
        int[] me = new int[7], other = new int[7];
        double sum = 0;
        for (int it = 0; it < iters; it++) {
            for (int i = 0; i < need; i++) {
                int j = i + rnd.nextInt(nd - i);
                int t = deck[i];
                deck[i] = deck[j];
                deck[j] = t;
            }
            int k = 0;
            for (int c : board) { me[k] = c; other[k] = c; k++; }
            for (int i = 0; i < needBoard; i++) { me[k] = deck[i]; other[k] = deck[i]; k++; }
            me[5] = hand[0];
            me[6] = hand[1];
            int mine = eval(me, 7);
            boolean lose = false;
            int ties = 0;
            for (int o = 0; o < opp && !lose; o++) {
                other[5] = deck[needBoard + 2 * o];
                other[6] = deck[needBoard + 2 * o + 1];
                int v = eval(other, 7);
                if (v > mine) lose = true;
                else if (v == mine) ties++;
            }
            if (!lose) sum += 1.0 / (ties + 1);
        }
        return sum / iters;
    }

    private static int[] join(int[] a, int[] b, int extra) {
        int[] r = new int[a.length + b.length + extra];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /**
     * ดรอว์: ใบที่ยังไม่เห็นที่ทำให้มือเราดีขึ้นจริง (ต้องใช้ไพ่ในมือเรา ไม่ใช่ไพ่กลางดีขึ้นเองที่ทุกคนได้ด้วย)
     * คืนข้อความ เช่น "รอ ฟลัช 9 · สเตรท 6 (15 ใบ) เข้าถึงริเวอร์ ~54%" หรือ "" ถ้าไม่มี
     */
    public static String draws(int[] hand, int[] board) {
        if (board.length != 3 && board.length != 4) return "";
        boolean[] seen = new boolean[52];
        for (int c : hand) seen[c] = true;
        for (int c : board) seen[c] = true;
        int[] me = join(hand, board, 1), bd = join(board, new int[0], 1);
        int cur = eval(me, me.length - 1) >> 20;
        int fl = 0, st = 0, fh = 0, tp = 0, outs = 0;
        for (int c = 0; c < 52; c++) {
            if (seen[c]) continue;
            me[me.length - 1] = c;
            bd[bd.length - 1] = c;
            int cat = eval(me, me.length) >> 20, bcat = eval(bd, bd.length) >> 20;
            if (cat <= cur || cat <= bcat) continue;
            boolean pairsHole = (c >> 2) == (hand[0] >> 2) || (c >> 2) == (hand[1] >> 2);
            if (cat == 5 || cat == 8) fl++;
            else if (cat == 4) st++;
            else if (cat >= 6) fh++;
            else if (cat >= 2 && pairsHole) tp++;
            else continue;
            outs++;
        }
        if (outs == 0) return "";
        int unseen = 52 - hand.length - board.length;
        double p = board.length == 3 ? 1 - (unseen - outs) * (double) (unseen - outs - 1) / (unseen * (double) (unseen - 1)) : outs / (double) unseen;
        StringBuilder sb = new StringBuilder("รอ");
        if (fl > 0) sb.append(" ฟลัช ").append(fl);
        if (st > 0) sb.append(fl > 0 ? " ·" : "").append(" สเตรท ").append(st);
        if (fh > 0) sb.append(fl + st > 0 ? " ·" : "").append(" ฟูลเฮาส์+ ").append(fh);
        if (tp > 0) sb.append(fl + st + fh > 0 ? " ·" : "").append(" ตอง/สองคู่ ").append(tp);
        sb.append(" (").append(outs).append(" ใบ) เข้า").append(board.length == 3 ? "ภายในริเวอร์" : "ริเวอร์").append(" ~").append(Math.round(p * 100)).append('%');
        return sb.toString();
    }

    /**
     * ไพ่คู่แข่ง 2 ใบที่ชนะเราได้ตอนนี้ คิดเป็น % ของทุกคู่ที่เป็นไปได้ (เทียบคู่แข่ง 1 คน) และไพ่กลางที่น่ากลัว
     */
    public static String danger(int[] hand, int[] board) {
        if (board.length < 3) return "";
        boolean[] seen = new boolean[52];
        for (int c : hand) seen[c] = true;
        for (int c : board) seen[c] = true;
        int[] me = join(hand, board, 0);
        int my = eval(me, me.length), cat = my >> 20;
        int[] op = join(new int[2], board, 0);
        int beat = 0, tot = 0;
        for (int a = 0; a < 52; a++) {
            if (seen[a]) continue;
            for (int b = a + 1; b < 52; b++) {
                if (seen[b]) continue;
                op[0] = a;
                op[1] = b;
                tot++;
                if (eval(op, op.length) > my) beat++;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (beat == 0) sb.append("ไม่มีไพ่ไหนชนะเราได้ (มือสุด)");
        else {
            double f = beat / (double) tot;
            sb.append("ไพ่ที่ชนะเราได้ ").append(f < 0.01 ? "<1" : String.valueOf(Math.round(f * 100))).append("% ของมือคู่แข่ง");
        }
        // ไพ่กลางที่น่ากลัว (ถ้าเรายังไม่มีมือที่ดีกว่านั้น)
        int[] sc = new int[4];
        int ranks = 0;
        boolean paired = false;
        for (int c : board) {
            sc[c & 3]++;
            if ((ranks & (1 << (c >> 2))) != 0) paired = true;
            ranks |= 1 << (c >> 2);
        }
        int maxS = 0;
        for (int v : sc) maxS = Math.max(maxS, v);
        boolean strRisk = false;
        int rk = (ranks << 1) | ((ranks >> 12) & 1);   // A ต่อได้ทั้งหัว (เหนือ K) และท้าย (ใต้ 2)
        for (int lo = 0; lo + 5 <= 14; lo++) if (Integer.bitCount(rk & (31 << lo)) >= 3) strRisk = true;
        if (cat < 5 && maxS >= 3) sb.append(" · ระวังฟลัช (ไพ่กลางดอกเดียวกัน ").append(maxS).append(" ใบ)");
        if (cat < 6 && paired && cat >= 1) sb.append(" · ระวังฟูลเฮาส์ (ไพ่กลางมีคู่)");
        if (cat < 4 && strRisk) sb.append(" · ระวังสเตรท");
        return sb.toString();
    }

    /** ไพ่เริ่ม 169 แบบ เรียงตามโอกาสชนะ (คิดล่วงหน้า): ค่า = อยู่ท็อปกี่ ‰ ของไพ่เริ่มทั้งหมด */
    private static final short[] PF_PCT = {493,1000,991,973,982,964,903,855,780,698,590,489,327,937,374,955,925,946,934,913,822,735,662,541,440,282,916,876,255,888,873,864,846,807,710,623,529,407,264,891,825,783,127,834,795,771,744,686,599,474,392,220,894,837,786,725,92,762,722,677,614,560,465,351,229,879,810,753,701,638,39,653,632,572,505,419,297,181,813,798,750,668,635,578,32,551,514,452,370,273,169,747,713,689,644,581,520,443,27,428,360,309,199,122,665,641,605,602,532,477,398,336,23,318,247,160,87,563,575,517,480,456,395,339,300,190,18,211,139,78,496,431,410,383,377,333,288,238,184,142,14,113,66,380,342,330,285,250,232,202,148,104,101,69,9,51,235,187,172,145,151,130,98,95,57,54,42,35,5};

    private static int classId(int c1, int c2) {
        int a = c1 >> 2, b = c2 >> 2, hi = Math.max(a, b), lo = Math.min(a, b);
        if (hi == lo) return hi * 13 + hi;
        return (c1 & 3) == (c2 & 3) ? hi * 13 + lo : lo * 13 + hi;
    }

    /** ไพ่เริ่มอยู่ท็อปกี่ % (0.5 = ดีสุด, 100 = แย่สุด) */
    public static double preflopTop(int c1, int c2) {
        return PF_PCT[classId(c1, c2)] / 10.0;
    }

    /**
     * โอกาสชนะ เมื่อคู่แข่งที่ยังอยู่ถือไพ่เริ่มในท็อป top (0–1) เท่านั้น (1 = ถือมั่วได้ทุกแบบ)
     * บอทที่ตามมาถึงไพ่กลางมักมีไพ่ดีกว่าสุ่ม เลยต้องคิดแบบนี้ ไม่งั้นจะประเมินตัวเองสูงเกิน
     */
    public static double equityRange(int[] hand, int[] board, int opp, int iters, Random rnd, double top) {
        if (top >= 0.999) return equity(hand, board, opp, iters, rnd);
        double[] tops = new double[opp];
        java.util.Arrays.fill(tops, top);
        return equityRanges(hand, board, tops, iters, rnd);
    }

    /** เหมือน equityRange แต่คู่แข่งแต่ละคนมีช่วงไพ่ของตัวเอง (เช่น คนที่ลงเงินหนักถือไพ่ดีกว่า) */
    public static double equityRanges(int[] hand, int[] board, double[] tops, int iters, Random rnd) {
        int opp = tops.length;
        int[] lims = new int[opp];
        for (int o = 0; o < opp; o++) lims[o] = (int) Math.round(Math.min(1, tops[o]) * 1000);
        boolean[] used = new boolean[52];
        for (int c : hand) used[c] = true;
        for (int c : board) used[c] = true;
        int[] deck = new int[52];
        int nd = 0;
        for (int c = 0; c < 52; c++) if (!used[c]) deck[nd++] = c;
        int needBoard = 5 - board.length;
        int[] me = new int[7], other = new int[7];
        double sum = 0;
        for (int it = 0; it < iters; it++) {
            int k = 0;
            // มือคู่แข่ง: สุ่มจนได้ไพ่ในช่วงที่กำหนด (ลองได้ 60 ครั้ง)
            int[][] oh = new int[opp][2];
            for (int o = 0; o < opp; o++) {
                int i1 = k, i2 = k + 1;
                for (int tries = 0; tries < 60; tries++) {
                    int j1 = k + rnd.nextInt(nd - k), j2 = k + rnd.nextInt(nd - k - 1);
                    if (j2 >= j1) j2++;
                    if (PF_PCT[classId(deck[j1], deck[j2])] <= lims[o] || tries == 59) {
                        int t = deck[k]; deck[k] = deck[j1]; deck[j1] = t;
                        if (j2 == k) j2 = j1;
                        t = deck[k + 1]; deck[k + 1] = deck[j2]; deck[j2] = t;
                        break;
                    }
                }
                oh[o][0] = deck[i1];
                oh[o][1] = deck[i2];
                k += 2;
            }
            for (int i = 0; i < needBoard; i++) {
                int j = k + i + rnd.nextInt(nd - k - i);
                int t = deck[k + i]; deck[k + i] = deck[j]; deck[j] = t;
            }
            int q = 0;
            for (int c : board) { me[q] = c; other[q] = c; q++; }
            for (int i = 0; i < needBoard; i++) { me[q] = deck[k + i]; other[q] = deck[k + i]; q++; }
            me[5] = hand[0];
            me[6] = hand[1];
            int mine = eval(me, 7);
            boolean lose = false;
            int ties = 0;
            for (int o = 0; o < opp && !lose; o++) {
                other[5] = oh[o][0];
                other[6] = oh[o][1];
                int v = eval(other, 7);
                if (v > mine) lose = true;
                else if (v == mine) ties++;
            }
            if (!lose) sum += 1.0 / (ties + 1);
        }
        return sum / iters;
    }
}
