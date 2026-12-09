package th.top.hakhos;

/** จับคู่กลุ่มสีหมากกับฝั่ง: ฝั่งเรา = กลุ่มที่อยู่ล่างของจอเสมอ แล้วจำสีไว้ใช้ตลอดเกม */
public final class SideMapper {
    private float[] refMine, refOpp;

    public void reset() {
        refMine = null;
        refOpp = null;
    }

    public int[] map(Scanner.Scan sc) {
        float[][] cen = new float[2][];
        int[] lab = Scanner.cluster(sc, cen, refMine, refOpp); // กลุ่ม 0 เริ่มจากสีฝั่งเรา
        int[] gr = new int[2];
        for (int i = 0; i < 64; i++) if (lab[i] >= 0 && sc.green[i]) gr[lab[i]]++;
        int[] b = new int[64];
        double[] rowSum = new double[2];
        int[] n = new int[2];
        int[] minRow = {9, 9}, maxRow = {-1, -1};
        for (int i = 0; i < 64; i++) {
            if (lab[i] < 0) continue;
            int r = i >> 3, k = lab[i];
            rowSum[k] += r;
            n[k]++;
            minRow[k] = Math.min(minRow[k], r);
            maxRow[k] = Math.max(maxRow[k], r);
        }
        if (cen[1] != null) {
            boolean startPos = n[0] == 12 && n[1] == 12
                    && ((minRow[0] >= 5 && maxRow[1] <= 2) || (minRow[1] >= 5 && maxRow[0] <= 2));
            boolean mineIs0;
            if (gr[0] != gr[1]) {
                mineIs0 = gr[0] > gr[1]; // เกมวาดกรอบเขียวรอบหมากเราเท่านั้น
            } else if (refMine == null || refOpp == null || startPos) {
                mineIs0 = rowSum[0] / n[0] > rowSum[1] / n[1];
            } else {
                mineIs0 = Scanner.dist(cen[0], refMine) + Scanner.dist(cen[1], refOpp)
                        <= Scanner.dist(cen[1], refMine) + Scanner.dist(cen[0], refOpp);
            }
            if (Scanner.dist(cen[0], cen[1]) > 60) { // จำสีเฉพาะตอนแยกได้ชัด
                refMine = mineIs0 ? cen[0] : cen[1];
                refOpp = mineIs0 ? cen[1] : cen[0];
            }
            for (int i = 0; i < 64; i++) {
                if (lab[i] < 0) continue;
                b[i] = ((lab[i] == 0) == mineIs0) ? 1 : -1;
            }
        } else {
            boolean mine = (refMine != null && refOpp != null)
                    ? Scanner.dist(cen[0], refMine) <= Scanner.dist(cen[0], refOpp)
                    : n[0] > 0 && rowSum[0] / n[0] >= 3.5;
            for (int i = 0; i < 64; i++) if (lab[i] >= 0) b[i] = mine ? 1 : -1;
        }
        return b;
    }
}
