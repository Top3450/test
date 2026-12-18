package th.top.hakhos;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * จำลองดัมมี่จนจบเกม (เร็ว: จัดชุดแบบโลภ) ใช้เลือกใบทิ้ง
 * บอทในการจำลอง: เก็บใบที่เราทิ้งถ้าลงคู่กับไพ่ในมือได้ (ตามนิสัยที่จำไว้), ลงชุด/ฝากทันที, ทิ้งใบแต้มสูงที่ไม่เข้าชุด
 */
public final class DummySim {
    private DummySim() {
    }

    private static int v(int c) {
        return CardGames.dummyValue(c);
    }

    private static int seq(int c) {
        int r = c >> 2;
        return r == 12 ? 0 : r + 1;
    }

    /** ลงชุดแบบโลภ (ตองก่อน แล้วเรียง) ลบไพ่ที่ลงออกจากมือ เพิ่มชุดลงโต๊ะ คืนแต้มที่ได้ */
    static int meld(List<Integer> h, List<int[]> table) {
        int pts = 0;
        for (int r = 0; r < 13; r++) {
            List<Integer> same = new ArrayList<>();
            for (int c : h) if ((c >> 2) == r) same.add(c);
            if (same.size() >= 3) {
                int[] m = new int[same.size()];
                for (int i = 0; i < m.length; i++) { m[i] = same.get(i); pts += v(m[i]); }
                h.removeAll(same);
                table.add(m);
            }
        }
        for (int s = 0; s < 4; s++) {
            int[] at = new int[14];
            java.util.Arrays.fill(at, -1);
            for (int c : h) if ((c & 3) == s) { at[seq(c)] = c; if (seq(c) == 0) at[13] = c; }
            int q = 0;
            while (q < 14) {
                if (at[q] < 0) { q++; continue; }
                int e = q;
                while (e + 1 < 14 && at[e + 1] >= 0) e++;
                if (e - q + 1 >= 3) {
                    List<Integer> run = new ArrayList<>();
                    for (int k = q; k <= e; k++) if (!run.contains(at[k])) run.add(at[k]);
                    if (run.size() >= 3) {
                        int[] m = new int[run.size()];
                        for (int i = 0; i < m.length; i++) { m[i] = run.get(i); pts += v(m[i]); }
                        h.removeAll(run);
                        table.add(m);
                    }
                }
                q = e + 1;
            }
        }
        return pts;
    }

    static int lay(List<Integer> h, List<int[]> table) {
        int pts = 0;
        boolean ch = true;
        while (ch) {
            ch = false;
            for (int i = 0; i < h.size(); i++) {
                int c = h.get(i);
                for (int j = 0; j < table.size(); j++) {
                    if (!CardGames.canLayPublic(c, table.get(j))) continue;
                    int[] m = table.get(j);
                    int[] o = java.util.Arrays.copyOf(m, m.length + 1);
                    o[m.length] = c;
                    table.set(j, o);
                    pts += v(c);
                    h.remove(i--);
                    ch = true;
                    break;
                }
            }
        }
        return pts;
    }

    /** ใบนี้ใช้กับไพ่ในมือ 2 ใบเป็นชุดได้ไหม */
    static boolean uses(int c, List<Integer> h) {
        for (int i = 0; i < h.size(); i++)
            for (int j = i + 1; j < h.size(); j++) {
                int a = h.get(i), b = h.get(j);
                if ((a >> 2) == (c >> 2) && (b >> 2) == (c >> 2)) return true;
                if ((a & 3) == (c & 3) && (b & 3) == (c & 3)) {
                    int[] q = {seq(a), seq(b), seq(c)};
                    java.util.Arrays.sort(q);
                    if (q[1] == q[0] + 1 && q[2] == q[1] + 1) return true;
                    if (q[0] == 0) { int[] q2 = {13, q[1], q[2]}; java.util.Arrays.sort(q2); if (q2[1] == q2[0] + 1 && q2[2] == q2[1] + 1) return true; }
                }
            }
        return false;
    }

