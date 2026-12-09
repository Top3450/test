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
        java.util.List<Integer> diff = new java.util.ArrayList<>();
        for (int i = 0; i < 64; i++) if (colorOf(std[i]) != col[i]) diff.add(i);
        if (diff.isEmpty()) return 0;
        for (int pass = 0; pass < 2; pass++) {
            char c = pass == 0 ? sideToMove : (sideToMove == 'w' ? 'b' : 'w');
            java.util.List<Integer> from = new java.util.ArrayList<>(), to = new java.util.ArrayList<>(), lost = new java.util.ArrayList<>();
            boolean bad = false;
            for (int i : diff) {
                char was = colorOf(std[i]), now = col[i];
                if (was == c && now == '.') from.add(i);
                else if (now == c) to.add(i);
                else if (was != '.' && was != c && now == '.') lost.add(i);   // en passant
                else bad = true;
            }
            if (bad) continue;
            if (from.size() == 1 && to.size() == 1 && lost.size() <= 1) {
                applyTracked(from.get(0), to.get(0), lost.isEmpty() ? -1 : lost.get(0), hn);
                return 1;
            }
            if (!makruk && from.size() == 2 && to.size() == 2 && lost.isEmpty()) {   // เข้าป้อม
                int kf = -1, kt = -1, rf = -1, rt = -1;
                for (int f : from) { if (Character.toLowerCase(std[f]) == 'k') kf = f; else rf = f; }
                if (kf >= 0 && rf >= 0) {
                    for (int t : to) { if (Math.abs((t & 7) - (kf & 7)) == 2) kt = t; else rt = t; }
                    if (kt >= 0 && rt >= 0) {
                        std[rt] = std[rf];
                        std[rf] = '.';
                        applyTracked(kf, kt, -1, hn);
                        return 1;
                    }
                }
            }
        }
        return -1;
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

    /** อ่านไม่ออกหลายครั้ง: เชื่อชนิดหมากจากรูปแทน */
    public void resync(char[] screenLabels) {
        update(screenLabels);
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
