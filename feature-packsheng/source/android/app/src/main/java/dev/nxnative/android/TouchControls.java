package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The on-screen controls over the game's SurfaceView: a virtual Pro Controller drawn by the launcher and driven by the host. The view lays the controls out in dp around
 * the letterboxed 16:9 picture, hands the layout to the host (nxhost_touch_controls_set) and passes every touch on (nxhost_input_touch); the host decides what each touch
 * drives, a control (its buttons and sticks go to the game as the handheld controller, dm_input_set) or the game's touchscreen, so a touch on a control never reaches the
 * touchscreen. The view reads back what each control holds to draw it and to give a haptic tick on each press.
 * Virtual layout & appearance preferences follow a global default + per-game override model: unmodified games inherit the global default, while editing or tweaking
 * inside a game saves an override scoped to that game's title ID (with one-tap revert to global or promote to global default).
 */
final class TouchControls extends View {
    // DM_BTN_* (dm/host/dm_input.h, nn::hid::NpadButton order)
    private static final long A = 1, B = 1 << 1, X = 1 << 2, Y = 1 << 3, LS = 1 << 4, RS = 1 << 5, L = 1 << 6, R = 1 << 7, ZL = 1 << 8, ZR = 1 << 9,
            PLUS = 1 << 10, MINUS = 1 << 11, LEFT = 1 << 12, UP = 1 << 13, RIGHT = 1 << 14, DOWN = 1 << 15;
    private static final int BUTTON = 0, STICK = 1, DPAD = 2, MAX = 32;   // input_map.h NXT_*, NXT_MAX
    private static final int MAX_CUSTOM_COMBOS = TouchCombo.MAX;
    private static final int SHAPE_ROUND = 0, SHAPE_SHOULDER = 1;
    static final String SPARKING_ZERO_ID = "010035F022078000";   // DRAGON BALL: Sparking! ZERO

    private final boolean input;   // the host takes touches (nxhost_input_touch)
    private String titleId;        // normalized current game title ID, or null when editing global defaults directly
    private SharedPreferences prefs() { return prefs(getContext()); }
    private static SharedPreferences prefs(Context c) { return Prefs.open(c, "touch_controls"); }   // read again when the other process wrote it (Prefs.open)
    private boolean available;     // the host takes a layout (nxhost_touch_controls_set): the controls can be drawn
    private boolean shown = true, gamepad;
    private boolean button = true;   // the show / hide button is there (toggleButton): without it the controls are never hidden by it
    private int mode = MODE_AUTO;   // the "On-screen controls" setting (setMode)
    private float opacity, scale;
    private boolean haptics;
    private boolean floating;   // PEANUTS: 浮动摇杆 / FPS 视角: left half = the left stick where the finger lands, right half = the look (default off)
    private float lookSens = 3f;   // PEANUTS: 右半屏视角灵敏度 (50..10000 %, default 300, per game with a global default; loadAppearance reads it)
    private boolean gesOn;   // PEANUTS: 按住肩键滑动触发 master switch (default off; the row sits under the look sensitivity)
    private long[] ges = new long[16];   // PEANUTS: per shoulder ZL/ZR/L/R: up, down, left, right (TouchCombo's button bits; 0 = none)
    private static final long[] GES_NONE = new long[16];

    // The layout in pixels, as the host has it
    private int n;
    private final int[] kind = new int[MAX], stick = new int[MAX], shape = new int[MAX], group = new int[MAX];
    private final long[] buttons = new long[MAX];
    private final float[] cx = new float[MAX], cy = new float[MAX], r = new float[MAX];
    private final String[] label = new String[MAX], controlId = new String[MAX];
    private final float[] controlDx = new float[MAX], controlDy = new float[MAX], controlScale = new float[MAX], controlOpacity = new float[MAX];
    private final boolean[] controlVisible = new boolean[MAX];
    private float tx, ty, tr;      // the show / hide button
    private float picX, picY, picW = 1, picH = 1;   // the game's picture in the view, normalized

    // Groups 0..5 are standard Pro Controller groups; 6..9 are Sparking! ZERO skills; 10..17 are stable slots for user-defined combinations
    private static final int STANDARD_GROUPS = 6, SKILL_GROUPS = 4, GROUPS = STANDARD_GROUPS + SKILL_GROUPS + MAX_CUSTOM_COMBOS;
    private static final String[] GROUP_NAME = {
            "左摇杆", "十字键", "A B X Y", "右摇杆", "ZL L −", "ZR R +",
            "技能2", "必杀1", "必杀2", "终极技",
            "组合键1", "组合键2", "组合键3", "组合键4", "组合键5", "组合键6", "组合键7", "组合键8"
    };
    private String prof;
    private final float[] gdx = new float[GROUPS], gdy = new float[GROUPS], gsc = new float[GROUPS];
    private float placeX = 0.5f, placeY = 0.5f;
    private boolean stretch;   // the replay stretches the picture over the whole view (DM_VK_STRETCH)
    private int pictureSize = PictureFit.SIZE_MAX;   // the picture's share of its fitted or stretched size (DM_VK_PICTURE_SIZE), %
    /** Stretch to screen and the picture size (GameActivity: from the game's environment at start, and the in-game panel's Picture rows while it runs, which send the
     *  host the same values): touches map to the rectangle the present draws (PictureFit.rect) */
    private float aspect = 16f / 9f;   // the picture's shape when fitted (DM_VK_PICTURE_ASPECT: 4:3 with Game settings › Aspect ratio 4:3)
    void setAspect(float a) { if (a > 0 && a != aspect) { aspect = a; layout(getWidth(), getHeight()); invalidate(); } }
    void setPicture(boolean on, int sizePct) {
        int sz = PictureFit.size(sizePct);
        if (stretch == on && pictureSize == sz) return;
        stretch = on; pictureSize = sz;
        layout(getWidth(), getHeight()); invalidate();
    }
    private final RectF[] gbox = new RectF[GROUPS];
    // The layout editor: group mode preserves the Pro Controller clusters; single-button mode moves and scales one chosen touch control
    private boolean editing, singleButtonMode;
    private int dragG = -1, dragControl = -1, selectedControl = -1, dragId = -1, pinchId = -1;   // dragG: 0..GROUPS-1, or GROUPS for the picture
    private String selectedControlId, editingProfile;
    private float lastX, lastY, pinchD0, pinchS0;
    private final RectF[] tool = new RectF[6];   // Top, Centre, Bottom, Reset, Single button, Done
    private static final String[] TOOL = {"顶部", "居中", "底部", "重置", "单键", "完成"};

