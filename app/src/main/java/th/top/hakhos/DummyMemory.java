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
            if (prefix)
                for (int i = pile.length; i < lastPile.length; i++) if (!has(hand, lastPile[i])) oppPicked[lastPile[i]] = true;
        }
        // กองทิ้งยาวขึ้น = มีคนทิ้ง: ถ้าใบนั้นเพิ่งออกจากมือเรา = เราทิ้ง ไม่งั้น = บอททิ้ง
        if (pile.length > lastPile.length) {
            boolean prefix = true;
            for (int i = 0; i < lastPile.length; i++) if (pile[i] != lastPile[i]) { prefix = false; break; }
            if (prefix)
                for (int i = lastPile.length; i < pile.length; i++) if (!has(lastHand, pile[i])) oppDiscard[pile[i]] = true;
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