    /** ทิ้งแบบบอท: ใบแต้มสูงที่ไม่มีคู่/ใบใกล้กัน ถ้าทุกใบมีคู่ ทิ้งใบแต้มสูงสุด */
    static int discard(List<Integer> h) {
        int best = -1, bv = Integer.MIN_VALUE;
        for (int pass = 0; pass < 2 && best < 0; pass++)
            for (int c : h) {
                boolean partner = false;
                if (pass == 0) for (int o : h) if (o != c && ((o >> 2) == (c >> 2) || ((o & 3) == (c & 3) && Math.abs(seq(o) - seq(c)) <= 2))) { partner = true; break; }
                if (partner) continue;
                int val = v(c) + (c == CardGames.SPETO_2C || c == CardGames.SPETO_QS ? -100 : 0);   // บอทไม่อยากทิ้งสเปโต
                if (val > bv) { bv = val; best = c; }
            }
        return best;
    }

    private static int dead(List<Integer> h) {
        int s = 0;
        for (int c : h) s += v(c);
        return s;
    }

    /** สถานะเกมตอนเริ่มจำลอง */
    public static final class Ctx {
        public int[] oppSizes;          // ไพ่ในมือบอทแต่ละตัว
        public double[] w;              // น้ำหนักเดาไพ่บอท (null = สุ่มเท่ากัน)
        public double myPts0, botPts0;  // แต้มที่ลงไปแล้ว (บอท: ต่อตัว)
        public boolean myLaid = true, botLaid = true;   // ลงไปแล้วหรือยัง (น็อคมืดได้เฉพาะคนที่ยังไม่ลง)
        public int mySuits, botSuits = 15;              // ดอกที่ลงไปแล้ว (น็อคสี = ลงดอกเดียวทั้งหมด)
        public boolean darkSuit;        // กติกา น็อคมืด/น็อคสี คูณ 2
        public boolean holdDark;        // นโยบายเรา: ยังไม่ลง เก็บไว้ลุ้นน็อคมืด
        public double pickProb = 0.8;
        public int deckLeft;

        public Ctx copy() {
            Ctx y = new Ctx();
            y.oppSizes = oppSizes; y.w = w; y.myPts0 = myPts0; y.botPts0 = botPts0; y.myLaid = myLaid; y.botLaid = botLaid;
            y.mySuits = mySuits; y.botSuits = botSuits; y.darkSuit = darkSuit; y.holdDark = holdDark; y.pickProb = pickProb; y.deckLeft = deckLeft;
            return y;
        }
    }

    private static int suits(List<int[]> table, int from) {
        int m = 0;
        for (int i = from; i < table.size(); i++) for (int c : table.get(i)) m |= 1 << (c & 3);
        return m;
    }

    /** โบนัสน็อค: 50 · น็อคมืด ×2 · น็อคสี ×2 */
    static int knockBonus(Ctx x, boolean laidBefore, int suitMask) {
        int b = 50;
        if (x.darkSuit) {
            if (!laidBefore) b *= 2;
            if (Integer.bitCount(suitMask) == 1) b *= 2;
        }
        return b;
    }

    /** ลง+ฝากแล้วจำดอกที่ลง */
    private static int play(List<Integer> h, List<int[]> table, int[] suitOut) {
        int n0 = table.size();
        int before = h.size();
        List<Integer> copy = new ArrayList<>(h);
        int p = meld(h, table) + lay(h, table);
        int m = suits(table, n0);
        for (int c : copy) if (!h.contains(c)) m |= 1 << (c & 3);
        suitOut[0] = m;
        return before == h.size() ? 0 : p;
    }

    /** ลงได้หมดจนเหลือไม่เกิน 1 ใบไหม (ไม่แก้มือจริง) */
    private static boolean canFinish(List<Integer> h, List<int[]> table) {
        List<Integer> t = new ArrayList<>(h);
        List<int[]> tb = new ArrayList<>(table);
        meld(t, tb);
        lay(t, tb);
        return t.size() <= 1;
    }

