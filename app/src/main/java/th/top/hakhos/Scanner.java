package th.top.hakhos;

/**
 * อ่านกระดานแบบไม่ล็อกสี (รองรับสกินหมาก):
 * - เทียบสีกลางช่องกับสีพื้นช่องเดียวกัน (มุมช่อง) เพื่อหาว่ามีหมากไหม
 * - แบ่งหมากเป็น 2 กลุ่มด้วยสี (k-means) แล้วให้กลุ่มที่อยู่ "ล่าง" เป็นฝั่งเรา
 * - นับกรอบเขียวที่เกมวาดรอบหมากที่เดินได้ ใช้บอกว่าถึงตาเรา
 */
public final class Scanner {
    public static final class Scan {
        public final boolean[] occ = new boolean[64];
        public final float[][] col = new float[64][];
        public final boolean[] green = new boolean[64];
        public int count;
    }

    public static float[] DEBUG;

    private Scanner() {
    }

    private static float[] hsv(int R, int G, int B) {
        int mx = Math.max(R, Math.max(G, B)), mn = Math.min(R, Math.min(G, B));
        float h = 0, d = mx - mn;
        if (d > 0) {
            if (mx == R) h = ((G - B) / d) % 6f;
            else if (mx == G) h = (B - R) / d + 2f;
            else h = (R - G) / d + 4f;
            h *= 60f;
            if (h < 0) h += 360f;
        }
        return new float[]{h, mx == 0 ? 0 : d / mx, mx / 255f};
    }

    /** จำนวนช่องที่เห็นว่ามีหมากในการอ่านครั้งล่าสุด (ไว้บอกบนแถบข้อความเมื่ออ่านไม่ได้) */
    public static volatile int lastCount;

    public static Scan scan(BoardReader.Pixels px, float left, float top, float size) {
        Scan sc = scan(px, left, top, size, true);
        if (sc == null) {
            int c1 = lastCount;
            sc = scan(px, left, top, size, false);   // ลองแบบเดิม (ไม่ใช้สีพื้นรวม) เผื่อแบบใหม่พลาดกับภาพนี้
            if (sc == null) lastCount = c1;
        }
        return sc;
    }

