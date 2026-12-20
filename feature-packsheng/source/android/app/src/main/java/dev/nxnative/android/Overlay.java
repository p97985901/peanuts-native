package dev.nxnative.android;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 游戏右上角性能监控浮窗。注意：ITEMS 须与 HudSettings.LABELS 保持一致。
 */
final class Overlay {
    /** 浮窗显示条目：偏好键名与中文标签 */
    static final String[][] ITEMS = {
            {"fps", "帧率与帧生成时间"},
            {"throttle", "温控降频指示灯（绿 / 黄 / 红）"},
            {"gpu", "单帧 GPU 耗时"},
            {"cpu", "CPU 频率上限"},
            {"battery", "电池温度与电量"},
            {"soc", "SoC 温度（最热 CPU / GPU 核心）"},
            {"graph", "帧生成时间曲线与 1% Low"},
            {"driver", "GPU 驱动"},
            {"tag", "版本标签"},
            {"memory", "内存占用（游戏与系统总计）"},
    };

    /** 总开关及各分项开关 */
    static void rows(Context c, LinearLayout box, String masterNote) {
        CheckBox master = new CheckBox(c);
        master.setText("在游戏中显示性能浮窗" + (masterNote != null ? masterNote : ""));
        master.setChecked(Prefs.overlay(c));
        box.addView(master);
        List<CheckBox> items = new ArrayList<>();
        int indent = Math.round(24 * c.getResources().getDisplayMetrics().density);
        for (String[] it : ITEMS) {
            CheckBox b = new CheckBox(c);
            b.setText(it[1]);
            b.setChecked(Prefs.overlayItem(c, it[0]));
            b.setEnabled(master.isChecked());
            b.setOnCheckedChangeListener((v, on) -> Prefs.overlayItem(c, it[0], on));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = indent;
            box.addView(b, lp);
            items.add(b);
        }
        master.setOnCheckedChangeListener((v, on) -> { Prefs.overlay(c, on); for (CheckBox b : items) b.setEnabled(on); });
    }

    private static final class Cluster { String dir; int cores; long maxKHz, capKHz; }
    private final Context ctx;
    private final PowerManager power;
    private List<Cluster> clusters;
    private int ticks, thermal = -1, level = -1, noted = -2, batLevel = -1;
    private float headroom = Float.NaN, batTemp = Float.NaN;
    private boolean charging;
    private long notedAt;
    private final float[] rate = new float[6];

    private static ExecutorService memThread;
    private final ActivityManager am;
    private final ActivityManager.MemoryInfo memInfo = new ActivityManager.MemoryInfo();
    private final Runnable readMem = this::readMemory;
    private volatile long rss = -1, memTotal, memAvail;
    private volatile boolean memLow;

    Overlay(Context c) { ctx = c; power = c.getSystemService(PowerManager.class); am = c.getSystemService(ActivityManager.class); }

    private void readMemory() {
        try { rss = MemText.vmRss(new String(Files.readAllBytes(new File("/proc/self/status").toPath()), StandardCharsets.US_ASCII)); }
        catch (IOException | RuntimeException e) { rss = -1; }
        if (am == null) return;
        am.getMemoryInfo(memInfo);
        memAvail = memInfo.availMem; memLow = memInfo.lowMemory; memTotal = memInfo.totalMem;
    }