    /**
     * จำลอง 1 เกมต่อจากที่เราเพิ่งทิ้ง myDiscard
     * คืน: แต้มเรา − แต้มบอทที่ดีที่สุด ทั้งเกม (รวมแต้มที่ลงไปแล้ว โบนัสน็อค น็อคมืด/สี และโง่)
     */
    public static double rollout(List<Integer> myHand, int myDiscard, int[] pool, int np, List<int[]> table0, Ctx x, Random rnd) {
        int opp = x.oppSizes.length;
        // สุ่มกองจั่วจากไพ่ที่ยังไม่เห็น มือบอทสุ่มตามน้ำหนักที่เดาไว้
        for (int i = 0; i < np; i++) {
            int j = i + rnd.nextInt(np - i);
            int t = pool[i];
            pool[i] = pool[j];
            pool[j] = t;
        }
        double wmax = 0;
        if (x.w != null) for (int i = 0; i < np; i++) wmax = Math.max(wmax, x.w[pool[i]]);
        int k = 0;
        List<List<Integer>> bots = new ArrayList<>();
        for (int o = 0; o < opp; o++) {
            List<Integer> h = new ArrayList<>();
            for (int i = 0; i < x.oppSizes[o] && k < np; i++) {
                int j = k + rnd.nextInt(np - k);
                if (x.w != null && wmax > 0)
                    for (int tries = 0; tries < 20 && rnd.nextDouble() * wmax > x.w[pool[j]]; tries++) j = k + rnd.nextInt(np - k);
                int t = pool[k];
                pool[k] = pool[j];
                pool[j] = t;
                h.add(pool[k++]);
            }
            bots.add(h);
        }
        int deckEnd = Math.min(np, k + Math.max(0, x.deckLeft));
        List<int[]> table = new ArrayList<>(table0);
        List<Integer> me = new ArrayList<>(myHand);
        double myPts = x.myPts0;
        double[] botPts = new double[opp];
        boolean[] botLaid = new boolean[opp];
        int[] botSuits = new int[opp];
        for (int o = 0; o < opp; o++) { botPts[o] = x.botPts0; botLaid[o] = x.botLaid; botSuits[o] = x.botSuits; }
        boolean myLaid = x.myLaid;
        int mySuits = x.mySuits;
        int[] so = new int[1];
        int top = myDiscard;   // ใบบนกองทิ้งตอนนี้
        boolean fromMe = true;
        for (int round = 0; round < 30; round++) {
            for (int o = 0; o < opp; o++) {
                List<Integer> h = bots.get(o);
                boolean picked = top >= 0 && uses(top, h) && rnd.nextDouble() < x.pickProb;
                if (picked) h.add(top);
                else {
                    if (k >= deckEnd) return myPts - dead(me) - best(botPts, bots, -1);
                    h.add(pool[k++]);
                }
                boolean laidBefore = botLaid[o];
                int got = play(h, table, so);
                if (got > 0 || so[0] != 0) { botPts[o] += got; botSuits[o] |= so[0]; botLaid[o] = true; }
                if (h.size() <= 1) {   // น็อค
                    h.clear();
                    botPts[o] += knockBonus(x, laidBefore, botSuits[o]);
                    if (picked && fromMe) myPts -= 50;   // เราทิ้งให้บอทน็อค = โง่
                    return myPts - dead(me) - best(botPts, bots, o);
                }
                top = discard(h);
                h.remove((Integer) top);
                fromMe = false;
            }
            // ตาเรา
            if (top >= 0 && uses(top, me) && !(x.holdDark && !myLaid && !canFinish(plus(me, top), table))) me.add(top);
            else {
                if (k >= deckEnd) break;
                me.add(pool[k++]);
            }
            // ลุ้นน็อคมืด: ยังไม่ลงจนกว่าจะลงได้หมดในตาเดียว (เลิกลุ้นถ้าบอทใกล้น็อคหรือกองจั่วใกล้หมด)
            boolean hold = x.holdDark && !myLaid && !canFinish(me, table) && deckEnd - k > 6 && minSize(bots) > 3;
            if (!hold) {
                boolean laidBefore = myLaid;
                int got = play(me, table, so);
                if (got > 0 || so[0] != 0) { myPts += got; mySuits |= so[0]; myLaid = true; }
                if (me.size() <= 1) {
                    me.clear();
                    myPts += knockBonus(x, laidBefore, mySuits);
                    return myPts - best(botPts, bots, -1);
                }
            }
            top = discard(me);
            me.remove((Integer) top);
            fromMe = true;
        }
        return myPts - dead(me) - best(botPts, bots, -1);
    }

    private static List<Integer> plus(List<Integer> h, int c) {
        List<Integer> t = new ArrayList<>(h);
        t.add(c);
        return t;
    }

    private static int minSize(List<List<Integer>> bots) {
        int m = 99;
        for (List<Integer> b : bots) m = Math.min(m, b.size());
        return m;
    }

    private static double best(double[] pts, List<List<Integer>> bots, int knocker) {
        double b = -1e9;
        for (int o = 0; o < pts.length; o++) b = Math.max(b, pts[o] - (o == knocker ? 0 : dead(bots.get(o))));
        return b;
    }
}
