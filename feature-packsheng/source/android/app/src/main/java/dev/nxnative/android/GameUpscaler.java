package dev.nxnative.android;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.List;

/**
 * 超分缩放：替换游戏自带神经网络缩放器（如任天堂 NDSR）并控制画面缩放到屏幕的方式（DM_VK_NDSR / DM_VK_NDSR_SHARP）。
 * 请注意：MODES 中“ (”前的算法代号（Nearest neighbor / Bilinear / FSR 1 / Native / SGSR 1）被 GameSettings.shortName 与 test_android_recommend.py 引用。
 */
final class GameUpscaler {
    private GameUpscaler() {}

    /** 可选缩放模式，顺序与持久化索引对应（新选项只能追加在末尾） */
    static final String[] MODES = {"Nearest neighbor (最快，像素感)", "Bilinear (最快，较柔和)", "FSR 1 (锐利快速；高通驱动下部分游戏可能偏亮)", "Native (最清晰，性能开销最高)", "SGSR 1 (锐利快速，单通道)"};
    static final int[] NDSR = {3, 1, 2, 0, 4};
    static final int MODE_DEFAULT = 4;   // SGSR 1
    static final int MODE_FSR = 2;
    /** RCAS 锐度档位（数值越小锐化越强；负数关闭） */
    static final float[] SHARPS = {-1f, 1f, 0.5f, 0.25f, 0f};
    static final String[] SHARP_NAMES = {"关闭", "较柔和", "柔和", "默认", "最大"};

    static int mode(Context c) { int m = Prefs.of(c).getInt("ndsr_choice2", MODE_DEFAULT); return m >= 0 && m < MODES.length ? m : MODE_DEFAULT; }
    static void modeDefault(Context c, int m) { Prefs.of(c).edit().putInt("ndsr_choice2", m).commit(); }
    static boolean ownMode(Context c, String titleId) { return Prefs.of(c).contains(Prefs.gameKey("ndsr_choice2", titleId)); }
    static int mode(Context c, String titleId) {
        int r = Prefs.dlssGame(titleId) ? -1 : Recommend.index(Recommend.UPSCALERS, Prefs.rec(c, titleId, Recommend.UPSCALER)), d = r >= 0 ? r : mode(c);
        int m = Prefs.of(c).getInt(Prefs.gameKey("ndsr_choice2", titleId), d);
        return m >= 0 && m < MODES.length ? m : d;
    }
    static void mode(Context c, String titleId, Integer m) {
        if (m == null) Prefs.of(c).edit().remove(Prefs.gameKey("ndsr_choice2", titleId)).commit(); else Prefs.of(c).edit().putInt(Prefs.gameKey("ndsr_choice2", titleId), m).commit();
        push(c, titleId);
    }
    static float sharp(Context c) { return Prefs.of(c).getFloat("ndsr_sharp", 0.25f); }
    static void sharpDefault(Context c, float s) { Prefs.of(c).edit().putFloat("ndsr_sharp", s).commit(); }
    static boolean ownSharp(Context c, String titleId) { return Prefs.of(c).contains(Prefs.gameKey("ndsr_sharp", titleId)); }
    static float sharp(Context c, String titleId) { return Prefs.of(c).getFloat(Prefs.gameKey("ndsr_sharp", titleId), sharp(c)); }
    static void sharp(Context c, String titleId, Float s) {
        if (s == null) Prefs.of(c).edit().remove(Prefs.gameKey("ndsr_sharp", titleId)).commit(); else Prefs.of(c).edit().putFloat(Prefs.gameKey("ndsr_sharp", titleId), s).commit();
        push(c, titleId);
    }
    static String sharpName(float s) { for (int i = 0; i < SHARPS.length; i++) if (SHARPS[i] == s) return SHARP_NAMES[i]; return SHARP_NAMES[0]; }
    static String sharpName(Context c, String titleId) { return sharpName(sharp(c, titleId)); }
    static int sharpIndex(float s) { for (int i = 0; i < SHARPS.length; i++) if (SHARPS[i] == s) return i; return 0; }

