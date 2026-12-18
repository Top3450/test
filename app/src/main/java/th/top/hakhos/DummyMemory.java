package th.top.hakhos;

/**
 * จำเกมดัมมี่ทั้งเกม: ไพ่ที่ออกไปแล้วทุกใบ, ใบที่บอทเก็บจากกอง, ใบที่บอททิ้ง, จำนวนไพ่ในกองจั่ว
 * อัปเดตทุกครั้งที่อ่านจอได้นิ่ง (ภาพเดิม 2 ครั้งติดกัน)
 */
public final class DummyMemory {
    public final boolean[] seen = new boolean[52];      // เคยเห็นบนโต๊ะ/กองทิ้ง (ไม่ใช่ในมือเรา)
    public final boolean[] oppPicked = new boolean[52]; // บอทเก็บไปจากกอง = บอทสะสมใบแบบนี้
    public final boolean[] oppDiscard = new boolean[52];// บอททิ้ง = บอทไม่ต้องการ
    public int deck = -1, lastDeck = -1;
    private int[] lastPile = new int[0], lastHand = new int[0];
    public int games;
    /** นิสัยบอท (จำข้ามเกม): เลขแต่ละเลขที่เราทิ้งให้ กี่ครั้ง บอทเก็บไปกี่ครั้ง */
    public final int[] offered = new int[13], picked = new int[13];
    public boolean dirty;
    /** ใบที่เราทิ้งแล้วบอทถัดไปไม่เก็บ = บอทไม่มีคู่กับใบนี้ */
    public final boolean[] passed = new boolean[52];
    /** ไพ่ที่เราลง/ฝากเองในเกมนี้ (ดูจากไพ่ที่หายจากมือเราไปอยู่บนโต๊ะ) */
    public final boolean[] mine = new boolean[52];
    private final boolean[] lastTable = new boolean[52];
    private int lastMine = -1;
    private boolean first = true;
    /** เห็นเกมนี้ตั้งแต่ต้น (รู้แน่ว่าเราลงอะไรไปแล้วบ้าง) */
    public boolean watchedStart;
    /** หัว: ใบแรกของกองทิ้ง และหัวถูกเก็บไปแล้วหรือยัง (จากป้าย 50 สีฟ้าบนจอ หรือจากที่จำไว้) */
    public int headCard = -1;
    public boolean headGone;
    /** จำนวนไพ่ในมือบอทแต่ละตัว (อ่านจากไพ่หลังเล็กข้างจอ) null = มองไม่เห็น */
    public int[] botCards;
    /** จำนวนบอทที่เห็นไพ่หลังเล็ก (แม้อ่านเลขไม่ได้) และที่เดาจากตอนแจกไพ่ (0 = ไม่รู้) */
    public int botCount, estBots;
    /** กติกา น็อคมืด / น็อคสี (คูณ 2) */
    public boolean darkSuit;

    /** โอกาสที่บอทจะเก็บใบเลขนี้ถ้าเก็บได้ (เริ่มที่ 0.8 แล้วปรับตามที่เห็นจริง) */
    public double pickProb(int card) {
        int r = card >> 2;
        return (picked[r] + 4.0) / (offered[r] * 0.25 + picked[r] + 5.0) * 0.8 + 0.2 * Math.min(1, (picked[r] + 1.0) / (offered[r] + 1.0));
    }

    /** ไพ่ในมือบอทรวมกัน = 52 − กองจั่ว − บนโต๊ะ/กองทิ้ง − มือเรา (-1 = ไม่รู้กองจั่ว) */
    public int oppTotal(int[] hand, int[] pile, java.util.List<int[]> melds) {
        if (botCards != null) { int t = 0; for (int b : botCards) t += b; return t; }
        if (deck < 0) return -1;
        int t = pile.length;
        for (int[] m : melds) t += m.length;
        return Math.max(0, 52 - deck - t - hand.length);
    }

    public void save(java.io.DataOutputStream o) throws java.io.IOException {
        o.writeInt(1);
        for (int i = 0; i < 13; i++) { o.writeInt(offered[i]); o.writeInt(picked[i]); }
        dirty = false;
    }

