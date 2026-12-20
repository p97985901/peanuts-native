package dev.nxnative.android;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Environment;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * 无损缩放帧生成（LSFG）：需要用户自行准备 Lossless.dll。
 */
final class Lsfg {
    private Lsfg() {}

    static final String[] KNOWN = {"/storage/emulated/0/Documents/Emulation/bios/Lossless.dll", "/storage/emulated/0/Switch2/Lossless.dll", "/storage/emulated/0/Download/Lossless.dll"};
    static final int[] MULTS = {2, 3, 4}, TARGETS = {0, 60, 90, 120}, FLOWS = {25, 50, 75, 100};

    static File privateCopy(Context c) { return new File(c.getFilesDir(), "lsfg/Lossless.dll"); }

    private static SharedPreferences prefs(Context c) { return Prefs.of(c); }
    static boolean on(Context c) { return prefs(c).getBoolean("lsfg", false); }
    static int multiplier(Context c) { return prefs(c).getInt("lsfg_mult", 2); }
    static int target(Context c) { return prefs(c).getInt("lsfg_target", 0); }
    static int flow(Context c) { int v = prefs(c).getInt("lsfg_flow", 50); return v <= 0 ? 100 : v; }

    static String note = "";

    private static boolean looksLikeMz(File f) {
        if (!f.isFile() || f.length() < 1024) return false;
        try (InputStream in = new FileInputStream(f)) { return in.read() == 'M' && in.read() == 'Z'; } catch (IOException | SecurityException e) { return false; }
    }

    private static boolean looksLikeDll(File f) {
        return looksLikeMz(f) && dev.peanuts.LsfgCheck.validate(f) == null;   // PEANUTS
    }

    static boolean hasPrivateCopy(Context c) { return looksLikeDll(privateCopy(c)); }
    static boolean isManualCopy(Context c) { return prefs(c).getBoolean("lsfg_manual", false) && hasPrivateCopy(c); }

    static boolean removePrivateCopy(Context c) {
        prefs(c).edit().putBoolean("lsfg_manual", false).commit();
        File copy = privateCopy(c);
        boolean ok = !copy.exists() || copy.delete();
        note = "";
        find(c);
        return ok;
    }