    private void askMemory() {
        if (ticks % 4 != 1 && memTotal > 0) return;
        synchronized (Overlay.class) {
            if (memThread == null) memThread = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "overlay-mem"); t.setDaemon(true); return t; });
        }
        memThread.execute(readMem);
    }

    private static long readLong(File f) {
        try { return Long.parseLong(new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim()); }
        catch (IOException | RuntimeException e) { return -1; }
    }

    private void findClusters() {
        clusters = new ArrayList<>();
        File[] ps = new File("/sys/devices/system/cpu/cpufreq").listFiles((d, n) -> n.startsWith("policy"));
        if (ps == null) return;
        for (File p : ps) {
            Cluster k = new Cluster();
            k.dir = p.getPath();
            k.maxKHz = readLong(new File(p, "cpuinfo_max_freq"));
            try { k.cores = new String(Files.readAllBytes(new File(p, "related_cpus").toPath()), StandardCharsets.US_ASCII).trim().split("\\s+").length; }
            catch (IOException | RuntimeException e) { k.cores = 1; }
            if (k.maxKHz > 0) clusters.add(k);
        }
        clusters.sort((a, b) -> a.cores != b.cores ? b.cores - a.cores : Long.compare(a.maxKHz, b.maxKHz));
    }

    private void readCpu() {
        if (clusters == null) findClusters();
        for (Cluster k : clusters) k.capKHz = readLong(new File(k.dir, "scaling_max_freq"));
    }

    private void readThermal() {
        thermal = power != null ? power.getCurrentThermalStatus() : -1;
        if (power != null && ticks % 4 == 1) headroom = power.getThermalHeadroom(10);
    }

    private void readBattery() {
        if (ticks % 4 != 1 && batLevel >= 0) return;
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return;
        int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), s = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100), t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
        int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        batLevel = l >= 0 && s > 0 ? l * 100 / s : -1;
        batTemp = t != Integer.MIN_VALUE ? t / 10f : Float.NaN;
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL || b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private float mainCap() {
        if (clusters == null || clusters.isEmpty()) return Float.NaN;
        Cluster k = clusters.get(0);
        return k.capKHz > 0 ? (float) k.capKHz / k.maxKHz : Float.NaN;
    }

    private int level() {
        float cap = mainCap();
        if (thermal < 0 && Float.isNaN(headroom) && Float.isNaN(cap)) return -1;
        int lv = 0;
        if (thermal >= PowerManager.THERMAL_STATUS_MODERATE || headroom >= 1.0f || cap < 0.65f) lv = 2;
        else if (thermal >= PowerManager.THERMAL_STATUS_LIGHT || headroom >= 0.85f || cap < 0.85f) lv = 1;
        return lv;
    }

    private static void line(SpannableStringBuilder s, String t) { s.append(s.length() > 0 ? "\n" : "").append(t); }

    private void caps(SpannableStringBuilder s) {
        int n = 0;
        for (Cluster k : clusters) {
            if (k.capKHz <= 0) continue;
            line(s, (n++ == 0 ? "CPU " : "") + String.format(Locale.ROOT, "%.1f/%.1f", k.capKHz / 1e6, k.maxKHz / 1e6));
        }
        if (n == 0) line(s, "CPU cap ?");
        else s.append(" GHz");
    }

    private static final int[] DOT = {0xFF4CAF50, 0xFFFFC107, 0xFFF44336};

    CharSequence tick() {
        ticks++;
        boolean fps = Prefs.overlayItem(ctx, "fps"), dot = Prefs.overlayItem(ctx, "throttle"), gpu = Prefs.overlayItem(ctx, "gpu"),
                cpu = Prefs.overlayItem(ctx, "cpu"), bat = Prefs.overlayItem(ctx, "battery"), mem = Prefs.overlayItem(ctx, "memory");
        boolean soc = Prefs.overlayItem(ctx, "soc");   // PEANUTS: SoC 温度 (SocTemp)
        if (!fps && !dot && !gpu && !cpu && !bat && !mem && !soc && !dev.peanuts.overlay.Hud.extra(ctx)) return null;   // PEANUTS: && !soc (SocTemp), 帧率图/驱动项 (Hud)
        if (mem) askMemory();
        if (dot || cpu) readCpu();
        if (dot) { readThermal(); level = level(); note(); }
        if (bat) readBattery();
        boolean fresh = (fps || gpu) && Native.fps(rate);

        SpannableStringBuilder s = new SpannableStringBuilder();
        if (dot) {
            s.append("●");
            s.setSpan(new ForegroundColorSpan(level >= 0 ? DOT[level] : Color.GRAY), s.length() - 1, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new RelativeSizeSpan(1.3f), s.length() - 1, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (fps) s.append(" ");
        }
        if (fps) {
            if (!fresh) s.append("-- fps");
            else if (rate[3] == 1 || rate[3] == 2) s.append(String.format(Locale.ROOT, "%.0f→%.0f fps", rate[0], rate[1]));
            else s.append(String.format(Locale.ROOT, "%.0f fps", rate[0]));
        }
        if (fps && fresh) line(s, String.format(Locale.ROOT, "%.1f ms", rate[2]));
        if (fps && (rate[3] == 1 || rate[3] == 2)) line(s, "LSFG");
        if (fps && rate[3] < 0) line(s, "no LSFG");
        if (gpu && fresh && rate[5] >= 0) line(s, String.format(Locale.ROOT, "GPU %.1f ms", rate[5]));
        if (cpu) caps(s);
        if (soc) dev.peanuts.overlay.SocTemp.append(s);
        if (bat && batLevel >= 0)
            line(s, (Float.isNaN(batTemp) ? "" : String.format(Locale.ROOT, "%.0f°C ", batTemp)) + batLevel + (charging ? "% ⚡\uFE0E" : "%"));
        if (mem && memTotal > 0) {
            line(s, MemText.app(rss));
            line(s, MemText.system(memTotal, memAvail));
            if (memLow) {
                s.append(" low");
                s.setSpan(new ForegroundColorSpan(DOT[2]), s.length() - 3, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return dev.peanuts.overlay.Hud.table(ctx, s, rate, fresh, level, mainCap(), batTemp, batLevel, charging, rss, memTotal, memAvail, memLow);   // PEANUTS: 帧率图/扩展面板 (Hud)
    }

    static String key(CharSequence t) {
        if (!(t instanceof Spanned)) return t.toString();
        StringBuilder k = new StringBuilder(t);
        Spanned sp = (Spanned) t;
        for (ForegroundColorSpan c : sp.getSpans(0, t.length(), ForegroundColorSpan.class)) k.append('\u0000').append(sp.getSpanStart(c)).append(':').append(c.getForegroundColor());
        return k.toString();
    }

    static final class Block {
        private final int slot;
        private final TextView view;
        private Bitmap bm;
        private Canvas canvas;
        private ByteBuffer px;
        private String key;
        private boolean sent;
        private int inL, inT, inR;

        void inset(int left, int top, int right) {
            if (left == inL && top == inT && right == inR) return;
            inL = left; inT = top; inR = right;
            sent = false;
        }

        Block(int slot, TextView view) {
            this.slot = slot; this.view = view;
            if (view.getLayoutParams() == null) view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        boolean host(CharSequence text) {
            int st = Native.overlayState();
            if (st < 0) { sent = false; return false; }
            String k = text == null ? null : key(text);
            if (!sent || !Objects.equals(k, key)) {
                key = k;
                sent = text == null ? Native.overlaySet(slot, null, 0, 0, 0) : draw(text);
                st = Native.overlayState();
            }
            return sent && st == 1;
        }

        private boolean draw(CharSequence text) {
            view.setText(text);
            int any = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            view.measure(any, any);
            int w = view.getMeasuredWidth(), h = view.getMeasuredHeight();
            if (w <= 0 || h <= 0) return Native.overlaySet(slot, null, 0, 0, 0);
            view.layout(0, 0, w, h);
            int[] pm = slot == 1 ? dev.peanuts.overlay.Hud.margins(view, h, this.inL, this.inT, this.inR) : null;   // PEANUTS
            int inL = pm != null ? pm[0] : this.inL, inT = pm != null ? pm[1] : this.inT, inR = pm != null ? pm[2] : this.inR;
            int bw = w + inL + inR, bh = h + inT;
            if (bm == null || bm.getWidth() < bw || bm.getHeight() < bh) {
                bm = Bitmap.createBitmap(Math.max(bw + 32, bm != null ? bm.getWidth() : 0), Math.max(bh + 16, bm != null ? bm.getHeight() : 0), Bitmap.Config.ARGB_8888);
                canvas = new Canvas(bm);
                px = ByteBuffer.allocateDirect(bm.getByteCount());
            }
            bm.eraseColor(Color.TRANSPARENT);
            canvas.save();
            canvas.translate(inL, inT);
            int save = canvas.saveLayerAlpha(0, 0, w, h, Math.round(view.getAlpha() * 255));
            view.draw(canvas);
            canvas.restoreToCount(save);
            canvas.restore();
            px.rewind();
            bm.copyPixelsToBuffer(px);
            return Native.overlaySet(slot, px, bw, bh, bm.getRowBytes());
        }
    }

    private void note() {
        long now = SystemClock.elapsedRealtime();
        if (level == noted || now - notedAt < 10000) return;
        noted = level; notedAt = now;
        StringBuilder c = new StringBuilder();
        if (clusters != null) for (Cluster k : clusters) c.append(' ').append(k.capKHz / 1000).append('/').append(k.maxKHz / 1000);
        Native.note(String.format(Locale.ROOT, "[overlay] throttle %s: thermal status %d, headroom %.2f, CPU caps (MHz)%s",
                level < 0 ? "unknown" : new String[] {"green", "yellow", "red"}[level], thermal, headroom, c.length() > 0 ? c : " unreadable"));
    }
}