    public void load(java.io.DataInputStream in) throws java.io.IOException {
        if (in.readInt() != 1) return;
        for (int i = 0; i < 13; i++) { offered[i] = in.readInt(); picked[i] = in.readInt(); }
    }

    private static boolean has(int[] a, int c) {
        for (int x : a) if (x == c) return true;
        return false;
    }

    public void reset() {
        java.util.Arrays.fill(passed, false);
        java.util.Arrays.fill(mine, false);
        java.util.Arrays.fill(lastTable, false);
        lastMine = -1;
        watchedStart = true;
        headCard = -1;
        headGone = false;
        java.util.Arrays.fill(seen, false);
        java.util.Arrays.fill(oppPicked, false);
        java.util.Arrays.fill(oppDiscard, false);
        lastPile = new int[0];
        lastHand = new int[0];
        lastDeck = -1;
        games++;
    }

    public void update(int[] hand, int[] pile, java.util.List<int[]> melds, int deckNow) {
        int tableCards = pile.length;
        for (int[] m : melds) tableCards += m.length;
        // เกมใหม่: กองจั่วกลับมามากขึ้นชัดเจน หรือโต๊ะว่างแล้วในมือเต็ม
        boolean fresh = (deckNow >= 0 && lastDeck >= 0 && deckNow > lastDeck + 4)
                || (tableCards <= 1 && hand.length >= 7 && lastHand.length > 0 && lastHand.length <= 3);
        if (fresh) reset();
        if (first) { first = false; watchedStart = melds.isEmpty(); }
        if (fresh) estBots = 0;
        // ต้นเกม (โต๊ะยังว่าง): แจก 11 ใบ = เล่น 2 คน, แจก 7 ใบ = 3 หรือ 4 คน (กองจั่วเริ่ม 30 หรือ 23)
        if (melds.isEmpty() && pile.length <= 2 && hand.length >= 6) {
            if (hand.length >= 10) estBots = 1;
            else if (hand.length <= 8 && deckNow >= 0) estBots = deckNow >= 26 ? 2 : 3;
        }
        if (deckNow >= 0) { deck = deckNow; lastDeck = deckNow; }
        // หัว = ใบแรกของกองทิ้งตอนต้นเกม พอหายจากกอง = มีคนเก็บไปแล้ว
        if (headCard < 0 && melds.isEmpty() && pile.length >= 1 && watchedStart) headCard = pile[0];
        if (headCard >= 0 && !has(pile, headCard)) headGone = true;
        // ไพ่ที่เพิ่งขึ้นโต๊ะ: ถ้ามีใบจากมือเราไปด้วย = เราลง (รวมใบที่เก็บจากกอง)
        boolean[] onT = new boolean[52];
        for (int[] m : melds) for (int c : m) onT[c] = true;
        boolean fromMe = false;
        for (int c : lastHand) if (onT[c] && !lastTable[c] && !has(hand, c)) fromMe = true;
        if (fromMe) for (int c = 0; c < 52; c++) if (onT[c] && !lastTable[c]) mine[c] = true;
        System.arraycopy(onT, 0, lastTable, 0, 52);
        for (int c : pile) seen[c] = true;
        for (int[] m : melds) for (int c : m) seen[c] = true;
        // กองทิ้งหดจากท้าย = มีคนเก็บ: ถ้าไม่ได้เข้ามือเรา = บอทเก็บ
        if (pile.length < lastPile.length) {
            boolean prefix = true;
            for (int i = 0; i < pile.length; i++) if (pile[i] != lastPile[i]) { prefix = false; break; }
            lastMine = -1;
            if (prefix && !has(hand, lastPile[pile.length])) {
                for (int i = pile.length; i < lastPile.length; i++) if (!has(hand, lastPile[i])) oppPicked[lastPile[i]] = true;
                picked[lastPile[pile.length] >> 2]++;   // ใบที่บอทเลือกเก็บ (ใบล่างสุดที่หายไป)
                dirty = true;
            }
        }
        // กองทิ้งยาวขึ้น = มีคนทิ้ง: ถ้าใบนั้นเพิ่งออกจากมือเรา = เราทิ้ง ไม่งั้น = บอททิ้ง
        if (pile.length > lastPile.length) {
            boolean prefix = true;
            for (int i = 0; i < lastPile.length; i++) if (pile[i] != lastPile[i]) { prefix = false; break; }
            if (prefix)
                for (int i = lastPile.length; i < pile.length; i++) {
                    if (!has(lastHand, pile[i])) {
                        oppDiscard[pile[i]] = true;
                        // ใบที่เราทิ้งล่าสุดยังอยู่ใต้ใบนี้ = บอทไม่เก็บ
                        if (lastMine >= 0 && i > 0 && pile[i - 1] == lastMine) passed[lastMine] = true;
                        lastMine = -1;
                    } else { offered[pile[i] >> 2]++; dirty = true; lastMine = pile[i]; }   // เราทิ้งให้บอทเลือก
                }
        }
        lastPile = pile.clone();
        lastHand = hand.clone();
    }

