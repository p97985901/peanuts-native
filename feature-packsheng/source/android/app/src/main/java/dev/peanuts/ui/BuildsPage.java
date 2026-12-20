package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import dev.nxnative.android.R;
import dev.peanuts.GameNames;
import dev.peanuts.PeanutsPrefs;
import dev.peanuts.build.BuildHistory;
import dev.peanuts.build.BuildListener;
import dev.peanuts.build.BuildPipeline;
import dev.peanuts.build.BuildQueue;
import dev.peanuts.build.BuildRequest;
import dev.peanuts.build.BuildTime;
import dev.peanuts.build.ModBuildPipeline;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Builds page: everything about building in one place, in Home's place while it is open (MainActivity.build's hook); Back returns to Home
 * (SettingsPage.onBack). Two tabs, L1 / R1 between them:
 * <ul>
 * <li>Now: the game that builds, its steps with their times and the one it is in turning, its percent and the time left (BuildTime, from this device's
 *     builds), why the queue waits (heat, the battery, a game that runs), Pause, Stop, Go on anyway; then Up next: each waiting game with its place and
 *     time, and A (or a tap) on one for Build next, Move up, Move down, Remove from queue and its game page; Build all and Stop all.</li>
 * <li>History: the builds that ended on this device (BuildHistory), by day, each ready one with its time and each stopped one with why in words and what
 *     helps (Retry or Resume, Free up space, Import again with DLC, Try anyway, Share build log, Dismiss).</li>
 * </ul>
 * Its header has Screens off while something builds, and Settings (the build folder is in Settings › Library). The second screen explains what the focus
 * is on. Ways in: Home's Building tab and a building cover, the bottom screen's A, a build's notification, a game's Build area.
 */
public final class BuildsPage {
    private BuildsPage() {}

    private static String gameName(String titleId, String fallback) { return GameNames.display(titleId, fallback); }

    static final String NOW = "now", HISTORY = "history";
    private static boolean open;
    private static String tab = NOW;
    private static String focusOn;   // the game the focus goes to when the page opens (a cover's tap), null: the first
    private static Activity owner;
    private static LinearLayout box;
    private static Runnable observer;
    private static String shownSig;
    private static final List<View> keyed = new ArrayList<>();
    private static final Map<View, Runnable> explains = new HashMap<>();
    private static final Map<String, View> rowOf = new HashMap<>();
    private static final Map<View, Runnable> yOf = new HashMap<>();   // what Y does on a card or row (Stop, Remove from queue)
    private static String expanded;   // the History row that shows its why and its buttons (its record's key)
    private static boolean reveal;    // that row was just opened: scroll its buttons into view once
    // the build that runs: the views that follow it
    private static TextView nowPct, nowLeft, nowWait;
    private static ProgressBar nowBar;
    private static View nowGoOn;
    private static final TextView[] stepRight = new TextView[BuildHistory.STEPS];

    // ---- Ways in and out ----

    /** The Builds page in Home's place: Now, or History when this game's last build stopped; the focus on this game (null: the first) */
    public static void open(Activity a, String titleId) {
        open = true;
        focusOn = titleId;
        tab = NOW;
        if (titleId != null && BuildPipeline.queued(titleId) == null && !runs(titleId)) {
            BuildHistory.Record r = BuildPipeline.history(a).last(titleId);
            if (r != null) tab = HISTORY;
        }
        expanded = null;
        dev.nxnative.android.GamePagePort.showHome(a);
    }

    /** A build's notification opened the app (BuildPipeline.OPEN_BUILDS): the Builds page at its tab (MainActivity.fromIntent's hook) */
    public static void fromIntent(Activity a, Intent i) {
        String t = i == null ? null : i.getStringExtra(BuildPipeline.OPEN_BUILDS);
        if (t == null) return;
        i.removeExtra(BuildPipeline.OPEN_BUILDS);
        open = true;
        tab = HISTORY.equals(t) ? HISTORY : NOW;
        focusOn = null;
        expanded = null;
        a.getWindow().getDecorView().post(() -> dev.nxnative.android.GamePagePort.showHome(a));
    }

    /** Back (SettingsPage.onBack): Home again; false when the page does not show */
    public static boolean onBack(Activity a) {
        if (!open || a != owner || box == null || !box.isAttachedToWindow()) return false;
        close(a);
        return true;
    }

    private static void close(Activity a) {
        open = false;
        if (observer != null) BuildPipeline.unobserve(observer);
        observer = null;
        dev.nxnative.android.GamePagePort.showHome(a);
    }

    /** MainActivity.build's hook: the page into Home's place while it is open; false: Home as before */
    public static boolean lay(Activity a, LinearLayout content) {
        if (!open) return false;
        owner = a;
        box = content;
        BottomScreen.page(a);   // off Home: the second screen explains what the focus is on
        render();
        watch();
        dev.peanuts.ctl.Ctl.screen();
        return true;
    }

    /** Whether the page shows now (the control interface's status file) */
    static boolean showing() { return open && box != null && box.isAttachedToWindow(); }

    /** The tab that shows, null when the page does not (the control interface's status file) */
    static String tabShown() { return showing() ? tab : null; }

    /** The control interface's nav to=builds: the page at a tab (null: Now) */
    static void openTab(Activity a, String t) {
        open = true;
        tab = HISTORY.equals(t) ? HISTORY : NOW;
        focusOn = null;
        expanded = null;
        dev.nxnative.android.GamePagePort.showHome(a);
    }

    private static boolean runs(String titleId) {
        Library l = Library.now();
        return l != null && l.building(titleId) || titleId.equalsIgnoreCase(ModBuildPipeline.runningTitle()) && ModBuildPipeline.running() != 0;
    }

    // ---- Following the builds ----

    private static void watch() {
        if (observer != null) BuildPipeline.unobserve(observer);
        shownSig = sig();
        observer = new Runnable() {
            @Override public void run() {
                if (!showing()) { BuildPipeline.unobserve(this); if (observer == this) observer = null; return; }
                String s = sig();
                if (!s.equals(shownSig)) { shownSig = s; render(); return; }
                live();
            }
        };
        BuildPipeline.observe(observer);
    }

