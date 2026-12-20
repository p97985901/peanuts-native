package dev.peanuts.ui;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import dev.nxnative.android.R;
import dev.peanuts.PeanutsPrefs;
import dev.peanuts.folders.FolderKind;
import dev.peanuts.folders.FolderKinds;
import dev.peanuts.folders.FolderList;
import dev.peanuts.setup.SetupSteps;
import dev.peanuts.setup.SetupSteps.Step;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 首次运行引导向导（SetupPage）：在主页位置分步引导用户配置所有文件访问权限、密钥、固件与游戏文件夹。
 */
final class SetupPage {
    private SetupPage() {}

    static final int WIDE_DP = 600;

    private static Activity owner;
    private static LinearLayout root;
    private static LinearLayout page;
    private static FrameLayout tile;
    private static SetupPeanut peanut;
    private static ValueAnimator sizing;
    private static String builtFor;
    private static String shown;
    private static Step shownStep;
    private static Object lastFocus;
    private static Activity focusWatched;
    private static View primary;
    private static View firstChoice;
    private static boolean moved;
    private static boolean drawnWithAccess;
    private static int fitH;
    private static boolean fitWide;
    private static View stageView;
    private static boolean waitTimed;
    private static final android.os.Handler UI = new android.os.Handler(android.os.Looper.getMainLooper());
    private static boolean covering;
    private static ScrollView pageScroll;
    private static boolean pageFocusable;
    static boolean keysRejected;
    private static final java.util.Map<View, Boolean> HIDDEN = new java.util.WeakHashMap<>();

    /** Home 是否显示引导设置：尚未选择游戏目录，或未完成引导且库中尚无游戏（SetupSteps.needed） */
    static boolean needed(Activity a) {
        boolean done = PeanutsPrefs.setupDone(a);
        if (SetupSteps.needed(PeanutsPrefs.gameDirs(a).size(), done, listedGames(a))) return true;
        if (!done) PeanutsPrefs.setupDone(a, true);   // 旧版已添加过游戏：标记已完成引导，确保更新提示和启动问询正常显示
        return false;
    }

    /** 启动器自身列表中的游戏数量（手动添加或本机已构建），读取位置与 FrontendFolder 一致；列表损坏时按 0 处理 */
    private static int listedGames(Activity a) {
        try { return new org.json.JSONArray(a.getSharedPreferences("games", android.content.Context.MODE_MULTI_PROCESS).getString("list", "[]")).length(); }
        catch (org.json.JSONException e) { return 0; }
    }

    static SetupSteps.State state(Activity a) {
        SetupSteps.State st = new SetupSteps.State();
        st.access = Environment.isExternalStorageManager();
        st.keys = PeanutsPrefs.hasKeys(a) && !keysRejected;
        st.firmware = PeanutsPrefs.hasFonts(a);
        st.gameFolders = PeanutsPrefs.gameDirs(a).size();
        st.addonFolders = PeanutsPrefs.addonDirs(a).size();
        st.keysLater = PeanutsPrefs.setupMark(a, "keys_later");
        st.firmwareLater = PeanutsPrefs.setupMark(a, "firmware_later");
        st.furthest = SetupSteps.further(SetupSteps.of(PeanutsPrefs.setupStep(a)), SetupSteps.of(PeanutsPrefs.setupFurthest(a)));
        return st;
    }

    static Step current(Activity a) {
        Step s = SetupSteps.of(PeanutsPrefs.setupStep(a));
        if (s == null) SetupPeanut.reset();
        return s != null ? s : Step.WELCOME;
    }

    private static void go(Activity a, Step s) {
        PeanutsPrefs.setupStep(a, s.key);
        if (SetupSteps.further(s, SetupSteps.of(PeanutsPrefs.setupFurthest(a))) == s) PeanutsPrefs.setupFurthest(a, s.key);
        moved = true;
        if (root != null && root.getParent() instanceof LinearLayout) fill(a, (LinearLayout) root.getParent());
        else Library.changed(a);
    }

