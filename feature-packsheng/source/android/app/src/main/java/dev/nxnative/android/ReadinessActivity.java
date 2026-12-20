package dev.nxnative.android;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.usage.UsageStatsManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.StatFs;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.peanuts.GameNames;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Readiness check's screen (Settings › Readiness check), in a process of its own (":readiness") because it loads a host (the APK's first game's: any host reports the
 * GPU) to ask Vulkan what this phone has (Native.readiness), on the GPU driver picked for every game. Cards: the phone (Android, memory, files access, storage, battery
 * restrictions, the last game exit and memory kills of the last 7 days), the GPU and driver, then for each game of this APK the host's needs and the game's own (Readiness),
 * each pass / warning / fail with a fix button where there is one. Run again; Copy report and Share report hand the whole report on for a compatibility report.
 * The cards, Run again, the fix buttons, the last exit and the shareable report are adapted from the author's earlier readiness check. The same check runs before every
 * game starts (GameActivity), on that game's own driver, and stops a start that would fail with a sentence and Try anyway.
 */
public final class ReadinessActivity extends Activity {
    /** MainActivity's request: a result of FIX_DRIVER asks it to open the GPU driver dialog (it lives in the launcher's process) */
    static final int REQUEST = 7, FIX_DRIVER = RESULT_FIRST_USER;
    private static final long KILL_WINDOW_MS = 7 * DateUtils.DAY_IN_MILLIS;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private TextView summary, verdict, mark;
    private String report = "";
    // This process's Vulkan facts and the driver they were read on: the driver is opened once per process (vka_driver_open), so they are static, kept by a screen opened
    // again in the same process (left by Home, not Back), which then sees a changed pick as stale instead of reading the old driver as the new one
    private static String vulkan;
    private static String probedDriver;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Auth.requireGate(this, getIntent())) { finish(); return; }
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Ui.col(this, R.color.bn_bg));
        setContentView(frame);
        LinearLayout content = Ui.page(this, frame, 640);   // the same gutter, width and header as the launcher's pages
        content.addView(Ui.header(this, Ui.back(this, v -> leave()), "就绪检查", null));
        // The verdict: a mark, one line, the counts; then Run again and the report. Each check below shows its details on a tap (failures and warnings open)
        LinearLayout top = Ui.add(content, Ui.card(this), 16);
        LinearLayout vr = Ui.row(this);
        mark = Ui.text(this, "…", 26, R.color.bn_on_banana, 900);
        mark.setGravity(android.view.Gravity.CENTER);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        vr.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        LinearLayout vc = new LinearLayout(this);
        vc.setOrientation(LinearLayout.VERTICAL);
        vc.setPadding(Ui.dp(this, 14), 0, 0, 0);
        verdict = Ui.heading(this, "正在检查…");
        vc.addView(verdict);
        summary = Ui.small(this, "");
        vc.addView(summary);
        vr.addView(vc, Ui.weight());
        top.addView(vr);
        setMark(-1);
        Button share = Ui.button(this, "分享", Ui.Kind.TONAL, v -> share());
        share.setOnLongClickListener(v -> { copy(this, report); return true; });
        Ui.add(top, Ui.pair(this, Ui.button(this, "重新检查", Ui.Kind.TONAL, v -> run()), share), 16);
        Ui.add(top, Ui.button(this, "复制报告", Ui.Kind.QUIET, v -> copy(this, report)), 6, Ui.wrap());
        list = Ui.add(content, new LinearLayout(this), 0);
        list.setOrientation(LinearLayout.VERTICAL);
        try {
            Native.load(this, Profile.first().titleId);   // any game's host reports the GPU: the APK's first game's
            dev.peanuts.StartupLog.log("readiness", "Native.load ok (" + Profile.first().titleId + ")");
        } catch (RuntimeException e) {   // (IllegalStateException: no host; an APK always has a game)
            vulkan = "unchecked=" + e.getMessage();
            dev.peanuts.StartupLog.log("readiness", "Native.load failed", e);
        }
        run();
    }

    @Override protected void onResume() {
        super.onResume();
        if (list != null && list.getChildCount() > 0) run();   // back from a fix (the app's settings, files access)
    }

    /** The checks on a thread of their own (the Vulkan query loads the driver), then the cards */
    private boolean running;
    private void run() {
        if (running) return;
        running = true;
        verdict.setText("正在检查…");
        summary.setText("");
        setMark(-1);
        Context app = getApplicationContext();
        new Thread(() -> {
            GpuDriver.Info d = GpuDriver.selected(app);
            String drv = d == null ? "" : d.dir.getPath();
            dev.peanuts.StartupLog.log("readiness", "probing driver=" + (d == null ? "system" : d.label()));
            if (vulkan == null || !vulkan.startsWith("unchecked=")) {
                if (probedDriver == null || probedDriver.equals(drv)) {
                    List<String> env = new ArrayList<>();
                    GpuDriver.env(app, null, env);
                    String v = Native.readiness(Readiness.driverEnv(env));
                    Prefs.rememberFacts(app, d == null ? GpuDriver.SYSTEM : d.dir.getName(), v);   // what the recommended settings match on (Recommend)
                    vulkan = v;
                    probedDriver = drv;
                }
            }
            boolean stale = probedDriver != null && !probedDriver.equals(drv);
            Result r = collect(app, vulkan, stale);
            dev.peanuts.StartupLog.log("readiness", "collect done level=" + r.level + " stale=" + stale + " gpu=" + r.summary);
            ui.post(() -> { running = false; show(r); });
        }, "nxreadiness").start();
    }

    private static final class Section {
        final String heading;
        final List<Readiness.Check> checks;

        Section(String heading, List<Readiness.Check> checks) { this.heading = heading; this.checks = checks; }
    }

    private static final class Result {
        final List<Section> sections = new ArrayList<>();
        String report, verdict, summary;
        int level;   // 0 ready, 1 ready with less, 2 not ready
    }

    private static Result collect(Context c, String vulkan, boolean stale) {
        Result r = new Result();
        Map<String, String> f = Readiness.merge(vulkan, ramGib(c), Build.VERSION.SDK_INT);
        List<Readiness.Check> phone = phoneChecks(c);
        GpuDriver.Info d = GpuDriver.selected(c);
        List<Readiness.Check> gpu = new ArrayList<>();
        gpu.add(new Readiness.Check("GPU 与驱动", stale ? Readiness.Status.WARNING : f.containsKey("gpu.name") ? Readiness.Status.INFO : f.containsKey("error") ? Readiness.Status.FAIL : Readiness.Status.WARNING, Readiness.gpu(f)
                + (stale ? "。此页面打开期间更改了 GPU 驱动：请返回后重新进入以检查新驱动。" : ""), "driver"));
        gpu.add(new Readiness.Check("已选 GPU 驱动", Readiness.Status.INFO, (d == null ? "系统默认" : d.label()) + "（设置 › GPU 驱动）。", "driver"));
        r.sections.add(new Section("本设备", phone));
        r.sections.add(new Section("GPU", gpu));
        StringBuilder rep = new StringBuilder(header(c, null)).append('\n');
        int fails = 0, warns = 0;
        for (Readiness.Check x : phone) rep.append(x).append('\n');
        for (Readiness.Check x : gpu) rep.append(x).append('\n');
        rep.append(advanced(c, null, false));   // what the player changed from the defaults: Settings > Advanced, for every game
        List<Game> added = Game.load(c);
        for (Profile p : Profile.all()) {
            List<Readiness.Check> l = new ArrayList<>();
            Readiness.Check st = Readiness.status(p.status);
            if (st != null) l.add(st);
            l.addAll(Readiness.evaluate(f, Readiness.parseReqs(p.reqs)));
            String own = GpuDriver.choice(c, p.titleId);
            if (own != null) {
                // This screen probes the main screen's driver only (the driver opens once a process, vka_driver_open): a game with another driver of its own is
                // checked on that one when it starts, and that check can differ from this screen's
                GpuDriver.Info g = GpuDriver.selected(c, p.titleId);
                String gl = g == null ? "系统默认" : g.label(), ml = d == null ? "系统默认" : d.label();
                boolean same = g == null ? d == null : d != null && g.dir.equals(d.dir);
                l.add(same ? new Readiness.Check("专属 GPU 驱动", Readiness.Status.INFO, gl + "，与本页检测一致。", "driver")
                        : new Readiness.Check("专属 GPU 驱动", Readiness.Status.WARNING, "此游戏单独使用了专属 GPU 驱动：" + gl + "；本页仅检测了全局驱动 " + ml
                                + "。启动游戏前的就绪检查会使用该游戏自己的驱动，结果可能与本页不同。", "driver"));
            }
            String name = GameNames.display(p.titleId, p.name);
            for (Game g : added) if (g.titleId.equals(p.titleId)) { name = g.name; break; }
            for (Game g : added) if (g.titleId.equals(p.titleId)) l.add(gameFiles(c, g));
            r.sections.add(new Section(name, l));
            boolean fail = Readiness.any(l, Readiness.Status.FAIL), warn = Readiness.any(l, Readiness.Status.WARNING);
            if (fail) fails++; else if (warn) warns++;
            rep.append("-- game ").append(p.titleId).append(" --\n");
            for (Readiness.Check x : l) rep.append(x).append('\n');
            rep.append(advanced(c, p.titleId, true));   // the game's own Advanced rows
        }
        String last = lastReports(c);
        if (!last.isEmpty()) rep.append(last);
        rep.append("-- facts --\n");
        for (Map.Entry<String, String> e : f.entrySet()) rep.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        r.report = rep.toString();
        int phoneFails = Readiness.of(phone, Readiness.Status.FAIL).size();
        int phoneWarns = Readiness.of(phone, Readiness.Status.WARNING).size();
        r.level = fails > 0 || phoneFails > 0 ? 2 : warns > 0 ? 1 : 0;
        r.verdict = r.level == 2 ? "尚未就绪" : r.level == 1 ? "可运行（存在部分限制）" : "已就绪";
        r.summary = r.level == 2 ? (fails > 0 ? fails + " 款游戏缺少运行所需条件" : "") + (fails > 0 && phoneFails > 0 ? "；" : "")
                + (phoneFails > 0 ? phoneFails + " 项设备问题" : "") + "。"
                : r.level == 1 ? warns + " 款游戏在本设备上需降级运行。" : phoneWarns > 0 ? "所有游戏运行条件均已满足，请留意下方的设备警告。" : "所有游戏运行条件均已满足。";
        return r;
    }

    private void show(Result r) {
        if (isFinishing() || isDestroyed()) return;
        report = r.report;
        verdict.setText(r.verdict);
        summary.setText(r.summary);
        setMark(r.level);
        list.removeAllViews();
        for (Section s : r.sections) {
            Ui.add(list, Ui.section(this, s.heading), Ui.SECTION_GAP);
            LinearLayout card = Ui.add(list, Ui.listCard(this), 8);
            boolean gpu = s == r.sections.get(1);   // the GPU section's facts are what a report needs most: open
            for (Readiness.Check x : s.checks) Ui.add(card, row(x, gpu), 2);
        }
    }

    /** The verdict's mark: ✓ on leaf green, ! on banana, ✕ on red-orange; … while checking */
    private void setMark(int level) {
        mark.setText(level == 0 ? "✓" : level == 1 ? "!" : level == 2 ? "✕" : "…");
        int fill = level == 0 ? R.color.bn_leaf : level == 2 ? R.color.bn_danger : R.color.bn_banana;
        mark.setTextColor(Ui.col(this, level == 0 ? R.color.bn_on_leaf : level == 2 ? R.color.bn_card : R.color.bn_on_banana));
        mark.setBackground(Ui.round(Ui.col(this, fill), Ui.dp(this, 999), 0, 0));
    }

    /** One check: its mark and title; the details show on a tap, and open from the start for a failure or a warning (with its fix button) */
    private View row(Readiness.Check x, boolean openInfo) {
        boolean bad = x.status == Readiness.Status.FAIL || x.status == Readiness.Status.WARNING, open0 = bad || openInfo && x.status == Readiness.Status.INFO;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        box.setBackground(Ui.ripple(this, Ui.round(bad ? Ui.col(this, x.status == Readiness.Status.FAIL ? R.color.bn_danger_tint : R.color.bn_warn_tint) : android.graphics.Color.TRANSPARENT,
                Ui.dp(this, 16), 0, 0)));
        LinearLayout top = Ui.row(this);
        String m = x.status == Readiness.Status.PASS ? "✓" : x.status == Readiness.Status.WARNING ? "!" : x.status == Readiness.Status.FAIL ? "✕" : "i";
        TextView st = Ui.text(this, m, 15, x.status == Readiness.Status.FAIL ? R.color.bn_danger : x.status == Readiness.Status.PASS ? R.color.bn_leaf : R.color.bn_text_2, 900);
        st.setGravity(android.view.Gravity.CENTER);
        top.addView(st, new LinearLayout.LayoutParams(Ui.dp(this, 24), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = Ui.text(this, x.title, 15, R.color.bn_text, 600);
        t.setPadding(Ui.dp(this, 8), 0, 0, 0);
        top.addView(t, Ui.weight());
        android.widget.ImageView chev = new android.widget.ImageView(this);   // turned down when closed, up when open
        chev.setImageDrawable(Ui.icon(this, R.drawable.ic_chevron, R.color.bn_text_2));
        chev.setRotation(open0 ? -90 : 90);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(chev, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        box.addView(top);
        LinearLayout more = new LinearLayout(this);
        more.setOrientation(LinearLayout.VERTICAL);
        more.setPadding(Ui.dp(this, 32), 0, 0, 0);
        TextView msg = Ui.small(this, x.message);
        msg.setTextIsSelectable(false);
        more.addView(msg);
        View.OnClickListener fix = fix(x);
        if (fix != null && bad) Ui.add(more, Ui.button(this, fixLabel(x.fix), Ui.Kind.SOFT, fix), 8, Ui.wrap());
        Ui.add(box, more, 4);
        more.setVisibility(open0 ? View.VISIBLE : View.GONE);
        box.setOnClickListener(v -> {
            boolean open = more.getVisibility() != View.VISIBLE;
            more.setVisibility(open ? View.VISIBLE : View.GONE);
            chev.setRotation(open ? -90 : 90);
        });
        return box;
    }

    private static String fixLabel(String fix) {
        switch (fix) {
            case "driver": return "选择 GPU 驱动";
            case "access": return "授予文件访问权限";
            default: return "打开应用设置";
        }
    }

    private View.OnClickListener fix(Readiness.Check x) {
        if (x.fix == null) return null;
        switch (x.fix) {
            case "driver": return v -> { setResult(FIX_DRIVER); leave(); };
            case "access": return v -> settings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
            case "app": return v -> settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            default: return null;   // memory: nothing on the phone changes it
        }
    }

    private void settings(String action) {
        try { startActivity(new Intent(action, Uri.parse("package:" + getPackageName()))); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private void share() {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "nxnative 就绪检查报告").putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(send, "分享就绪检查报告"));
    }

    static void copy(Context c, String text) {
        ClipboardManager cm = c.getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("就绪检查报告", text));
        Toast.makeText(c, "已复制就绪检查报告", Toast.LENGTH_SHORT).show();
    }

    // ---- What the launcher knows without Vulkan (shared with GameActivity) ----

    /** The phone's memory as Android reports it (ActivityManager totalMem, GiB): less than the label, by what the firmware and kernel keep (a 16 GB phone reports about
     *  14.5-15.5 GiB, a 12 GB one about 10.5-11.5) */
    static double ramGib(Context c) {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        c.getSystemService(ActivityManager.class).getMemoryInfo(m);
        return m.totalMem / (double) (1L << 30);
    }

    /**
     * Whether the dump of an added game can be read: a folder (readable, with base/exefs/main.npdm or exefs/main.npdm), or a .nup (Nup.open: its header and the
     * SHA-256 of its table of contents; its packages listed)
     */
    static Readiness.Check gameFiles(Context c, Game g) {
        File f = new File(g.gameDir);
        if (PickedNup.is(c, g.gameDir)) {   // a .nup used where it is: read through the picker's permission, no All files access needed
            try {
                Nup n = Nup.open(f);
                return new Readiness.Check("游戏文件", Readiness.Status.PASS, f.getName() + "：直接从所选位置读取的 .nup 文件（共 " + n.packages.size()
                        + " 个数据包，目录表校验通过），无需“所有文件访问”权限。", null);
            } catch (IOException e) {
                return new Readiness.Check("游戏文件", Readiness.Status.FAIL, e instanceof PickedNup.Lost ? GameFile.goneText(f.getName()) + "（可在游戏卡片中重新选择。）"
                        : f.getName() + " 无法使用：" + e.getMessage(), null);
            }
        }
        if (GameFile.gone(f.exists(), Environment.isExternalStorageManager() || CopyPlan.inApp(AppStorage.root(c), g.gameDir)))
            return new Readiness.Check("游戏文件", Readiness.Status.FAIL, GameFile.goneText(f.getName()) + "（" + f + "；可在游戏卡片中重新选择。）", null);
        if (Nup.isNup(f)) {
            try {
                Nup n = Nup.open(f);
                StringBuilder s = new StringBuilder();
                for (Nup.Pkg p : n.packages) s.append(s.length() == 0 ? "" : "、").append(p.selector() != null ? p.selector() : "类型 " + p.kind);
                return new Readiness.Check("游戏文件", Readiness.Status.PASS, f + "：可读且校验通过的 .nup 文件（" + s + "）。", null);
            } catch (IOException e) {
                return new Readiness.Check("游戏文件", Readiness.Status.FAIL, f + " 无法使用：" + e.getMessage(), f.canRead() ? null : "access");
            }
        }
        if (!f.isDirectory() || !f.canRead()) return new Readiness.Check("游戏文件", Readiness.Status.FAIL, f + " 不是当前应用可读的文件夹。", "access");
        if (Pack.npdmOf(f) == null) return new Readiness.Check("游戏文件", Readiness.Status.FAIL, f + " 缺少 main.npdm（base/exefs/、updates/<版本>/exefs/ 或 exefs/）。", null);
        return new Readiness.Check("游戏文件", Readiness.Status.PASS, f + "：文件夹可读。", null);
    }

    /** The report's first lines: the build, the phone, Android, and the game when there is one */
    static String header(Context c, String game) {
        return "nxnative readiness report: " + Prefs.buildTag(c) + "\nSigner: " + Prefs.signerId(c) + " (SHA-256 of the signing certificate, first 16 hex digits)\nPhone: " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL + "), Android "
                + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), " + Build.SUPPORTED_ABIS[0] + (game == null ? "" : "\nGame: " + game);
    }

    /**
     * The report's "Settings changed from the defaults" block (the same words as the run log's digest): the Advanced rows set, for every game (titleId null) or the
     * game's own (gameOnly: the global ones are in the first block); values as the run log prints them (paths and secrets redacted). "none" once, by the first block
     */
    static String advanced(Context c, String titleId, boolean gameOnly) {
        StringBuilder s = new StringBuilder();
        List<String> rows = new ArrayList<>();
        for (Map.Entry<String, String[]> e : AdvancedSettings.active(c, titleId, null).entrySet()) {
            if (gameOnly && !"game".equals(e.getValue()[1])) continue;
            rows.add(e.getKey() + "=" + AdvancedTable.redact(e.getKey(), e.getValue()[0]) + " (Advanced, " + e.getValue()[1] + ")");
        }
        if (gameOnly && rows.isEmpty()) return "";   // "none" is said once, by the first block
        s.append("-- Settings changed from the defaults").append(titleId == null ? " (every game)" : " (this game)");
        if (rows.isEmpty()) return s.append(": none --\n").toString();
        s.append(" (").append(rows.size()).append(") --\n");
        for (String r : rows) s.append(r).append('\n');
        return s.toString();
    }

    /** The newest start-up check of each game (GameActivity writes files/readiness-&lt;title ID&gt;.txt), for the report */
    private static String lastReports(Context c) {
        StringBuilder s = new StringBuilder();
        File files = c.getExternalFilesDir(null);
        for (Profile p : Profile.all()) {
            File f = new File(files, "readiness-" + p.titleId + ".txt");
            if (!f.isFile()) continue;
            try {
                String t = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                String first = t.contains("\n[") ? t.substring(t.indexOf("\n[") + 1) : t;
                int end = first.indexOf("-- facts --");
                s.append("-- last start of ").append(GameNames.display(p.titleId, p.name)).append(" (").append(p.titleId).append(", ").append(DateUtils.getRelativeTimeSpanString(f.lastModified())).append(") --\n")
                        .append(end >= 0 ? first.substring(0, end) : first);
            } catch (IOException ignored) { /* left out */ }
        }
        return s.toString();
    }

    private static List<Readiness.Check> phoneChecks(Context c) {
        List<Readiness.Check> l = new ArrayList<>();
        boolean arm64 = java.util.Arrays.asList(Build.SUPPORTED_64_BIT_ABIS).contains("arm64-v8a");
        l.add(new Readiness.Check("设备架构", arm64 ? Readiness.Status.PASS : Readiness.Status.FAIL,
                Build.MANUFACTURER + " " + Build.MODEL + "，Android " + Build.VERSION.RELEASE + (arm64 ? "，64 位 ARM" : "：非 64 位 ARM 设备，本应用无法运行"), null));
        ActivityManager am = c.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(m);
        l.add(new Readiness.Check("内存", Readiness.Status.INFO, String.format(Locale.ROOT, "系统上报总内存 %.1f GiB（通常略低于标称值），当前可用 %.1f GiB%s。",
                m.totalMem / (double) (1L << 30), m.availMem / (double) (1L << 30), m.lowMemory ? "（系统判定为低内存状态）" : ""), null));
        boolean access = Environment.isExternalStorageManager();
        l.add(new Readiness.Check("所有文件访问权限", access ? Readiness.Status.PASS : Readiness.Status.WARNING,   // games copied into the app (GameCopy) run without it
                access ? "已授予。" : "未授予：应用仍可读取通过文件选择器添加的 .nup 文件以及已复制进应用存储的文件夹，但无法读取外部存储中其他位置的游戏文件夹。", "access"));
        try {
            File ext = c.getExternalFilesDir(null);
            long free = new StatFs((ext != null ? ext : c.getFilesDir()).getPath()).getAvailableBytes();
            double gb = free / 1e9;
            l.add(new Readiness.Check("可用存储空间", gb >= 10 ? Readiness.Status.PASS : Readiness.Status.WARNING, String.format(Locale.ROOT, "可用 %.1f GB%s", gb,
                    gb >= 10 ? "。" : "：单个游戏的构建包通常需要数 GB 空间。"), null));
        } catch (IllegalArgumentException e) { /* no such folder: left out */ }
        UsageStatsManager us = c.getSystemService(UsageStatsManager.class);
        if (am.isBackgroundRestricted()) l.add(new Readiness.Check("电池优化", Readiness.Status.WARNING, "电池用量设为“受限”：系统可能会在后台终止应用。", "app"));
        else if (us != null && us.getAppStandbyBucket() == UsageStatsManager.STANDBY_BUCKET_RESTRICTED)
            l.add(new Readiness.Check("电池优化", Readiness.Status.WARNING, "应用处于系统受限待机分组中：可能会在后台被终止。", "app"));
        else l.add(new Readiness.Check("电池优化", Readiness.Status.PASS, "无限制。", null));
        // The game's process (:game) as Android remembers its ends: the newest, and kills for memory in the last 7 days
        try {
            List<ApplicationExitInfo> exits = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 0);
            ApplicationExitInfo lastGame = null; int kills = 0; long lastKill = 0, since = System.currentTimeMillis() - KILL_WINDOW_MS;
            for (ApplicationExitInfo e : exits) {
                if (e.getProcessName() == null || !e.getProcessName().endsWith(":game")) continue;
                if (lastGame == null || e.getTimestamp() > lastGame.getTimestamp()) lastGame = e;
                if (e.getTimestamp() >= since && memoryKill(e)) { kills++; lastKill = Math.max(lastKill, e.getTimestamp()); }
            }
            if (lastGame == null) l.add(new Readiness.Check("上次游戏退出", Readiness.Status.INFO, "尚未运行过游戏。", null));
            else {
                CharSequence when = DateUtils.getRelativeTimeSpanString(lastGame.getTimestamp(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
                int why = lastGame.getReason();
                boolean normal = why == ApplicationExitInfo.REASON_EXIT_SELF || why == ApplicationExitInfo.REASON_USER_REQUESTED || why == ApplicationExitInfo.REASON_USER_STOPPED;
                String what = memoryKill(lastGame) ? "因内存不足被系统中止" : why == ApplicationExitInfo.REASON_CRASH || why == ApplicationExitInfo.REASON_CRASH_NATIVE ? "发生崩溃"
                        : why == ApplicationExitInfo.REASON_ANR ? "无响应" : normal ? "正常退出" : "异常结束（" + exitName(why) + "）";
                String desc = lastGame.getDescription();
                l.add(new Readiness.Check("上次游戏退出", normal ? Readiness.Status.PASS : Readiness.Status.WARNING, "上次游戏于 " + when + " " + what + (desc != null && !desc.isEmpty() && !normal ? "（" + desc + "）" : "")
                        + (normal ? "。" : "。可通过“设置 › 分享日志”发送本次运行日志。"), null));
            }
            if (kills > 0) l.add(new Readiness.Check("低内存中止记录", Readiness.Status.WARNING, "过去 7 天内有 " + kills + " 次游戏因内存不足被系统中止，最近一次在 "
                    + DateUtils.getRelativeTimeSpanString(lastKill, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) + "。建议游玩前关闭其他后台应用。", null));
            else l.add(new Readiness.Check("低内存中止记录", Readiness.Status.PASS, "过去 7 天内无记录。", null));
        } catch (RuntimeException e) { /* not available on this phone: left out */ }
        if (GameActivity.testApp()) {   // the test app's switches (env.txt): a report says which were on
            File env = new File(c.getExternalFilesDir(null), "env.txt");
            List<String> keys = new ArrayList<>();
            try {
                if (env.isFile()) for (String kv : GameActivity.envLines(new String(Files.readAllBytes(env.toPath()), StandardCharsets.UTF_8))) keys.add(kv.substring(0, kv.indexOf('=')).trim());
            } catch (IOException | SecurityException e) { keys.add("(env.txt 不可读)"); }
            l.add(new Readiness.Check("诊断开关", Readiness.Status.INFO, keys.isEmpty() ? "env.txt 中未启用任何开关。" : "env.txt 已启用：" + String.join(", ", keys) + "。", null));
        }
        return l;
    }

    /** An end for memory: Android's low-memory reason, or a kill whose description names the low-memory killer (phones without the reason report a signal) */
    private static boolean memoryKill(ApplicationExitInfo e) {
        if (e.getReason() == ApplicationExitInfo.REASON_LOW_MEMORY) return true;
        String d = e.getDescription();
        return d != null && (d.contains("lmk") || d.toLowerCase(Locale.ROOT).contains("low memory"));
    }

    private static String exitName(int reason) {
        switch (reason) {
            case ApplicationExitInfo.REASON_SIGNALED: return "信号中止";
            case ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "资源占用过高";
            case ApplicationExitInfo.REASON_FREEZER: return "后台被冻结";
            case ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "权限变更";
            case ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "依赖进程结束";
            case ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "初始化失败";
            default: return "原因码 " + reason;
        }
    }

    /** The host and the driver live in this process: leaving ends it, so the next check opens the driver picked then */
    private void leave() {
        finish();
        ui.postDelayed(() -> Process.killProcess(Process.myPid()), 300);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { leave(); }
}
