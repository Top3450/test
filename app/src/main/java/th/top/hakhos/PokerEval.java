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
}