    static boolean ownClarity(Context c, String titleId) { return Prefs.of(c).contains(Prefs.gameKey("gsr2_clarity", titleId)); }
    static int clarity(Context c, String titleId) { return DlssTune.clamp(Prefs.of(c).getInt(Prefs.gameKey("gsr2_clarity", titleId), DlssTune.CLARITY_DEFAULT), DlssTune.CLARITY_NAMES.length, DlssTune.CLARITY_DEFAULT); }
    static void clarity(Context c, String titleId, Integer v) {
        if (v == null) Prefs.of(c).edit().remove(Prefs.gameKey("gsr2_clarity", titleId)).commit(); else Prefs.of(c).edit().putInt(Prefs.gameKey("gsr2_clarity", titleId), v).commit();
        push(c, titleId);
    }
    static boolean ownDlssSharp(Context c, String titleId) { return Prefs.of(c).contains(Prefs.gameKey("dlss_sharp", titleId)); }
    static int dlssSharp(Context c, String titleId) { return DlssTune.clamp(Prefs.of(c).getInt(Prefs.gameKey("dlss_sharp", titleId), DlssTune.SHARP_DEFAULT), DlssTune.SHARPS.length, DlssTune.SHARP_DEFAULT); }
    static void dlssSharp(Context c, String titleId, Integer v) {
        if (v == null) Prefs.of(c).edit().remove(Prefs.gameKey("dlss_sharp", titleId)).commit(); else Prefs.of(c).edit().putInt(Prefs.gameKey("dlss_sharp", titleId), v).commit();
        push(c, titleId);
    }

    static boolean ownDlssMode(Context c, String titleId) { return Prefs.of(c).contains(Prefs.gameKey("dlss_mode", titleId)); }
    static int dlssMode(Context c, String titleId) {
        int r = Recommend.index(Recommend.DLSS_MODES, Prefs.rec(c, titleId, Recommend.UPSCALER)), d = r >= 0 ? r : DlssTune.MODE_DEFAULT;
        return DlssTune.clamp(Prefs.of(c).getInt(Prefs.gameKey("dlss_mode", titleId), d), DlssTune.MODE_NAMES.length, d);
    }
    static void dlssMode(Context c, String titleId, Integer v) {
        if (v == null) Prefs.of(c).edit().remove(Prefs.gameKey("dlss_mode", titleId)).commit(); else Prefs.of(c).edit().putInt(Prefs.gameKey("dlss_mode", titleId), v).commit();
        push(c, titleId);
    }

    static List<String> lines(Context c, String titleId) {
        int m = mode(c, titleId); float s = sharp(c, titleId);
        if (Prefs.dlssGame(titleId)) return DlssTune.lines(dlssMode(c, titleId), clarity(c, titleId), dlssSharp(c, titleId), m, s);
        return java.util.Arrays.asList("DM_VK_NDSR=" + NDSR[m], "DM_VK_NDSR_SHARP=" + s, "DM_VK_FSR=" + (m == MODE_FSR ? 1 : 0), "DM_VK_FSR_SHARP=" + s,
                                       "DM_VK_PRESENT_NEAREST=" + (NDSR[m] == 3 ? 1 : 0), "DM_VK_PRESENT_SGSR=" + (NDSR[m] == 4 ? 1 : 0));
    }
    static void env(Context c, String titleId, List<String> env) { env.addAll(lines(c, titleId)); }

    private static void push(Context c, String titleId) {
        File ext = c.getExternalFilesDir(null);
        if (ext == null) return;
        try (FileWriter w = new FileWriter(new File(ext, "ctl.txt"), true)) {
            StringBuilder b = new StringBuilder(); for (String l : lines(c, titleId)) b.append("env ").append(l).append('\n');
            w.write(b.toString());
        } catch (IOException e) { Native.note("[RED] game upscaler: the setting could not be sent to the game (" + e.getMessage() + "); it applies at the next start"); }
    }