    static Intent pickIntent() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
    }

    private static String modeLabel(Context c) { return target(c) > 0 ? "目标 " + target(c) + " fps" : multiplier(c) + "x"; }

    static String summary(Context c) {
        if (!BuildConfig.NX_LSFG) return "当前构建未启用";
        boolean ready = find(c) != null;
        if (on(c)) return "已开启 · " + modeLabel(c) + (ready ? " · Lossless.dll 已就绪" : " · 缺少 Lossless.dll（点击导入）");
        return "已关闭 · " + (ready ? "Lossless.dll 已就绪" : "未导入 Lossless.dll（点击导入）");
    }

    private static void copy(InputStream in, File to, boolean checkPe) throws IOException {
        File dir = to.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建目录 " + dir);
        File tmp = new File(to.getPath() + ".part");
        boolean moved = false;
        try {
            try (OutputStream out = new FileOutputStream(tmp)) {
                long total = 0;
                if (checkPe) {
                    int b0 = in.read(), b1 = b0 < 0 ? -1 : in.read();
                    if (b0 != 'M' || b1 != 'Z') throw new IOException("所选文件不是有效的 Windows DLL（PE 文件头无效）。");
                    out.write(b0); out.write(b1);
                    total = 2;
                }
                byte[] b = new byte[1 << 16]; int n;
                while ((n = in.read(b)) > 0) {
                    total += n;
                    if (checkPe && total > (256L << 20)) throw new IOException("所选文件过大（超过 256 MB），请确认选择的是 Lossless.dll。");
                    out.write(b, 0, n);
                }
            }
            if (!tmp.renameTo(to)) throw new IOException("无法替换文件 " + to);
            moved = true;
        } finally {
            if (!moved && tmp.exists()) tmp.delete();
        }
    }

    static boolean fromExternal;

    static File find(Context c) {
        File copy = privateCopy(c);
        if (prefs(c).getBoolean("lsfg_manual", false) && looksLikeDll(copy)) {
            fromExternal = false;
            note = "已使用手动导入的 Lossless.dll 副本";
            return copy;
        }
        File ext = c.getExternalFilesDir(null);
        String[] where = ext != null ? new String[KNOWN.length + 1] : KNOWN;
        if (ext != null) { System.arraycopy(KNOWN, 0, where, 0, KNOWN.length); where[KNOWN.length] = new File(ext, "Lossless.dll").getPath(); }
        String badSource = null;
        for (String p : where) {
            File f = new File(p);
            if (!looksLikeMz(f)) continue;
            String err = dev.peanuts.LsfgCheck.validate(f);   // PEANUTS
            if (err != null) {
                if (badSource == null) badSource = p + "：" + err;
                continue;
            }
            try {
                if (!copy.isFile() || copy.length() != f.length() || copy.lastModified() != f.lastModified()) {
                    try (InputStream in = new FileInputStream(f)) { copy(in, copy, false); }
                    copy.setLastModified(f.lastModified());
                }
                fromExternal = true;
                note = "已从 " + p + " 读取 Lossless.dll";
                return copy;
            } catch (IOException | SecurityException e) {
                note = "无法复制 " + p + " 处的 Lossless.dll：" + e.getMessage();
            }
        }
        if (looksLikeDll(copy)) { fromExternal = false; note = "已使用手动导入的 Lossless.dll 副本"; return copy; }
        fromExternal = false;
        if (badSource != null) note = "检测到异常文件（" + badSource + "）";
        else if (!Environment.isExternalStorageManager()) note = "未检测到可用的 Lossless.dll。当前未授予“所有文件访问权限”，无法自动读取 Download/、Switch2/ 等目录，请点击下方按钮手动选择";
        else if (note.isEmpty() || !note.contains("无法复制")) note = "未找到 Lossless.dll（已检查 Documents/Emulation/bios、Switch2、Download 及应用目录）";
        return null;
    }

    static String install(Context c, Uri uri) {
        File target = privateCopy(c);
        File staged = new File(target.getPath() + ".staged");
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return "无法打开 " + uri;
            copy(in, staged, true);
        } catch (IOException | SecurityException e) {
            staged.delete();
            return e.getMessage();
        }
        if (staged.length() < 1024) {
            staged.delete();
            return "所选文件过小，不是有效的 Windows DLL。";
        }
        String err = dev.peanuts.LsfgCheck.validate(staged);   // PEANUTS
        if (err != null) {
            staged.delete();
            return err;
        }
        if (!staged.renameTo(target)) {
            staged.delete();
            return "无法保存 Lossless.dll 到应用目录。";
        }
        prefs(c).edit().putBoolean("lsfg_manual", true).commit();
        fromExternal = false;
        note = "已使用手动导入的 Lossless.dll 副本";
        return null;
    }

    static void env(Context c, List<String> env) {
        File dll = find(c);
        if (dll != null) env.add("DM_LSFG_DLL=" + dll.getPath());
        env.add("DM_LSFG=" + (on(c) ? 1 : 0));
        env.add("DM_LSFG_MULT=" + multiplier(c));
        env.add("DM_LSFG_TARGET=" + target(c));
        env.add("DM_LSFG_FLOW=" + flow(c));
    }

    private static RadioGroup choice(Context c, int[] values, int current, String[] labels, java.util.function.IntConsumer pick) {
        RadioGroup g = new RadioGroup(c);
        g.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < values.length; i++) {
            RadioButton b = new RadioButton(c);
            b.setText(labels[i]);
            b.setId(1000 + i);
            g.addView(b);
            if (values[i] == current) b.setChecked(true);
        }
        g.setOnCheckedChangeListener((gr, id) -> pick.accept(values[id - 1000]));
        return g;
    }

    static TextView rows(Context c, LinearLayout box, String status, Runnable apply) {
        TextView head = new TextView(c);
        head.setText("帧生成（Lossless Scaling，需提供自有 Lossless.dll）");
        head.setPadding(0, 24, 0, 0);
        box.addView(head);
        if (!BuildConfig.NX_LSFG) { TextView t = new TextView(c); t.setText(dev.peanuts.smooth.DevView.panel(c, "当前构建未启用（构建时设置了 -PnxLsfg=false）。"));   /* PEANUTS */ box.addView(t); return null; }
        LinearLayout opts = new LinearLayout(c), fixed = new LinearLayout(c);
        opts.setOrientation(LinearLayout.VERTICAL); fixed.setOrientation(LinearLayout.VERTICAL);
        Runnable vis = () -> { opts.setVisibility(on(c) ? View.VISIBLE : View.GONE); fixed.setVisibility(target(c) == 0 ? View.VISIBLE : View.GONE); };
        CheckBox on = new CheckBox(c);
        on.setText("开启帧生成 (LSFG)");
        on.setChecked(on(c));
        on.setOnCheckedChangeListener((b, v) -> { prefs(c).edit().putBoolean("lsfg", v).commit(); vis.run(); apply.run(); });
        box.addView(on);
        TextView st = new TextView(c);
        if (status == null) st.setVisibility(View.GONE);
        else st.setText(status);
        st.setTextSize(12);
        box.addView(st);
        TextView l2 = new TextView(c); l2.setText("目标帧率"); opts.addView(l2);
        opts.addView(choice(c, TARGETS, target(c), new String[]{"固定倍率", "60", "90", "120"}, v -> { prefs(c).edit().putInt("lsfg_target", v).commit(); vis.run(); apply.run(); }));
        TextView l1 = new TextView(c); l1.setText("插帧倍率"); fixed.addView(l1);
        fixed.addView(choice(c, MULTS, multiplier(c), new String[]{"2x", "3x", "4x"}, v -> { prefs(c).edit().putInt("lsfg_mult", v).commit(); apply.run(); }));
        opts.addView(fixed);
        TextView l3 = new TextView(c); l3.setText("光流估算分辨率（越低性能开销越小）"); opts.addView(l3);
        opts.addView(choice(c, FLOWS, flow(c), new String[]{"25%", "50%", "75%", "100%"}, v -> { prefs(c).edit().putInt("lsfg_flow", v).commit(); apply.run(); }));
        TextView mode = new TextView(c);
        mode.setText(dev.peanuts.smooth.DevView.panel(c, "模式：性能模式（Eden LSFG 唯一使用的着色器集）"));   // PEANUTS
        mode.setTextSize(12);
        opts.addView(mode);
        box.addView(opts);
        vis.run();
        return st;
    }

    static void push(Context c) {
        boolean enabled = on(c);
        dev.peanuts.display.RunningDisplayMode.beforeFrameGeneration(c, enabled);
        Native.frameGenSet(enabled, multiplier(c), target(c), flow(c));
    }
}