    static void fill(Activity a, LinearLayout box) {
        if (a != owner) { root = null; peanut = null; waitTimed = false; covering = false; }
        owner = a;
        chrome(box, false);
        holdPageFocus(box);
        watchFocus(a);
        Step s = current(a);
        SetupSteps.State st = state(a);
        android.content.res.Configuration cf = a.getResources().getConfiguration();
        boolean wide = cf.screenWidthDp >= WIDE_DP && cf.screenWidthDp > cf.screenHeightDp;
        String screenNow = cf.screenWidthDp + "x" + cf.screenHeightDp;
        if (root == null || !screenNow.equals(builtFor)) build(a, cf, wide, screenNow);
        boolean back = root.getParent() != box;
        if (back) {
            if (root.getParent() instanceof ViewGroup) ((ViewGroup) root.getParent()).removeView(root);
            box.removeAllViews();
            box.addView(root, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            fitHeight(box);
        }
        boolean other = s != shownStep;
        if (other) moved = true;
        String sig = signature(a, s, st);
        if (!sig.equals(shown)) {
            Step was = shownStep;
            shown = sig;
            shownStep = s;
            stage(a, s, wide, other && was != null);
            LinearLayout fresh = new LinearLayout(a);
            fresh.setOrientation(LinearLayout.VERTICAL);
            primary = null;
            firstChoice = null;
            drawnWithAccess = Environment.isExternalStorageManager();
            screen(a, fresh, s, st, wide);
            BottomScreen.setup(a, explain(a, s, st));
            View lead = firstChoice != null ? firstChoice : primary;
            if (lead != null) lead.setFocusedByDefault(true);
            swap(a, box, fresh, wide, other && was != null ? (s.ordinal() > was.ordinal() ? 1 : -1) : 0);
        } else {
            if (back) BottomScreen.setup(a, explain(a, s, st));
            if (!box.isInTouchMode()) focus(a);
        }
        peanut.to(SetupSteps.crack(s, st), s == Step.DONE);
        if (s == Step.DONE && !waitTimed) {
            waitTimed = true;
            UI.postDelayed(() -> { waitTimed = false; if (owner != null && needed(owner) && current(owner) == Step.DONE) lastWait(owner); }, SetupPeanut.endLeft() + 80);
        }
        moved = false;
    }

    private static void build(Activity a, android.content.res.Configuration cf, boolean wide, String screenNow) {
        if (root != null && root.getParent() instanceof ViewGroup) ((ViewGroup) root.getParent()).removeView(root);
        if (sizing != null) { sizing.cancel(); sizing = null; }
        builtFor = screenNow;
        shown = null;
        shownStep = null;
        page = null;
        int side = !wide && cf.screenWidthDp > 560 ? PUi.dp(a, (cf.screenWidthDp - 520) / 2) : 0;
        root = new LinearLayout(a);
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setPadding(side, 0, side, 0);
        root.setClipChildren(false);
        boolean landscape = cf.screenWidthDp > cf.screenHeightDp;
        if (fitH > 0 && fitWide == landscape) root.setMinimumHeight(fitH);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setClipChildren(false);
        tile = new FrameLayout(a);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(PUi.col(a, R.color.bn_tint));
        g.setStroke(PUi.dp(a, 1), PUi.col(a, R.color.bn_card_stroke));
        tile.setBackground(g);
        tile.setClipChildren(false);
        if (peanut != null && peanut.getParent() instanceof ViewGroup) ((ViewGroup) peanut.getParent()).removeView(peanut);
        if (peanut == null) peanut = new SetupPeanut(a);
        int room = Math.round(PUi.dp(a, wide ? 236 : 220) * SetupPeanut.ROOM);
        tile.addView(peanut, new FrameLayout.LayoutParams(room, room, Gravity.CENTER));
        col.addView(tile, new LinearLayout.LayoutParams(0, 0));
        if (wide) {
            stageView = col;
            root.addView(col, new LinearLayout.LayoutParams(PUi.dp(a, 290), fitH > 0 && fitWide == landscape ? fitH : ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            stageView = null;
            root.addView(col, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private static void stage(Activity a, Step s, boolean wide, boolean ease) {
        int disc = PUi.dp(a, wide ? 236 : (s == Step.WELCOME ? 220 : 170));
        int top = wide ? 0 : PUi.dp(a, s == Step.WELCOME ? 48 : 8);
        LinearLayout.LayoutParams tl = (LinearLayout.LayoutParams) tile.getLayoutParams();
        if (sizing != null) { sizing.cancel(); sizing = null; }
        if (tl.width == disc && tl.topMargin == top) return;
        if (!ease || tl.width == 0 || !Motion.on() || !ValueAnimator.areAnimatorsEnabled()) { size(tl, disc, top); return; }
        int d0 = tl.width, t0 = tl.topMargin;
        sizing = ValueAnimator.ofFloat(0f, 1f);
        sizing.setDuration(280);
        sizing.setInterpolator(new DecelerateInterpolator());
        sizing.addUpdateListener(v -> {
            float f = (float) v.getAnimatedValue();
            size(tl, Math.round(d0 + (disc - d0) * f), Math.round(t0 + (top - t0) * f));
        });
        sizing.start();
    }

    private static void size(LinearLayout.LayoutParams tl, int disc, int top) {
        if (tile == null || peanut == null) return;
        tl.width = tl.height = disc;
        tl.topMargin = top;
        tile.setLayoutParams(tl);
        peanut.disc(disc);
    }

    private static String signature(Activity a, Step s, SetupSteps.State st) {
        StringBuilder b = new StringBuilder(s.key);
        b.append('|').append(st.keys).append(st.firmware).append(st.keysLater).append(st.firmwareLater).append(keysRejected).append(Environment.isExternalStorageManager());
        b.append('|').append(LibrarySettings.firmwareState()).append('|').append(PeanutsPrefs.firmwareDir(a));
        for (FolderKind k : new FolderKind[] {FolderKinds.GAMES, FolderKinds.ADDONS})
            for (String d : k.list(a)) b.append('|').append(k.key).append(':').append(d).append('=').append(holds(k, d));
        b.append('|').append(gamesFound());
        Library lib = Library.now();
        if (s == Step.DONE) b.append('|').append(lib != null && lib.scanningNow());
        return b.toString();
    }

    private static void swap(Activity a, LinearLayout box, LinearLayout fresh, boolean wide, int dir) {
        LinearLayout.LayoutParams lp;
        if (wide) {
            lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMarginStart(PUi.dp(a, 14));
            fresh.setMinimumHeight(fitWide ? fitH : 0);
        } else {
            lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        }
        LinearLayout old = page;
        page = fresh;
        root.addView(fresh, lp);
        if (!box.isInTouchMode()) focus(a);
        if (old != null) { old.animate().cancel(); root.removeView(old); }
        if (dir != 0 && Motion.on() && ValueAnimator.areAnimatorsEnabled()) {
            fresh.setAlpha(0f);
            if (wide) fresh.setTranslationX(PUi.dp(a, 18) * dir); else fresh.setTranslationY(PUi.dp(a, 12));
            fresh.animate().alpha(1f).translationX(0f).translationY(0f).setStartDelay(wide ? 0 : 60).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private static void focus(Activity a) {
        View lead = firstChoice != null ? firstChoice : primary;
        View target = !moved && lastFocus != null ? root.findViewWithTag(lastFocus) : null;
        if (target == null || !target.isFocusable() || !target.isEnabled()) target = lead;
        View now = a.getCurrentFocus();
        if (target == null || !moved && now != null && now.isAttachedToWindow() && isIn(now, page)) return;
        target.requestFocus();
    }

    private static void watchFocus(Activity a) {
        if (focusWatched == a) return;
        focusWatched = a;
        a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> {
            if (n != null && root != null && n.getTag() != null && isIn(n, root)) lastFocus = n.getTag();
        });
    }

    private static boolean isIn(View v, View group) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) if (x == group) return true;
        return false;
    }

    static void leave(LinearLayout box) {
        if (root != null && (root.getParent() == box || root.getParent() == null)) {
            if (sizing != null) { sizing.cancel(); sizing = null; }
            root = null;
            page = null;
            tile = null;
            peanut = null;
            stageView = null;
            shown = null;
            shownStep = null;
            lastFocus = null;
            if (owner != null) BottomScreen.setup(owner, null);
        }
        if (pageScroll != null) { pageScroll.setFocusable(pageFocusable); pageScroll = null; }
        chrome(box, true);
    }

    private static void holdPageFocus(LinearLayout box) {
        if (pageScroll != null) return;
        for (android.view.ViewParent p = box.getParent(); p != null; p = p.getParent())
            if (p instanceof ScrollView) { pageScroll = (ScrollView) p; pageFocusable = pageScroll.isFocusable(); pageScroll.setFocusable(false); return; }
    }

    static void resumed(Activity a) {
        if (a != owner || root == null || !(root.getParent() instanceof LinearLayout) || !needed(a)) return;
        chrome((LinearLayout) root.getParent(), false);
        if (Environment.isExternalStorageManager() != drawnWithAccess) Library.changed(a);
    }

    private static void chrome(LinearLayout box, boolean show) {
        if (!(box.getParent() instanceof ViewGroup)) return;
        ViewGroup p = (ViewGroup) box.getParent();
        int at = p.indexOfChild(box);
        for (int i = 0; i < at; i++) {
            View v = p.getChildAt(i);
            if (!show) {
                if (v.getVisibility() == View.VISIBLE) { HIDDEN.put(v, Boolean.TRUE); v.setVisibility(View.GONE); }
            } else if (HIDDEN.remove(v) != null) {
                boolean access = i == 1;
                v.setVisibility(access && Environment.isExternalStorageManager() ? View.GONE : View.VISIBLE);
            }
        }
    }

    private static void fitHeight(LinearLayout box) {
        root.post(() -> {
            ScrollView sv = null;
            for (android.view.ViewParent p = box.getParent(); p != null && sv == null; p = p.getParent()) if (p instanceof ScrollView) sv = (ScrollView) p;
            if (sv == null || root == null || !root.isAttachedToWindow()) return;
            int[] at = new int[2], top = new int[2];
            root.getLocationInWindow(at);
            sv.getLocationInWindow(top);
            View content = sv.getChildAt(0);
            int below = sv.getPaddingBottom() + (content != null ? content.getPaddingBottom() : 0);
            int h = sv.getHeight() - (at[1] - top[1] + sv.getScrollY()) - Math.max(below, PUi.dp(sv.getContext(), 16));
            if (h <= 0) return;
            fitH = h;
            fitWide = sv.getResources().getConfiguration().screenWidthDp > sv.getResources().getConfiguration().screenHeightDp;
            if (root.getMinimumHeight() != h) root.setMinimumHeight(h);
            View st = stageView;
            if (st != null && st.getParent() == root && st.getLayoutParams().height != h) { st.getLayoutParams().height = h; st.requestLayout(); }
            if (st != null && page != null && page.getMinimumHeight() != h) page.setMinimumHeight(h);
        });
    }

    private static void screen(Activity a, LinearLayout page, Step s, SetupSteps.State st, boolean wide) {
        List<View> buttons = new ArrayList<>();
        if (s == Step.WELCOME && wide) page.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        if (s == Step.DONE && !wide) page.setPadding(0, PUi.dp(a, 14), 0, 0);
        String over = s == Step.WELCOME ? "欢迎" : s == Step.DONE ? "设置完成" : place(s);
        LinearLayout head = PUi.row(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (s != Step.WELCOME && s != Step.DONE) {
            View back = PUi.back(a, Haptics.on(Haptics.Word.TICK, v -> go(a, SetupSteps.previous(s))));
            back.setTag("back");
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(PUi.dp(a, 40), PUi.dp(a, 40));
            bl.setMarginEnd(PUi.dp(a, 10));
            head.addView(back, bl);
        }
        head.addView(PUi.section(a, over));
        PUi.add(page, head, s == Step.WELCOME || wide ? 0 : 14);
        TextView q = PUi.text(a, question(a, s), s == Step.WELCOME ? 34 : 28, R.color.bn_text, 800);
        q.setAccessibilityHeading(true);
        PUi.add(page, q, 4);
        PUi.add(page, PUi.text(a, line(a, s, st), 15, R.color.bn_text_2, 400), 8);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        PUi.add(page, body, 16, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        switch (s) {
            case WELCOME: welcome(a, body, buttons); break;
            case ACCESS: access(a, body, st, buttons); break;
            case KEYS: keys(a, body, st, buttons); break;
            case FIRMWARE: firmware(a, body, st, buttons, wide); break;
            case GAMES: games(a, body, st, buttons); break;
            default: done(a, body, st, buttons);
        }
        View spacer = new View(a);
        page.addView(spacer, new LinearLayout.LayoutParams(1, 0, (s == Step.WELCOME || s == Step.DONE) && wide ? 1 : 2));
        LinearLayout row = new LinearLayout(a);
        boolean welcomeWide = s == Step.WELCOME && wide;
        row.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setGravity(welcomeWide ? Gravity.START | Gravity.CENTER_VERTICAL : wide ? Gravity.END | Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        if (!wide) java.util.Collections.reverse(buttons);
        for (View b : buttons) {
            LinearLayout.LayoutParams lp = wide ? PUi.wrap() : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row.getChildCount() > 0) { if (wide) lp.setMarginStart(PUi.dp(a, 12)); else lp.topMargin = PUi.dp(a, 8); }
            row.addView(b, lp);
        }
        PUi.add(page, row, 14, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (s == Step.DONE && wide) page.addView(new View(a), 0, new LinearLayout.LayoutParams(1, 0, 1));
        if (s == Step.WELCOME) {
            TextView foot = PUi.text(a, "密钥、固件与文件夹路径均仅保存在本地设备上。", 12, R.color.bn_text_2, 400);
            if (!wide) foot.setGravity(Gravity.CENTER);
            PUi.add(page, foot, 12, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (wide) page.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        }
    }

    private static String question(Activity a, Step s) {
        switch (s) {
            case WELCOME: return a.getString(R.string.app_name);
            case ACCESS: return "授予文件访问权限";
            case KEYS: return "添加主机密钥";
            case FIRMWARE: return "添加主机固件";
            case GAMES: return "你的游戏在哪里？";
            default: {
                int n = gamesFound();
                Library lib = Library.now();
                return n > 0 ? "已找到 " + n + " 款游戏" : lib != null && lib.scanningNow() ? "正在扫描你的游戏" : "游戏环境已配置完成";
            }
        }
    }

    private static String line(Activity a, Step s, SetupSteps.State st) {
        switch (s) {
            case WELCOME: return "将你自己的 Switch 游戏原生运行于本设备。只需简短四步：文件权限、密钥、固件以及游戏位置。";
            case ACCESS: return "应用需要直接从手机内置存储或 SD 卡中读取你的游戏与固件文件。Android 仅需请求一次授权。";
            case KEYS: return "从你本人主机导出的 prod.keys。应用用其解密 NSP 与 XCI 文件，密钥永远不会离开本设备。";
            case FIRMWARE: return "游戏将从中获取共享字体，Mii 角色将获取模型部件。请使用与密钥相同的固件版本。";
            case GAMES: return "添加存放 NSP、NSZ、XCI、XCZ、.nup 文件或解包游戏文件夹的所有目录。";
            default:
                return "已配置 " + st.gameFolders + " 个游戏文件夹" + (st.addonFolders > 0 ? "，以及 " + st.addonFolders + " 个更新与 DLC 文件夹" : "")
                        + "。所有设置日后都可在“设置”中修改。";
        }
    }

    private static void welcome(Activity a, LinearLayout body, List<View> buttons) {
        buttons.add(primary = main(a, "开始设置", null, v -> go(a, SetupSteps.next(Step.WELCOME))));
    }

    private static void access(Activity a, LinearLayout body, SetupSteps.State st, List<View> buttons) {
        if (st.access) {
            body.addView(chip(a, "check", "已授予文件访问权限", null, Chip.DONE, null), PUi.wrap());
            buttons.add(primary = next(a, Step.ACCESS));
            return;
        }
        body.addView(PUi.text(a, "点击下方按钮将打开 Android 权限设置页面：开启“授予所有文件管理权限”开关后返回即可。", 13, R.color.bn_text_2, 400));
        buttons.add(primary = main(a, "去开启权限", "lock", v -> LibrarySettings.openAccessSettings(a)));
    }

    private static void keys(Activity a, LinearLayout body, SetupSteps.State st, List<View> buttons) {
        if (keysRejected) {
            body.addView(chip(a, "warning", "所选不是有效的 prod.keys，现有配置未改动。", null, Chip.WARN, null), PUi.wrap());
            buttons.add(quiet(a, "稍后再说", v -> later(a, "keys_later", Step.KEYS)));
            buttons.add(primary = main(a, "重新选择文件", "key", v -> LibrarySettings.pickFile(a, LibrarySettings.REQ_KEYS, "请选择你的 prod.keys")));
        } else if (st.keys) {
            body.addView(chip(a, "check", "已添加 prod.keys", null, Chip.DONE, null), PUi.wrap());
            buttons.add(quiet(a, "重新选择", v -> LibrarySettings.pickFile(a, LibrarySettings.REQ_KEYS, "请选择你的 prod.keys")));
            buttons.add(primary = next(a, Step.KEYS));
        } else {
            buttons.add(quiet(a, "稍后再说", v -> later(a, "keys_later", Step.KEYS)));
            buttons.add(primary = main(a, "选择 prod.keys", "key", v -> LibrarySettings.pickFile(a, LibrarySettings.REQ_KEYS, "请选择你的 prod.keys")));
        }
    }

    private static void firmware(Activity a, LinearLayout body, SetupSteps.State st, List<View> buttons, boolean wide) {
        String state = LibrarySettings.firmwareState();
        String fw = PeanutsPrefs.firmwareDir(a);
        String name = fw == null ? "固件" : new File(fw).getName();
        boolean reading = state != null && (state.startsWith("正在读取") || state.startsWith("正在复制"));
        if (reading) {
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 20), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1)));
            card.setPadding(PUi.dp(a, 16), PUi.dp(a, 14), PUi.dp(a, 16), PUi.dp(a, 16));
            LinearLayout head = PUi.row(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(icon(a, "driver", 22));
            TextView t = PUi.text(a, name, 16, R.color.bn_text, 700);
            LinearLayout.LayoutParams tl = PUi.weight();
            tl.setMarginStart(PUi.dp(a, 10));
            head.addView(t, tl);
            card.addView(head);
            PUi.add(card, Strip.of(a, PUi.col(a, R.color.bn_card_stroke), true), 12, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            body.addView(card);
            buttons.add(primary = quiet(a, "稍后再说", v -> later(a, "firmware_later", Step.FIRMWARE)));
            return;
        }
        if (st.firmware) {
            body.addView(chip(a, "check", "已添加固件", null, Chip.DONE, null), PUi.wrap());
            buttons.add(quiet(a, "重新选择", v -> LibrarySettings.pickFirmwareSource(a)));
            buttons.add(primary = next(a, Step.FIRMWARE));
            return;
        }
        if (state != null && state.startsWith("未能添加固件：请先添加")) {
            body.addView(chip(a, "warning", "请先添加密钥：需要密钥才能解密读取固件", null, Chip.WARN, null), PUi.wrap());
            buttons.add(quiet(a, "稍后再说", v -> later(a, "firmware_later", Step.FIRMWARE)));
            buttons.add(primary = main(a, "前往添加密钥", "key", v -> go(a, Step.KEYS)));
            return;
        }
        if (state != null && state.startsWith("等待文件访问权限")) {
            View access = chip(a, "lock", "授予文件权限后即可自动读取固件", null, Chip.WARN, v -> LibrarySettings.openAccessSettings(a));
            body.addView(access, PUi.wrap());
            firstChoice = access;
        } else if (state != null && state.startsWith("未能添加固件")) {
            body.addView(chip(a, "warning", "读取失败，请选择与你的密钥版本匹配的主机固件", null, Chip.WARN, null), PUi.wrap());
        }
        LinearLayout tiles = new LinearLayout(a);
        tiles.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        View folder = choice(a, "folder", "选择文件夹", "已解包出 NCA 文件的固件目录", v -> LibrarySettings.pickFolder(a, LibrarySettings.REQ_FIRMWARE, "请选择固件文件夹"));
        View zip = choice(a, "pack-in", "选择 .zip 压缩包", "直接选择原始固件压缩包", v -> LibrarySettings.pickFile(a, LibrarySettings.REQ_FIRMWARE_ZIP, "请选择固件 ZIP 文件", "application/zip"));
        LinearLayout.LayoutParams f = wide ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        LinearLayout.LayoutParams z = wide ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1) : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (wide) z.setMarginStart(PUi.dp(a, 12)); else z.topMargin = PUi.dp(a, 10);
        tiles.addView(folder, f);
        tiles.addView(zip, z);
        PUi.add(body, tiles, body.getChildCount() > 0 ? 12 : 0, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (firstChoice == null) firstChoice = folder;
        buttons.add(primary = quiet(a, "稍后再说", v -> later(a, "firmware_later", Step.FIRMWARE)));
    }

    private static void games(Activity a, LinearLayout body, SetupSteps.State st, List<View> buttons) {
        Flow chips = new Flow(a);
        if (!Environment.isExternalStorageManager()) {
            View access = chip(a, "lock", "请先授予文件访问权限", null, Chip.WARN, v -> LibrarySettings.openAccessSettings(a));
            chips.addView(access);
            firstChoice = access;
        }
        for (FolderKind k : new FolderKind[] {FolderKinds.GAMES, FolderKinds.ADDONS}) {
            for (String d : k.list(a)) {
                String held = holds(k, d);
                View c = chip(a, k.icon, shortPath(d), held, Chip.NORMAL, v -> LibraryFolders.folderSheet(a, k, d));
                c.setTag("folder:" + d);
                c.setContentDescription(k.title + "，" + d + (held != null ? "，" + held : ""));
                chips.addView(c);
            }
        }
        View add = chip(a, "add", "添加文件夹", null, Chip.ADD, v -> LibraryFolders.pick(a, FolderKinds.GAMES, false));
        add.setTag("add:games");
        chips.addView(add);
        if (firstChoice == null) firstChoice = add;
        if (Environment.isExternalStorageManager()) {   // #1384: Android's picker refuses the storage's top and Download, so these go in by path
            File root = Environment.getExternalStorageDirectory(), download = new File(root, Environment.DIRECTORY_DOWNLOADS), games = new File(root, "Games");
            List<String> dirs = FolderKinds.GAMES.list(a);
            if (download.isDirectory() && FolderList.holding(dirs, download.getPath()) == null)
                chips.addView(chip(a, "folder", "使用 Download", null, Chip.ADD, v -> LibraryFolders.picked(a, FolderKinds.GAMES, download.getPath(), false)));
            if (FolderList.holding(dirs, games.getPath()) == null)
                chips.addView(chip(a, "add", games.isDirectory() ? "使用 Games 文件夹" : "创建 Games 文件夹", null, Chip.ADD, v -> {
                    if (games.isDirectory() || games.mkdirs()) LibraryFolders.picked(a, FolderKinds.GAMES, games.getPath(), false);
                    else LibrarySettings.error(a, "无法创建 Games 文件夹，请改用添加文件夹。");
                }));
        }
        body.addView(chips, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View addons = link(a, "update", st.addonFolders == 0 ? "更新与 DLC 在另外的目录？点此一并添加" : "继续添加更新与 DLC 文件夹",
                v -> LibraryFolders.pick(a, FolderKinds.ADDONS, false));
        addons.setTag("add:addons");
        PUi.add(body, addons, 12, PUi.wrap());
        Button next = (Button) next(a, Step.GAMES);
        if (!SetupSteps.canGoOn(Step.GAMES, st)) { next.setEnabled(false); next.setAlpha(0.5f); }
        else primary = next;
        buttons.add(next);
    }

    private static void done(Activity a, LinearLayout body, SetupSteps.State st, List<View> buttons) {
        Flow chips = new Flow(a);
        if (!st.keys) chips.addView(chip(a, "key", "密钥稍后添加：首次构建游戏前需要", null, Chip.WARN, null));
        if (!st.firmware) chips.addView(chip(a, "driver", "固件稍后添加：首次构建游戏前需要", null, Chip.WARN, null));
        if (chips.getChildCount() > 0) body.addView(chips, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static final long COVER_MIN_MS = 1800, COVER_MAX_MS = 10000, COVER_POLL_MS = 200;

    private static void lastWait(Activity a) {
        if (covering || a.isFinishing() || a.isDestroyed() || !SetupSteps.canFinish(state(a))) return;
        covering = true;
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
        FrameLayout cover = new FrameLayout(a);
        cover.setBackgroundColor(PUi.col(a, R.color.bn_bg));
        cover.setClickable(true);
        cover.setFocusable(true);
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        mid.addView(new CrackingPeanut(a), new LinearLayout.LayoutParams(PUi.dp(a, 180), PUi.dp(a, 180)));
        TextView t = PUi.text(a, "正在初始化 " + a.getString(R.string.app_name), 20, R.color.bn_text, 700);
        t.setPadding(0, PUi.dp(a, 12), 0, 0);
        mid.addView(t, PUi.wrap());
        cover.addView(mid, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        cover.setAlpha(0f);
        decor.addView(cover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        cover.requestFocus();
        cover.animate().alpha(1f).setDuration(160).start();
        long start = android.os.SystemClock.uptimeMillis();
        cover.postDelayed(new Runnable() {
            @Override public void run() {
                long gone = android.os.SystemClock.uptimeMillis() - start;
                Library lib = Library.now();
                boolean reading = lib != null && lib.scanningNow();
                if (gone < COVER_MIN_MS || reading && gone < COVER_MAX_MS) { cover.postDelayed(this, COVER_POLL_MS); return; }
                finish(a);
                cover.animate().alpha(0f).setDuration(260).withEndAction(() -> { decor.removeView(cover); covering = false; }).start();
            }
        }, COVER_POLL_MS);
    }

    private static void finish(Activity a) {
        if (!SetupSteps.canFinish(state(a))) return;
        PeanutsPrefs.setupDone(a, true);
        PeanutsPrefs.setupClear(a);
        keysRejected = false;
        waitTimed = false;
        SetupPeanut.reset();
        Library.changed(owner != null ? owner : a);
    }

    private static void later(Activity a, String mark, Step s) {
        PeanutsPrefs.setupMark(a, mark, true);
        go(a, SetupSteps.next(s));
    }

    static boolean onBack(Activity a) {
        if (a != owner || root == null || !root.isAttachedToWindow() || !root.isShown()) return false;
        Step s = current(a);
        if (s != Step.WELCOME && s != Step.DONE) go(a, SetupSteps.previous(s));
        else Haptics.play(a.getWindow().getDecorView(), Haptics.Word.EDGE);
        return true;
    }

    private static BottomScreen.Explain explain(Activity a, Step s, SetupSteps.State st) {
        BottomScreen.Explain e = new BottomScreen.Explain();
        e.key = "setup:" + s.key;
        e.icon = s.icon;
        e.rows = new ArrayList<>();
        e.keys = new ArrayList<>();
        switch (s) {
            case WELCOME:
                e.title = "欢迎"; e.place = "初始向导";
                e.text = "共四个步骤，大约需要一分钟。之后随时可在“设置”中调整各项配置。";
                e.rows.add(new CharSequence[] {"文件权限", "第 1 步"});
                e.rows.add(new CharSequence[] {"密钥", "第 2 步"});
                e.rows.add(new CharSequence[] {"固件", "第 3 步"});
                e.rows.add(new CharSequence[] {"游戏文件夹", "第 4 步"});
                e.keys.add(new String[] {"A", "开始设置"});
                break;
            case ACCESS:
                e.title = "文件权限"; e.place = place(s);
                e.text = "Android 系统要求授权后才能读取应用外部的文件夹。应用只会访问你指定的目录，数据绝不会上传离开本设备。";
                e.rows.add(new CharSequence[] {"当前状态", st.access ? "已授权" : "尚未授权"});
                e.rows.add(new CharSequence[] {"用途", "读取本地游戏与固件"});
                break;
            case KEYS:
                e.title = "密钥"; e.place = place(s);
                e.text = "NSP 与 XCI 游戏文件均使用主机密钥加密。应用会在本地使用你的密钥解密读取，绝不会对外发送。";
                e.rows.add(new CharSequence[] {"当前状态", st.keys ? "已添加" : "尚未添加"});
                e.rows.add(new CharSequence[] {"用途", "构建与解密游戏"});
                break;
            case FIRMWARE:
                e.title = "固件"; e.place = place(s);
                e.text = "游戏从中读取内置共享字体，Mii 使用其中的形象数据。缺少字体可能导致部分游戏启动时直接停止。";
                e.rows.add(new CharSequence[] {"当前状态", st.firmware ? "已添加" : "尚未添加"});
                e.rows.add(new CharSequence[] {"用途", "游戏运行字体与 Mii 资源"});
                break;
            case GAMES:
                e.title = "你的游戏"; e.place = place(s);
                e.text = "添加你存放游戏的所有目录（无论内置存储还是 SD 卡）。点击文件夹标签即可移除，但原有游戏文件会保留。";
                e.rows.add(new CharSequence[] {"游戏文件夹", String.valueOf(st.gameFolders)});
                if (st.addonFolders > 0) e.rows.add(new CharSequence[] {"更新与 DLC 文件夹", String.valueOf(st.addonFolders)});
                e.rows.add(new CharSequence[] {"已发现游戏", String.valueOf(gamesFound())});
                break;
            default:
                e.title = "设置完成"; e.place = "初始向导";
                e.text = "你的游戏即将出现在主页中。日后可随时前往“设置”进行更改。";
                e.rows.add(new CharSequence[] {"密钥", st.keys ? "已添加" : "稍后设置"});
                e.rows.add(new CharSequence[] {"固件", st.firmware ? "已添加" : "稍后设置"});
                e.rows.add(new CharSequence[] {"游戏文件夹", String.valueOf(st.gameFolders)});
                e.rows.add(new CharSequence[] {"已发现游戏", String.valueOf(gamesFound())});
        }
        if (s != Step.WELCOME && s != Step.DONE) { e.keys.add(new String[] {"A", "确认"}); e.keys.add(new String[] {"B", "返回"}); }
        return e;
    }

    private static String place(Step s) { return String.format(Locale.ROOT, "第 %d 步，共 %d 步", SetupSteps.number(s), SetupSteps.COUNTED.size()); }

    private enum Chip { NORMAL, ADD, DONE, WARN }

    private static View chip(Activity a, String icon, CharSequence text, CharSequence count, Chip kind, View.OnClickListener l) {
        LinearLayout c = PUi.row(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setMinimumHeight(PUi.dp(a, kind == Chip.DONE ? 44 : 40));
        c.setPadding(PUi.dp(a, 12), PUi.dp(a, 6), PUi.dp(a, 16), PUi.dp(a, 6));
        int fill, ink;
        switch (kind) {
            case ADD: fill = PUi.col(a, R.color.bn_tint); ink = PUi.col(a, R.color.bn_accent); break;
            case DONE: fill = PUi.col(a, R.color.bn_leaf); ink = PUi.col(a, R.color.bn_on_leaf); break;
            case WARN: fill = PUi.col(a, R.color.bn_danger_tint); ink = PUi.col(a, R.color.bn_danger); break;
            default: fill = PUi.col(a, R.color.bn_card); ink = PUi.col(a, R.color.bn_text);
        }
        GradientDrawable bg = PUi.round(fill, PUi.dp(a, 22), kind == Chip.NORMAL ? PUi.col(a, R.color.bn_card_stroke) : 0, kind == Chip.NORMAL ? PUi.dp(a, 1) : 0);
        c.setBackground(l == null ? bg : PUi.ripple(a, bg));
        ImageView ic = new ImageView(a);
        ic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Drawable d = Icons.get(a, icon, Icons.Ink.NORMAL);
        if (d != null && kind != Chip.NORMAL) { d = d.mutate(); d.setTint(ink); }
        ic.setImageDrawable(d);
        c.addView(ic, new LinearLayout.LayoutParams(PUi.dp(a, 18), PUi.dp(a, 18)));
        TextView t = PUi.text(a, text, 14, R.color.bn_text, kind == Chip.NORMAL ? 600 : 700);
        t.setTextColor(ink);
        LinearLayout.LayoutParams tl = PUi.wrap();
        tl.setMarginStart(PUi.dp(a, 8));
        c.addView(t, tl);
        if (count != null) {
            TextView n = PUi.text(a, count, 14, R.color.bn_text_2, 500);
            LinearLayout.LayoutParams nl = PUi.wrap();
            nl.setMarginStart(PUi.dp(a, 8));
            c.addView(n, nl);
        }
        if (l != null) {
            c.setFocusable(true);
            c.setClickable(true);
            c.setOnClickListener(Haptics.on(Haptics.Word.TICK, l));
        }
        return c;
    }

    private static View choice(Activity a, String icon, String title, String line, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(PUi.dp(a, 16), PUi.dp(a, 16), PUi.dp(a, 16), PUi.dp(a, 16));
        c.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 20), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1))));
        TextView tile = PUi.text(a, "", 18, R.color.bn_text, 400);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(PUi.round(PUi.col(a, R.color.bn_tint), PUi.dp(a, 14), 0, 0));
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Icons.tile(tile, icon);
        c.addView(tile, new LinearLayout.LayoutParams(PUi.dp(a, 44), PUi.dp(a, 44)));
        PUi.add(c, PUi.text(a, title, 16, R.color.bn_text, 700), 10);
        PUi.add(c, PUi.text(a, line, 13, R.color.bn_text_2, 400), 2);
        c.setFocusable(true);
        c.setClickable(true);
        c.setContentDescription(title + "，" + line);
        c.setOnClickListener(Haptics.on(Haptics.Word.TICK, l));
        c.setTag("choice:" + title);
        return c;
    }

    private static View link(Activity a, String icon, String text, View.OnClickListener l) {
        LinearLayout c = PUi.row(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setMinimumHeight(PUi.dp(a, 36));
        c.setPadding(PUi.dp(a, 6), 0, PUi.dp(a, 10), 0);
        c.setBackground(PUi.ripple(a, PUi.round(Color.TRANSPARENT, PUi.dp(a, 12), 0, 0)));
        ImageView ic = new ImageView(a);
        Drawable d = Icons.get(a, icon, Icons.Ink.NORMAL);
        if (d != null) { d = d.mutate(); d.setTint(PUi.col(a, R.color.bn_accent)); }
        ic.setImageDrawable(d);
        ic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.addView(ic, new LinearLayout.LayoutParams(PUi.dp(a, 18), PUi.dp(a, 18)));
        TextView t = PUi.text(a, text, 14, R.color.bn_accent, 700);
        LinearLayout.LayoutParams tl = PUi.wrap();
        tl.setMarginStart(PUi.dp(a, 8));
        c.addView(t, tl);
        c.setFocusable(true);
        c.setClickable(true);
        c.setOnClickListener(Haptics.on(Haptics.Word.TICK, l));
        return c;
    }

    private static ImageView icon(Activity a, String name, int dp) {
        ImageView v = new ImageView(a);
        v.setImageDrawable(Icons.get(a, name, Icons.Ink.NORMAL));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(PUi.dp(a, dp), PUi.dp(a, dp)));
        return v;
    }

    private static View main(Activity a, String text, String icon, View.OnClickListener l) {
        Button b = PUi.button(a, text, PUi.Kind.PRIMARY, Haptics.on(Haptics.Word.TICK, l));
        Drawable d = icon == null ? null : Icons.get(a, icon, Icons.Ink.ON_BANANA);
        if (d != null) { b.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null); b.setCompoundDrawablePadding(PUi.dp(a, 8)); }
        b.setTag("main:" + text);
        return b;
    }

    private static View quiet(Activity a, String text, View.OnClickListener l) {
        Button b = PUi.button(a, text, PUi.Kind.QUIET, Haptics.on(Haptics.Word.TICK, l));
        b.setTag("quiet:" + text);
        return b;
    }

    private static View next(Activity a, Step s) {
        Button b = PUi.button(a, "继续", PUi.Kind.PRIMARY, Haptics.on(Haptics.Word.TICK, v -> {
            if (!SetupSteps.canGoOn(s, state(a))) { Haptics.play(v, Haptics.Word.REJECT); return; }
            go(a, SetupSteps.next(s));
        }));
        b.setTag("next");
        return b;
    }

    static String shortPath(String path) {
        String p = FolderList.clean(path);
        if (p == null) return "";
        if (p.startsWith("/storage/emulated/0")) return "手机存储" + p.substring("/storage/emulated/0".length());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("/storage/[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}(.*)").matcher(p);
        if (m.matches()) return "SD 卡" + m.group(1);
        return p;
    }

    private static int gamesFound() {
        List<LibraryScanner.Title> t = Library.titlesNow();
        return t == null ? 0 : t.size();
    }

    private static String holds(FolderKind k, String path) {
        List<LibraryScanner.Title> titles = Library.titlesNow();
        if (titles == null || !Library.scannedOnce()) return null;
        List<String> one = java.util.Collections.singletonList(path);
        int games = 0, updates = 0, dlc = 0;
        for (LibraryScanner.Title t : titles) {
            if (t.base != null && FolderList.holding(one, t.base.file.getPath()) != null) games++;
            for (LibraryScanner.Source s : t.updates) if (FolderList.holding(one, s.file.getPath()) != null) updates++;
            for (LibraryScanner.Source s : t.dlcs) if (FolderList.holding(one, s.file.getPath()) != null) dlc++;
        }
        if (k == FolderKinds.ADDONS) {
            if (updates == 0 && dlc == 0) return null;
            return updates == 0 ? dlc + " 个 DLC" : dlc == 0 ? updates + " 个更新" : updates + " 个更新，" + dlc + " 个 DLC";
        }
        return String.valueOf(games);
    }

    private static final class Flow extends ViewGroup {
        private final int gap;
        Flow(android.content.Context c) { super(c); gap = PUi.dp(c, 8); }

        @Override protected void onMeasure(int ws, int hs) {
            int max = MeasureSpec.getSize(ws), x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                v.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                if (x > 0 && x + v.getMeasuredWidth() > max) { x = 0; y += line + gap; line = 0; }
                x += v.getMeasuredWidth() + gap;
                line = Math.max(line, v.getMeasuredHeight());
            }
            setMeasuredDimension(max, y + line);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int max = r - l, x = 0, y = 0, line = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                if (x > 0 && x + v.getMeasuredWidth() > max) { x = 0; y += line + gap; line = 0; }
                v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
                x += v.getMeasuredWidth() + gap;
                line = Math.max(line, v.getMeasuredHeight());
            }
        }
    }
}
