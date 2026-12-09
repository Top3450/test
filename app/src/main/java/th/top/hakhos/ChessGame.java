package th.top.hakhos;

/**
 * สถานะเกมหมากรุก: แปลงกระดานบนจอเป็น FEN ส่งเอนจิน และแปลงตาเดินของเอนจินกลับเป็นช่องบนจอ
 * ฝั่งเรา = ฝั่งล่างจอเสมอ. std = พิกัดมาตรฐาน (แถว 0 = rank 8, คอลัมน์ 0 = file a)
 */
public final class ChessGame {
    public final boolean makruk;
    public boolean playerWhite = true;
    public char sideToMove = 'w';
    private char[] std;                 // 64 ช่อง พิกัดมาตรฐาน
    private boolean cK = true, cQ = true, ck = true, cq = true;
    private String ep = "-";
    private int fullmove = 1;

    // แถวหลังตอนเริ่ม พิกัดมาตรฐาน (file a..h)
    private static final String CHESS_BLACK = "rnbqkbnr", CHESS_WHITE = "RNBQKBNR";
    private static final String MAKRUK_BLACK = "rnsmksnr", MAKRUK_WHITE = "RNSKMSNR";

    public ChessGame(boolean makruk) {
        this.makruk = makruk;
    }

    public String variant() {
        return makruk ? "makruk" : "chess";
    }

    public int toStd(int screen) {
        return playerWhite ? screen : 63 - screen;
    }

    public int toScreen(int stdIdx) {
        return playerWhite ? stdIdx : 63 - stdIdx;
    }

    /** ป้ายตำแหน่งเริ่มเกมต่อช่องบนจอ */
    public char[] startLabelsScreen() {
        char[] s = new char[64];
        java.util.Arrays.fill(s, '.');
        String bk = makruk ? MAKRUK_BLACK : CHESS_BLACK, wt = makruk ? MAKRUK_WHITE : CHESS_WHITE;
        int bp = makruk ? 2 : 1, wp = makruk ? 5 : 6;
        for (int f = 0; f < 8; f++) {
            s[f] = bk.charAt(f);
            s[bp * 8 + f] = 'p';
            s[wp * 8 + f] = 'P';
            s[56 + f] = wt.charAt(f);
        }
        char[] out = new char[64];
        for (int i = 0; i < 64; i++) out[i] = s[toStd(i)];
        return out;
    }

    public void reset() {
        std = null;
        sideToMove = 'w';
        cK = cQ = ck = cq = !makruk;
        ep = "-";
        fullmove = 1;
    }

    /** ตรวจกระดานคร่าวๆ ว่าเป็นไปได้ (มีขุน/คิง ฝั่งละ 1) */
    public static boolean plausible(char[] screen) {
        int wk = 0, bk = 0, wn = 0, bn = 0;
        for (char c : screen) {
            if (c == '?') return false;
            if (c == 'K') wk++;
            if (c == 'k') bk++;
            if (Character.isUpperCase(c)) wn++;
            if (Character.isLowerCase(c)) bn++;
        }
        return wk == 1 && bk == 1 && wn <= 16 && bn <= 16;
    }

