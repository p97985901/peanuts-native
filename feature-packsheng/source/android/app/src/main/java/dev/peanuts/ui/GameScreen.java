package dev.peanuts.ui;

import android.app.Activity;
import android.app.Presentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.File;

import dev.nxnative.android.BananaBackgroundView;
import dev.nxnative.android.R;
import dev.peanuts.PeanutsPrefs;

/**
 * 游戏进程中显示的副屏界面（启动页、性能统计页或游戏封面）。
 */
public final class GameScreen extends Presentation {
    public static final int LOADING = 0, PLAYING = 1;
    private static final Handler UI = new Handler(Looper.getMainLooper());

    private static GameScreen shown;
    private static int mode = -1;
    private static String name = "", iconOf = "";
    private static Bitmap icon;

    private BananaBackgroundView bg;
    private StartView start;
    private StatsView stats;
    private android.view.View grip;

    private GameScreen(Activity game, Display d) { super(game, d, R.style.Theme_Banana); }

    public static void open(Activity game, Display d, String titleId, String gameName, int m) {
        if (d == null || game.isFinishing() || game.isDestroyed()) return;
        name = gameName == null ? "" : gameName;
        if (!iconOf.equals(titleId)) { iconOf = titleId; icon = null; }
        if (shown != null && shown.getDisplay() != null && shown.getDisplay().getDisplayId() != d.getDisplayId()) close();
        mode = m;
        if (shown == null) {
            Motion.refresh(game);
            try { shown = new GameScreen(game, d); shown.show(); }
            catch (RuntimeException e) { Log.w("peanuts", "game screen not shown on display " + d.getDisplayId() + ": " + e); shown = null; return; }
            BackgroundFlow.field(game.getDisplay(), d);
            if (icon == null) loadIcon(game, titleId);
        }
        shown.apply();
    }

    public static int mode() { return shown != null ? mode : -1; }

    public static void away() { if (shown != null) { shown.pause(); try { shown.hide(); } catch (RuntimeException ignored) { } } }

    public static void back() { if (shown != null) { try { shown.show(); } catch (RuntimeException e) { shown = null; return; } shown.apply(); } }

    public static void close() {
        if (shown == null) return;
        GameScreen s = shown;
        shown = null;
        mode = -1;
        BackgroundFlow.clear();
        try { s.dismiss(); } catch (RuntimeException ignored) { }
    }

    public static boolean statsShowing() {
        GameScreen s = shown;
        if (s == null || s.stats == null) return false;
        Display d = s.getDisplay();
        return GameStats.hidesTop(true, mode == PLAYING, s.stats.getVisibility() == android.view.View.VISIBLE, s.isShowing(), d != null && d.getState() != Display.STATE_OFF);
    }

    public static boolean hidesOverlay(android.content.Context c) { return dev.peanuts.overlay.Hud.hideForStats(c) && statsShowing(); }

    public static void buildTag(CharSequence tag) { if (shown != null && shown.stats != null) shown.stats.buildTag(tag); }

    static void refresh() { if (shown != null) shown.apply(); }

    public static void closeSoon() { UI.postDelayed(GameScreen::close, 250); }

    private static void loadIcon(Activity game, String titleId) {
        File f = new File(PeanutsPrefs.iconsDir(game), titleId + ".png");
        if (!f.isFile()) return;
        new Thread(() -> {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) UI.post(() -> { if (!titleId.equals(iconOf)) return; icon = b; if (shown != null) { shown.start.icon(b); shown.stats.icon(b); } });
        }, "peanuts-game-icon").start();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Themes.apply(getContext());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(PUi.col(getContext(), R.color.bn_bg)));
        boolean menuHere = dev.peanuts.ingame.BottomMenu.on(getContext());
        FrameLayout root = menuHere ? dev.peanuts.ingame.BottomMenu.edgeRoot(getContext()) : new FrameLayout(getContext());
        root.setBackgroundColor(PUi.col(getContext(), R.color.bn_bg));
        bg = new BananaBackgroundView(getContext());
        root.addView(bg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        start = new StartView(getContext());
        root.addView(start, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stats = new StatsView(getContext());
        stats.setVisibility(android.view.View.GONE);
        root.addView(stats, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (menuHere) {
            grip = dev.peanuts.ingame.BottomMenu.grip(getContext());
            root.addView(grip);
        }
        setContentView(root);
    }

    @Override protected void onStop() { pause(); super.onStop(); }

    private void pause() { if (bg != null) bg.setRunning(false); if (start != null) start.setAnimating(false); if (stats != null) stats.setRunning(false); }

    private void apply() {
        if (start == null) return;
        boolean starting = mode != LOADING && StartCover.waiting();
        boolean loading = mode == LOADING || starting;
        boolean live = !loading && PeanutsPrefs.bottomScreenGamesPage(getContext()).equals(PeanutsPrefs.GAMES_STATS);
        start.setVisibility(live ? android.view.View.GONE : android.view.View.VISIBLE);
        stats.setVisibility(live ? android.view.View.VISIBLE : android.view.View.GONE);
        if (live) stats.bind(name, icon, dev.peanuts.Companion.startedAt());
        stats.setRunning(live);
        start.bind(name, icon);
        start.status(starting ? "正在启动游戏" : loading ? "正在启动副屏伴侣" : "正在游玩");
        if (grip != null) grip.setVisibility(!loading && !live ? android.view.View.VISIBLE : android.view.View.GONE);
        start.quiet(!loading);
        start.setAnimating(loading);
        bg.setRunning(loading);
    }
}
