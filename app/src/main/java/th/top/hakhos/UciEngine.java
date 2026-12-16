package th.top.hakhos;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;

/** คุยกับ Fairy-Stockfish ผ่านโปรโตคอล UCI (เล่นได้ทั้งหมากรุกสากลและหมากรุกไทย) */
public final class UciEngine {
    public static final class Best {
        public String move;
        public Integer cp;      // คะแนนเป็นเซนติเบี้ย มุมมองฝั่งที่เดิน
        public Integer mate;    // รุกจนในกี่ตา (+ = เราชนะ)
        public int depth;
    }

    private final String path;
    private Process proc;
    private BufferedWriter out;
    private BufferedReader in;
    private String variant = "";
    private volatile String evalFiles;      // ไฟล์สมอง NNUE (หลายไฟล์คั่นด้วย :)
    private String sentEval;
    private boolean nnueBroken;             // โหลด NNUE แล้วเอนจินล้ม: กลับไปใช้แบบเดิม
    public volatile boolean nnueOn;

    public UciEngine(String path) {
        this.path = path;
    }

    private void send(String s) throws IOException {
        out.write(s);
        out.write('\n');
        out.flush();
    }

    private void waitFor(String token) throws IOException {
        String line;
        while ((line = in.readLine()) != null) {
            if (line.startsWith(token)) return;
        }
        throw new IOException("engine closed");
    }

    public synchronized void ensureStarted() throws IOException {
        if (proc != null && proc.isAlive()) return;
        proc = new ProcessBuilder(path).redirectErrorStream(true).start();
        out = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream()));
        in = new BufferedReader(new InputStreamReader(proc.getInputStream()));
        variant = "";
        send("uci");
        waitFor("uciok");
        // ใช้หลายแกน (เว้นไว้ให้ตัวอ่านจอกับหน้าจอ) และตารางจำตำแหน่งใหญ่ขึ้น
        int th = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 2));
        send("setoption name Threads value " + th);
        send("setoption name Hash value 128");
        sentEval = null;
        nnueOn = false;
    }

    public void setEvalFiles(String files) {
        evalFiles = files;
    }

    public synchronized Best best(String var, String fen, int movetimeMs) throws IOException {
        try {
            return bestOnce(var, fen, movetimeMs);
        } catch (IOException e) {
            if (sentEval == null) throw e;
            // ไฟล์สมองใช้ไม่ได้: ปิด NNUE แล้วคิดใหม่แบบเดิม
            nnueBroken = true;
            if (proc != null) proc.destroy();
            proc = null;
            return bestOnce(var, fen, movetimeMs);
        }
    }

    /** คิดตาที่ดีที่สุด. stop() จากเธรดอื่นทำให้ตอบเร็วขึ้น */
    private Best bestOnce(String var, String fen, int movetimeMs) throws IOException {
        ensureStarted();
        String ef = evalFiles;
        if (!nnueBroken && ef != null && !ef.equals(sentEval)) {
            send("setoption name EvalFile value " + ef);
            sentEval = ef;
            variant = "";   // ให้โหลดสมองของหมากชนิดนี้ใหม่
        }
        if (!var.equals(variant)) {
            send("setoption name UCI_Variant value " + var);
            variant = var;
        }
        send("isready");
        waitFor("readyok");
        send("position fen " + fen);
        send("go movetime " + movetimeMs);
        Best b = new Best();
        String line;
        while ((line = in.readLine()) != null) {
            if (line.startsWith("info string NNUE evaluation using")) nnueOn = true;
            else if (line.startsWith("info string classical evaluation")) nnueOn = false;
            if (line.startsWith("info") && line.contains(" score ")) {
                String[] t = line.split(" ");
                for (int i = 0; i < t.length - 1; i++) {
                    if (t[i].equals("depth")) b.depth = parse(t[i + 1], b.depth);
                    if (t[i].equals("cp")) { b.cp = parse(t[i + 1], 0); b.mate = null; }
                    if (t[i].equals("mate")) { b.mate = parse(t[i + 1], 0); b.cp = null; }
                }
            } else if (line.startsWith("bestmove")) {
                String[] t = line.split(" ");
                b.move = t.length > 1 && !t[1].equals("(none)") ? t[1] : null;
                return b;
            }
        }
        throw new IOException("engine closed");
    }

    private static int parse(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** ขอให้หยุดคิด (เรียกได้จากเธรดอื่น) */
    public void stop() {
        try {
            BufferedWriter o = out;
            if (o != null) {
                o.write("stop\n");
                o.flush();
            }
        } catch (IOException ignored) {
        }
    }

    public void close() {
        try {
            if (out != null) {
                out.write("quit\n");
                out.flush();
            }
        } catch (IOException ignored) {
        }
        if (proc != null) proc.destroy();
    }
}
