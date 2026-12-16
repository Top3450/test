package th.top.hakhos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * อ่านกระดานหมากรุก (ไทย/สากล) แบบเรียนรู้จากเกมจริง:
 * ตอนตำแหน่งเริ่มเกม รู้อยู่แล้วว่าช่องไหนเป็นหมากอะไร จึงเก็บหน้าตาหมากทุกตัวเป็นตัวอย่าง
 * แล้วใช้เทียบหาตัวที่เหมือนที่สุดในตาต่อๆ ไป ใช้ได้ทุกสกิน ทุกแอพ
 */
public final class ChessVision {
    public static final int G = 24;            // ตารางสุ่มต่อช่อง G x G
    private static final int N = G * G;

    /** คุณลักษณะของช่องหนึ่งช่อง */
    public static final class Cell {
        final int[] gray = new int[N];
        final int[] rgb = new int[N];
        float edge;
    }

    private static final class Sample {
        final int[] f;    // ความสว่างทุกจุดในช่อง (รวมพื้น)
        final char label;
        final int par;    // สีช่องที่ตัวอย่างนี้วางอยู่

        Sample(int[] f, char label, int par) {
            this.f = f;
            this.label = label;
            this.par = par;
        }
    }

    private final List<Sample> samples = new ArrayList<>();
    private int baseCount;              // ตัวอย่างจากตำแหน่งเริ่ม (ไม่ลบทิ้ง)
    public float lastAvgDist;           // ความต่างเฉลี่ยตอนอ่านล่าสุด (ยิ่งน้อยยิ่งมั่นใจ)
    public boolean makruk;
    private boolean uniform;            // กระดานสีเดียว (หมากรุกไทย): ใช้ตัวอย่างได้ทุกช่อง
    private static final int EXTRA_PER_KIND = 10;
    private int[][] emptyRgb;          // [parity][N]
    private float occThr;
    private final float[] whiteCol = new float[3], blackCol = new float[3];  // สีเฉลี่ยเนื้อหมากแต่ละฝั่ง
    public boolean learned = false;

    /* ---------- อ่านพิกเซล ---------- */

    public static Cell[] cells(BoardReader.Pixels px, float l, float t, float s) {
        Cell[] out = new Cell[64];
        float c = s / 8f;
        for (int i = 0; i < 64; i++) {
            Cell cell = new Cell();
            float x0 = l + (i & 7) * c, y0 = t + (i >> 3) * c;
            for (int gy = 0; gy < G; gy++) {
                for (int gx = 0; gx < G; gx++) {
                    float fx = 0.12f + 0.76f * (gx + 0.5f) / G, fy = 0.12f + 0.76f * (gy + 0.5f) / G;
                    int p = px.rgb(Math.round(x0 + fx * c), Math.round(y0 + fy * c));
                    int R = (p >> 16) & 255, Gc = (p >> 8) & 255, B = p & 255;
                    cell.rgb[gy * G + gx] = p & 0xFFFFFF;
                    cell.gray[gy * G + gx] = (R * 30 + Gc * 59 + B * 11) / 100;
                }
            }
            float e = 0;
            for (int gy = 2; gy < G - 2; gy++) {
                for (int gx = 2; gx < G - 2; gx++) {
                    int k = gy * G + gx;
                    e += Math.abs(cell.gray[k] - cell.gray[k + 1]) + Math.abs(cell.gray[k] - cell.gray[k + G]);
                }
            }
            cell.edge = e / ((G - 4) * (G - 4));
            out[i] = cell;
        }
        return out;
    }

