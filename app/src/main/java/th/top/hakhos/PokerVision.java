package th.top.hakhos;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * หาไพ่หงายบนจอเองโดยไม่ต้องจำเกมก่อน: หาพื้นขาวของหน้าไพ่ แล้วอ่านมุมไพ่ (ตัวเลข + ดอกที่อยู่ใต้หรือข้างตัวเลข)
 * ตัวเลขเทียบกับตัวอักษรหลายแบบที่วาดไว้ ดอกแยกด้วยสี (แดง/ดำ หรือ 4 สี) แล้วเทียบรูปทรง
 */
public final class PokerVision {
    /** วาดข้อความเป็นภาพขาวดำ: คืน mask ขนาด wh[0] x wh[1] (true = หมึก) */
    public interface Renderer {
        boolean[] render(String text, int font, float deg, int[] wh);
    }

    public static final int GW = 14, GH = 20;
    private static final String[] RANK_TXT = {"2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A"};
    private static final int BLACK = 1, RED = 2, BLUE = 3, GREEN = 4, OTHER = 5;

    public static final class Card {
        public int rank, suit;
        public float x, y, w, h;          // กรอบมุมไพ่ (ตัวเลข + ดอก) พิกัดจอ
        public float score;
        public boolean hand;
        boolean flip;
        int alt = -1;        // ดอกสำรอง (สีเดียวกัน) ถ้าดอกแรกซ้ำกับใบที่อ่านได้แล้ว
        float[] lf;          // ลักษณะตัวเลข (ไว้จำแบบอักษรของเกมนี้เมื่อมั่นใจ)
        float la;
        int lh;
        boolean sure;

        public int card() {
            return rank * 4 + suit;
        }
    }

    public static final class Read {
        public final List<Card> hand = new ArrayList<>(), board = new ArrayList<>(), all = new ArrayList<>();
        public int whiteAreas, blobs, pairs, rankOk;
        public final List<int[]> areas = new ArrayList<>();   // พื้นขาวที่คิดว่าเป็นหน้าไพ่ (x, y, w, h)
    }

    private static final class Tmpl {
        int label, holes;
        boolean flip;      // มุมล่างขวาของไพ่ (ตัวเลขกลับหัว ดอกอยู่บน)
        float[][] part;    // ส่วนซ้ายของตัวอักษร (ไพ่ใบถัดไปบังด้านขวา) ไว้เดาส่วนที่หาย
        float[] partAsp;
        int[] partHoles;
        float[] f;
        float aspect;
    }

    private final List<Tmpl> rankT = new ArrayList<>(), suitT = new ArrayList<>(), digitT = new ArrayList<>();
    /** ตัวเลขที่จำจากเกมนี้เอง (อ่านมั่นใจมาก) ใช้คู่กับแม่แบบ ทำให้อ่านเกมนี้แม่นขึ้นเรื่อย ๆ */
    private final List<Tmpl> learned = new ArrayList<>();
    /** รูปดอกของเกมนี้ที่รู้คำตอบแล้ว */
    private final List<Tmpl> learnedSuit = new ArrayList<>();
    public float learnMax = 0f, learnMargin = 0.10f;   // ปิดไว้: ทดสอบแล้วไม่ช่วย
    public boolean learnChanged;
    public float rankMax = 0.40f, suitMax = 0.45f, totalMax = 0.52f;

    public boolean ready() {
        return !rankT.isEmpty();
    }

    /** สร้างแม่แบบ: ตัวเลขจาก renderer (หลายฟอนต์ หลายมุมเอียง) ดอกจากรูปทรงเรขาคณิต */
    public void build(Renderer r, int fonts) {
        float[] degs = {0, -8, 8, -15, 15};
        int[] wh = new int[2];
        for (int f = 0; f < fonts; f++)
            for (float d : degs)
                for (int k = 0; k < 13; k++) {
                    boolean[] m = r.render(RANK_TXT[k], f, d, wh);
                    Tmpl t = tmpl(k, m, wh[0], wh[1]);
                    if (t != null) rankT.add(t);
                }
        for (int s = 0; s < 4; s++)
            for (float d : degs) {
                int n = 64;
                boolean[] m = suitShape(s, d, n);
                Tmpl t = tmpl(s, m, n, n);
                if (t != null) suitT.add(t);
            }
        // ตัวเลขบนกองจั่ว (ไพ่ที่เหลือ)
        for (int f = 0; f < fonts; f++)
            for (int k = 0; k <= 9; k++) {
                boolean[] m = r.render(String.valueOf(k), f, 0, wh);
                Tmpl t = tmpl(k, m, wh[0], wh[1]);
                if (t != null) digitT.add(t);
            }
        // มุมล่างขวา (กลับหัว): อ่านไพ่ที่เห็นแค่ครึ่งล่างได้
        float[] flips = {180, 172, 188};
        for (int f = 0; f < fonts; f++)
            for (float d : flips)
                for (int k = 0; k < 13; k++) {
                    boolean[] m = r.render(RANK_TXT[k], f, d, wh);
                    Tmpl t = tmpl(k, m, wh[0], wh[1]);
                    if (t != null) { t.flip = true; rankT.add(t); }
                }
        for (int s = 0; s < 4; s++)
            for (float d : flips) {
                boolean[] m = suitShape(s, d, 64);
                Tmpl t = tmpl(s, m, 64, 64);
                if (t != null) { t.flip = true; suitT.add(t); }
            }
    }

    private static Tmpl tmpl(int label, boolean[] m, int w, int h) {
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if (m[y * w + x]) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
        if (x1 < 0) return null;
        Tmpl t = new Tmpl();
        t.label = label;
        t.f = grid(m, w, x0, y0, x1 - x0 + 1, y1 - y0 + 1);
        t.aspect = (x1 - x0 + 1) / (float) (y1 - y0 + 1);
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        boolean[] c = new boolean[bw * bh];
        for (int y = 0; y < bh; y++) for (int x = 0; x < bw; x++) c[y * bw + x] = m[(y0 + y) * w + x0 + x];
        t.holes = holes(c, bw, bh);
        if (!PARTIAL) return t;
        // ตัวอักษรที่ถูกบังด้านขวา: เหลือให้เห็น 1/2, 2/3, 4/5 ของความกว้าง
        t.part = new float[PF.length][];
        t.partAsp = new float[PF.length];
        t.partHoles = new int[PF.length];
        for (int i = 0; i < PF.length; i++) {
            int cw = Math.max(1, Math.round(bw * PF[i]));
            t.part[i] = grid(m, w, x0, y0, cw, bh);
            t.partAsp[i] = cw / (float) bh;
            boolean[] pc = new boolean[cw * bh];
            for (int y = 0; y < bh; y++) for (int x = 0; x < cw; x++) pc[y * cw + x] = c[y * bw + x];
            t.partHoles[i] = holes(pc, cw, bh);
        }
        return t;
    }

    public static boolean PARTIAL = true;
    private static final float[] PF = {0.5f, 0.67f, 0.8f};
    public float partPenalty = 0.06f;