    /**
     * รับกระดานใหม่ (พิกัดจอ). คืน true ถ้ากระดานเปลี่ยน แล้วอัปเดตว่าใครเดิน สิทธิ์เข้าป้อม และ en passant
     */
    public boolean update(char[] screen) {
        char[] n = new char[64];
        for (int i = 0; i < 64; i++) n[toStd(i)] = screen[i];
        if (std == null) {
            std = n;
            cK = !makruk && n[60] == 'K' && n[63] == 'R';
            cQ = !makruk && n[60] == 'K' && n[56] == 'R';
            ck = !makruk && n[4] == 'k' && n[7] == 'r';
            cq = !makruk && n[4] == 'k' && n[0] == 'r';
            return true;
        }
        if (java.util.Arrays.equals(std, n)) return false;
        char mover = 0;
        int from = -1, to = -1;
        for (int i = 0; i < 64; i++) {
            if (n[i] == std[i]) continue;
            if (n[i] != '.') {
                char col = Character.isUpperCase(n[i]) ? 'w' : 'b';
                if (mover == 0 || Character.toLowerCase(n[i]) == 'k') mover = col;
                if (Character.toLowerCase(n[i]) != 'r' || to < 0) to = i;
            } else if (std[i] != '.') {
                if (from < 0 || Character.toLowerCase(std[i]) == 'k') from = i;
            }
        }
        // สิทธิ์เข้าป้อม
        if (n[60] != 'K') { cK = false; cQ = false; }
        if (n[4] != 'k') { ck = false; cq = false; }
        if (n[63] != 'R') cK = false;
        if (n[56] != 'R') cQ = false;
        if (n[7] != 'r') ck = false;
        if (n[0] != 'r') cq = false;
        // en passant (หมากรุกสากล)
        ep = "-";
        if (!makruk && from >= 0 && to >= 0 && Character.toLowerCase(n[to]) == 'p'
                && Math.abs((from >> 3) - (to >> 3)) == 2 && (from & 7) == (to & 7)) {
            int mid = ((from >> 3) + (to >> 3)) / 2 * 8 + (from & 7);
            ep = sqName(mid);
        }
        lastTo = to >= 0 ? toScreen(to) : -1;
        if (mover != 0) {
            if (mover == 'b') fullmove++;
            sideToMove = mover == 'w' ? 'b' : 'w';
        }
        std = n;
        return true;
    }

    /** ช่องปลายทางของตาที่เพิ่งเดิน (พิกัดจอ) หรือ -1 */
    public int lastTo = -1;

    private static char colorOf(char p) {
        return p == '.' ? '.' : Character.isUpperCase(p) ? 'w' : 'b';
    }

    /** ชนิดหมากที่ช่องบนจอ (ตามที่ติดตามไว้) */
    public char pieceAtScreen(int screen) {
        return std == null ? '.' : std[toStd(screen)];
    }

    /** กระดานตามพิกัดจอ (ตัวอักษรหมาก) */
    public char[] screenBoard() {
        char[] o = new char[64];
        for (int i = 0; i < 64; i++) o[i] = std[toStd(i)];
        return o;
    }

    /**
     * ติดตามตาเดินจาก "สีในแต่ละช่อง" อย่างเดียว ชนิดหมากรู้จากตาก่อนๆ จึงไม่พลาดเพราะอ่านรูปหมากผิด
     * คืน 0 = ไม่เปลี่ยน, 1 = เดินแล้ว, -1 = อธิบายไม่ได้ (อ่านจอผิด หรือพลาดไปหลายตา)
     * hint = ชนิดหมากที่อ่านจากรูป ใช้แค่ตอนหมากรุกสากลเลื่อนขั้น
     */
    public int track(char[] scrColor, char[] hint) {
        char[] col = new char[64], hn = new char[64];
        for (int i = 0; i < 64; i++) { col[toStd(i)] = scrColor[i]; hn[toStd(i)] = hint[i]; }
        boolean anyEmptied = false;
        for (int i = 0; i < 64; i++) if (std[i] != '.' && col[i] == '.') anyEmptied = true;
        if (!anyEmptied) return 0;   // ทุกตาเดินต้องมีช่องที่ว่างลง: ถ้าไม่มี = สีเพี้ยนชั่วคราว ไม่สนใจ
        for (int pass = 0; pass < 2; pass++) {
            char c = pass == 0 ? sideToMove : (sideToMove == 'w' ? 'b' : 'w');
            java.util.List<Integer> from = new java.util.ArrayList<>(), to = new java.util.ArrayList<>();
            int lost = -1, lostN = 0;
            for (int i = 0; i < 64; i++) {
                char was = colorOf(std[i]), now = col[i];
                if (was == now) continue;
                if (was == c && now == '.') from.add(i);
                else if (now == c) to.add(i);
                else if (was != '.' && was != c && now == '.') { lost = i; lostN++; }
            }
            if (from.isEmpty() || to.isEmpty()) continue;
            // เข้าป้อม (หมากรุกสากล)
            if (!makruk && from.size() == 2) {
                int kf = -1, rf = -1;
                for (int f : from) { if (Character.toLowerCase(std[f]) == 'k') kf = f; else if (Character.toLowerCase(std[f]) == 'r') rf = f; }
                if (kf >= 0 && rf >= 0) {
                    int kt = -1, rt = -1;
                    for (int t : to) {
                        if ((t >> 3) == (kf >> 3) && Math.abs((t & 7) - (kf & 7)) == 2) kt = t;
                        else if ((t >> 3) == (kf >> 3)) rt = t;
                    }
                    if (kt >= 0 && rt >= 0) {
                        std[rt] = std[rf];
                        std[rf] = '.';
                        applyTracked(kf, kt, -1, hn);
                        return 1;
                    }
                }
            }
            // หาคู่ (จาก, ไป) ที่หมากชนิดนั้นเดินได้จริง ตัดช่องที่สีเพี้ยนทิ้ง
            int bf = -1, bt = -1, found = 0;
            for (int f : from) {
                for (int t : to) {
                    if (!canReach(std, f, t, lostN > 0 ? lost : -1)) continue;
                    if (found == 0 || (std[t] == '.' && colorOf(std[bt]) != '.')) { bf = f; bt = t; }
                    found++;
                }
            }
            if (found >= 1) {
                int ep = -1;
                if (!makruk && lostN == 1 && Character.toLowerCase(std[bf]) == 'p' && std[bt] == '.'
                        && (bf & 7) != (bt & 7) && lost == (bf >> 3) * 8 + (bt & 7)) ep = lost;
                applyTracked(bf, bt, ep, hn);
                return 1;
            }
        }
        return -1;
    }

