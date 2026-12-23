package th.top.hakhos;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQ_MP = 1, REQ_NOTIF = 2;
    private SharedPreferences sp;
    private boolean pendingReset;
    private TextView status;
    private final int[] depthValues = {-500, -1000, 8, 10, 12};   // ติดลบ = จำกัดเวลา (มิลลิวินาที)

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private CheckBox check(LinearLayout root, String text, final String key, boolean def) {
        CheckBox cb = new CheckBox(this);
        cb.setText(text);
        cb.setChecked(sp.getBoolean(key, def));
        cb.setOnCheckedChangeListener((v, on) -> sp.edit().putBoolean(key, on).apply());
        root.addView(cb);
        return cb;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("cfg", MODE_PRIVATE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(24));

        TextView title = new TextView(this);
        title.setText("หมากฮอส ตาเดิน");
        title.setTextSize(24);
        root.addView(title);

        TextView help = new TextView(this);
        help.setText("1) กด เริ่ม แล้วอนุญาตจับหน้าจอ (เลือก \"ทั้งหน้าจอ\")\n"
                + "2) เปิดหน้ากระดาน แอพจะจัดกรอบให้เอง ถ้าเพี้ยน แตะปุ่มลอย ⌖ (กดค้าง = จัดเอง)\n"
                + "3) เปิดเกม ตาของเรา แอพจะไฮไลต์ช่อง ชมพู = หมากที่ควรเดิน, เหลือง = ช่องที่ไป, มุมแดง = หมากที่กิน\n(ฝั่งเรา = หมากที่อยู่ล่างจอเสมอ ทุกสกิน)\n"
                + "ใช้กับบอท/โหมดฝึกเท่านั้น อย่าใช้แข่งกับผู้เล่นจริง");
        help.setPadding(0, dp(8), 0, dp(8));
        root.addView(help);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, 0, 0, dp(8));
        root.addView(status);

        root.addView(label("เกม"));
        root.addView(spinner(new String[]{"หมากฮอส", "หมากรุกไทย", "หมากรุกสากล", "สนุกเกอร์ / พูล", "โป๊กเกอร์ (เท็กซัสโฮลเด็ม)", "ป๊อกเด้ง", "ไพ่แคง", "ดัมมี่"}, "mode", new int[]{0, 1, 2, 3, 4, 5, 6, 7}, 0));
        root.addView(label("โป๊กเกอร์/แคง: จำนวนคู่แข่ง"));
        root.addView(spinner(new String[]{"1 คน", "2 คน", "3 คน", "4 คน", "5 คน", "6 คน", "7 คน", "8 คน"}, "pkOpp", new int[]{1, 2, 3, 4, 5, 6, 7, 8}, 1));
        root.addView(label("โป๊กเกอร์: สไตล์บอท (บอทที่ตามมาถึงไพ่กลางถือไพ่ดีแค่ไหน)"));
        root.addView(spinner(new String[]{"ตามมั่ว (ถือไพ่อะไรก็ได้)", "ปกติ", "เล่นแน่น (ตามเฉพาะไพ่ดี)"}, "pkStyle", new int[]{0, 1, 2}, 1));
        root.addView(label("ดัมมี่: จำนวนบอท (ใช้เมื่อแอพนับเองไม่ได้)"));
        root.addView(spinner(new String[]{"1 ตัว", "2 ตัว", "3 ตัว"}, "dmBots", new int[]{1, 2, 3}, 1));
        check(root, "โป๊กเกอร์: แสดงรายละเอียดเต็ม (ปิด = บอกสั้น ๆ บรรทัดเดียว)", "pkDetail", false);
        check(root, "ดัมมี่: มีน็อคมืด / น็อคสี (โบนัสน็อค ×2)", "dmDark", false);
        root.addView(label("ป๊อกเด้ง: เจ้ามือ (บอท) จั่วใบที่ 3 เมื่อแต้ม"));
        root.addView(spinner(new String[]{"3 ลงไป", "4 ลงไป", "5 ลงไป"}, "pdDealer", new int[]{3, 4, 5}, 4));
        root.addView(label("สนุกเกอร์: แบบเส้น"));
        root.addView(spinner(new String[]{"เส้นตามไม้คิว (เรียลไทม์)", "แนะนำช็อตที่ลงง่ายสุด"}, "poolStyle", new int[]{0, 1}, 0));
        root.addView(label("สนุกเกอร์: ลูกเป้าหมาย (แบบแนะนำช็อต)"));
        root.addView(spinner(new String[]{"ทุกลูก", "แดงเท่านั้น", "ลูกสีเท่านั้น"}, "poolTarget", new int[]{0, 1, 2}, 0));
        root.addView(label("ฉันเล่นฝ่าย (หมากรุก)"));
        root.addView(spinner(new String[]{"อัตโนมัติ (ฝั่งล่างจอ)", "ขาว", "ดำ"}, "side", new int[]{0, 1, 2}, 0));
        TextView chessHelp = new TextView(this);
        chessHelp.setText("สนุกเกอร์: แตะปุ่มลอยตอนเห็นโต๊ะ แอพจะหาโต๊ะเอง แล้วลากไม้คิว จะเห็นเส้นยาวทันที (เขียวมะนาว = ทางลูกขาวรวมเด้งราง, วงเขียวมะนาว = จุดชน, ชมพู = ทางลูกที่โดนชน, วงเขียว = ลงหลุม)\nหมากรุก: ครั้งแรกของแต่ละสกิน ให้แอพเห็นตำแหน่งเริ่มเกม แอพจะจำหน้าตาหมากเก็บไว้ในเครื่อง ครั้งต่อไปเปิดกลางเกมได้ และยิ่งเล่นยิ่งอ่านแม่น");
        chessHelp.setPadding(0, dp(4), 0, dp(8));
        root.addView(chessHelp);

        Button start = new Button(this);
        start.setText("เริ่ม");
        start.setOnClickListener(v -> startFlow(false));
        root.addView(start);

        Button calib = new Button(this);
        calib.setText("ตั้งกรอบกระดานใหม่");
        calib.setOnClickListener(v -> {
            if (CaptureService.running) {
                startService(new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_CALIB));
                moveTaskToBack(true);
            } else {
                startFlow(true);
            }
        });
        root.addView(calib);

        Button stop = new Button(this);
        stop.setText("หยุด");
        stop.setOnClickListener(v -> startService(new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_STOP)));
        root.addView(stop);

        TextView t2 = new TextView(this);
        t2.setText("ความเร็ว/ความลึกในการคิด");
        t2.setPadding(0, dp(12), 0, 0);
        root.addView(t2);
        Spinner sp1 = new Spinner(this);
        sp1.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"0.5 วินาที", "1 วินาที", "เร็ว", "ปกติ", "ลึก"}));
        int cur = sp.getInt("depth", 10), sel = 3;
        for (int i = 0; i < depthValues.length; i++) if (depthValues[i] == cur) sel = i;
        sp1.setSelection(sel);
        sp1.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                sp.edit().putInt("depth", depthValues[pos]).apply();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        root.addView(sp1);

        check(root, "ฮอสกินแล้วลงช่องหลังตัวที่โดน 1 ช่อง", "kingNear", true);
        check(root, "หมากธรรมดากินถอยหลังได้", "backCap", false);
        check(root, "บังคับกินให้ได้มากที่สุด", "maxCap", false);

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
    }

    private TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setPadding(0, dp(10), 0, 0);
        return v;
    }

    private Spinner spinner(String[] items, final String key, final int[] values, int def) {
        Spinner s = new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, items));
        int cur = sp.getInt(key, def);
        for (int i = 0; i < values.length; i++) if (values[i] == cur) s.setSelection(i);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                sp.edit().putInt(key, values[pos]).apply();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        return s;
    }

    private void startFlow(boolean resetCalib) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "เปิดสิทธิ์ \"แสดงทับแอพอื่น\" แล้วกด เริ่ม อีกครั้ง", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !sp.getBoolean("askedNotif", false)) {
            sp.edit().putBoolean("askedNotif", true).apply();
            pendingReset = resetCalib;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
            return; // ขอทีละอย่าง ไม่งั้นหน้าขอจับจอโดนยกเลิก
        }
        sp.edit().remove("lastErr").apply();
        if (resetCalib) sp.edit().remove("bs").remove("p_bs").remove("l_bs").apply();
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(m.createScreenCaptureIntent(), REQ_MP);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {
        super.onRequestPermissionsResult(req, p, g);
        if (req == REQ_NOTIF) startFlow(pendingReset);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (status == null) return;
        String err = sp.getString("lastErr", null);
        status.setText(err != null ? err : CaptureService.running ? "สถานะ: กำลังทำงาน" : "สถานะ: หยุดอยู่");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_MP && res != RESULT_OK) {
            Toast.makeText(this, "ไม่ได้อนุญาตจับหน้าจอ กด เริ่ม ใหม่", Toast.LENGTH_LONG).show();
        }
        if (req == REQ_MP && res == RESULT_OK && data != null) {
            Intent i = new Intent(this, CaptureService.class)
                    .setAction(CaptureService.ACTION_START)
                    .putExtra("code", res)
                    .putExtra("data", data);
            startForegroundService(i);
            Toast.makeText(this, "เริ่มแล้ว เปิดเกมได้เลย", Toast.LENGTH_SHORT).show();
            moveTaskToBack(true);
        }
    }
}