    /** ระยะกับแม่แบบ: เทียบทั้งตัว หรือเทียบเฉพาะส่วนซ้ายที่เห็น (แล้วเดาส่วนที่ถูกบัง) */
    private float distAny(float[] a, float asp, int holes, Tmpl t, boolean allowPart) {
        float d = dist(a, asp, holes, t);
        if (!allowPart || t.part == null) return d;
        for (int i = 0; i < PF.length; i++) {
            float s = 0;
            float[] f = t.part[i];
            for (int k = 0; k < a.length; k++) s += Math.abs(a[k] - f[k]);
            float pd = s / a.length + 0.25f * Math.abs((float) Math.log(asp / t.partAsp[i])) + 0.12f * Math.abs(holes - t.partHoles[i]) + partPenalty;
            if (pd < d) d = pd;
        }
        return d;
    }

    /** จำนวนรูในตัวอักษร (0, 6, 8, 9, A, Q มีรู) ไม่นับรูเล็กมาก */
    static int holes(boolean[] m, int w, int h) {
        int[] lab = new int[w * h];
        int[] st = new int[w * h];
        int minArea = Math.max(2, w * h / 60), n = 0, id = 0;
        for (int i = 0; i < m.length; i++) {
            if (m[i] || lab[i] != 0) continue;
            id++;
            int sp = 0, cnt = 0;
            boolean border = false;
            st[sp++] = i;
            lab[i] = id;
            while (sp > 0) {
                int c = st[--sp];
                cnt++;
                int x = c % w, y = c / w;
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) border = true;
                if (x > 0 && !m[c - 1] && lab[c - 1] == 0) { lab[c - 1] = id; st[sp++] = c - 1; }
                if (x < w - 1 && !m[c + 1] && lab[c + 1] == 0) { lab[c + 1] = id; st[sp++] = c + 1; }
                if (y > 0 && !m[c - w] && lab[c - w] == 0) { lab[c - w] = id; st[sp++] = c - w; }
                if (y < h - 1 && !m[c + w] && lab[c + w] == 0) { lab[c + w] = id; st[sp++] = c + w; }
            }
            if (!border && cnt >= minArea) n++;
        }
        return n;
    }

    /** ย่อ mask ในกรอบ (bx,by,bw,bh) เป็นตาราง GW x GH แบบเฉลี่ยพื้นที่ */
    private static float[] grid(boolean[] m, int stride, int bx, int by, int bw, int bh) {
        float[] g = new float[GW * GH];
        float[] cnt = new float[GW * GH];
        for (int y = 0; y < bh; y++) {
            int gy = Math.min(GH - 1, y * GH / bh);
            for (int x = 0; x < bw; x++) {
                int gx = Math.min(GW - 1, x * GW / bw);
                cnt[gy * GW + gx]++;
                if (m[(by + y) * stride + bx + x]) g[gy * GW + gx]++;
            }
        }
        for (int i = 0; i < g.length; i++) g[i] = cnt[i] > 0 ? g[i] / cnt[i] : 0;
        if (!BLUR) return g;
        // เบลอเล็กน้อย: ความหนาเส้น/ตำแหน่งที่ต่างกันนิดหน่อยระหว่างฟอนต์ไม่ทำให้ห่างกันมาก
        float[] o = new float[g.length];
        for (int y = 0; y < GH; y++)
            for (int x = 0; x < GW; x++) {
                float sum = 0, wsum = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= GW || ny >= GH) continue;
                        float wt = (dx == 0 && dy == 0) ? 2f : 1f;
                        sum += g[ny * GW + nx] * wt;
                        wsum += wt;
                    }
                o[y * GW + x] = sum / wsum;
            }
        return o;
    }

    public static boolean BLUR = true, FAR = true;
    public static List<String> DBG;
    public static List<Object[]> CAPT;

    /** เพิ่มแบบตัวเลขของเกมที่รู้คำตอบแล้ว (ใช้สร้างชุดแบบอักษรติดแอพ) */
    public void addLearnedSuit(int label, float[] f, float aspect, int holes, boolean flip) {
        Tmpl t = new Tmpl();
        t.label = label;
        t.f = f;
        t.aspect = aspect;
        t.holes = holes;
        t.flip = flip;
        learnedSuit.add(t);
    }

    public void addLearned(int label, float[] f, float aspect, int holes) {
        Tmpl t = new Tmpl();
        t.label = label;
        t.f = f;
        t.aspect = aspect;
        t.holes = holes;
        learned.add(t);
    }

    private static float dist(float[] a, float aspA, int holes, Tmpl t) {
        float s = 0;
        for (int i = 0; i < a.length; i++) s += Math.abs(a[i] - t.f[i]);
        return s / a.length + 0.25f * Math.abs((float) Math.log(aspA / t.aspect)) + 0.12f * Math.abs(holes - t.holes);
    }

    /** รูปดอก: 0♠ 1♥ 2♦ 3♣ ในตาราง n x n หมุน deg องศา */
    public static boolean[] suitShape(int s, float deg, int n) {
        boolean[] m = new boolean[n * n];
        double a = Math.toRadians(-deg), ca = Math.cos(a), sa = Math.sin(a);
        for (int py = 0; py < n; py++)
            for (int px = 0; px < n; px++) {
                double u = (px + 0.5) / n * 2.4 - 1.2, v = (py + 0.5) / n * 2.4 - 1.2;
                double x = u * ca - v * sa, y = u * sa + v * ca;
                m[py * n + px] = inSuit(s, x, y);
            }
        return m;
    }

    private static boolean inCircle(double x, double y, double cx, double cy, double r) {
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r;
    }

    private static boolean inSuit(int s, double x, double y) {
        switch (s) {
            case 2:   // ข้าวหลามตัด
                return Math.abs(x) / 0.75 + Math.abs(y) <= 1;
            case 1:   // หัวใจ: ปลายแหลมด้านล่าง
                if (inCircle(x, y, -0.45, -0.38, 0.5) || inCircle(x, y, 0.45, -0.38, 0.5)) return true;
                return y >= -0.38 && y <= 1 && Math.abs(x) <= 0.93 * (1 - y) / 1.38;
            case 0:   // โพดำ: ปลายแหลมด้านบน + ก้าน
                if (inCircle(x, y, -0.45, 0.12, 0.47) || inCircle(x, y, 0.45, 0.12, 0.47)) return true;
                if (y >= -1 && y <= 0.12 && Math.abs(x) <= 0.92 * (y + 1) / 1.12) return true;
                return y >= 0.3 && y <= 1 && Math.abs(x) <= 0.09 + 0.26 * (y - 0.3) / 0.7;
            default:  // ดอกจิก: 3 วงกลม + ก้าน
                if (inCircle(x, y, 0, -0.5, 0.42) || inCircle(x, y, -0.5, 0.12, 0.42) || inCircle(x, y, 0.5, 0.12, 0.42)
                        || inCircle(x, y, 0, -0.05, 0.25)) return true;
                return y >= 0.2 && y <= 1 && Math.abs(x) <= 0.08 + 0.27 * (y - 0.2) / 0.8;
        }
    }

    private void learn(Card c) {
        int n = 0;
        for (Tmpl t : learned) {
            if (t.label != c.rank) continue;
            n++;
            if (dist(c.lf, c.la, c.lh, t) < 0.06f) return;   // มีแบบนี้แล้ว
        }
        if (n >= 6) return;
        Tmpl t = new Tmpl();
        t.label = c.rank;
        t.f = c.lf;
        t.aspect = c.la;
        t.holes = c.lh;
        learned.add(t);
        learnChanged = true;
    }

    public int learnedCount() {
        return learned.size();
    }

    public void clearLearned() {
        learned.clear();
        learnChanged = true;
    }

    public void save(java.io.DataOutputStream o) throws java.io.IOException {
        o.writeInt(learned.size());
        for (Tmpl t : learned) writeT(o, t);
        o.writeInt(learnedSuit.size());
        for (Tmpl t : learnedSuit) {
            writeT(o, t);
            o.writeBoolean(t.flip);
        }
    }

    private static void writeT(java.io.DataOutputStream o, Tmpl t) throws java.io.IOException {
        o.writeByte(t.label);
        o.writeByte(t.holes);
        o.writeFloat(t.aspect);
        for (float v : t.f) o.writeByte(Math.round(v * 255) - 128);
    }

    public void load(java.io.DataInputStream in) throws java.io.IOException {
        learned.clear();
        learnedSuit.clear();
        int n = in.readInt();
        for (int i = 0; i < n; i++) learned.add(readT(in));
        try {
            int m = in.readInt();
            for (int i = 0; i < m; i++) {
                Tmpl t = readT(in);
                t.flip = in.readBoolean();
                learnedSuit.add(t);
            }
        } catch (java.io.EOFException ignored) {
        }
    }

    private static Tmpl readT(java.io.DataInputStream in) throws java.io.IOException {
        Tmpl t = new Tmpl();
        t.label = in.readByte();
        t.holes = in.readByte();
        t.aspect = in.readFloat();
        t.f = new float[GW * GH];
        for (int j = 0; j < t.f.length; j++) t.f[j] = (in.readByte() + 128) / 255f;
        return t;
    }

    /**
     * จำนวนไพ่ที่เหลือในกองจั่ว: ไพ่หลังสีแดงที่ใหญ่ที่สุดที่มีตัวเลข ไม่เจอ = -1
     */
    public int readDeck(BoardReader.Pixels P, int fl, int ft, int fw, int fh) {
        int best = -1, area = 0;
        for (int[] b : readBacks(P, fl, ft, fw, fh)) if (b[2] * b[3] > area) { area = b[2] * b[3]; best = b[4]; }
        return best;
    }

    /**
     * ไพ่หลังสีแดงที่มีตัวเลขสีขาวทุกใบบนจอ: กองจั่ว (ใหญ่ ขนาดไพ่) และไพ่หลังเล็กข้างจอ = จำนวนไพ่ในมือบอท
     * คืน {x, y, w, h, ตัวเลข}
     */
    public List<int[]> readBacks(BoardReader.Pixels P, int fl, int ft, int fw, int fh) {
        List<int[]> out = new ArrayList<>();
        if (digitT.isEmpty() || fw < 40 || fh < 40) return out;
        final int st = 3;
        int gw = fw / st, gh = fh / st;
        boolean[] red = new boolean[gw * gh];
        for (int gy = 0; gy < gh; gy++)
            for (int gx = 0; gx < gw; gx++) {
                int c = P.rgb(fl + gx * st + 1, ft + gy * st + 1), r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                red[gy * gw + gx] = r >= 160 && g <= 110 && b <= 110 && r - g >= 80;
            }
        int[] lab = new int[gw * gh], stack = new int[gw * gh];
        int nl = 0;
        for (int i = 0; i < red.length; i++) {
            if (!red[i] || lab[i] != 0) continue;
            nl++;
            int sp = 0, cnt = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            stack[sp++] = i;
            lab[i] = nl;
            while (sp > 0) {
                int c = stack[--sp];
                cnt++;
                int cx = c % gw, cy = c / gw;
                if (cx < x0) x0 = cx;
                if (cx > x1) x1 = cx;
                if (cy < y0) y0 = cy;
                if (cy > y1) y1 = cy;
                if (cx > 0 && red[c - 1] && lab[c - 1] == 0) { lab[c - 1] = nl; stack[sp++] = c - 1; }
                if (cx < gw - 1 && red[c + 1] && lab[c + 1] == 0) { lab[c + 1] = nl; stack[sp++] = c + 1; }
                if (cy > 0 && red[c - gw] && lab[c - gw] == 0) { lab[c - gw] = nl; stack[sp++] = c - gw; }
                if (cy < gh - 1 && red[c + gw] && lab[c + gw] == 0) { lab[c + gw] = nl; stack[sp++] = c + gw; }
            }
            int bw = (x1 - x0 + 1) * st, bh = (y1 - y0 + 1) * st;
            float asp = bw / (float) bh;
            if (bh < 24 || asp < 0.5f || asp > 1.0f || cnt * 9 < bw * bh * 0.4f) continue;
            int v = digitsIn(P, fl + x0 * st, ft + y0 * st, bw, bh);
            if (v >= 0) out.add(new int[]{fl + x0 * st, ft + y0 * st, bw, bh, v});
        }
        return out;
    }

    /** อ่านตัวเลขสีขาว 1–2 หลักในกรอบ (บนพื้นแดง) ลองหลายระดับความขาว เลือกที่ตรงแบบที่สุด ไม่ได้ = -1 */
    private int digitsIn(BoardReader.Pixels P, int ax, int ay, int aw, int ah) {
        float[] sc = new float[1];
        int best = -1;
        float bs = 1e9f;
        for (int thr : new int[]{200, 160}) {
            int v = digitsIn(P, ax, ay, aw, ah, thr, sc);
            if (v >= 0 && sc[0] < bs) { bs = sc[0]; best = v; }
        }
        return best;
    }

    private int digitsIn(BoardReader.Pixels P, int ax, int ay, int aw, int ah, int thr, float[] score) {
        boolean[] wm = new boolean[aw * ah];
        for (int y = 0; y < ah; y++)
            for (int x = 0; x < aw; x++) {
                int c = P.rgb(ax + x, ay + y);
                wm[y * aw + x] = Math.min((c >> 16) & 255, Math.min((c >> 8) & 255, c & 255)) >= thr;
            }
        int[] id = new int[aw * ah];
        List<int[]> blobs = new ArrayList<>();   // x0,y0,x1,y1,id
        int nid = 0;
        int[] st2 = new int[aw * ah];
        for (int i = 0; i < wm.length; i++) {
            if (!wm[i] || id[i] != 0) continue;
            nid++;
            int sp = 0, x0 = aw, y0 = ah, x1 = 0, y1 = 0, cnt = 0;
            st2[sp++] = i;
            id[i] = nid;
            while (sp > 0) {
                int c = st2[--sp];
                cnt++;
                int cx = c % aw, cy = c / aw;
                if (cx < x0) x0 = cx;
                if (cx > x1) x1 = cx;
                if (cy < y0) y0 = cy;
                if (cy > y1) y1 = cy;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx, ny = cy + dy;
                        if (nx < 0 || ny < 0 || nx >= aw || ny >= ah) continue;
                        int j = ny * aw + nx;
                        if (wm[j] && id[j] == 0) { id[j] = nid; st2[sp++] = j; }
                    }
            }
            int bh = y1 - y0 + 1;
            // ตัวเลขต้องอยู่ข้างใน ไม่แตะขอบกรอบ (กันมุมขอบขาวของไพ่)
            if (bh >= ah * 0.18f && bh <= ah * 0.75f && cnt >= 12 && x0 > 0 && y0 > 0 && x1 < aw - 1 && y1 < ah - 1) blobs.add(new int[]{x0, y0, x1, y1, nid});
        }
        if (blobs.isEmpty() || blobs.size() > 2) return -1;
        Collections.sort(blobs, (p, q) -> p[0] - q[0]);
        int val = 0;
        float tot = 0;
        for (int[] b : blobs) {
            int bw = b[2] - b[0] + 1, bh = b[3] - b[1] + 1;
            boolean[] m = new boolean[bw * bh];
            for (int y = 0; y < bh; y++)
                for (int x = 0; x < bw; x++) m[y * bw + x] = id[(b[1] + y) * aw + b[0] + x] == b[4];
            float[] f = grid(m, bw, 0, 0, bw, bh);
            int hl = holes(m, bw, bh);
            float asp = bw / (float) bh, bd = 1e9f;
            int dg = -1;
            for (Tmpl t : digitT) {
                float d = dist(f, asp, hl, t);
                if (d < bd) { bd = d; dg = t.label; }
            }
            if (bd > 0.45f) return -1;
            val = val * 10 + dg;
            tot += bd;
        }
        score[0] = tot / blobs.size();
        return val;
    }

    /**
     * ใบหัว: เกมแปะป้าย "50" สีฟ้าเฉียงที่มุมซ้ายล่างของหน้าไพ่ ดูใต้มุมตัวเลขของไพ่บนโต๊ะแต่ละใบ คืนรหัสไพ่ หรือ -1
     */
    public static int headCard(BoardReader.Pixels P, List<Card> cards) {
        int best = -1;
        float bf = 0.05f;
        for (Card c : cards) {
            int x0 = Math.round(c.x - 0.1f * c.h), x1 = Math.round(c.x + 0.4f * c.h);
            int y0 = Math.round(c.y + 0.75f * c.h), y1 = Math.round(c.y + 1.5f * c.h);
            int n = 0, tot = 0;
            for (int y = y0; y < y1; y += 2)
                for (int x = x0; x < x1; x += 2) {
                    int p = P.rgb(x, y), r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                    tot++;
                    if (b >= 150 && b - r >= 60 && b - g >= 15 && !(g >= 200 && r < 120)) n++;
                }
            float f = tot > 0 ? n / (float) tot : 0;
            if (f > bf) { bf = f; best = c.card(); }
        }
        return best;
    }

    /**
     * ป้าย "50" สีฟ้าบนไพ่ (เกมใช้บอกใบหัว) คืน {x, y, w, h} ของป้าย
     */
    public static List<int[]> readRibbons(BoardReader.Pixels P, int fl, int ft, int fw, int fh) {
        List<int[]> out = new ArrayList<>();
        final int st = 2;
        int gw = fw / st, gh = fh / st;
        if (gw < 4 || gh < 4) return out;
        boolean[] m = new boolean[gw * gh];
        for (int gy = 0; gy < gh; gy++)
            for (int gx = 0; gx < gw; gx++) {
                int c = P.rgb(fl + gx * st, ft + gy * st), r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                // ฟ้า แต่ไม่ใช่ฟ้าสดของกรอบที่แอพวาดเอง (00E5FF)
                m[gy * gw + gx] = b >= 150 && b - r >= 60 && b - g >= 15 && !(r < 50 && g > 200);
            }
        int[] lab = new int[gw * gh], stack = new int[gw * gh];
        int nl = 0;
        for (int i = 0; i < m.length; i++) {
            if (!m[i] || lab[i] != 0) continue;
            nl++;
            int sp = 0, cnt = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            stack[sp++] = i;
            lab[i] = nl;
            while (sp > 0) {
                int c = stack[--sp];
                cnt++;
                int cx = c % gw, cy = c / gw;
                if (cx < x0) x0 = cx;
                if (cx > x1) x1 = cx;
                if (cy < y0) y0 = cy;
                if (cy > y1) y1 = cy;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx, ny = cy + dy;
                        if (nx < 0 || ny < 0 || nx >= gw || ny >= gh) continue;
                        int j = ny * gw + nx;
                        if (m[j] && lab[j] == 0) { lab[j] = nl; stack[sp++] = j; }
                    }
            }
            int bw = (x1 - x0 + 1) * st, bh = (y1 - y0 + 1) * st;
            float asp = bw / (float) bh;
            if (bw < 10 || bh < 10 || bw > 80 || bh > 80 || asp < 0.5f || asp > 2f || cnt * st * st < bw * bh * 0.25f) continue;
            out.add(new int[]{fl + x0 * st, ft + y0 * st, bw, bh});
        }
        return out;
    }

    /** ปุ่มเขียวใหญ่ (เช่น "เก็บ" กับ "จั่ว" ของดัมมี่) มีกี่ปุ่ม: 2 ปุ่มขึ้นไป = ตาเรา ยังไม่จั่ว */
    public static int countButtons(BoardReader.Pixels P, int fl, int ft, int fw, int fh) {
        final int st = 4;
        int gw = fw / st, gh = fh / st;
        boolean[] m = new boolean[gw * gh];
        for (int gy = 0; gy < gh; gy++)
            for (int gx = 0; gx < gw; gx++) {
                int c = P.rgb(fl + gx * st + 2, ft + gy * st + 2), r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
                m[gy * gw + gx] = g >= 160 && r <= 190 && g - r >= 30 && g - b >= 80;
            }
        int[] lab = new int[gw * gh], stack = new int[gw * gh];
        int nl = 0, n = 0;
        for (int i = 0; i < m.length; i++) {
            if (!m[i] || lab[i] != 0) continue;
            nl++;
            int sp = 0, cnt = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            stack[sp++] = i;
            lab[i] = nl;
            while (sp > 0) {
                int c = stack[--sp];
                cnt++;
                int cx = c % gw, cy = c / gw;
                if (cx < x0) x0 = cx;
                if (cx > x1) x1 = cx;
                if (cy < y0) y0 = cy;
                if (cy > y1) y1 = cy;
                if (cx > 0 && m[c - 1] && lab[c - 1] == 0) { lab[c - 1] = nl; stack[sp++] = c - 1; }
                if (cx < gw - 1 && m[c + 1] && lab[c + 1] == 0) { lab[c + 1] = nl; stack[sp++] = c + 1; }
                if (cy > 0 && m[c - gw] && lab[c - gw] == 0) { lab[c - gw] = nl; stack[sp++] = c - gw; }
                if (cy < gh - 1 && m[c + gw] && lab[c + gw] == 0) { lab[c + gw] = nl; stack[sp++] = c + gw; }
            }
            int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
            float asp = bw / (float) bh;
            if (bw >= gw * 0.08f && bh >= gh * 0.04f && asp >= 1.8f && asp <= 6f && cnt >= bw * bh * 0.5f) n++;
        }
        return n;
    }

    /* ---------------- อ่านจอ ---------------- */

    private static int inkClass(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
        if (mx - mn < 60) return (r * 3 + g * 6 + b) / 10 < 140 ? BLACK : 0;
        if (mn > 125) return 0;   // สีอ่อน = พื้นไพ่ที่เกมไฮไลต์ (เขียว/ชมพู/เหลือง) ไม่ใช่หมึก
        if (r > g + 50 && r > b + 50) return RED;
        if (b > r + 40 && b > g + 15 && g < 170) return BLUE;   // ไม่นับสีฟ้าอ่อนของกรอบที่แอพวาดเอง
        if (g > r + 30 && g > b + 15) return GREEN;
        return mn > 190 ? 0 : OTHER;
    }

    private static boolean white(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        int mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b));
        if (mn >= 150 && mx - mn <= 60) return true;   // ขาว/ครีม/เทาอ่อน
        // ไพ่ที่เกมไฮไลต์เป็นสี (เหลือง ทอง เขียว ชมพู ฟ้า): สว่างพอ
        if (mx >= 215 && mn >= 130 && mx - mn <= 115) return true;
        int lum = (r * 3 + g * 6 + b) / 10;
        return lum >= 175 && mx >= 210 && g >= 150;   // ไพ่สเปโตพื้นทอง
    }

    private static final class Blob {
        int cls, x0, y0, x1, y1, n, id, id2 = -1;
        boolean paired;
        Blob pa, pb;

        int w() { return x1 - x0 + 1; }

        int h() { return y1 - y0 + 1; }

        float cx() { return (x0 + x1) / 2f; }
    }

    public Read read(BoardReader.Pixels P, int fl, int ft, int fw, int fh) {
        Read out = new Read();
        if (!ready() || fw < 40 || fh < 40) return out;
        final int st = 3;
        int gw = fw / st, gh = fh / st;
        boolean[] wm = new boolean[gw * gh];
        for (int gy = 0; gy < gh; gy++)
            for (int gx = 0; gx < gw; gx++) wm[gy * gw + gx] = white(P.rgb(fl + gx * st + 1, ft + gy * st + 1));
        // กลุ่มพื้นขาว (หน้าไพ่ ใบเดียวหรือหลายใบซ้อนกัน)
        int[] lab = new int[gw * gh];
        int[] stack = new int[gw * gh];
        int nl = 0;
        List<int[]> areas = new ArrayList<>();
        for (int i = 0; i < wm.length; i++) {
            if (!wm[i] || lab[i] != 0) continue;
            nl++;
            int sp = 0, cnt = 0, x0 = gw, y0 = gh, x1 = 0, y1 = 0;
            stack[sp++] = i;
            lab[i] = nl;
            while (sp > 0) {
                int c = stack[--sp];
                cnt++;
                int cx = c % gw, cy = c / gw;
                if (cx < x0) x0 = cx;
                if (cx > x1) x1 = cx;
                if (cy < y0) y0 = cy;
                if (cy > y1) y1 = cy;
                if (cx > 0 && wm[c - 1] && lab[c - 1] == 0) { lab[c - 1] = nl; stack[sp++] = c - 1; }
                if (cx < gw - 1 && wm[c + 1] && lab[c + 1] == 0) { lab[c + 1] = nl; stack[sp++] = c + 1; }
                if (cy > 0 && wm[c - gw] && lab[c - gw] == 0) { lab[c - gw] = nl; stack[sp++] = c - gw; }
                if (cy < gh - 1 && wm[c + gw] && lab[c + gw] == 0) { lab[c + gw] = nl; stack[sp++] = c + gw; }
            }
            int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
            // ไพ่สูงอย่างน้อย ~36px และพื้นขาวต้องแน่นพอ (ไม่ใช่เส้นขาวบาง ๆ)
            // ไม่ตัดพื้นขาวที่ใหญ่/โปร่ง (หน้าไพ่ที่ติดกับขอบโต๊ะสีอ่อน): อ่านเป็นช่อง ๆ แทน
            if (cnt >= 50 && bh * st >= 36 && bw * st >= 24)
                areas.add(new int[]{fl + x0 * st, ft + y0 * st, bw * st + st, bh * st + st, nl});
        }
        out.whiteAreas = areas.size();
        out.areas.addAll(areas);
        List<Card> cands = new ArrayList<>();
        final int T = 480, STEP = 400;
        for (int[] a : areas) {
            if ((long) a[2] * a[3] <= 400_000L) { readSplit(P, a[0], a[1], a[2], a[3], cands, out, 0); continue; }
            for (int ty = a[1]; ty < a[1] + a[3]; ty += STEP)
                for (int tx = a[0]; tx < a[0] + a[2]; tx += STEP) {
                    int tw = Math.min(T, a[0] + a[2] - tx), th = Math.min(T, a[1] + a[3] - ty);
                    if (tw < 40 || th < 40) continue;
                    int wc = 0, tc = 0;
                    for (int gy = (ty - ft) / st; gy < Math.min(gh, (ty - ft + th) / st); gy++)
                        for (int gx = (tx - fl) / st; gx < Math.min(gw, (tx - fl + tw) / st); gx++) {
                            tc++;
                            if (gy >= 0 && gx >= 0 && lab[gy * gw + gx] == a[4]) wc++;
                        }
                    if (wc >= 40 && wc >= tc * 0.05f) readArea(P, tx, ty, tw, th, cands, out);
                }
        }
        // ไพ่ใบหนึ่งมีได้ครั้งเดียว และกรอบมุมไพ่ห้ามซ้อนกัน: เก็บตัวที่เหมือนแม่แบบที่สุด
        Collections.sort(cands, (p, q) -> Float.compare(p.score, q.score));
        boolean[] seen = new boolean[52];
        Card[] seenAt = new Card[52];
        for (Card c : cands) {
            // ไพ่ 1 สำรับมีใบละใบ: ถ้าซ้ำ ลองดอกสำรองสีเดียวกัน (ดอกที่ถูกบังมักอ่านสลับ ♦/♥ ♠/♣)
            if (seen[c.card()] && c.alt >= 0 && !seen[c.rank * 4 + c.alt]) {
                Card o = seenAt[c.card()];
                boolean sameCard = Math.abs(o.x - c.x) < 4 * o.h && Math.abs(o.y - c.y) < 6 * o.h;   // อีกมุมของใบเดิม
                if (!sameCard) c.suit = c.alt;
            }
            if (seen[c.card()]) continue;
            boolean overlap = false;
            for (Card o : out.all)
                if (c.x < o.x + o.w && o.x < c.x + c.w && c.y < o.y + o.h && o.y < c.y + c.h) { overlap = true; break; }
            if (overlap) continue;
            seen[c.card()] = true;
            seenAt[c.card()] = c;
            out.all.add(c);
        }
        for (Card c : out.all) if (c.sure) learn(c);
        dropOutliers(out.all);
        split(out, ft + fh / 2f);
        return out;
    }

    /** อ่านพื้นนี้ ถ้าไม่ได้ไพ่เลย แบ่งครึ่งตามด้านยาวแล้วอ่านใหม่ ซอยลงไปได้ 2 ชั้น */
    private void readSplit(BoardReader.Pixels P, int ax, int ay, int aw, int ah, List<Card> cands, Read out, int depth) {
        int before = cands.size();
        readArea(P, ax, ay, aw, ah, cands, out);
        if (cands.size() > before || depth >= 2 || Math.max(aw, ah) < 120) return;
        if (aw >= ah) {
            int hw = aw / 2;
            readSplit(P, ax, ay, hw + 8, ah, cands, out, depth + 1);
            readSplit(P, ax + hw - 8, ay, aw - hw + 8, ah, cands, out, depth + 1);
        } else {
            int hh = ah / 2;
            readSplit(P, ax, ay, aw, hh + 8, cands, out, depth + 1);
            readSplit(P, ax, ay + hh - 8, aw, ah - hh + 8, cands, out, depth + 1);
        }
    }

    private void readArea(BoardReader.Pixels P, int ax, int ay, int aw, int ah, List<Card> cands, Read out) {
        int[] cls = new int[aw * ah];
        for (int y = 0; y < ah; y++)
            for (int x = 0; x < aw; x++) cls[y * aw + x] = inkClass(P.rgb(ax + x, ay + y));
        int[] id = new int[aw * ah];
        int[] stack = new int[aw * ah];
        List<Blob> blobs = new ArrayList<>();
        int nid = 0;
        for (int i = 0; i < cls.length; i++) {
            if (cls[i] == 0 || id[i] != 0) continue;
            Blob b = new Blob();
            b.cls = cls[i];
            b.id = ++nid;
            b.x0 = aw;
            b.y0 = ah;
            int sp = 0;
            stack[sp++] = i;
            id[i] = nid;
            while (sp > 0) {
                int c = stack[--sp];
                b.n++;
                int cx = c % aw, cy = c / aw;
                if (cx < b.x0) b.x0 = cx;
                if (cx > b.x1) b.x1 = cx;
                if (cy < b.y0) b.y0 = cy;
                if (cy > b.y1) b.y1 = cy;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx, ny = cy + dy;
                        if (nx < 0 || ny < 0 || nx >= aw || ny >= ah) continue;
                        int j = ny * aw + nx;
                        if (id[j] == 0 && cls[j] == b.cls) {
                            id[j] = nid;
                            stack[sp++] = j;
                        }
                    }
            }
            if (b.n >= 10 && b.h() >= 7 && b.h() < Math.min(ah * 0.6f, 220) && b.w() < 220 && b.cls != OTHER && onWhite(P, ax, ay, b))
                blobs.add(b);
        }
        out.blobs += blobs.size();
        // "10" = สองตัวอยู่แนวเดียวกันชิดกัน: ทำเป็นตัวเลขชุดเดียวด้วย
        List<Blob> ranks = new ArrayList<>();
        for (Blob a : blobs)
            for (Blob b : blobs) {
                if (a == b || a.cls != b.cls || b.x0 <= a.x0) continue;
                int h = Math.max(a.h(), b.h());
                if (Math.abs(a.y0 - b.y0) > 0.32f * h || Math.abs(a.y1 - b.y1) > 0.32f * h) continue;
                int gap = b.x0 - a.x1;
                if (gap < -1 || gap > 0.4f * h || (a.w() > 0.6f * h && b.w() > 0.6f * h)) continue;
                Blob m = new Blob();
                m.cls = a.cls;
                m.id = a.id;
                m.id2 = b.id;
                m.x0 = a.x0;
                m.y0 = Math.min(a.y0, b.y0);
                m.x1 = b.x1;
                m.y1 = Math.max(a.y1, b.y1);
                m.n = a.n + b.n;
                m.pa = a;
                m.pb = b;
                ranks.add(m);
            }
        ranks.addAll(blobs);   // คู่ "10" ก่อน ถ้าอ่านเป็น 10 ได้ ตัว 1 กับ 0 จะไม่ถูกอ่านแยก
        int before = cands.size();
        // รอบแรกหาดอกเล็กใต้ตัวเลขเท่านั้น ถ้าทั้งพื้นขาวนี้ไม่เจอเลย (ไพ่แบบไม่มีดอกที่มุม) รอบสองใช้ดอกใหญ่กลางไพ่
        for (int pass = 0; pass < 2; pass++) {
        if (pass == 1 && (cands.size() > before || !FAR)) break;
        boolean far = pass == 1;
        for (Blob r0 : ranks) {
            if (r0.paired) continue;
            Blob r = r0;
            int rh = r.h();
            Blob best = null;
            float bestD = 1e9f;
            boolean bestSide = false, bestFlip = false;
            for (Blob s : blobs) {
                if (s.cls != r.cls || s.id == r.id || s.id == r.id2) continue;
                int sh = s.h(), sw = s.w();
                if (sh < 0.4f * rh || sh > 1.45f * rh || sw < 0.35f * rh || sw > 1.7f * rh) continue;
                float d;
                float below = s.y0 - r.y1, right = s.x0 - r.x1;
                boolean side = false, flipC = false;
                // ดอกอยู่ใต้ตัวเลข (หาง Q ยื่นลงมาทับได้นิดหน่อย)
                if (below >= -0.35f * rh && below <= 0.75f * rh && (s.y0 + s.y1) / 2f > r.y1 - 0.1f * rh
                        && Math.abs(s.cx() - r.cx()) <= 0.6f * Math.max(r.w(), sw)) {
                    d = Math.abs(below) + Math.abs(s.cx() - r.cx());
                } else if (right >= -0.1f * rh && right <= 0.6f * rh && s.y0 < r.y1 && s.y1 > r.y0) {
                    d = Math.abs(right) + Math.abs((s.y0 + s.y1) / 2f - (r.y0 + r.y1) / 2f) + rh * 0.3f;
                    side = true;
                } else if (r.y0 - s.y1 >= -0.35f * rh && r.y0 - s.y1 <= 0.75f * rh && (s.y0 + s.y1) / 2f < r.y0 + 0.1f * rh
                        && Math.abs(s.cx() - r.cx()) <= 0.6f * Math.max(r.w(), sw)) {
                    // มุมล่างขวากลับหัว: ดอกอยู่เหนือตัวเลข
                    d = Math.abs(r.y0 - s.y1) + Math.abs(s.cx() - r.cx()) + rh * 0.1f;
                    flipC = true;
                } else continue;
                if (d < bestD) {
                    bestD = d;
                    best = s;
                    bestSide = side;
                    bestFlip = flipC;
                }
            }
            if (best == null && far && !bestFlip) {
                // ไม่มีดอกเล็กใต้ตัวเลข: ใช้ดอกใหญ่กลางไพ่ใบเดียวกัน (อยู่ใต้ลงไปไม่ไกล)
                for (Blob s2 : blobs) {
                    if (s2.cls != r.cls || s2.id == r.id || s2.id == r.id2) continue;
                    float below = s2.y0 - r.y1;
                    if (below < 0 || below > 2.5f * rh || s2.h() < 0.6f * rh || s2.h() > 3.2f * rh) continue;
                    if (Math.abs(s2.cx() - r.cx()) > 1.6f * Math.max(r.w(), s2.w())) continue;
                    float d = below + Math.abs(s2.cx() - r.cx());
                    if (d < bestD) { bestD = d; best = s2; bestSide = true; }
                }
            }
            boolean split = false;
            if (best == null && r.pa == null && r.h() > 1.45f * r.w() && !bestFlip) {
                // ตัวเลขกับดอกติดกันเป็นก้อนเดียว (เช่นหาง Q แตะดอก): ตัดที่เอวแคบสุด
                Blob[] sp = splitTall(r, id, aw);
                if (sp != null && sp[1].h() >= 0.35f * sp[0].h() && sp[1].h() <= 1.45f * sp[0].h()) {
                    r = sp[0];
                    best = sp[1];
                    rh = r.h();
                    split = true;
                }
            }
            if (best == null) continue;
            out.pairs++;
            boolean[] rm = blobMask(id, aw, r);
            float[] rf = grid(rm, r.w(), 0, 0, r.w(), r.h());
            int rhol = holes(rm, r.w(), r.h());
            float ra = r.w() / (float) r.h();
            if (CAPT != null) {
                boolean[] sm0 = blobMask(id, aw, best);
                CAPT.add(new Object[]{ax + r.x0, ay + r.y0, r.h(), r.w(), rf, ra, rhol, bestFlip, r0.pa != null,
                        grid(sm0, best.w(), 0, 0, best.w(), best.h()), best.w() / (float) best.h(), holes(sm0, best.w(), best.h())});
            }
            float[] per = new float[13];
            java.util.Arrays.fill(per, 1e9f);
            // ตัวเลขแคบกว่าปกติ = น่าจะถูกไพ่ใบถัดไปบัง: ลองเทียบแบบครึ่งตัว
            boolean narrow = ra < 0.55f;
            for (Tmpl t : rankT) {
                if (t.flip != bestFlip) continue;
                float d = distAny(rf, ra, rhol, t, narrow && !bestFlip);
                if (d < per[t.label]) per[t.label] = d;
            }
            if (!bestFlip) for (Tmpl t : learned) {
                float d = dist(rf, ra, rhol, t) * 0.85f;
                if (d < per[t.label]) per[t.label] = d;
            }
            int rank = 0;
            for (int k = 1; k < 13; k++) if (per[k] < per[rank]) rank = k;
            float rd = per[rank], second = 1e9f;
            for (int k = 0; k < 13; k++) if (k != rank && per[k] < second) second = per[k];
            if (DBG != null) DBG.add(String.format("%s rd=%.2f 2nd=%.2f at %d,%d h=%d", RANK_TXT[rank], rd, second, ax + r.x0, ay + r.y0, r.h()));
            if (rd > (split ? rankMax - 0.12f : bestFlip ? rankMax - 0.05f : rankMax)) continue;
            // ตัวที่จะเป็นตัวเลข ถ้าหน้าตาเหมือนดอกมากกว่า = ดอกใหญ่กลางไพ่ ไม่ใช่มุมไพ่ (กันอ่านไพ่ที่ไม่มีจริง)
            float pipD = 1e9f;
            for (Tmpl t : suitT) if (t.flip == bestFlip) pipD = Math.min(pipD, dist(rf, ra, rhol, t));
            for (Tmpl t : learnedSuit) if (t.flip == bestFlip) pipD = Math.min(pipD, dist(rf, ra, rhol, t) * 0.8f);
            if (pipD < rd + 0.03f) continue;
            out.rankOk++;
            boolean[] smk = blobMask(id, aw, best);
            float[] sf = grid(smk, best.w(), 0, 0, best.w(), best.h());
            int shol = holes(smk, best.w(), best.h());
            float sa = best.w() / (float) best.h();
            int suit = -1, alt = -1;
            float sd = 1e9f, altD = 1e9f;
            float top = topWidth(smk, best.w(), best.h(), bestFlip);
            // เทียบกับรูปดอกของเกมนี้ (ถ้ามี) และรูปดอกมาตรฐาน (ทั้งตัว/ครึ่งตัวเผื่อถูกบัง)
            float[] sdist = new float[4];
            java.util.Arrays.fill(sdist, 1e9f);
            boolean sNarrow = sa < 0.6f;
            for (Tmpl t : suitT) {
                if (t.flip != bestFlip) continue;
                float d = distAny(sf, sa, shol, t, sNarrow);
                if (d < sdist[t.label]) sdist[t.label] = d;
            }
            for (Tmpl t : learnedSuit) {
                if (t.flip != bestFlip) continue;
                float d = dist(sf, sa, shol, t) * 0.8f;
                if (d < sdist[t.label]) sdist[t.label] = d;
            }
            // ยอดแหลม (โพดำ/ข้าวหลามตัด) แคบ ส่วนดอกจิก/หัวใจด้านบนกว้าง: ใช้ช่วยเมื่อชัดเจน
            if (r.cls == BLACK || r.cls == RED) {
                float thr = r.cls == BLACK ? 0.40f : 0.42f, k = Math.max(-1f, Math.min(1f, (top - thr) / 0.12f));
                int pointed = r.cls == BLACK ? 0 : 2, round = r.cls == BLACK ? 3 : 1;
                if (k > 0) sdist[pointed] += 0.16f * k;   // ด้านบนกว้าง: ไม่น่าใช่ดอกยอดแหลม
                else sdist[round] -= 0.16f * k;           // ด้านบนแคบ: ไม่น่าใช่ดอกยอดกลม
            }
            int[] allowed = r.cls == BLACK ? new int[]{0, 3} : r.cls == RED ? new int[]{1, 2} : r.cls == BLUE ? new int[]{2} : new int[]{3};
            for (int a : allowed) {
                if (sdist[a] < sd) { altD = sd; alt = suit; sd = sdist[a]; suit = a; }
                else if (sdist[a] < altD) { altD = sdist[a]; alt = a; }
            }
            if (DBG != null) DBG.add(String.format("  suit %d sd=%.2f top=%.2f cls=%d side=%b flip=%b sbox=%d,%d %dx%d", suit, sd, top, r.cls, bestSide, bestFlip, ax + best.x0, ay + best.y0, best.w(), best.h()));
            if (sd > (bestSide || split ? suitMax * 0.7f : suitMax)) continue;   // ดอกข้างตัวเลข: เข้มขึ้น (กันตัวหนังสือบนปุ่ม)
            Card c = new Card();
            c.rank = rank;
            c.suit = suit;
            int x0 = Math.min(r.x0, best.x0), y0 = Math.min(r.y0, best.y0);
            int x1 = Math.max(r.x1, best.x1), y1 = Math.max(r.y1, best.y1);
            c.x = ax + x0;
            c.y = ay + y0;
            c.w = x1 - x0 + 1;
            c.h = y1 - y0 + 1;
            c.score = rd + sd + (bestFlip ? 0.05f : 0f);   // เห็นทั้งสองมุม: ใช้มุมบนซ้าย
            c.flip = bestFlip;
            c.alt = altD - sd < 0.12f ? alt : -1;   // ใช้ดอกสำรองเฉพาะตอนที่สองดอกสูสีกัน
            if (c.score > totalMax) continue;
            c.lf = rf;
            c.la = ra;
            c.lh = rhol;
            c.sure = rd < learnMax && second - rd > learnMargin;
            cands.add(c);
            if (r0.pa != null && rank == 8) { r0.pa.paired = true; r0.pb.paired = true; }
        }
        }
    }

    private static Blob[] splitTall(Blob b, int[] id, int stride) {
        int h = b.h(), row = -1, bw = Integer.MAX_VALUE;
        for (int y = b.y0 + (int) (h * 0.4f); y <= b.y0 + (int) (h * 0.75f); y++) {
            int c = 0;
            for (int x = b.x0; x <= b.x1; x++) if (id[y * stride + x] == b.id) c++;
            if (c < bw) { bw = c; row = y; }
        }
        if (row < 0 || bw > 0.35f * b.w()) return null;
        Blob t = sub(b, b.y0, row - 1, id, stride), u = sub(b, row + 1, b.y1, id, stride);
        return t == null || u == null ? null : new Blob[]{t, u};
    }

    private static Blob sub(Blob b, int ya, int yb, int[] id, int stride) {
        Blob o = new Blob();
        o.cls = b.cls;
        o.id = b.id;
        o.x0 = Integer.MAX_VALUE;
        o.y0 = Integer.MAX_VALUE;
        o.x1 = -1;
        o.y1 = -1;
        for (int y = ya; y <= yb; y++)
            for (int x = b.x0; x <= b.x1; x++)
                if (id[y * stride + x] == b.id) {
                    o.n++;
                    if (x < o.x0) o.x0 = x;
                    if (x > o.x1) o.x1 = x;
                    if (y < o.y0) o.y0 = y;
                    if (y > o.y1) o.y1 = y;
                }
        return o.n < 8 ? null : o;
    }

    /** ความกว้างช่วงบน (แถว 8–16% ของความสูง) เทียบความกว้างมากสุด */
    private static float topWidth(boolean[] m, int w, int h, boolean fromBottom) {
        if (fromBottom) {
            boolean[] f = new boolean[m.length];
            for (int y = 0; y < h; y++) System.arraycopy(m, (h - 1 - y) * w, f, y * w, w);
            m = f;
        }
        int maxW = 0;
        for (int y = 0; y < h; y++) {
            int a = -1, b = -1;
            for (int x = 0; x < w; x++) if (m[y * w + x]) { if (a < 0) a = x; b = x; }
            if (a >= 0) maxW = Math.max(maxW, b - a + 1);
        }
        int y0 = Math.round(h * 0.08f), y1 = Math.max(y0, Math.round(h * 0.16f));
        float sum = 0;
        int n = 0;
        for (int y = y0; y <= y1 && y < h; y++) {
            int a = -1, b = -1;
            for (int x = 0; x < w; x++) if (m[y * w + x]) { if (a < 0) a = x; b = x; }
            sum += a >= 0 ? b - a + 1 : 0;
            n++;
        }
        return maxW == 0 || n == 0 ? 0 : sum / n / maxW;
    }

    /** ตัวอักษรต้องอยู่บนพื้นขาว: ขอบรอบกรอบตัวอักษรเป็นสีขาวอย่างน้อยครึ่งหนึ่ง */
    private static boolean onWhite(BoardReader.Pixels P, int ax, int ay, Blob b) {
        int pad = Math.max(2, Math.round(b.h() * 0.12f));
        int x0 = ax + b.x0 - pad, x1 = ax + b.x1 + pad, y0 = ay + b.y0 - pad, y1 = ay + b.y1 + pad;
        int n = 0, w = 0;
        int sx = Math.max(1, (x1 - x0) / 12), sy = Math.max(1, (y1 - y0) / 12);
        for (int x = x0; x <= x1; x += sx) {
            n += 2;
            if (bgOk(P.rgb(x, y0))) w++;
            if (bgOk(P.rgb(x, y1))) w++;
        }
        for (int y = y0; y <= y1; y += sy) {
            n += 2;
            if (bgOk(P.rgb(x0, y))) w++;
            if (bgOk(P.rgb(x1, y))) w++;
        }
        return w * 2 >= n;
    }

    /** พื้นรอบตัวอักษร: ขาว หรือเส้นกรอบชมพู/ฟ้า/เหลืองที่แอพวาดทับไว้เอง (จอที่จับมาเห็นด้วย) */
    private static boolean bgOk(int rgb) {
        if (white(rgb)) return true;
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        if (r > 200 && g < 120 && b > 180) return true;    // ชมพู (ไพ่ในมือ)
        if (r < 90 && g > 170 && b > 200) return true;     // ฟ้า (ไพ่บนโต๊ะ)
        return r > 200 && g > 170 && b < 90;               // เหลือง (กรอบหน้าไพ่)
    }

    private static boolean[] blobMask(int[] id, int stride, Blob b) {
        int bw = b.w(), bh = b.h();
        boolean[] m = new boolean[bw * bh];
        for (int y = 0; y < bh; y++)
            for (int x = 0; x < bw; x++) {
                int v = id[(b.y0 + y) * stride + b.x0 + x];
                m[y * bw + x] = v == b.id || v == b.id2;
            }
        return m;
    }

    /** มุมไพ่ในแถวเดียวกันขนาดเท่ากัน: ตัวที่ใหญ่ผิดปกติ (เช่นอ่านจากรูปคนบนไพ่หน้า) ตัดทิ้ง */
    private static void dropOutliers(List<Card> all) {
        for (int i = all.size() - 1; i >= 0; i--) {
            Card c = all.get(i);
            List<Float> hs = new ArrayList<>();
            for (Card o : all)
                if (o != c && Math.abs((o.y + o.h / 2) - (c.y + c.h / 2)) < 0.8f * Math.max(o.h, c.h)) hs.add(o.h);
            if (hs.size() < 2) continue;
            Collections.sort(hs);
            float med = hs.get(hs.size() / 2);
            if (c.h > 1.25f * med) all.remove(i);
        }
    }

    /** แยกไพ่กลาง (แถวเดียวกัน 3–5 ใบ) กับไพ่ในมือ (2 ใบล่างสุดที่อยู่ใกล้กัน) */
    private static void split(Read r, float midY) {
        List<Card> all = r.all;
        List<Card> bestRow = null;
        float bestKey = 1e9f;
        for (Card c : all) {
            List<Card> row = new ArrayList<>();
            for (Card o : all)
                if (Math.abs((o.y + o.h / 2) - (c.y + c.h / 2)) <= 0.5f * c.h && Math.abs(o.h - c.h) <= 0.3f * c.h) row.add(o);
            if (row.size() < 3 || row.size() > 5) continue;
            float key = -row.size() * 10000f + Math.abs(c.y - midY);
            if (key < bestKey) {
                bestKey = key;
                bestRow = row;
            }
        }
        if (bestRow != null) {
            Collections.sort(bestRow, (p, q) -> Float.compare(p.x, q.x));
            r.board.addAll(bestRow);
        }
        Card h1 = null, h2 = null;
        float bestY = -1e9f;
        for (Card a : all) {
            if (r.board.contains(a)) continue;
            for (Card b : all) {
                if (b == a || r.board.contains(b) || b.x < a.x) continue;
                float h = Math.max(a.h, b.h);
                if (Math.abs(a.y - b.y) > 1.6f * h || b.x - a.x > 5f * h) continue;
                float y = a.y + b.y;
                if (y > bestY) {
                    bestY = y;
                    h1 = a;
                    h2 = b;
                }
            }
        }
        if (h1 != null) {
            h1.hand = true;
            h2.hand = true;
            r.hand.add(h1);
            r.hand.add(h2);
        }
    }
}