    private final long[] pressed = new long[MAX], prev = new long[MAX];
    private final float[] sticks = new float[8];   // lx, ly, rx, ry + the floating base x, y, active (PEANUTS)
    private int toggleId = -1;
    private boolean toggleLong;
    private final Runnable longPress = () -> { toggleLong = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); settings(); };

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    TouchControls(Context c, boolean input) {
        super(c);
        this.input = input;
        Arrays.fill(gsc, 1f);
        Arrays.fill(controlScale, 1f);
        Arrays.fill(controlOpacity, 1f);
        Arrays.fill(controlVisible, true);
        loadAppearance();
        shown = prefs().getBoolean("shown", true);
        line.setStyle(Paint.Style.STROKE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setHapticFeedbackEnabled(true);
    }

    /** Binds this overlay to a specific game title ID so overrides load from and save to that game instead of overwriting global defaults. */
    void setGame(String id) {
        String normId = norm(id);
        if (Objects.equals(this.titleId, normId)) return;
        this.titleId = normId;
        loadAppearance();
        if (prof != null) { loadLayout(); relayout(); }
        if (onSwitch != null) tell();
        apply();
    }

    // ---- Scope & shared preference helpers (global default + per-game override) ----
    private static String norm(String id) {
        if (id == null) return null;
        String t = id.trim();
        return t.isEmpty() || "null".equalsIgnoreCase(t) ? null : t.toUpperCase(Locale.ROOT);
    }
    private static String gkey(String id, String key) { return "game." + id + "." + key; }

    private static String readString(SharedPreferences sp, String id, String key, String def) {
        return id != null && sp.contains(gkey(id, key)) ? sp.getString(gkey(id, key), def) : sp.getString(key, def);
    }
    private static float readFloat(SharedPreferences sp, String id, String key, float def) {
        return id != null && sp.contains(gkey(id, key)) ? sp.getFloat(gkey(id, key), def) : sp.getFloat(key, def);
    }
    private static boolean readBool(SharedPreferences sp, String id, String key, boolean def) {
        return id != null && sp.contains(gkey(id, key)) ? sp.getBoolean(gkey(id, key), def) : sp.getBoolean(key, def);
    }
    private static int readInt(SharedPreferences sp, String id, String key, int def) {
        return id != null && sp.contains(gkey(id, key)) ? sp.getInt(gkey(id, key), def) : sp.getInt(key, def);
    }

    private static void pruneCustom(SharedPreferences sp, String id) {
        if (id == null) return;
        String pfx = "game." + id + ".";
        boolean any = false;
        for (String k : sp.getAll().keySet()) if (k.startsWith(pfx)) { any = true; break; }
        if (any) sp.edit().putBoolean("custom@" + id, true).commit();
        else sp.edit().remove("custom@" + id).commit();
    }

    static boolean isCustom(Context c, String titleId) {
        String id = norm(titleId);
        if (id == null) return false;
        SharedPreferences sp = prefs(c);
        if (sp.getBoolean("custom@" + id, false)) return true;
        String pfx = "game." + id + ".";
        for (String k : sp.getAll().keySet()) if (k.startsWith(pfx)) return true;
        return false;
    }

    /** Clears a game's per-game virtual control overrides (mode, button, opacity, scale, haptics, layout), reverting it to the global default. */
    static void revertToGlobal(Context c, String titleId) {
        String id = norm(titleId);
        if (id == null) return;
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        e.remove("custom@" + id);
        String pfx = "game." + id + ".";
        for (String k : new ArrayList<>(sp.getAll().keySet())) if (k.startsWith(pfx)) e.remove(k);
        e.commit();
    }

    /** Full per-game reset (GameSettings "恢复默认"): clears all virtual control overrides and resets game-specific skill shortcut toggles back to factory default. */
    static void resetGame(Context c, String titleId) {
        String id = norm(titleId);
        if (id == null) return;
        revertToGlobal(c, id);
        prefs(c).edit().remove("extra_skills@" + id).commit();
    }

    /** Resets only global layout & appearance defaults (group and single-control overrides, picture placement, opacity, scale, haptics, look sensitivity, shown), keeping per-game overrides intact. */
    static void resetGlobalLayout(Context c) {
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        for (String k : new ArrayList<>(sp.getAll().keySet())) {
            if (k.startsWith("group") || k.startsWith("picture@") || k.startsWith("control.") || k.equals("opacity") || k.equals("scale") || k.equals("haptics") || k.equals("look_sens") || k.equals("shown"))
                e.remove(k);
        }
        e.commit();
    }

    static boolean hasExtraSkills(String titleId) { return SPARKING_ZERO_ID.equalsIgnoreCase(norm(titleId)); }
    static boolean extraSkills(Context c, String titleId) {
        String id = norm(titleId);
        return hasExtraSkills(id) && prefs(c).getBoolean("extra_skills@" + id, true);   // enabled by default for Sparking! ZERO
    }
    static void extraSkills(Context c, String titleId, boolean on) {
        String id = norm(titleId);
        if (!hasExtraSkills(id)) return;
        prefs(c).edit().putBoolean("extra_skills@" + id, on).commit();
    }

    private static List<TouchCombo.Combo> combos(Context c, String titleId) {
        return TouchCombo.parse(readString(prefs(c), norm(titleId), "combos", "v1"));
    }

    static String comboSummary(Context c, String titleId) {
        List<TouchCombo.Combo> list = combos(c, titleId);
        return list.isEmpty() ? "无自定义组合键" : list.size() + " 个自定义组合键";
    }

    private static void saveCombos(Context c, String titleId, List<TouchCombo.Combo> list) {
        String id = norm(titleId), value = TouchCombo.encode(list);
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        if (id == null) e.putString("combos", value);
        else e.putString(gkey(id, "combos"), value).putBoolean("custom@" + id, true);
        e.commit();
    }

    private static void inheritCombos(Context c, String titleId) {
        String id = norm(titleId);
        if (id == null) return;
        SharedPreferences sp = prefs(c);
        sp.edit().remove(gkey(id, "combos")).commit();
        pruneCustom(sp, id);
    }

    // PEANUTS: 按住肩键滑动触发: "v1;hex,..." - sixteen masks (per shoulder ZL/ZR/L/R: up, down, left, right); 0.1.23's eight up/down values migrate in place, a damaged value reads as all off
    private static long[] parseGestures(String v) {
        long[] k = new long[16];
        try {
            String[] parts = v == null ? new String[0] : v.split(";", -1);
            if (parts.length != 2 || !"v1".equals(parts[0])) return k;
            String[] f = parts[1].split(",", -1);
            if (f.length == 16) {
                for (int i = 0; i < 16; i++) k[i] = Long.parseLong(f[i], 16) & 0xffffL;
            } else if (f.length == 8) {
                for (int i = 0; i < 8; i++) k[(i / 2) * 4 + i % 2] = Long.parseLong(f[i], 16) & 0xffffL;   // the up/down-only rows
            } else return k;
        } catch (RuntimeException e) {
            return new long[16];
        }
        return k;
    }

    private static String encodeGestures(long[] k) {
        StringBuilder s = new StringBuilder("v1;");
        for (int i = 0; i < 16; i++) {
            if (i > 0) s.append(',');
            s.append(Long.toHexString(k == null ? 0 : k[i] & 0xffffL));
        }
        return s.toString();
    }

    private static long[] gestures(Context c, String titleId) {
        return parseGestures(readString(prefs(c), norm(titleId), "gestures", ""));
    }

    private static void saveGestures(Context c, String titleId, long[] k) {
        String id = norm(titleId);
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        if (id == null) e.putString("gestures", encodeGestures(k));
        else e.putString(gkey(id, "gestures"), encodeGestures(k)).putBoolean("custom@" + id, true);
        e.commit();
    }

    /** PEANUTS: what the shoulder swipes trigger, for the row's button: ZL↑A、L←B, or 未配置 */
    private String gesSummary() {
        String[] srcs = {"ZL", "ZR", "L", "R"};
        String[] dirs = {"↑", "↓", "←", "→"};
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            for (int d = 0; d < 4; d++) {
                if (ges[i * 4 + d] != 0) s.append(srcs[i]).append(dirs[d]).append(buttonName(ges[i * 4 + d])).append('、');
            }
        }
        return s.length() == 0 ? "未配置" : s.substring(0, s.length() - 1);
    }

    private static String buttonName(long mask) {
        int i = mask > 0 && (mask & (mask - 1)) == 0 ? Long.numberOfTrailingZeros(mask) : -1;
        return i >= 0 && i < TouchCombo.BUTTONS.length ? TouchCombo.BUTTONS[i] : "?";
    }

    private static final class ControlOption {
        final String id, name;
        ControlOption(String id, String name) { this.id = id; this.name = name; }
    }

    private static void option(List<ControlOption> out, int kind, long buttons, int stick, int group, String name) {
        out.add(new ControlOption(controlKey(kind, buttons, stick, group), name));
    }

    private static List<ControlOption> controlCatalog(Context c, String titleId) {
        List<ControlOption> out = new ArrayList<>();
        option(out, STICK, 0, 0, 0, "左摇杆");
        option(out, DPAD, UP | DOWN | LEFT | RIGHT, 0, 1, "十字键");
        option(out, BUTTON, LS, 0, 0, "L3");
        option(out, BUTTON, A, 0, 2, "A"); option(out, BUTTON, B, 0, 2, "B");
        option(out, BUTTON, X, 0, 2, "X"); option(out, BUTTON, Y, 0, 2, "Y");
        option(out, STICK, 0, 1, 3, "右摇杆"); option(out, BUTTON, RS, 0, 3, "R3");
        option(out, BUTTON, ZL, 0, 4, "ZL"); option(out, BUTTON, L, 0, 4, "L");
        option(out, BUTTON, MINUS, 0, 4, "−"); option(out, BUTTON, ZR, 0, 5, "ZR");
        option(out, BUTTON, R, 0, 5, "R"); option(out, BUTTON, PLUS, 0, 5, "+");
        if (extraSkills(c, titleId)) {
            option(out, BUTTON, UP | B, 0, 6, "技能2"); option(out, BUTTON, ZL | X, 0, 7, "必杀1");
            option(out, BUTTON, ZL | UP | X, 0, 8, "必杀2"); option(out, BUTTON, ZL | DOWN | X, 0, 9, "终极技");
        }
        for (TouchCombo.Combo combo : combos(c, titleId)) out.add(new ControlOption("combo." + combo.slot, combo.name + "（" + TouchCombo.buttonNames(combo.buttons) + "）"));
        return out;
    }

    private static String controlLabel(Context c, String titleId, String id) {
        for (ControlOption o : controlCatalog(c, titleId)) if (o.id.equals(id)) return o.name;
        return id == null ? "按键" : id;
    }

    private static final class ControlConfig {
        float opacity = 1f, size = 1f, dx, dy;
        boolean visible = true;
    }

    private static float parseFloat(String[] values, int i, float fallback) {
        try { return Float.parseFloat(values[i]); } catch (RuntimeException e) { return fallback; }
    }

    private static ControlConfig readControlConfig(Context c, String titleId, String id, String profile) {
        ControlConfig v = new ControlConfig();
        SharedPreferences sp = prefs(c);
        String[] common = readString(sp, norm(titleId), "control." + id, "1 1 1").trim().split("\\s+");
        v.opacity = clamp(parseFloat(common, 0, 1), 0.1f, 1f);
        try { v.visible = Integer.parseInt(common[1]) != 0; } catch (RuntimeException ignored) { v.visible = true; }
        v.size = clamp(parseFloat(common, 2, 1), 0.5f, 2f);
        if (profile != null) {
            String[] pos = readString(sp, norm(titleId), "control." + id + "@" + profile, "0 0").trim().split("\\s+");
            v.dx = clamp(parseFloat(pos, 0, 0), -1000, 1000); v.dy = clamp(parseFloat(pos, 1, 0), -1000, 1000);
        }
        return v;
    }

    private static void saveControlConfig(Context c, String titleId, String id, String profile, ControlConfig v) {
        String game = norm(titleId), common = v.opacity + " " + (v.visible ? 1 : 0) + " " + v.size;
        SharedPreferences sp = prefs(c); SharedPreferences.Editor e = sp.edit();
        if (game == null) e.putString("control." + id, common);
        else e.putString(gkey(game, "control." + id), common).putBoolean("custom@" + game, true);
        if (profile != null) {
            String pos = v.dx + " " + v.dy;
            if (game == null) e.putString("control." + id + "@" + profile, pos);
            else e.putString(gkey(game, "control." + id + "@" + profile), pos).putBoolean("custom@" + game, true);
        }
        e.commit();
    }

    private static void clearControlPreference(Context c, String titleId, String id) {
        String game = norm(titleId), common = game == null ? "control." + id : gkey(game, "control." + id);
        String profilePrefix = (game == null ? "" : "game." + game + ".") + "control." + id + "@";
        SharedPreferences sp = prefs(c); SharedPreferences.Editor e = sp.edit().remove(common);
        for (String key : new ArrayList<>(sp.getAll().keySet())) if (key.startsWith(profilePrefix)) e.remove(key);
        e.commit();
        if (game != null) pruneCustom(sp, game);
    }

    static void controlSettingsDialog(Activity a, String titleId, TouchControls view, Runnable done) {
        List<ControlOption> options = controlCatalog(a, titleId);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, "每个虚拟按键可独立设置显示、透明度和大小；点“编辑位置”进入屏幕编辑器。未覆盖的按键沿用默认。"));
        AlertDialog[] dialog = new AlertDialog[1];
        for (ControlOption option : options) {
            ControlConfig config = readControlConfig(a, titleId, option.id, view == null ? null : view.prof);
            Button b = new Button(a);
            b.setText(option.name + (config.visible ? "" : "（隐藏）"));
            b.setOnClickListener(v -> { dialog[0].dismiss(); controlSettingsDialog(a, titleId, view, option, done); });
            box.addView(b);
        }
        AlertDialog.Builder builder = Ui.sheet(a, "逐键设置", box).setPositiveButton("完成", null);
        if (titleId != null) builder.setNeutralButton("恢复本游戏逐键设置", (d, w) -> {
            SharedPreferences sp = prefs(a); SharedPreferences.Editor e = sp.edit();
            String pfx = "game." + norm(titleId) + ".control.";
            for (String key : new ArrayList<>(sp.getAll().keySet())) if (key.startsWith(pfx)) e.remove(key);
            e.commit(); pruneCustom(sp, norm(titleId));
            if (view != null) view.relayout(); if (done != null) done.run();
        });
        dialog[0] = builder.create(); dialog[0].show();
    }

    private static void controlSettingsDialog(Activity a, String titleId, TouchControls view, ControlOption option, Runnable done) {
        ControlConfig config = readControlConfig(a, titleId, option.id, view == null ? null : view.prof);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, titleId == null ? "修改全局默认。对单个游戏的调整会覆盖这里的默认值。" : "修改仅保存到当前游戏；其他游戏及全局默认不受影响。"));
        CheckBox visible = new CheckBox(a); visible.setText("显示此按键"); visible.setChecked(config.visible); box.addView(visible);
        TextView opacityLabel = Ui.text(a, "透明度 " + Math.round(config.opacity * 100) + "%", 14, dev.nxnative.android.R.color.bn_text, 600);
        SeekBar opacity = new SeekBar(a); opacity.setMax(90); opacity.setProgress(Math.round(config.opacity * 100) - 10); box.addView(opacityLabel); box.addView(opacity);
        TextView sizeLabel = Ui.text(a, "大小 " + Math.round(config.size * 100) + "%", 14, dev.nxnative.android.R.color.bn_text, 600);
        SeekBar size = new SeekBar(a); size.setMax(150); size.setProgress(Math.round(config.size * 100) - 50); box.addView(sizeLabel); box.addView(size);
        opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) { opacityLabel.setText("透明度 " + (value + 10) + "%"); }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) { sizeLabel.setText("大小 " + (value + 50) + "%"); }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        Button editPosition = view == null ? null : new Button(a);
        if (editPosition != null) { editPosition.setText("编辑位置…"); box.addView(editPosition); }
        else box.addView(Ui.small(a, "位置可在游戏内的“编辑按键布局”中打开“单键”模式后拖动。"));
        AlertDialog.Builder builder = Ui.sheet(a, option.name, box)
                .setPositiveButton("保存", (d, w) -> {
                    config.visible = visible.isChecked(); config.opacity = (opacity.getProgress() + 10) / 100f; config.size = (size.getProgress() + 50) / 100f;
                    if (view != null) for (int i = 0; i < view.n; i++) if (option.id.equals(view.controlId[i])) { config.dx = view.controlDx[i]; config.dy = view.controlDy[i]; break; }
                    saveControlConfig(a, titleId, option.id, view == null ? null : view.prof, config);
                    if (view != null) view.relayout(); if (done != null) done.run();
                })
                .setNeutralButton("单键恢复默认", (d, w) -> {
                    clearControlPreference(a, titleId, option.id);
                    if (view != null) view.relayout(); if (done != null) done.run();
                })
                .setNegativeButton("取消", null);
        AlertDialog dialog = builder.create();
        if (editPosition != null) editPosition.setOnClickListener(v -> { dialog.dismiss(); view.editButtonPosition(option.id); });
        dialog.show();
    }

    static void editCombos(Activity a, String titleId, TouchControls view, Runnable done) {
        List<TouchCombo.Combo> list = combos(a, titleId);
        int[] free = {TouchCombo.firstFreeSlot(list)};
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, "选择多个 Switch 按键组成同时触发的组合。按住组合键时所有按键一起按下，松开时一起释放；不支持顺序连招。最多 8 组。"));
        AlertDialog[] owner = new AlertDialog[1];
        for (TouchCombo.Combo combo : list) {
            Button b = new Button(a); b.setText(combo.name + "   " + TouchCombo.buttonNames(combo.buttons));
            b.setOnClickListener(v -> { owner[0].dismiss(); editComboDialog(a, titleId, combo, view, done); });
            box.addView(b);
        }
        Button add = new Button(a); add.setText(free[0] < 0 ? "组合键已达上限（8）" : "添加组合键…"); add.setEnabled(free[0] >= 0);
        add.setOnClickListener(v -> { owner[0].dismiss(); editComboDialog(a, titleId, new TouchCombo.Combo(free[0], 0, ""), view, done); });
        box.addView(add);
        if (titleId != null) {
            Button inherit = new Button(a); inherit.setText("恢复沿用全局组合键"); inherit.setEnabled(prefs(a).contains(gkey(norm(titleId), "combos")));
            inherit.setOnClickListener(v -> {
                inheritCombos(a, titleId); if (view != null) view.relayout(); if (done != null) done.run();
                owner[0].dismiss(); editCombos(a, titleId, view, done);
            });
            box.addView(inherit);
        }
        owner[0] = Ui.sheet(a, "自定义组合键", box).setPositiveButton("完成", null).create();
        owner[0].show();
    }

    private static void editComboDialog(Activity a, String titleId, TouchCombo.Combo current, TouchControls view, Runnable done) {
        boolean isNew = current.buttons == 0;
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        EditText name = new EditText(a); name.setSingleLine(true); name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setHint("组合键名称（最多 6 个字）"); name.setText(isNew ? "" : current.name); box.addView(name);
        CheckBox[] checks = new CheckBox[TouchCombo.BUTTONS.length];
        for (int i = 0; i < checks.length; i++) {
            checks[i] = new CheckBox(a); checks[i].setText(TouchCombo.BUTTONS[i]);
            checks[i].setChecked((current.buttons & (1L << i)) != 0); box.addView(checks[i]);
        }
        AlertDialog.Builder builder = Ui.sheet(a, isNew ? "添加同时触发组合键" : "编辑组合键", box)
                .setPositiveButton("保存", null).setNegativeButton("取消", null);
        if (!isNew) builder.setNeutralButton("删除", (d, w) -> {
            List<TouchCombo.Combo> all = new ArrayList<>(combos(a, titleId));
            all.removeIf(c -> c.slot == current.slot); saveCombos(a, titleId, all);
            clearControlPreference(a, titleId, "combo." + current.slot);
            if (view != null) view.relayout(); if (done != null) done.run(); editCombos(a, titleId, view, done);
        });
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            boolean[] selected = new boolean[checks.length]; for (int i = 0; i < checks.length; i++) selected[i] = checks[i].isChecked();
            long mask = TouchCombo.mask(selected);
            if (!TouchCombo.validMask(mask)) { Toast.makeText(a, "至少选择两个按键，才能组成同时触发组合", Toast.LENGTH_SHORT).show(); return; }
            String label = name.getText().toString();
            List<TouchCombo.Combo> all = new ArrayList<>(combos(a, titleId));
            TouchCombo.Combo previous = null;
            for (TouchCombo.Combo c : all) if (c.slot == current.slot) previous = c;
            if (previous != null && previous.buttons != mask) clearControlPreference(a, titleId, "combo." + current.slot);
            all.removeIf(c -> c.slot == current.slot);
            all.add(new TouchCombo.Combo(current.slot, mask, label)); saveCombos(a, titleId, all);
            if (view != null) view.relayout(); if (done != null) done.run();
            dialog.dismiss(); editCombos(a, titleId, view, done);
        }));
        dialog.show();
    }

    /** PEANUTS: 按住肩键滑动触发: for ZL/ZR/L/R, which key each direction's swipe presses (or nothing) */
    static void editGestures(Activity a, String titleId, TouchControls view, Runnable done) {
        long[] cur = view != null ? view.ges : gestures(a, titleId);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, "按住肩键不放，同一根手指向上/下/左/右滑（滑出按钮也有效）触发所选按键；滑回中间或抬手即松开触发键，肩键全程保持按住。四个方向都「不触发」等于关闭该键的滑动。"));
        String[] srcs = {"ZL", "ZR", "L", "R"};
        String[] dirs = {"↑", "↓", "←", "→"};
        String[] items = new String[TouchCombo.BUTTONS.length + 1];
        items[0] = "不触发";
        System.arraycopy(TouchCombo.BUTTONS, 0, items, 1, TouchCombo.BUTTONS.length);
        Spinner[][] sp = new Spinner[4][4];
        ArrayAdapter<String> ad = new ArrayAdapter<>(a, android.R.layout.simple_spinner_dropdown_item, items);
        for (int i = 0; i < 4; i++) {
            LinearLayout row = new LinearLayout(a); row.setOrientation(LinearLayout.HORIZONTAL);
            TextView lab = new TextView(a); lab.setText(srcs[i]);
            row.addView(lab);
            for (int d = 0; d < 4; d++) {
                TextView dl = new TextView(a); dl.setText(dirs[d]);
                sp[i][d] = new Spinner(a); sp[i][d].setAdapter(ad); sp[i][d].setSelection(maskIndex(cur[i * 4 + d]));
                sp[i][d].setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));   // the four spinners split the row's width
                row.addView(dl); row.addView(sp[i][d]);
            }
            box.addView(row);
        }
        AlertDialog dialog = Ui.sheet(a, "按住滑动触发", box).setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(x -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            long[] k = new long[16];
            for (int i = 0; i < 4; i++) {
                for (int d = 0; d < 4; d++) k[i * 4 + d] = maskAt(sp[i][d].getSelectedItemPosition());
            }
            if (view != null) { view.ges = k; view.save(); view.apply(); }
            else saveGestures(a, titleId, k);
            if (done != null) done.run();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private static int maskIndex(long mask) {
        return mask != 0 && (mask & (mask - 1)) == 0 && Long.numberOfTrailingZeros(mask) < TouchCombo.BUTTONS.length
                ? Long.numberOfTrailingZeros(mask) + 1 : 0;
    }

    private static long maskAt(int index) {
        return index > 0 && index <= TouchCombo.BUTTONS.length ? 1L << (index - 1) : 0;
    }

    /** A gamepad connected (the controls hide) or the last one gone (they come back, unless the user hid them) */
    void setGamepad(boolean connected) {
        if (gamepad == connected) return;
        gamepad = connected;
        Native.note("on-screen controls " + (active() ? "shown" : "hidden") + (connected ? ": a gamepad is connected" : ": no gamepad"));
        tell();
        apply();
    }

    private boolean active() { return visible() && (shown || !button) && (mode == MODE_ON || !gamepad); }

    static final int MODE_AUTO = 0, MODE_ON = 1, MODE_OFF = 2;
    static final String[] MODE_NAMES = {"自动", "开启", "关闭"};
    /** Global default "On-screen controls" mode */
    static int mode(Context c) { int m = prefs(c).getInt("mode", MODE_AUTO); return m >= 0 && m < MODE_NAMES.length ? m : MODE_AUTO; }
    static void mode(Context c, int m) { prefs(c).edit().putInt("mode", m).commit(); }
    /** Effective mode for a game (per-game override if set, else global default) */
    static int mode(Context c, String titleId) {
        String id = norm(titleId);
        int m = readInt(prefs(c), id, "mode", MODE_AUTO);
        return m >= 0 && m < MODE_NAMES.length ? m : MODE_AUTO;
    }
    static boolean hasOwnMode(Context c, String titleId) { String id = norm(titleId); return id != null && prefs(c).contains(gkey(id, "mode")); }
    static void mode(Context c, String titleId, Integer m) {
        String id = norm(titleId);
        if (id == null) { if (m != null) mode(c, m); return; }
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        if (m == null) e.remove(gkey(id, "mode"));
        else e.putInt(gkey(id, "mode"), m).putBoolean("custom@" + id, true);
        e.commit();
        if (m == null) pruneCustom(sp, id);
    }

    /** Global default Show / hide button setting */
    static boolean toggleButton(Context c) { return prefs(c).getBoolean("button", true); }
    static void toggleButton(Context c, boolean on) { prefs(c).edit().putBoolean("button", on).commit(); }
    /** Effective Show / hide button setting for a game (per-game override if set, else global default) */
    static boolean toggleButton(Context c, String titleId) { return readBool(prefs(c), norm(titleId), "button", true); }
    static boolean hasOwnToggleButton(Context c, String titleId) { String id = norm(titleId); return id != null && prefs(c).contains(gkey(id, "button")); }
    static void toggleButton(Context c, String titleId, Boolean on) {
        String id = norm(titleId);
        if (id == null) { if (on != null) toggleButton(c, on); return; }
        SharedPreferences sp = prefs(c);
        SharedPreferences.Editor e = sp.edit();
        if (on == null) e.remove(gkey(id, "button"));
        else e.putBoolean(gkey(id, "button"), on).putBoolean("custom@" + id, true);
        e.commit();
        if (on == null) pruneCustom(sp, id);
    }

    /** The in-game panel's switch: kept for this game (or global when unbound), and applied at once */
    void setToggleButton(boolean on) {
        if (titleId != null) toggleButton(getContext(), titleId, on);
        else toggleButton(getContext(), on);
        button = on;
        Native.note("on-screen controls: show / hide button " + (on ? "on" : "off"));
        apply();
    }

    /** Whether anything is drawn, the show / hide button included; onSwitch gets each change (GameActivity: the panel's handle) */
    private boolean visible() { return available && (mode == MODE_ON || mode == MODE_AUTO && !gamepad); }
    java.util.function.Consumer<Boolean> onSwitch;
    private boolean told = true;
    private void tell() { boolean v = mode == MODE_ON || mode == MODE_AUTO && !gamepad; if (v != told) { told = v; if (onSwitch != null) onSwitch.accept(v); } }

    void setMode(int m) {
        mode = m;
        Native.note("on-screen controls: " + MODE_NAMES[m] + " (" + (active() ? "shown" : "hidden") + ")");
        tell();
        apply();
    }

    private void apply() {
        if (input) {
            Native.touchControlsEnable(active() && !editing);   // off: every touch in the picture is the game's touchscreen
            Native.touchControlsFloating(floating);   // PEANUTS
            Native.touchControlsLookSens(lookSens);   // PEANUTS: 右半屏视角灵敏度
            Native.touchControlsGestures(gesOn ? ges : GES_NONE);   // PEANUTS: 按住肩键滑动触发: off pushes all-zero keys
        }
        held.clear(); removeCallbacks(heartbeat);   // PEANUTS: the host let everything go with the old mode
        Arrays.fill(pressed, 0); Arrays.fill(prev, 0); Arrays.fill(sticks, 0);
        invalidate();
    }

    private void toggle() {
        shown = !shown;
        prefs().edit().putBoolean("shown", shown).commit();
        Native.note("on-screen controls " + (active() ? "shown" : "hidden") + " by the user");
        apply();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layout(w, h);
    }

    // ---- Layout: in units of 1/135 inch, scaled by the user's size, anchored to the screen's sides and its bottom, so the controls sit in the letterbox bars as far as they fit ----
    private static String controlKey(int k, long b, int s, int g) {
        if (g >= STANDARD_GROUPS + SKILL_GROUPS) return "combo." + (g - STANDARD_GROUPS - SKILL_GROUPS);
        if (k == STICK) return "stick." + s;
        if (k == DPAD) return "dpad";
        return "key." + Long.toHexString(b) + "." + g;
    }

    private int add(int k, long b, int s, int sh, int g, float x, float y, float rad, String lb) {
        if (n >= MAX) return -1;
        kind[n] = k; buttons[n] = b; stick[n] = s; shape[n] = sh; group[n] = g; cx[n] = x; cy[n] = y; r[n] = rad; label[n] = lb;
        controlId[n] = controlKey(k, b, s, g);
        return n++;
    }

    /** Pixels per layout unit: 1/135 inch from the screen's physical dpi, which is a dp on the phone the layout was tuned on (Honor PNM-N49's outer screen, 405 dpi at
     *  density 3), so the controls keep their physical size whatever the display size setting; the dp when the screen reports a dpi far from its density */
    private float unit() {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float ppi = (dm.xdpi + dm.ydpi) / 2, u = ppi / 135f;
        return u > dm.density * 0.6f && u < dm.density * 1.6f ? u : dm.density;
    }

    /** Where the picture sits in the free space by default: the middle; in a portrait window (Settings › Screen rotation: Automatic) the top, so the controls have the free area below it */
    private float defY() { return getHeight() > getWidth() ? 0f : 0.5f; }

    private void layout(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float dp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, getResources().getDisplayMetrics()), u = unit();
        String key = Math.round(w / u / 40) + "x" + Math.round(h / u / 40);
        if (!key.equals(prof)) { prof = key; load(); }   // a new screen shape (a fold, an unfold): its own layout
        float[] p = PictureFit.rect(w, h, placeX, placeY, stretch, pictureSize, aspect);
        picX = p[0]; picY = p[1]; picW = p[2]; picH = p[3];
        if (input) { Native.picturePlace(placeX, placeY); Native.touchLayout(w, h, picX, picY, picW, picH); }
        // On a short screen (under 340 units high) everything shrinks with it
        float fit = Math.min(1f, h / u / 340f), d = u * scale * fit, m = 14 * u;
        // The controls take a band along the bottom no taller than a phone held in landscape (380 units, 2.8 inches): on a taller screen (a foldable's inner screen,
        // a tablet) they stay where the thumbs are, in the bottom corners, instead of spreading over its height
        float y0 = Math.max(0, h - 380 * d), bh = h - y0;
        float bar = picX * w;   // the width of each letterbox bar
        float rStick = 60 * d, rRight = 54 * d, rPad = 50 * d, rFace = 25 * d, rSh = 25 * d, rSmall = 17 * d, rClick = 17 * d, off = 1.65f * rFace;
        n = 0;
        // Shoulders in the band's top corners, ZL / ZR outside, L / R inside, minus / plus next to them
        float shY = y0 + m + 0.7f * rSh;
        add(BUTTON, ZL, 0, SHAPE_SHOULDER, 4, m + rSh, shY, rSh, "ZL");
        add(BUTTON, L, 0, SHAPE_SHOULDER, 4, m + 3 * rSh + 10 * d, shY, rSh, "L");
        add(BUTTON, ZR, 0, SHAPE_SHOULDER, 5, w - m - rSh, shY, rSh, "ZR");
        add(BUTTON, R, 0, SHAPE_SHOULDER, 5, w - m - 3 * rSh - 10 * d, shY, rSh, "R");
        add(BUTTON, MINUS, 0, SHAPE_ROUND, 4, m + 4 * rSh + 22 * d + rSmall, shY, rSmall, "−");
        add(BUTTON, PLUS, 0, SHAPE_ROUND, 5, w - m - 4 * rSh - 22 * d - rSmall, shY, rSmall, "+");
        // Left: the stick high, the D-pad low, centred in the bar when it is wide enough
        float top = shY + rSh + 10 * d;
        float lx = Math.max(m + rStick, bar / 2), ly = Math.max(y0 + bh * 0.45f, top + rStick);
        add(STICK, 0, 0, SHAPE_ROUND, 0, lx, ly, rStick, "");
        add(DPAD, UP | DOWN | LEFT | RIGHT, 0, SHAPE_ROUND, 1, Math.max(m + rPad, bar / 2), h - m - rPad, rPad, "");
        float diag = (rStick + rClick + 6 * d) * 0.7071f;
        add(BUTTON, LS, 0, SHAPE_ROUND, 0, lx + diag, ly + diag, rClick, "L3");
        // Right: the face buttons high (A right, B bottom, X top, Y left, as on a Switch), the right stick low
        float fx = Math.min(w - m - rFace - off, w - bar / 2), fy = ly;
        add(BUTTON, A, 0, SHAPE_ROUND, 2, fx + off, fy, rFace, "A");
        add(BUTTON, B, 0, SHAPE_ROUND, 2, fx, fy + off, rFace, "B");
        add(BUTTON, X, 0, SHAPE_ROUND, 2, fx, fy - off, rFace, "X");
        add(BUTTON, Y, 0, SHAPE_ROUND, 2, fx - off, fy, rFace, "Y");
        float rx = Math.min(w - m - rRight, w - bar / 2), ry = h - m - rRight;
        add(STICK, 0, 1, SHAPE_ROUND, 3, rx, ry, rRight, "");
        float diagR = (rRight + rClick + 6 * d) * 0.7071f;
        add(BUTTON, RS, 0, SHAPE_ROUND, 3, rx - diagR, ry - diagR, rClick, "R3");
        // Game-specific skill shortcut buttons for DRAGON BALL: Sparking! ZERO (010035F022078000): 4 independent buttons, each individually movable & scalable
        if (extraSkills(getContext(), titleId)) {
            float rSkill = 23 * d, stepX = 2.4f * rSkill, stepY = Math.max(0.72f * off, 1.25f * rSkill);
            float sk1X = fx - off - 2.35f * rFace, sk0X = sk1X - stepX;
            add(BUTTON, UP | B, 0, SHAPE_ROUND, 6, sk0X, fy - stepY, rSkill, "技能2");
            add(BUTTON, ZL | X, 0, SHAPE_ROUND, 7, sk1X, fy - stepY, rSkill, "必杀1");
            add(BUTTON, ZL | UP | X, 0, SHAPE_ROUND, 8, sk0X, fy + stepY, rSkill, "必杀2");
            add(BUTTON, ZL | DOWN | X, 0, SHAPE_ROUND, 9, sk1X, fy + stepY, rSkill, "终极技");
        }
        List<TouchCombo.Combo> userCombos = combos(getContext(), titleId);
        float rCombo = 23 * d, comboStep = 2.2f * rCombo;
        for (TouchCombo.Combo combo : userCombos) {
            int slot = combo.slot, col = slot % 4, row = slot / 4;
            float x = w * 0.5f + (col - 1.5f) * comboStep;
            float y = h - m - rCombo - row * comboStep;
            add(BUTTON, combo.buttons, 0, SHAPE_ROUND, STANDARD_GROUPS + SKILL_GROUPS + slot, x, y, rCombo, combo.name);
        }
        // Push apart what still overlaps (a large size on a small screen): the later control moves towards the middle
        for (int pass = 0; pass < 4; pass++)
            for (int j = 0; j < n; j++)
                for (int i = 0; i < j; i++) {
                    float dx = cx[j] - cx[i], dy = cy[j] - cy[i], need = r[i] + r[j] + 2 * d;
                    if (dx * dx + dy * dy >= need * need) continue;
                    float move = (float) Math.sqrt(Math.max(0, need * need - dy * dy)) - Math.abs(dx);
                    cx[j] += cx[j] < w / 2f ? move : -move;
                }
        groups(w, h, u);
        applyControlOverrides(w, h, u);
        tr = 10 * u; tx = w / 2f; ty = m + tr;   // small and faint (onDraw); its touch area is larger (onToggle)
        // The host's units: centres normalized to the view, radii in units of its height; a stick's grab ring is its own (input_map.c)
        float[] f = new float[n * 6];
        for (int i = 0; i < n; i++) {
            f[6 * i] = controlVisible[i] ? kind[i] : -1; f[6 * i + 1] = buttons[i]; f[6 * i + 2] = stick[i];
            f[6 * i + 3] = cx[i] / w; f[6 * i + 4] = cy[i] / h; f[6 * i + 5] = r[i] / h;
        }
        int kept = input ? Native.touchControlsSet(f) : -1;
        boolean was = available;
        available = kept == n;
        if (!available && was != available) Native.note("on-screen controls: this host takes no layout (" + kept + "): not drawn");
        if (!editing) Native.note(String.format(Locale.ROOT, "on-screen controls: %d in a %dx%d view (%.1f dp high, %.2f px a unit, band from y %.0f, screen %s%s%s), picture x %.3f y %.3f, size %.2f, opacity %.2f, %s",
                n, w, h, h / dp, u, y0, prof, titleId != null && isCustom(getContext(), titleId) ? ", game override" : "", custom() ? ", user layout" : "", picX, picY, scale, opacity, active() ? "shown" : "hidden")
                + (stretch || pictureSize < PictureFit.SIZE_MAX ? ", picture " + (stretch ? "stretched" : "fitted") + " at " + pictureSize + " %" : ""));
        apply();
    }

    // ---- The user's layout: groups moved and scaled, the picture placed, kept per screen shape (global default + per-game override) ----
    private int groupOf(int i) { return group[i]; }

    /** Moves and scales each group as the user left it, around the centre of where the automatic layout put it, kept inside the view; gbox gets each group's bounds */
    private void groups(int w, int h, float u) {
        for (int g = 0; g < GROUPS; g++) {
            float sx = 0, sy = 0; int k = 0;
            for (int i = 0; i < n; i++) if (groupOf(i) == g) { sx += cx[i]; sy += cy[i]; k++; }
            if (k == 0) { gbox[g] = null; continue; }
            float mx = sx / k, my = sy / k, sc = gsc[g];
            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (groupOf(i) != g) continue;
                cx[i] = mx + (cx[i] - mx) * sc + gdx[g] * u; cy[i] = my + (cy[i] - my) * sc + gdy[g] * u; r[i] *= sc;
                x0 = Math.min(x0, cx[i] - r[i]); y0 = Math.min(y0, cy[i] - r[i]); x1 = Math.max(x1, cx[i] + r[i]); y1 = Math.max(y1, cy[i] + r[i]);
            }
            float ox = x0 < 0 ? -x0 : x1 > w ? w - x1 : 0, oy = y0 < 0 ? -y0 : y1 > h ? h - y1 : 0;   // off the view: back inside
            if (ox != 0 || oy != 0) for (int i = 0; i < n; i++) if (groupOf(i) == g) { cx[i] += ox; cy[i] += oy; }
            gbox[g] = new RectF(x0 + ox, y0 + oy, x1 + ox, y1 + oy);
        }
    }

    private void loadControlPreference(int i, String profile) {
        SharedPreferences sp = prefs();
        String[] common = readString(sp, titleId, "control." + controlId[i], "1 1 1").trim().split("\\s+");
        try { controlOpacity[i] = clamp(Float.parseFloat(common[0]), 0.1f, 1f); } catch (RuntimeException e) { controlOpacity[i] = 1f; }
        try { controlVisible[i] = Integer.parseInt(common[1]) != 0; } catch (RuntimeException e) { controlVisible[i] = true; }
        try { controlScale[i] = clamp(Float.parseFloat(common[2]), 0.5f, 2f); } catch (RuntimeException e) { controlScale[i] = 1f; }
        String[] pos = readString(sp, titleId, "control." + controlId[i] + "@" + profile, "0 0").trim().split("\\s+");
        try { controlDx[i] = Float.parseFloat(pos[0]); } catch (RuntimeException e) { controlDx[i] = 0; }
        try { controlDy[i] = Float.parseFloat(pos[1]); } catch (RuntimeException e) { controlDy[i] = 0; }
    }

    private void applyControlOverrides(int w, int h, float u) {
        boolean keepEditingValues = editing && singleButtonMode && Objects.equals(editingProfile, prof);
        selectedControl = -1;
        for (int i = 0; i < n; i++) {
            boolean isSelected = editing && singleButtonMode && selectedControlId != null && selectedControlId.equals(controlId[i]);
            if (isSelected) selectedControl = i;
            if (!keepEditingValues || !isSelected) loadControlPreference(i, prof);
            cx[i] += controlDx[i] * u;
            cy[i] += controlDy[i] * u;
            r[i] *= controlScale[i];
            float maxR = Math.max(1, Math.min(w, h) * 0.45f);
            r[i] = Math.min(r[i], maxR);
            cx[i] = Math.max(r[i], Math.min(w - r[i], cx[i]));
            cy[i] = Math.max(r[i], Math.min(h - r[i], cy[i]));
        }
        if (editing && singleButtonMode) editingProfile = prof;
        for (int g = 0; g < GROUPS; g++) {
            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
            boolean any = false;
            for (int i = 0; i < n; i++) if (groupOf(i) == g) {
                any = true; x0 = Math.min(x0, cx[i] - r[i]); y0 = Math.min(y0, cy[i] - r[i]);
                x1 = Math.max(x1, cx[i] + r[i]); y1 = Math.max(y1, cy[i] + r[i]);
            }
            gbox[g] = any ? new RectF(x0, y0, x1, y1) : null;
        }
    }

    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }

    private void saveControlPreference(int i) {
        if (i < 0 || i >= n || prof == null) return;
        SharedPreferences sp = prefs();
        SharedPreferences.Editor e = sp.edit();
        String common = controlOpacity[i] + " " + (controlVisible[i] ? 1 : 0) + " " + controlScale[i];
        String pos = controlDx[i] + " " + controlDy[i];
        if (titleId == null) e.putString("control." + controlId[i], common).putString("control." + controlId[i] + "@" + prof, pos);
        else e.putString(gkey(titleId, "control." + controlId[i]), common)
                .putString(gkey(titleId, "control." + controlId[i] + "@" + prof), pos).putBoolean("custom@" + titleId, true);
        e.commit();
    }

    private boolean custom() {
        for (int g = 0; g < GROUPS; g++) if (gdx[g] != 0 || gdy[g] != 0 || gsc[g] != 1) return true;
        for (int i = 0; i < n; i++) if (controlDx[i] != 0 || controlDy[i] != 0 || controlScale[i] != 1 || controlOpacity[i] != 1 || !controlVisible[i]) return true;
        return placeX != 0.5f || placeY != defY();
    }

    private void loadAppearance() {
        Context c = getContext();
        SharedPreferences sp = prefs(c);
        opacity = readFloat(sp, titleId, "opacity", 0.6f);
        scale = readFloat(sp, titleId, "scale", 1f);
        haptics = readBool(sp, titleId, "haptics", true);
        floating = readBool(sp, titleId, "floating", false);   // PEANUTS: off by default
        lookSens = clamp(readFloat(sp, titleId, "look_sens", 3f), 0.5f, 100f);   // PEANUTS: 右半屏视角灵敏度, default 300 % (slider 50..10000 %)
        gesOn = readBool(sp, titleId, "gestures_on", false);   // PEANUTS: 按住肩键滑动触发, default off
        ges = parseGestures(readString(sp, titleId, "gestures", ""));
        mode = mode(c, titleId);
        button = toggleButton(c, titleId);
    }

    private void loadLayout() {
        if (prof == null) return;
        SharedPreferences sp = prefs();
        for (int g = 0; g < GROUPS; g++) {
            String[] v = readString(sp, titleId, "group" + g + "@" + prof, "0 0 1").split(" ");
            try { gdx[g] = Float.parseFloat(v[0]); gdy[g] = Float.parseFloat(v[1]); gsc[g] = Float.parseFloat(v[2]); }
            catch (RuntimeException e) { gdx[g] = 0; gdy[g] = 0; gsc[g] = 1; }
        }
        String[] v = readString(sp, titleId, "picture@" + prof, "0.5 " + defY()).split(" ");
        try { placeX = Float.parseFloat(v[0]); placeY = Float.parseFloat(v[1]); } catch (RuntimeException e) { placeX = 0.5f; placeY = defY(); }
    }

    private void load() {
        loadAppearance();
        loadLayout();
    }

    private void saveLayout() {
        if (prof == null) return;
        SharedPreferences.Editor e = prefs().edit();
        if (titleId != null) {
            e.putBoolean("custom@" + titleId, true);
            for (int g = 0; g < GROUPS; g++) e.putString(gkey(titleId, "group" + g + "@" + prof), gdx[g] + " " + gdy[g] + " " + gsc[g]);
            e.putString(gkey(titleId, "picture@" + prof), placeX + " " + placeY);
        } else {
            for (int g = 0; g < GROUPS; g++) e.putString("group" + g + "@" + prof, gdx[g] + " " + gdy[g] + " " + gsc[g]);
            e.putString("picture@" + prof, placeX + " " + placeY);
        }
        e.commit();   // commit: the game process may end right after (Stop)
    }

    private void relayout() { layout(getWidth(), getHeight()); }

    /** Where the picture sits vertically on this screen: 0 top, 0.5 centred, 1 bottom (the panel's Picture row); never scaled or cropped */
    float picturePosition() { return placeY; }
    void setPicturePosition(float y) {
        if (prof == null) return;   // not laid out yet
        placeY = Math.max(0, Math.min(1, y));
        relayout(); saveLayout();
        Native.note(String.format(Locale.ROOT, "picture placed at y %.2f of the free space on screen %s", placeY, prof));
    }

    /** Run when the editor opens, before it draws: closes what opened it (the in-game panel sets it to its close) and hides what lies over the controls (Paused) */
    Runnable onEditStart;
    /** Run when the editor closes (Done): shows again what onEditStart hid */
    Runnable onEditEnd;

    boolean editing() { return editing; }

    /** The layout editor: drag a group of controls (or an individual skill button) to move it, pinch to resize, drag the picture into the black bars */
    void startEditLayout() {
        if (editing || prof == null) return;
        if (!singleButtonMode) { selectedControl = -1; selectedControlId = null; }
        if (onEditStart != null) onEditStart.run();
        editing = true; editingProfile = prof; shown = true; gamepad = false;
        Native.note("on-screen controls: the " + (singleButtonMode ? "single-button" : "layout") + " editor is open (screen " + prof + ")");
        apply();
    }

    private void endEditLayout() {
        if (singleButtonMode && selectedControl >= 0) saveControlPreference(selectedControl);
        editing = false; singleButtonMode = false; selectedControl = -1; selectedControlId = null; editingProfile = null;
        dragG = -1; dragControl = -1; dragId = -1; pinchId = -1;
        saveLayout(); relayout();
        if (onEditEnd != null) onEditEnd.run();
    }

    private void editButtonPosition(String id) {
        if (prof == null) return;
        if (n == 0) relayout();
        selectedControlId = id;
        selectedControl = -1;
        for (int i = 0; i < n; i++) if (id.equals(controlId[i])) { selectedControl = i; break; }
        if (selectedControl < 0) { selectedControlId = null; return; }
        singleButtonMode = true;
        startEditLayout();
    }

    private void resetLayout() {
        Arrays.fill(gdx, 0); Arrays.fill(gdy, 0); Arrays.fill(gsc, 1); placeX = 0.5f; placeY = defY();
        relayout(); saveLayout();
    }

    /** Copies the current standard layout & appearance settings to Global Default and syncs standard override keys back to inherit global. */
    private void applyAsGlobal() {
        SharedPreferences sp = prefs();
        SharedPreferences.Editor e = sp.edit();
        e.putFloat("opacity", opacity).putFloat("scale", scale).putBoolean("haptics", haptics).putBoolean("floating", floating).putFloat("look_sens", lookSens)
         .putBoolean("gestures_on", gesOn).putString("gestures", encodeGestures(ges));
        e.putInt("mode", mode).putBoolean("button", button);
        if (prof != null) {
            for (int g = 0; g < GROUPS; g++) e.putString("group" + g + "@" + prof, gdx[g] + " " + gdy[g] + " " + gsc[g]);
            e.putString("picture@" + prof, placeX + " " + placeY);
        }
        if (titleId != null) {
            e.remove(gkey(titleId, "opacity")).remove(gkey(titleId, "scale")).remove(gkey(titleId, "haptics")).remove(gkey(titleId, "floating"))
             .remove(gkey(titleId, "look_sens")).remove(gkey(titleId, "gestures_on")).remove(gkey(titleId, "gestures"))
             .remove(gkey(titleId, "mode")).remove(gkey(titleId, "button"));
            String pfx = "game." + titleId + ".";
            for (String key : new ArrayList<>(sp.getAll().keySet())) {
                if (!key.startsWith(pfx)) continue;
                String setting = key.substring(pfx.length());
                if (setting.equals("combos") || setting.startsWith("control.")) {
                    Object value = sp.getAll().get(key);
                    if (value instanceof String) e.putString(setting, (String) value);
                    e.remove(key);
                }
            }
            if (prof != null) {
                for (int g = 0; g < GROUPS; g++) e.remove(gkey(titleId, "group" + g + "@" + prof));
                e.remove(gkey(titleId, "picture@" + prof));
            }
        }
        e.commit();
        pruneCustom(sp, titleId);
    }

    /** Reverts this game back to inheriting Global Default and immediately applies it live. */
    private void revertGame() {
        if (titleId == null) return;
        revertToGlobal(getContext(), titleId);
        loadAppearance();
        loadLayout();
        tell();
        relayout();
        apply();
    }

    /** The picture's position on this screen (the in-game panel's Picture rows): Top / Centre / Bottom of the free space */
    void positionRows(Context ctx, LinearLayout box) {
        TextView t = new TextView(ctx);
        t.setText("位置（当前屏幕）");
        RadioGroup rg = new RadioGroup(ctx);
        rg.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"顶部", "居中", "底部"};
        float[] at = {0, 0.5f, 1};
        for (int i = 0; i < 3; i++) {
            RadioButton b = new RadioButton(ctx);
            b.setText(names[i]); b.setId(4100 + i);   // fixed: the panel is built again on each open and each look change (generateViewId would climb into the other rows' ids)
            rg.addView(b);
            if (Math.abs(placeY - at[i]) < 0.01f) b.setChecked(true);
            float y = at[i];
            b.setOnCheckedChangeListener((v, on) -> { if (on) setPicturePosition(y); });
        }
        box.addView(t); box.addView(rg);
    }

    // ---- The editor's touches ----
    private int controlAt(float x, float y) {
        int best = -1; float distance = Float.MAX_VALUE, pad = 8 * unit();
        for (int i = 0; i < n; i++) {
            float dx = x - cx[i], dy = y - cy[i], d2 = dx * dx + dy * dy, reach = Math.max(18 * unit(), r[i] * 1.55f) + pad;
            if (d2 <= reach * reach && d2 < distance) { best = i; distance = d2; }
        }
        return best;
    }

    private boolean editTouch(MotionEvent e) {
        int act = e.getActionMasked(), i = e.getActionIndex(), id = e.getPointerId(i);
        float x = e.getX(i), y = e.getY(i);
        switch (act) {
            case MotionEvent.ACTION_DOWN: {
                for (int k = 0; k < tool.length; k++) if (tool[k] != null && tool[k].contains(x, y)) { toolTap(k); return true; }
                dragG = -1; dragControl = -1;
                if (singleButtonMode) {
                    selectedControl = controlAt(x, y);
                    selectedControlId = selectedControl < 0 ? null : controlId[selectedControl];
                    dragControl = selectedControl;
                } else {
                    float pad = 10 * unit();
                    // Check independent skill / chord buttons first so they can be edited even when near a standard group
                    float bestSkillD = Float.MAX_VALUE;
                    for (int g = STANDARD_GROUPS; g < GROUPS; g++) {
                        if (gbox[g] == null || x < gbox[g].left - pad || x > gbox[g].right + pad || y < gbox[g].top - pad || y > gbox[g].bottom + pad) continue;
                        float dx = x - gbox[g].centerX(), dy = y - gbox[g].centerY(), d2 = dx * dx + dy * dy;
                        if (d2 < bestSkillD) { bestSkillD = d2; dragG = g; }
                    }
                    if (dragG < 0) {
                        float bestD = Float.MAX_VALUE;
                        for (int g = 0; g < STANDARD_GROUPS; g++) {
                            if (gbox[g] == null || x < gbox[g].left - pad || x > gbox[g].right + pad || y < gbox[g].top - pad || y > gbox[g].bottom + pad) continue;
                            float dx = x - gbox[g].centerX(), dy = y - gbox[g].centerY(), d2 = dx * dx + dy * dy;
                            if (d2 < bestD) { bestD = d2; dragG = g; }
                        }
                    }
                    if (dragG < 0 && x >= picX * getWidth() && x <= (picX + picW) * getWidth() && y >= picY * getHeight() && y <= (picY + picH) * getHeight()) dragG = GROUPS;
                }
                dragId = id; lastX = x; lastY = y;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (singleButtonMode && dragControl >= 0 && pinchId < 0) {
                    int j = e.findPointerIndex(dragId);
                    if (j < 0) return true;
                    pinchId = id; pinchD0 = (float) Math.hypot(x - e.getX(j), y - e.getY(j)); pinchS0 = controlScale[dragControl];
                } else if (dragG >= 0 && dragG < GROUPS && pinchId < 0) {
                    int j = e.findPointerIndex(dragId);
                    if (j < 0) return true;
                    pinchId = id; pinchD0 = (float) Math.hypot(x - e.getX(j), y - e.getY(j)); pinchS0 = gsc[dragG];
                }
                return true;
            case MotionEvent.ACTION_MOVE: {
                int j = e.findPointerIndex(dragId);
                if (j < 0) return true;
                float mx = e.getX(j), my = e.getY(j), u = unit();
                if (singleButtonMode) {
                    if (dragControl < 0) return true;
                    if (pinchId >= 0) {
                        int q = e.findPointerIndex(pinchId);
                        if (q >= 0 && pinchD0 > 0) controlScale[dragControl] = clamp(pinchS0 * (float) Math.hypot(mx - e.getX(q), my - e.getY(q)) / pinchD0, 0.5f, 2f);
                    } else {
                        controlDx[dragControl] = clamp(controlDx[dragControl] + (mx - lastX) / u, -1000, 1000);
                        controlDy[dragControl] = clamp(controlDy[dragControl] + (my - lastY) / u, -1000, 1000);
                    }
                } else {
                    if (dragG < 0) return true;
                    if (pinchId >= 0 && dragG < GROUPS) {
                        int q = e.findPointerIndex(pinchId);
                        if (q >= 0 && pinchD0 > 0) gsc[dragG] = clamp(pinchS0 * (float) Math.hypot(mx - e.getX(q), my - e.getY(q)) / pinchD0, 0.5f, 2f);
                    } else if (dragG < GROUPS) {
                        gdx[dragG] += (mx - lastX) / u; gdy[dragG] += (my - lastY) / u;
                    } else {
                        float fx = getWidth() * (1 - picW), fy = getHeight() * (1 - picH);
                        if (fx > 1) placeX = snap(placeX + (mx - lastX) / fx);
                        if (fy > 1) placeY = snap(placeY + (my - lastY) / fy);
                    }
                }
                lastX = mx; lastY = my;
                relayout();
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP:
                if (id == pinchId) pinchId = -1;
                else if (id == dragId) { dragG = -1; dragControl = -1; dragId = -1; pinchId = -1; }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (!singleButtonMode && dragG == GROUPS) { placeX = snapEnd(placeX); placeY = snapEnd(placeY); relayout(); }
                if (singleButtonMode && selectedControl >= 0) saveControlPreference(selectedControl);
                dragG = -1; dragControl = -1; dragId = -1; pinchId = -1;
                if (!singleButtonMode) saveLayout();
                invalidate();
                return true;
            default:
                return true;
        }
    }

    // The picture's position: free while dragged (clamped), pulled to the top, the centre and the bottom near them
    private static float snap(float v) { return Math.max(0, Math.min(1, v)); }
    private static float snapEnd(float v) {
        for (float t : new float[] {0, 0.5f, 1}) if (Math.abs(v - t) < 0.06f) return t;
        return v;
    }

    private void toolTap(int k) {
        if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (k <= 2) { placeY = k * 0.5f; relayout(); saveLayout(); }
        else if (k == 3) resetLayout();
        else if (k == 4) {
            singleButtonMode = !singleButtonMode;
            selectedControl = -1; selectedControlId = null; dragControl = -1;
            dragG = -1;
        } else {
            endEditLayout(); Native.note("on-screen controls: layout kept for screen " + prof + (titleId != null ? " (game " + titleId + ")" : "") + (custom() ? "" : " (the automatic one)"));
        }
        invalidate();
    }

    // ---- Touches: the show / hide button is the launcher's; every other pointer goes to the host ----
    // PEANUTS: the last position of every pointer the launcher sent (normalized), so a heartbeat can re-send them while a finger rests: the floating look is driven by
    // speed, and a still finger has no moves of its own to zero it with
    private final SparseArray<float[]> held = new SparseArray<>();
    private final Runnable heartbeat = this::beat;
    private void beat() {
        if (!floating || held.size() == 0) return;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < held.size(); i++) Native.touch(MotionEvent.ACTION_MOVE, held.keyAt(i), held.valueAt(i)[0], held.valueAt(i)[1], now);
        postDelayed(heartbeat, 50);
    }
    private void send(int action, int id, float x, float y) {
        if (!input) return;
        float nx = x / getWidth(), ny = y / getHeight();
        Native.touch(action, id, nx, ny, SystemClock.uptimeMillis());
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) held.remove(id);
        else if (action == MotionEvent.ACTION_CANCEL) held.clear();
        else held.put(id, new float[]{nx, ny});
        if (floating && held.size() > 0) { removeCallbacks(heartbeat); postDelayed(heartbeat, 50); }
        else removeCallbacks(heartbeat);
    }

    private boolean onToggle(float x, float y) { float dx = x - tx, dy = y - ty, g = tr * 2.4f; return button && visible() && dx * dx + dy * dy <= g * g; }   // 24 units: a 48 dp target

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (editing) return editTouch(e);
        int act = e.getActionMasked();
        switch (act) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int i = e.getActionIndex(), id = e.getPointerId(i);
                if (toggleId < 0 && onToggle(e.getX(i), e.getY(i))) {
                    toggleId = id; toggleLong = false;
                    postDelayed(longPress, 600);
                    if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    return true;
                }
                send(act, id, e.getX(i), e.getY(i));
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getPointerCount(); i++) if (e.getPointerId(i) != toggleId) send(act, e.getPointerId(i), e.getX(i), e.getY(i));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int i = e.getActionIndex(), id = e.getPointerId(i);
                if (id == toggleId) {
                    toggleId = -1;
                    removeCallbacks(longPress);
                    if (!toggleLong && onToggle(e.getX(i), e.getY(i))) toggle();
                    return true;
                }
                send(act, id, e.getX(i), e.getY(i));
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                toggleId = -1;
                removeCallbacks(longPress);
                send(act, 0, 0, 0);
                break;
            default:
                return true;
        }
        poll();
        return true;
    }

    /** What the controls hold after a touch: a tick for each new press, a redraw when anything changed */
    private void poll() {
        if (!active()) return;
        float s0 = sticks[0], s1 = sticks[1], s2 = sticks[2], s3 = sticks[3], s4 = sticks[4], s5 = sticks[5], s6 = sticks[6];   // PEANUTS: 4..6 the floating base
        Native.touchControlsState(pressed, sticks);
        boolean changed = s0 != sticks[0] || s1 != sticks[1] || s2 != sticks[2] || s3 != sticks[3]
                || s4 != sticks[4] || s5 != sticks[5] || s6 != sticks[6], tick = false;
        for (int i = 0; i < n; i++) {
            if (pressed[i] != prev[i]) changed = true;
            if ((pressed[i] & ~prev[i]) != 0) tick = true;
            prev[i] = pressed[i];
        }
        if (tick && haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (changed) invalidate();
    }

    // ---- Drawing ----
    private int alpha(float a) { return Math.max(0, Math.min(255, Math.round(255 * a * opacity))); }
    private int alpha(float a, int i) {
        float ghost = editing && !controlVisible[i] ? 0.4f : 1f;
        return Math.max(0, Math.min(255, Math.round(255 * a * opacity * controlOpacity[i] * ghost)));
    }

    @Override protected void onDraw(Canvas c) {
        if (!available || !visible() && !editing) return;
        float dp = getResources().getDisplayMetrics().density;
        line.setStrokeWidth(Math.max(1.5f, 1.6f * dp));
        if (editing) { drawControls(c); drawEditor(c, dp); return; }
        // The show / hide button (when it is on): a small pad outline, mostly transparent over the game, fainter still while the controls are hidden
        boolean on = active();
        if (button) {
            float ta = on ? 1f : 0.7f;
            fill.setColor(Color.argb(Math.round(255 * 0.15f * ta), 0, 0, 0));
            c.drawCircle(tx, ty, tr, fill);
            line.setColor(Color.argb(Math.round(255 * 0.4f * ta), 255, 255, 255));
            c.drawCircle(tx, ty, tr, line);
            rect.set(tx - tr * 0.6f, ty - tr * 0.3f, tx + tr * 0.6f, ty + tr * 0.35f);
            c.drawRoundRect(rect, tr * 0.3f, tr * 0.3f, line);
            if (!on) c.drawLine(tx - tr * 0.65f, ty + tr * 0.65f, tx + tr * 0.65f, ty - tr * 0.65f, line);
        }
        if (!on) return;
        drawControls(c);
    }

    private void drawControls(Canvas c) {
        for (int i = 0; i < n; i++) {
            if (!controlVisible[i] && !editing) continue;
            boolean held = pressed[i] != 0;
            fill.setColor(held ? Color.argb(alpha(0.55f, i), 255, 255, 255) : Color.argb(alpha(0.35f, i), 0, 0, 0));
            line.setColor(Color.argb(alpha(0.9f, i), 255, 255, 255));
            if (kind[i] == STICK) drawStick(c, i);
            else if (kind[i] == DPAD) drawDpad(c, i);
            else {
                if (shape[i] == SHAPE_SHOULDER) {
                    rect.set(cx[i] - r[i], cy[i] - r[i] * 0.62f, cx[i] + r[i], cy[i] + r[i] * 0.62f);
                    c.drawRoundRect(rect, r[i] * 0.5f, r[i] * 0.5f, fill);
                    c.drawRoundRect(rect, r[i] * 0.5f, r[i] * 0.5f, line);
                } else {
                    c.drawCircle(cx[i], cy[i], r[i], fill);
                    c.drawCircle(cx[i], cy[i], r[i], line);
                }
                text.setColor(held ? Color.argb(alpha(1f, i), 0, 0, 0) : Color.argb(alpha(1f, i), 255, 255, 255));
                float sz = r[i] * (label[i].length() > 1 ? 0.72f : 0.95f);
                text.setTextSize(sz);
                float tw = text.measureText(label[i]), maxW = (shape[i] == SHAPE_SHOULDER ? 1.75f : 1.58f) * r[i];
                if (tw > maxW && tw > 0) text.setTextSize(sz * maxW / tw);
                c.drawText(label[i], cx[i], cy[i] - (text.descent() + text.ascent()) / 2, text);
            }
        }
    }

    /** The editor: the picture's outline, each group's frame (the one held filled), the buttons along the top and what to do */
    private void drawEditor(Canvas c, float dp) {
        int w = getWidth(), h = getHeight();
        float u = unit();
        line.setColor(Color.argb(200, 255, 210, 60));
        rect.set(picX * w, picY * h, (picX + picW) * w, (picY + picH) * h);
        if (dragG == GROUPS) { fill.setColor(Color.argb(50, 255, 210, 60)); c.drawRect(rect, fill); }
        c.drawRect(rect, line);
        for (int g = 0; g < GROUPS; g++) {
            if (gbox[g] == null) continue;
            line.setColor(g == dragG ? Color.argb(255, 255, 210, 60) : Color.argb(160, 255, 255, 255));
            rect.set(gbox[g]); rect.inset(-4 * u, -4 * u);
            if (g == dragG) { fill.setColor(Color.argb(60, 255, 210, 60)); c.drawRoundRect(rect, 8 * u, 8 * u, fill); }
            c.drawRoundRect(rect, 8 * u, 8 * u, line);
        }
        float gap = 6 * u, bw = Math.min(74 * u, Math.max(42 * u, (w - 16 * u - 2 * gap) / 3)), bh = 32 * u;
        float gridW = 3 * bw + 2 * gap, x0 = (w - gridW) / 2, y0 = 10 * u;
        text.setTextSize(14 * u);
        for (int k = 0; k < TOOL.length; k++) {
            float x = x0 + (k % 3) * (bw + gap), y = y0 + (k / 3) * (bh + gap);
            if (tool[k] == null) tool[k] = new RectF();
            tool[k].set(x, y, x + bw, y + bh);
            boolean cur = k <= 2 && Math.abs(placeY - k * 0.5f) < 0.01f;
            boolean activeTool = k == 4 && singleButtonMode;
            fill.setColor(activeTool ? Color.argb(235, 255, 210, 60) : cur ? Color.argb(230, 255, 255, 255) : Color.argb(200, 40, 40, 40));
            c.drawRoundRect(tool[k], 7 * u, 7 * u, fill);
            line.setColor(Color.argb(220, 255, 255, 255));
            c.drawRoundRect(tool[k], 7 * u, 7 * u, line);
            text.setColor(activeTool || cur ? Color.BLACK : Color.WHITE);
            c.drawText(TOOL[k], tool[k].centerX(), tool[k].centerY() - (text.descent() + text.ascent()) / 2, text);
        }
        if (singleButtonMode && selectedControl >= 0) {
            line.setColor(Color.argb(245, 255, 210, 60));
            line.setStrokeWidth(Math.max(2 * dp, 2 * u));
            c.drawCircle(cx[selectedControl], cy[selectedControl], r[selectedControl] + 6 * u, line);
            line.setStrokeWidth(Math.max(1.5f, 1.6f * dp));
        }
        text.setTextSize(13 * u);
        text.setColor(Color.argb(230, 255, 255, 255));
        String hint = singleButtonMode
                ? selectedControl >= 0 ? controlLabel(getContext(), titleId, selectedControlId) + "：拖动移动，双指捏合缩放（" + Math.round(controlScale[selectedControl] * 100) + "%）"
                    : "单键模式：点选一个按键，再拖动或双指捏合；隐藏按键以淡色显示"
                : dragG >= 0 && dragG < GROUPS ? GROUP_NAME[dragG] + "：拖动移动，双指捏合缩放（" + Math.round(gsc[dragG] * 100) + "%）"
                : dragG == GROUPS ? "画面：拖动到黑边区域内调整位置"
                : titleId != null ? "拖动按键组或画面；点“单键”可独立移动按键（保存至当前游戏）"
                : "拖动按键组或画面；点“单键”可独立移动按键";
        c.drawText(hint, w / 2f, y0 + 2 * (bh + gap) + 15 * u, text);
    }

    private void drawStick(Canvas c, int i) {
        if (floating && !editing) {   // PEANUTS: 浮动摇杆: the base floats where the last finger held it; the right half draws no stick at all (it is the look)
            if (stick[i] != 0 || sticks[6] < 0.5f) return;   // not held: nothing to draw, never in the way
            float fbx = sticks[4] * getWidth(), fby = sticks[5] * getHeight(), fsx = sticks[0], fsy = sticks[1];
            fill.setColor(Color.argb(alpha(0.25f, i), 0, 0, 0));
            c.drawCircle(fbx, fby, r[i], fill);
            c.drawCircle(fbx, fby, r[i], line);
            float fk = r[i] * 0.55f, fkx = fbx + fsx * fk, fky = fby - fsy * fk;
            fill.setColor(Color.argb(alpha(0.6f, i), 255, 255, 255));
            c.drawCircle(fkx, fky, r[i] * 0.45f, fill);
            c.drawCircle(fkx, fky, r[i] * 0.45f, line);
            return;
        }
        float sx = sticks[2 * stick[i]], sy = sticks[2 * stick[i] + 1];
        boolean held = sx != 0 || sy != 0;
        fill.setColor(Color.argb(alpha(0.25f, i), 0, 0, 0));
        c.drawCircle(cx[i], cy[i], r[i], fill);
        c.drawCircle(cx[i], cy[i], r[i], line);
        float k = r[i] * 0.55f, kx = cx[i] + sx * k, ky = cy[i] - sy * k;
        fill.setColor(held ? Color.argb(alpha(0.6f, i), 255, 255, 255) : Color.argb(alpha(0.4f, i), 90, 90, 90));
        c.drawCircle(kx, ky, r[i] * 0.45f, fill);
        c.drawCircle(kx, ky, r[i] * 0.45f, line);
    }

    private void drawDpad(Canvas c, int i) {
        float x = cx[i], y = cy[i], rr = r[i], w = rr * 0.36f;
        fill.setColor(Color.argb(alpha(0.25f, i), 0, 0, 0));
        c.drawCircle(x, y, rr, fill);
        c.drawCircle(x, y, rr, line);
        long[] dirs = {UP, RIGHT, DOWN, LEFT};
        for (int k = 0; k < 4; k++) {
            boolean held = (pressed[i] & dirs[k]) != 0;
            path.reset();
            // a triangle pointing away from the centre, rotated a quarter turn per direction
            float[] pts = {0, -rr * 0.82f, w, -rr * 0.38f, -w, -rr * 0.38f};
            for (int j = 0; j < 6; j += 2) {
                float px = pts[j], py = pts[j + 1];
                for (int t = 0; t < k; t++) { float q = px; px = -py; py = q; }
                if (j == 0) path.moveTo(x + px, y + py); else path.lineTo(x + px, y + py);
            }
            path.close();
            fill.setColor(held ? Color.argb(alpha(0.9f, i), 255, 255, 255) : Color.argb(alpha(0.35f, i), 255, 255, 255));
            c.drawPath(path, fill);
        }
    }

    // ---- Settings: opacity, size and the haptic tick, kept per game (falling back to global default) ----
    /** What a long press on the show / hide button opens: GameActivity's in-game panel (SidePanel), which holds these rows (controlRows) */
    Runnable openSettings;
    private void settings() { if (openSettings != null) openSettings.run(); }

    /** The on-screen controls' rows of the in-game panel: scope status, Auto / On / Off, opacity, size, haptic tick, the floating sticks' look sensitivity, skill shortcuts, Reset / Global sync and the layout editor */
    void controlRows(Context ctx, LinearLayout box) {
        boolean[] syncing = {false};
        TextView scope = titleId != null ? new TextView(ctx) : null;
        if (scope != null) { scope.setTextSize(12); box.addView(scope); }
        RadioGroup mg = new RadioGroup(ctx);
        mg.setOrientation(RadioGroup.HORIZONTAL);
        for (int i = 0; i < MODE_NAMES.length; i++) { RadioButton b = new RadioButton(ctx); b.setId(4000 + i); b.setText(MODE_NAMES[i]); mg.addView(b); }
        mg.check(4000 + mode);
        box.addView(mg);
        TextView ol = new TextView(ctx), sl = new TextView(ctx);
        SeekBar os = new SeekBar(ctx), ss = new SeekBar(ctx);
        CheckBox hb = new CheckBox(ctx), lb = new CheckBox(ctx), tb = new CheckBox(ctx);
        os.setMax(90); os.setProgress(Math.round(opacity * 100) - 10);   // 10..100 %
        ss.setMax(90); ss.setProgress(Math.round(scale * 100) - 60);     // 60..150 %
        os.setKeyProgressIncrement(5); ss.setKeyProgressIncrement(5);   // the D-pad's left / right: 5 % a press
        hb.setText("按键震动反馈"); hb.setChecked(haptics);
        lb.setText("在画面上方显示日志"); lb.setChecked(showLog(ctx));
        tb.setText("显示隐藏/显示按钮（顶部居中）"); tb.setChecked(button);
        CheckBox fb = new CheckBox(ctx);   // PEANUTS: 浮动摇杆 / FPS 视角 (default off)
        fb.setText("浮动摇杆（左半屏左摇杆，右半屏视角）");
        fb.setChecked(floating);
        TextView sensL = new TextView(ctx);   // PEANUTS: 右半屏视角灵敏度, the floating look's row (hidden while the floating sticks are off)
        SeekBar sensB = new SeekBar(ctx);
        sensB.setMax(9950); sensB.setProgress(Math.round(lookSens * 100) - 50);   // 50..10000 %
        sensB.setKeyProgressIncrement(5);   // the D-pad's left / right: 5 % a press
        int sensVis = floating ? VISIBLE : GONE;
        sensL.setVisibility(sensVis); sensB.setVisibility(sensVis);
        CheckBox gesSw = new CheckBox(ctx);   // PEANUTS: 按住肩键滑动触发 master switch (default off), under the look sensitivity
        gesSw.setText("按住肩键上/下/左/右滑触发按键（ZL/ZR/L/R）");
        gesSw.setChecked(gesOn);
        android.widget.Button gesBtn = new android.widget.Button(ctx);
        gesBtn.setText("按住滑动触发…（" + gesSummary() + "）");

        android.widget.Button reset = new android.widget.Button(ctx);
        reset.setText("重置参数");
        android.widget.Button ed = new android.widget.Button(ctx);   // the layout editor (runs onEditStart); the picture's position is in the panel's Picture rows (positionRows)
        ed.setText("编辑按键布局…");
        android.widget.Button revert = titleId != null ? new android.widget.Button(ctx) : null;
        android.widget.Button toGlobal = titleId != null ? new android.widget.Button(ctx) : null;

        Runnable labels = () -> { ol.setText("透明度 " + (os.getProgress() + 10) + "%"); sl.setText("大小 " + (ss.getProgress() + 60) + "%"); sensL.setText("右半屏视角灵敏度 " + (sensB.getProgress() + 50) + "%"); };
        Runnable updateScope = () -> {
            if (scope == null) return;
            boolean own = isCustom(ctx, titleId);
            scope.setText(own ? "当前方案：本游戏独立配置（不影响其他游戏）" : "当前方案：沿用全局默认配置");
            scope.setTextColor(own ? 0xFFFFD54F : Color.LTGRAY);
            if (revert != null) { revert.setEnabled(own); revert.setAlpha(own ? 1f : 0.45f); }
        };
        labels.run();
        updateScope.run();

        mg.setOnCheckedChangeListener((g, id) -> {
            if (syncing[0]) return;
            int m = id - 4000;
            if (titleId != null) mode(ctx, titleId, m);
            else mode(ctx, m);
            setMode(m);
            updateScope.run();
        });
        tb.setOnCheckedChangeListener((b, v) -> {
            if (syncing[0]) return;
            setToggleButton(v);
            updateScope.run();
        });
        SeekBar.OnSeekBarChangeListener live = new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                labels.run();
                if (syncing[0]) return;
                opacity = (os.getProgress() + 10) / 100f;
                float ns = (ss.getProgress() + 60) / 100f;
                if (ns != scale) { scale = ns; layout(getWidth(), getHeight()); }
                invalidate();
                save();
                updateScope.run();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        };
        os.setOnSeekBarChangeListener(live);
        ss.setOnSeekBarChangeListener(live);
        hb.setOnCheckedChangeListener((b, v) -> {
            if (syncing[0]) return;
            haptics = v;
            save();
            updateScope.run();
        });
        fb.setOnCheckedChangeListener((b, v) -> {   // PEANUTS: after updateScope's declaration above
            sensL.setVisibility(v ? VISIBLE : GONE);   // the sensitivity row belongs to the floating sticks
            sensB.setVisibility(v ? VISIBLE : GONE);
            if (syncing[0]) return;
            floating = v;
            save();
            apply();
            updateScope.run();
        });
        sensB.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {   // PEANUTS: 右半屏视角灵敏度, live: a drag writes the host at once
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                labels.run();
                if (syncing[0]) return;
                lookSens = (v + 50) / 100f;
                save();
                apply();
                updateScope.run();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        gesSw.setOnCheckedChangeListener((b, v) -> {   // PEANUTS: 按住肩键滑动触发: off pushes all-zero keys to the host
            if (syncing[0]) return;
            gesOn = v;
            save();
            apply();
            updateScope.run();
        });
        gesBtn.setOnClickListener(v -> editGestures((Activity) ctx, titleId, this, () -> gesBtn.setText("按住滑动触发…（" + gesSummary() + "）")));
        lb.setOnCheckedChangeListener((b, v) -> prefs().edit().putBoolean("log", v).commit());
        reset.setOnClickListener(v -> { os.setProgress(50); ss.setProgress(40); hb.setChecked(true); sensB.setProgress(100); });   // 60 % opacity, 100 % size, the tick on, 150 % look sensitivity
        ed.setOnClickListener(v -> startEditLayout());

        box.addView(ol); box.addView(os); box.addView(sl); box.addView(ss); box.addView(hb); box.addView(lb); box.addView(tb); box.addView(fb); box.addView(sensL); box.addView(sensB); box.addView(gesSw); box.addView(gesBtn);
        if (hasExtraSkills(titleId)) {
            CheckBox eb = new CheckBox(ctx);
            eb.setText("电光炸裂专属技能快捷键（技能2、必杀1、必杀2、终极技）");
            eb.setChecked(extraSkills(ctx, titleId));
            eb.setOnCheckedChangeListener((b, v) -> {
                if (syncing[0]) return;
                extraSkills(ctx, titleId, v);
                relayout();
            });
            box.addView(eb);
        }
        box.addView(reset);
        box.addView(ed);
        Button perKey = new Button(ctx); perKey.setText("逐键设置（显示 / 位置 / 大小 / 透明度）…");
        perKey.setOnClickListener(v -> controlSettingsDialog((Activity) ctx, titleId, this, null));
        box.addView(perKey);
        Button chords = new Button(ctx); chords.setText("自定义组合键…（" + comboSummary(ctx, titleId) + "）");
        chords.setOnClickListener(v -> editCombos((Activity) ctx, titleId, this, null));
        box.addView(chords);
        if (titleId != null) {
            toGlobal.setText("将当前设置与布局设为全局默认");
            toGlobal.setOnClickListener(v -> {
                applyAsGlobal();
                updateScope.run();
                Toast.makeText(ctx, "已将当前布局与参数同步为全局默认", Toast.LENGTH_SHORT).show();
            });
            revert.setText("恢复沿用全局默认");
            revert.setOnClickListener(v -> {
                revertGame();
                syncing[0] = true;
                try {
                    mg.check(4000 + mode);
                    os.setProgress(Math.round(opacity * 100) - 10);
                    ss.setProgress(Math.round(scale * 100) - 60);
                    hb.setChecked(haptics);
                    tb.setChecked(button);
                    fb.setChecked(floating);
                    sensB.setProgress(Math.round(lookSens * 100) - 50);
                    gesSw.setChecked(gesOn);
                    gesBtn.setText("按住滑动触发…（" + gesSummary() + "）");
                    labels.run();
                } finally {
                    syncing[0] = false;
                }
                updateScope.run();
                Toast.makeText(ctx, "已恢复沿用全局默认", Toast.LENGTH_SHORT).show();
            });
            box.addView(toGlobal);
            box.addView(revert);
        }
    }

    /** PEANUTS: floating sticks (浮动摇杆) for a game, falling back to the global default */
    static boolean floating(Context c, String titleId) {
        String id = norm(titleId);
        return readBool(prefs(c), id, "floating", false);
    }

    /** Summary label shown on GameSettings › 控制 › 屏幕虚拟按键 */
    static String gameLabel(Context c, String titleId) {
        String id = norm(titleId);
        List<String> parts = new ArrayList<>();
        parts.add(MODE_NAMES[mode(c, id)]);
        if (floating(c, id)) parts.add("浮动摇杆");
        if (hasExtraSkills(id) && extraSkills(c, id)) parts.add("含4个技能快捷键");
        if (!combos(c, id).isEmpty()) parts.add(comboSummary(c, id));
        return (isCustom(c, id) ? "本游戏独立设置" : "沿用全局默认") + "（" + String.join("，", parts) + "）";
    }

    /** Per-game on-screen controls configuration dialog in GameSettings › 控制 */
    static void gameDialog(Activity a, Game g, Runnable again) {
        String id = norm(g.titleId);
        if (id == null) return;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);

        box.addView(Ui.small(a, "未单独调整时沿用“设置 › 控制”中的全局默认。按键位置与大小可在进入游戏后打开侧边栏 › 控制 › 编辑按键布局… 拖动和双指缩放，调好后自动只对本游戏保存。"));

        boolean custom = isCustom(a, id);
        TextView st = Ui.text(a, custom ? "当前状态：已使用本游戏独立设置" : "当前状态：沿用全局默认", 13, custom ? dev.nxnative.android.R.color.bn_accent : dev.nxnative.android.R.color.bn_text_2, 600);
        LinearLayout.LayoutParams stp = Ui.fill();
        stp.topMargin = Ui.dp(a, 10);
        box.addView(st, stp);

        TextView mh = Ui.text(a, "显示模式", 14, dev.nxnative.android.R.color.bn_text, 700);
        LinearLayout.LayoutParams mhp = Ui.fill();
        mhp.topMargin = Ui.dp(a, 14);
        box.addView(mh, mhp);
        int[] modeSel = {hasOwnMode(a, id) ? mode(a, id) : -1};
        String[] modeOpts = {
                "沿用全局默认（" + MODE_NAMES[mode(a)] + "）",
                "自动（连接手柄时隐藏）",
                "开启（始终显示）",
                "关闭（仅用原生触屏）"
        };
        RadioGroup mg = new RadioGroup(a);
        for (int i = 0; i < modeOpts.length; i++) {
            RadioButton rb = new RadioButton(a);
            rb.setId(4200 + i);
            rb.setText(modeOpts[i]);
            mg.addView(rb);
        }
        mg.check(4200 + (modeSel[0] < 0 ? 0 : modeSel[0] + 1));
        mg.setOnCheckedChangeListener((gr, checked) -> {
            int idx = checked - 4200;
            modeSel[0] = idx == 0 ? -1 : idx - 1;
        });
        box.addView(mg);

        TextView bh = Ui.text(a, "顶部显示/隐藏按钮", 14, dev.nxnative.android.R.color.bn_text, 700);
        LinearLayout.LayoutParams bhp = Ui.fill();
        bhp.topMargin = Ui.dp(a, 12);
        box.addView(bh, bhp);
        int[] btnSel = {hasOwnToggleButton(a, id) ? (toggleButton(a, id) ? 1 : 0) : -1};
        String[] btnOpts = {
                "沿用全局默认（" + (toggleButton(a) ? "已开启" : "已关闭") + "）",
                "开启",
                "关闭"
        };
        RadioGroup bg = new RadioGroup(a);
        for (int i = 0; i < btnOpts.length; i++) {
            RadioButton rb = new RadioButton(a);
            rb.setId(4210 + i);
            rb.setText(btnOpts[i]);
            bg.addView(rb);
        }
        bg.check(4210 + (btnSel[0] < 0 ? 0 : btnSel[0] == 1 ? 1 : 2));
        bg.setOnCheckedChangeListener((gr, checked) -> {
            int idx = checked - 4210;
            btnSel[0] = idx == 0 ? -1 : idx == 1 ? 1 : 0;
        });
        box.addView(bg);

        boolean[] extraOn = {extraSkills(a, id)};
        if (hasExtraSkills(id)) {
            CheckBox eb = new CheckBox(a);
            eb.setText("专属技能快捷键（技能2、必杀1、必杀2、终极技）");
            eb.setChecked(extraOn[0]);
            eb.setOnCheckedChangeListener((v, on) -> extraOn[0] = on);
            LinearLayout.LayoutParams ebp = Ui.fill();
            ebp.topMargin = Ui.dp(a, 12);
            box.addView(eb, ebp);
            box.addView(Ui.small(a, "技能2 = ↑+B，必杀1 = ZL+X，必杀2 = ZL+↑+X，终极技 = ZL+↓+X；每个按钮可独立拖动、缩放、设置透明度和显示状态。"));
        }
        Button perKey = new Button(a); perKey.setText("逐键设置…");
        perKey.setOnClickListener(v -> controlSettingsDialog(a, id, null, again)); box.addView(perKey);
        Button chords = new Button(a); chords.setText("自定义组合键…（" + comboSummary(a, id) + "）");
        chords.setOnClickListener(v -> editCombos(a, id, null, again)); box.addView(chords);

        Ui.sheet(a, "屏幕虚拟按键：" + g.name, box)
                .setPositiveButton("保存", (d, w) -> {
                    mode(a, id, modeSel[0] < 0 ? null : modeSel[0]);
                    toggleButton(a, id, btnSel[0] < 0 ? null : btnSel[0] == 1);
                    if (hasExtraSkills(id)) extraSkills(a, id, extraOn[0]);
                    again.run();
                })
                .setNeutralButton("恢复全局默认", (d, w) -> {
                    revertToGlobal(a, id);
                    again.run();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** Whether GameActivity keeps the newest log lines over the picture once the game draws (off by default; the settings dialog's last box) */
    static boolean showLog(Context c) { return prefs(c).getBoolean("log", false); }

    private void save() {
        SharedPreferences sp = prefs();
        SharedPreferences.Editor e = sp.edit();
        if (titleId != null) {
            e.putBoolean("custom@" + titleId, true)
             .putFloat(gkey(titleId, "opacity"), opacity)
             .putFloat(gkey(titleId, "scale"), scale)
             .putBoolean(gkey(titleId, "haptics"), haptics)
             .putBoolean(gkey(titleId, "floating"), floating)
             .putFloat(gkey(titleId, "look_sens"), lookSens)
             .putBoolean(gkey(titleId, "gestures_on"), gesOn)
             .putString(gkey(titleId, "gestures"), encodeGestures(ges));
        } else {
            e.putFloat("opacity", opacity).putFloat("scale", scale).putBoolean("haptics", haptics).putBoolean("floating", floating).putFloat("look_sens", lookSens)
             .putBoolean("gestures_on", gesOn).putString("gestures", encodeGestures(ges));
        }
        e.commit();
    }
}
