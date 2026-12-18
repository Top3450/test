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

    /** โอกาสที่บอทจะเก็บใบเลขนี้ถ้าเก็บได้ (เริ่มที่ 0.8 แล้วปรับตามที่เห็นจริง) */
    public double pickProb(int card) {
        int r = card >> 2;
        return (picked[r] + 4.0) / (offered[r] * 0.25 + picked[r] + 5.0) * 0.8 + 0.2 * Math.min(1, (picked[r] + 1.0) / (offered[r] + 1.0));
    }

    /** ไพ่ในมือบอทรวมกัน = 52 − กองจั่ว − บนโต๊ะ/กองทิ้ง − มือเรา (-1 = ไม่รู้กองจั่ว) */
    public int oppTotal(int[] hand, int[] pile, java.util.List<int[]> melds) {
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
        if (deckNow >= 0) { deck = deckNow; lastDeck = deckNow; }
        for (int c : pile) seen[c] = true;
        for (int[] m : melds) for (int c : m) seen[c] = true;
        // กองทิ้งหดจากท้าย = มีคนเก็บ: ถ้าไม่ได้เข้ามือเรา = บอทเก็บ
        if (pile.length < lastPile.length) {
            boolean prefix = true;
            for (int i = 0; i < pile.length; i++) if (pile[i] != lastPile[i]) { prefix = false; break; }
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
                    if (!has(lastHand, pile[i])) oppDiscard[pile[i]] = true;
                    else { offered[pile[i] >> 2]++; dirty = true; }   // เราทิ้งให้บอทเลือก
                }
        }
        lastPile = pile.clone();
        lastHand = hand.clone();
    }

    public int unseenCount(int[] hand) {
        int n = 0;
        for (int c = 0; c < 52; c++) if (!seen[c] && !has(hand, c)) n++;
        return n;
    }
}
