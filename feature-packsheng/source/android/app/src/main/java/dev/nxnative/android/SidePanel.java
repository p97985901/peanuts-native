package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * 游戏内侧边快速面板（性能、显示、控制、通用）。
 */
final class SidePanel extends FrameLayout {
    private final Activity act;
    private final LinearLayout box, tabs;
    private final View sheet;
    private final ScrollView scroll;
    private final Rows rows;
    private TextView fpsNow, lsfgNow;
    private RadioGroup caps;
    private boolean open;
    private final Runnable tick = this::refresh;

    static String[] TAB_NAMES = {"性能", "显示", "控制", "通用"};   // PEANUTS
    private static final int TAB_PERF = 0, TAB_DISPLAY = 1; static int TAB_CONTROLS = 2, TAB_GENERAL = 3;   // PEANUTS
    private int tab = TAB_PERF;
    private static final int FOCUS = 0xFFFFD54F;

    private int confirm = KeyEvent.KEYCODE_BUTTON_B, back = KeyEvent.KEYCODE_BUTTON_A;
    private int heldDir = PadPanel.NONE, stickHeld = PadPanel.NONE, repeats;
    private final Runnable repeat = this::repeatTick;
    private View lit;
    Runnable onOpen;

    interface Rows {
        void controls(LinearLayout box);
        void position(LinearLayout box);
    }

    private static final int ID_SIZE = 5000, ID_TEXT = 5100, ID_FIT = 5200, ID_MAP = 5300, ID_ONE = 5400, ID_RES = 5500, ID_RES_PRESET = 5590, ID_CONSOLE = 5600, ID_LSFG_DLL = 5700, ID_OPT_GROUP = 6000;

    SidePanel(Activity a, Rows rows) {
        super(a);
        act = a;
        this.rows = rows;
        float dp = getResources().getDisplayMetrics().density;
        View scrim = new View(a);
        scrim.setBackgroundColor(0x66000000);
        scrim.setOnClickListener(v -> close());
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(16 * dp);
        box.setPadding(p, p, p, p);
        scroll = new ScrollView(a);
        scroll.addView(box);
        LinearLayout sh = new LinearLayout(a);
        sh.setOrientation(LinearLayout.VERTICAL);
        sh.setBackgroundColor(0xF0202124);
        tabs = new LinearLayout(a);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackgroundColor(0xFF2D2E31);
        sh.addView(tabs, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        sh.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        addView(sh, new LayoutParams(PanelLook.widthPx(Prefs.panelSize(a), dp, a.getResources().getDisplayMetrics().widthPixels), LayoutParams.MATCH_PARENT, Gravity.END));
        sheet = sh;
        InGamePanel.frame(this, sh, tabs, scroll);   // PEANUTS
        dev.peanuts.ingame.Look.focusListener(this, this::focusMoved);   // PEANUTS
        setVisibility(GONE);
    }

    void padButtons(int[] cb) { confirm = cb[0]; back = cb[1]; }

    boolean isOpen() { return open; }
    @Override public boolean isInTouchMode() { return super.isInTouchMode() && !InGamePanel.keyDriven(this); }   // PEANUTS
    Rows rows() { return rows; }   // PEANUTS
    void toggle() { if (open) close(); else open(); }
    void padToggle() { if (open) close(); else { open(); post(this::ensureFocus); } }

    void open() {
        if (open) return;
        if (InGamePanel.instead(this)) return;   // PEANUTS
        open = true;
        if (onOpen != null) onOpen.run();
        box.removeAllViews();
        tab = ModsPanel.opening(this, act, game(), tab);   // PEANUTS
        build();
        look();
        setVisibility(VISIBLE);
        InGamePanel.slideIn(this, sheet);   // PEANUTS
        post(() -> { if (open && !isInTouchMode()) focusFirst(); });
        removeCallbacks(tick);
        refresh();
    }

    void close() {
        if (!open) return;
        open = false;
        heldDir = stickHeld = PadPanel.NONE;
        removeCallbacks(repeat);
        InGamePanel.slideOut(this, sheet, () -> { if (!open) setVisibility(GONE); });   // PEANUTS
    }

    boolean padKey(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK) return false;
        boolean press = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0, up = e.getAction() == KeyEvent.ACTION_UP;
        int dir = PadPanel.ofKey(k);
        if (dir != PadPanel.NONE) { if (press) press(dir); else if (up) release(dir); return true; }
        if (!press) return true;
        if (ModsPanel.padKey(k, findFocus(), confirm)) return true;   // PEANUTS
        boolean lost = findFocus() == null || isInTouchMode();
        if (k == back) InGamePanel.panelBack(this);   // PEANUTS
        else if (k == KeyEvent.KEYCODE_BUTTON_L1 || k == KeyEvent.KEYCODE_BUTTON_R1) { if (lost) ensureFocus(); showTab(PadPanel.tab(tab, k == KeyEvent.KEYCODE_BUTTON_L1 ? -1 : 1, TAB_NAMES.length)); }
        else if (k == confirm || k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) { if (lost) ensureFocus(); else activate(); }
        return true;
    }