    private static Scan scan(BoardReader.Pixels px, float left, float top, float size, boolean useGlobal) {
        float s = size / 8f;
        Scan sc = new Scan();
        int step = Math.max(1, Math.round(s / 24f));
        // สีพื้นช่องดำรวมทั้งกระดาน: ใช้แทนเมื่อมุมช่องถูกฝาบัง (ฮอส = ฝาซ้อนเยื้องจนทับมุมช่อง)
        int[] gr = new int[32], gg = new int[32], gb = new int[32];
        int gn = 0;
        for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
            if (((r + c) & 1) == 0) continue;
            int[] cr = new int[3], cg = new int[3], cb = new int[3];
            float[][] cs = {{0.16f, 0.16f}, {0.16f, 0.84f}, {0.84f, 0.84f}};
            for (int k = 0; k < 3; k++) {
                int p = px.rgb(Math.round(left + (c + cs[k][0]) * s), Math.round(top + (r + cs[k][1]) * s));
                cr[k] = (p >> 16) & 255; cg[k] = (p >> 8) & 255; cb[k] = p & 255;
            }
            gr[gn] = median(cr, 3); gg[gn] = median(cg, 3); gb[gn] = median(cb, 3); gn++;
        }
        int GR = median(gr, gn), GG = median(gg, gn), GB = median(gb, gn);
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                if (((r + c) & 1) == 0) continue;
                int i = r * 8 + c;
                float x0 = left + c * s, y0 = top + r * s;
                /* สีพื้น: มัธยฐานจาก 3 มุม (เว้นมุมขวาบนที่มีเลขช่อง) */
                int[] rs = new int[300], gs = new int[300], bs = new int[300];
                int n = 0;
                float[][] corners = {{0.11f, 0.11f}, {0.11f, 0.79f}, {0.79f, 0.79f}};
                for (float[] cn : corners) {
                    for (float y = y0 + cn[1] * s; y < y0 + (cn[1] + 0.10f) * s && n < 300; y += step) {
                        for (float x = x0 + cn[0] * s; x < x0 + (cn[0] + 0.10f) * s && n < 300; x += step) {
                            int p = px.rgb(Math.round(x), Math.round(y));
                            rs[n] = (p >> 16) & 255;
                            gs[n] = (p >> 8) & 255;
                            bs[n] = p & 255;
                            n++;
                        }
                    }
                }
                if (n == 0) return null;
                int br = median(rs, n), bgc = median(gs, n), bb = median(bs, n);
                if (useGlobal && Math.abs(br - GR) + Math.abs(bgc - GG) + Math.abs(bb - GB) > 70) {
                    // มุมช่องไม่ใช่สีพื้นปกติ: อาจเป็นฝาฮอสบังมุม (กลางช่องมีลวดลายฝา) หรือแค่ช่องถูกไฮไลต์สี (กลางช่องเรียบ)
                    float cx0 = x0 + 0.5f * s, cy0 = y0 + 0.5f * s, rr0 = 0.22f * s;
                    double sum = 0, sum2 = 0;
                    int nn = 0;
                    for (float y = cy0 - rr0; y <= cy0 + rr0; y += step) {
                        for (float x = cx0 - rr0; x <= cx0 + rr0; x += step) {
                            int p = px.rgb(Math.round(x), Math.round(y));
                            double lum = 0.299 * ((p >> 16) & 255) + 0.587 * ((p >> 8) & 255) + 0.114 * (p & 255);
                            sum += lum; sum2 += lum * lum; nn++;
                        }
                    }
                    double sd = nn > 1 ? Math.sqrt(Math.max(0, sum2 / nn - (sum / nn) * (sum / nn))) : 0;
                    if (DEBUG != null) DEBUG[i] = -(float) sd;
                    if (sd > 22) { br = GR; bgc = GG; bb = GB; }   // ฝา ≥28, ช่องไฮไลต์ที่เห็นลายไม้ ~17
                }
                /* กรอบเขียวรอบช่อง (แถบขอบนอก 10%) */
                int gcount = 0, gtotal = 0;
                for (float y = y0 + 0.01f * s; y < y0 + 0.99f * s; y += step) {
                    for (float x = x0 + 0.01f * s; x < x0 + 0.99f * s; x += step) {
                        float fx = (x - x0) / s, fy = (y - y0) / s;
                        if (fx > 0.1f && fx < 0.9f && fy > 0.1f && fy < 0.9f) continue;
                        int p = px.rgb(Math.round(x), Math.round(y));
                        float[] h = hsv((p >> 16) & 255, (p >> 8) & 255, p & 255);
                        gtotal++;
                        if (h[0] >= 85 && h[0] <= 160 && h[1] > 0.45f && h[2] > 0.35f) gcount++;
                    }
                }
                sc.green[i] = gtotal > 0 && gcount >= Math.max(4, gtotal * 0.06f);
                /* กลางช่อง: นับพิกเซลที่ต่างจากพื้น */
                float cx = x0 + 0.5f * s, cy = y0 + 0.5f * s, rad = 0.28f * s;
                int tot = 0, diff = 0, sat = 0;
                long sr = 0, sg = 0, sb = 0;
                for (float y = cy - rad; y <= cy + rad; y += step) {
                    for (float x = cx - rad; x <= cx + rad; x += step) {
                        if ((x - cx) * (x - cx) + (y - cy) * (y - cy) > rad * rad) continue;
                        int p = px.rgb(Math.round(x), Math.round(y));
                        int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
                        tot++;
                        if (Math.abs(R - br) + Math.abs(G - bgc) + Math.abs(B - bb) > 90) {
                            diff++;
                            float[] hv = hsv(R, G, B);
                            if (hv[1] > 0.55f && hv[2] > 0.35f) sat++;
                            sr += R;
                            sg += G;
                            sb += B;
                        }
                    }
                }
                if (DEBUG != null && tot > 0) DEBUG[i] = diff / (float) tot;
                if (tot > 0 && diff >= tot * 0.6f) { // หมากจริง ≥0.76, ช่องว่าง ≤0.3
                    sc.occ[i] = true;
                    sc.col[i] = new float[]{sr / (float) diff, sg / (float) diff, sb / (float) diff, 300f * sat / diff};
                    sc.count++;
                }
            }
        }
        lastCount = sc.count;
        if (sc.count < 2 || sc.count > 24) return null;
        return sc;
    }

    /**
     * ฮอส = ฝาซ้อนสองชั้น ฝาหลังเยื้องออกไปทางหนึ่งจนเกือบชนขอบช่อง
     * ดูแถบแคบๆ ใกล้ขอบช่องทั้ง 4 ด้าน (ช่วงกลาง เลี่ยงมุมที่มีกรอบเขียว/เลขช่อง):
     * หมากธรรมดา = พื้นช่องทั้ง 4 แถบ, ฮอส = มีฝาโผล่ 1 แถบ
     * คืนค่า 0..1 (≥0.5 = ฮอส)
     */
    public static float kingScore(BoardReader.Pixels px, float left, float top, float size, int i) {
        float s = size / 8f;
        int r = i >> 3, c = i & 7;
        float x0 = left + c * s, y0 = top + r * s;
        int[][] band = new int[4][];
        int[] cnt = new int[4];
        int step = Math.max(1, Math.round(s / 40f));
        for (int side = 0; side < 4; side++) {
            int[] v = new int[400];
            int n = 0;
            for (float u = 0.28f; u <= 0.72f; u += step / s) {
                for (float d = 0.06f; d <= 0.13f; d += step / s) {
                    float fx = side == 0 ? d : side == 1 ? 1 - d : u, fy = side == 0 || side == 1 ? u : side == 2 ? d : 1 - d;
                    if (n < 400) v[n++] = px.rgb(Math.round(x0 + fx * s), Math.round(y0 + fy * s));
                }
            }
            band[side] = v;
            cnt[side] = n;
        }
        // สีพื้นช่อง = มัธยฐานของทั้ง 4 แถบ (อย่างน้อย 3 แถบเป็นพื้น)
        int tot = cnt[0] + cnt[1] + cnt[2] + cnt[3];
        int[] rs = new int[tot], gs = new int[tot], bs = new int[tot];
        int k = 0;
        for (int side = 0; side < 4; side++) for (int j = 0; j < cnt[side]; j++) {
            int p = band[side][j];
            rs[k] = (p >> 16) & 255; gs[k] = (p >> 8) & 255; bs[k] = p & 255; k++;
        }
        int br = median(rs, tot), bgc = median(gs, tot), bb = median(bs, tot);
        float mx = 0, mn = 1;
        for (int side = 0; side < 4; side++) {
            int d = 0;
            for (int j = 0; j < cnt[side]; j++) {
                int p = band[side][j];
                int R = (p >> 16) & 255, G = (p >> 8) & 255, B = p & 255;
                if (Math.abs(R - br) + Math.abs(G - bgc) + Math.abs(B - bb) > 80) d++;
            }
            float f = cnt[side] == 0 ? 0 : d / (float) cnt[side];
            mx = Math.max(mx, f);
            mn = Math.min(mn, f);
        }
        return mx - mn;
    }

    private static int median(int[] a, int n) {
        int[] b = java.util.Arrays.copyOf(a, n);
        java.util.Arrays.sort(b);
        return b[n / 2];
    }

    public static float dist(float[] a, float[] b) {
        float d = 0;
        for (int k = 0; k < a.length; k++) d += Math.abs(a[k] - b[k]);
        return d;
    }

    /**
     * แบ่งหมากเป็น 2 กลุ่มตามสี คืน label 0/1 ต่อช่อง (-1 = ว่าง)
     * ลองหลายจุดเริ่ม (สีที่จำไว้ / ครึ่งล่าง-ครึ่งบน / สองตัวที่สีต่างกันสุด) แล้วเลือกแบบที่กลุ่มแน่นสุด
     * กลุ่ม 0 = กลุ่มที่เริ่มจาก init0 (ถ้าผลนั้นถูกเลือก)
     */
    public static int[] cluster(Scan sc, float[][] centroids, float[] init0, float[] init1) {
        int[] best = null;
        float bestSse = Float.MAX_VALUE;
        float[][] bestC = null;
        java.util.List<float[][]> inits = new java.util.ArrayList<>();
        if (init0 != null && init1 != null && dist(init0, init1) > 40) inits.add(new float[][]{init0.clone(), init1.clone()});
        float[] lo = new float[4], hi = new float[4];
        int nlo = 0, nhi = 0, first = -1;
        for (int i = 0; i < 64; i++) {
            if (!sc.occ[i]) continue;
            if (first < 0) first = i;
            if ((i >> 3) >= 4) { for (int k = 0; k < 4; k++) lo[k] += sc.col[i][k]; nlo++; }
            else { for (int k = 0; k < 4; k++) hi[k] += sc.col[i][k]; nhi++; }
        }
        int[] empty = new int[64];
        java.util.Arrays.fill(empty, -1);
        if (first < 0) return empty;
        if (nlo > 0 && nhi > 0) {
            for (int k = 0; k < 4; k++) { lo[k] /= nlo; hi[k] /= nhi; }
            inits.add(new float[][]{lo, hi});
        }
        int a = first;
        float d = -1;
        for (int i = 0; i < 64; i++) if (sc.occ[i] && dist(sc.col[i], sc.col[first]) > d) { d = dist(sc.col[i], sc.col[first]); a = i; }
        int b = a;
        d = -1;
        for (int i = 0; i < 64; i++) if (sc.occ[i] && dist(sc.col[i], sc.col[a]) > d) { d = dist(sc.col[i], sc.col[a]); b = i; }
        inits.add(new float[][]{sc.col[a].clone(), sc.col[b].clone()});

        for (float[][] in : inits) {
            float[] c0 = in[0].clone(), c1 = in[1].clone();
            int[] lab = new int[64];
            int n0 = 0, n1 = 0;
            for (int it = 0; it < 12; it++) {
                java.util.Arrays.fill(lab, -1);
                float[] s0 = new float[4], s1 = new float[4];
                n0 = 0;
                n1 = 0;
                for (int i = 0; i < 64; i++) {
                    if (!sc.occ[i]) continue;
                    if (dist(sc.col[i], c0) <= dist(sc.col[i], c1)) {
                        lab[i] = 0; n0++;
                        for (int k = 0; k < 4; k++) s0[k] += sc.col[i][k];
                    } else {
                        lab[i] = 1; n1++;
                        for (int k = 0; k < 4; k++) s1[k] += sc.col[i][k];
                    }
                }
                if (n0 > 0) for (int k = 0; k < 4; k++) c0[k] = s0[k] / n0;
                if (n1 > 0) for (int k = 0; k < 4; k++) c1[k] = s1[k] / n1;
            }
            if (n0 == 0 || n1 == 0) continue;
            float sse = 0;
            for (int i = 0; i < 64; i++) if (lab[i] >= 0) sse += dist(sc.col[i], lab[i] == 0 ? c0 : c1);
            if (sse < bestSse - 1e-3f) {
                bestSse = sse;
                best = lab;
                bestC = new float[][]{c0, c1};
            }
        }
        if (best == null || dist(bestC[0], bestC[1]) < 20) {
            // สีเดียวทั้งกระดาน
            float[] m = new float[4];
            int n = 0;
            for (int i = 0; i < 64; i++) if (sc.occ[i]) { empty[i] = 0; n++; for (int k = 0; k < 4; k++) m[k] += sc.col[i][k]; }
            for (int k = 0; k < 4; k++) m[k] /= n;
            centroids[0] = m;
            centroids[1] = null;
            return empty;
        }
        centroids[0] = bestC[0];
        centroids[1] = bestC[1];
        return best;
    }
}