    /** หมากชนิดนี้เดินจาก f ไป t ได้ไหม (ตามกติกา ไม่เช็กรุก) */
    private boolean canReach(char[] b, int f, int t, int epSq) {
        char p = b[f];
        boolean white = Character.isUpperCase(p);
        char k = Character.toLowerCase(p);
        int fr = f >> 3, fc = f & 7, tr = t >> 3, tc = t & 7, dr = tr - fr, dc = tc - fc;
        int adr = Math.abs(dr), adc = Math.abs(dc);
        int fwd = white ? -1 : 1;   // ขาวเดินขึ้น (แถวลดลง)
        boolean capture = b[t] != '.';
        if (capture && Character.isUpperCase(b[t]) == white) return false;
        switch (k) {
            case 'k':
                return adr <= 1 && adc <= 1 || (!makruk && adr == 0 && adc == 2);
            case 'n':
                return adr * adc == 2;
            case 'r':
                return (dr == 0 || dc == 0) && clear(b, f, t);
            case 'b':
                return adr == adc && clear(b, f, t);
            case 'q':
                return makruk ? (adr == 1 && adc == 1) : ((dr == 0 || dc == 0 || adr == adc) && clear(b, f, t));
            case 'm':
                return adr == 1 && adc == 1;
            case 's':
                return (adr == 1 && adc == 1) || (dr == fwd && dc == 0);
            case 'p':
                if (dc == 0 && !capture) {
                    if (dr == fwd) return true;
                    int startRow = white ? 6 : 1;
                    return !makruk && dr == 2 * fwd && fr == startRow && b[fr * 8 + fc + 0 + fwd * 8] == '.';
                }
                return adc == 1 && dr == fwd && (capture || epSq >= 0);
            default:
                return true;
        }
    }

    private static boolean clear(char[] b, int f, int t) {
        int dr = Integer.signum((t >> 3) - (f >> 3)), dc = Integer.signum((t & 7) - (f & 7));
        int r = (f >> 3) + dr, c = (f & 7) + dc;
        while (r * 8 + c != t) {
            if (b[r * 8 + c] != '.') return false;
            r += dr;
            c += dc;
        }
        return true;
    }