    private static int cdist(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    /* ---------- ตำแหน่งเริ่มเกม ---------- */

    /** แถวที่มีหมากตอนเริ่ม (บนลงล่าง) */
    public static int[] startRows(boolean makruk) {
        return makruk ? new int[]{0, 2, 5, 7} : new int[]{0, 1, 6, 7};
    }

    /** ตรวจว่าจอเป็นตำแหน่งเริ่มเกมไหม (ใช้ความคมของขอบ ไม่ต้องรู้สีหมาก) */
    public static boolean isStart(Cell[] cs, boolean makruk) {
        Integer[] ord = new Integer[64];
        for (int i = 0; i < 64; i++) ord[i] = i;
        Arrays.sort(ord, (a, b) -> Float.compare(cs[b].edge, cs[a].edge));
        float e32 = cs[ord[31]].edge, e33 = cs[ord[32]].edge;
        if (!(e32 > e33 * 1.25f + 1f)) return false;
        boolean[] want = new boolean[8];
        for (int r : startRows(makruk)) want[r] = true;
        for (int k = 0; k < 32; k++) if (!want[ord[k] >> 3]) return false;
        return true;
    }

    /** ประมาณจำนวนหมากบนกระดานจากความคมของขอบ (ใช้แสดงสถานะ) */
    public static int countPieces(Cell[] cs) {
        float[] e = new float[64];
        for (int i = 0; i < 64; i++) e[i] = cs[i].edge;
        float[] s = e.clone();
        Arrays.sort(s);
        float thr = (s[0] + s[63]) / 2f;
        for (int it = 0; it < 10; it++) {
            float a = 0, b = 0;
            int na = 0, nb = 0;
            for (float v : e) if (v < thr) { a += v; na++; } else { b += v; nb++; }
            if (na == 0 || nb == 0) break;
            thr = (a / na + b / nb) / 2f;
        }
        int n = 0;
        for (float v : e) if (v >= thr) n++;
        return n;
    }

    /** ฝั่งล่างเป็นสีขาว (สว่างกว่า) ไหม: เทียบหมากบน-ล่างที่อยู่บนช่องสีเดียวกัน */
    public static boolean bottomIsWhite(Cell[] cs, boolean makruk) {
        int[] rows = startRows(makruk);
        float diff = 0;
        for (int pair = 0; pair < 2; pair++) {
            int top = rows[pair], bot = rows[3 - pair];
            int shift = ((bot - top) & 1) == 0 ? 0 : 1;
            for (int c = 0; c + shift < 8; c++) diff += mean(cs[bot * 8 + c]) - mean(cs[top * 8 + c + shift]);
        }
        return diff >= 0;
    }

    private static float mean(Cell c) {
        long s = 0;
        for (int y = G / 4; y < G * 3 / 4; y++) for (int x = G / 4; x < G * 3 / 4; x++) s += c.gray[y * G + x];
        return s / (float) (G * G / 4);
    }

    /**
     * เรียนรู้จากตำแหน่งเริ่ม. labels = ตัวอักษรหมากต่อช่องบนจอ (ตัวใหญ่ = ขาว, ตัวเล็ก = ดำ, '.' = ว่าง)
     */
    public void learn(Cell[] cs, char[] labels) {
        samples.clear();
        emptyRgb = new int[2][N];
        long[][][] acc = new long[2][N][3];
        int[] cnt = new int[2];
        for (int i = 0; i < 64; i++) {
            if (labels[i] != '.') continue;
            int par = ((i >> 3) + (i & 7)) & 1;
            cnt[par]++;
            for (int k = 0; k < N; k++) {
                int p = cs[i].rgb[k];
                acc[par][k][0] += (p >> 16) & 255;
                acc[par][k][1] += (p >> 8) & 255;
                acc[par][k][2] += p & 255;
            }
        }
        for (int par = 0; par < 2; par++) {
            for (int k = 0; k < N; k++) {
                int n = Math.max(1, cnt[par]);
                emptyRgb[par][k] = (int) ((acc[par][k][0] / n) << 16 | (acc[par][k][1] / n) << 8 | (acc[par][k][2] / n));
            }
        }
        float maxEmpty = 0, minPiece = Float.MAX_VALUE;
        for (int i = 0; i < 64; i++) {
            float o = occScore(cs[i], i);
            if (labels[i] == '.') maxEmpty = Math.max(maxEmpty, o);
            else {
                minPiece = Math.min(minPiece, o);
                int par = ((i >> 3) + (i & 7)) & 1;
                samples.add(new Sample(cs[i].gray.clone(), labels[i], par));
                // สร้างตัวอย่างบนช่องอีกสี: แทนจุดที่เป็นพื้นด้วยพื้นของช่องอีกสี
                int[] sw = new int[N];
                for (int k = 0; k < N; k++) {
                    int e = emptyRgb[1 - par][k];
                    sw[k] = cdist(cs[i].rgb[k], emptyRgb[par][k]) <= 60
                            ? (((e >> 16) & 255) * 30 + ((e >> 8) & 255) * 59 + (e & 255) * 11) / 100 : cs[i].gray[k];
                }
                samples.add(new Sample(sw, labels[i], 1 - par));
            }
        }
        occThr = (maxEmpty + minPiece) / 2f;
        learned = minPiece > maxEmpty;
        if (!learned) {
            // ช่องว่างบางช่องมีแสง/ลายทับ: หาเส้นแบ่งที่ผิดน้อยสุด ยอมได้ไม่เกิน 2 ช่อง
            float[] occ = new float[64];
            for (int i = 0; i < 64; i++) occ[i] = occScore(cs[i], i);
            float[] cand = occ.clone();
            Arrays.sort(cand);
            int bestErr = 99;
            for (int j = 0; j < 63; j++) {
                float t = (cand[j] + cand[j + 1]) / 2f;
                int err = 0;
                for (int i = 0; i < 64; i++) if ((occ[i] >= t) != (labels[i] != '.')) err++;
                if (err < bestErr) { bestErr = err; occThr = t; }
            }
            learned = bestErr <= 2;
        }
        float[] ws = new float[3], bs = new float[3];
        int wn = 0, bn = 0;
        for (int i = 0; i < 64; i++) {
            if (labels[i] == '.') continue;
            float[] m = pieceColor(cs[i], i);
            if (m == null) continue;
            if (Character.isUpperCase(labels[i])) { for (int k = 0; k < 3; k++) ws[k] += m[k]; wn++; }
            else { for (int k = 0; k < 3; k++) bs[k] += m[k]; bn++; }
        }
        for (int k = 0; k < 3; k++) { whiteCol[k] = ws[k] / Math.max(1, wn); blackCol[k] = bs[k] / Math.max(1, bn); }
        baseCount = samples.size();
        checkUniform();
    }

    private float occScore(Cell c, int i) {
        int par = ((i >> 3) + (i & 7)) & 1;
        int n = 0;
        for (int k = 0; k < N; k++) if (cdist(c.rgb[k], emptyRgb[par][k]) > 60) n++;
        return n / (float) N;
    }

    private int[] feature(Cell c, int i) {
        int par = ((i >> 3) + (i & 7)) & 1;
        int[] f = new int[N];
        for (int k = 0; k < N; k++) f[k] = cdist(c.rgb[k], emptyRgb[par][k]) > 60 ? c.gray[k] : -1;
        return f;
    }

    /** ระยะห่างระหว่างหน้าตาหมาก ยอมให้เลื่อนได้ ±2 จุด (หมากในเกมวางไม่ตรงกลางเป๊ะ) */
    private static float fdist(int[] a, int[] b) {
        float best = Float.MAX_VALUE;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                long d = 0;
                int n = 0;
                for (int y = 2; y < G - 2; y++) {
                    int yb = y + dy;
                    for (int x = 2; x < G - 2; x++) {
                        int xb = x + dx;
                        int va = a[y * G + x], vb = b[yb * G + xb];
                        n++;
                        d += Math.abs(va - vb);
                    }
                }
                float f = d / (float) n;
                if (f < best) best = f;
            }
        }
        return best;
    }

    /** ความสว่างเฉลี่ยของเนื้อหมาก */
    private static float bright(int[] f) {
        long s = 0;
        int n = 0;
        for (int v : f) if (v >= 0) { s += v; n++; }
        return n == 0 ? 0 : s / (float) n;
    }

    /**
     * สีเนื้อหมาก: มัธยฐานของจุดกลางช่อง (40% กลาง) ที่ต่างจากช่องว่าง
     * ใช้กลางช่องเพื่อตัดแสงเรืองรอบหมาก/กรอบไฮไลต์ของเกมออก และใช้มัธยฐานเพื่อไม่ให้ลายบนหมากดึงสีเพี้ยน
     */
    private float[] pieceColor(Cell c, int i) {
        int par = ((i >> 3) + (i & 7)) & 1;
        int[] rs = new int[N], gs = new int[N], bs = new int[N];
        int n = 0;
        int lo = Math.round(G * 0.30f), hi = Math.round(G * 0.70f);
        for (int y = lo; y < hi; y++) {
            for (int x = lo; x < hi; x++) {
                int k = y * G + x, p = c.rgb[k];
                if (cdist(p, emptyRgb[par][k]) <= 40) continue;
                rs[n] = (p >> 16) & 255;
                gs[n] = (p >> 8) & 255;
                bs[n] = p & 255;
                n++;
            }
        }
        if (n < 4) return null;
        return new float[]{med(rs, n), med(gs, n), med(bs, n)};
    }

    private static float med(int[] a, int n) {
        int[] b = Arrays.copyOf(a, n);
        Arrays.sort(b);
        return b[n / 2];
    }

    /** อ่านแค่ว่าแต่ละช่องว่าง / หมากขาว ('w') / หมากดำ ('b') — ใช้ติดตามตาเดิน แม่นกว่าการเดาชนิดหมาก */
    public char[] colors(Cell[] cs) {
        char[] out = new char[64];
        float c0 = (G - 1) / 2f, rad = 0.33f / 0.76f * G;   // รัศมี 0.33 ช่อง (ตัดแสงเรืองขอบหมากออก)
        for (int i = 0; i < 64; i++) {
            if (occScore(cs[i], i) < occThr) { out[i] = '.'; continue; }
            int par = ((i >> 3) + (i & 7)) & 1;
            // ให้แต่ละจุดบนตัวหมากโหวตว่าใกล้สีขาวหรือสีดำ (ทนกับเบี้ยหงายที่ตรงกลางเป็นรู)
            int vw = 0, vb = 0;
            for (int y = 0; y < G; y++) {
                for (int x = 0; x < G; x++) {
                    if ((x - c0) * (x - c0) + (y - c0) * (y - c0) > rad * rad) continue;
                    int k = y * G + x, p = cs[i].rgb[k];
                    if (cdist(p, emptyRgb[par][k]) <= 40) continue;
                    float r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                    float dw = Math.abs(r - whiteCol[0]) + Math.abs(g - whiteCol[1]) + Math.abs(b - whiteCol[2]);
                    float db = Math.abs(r - blackCol[0]) + Math.abs(g - blackCol[1]) + Math.abs(b - blackCol[2]);
                    if (Math.min(dw, db) > 160) continue;   // สีไม่ใกล้ทั้งสองฝั่ง (เงา, รู, ลวดลาย)
                    if (dw <= db) vw++; else vb++;
                }
            }
            out[i] = vw + vb == 0 ? '.' : vw >= vb ? 'w' : 'b';
        }
        return out;
    }

    /** เรียนเพิ่มจากเกมจริง: เก็บหน้าตาหมากที่อ่านได้ (จำกัดจำนวนต่อชนิด ตัวเก่าสุดออกก่อน) */
    public void addSample(Cell c, int i, char label) {
        if (!learned || label == '.' || label == '?') return;
        int par = ((i >> 3) + (i & 7)) & 1;
        int n = 0, oldest = -1;
        for (int k = baseCount; k < samples.size(); k++) {
            Sample s = samples.get(k);
            if (s.label == label && s.par == par) {
                if (oldest < 0) oldest = k;
                n++;
            }
        }
        if (n >= EXTRA_PER_KIND) samples.remove(oldest);
        samples.add(new Sample(c.gray.clone(), label, par));
    }

    /** ตัวอย่างชุดนี้อ่านตำแหน่งเริ่มของอีกชุดได้ถูกหมดไหม (= สกินเดียวกัน) */
    public boolean sameSkin(Cell[] startCells, char[] labels) {
        return learned && java.util.Arrays.equals(classify(startCells), labels);
    }

    /** รวมตัวอย่างที่เรียนเพิ่มจากชุดเก่าเข้ามา */
    public void mergeExtras(ChessVision old) {
        for (int k = old.baseCount; k < old.samples.size(); k++) {
            Sample s = old.samples.get(k);
            samples.add(new Sample(s.f, s.label, s.par));
        }
    }

    public void save(java.io.DataOutputStream o) throws java.io.IOException {
        o.writeInt(0x484B4332);
        for (int k = 0; k < 3; k++) { o.writeFloat(whiteCol[k]); o.writeFloat(blackCol[k]); }
        o.writeBoolean(makruk);
        o.writeFloat(occThr);
        for (int par = 0; par < 2; par++) for (int k = 0; k < N; k++) o.writeInt(emptyRgb[par][k]);
        o.writeInt(baseCount);
        o.writeInt(samples.size());
        for (Sample s : samples) {
            o.writeChar(s.label);
            o.writeByte(s.par);
            for (int k = 0; k < N; k++) o.writeByte(s.f[k]);
        }
    }

    public static ChessVision load(java.io.DataInputStream in) throws java.io.IOException {
        if (in.readInt() != 0x484B4332) throw new java.io.IOException("bad profile");
        ChessVision v = new ChessVision();
        for (int k = 0; k < 3; k++) { v.whiteCol[k] = in.readFloat(); v.blackCol[k] = in.readFloat(); }
        v.makruk = in.readBoolean();
        v.occThr = in.readFloat();
        v.emptyRgb = new int[2][N];
        for (int par = 0; par < 2; par++) for (int k = 0; k < N; k++) v.emptyRgb[par][k] = in.readInt();
        v.baseCount = in.readInt();
        int n = in.readInt();
        for (int j = 0; j < n; j++) {
            char label = in.readChar();
            int par = in.readByte();
            int[] f = new int[N];
            for (int k = 0; k < N; k++) f[k] = in.readByte() & 255;
            v.samples.add(new Sample(f, label, par));
        }
        v.learned = true;
        v.checkUniform();
        return v;
    }

    private void checkUniform() {
        long d = 0;
        for (int k = 0; k < N; k++) d += cdist(emptyRgb[0][k], emptyRgb[1][k]);
        uniform = d / (float) N < 30;
    }

    /** ระยะที่ใกล้สุดจากช่องนี้ไปยังตัวอย่างชนิด label (ไม่ใช่ label เมื่อ not = true) */
    private float distTo(Cell c, int i, char label, boolean not) {
        int par = ((i >> 3) + (i & 7)) & 1;
        float best = Float.MAX_VALUE;
        for (Sample s : samples) {
            if (!uniform && s.par != par) continue;
            if ((s.label == label) == not) continue;
            float d = fdist(c.gray, s.f);
            if (d < best) best = d;
        }
        return best;
    }

    /** อ่านทั้งกระดานแล้วแก้ขุนให้มีฝั่งละ 1 (ขุนอ่านพลาดเป็นหมากอื่นบ่อยสุด) */
    public char[] classifyFixed(Cell[] cs) {
        char[] b = classify(cs);
        for (int side = 0; side < 2; side++) {
            char K = side == 0 ? 'K' : 'k';
            int n = 0;
            for (char ch : b) if (ch == K) n++;
            if (n == 1) continue;
            int best = -1;
            float bestCost = Float.MAX_VALUE;
            for (int i = 0; i < 64; i++) {
                if (b[i] == '.' || Character.isUpperCase(b[i]) != (side == 0)) continue;
                if (n > 1 && b[i] != K) continue;
                float cost = distTo(cs[i], i, K, false) - (n == 0 ? distTo(cs[i], i, K, true) : 0);
                if (cost < bestCost) { bestCost = cost; best = i; }
            }
            if (best < 0) continue;
            if (n == 0) b[best] = K;
            else {
                for (int i = 0; i < 64; i++) {
                    if (b[i] != K || i == best) continue;
                    // ขุนเกิน: ให้เป็นหมากฝั่งเดียวกันที่ใกล้รองลงมา
                    int par = ((i >> 3) + (i & 7)) & 1;
                    float bd = Float.MAX_VALUE;
                    char lab = b[i];
                    for (Sample s : samples) {
                        if (!uniform && s.par != par) continue;
                        if (s.label == K || Character.isUpperCase(s.label) != (side == 0)) continue;
                        float d = fdist(cs[i].gray, s.f);
                        if (d < bd) { bd = d; lab = s.label; }
                    }
                    b[i] = lab;
                }
            }
        }
        return b;
    }

    /** หมากส่วนใหญ่อยู่แถวเริ่มเกมไหม (กันแตะปุ่มกลางเกมแล้วจำผิด) */
    public static boolean nearStart(Cell[] cs, boolean makruk) {
        Integer[] ord = new Integer[64];
        for (int i = 0; i < 64; i++) ord[i] = i;
        Arrays.sort(ord, (a, b) -> Float.compare(cs[b].edge, cs[a].edge));
        boolean[] want = new boolean[8];
        for (int r : startRows(makruk)) want[r] = true;
        int in = 0;
        for (int k = 0; k < 32; k++) if (want[ord[k] >> 3]) in++;
        return in >= 29;
    }

    /** อ่านทั้งกระดาน คืนตัวอักษรต่อช่องบนจอ */
    public char[] classify(Cell[] cs) {
        char[] out = new char[64];
        float distSum = 0;
        int distN = 0;
        for (int i = 0; i < 64; i++) {
            if (occScore(cs[i], i) < occThr) {
                out[i] = '.';
                continue;
            }
            int par = ((i >> 3) + (i & 7)) & 1;
            float best = Float.MAX_VALUE;
            char lab = '?';
            for (Sample s : samples) {
                if (!uniform && s.par != par) continue;
                float d = fdist(cs[i].gray, s.f);
                if (d < best) {
                    best = d;
                    lab = s.label;
                }
            }
            out[i] = lab;
            distSum += best;
            distN++;
        }
        lastAvgDist = distN == 0 ? Float.MAX_VALUE : distSum / distN;
        return out;
    }
}
