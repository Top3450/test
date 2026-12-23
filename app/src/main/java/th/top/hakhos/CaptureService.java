package th.top.hakhos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.drawable.Icon;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** จับภาพหน้าจอ -> อ่านกระดาน -> คิดตาเดิน -> วาด overlay */
public class CaptureService extends Service {
    public static final String ACTION_START = "th.top.hakhos.START";
    public static final String ACTION_STOP = "th.top.hakhos.STOP";
    public static final String ACTION_CALIB = "th.top.hakhos.CALIB";
    public static final String ACTION_AUTO = "th.top.hakhos.AUTO";
    public static volatile boolean running = false;

    private static final String TAG = "hakhos";
    private static final String CH = "hakhos";
    private static final int NOTIF_ID = 77;

    private MediaProjection mp;
    private VirtualDisplay vd;
    private ImageReader reader;
    private HandlerThread ht;
    private Handler bg, ui;
    private WindowManager wm;
    private OverlayView overlay;
    private CalibView calib;
    private SharedPreferences sp;
    private int sw, sh, dpi;
    private String orient = "p_";
    private float bl, bt, bs;
    private boolean calibrated;
    private volatile boolean calibrating = false;
    private final Engine engine = new Engine();
    private ExecutorService exec;
    private volatile int gen = 0;
    private int[] lastStable, pending;
    private int pendingCount, noBoard, noFrame;
    private int[] lastRead;
    private boolean haveRead, sawGreen;
    private int lastTurn, pendingTurn, stableTurn, unmatched;
    private int[] lastLive;
    private long unmatchedSince;
    private final SideMapper mapper = new SideMapper();

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(a)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_AUTO.equals(a)) {
            if (running) ui.post(() -> autoFind(false, 1500));
            return START_NOT_STICKY;
        }
        if (ACTION_CALIB.equals(a)) {
            if (running) ui.post(this::startCalibration);
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(a) && !running) {
            startForegroundCompat();
            try {
                begin(intent);
            } catch (Throwable t) {
                Log.e(TAG, "begin failed", t);
                String msg = "เริ่มไม่ได้: " + t.getClass().getSimpleName() + " " + t.getMessage();
                getSharedPreferences("cfg", MODE_PRIVATE).edit().putString("lastErr", msg).apply();
                new Handler(Looper.getMainLooper()).post(() ->
                        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show());
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    private PendingIntent pi(String action, int code) {
        Intent i = new Intent(this, CaptureService.class).setAction(action);
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void startForegroundCompat() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "ตาเดินหมากฮอส", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder nb = new Notification.Builder(this, CH)
                .setContentTitle("กำลังอ่านหน้าจอหมากฮอส")
                .setContentText("เปิดเกมแล้วดูกรอบไฮไลต์ตาเดิน")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true);
        nb.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "หยุด", pi(ACTION_STOP, 1)).build());
        nb.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_edit), "จัดกรอบเอง", pi(ACTION_CALIB, 2)).build());
        nb.addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_search), "จัดกรอบอัตโนมัติ", pi(ACTION_AUTO, 3)).build());
        Notification n = nb.build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void begin(Intent intent) {
        sp = getSharedPreferences("cfg", MODE_PRIVATE);
        ui = new Handler(Looper.getMainLooper());
        ht = new HandlerThread("hakhos-cap");
        ht.start();
        bg = new Handler(ht.getLooper());
        exec = Executors.newSingleThreadExecutor();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);

        readMetrics();
        if (sp.contains("bs") && !sp.contains("p_bs")) {
            sp.edit().putFloat("p_bl", sp.getFloat("bl", 0f)).putFloat("p_bt", sp.getFloat("bt", 0f))
                    .putFloat("p_bs", sp.getFloat("bs", 1f)).remove("bs").apply();
        }

        int code = intent.getIntExtra("code", 0);
        Intent data = intent.getParcelableExtra("data");
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        mp = m.getMediaProjection(code, data);
        mp.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                ui.post(() -> stopSelf());
            }
        }, ui);
        reader = ImageReader.newInstance(sw, sh, PixelFormat.RGBA_8888, 2);
        vd = mp.createVirtualDisplay("hakhos", sw, sh, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, bg);

        overlay = new OverlayView(this);
        wm.addView(overlay, lp(false));
        running = true;

        addBubble();
        bg.post(this::loadProfiles);
        bg.post(() -> {
            // ตารางรูปแบบหมากที่เทรนไว้ (ชนะเอนจินเดิม ~57% ที่ความลึกเท่ากัน, ~54% ที่เวลาเท่ากัน)
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(getAssets().open("pat.bin")))) {
                short[] p = new short[Engine.NPC * Engine.NPS];
                for (int i = 0; i < p.length; i++) p[i] = in.readShort();
                Engine.DEFAULT_PAT = p;
                engine.w = Engine.PAT_W;
                engine.pat = p;
            } catch (Throwable e) {
                Log.e(TAG, "pat", e);
            }
            if (Engine.db != null) return;
            try (java.io.InputStream in = new java.util.zip.GZIPInputStream(getAssets().open("egdb4.bin.gz"), 1 << 16)) {
                byte[] t = new byte[EgDb.size()];
                int off = 0, n;
                while (off < t.length && (n = in.read(t, off, t.length - off)) > 0) off += n;
                if (off == t.length) Engine.db = new EgDb(t);
            } catch (Throwable e) {
                Log.e(TAG, "egdb", e);
            }
            loadEg5();
        });
        bg.postDelayed(tick, 600);
        if (sp.getInt("mode", 0) >= 4) {
            post(null, "พร้อมแล้ว · เปิดโต๊ะไพ่ได้เลย (กดค้างปุ่มลอย = ลากกรอบหาไพ่)");
        } else if (sp.getInt("mode", 0) == 3) {
            if (loadPool()) post(null, "พร้อมแล้ว · เปิดโต๊ะสนุกเกอร์ได้เลย");
            else autoFind(true, 900);
        } else if (loadCalib()) {
            overlay.setBoard(bl, bt, bs);
            overlay.show(null, "พร้อมแล้ว · แตะปุ่มลอยเพื่อจัดกรอบอัตโนมัติ");
        } else {
            autoFind(true, 900);
        }
    }

    /* ======================= โหมดสนุกเกอร์ / พูล ======================= */
    private float pl, pt, pw, ph;
    private boolean poolCal, inPool;
    private List<PoolVision.Ball> poolPending;
    private String poolShown = "";
    private int poolMsg;

    private boolean loadPool() {
        PoolVision.knownR = 0f;   // วัดขนาดลูกใหม่ทุกครั้งที่เริ่ม (ค่าเก่าอาจผิด)
        PoolVision.knownCue = sp.getInt("pool_cue", -1);
        poolCal = sp.contains(orient + "pool_w");
        if (poolCal) {
            pl = sp.getFloat(orient + "pool_l", 0f) * sw;
            pt = sp.getFloat(orient + "pool_t", 0f) * sh;
            pw = sp.getFloat(orient + "pool_w", 1f) * sw;
            ph = sp.getFloat(orient + "pool_h", 1f) * sh;
        }
        return poolCal;
    }

    private void savePool(float l, float t, float w, float h) {
        pl = l; pt = t; pw = w; ph = h;
        poolCal = true;
        sp.edit().putFloat(orient + "pool_l", l / sw).putFloat(orient + "pool_t", t / sh)
                .putFloat(orient + "pool_w", w / sw).putFloat(orient + "pool_h", h / sh).apply();
        poolPending = null;
        poolShown = "";
        ui.post(() -> overlay.setPool(pl, pt, pw, ph, null, null, null));
    }

    private static boolean sameBalls(List<PoolVision.Ball> a, List<PoolVision.Ball> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (PoolVision.Ball x : a) {
            boolean found = false;
            for (PoolVision.Ball y : b) {
                if (Math.hypot(x.x - y.x, x.y - y.y) < x.d * 0.3f) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    private List<PoolVision.Ball> poolBalls;
    private int poolFrame;
    private volatile boolean poolLearnPending;

    // กดรี (แตะปุ่มลอย / จัดกรอบเอง) = ลืมขนาดลูก+ลูกขาวที่จำไว้ทั้งหมด แล้วเริ่มจำใหม่จากภาพปัจจุบัน
    private void resetPoolMemory() {
        PoolVision.knownR = 0f;
        PoolVision.knownCue = -1;
        PoolVision.resetWalls();
        PoolVision.resetMouths();
        PoolPhysics.resetSpin();
        mouthTry = 0;
        shot = null;
        observing = null;
        lastAim = null;
        lastCue = null;
        lastCueAt = 0;
        poolBalls = null;
        poolLearnPending = true;
        sp.edit().remove("p_pool_r2").remove("l_pool_r2").remove("pool_cue").apply();
    }
    private PoolVision.Ball lastCue;
    private long lastCueAt;
    // ---- ฟิสิกส์ที่เรียนจากช็อตจริง ----
    private int mouthTry;
    private PoolPhysics.Shot shot;        // ภาพรวมของช็อตที่กำลังเล็ง (อัปเดตทุกเฟรม)
    private PoolPhysics.Shot observing;   // ช็อตที่แทงไปแล้ว กำลังดูลูกวิ่ง
    private long shotSeenAt;
    private final float[] prHist = new float[5];
    private int prN;
    private boolean physLoaded;

    private int fitTick;
    private boolean poolManual;
    private float[] fitPrev;

    /** หากรอบโต๊ะใหม่จากภาพ ถ้าได้ผลตรงกัน 2 ครั้งติดและต่างจากกรอบเดิม ก็ใช้กรอบใหม่ */
    private void autoFit(BoardReader.Pixels P, int w, int h) {
        float[] f;
        try { f = PoolVision.findTable(P, w, h); } catch (RuntimeException e) { f = null; }
        if (f == null || pw <= 0 || ph <= 0) { fitPrev = null; return; }
        float ar = f[2] / f[3], ar0 = pw / ph;
        boolean sane = Math.abs(ar / ar0 - 1) < 0.08f && Math.abs(f[2] / pw - 1) < 0.12f && Math.abs(f[3] / ph - 1) < 0.12f;
        if (!sane) { fitPrev = null; return; }
        float[] q = fitPrev;
        fitPrev = f;
        if (q == null) return;
        for (int i = 0; i < 4; i++) if (Math.abs(f[i] - q[i]) > 2.5f) return;   // ยังไม่นิ่ง (มีของบัง/แอนิเมชัน)
        float nl = (f[0] + q[0]) / 2, nt = (f[1] + q[1]) / 2, nw = (f[2] + q[2]) / 2, nh = (f[3] + q[3]) / 2;
        float dl = nl - pl, dt = nt - pt, dr = (nl + nw) - (pl + pw), db = (nt + nh) - (pt + ph);
        float mx = Math.max(Math.max(Math.abs(dl), Math.abs(dt)), Math.max(Math.abs(dr), Math.abs(db)));
        if (mx < 1.2f) return;
        boolean sameSize = Math.abs(nw - pw) < 2f && Math.abs(nh - ph) < 2f;
        if (sameSize) PoolVision.shiftTable(dl, dt);
        else {
            PoolVision.resetWalls();
            PoolVision.resetMouths();
            mouthTry = 0;
            if (Math.abs(nw / pw - 1) > 0.03f) PoolVision.knownR = 0f;   // ซูม: ขนาดลูกเปลี่ยน
        }
        savePool(nl, nt, nw, nh);
        poolBalls = null;
        lastAim = null;
        if (mx >= 4f) post(null, "จัดกรอบโต๊ะให้ตรงแล้ว");
    }

    private void loadPhys() {
        if (physLoaded) return;
        physLoaded = true;
        PoolPhysics.e = sp.getFloat("phys_e", 1f);
        PoolPhysics.eN = sp.getInt("phys_eN", 0);
        PoolPhysics.s0 = sp.getFloat("phys_s0", 0f);
        PoolPhysics.sN = sp.getInt("phys_sN", 0);
        PoolPhysics.K = sp.getFloat("phys_K", 0f) * sw;
        PoolPhysics.kN = sp.getInt("phys_kN", 0);
        float g = sp.getFloat("phys_gap", -1f);
        PoolPhysics.gapMin = g < 0 ? Float.NaN : g * sw;
    }

    private void savePhys() {
        sp.edit().putFloat("phys_e", PoolPhysics.e).putInt("phys_eN", PoolPhysics.eN)
                .putFloat("phys_s0", PoolPhysics.s0).putInt("phys_sN", PoolPhysics.sN)
                .putFloat("phys_K", PoolPhysics.K / sw).putInt("phys_kN", PoolPhysics.kN)
                .putFloat("phys_gap", Float.isNaN(PoolPhysics.gapMin) ? -1f : PoolPhysics.gapMin / sw).apply();
    }

    private int poolTicks;
    private int poolEmpty;
    private PoolVision.Aim lastAim;
    private long lastReframe;

    /* ---------------- โป๊กเกอร์ (เท็กซัสโฮลเด็ม) ---------------- */
    private boolean inPoker;
    private final DummyMemory dummyMem = new DummyMemory();
    private boolean dummyLoaded;

    /** นิสัยบอทที่จำไว้ข้ามเกม */
    private void saveDummyMem() {
        try (java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.FileOutputStream(new java.io.File(getFilesDir(), "dummy_bots.bin")))) {
            dummyMem.save(o);
        } catch (Throwable t) {
            Log.e(TAG, "dummy save", t);
        }
    }

    private void loadDummyMem() {
        if (dummyLoaded) return;
        dummyLoaded = true;
        java.io.File f = new java.io.File(getFilesDir(), "dummy_bots.bin");
        if (!f.exists()) return;
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f))) {
            dummyMem.load(in);
        } catch (Throwable t) {
            Log.e(TAG, "dummy load", t);
        }
    }
    private PokerVision pv;
    private String pkPrev = "", pkPrevCards = "", pkShown = "", pkBanner;
    // ไพ่ที่เพิ่งเห็น (โป๊กเกอร์): ถ้าภาพถัดไปพลาดไปแวบเดียว ใช้ของเดิมแทน
    private java.util.List<PokerVision.Card> holdHand = new java.util.ArrayList<>(), holdBoard = new java.util.ArrayList<>();
    private long holdHandT, holdBoardT;

    private void holdCards(PokerVision.Read r) {
        long now = android.os.SystemClock.uptimeMillis();
        // ไพ่ในมือเปลี่ยนเป็นคนละชุด = มือใหม่ ล้างของเดิม
        if (r.hand.size() == 2) {
            boolean same = holdHand.size() == 2 && ids(holdHand).equals(ids(r.hand));
            if (!same) holdBoard.clear();
            holdHand = new java.util.ArrayList<>(r.hand);
            holdHandT = now;
        } else if (holdHand.size() == 2 && now - holdHandT < 60000 && r.board.size() >= holdBoard.size()
                && ids(r.board).containsAll(ids(holdBoard))) {
            // มือเดิม (ไพ่กลางยังเป็นชุดเดิม/เพิ่มขึ้น): ตอนโชว์เกมหรี่ไพ่เรา อ่านไม่ออก ใช้ไพ่ที่เห็นตอนต้นมือแทน
            r.hand.clear();
            r.hand.addAll(holdHand);
        }
        // ไพ่กลางในมือเดียวกันมีแต่เพิ่ม: อ่านได้น้อยลงแวบเดียว (ไพ่เดิมที่อ่านได้เป็นส่วนหนึ่งของที่จำไว้) = ใช้ที่จำไว้
        if (r.board.size() >= holdBoard.size()) {
            if (!r.board.isEmpty() || now - holdBoardT > 2500) { holdBoard = new java.util.ArrayList<>(r.board); holdBoardT = now; }
        } else if (!r.board.isEmpty() && now - holdBoardT < 2500 && ids(holdBoard).containsAll(ids(r.board))) {
            r.board.clear();
            r.board.addAll(holdBoard);
        } else {
            holdBoard = new java.util.ArrayList<>(r.board);
            holdBoardT = now;
        }
        r.all.clear();
        r.all.addAll(r.board);
        r.all.addAll(r.hand);
    }

    private static java.util.List<Integer> ids(java.util.List<PokerVision.Card> cs) {
        java.util.List<Integer> o = new java.util.ArrayList<>();
        for (PokerVision.Card c : cs) o.add(c.card());
        java.util.Collections.sort(o);
        return o;
    }
    private int pkMsg;
    private volatile long pkGen;

    private PokerVision buildPoker() {
        final android.graphics.Typeface[] tf = {
                android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD),
                android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.NORMAL),
                android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD),
                android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL),
                android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD),
                android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD),
                android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL)};
        PokerVision v = new PokerVision();
        final int W = 160, H = 120;
        final android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888);
        final int[] px = new int[W * H];
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(64);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        v.build((text, f, deg, wh) -> {
            bm.eraseColor(0);
            android.graphics.Canvas c = new android.graphics.Canvas(bm);
            p.setTypeface(tf[f]);
            c.rotate(deg, W / 2f, H / 2f);
            android.graphics.Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(text, W / 2f, H / 2f - (fm.ascent + fm.descent) / 2f, p);
            bm.getPixels(px, 0, W, 0, 0, W, H);
            boolean[] m = new boolean[W * H];
            for (int i = 0; i < m.length; i++) m[i] = (px[i] >>> 24) >= 128;
            wh[0] = W;
            wh[1] = H;
            return m;
        }, tf.length);
        // แบบตัวเลขจากเกมไพ่ของ Chief (ดัมมี่): Q กับ 10 ของเกมนี้หน้าตาไม่เหมือนฟอนต์ทั่วไป
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(getAssets().open("cards_default.bin")))) {
            v.load(in);
        } catch (Throwable t) {
            Log.e(TAG, "cards_default", t);
        }
        return v;
    }

    private void pokerTick() {
        if (calibrating || reader == null) return;
        if (pv == null) pv = buildPoker();
        loadDummyMem();
        if (!learnLoaded) { learnLoaded = true; learn.load(learnFile()); }
        Image img = reader.acquireLatestImage();
        if (img == null) return;
        PokerVision.Read r;
        float[] frame = null;
        int deckNow = -1, buttons = 0, headC = -1;
        int[] botCards = null;
        long potAmt = -1, callAmt = -1, betsSum = 0, myBetAmt = 0, maxOtherAmt = 0;
        java.util.List<float[]> backSpots = null;
        final java.util.List<float[]> oppBets = new java.util.ArrayList<>();
        int activeOpp = -1;
        try {
            Image.Plane plane = img.getPlanes()[0];
            final ByteBuffer buf = plane.getBuffer();
            final int rs = plane.getRowStride(), ps = plane.getPixelStride();
            final int w = img.getWidth(), h = img.getHeight();
            BoardReader.Pixels P = (x, y) -> {
                if (x < 0) x = 0;
                if (y < 0) y = 0;
                if (x >= w) x = w - 1;
                if (y >= h) y = h - 1;
                int o = y * rs + x * ps;
                return ((buf.get(o) & 255) << 16) | ((buf.get(o + 1) & 255) << 8) | (buf.get(o + 2) & 255);
            };
            int L = 0, T = 0, FW = w, FH = h;
            float fw = sp.getFloat(orient + "pk_w", 0);
            if (fw > 0) {
                L = Math.max(0, Math.round(sp.getFloat(orient + "pk_l", 0)));
                T = Math.max(0, Math.round(sp.getFloat(orient + "pk_t", 0)));
                FW = Math.min(w - L, Math.round(fw));
                FH = Math.min(h - T, Math.round(sp.getFloat(orient + "pk_h", 0)));
                frame = new float[]{L, T, FW, FH};
            }
            // เช็กเร็ว ๆ ว่าภาพขยับไหม (จุดตัวอย่าง 48×24): ขยับ = รอ, นิ่งแล้ว = อ่านทันทีครั้งเดียว, นิ่งเหมือนเดิม = ไม่ต้องอ่านซ้ำ
            int[] lum = new int[48 * 24];
            for (int gy = 0; gy < 24; gy++)
                for (int gx = 0; gx < 48; gx++) {
                    int c = P.rgb(L + (gx * 2 + 1) * FW / 96, T + (gy * 2 + 1) * FH / 48);
                    lum[gy * 48 + gx] = (((c >> 16) & 255) * 3 + ((c >> 8) & 255) * 6 + (c & 255)) / 10;
                }
            int changed = 0;
            if (pkLum != null) for (int i = 0; i < lum.length; i++) if (Math.abs(lum[i] - pkLum[i]) > 24) changed++;
            pkLum = lum;
            long nowT = android.os.SystemClock.uptimeMillis();
            boolean moving = changed > lum.length * 0.02f;
            if (moving) {
                if (pkMoveSince == 0) pkMoveSince = nowT;
                pkStaticDone = false;
                // ขยับนานเกิน 1.2 วิ (มีอะไรเคลื่อนไหวตลอด) ก็อ่านไปเลย ใช้แบบเห็นเหมือนกัน 2 ภาพ
                if (nowT - pkMoveSince < 1200) return;   // (finally ปิดภาพให้เอง)
            } else {
                pkMoveSince = 0;
                if (pkStaticDone && nowT - pkStaticReadT < 1500) return;   // ภาพเดิม อ่านไปแล้ว
            }
            pkStaticRead = !moving;
            pkStaticDone = true;
            pkStaticReadT = nowT;
            pv.keepDup = sp.getInt("mode", 0) == 4;
            r = pv.read(P, L, T, FW, FH);
            overlay.holdem = sp.getInt("mode", 0) == 4;
            if (sp.getInt("mode", 0) == 4) {
                if (PokerVision.needDimPass(r, T, FH)) pv.readDimmed(r, P, L, T, FW, FH);   // ไพ่ที่เกมหรี่ไว้ (ไพ่กลาง/ไพ่ในมือ)
                PokerVision.holdemFilter(r, L + FW / 2f, T, FH);   // ทิ้งสิ่งที่ไม่ใช่ไพ่กลาง/ไพ่ในมือ
                holdCards(r);   // ภาพที่พลาดไปแค่แวบเดียว (แอนิเมชัน/ป้ายบัง) ใช้ไพ่ที่เพิ่งเห็นแทน
                // โป๊กเกอร์: เงินที่มีชิปฟ้าอยู่หน้า (ป้ายเข้ม = กองกลาง ป้ายสว่าง = เงินที่แต่ละคนลงรอบนี้) และนับบอทที่ยังถือไพ่คว่ำ
                float ch = 0, bx = L + FW / 2f, bBottom = T + FH / 2f;
                if (!r.board.isEmpty()) {
                    float sx = 0;
                    bBottom = 0;
                    for (PokerVision.Card c : r.board) { ch = Math.max(ch, c.h); sx += c.x; bBottom = Math.max(bBottom, c.y + c.h * 1.5f); }
                    bx = sx / r.board.size();
                } else for (PokerVision.Card c : r.hand) ch = Math.max(ch, c.h * 0.8f);
                java.util.List<PokerVision.Amount> am = pv.readAmounts(P, L, T, FW, FH);
                long maxOther = 0, mine = 0;
                float bestD = Float.MAX_VALUE;
                for (PokerVision.Amount a : am) {
                    // กองกลาง: ป้ายเข้มที่อยู่กลางโต๊ะจริง ๆ (ตัวเลขเข้มตรงอื่น เช่น ใต้รูปผู้เล่น ไม่ใช่กอง)
                    if (a.dark && Math.abs(a.y - (T + FH / 2f)) < FH * 0.25f && Math.abs(a.x - (L + FW / 2f)) < FW * 0.3f) {
                        float d = Math.abs(a.x - bx);
                        if (d < bestD) { bestD = d; potAmt = a.value; }
                    }
                }
                for (PokerVision.Amount a : am) {
                    if (a.dark) continue;
                    if (a.y < T + FH * 0.05f || a.y > T + FH * 0.95f) continue;   // ขอบกรอบ: ไม่ใช่เงินบนโต๊ะ
                    betsSum += a.value;
                    boolean me = a.y > bBottom && Math.abs(a.x - (L + FW / 2f)) < FW * 0.25f;
                    if (me) mine = Math.max(mine, a.value);
                    else { maxOther = Math.max(maxOther, a.value); oppBets.add(new float[]{a.x, a.y, a.value, a.h}); }
                }
                if (potAmt >= 0 || betsSum > 0) callAmt = Math.max(0, maxOther - mine);
                myBetAmt = mine;
                maxOtherAmt = maxOther;
                pkCx = L + FW / 2f;
                pkCy = T + FH / 2f;
                if (ch > 0) {
                    backSpots = PokerVision.activeBackSpots(P, L, T, FW, FH, ch);
                    activeOpp = backSpots == null ? -1 : backSpots.size();
                }
            }
            if (sp.getInt("mode", 0) == 7) {
                // ไพ่หลังสีแดงมีตัวเลข: ใบใหญ่ = กองจั่ว ใบเล็ก (เล็กกว่ามุมตัวเลขไพ่บนโต๊ะ) = จำนวนไพ่ในมือบอท
                java.util.List<int[]> backs = pv.readBacks(P, L, T, FW, FH);
                float[] hs = new float[r.board.isEmpty() ? r.all.size() : r.board.size()];
                for (int i = 0; i < hs.length; i++) hs[i] = (r.board.isEmpty() ? r.all : r.board).get(i).h;
                java.util.Arrays.sort(hs);
                float ch = hs.length > 0 ? hs[hs.length / 2] : 0;
                int bigA = 0;
                java.util.List<int[]> small = new java.util.ArrayList<>();
                for (int[] b : backs) {
                    if (ch > 0 && b[3] < ch) small.add(b);
                    else if (b[2] * b[3] > bigA) { bigA = b[2] * b[3]; deckNow = b[4]; }
                }
                if (!small.isEmpty()) {
                    java.util.Collections.sort(small, (a, b) -> a[0] - b[0]);
                    botCards = new int[small.size()];
                    for (int i = 0; i < botCards.length; i++) botCards[i] = small.get(i)[4];
                }
                buttons = PokerVision.countButtons(P, L, T, FW, FH);
                headC = PokerVision.headCard(P, r.board);
            }
        } finally {
            img.close();
        }
        final int gmode = sp.getInt("mode", 0);
        boolean pokdeng = gmode == 5;
        if (pokdeng) markPokDengHand(r);
        if (gmode >= 6) markRows(r);
        final float[][] boxes = new float[r.all.size()][];
        final String[] labs = new String[r.all.size()];
        for (int i = 0; i < boxes.length; i++) {
            PokerVision.Card c = r.all.get(i);
            boxes[i] = new float[]{c.x, c.y, c.w, c.h, c.hand ? 1 : 0};
            labs[i] = PokerEval.name(c.card());
        }
        StringBuilder sg = new StringBuilder();
        for (PokerVision.Card c : r.hand) sg.append(c.card()).append(',');
        sg.append('|');
        for (PokerVision.Card c : r.board) sg.append(c.card()).append(',');
        sg.append('|').append(deckNow).append('|').append(buttons >= 2).append('|').append(java.util.Arrays.toString(botCards)).append('|').append(headC);
        sg.append('|').append(potAmt).append('|').append(callAmt).append('|').append(betsSum).append('|').append(activeOpp);
        for (PokerVision.Card[] p : r.shown) sg.append('|').append(p[0].card()).append(',').append(p[1].card());
        final String sig = sg.toString();
        final int deck = deckNow, phase = buttons >= 2 ? 1 : 0, headSeen = headC;
        final int[] botsSeen = botCards;
        final float[] fr = frame;
        final java.util.List<int[]> ar = r.areas;
        // ต้องเห็นไพ่เหมือนเดิม 2 ภาพติดกัน (กันภาพตอนแจกไพ่) แต่ตัวเลขเงิน/จำนวนบอทที่กะพริบ ไม่ต้องรอนิ่ง
        String cardSig = sig.indexOf('|', sig.indexOf('|') + 1) >= 0 ? sig.substring(0, sig.indexOf('|', sig.indexOf('|') + 1)) : sig;
        // ภาพนิ่งแล้ว (เช็กจากจุดตัวอย่าง) = เชื่อได้เลยจากภาพเดียว ไม่ต้องรออ่านซ้ำ
        boolean stable = pkStaticRead || (gmode == 4 ? cardSig.equals(pkPrevCards) : sig.equals(pkPrev));
        pkPrev = sig;
        pkPrevCards = cardSig;
        if (!stable || sig.equals(pkShown)) {
            final String b = pkBanner;
            ui.post(() -> overlay.setPoker(fr, boxes, labs, b, ar));
            if (r.all.isEmpty() && ++pkMsg % 4 == 1) {
                // บอกว่าติดขั้นไหน: พื้นขาว (หน้าไพ่) → ตัวอักษร → คู่ตัวเลข+ดอก → อ่านตัวเลขได้
                pkBanner = "ยังอ่านไพ่ไม่ได้ · หน้าไพ่ " + r.whiteAreas + " · ตัวอักษร " + r.blobs
                        + " · คู่เลข+ดอก " + r.pairs + " · อ่านเลขได้ " + r.rankOk;
                pkShown = "";
            }
            return;
        }
        pkShown = sig;
        if (gmode == 4) pokerLearnTick(r, oppBets, Math.max(0, potAmt), myBetAmt, maxOtherAmt, backSpots);
        if (gmode >= 6) {
            if (r.hand.isEmpty()) {
                pkBanner = "ยังไม่เห็นไพ่ในมือ (แถวล่างสุด)";
                final String b = pkBanner;
                ui.post(() -> overlay.setPoker(fr, boxes, labs, b, ar));
                return;
            }
            final int[] mh = new int[r.hand.size()];
            for (int i = 0; i < mh.length; i++) mh[i] = r.hand.get(i).card();
            // ไพ่อื่นบนโต๊ะ: แถวที่ใกล้กลางจอที่สุด = กองทิ้ง (เรียงซ้ายเก่า → ขวาใหม่) ที่เหลือ = ชุดที่ลงแล้ว
            java.util.List<java.util.List<PokerVision.Card>> rws = CardGames.rows(r.board);
            java.util.List<PokerVision.Card> pileRow = CardGames.pileRow(rws);
            final int[] pile = new int[pileRow == null ? 0 : pileRow.size()];
            for (int i = 0; i < pile.length; i++) pile[i] = pileRow.get(i).card();
            final java.util.List<int[]> table = CardGames.melds(rws, pileRow);
            final int[] seenAll = new int[r.board.size()];
            for (int i = 0; i < seenAll.length; i++) seenAll[i] = r.board.get(i).card();
            final int opp = Math.max(1, sp.getInt("pkOpp", 1));
            final long g = ++pkGen;
            // ระหว่างคิด ห้ามโชว์คำแนะนำเก่า (เป็นของสถานการณ์ก่อนหน้า)
            pkBanner = "⏳ กำลังคิด…";
            ui.post(() -> overlay.setPoker(fr, boxes, labs, "⏳ กำลังคิด…", ar));
            exec.submit(() -> {
                if (gmode == 7) {
                    // จำนวนบอท = จำนวนไพ่หลังเล็กที่เห็น · เลขในนั้นเชื่อเมื่อ 1–14 ใบ และรวมกันไม่ห่างจากที่นับจากกองจั่วเกิน 5
                    int[] bs = botsSeen;
                    dummyMem.botCount = bs != null ? bs.length : 0;
                    if (bs != null) {
                        int sum = 0;
                        for (int v : bs) { sum += v; if (v < 1 || v > 14) bs = null; }
                        if (bs != null && deck >= 0) {
                            int known = 52 - deck - pile.length - mh.length;
                            for (int[] m : table) known -= m.length;
                            if (Math.abs(known - sum) > 5) bs = null;
                        }
                    }
                    dummyMem.botCards = bs;
                    dummyMem.darkSuit = sp.getBoolean("dmDark", false);
                    if (headSeen >= 0) {   // ป้าย 50 สีฟ้า: อยู่ในกองทิ้ง = หัวยังอยู่ อยู่ที่อื่น = มีคนเก็บไปแล้ว
                        boolean inPile = false;
                        for (int c : pile) if (c == headSeen) inPile = true;
                        dummyMem.headCard = headSeen;
                        dummyMem.headGone = !inPile;
                    }
                    dummyMem.update(mh, pile, table, deck);   // จำเกมทั้งเกม
                    if (dummyMem.dirty) saveDummyMem();
                }
                String text = gmode == 6
                        ? CardGames.kangAdvice(mh, pile.length > 0 ? pile[pile.length - 1] : -1, seenAll, opp, new java.util.Random())
                        : CardGames.dummyAdvice(mh, pile, table, true, dummyMem, Math.max(1, sp.getInt("dmBots", 1)) + 1, phase);
                if (g != pkGen) return;
                pkBanner = text;
                ui.post(() -> overlay.setPoker(fr, boxes, labs, text, ar));
            });
            return;
        }
        if (pokdeng) {
            if (r.hand.size() < 2) {
                pkBanner = r.all.isEmpty() ? "ยังไม่เห็นไพ่หงาย" : "ยังไม่เห็นไพ่ของเรา 2–3 ใบ";
                final String b = pkBanner;
                ui.post(() -> overlay.setPoker(fr, boxes, labs, b, ar));
                return;
            }
            final int[] ph = new int[r.hand.size()];
            for (int i = 0; i < ph.length; i++) ph[i] = r.hand.get(i).card();
            final int dd = sp.getInt("pdDealer", 4);
            final long g = ++pkGen;
            exec.submit(() -> {
                String text = pokDengAdvice(ph, dd);
                if (g != pkGen) return;
                pkBanner = text;
                ui.post(() -> overlay.setPoker(fr, boxes, labs, text, ar));
            });
            return;
        }
        if (r.hand.size() < 2) {
            pkBanner = r.all.isEmpty() ? "ยังไม่เห็นไพ่หงาย" : "เห็นไพ่ " + r.all.size() + " ใบ แต่ยังไม่เห็นไพ่ในมือ 2 ใบ";
            final String b = pkBanner;
            ui.post(() -> overlay.setPoker(fr, boxes, labs, b, ar));
            return;
        }
        final int[] hand = {r.hand.get(0).card(), r.hand.get(1).card()};
        final int[] board = new int[r.board.size()];
        for (int i = 0; i < board.length; i++) board[i] = r.board.get(i).card();
        // คู่แข่ง = บอทที่ยังถือไพ่คว่ำอยู่ (นับจากจอ) ถ้านับไม่ได้ใช้ที่ตั้งไว้
        final int opp = activeOpp >= 1 && activeOpp <= 9 ? activeOpp : Math.max(1, sp.getInt("pkOpp", 1));
        final boolean oppSeen = activeOpp >= 1 && activeOpp <= 9;
        final int boardMiss = r.boardMissing;
        final long potAll = potAmt >= 0 || betsSum > 0 ? Math.max(0, potAmt) + betsSum : -1, toCall = callAmt;
        // เงินที่บอทลง → เดาว่าถือไพ่ดีแค่ไหน (ลงหนักเทียบกอง = ไพ่ดี) + นิสัยของที่นั่งนั้น
        long potBefore = Math.max(0, potAmt);
        float minBet = Float.MAX_VALUE;
        for (float[] b : oppBets) minBet = Math.min(minBet, b[2]);
        int street0 = board.length == 0 ? 0 : board.length == 3 ? 1 : board.length == 4 ? 2 : 3;
        // บิ๊กบลายด์ = 2 เท่าของเงินน้อยสุด ถ้ามีคนลงเท่านั้น (สมอลบลายด์ + บิ๊กบลายด์) ไม่งั้น = เงินน้อยสุด
        double bigBlind = minBet < Float.MAX_VALUE ? minBet : 0;
        for (float[] b : oppBets) if (minBet < Float.MAX_VALUE && Math.abs(b[2] - 2 * minBet) < 1) bigBlind = 2 * minBet;
        java.util.List<double[]> reads = new java.util.ArrayList<>();   // {top, ratio, bet, habit}
        for (float[] b : oppBets) {
            Seat st = seatFor(PokerLearn.seat(b[0], b[1], pkCx, pkCy));
            double ratio = potBefore > 0 ? b[2] / (double) potBefore : -1;
            double top;
            int bk = -1;
            if (street0 == 0) {   // ก่อนเปิดไพ่กลาง: เทียบกับบิ๊กบลายด์ (บลายด์เป็นเงินบังคับ ไม่ได้บอกว่าไพ่ดี)
                double x = bigBlind > 0 ? b[2] / bigBlind : 1;
                bk = PokerLearn.bucket(0, x);
                ratio = x;
            } else if (ratio >= 0) bk = PokerLearn.bucket(street0, ratio);
            // ค่าที่เรียนจากมือที่เปิดโชว์จริง (ยังไม่มีข้อมูล = เกณฑ์ตั้งต้น)
            top = bk < 0 ? 0.5 : bk == 0 ? 1.0 : learn.top(bk);
            int learnedN = bk > 0 ? learn.count(bk) : 0;
            boolean big = street0 == 0 ? ratio >= 3 : ratio > 0.66;
            if (st.lastHand != pkHandNo) { st.lastHand = pkHandNo; if (st.firstHand < 0) st.firstHand = pkHandNo; }
            if (big && st.lastBig != pkHandNo) { st.lastBig = pkHandNo; st.big++; }
            int seen = pkHandNo - st.firstHand + 1;
            double freq = st.big / (double) Math.max(1, seen);
            int habit = 0;
            if (seen >= 5 && freq > 0.35) { top = Math.min(1, top * 1.8); habit = 1; }        // ลงหนักบ่อย = บลัฟบ่อย
            else if (seen >= 8 && freq < 0.1 && big) { top *= 0.7; habit = 2; }            // นาน ๆ ลงหนักที = ไพ่ดีจริง
            reads.add(new double[]{top, ratio, b[2], habit, learnedN});
        }
        java.util.Collections.sort(reads, (x, y) -> Double.compare(y[2], x[2]));
        final java.util.List<double[]> betReads = reads;
        final long g = ++pkGen;
        pkBanner = "กำลังคิด…";
        ui.post(() -> overlay.setPoker(fr, boxes, labs, "กำลังคิด…", ar));
        exec.submit(() -> {
            // บอทที่ยังอยู่ถึงไพ่กลางมักถือไพ่ดีกว่าสุ่ม: คิดตามสไตล์บอทที่ตั้งไว้
            int style = sp.getInt("pkStyle", 1);
            double[][] tops = {{1, 1, 1, 1}, {1, 0.6, 0.5, 0.45}, {1, 0.4, 0.3, 0.25}};
            int street = board.length == 0 ? 0 : board.length == 3 ? 1 : board.length == 4 ? 2 : 3;
            double top = tops[Math.max(0, Math.min(2, style))][street];
            java.util.Random rnd = new java.util.Random();
            // บอทที่ลงเงินใช้ช่วงไพ่จากขนาดเงินที่ลง ที่เหลือใช้ตามสไตล์
            double[] tp = new double[opp];
            for (int i = 0; i < opp; i++) tp[i] = i < betReads.size() ? Math.min(top, betReads.get(i)[0]) : top;
            // คิดเร็วก่อน (โชว์ทันที) แล้วคิดละเอียดทับ: เห็นคำแนะนำแทบทันทีที่ไพ่เปลี่ยน
            for (int iters : new int[]{2500, 25000}) {
            double e = PokerEval.equityRanges(hand, board, tp, iters, rnd);
            double eRand = top < 0.999 ? PokerEval.equity(hand, board, opp, iters, rnd) : e;
            if (g != pkGen) return;
            String br = "";
            if (!betReads.isEmpty()) {
                double[] b0 = betReads.get(0);
                double t0 = b0[0];
                String feel = t0 <= 0.15 ? "ไพ่ดีมาก" : t0 <= 0.25 ? "ไพ่ดี" : t0 <= 0.4 ? "ไพ่กลาง ๆ ค่อนดี" : "ไพ่ไม่แรง/ลองเชิง";
                br = " · บอทลง " + fmtAmt((long) b0[2]) + (board.length == 0 ? " (" + trimNum(b0[1]) + " เท่าบิ๊กบลายด์)" : b0[1] > 0 ? " (" + Math.round(b0[1] * 100) + "% ของกอง)" : "")
                        + " → น่าจะ" + feel + " (ท็อป " + Math.round(t0 * 100) + "%)"
                        + (b0[4] >= 1 ? " [เรียนจากโชว์ไพ่ " + (int) b0[4] + " ครั้ง]" : "")
                        + (b0[3] == 1 ? " · ตัวนี้ลงหนักบ่อย อาจบลัฟ" : b0[3] == 2 ? " · ตัวนี้นาน ๆ ลงหนักที ระวัง" : "");
            }
            double fr0 = learn.foldRate();
            br += " · เทรนแล้ว " + learn.hands + " มือ เห็นโชว์ " + learn.shows + " ครั้ง"
                    + (fr0 >= 0 ? " · บอทหมอบเมื่อเจอเราเดิมพัน " + Math.round(fr0 * 100) + "%" : "");
            String text;
            if (sp.getBoolean("pkDetail", false))
                text = (boardMiss > 0 ? "⚠ ไพ่กลางอ่านไม่ออก " + boardMiss + " ใบ คำแนะนำอาจคลาด · " : "") + pokerAdvice(hand, board, opp, e, eRand, potAll, toCall, oppSeen, learn.foldRate()) + br;
            else {   // แบบสั้น: ทำอะไร + เหตุผลสั้น ๆ บรรทัดเดียว
                String tag = "";
                if (!betReads.isEmpty()) {
                    double[] b0 = betReads.get(0);
                    if (b0[3] == 1) tag = " · บอทชอบบลัฟ";
                    else if (b0[0] <= 0.2) tag = " · บอทน่าจะไพ่ดี";
                }
                text = (boardMiss > 0 ? "⚠ไพ่กลางไม่ครบ · " : "") + pokerShort(hand, board, opp, e, potAll, toCall, learn.foldRate()) + tag;
            }
            if (g != pkGen) return;
            pkBanner = text;
            ui.post(() -> overlay.setPoker(fr, boxes, labs, text, ar));
            }
        });
    }

    /** แคง/ดัมมี่: แถวล่างสุด = ไพ่ในมือ ที่เหลือ = ไพ่บนโต๊ะ */
    private static void markRows(PokerVision.Read r) {
        r.hand.clear();
        r.board.clear();
        java.util.List<java.util.List<PokerVision.Card>> rws = CardGames.rows(r.all);
        for (PokerVision.Card c : r.all) c.hand = false;
        if (rws.isEmpty()) return;
        java.util.List<PokerVision.Card> hand = rws.get(rws.size() - 1);
        for (PokerVision.Card c : hand) c.hand = true;
        r.hand.addAll(hand);
        for (java.util.List<PokerVision.Card> row : rws) if (row != hand) r.board.addAll(row);
    }

    /** ป๊อกเด้ง: ไพ่ของเรา = กลุ่ม 2–3 ใบล่างสุดที่อยู่ติดกัน */
    private static void markPokDengHand(PokerVision.Read r) {
        r.hand.clear();
        r.board.clear();
        for (PokerVision.Card c : r.all) c.hand = false;
        PokerVision.Card seed = null;
        for (PokerVision.Card c : r.all) if (seed == null || c.y > seed.y) seed = c;
        if (seed == null) return;
        java.util.List<PokerVision.Card> grp = new java.util.ArrayList<>();
        grp.add(seed);
        boolean grew = true;
        while (grew && grp.size() < 3) {
            grew = false;
            PokerVision.Card best = null;
            float bd = Float.MAX_VALUE;
            for (PokerVision.Card c : r.all) {
                if (grp.contains(c)) continue;
                for (PokerVision.Card g : grp) {
                    float h = Math.max(c.h, g.h), dx = Math.abs(c.x - g.x), dy = Math.abs(c.y - g.y);
                    if (dy > 1.3f * h || dx > 4.5f * h) continue;
                    float d = dx + 2 * dy;
                    if (d < bd) { bd = d; best = c; }
                }
            }
            if (best != null) { grp.add(best); grew = true; }
        }
        if (grp.size() < 2) return;
        java.util.Collections.sort(grp, (p, q) -> Float.compare(p.x, q.x));
        for (PokerVision.Card c : grp) c.hand = true;
        r.hand.addAll(grp);
    }

    private static String pokDengAdvice(int[] h, int dealerDraw) {
        StringBuilder sb = new StringBuilder("ไพ่");
        for (int c : h) sb.append(' ').append(PokerEval.name(c));
        sb.append(" = ").append(PokDeng.describe(h, h.length));
        if (h.length == 3) return sb.append(" · ครบ 3 ใบแล้ว").toString();
        PokDeng.Ev e = PokDeng.ev(h, dealerDraw);
        if (Double.isNaN(e.draw)) {
            return sb.append(" · ป๊อก! ไม่ต้องจั่ว · ชนะ ").append(Math.round(e.winStay * 100)).append("%").toString();
        }
        sb.append(" · อยู่: ชนะ ").append(Math.round(e.winStay * 100)).append("% แพ้ ").append(Math.round(e.loseStay * 100))
                .append("% (").append(String.format(java.util.Locale.US, "%+.2f", e.stay)).append(" เท่า)");
        sb.append(" · จั่ว: ชนะ ").append(Math.round(e.winDraw * 100)).append("% แพ้ ").append(Math.round(e.loseDraw * 100))
                .append("% (").append(String.format(java.util.Locale.US, "%+.2f", e.draw)).append(" เท่า)");
        sb.append(" → ").append(e.draw > e.stay ? "จั่ว" : "ไม่จั่ว");
        return sb.toString();
    }

    /** ที่นั่งบอท (จำจากตำแหน่งเงินที่ลง) และนิสัยลงเงินหนัก */
    private static final class Seat {
        float x, y;
        int firstHand = -1, lastHand = -1, lastBig = -1, big;
    }

    private final Seat[] pkSeats = new Seat[12];
    private int pkHandNo, pkLastHole = -1, pkLastBoardN;
    private float pkCx, pkCy;
    /** เรียนนิสัยบอทจากมือที่เล่นจริง (เก็บในเครื่อง) */
    private final PokerLearn learn = new PokerLearn();
    private boolean learnLoaded;
    // ภาพนิ่ง/ภาพขยับ (เช็กแบบเร็วก่อนอ่านไพ่จริง)
    private int[] pkLum;
    private boolean pkStaticDone, pkStaticRead;
    private long pkMoveSince, pkStaticReadT;

    private Seat seatFor(int sector) {
        if (pkSeats[sector] == null) pkSeats[sector] = new Seat();
        return pkSeats[sector];
    }

    private java.io.File learnFile() {
        return new java.io.File(getFilesDir(), "poker_learn.txt");
    }

    /**
     * เทรนจากมือจริง (ทำทุกครั้งที่ภาพนิ่ง แม้เราหมอบแล้ว): เงินที่บอทแต่ละที่นั่งลง, บอทหมอบเมื่อเจอเราเดิมพันไหม,
     * และตอนเปิดโชว์ บอทถือไพ่อะไรจริง → ปรับว่าเงินขนาดนั้นแปลว่าไพ่ดีแค่ไหน
     */
    private void pokerLearnTick(PokerVision.Read r, java.util.List<float[]> oppBets, long pot, long mine, long maxOther,
                                java.util.List<float[]> spots) {
        int bl = r.board.size();
        int street = bl == 0 ? 0 : bl == 3 ? 1 : bl == 4 ? 2 : 3;
        if (r.hand.size() == 2) {
            int hk = r.hand.get(0).card() * 52 + r.hand.get(1).card();
            if (hk != pkLastHole) pkHandNo++;
            pkLastHole = hk;
        }
        if (bl < pkLastBoardN) pkHandNo++;
        pkLastBoardN = bl;
        learn.newHandIfNeeded(pkHandNo);
        float minBet = Float.MAX_VALUE;
        for (float[] b : oppBets) minBet = Math.min(minBet, b[2]);
        double bb = minBet < Float.MAX_VALUE ? minBet : 0;
        for (float[] b : oppBets) if (minBet < Float.MAX_VALUE && Math.abs(b[2] - 2 * minBet) < 1) bb = 2 * minBet;
        for (float[] b : oppBets) {
            double x = street == 0 ? (bb > 0 ? b[2] / bb : -1) : (pot > 0 ? b[2] / (double) pot : -1);
            if (x >= 0) learn.sawBet(PokerLearn.seat(b[0], b[1], pkCx, pkCy), PokerLearn.bucket(street, x));
        }
        int act = spots == null ? -1 : spots.size();
        if (street >= 1 && mine > 0 && mine > maxOther && act > 0) learn.ourBet(street, act);
        learn.active(street, act);
        boolean got = false;
        if (bl == 5)
            for (PokerVision.Card[] p : r.shown)
                got |= learn.showdown(PokerLearn.seat((p[0].x + p[1].x) / 2, (p[0].y + p[1].y) / 2, pkCx, pkCy), p[0].card(), p[1].card());
        if (got || pkHandNo % 5 == 0) learn.save(learnFile());
    }

    /** 130000 → "130K", 1800000 → "1.8M" */
    private static String fmtAmt(long v) {
        if (v >= 1_000_000_000L) return trimNum(v / 1e9) + "B";
        if (v >= 1_000_000L) return trimNum(v / 1e6) + "M";
        if (v >= 1000L) return trimNum(v / 1e3) + "K";
        return String.valueOf(v);
    }

    private static String trimNum(double d) {
        String t = String.format(java.util.Locale.US, d >= 100 ? "%.0f" : "%.1f", d);
        return t.endsWith(".0") ? t.substring(0, t.length() - 2) : t;
    }

    private static String pokerAdvice(int[] hand, int[] board, int opp, double e, double eRand, long pot, long toCall, boolean oppSeen, double foldRate) {
        String base = pokerAdviceBase(hand, board, opp, e, eRand);
        if (pot > 0 && toCall >= 0) {   // รู้เงินกองกลางแล้ว: ใช้คำแนะนำจากราคาที่ต้องจ่ายแทนแบบคร่าว ๆ
            int i = base.indexOf(" → ");
            if (i >= 0) base = base.substring(0, i);
        }
        StringBuilder sb = new StringBuilder(base);
        if (oppSeen) sb.append(" · บอทยังไม่หมอบ ").append(opp).append(" ตัว");
        if (pot > 0 && toCall > 0) {
            // ราคาที่ต้องจ่าย: ต้องตาม X เพื่อลุ้นกอง pot → ต้องชนะอย่างน้อย X / (pot + X)
            double need = toCall / (double) (pot + toCall);
            sb.append(" · กอง ").append(fmtAmt(pot)).append(" ต้องตาม ").append(fmtAmt(toCall)).append(" → ต้องชนะ ≥ ").append(Math.round(need * 100))
                    .append("% เรามี ").append(Math.round(e * 100)).append("% ⇒ ");
            if (e >= Math.max(need * 2.0, 0.5)) sb.append("เพิ่ม ~").append(fmtAmt(Math.round((pot + toCall) * 0.75))).append(" (3/4 กอง)");
            else if (e >= need + 0.03) sb.append("ตาม (คุ้ม)");
            else if (e >= need - 0.03) sb.append("ก้ำกึ่ง ตามได้ถ้าเงินที่เหลือในกองยังเยอะ");
            else sb.append("หมอบ (ไม่คุ้ม)");
        } else if (pot > 0 && toCall == 0) {
            double ratio = e * (opp + 1);
            sb.append(" · กอง ").append(fmtAmt(pot)).append(" ไม่ต้องตาม ⇒ ");
            if (e >= 0.7 || ratio >= 1.7) sb.append("เดิมพัน ~").append(fmtAmt(Math.round(pot * 0.75))).append(" (3/4 กอง)");
            else if (ratio >= 1.1) sb.append("เดิมพัน ~").append(fmtAmt(Math.round(pot * 0.5))).append(" (ครึ่งกอง)");
            else if (foldRate >= 0.5 && board.length >= 3)   // บอทเกมนี้หมอบง่าย: เดิมพันเล็ก ๆ ให้มันหมอบ
                sb.append("เดิมพันลองเชิง ~").append(fmtAmt(Math.round(pot / 3.0))).append(" (บอทหมอบง่าย)");
            else sb.append("เช็ค");
        }
        return sb.toString();
    }

    /** คำแนะนำแบบสั้น เช่น "ตาม · ชนะ 45% ต้อง 29%" / "หมอบ · ไพ่ท็อป 90%" / "เดิมพัน 20K · ชนะ 62%" */
    private static String pokerShort(int[] hand, int[] board, int opp, double e, long pot, long toCall, double foldRate) {
        int ep = (int) Math.round(e * 100);
        if (board.length == 0) {
            double t = PokerEval.preflopTop(hand[0], hand[1]);
            double play = opp <= 1 ? 60 : opp == 2 ? 40 : opp <= 4 ? 25 : 18;
            double raise = opp <= 1 ? 20 : opp == 2 ? 12 : opp <= 4 ? 8 : 5;
            String act = t <= raise / 2 ? "เพิ่มหนัก 3–4BB" : t <= raise ? "เพิ่ม 2–3BB" : t <= play ? (toCall > 0 ? "ตาม" : "เช็ค/ตาม") : (toCall > 0 ? "หมอบ" : "เช็ค");
            return act + " · ไพ่ท็อป " + Math.max(1, Math.round(t)) + "%";
        }
        if (pot > 0 && toCall > 0) {
            double need = toCall / (double) (pot + toCall);
            int np = (int) Math.round(need * 100);
            String act = e >= Math.max(need * 2.0, 0.5) ? "เพิ่ม " + fmtAmt(Math.round((pot + toCall) * 0.75))
                    : e >= need + 0.03 ? "ตาม" : e >= need - 0.03 ? "ตามได้ (ก้ำกึ่ง)" : "หมอบ";
            return act + " · ชนะ " + ep + "% ต้อง " + np + "%";
        }
        double ratio = e * (opp + 1);
        if (pot > 0) {
            String act = e >= 0.7 || ratio >= 1.7 ? "เดิมพัน " + fmtAmt(Math.round(pot * 0.75))
                    : ratio >= 1.1 ? "เดิมพัน " + fmtAmt(Math.round(pot * 0.5))
                    : foldRate >= 0.5 ? "ลองเชิง " + fmtAmt(Math.round(pot / 3.0)) : "เช็ค";
            return act + " · ชนะ " + ep + "%";
        }
        String act = ratio >= 2.0 ? "เพิ่ม" : ratio >= 1.3 ? "ตาม" : ratio >= 0.8 ? "เช็ค (โดนเพิ่มหนักให้หมอบ)" : "เช็คได้เช็ค ไม่งั้นหมอบ";
        return act + " · ชนะ " + ep + "%";
    }

    private static String pokerAdviceBase(int[] hand, int[] board, int opp, double e, double eRand) {
        StringBuilder sb = new StringBuilder("มือ ");
        sb.append(PokerEval.name(hand[0])).append(' ').append(PokerEval.name(hand[1]));
        if (board.length == 0) {
            // ก่อนเปิดไพ่กลาง: ใช้ตารางไพ่เริ่ม (ยิ่งคนเยอะ ยิ่งต้องเลือกไพ่)
            double t = PokerEval.preflopTop(hand[0], hand[1]);
            double play = opp <= 1 ? 60 : opp == 2 ? 40 : opp <= 4 ? 25 : 18;
            double raise = opp <= 1 ? 20 : opp == 2 ? 12 : opp <= 4 ? 8 : 5;
            String act = t <= raise / 2 ? "เพิ่มหนัก (3–4 เท่าของบิ๊กบลายด์)" : t <= raise ? "เพิ่ม (2–3 เท่าของบิ๊กบลายด์)"
                    : t <= play ? "ตาม / เช็ค (ถ้ามีคนเพิ่มหนักให้หมอบ)" : "เช็คได้ก็เช็ค ถ้าต้องลงเงินให้หมอบ";
            sb.append(" · ไพ่เริ่มท็อป ").append(t < 1 ? "1" : String.valueOf(Math.round(t))).append("% · ชนะ ").append(Math.round(e * 100))
                    .append("% (คู่แข่ง ").append(opp).append(") → ").append(act);
            return sb.toString();
        }
        if (board.length > 0) {
            sb.append(" · กลาง");
            for (int c : board) sb.append(' ').append(PokerEval.name(c));
            int[] all = new int[board.length + 2];
            System.arraycopy(board, 0, all, 0, board.length);
            all[board.length] = hand[0];
            all[board.length + 1] = hand[1];
            if (all.length >= 5) sb.append(" · ได้ ").append(PokerEval.handName(PokerEval.eval(all, all.length)));
            String dz = PokerEval.danger(hand, board), dr = PokerEval.draws(hand, board);
            if (!dz.isEmpty()) sb.append(" · ").append(dz);
            if (!dr.isEmpty()) sb.append(" · ").append(dr);
        }
        double ratio = e * (opp + 1);   // เทียบส่วนแบ่งเฉลี่ยถ้าทุกคนเท่ากัน
        String act = e >= 0.7 || ratio >= 2.0 ? "เพิ่มหนัก (2/3 ถึงเต็มกอง)"
                : ratio >= 1.1 ? "เพิ่ม (ครึ่งกอง)"
                : ratio >= 1.0 ? "ตาม / เช็ค" : "เช็คได้ก็เช็ค ถ้าต้องลงเงินให้หมอบ";
        sb.append(" · ชนะ ").append(Math.round(e * 100)).append("% (คู่แข่ง ").append(opp);
        if (Math.abs(eRand - e) >= 0.03) sb.append(", ถ้าบอทถือมั่ว ").append(Math.round(eRand * 100)).append("%");
        sb.append(") → ").append(act);
        if (e < 0.99) {
            long lim = Math.round(100 * e / (1 - e));
            sb.append(" · คุ้มตามถ้าต้องลง ≤ ").append(Math.min(lim, 999)).append("% ของกอง");
        }
        return sb.toString();
    }

    private void poolTick() {
        try {
            poolTickInner();
        } catch (Throwable t) {
            Log.e(TAG, "poolTick", t);
            post(null, "สนุกเกอร์ผิดพลาด: " + t.getClass().getSimpleName() + " " + t.getMessage());
        }
    }

    private void poolTickInner() {
        if (calibrating || reader == null) return;
        if (!poolCal) {
            if (++poolMsg % 30 == 1) post(null, "แตะปุ่มลอย ⌖ ตอนเห็นโต๊ะ เพื่อหาโต๊ะ (กดค้าง = ลากกรอบเอง)");
            return;
        }
        Image img = reader.acquireLatestImage();
        if (img == null) return;   // จอนิ่ง: เส้นเดิมยังใช้ได้
        try {
            Image.Plane plane = img.getPlanes()[0];
            final ByteBuffer buf = plane.getBuffer();
            final int rs = plane.getRowStride(), ps = plane.getPixelStride();
            final int w = img.getWidth(), h = img.getHeight();
            BoardReader.Pixels P = (x, y) -> {
                if (x < 0) x = 0;
                if (y < 0) y = 0;
                if (x >= w) x = w - 1;
                if (y >= h) y = h - 1;
                int o = y * rs + x * ps;
                return ((buf.get(o) & 255) << 16) | ((buf.get(o + 1) & 255) << 8) | (buf.get(o + 2) & 255);
            };
            float[] ign = bubbleLp == null ? null : new float[]{bubbleLp.x, bubbleLp.y, bubbleLp.width, bubbleLp.height};
            // ตำแหน่งลูกอ่านทุก 3 เฟรม (ลูกนิ่งตอนเล็ง) ส่วนเส้นเล็งอ่านทุกเฟรม
            if (poolBalls == null || ++poolFrame % 3 == 0) {
                float r0 = PoolVision.knownR;
                poolBalls = PoolVision.balls(P, pl, pt, pw, ph, ign);
                // ขนาดลูกที่วัดได้ครั้งแรก (หลังกดรี) จำไว้ใช้ทั้งเกม
                if (PoolVision.knownR > 0 && Math.abs(PoolVision.knownR - r0) > 0.01f) {
                    sp.edit().putFloat(orient + "pool_r2", PoolVision.knownR / sw).apply();
                    if (poolLearnPending) {
                        poolLearnPending = false;
                        post(null, "จำขนาดลูกแล้ว · ลากไม้คิวเพื่อเล็ง");
                    }
                }
            }
            // จัดกรอบโต๊ะให้ตรงอัตโนมัติ (~ทุก 1.4 วิ): เกมเลื่อนโต๊ะ/ซูม ก็ตามทัน
            if (observing == null && !poolManual && ++fitTick % 15 == 0) autoFit(P, w, h);
            List<PoolVision.Ball> balls = poolBalls;
            loadPhys();
            if (PoolVision.gaps == null && PoolVision.knownR > 0 && mouthTry++ % 20 == 0)
                PoolVision.findMouths(P, pl, pt, pw, ph, PoolVision.knownR);   // ปากหลุมจริง (ลอง ~ทุก 2 วิ จนเจอ)
            PoolPhysics.readSpin(P, w, h, pl, pt, pw, ph);
            // ไม่เห็นลูกเลยนานๆ: กรอบโต๊ะน่าจะผิด หาโต๊ะใหม่เอง (ไม่เกินทุก 20 วินาที)
            if (balls.isEmpty()) {
                if (++poolEmpty >= 30 && System.currentTimeMillis() - lastReframe > 20000) {
                    poolEmpty = 0;
                    lastReframe = System.currentTimeMillis();
                    ui.post(() -> autoFind(false, 300));
                }
            } else poolEmpty = 0;
            final List<PoolVision.Ball> seenCopy = new java.util.ArrayList<>(balls);
            // อ่านเส้นเล็งสีขาวของเกม: ลูกขาว ทิศ และวงเล็ง (จุดชน) — เส้นของเราแค่ "ต่อ" จากที่เกมวาด
            PoolVision.Aim aim = PoolVision.gameAim(P, balls, pl, pt, pw, ph, lastCue);
            long now = System.currentTimeMillis();
            // ---- ดูลูกวิ่งหลังแทง แล้วเรียนฟิสิกส์ของเกม ----
            if (observing != null) {
                if (aim != null && !observing.cueMoved) {
                    observing = null;            // เส้นเล็งกลับมา ลูกยังไม่ขยับ = ยังไม่ได้แทง
                } else {
                    List<PoolVision.Ball> fb = PoolVision.balls(P, pl, pt, pw, ph, ign);
                    poolBalls = fb;
                    if (PoolPhysics.feed(observing, fb, now) || aim != null) {
                        String learned = PoolPhysics.finish(observing);
                        observing = null;
                        if (learned != null) {
                            savePhys();
                            post(null, "เรียนจากช็อตนี้: " + learned);
                        }
                    } else {
                        ui.post(() -> overlay.setTrace(pl, pt, pw, ph, null, null, "กำลังดูลูกวิ่ง…"));
                        return;
                    }
                }
            }
            if (aim == null && shot != null && now - shotSeenAt < 700 && observing == null) {
                // เส้นเล็งหายทันทีหลังเล็งอยู่ = แทงแล้ว: เริ่มดูลูกวิ่ง
                observing = shot;
                observing.t0 = observing.last = now;
                shot = null;
                for (int i = 0; i < prN && i < prHist.length; i++)
                    if (!Float.isNaN(prHist[i]) && (Float.isNaN(observing.pr) || prHist[i] > observing.pr)) observing.pr = prHist[i];
                prN = 0;
            }
            for (PoolVision.Ball b : balls) b.cue = false;
            if (aim != null) { aim.cue.cue = true; lastCue = aim.cue; lastCueAt = now; }
            if (aim != null) {
                // ลูกปลอมที่จริงคือวงเล็งของเกม: ไม่วาดจุด (จุดจะไปทับวงเล็ง ทำให้เฟรมถัดไปหาวงไม่เจอ)
                float rr = aim.cue.d / 2 * 1.3f;
                for (int i = seenCopy.size() - 1; i >= 0; i--) {
                    PoolVision.Ball b = seenCopy.get(i);
                    if (b != aim.cue && Math.hypot(b.x - aim.gx, b.y - aim.gy) < rr) seenCopy.remove(i);
                }
            }
            ui.post(() -> overlay.setPoolSeen(seenCopy));
            if (sp.getInt("poolStyle", 0) == 1) {
                PoolVision.Ball cue = aim != null ? aim.cue : null;
                if (cue == null) {   // แบบแนะนำช็อต: ไม่ได้เล็งอยู่ ใช้ลูกที่ขาวที่สุด
                    for (PoolVision.Ball b : balls) if (b.whiteFrac >= 0.75f && (cue == null || b.whiteFrac > cue.whiteFrac)) cue = b;
                    if (cue != null) cue.cue = true;
                }
                poolSuggest(balls, cue);
                return;
            }
            if (aim == null) {
                lastAim = null;
                final int nb = balls.size();
                ui.post(() -> overlay.setTrace(pl, pt, pw, ph, null, null,
                        nb == 0 ? "ไม่เห็นลูก · แตะ ⌖ ตอนเห็นโต๊ะเต็มจอ (" + PoolVision.lastInfo + ")"
                                : "ลากไม้คิวเพื่อเล็ง (เห็น " + nb + " ลูก)"));
                return;
            }
            // แรง: ไม้คิวถอยห่างลูกขาวแค่ไหน
            {
                float R0 = aim.cue.d / 2;
                float gap = PoolPhysics.readGap(P, aim.cue, aim.dx, aim.dy, R0, PoolVision.clothRef(P, pl, pt, pw, ph));
                aim.pr = PoolPhysics.power(gap, R0);
                prHist[prN % prHist.length] = aim.pr;
                prN++;
            }
            // ภาพรวมช็อตที่เล็งอยู่ (ไว้เทียบกับที่ลูกวิ่งจริงหลังแทง)
            {
                PoolPhysics.Shot sh = new PoolPhysics.Shot();
                float R0 = aim.cue.d / 2;
                sh.R = R0;
                sh.cx = aim.cue.x; sh.cy = aim.cue.y;
                sh.dx = aim.dx; sh.dy = aim.dy;
                sh.gx = aim.gx; sh.gy = aim.gy;
                sh.l = pl; sh.t = pt; sh.w = pw; sh.h = ph;
                sh.spinY = PoolPhysics.spinY;
                sh.spinOk = PoolPhysics.spinOk;
                for (PoolVision.Ball b : balls) sh.before.add(new float[]{b.x, b.y});
                PoolVision.Trace t0 = PoolVision.traceGame(aim, balls, pl, pt, pw, ph);
                if (t0.hit != null && t0.objPath.size() >= 2) {
                    sh.hasObj = true;
                    sh.ox = t0.hit.x; sh.oy = t0.hit.y;
                    float[] q = t0.objPath.get(1);
                    float vx = q[0] - sh.ox, vy = q[1] - sh.oy, vl = (float) Math.hypot(vx, vy);
                    if (vl > 0.5f) { sh.nx = vx / vl; sh.ny = vy / vl; } else sh.hasObj = false;
                    sh.objRgb = t0.hit.rgb;
                }
                shot = sh;
                shotSeenAt = now;
            }
            // เส้นนิ่ง: ถ้าเล็งแทบไม่ขยับ (<0.1°, จุดชนขยับ <1px) ไม่ต้องวาดใหม่ กันเส้นสั่น
            if (lastAim != null && Math.abs(aim.dx * lastAim.dy - aim.dy * lastAim.dx) < 0.0017f
                    && Math.hypot(aim.gx - lastAim.gx, aim.gy - lastAim.gy) < 1f && poolFrame % 3 != 0) return;
            lastAim = aim;
            PoolVision.Trace tr = PoolVision.traceGame(aim, balls, pl, pt, pw, ph);
            String text;
            if (tr.hit == null) {
                if (tr.cuePocket >= 0) text = "ลูกขาวลงหลุม! (ฟาวล์)";
                else if (tr.cueSecond != null) text = "เด้งรางแล้วชนลูก" + tr.cueSecond.name;
                else text = aim.ring ? "ไม่โดนลูกไหน" : "เล็งอยู่";
            } else {
                text = "ชนลูก" + tr.hit.name + (tr.objPocket >= 0 ? " → ลงหลุม" + PoolVision.POCKETS[tr.objPocket] + " ✓" : " → ไม่ลง");
                for (int ci = 0; ci < tr.chainBalls.size(); ci++)
                    if (tr.chainPockets.get(ci) >= 0) text += " · ลูก" + tr.chainBalls.get(ci).name + "ลงด้วย";
                if (tr.cuePocket >= 0) text += " · ลูกขาวตามลง!";
            }
            if (tr.weak) text = "แรงน่าจะไม่ถึงลูก · " + text;
            if (PoolPhysics.spinOk && Math.abs(PoolPhysics.spinY) >= 0.18f)
                text += PoolPhysics.spinY < 0 ? " · สปินบน" : " · สปินล่าง";
            final String tx = text;
            final PoolVision.Ball cueF = aim.cue;
            ui.post(() -> overlay.setTrace(pl, pt, pw, ph, tr, cueF, tx));
        } finally {
            img.close();
        }
    }

    /** แบบเดิม: แนะนำช็อตที่ลงง่ายที่สุด (ใช้เมื่อเลือก "แนะนำช็อต") */
    private void poolSuggest(List<PoolVision.Ball> balls, PoolVision.Ball cue) {
        boolean stable = sameBalls(balls, poolPending);
        poolPending = balls;
        if (!stable) return;
        StringBuilder sig = new StringBuilder();
        for (PoolVision.Ball b : balls) sig.append(Math.round(b.x / (b.d / 2))).append(',').append(Math.round(b.y / (b.d / 2))).append(';');
        if (sig.toString().equals(poolShown)) return;
        poolShown = sig.toString();
        final PoolVision.Ball cueF = cue;
        if (cue == null) {
            ui.post(() -> overlay.setPool(pl, pt, pw, ph, null, null, "ไม่เห็นลูกขาว (อ่านได้ " + balls.size() + " ลูก)"));
            return;
        }
        int f = sp.getInt("poolTarget", 0);
        List<PoolVision.Shot> shots = PoolVision.shots(balls, pl, pt, pw, ph, f == 1 ? "แดง" : f == 2 ? "สี" : null);
        if (shots.isEmpty()) {
            ui.post(() -> overlay.setPool(pl, pt, pw, ph, null, cueF, "ไม่มีช็อตลงตรงๆ · เล่นเซฟ"));
            return;
        }
        PoolVision.Shot best = shots.get(0);
        float ratio = best.dist / Math.max(pw, ph);
        String power = ratio < 0.35f ? "เบา" : ratio < 0.7f ? "กลาง" : "แรง";
        String text = "แทงลูก" + best.target.name + " → หลุม" + PoolVision.POCKETS[best.pocket]
                + " · มุมตัด " + Math.round(best.cutDeg) + "° · แรง" + power;
        ui.post(() -> overlay.setPool(pl, pt, pw, ph, best, cueF, text));
    }

    /* ---------- ปุ่มลอย: แตะ = จัดกรอบอัตโนมัติ, กดค้าง = จัดเอง, ลาก = ย้าย ---------- */
    private android.widget.TextView bubble;
    private WindowManager.LayoutParams bubbleLp;
    private volatile boolean autoBusy = false;

    private void addBubble() {
        float d = getResources().getDisplayMetrics().density;
        bubble = new android.widget.TextView(this);
        bubble.setText("⌖");
        bubble.setTextSize(26);
        bubble.setTextColor(0xFFFFFFFF);
        bubble.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable();
        bgd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bgd.setColor(0xCC1B1410);
        bgd.setStroke(Math.round(2 * d), 0xFF00E5FF);
        bubble.setBackground(bgd);
        int size = Math.round(52 * d);
        bubbleLp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = sp.getInt("bubX", Math.round(8 * d));
        bubbleLp.y = sp.getInt("bubY", Math.round(160 * d));
        final float slop = 10 * d;
        bubble.setOnTouchListener(new android.view.View.OnTouchListener() {
            float sx, sy;
            int ox, oy;
            boolean moved;
            final Runnable longPress = () -> {
                moved = true;
                startCalibration();
            };

            @Override
            public boolean onTouch(android.view.View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        sx = e.getRawX();
                        sy = e.getRawY();
                        ox = bubbleLp.x;
                        oy = bubbleLp.y;
                        moved = false;
                        ui.postDelayed(longPress, 600);
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                        if (!moved && Math.hypot(dx, dy) > slop) {
                            moved = true;
                            ui.removeCallbacks(longPress);
                        }
                        if (moved && !calibrating) {
                            bubbleLp.x = Math.round(ox + dx);
                            bubbleLp.y = Math.round(oy + dy);
                            try {
                                wm.updateViewLayout(bubble, bubbleLp);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        ui.removeCallbacks(longPress);
                        if (moved) sp.edit().putInt("bubX", bubbleLp.x).putInt("bubY", bubbleLp.y).apply();
                        else autoFind(false, 450);
                        return true;
                    default:
                        ui.removeCallbacks(longPress);
                        return true;
                }
            }
        });
        wm.addView(bubble, bubbleLp);
    }

    private void saveCalib(float nl, float nt, float ns) {
        bl = nl;
        bt = nt;
        bs = ns;
        sp.edit().putFloat(orient + "bl", bl / sw).putFloat(orient + "bt", bt / sh)
                .putFloat(orient + "bs", bs / sw).apply();
        calibrated = true;
        overlay.setBoard(bl, bt, bs);
        bg.post(() -> {
            lastStable = null;
            haveRead = false;
            mapper.reset();
            pending = null;
            pendingCount = 0;
        });
    }

    /** ซ่อนทุกอย่างที่วาดทับ รอภาพสะอาด แล้วหากรอบกระดานเอง */
    private void autoFind(boolean manualOnFail, long delay) {
        if (sp.getInt("mode", 0) >= 4) {
            // โป๊กเกอร์: แตะ ⌖ = กลับไปหาไพ่ทั้งจอ
            sp.edit().remove(orient + "pk_w").apply();
            pkShown = "";
            post(null, "หาไพ่ทั้งจอแล้ว · กดค้างปุ่มลอยถ้าจะลากกรอบเฉพาะส่วน");
            return;
        }
        if (autoBusy || calib != null) return;
        autoBusy = true;
        calibrating = true;
        gen++;
        engine.cancel = true;
        overlay.setVisibility(android.view.View.INVISIBLE);
        if (bubble != null) bubble.setVisibility(android.view.View.INVISIBLE);
        bg.postDelayed(() -> {
            float[] r = null;
            try {
                Image img = null;
                for (int k = 0; k < 15 && img == null; k++) {
                    img = reader.acquireLatestImage();
                    if (img == null) SystemClockSleep(100);
                }
                if (img != null) {
                    int w = img.getWidth(), h = img.getHeight();
                    int[] px = new int[w * h];
                    try {
                        Image.Plane pl = img.getPlanes()[0];
                        ByteBuffer buf = pl.getBuffer();
                        int rs = pl.getRowStride(), ps = pl.getPixelStride();
                        for (int y = 0; y < h; y++) {
                            int o = y * rs;
                            for (int x = 0; x < w; x++, o += ps) {
                                px[y * w + x] = ((buf.get(o) & 255) << 16) | ((buf.get(o + 1) & 255) << 8) | (buf.get(o + 2) & 255);
                            }
                        }
                    } finally {
                        img.close();
                    }
                    r = sp.getInt("mode", 0) == 3 ? PoolVision.findTable(px, w, h)
                            : BoardFinder.find(px, w, h, sp.getInt("mode", 0) != 0);
                    // กระดานสีเดียวมีเส้นตาราง (หมากรุกไทย): หาจากเส้นตาราง
                    if (r == null && sp.getInt("mode", 0) != 0 && sp.getInt("mode", 0) != 3) r = BoardFinder.findGrid(px, w, h);
                }
            } catch (Throwable t) {
                Log.e(TAG, "autoFind", t);
            }
            final float[] res = r;
            ui.post(() -> {
                overlay.setVisibility(android.view.View.VISIBLE);
                if (bubble != null) bubble.setVisibility(android.view.View.VISIBLE);
                autoBusy = false;
                if (sp.getInt("mode", 0) == 3) {
                    calibrating = false;
                    resetPoolMemory();
                    if (res != null) {
                        poolManual = false;
                        savePool(res[0], res[1], res[2], res[3]);
                        post(null, "ล้างความจำแล้ว · จำโต๊ะ ลูกขาว ขนาดลูกใหม่ (ถ้ากรอบไม่ตรง กดค้างปุ่มลอยแล้วลากแก้)");
                    } else if (manualOnFail) {
                        startCalibration();
                    } else {
                        post(null, "หาโต๊ะไม่เจอ: กดค้างปุ่มลอยเพื่อลากกรอบเอง");
                    }
                    return;
                }
                if (res != null) {
                    saveCalib(res[0], res[1], res[2]);
                    boolean chess = sp.getInt("mode", 0) != 0;
                    overlay.show(null, chess ? "จัดกรอบแล้ว · กำลังจำหมากจากตำแหน่งเริ่ม" : "จัดกรอบอัตโนมัติแล้ว");
                    if (chess) {
                        forceLearn = true; // หมากรุก: แตะปุ่มตอนตำแหน่งเริ่ม = สั่งให้จำหมากเลย
                        lastCells = null;
                    }
                    calibrating = false;
                } else if (sp.getInt("mode", 0) != 0 && calibrated) {
                    // หากรอบไม่เจอ (เช่นกระดานหมากรุกไทยสีเดียว) แต่มีกรอบเดิม: ใช้กรอบเดิมแล้วจำหมาก
                    forceLearn = true;
                    lastCells = null;
                    overlay.show(null, "ใช้กรอบเดิม · กำลังจำหมาก (ถ้ากรอบเพี้ยน กดค้างปุ่มลอยเพื่อจัดเอง)");
                    calibrating = false;
                } else if (manualOnFail) {
                    calibrating = false;
                    startCalibration();
                } else {
                    overlay.show(null, "หากระดานไม่เจอ: เปิดหน้ากระดานแล้วแตะใหม่ / กดค้างเพื่อจัดเอง");
                    calibrating = false;
                }
            });
        }, delay);
    }

    private static void SystemClockSleep(long ms) {
        android.os.SystemClock.sleep(ms);
    }

    private void readMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        Display d = ((DisplayManager) getSystemService(DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
        d.getRealMetrics(dm);
        sw = dm.widthPixels;
        sh = dm.heightPixels;
        dpi = dm.densityDpi;
        orient = sw > sh ? "l_" : "p_";
    }

    private boolean loadCalib() {
        calibrated = sp.contains(orient + "bs");
        if (calibrated) {
            bl = sp.getFloat(orient + "bl", 0f) * sw;
            bt = sp.getFloat(orient + "bt", 0f) * sh;
            bs = sp.getFloat(orient + "bs", 1f) * sw;
        }
        return calibrated;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (running && ui != null) ui.postDelayed(this::onRotate, 300);
    }

    /** หมุนจอ: ปรับขนาดภาพจับหน้าจอ + overlay และใช้กรอบของแนวนั้น */
    private void onRotate() {
        if (!running) return;
        int ow = sw, oh = sh;
        readMetrics();
        ImageReader rd = reader;
        boolean sizeOk = rd == null || (rd.getWidth() == sw && rd.getHeight() == sh);
        if (ow == sw && oh == sh && sizeOk) return;
        gen++;
        engine.cancel = true;
        final int w = sw, h = sh, dd = dpi;
        bg.post(() -> {
            try {
                ImageReader old = reader;
                reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
                vd.resize(w, h, dd);
                vd.setSurface(reader.getSurface());
                if (old != null) old.close();
            } catch (Throwable t) {
                Log.e(TAG, "rotate", t);
            }
            lastStable = null;
            haveRead = false;
            mapper.reset();
            pending = null;
            pendingCount = 0;
            noBoard = 0;
        });
        if (calib != null) {
            try {
                wm.removeView(calib);
            } catch (Throwable ignored) {
            }
            calib = null;
            calibrating = false;
        }
        try {
            wm.updateViewLayout(overlay, lp(false));
        } catch (Throwable ignored) {
        }
        if (sp.getInt("mode", 0) >= 4) {
            pkShown = "";
        } else if (sp.getInt("mode", 0) == 3) {
            if (loadPool()) savePool(pl, pt, pw, ph);
            else autoFind(true, 900);
        } else if (loadCalib()) {
            overlay.setBoard(bl, bt, bs);
            overlay.show(null, sw > sh ? "แนวนอน พร้อมแล้ว" : "แนวตั้ง พร้อมแล้ว");
        } else {
            autoFind(true, 900);
        }
    }

    private WindowManager.LayoutParams lp(boolean touchable) {
        int fl = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (!touchable) fl |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(sw, sh,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, fl, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        if (!touchable) p.alpha = 0.8f; // Android 12+: ให้แตะทะลุ overlay ไปถึงเกมได้
        p.x = 0;
        p.y = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return p;
    }

    private void startCalibration() {
        if (calib != null) return;
        calibrating = true;
        gen++;
        engine.cancel = true;
        overlay.show(null, null);
        if (sp.getInt("mode", 0) >= 4) {
            float fw = sp.getFloat(orient + "pk_w", 0), fh = sp.getFloat(orient + "pk_h", 0);
            float w0 = fw > 0 ? fw : sw * 0.7f, h0 = fw > 0 ? fh : sh * 0.7f;
            float l0 = fw > 0 ? sp.getFloat(orient + "pk_l", 0) : (sw - w0) / 2f, t0 = fw > 0 ? sp.getFloat(orient + "pk_t", 0) : (sh - h0) / 2f;
            calib = new CalibView(this, l0, t0, w0, h0, true, (nl, nt, nw, nh) -> {
                try {
                    wm.removeView(calib);
                } catch (Throwable ignored) {
                }
                calib = null;
                sp.edit().putFloat(orient + "pk_l", nl).putFloat(orient + "pk_t", nt)
                        .putFloat(orient + "pk_w", nw).putFloat(orient + "pk_h", nh).apply();
                pkShown = "";
                post(null, "บันทึกกรอบหาไพ่แล้ว · แตะปุ่มลอย = กลับไปหาทั้งจอ");
                calibrating = false;
            });
            calib.hint = "ลากกรอบให้ครอบไพ่กลางและไพ่ในมือ";
            wm.addView(calib, lp(true));
            return;
        }
        if (sp.getInt("mode", 0) == 3) {
            float w0 = poolCal ? pw : sw * 0.8f, h0 = poolCal ? ph : Math.min(sh * 0.8f, w0 / 2f);
            float l0 = poolCal ? pl : (sw - w0) / 2f, t0 = poolCal ? pt : (sh - h0) / 2f;
            calib = new CalibView(this, l0, t0, w0, h0, true, (nl, nt, nw, nh) -> {
                try {
                    wm.removeView(calib);
                } catch (Throwable ignored) {
                }
                calib = null;
                resetPoolMemory();
                poolManual = true;      // ลากเองแล้ว: ไม่ให้ระบบจัดกรอบอัตโนมัติไปทับ (จนกว่าจะแตะ ⌖ ให้หาเองอีกครั้ง)
                savePool(nl, nt, nw, nh);
                post(null, "บันทึกกรอบแล้ว · ล้างความจำ เริ่มจำลูกใหม่");
                calibrating = false;
            });
            wm.addView(calib, lp(true));
            return;
        }
        boolean land = sw > sh;
        float s = calibrated ? bs : (land ? sh * 0.85f : sw);
        float l = calibrated ? bl : (land ? (sw - s) / 2f : 0f);
        float t = calibrated ? bt : (land ? (sh - s) / 2f : Math.min(0.2757f * sh, sh - s));
        calib = new CalibView(this, l, t, s, (nl, nt, ns, nh) -> {
            try {
                wm.removeView(calib);
            } catch (Throwable ignored) {
            }
            calib = null;
            saveCalib(nl, nt, ns);
            if (sp.getInt("mode", 0) != 0) {
                forceLearn = true;
                lastCells = null;
            }
            overlay.show(null, "บันทึกกรอบแล้ว");
            calibrating = false;
        });
        wm.addView(calib, lp(true));
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                doTick();
            } catch (Throwable t) {
                Log.e(TAG, "tick", t);
            }
            int md = sp.getInt("mode", 0);
            if (running) bg.postDelayed(this, md == 3 ? 90 : md == 0 ? 100 : md >= 4 ? 60 : 250);   // อ่านถี่ แบบเรียลไทม์ (ไพ่: อ่านจบรอบแล้วเริ่มรอบใหม่เกือบทันที)
        }
    };

    private void doTick() {
        if (sp.getInt("mode", 0) >= 4) {
            if (inPool) {
                inPool = false;
                ui.post(() -> overlay.clearPool());
            }
            inPoker = true;
            try {
                pokerTick();
            } catch (Throwable t) {
                Log.e(TAG, "poker", t);
                post(null, "โป๊กเกอร์ผิดพลาด: " + t.getClass().getSimpleName());
            }
            return;
        }
        if (inPoker) {
            inPoker = false;
            ui.post(() -> overlay.clearPoker());
        }
        if (sp.getInt("mode", 0) == 3) {
            inPool = true;
            poolTick();
            return;
        }
        if (inPool) {   // เพิ่งเปลี่ยนจากโหมดสนุกเกอร์: กลับไปวาดแบบกระดาน
            inPool = false;
            ui.post(() -> overlay.clearPool());
        }
        // ทุก ~1.5 วิ: เช็คว่าขนาดภาพที่จับยังตรงกับจอจริง (หมุนจอ/เปลี่ยนแอพแล้วระบบไม่แจ้ง = ภาพเพี้ยนทั้งภาพ)
        if (++sizeCheck % 15 == 0) ui.post(this::onRotate);
        if (calibrating || !calibrated || reader == null) return;
        Image img = reader.acquireLatestImage();
        if (img == null) {
            // จอนิ่ง = ไม่มีเฟรมใหม่ ใช้ผลอ่านล่าสุดซ้ำ
            if (sp.getInt("mode", 0) != 0) {
                if (lastCells != null) chessCells(lastCells, sp.getInt("mode", 0) == 1);
            } else if (haveRead) handleBoard(lastRead, lastTurn);
            else if (++noFrame == 6) post(null, "ยังไม่ได้รับภาพหน้าจอ แตะจอ/เลื่อนเกมนิดหนึ่ง");
            return;
        }
        noFrame = 0;
        int mode = sp.getInt("mode", 0);
        if (mode != 0) {
            try {
                chessTick(img, mode == 1);
            } catch (Throwable t) {
                Log.e(TAG, "chessTick", t);
                post(null, "หมากรุกผิดพลาด: " + t.getClass().getSimpleName());
            } finally {
                img.close();
            }
            return;
        }
        Scanner.Scan sc;
        try {
            Image.Plane pl = img.getPlanes()[0];
            final ByteBuffer buf = pl.getBuffer();
            final int rs = pl.getRowStride(), ps = pl.getPixelStride();
            final int w = img.getWidth(), h = img.getHeight();
            sc = Scanner.scan((x, y) -> {
                if (x < 0 || y < 0 || x >= w || y >= h) return 0;
                int o = y * rs + x * ps;
                return ((buf.get(o) & 255) << 16) | ((buf.get(o + 1) & 255) << 8) | (buf.get(o + 2) & 255);
            }, bl, bt, bs);
        } finally {
            img.close();
        }
        int[] b = sc == null ? null : mapper.map(sc);
        int turn = 0; // 1 = ตาเรา (เห็นกรอบเขียวรอบหมากเรา), -1 = ไม่ใช่, 0 = ไม่รู้
        if (sc != null) {
            boolean anyGreen = false, greenMine = false;
            for (int i = 0; i < 64; i++) {
                if (!sc.green[i]) continue;
                anyGreen = true;
                if (b[i] > 0) greenMine = true;
            }
            if (anyGreen) sawGreen = true;
            if (sawGreen) turn = greenMine ? 1 : -1;
        }
        lastRead = b;
        lastTurn = turn;
        haveRead = true;
        if (b != null) {
            // จุดล็อคกับตัวหมาก: จุดจะย้ายได้ก็ต่อเมื่อภาพอธิบายได้ด้วยตาเดินตามกติกาเท่านั้น
            // (ฮอสพาวงแหวนไปด้วยตามตาเดิน, หมากที่ไปถึงแถวสุดท้ายกลายเป็นฮอสถาวร) ภาพแว้บ/แอนิเมชัน จุดไม่ขยับ
            final int[] live = lockedView(b);
            if (!Arrays.equals(live, lastLive)) {
                lastLive = live;
                ui.post(() -> {
                    if (overlay != null) overlay.setSeen(live);
                });
            }
        }
        handleBoard(b, turn);
    }

    private void handleBoard(int[] b, int turn) {
        if (b == null) {
            ++noBoard;
            if (noBoard == 4) {
                lastLive = null;
                ui.post(() -> { if (overlay != null) overlay.setSeen(null); });   // อ่านไม่ได้: ไม่โชว์จุดเก่าค้าง
            }
            ImageReader rd = reader;
            if (noBoard >= 4 && noBoard % 4 == 0)
                post(null, "เห็นหมาก " + Scanner.lastCount + " · ภาพ " + (rd == null ? "-" : rd.getWidth() + "x" + rd.getHeight())
                        + " · จอ " + sw + "x" + sh + " · ไม่พบกระดาน กำลังหาใหม่…");
            // อ่านไม่ได้ติดกัน ~3 วิ: กรอบน่าจะไม่ตรงแล้ว หากระดานใหม่เอง (ไม่เกินทุก 20 วิ)
            if (noBoard >= 12 && System.currentTimeMillis() - lastBoardRefind > 20000) {
                lastBoardRefind = System.currentTimeMillis();
                noBoard = 0;
                haveRead = false;
                ui.post(() -> autoFind(false, 300));
            }
            return;
        }
        noBoard = 0;
        int[] occ = b;
        if (pending != null && Arrays.equals(pending, occ) && pendingTurn == turn) pendingCount++;
        else {
            pending = b;
            pendingTurn = turn;
            pendingCount = 1;
            unmatched = 0;
        }
        if (pendingCount < 2) return;
        boolean sameBoard = lastStable != null && Arrays.equals(BoardReader.sign(lastStable), occ);
        if (sameBoard && stableTurn == turn) return;

        int[] withKings;
        if (lastStable == null) {
            withKings = BoardReader.trackKings(null, pending);
        } else if (sameBoard) {
            withKings = lastStable;
        } else {
            // กระดานใหม่ต้องเกิดจากการเดินตามกติกา 1–2 ตา ไม่งั้นเป็นภาพหลอก (แอนิเมชัน/เอฟเฟกต์เกม)
            int[] legal = matchLegal(lastStable, occ);
            if (legal != null) {
                withKings = legal;
                unmatched = 0;
            } else if (++unmatched == 1 ? (unmatchedSince = System.currentTimeMillis()) < 0
                    : System.currentTimeMillis() - unmatchedSince >= 1000) {   // ภาพนิ่งเกิน ~1 วิ แต่ไม่ตรงตาเดินไหน: เชื่อภาพ
                // ใช้ตาเดินที่ใกล้ภาพที่สุด (อ่านพลาด 1-2 ช่อง) เพื่อไม่ให้ฮอสที่เดินไปแล้วหาย
                int[] near = nearestLegal(lastStable, occ);
                withKings = near != null ? near : BoardReader.trackKings(lastStable, pending);
                unmatched = 0;
            } else {
                return;
            }
        }
        boolean myTurn;
        if (turn != 0) {
            myTurn = turn > 0;
        } else {
            myTurn = true;
            if (lastStable != null) {
                boolean mineCh = !BoardReader.sameSide(lastStable, occ, 1);
                boolean oppCh = !BoardReader.sameSide(lastStable, occ, -1);
                if (mineCh && !oppCh) myTurn = false;
            }
        }
        lastStable = withKings;
        stableTurn = turn;
        final int[] seenK = withKings;
        ui.post(() -> {
            if (overlay != null) overlay.setSeen(seenK);
        });
        gen++;
        engine.cancel = true;
        if (!myTurn) {
            post(null, "รอเขาเดิน… (อ่านได้ " + count(withKings, 1) + " : " + count(withKings, -1) + ")");
            return;
        }
        solve(withKings, gen);
    }

    private int[] matchLegal(int[] prev, int[] occ) {
        engine.backCap = sp.getBoolean("backCap", false);
        engine.maxCap = sp.getBoolean("maxCap", false);
        engine.kingNear = sp.getBoolean("kingNear", true);
        for (int side = 1; side >= -1; side -= 2) {
            for (Engine.Move m : engine.genMoves(prev, side)) {
                int[] b1 = Engine.applyMove(prev, m);
                if (Arrays.equals(BoardReader.sign(b1), occ)) return b1;
            }
        }
        for (int side = 1; side >= -1; side -= 2) {
            for (Engine.Move m : engine.genMoves(prev, side)) {
                int[] b1 = Engine.applyMove(prev, m);
                for (Engine.Move m2 : engine.genMoves(b1, -side)) {
                    int[] b2 = Engine.applyMove(b1, m2);
                    if (Arrays.equals(BoardReader.sign(b2), occ)) return b2;
                }
            }
        }
        return null;
    }

    /**
     * ตาเดิน 1–2 ตาที่ได้กระดานใกล้ภาพที่สุด (ต่างไม่เกิน 2 ช่อง): ใช้ตำแหน่งตามภาพ แต่เอาฮอสจากตาเดินนั้น
     */
    private long lastBoardRefind;
    private int sizeCheck;
    private final Engine mover = new Engine(false);   // ใช้หาตาเดินให้จุด (แยกจากเอนจินที่กำลังคิด)

    /** กระดานที่ใช้วาดจุด: ล็อคตามตัวหมากที่ตามรอยไว้ */
    private int[] lockedView(int[] b) {
        int[] ls = lastStable;
        if (ls == null) return BoardReader.trackKings(null, b);
        if (Arrays.equals(BoardReader.sign(ls), b)) return ls;
        mover.backCap = sp.getBoolean("backCap", false);
        mover.maxCap = sp.getBoolean("maxCap", false);
        mover.kingNear = sp.getBoolean("kingNear", true);
        for (int side = 1; side >= -1; side -= 2) {
            for (Engine.Move m : mover.genMoves(ls, side)) {
                int[] b1 = Engine.applyMove(ls, m);
                if (Arrays.equals(BoardReader.sign(b1), b)) return b1;
                for (Engine.Move m2 : mover.genMoves(b1, -side)) {
                    int[] b2 = Engine.applyMove(b1, m2);
                    if (Arrays.equals(BoardReader.sign(b2), b)) return b2;
                }
            }
        }
        return ls;   // ยังอธิบายด้วยตาเดินไม่ได้: จุดอยู่ที่เดิมไปก่อน
    }

    private int[] nearestLegal(int[] prev, int[] occ) {
        int best = 3;
        int[] bestB = null;
        for (int side = 1; side >= -1; side -= 2) {
            for (Engine.Move m : engine.genMoves(prev, side)) {
                int[] b1 = Engine.applyMove(prev, m);
                int d = hamming(b1, occ);
                if (d < best) { best = d; bestB = b1; }
                for (Engine.Move m2 : engine.genMoves(b1, -side)) {
                    int[] b2 = Engine.applyMove(b1, m2);
                    int d2 = hamming(b2, occ);
                    if (d2 < best) { best = d2; bestB = b2; }
                }
            }
        }
        // เกมเดินถูกกติกาเสมอ: ภาพต่างจากตาเดินที่ถูกกติกาแค่ 1-2 ช่อง = อ่านภาพพลาด ใช้กระดานที่ถูกกติกา
        return bestB;
    }

    private static int hamming(int[] b, int[] occ) {
        int d = 0;
        for (int i = 0; i < 64; i++) if (Integer.signum(b[i]) != occ[i]) d++;
        return d;
    }

    /* ======================= โหมดหมากรุก ======================= */
    private ChessVision cvis = new ChessVision();
    private final java.util.List<ChessVision> profiles = new java.util.ArrayList<>();
    private int newSamples;

    /* ---------- คลังหน้าตาหมากที่จำไว้ (เก็บลงเครื่อง ใช้ข้ามเกม) ---------- */
    private java.io.File profDir() {
        java.io.File d = new java.io.File(getFilesDir(), "profiles");
        d.mkdirs();
        return d;
    }

    private void loadProfiles() {
        profiles.clear();
        java.io.File[] fs = profDir().listFiles();
        // หน้าตาหมากรุกไทยที่เตรียมไว้ (สกินกระดานไม้เส้นตาราง): เริ่มกลางเกมได้เลยแม้ยังไม่เคยจำ
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(getAssets().open("makruk_default.bin")))) {
            defaultProfile = ChessVision.load(in);
        } catch (Throwable t) {
            Log.e(TAG, "default profile", t);
        }
        if (fs == null) { if (defaultProfile != null) profiles.add(defaultProfile); return; }
        java.util.Arrays.sort(fs);
        for (java.io.File f : fs) {
            try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f)))) {
                profiles.add(ChessVision.load(in));
            } catch (Throwable t) {
                f.delete();
            }
        }
        if (defaultProfile != null) profiles.add(defaultProfile);   // ไว้ท้ายสุด (ที่จำเองได้ก่อน)
    }

    private ChessVision defaultProfile;

    private void saveProfiles() {
        java.io.File dir = profDir();
        java.io.File[] old = dir.listFiles();
        if (old != null) for (java.io.File f : old) f.delete();
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i) == defaultProfile) continue;   // ตัวที่เตรียมไว้ไม่ต้องบันทึกซ้ำ
            java.io.File f = new java.io.File(dir, String.format(java.util.Locale.US, "p%02d.bin", i));
            try (java.io.DataOutputStream o = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(f)))) {
                profiles.get(i).save(o);
            } catch (Throwable t) {
                Log.e(TAG, "saveProfiles", t);
            }
        }
        newSamples = 0;
    }

    /** เปิดกลางเกม: ลองทุกสกินที่เคยจำ เลือกอันที่อ่านแล้วสมเหตุสมผลและเหมือนสุด */
    private boolean tryProfiles(ChessVision.Cell[] cells, boolean makruk) {
        ChessVision best = null;
        char[] bestB = null;
        float bestD = Float.MAX_VALUE;
        for (ChessVision p : profiles) {
            if (p.makruk != makruk) continue;
            char[] b = p.classifyFixed(cells);
            if (!ChessGame.plausible(b)) continue;
            if (p.lastAvgDist < bestD) {
                bestD = p.lastAvgDist;
                best = p;
                bestB = b;
            }
        }
        if (best == null) return false;
        cvis = best;
        cgame = new ChessGame(makruk);
        int side = sp.getInt("side", 0);
        boolean kBottom = false;
        for (int i = 32; i < 64; i++) if (bestB[i] == 'K') kBottom = true;
        cgame.playerWhite = side == 0 ? kBottom : side == 1;
        cgame.reset();
        cgame.update(bestB);
        cgame.sideToMove = cgame.playerWhite ? 'w' : 'b'; // ไม่รู้ว่าตาใคร: สมมติเป็นตาเรา
        colorConfirmed = true;
        atStart = false;
        cPending = null;
        showSeen(bestB);
        gen++;
        solveChess(gen);
        return true;
    }
    private ChessGame cgame;
    private ChessVision.Cell[] startCells, lastCells;
    private boolean colorConfirmed, atStart;
    private volatile boolean forceLearn;
    private int unexplainedChess;
    private char[] cPending;
    private int cPendingCount, waitMsg;
    private UciEngine uci;

    private void chessTick(Image img, boolean makruk) {
        Image.Plane pl = img.getPlanes()[0];
        final ByteBuffer buf = pl.getBuffer();
        final int rs = pl.getRowStride(), ps = pl.getPixelStride();
        final int w = img.getWidth(), h = img.getHeight();
        ChessVision.Cell[] cells = ChessVision.cells((x, y) -> {
            if (x < 0) x = 0;
            if (y < 0) y = 0;
            if (x >= w) x = w - 1;
            if (y >= h) y = h - 1;
            int o = y * rs + x * ps;
            return ((buf.get(o) & 255) << 16) | ((buf.get(o + 1) & 255) << 8) | (buf.get(o + 2) & 255);
        }, bl, bt, bs);
        lastCells = cells;
        chessCells(cells, makruk);
    }

    private char[] labelsFor(ChessGame g) {
        return g.startLabelsScreen();
    }

    private void chessCells(ChessVision.Cell[] cells, boolean makruk) {
        // แตะปุ่มลอยกลางเกม (หมากไม่ครบ 32) = แค่จัดกรอบ ไม่ล้างสิ่งที่ติดตามไว้
        boolean isStart = (forceLearn && ChessVision.countPieces(cells) >= 30 && ChessVision.nearStart(cells, makruk))
                || ChessVision.isStart(cells, makruk);
        forceLearn = false;
        if (isStart && (cgame == null || !atStart || cgame.makruk != makruk)) {
            // เกมใหม่: จำหน้าตาหมากจากตำแหน่งเริ่ม
            int side = sp.getInt("side", 0);
            cgame = new ChessGame(makruk);
            cgame.playerWhite = side == 0 ? ChessVision.bottomIsWhite(cells, makruk) : side == 1;
            colorConfirmed = side != 0;
            cgame.reset();
            char[] lab = labelsFor(cgame);
            ChessVision fresh = new ChessVision();
            fresh.makruk = makruk;
            fresh.learn(cells, lab);
            if (fresh.learned) {
                // สกินเดิมที่เคยจำ: รวมของที่เรียนเพิ่มไว้ แล้วแทนที่อันเก่า
                for (java.util.Iterator<ChessVision> it = profiles.iterator(); it.hasNext(); ) {
                    ChessVision old = it.next();
                    if (old.makruk == makruk && old.sameSkin(cells, lab)) {
                        fresh.mergeExtras(old);
                        it.remove();
                    }
                }
                profiles.add(0, fresh);
                while (profiles.size() > 8) profiles.remove(profiles.size() - 1);
                saveProfiles();
            }
            cvis = fresh;
            startCells = cells;
            cgame.update(lab);
            atStart = true;
            cPending = null;
            gen++;
            if (uci != null) uci.stop();
            if (!cvis.learned) {
                // จำจากจอนี้ไม่ได้: ใช้สกินที่เคยจำ/ที่เตรียมไว้ ถ้าอ่านตำแหน่งเริ่มได้ถูก
                for (ChessVision p : profiles) {
                    if (p.makruk != makruk) continue;
                    char[] b = p.classifyFixed(cells);
                    int diff = 0;
                    for (int i = 0; i < 64; i++) if (b[i] != lab[i]) diff++;
                    if (diff <= 3) { cvis = p; break; }
                }
            }
            if (!cvis.learned) {
                post(null, "จำหน้าตาหมากไม่ได้ ลองจัดกรอบใหม่");
                cgame = null;
                return;
            }
            showSeen(lab);
            if (cgame.myTurn()) solveChess(gen);
            else post(null, "จำหมากแล้ว · รอเขาเดิน…");
            return;
        }
        if (cgame == null || !cvis.learned) {
            ++waitMsg;
            if (waitMsg % 8 == 1 && tryProfiles(cells, makruk)) {
                post(null, "จำสกินนี้ได้ · เริ่มกลางเกม");
                return;
            }
            if (waitMsg % 8 == 1) post(null, "ยังไม่จำหมาก (เห็นหมาก ~" + ChessVision.countPieces(cells)
                    + " ตัว · สกินที่มี " + profiles.size()
                    + " แบบ) · ตอนหมากอยู่ตำแหน่งเริ่ม แตะปุ่มลอย ⌖");
            return;
        }
        char[] col = cvis.colors(cells);
        if (cPending != null && Arrays.equals(cPending, col)) cPendingCount++;
        else {
            cPending = col;
            cPendingCount = 1;
        }
        if (cPendingCount != 2) return;
        if (atStart && !colorConfirmed) {
            // หมากขาวเดินก่อนเสมอ: ฝั่งที่ขยับก่อนคือฝั่งขาว
            char[] st = labelsFor(cgame);
            boolean bottomMoved = false;
            for (int i = 32; i < 64; i++) if (st[i] != '.' && col[i] == '.') bottomMoved = true;
            if (bottomMoved != cgame.playerWhite) {
                cgame.playerWhite = bottomMoved;
                cgame.reset();
                char[] lab = labelsFor(cgame);
                if (profiles.isEmpty() || cvis != defaultProfile) {
                    ChessVision re = new ChessVision();
                    re.makruk = makruk;
                    re.learn(startCells, lab);
                    if (re.learned) cvis = re;
                }
                cgame.update(lab);
                col = cvis.colors(cells);
            }
            colorConfirmed = true;
        }
        int res = cgame.track(col, cvis.classify(cells));
        if (res == 0) {
            unexplainedChess = 0;
            return;
        }
        if (res < 0) {
            // อธิบายเป็นตาเดินไม่ได้ (เช่นพลาดไป 2 ตา): ถ้านิ่งแบบนี้หลายรอบ เชื่อการอ่านรูปหมาก
            if (++unexplainedChess < 4) { cPendingCount = 1; return; }
            char[] lab = cvis.classify(cells);
            if (!ChessGame.plausible(lab)) { cPendingCount = 1; return; }
            cgame.resync(lab);
        }
        unexplainedChess = 0;
        atStart = false;
        char[] b = cgame.screenBoard();
        if (res > 0 && cgame.lastTo >= 0) {
            cvis.addSample(cells[cgame.lastTo], cgame.lastTo, b[cgame.lastTo]); // จำหน้าตาจากชนิดที่ติดตามได้ (เช่นเบี้ยหงาย)
            if (++newSamples >= 6) saveProfiles();
        }
        showSeen(b);
        gen++;
        if (uci != null) uci.stop();
        if (cgame.myTurn()) solveChess(gen);
        else post(null, "รอเขาเดิน…");
    }

    private void showSeen(char[] b) {
        final int[] seen = new int[64];
        for (int i = 0; i < 64; i++) {
            if (b[i] == '.') continue;
            seen[i] = (Character.isUpperCase(b[i]) == cgame.playerWhite) ? 1 : -1;
        }
        ui.post(() -> {
            if (overlay != null) overlay.setSeen(seen);
        });
    }

    private void solveChess(int g) {
        if (!cgame.valid()) {
            post(null, "อ่านกระดานไม่ชัด รอตาถัดไป…");
            return;
        }
        final String fen = cgame.fen(), var = cgame.variant();
        final ChessGame game = cgame;
        post(null, "กำลังคิด…");
        exec.submit(() -> {
            try {
                if (uci == null) uci = new UciEngine(getApplicationInfo().nativeLibraryDir + "/libfairy.so");
                ensureNet(game.makruk);
                uci.setEvalFiles(evalFiles());
                int d = sp.getInt("depth", 10);
                // ค่าติดลบ = เวลาคิด (มิลลิวินาที) แต่หมากรุกคิดอย่างน้อย 2 วิ
                int ms = d < 0 ? Math.max(2000, -d) : d <= 8 ? 1500 : d <= 10 ? 3000 : 6000;
                UciEngine.Best r = uci.best(var, fen, ms);
                if (g != gen) return;
                if (r.move == null) {
                    post(null, "ไม่มีทางเดิน");
                    return;
                }
                int[] sq = game.uciToScreen(r.move);
                if (sq == null) return;
                String ev;
                if (r.mate != null) ev = r.mate > 0 ? "รุกจนใน " + r.mate + " ตา" : "โดนรุกจนใน " + (-r.mate) + " ตา";
                else {
                    float v = (r.cp == null ? 0 : r.cp) / 100f;
                    ev = v >= 1.5f ? "ได้เปรียบมาก" : v >= 0.5f ? "ได้เปรียบ" : v > -0.5f ? "สูสี" : v > -1.5f ? "เสียเปรียบ" : "เสียเปรียบมาก";
                }
                String promo = r.move.length() > 4 ? " · เลื่อนขั้น" : "";
                String nn = uci.nnueOn ? " · สมอง NNUE" : netPct >= 0 ? " · โหลดสมอง " + netPct + "%" : "";
                post(new Engine.Move(sq[0], sq[1], new int[0]), "เดิน ชมพู → เหลือง" + promo + " · " + ev + nn);
            } catch (Throwable t) {
                Log.e(TAG, "chess", t);
                post(null, "เอนจินหมากรุกเริ่มไม่ได้: " + t.getClass().getSimpleName());
            }
        });
    }

    /* ---------- สมอง NNUE ของ Fairy-Stockfish (โหลดครั้งเดียว เก็บไว้ในเครื่อง ไม่ทำให้ไฟล์แอพใหญ่) ---------- */
    private static final String[][] NETS = {
            {"makruk-a8c621e24a8c.nnue", "https://raw.githubusercontent.com/fairy-stockfish/Fairy-Stockfish-NNUE/master/makruk-a8c621e24a8c.nnue", "47721376"},
            {"nn-3475407dc199.nnue", "https://raw.githubusercontent.com/official-stockfish/networks/master/nn-3475407dc199.nnue", "47721371"}};
    private volatile boolean netBusy;
    private volatile int netPct = -1;
    private long netRetryAt;

    private java.io.File netDir() {
        java.io.File d = new java.io.File(getFilesDir(), "nnue");
        d.mkdirs();
        return d;
    }

    private String evalFiles() {
        StringBuilder sb = new StringBuilder();
        for (String[] n : NETS) {
            java.io.File f = new java.io.File(netDir(), n[0]);
            if (f.length() != Long.parseLong(n[2])) continue;
            if (sb.length() > 0) sb.append(':');
            sb.append(f.getAbsolutePath());
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** ยังไม่มีสมองของหมากชนิดนี้: โหลดเบื้องหลัง (ต่อจากที่ค้างได้ถ้าเน็ตหลุด) ระหว่างนั้นใช้แบบเดิมไปก่อน */
    private void ensureNet(boolean makruk) {
        final String[] n = NETS[makruk ? 0 : 1];
        final long size = Long.parseLong(n[2]);
        final java.io.File f = new java.io.File(netDir(), n[0]);
        if (f.length() == size || netBusy || android.os.SystemClock.elapsedRealtime() < netRetryAt) return;
        netBusy = true;
        new Thread(() -> {
            java.io.File part = new java.io.File(f.getPath() + ".part");
            try {
                long have = part.exists() ? part.length() : 0;
                if (have > size) { part.delete(); have = 0; }
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(n[1]).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
                int code = c.getResponseCode();
                if (code == 200) have = 0;          // เซิร์ฟเวอร์ไม่ให้ต่อ: เริ่มใหม่
                else if (code != 206) throw new java.io.IOException("HTTP " + code);
                try (java.io.InputStream in = c.getInputStream();
                     java.io.FileOutputStream out = new java.io.FileOutputStream(part, have > 0)) {
                    byte[] buf = new byte[1 << 16];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        out.write(buf, 0, r);
                        have += r;
                        netPct = (int) (have * 100 / size);
                    }
                }
                if (part.length() != size) throw new java.io.IOException("size " + part.length());
                if (!part.renameTo(f)) throw new java.io.IOException("rename");
                netPct = -1;
            } catch (Throwable t) {
                Log.e(TAG, "nnue", t);
                if (part.length() > size) part.delete();
                netRetryAt = android.os.SystemClock.elapsedRealtime() + 30000;   // เน็ตหลุด: ลองต่อใหม่อีก 30 วิ
            } finally {
                netBusy = false;
            }
        }, "nnue").start();
    }

    private static int count(int[] b, int side) {
        int n = 0;
        for (int v : b) if (Integer.signum(v) == side) n++;
        return n;
    }

    private void post(Engine.Move m, String text) {
        ui.post(() -> {
            if (overlay != null) overlay.show(m, text);
        });
    }

    private void solve(int[] board, int g) {
        post(null, "กำลังคิด…");
        exec.submit(() -> {
            try {
                engine.backCap = sp.getBoolean("backCap", false);
                engine.maxCap = sp.getBoolean("maxCap", false);
                engine.kingNear = sp.getBoolean("kingNear", true);
                // ใช้หลายแกนของมือถือคิดพร้อมกัน (เว้นไว้ให้ตัวอ่านจอกับหน้าจอ)
                engine.threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 2));
                int depth = sp.getInt("depth", 10);
                // ค่าติดลบ = จำกัดเวลา (0.5/1 วิ): คิดลึกได้เท่าไรก็เท่านั้น
                // ค่าบวก = หยุดทันทีที่คิดถึงความลึกที่ตั้ง (เกิน 10 วิ ใช้ผลที่ดีที่สุดที่มี)
                // โชว์เฉพาะผลที่คิดเสร็จแล้ว (ตาจากการคิดตื้นระหว่างทางอ่อนกว่า เคยทำให้ชนะน้อยลง)
                Engine.Result r = depth < 0 ? engine.run(board, 1, -depth, 0, -depth, null)
                        : engine.run(board, 1, 0, depth, 10000, null);
                if (g != gen) return;
                if (r.none) {
                    post(null, "ไม่มีทางเดิน");
                    return;
                }
                post(r.move, describe(r));
            } catch (Throwable t) {
                Log.e(TAG, "solve", t);
            }
        });
    }

    /** ตำราท้ายเกม 5 ตัว: แตกไฟล์จากแอพครั้งแรก (~50MB ในเครื่อง) แล้วเปิดแบบ map */
    private void loadEg5() {
        EgDb d = Engine.db;
        if (d == null || d.w5 != null) return;
        java.io.File f = new java.io.File(getFilesDir(), "egdb5w.bin");
        try {
            if (f.length() != EgDb.W5_BYTES) {
                java.io.File tmp = new java.io.File(getFilesDir(), "egdb5w.tmp");
                try (java.io.InputStream in = new org.tukaani.xz.XZInputStream(new java.io.BufferedInputStream(getAssets().open("egdb5w.bin.xz"), 1 << 16));
                     java.io.OutputStream out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(tmp), 1 << 16)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                if (tmp.length() != EgDb.W5_BYTES || !tmp.renameTo(f)) { tmp.delete(); return; }
            }
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
                d.w5 = raf.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, EgDb.W5_BYTES);
            }
        } catch (Throwable e) {
            Log.e(TAG, "egdb5", e);
        }
    }

    private static String describe(Engine.Result r) {
        Engine.Move m = r.move;
        String mv = m.cap.length > 0 ? "กิน " + m.cap.length + " ตัว: ชมพู → เหลือง" : "เดิน ชมพู → เหลือง";
        if (r.forced) return mv + " (บังคับ)";
        String ev;
        if (r.score > Engine.WIN - 100) ev = "ชนะแน่";
        else if (r.score < -(Engine.WIN - 100)) ev = "เสียเปรียบหนัก";
        else if (r.score > Engine.DB_WIN - 300) ev = "ชนะแน่ (ตำราท้ายเกม)";
        else if (r.score < -(Engine.DB_WIN - 300)) ev = "แพ้แน่ (ตำราท้ายเกม) ยื้อให้นานสุด";
        else if (r.score > Engine.TB5 - 6000) ev = "ชนะแน่ (ตำรา 5 ตัว)";
        else if (r.score < -(Engine.TB5 - 6000)) ev = "แพ้แน่ (ตำรา 5 ตัว) ยื้อให้นานสุด";
        else {
            float v = r.score / 100f;
            ev = v >= 1.5f ? "ได้เปรียบมาก" : v >= 0.5f ? "ได้เปรียบ" : v > -0.5f ? "สูสี" : v > -1.5f ? "เสียเปรียบ" : "เสียเปรียบมาก";
        }
        return mv + " · " + ev + " · ลึก " + r.depth;
    }

    @Override
    public void onDestroy() {
        running = false;
        gen++;
        engine.cancel = true;
        try {
            if (bg != null) bg.removeCallbacksAndMessages(null);
            if (overlay != null) wm.removeView(overlay);
            if (bubble != null) wm.removeView(bubble);
        } catch (Throwable ignored) {
        }
        try {
            if (calib != null) wm.removeView(calib);
        } catch (Throwable ignored) {
        }
        try {
            if (vd != null) vd.release();
            if (reader != null) reader.close();
            if (mp != null) mp.stop();
        } catch (Throwable ignored) {
        }
        if (uci != null) uci.close();
        if (newSamples > 0) try { saveProfiles(); } catch (Throwable ignored) { }
        if (exec != null) exec.shutdownNow();
        if (ht != null) ht.quitSafely();
        super.onDestroy();
    }
}