    boolean padMotion(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_MOVE) return true;
        int d = PadPanel.stick(e.getAxisValue(MotionEvent.AXIS_HAT_X), e.getAxisValue(MotionEvent.AXIS_HAT_Y), stickHeld);
        if (d == PadPanel.NONE) d = PadPanel.stick(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y), stickHeld);
        if (d != stickHeld) {
            if (stickHeld != PadPanel.NONE) release(stickHeld);
            stickHeld = d;
            if (d != PadPanel.NONE) press(d);
        }
        return true;
    }

    private void press(int dir) {
        if (dir == heldDir) return;
        heldDir = dir;
        repeats = 0;
        move(dir);
        removeCallbacks(repeat);
        postDelayed(repeat, PadPanel.repeatDelay(0));
    }
    private void release(int dir) { if (dir == heldDir) { heldDir = PadPanel.NONE; removeCallbacks(repeat); } }
    private void repeatTick() {
        if (!open || heldDir == PadPanel.NONE) return;
        move(heldDir);
        postDelayed(repeat, PadPanel.repeatDelay(++repeats));
    }

    private void move(int dir) {
        View f = findFocus();
        if (f == null || isInTouchMode()) { ensureFocus(); return; }
        if (dir == PadPanel.LEFT || dir == PadPanel.RIGHT) {
            int code = dir == PadPanel.LEFT ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
            if (f instanceof SeekBar) { f.onKeyDown(code, new KeyEvent(KeyEvent.ACTION_DOWN, code)); return; }
            if (f instanceof RadioButton && f.getParent() instanceof RadioGroup && stepRadio((RadioGroup) f.getParent(), f, dir == PadPanel.RIGHT ? 1 : -1)) return;
        }
        int fd = dir == PadPanel.UP ? View.FOCUS_UP : dir == PadPanel.DOWN ? View.FOCUS_DOWN : dir == PadPanel.LEFT ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
        View n = f.focusSearch(fd);
        if (n != null && inside(n)) n.requestFocus();
        else if (fd == View.FOCUS_UP || fd == View.FOCUS_DOWN) scroll.smoothScrollBy(0, (fd == View.FOCUS_UP ? -1 : 1) * scroll.getHeight() / 3);
    }

    private boolean stepRadio(RadioGroup g, View f, int delta) {
        boolean[] can = new boolean[g.getChildCount()];
        for (int i = 0; i < can.length; i++) { View c = g.getChildAt(i); can[i] = c instanceof RadioButton && c.isEnabled() && c.getVisibility() == VISIBLE; }
        View checked = g.getCheckedRadioButtonId() != View.NO_ID ? g.findViewById(g.getCheckedRadioButtonId()) : null;
        int cur = g.getOrientation() == LinearLayout.VERTICAL && checked != null ? g.indexOfChild(checked) : g.indexOfChild(f);
        int t = PadPanel.step(can, cur, delta);
        if (t == cur) return g.getOrientation() == LinearLayout.VERTICAL;
        View c = g.getChildAt(t);
        c.requestFocus();
        c.performClick();
        return true;
    }

    private void activate() {
        View f = findFocus();
        if (f != null && !(f instanceof SeekBar)) f.performClick();
    }

    private boolean inside(View v) {
        for (Object p = v; p instanceof View; p = ((View) p).getParent()) if (p == sheet) return true;
        return false;
    }

    private void ensureFocus() {
        if (!open) return;
        View f = findFocus();
        if (f != null && !isInTouchMode()) return;
        View t = tabs.getChildAt(tab);
        if (t != null) t.requestFocusFromTouch();
        focusFirst();
    }
    private void focusFirst() {
        java.util.ArrayList<View> l = box.getFocusables(View.FOCUS_FORWARD);
        View f = l.isEmpty() ? tabs.getChildAt(tab) : l.get(0);
        if (f != null) f.requestFocus();
    }

    private void focusMoved(View old, View now) {
        if (lit != null) { lit.setForeground(null); lit = null; }
        if (now == null || !inside(now) || isInTouchMode()) return;
        float dp = getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(0x26FFD54F);
        d.setStroke(Math.round(2.5f * dp), FOCUS);
        d.setCornerRadius(6 * dp);
        now.setForeground(d);
        lit = now;
    }

    private AlertDialog padDialog(AlertDialog d) {
        d.setOnKeyListener((di, k, e) -> {
            if (k != confirm && k != back) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                if (k == back) di.cancel();
                else { d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)); d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)); }
            }
            return true;
        });
        Button no = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (no != null && !isInTouchMode()) no.requestFocus();
        return d;
    }

    private void tabBar() {
        if (InGamePanel.rail(this, tab, this::showTab)) return;   // PEANUTS
        tabs.removeAllViews();
        float dp = getResources().getDisplayMetrics().density;
        int h = Math.max(Math.round(48 * dp), PanelLook.rowPx(Prefs.panelSize(act), dp)), pad = Math.round(4 * dp);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            int k = i;
            boolean on = i == tab;
            TextView t = new TextView(act);
            t.setText(TAB_NAMES[i]);
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(1);
            t.setIncludeFontPadding(false);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            t.setPadding(pad, 0, pad, 0);
            t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            t.setTextColor(on ? 0xFF000000 : 0xFFE8EAED);
            t.setBackgroundColor(on ? FOCUS : 0);
            t.setSelected(on);
            t.setFocusable(true);
            t.setOnClickListener(v -> showTab(k));
            t.setContentDescription(TAB_NAMES[i] + "标签页，第 " + (i + 1) + " / " + TAB_NAMES.length + " 项" + (on ? "，已选中" : ""));
            tabs.addView(t, new LinearLayout.LayoutParams(0, h, 1f));
        }
        TextView x = new TextView(act);
        x.setText("✕");
        x.setGravity(Gravity.CENTER);
        x.setTextSize(18);
        x.setTextColor(0xFFE8EAED);
        x.setFocusable(true);
        x.setOnClickListener(v -> close());
        x.setContentDescription("关闭面板，返回游戏");
        tabs.addView(x, new LinearLayout.LayoutParams(h, h));
        ModsPanel.afterLayout(tabs, this::tabTextSize);   // PEANUTS
    }

    private void tabTextSize() {
        if (tabs.getChildCount() <= TAB_NAMES.length) return;
        float sp = getResources().getDisplayMetrics().scaledDensity, fit = 16;
        android.graphics.Paint p = new android.graphics.Paint();
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(16 * sp);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            TextView t = (TextView) tabs.getChildAt(i);
            int room = t.getWidth() - t.getPaddingLeft() - t.getPaddingRight();
            float w = p.measureText(TAB_NAMES[i]);
            if (room > 0 && w > room) fit = Math.min(fit, 16 * room / w);
        }
        float size = Math.max(10, (float) Math.floor(fit * 2) / 2);
        for (int i = 0; i < TAB_NAMES.length; i++) ((TextView) tabs.getChildAt(i)).setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
    }

    private void showTab(int k) {
        if (!open || k == tab) return;
        tab = k;
        box.removeAllViews();
        build();
        look();
        scroll.scrollTo(0, 0);
        if (!isInTouchMode() && !InGamePanel.railFocused()) focusFirst();   // PEANUTS
        refresh();
    }

    private void look() {
        float dp = getResources().getDisplayMetrics().density;
        int size = Prefs.panelSize(act), w = PanelLook.widthPx(size, dp, getResources().getDisplayMetrics().widthPixels);
        if (sheet.getLayoutParams().width != w) { sheet.getLayoutParams().width = w; sheet.requestLayout(); }
        look(box, PanelLook.textScale(Prefs.panelText(act)), PanelLook.rowPx(size, dp));
        dev.peanuts.ui.PanelPolish.apply(box);   // PEANUTS
        InGamePanel.laid(this, box, tab);   // PEANUTS
    }
    private static void look(View v, float text, int row) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (text != 1f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * text);
            if (v instanceof Button || v instanceof CompoundButton) t.setMinHeight(row);
        } else if (v instanceof SeekBar) v.setMinimumHeight(row);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) look(((ViewGroup) v).getChildAt(i), text, row);
    }

    private void restyle(int focusId) {
        post(() -> {
            if (!open) return;
            int y = scroll.getScrollY();
            box.removeAllViews();
            build();
            look();
            scroll.post(() -> {
                scroll.scrollTo(0, y);
                View f = focusId != 0 ? box.findViewById(focusId) : null;
                if (f != null) f.requestFocus();
            });
            refresh();
        });
    }

    void refreshLsfgDll() { if (open && tab == TAB_PERF) restyle(ID_LSFG_DLL); }   // PEANUTS

    private TextView head(String t) {
        TextView h = new TextView(act);
        h.setText(t);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setTextSize(15);
        h.setPadding(0, Math.round(18 * getResources().getDisplayMetrics().density), 0, 0);
        box.addView(h);
        return h;
    }

    private TextView note(String t) {
        TextView n = new TextView(act);
        n.setText(t);
        n.setTextSize(12);
        n.setTextColor(Color.LTGRAY);
        box.addView(n);
        return n;
    }

    private String game() { return String.valueOf(act.getIntent().getStringExtra("title_id")); }

    private void build() {
        tabBar();
        fpsNow = lsfgNow = null;
        caps = null;
        if (ModsPanel.build(this, act, box, tab)) return;   // PEANUTS
        if (tab == TAB_DISPLAY) { display(); return; }
        if (tab == TAB_CONTROLS) { controls(); return; }
        if (tab == TAB_GENERAL) { general(); return; }

        if (ScreenMode.fixed(game()) == null) {
            head("主机模式");
            RadioGroup cm = new RadioGroup(act);
            for (int k = 0; k < 2; k++) { RadioButton b = new RadioButton(act); b.setId(ID_CONSOLE + k); b.setText(ScreenMode.NAMES[k]); cm.addView(b); }
            cm.check(ID_CONSOLE + ScreenMode.mode(act, game()));
            cm.setOnCheckedChangeListener((gr, id) -> {
                int m = id - ID_CONSOLE;
                ScreenMode.set(act, game(), m);
                if (act instanceof GameActivity && !Native.graphicsModeSet(-1, 1 - m)) Native.note("Console mode: this host cannot change it while the game runs; it applies at the next start");
                restyle(id);
            });
            box.addView(cm);
            note("如实机脱离底座般即时切换，并保存至本游戏设置。部分游戏可能要到下个场景或下次启动时才会更改分辨率。");
        }
        head("帧率上限");
        caps = new RadioGroup(act);
        if (Prefs.limited(game())) {
            int[] choices = FrameRateCaps.menu(), allowed = Prefs.paceOffered(act, game());
            int cur = Prefs.paceCap(act, game()), hz = Prefs.displayMaxHz(act);
            for (int i = 0; i < choices.length; i++) {
                RadioButton b = new RadioButton(act);
                b.setId(3000 + i); b.setText(Prefs.paceLabel(choices[i]));
                b.setEnabled(FrameRateCaps.contains(allowed, choices[i]));
                if (choices[i] == cur) b.setChecked(true);
                caps.addView(b);
            }
            caps.setOnCheckedChangeListener((g, id) -> {
                int v = choices[id - 3000];
                Prefs.fpsCap(act, game(), v);
                boolean startedOwned = act instanceof GameActivity && ((GameActivity)act).gameOwnedAtStart();
                boolean restart = act instanceof GameActivity && ((GameActivity)act).fpsRestartRequired(v);
                if (v != FrameRateCaps.GAME_OWNED && !startedOwned && !restart) {
                    Native.fpsLimitSet(FrameRateCaps.limitRate(v, hz));
                    Profile p = Profile.of(game());
                    if (p != null && p.usesFpsModeTarget()) Native.fpsCapSet(p.fpsModeTarget(FrameRateCaps.onScreen(v, hz)));
                }
                refresh();
            });
        } else {
            int live = Integer.parseInt(Native.fpsCapStatus().split(" ")[0]), cur = live >= 0 ? live : Prefs.fpsCap(act, game());
            if (Prefs.ownRate(act, game())) cur = 0;
            int[] choices = FrameRateCaps.targetMenu();
            for (int i = 0; i < choices.length; i++) {
                int v = choices[i];
                RadioButton b = new RadioButton(act);
                b.setId(2000 + i);
                b.setEnabled(FrameRateCaps.contains(Prefs.offeredCaps(act, game()), v));
                b.setText(v == 0 ? "游戏原生" : v + " fps");
                if (v == cur || v == 0 && cur < 0) b.setChecked(true);
                caps.addView(b);
            }
            caps.setOnCheckedChangeListener((g, id) -> {
                int v = choices[id - 2000];
                Prefs.fpsCap(act, game(), v);
                Native.fpsCapSet(v);
                refresh();
            });
        }
        box.addView(caps);
        if (Prefs.limited(game())) {
            String why = Prefs.screenNote(act, game());
            note((why != null ? why + " " : "") + "切换到或离开“游戏原生”模式需重启游戏后生效。");
        }
        if (Prefs.limited(game()) && Prefs.presentOnly(game())) note(Prefs.PRESENT_ONLY_NOTE);
        if (Prefs.limited(game()) && Prefs.fpsVariant(game())) note(Prefs.FPS_VARIANT_NOTE);
        if (Prefs.paced(game())) {
            android.widget.CheckBox full = new android.widget.CheckBox(act);
            full.setText("低帧率时保持全速运行");
            full.setChecked(Prefs.decouple(act, game()));
            full.setOnCheckedChangeListener((b, on) -> { Prefs.decouple(act, game(), on); Native.decoupleSet(on); });
            box.addView(full);
        }
        if (Prefs.steps(game())) {
            android.widget.CheckBox hold = new android.widget.CheckBox(act);
            hold.setText("锁定 60 帧：不降回 30 fps，不锁帧等待");
            hold.setChecked(Prefs.hold60(act, game()));
            hold.setOnCheckedChangeListener((b, on) -> { Prefs.hold60(act, game(), on); Native.hold60Set(on); });
            box.addView(hold);
        }
        fpsNow = note("");
        boolean simple = Prefs.simpleRes(act, game());
        if (!simple && (Prefs.dlssGame(game()) || GameUpscaler.shown(act, game()))) {
            GameUpscaler.rows(act, game(), box);
            note(dev.peanuts.smooth.DevView.panel(act, act instanceof GameActivity && ((GameActivity) act).live() ? "从下一帧起生效，并保存至本游戏设置（与游戏设置 › 超分缩放同步）。"
                    : "下次启动时生效（本次运行不接受实时修改：DM_CTL 已关闭）。"));   // PEANUTS
        }
        if (Prefs.drsGame(game()) && !simple) {
            TextView drsHead = head("动态分辨率");
            box.addView(DrsSlider.view(act, Prefs.drs(act, game()), drsHead::setText, i -> { Prefs.drs(act, game(), i); Native.drsSet(Prefs.DRS[i][0], Prefs.DRS[i][1]); }));
        }

        optionGroupRows();

        lsfgNow = Lsfg.rows(act, box, "", () -> { Lsfg.push(act); refresh(); });
        if (BuildConfig.NX_LSFG && act instanceof GameActivity) {   // PEANUTS
            GameActivity ga = (GameActivity) act;
            Button dll = row(ID_LSFG_DLL, "Lossless.dll", ga.lsfgImportedInRun() ? "已导入（重启游戏生效）" : Lsfg.find(act) != null ? "已就绪（更换）" : "未导入（点击选择）");
            dll.setContentDescription("导入或更换 Lossless.dll，导入后需重启游戏生效");
            dll.setOnClickListener(v -> ga.pickLosslessDll());
        }

        Profile prof = Profile.of(game());
        if (prof != null) {
            for (Profile.Option opt : prof.options) {
                if (!opt.live) continue;
                android.widget.CheckBox cb = new android.widget.CheckBox(act);
                cb.setText(opt.label);
                cb.setChecked(Prefs.gameOption(act, game(), opt.env));
                cb.setOnCheckedChangeListener((b, on) -> Prefs.gameOption(act, game(), opt.env, on));
                box.addView(cb);
            }
        }
    }

    private void display() {
        resolutionRow();

        picture();

        head("CRT 滤镜");
        CrtFilter.rows(act, box, game());

        head("性能监控浮窗");
        Overlay.rows(act, box, null);
        dev.peanuts.overlay.HudSettings.rows(act, box);   // PEANUTS
    }

    private void controls() {
        playerOneRow();

        head("屏幕虚拟按键");
        rows.controls(box);
        android.widget.CheckBox rum = new android.widget.CheckBox(act);
        rum.setText("震动（游戏震动反馈）");
        rum.setChecked(Prefs.rumble(act, game()));
        rum.setOnCheckedChangeListener((b, on) -> { if (act instanceof GameActivity) ((GameActivity) act).rumble(on); else Prefs.rumble(act, game(), on); });
        box.addView(rum);

        TextView motionHead = head("体感灵敏度");
        box.addView(StepSlider.view(act, "体感灵敏度", Prefs.MOTION_NAMES, Prefs.motionSens(act, game()), "较慢", "较快", motionHead::setText,
                i -> { Prefs.motionSens(act, game(), i); Native.motionSens(Prefs.MOTION_PCT[i] / 100f); }));

        nextStartRows();
    }

    private void cheatRows() {
        if (!(act instanceof GameActivity)) return;
        java.util.List<Cheats.Entry> list = ((GameActivity) act).cheats();
        if (list.isEmpty()) return;
        head(act.getString(R.string.cheats_title));
        note(act.getString(R.string.cheats_caution));
        java.util.Set<String> on = Prefs.cheatsOn(act, game());
        String sec = null;
        for (Cheats.Entry e : list) {
            if (!e.section.equals(sec)) {
                sec = e.section;
                if (!sec.isEmpty()) { TextView s = note(sec); s.setTypeface(Typeface.DEFAULT_BOLD); }
            }
            android.widget.CheckBox b = new android.widget.CheckBox(act);
            b.setText(e.name);
            b.setChecked(on.contains(e.key));
            b.setOnCheckedChangeListener((v, x) -> {
                Prefs.cheatOn(act, game(), e.key, x);
                int r = Native.cheatSet(e.key, x);
                if (r != 1) Native.note("[RED] [nxlaunch] cheat \"" + e.key + "\" " + (x ? "on" : "off") + ": the host did not take it (" + r + (r == 0 ? ": no plain cheat, see the cheats lines above" : r == -1 ? ": no such cheat" : ": not in this host") + ")");
            });
            box.addView(b);
        }
    }

    private void general() {
        note("打开此面板时游戏仍在后台运行；除注明“下次启动时生效”的项外，所有更改均立即生效并保存。");
        panelRows();
        if (!ModsPanel.shows()) cheatRows();   // PEANUTS

        Button pause = new Button(act);
        pause.setText("暂停游戏");
        pause.setOnClickListener(v -> { close(); if (act instanceof GameActivity) ((GameActivity) act).pause(); });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pl.topMargin = Math.round(24 * getResources().getDisplayMetrics().density);
        box.addView(pause, pl);
        android.widget.CheckBox ret = new android.widget.CheckBox(act);
        ret.setText("从后台切回时自动暂停游戏");
        ret.setChecked(Prefs.pauseOnReturn(act, game()));
        ret.setOnCheckedChangeListener((b, on) -> Prefs.pauseOnReturn(act, game(), on));
        box.addView(ret);
        Button stop = new Button(act);
        stop.setText("停止游戏");
        stop.setOnClickListener(v -> padDialog(new AlertDialog.Builder(act).setTitle("停止运行游戏？").setMessage("游戏将直接结束，未保存的进度将会丢失。运行日志会保留以供“分享日志”。")
                .setPositiveButton("停止", (d, w) -> { Native.note("stopped by the user"); ExitWatch.stopped(); dev.peanuts.launch.PlayTime.stopped(act); /* PEANUTS: 强制结束进程会跳过 onDestroy，需在此记录游玩时长与最近运行 */ if (act instanceof GameActivity) ((GameActivity) act).backToFrontend(); android.os.Process.killProcess(android.os.Process.myPid()); })
                .setNegativeButton("继续运行", null).show()));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(24 * getResources().getDisplayMetrics().density);
        box.addView(stop, lp);
        Button done = new Button(act);
        done.setText("返回游戏");
        done.setOnClickListener(v -> close());
        box.addView(done, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void resolutionRow() {
        Profile p = Profile.of(game());
        if (p != null && p.renderCfg()) { renderRows(p); return; }
        if (p == null || !p.hasResolution()) return;
        head("分辨率");
        boolean now = p.resolutionLive() && act instanceof GameActivity;
        java.util.List<ResPresets.Preset> ps = ResPresets.presets(p);
        if (!ps.isEmpty()) {
            String rc = Prefs.resolutionChoice(act, game());
            boolean simple = Prefs.simpleRes(act, game());
            Button pr = row(ID_RES_PRESET, "分辨率", ResPresets.ADVANCED.equals(rc) && simple ? "自定义设置" : ResPresets.label(ps, rc));
            pr.setOnClickListener(v -> {
                String recPreset = Prefs.rec(act, game(), Recommend.RES_PRESET);
                String[] labels = new String[simple ? ps.size() : ps.size() + 1];
                for (int k = 0; k < ps.size(); k++) labels[k] = ResPresets.itemText(ps.get(k), k == 0, ps.get(k).id.equals(recPreset));
                if (!simple) labels[ps.size()] = "高级（供测试用）\n分别设置窗口与 3D 场景分辨率";
                ResPresets.Preset cur0 = ResPresets.of(ps, Prefs.resolutionChoice(act, game()));
                new AlertDialog.Builder(act).setTitle("分辨率").setSingleChoiceItems(labels, cur0 != null ? ps.indexOf(cur0) : simple ? -1 : ps.size(), (d, w) -> {
                    Prefs.resPreset(act, game(), w < ps.size() ? ps.get(w).id : ResPresets.ADVANCED);
                    if (now) {
                        int[] m = p.resolutionLive(Prefs.startWindow(act, game()));
                        if (m != null && !Native.graphicsSet(m)) Native.note("Resolution: this host cannot change the window live; it applies at the next start");
                    }
                    d.dismiss();
                    restyle(ID_RES_PRESET);
                }).setNegativeButton("取消", null).show();
            });
            note(ResPresets.NOTE + " 将保存至本游戏设置（与游戏设置 › 分辨率同步）。");
            if (!ResPresets.ADVANCED.equals(rc) || simple) return;
        }
        String winTitle = ps.isEmpty() ? "游戏分辨率" : "高级 · 窗口";
        String cur = Prefs.gameWindow(act, game());
        String[] modes = p.modes();
        if (modes != null) {
            RadioGroup g = new RadioGroup(act);
            for (int k = 0; k < 2; k++) { RadioButton b = new RadioButton(act); b.setId(ID_RES + 1 + k); b.setText(p.modeLabel(k)); g.addView(b); }
            if (p.modeOf(cur) >= 0) g.check(ID_RES + 1 + p.modeOf(cur));
            g.setOnCheckedChangeListener((gr, id) -> {
                Prefs.gameWindow(act, game(), modes[id - ID_RES - 1]);
                if (!ps.isEmpty()) Prefs.resPreset(act, game(), ResPresets.ADVANCED);
                if (now) {
                    int[] m = p.resolutionLive(Prefs.gameWindow(act, game()));
                    if (m != null && !Native.graphicsSet(m)) Native.note("Game resolution: this host cannot change it live; it applies at the next start");
                }
                restyle(id);
            });
            box.addView(g);
            return;
        }
        Button r = row(ID_RES, winTitle, (Prefs.ownWindow(act, game()) ? "" : "默认 · ") + Prefs.windowName(cur, false));
        r.setOnClickListener(v -> {
            String[] labels = new String[Prefs.WINDOWS.length + 1];
            labels[0] = "默认（" + Prefs.windowName(Prefs.defaultWindow(act, game()), false) + "）";
            { Profile lp = Profile.of(game()); for (int li = 0; li < Prefs.WINDOWS.length; li++) labels[li + 1] = lp != null ? lp.windowLabel(Prefs.WINDOWS[li], Prefs.WINDOW_NAMES[li]) : Prefs.WINDOW_NAMES[li]; }
            int checked = Prefs.ownWindow(act, game()) ? 1 + Math.max(0, java.util.Arrays.asList(Prefs.WINDOWS).indexOf(cur)) : 0;
            new AlertDialog.Builder(act).setTitle(winTitle).setSingleChoiceItems(labels, checked, (d, w) -> {
                Prefs.gameWindow(act, game(), w == 0 ? null : Prefs.WINDOWS[w - 1]);
                if (!ps.isEmpty()) Prefs.resPreset(act, game(), ResPresets.ADVANCED);
                if (now) {
                    int[] m = p.resolutionLive(Prefs.gameWindow(act, game()));
                    if (m != null && !Native.graphicsSet(m)) Native.note("Game resolution: this host cannot change it live; it applies at the next start");
                }
                d.dismiss();
                restyle(ID_RES);
            }).setNegativeButton("取消", null).show();
        });
        note(now ? "立即生效：游戏将在几帧内调整画面大小，并保存至本游戏设置（与游戏设置 › 分辨率同步）。"
                + (p.resolution.contains("/console") ? " 较高分辨率将以底座模式运行游戏。" : "")
                : "将在下次启动时生效（与游戏设置 › 分辨率同步）。");
    }

    private void renderRows(Profile p) {
        boolean now = act instanceof GameActivity;
        Profile.Render cur = Prefs.render(act, p, game()), start = now ? ((GameActivity) act).startRender() : null;
        RenderLabels l = new RenderLabels(act);
        String[] outs = p.renderOutputs();
        java.util.function.BiConsumer<Profile.Render, Integer> pick = (r, focus) -> {
            Prefs.render(act, game(), r);
            int[] live = p.renderLive(cur, r);
            if (now && live != null && !Native.renderSet(live[0], live[1], live[2])) Native.note("Resolution: this host cannot change it live; it applies at the next start");
            restyle(focus);
        };
        head(l.resTitle);
        RadioGroup ro = new RadioGroup(act);
        for (int i = 0; i < outs.length; i++) { RadioButton b = new RadioButton(act); b.setId(ID_RES + 1 + i); b.setText(l.out(p, outs[i])); ro.addView(b); }
        ro.check(ID_RES + 1 + Math.max(0, java.util.Arrays.asList(outs).indexOf(cur.out)));
        ro.setOnCheckedChangeListener((gr, id) -> pick.accept(new Profile.Render(outs[id - ID_RES - 1], cur.pct, cur.quality), id));
        box.addView(ro);
        head(l.upscaleTitle);
        RadioGroup ru = new RadioGroup(act);
        for (int i = 0; i < Profile.RENDER_PCTS.length; i++) { RadioButton b = new RadioButton(act); b.setId(ID_RES + 20 + i); b.setText(l.pct(Profile.RENDER_PCTS[i])); ru.addView(b); }
        ru.check(ID_RES + 20 + Math.max(0, GameSettings.indexOfPct(cur.pct)));
        ru.setOnCheckedChangeListener((gr, id) -> pick.accept(new Profile.Render(cur.out, Profile.RENDER_PCTS[id - ID_RES - 20], cur.quality), id));
        box.addView(ru);
        head(l.gfxTitle);
        RadioGroup rg = new RadioGroup(act);
        for (int i = 0; i < 2; i++) { RadioButton b = new RadioButton(act); b.setId(ID_RES + 40 + i); b.setText(l.gfx[i]); rg.addView(b); }
        rg.check(ID_RES + 40 + (cur.quality ? 0 : 1));
        rg.setOnCheckedChangeListener((gr, id) -> pick.accept(new Profile.Render(cur.out, cur.pct, id == ID_RES + 40), id));
        box.addView(rg);
        if (start != null && p.renderRestartNote(cur, start, null, Prefs.lowRam(act))) note(l.restartNote);
    }

    private void picture() {
        head("画面");
        GameActivity ga = act instanceof GameActivity ? (GameActivity) act : null;
        boolean live = ga != null && ga.live();
        boolean st = live ? ga.runStretch() : Prefs.stretch(act, game());
        int sz = live ? ga.runPictureSize() : Prefs.pictureSize(act, game());
        RadioGroup fit = new RadioGroup(act);
        fit.setOrientation(RadioGroup.HORIZONTAL);
        boolean canFill = GameSettings.fillable(act, game());
        boolean fillRun = ga != null && ga.runFill();
        String[] names = canFill ? new String[] {"适应", "拉伸", "填满"} : new String[] {"适应", "拉伸"};
        for (int i = 0; i < names.length; i++) { RadioButton b = new RadioButton(act); b.setId(ID_FIT + i); b.setText(names[i]); fit.addView(b); }
        fit.check(ID_FIT + (canFill && GameSettings.filling(act, game()) ? 2 : st ? 1 : 0));
        box.addView(fit);
        TextView sl = new TextView(act);
        SeekBar ss = new SeekBar(act);
        ss.setMax(PictureFit.steps());
        ss.setProgress(PictureFit.stepOfSize(sz));
        ss.setKeyProgressIncrement(1);
        Runnable label = () -> sl.setText("画面尺寸 " + PictureFit.sizeOfStep(ss.getProgress()) + "%" + (ss.getProgress() == PictureFit.steps() ? "（全屏）" : ""));
        label.run();
        Runnable send = () -> { if (ga != null) ga.picture(fit.getCheckedRadioButtonId() == ID_FIT + 1, PictureFit.sizeOfStep(ss.getProgress())); };
        TextView fillNow = new TextView(act);
        Runnable fillNote = () -> {
            boolean want = canFill && GameSettings.filling(act, game());
            fillNow.setVisibility(canFill && want != fillRun ? VISIBLE : GONE);
            fillNow.setText(want ? "请重启游戏以启用“填满屏幕”。" : "请重启游戏以退出“填满屏幕”。");
        };
        fit.setOnCheckedChangeListener((g, id) -> {
            if (canFill) {
                if (id == ID_FIT + 2) Prefs.aspect(act, game(), ScreenShape.CHOICE);
                else if (GameSettings.filling(act, game())) Prefs.aspect(act, game(), null);
                fillNote.run();
            }
            send.run();
        });
        ss.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) { label.run(); send.run(); }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        if (canFill) { box.addView(fillNow); fillNote.run(); }
        box.addView(sl);
        box.addView(ss);
        if (canFill) note("“填满”会让游戏直接按当前屏幕比例绘制画面，无拉伸也无黑边，将在下次启动时生效。"
                + (Profile.of(game()).aspectUntested ? " 此游戏尚未实机测试该比例：若出现画面异常或无法启动，改回“适应”即可。" : ""));
        note(dev.peanuts.smooth.DevView.panel(act, live ? "“适应”保持原画面比例，“拉伸”将画面拉满屏幕；小于 100% 时画面缩小并在四周留黑。立即生效并保存至本游戏设置。"
                : "下次启动时生效（本次运行不接受实时修改：DM_CTL 已关闭）。"));   // PEANUTS
        rows.position(box);
    }

    private void optionGroupRows() {
        if (!(act instanceof GameActivity)) return;
        Profile prof = Profile.of(game());
        if (prof == null || prof.optionGroups.isEmpty()) return;
        int n = 0;
        for (Profile.OptionGroup grp : prof.optionGroups) {
            java.util.List<Profile.Option> members = Profile.groupMembers(prof.options, grp.name);
            if (members.isEmpty() || n == 16) continue;
            Profile.Option cur = Profile.groupChoice(prof.options, grp.name, env -> Prefs.gameOption(act, game(), env));
            int base = ID_OPT_GROUP + 16 * n++;
            head(grp.label);
            RadioGroup rg = new RadioGroup(act);
            for (int k = 0; k <= members.size() && k < 16; k++) {
                RadioButton b = new RadioButton(act); b.setId(base + k); b.setText(k == 0 ? "默认" : members.get(k - 1).label); rg.addView(b);
                if (k > 0 && members.get(k - 1) == cur) rg.check(base + k);
            }
            if (cur == null) rg.check(base);
            rg.setOnCheckedChangeListener((gr, id) -> {
                int k = id - base;
                Prefs.gameOptionGroup(act, game(), grp.name, k == 0 ? null : members.get(k - 1).env);
                restyle(id);
            });
            box.addView(rg);
            note("将在下次启动时生效。");
        }
    }

    private void panelRows() {
        head("面板");
        String[] what = {"面板大小", "文字大小"};
        int[] ids = {ID_SIZE, ID_TEXT}, cur = {Prefs.panelSize(act), Prefs.panelText(act)};
        for (int k = 0; k < 2; k++) {
            TextView l = new TextView(act); l.setText(what[k]); box.addView(l);
            RadioGroup g = new RadioGroup(act);
            g.setOrientation(RadioGroup.HORIZONTAL);
            for (int i = 0; i < PanelLook.NAMES.length; i++) { RadioButton b = new RadioButton(act); b.setId(ids[k] + i); b.setText(PanelLook.NAMES[i]); g.addView(b); }
            g.check(ids[k] + cur[k]);
            int base = ids[k];
            g.setOnCheckedChangeListener((gr, id) -> {
                if (base == ID_SIZE) Prefs.panelSize(act, id - base); else Prefs.panelText(act, id - base);
                restyle(id);
            });
            box.addView(g);
        }
    }

    private void nextStartRows() {
        if (!(act instanceof GameActivity)) return;
        GameActivity ga = (GameActivity) act;
        head("下次启动时生效");
        Profile prof = Profile.of(game());
        if (prof != null && !prof.options.isEmpty()) {
            for (Profile.Option opt : prof.options) {
                if (opt.live) continue;
                if (!opt.group.isEmpty()) continue;
                android.widget.CheckBox cb = new android.widget.CheckBox(act);
                cb.setText(opt.label);
                Profile.Option source = Profile.findImpliedBy(prof.options, opt, env -> Prefs.gameOption(act, game(), env));
                if (source != null) {
                    cb.setChecked(true);
                    cb.setEnabled(false);
                } else {
                    cb.setChecked(Prefs.gameOption(act, game(), opt.env));
                    cb.setOnCheckedChangeListener((b, on) -> {
                        Prefs.gameOption(act, game(), opt.env, on);
                        if (opt.hasImplies()) build();
                    });
                }
                box.addView(cb);
            }
        }
        String sum = PadMapUi.label(act, game());
        Button map = row(ID_MAP, "按键映射", sum);
        map.setContentDescription("按键映射：" + sum + "，下次启动时生效");
        map.setOnClickListener(v -> PadMapUi.forGame(act, ga.game(), () -> restyle(ID_MAP)));
    }

    private Button row(int id, String label, String value) {
        Button map = new Button(act);
        map.setId(id);
        map.setAllCaps(false);
        TypedValue bg = new TypedValue();
        act.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, bg, true);
        map.setBackgroundResource(bg.resourceId);
        map.setStateListAnimator(null);
        map.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        map.setTextColor(new TextView(act).getTextColors());
        map.setTextSize(14);
        map.setSingleLine(true);
        map.setEllipsize(android.text.TextUtils.TruncateAt.END);
        map.setMinWidth(0);
        map.setMinimumWidth(0);
        int pv = Math.round(4 * getResources().getDisplayMetrics().density);
        map.setPadding(0, pv, 0, pv);
        android.text.SpannableStringBuilder t = new android.text.SpannableStringBuilder(label + "  ");
        int from = t.length();
        t.append(value).append("  ›");
        t.setSpan(new android.text.style.ForegroundColorSpan(Color.LTGRAY), from, t.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        map.setText(t);
        box.addView(map, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return map;
    }

    private void playerOneRow() {
        if (!(act instanceof GameActivity)) return;
        GameActivity ga = (GameActivity) act;
        java.util.List<PadOrder.Pad> pads = ga.gamepads();
        if (pads.isEmpty()) return;
        head("控制器");
        PadOrder.Pad one = ga.playerOne();
        String chosen = Prefs.padFirst(act);
        Button b = row(ID_ONE, "玩家 1", (one != null ? one.name : "无") + (chosen.isEmpty() ? "（自动）" : ""));
        b.setOnClickListener(v -> {
            String[] names = new String[pads.size() + 1];
            names[0] = "自动";
            int checked = 0;
            for (int i = 0; i < pads.size(); i++) { names[i + 1] = pads.get(i).name; if (!chosen.isEmpty() && chosen.equals(pads.get(i).key)) checked = i + 1; }
            padDialog(new AlertDialog.Builder(act).setTitle("玩家 1").setSingleChoiceItems(names, checked, (d, w) -> {
                ga.choosePlayerOne(w == 0 ? "" : pads.get(w - 1).key);
                d.dismiss();
                restyle(ID_ONE);
            }).setNegativeButton("取消", null).show());
        });
    }

    private void refresh() {
        if (!open || tab != TAB_PERF) return;
        String[] f = Native.fpsCapStatus().split(" ");
        int cap = Integer.parseInt(f[0]), rates = Integer.parseInt(f[1]), now = Integer.parseInt(f[2]);
        if (Prefs.limited(game())) {
            int chosen = Prefs.paceCap(act, game()), held = f.length > 3 ? Integer.parseInt(f[3]) : 0;
            boolean other = now > 0 && chosen > 0 && held > 0 && 60 % chosen != 0 && held < chosen;
            boolean startedOwned = act instanceof GameActivity && ((GameActivity)act).gameOwnedAtStart();
            boolean restart = act instanceof GameActivity ? ((GameActivity)act).fpsRestartRequired(chosen) : (chosen == FrameRateCaps.GAME_OWNED) != startedOwned;
            String runs = Prefs.screenRunsNote(act, game());
            boolean heat = f.length > 4 && f[4].equals("1");
            fpsNow.setVisibility(heat || restart || other || runs != null ? VISIBLE : GONE);
            if (heat) fpsNow.setText(Prefs.HEAT_TEXT);
            else if (restart) fpsNow.setText("请重启游戏以应用 " + Prefs.paceLabel(chosen) + "。");
            else if (other) fpsNow.setText("本游戏按整帧推进：" + chosen + " fps 将以 " + held + " fps 全速运行。");
            else if (runs != null) fpsNow.setText(runs);
        } else {
            int[] choices = FrameRateCaps.targetMenu(), offered = Prefs.offeredCaps(act, game(), cap >= 0 && now > 0 ? rates : -1);
            for (int i = 0; i < choices.length; i++) {
                int v = choices[i];
                caps.getChildAt(i).setEnabled(v == 0 || cap >= 0 && FrameRateCaps.contains(offered, v));
            }
            boolean own = cap >= 0 && rates == 0 && now > 0;
            caps.setVisibility(VISIBLE);
            if (cap >= 0 && now > 0) { Prefs.ownRate(act, game(), own); Prefs.hostRates(act, game(), rates); }
            String s = cap < 0 ? "当前构建不包含帧率上限功能。"
                    : now <= 0 ? "正在启动…"
                    : own ? "本游戏使用自身内建帧率控制。"
                    : "当前 " + now + " fps" + (cap > 0 ? "，上限 " + cap : "，游戏原生上限") + "。" + (f.length > 4 && f[4].equals("1") ? " " + Prefs.HEAT_TEXT : "");
            fpsNow.setText(dev.peanuts.smooth.DevView.panel(act, s));   // PEANUTS
        }
        if (lsfgNow != null) { String st = Native.frameGenStatus(); int sp = st.indexOf(' '); lsfgNow.setText(dev.peanuts.smooth.DevView.frameGen(act, st, "当前：" + (sp > 0 ? st.substring(sp + 1) : st))); }   // PEANUTS
        removeCallbacks(tick);
        postDelayed(tick, 500);
    }
}