    /** แต้มที่เราลงไปแล้วในเกมนี้ (รวมสเปโต +50 หัว +50) */
    public int myPoints() {
        int p = 0;
        for (int c = 0; c < 52; c++) if (mine[c]) p += CardGames.dummyValue(c);
        if (headCard >= 0 && mine[headCard]) p += 50;
        return p;
    }

    /** แต้มที่บอทลงไปแล้วรวมกัน */
    public int othersPoints(java.util.List<int[]> melds) {
        int p = 0;
        for (int[] m : melds) for (int c : m) if (!mine[c]) p += CardGames.dummyValue(c);
        if (headCard >= 0 && headGone && !mine[headCard]) p += 50;
        return p;
    }

    /** ดอกของไพ่ที่เราลงไปแล้ว (bit ต่อดอก) */
    public int mySuits() {
        int m = 0;
        for (int c = 0; c < 52; c++) if (mine[c]) m |= 1 << (c & 3);
        return m;
    }

    public boolean myLaidAny() {
        if (!watchedStart) return true;   // ไม่ได้ดูตั้งแต่ต้น: ถือว่าลงไปแล้ว (ไม่ลุ้นน็อคมืด)
        for (boolean b : mine) if (b) return true;
        return false;
    }

    /**
     * เดาไพ่ในมือบอท: น้ำหนักต่อใบ (1 = ปกติ) จากสิ่งที่บอททำ
     * บอททิ้งเลขไหน = ไม่มีคู่เลขนั้น · ไม่เก็บใบที่เราทิ้ง = ไม่มีคู่ใบนั้น · ใบที่ฝากบนโต๊ะได้ = บอทน่าจะฝากไปแล้ว
     * บอทเก็บใบไหน = สะสมใบแถวนั้น
     */
    public double[] inferWeights(java.util.List<int[]> melds) {
        double[] w = new double[52];
        for (int c = 0; c < 52; c++) {
            double x = 1;
            for (int o = 0; o < 52; o++) {
                if (o == c) continue;
                boolean sameR = (o >> 2) == (c >> 2), sameS = (o & 3) == (c & 3);
                int d = sameS ? Math.abs(sq(o) - sq(c)) : 99;
                if (oppDiscard[o]) { if (sameR) x *= 0.55; else if (d == 1) x *= 0.75; else if (d == 2) x *= 0.9; }
                if (passed[o]) { if (sameR) x *= 0.7; else if (d == 1) x *= 0.8; else if (d == 2) x *= 0.9; }
                if (oppPicked[o] && (sameR || d <= 2)) x *= 1.3;
            }
            for (int[] m : melds) if (CardGames.canLayPublic(c, m)) { x *= 0.6; break; }
            w[c] = Math.max(0.15, Math.min(3, x));
        }
        return w;
    }

    private static int sq(int c) {
        int r = c >> 2;
        return r == 12 ? 0 : r + 1;
    }

    public int unseenCount(int[] hand) {
        int n = 0;
        for (int c = 0; c < 52; c++) if (!seen[c] && !has(hand, c)) n++;
        return n;
    }
}