    /** What the page shows, as one string: a change draws it again (the numbers of the build that runs change in place) */
    private static String sig() {
        Activity a = owner;
        if (a == null) return "";
        StringBuilder s = new StringBuilder(tab);
        s.append('|').append(BuildPipeline.running()).append('|').append(ModBuildPipeline.running()).append('|').append(BuildPipeline.stage());
        s.append('|').append(BuildPipeline.held()).append('|').append(BuildPipeline.waitReason()).append('|').append(BuildPipeline.goOnOffered(currentTitle()));
        for (BuildQueue.Item i : BuildPipeline.queue(a).items()) s.append('|').append(i.id).append(i.state);
        BuildHistory h = BuildPipeline.history(a);
        s.append('|').append(h == null ? 0 : h.list().size()).append('|').append(expanded);
        return s.toString();
    }

    private static String currentTitle() {
        BuildQueue q = BuildPipeline.queueNow();
        BuildQueue.Item r = q == null ? null : q.running();
        return r == null ? "" : r.titleId();
    }

    // ---- The page ----

    private static void render() {
        Activity a = owner;
        LinearLayout c = box;
        if (a == null || c == null) return;
        View had = a.getCurrentFocus();
        String keep = null;
        for (Map.Entry<String, View> e : rowOf.entrySet()) if (e.getValue() == had) keep = e.getKey();
        c.removeAllViews();
        keyed.clear();
        explains.clear();
        rowOf.clear();
        yOf.clear();
        nowPct = nowLeft = nowWait = null;
        nowBar = null;
        nowGoOn = null;
        java.util.Arrays.fill(stepRight, null);
        header(a, c);
        tabs(a, c);
        if (NOW.equals(tab)) now(a, c); else history(a, c);
        Haptics.watch(c);
        for (View v : keyed) v.setOnKeyListener(KEYS);
        String target = keep != null ? keep : focusOn;
        focusOn = null;
        c.post(() -> {
            if (c.isInTouchMode()) { explainPage(); return; }
            View t = target == null ? null : rowOf.get(target);
            if (t == null) t = rowOf.get("now");
            if (t == null && !keyed.isEmpty()) t = keyed.get(0);
            if (t != null) t.requestFocus();
            else explainPage();
        });
    }

    /** Back, the title, and the header's buttons: Screens off while something builds or waits, Settings */
    private static void header(Activity a, LinearLayout c) {
        LinearLayout h = PUi.row(a);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(PUi.back(a, v -> close(a)), new LinearLayout.LayoutParams(PUi.dp(a, 44), PUi.dp(a, 44)));
        TextView t = PUi.text(a, "构建中心", 22, R.color.bn_text, 800);
        t.setAccessibilityHeading(true);
        LinearLayout.LayoutParams tl = PUi.weight();
        tl.setMarginStart(PUi.dp(a, 14));
        h.addView(t, tl);
        boolean busy = BuildPipeline.queueing() || ModBuildPipeline.running() != 0;
        if (busy) {
            View off = Library.headerAction(a, R.drawable.ic_screens_off, "关闭屏幕", "在构建运行时关闭屏幕", null, Haptics.on(Haptics.Word.CLICK, v -> ScreensOff.show(a)));
            LinearLayout.LayoutParams ol = PUi.wrap();
            ol.setMarginEnd(PUi.dp(a, 12));
            h.addView(off, ol);
        }
        View set = Library.headerAction(a, R.drawable.ic_settings, "设置", "设置：构建文件夹、仅充电时构建、夜间自动构建", null,
                Haptics.on(Haptics.Word.CLICK, v -> dev.nxnative.android.GamePagePort.showSettings(a, "文件夹")));
        h.addView(set, PUi.wrap());
        PUi.add(c, h, 0);
    }

