package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import dev.peanuts.GameNames;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The launcher. Two pages in one activity (so every picker's result comes back here): Home, the short path to playing (pick your dump, prepare it, Play), and Settings
 * (the defaults of every game, GPU driver, folders, the Readiness check, the self-test, logs, the build), opened with the gear in Home's header; Back returns to Home.
 * <p>
 * Home: the All files access card while it is missing, a game being prepared (Ondevice: shown while there is a job), then the games, each a square tile (TileGrid) with its letter or icon, name,
 * state chip and warning badge, no button: a tap opens the game's page (GameSettings: its settings, saves, folders, Prepare again, removal; Play in its header);
 * a state that needs an action (Prepare, Pick it again) is done by tapping its chip. A controller works as in the in-game panel (PadFocus). With no game, a single card says what to do and has Add game. "Add game" takes a dump folder or .nup of any game this APK has a profile for
 * (Profile: one host per game), or a folder that holds several (all added, one summary: addAll): the best pack PackFind finds (the picked pack folder, the app's,
 * beside the game, &lt;id&gt;-work/&lt;any&gt; up to three folders above it) is used when it fits or only needs the automatic shader update, else the app offers to
 * prepare one on the phone (or a card with Prepare, from a folder of games). A game without a profile in this APK is refused with a sentence (Profile.missing),
 * never started.
 * <p>
 * Each page sits in one ScrollView over the drifting bananas, so it scrolls on any screen (the folded phone's outer display, landscape, a split window), at a
 * readable width, centered on a wide window. The activity handles rotation itself (configChanges), so a size change builds the page again (onConfigurationChanged).
 */
public final class MainActivity extends Activity {
    private static final int PICK_GAME = 1, PICK_PACK = 2, PICK_DLL = 3, PICK_DRIVER = 4, PICK_NUP = 5, PICK_NUP_HERE = 6;

    private final List<Game> games = new ArrayList<>();
    private LinearLayout gameBox;   // the game cards (refresh)
    private BananaBackgroundView bananas;   // the drifting bananas behind the screen
    private TextView poppedText;   // Settings › About: "Bananas Popped: n" (null when Settings is not shown)
    private Ui.Setting overlayRow, resRow, capRow, upsRow, sharpRow, drsRow, lsfgRow, gpuRow, updateRow, timeRow;
    private boolean resumed, settingsPage;
    private boolean advancedOpen;   // the Advanced page (AdvancedPage) is open over Settings or a game's page
    private String advancedTitleId, advancedName;   // its game (null: Settings' page for every game)
    private Game settingsGame;   // the game whose settings page shows (GameSettings), else null
    private boolean merged;   // the list's duplicates were merged (Game.collapse) since this activity started
    private boolean reopenFrameGen;
    private File pendingGame;   // a game folder (or .nup) waiting for its pack folder
    private String pendingId;
    private File pendingPackPick;   // the pack folder the user just picked (remembered in Prefs once it is accepted)

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Auth.requireGate(this, getIntent())) { finish(); return; }
        dev.peanuts.StartupLog.log("main", "onCreate saved=" + (saved != null));
        Prefs.dropXboxSwap(this);   // PEANUTS: Xbox button label swap removed
        if (saved != null) settingsPage = saved.getBoolean("settings");
        if (saved != null && saved.getString("game_settings") != null)   // a fold or unfold makes the activity again: the game's settings page stays open
            for (Game g : Game.load(this)) if (g.gameDir.equals(saved.getString("game_settings"))) { settingsGame = g; break; }
        FrameLayout frame = new FrameLayout(this);
        bananas = new BananaBackgroundView(this);
        frame.addView(bananas, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bananas.setOnPop(() -> {   // a popped banana: counted, a light tick, and Settings' counter if it shows
            long n = Prefs.addBananaPopped(this);
            bananas.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
            if (poppedText != null) poppedText.setText(poppedLine(n));
        });
        dev.peanuts.ui.BottomScreen.onPop(this, () -> { long n = Prefs.addBananaPopped(this); if (poppedText != null) poppedText.setText(poppedLine(n)); });   // PEANUTS: a peanut popped on the bottom screen counts as these do (dev.peanuts.ui.BottomPanel; its own tick)
        setContentView(frame);
        PadFocus.watch(getWindow());   // a controller: the focus frame (PadFocus)
        build();
        if (!onHome()) dev.peanuts.ui.PagePlace.restore(saved, pageScroll());   // PEANUTS: made again (a fold, dark mode, Android ended the process): the page where it was (dev.peanuts.ui.PagePlace)
        if (saved == null) { setIntent(gated(getIntent())); fromIntent(getIntent()); if (!dev.peanuts.GameReturn.back(this, getIntent())) dev.peanuts.users.WhoPlaysActivity.appOpened(this, getIntent()); /* PEANUTS: Home made anew by the app's icon while a game runs (GameReturn); else, opened by the icon, "Who's playing?" first with two users or more (dev.peanuts.users) */ }   // start() reads no_pause from getIntent() too
        GpuGl.probe(this, () -> { if (!isFinishing() && settingsGame != null) gameSettingsAgain(); });   // the GPU's name and, before any readiness check, the system driver's facts for the recommendations
        Updater.onStart(this);   // the release app: a newer release on GitHub opens the update popup (once per process start: not on a resume or a rotation)
        Notice.start(this);   // PEANUTS: 登录后的后台公告 (0.1.24): fetch api.php?action=notice off the UI thread, shown from onResume when it has landed
        dev.peanuts.ctl.Ctl.attach(this);   // PEANUTS: control commands that waited for this screen run now (they come from dev.peanuts.ctl's own queue, never from this intent)
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("settings", settingsPage);
        if (settingsGame != null) out.putString("game_settings", settingsGame.gameDir);
        if (!onHome()) dev.peanuts.ui.PagePlace.save(out, pageScroll(), advancedOpen);   // PEANUTS: the page's scroll position and focused row (dev.peanuts.ui.PagePlace)
    }

    /** Rotation, a window resize: the same page again */
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        int y = settingsGame != null ? scrollY() : 0;
        dev.peanuts.ui.PagePlace place = onHome() ? null : dev.peanuts.ui.PagePlace.of(pageScroll());   // PEANUTS: Settings and Advanced keep their place too, and every page its focused row (dev.peanuts.ui.PagePlace)
        build();
        if (settingsGame != null) scrollTo(y);
        if (place != null) place.restore(pageScroll());   // PEANUTS
        if (resumed) { onResumeViews(); if (onHome()) Ondevice.resume(this); }
    }

    /** Home shows (not Settings, not a game's settings page) */
    private boolean onHome() { return !settingsPage && settingsGame == null; }

    /** Home ↔ Settings */
    /** The Advanced page in place of the current one (AdvancedPage); Back returns to it */
    void openAdvanced(String titleId, String name) {
        advancedOpen = true;
        advancedTitleId = titleId;
        advancedName = name;
        dev.peanuts.ui.PagePlace.cover(pageScroll());   // PEANUTS: where the page under Advanced is, for Back (dev.peanuts.ui.PagePlace)
        build();
    }

    private void closeAdvanced() {
        advancedOpen = false;
        build();
        dev.peanuts.ui.PagePlace.uncover(pageScroll());   // PEANUTS: the page back where it was when Advanced opened
        if (resumed) onResumeViews();
    }

    private void page(boolean settings) {
        advancedOpen = false;
        if (settingsPage == settings && settingsGame == null) return;
        settingsPage = settings;
        settingsGame = null;
        if (settings) Ondevice.pause(this);   // its card is on Home only: no updates while Settings shows
        build();
        if (resumed) { onResumeViews(); if (!settings) Ondevice.resume(this); }
    }

    /** A game's settings page (a tap on its tile, GameSettings): a full page in place of Home; Back returns to Home */
    void gameSettings(Game g) {
        advancedOpen = false;
        settingsGame = g;
        settingsPage = false;
        Ondevice.pause(this);
        build();
        dev.peanuts.ui.Feel.page(pageRoot(), 0);   // PEANUTS: the page enters (not when it is built again after a choice: gameSettingsAgain)
        if (resumed) onResumeViews();
    }

    /** The game's settings page again, scrolled where it was, while it still shows titleId: a check read off the main thread came back (GameSettings.shaderUpdateCard) */
    void gameSettingsAgainFor(String titleId) {
        if (!isFinishing() && settingsGame != null && settingsGame.titleId.equals(titleId)) gameSettingsAgain();
    }

    /** The game's settings page again after a choice changed its rows, scrolled where it was */
    private void gameSettingsAgain() {
        if (settingsGame == null) return;
        int y = scrollY();
        View f = getCurrentFocus();
        int at = f == null ? -1 : PadFocus.focusables(pageRoot()).indexOf(f);   // a controller's focus stays on the same row after the page is built again
        build();
        scrollTo(y);
        if (at >= 0 && !pageRoot().isInTouchMode()) pageRoot().post(() -> { java.util.ArrayList<View> l = PadFocus.focusables(pageRoot()); if (at < l.size()) l.get(at).requestFocus(); });
    }

    private View pageRoot() { return bananas.getParent() instanceof View ? (View) bananas.getParent() : bananas; }

    /** Controller shortcuts for Home and settings pages. Android handles focus and activation. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        // PEANUTS begin: handle Home's Settings shortcut before dispatching to the focused view
        if (k == KeyEvent.KEYCODE_BUTTON_X && !settingsPage && settingsGame == null && !advancedOpen) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) page(true);
            return true;
        }
        // PEANUTS end
        if (PadFocus.isBack(k) && (settingsPage || settingsGame != null || advancedOpen)) {
            if (e.getAction() == KeyEvent.ACTION_UP) onBackPressed();
            return true;
        }
        int step = PadFocus.tabStep(k);
        if (step != 0 && settingsGame != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && GameSettings.stepTab(settingsGame, step)) gameSettingsTop();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** The game's page at its top (another tab) */
    void gameSettingsTop() { if (settingsGame != null) dev.peanuts.ui.Feel.tab(pageRoot(), 2, this::build); }   // PEANUTS: was build(); a tab's tap and L1 / R1 click, and what is under the header and the tabs (children 0 and 1, GameSettings.build) enters

    /** The page's ScrollView (Ui.page: the first view above the bananas) */
    private android.widget.ScrollView pageScroll() {
        FrameLayout frame = (FrameLayout) bananas.getParent();
        return frame.getChildCount() > 1 && frame.getChildAt(1) instanceof android.widget.ScrollView ? (android.widget.ScrollView) frame.getChildAt(1) : null;
    }
    private int scrollY() { android.widget.ScrollView s = pageScroll(); return s == null ? 0 : s.getScrollY(); }
    private void scrollTo(int y) { android.widget.ScrollView s = pageScroll(); if (s != null && y > 0) s.post(() -> s.scrollTo(0, y)); }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (ReleasePage.back(this)) return;   // the release page over Home
        if (dev.peanuts.ui.SettingsPage.onBack(this)) return;   // PEANUTS: a tablet's Settings: from a section's page back to the tiles of the sections (dev.peanuts.ui.SettingsPage)
        if (advancedOpen) closeAdvanced();
        else if (settingsPage || settingsGame != null) page(false);
        else super.onBackPressed();
    }

    /** (Re)builds the current page above the bananas (Ui.page: the same gutter, width and header spacing as every screen; a game's settings page wider on a wide window, for its rail) */
    private void build() {
        FrameLayout frame = (FrameLayout) bananas.getParent();
        while (frame.getChildCount() > 1) frame.removeViewAt(1);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        LinearLayout content = Ui.page(this, frame, settingsGame != null && !advancedOpen && wide ? 1040 : 900);   // PEANUTS: four covers per row on a handheld (upstream: 640)
        poppedText = null;
        if (settingsGame != null) for (Game x : Game.load(this)) if (x.gameDir.equals(settingsGame.gameDir)) { settingsGame = x; break; }   // its folders as they are now (Folders, Import pack)
        if (advancedOpen) { gameBox = null; overlayRow = null; AdvancedPage.build(this, content, advancedTitleId, advancedName, this::closeAdvanced); }
        else if (settingsGame != null) { gameBox = null; overlayRow = null; GameSettings.build(this, content, settingsGame, this::gameSettingsAgain, () -> page(false)); }
        else if (settingsPage) buildSettings(content);
        else if (dev.peanuts.ui.BuildsPage.lay(this, content)) { gameBox = null; overlayRow = null; }   // PEANUTS: the Builds page in Home's place while it is open (dev.peanuts.ui.BuildsPage)
        else buildHome(content);
        bananaTaps(frame);
        if (settingsGame != null || settingsPage || advancedOpen) frame.post(() -> {   // a controller (not touch mode): the focus starts on the page's selected tab, else its first row (Home: refresh puts it on the first tile)
            if (frame.isInTouchMode() || getCurrentFocus() != null && frame.hasFocus()) return;
            View v = PadFocus.first(PadFocus.focusables(frame));
            if (v != null) v.requestFocus();
        });
        dev.peanuts.ctl.Ctl.screen();   // PEANUTS: the control interface's status file names the page that shows
    }

    /**
     * A tap on the page where nothing is (no button, no card, no text row with a background) pops the banana behind it (BananaBackgroundView.popAt). The page's
     * ScrollView gets only the touches no child took, and this never takes one: scrolling goes on, and a drag is not a tap.
     */
    private void bananaTaps(FrameLayout frame) {
        android.widget.ScrollView scroll = pageScroll();
        if (scroll == null) return;
        final float slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        final float[] down = new float[3];   // x, y, whether a tap may still follow (1)
        scroll.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    down[0] = e.getX(); down[1] = e.getY(); down[2] = emptyAt(scroll, e.getX(), e.getY()) ? 1 : 0;
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (Math.abs(e.getX() - down[0]) > slop || Math.abs(e.getY() - down[1]) > slop) down[2] = 0;
                    break;
                case android.view.MotionEvent.ACTION_UP:
                    if (down[2] == 1 && e.getEventTime() - e.getDownTime() < android.view.ViewConfiguration.getLongPressTimeout()) bananas.popAt(e.getX(), e.getY());
                    down[2] = 0;
                    break;
                default:
                    down[2] = 0;
            }
            return false;
        });
    }

    /** No view with a background (a card, a row, a button) is at this point of the scroll view: the bananas show there */
    private static boolean emptyAt(ViewGroup root, float x, float y) {
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View c = root.getChildAt(i);
            float cx = x + root.getScrollX() - c.getLeft(), cy = y + root.getScrollY() - c.getTop();
            if (cx < 0 || cy < 0 || cx >= c.getWidth() || cy >= c.getHeight() || c.getVisibility() != View.VISIBLE) continue;
            if (c.getBackground() != null) return false;
            if (c instanceof ViewGroup && !emptyAt((ViewGroup) c, cx, cy)) return false;
        }
        return true;
    }

    /** PEANUTS: the count Peanuts' About shows (dev.peanuts.ui.Cracked, made from these taps), in its words: upstream's line said "Bananas Popped" (n: the taps, now in it) */
    private String poppedLine(long n) { return "花生已剥开：" + java.text.NumberFormat.getIntegerInstance().format(dev.peanuts.ui.Cracked.total(this)); }

    /** The player wiki (its pages are written and kept up to date on the project's site, so the app links to it and keeps no copy) */
    static final String WIKI_URL = "https://hs.xzbbk.cn/";   // PEANUTS: 0.1.24: the project's own site (常见问题入口; upstream: this fork's FAQ on GitHub)

    // PEANUTS begin: Home header actions share their icon and caption style
    private View headerButtons() {
        LinearLayout row = Ui.row(this);
        row.setGravity(android.view.Gravity.TOP);
        row.addView(dev.peanuts.ui.Library.headerAction(this, R.drawable.ic_wiki, "常见问题",
                "常见问题", null, v -> openLink(WIKI_URL)));
        View settings = dev.peanuts.ui.Library.headerAction(this, R.drawable.ic_settings, "设置",
                "设置 (X)", dev.peanuts.ui.BottomScreen.settingsGlyph(this, 14), v -> page(true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(Ui.dp(this, 10));
        row.addView(settings, lp);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.setMarginStart(Ui.dp(this, 10));
        row.addView(dev.peanuts.users.ProfileButton.make(this, () -> page(true)), mp);   // the user playing now, with two users or more: Profile and switching (dev.peanuts.users)
        return row;
    }
    // PEANUTS end

    private void buildHome(LinearLayout content) {
        overlayRow = null;
        // PEANUTS begin: "Screens off" left of upstream's header buttons (the wiki, Settings), shown only while a build runs (dev.peanuts.ui.Library.screensOffButton);
        // before them the library's Find, Sort, View and Build all (dev.peanuts.ui.Library.headerTools; on a phone held upright they are the dock's)
        LinearLayout trailing = new LinearLayout(this);
        trailing.setOrientation(LinearLayout.HORIZONTAL);
        trailing.setGravity(android.view.Gravity.TOP);   // as headerButtons' own row: the wiki's label hangs below its button
        trailing.addView(dev.peanuts.ui.Library.headerTools(this));
        LinearLayout.LayoutParams sop = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sop.setMarginEnd(Ui.dp(this, 12));
        trailing.addView(dev.peanuts.ui.Library.screensOffButton(this), sop);
        trailing.addView(headerButtons());
        // PEANUTS end
        content.addView(dev.peanuts.ui.Library.homeHeader(Ui.header(this, Ui.badge(this, 44), getString(R.string.app_name), Prefs.buildId(), trailing)));   // the build identifier under the title (Prefs.buildId, the part of the overlay's build tag after the app's name), so a screenshot of Home names its build; Settings › About has the full tag   // PEANUTS: rebrand; homeHeader: the build line is no focus stop
        dev.peanuts.ui.BottomScreen.home(this, () -> page(true));   // PEANUTS: bottom screen (dev.peanuts.ui.BottomScreen)
        Ondevice.attach(this, content, content.getChildCount());   // a game being prepared and its progress (hidden when there is none)
        fixGap(content, Ui.GAP);
        gameBox = new LinearLayout(this);
        gameBox.setOrientation(LinearLayout.VERTICAL);
        Ui.add(content, gameBox, 16);
        refresh();
    }

    /** The Ondevice card is added without a margin: give it the cards' gap */
    private void fixGap(LinearLayout col, int gapDp) {
        for (int k = 1; k < col.getChildCount(); k++) {
            View v = col.getChildAt(k);
            ViewGroup.LayoutParams p = v.getLayoutParams();
            if (p instanceof LinearLayout.LayoutParams && ((LinearLayout.LayoutParams) p).topMargin == 0) ((LinearLayout.LayoutParams) p).topMargin = dp(gapDp);
        }
    }

    // ---- Settings page ----

    private void buildSettings(LinearLayout content) {
        gameBox = null;
        content.addView(Ui.header(this, Ui.back(this, v -> page(false)), "设置", null));

        dev.peanuts.ui.LibrarySettings.add(this, content);   // PEANUTS: Settings › Library (folders, keys, fonts, rescan, the companions catalog)
        Ui.add(content, Ui.section(this, "更新"), 16);
        LinearLayout upd = settingsCard(content);
        updateRow = new Ui.Setting(this, "🔄", "检查更新", v -> Updater.checkNow(this)).chevron(this);
        upd.addView(updateRow.view);
        upd.addView(new Ui.Setting(this, "📖", "常见问题", v -> openLink(WIKI_URL)).chevron(this)   // PEANUTS
                .value("构建、游玩、更新及故障排查说明（将在浏览器中打开）").view);   // PEANUTS

        Ui.add(content, Ui.section(this, "显示"), Ui.SECTION_GAP);
        LinearLayout play = settingsCard(content);
        Ui.add(content, Ui.section(this, "控制"), Ui.SECTION_GAP);
        LinearLayout ctl = settingsCard(content);
        Ui.add(content, Ui.section(this, "性能与画面"), Ui.SECTION_GAP);
        LinearLayout perf = settingsCard(content);
        overlayRow = new Ui.Setting(this, "👀", "性能监控浮窗", v -> overlayItems())
                .toggle(this, Prefs.overlay(this), (b, on) -> { Prefs.overlay(this, on); refreshSettings(); });
        play.addView(overlayRow.view);
        Ui.Setting touch = new Ui.Setting(this, "🎮", "屏幕虚拟按键", null).chevron(this);
        touch.view.setOnClickListener(v -> new PadFocus.Builder(this).setTitle("屏幕虚拟按键（全局默认）")
                .setSingleChoiceItems(TouchControls.MODE_NAMES, TouchControls.mode(this), (d, w) -> { TouchControls.mode(this, w); touch.value(touchLabel(w)); d.dismiss(); })
                .setNeutralButton("重置全局布局", (d, w) -> { TouchControls.resetGlobalLayout(this); Toast.makeText(this, "已恢复全局默认虚拟按键布局", Toast.LENGTH_SHORT).show(); })
                .setNegativeButton("取消", null).show());
        touch.value(touchLabel(TouchControls.mode(this)));
        ctl.addView(touch.view);
        ctl.addView(new Ui.Setting(this, "🔘", "逐键设置", v -> TouchControls.controlSettingsDialog(this, null, null, this::refreshSettings))
                .value("独立控制每个虚拟按键的显示、大小、透明度和位置").chevron(this).view);
        ctl.addView(new Ui.Setting(this, "✚", "自定义组合键", v -> TouchControls.editCombos(this, null, null, this::refreshSettings))
                .value(TouchControls.comboSummary(this, null) + " · 多键同时按下与释放").chevron(this).view);
        Ui.Setting rot = new Ui.Setting(this, "🔄", "屏幕旋转", null).chevron(this);
        rot.view.setOnClickListener(v -> new PadFocus.Builder(this).setTitle("屏幕旋转")
                .setSingleChoiceItems(Prefs.ROTATION_NAMES, Prefs.rotationAuto(this) ? 1 : 0, (d, w) -> { Prefs.rotationAuto(this, w == 1); rot.value(rotationLabel(w == 1)); d.dismiss(); })
                .setNegativeButton("取消", null).show());
        rot.value(rotationLabel(Prefs.rotationAuto(this)));
        play.addView(rot.view);
        ctl.addView(new Ui.Setting(this, "🔘", "显示/隐藏按钮", null).toggle(this, TouchControls.toggleButton(this), (b, on) -> TouchControls.toggleButton(this, on))
                .value("游戏屏幕上方的显示或隐藏虚拟按键小按钮").view);
        Ui.Setting padPanel = new Ui.Setting(this, "🎛️", "手柄呼出游戏内面板", null).chevron(this);
        padPanel.view.setOnClickListener(v -> new PadFocus.Builder(this).setTitle("使用手柄呼出游戏内面板")
                .setSingleChoiceItems(PadPanel.OPEN_NAMES, Prefs.panelPad(this), (d, w) -> { Prefs.panelPad(this, w); padPanel.value(padPanelLabel(w)); d.dismiss(); })
                .setNegativeButton("取消", null).show());
        padPanel.value(padPanelLabel(Prefs.panelPad(this)));
        ctl.addView(padPanel.view);
        resRow = new Ui.Setting(this, "🖼️", "分辨率", v -> gameRes()).chevron(this);
        perf.addView(resRow.view);
        if (!Profile.anyResolution()) resRow.view.setVisibility(View.GONE);
        capRow = new Ui.Setting(this, "⏱️", "帧率上限", v -> fpsCap()).chevron(this);
        perf.addView(capRow.view);
        perf.addView(ScreenMode.defaultRow(this).view);   // PEANUTS
        perf.addView(ResScale.defaultRow(this).view);   // PEANUTS
        ctl.addView(new Ui.Setting(this, "📳", "震动", null).toggle(this, Prefs.rumble(this), (b, on) -> Prefs.rumbleDefault(this, on))
                .value("触发手柄震动，未接手柄时由手机马达震动").view);
        perf.addView(new Ui.Setting(this, "🚀", "使用大核", null).toggle(this, Prefs.pinThreads(this), (b, on) -> Prefs.pinThreadsDefault(this, on))
                .value("尽量将高负载线程避开小核心").view);
        Ui.Setting padMap = new Ui.Setting(this, "🕹️", "按键映射", null).chevron(this);
        padMap.view.setOnClickListener(v -> PadMapUi.forDefault(this, () -> padMap.value(PadMapUi.label(this, null))));
        padMap.value(PadMapUi.label(this, null));
        ctl.addView(padMap.view);
        upsRow = new Ui.Setting(this, "🔍", "超分缩放", v -> pick("超分缩放", GameUpscaler.MODES, GameUpscaler.mode(this), w -> GameUpscaler.modeDefault(this, w))).chevron(this);
        perf.addView(upsRow.view);
        sharpRow = new Ui.Setting(this, "✨", "FSR 锐度", v -> pick("FSR 锐度", GameUpscaler.SHARP_NAMES, GameUpscaler.sharpIndex(GameUpscaler.sharp(this)),
                w -> GameUpscaler.sharpDefault(this, GameUpscaler.SHARPS[w]))).chevron(this);
        perf.addView(sharpRow.view);
        Ui.Setting crt = new Ui.Setting(this, "📼", "CRT 滤镜", null).chevron(this);   // PEANUTS
        crt.view.setOnClickListener(v -> new PadFocus.Builder(this).setTitle("CRT 滤镜")
                .setSingleChoiceItems(CrtFilter.MODES, CrtFilter.mode(this), (d, w) -> { CrtFilter.modeDefault(this, w); crt.value(CrtFilter.label(w)); d.dismiss(); })
                .setNegativeButton("取消", null).show());
        crt.value(CrtFilter.label(CrtFilter.mode(this)));
        perf.addView(crt.view);
        if (dev.peanuts.CompanionCrt.supported())   // PEANUTS: 副屏双屏伴侣页面也同步应用 CRT 滤镜（dev.peanuts.CompanionCrt；Android 13 及以上）
            perf.addView(new Ui.Setting(this, "🖥️", "副屏应用 CRT 滤镜", null).toggle(this, CrtFilter.bottom(this), (b, on) -> CrtFilter.bottom(this, on))
                    .value("在游戏的双屏伴侣页面上同步显示相同滤镜").view);
        drsRow = new Ui.Setting(this, "📐", "动态分辨率", v -> DrsSlider.dialog(this, "", Prefs.drs(this), null, true, w -> Prefs.drsDefault(this, w),
                this::refreshSettings)).chevron(this);
        perf.addView(drsRow.view);
        lsfgRow = new Ui.Setting(this, "✨", "帧生成", v -> frameGen()).chevron(this);
        perf.addView(lsfgRow.view);
        TextView hint = Ui.small(this, "单个游戏的自身设置（点击游戏封面设置）优先于以上全局默认值。");
        hint.setPadding(dp(4), 0, dp(4), 0);
        Ui.add(content, hint, 8);

        Ui.add(content, Ui.section(this, "系统"), Ui.SECTION_GAP);
        LinearLayout sys = settingsCard(content);
        gpuRow = new Ui.Setting(this, "🎮", "GPU 驱动", v -> dev.peanuts.ui.DriverActivity.open(this)).chevron(this);   // PEANUTS
        sys.addView(gpuRow.view);
        timeRow = new Ui.Setting(this, "🕒", "主机时间", v -> TimeOfDay.dialog(this, this::refreshSettings)).chevron(this);
        sys.addView(timeRow.view);
        Ui.Setting usersRow = new Ui.Setting(this, "👤", "用户档案", null).chevron(this);
        usersRow.view.setOnClickListener(v -> UsersUi.dialog(this, () -> usersRow.value(UsersUi.summary(this))));
        usersRow.value(UsersUi.summary(this));
        sys.addView(usersRow.view);
        Ui.Setting advRow = new Ui.Setting(this, "🛠️", "高级开关", null).chevron(this);
        advRow.view.setOnClickListener(v -> AdvancedPage.show(this, null, null, () -> advRow.value(AdvancedSettings.count(this, null) == 0 ? "搜索所有开关，每项默认均为自动" : AdvancedSettings.count(this, null) + " 项已设置")));
        advRow.value(AdvancedSettings.count(this, null) == 0 ? "搜索所有开关，每项默认均为自动" : AdvancedSettings.count(this, null) + " 项已设置");
        sys.addView(advRow.view);
        sys.addView(new Ui.Setting(this, "📁", "文件目录", v -> Folders.dialog(this)).value("游戏、数据包与存档目录").chevron(this).view);
        sys.addView(new Ui.Setting(this, "🧹", "存储清理", v -> StorageUi.dialog(this)).value("清理残留与旧文件，绝不删除存档").chevron(this).view);
        sys.addView(new Ui.Setting(this, "🔆", "准备游戏时保持屏幕常亮", null).toggle(this, Prefs.keepScreenPreparing(this), (b, on) -> Prefs.keepScreenPreparing(this, on))
                .value("主页显示游戏正在准备期间防止熄屏").view);

        Ui.add(content, Ui.section(this, "帮助"), Ui.SECTION_GAP);
        LinearLayout help = settingsCard(content);
        help.addView(new Ui.Setting(this, "📋", "兼容性检查", v -> startActivityForResult(new Intent(this, ReadinessActivity.class), ReadinessActivity.REQUEST))
                .value("检测当前设备能否运行你的游戏").chevron(this).view);
        help.addView(new Ui.Setting(this, "🧪", "图形自检", v -> startActivity(new Intent(this, SelftestActivity.class))).value("无需游戏即可测试 GPU 与驱动").chevron(this).view);
        help.addView(new Ui.Setting(this, "📨", "分享日志", v -> dev.peanuts.ui.BuildLogUi.shareLog(this, this::shareLog)).value("最新的运行或构建日志").chevron(this).view);   // PEANUTS
        help.addView(new Ui.Setting(this, "🧰", "测试人员设置", null).toggle(this, Prefs.testerRows(this), (b, on) -> Prefs.testerRows(this, on))
                .says("显示高级分辨率、超分缩放和动态分辨率等测试选项", "已隐藏：含分辨率预设的游戏仅显示简化选项").view);
        if (BuildConfig.NX_PLAY || BuildConfig.NX_RELEASE) {
            Ui.Setting adb = new Ui.Setting(this, "🛠", "ADB 调试控制", null)
                    .value("允许 adb 命令添加游戏、开始准备和安装 GPU 驱动。关闭状态下仅限应用内操作");
            adb.toggle(this, Prefs.adbControl(this), (b, on) -> {
                if (on == Prefs.adbControl(this)) return;
                if (!on) { Prefs.adbControl(this, false); return; }
                b.setChecked(false);
                Ui.confirmDanger(this, "开启 ADB 调试控制？", "开启后，adb 及本机上的任意应用均可直接向 " + getString(R.string.app_name) + " 启动器发送命令以添加游戏、启动准备或安装与切换 GPU 驱动，无需经你确认。"
                        + "GPU 驱动会在游戏进程中加载代码。请仅在调试时开启，用完请立即关闭。",   // PEANUTS: rebrand
                        "开启", () -> { Prefs.adbControl(this, true); b.setChecked(true); });
            });
            help.addView(adb.view);
        }

        Ui.add(content, Ui.section(this, "关于"), Ui.SECTION_GAP);
        LinearLayout about = Ui.add(content, Ui.card(this), 8);
        TextView tag = Ui.chip(this, Prefs.buildTag(this));
        tag.setTextIsSelectable(true);
        about.addView(tag, Ui.wrap());
        poppedText = Ui.small(this, poppedLine(Prefs.bananasPopped(this)));
        Ui.add(about, poppedText, 10);
        StringBuilder ids = new StringBuilder();
        for (Profile p : Profile.all()) ids.append("\n· ").append(GameNames.display(p.titleId, p.name)).append(" (").append(p.titleId).append(")");
        String basedOn = !BuildConfig.NX_PEANUTS_ID.isEmpty()
                ? getString(R.string.app_name) + " 基于 moceure 开发的 Banana Native（GPL-3.0）分支制作，其上游基于 seedds 的 nxnative。副屏伴侣运行于 Eden Duo 运行时，LSFG 移植自 Eden（GPL-3.0）。"
                : "基于 seedds 开发的 nxnative。LSFG 移植自 Eden（GPL-3.0）。";
        TextView t = Ui.small(this, "内置支持游戏：" + ids + "\n\n" + basedOn + (BuildConfig.NX_LSFG ? "" : " 当前构建未包含 LSFG。"));
        t.setTextIsSelectable(true);
        Ui.add(about, t, 10);
        refreshSettings();
        dev.peanuts.ui.SettingsPage.lay(this, content);   // PEANUTS: these rows in ten sections, one shown: a sidebar of them on a wide window, a drawer on a phone (dev.peanuts.ui.SettingsPage)
    }

    /** A settings group's card of rows, under its section label */
    private LinearLayout settingsCard(LinearLayout content) { return Ui.add(content, Ui.listCard(this), 8); }

    /** The settings rows' current values (after a dialog, on resume) */
    private void refreshSettings() {
        if (overlayRow == null) return;
        updateRow.value(getString(R.string.app_name) + " " + Updater.version(this) + (Updater.available(this) ? "" : " · 仅正式发布版可用"));   // PEANUTS: rebrand
        boolean ov = Prefs.overlay(this);
        if (overlayRow.toggle.isChecked() != ov) overlayRow.toggle.setChecked(ov);
        int n = 0;
        for (String[] it : Overlay.ITEMS) if (Prefs.overlayItem(this, it[0])) n++;
        overlayRow.value(ov ? "已开启 · 已显示 " + n + " / " + Overlay.ITEMS.length + " 项" : "已关闭");
        resRow.value(resLabel());
        capRow.value(capLabel(Prefs.fpsCap(this)));
        upsRow.value(GameUpscaler.MODES[GameUpscaler.mode(this)]);
        sharpRow.value(GameUpscaler.sharpName(GameUpscaler.sharp(this)));
        sharpRow.view.setVisibility(GameUpscaler.mode(this) == GameUpscaler.MODE_FSR ? View.VISIBLE : View.GONE);
        drsRow.value(Prefs.DRS_NAMES[Prefs.drs(this)]);
        lsfgRow.value(Lsfg.summary(this));
        GpuDriver.Info d = GpuDriver.selected(this);
        gpuRow.value(d == null ? "系统驱动" : d.label());
        timeRow.value(TimeOfDay.label(this));
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) refreshSettings();   // back from a dialog (GPU driver, Folders, …)
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (Auth.requireGate(this, i)) { finish(); return; }
        if (dev.peanuts.GameReturn.back(this, i)) return;   // PEANUTS: the app's icon while a game runs: back to the game, not Home (the launcher's start closed the game's screen above this singleTask root)
        fromIntent(i);
        dev.peanuts.ctl.Ctl.attach(this);   // PEANUTS: as in onCreate
    }

    /** adb: am start -n dev.nxnative.android/.MainActivity --es game <game folder> [--es pack <pack folder>] [--es save <save folder>] [--ez run true] adds the game without
     *  the pickers (android/TESTING.md); --es add_game <folder or .nup> takes Add game's own path instead (gamePicked: all of a folder's games added, Prepare asked); save is the save folder Folders would pick for it (test runs of a play or release app keep away from the user's saves/<id>) */
    private void fromIntent(Intent i) {
        i = gated(i);
        if ((settingsPage || settingsGame != null) && (i.hasExtra("game") || i.hasExtra("add_game") || i.hasExtra("ondevice_dump") || i.hasExtra("ondevice_pause"))) page(false);   // these act on Home's cards
        Ondevice.fromIntent(this, i);   // --es ondevice_dump <dump folder> [--ez ondevice_start true] (Ondevice)
        dev.peanuts.ui.BuildsPage.fromIntent(this, i);   // PEANUTS: a build's notification opens the Builds page (dev.peanuts.ui.BuildsPage)
        GpuDriver.fromIntent(this, i);   // --es gpu_driver_zip <zip> / --es gpu_driver <name | system>
        if (!BuildConfig.NX_LIVE && !BuildConfig.NX_RELEASE /* PEANUTS: nor in its release */ && i.getBooleanExtra("release_page_sample", false)) Updater.popup(this, ReleasePage.sample(this));   // test builds: --ez release_page_sample true shows the release page with a sample body
        PackUi.fromIntent(this, i);   // test app: --es pack_title <id> --es pack_export <folder> | --es pack_import <zip or folder>
        String fg = i.getStringExtra("frontend_game");   // FrontendLaunch: a game it could not start at once
        if (fg != null) { fromFrontend(new File(fg)); return; }
        String ag = i.getStringExtra("add_game");   // Add game's own path for a picked folder or .nup (gamePicked), without the picker
        if (ag != null) { if (!needAccess(new File(ag))) gamePicked(new File(ag)); return; }
        String game = i.getStringExtra("game");
        if (game == null) return;
        File dir = new File(game);   // a game folder or a .nup (NUP.md)
        String id;
        try { id = Pack.playableIdOf(dir); } catch (IOException e) { error(e.getMessage()); return; }   // (a Switch 2 Edition this APK runs beside a game it does not)
        String p = i.getStringExtra("pack");
        File pack = p != null ? new File(p) : Folders.packFor(this, dir, id);
        if (pack == null) { error("未在 " + game + " 旁找到 " + id + " 的构建包。"); return; }
        if (!addWithPack(dir, id, pack)) return;
        String save = i.getStringExtra("save");
        if (save != null) Prefs.folder(this, "save_" + id, new File(save).getPath());
        if (i.getBooleanExtra("run", false)) for (Game g : games) if (GameList.samePath(g.gameDir, dir.getPath())) { launch(g); break; }
    }

    /** The intent without its adb control extras (AdbControl) while Prefs.adbControl refuses them: MainActivity is exported, so any app may send them (a toast and a
     *  log line say that some were dropped). Ported from Anka Native 0.2.2 (EddizEge, MIT; its issue #7) */
    private Intent gated(Intent i) {
        if (i == null || Prefs.adbControl(this)) return i;
        List<String> asked = AdbControl.asked(i::hasExtra);
        if (asked.isEmpty()) return i;
        android.util.Log.w("nxnative", "launcher intent from " + getReferrer() + " with " + asked + " ignored: ADB control is off (Settings › Help › ADB control)");
        if (!dev.peanuts.smooth.DevView.plain(this)) Toast.makeText(this, "已忽略来自其他应用的指令（设置 › 开发者 › ADB 调试控制已关闭）", Toast.LENGTH_LONG).show();   // PEANUTS: Developer view off: the log only (the line above)
        Intent out = new Intent(i);
        for (String k : asked) out.removeExtra(k);
        return out;
    }

    /** A game a frontend sent that needs the user (FrontendLaunch.ready): its card's Play says what is missing and offers the fix; a new game takes the steps of a picked one */
    private void fromFrontend(File game) {
        if (!onHome()) page(false);
        refresh();   // FrontendLaunch may have added its card
        if (needAccess(game)) return;
        for (Game g : games) if (GameList.samePath(g.gameDir, game.getPath())) { launch(g); return; }
        gamePicked(game);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Auth.requireGate(this, null)) { finish(); return; }
        resumed = true;
        Notice.start(this);   // PEANUTS: a re-login in the same process pulls the notice again (0.1.25)
        Notice.deliver(this);   // PEANUTS: the backend's notice shows once the launcher is in front (a user picker or a fold over it first, 0.1.24)
        if (gameBox != null && Game.load(this).size() != games.size()) refresh();   // a card FrontendLaunch added while Home was in the background
        onResumeViews();
        Ondevice.resume(this);
        Updater.resume(this);   // back from "Install unknown apps" with an update download waiting
        dev.peanuts.ui.LibrarySettings.resume(this);   // PEANUTS: back from Android's All files access page: a firmware folder picked before the access is read now (GitHub issue #42)
        ExitWatch.resume(this);
        updateTick();   // a game that ended unexpectedly: "The game stopped unexpectedly", once (and every 2 s while a game runs and Home shows)
    }

    private void onResumeViews() {
        if (gameBox != null) dev.peanuts.ui.Library.accessNeeded(this, !Environment.isExternalStorageManager() && listNeedsAccess());   // Home: "Allow file access" over its tabs (Library.accessRow)
        bananas.setRunning(true);
        refreshSettings();
    }

    /** The bananas stop while the screen is covered (a game, the self-test, settings) or off */
    @Override protected void onPause() {
        resumed = false;
        bananas.setRunning(false);
        Ondevice.pause(this);
        ExitWatch.pause();
        updateUi.removeCallbacks(updateRun);
        super.onPause();
    }

    // ---- A game card whose shaders are updated in the background (Ondevice.autoUpdate) while it stays playable: its state line carries the update's count and time left,
    // every 2 s while Home shows ("Ready · updating shaders 1,234 / 22,852 · about 12 min left"); when the job is done the cards are checked again ----
    private final java.util.Map<TextView, Game> updating = new java.util.HashMap<>();
    private final android.os.Handler updateUi = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable updateRun = this::updateTick;
    private String updateDone;

    private void updateTick() {
        updateUi.removeCallbacks(updateRun);
        if (!resumed || updating.isEmpty()) return;
        boolean done = false;
        for (java.util.Map.Entry<TextView, Game> e : updating.entrySet()) {
            if (e.getKey().getParent() == null) continue;   // a card of an older list
            Game g = e.getValue();
            Job j = Ondevice.cardJob(this, g);
            if (j == null) {
                String why = Ondevice.busy(this) ? "已就绪 · 着色器更新正等待其他游戏准备完成"
                        : Ondevice.deltaShaders(new File(g.packDir), g.titleId) < 0 ? "已就绪 · 可更新" : "已就绪 · 正在启动着色器更新";
                Ui.status(e.getKey(), why, R.color.bn_leaf);
                continue;
            }
            String s = j.state();
            if (s.equals("done")) {
                String key = j.file.getPath() + ":" + j.file.lastModified();
                if (!key.equals(updateDone)) { updateDone = key; done = true; }
                continue;
            }
            if (j.currentStep().equals("rewrite")) { Ui.status(e.getKey(), s.equals("running") ? "已就绪 · 正在更新游戏代码" : "已就绪 · 游戏代码更新已暂停", R.color.bn_leaf); continue; }
            Ui.status(e.getKey(), ShaderLibs.updatingText(java.util.Locale.getDefault(), j.shadersDone(), j.shadersTotal(), Job.etaText(j.shadersEta()), !s.equals("running")), R.color.bn_leaf);
        }
        if (done) { refresh(); return; }   // the new library is in: the cards' states are checked again ("Ready")
        updateUi.postDelayed(updateRun, 2000);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Home's games: a heading with Add game over one card per game (also over no card while a game is being prepared); with none, a single card that says what to do */
    void refresh() {
        updating.clear();
        games.clear();
        games.addAll(Game.load(this));
        if (gameBox == null) return;
        if (!merged && games.size() > 1) {   // a list an older version left with two entries of one game: one card each (GameList.collapse; reads the dumps: off the main thread)
            merged = true;
            new Thread(() -> { if (Game.collapse(this)) runOnUiThread(() -> { if (!isFinishing()) refresh(); }); }, "nx-list-merge").start();
        }
        gameBox.removeAllViews();
        dev.peanuts.ui.Library.fill(this, gameBox, games, Ondevice.cardView(), Ondevice::shows, this::gameCard, this::manage, this::refresh);   // PEANUTS: the library is Home's game list (the cover grid, the Building filter with the build card and the progress card)
    }

    /** No game yet: the banana, the three steps, and Add game */
    private View emptyCard() {
        LinearLayout c = Ui.card(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(20), dp(28), dp(20), dp(20));
        ImageView im = new ImageView(this);
        im.setImageResource(R.drawable.ic_banana_happy);
        im.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.addView(im, new LinearLayout.LayoutParams(dp(80), dp(80)));
        TextView h = Ui.heading(this, "添加你的游戏");
        h.setGravity(Gravity.CENTER);
        Ui.add(c, h, 12, Ui.wrap());
        TextView t = Ui.small(this, "选择你的转储文件夹（内含 base/ 与 updates/），或选择 .nup / .nsp 游戏文件。");
        t.setGravity(Gravity.CENTER);
        Ui.add(c, t, 6, Ui.wrap());
        LinearLayout steps = Ui.row(this);
        steps.setGravity(Gravity.CENTER);
        String[] s = {"1  选择文件", "2  准备构建", "3  开始游玩"};
        for (int k = 0; k < s.length; k++) {
            LinearLayout.LayoutParams lp = Ui.wrap();
            if (k > 0) lp.leftMargin = dp(6);
            TextView chip = Ui.chip(this, s[k]);
            chip.setSingleLine(true);
            steps.addView(chip, lp);
        }
        Ui.add(c, steps, 16, Ui.wrap());
        Ui.add(c, Ui.action(this, R.drawable.ic_add, "添加游戏", Ui.Kind.PRIMARY, v -> addGame()), 20);
        return c;
    }

    private View gameCard(Game g) {
        LinearLayout c = Ui.card(this);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(10), dp(14), dp(10), dp(12));
        TextView tile = Ui.tile(this, g.name, 56);
        c.addView(tile);
        TextView name = Ui.text(this, g.name, 15, R.color.bn_text, 700);
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams np = Ui.fill();
        np.topMargin = dp(8);
        c.addView(name, np);
        GameMeta.loadControl(new File(g.gameDir), Edition.control(this, g), m -> { if (m.icon != null) Ui.tileIcon(tile, m.icon); });
        boolean other = Profile.of(g.titleId) == null;
        TextView st = other ? Ui.status(this, getString(R.string.not_supported_yet), R.color.bn_danger) : Ui.status(this, "正在检查\u2026", R.color.bn_text_2);   // PEANUTS
        st.setTextSize(12);
        st.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sp = Ui.wrap();
        sp.topMargin = dp(8);
        c.addView(Ui.pill(st), sp);
        Ui.focusCard(this, c, v -> manage(g));
        c.setForeground(Ui.ripple(this, Ui.round(0, dp(20), 0, 0)));
        c.setOnLongClickListener(v -> { manage(g); return true; });
        if (other) {
            TextView n = Ui.warnChip(this, "原因？", getString(R.string.not_supported_yet), Profile.missing(g.titleId, g.name));   // PEANUTS
            LinearLayout.LayoutParams wl = Ui.wrap();
            wl.topMargin = dp(8);
            c.addView(n, wl);
            return c;
        }
        Ui.Action act = Ui.action(this, 0, "", Ui.Kind.PRIMARY, v -> launch(g));
        check(g, st, act, c);
        return c;
    }

    /** Why a game cannot start as it is, in a few words (unfinished or busy pack code, another game build, no current shader library), and whether Prepare fixes it */
    private static final class Problem {
        final String label;
        final boolean prepare;   // Prepare (on the phone, from the dump) makes what is missing
        boolean shadersOnly;   // only the shader library is missing
        boolean playable;      // ... and an older library of the same ABI plays while the update makes it (Pack.playableLibrary)
        boolean legacy;        // ... or only one made before versioned updates, played with a warning (Pack.legacyLibrary)
        boolean anyway;        // Play still starts it after a warning (an untested game version, another version's RomFS: MainActivity.launch)
        boolean resume;        // a Prepare beside the dump stopped part way: the button continues it
        boolean repick;        // the game's file is gone (GameFile): the button picks it again
        File saveGone;         // the picked save folder is gone: the button asks (the app's save, or pick the folder again)
        String reason = "";    // one short line under the state: why, and what the button does
        String detail = "";    // the technical part (what was compared: build IDs, the pack's error, its folder), in the card's Details and the log

        Problem(String label, boolean prepare) { this.label = label; this.prepare = prepare; }
    }

    /** The card's short state when the game cannot start as it is; null when it can */
    private Problem problem(Game g) {
        File pd = new File(g.packDir), gd = new File(g.gameDir);
        File saveGone = Folders.goneSave(this, g);
        if (saveGone != null) {
            Problem s = new Problem("存档目录丢失", false);
            s.saveGone = saveGone;
            s.reason = GameFile.saveGoneText(saveGone.getName());
            s.detail = saveGone.getPath();
            return s;
        }
        String gone = gone(g);
        if (gone != null) {
            Problem s = new Problem("游戏文件丢失", false);
            s.repick = true;
            s.reason = GameFile.goneText(gd.getName());
            s.detail = gone;
            return s;
        }
        boolean dump = Ondevice.isDump(gd);
        Pack p;
        String readError = null;
        try { p = Pack.read(pd); } catch (IOException e) { p = null; readError = e.getMessage(); }
        String unfinished = p == null ? null : p.unfinishedModule();
        if (p == null || unfinished != null) {
            Job j = stoppedJob(gd, g.titleId);
            Problem s = new Problem(j != null ? "构建未完成" : dump ? "尚未构建" : p == null ? "缺少构建包" : "构建未完成", dump || j != null);
            s.resume = j != null;
            s.reason = dump || j != null ? PrepareText.needsPreparing(pd.isDirectory() && readError != null && new File(pd, "pack.tsv").isFile(), unfinished != null, j != null)
                    : "此游戏暂无适用的构建包，且当前游戏文件无法直接用于构建。请在游戏页面“文件目录”中选择一个已有构建包。";
            s.detail = (j != null ? j.statusText(false) + "\n\n" : "") + (readError != null ? readError : unfinished + ".android.key 缺失：" + unfinished + " 的代码重写尚未完成。")
                    + "\n构建包：" + pd + (j != null ? "\n" + j.errorDetail() : "");
            return s;
        }
        if (PackCheck.rewriting(this, pd, gd, p.titleId) != null) return new Problem("准备中…", false);
        BuildCheck.Result b = BuildCheck.build(p, gd);
        if (!b.ok()) {
            android.util.Log.w("nxnative", g.titleId + " " + g.gameDir + " with pack " + g.packDir + ": " + b.label() + ": " + b.detail);
            Problem s = new Problem(b.label(), dump && (b.kind == BuildCheck.Kind.OTHER_BUILD || b.kind == BuildCheck.Kind.MISSING));
            s.anyway = b.kind == BuildCheck.Kind.UNSUPPORTED || b.kind == BuildCheck.Kind.ROMFS;
            s.reason = s.anyway ? "未经实测：可能无法启动或发生闪退，点击“开始游玩”前会先询问。" : s.prepare ? "当前构建包对应游戏其他版本。“重新准备”将重新转换游戏代码（约需数分钟，已有着色器将保留）。" : "";
            s.detail = b.message + "\n\n" + b.detail + "\n构建包：" + pd;
            return s;
        }
        if (Pack.libraryProblem(pd, g.titleId) != null) {
            Problem s = new Problem("需要着色器", dump);
            s.shadersOnly = true;
            s.playable = Pack.playableLibrary(pd, g.titleId) != null;
            s.legacy = !s.playable && Pack.legacyLibrary(pd, g.titleId) != null;
            if (!s.playable && !s.legacy) {
                int delta = Ondevice.deltaShaders(pd, g.titleId);
                Profile prof = Profile.of(g.titleId);
                if (dump && delta == 0) {
                    s.reason = "着色器已是最新，无需转换。";
                } else if (dump && delta > 0 && prof != null) {
                    s.reason = String.format(Locale.getDefault(), "需转换 %,d 个新增着色器（其余 %,d 个可复用，代码保持不变）。", delta, prof.shaderTotal - delta);
                } else {
                    s.reason = dump ? "当前应用版本需要新的着色器。请点击“准备着色器”从游戏文件生成（游戏代码保持不变）。" : "该构建包中不含适用于当前应用版本的着色器。";
                }
                s.detail = Pack.libraryProblem(pd, g.titleId);
            }
            return s;
        }
        return null;
    }

    /** Why a game's file or folder is gone, for Details; null when it is there (or cannot be told: no All files access for a game read by its path) */
    String gone(Game g) {
        File gd = new File(g.gameDir);
        if (PickedNup.is(this, g.gameDir)) return PickedNup.problem(this, gd);
        boolean readable = Environment.isExternalStorageManager() || CopyPlan.inApp(AppStorage.root(this), g.gameDir);
        return GameFile.gone(gd.exists(), readable) ? gd.getPath() + " 不存在。" : null;
    }

    /** A Prepare of this dump that stopped part way (its job.json beside the dump, not done), else null */
    private static Job stoppedJob(File dump, String titleId) {
        File f = Job.fileOf(DumpCheck.workOf(dump, titleId));
        try {
            Job j = f.isFile() ? Job.read(f) : null;
            return j != null && !"done".equals(j.state()) && !j.state().isEmpty() ? j : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** The card's state, checked off the main thread (NSO headers, the stamp, and for a ready pack the rewriter's key, which hashes the modules) */
    private void check(Game card, TextView st, Ui.Action play, LinearLayout info) {
        new Thread(() -> {
            Game g = Folders.repack(this, card);   // a remembered pack folder that is gone: the usual search instead (app storage first)
            // An APK update whose shaders did not change: the pack's older library becomes this version's by its header (Pack.restamp), before anything else is decided
            dev.peanuts.build.ShaderUpgrade.cleanStale(new File(g.packDir), BuildConfig.NX_DMSH_VK_CHAIN, System.currentTimeMillis());   // PEANUTS: a killed upgrade's .tmp would keep a restamp out of this version's folder
            String restamped = Pack.restamp(new File(g.packDir), g.titleId);
            if (restamped != null) android.util.Log.i("nxnative", g.titleId + ": shader library v-" + restamped + " taken over as v-" + BuildConfig.NX_DMSH_VK_CHAIN + " (restamp)");
            Problem problem = problem(g);
            Boolean ok = null;
            if (problem == null) try { ok = PackCheck.code(this, Pack.read(new File(g.packDir)), new File(g.gameDir)); } catch (IOException e) { ok = null; }
            Boolean code = ok;
            boolean variant = dev.peanuts.build.ModdedBuild.isVariantPack(new File(g.packDir));   // PEANUTS: a build with code mods (a variant's pack): only its own build remakes it (dev.peanuts.build.Prepare.runModded); upstream's background jobs would rewrite it as the game's own pack, without the mods
            boolean own = !variant && Boolean.FALSE.equals(ok) && Ondevice.ownPack(new File(g.gameDir), new File(g.packDir), g.titleId);   // the app's own pack, its code from older tools   // PEANUTS: !variant
            runOnUiThread(() -> {
                if (info.getParent() == null) return;
                // An APK update's new shaders: made in the background with no question when the pack's older library is one the delta manifest knows (Ondevice.autoUpdate)
                if (!variant && problem != null && problem.shadersOnly && problem.prepare) Ondevice.autoUpdate(this, new File(g.gameDir), new File(g.packDir), g.titleId);
                if (problem == null) Ui.status(st, "已就绪", R.color.bn_leaf);
                else if (problem.playable && Pack.deltaShaders(new File(g.packDir), g.titleId) < 0) Ui.status(st, "已就绪 · 可更新", R.color.bn_accent);
                else if (problem.playable) { Ui.status(st, "已就绪 · 正在更新着色器", R.color.bn_leaf); updating.put(st, g); updateTick(); }
                else if (problem.legacy) Ui.status(st, "已就绪 · 着色器需更新一次", R.color.bn_accent);
                else Ui.status(st, problem.label, problem.prepare || problem.anyway ? R.color.bn_accent : R.color.bn_danger);
                if (problem != null && !problem.playable && !problem.legacy && (!problem.reason.isEmpty() || !problem.detail.isEmpty())) {
                    TextView why = Ui.warnChip(this, "原因？", problem.label, problem.reason);
                    why.setOnClickListener(v -> Ui.explain(this, problem.label, problem.reason.isEmpty() ? problem.label : problem.reason, problem.detail).setPositiveButton("确定", null).show());
                    LinearLayout.LayoutParams wl = Ui.wrap();
                    wl.topMargin = dp(6);
                    info.addView(why, wl);
                }
                if (problem != null && problem.saveGone != null) {
                    play.setText("修复存档目录");
                    play.setOnClickListener(v -> Folders.saveGoneDialog(this, g, problem.saveGone));
                    st.setOnClickListener(v -> play.performClick());
                    st.setContentDescription(play.label.getText() + "：" + st.getText());
                }
                if (problem != null && problem.repick) {
                    play.setText("重新选择文件");
                    play.setIcon(R.drawable.ic_add);
                    play.setOnClickListener(v -> relink(g));
                    st.setOnClickListener(v -> play.performClick());
                    st.setContentDescription(play.label.getText() + "：" + st.getText());
                }
                if (problem != null && problem.legacy) {
                    TextView n = Ui.warnChip(this, "着色器需更新一次", "着色器需更新一次", ShaderLibs.LEGACY_WARNING);
                    LinearLayout.LayoutParams wl = Ui.wrap();
                    wl.topMargin = dp(6);
                    info.addView(n, wl);
                }
                if (problem != null && problem.prepare && !problem.playable && !problem.legacy) {
                    play.setText(problem.resume ? "继续准备" : problem.shadersOnly ? "准备着色器" : "准备");
                    play.setIcon(R.drawable.ic_build);
                    play.setOnClickListener(v -> { if (!needAccess(new File(g.gameDir))) Ondevice.prepare(this, new File(g.gameDir), false); });
                    st.setOnClickListener(v -> play.performClick());
                    st.setContentDescription(play.label.getText() + "：" + st.getText());
                }
                if (!Boolean.FALSE.equals(code)) return;
                if (own) {
                    if (Ondevice.autoCodeUpdate(this, new File(g.gameDir), new File(g.packDir))) {
                        Ui.status(st, "已就绪 · 正在更新游戏代码", R.color.bn_leaf);
                        updating.put(st, g); updateTick();
                    } else Ui.status(st, "已就绪 · 等待更新游戏代码", R.color.bn_leaf);
                    return;
                }
                // A pack whose code other tools made shows no chip: it usually runs; the game page offers Prepare again
            });
        }, "nx-pack-check").start();
    }

    /** The game's Manage sheet, also from its progress card while it is being prepared (Ondevice) */
    void manageGame(Game g) { manage(g); }

    /** The optional shader update from the game's page: Home, then Prepare (Ondevice asks first and says what it will make) */
    // PEANUTS: the card's Update shaders opens this fork's build sheet, as the Build again row does (upstream: Ondevice.prepare(this, new File(g.gameDir), true)): a build
    // from the sheet keeps the pack's note, its companion and its builds with mods in step (dev.peanuts.build.Prepare), which upstream's own Prepare card does not know
    void updateShaders(Game g) {
        Runnable sheet = () -> { if (isFinishing() || isDestroyed()) return; page(false); dev.peanuts.ui.GameSheet.open(this, g.titleId); };
        if (dev.peanuts.build.ShaderUpgradeUi.before(this, g.titleId, new File(g.packDir), shaderInputs(g.titleId), false, sheet)) return;   // PEANUTS: an in-place upgrade first (seconds); the sheet then shows what is left
        sheet.run();
    }

    /** A game's page (a tap or long press on its tile; GameSettings): its settings, saves and storage under tabs, Play in its header */
    private void manage(Game g) { GameSettings.open(this, g); }

    /**
     * A game's page, its Saves tab (save backups in &lt;Switch2&gt;/save-backups/&lt;id&gt;/, verified; a restore backs up the current save first: SaveUi, SaveStore) or its
     * Storage tab: Prepare again from a dump, the pack as one .zip out and in (PackUi, PackZip: an import goes into the app's packs/&lt;id&gt; and is checked before
     * it replaces anything), its folders, the home screen shortcut, its log, its facts (title ID, folders) under a closed Details, and Remove from list apart at the
     * bottom (asked first; it deletes nothing on the storage). An action that works on Home's card (Prepare, Remove) goes back to Home first
     */
    void gameTab(LinearLayout content, Game g, boolean savesTab) {
        String noProfile = Profile.missing(g.titleId, g.name);
        if (savesTab) {
            UserSaves.picker(this, content, g);
            TotkSaveBridge.attach(this, content, g);
            LinearLayout saves = Ui.add(content, Ui.listCard(this), 16);
            saves.addView(new Ui.Setting(this, "💾", "备份存档", v -> SaveUi.backup(this, g)).value(SaveUi.backupLine(this, g)).chevron(this).view);
            saves.addView(new Ui.Setting(this, "♻️", "还原存档", v -> SaveUi.restoreList(this, g)).value("从历史备份恢复，恢复前会自动备份当前存档").chevron(this).view);
            saves.addView(new Ui.Setting(this, "📥", "导入存档", v -> SaveUi.importPick(this, g)).value("从 .zip 压缩包或存档目录导入").chevron(this).view);
            UserSaves.copyRow(this, saves, g);
            saves.addView(new Ui.Setting(this, "🗑", "删除存档", v -> SaveUi.delete(this, g)).value("删除前会自动创建一次备份，之后游戏将从头开始").chevron(this).view);
            File save = UserSaves.save(this, g);
            TextView where = Ui.add(content, Ui.small(this, "存档路径：" + (save != null ? save.getPath() : "未设置")), 6);
            UserSaves.where(where, g);
            where.setTextSize(12);
            where.setTextIsSelectable(true);
            where.setPadding(dp(4), 0, dp(4), 0);
            return;
        }
        Ui.add(content, Ui.section(this, "游戏文件"), 16);
        LinearLayout files = Ui.add(content, Ui.listCard(this), 6);
        TextView reading = Ui.small(this, "正在读取游戏文件…");
        reading.setPadding(dp(10), dp(10), dp(10), dp(10));
        files.addView(reading);
        new Thread(() -> {
            List<DumpLayout.Item> items = DumpLayout.contents(new File(g.gameDir), Profile.of(g.titleId));
            runOnUiThread(() -> {
                if (isFinishing()) return;
                files.removeAllViews();
                for (DumpLayout.Item it : items) {
                    String emoji = it.kind.equals("base") ? "🎮" : it.kind.equals("update") ? "⬆️" : it.kind.equals("dlc") ? "🧩" : "⚠️";
                    Ui.Setting s = new Ui.Setting(this, emoji, it.title, null).value(it.detail);
                    if (it.kind.equals("problem")) s.status(it.title);
                    s.view.setClickable(false);
                    s.view.setFocusable(false);
                    files.addView(s.view);
                }
                dev.peanuts.ui.Feel.added(files);
            });
        }, "nx-game-files").start();
        Ui.add(content, Ui.section(this, "数据包"), 16);
        LinearLayout pack = Ui.add(content, Ui.listCard(this), 6);
        if (Ondevice.isDump(new File(g.gameDir)) && noProfile == null)
            pack.addView(new Ui.Setting(this, "🔁", "重新准备", v -> { page(false); Ondevice.prepare(this, new File(g.gameDir), true); }).value("重新制作不匹配的组件").chevron(this).view);
        if (Ondevice.shows(g))
            pack.addView(new Ui.Setting(this, "⏳", "正在准备", v -> { page(false); Ondevice.manageJob(this); }).value("遗忘任务或清理临时文件").chevron(this).view);
        pack.addView(new Ui.Setting(this, "📦", "导出数据包…", v -> PackUi.exportPick(this, g)).value("打包为单个 .zip 文件并保存至指定目录").chevron(this).view);
        if (noProfile == null)
            pack.addView(new Ui.Setting(this, "📲", "导入数据包…", v -> PackUi.importPick(this, g)).value("从 .zip 压缩包或数据包目录导入").chevron(this).view);
        pack.addView(new Ui.Setting(this, "📁", "文件目录", v -> Folders.dialog(this, g)).value("游戏、数据包与存档目录").chevron(this).view);
        Ui.add(content, Ui.section(this, "更多"), 16);
        LinearLayout more = Ui.add(content, Ui.listCard(this), 6);
        CharSequence played = dev.peanuts.launch.PlayTime.line(this, g.titleId); if (played != null) more.addView(new Ui.Setting(this, "⏱️", "已游玩", null).value(played).view);   // PEANUTS: 累计游玩时间
        if (noProfile == null && Shortcuts.supported(this))
            more.addView(new Ui.Setting(this, "🏠", "添加到主屏幕", v -> Shortcuts.pin(this, g)).value("在桌面创建直接启动此游戏的快捷方式").chevron(this).view);
        more.addView(new Ui.Setting(this, "📨", "分享日志…", v -> dev.peanuts.ui.BuildLogUi.shareLog(this, g.titleId, g.name, null, () -> shareLog(g.titleId))).value("该游戏最新的运行或构建日志").chevron(this).view);   // PEANUTS
        String lp = Pack.libraryProblem(new File(g.packDir), g.titleId);
        File save = Folders.save(this, g);
        Ui.Details info = Ui.details(this, "Title ID：" + g.titleId + "\n游戏位置：" + (PickedNup.is(this, g.gameDir) ? new File(g.gameDir).getName() + "（以文件选择器原地读取的 .nup）"
                : g.gameDir + (Nup.isNup(new File(g.gameDir)) ? " (.nup)" : "")) + "\n构建包：" + g.packDir
                + "\n着色器：" + (lp == null ? "已就绪 (" + BuildConfig.NX_DMSH_VK_CHAIN + ")" : lp) + "\n存档：" + (save != null ? save.getPath() : "未设置"));
        info.text.setTextSize(12);
        Ui.add(content, info, 8);
        Ui.add(content, Ui.divider(this), 12, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        Ui.add(content, Ui.button(this, "从列表移除", Ui.Kind.DANGER, v -> { page(false); confirmRemove(g); }), 12, Ui.wrap());
    }

    private void openAccessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    /** A game in app storage (Copy into the app, GameCopy) or a .nup picked in place (PickedNup: its stand-in path is in app storage) is read without All files access */
    boolean needAccess(File game) { return (game == null || !CopyPlan.inApp(AppStorage.root(this), game.getPath())) && needAccess(); }

    /** Whether Home's access card is worth showing: no game yet, or one that is read where it is by its path */
    private boolean listNeedsAccess() {
        List<Game> l = Game.load(this);
        if (l.isEmpty()) return true;
        for (Game g : l) if (!CopyPlan.inApp(AppStorage.root(this), g.gameDir)) return true;
        return false;
    }

    /** A game copied into the app (Add game › Copy into the app): it is added as a picked one */
    void copied(File game) {
        Toast.makeText(this, "已复制到应用中：" + game.getName(), Toast.LENGTH_LONG).show();
        gamePicked(game);
    }

    boolean needAccess() {
        if (Environment.isExternalStorageManager()) return false;
        new PadFocus.Builder(this).setTitle("允许文件访问").setMessage("应用需要“所有文件访问权限”才能读取你的游戏文件。请授予权限后返回。")
                .setPositiveButton("前往设置", (d, w) -> openAccessSettings()).setNegativeButton("取消", null).show();
        return true;
    }

    void pickFolder(int request, String title) {
        Toast.makeText(this, title, Toast.LENGTH_LONG).show();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        startActivityForResult(i, request);
    }

    void addGame() {
        if (!Environment.isExternalStorageManager()) { addWithoutAccess(); return; }
        new PadFocus.Builder(this).setTitle("添加游戏：请选择来源类型")
                .setItems(new String[] {"游戏文件夹（内含 base/ 以及 updates/）", ".nup 文件或 NSP Box .nsp 文件"}, (d, w) -> {
                    if (w == 0) pickFolder(PICK_GAME, "请选择游戏转储文件夹（内含 base/ 及 updates/）");
                    else pickNup();
                })
                .setNegativeButton("取消", null).show();
    }

    private void addWithoutAccess() {
        new PadFocus.Builder(this).setTitle("添加游戏：请选择来源类型")
                .setItems(new String[] {".nup 或 .nsp 文件（原地直接读取）", "游戏转储文件夹（复制到应用内：原地读取目录需要所有文件权限）",
                        "授予所有文件访问权限"}, (d, w) -> {
                    if (w == 0) pickNupHere();
                    else if (w == 1) { Toast.makeText(this, "请选择游戏转储文件夹（内含 base/ 及 updates/）", Toast.LENGTH_LONG).show(); GameCopy.pickTree(this); }
                    else openAccessSettings();
                })
                .setNegativeButton("取消", null).show();
    }

    void pickNupHere() {
        Toast.makeText(this, "请选择游戏的 .nup 或 .nsp 文件", Toast.LENGTH_LONG).show();
        startActivityForResult(PickedNup.pickIntent(), PICK_NUP_HERE);
    }

    private Game relinkFor;

    void relink(Game g) {
        boolean nup = Nup.extOf(g.gameDir) != null;
        if (!nup && needAccess()) return;
        relinkFor = g;
        if (!nup) pickFolder(PICK_GAME, "请重新选择 " + g.name + " 的转储文件夹");
        else if (Environment.isExternalStorageManager()) pickNup();
        else pickNupHere();
    }

    private void relinkTo(Game g, File game) {
        new Thread(() -> {
            String id = null, err;
            try { id = Pack.playableIdOf(game); err = GameFile.relinkProblem(g.titleId, g.name, id, game.getName()); } catch (IOException e) { err = e.getMessage(); }
            if (err == null) {
                synchronized (Game.class) {
                    List<Game> list = Game.load(this);
                    int i = GameFile.index(list, g.gameDir);
                    if (i >= 0) list.set(i, new Game(g.titleId, g.sourceName, game.getPath(), g.packDir, list.get(i).used));
                    else list.add(new Game(g.titleId, g.sourceName, game.getPath(), g.packDir, g.used));
                    Game.save(this, list);
                }
                if (!game.getPath().equals(g.gameDir)) PickedNup.forget(this, new File(g.gameDir));
            } else if (!game.getPath().equals(g.gameDir)) PickedNup.forget(this, game);
            String fe = err;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (fe != null) { error(fe); return; }
                Toast.makeText(this, g.name + " 现已关联至 " + game.getName() + "。", Toast.LENGTH_LONG).show();
                refresh();
            });
        }, "nx-relink").start();
    }

    private void nupHere(Uri u) {
        new Thread(() -> {
            File f = null;
            String err = null;
            boolean streamed = false;
            try { f = PickedNup.picked(this, u); } catch (PickedNup.Streamed e) { err = e.getMessage(); streamed = true; } catch (IOException e) { err = e.getMessage(); }
            File ff = f;
            String fe = err;
            boolean fs = streamed;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (ff == null) {
                    relinkFor = null;
                    AlertDialog.Builder b = Ui.explain(this, "无法使用该文件", fe, u.toString()).setNegativeButton("确定", null);
                    if (fs) b.setPositiveButton("复制到应用内", (d, w) -> GameCopy.copyNup(this, u));
                    b.show();
                    return;
                }
                if (relinkFor != null) { Game g = relinkFor; relinkFor = null; relinkTo(g, ff); return; }
                addAll(List.of(ff), true);
            });
        }, "nx-pick-nup").start();
    }

    private void pickNup() {
        Toast.makeText(this, "请选择游戏的 .nup 或 .nsp 文件", Toast.LENGTH_LONG).show();
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3A"));
        startActivityForResult(i, PICK_NUP);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (dev.peanuts.ui.LibrarySettings.result(this, request, result, data)) return;
        if (Ondevice.activityResult(this, request, result, data)) return;
        if (request == ReadinessActivity.REQUEST) { if (result == ReadinessActivity.FIX_DRIVER) dev.peanuts.ui.DriverActivity.open(this); return; }   // PEANUTS: 兼容性检查跳转驱动页
        if (request == dev.peanuts.ui.DriverActivity.REQUEST_GAME) {
            if (settingsGame != null) gameSettingsAgain();
            return;
        }
        if (request == PICK_DLL) {
            boolean reopen = reopenFrameGen;
            reopenFrameGen = false;
            if (result == RESULT_OK && data != null && data.getData() != null) {
                String err = Lsfg.install(this, data.getData());
                refreshSettings();
                if (settingsGame != null) gameSettingsAgain();
                if (err == null) {
                    Toast.makeText(this, "Lossless.dll 已导入", Toast.LENGTH_LONG).show();
                    if (reopen) bananas.post(this::frameGen);
                } else {
                    new PadFocus.Builder(this).setTitle("Lossless.dll 导入失败").setMessage(err)
                            .setPositiveButton("确定", null)
                            .setOnDismissListener(d -> { if (reopen) bananas.post(this::frameGen); }).show();
                }
            } else if (reopen) {
                bananas.post(this::frameGen);
            }
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == PICK_DRIVER) { GpuDriver.picked(this, data.getData()); return; }
        if (GameCopy.activityResult(this, request, data)) return;
        if (PackUi.documentResult(this, request, data.getData())) return;
        if (SaveUi.documentResult(this, request, data.getData())) return;
        if (CheatsUi.documentResult(this, request, data.getData())) return;
        if (request == PICK_NUP_HERE) { nupHere(data.getData()); return; }
        if (request == PICK_NUP) {
            String p = PathUtil.documentToPath(data.getData());
            if (p == null) { nupHere(data.getData()); return; }
            gamePicked(new File(p));
            return;
        }
        String path = PathUtil.treeToPath(data.getData());
        if (path == null) { error("该文件夹不在本机存储中（" + data.getData() + "）。"); return; }
        File dir = new File(path);
        if (Folders.activityResult(this, request, dir)) return;
        if (PackUi.activityResult(this, request, dir)) return;
        if (request == PICK_GAME) gamePicked(dir);
        else if (request == PICK_PACK && pendingGame != null) { pendingPackPick = dir; addWithPack(pendingGame, pendingId, dir); }
    }

    private void gamePicked(File game) {
        if (relinkFor != null) { Game g = relinkFor; relinkFor = null; relinkTo(g, game); return; }
        if (Nup.isNup(game) || Nup.wrongCase(game)) { nupPicked(game); return; }
        if (Pack.npdmOf(game) != null) { addAll(List.of(game), true); return; }
        List<File> found = PackFind.gamesIn(game);
        if (found.size() == 1) { gamePicked(found.get(0)); return; }
        if (found.isEmpty()) {
            error(game + " 中没有 main.npdm（base/exefs/、updates/<version>/exefs/ 或 exefs/）、.nup 文件或游戏子目录。请选择具体游戏的目录、.nup 文件或存放游戏的父目录。");
            return;
        }
        addAll(found, false);
    }

    private void nupPicked(File nup) {
        if (Nup.wrongCase(nup)) { error(nup.getName() + "：请将文件名后缀重命名为小写“.nup”或“.nsp”，游戏及工具仅识别小写扩展名。"); return; }
        if (!Nup.picked(nup) && !nup.canRead()) { error("无法读取 " + nup + "。请确认已开启“所有文件访问权限”。"); return; }
        addAll(List.of(nup), true);
    }

    /** What the background check of Add game found for one game */
    private static final class Pick {
        final File game;
        String id, name, error;   // error: why it cannot be added (unreadable, no profile in this APK), in a sentence
        String plain;             // an NSP this app does not read (Nsp.Refused): what to tell the player; error is then the technical detail
        boolean unsupported;      // no profile in this APK
        boolean dump;             // a dump Prepare starts from (Pack.isDump)
        PackFind.Found pack;      // a pack that plays now or after the automatic shader update (Folders.find), null: none
        DumpLayout.Found found;   // without a pack: the version Prepare would start from, or why it cannot (DumpLayout.find)
        String key;               // its game build (Game.key: title, version, main's build ID), null when it cannot be told
        final List<Game> others = new ArrayList<>();   // Home's entries of the same title that are another dump (GameList.others): the user decides

        Pick(File game) { this.game = game; name = game.getName(); }
    }

    /**
     * Add game for one or more games: each is identified off the main thread (a .nup's TOC is hashed) with its best pack (Folders.find: the picked folder,
     * the app's, beside the game, &lt;id&gt;-work/&lt;any&gt; above it) and checked (PackCheck.blocking), then added on the main thread. A game with a pack that plays
     * now or after the automatic shader update is added with it, with no question. single: one picked game, as before: a dump without such a pack goes to Prepare
     * (Ondevice asks first; it offers an existing pack folder or Import pack… too), a one-version folder to the pack folder picker, and a problem is one message.
     * Several (a picked folder's games): a dump without a usable pack gets a card with its Prepare button (one job at a time is the user's to start), and one
     * message sums up what was added, what this app cannot run and what needs Prepare.
     * One card per game (GameList): the same file or the same title and build replaces its entry; another dump of a title on the list is asked about (single:
     * replace it or keep both) or kept beside it (several, said in the summary)
     */
    private void addAll(List<File> picked, boolean single) {
        Toast.makeText(this, single ? "正在检查 " + picked.get(0).getName() + "…" : "正在检查 " + picked.size() + " 款游戏…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            List<Pick> out = new ArrayList<>();
            for (File g : picked) {
                Pick k = new Pick(g);
                out.add(k);
                if (Nup.wrongCase(g)) { k.error = g.getName() + "：请将文件后缀重命名为小写“.nup”或“.nsp”。"; continue; }
                try { k.id = Pack.playableIdOf(g); } catch (IOException e) {
                    k.error = e.getMessage();
                    if (e instanceof Nsp.Refused) k.plain = ((Nsp.Refused) e).plain;
                    android.util.Log.w("nxnative", "[RED] Add game: " + g.getName() + ": " + e);
                    continue;
                }
                String why = Profile.missing(k.id, single ? null : g.getName());
                if (why != null) { k.unsupported = true; k.error = why; continue; }
                k.name = GameNames.display(k.id, Profile.of(k.id).name);
                k.dump = Pack.isDump(g);
                String pp = Folders.pickedPack(this, k.id);
                File pd = pp == null ? null : new File(pp);
                try { if (pd != null && !Pack.read(pd).titleId.equals(k.id)) pd = null; } catch (IOException e) { pd = null; }
                k.pack = Folders.find(this, pd, g, k.id);
                if (k.pack == null) k.found = DumpLayout.find(g);
                else if (!k.pack.pack.gameVersion(g).equals(k.pack.pack.version))
                    android.util.Log.i("nxnative", "Add game: " + g.getName() + " keeps the pack's build (version " + k.pack.pack.version + ") as version " + k.pack.pack.gameVersion(g) + ": same build IDs, same code");
                k.key = Game.key(g.getPath(), k.id);
                List<Game> list = Game.load(this);
                for (int i : GameList.others(list, k.id, g.getPath(), k.key, Game::key)) k.others.add(list.get(i));
                android.util.Log.i("nxnative", "Add game: " + g + " (" + k.id + ", " + k.key + "): " + (k.pack == null ? "no usable pack" : "pack " + k.pack.dir + (k.pack.tier == PackFind.READY ? " (ready)" : " (shader update)"))
                        + (k.others.isEmpty() ? "" : "; " + k.others.size() + " other dump(s) of it on the list"));
            }
            runOnUiThread(() -> { if (!isFinishing()) added(out, single); });
        }, "nx-add-game").start();
    }

    private void added(List<Pick> picks, boolean single) {
        if (single) {
            Pick k = picks.get(0);
            if (k.error != null) {
                if (k.plain != null) Ui.explain(this, "无法使用此 NSP 文件", k.plain, k.error).setPositiveButton("确定", null).show();
                else error(k.error);
                return;
            }
            askReplace(k.name, k.game, k.others, replace -> {
                if (k.pack != null) { addWithPack(k.game, k.id, k.pack.dir, replace); return; }
                if (replace != null) removeEntries(replace);
                if (k.found != null && k.found.error == null) {
                    if (k.found.build >= 0 && k.found.build != k.found.version)
                        android.util.Log.i("nxnative", "Add game: " + k.game.getName() + " " + DumpLayout.name(k.found.version) + " is " + Profile.of(k.id).buildName(k.found.build) + " by its build IDs");
                    Ondevice.prepare(this, k.game, false);
                    return;
                }
                if (k.found != null && k.found.otherBuild) { Ondevice.prepare(this, k.game, false); return; }
                pendingGame = k.game;
                pendingId = k.id;
                String what = Nup.isNup(k.game) ? ".nup 文件" : "文件夹";
                String why = k.found != null && k.found.error != null ? k.found.error
                        : "未找到该" + what + "对应的构建数据包，且它无法直接用于准备构建。";
                Ui.explain(this, "未找到可用的构建包", why + "\n\n如果你有专门为该" + what + "生成的构建包文件夹（包含 pack.tsv），可以手动选择。",
                                k.found != null ? k.found.detail : "")
                        .setPositiveButton("确定", null)
                        .setNeutralButton("选择数据包目录", (d, w) -> pickFolder(PICK_PACK, "请选择构建包目录（android-pack，内含 pack.tsv）")).show();
            });
            return;
        }
        List<String> ok = new ArrayList<>(), unsupported = new ArrayList<>(), prepare = new ArrayList<>(), noPack = new ArrayList<>(), failed = new ArrayList<>(), twice = new ArrayList<>();
        for (Pick k : picks) {
            if (k.unsupported) { unsupported.add(k.game.getName() + " (" + k.id + ")"); continue; }
            if (k.error != null) { failed.add(k.plain != null ? k.game.getName() + "：" + k.plain : k.error); continue; }
            if (k.pack != null) {
                String err = add(k.game, k.id, k.pack.dir, null);
                if (err == null) ok.add(GameNames.display(k.id, k.pack.pack.name.isEmpty() ? k.name : k.pack.pack.name));
                else failed.add(k.game.getName() + "：" + err);
            } else if (k.dump) {
                cardFor(k.game, k.id);
                prepare.add(k.name);
            } else noPack.add(k.game.getName());
            if (!k.others.isEmpty() && (k.pack != null || k.dump)) twice.add(k.game.getName());
        }
        refresh();
        StringBuilder m = new StringBuilder();
        if (!ok.isEmpty()) m.append("已添加：").append(TextUtils.join("、", ok)).append("。");
        if (!prepare.isEmpty()) m.append(m.length() > 0 ? "\n\n" : "").append("需要准备构建：").append(TextUtils.join("、", prepare))
                .append("。未找到匹配的数据包，可在卡片上点击“准备”在手机端生成。");
        if (!unsupported.isEmpty()) m.append(m.length() > 0 ? "\n\n" : "").append(getString(R.string.not_supported_yet)).append("：").append(TextUtils.join("、", unsupported))
                .append("。请安装包含这些游戏支持的构建版本（可在“设置 › 关于”查看支持列表）。");
        if (!noPack.isEmpty()) m.append(m.length() > 0 ? "\n\n" : "").append("未找到数据包：").append(TextUtils.join("、", noPack))
                .append("。请单独添加该游戏以指定数据包文件夹。");
        if (!failed.isEmpty()) m.append(m.length() > 0 ? "\n\n" : "").append("未添加：").append(TextUtils.join(" ", failed));
        if (!twice.isEmpty()) m.append(m.length() > 0 ? "\n\n" : "").append("列表中已有同一游戏的其他转储版本，已保留两个条目：")
                .append(TextUtils.join("、", twice)).append("。可在游戏页面“从列表移除”删掉其中之一（不会删除本地文件）。");
        android.util.Log.i("nxnative", "Add game: " + m.toString().replace("\n\n", " | "));
        new PadFocus.Builder(this).setTitle(ok.isEmpty() && prepare.isEmpty() ? "未添加任何游戏" : "添加结果").setMessage(m).setPositiveButton("确定", null).show();
    }

    private void askReplace(String name, File game, List<Game> others, java.util.function.Consumer<List<String>> then) {
        if (others.isEmpty()) { then.accept(null); return; }
        List<String> dirs = new ArrayList<>();
        StringBuilder s = new StringBuilder();
        for (Game o : others) { dirs.add(o.gameDir); s.append("\n• ").append(o.gameDir); }
        new PadFocus.Builder(this).setTitle("替换 " + name + "？")
                .setMessage("你的列表中已有 " + name + " 的另一个转储版本：" + s + "\n\n改用 " + game.getName() + " 吗？仅变更列表显示，不会删除任何游戏文件、数据包或存档。")
                .setPositiveButton("替换", (d, w) -> then.accept(dirs))
                .setNeutralButton("保留两者", (d, w) -> then.accept(null))
                .setNegativeButton("取消", null).show();
    }

    /** These game paths' list entries go (exact paths, as the list keeps them); nothing on the storage changes */
    private void removeEntries(List<String> gameDirs) {
        synchronized (Game.class) {
            List<Game> list = Game.load(this);
            list.removeIf(x -> gameDirs.contains(x.gameDir));
            Game.save(this, list);
        }
        refresh();
    }

    /**
     * The list entry of a game, made when it has none: a game that still needs its pack gets a card whose pack folder is the app's packs/&lt;id&gt;, where Prepare
     * and Import pack… put it (the card says "Needs preparing" and its button prepares). An existing entry of the same game (the same file, or the same title and
     * build: GameList.matches) is kept as it is
     */
    Game cardFor(File game, String id) {
        List<Game> list = Game.load(this);
        List<Integer> same = GameList.matches(list, id, game.getPath(), Game.key(game.getPath(), id), Game::key);
        if (!same.isEmpty()) return list.get(same.get(0));
        Profile p = Profile.of(id);
        Game g = Game.put(this, new Game(id, p == null ? id : p.name, game.getPath(), AppStorage.pack(this, id).getPath()));
        refresh();
        return g;
    }

    /** Prepare's "Use an existing pack…": the picked pack folder becomes the game's (addWithPack; remembered for this title like a pack picked in Folders) */
    void pickPackFor(File game, String id) {
        pendingGame = game;
        pendingId = id;
        pickFolder(PICK_PACK, "请选择数据包文件夹（包含 pack.tsv 与 shaders/）");
    }

    private boolean addWithPack(File game, String id, File packDir) { return addWithPack(game, id, packDir, null); }

    private boolean addWithPack(File game, String id, File packDir, List<String> replace) {
        String err = add(game, id, packDir, replace);
        if (err != null) { error(err); return false; }
        refresh();
        if (packDir.equals(pendingPackPick)) Folders.pickedPack(this, id, packDir.getPath());
        String note = "";
        String lp = Pack.libraryProblem(packDir, id);
        if (lp != null) { note += " " + Pack.libraryText(packDir, id); android.util.Log.i("nxnative", id + ": added with " + packDir + ": " + lp); }
        String name;
        try { name = Pack.read(packDir).name; } catch (IOException e) { name = id; }
        Toast.makeText(this, "已添加 " + GameNames.display(id, name.isEmpty() ? id : name) + "。" + note, Toast.LENGTH_LONG).show();
        return true;
    }

    private String add(File game, String id, File packDir, List<String> replace) {
        Pack pack;
        try { pack = Pack.read(packDir); } catch (IOException e) { return e.getMessage(); }
        if (!pack.titleId.equals(id)) return "此数据包适用于 " + pack.titleId + "，而该游戏" + (Nup.isNup(game) ? " .nup 文件" : "文件夹") + "对应 " + id + "。";
        String why = Profile.missing(id, pack.name.isEmpty() ? null : pack.name);
        if (why != null) return why;
        if (Nup.isNup(game) || DumpLayout.Direct.is(game)) {
            String romfs;
            try { romfs = pack.romfsPath(game); } catch (IOException e) { return "无法使用 " + game.getName() + "：" + e.getMessage(); }
            if (romfs == null) return game.getName() + " 中没有包含 RomFS 的 " + pack.romfsSelector() + "（数据包对应版本 " + pack.version + "）。";
        } else if (pack.romfs(game) == null) return game + " 中未找到 RomFS（已检查 " + pack.romfsRel + "、romfs/ 与 updates/<version>/romfs）。";
        Game.put(this, new Game(id, pack.name.isEmpty() ? id : pack.name, game.getPath(), packDir.getPath()), replace);
        return null;
    }

    private void confirmRemove(Game g) {
        File save = Folders.save(this, g);
        if (CopyPlan.isCopy(AppStorage.root(this), g.gameDir)) { confirmRemoveCopy(g, save); return; }
        Ui.confirmDanger(this, "移除 " + g.name + "？",
                "仅会移除此游戏在列表中的条目。你的游戏转储文件、构建包和存档" + (save != null ? "（" + save.getPath() + "）" : "") + "均会保留在设备上，可随时重新添加。",
                "移除", () -> {
                    List<Game> list = Game.load(this);
                    list.removeIf(x -> x.gameDir.equals(g.gameDir));
                    Game.save(this, list);
                    PickedNup.forget(this, new File(g.gameDir));
                    refresh();
                });
    }

    private void confirmRemoveCopy(Game g, File save) {
        Runnable drop = () -> { List<Game> list = Game.load(this); list.removeIf(x -> x.gameDir.equals(g.gameDir)); Game.save(this, list); refresh(); };
        new PadFocus.Builder(this).setTitle("移除 " + g.name + "？")
                .setMessage("该游戏已复制保存在应用私有存储中（" + g.gameDir + "）。你可以仅从列表移除，或彻底删除该副本（删除后不可撤销；你的原始转储文件、构建包和存档"
                        + (save != null ? "（" + save.getPath() + "）" : "") + "仍会保留）。")
                .setPositiveButton("仅移除条目", (d, w) -> drop.run())
                .setNeutralButton("删除应用内副本", (d, w) -> Ui.confirmDanger(this, "确定删除该副本？", "即将删除：" + g.gameDir + "，此操作不可撤销。", "删除", () -> {
                    drop.run();
                    if (!GameCopy.deleteCopy(this, new File(g.gameDir))) error("未能彻底删除 " + g.gameDir + " 中的部分文件。");
                }))
                .setNegativeButton("取消", null).show();
    }

    void launch(Game card) {
        if (Auth.requireGate(this, null)) { finish(); return; }
        final Game asked = card;
        dev.peanuts.StartupLog.log("main", "launch " + card.titleId + " game=" + card.gameDir + " pack=" + card.packDir);
        if (needAccess(new File(card.gameDir))) return;
        if (Edition.on(this, card.titleId) && Edition.offered(card)) {
            Game e = Edition.forPlay(this, card);
            if (e == null) {
                Ui.explain(this, "尚未找到 Switch 2 版构建包", Edition.name(card) + " 需要单独的数据包（代码与着色器）。请在电脑端使用 "
                        + "scripts/pack_android.py --program 1 生成并放入应用目录 packs/" + Edition.program1(new File(card.gameDir)) + "，或在游戏页面切换回原版。",
                        "游戏：" + card.gameDir).setPositiveButton("确定", null).show();
                return;
            }
            card = e;
        }
        Game g0 = Folders.repack(this, card);
        boolean plain = withoutMods.remove(g0.gameDir), notBuilt[] = {false};
        String modPack = dev.peanuts.settings.ModsSection.packToPlay(this, g0.titleId, g0.gameDir, g0.packDir, plain ? null : () -> notBuilt[0] = true);
        Game gm = modPack == null || modPack.equals(g0.packDir) ? g0 : new Game(g0.titleId, g0.sourceName, g0.gameDir, modPack, g0.used);
        boolean stale = false;
        if (gm != g0) {
            boolean refuse;
            boolean toVariant = dev.peanuts.build.ModdedBuild.isVariantPack(new File(gm.packDir));
            try { refuse = PackCheck.blocking(this, Pack.read(new File(gm.packDir)), new File(gm.gameDir)) != null; } catch (IOException e) { refuse = true; }
            if (!refuse && toVariant && Pack.libraryProblem(new File(gm.packDir), gm.titleId) != null) refuse = true;
            if (refuse && toVariant) {
                gm = g0;
                stale = !plain;
            }
        }
        if (notBuilt[0] && !stale) stale = dev.peanuts.settings.ModsSection.variantBuilt(this, g0.titleId, g0.gameDir, g0.packDir);
        if (notBuilt[0] || stale) { modsNotReady(asked, gm, stale); return; }
        final Game g = gm;
        File saveGone = Folders.goneSave(this, g);
        if (saveGone != null) { Folders.saveGoneDialog(this, g, saveGone); return; }
        String gone = gone(g);
        if (gone != null) {
            Ui.explain(this, "游戏文件丢失", GameFile.goneText(new File(g.gameDir).getName()), gone)
                    .setPositiveButton("重新选择", (d, w) -> relink(g)).setNeutralButton("移除", (d, w) -> confirmRemove(g)).setNegativeButton("取消", null).show();
            return;
        }
        String why = Profile.missing(g.titleId, g.name);
        if (why != null) { error(why); return; }
        if (SaveUi.busy(g.titleId)) { error(g.name + " 正在进行存档备份或还原，请等待完成后再启动游玩。"); return; }
        if (PackUi.busy(g.titleId)) { error(g.name + " 正在导出或导入数据包，请等待完成后再启动游玩。"); return; }
        File gd = new File(g.gameDir);
        boolean dump = Ondevice.isDump(gd);
        Runnable pickPack = () -> { pendingGame = gd; pendingId = g.titleId; pickFolder(PICK_PACK, "请选择数据包文件夹（包含 pack.tsv 与 shaders/）"); };
        Pack p;
        try {
            p = Pack.read(new File(g.packDir));
        } catch (IOException e) {
            if (dump) packProblem(g, "该游戏暂无可用的构建包。", e.getMessage(), pickPack);
            else Ui.explain(this, "未找到游戏构建包", "该游戏暂无可用的构建包，请在游戏页面的“文件目录”中选择一个。", e.getMessage() + "\n构建包：" + g.packDir)
                    .setPositiveButton("确定", null).show();
            return;
        }
        String bad = PackCheck.blocking(this, p, gd);
        if (bad != null) {
            BuildCheck.Result b = BuildCheck.build(p, gd);
            boolean untested = p.unfinishedModule() == null && PackCheck.rewriting(this, p.dir, gd, p.titleId) == null
                    && (b.kind == BuildCheck.Kind.UNSUPPORTED || b.kind == BuildCheck.Kind.ROMFS);
            if (!untested) {
                int cut = bad.indexOf("\n\n");
                packProblem(g, cut > 0 ? bad.substring(0, cut) : bad, cut > 0 ? bad.substring(cut + 2) : "", pickPack);
                return;
            }
            if (!playAnyway.contains(g.gameDir)) {
                Ui.explain(this, "未经测试的游戏版本", b.message + "\n\n" + PrepareText.ANYWAY_WARNING, b.detail + "\n构建包：" + g.packDir)
                        .setPositiveButton("仍要游玩", (d, w) -> { playAnyway.add(g.gameDir); launch(g); })
                        .setNegativeButton("取消", null).show();
                return;
            }
            android.util.Log.w("nxnative", g.titleId + ": Play anyway: " + b.kind + ": " + b.detail);
        }
        if (dev.peanuts.build.ShaderUpgradeUi.before(this, g.titleId, new File(g.packDir), shaderInputs(g.titleId), true, () -> launchModShaders(g, gd, dump, pickPack))) return;
        launchModShaders(g, gd, dump, pickPack);
    }

    private void launchModShaders(Game g, File gd, boolean dump, Runnable pickPack) {
        if (isFinishing() || isDestroyed()) return;
        if (dev.peanuts.build.ModShadersUi.before(this, g.titleId, new File(g.packDir), dev.peanuts.build.NspDirect.gameHome(gd), true, () -> launchShaders(g, gd, dump, pickPack), gd)) return;
        launchShaders(g, gd, dump, pickPack);
    }

    private static String shaderInputs(String titleId) { Profile p = Profile.of(titleId); return p == null ? null : p.shaderInputs; }

    private void launchShaders(Game g, File gd, boolean dump, Runnable pickPack) {
        if (isFinishing() || isDestroyed()) return;
        String lp = Pack.libraryProblem(new File(g.packDir), g.titleId);
        if (lp != null && Pack.playableLibrary(new File(g.packDir), g.titleId) != null) {
            if (dump) Ondevice.autoUpdate(this, gd, new File(g.packDir), g.titleId);
            start(g);
            return;
        }
        if (lp != null && Pack.legacyLibrary(new File(g.packDir), g.titleId) != null) {
            if (dump) Ondevice.autoUpdate(this, gd, new File(g.packDir), g.titleId);
            Toast.makeText(this, ShaderLibs.LEGACY_WARNING, Toast.LENGTH_LONG).show();
            start(g);
            return;
        }
        if (lp != null) {
            AlertDialog.Builder b = new PadFocus.Builder(this).setTitle("缺少着色器")
                    .setMessage((dump ? Ondevice.shadersText(new File(g.packDir), g.titleId) : "缺少着色器时游戏画面将无法绘制。")
                            + "\n\n" + lp)
                    .setNeutralButton("选择构建包目录", (d, w) -> pickPack.run()).setNegativeButton("取消", null);
            if (dump) b.setPositiveButton("准备", (d, w) -> Ondevice.prepare(this, gd, false));
            else b.setPositiveButton("仍要启动", (d, w) -> start(g));
            b.show();
            return;
        }
        start(g);
    }

    private static final java.util.Set<String> playAnyway = new java.util.HashSet<>();

    private static final java.util.Set<String> withoutMods = new java.util.HashSet<>();

    private void modsNotReady(Game card, Game g, boolean stale) {
        dev.peanuts.settings.ModsSection.due(this, g.titleId, g.name, g.gameDir, g.packDir);
        Runnable plain = () -> Ui.confirmDanger(this, "不加载模组启动？", dev.peanuts.build.ModdedBuild.withoutModsWarning(g.name),
                "不加载模组游玩", () -> { withoutMods.add(g.gameDir); launch(card); withoutMods.remove(g.gameDir); });
        if (dev.peanuts.settings.ModsSection.convertAsk(this, g.titleId, g.name, g.gameDir, g.packDir, plain)) return;
        new PadFocus.Builder(this).setTitle("含模组的构建尚未就绪")
                .setMessage(dev.peanuts.settings.ModsSection.waitText(g.titleId, g.name, stale))
                .setPositiveButton("确定", null)
                .setNeutralButton("不加载模组游玩", (d, w) -> plain.run())
                .show();
    }

    private void packProblem(Game g, String why, String detail, Runnable pickPack) {
        File gd = new File(g.gameDir);
        boolean dump = Ondevice.isDump(gd);
        AlertDialog.Builder b = Ui.explain(this, "当前构建包无法启动此游戏", why + (dump ? "\n\n点击“重新准备”可重新从游戏文件转换代码（约数分钟，已有着色器会保留）。" : ""),
                        (detail.isEmpty() ? "" : detail + "\n") + "构建包：" + g.packDir)
                .setNegativeButton("取消", null).setNeutralButton("选择数据包目录", (d, w) -> pickPack.run());
        if (dump) b.setPositiveButton("重新准备", (d, w) -> Ondevice.prepare(this, gd, false));
        b.show();
    }

    private void start(Game g) {
        if (GpuDriver.launchesSystem(this, g.titleId) && Readiness.customDriversFit(Prefs.facts(this, Recommend.SYSTEM))) {
            new PadFocus.Builder(this).setTitle("建议使用 Turnip 驱动")
                    .setMessage("你即将使用系统自带 GPU 驱动启动游戏。推荐安装并使用 Turnip 驱动，以获得更好的游戏兼容性与稳定性。"
                            + (GpuDriver.selected(this, g.titleId) != null ? "\n\n当前有额外的环境变量正强制指定系统驱动。若需改用你已选的驱动，请移除该覆盖设置。" : ""))
                    .setPositiveButton("选择驱动", (d, w) -> {
                        gameSettings(g);
                        dev.peanuts.ui.DriverActivity.openForGame(this, g.titleId, g.name);
                    })
                    .setNeutralButton("仍要游玩", (d, w) -> startWithDriver(g))
                    .setNegativeButton("取消", null).show();
            return;
        }
        KnownDrivers.Bad bad = GpuDriver.launchesSystem(this, g.titleId) ? null : GpuDriver.problem(this, GpuDriver.selected(this, g.titleId));
        if (bad != null) {
            new PadFocus.Builder(this).setTitle(KnownDrivers.NOTICE_TITLE)
                    .setMessage(KnownDrivers.notice(bad))
                    .setPositiveButton("更换驱动", (d, w) -> {
                        gameSettings(g);
                        dev.peanuts.ui.DriverActivity.openForGame(this, g.titleId, g.name);
                    })
                    .setNeutralButton("仍要游玩", (d, w) -> startWithDriver(g))
                    .setNegativeButton("取消", null).show();
            return;
        }
        startWithDriver(g);
    }

    private void startWithDriver(Game g) {   // PEANUTS: the existing launch continues after the driver choice
        Game.touch(this, g);   // the entry played last is the one kept if the list ever holds this game twice
        Intent intent = new Intent(this, GameActivity.class).putExtra("title_id", g.titleId).putExtra("name", g.name).putExtra("game", g.gameDir).putExtra("pack", g.packDir);
        if (getIntent().getBooleanExtra("no_pause", false)) intent.putExtra("no_pause", true);
        if (getIntent().getBooleanExtra("show_when_locked", false)) intent.putExtra("show_when_locked", true);   // PEANUTS: a test run over the lock screen (GameActivity, issue #198)
        // PEANUTS begin: the title ID the list holds for this game. A card whose edition switch is on starts program 1 as a game of its own (Edition.forPlay: another
        // title ID, the same game folder), which the list does not hold: a shortcut, the way back to the game and a control command's Play name the list's entry
        String listId = g.titleId;
        { boolean held = false; String byDir = null;
          for (Game x : Game.load(this)) { if (x.titleId.equalsIgnoreCase(g.titleId)) held = true; else if (x.gameDir.equals(g.gameDir) && byDir == null) byDir = x.titleId; }
          if (!held && byDir != null) listId = byDir; }
        if (!listId.equals(g.titleId)) intent.putExtra("peanuts_list_id", listId);
        // PEANUTS end
        dev.peanuts.ctl.Ctl.started(listId, g.gameDir, g.packDir);   // PEANUTS: a control command's Play learns that the game was started, and with which pack
        dev.peanuts.GameReturn.remember(this, listId, g.name, g.gameDir, g.packDir);   // PEANUTS: the app's icon goes back to this game while it runs (GameReturn)
        dev.peanuts.Screens.startGame(this, intent);   // PEANUTS: Swap screens falls back to the current display if Android refuses the other one (#131)
    }

    /** The overlay's master switch and its items (Overlay.rows); the main screen's switch follows the master switch */
    private void overlayItems() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        Overlay.rows(this, box, null);
        dev.peanuts.overlay.HudSettings.rows(this, box);   // PEANUTS: overlay style and preset
        Ui.sheet(this, "性能监控浮窗", box).setPositiveButton("完成", null).setOnDismissListener(d -> refreshSettings()).show();
    }

    private String resLabel() { return Prefs.windowName(Prefs.window(this), true); }

    private void gameRes() {
        int i = Math.max(0, java.util.Arrays.asList(Prefs.WINDOWS).indexOf(Prefs.window(this)));
        new PadFocus.Builder(this).setTitle("游戏分辨率").setSingleChoiceItems(Prefs.WINDOW_NAMES, i, (d, w) -> { Prefs.window(this, Prefs.WINDOWS[w]); refreshSettings(); d.dismiss(); })
                .setNegativeButton("取消", null).show();
    }

    static String capLabel(int v) { return v < 0 ? "默认" : v == 0 ? "游戏原生" : v + " fps"; }

    private void fpsCap() {
        int cur = Prefs.fpsCap(this), n = Prefs.FPS_CAPS.length;
        String[] labels = new String[n + 1];
        labels[0] = capLabel(-1);
        int checked = 0;
        for (int k = 0; k < n; k++) {
            int v = Prefs.FPS_CAPS[k];
            labels[k + 1] = capLabel(v);
            if (v == cur) checked = k + 1;
        }
        new PadFocus.Builder(this).setTitle("帧率上限")
                .setSingleChoiceItems(labels, checked, (d, w) -> { Prefs.fpsCap(this, w == 0 ? -1 : Prefs.FPS_CAPS[w - 1]); refreshSettings(); d.dismiss(); })
                .setNegativeButton("取消", null).show();
    }

    void frameGen() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        AlertDialog[] holder = new AlertDialog[1];
        if (BuildConfig.NX_LSFG) {
            File dll = Lsfg.find(this);
            LinearLayout card = Ui.add(box, Ui.inner(this, dll != null ? R.color.bn_tint : R.color.bn_warn_tint), 4);
            Ui.add(card, Ui.status(this, dll != null ? "Lossless.dll 已就绪" : "尚未导入 Lossless.dll", dll != null ? R.color.bn_leaf : R.color.bn_danger), 0);
            String noteLine = (Lsfg.note.isEmpty() || Lsfg.note.endsWith("。")) ? Lsfg.note : Lsfg.note + "。";
            Ui.add(card, Ui.small(this, noteLine + "\n支持直接手动选择 Lossless.dll，或将其放入存储根目录的 Download/、Switch2/、Documents/Emulation/bios/ 目录。若系统选择器“最近”页隐藏了 .dll 文件，请点左上角菜单从内部存储目录中选择。"), 8);
            Ui.add(card, Ui.button(this, dll == null ? "选择 Lossless.dll 文件" : "更换 Lossless.dll 文件", Ui.Kind.PRIMARY, v -> {
                try {
                    Intent pick = Lsfg.pickIntent();
                    reopenFrameGen = true;
                    startActivityForResult(pick, PICK_DLL);
                    if (holder[0] != null) holder[0].dismiss();
                } catch (android.content.ActivityNotFoundException e) {
                    reopenFrameGen = false;
                    error("未找到可用的系统文件选择器，请将 Lossless.dll 放入 Download/ 或 Switch2/ 目录。");
                }
            }), 12);
            if (Lsfg.isManualCopy(this)) {
                Ui.add(card, Ui.button(this, "移除已导入副本", Ui.Kind.SOFT, v -> {
                    Lsfg.removePrivateCopy(this);
                    if (holder[0] != null) holder[0].dismiss();
                    bananas.post(this::frameGen);
                }), 8);
            }
        }
        Lsfg.rows(this, box, null, () -> {});
        Ui.add(box, Ui.small(this, "移植自 Eden (GPL-3.0-or-later)。Lossless.dll 需由用户自行提供，应用本身不含该文件。此设置与文件对全部游戏通用。"), 10);
        holder[0] = Ui.sheet(this, "帧生成", box).setPositiveButton("完成", null).setOnDismissListener(d -> {
            refreshSettings();
            if (!reopenFrameGen && settingsGame != null) gameSettingsAgain();
        }).show();
    }

    private void shareLog() { shareLog((String) null); }

    private void shareLog(String titleId) {
        File log = LogProvider.newest(this, titleId);
        if (log == null) { error(titleId == null ? "暂无日志。" : "暂无该游戏的运行日志。"); return; }
        shareLog(log);
    }

    void shareLog(File log) { shareLog(log, null); }

    void shareLog(File log, File digest) {
        Uri uri = LogProvider.uri(log);
        Intent send;
        if (digest == null) send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri);
        else {
            Uri du = LogProvider.uri(digest);
            send = new Intent(Intent.ACTION_SEND_MULTIPLE).setType("text/plain").putParcelableArrayListExtra(Intent.EXTRA_STREAM, new ArrayList<>(List.of(uri, du)));
        }
        send.putExtra(Intent.EXTRA_SUBJECT, "nxnative log " + log.getName());
        ClipData clip = ClipData.newRawUri(log.getName(), uri);
        if (digest != null) clip.addItem(new ClipData.Item(LogProvider.uri(digest)));
        send.setClipData(clip);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, "分享 " + log.getName()));
    }

    void openLink(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (android.content.ActivityNotFoundException e) { error("未找到可打开 " + url + " 的应用"); }
    }

    void error(String msg) { new PadFocus.Builder(this).setMessage(msg).setPositiveButton("确定", null).show(); }

    private static String padPanelLabel(int v) {
        return PadPanel.OPEN_NAMES[v] + "。触控方式：从左边缘滑入打开游戏菜单，从右边缘滑入打开快捷菜单，或按返回键";
    }
    private static String touchLabel(int m) { return m == TouchControls.MODE_AUTO ? "自动：连接手柄时隐藏" : TouchControls.MODE_NAMES[m]; }
    private static String rotationLabel(boolean auto) { return auto ? "自动：画面随手机旋转，支持竖屏" : "横屏：游戏窗口在手机上始终保持横向"; }
    private void pick(String title, String[] items, int cur, java.util.function.IntConsumer set) {
        new PadFocus.Builder(this).setTitle(title).setSingleChoiceItems(items, cur, (d, w) -> { set.accept(w); refreshSettings(); d.dismiss(); }).setNegativeButton("取消", null).show();
    }
}
