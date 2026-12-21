package th.top.hakhos;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * เรียนนิสัยบอทของเกมโป๊กเกอร์จากมือที่เล่นจริง
 * - ขนาดเงินที่บอทลง (แบ่งเป็นช่อง) กับไพ่ที่บอทเปิดจริงตอนโชว์ → ปรับว่าเงินขนาดนั้นแปลว่าไพ่ดีแค่ไหน
 * - บอทหมอบบ่อยแค่ไหนเมื่อเจอเราเดิมพัน
 * บันทึกลงไฟล์ เล่นต่อวันหลังก็จำได้
 */
public final class PokerLearn {
    /** ช่องเงินที่ลง: 0 ตามบลายด์, 1–3 เพิ่มก่อนเปิดไพ่กลาง (2.5/4/8 เท่า), 4–7 หลังเปิด (≤1/3, ≤2/3, ≤1, >1 เท่ากอง) */
    public static final int NB = 8;
    /** ค่าเริ่มต้น: บอทที่ลงช่องนี้ถือไพ่เริ่มในท็อปกี่ส่วน */
    public static final double[] PRIOR = {1.0, 0.25, 0.15, 0.08, 0.6, 0.38, 0.22, 0.12};
    public static final String[] NAME = {"ตามบลายด์", "เพิ่ม 2.5 เท่า", "เพิ่ม 4 เท่า", "เพิ่ม 8 เท่า+",
            "ลง ≤1/3 กอง", "ลง ≤2/3 กอง", "ลง ≤เต็มกอง", "ลงเกินกอง"};
    private static final int K = 4, MAXOBS = 200;

    @SuppressWarnings("unchecked")
    private final List<Float>[] obs = new List[NB];
    public int folds, faced, shows, hands;

    // มือที่กำลังเล่น
    private int handNo = Integer.MIN_VALUE;
    private final int[] seatBuckets = new int[12];   // ที่นั่ง → ช่องเงินที่เห็นในมือนี้ (bit)
    private int shownSeats;                          // ที่นั่งที่เรียนจากการโชว์ไพ่แล้วในมือนี้
    private int betStreet = -1, activeAtBet = -1, minActive = 99;

    public PokerLearn() {
        for (int i = 0; i < NB; i++) obs[i] = new ArrayList<>();
    }

    public static int bucket(int street, double x) {
        if (street == 0) return x >= 8 ? 3 : x >= 4 ? 2 : x >= 2.5 ? 1 : 0;
        return x > 1.0 ? 7 : x > 0.66 ? 6 : x > 0.33 ? 5 : 4;
    }

    /** ที่นั่งจากมุมรอบกลางโต๊ะ (12 ช่อง ช่องละ 30°) ใช้ทั้งกับเงินที่ลงและไพ่คว่ำ/ไพ่ที่เปิด */
    public static int seat(float x, float y, float cx, float cy) {
        double a = Math.atan2(y - cy, x - cx);
        int s = (int) Math.round(a / (Math.PI / 6));
        return ((s % 12) + 12) % 12;
    }

    public int count(int b) {
        return obs[b].size();
    }

    /** บอทที่ลงช่องนี้ถือไพ่ในท็อปกี่ส่วน: ค่าเริ่มต้นผสมกับที่เห็นจริง (ยิ่งเห็นเยอะยิ่งเชื่อที่เห็น) */
    public double top(int b) {
        int n = obs[b].size();
        if (n == 0) return PRIOR[b];
        List<Float> s = new ArrayList<>(obs[b]);
        Collections.sort(s);
        double q = s.get(Math.min(n - 1, (int) Math.floor(n * 0.85)));   // 85% ของมือที่เปิดมาอยู่ในช่วงนี้
        double t = (PRIOR[b] * K + q * n) / (K + n);
        return Math.max(0.03, Math.min(1, t));
    }

    /** บอทหมอบเมื่อเจอเราเดิมพัน (ยังไม่พอ = -1) */
    public double foldRate() {
        return faced >= 8 ? folds / (double) faced : -1;
    }

    public void newHandIfNeeded(int no) {
        if (no == handNo) return;
        finishBet();
        handNo = no;
        java.util.Arrays.fill(seatBuckets, 0);
        shownSeats = 0;
        hands++;
    }

    public void sawBet(int seat, int b) {
        seatBuckets[seat] |= 1 << b;
    }

    /** เปิดไพ่โชว์: บอทที่นั่ง seat ถือ c1 c2 → ทุกช่องเงินที่มันลงในมือนี้ได้ข้อมูลเพิ่ม */
    public boolean showdown(int seat, int c1, int c2) {
        if ((shownSeats & (1 << seat)) != 0) return false;
        shownSeats |= 1 << seat;
        float pct = (float) (PokerEval.preflopTop(c1, c2) / 100.0);
        boolean any = false;
        for (int b = 1; b < NB; b++)
            if ((seatBuckets[seat] & (1 << b)) != 0) {
                obs[b].add(pct);
                if (obs[b].size() > MAXOBS) obs[b].remove(0);
                any = true;
            }
        if (any) shows++;
        return any;
    }

    /** เราเดิมพัน/เพิ่ม (หลังเปิดไพ่กลาง): จำจำนวนบอทที่ยังเล่นตอนนั้น */
    public void ourBet(int street, int active) {
        if (betStreet == street || active <= 0) return;
        finishBet();
        betStreet = street;
        activeAtBet = active;
        minActive = active;
    }

    /** ระหว่างรอบเดิมพันเดียวกัน: บอทที่เหลือ (หมอบไป = ลดลง) */
    public void active(int street, int active) {
        if (betStreet < 0) return;
        if (street != betStreet) { finishBet(); return; }
        if (active >= 0) minActive = Math.min(minActive, active);
    }

    private void finishBet() {
        if (betStreet >= 0 && activeAtBet > 0) {
            faced += activeAtBet;
            folds += Math.max(0, activeAtBet - Math.max(0, minActive));
        }
        betStreet = -1;
        activeAtBet = -1;
        minActive = 99;
    }

    public void save(File f) {
        try (FileWriter w = new FileWriter(f)) {
            w.write(folds + " " + faced + " " + shows + " " + hands + "\n");
            for (int b = 0; b < NB; b++) {
                StringBuilder sb = new StringBuilder();
                for (float v : obs[b]) sb.append(v).append(' ');
                w.write(sb.toString().trim() + "\n");
            }
        } catch (Exception ignored) {
        }
    }

    public void load(File f) {
        if (!f.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            String[] h = r.readLine().trim().split(" ");
            folds = Integer.parseInt(h[0]);
            faced = Integer.parseInt(h[1]);
            shows = Integer.parseInt(h[2]);
            hands = Integer.parseInt(h[3]);
            for (int b = 0; b < NB; b++) {
                String ln = r.readLine();
                obs[b].clear();
                if (ln == null || ln.trim().isEmpty()) continue;
                for (String t : ln.trim().split(" ")) obs[b].add(Float.parseFloat(t));
            }
        } catch (Exception ignored) {
        }
    }

    public void reset() {
        for (List<Float> o : obs) o.clear();
        folds = faced = shows = hands = 0;
    }
}