    private void applyTracked(int from, int to, int lostSq, char[] hint) {
        char[] n = std.clone();
        char p = n[from];
        n[from] = '.';
        if (lostSq >= 0) n[lostSq] = '.';
        int tr = to >> 3;
        if (makruk) {
            if (p == 'P' && tr <= 2) p = 'M';          // เบี้ยถึงแถว 6 = เบี้ยหงาย (เดินแบบเม็ด)
            if (p == 'p' && tr >= 5) p = 'm';
        } else {
            if (p == 'P' && tr == 0) p = "QRBN".indexOf(hint[to]) >= 0 ? hint[to] : 'Q';
            if (p == 'p' && tr == 7) p = "qrbn".indexOf(hint[to]) >= 0 ? hint[to] : 'q';
        }
        n[to] = p;
        char[] screen = new char[64];
        for (int i = 0; i < 64; i++) screen[toScreen(i)] = n[i];
        update(screen);
    }

    /** อ่านไม่ออกหลายครั้ง: เชื่อชนิดหมากจากรูปแทน (เบี้ยที่อยู่แถวเลื่อนขั้นแล้วให้เป็นหมากเลื่อนขั้น) */
    public void resync(char[] screenLabels) {
        char[] s2 = screenLabels.clone();
        for (int i = 0; i < 64; i++) {
            int r = toStd(i) >> 3;
            if (s2[i] == 'P' && (makruk ? r <= 2 : r == 0)) s2[i] = makruk ? 'M' : 'Q';
            if (s2[i] == 'p' && (makruk ? r >= 5 : r == 7)) s2[i] = makruk ? 'm' : 'q';
        }
        update(s2);
    }

    /** ตำแหน่งถูกกติกาพอจะส่งเอนจินไหม (กันเอนจินล่ม) */
    public boolean valid() {
        int wk = -1, bk = -1, nwk = 0, nbk = 0;
        for (int i = 0; i < 64; i++) {
            char p = std[i];
            if (p == 'K') { wk = i; nwk++; }
            if (p == 'k') { bk = i; nbk++; }
            int r = i >> 3;
            if (p == 'P' && (makruk ? r <= 2 : r == 0 || r == 7)) return false;
            if (p == 'p' && (makruk ? r >= 5 : r == 0 || r == 7)) return false;
        }
        if (nwk != 1 || nbk != 1) return false;
        // ฝั่งที่เพิ่งเดินต้องไม่ถูกรุกค้างอยู่ (ไม่งั้นฝั่งที่จะเดินกินขุนได้)
        int target = sideToMove == 'w' ? bk : wk;
        for (int i = 0; i < 64; i++) {
            char p = std[i];
            if (p == '.' || (Character.isUpperCase(p) != (sideToMove == 'w'))) continue;
            if (canReach(std, i, target, -1)) return false;
        }
        return true;
    }

    public boolean myTurn() {
        return (sideToMove == 'w') == playerWhite;
    }

    private static String sqName(int i) {
        return "" + (char) ('a' + (i & 7)) + (char) ('8' - (i >> 3));
    }

    public String fen() {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < 8; r++) {
            int empty = 0;
            for (int c = 0; c < 8; c++) {
                char p = std[r * 8 + c];
                if (p == '.') {
                    empty++;
                    continue;
                }
                if (empty > 0) sb.append(empty);
                empty = 0;
                sb.append(p);
            }
            if (empty > 0) sb.append(empty);
            if (r < 7) sb.append('/');
        }
        String cast = makruk ? "-" : ((cK ? "K" : "") + (cQ ? "Q" : "") + (ck ? "k" : "") + (cq ? "q" : ""));
        if (cast.isEmpty()) cast = "-";
        return sb + " " + sideToMove + " " + cast + " " + (makruk ? "-" : ep) + " 0 " + fullmove;
    }

    /** ตาเดิน UCI เช่น e2e4 -> {fromScreen, toScreen} */
    public int[] uciToScreen(String uci) {
        if (uci == null || uci.length() < 4) return null;
        int ff = uci.charAt(0) - 'a', fr = uci.charAt(1) - '1', tf = uci.charAt(2) - 'a', tr = uci.charAt(3) - '1';
        if (ff < 0 || ff > 7 || tf < 0 || tf > 7 || fr < 0 || fr > 7 || tr < 0 || tr > 7) return null;
        return new int[]{toScreen((7 - fr) * 8 + ff), toScreen((7 - tr) * 8 + tf)};
    }
}