    /** Now and History, as the app's tabs: the chosen one in the accent over a short bar */
    private static void tabs(Activity a, LinearLayout c) {
        LinearLayout row = PUi.row(a);
        String[] keys = {NOW, HISTORY}, labels = {"当前队列", "历史记录"};
        for (int k = 0; k < keys.length; k++) {
            String key = keys[k];
            boolean on = key.equals(tab);
            LinearLayout t = new LinearLayout(a);
            t.setOrientation(LinearLayout.VERTICAL);
            TextView l = PUi.text(a, labels[k], 15, on ? R.color.bn_accent : R.color.bn_text_2, on ? 700 : 600);
            l.setSingleLine(true);
            l.setGravity(Gravity.CENTER);
            l.setPadding(PUi.dp(a, 12), PUi.dp(a, 10), PUi.dp(a, 12), PUi.dp(a, 8));
            t.addView(l);
            View bar = new View(a);
            bar.setBackground(PUi.round(PUi.col(a, R.color.bn_accent), PUi.dp(a, 2), 0, 0));
            bar.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(a, 3));
            bl.leftMargin = bl.rightMargin = PUi.dp(a, 8);
            t.addView(bar, bl);
            t.setBackground(PUi.ripple(a, PUi.round(Color.TRANSPARENT, PUi.dp(a, 10), 0, 0)));
            t.setClickable(true);
            t.setFocusable(true);
            t.setSelected(on);
            t.setContentDescription(labels[k] + (on ? "，标签页，已选中" : "，标签页"));
            t.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> { if (!key.equals(tab)) { tab = key; expanded = null; render(); } }));
            row.addView(t, PUi.wrap());
            keyed.add(t);
        }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);   // as the app's tabs: each tab as wide as its word
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.addView(row);
        PUi.add(c, hs, 6);
    }

    /** L1 / R1: the other tab; Y on the build that runs: Stop; on a waiting game: Remove from queue */
    private static final View.OnKeyListener KEYS = (v, code, ev) -> {
        if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() != 0) return false;
        if (code == KeyEvent.KEYCODE_BUTTON_L1 || code == KeyEvent.KEYCODE_BUTTON_R1) {
            Haptics.play(v, Haptics.Word.TICK);
            tab = NOW.equals(tab) ? HISTORY : NOW;
            expanded = null;
            render();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BUTTON_Y) {
            Runnable y = yOf.get(v);
            if (y != null) { Haptics.play(v, Haptics.Word.HEAVY); y.run(); return true; }
        }
        return false;
    };

    // ---- Now ----

    private static void now(Activity a, LinearLayout c) {
        BuildSteps.Now n = BuildSteps.now(a);
        BuildQueue q = BuildPipeline.queue(a);
        List<BuildQueue.Item> waiting = q.waiting();
        if (n != null) running(a, c, n, q);
        else if (BuildPipeline.held() && !waiting.isEmpty()) paused(a, c, waiting.get(0));
        else if (BuildPipeline.waitReason() != null && !waiting.isEmpty()) waits(a, c, waiting.get(0));
        if (!waiting.isEmpty()) upNext(a, c, n, q, waiting);
        if (n == null && waiting.isEmpty()) {
            LinearLayout e = card(a);
            e.addView(PUi.text(a, "当前没有正在构建的任务", 16, R.color.bn_text, 700));
            PUi.add(e, PUi.small(a, "可在游戏详情页单独构建游戏，或使用“全部构建”按顺序构建所有待处理游戏。“历史记录”中显示已结束的构建。"), 4);
            Button all = PUi.button(a, "全部构建…", PUi.Kind.TONAL, Haptics.on(Haptics.Word.TICK, v -> Library.buildAll(a)));
            PUi.add(e, all, 12, PUi.wrap());
            keyed.add(all);
            PUi.add(c, e, 14);
            rowOf.put("now", all);
        }
    }

    /** The build that runs: the game, its steps, its percent and time left, why it waits, Pause and Stop */
    private static void running(Activity a, LinearLayout c, BuildSteps.Now n, BuildQueue q) {
        String shownName = gameName(n.titleId, n.name);
        LinearLayout card = card(a);
        LinearLayout top = PUi.row(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(cover(a, n.titleId, shownName, 60));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(PUi.dp(a, 14), 0, 0, 0);
        TextView name = PUi.text(a, n.mods ? shownName + "（含模组）" : shownName, 17, R.color.bn_text, 800);
        name.setMaxLines(2);
        col.addView(name);
        BuildQueue.Item it = n.mods ? null : q.get(n.id);
        String place = it == null ? "" : q.placeText(it);
        String sub = n.mods ? "在“模组与金手指”中构建，独立于游戏本体构建" : (place.isEmpty() ? "正在构建" : place) + (n.companion ? "，完成后将自动安装双屏伴侣" : "");
        col.addView(PUi.small(a, sub));
        top.addView(col, PUi.weight());
        card.addView(top);
        nowWait = PUi.text(a, "", 14, R.color.bn_text, 600);
        nowWait.setVisibility(View.GONE);
        PUi.add(card, nowWait, 10);
        nowBar = Strip.card(a);
        nowBar.setMax(100);
        PUi.add(card, nowBar, 12);
        LinearLayout under = PUi.row(a);
        nowPct = PUi.text(a, "", 14, R.color.bn_accent, 700);
        under.addView(nowPct, PUi.weight());
        nowLeft = PUi.small(a, "");
        under.addView(nowLeft, PUi.wrap());
        PUi.add(card, under, 6);
        if (!n.mods) {
            LinearLayout steps = new LinearLayout(a);
            steps.setOrientation(LinearLayout.VERTICAL);
            for (int s = 0; s < BuildHistory.STEPS; s++) if (BuildSteps.runs(n, s)) steps.addView(stepRow(a, n, s));
            PUi.add(card, steps, 10);
        } else PUi.add(card, PUi.small(a, n.detail), 8);
        LinearLayout buttons = PUi.row(a);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        Button pause = n.mods ? null : PUi.button(a, "暂停", PUi.Kind.TONAL, Haptics.on(Haptics.Word.CLICK, v -> { BuildPipeline.pause(a); Toast.makeText(a, "构建现已暂停，点击“继续”将从停止处继续。", Toast.LENGTH_LONG).show(); }));
        Button stop = PUi.button(a, "停止", pause == null ? PUi.Kind.TONAL : PUi.Kind.SOFT, v -> stopAsk(a, n));
        if (pause != null) { buttons.addView(pause, PUi.wrap()); keyed.add(pause); }
        LinearLayout.LayoutParams sl = PUi.wrap();
        if (pause != null) sl.setMarginStart(PUi.dp(a, 10));
        buttons.addView(stop, sl);
        keyed.add(stop);
        PUi.add(card, buttons, 14);
        Button goOn = PUi.button(a, "仍要继续", PUi.Kind.TONAL, v -> { Haptics.play(v, Haptics.Word.HEAVY); BuildPipeline.goOnAnyway(a); v.setVisibility(View.GONE); });
        goOn.setVisibility(View.GONE);
        nowGoOn = goOn;
        PUi.add(card, goOn, 10, PUi.wrap());
        keyed.add(goOn);
        card.setFocusable(true);
        card.setClickable(true);
        card.setOnClickListener(Haptics.on(Haptics.Word.CLICK, v -> GameSheet.open(a, n.titleId)));
        yOf.put(card, () -> stopAsk(a, n));
        keyed.add(0, card);
        rowOf.put("now", card);
        rowOf.put(n.titleId.toUpperCase(Locale.ROOT), card);
        PUi.add(c, card, 14);
        explain(card, () -> explainRunning(a));
        live();
    }

    /** One step: done (the app's ready mark and its time), the one it is in (turning, and its own percent), or still to come */
    private static View stepRow(Activity a, BuildSteps.Now n, int s) {
        LinearLayout r = PUi.row(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(PUi.dp(a, 30));
        boolean done = n.stage > s, at = n.stage == s;
        View mark;
        if (done) mark = readyMark(a, 18);
        else if (at) {
            ProgressBar spin = new ProgressBar(a, null, android.R.attr.progressBarStyleSmall);
            spin.setIndeterminate(true);
            spin.setIndeterminateTintList(ColorStateList.valueOf(PUi.col(a, R.color.bn_banana)));
            spin.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            mark = spin;
        } else mark = new View(a);
        r.addView(mark, new LinearLayout.LayoutParams(PUi.dp(a, 18), PUi.dp(a, 18)));
        TextView name = PUi.text(a, BuildSteps.NAMES[s], 14, done || at ? R.color.bn_text : R.color.bn_text_2, at ? 700 : 500);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = PUi.weight();
        nl.setMarginStart(PUi.dp(a, 10));
        r.addView(name, nl);
        TextView right = PUi.text(a, "", 13, at ? R.color.bn_accent : R.color.bn_text_2, at ? 700 : 400);
        r.addView(right, PUi.wrap());
        stepRight[s] = right;
        return r;
    }

    /** The app's ready mark: a check in a round leaf circle (as a ready cover's) */
    private static View readyMark(Activity a, int dp) {
        TextView ok = PUi.text(a, "✓", Math.max(9, dp / 2 + 2), R.color.bn_on_leaf, 700);
        ok.setGravity(Gravity.CENTER);
        ok.setIncludeFontPadding(false);
        ok.setBackground(PUi.round(PUi.col(a, R.color.bn_leaf), PUi.dp(a, 999), 0, 0));
        ok.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return ok;
    }

    /** The numbers of the build that runs, in place: its percent, the time left, each step's time or percent, why it waits */
    private static void live() {
        Activity a = owner;
        if (a == null || nowBar == null) return;
        BuildSteps.Now n = BuildSteps.now(a);
        if (n == null) return;
        nowPct.setText(n.percent + " %");
        Motion.progress(nowBar, Math.max(0, Math.min(100, n.percent)), false);
        nowLeft.setText(n.mods ? "" : BuildTime.leftWords(n.left));
        for (int s = 0; s < BuildHistory.STEPS; s++) {
            TextView t = stepRight[s];
            if (t == null) continue;
            if (s < n.stage) t.setText(BuildSteps.took(n.times[s]));
            else if (s == n.stage) t.setText(n.stagePercent >= 0 ? n.stagePercent + " %" : "");
            else t.setText("");
        }
        boolean hot = BuildPipeline.goOnOffered(n.titleId);
        String paused = hot ? "等待中：设备温度较高。降温后将从当前进度继续。如果设备并不烫，可点击“仍要继续”。" : null;
        if (nowWait != null) { nowWait.setText(paused); nowWait.setVisibility(paused == null ? View.GONE : View.VISIBLE); }
        if (nowGoOn != null) nowGoOn.setVisibility(hot ? View.VISIBLE : View.GONE);
    }

    private static void stopAsk(Activity a, BuildSteps.Now n) {
        PUi.confirmDanger(a, "停止构建？", "将停止构建 " + gameName(n.titleId, n.name) + "。已完成的部分会保留，下次构建将从此处继续。", "停止", () -> {
            Haptics.play(a.getWindow().getDecorView(), Haptics.Word.CLICK);
            if (n.mods) ModBuildPipeline.cancel(a); else BuildPipeline.cancel(a);
        });
    }

    /** The queue is paused: who goes on first, Resume and Stop all */
    private static void paused(Activity a, LinearLayout c, BuildQueue.Item first) {
        LinearLayout card = card(a);
        card.addView(PUi.text(a, "构建队列已暂停", 16, R.color.bn_text, 700));
        String shownName = gameName(first.titleId(), first.name());
        PUi.add(card, PUi.small(a, "点击“继续”将从 " + shownName + " 中断的位置恢复构建。"), 4);
        LinearLayout b = PUi.row(a);
        Button go = PUi.button(a, "继续", PUi.Kind.TONAL, v -> { Haptics.play(v, Haptics.Word.HEAVY); BuildPipeline.release(a); });
        b.addView(go, PUi.wrap());
        Button stop = PUi.button(a, "全部停止", PUi.Kind.SOFT, v -> stopAllAsk(a));
        LinearLayout.LayoutParams sl = PUi.wrap();
        sl.setMarginStart(PUi.dp(a, 10));
        b.addView(stop, sl);
        PUi.add(card, b, 12);
        keyed.add(go);
        keyed.add(stop);
        rowOf.put("now", go);
        PUi.add(c, card, 14);
        explain(card, () -> show(a, start("paused", "pause", "构建队列已暂停", "在点击“继续”前不会开始新构建。恢复后将优先从 " + shownName + " 中断的位置继续。", null),
                keys(new String[] {"A", "继续"}, new String[] {"B", "主页"})));
    }

    /** The queue waits before its next game: why, in words, and that it goes on by itself (Go on anyway for heat) */
    private static void waits(Activity a, LinearLayout c, BuildQueue.Item next) {
        String w = BuildPipeline.waitReason();
        LinearLayout card = card(a);
        card.addView(PUi.text(a, BuildQueue.WAIT_HEAT.equals(w) ? "等待中：设备温度较高" : BuildQueue.WAIT_BATTERY.equals(w) ? "等待中：电量较低"
                : BuildQueue.WAIT_GAME.equals(w) ? "等待中：游戏正在运行" : BuildQueue.WAIT_CHARGER.equals(w) ? "等待连接充电器"
                : BuildQueue.WAIT_NIGHT.equals(w) ? "等待进入夜间时段" : "等待中", 16, R.color.bn_text, 700));
        PUi.add(card, PUi.small(a, BuildQueue.waitText(w)), 4);
        PUi.add(card, PUi.small(a, "下一个将构建：" + gameName(next.titleId(), next.name()) + "。"), 4);
        View first;
        if (BuildQueue.WAIT_HEAT.equals(w)) {
            Button go = PUi.button(a, "仍要继续", PUi.Kind.TONAL, v -> { Haptics.play(v, Haptics.Word.HEAVY); BuildPipeline.goOnAnyway(a); });
            PUi.add(card, go, 12, PUi.wrap());
            keyed.add(go);
            first = go;
        } else if (BuildQueue.WAIT_CHARGER.equals(w) || BuildQueue.WAIT_NIGHT.equals(w)) {   // the player's own wait: where to turn it off
            Button set = PUi.button(a, "设置", PUi.Kind.TONAL, Haptics.on(Haptics.Word.CLICK, v -> dev.nxnative.android.GamePagePort.showSettings(a, "构建")));
            PUi.add(card, set, 12, PUi.wrap());
            keyed.add(set);
            first = set;
        } else {
            card.setFocusable(true);
            keyed.add(card);
            first = card;
        }
        rowOf.put("now", first);
        PUi.add(c, card, 14);
        explain(card, () -> show(a, start("wait", "hourglass", "等待中", BuildQueue.waitText(w), null), keys(new String[] {"B", "主页"})));
    }

    /** The games that wait, in their order: each with its place and time; A or a tap: Build next, Move up, Move down, Remove from queue, Game page */
    private static void upNext(Activity a, LinearLayout c, BuildSteps.Now n, BuildQueue q, List<BuildQueue.Item> waiting) {
        LinearLayout card = card(a);
        LinearLayout head = PUi.row(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(PUi.text(a, "即将构建", 16, R.color.bn_text, 700), PUi.weight());
        long wait = BuildQueue.startsIn(BuildPipeline.waitReason(), java.util.Calendar.getInstance());   // a queue that waits for the night starts then, not now
        long total = (n == null || n.left < 0 ? 0 : n.left) + Math.max(0, wait);
        List<Long> each = new ArrayList<>();
        for (BuildQueue.Item i : waiting) { long t = estimate(a, i).total; each.add(t); total += t; }
        if (wait >= 0) head.addView(PUi.small(a, "预计全部完成时间约 " + android.text.format.DateFormat.getTimeFormat(a).format(new java.util.Date(System.currentTimeMillis() + total))), PUi.wrap());
        card.addView(head);
        for (int k = 0; k < waiting.size(); k++) {
            BuildQueue.Item i = waiting.get(k);
            String shownName = gameName(i.titleId(), i.name());
            LinearLayout r = PUi.row(a);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setMinimumHeight(PUi.dp(a, 56));
            r.setPadding(PUi.dp(a, 6), PUi.dp(a, 6), PUi.dp(a, 6), PUi.dp(a, 6));
            r.setBackground(PUi.ripple(a, PUi.round(Color.TRANSPARENT, PUi.dp(a, 14), 0, 0)));
            r.addView(cover(a, i.titleId(), shownName, 44));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(PUi.dp(a, 12), 0, PUi.dp(a, 8), 0);
            TextView name = PUi.text(a, shownName, 15, R.color.bn_text, 600);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(name);
            String place = q.placeText(i);
            col.addView(PUi.small(a, (place.isEmpty() ? "等待中" : place) + "，" + aboutShort(each.get(k))));
            r.addView(col, PUi.weight());
            moreMark(a, r);
            r.setFocusable(true);
            r.setClickable(true);
            r.setContentDescription(shownName + "，" + (place.isEmpty() ? "等待中" : place) + "。可优先构建、调整顺序或移出队列");
            r.setOnClickListener(Haptics.on(Haptics.Word.CLICK, v -> menu(a, q, i)));
            r.setOnLongClickListener(v -> { menu(a, q, i); return true; });
            yOf.put(r, () -> removeAsk(a, i));
            keyed.add(r);
            rowOf.put(i.titleId().toUpperCase(Locale.ROOT), r);
            PUi.add(card, r, k == 0 ? 8 : 2);
            String before = k == 0 ? (n != null ? gameName(n.titleId, n.name) : null) : gameName(waiting.get(k - 1).titleId(), waiting.get(k - 1).name());
            long t = each.get(k);
            explain(r, () -> show(a, start("queue:" + i.id, "hourglass", shownName, (before == null ? "将作为首个游戏开始构建。" : "将在 " + before + " 之后开始构建。") + "预计耗时"
                    + BuildTime.about(t).replaceFirst("^(?:About|约)\\s*", "约 ") + "。“优先构建”可将其直接排到当前构建的游戏之后。", place.isEmpty() ? null : "已加入队列，" + place),
                    keys(new String[] {"A", "优先构建、调整或移出"}, new String[] {"Y", "移出队列"}, new String[] {"B", "主页"}, new String[] {"L", ""}, new String[] {"R", "切换标签"})));
        }
        LinearLayout foot = PUi.row(a);
        Button all = PUi.button(a, "全部构建…", PUi.Kind.QUIET, Haptics.on(Haptics.Word.TICK, v -> Library.buildAll(a)));
        foot.addView(all, PUi.wrap());
        Button stopAll = PUi.button(a, "全部停止", PUi.Kind.QUIET, v -> stopAllAsk(a));
        LinearLayout.LayoutParams sl = PUi.wrap();
        sl.setMarginStart(PUi.dp(a, 12));
        foot.addView(stopAll, sl);
        keyed.add(all);
        keyed.add(stopAll);
        PUi.add(card, foot, 8);
        PUi.add(c, card, 14);
    }

    /** "about 9 min", "about 1 hour 20 minutes" */
    private static String aboutShort(long ms) {
        long min = Math.max(1, Math.round(ms / 60_000.0));
        return min < 60 ? "约 " + min + " 分钟" : BuildTime.about(ms).replaceFirst("^(?:About|约)\\s*", "约 ");
    }

    /** A waiting game's menu: Build next, Move up, Move down, Remove from queue, its game page (only what it can do now) */
    private static void menu(Activity a, BuildQueue q, BuildQueue.Item i) {
        String shownName = gameName(i.titleId(), i.name());
        List<BuildQueue.Item> w = q.waiting();
        int at = -1;
        for (int k = 0; k < w.size(); k++) if (w.get(k).id == i.id) at = k;
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        if (at > 0) { labels.add("优先构建"); acts.add(() -> BuildPipeline.first(a, i.id)); }
        if (at > 1) { labels.add("上移"); acts.add(() -> BuildPipeline.move(a, i.id, -1)); }   // second in line: Build next is the same move
        if (at >= 0 && at < w.size() - 1) { labels.add("下移"); acts.add(() -> BuildPipeline.move(a, i.id, 1)); }
        labels.add("移出队列");
        acts.add(() -> removeAsk(a, i));
        labels.add("游戏详情");
        acts.add(() -> GameSheet.open(a, i.titleId()));
        focusOn = i.titleId().toUpperCase(Locale.ROOT);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(shownName).setItems(labels.toArray(new String[0]), (x, k) -> {
            Haptics.play(a.getWindow().getDecorView(), Haptics.Word.TICK);
            acts.get(k).run();
        }).setNegativeButton("关闭", null).create();
        Feel.dialog(d);
        d.show();
    }

    private static void removeAsk(Activity a, BuildQueue.Item i) {
        String shownName = gameName(i.titleId(), i.name());
        PUi.confirmDanger(a, "移出队列？", shownName + " 将离开构建队列且暂不构建。其文件不会被修改，随时可再次点击“构建”加入。", "移出", () -> {
            boolean ok = BuildPipeline.remove(a, i.id);
            Haptics.play(a.getWindow().getDecorView(), ok ? Haptics.Word.CLICK : Haptics.Word.REJECT);
            if (!ok) Toast.makeText(a, shownName + " 正在构建中。", Toast.LENGTH_LONG).show();
        });
    }

    private static void stopAllAsk(Activity a) {
        BuildQueue q = BuildPipeline.queue(a);
        BuildQueue.Item r = q.running();
        List<BuildQueue.Item> w = q.waiting();
        String now = r != null ? "正在停止 " + gameName(r.titleId(), r.name()) + " 的构建，同时" : "";
        String rest = w.size() == 1 ? gameName(w.get(0).titleId(), w.get(0).name()) + " 将移出队列。" : "将有 " + w.size() + " 个等待中的游戏移出队列。";
        PUi.confirmDanger(a, "停止整个构建队列？", now + rest + "已完成构建的内容会保留，之后可随时重新加入构建。", "全部停止", () -> {
            Haptics.play(a.getWindow().getDecorView(), Haptics.Word.CLICK);
            BuildPipeline.cancelAll(a);
        });
    }

    /** How long a waiting game's build takes here, by its request */
    private static BuildTime.Estimate estimate(Activity a, BuildQueue.Item i) {
        BuildRequest r = i.request;
        return BuildSteps.estimate(a, i.titleId(), r.needsImport() ? BuildPipeline.importBytes(r) : 0, r.companionPackage != null);
    }

    // ---- History ----

    private static void history(Activity a, LinearLayout c) {
        BuildHistory h = BuildPipeline.history(a);
        List<BuildHistory.Record> list = h == null ? new ArrayList<>() : h.list();
        if (list.isEmpty()) {
            LinearLayout e = card(a);
            e.addView(PUi.text(a, "暂无构建记录", 16, R.color.bn_text, 700));
            PUi.add(e, PUi.small(a, "本设备上已结束的构建将显示于此，包括耗时、中止原因与处理建议。"), 4);
            e.setFocusable(true);
            keyed.add(e);
            PUi.add(c, e, 14);
            return;
        }
        String day = null;
        LinearLayout group = null;
        for (int k = 0; k < list.size(); k++) {
            BuildHistory.Record r = list.get(k);
            String d = dayWords(a, r.ended);
            if (!d.equals(day)) {
                day = d;
                int ready = 0, all = 0;
                for (BuildHistory.Record x : list) if (dayWords(a, x.ended).equals(d)) { all++; if (x.ready() || x.companionOnly()) ready++; }   // a game that plays without its companion is ready
                LinearLayout gh = PUi.row(a);
                gh.setGravity(Gravity.BOTTOM);
                gh.addView(PUi.section(a, d), PUi.weight());
                gh.addView(PUi.small(a, all == 1 ? (ready == 1 ? "已就绪" : "已中止") : ready + " / " + all + " 个已就绪"), PUi.wrap());
                PUi.add(c, gh, k == 0 ? 14 : 18);
                group = PUi.add(c, PUi.listCard(a), 6);
            }
            group.addView(historyRow(a, r));
        }
    }

    /** "Today", "Yesterday", the weekday this week, else the date */
    private static String dayWords(Activity a, long t) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(t);
        int days = (int) Math.round((startOfDay(now) - startOfDay(then)) / 86_400_000.0);
        if (days <= 0) return "今天";
        if (days == 1) return "昨天";
        if (days < 7) return then.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.getDefault());
        return android.text.format.DateFormat.getMediumDateFormat(a).format(new java.util.Date(t));
    }

    private static long startOfDay(Calendar c) {
        Calendar x = (Calendar) c.clone();
        x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0); x.set(Calendar.SECOND, 0); x.set(Calendar.MILLISECOND, 0);
        return x.getTimeInMillis();
    }

    /** One build that ended: the game, ready with its time or stopped with why; a stopped one opens to say what helps */
    private static View historyRow(Activity a, BuildHistory.Record r) {
        String shownName = gameName(r.titleId, r.name());
        String cause = BuildSteps.cause(r.code, GameNames.displayText(r.titleId, r.name(), r.message));
        String key = r.id + ":" + r.ended;
        boolean open = key.equals(expanded);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = PUi.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(PUi.dp(a, 60));
        row.setPadding(PUi.dp(a, 10), PUi.dp(a, 8), PUi.dp(a, 12), PUi.dp(a, 8));
        row.setBackground(PUi.ripple(a, PUi.round(open ? PUi.col(a, R.color.bn_tint) : Color.TRANSPARENT, PUi.dp(a, 14), 0, 0)));
        row.addView(cover(a, r.titleId, shownName, 42));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(PUi.dp(a, 12), 0, PUi.dp(a, 8), 0);
        TextView name = PUi.text(a, r.mods ? shownName + "（含模组）" : shownName, 15, R.color.bn_text, 600);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(name);
        long took = r.ended - r.started;
        String line = r.ready() ? (took > 0 && r.started > 0 ? "已就绪，耗时" + BuildTime.about(took).replaceFirst("^(?:About|约)\\s*", "约 ") : "已就绪")
                : r.companionOnly() ? "已就绪（未安装双屏伴侣）" : BuildSteps.shortCause(r.code);
        LinearLayout status = PUi.row(a);
        status.setGravity(Gravity.CENTER_VERTICAL);
        if (r.ready() || r.companionOnly()) {
            status.addView(readyMark(a, 16), new LinearLayout.LayoutParams(PUi.dp(a, 16), PUi.dp(a, 16)));
            TextView t = PUi.text(a, line, 13, r.ready() ? R.color.bn_leaf : R.color.bn_text_2, 600);
            LinearLayout.LayoutParams tl = PUi.wrap();
            tl.setMarginStart(PUi.dp(a, 6));
            status.addView(t, tl);
        } else status.addView(PUi.text(a, line, 13, r.cancelled() ? R.color.bn_text_2 : R.color.bn_danger, 600));
        col.addView(status);
        row.addView(col, PUi.weight());
        row.addView(PUi.small(a, android.text.format.DateFormat.getTimeFormat(a).format(new java.util.Date(r.ended))), PUi.wrap());
        row.setFocusable(true);
        row.setClickable(true);
        row.setContentDescription(shownName + "，" + line);
        LibraryScanner.Title t = GameSheet.titleOf(r.titleId);
        row.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> {
            if (r.ready()) { GameSheet.open(a, r.titleId); return; }
            expanded = open ? null : key;
            reveal = !open;
            focusOn = key;
            render();
        }));
        keyed.add(row);
        rowOf.put(key, row);
        if (focusOn != null && focusOn.equalsIgnoreCase(r.titleId) && !rowOf.containsKey(r.titleId.toUpperCase(Locale.ROOT))) rowOf.put(r.titleId.toUpperCase(Locale.ROOT), row);
        box.addView(row);
        explain(row, () -> show(a, start("history:" + key, r.ready() ? "check" : "warning", shownName, r.ready() ? line + "。" : cause,
                null), keys(new String[] {"A", r.ready() ? "游戏详情" : open ? "收起" : "查看解决建议"}, new String[] {"B", "主页"}, new String[] {"L", ""}, new String[] {"R", "切换标签"})));
        if (open) {
            LinearLayout more = new LinearLayout(a);
            more.setOrientation(LinearLayout.VERTICAL);
            more.setPadding(PUi.dp(a, 14), PUi.dp(a, 2), PUi.dp(a, 14), PUi.dp(a, 12));
            more.addView(PUi.body(a, cause));
            LinearLayout acts = new LinearLayout(a);
            acts.setOrientation(LinearLayout.VERTICAL);
            stopActions(a, acts, r, t, false);
            PUi.add(more, acts, 10);
            box.addView(more);
            if (reveal) {   // just opened: its why and its buttons into view
                reveal = false;
                more.post(() -> more.requestRectangleOnScreen(new android.graphics.Rect(0, 0, more.getWidth(), more.getHeight()), false));
            }
        }
        return box;
    }

    /**
     * What helps after a build stopped, by why (as the build card's buttons were): Resume after a stop by the player or a build that made no progress; Free up
     * space and Retry after a full storage; Allow build kit downloads (or Try again) and Use a kit file… for a missing build kit;
     * Import again with DLC, Add a DLC folder or the game page, and Try anyway, when its shaders need DLC; the game page
     * for a file that is gone, damaged or of an untested version; Retry otherwise. Then Share build log, and outside the game's page its page and Dismiss.
     * inArea: the game's own Build area (no game page button, no Dismiss)
     */
    static void stopActions(Activity a, LinearLayout into, BuildHistory.Record r, LibraryScanner.Title t, boolean inArea) {
        Library lib = Library.now();
        List<View> main = new ArrayList<>();
        String code = r.code == null ? "" : r.code;
        boolean nup = t != null && t.base != null && t.base.isNup();
        if (t != null && lib != null && !r.mods) switch (code) {
            case BuildListener.CANCELLED:
            case BuildListener.STALLED:
                main.add(PUi.button(a, "继续", PUi.Kind.TONAL, v -> lib.resumeBuild(t)));
                break;
            case BuildListener.OUT_OF_SPACE:
                main.add(PUi.button(a, "释放空间", PUi.Kind.TONAL, v -> {
                    Haptics.play(v, Haptics.Word.CLICK);
                    try { a.startActivity(new Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)); }
                    catch (RuntimeException e) { Toast.makeText(a, "请打开“设置 › 游戏库 › 存储空间”以清理可用空间。", Toast.LENGTH_LONG).show(); }
                }));
                main.add(PUi.button(a, "重试", PUi.Kind.TONAL, v -> lib.resumeBuild(t)));
                break;
            case BuildListener.ADDON_MISSING:
                if (nup && PeanutsPrefs.addonDirs(a).isEmpty() && !GameSheet.dlcFound(t))
                    main.add(PUi.button(a, "添加 DLC 文件夹", PUi.Kind.TONAL, Haptics.on(Haptics.Word.TICK, v -> LibraryFolders.pick(a, dev.peanuts.folders.FolderKinds.ADDONS, false))));
                else if (nup && GameSheet.dlcFound(t))
                    main.add(PUi.button(a, "连同 DLC 重新导入", PUi.Kind.TONAL, Haptics.on(Haptics.Word.TICK, v -> GameSheet.importAgain(a, lib, t, CompanionPort.forTitle(Library.catalogNow(), t.titleId), null))));
                else if (!inArea) main.add(PUi.button(a, "打开游戏详情页", PUi.Kind.TONAL, Haptics.on(Haptics.Word.CLICK, v -> GameSheet.open(a, t.titleId))));
                main.add(PUi.button(a, "仍要尝试", PUi.Kind.SOFT, v -> PUi.confirmDanger(a, "仍要尝试？", "将在不含 DLC 着色器的情况下构建 " + t.name + "。"
                        + "游戏本体可正常运行，但 DLC 新增内容渲染时可能缺少预编译着色器。后续仍可通过“连同 DLC 重新导入”补全。"
                        + "不会修改你的游戏文件或存档。", "仍要尝试", () -> lib.tryAnyway(t))));
                break;
            case BuildListener.NO_KIT:   // the build card's buttons: the stop's notification opens this page
                for (View k : Library.kitButtons(a, () -> lib.resumeBuild(t), t.titleId)) main.add(k);
                break;
            case BuildListener.FILE_MISSING:
            case BuildListener.FILE_DAMAGED:
            case BuildListener.WRONG_VERSION:
            case BuildListener.INVALID_DUMP:
                if (!inArea) main.add(PUi.button(a, "打开游戏详情页", PUi.Kind.TONAL, Haptics.on(Haptics.Word.CLICK, v -> GameSheet.open(a, t.titleId))));
                break;
            default:
                main.add(PUi.button(a, "重试", PUi.Kind.TONAL, Haptics.on(Haptics.Word.CLICK, v -> lib.resumeBuild(t))));
        }
        if (!main.isEmpty()) {
            LinearLayout row = PUi.row(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            for (int k = 0; k < main.size(); k++) {
                LinearLayout.LayoutParams lp = PUi.wrap();
                if (k > 0) lp.setMarginStart(PUi.dp(a, 10));
                row.addView(main.get(k), lp);
                if (!inArea) keyed.add(main.get(k));
            }
            into.addView(row);
        }
        LinearLayout quiet = PUi.row(a);
        quiet.setGravity(Gravity.CENTER_VERTICAL);
        List<View> q = new ArrayList<>();
        q.add(PUi.button(a, "分享构建日志", PUi.Kind.QUIET, Haptics.on(Haptics.Word.TICK, v -> BuildLogUi.shareLog(a, r.titleId, r.name(), null, null))));
        boolean pageThere = false;   // a main button opens the game page already
        for (View m : main) if (m instanceof TextView && "打开游戏详情页".contentEquals(((TextView) m).getText())) pageThere = true;
        if (!inArea && t != null && !pageThere) q.add(PUi.button(a, "游戏详情", PUi.Kind.QUIET, Haptics.on(Haptics.Word.CLICK, v -> GameSheet.open(a, r.titleId))));
        if (!inArea) q.add(PUi.button(a, "忽略", PUi.Kind.QUIET, Haptics.on(Haptics.Word.TICK, v -> { expanded = null; BuildPipeline.dismiss(a, r); })));
        for (int k = 0; k < q.size(); k++) {
            LinearLayout.LayoutParams lp = PUi.wrap();
            if (k > 0) lp.setMarginStart(PUi.dp(a, 12));
            quiet.addView(q.get(k), lp);
            if (!inArea) keyed.add(q.get(k));
        }
        PUi.add(into, quiet, main.isEmpty() ? 0 : 6);
    }

    // ---- Pieces ----

    private static LinearLayout card(Activity a) {
        LinearLayout c = PUi.card(a);
        int p = PUi.dp(a, 16);
        c.setPadding(p, p, p, p);
        return c;
    }

    /** A game's cover at this size: the library's icon once it has it, its letter before */
    private static View cover(Activity a, String titleId, String name, int dp) {
        TextView tile = PUi.tile(a, name, dp);
        Bitmap b = Library.iconNow(titleId);
        if (b != null) PUi.tileIcon(tile, b);
        tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return tile;
    }

    /** The ⋯ at the end of a waiting game's row (its menu: the row's own tap) */
    private static void moreMark(Activity a, LinearLayout row) {
        android.widget.ImageView m = new android.widget.ImageView(a);
        m.setImageDrawable(PUi.icon(a, R.drawable.ic_more, R.color.bn_text_2));
        m.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(m, new LinearLayout.LayoutParams(PUi.dp(a, 22), PUi.dp(a, 22)));
    }

    // ---- The second screen ----

    private static void explain(View v, Runnable r) {
        explains.put(v, r);
        View.OnFocusChangeListener was = v.getOnFocusChangeListener();
        v.setOnFocusChangeListener((x, f) -> { if (was != null) was.onFocusChange(x, f); if (f) r.run(); });
        v.setOnTouchListener((x, ev) -> { if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP) r.run(); return false; });
    }

    /** The page itself: what builds, what waits, what History holds */
    private static void explainPage() {
        Activity a = owner;
        if (a == null) return;
        BuildSteps.Now n = BuildSteps.now(a);
        int waiting = BuildPipeline.queue(a).waiting().size();
        String text = n != null ? "正在构建 " + gameName(n.titleId, n.name) + (waiting == 0 ? "。" : "，另有 " + waiting + " 个游戏等待中。")
                : waiting > 0 ? waiting + " 个游戏等待构建。" : "当前没有正在构建的任务。“历史记录”中显示已结束的构建。";
        show(a, start("page", "build", "构建中心", text, null), keys(new String[] {"B", "主页"}, new String[] {"L", ""}, new String[] {"R", "切换标签"}));
    }

    private static void explainRunning(Activity a) {
        BuildSteps.Now n = BuildSteps.now(a);
        if (n == null) { explainPage(); return; }
        String step = n.stage >= 0 ? BuildSteps.NAMES[n.stage] : "准备开始";
        String left = BuildTime.leftWords(n.left);
        String shownName = gameName(n.titleId, n.name);
        String detail = GameNames.displayText(n.titleId, n.name, n.detail);
        BottomScreen.Explain e = start("running", "build", n.mods ? shownName + "（含模组）" : shownName, n.mods ? detail
                : step + (n.stagePercent >= 0 ? "，当前步骤已完成 " + n.stagePercent + " %。" : "。") + (left.isEmpty() ? "" : left + "。")
                + "每个游戏开始前，若设备过热、电量低或游戏正在运行，队列会自动等待；熄屏后仍将继续构建。", n.percent + " %");
        show(a, e, keys(new String[] {"A", "游戏详情"}, new String[] {"Y", "停止"}, new String[] {"B", "主页"}, new String[] {"L", ""}, new String[] {"R", "切换标签"}));
    }

    private static BottomScreen.Explain start(Object key, String icon, String title, String text, CharSequence value) {
        BottomScreen.Explain e = new BottomScreen.Explain();
        e.key = "builds:" + key;
        e.icon = icon;
        e.title = title;
        e.place = NOW.equals(tab) ? "构建中心 › 当前队列" : "构建中心 › 历史记录";
        e.text = text == null ? "" : text;
        e.value = value;
        return e;
    }

    private static List<String[]> keys(String[]... k) {
        List<String[]> out = new ArrayList<>();
        for (String[] x : k) if (x != null) out.add(x);
        return out;
    }

    private static void show(Activity a, BottomScreen.Explain e, List<String[]> keys) {
        e.keys = keys;
        BottomScreen.explain(a, e);
    }
}