    static boolean shown(Context c, String titleId) {
        int st = Native.ndsrStatus();
        String k = Prefs.gameKey("ndsr_seen", titleId);
        if (st > 0 && !Prefs.of(c).getBoolean(k, false)) Prefs.of(c).edit().putBoolean(k, true).apply();
        return st != 0 || Prefs.of(c).getBoolean(k, false);
    }

    /** 游戏内面板的超分缩放行 */
    static void rows(Context c, String titleId, LinearLayout box) {
        if (Prefs.dlssGame(titleId)) { dlssRows(c, titleId, box); return; }
        TextView head = new TextView(c);
        head.setText("超分缩放");
        head.setPadding(0, 24, 0, 0);
        box.addView(head);
        RadioGroup g = new RadioGroup(c);
        for (int i = 0; i < MODES.length; i++) { RadioButton b = new RadioButton(c); b.setText(MODES[i]); b.setId(3100 + i); g.addView(b); if (i == mode(c, titleId)) b.setChecked(true); }
        box.addView(g);
        TextView l = new TextView(c); l.setText("FSR 锐度"); box.addView(l);
        RadioGroup s = new RadioGroup(c);
        s.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < SHARPS.length; i++) { RadioButton b = new RadioButton(c); b.setText(SHARP_NAMES[i]); b.setId(3200 + i); s.addView(b); if (SHARPS[i] == sharp(c, titleId)) b.setChecked(true); }
        s.setOnCheckedChangeListener((gr, id) -> sharp(c, titleId, SHARPS[id - 3200]));
        box.addView(s);
        Runnable shown = () -> { int v = mode(c, titleId) == MODE_FSR ? android.view.View.VISIBLE : android.view.View.GONE; l.setVisibility(v); s.setVisibility(v); };
        shown.run();
        g.setOnCheckedChangeListener((gr, id) -> { mode(c, titleId, id - 3100); shown.run(); });
    }

    /** DLSS 替身游戏（如风花雪月等）在游戏内面板的选项 */
    private static void dlssRows(Context c, String titleId, LinearLayout box) {
        TextView head = new TextView(c);
        head.setText("超分缩放");
        head.setPadding(0, 24, 0, 0);
        box.addView(head);
        RadioGroup g = new RadioGroup(c);
        for (int i = 0; i < DlssTune.MODE_NAMES.length; i++) { RadioButton b = new RadioButton(c); b.setText(DlssTune.MODE_NAMES[i]); b.setId(3300 + i); g.addView(b); if (i == dlssMode(c, titleId)) b.setChecked(true); }
        box.addView(g);
        TextView clHead = new TextView(c); box.addView(clHead);
        android.view.View cl = StepSlider.view(c, "动态清晰度", DlssTune.clarityNames(), clarity(c, titleId), GameSettings.CLARITY_LEFT, GameSettings.CLARITY_RIGHT,
                                               clHead::setText, i -> clarity(c, titleId, i));
        box.addView(cl);
        TextView shHead = new TextView(c); box.addView(shHead);
        android.view.View sh = StepSlider.view(c, DlssTune.sharpTitle(dlssMode(c, titleId)), DlssTune.sharpNames(), dlssSharp(c, titleId), "较柔", "较锐",
                                               t -> shHead.setText(DlssTune.sharpTitle(dlssMode(c, titleId)) + t.substring(t.indexOf(':'))), i -> dlssSharp(c, titleId, i));
        box.addView(sh);
        Runnable shown = () -> {
            int m = dlssMode(c, titleId), vc = DlssTune.showsClarity(m) ? android.view.View.VISIBLE : android.view.View.GONE, vs = DlssTune.showsSharp(m) ? android.view.View.VISIBLE : android.view.View.GONE;
            clHead.setVisibility(vc); cl.setVisibility(vc); shHead.setVisibility(vs); sh.setVisibility(vs);
            shHead.setText(StepSlider.title(DlssTune.sharpTitle(m), DlssTune.sharpNames(), dlssSharp(c, titleId)));
        };
        shown.run();
        g.setOnCheckedChangeListener((gr, id) -> { dlssMode(c, titleId, id - 3300); shown.run(); });
    }
}
