package dev.peanuts.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import dev.nxnative.android.BananaBackgroundView;
import dev.nxnative.android.BuildConfig;
import dev.nxnative.android.R;
import dev.peanuts.update.Offer;
import dev.peanuts.update.Problem;
import dev.peanuts.update.Updates;

/**
 * The app's update (Updates' state) as a page: the version, what it downloads and where it stands at the left, its notes at the right; on a phone held upright
 * one under the other, the buttons always in reach at the bottom. Every state and every failure has its words and its buttons here, and the second screen says
 * what the main one does. Settings › App › Changelog shows the running version's notes alone, in one column. The notes are read off the UI
 * thread, so the buttons are there at once, and a page that cannot show them still updates.
 */
public final class UpdatePage extends Activity {
    private static final String TAG = "nxupdate", NOTES = "notes";
    private static Updates.Source source;

    // ---- Ways in (the hooks in upstream's Updater)

    /** Home's start: the check, once a process; the page opens for a release it was not shown for yet */
    public static boolean onStart(Activity a, Updates.Source src, boolean available) {
        source = src;
        Updates.onStart(a, src, available && dev.peanuts.PeanutsPrefs.setupDone(a), () -> { Updates.shown(a); open(a); });   // marked before it opens, so a page that fails comes once, not at every start; not over the first-run setup
        if (Updates.justUpdated(a)) a.getWindow().getDecorView().post(() -> Popups.success(a, a.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME + " 已安装，更新日志可在“设置 › 应用”中查看。", "updated"));
        return true;
    }

    /** Settings › App › Check for updates, About */
    public static boolean checkNow(Activity a, Updates.Source src) {
        source = src;
        if (Updates.phase() == Updates.Phase.NONE || Updates.phase() == Updates.Phase.FOUND || Updates.phase() == Updates.Phase.FAILED && Updates.failedIn() == Updates.Phase.CHECKING) Updates.check(a, src);
        open(a);
        return true;
    }

    static void open(Activity a) { a.startActivity(new Intent(a, UpdatePage.class)); }

    /** Settings › App › Beta updates changed (Updates.betaChanged); before Home's start there is nothing to change */
    static void betaChanged(Activity a, boolean on) { if (source != null) Updates.betaChanged(a, source, on); }

    /** Settings › App › Changelog */
    static void openNotes(Activity a) { a.startActivity(new Intent(a, UpdatePage.class).putExtra(NOTES, true)); }

    // ---- The page

    private boolean notesOnly, wide, followed;
    private FrameLayout frame;
    private LinearLayout state, notes;
    private ScrollView notesScroll;
    private ProgressBar bar;
    private TextView percent, amount, left;
    private String shown;          // the state the box shows (sig): a change draws it again, the numbers change in place
    private String notesOf;        // the release the notes are of
    private Runnable primary;      // what the main button does, for the second screen's words
    private String primaryWord = "";

    private final Runnable changed = this::update;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        notesOnly = getIntent().getBooleanExtra(NOTES, false);
        if (source == null) { finish(); return; }   // Android made the app again on this page: Home asks the sources first
        getWindow().setDecorFitsSystemWindows(false);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(PUi.col(this, R.color.bn_bg));
        setContentView(frame);
        try { build(); }
        catch (RuntimeException | LinkageError e) {   // the page comes at a start: nothing in it may close the app
            Log.e(TAG, "the update page did not open", e);
            android.widget.Toast.makeText(this, "无法打开更新页面，请前往项目发布页获取最新版本。", android.widget.Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        try {   // a controller: Settings' focus frame (PadFocus, package-private)
            java.lang.reflect.Method m = Class.forName("dev.nxnative.android.PadFocus").getDeclaredMethod("watch", android.view.Window.class);
            m.setAccessible(true);
            m.invoke(null, getWindow());
        } catch (ReflectiveOperationException | RuntimeException e) { Log.w(TAG, "focus frame: " + e); }
    }

    @Override protected void onStart() {
        super.onStart();
        if (notesOnly || isFinishing()) return;
        Updates.listen(changed);
        Updates.onPage(true);
        Updates.shown(this);
        update();
    }

    @Override protected void onStop() {
        Updates.unlisten(changed);
        if (!notesOnly) Updates.onPage(false);
        BottomScreen.pageExplain(null);
        super.onStop();
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BUTTON_B) { finish(); return true; }
        return super.onKeyUp(code, e);
    }

    private float stick;
    private final Runnable scrolling = new Runnable() {
        @Override public void run() {
            if (stick == 0 || notesScroll == null) return;
            notesScroll.scrollBy(0, Math.round(stick * PUi.dp(UpdatePage.this, 14)));
            notesScroll.postOnAnimation(this);
        }
    };

    /** The right stick scrolls the notes, wherever the focus is */
    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        if (e.isFromSource(InputDevice.SOURCE_JOYSTICK) && e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float y = e.getAxisValue(MotionEvent.AXIS_RZ);
            boolean was = stick != 0;
            stick = Math.abs(y) < 0.2f ? 0 : y;
            if (stick != 0 && !was && notesScroll != null) notesScroll.postOnAnimation(scrolling);
            if (stick != 0) return true;
        }
        return super.onGenericMotionEvent(e);
    }

    private void build() {
        wide = !notesOnly && getResources().getConfiguration().screenWidthDp >= 600;   // the changelog is one column as wide as the window allows
        frame.removeAllViews();
        frame.addView(new BananaBackgroundView(this), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shown = null;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        View back = PUi.back(this, v -> finish());
        if (notesOnly) back.setFocusedByDefault(true);   // else a controller starts on the first text and the page has scrolled to it
        LinearLayout header = PUi.header(this, back, notesOnly ? "更新日志" : "应用更新", notesOnly ? getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME : null, null);
        TextView whats = PUi.section(this, "更新内容");
        notes = PUi.card(this);
        int p = PUi.dp(this, 10);
        notes.setPadding(p, p, p, p);
        state = new LinearLayout(this);
        state.setOrientation(LinearLayout.VERTICAL);
        notesScroll = new ScrollView(this);
        notesScroll.setClipToPadding(false);
        notesScroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        notesScroll.setFocusable(false);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        notesScroll.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (wide) {
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.addView(header);
            ScrollView s = new ScrollView(this);   // a short window (a phone on its side): every button stays reachable
            s.setFillViewport(true);
            s.setFocusable(false);
            LinearLayout card = PUi.card(this);
            card.addView(state, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            s.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
            sp.topMargin = PUi.dp(this, 8);
            side.addView(s, sp);
            root.addView(side, new LinearLayout.LayoutParams(PUi.dp(this, 260), ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            rp.leftMargin = PUi.dp(this, 20);
            root.addView(notesScroll, rp);
            headBeta = beta();   // over the notes: the buttons at the left stay in reach
            PUi.add(column, headBeta, 0);
            PUi.add(column, whats, PUi.SECTION_GAP);
            PUi.add(column, notes, 8);
        } else {
            PUi.add(column, header, 0);
            if (!notesOnly) {
                PUi.add(column, head(), 8);
                PUi.add(column, whats, PUi.SECTION_GAP);
            }
            PUi.add(column, notes, 8);
            root.addView(notesScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            if (!notesOnly) {
                View line = new View(this);
                line.setBackgroundColor(PUi.col(this, R.color.bn_card_stroke));
                root.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(this, 1)));
                state.setBackgroundColor(PUi.col(this, R.color.bn_bg));
                root.addView(state, PUi.fill());
            }
        }
        frame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int g = PUi.dp(this, 20);
            if (wide) {
                root.setPadding(i.left + g, i.top + PUi.dp(this, 8), i.right + g, 0);
                notesScroll.setPadding(0, 0, 0, i.bottom + PUi.dp(this, 20));
                ((View) state.getParent()).setPadding(g, g, g, g);
            } else {
                int room = getResources().getDisplayMetrics().widthPixels - i.left - i.right, side = Math.max(g, (room - PUi.dp(this, SettingsPage.PAGE_DP)) / 2);
                root.setPadding(0, i.top, 0, 0);   // the notes end under the clock, they do not run behind it
                notesScroll.setPadding(i.left + side, PUi.dp(this, 8), i.right + side, PUi.dp(this, 20) + (notesOnly ? i.bottom : 0));
                state.setPadding(i.left + g, PUi.dp(this, 12), i.right + g, i.bottom + PUi.dp(this, 12));
            }
            return in;
        });
        root.requestApplyInsets();
        if (notesOnly) changelog(); else { notesOf = null; update(); }
    }

    /** A phone held upright: the version and its facts over the notes (the state with its buttons is the bar below) */
    private TextView headTitle, headLine;
    private View headBeta;

    private View head() {
        LinearLayout card = PUi.card(this);
        headTitle = PUi.heading(this, "");
        headLine = PUi.body(this, "");
        card.addView(headTitle);
        PUi.add(card, headLine, 4);
        headBeta = beta();
        PUi.add(card, headBeta, 12);
        return card;
    }

    /** The version on offer is a beta: what that means, and why it is here */
    private View beta() {
        LinearLayout c = PUi.inner(this, R.color.bn_warn_tint);
        c.setPadding(PUi.dp(this, 14), PUi.dp(this, 12), PUi.dp(this, 14), PUi.dp(this, 12));
        c.addView(PUi.text(this, "测试版", 15, R.color.bn_text, 700));
        PUi.add(c, PUi.small(this, "预发布版本：通常会在稳定约一天后转为正式版，在此之前仍可能存在问题。仅因你在“设置 › 应用”中开启了“测试版更新”才会推送此版本。"), 4);
        c.setFocusable(false);
        return c;
    }

    private static String version(Offer o) { return o.version + (o.beta ? "（测试版）" : ""); }

    private static String have() { return "当前版本为 " + BuildConfig.VERSION_NAME + (Updates.runningBeta() ? "（测试版）。" : "。"); }

    /** Nothing newer: the version that runs, and with a beta, where its next update comes from */
    private String newest() {
        if (!Updates.runningBeta()) return have();
        return have() + (dev.peanuts.PeanutsPrefs.betaUpdates(this) ? "" : " “测试版更新”已关闭，因此下次更新将推送正式版。");
    }

    private void update() {
        if (notesOnly || isFinishing()) return;
        Offer o = Updates.offer();
        Problem p = Updates.problem();
        String sig = Updates.phase() + "|" + (o == null ? "" : o.tag) + "|" + (p == null ? "" : p.text) + "|" + Updates.asks();
        if (!sig.equals(shown)) { shown = sig; state(o, p); }
        numbers();
        if (headTitle != null && !wide) {
            headTitle.setText(o == null ? getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME : "版本 " + version(o));
            headLine.setText(o == null ? "" : facts(o));
            headLine.setVisibility(o == null ? View.GONE : View.VISIBLE);
        }
        if (headBeta != null) headBeta.setVisibility(o != null && o.beta ? View.VISIBLE : View.GONE);
        if (o != null && !o.tag.equals(notesOf)) { notesOf = o.tag; notes(o.notes, o.tag); }
        else if (o == null && notesOf == null && Updates.phase() != Updates.Phase.CHECKING) { notesOf = ""; changelog(); }
    }

    private String facts(Offer o) { return have() + " 大小 " + Problem.mb(o.apk.size) + "，来自 " + o.sourceName + "。游戏、构建包、存档、模组与设置均会保留。"; }

    // ---- The state: its words and its buttons

    private void state(Offer o, Problem p) {
        View had = getCurrentFocus();
        boolean refocus = had != null && isIn(had, state);
        state.removeAllViews();
        bar = null;
        percent = amount = left = null;
        primary = null;
        primaryWord = "";
        switch (Updates.phase()) {
            case CHECKING:
                words("正在检查更新", null);
                ProgressBar wait = Strip.card(this);
                wait.setIndeterminate(true);
                PUi.add(state, wait, 14);
                break;
            case NONE:
                words("当前已是最新版本", newest());
                buttons(main("再次检查", () -> { if (source != null) Updates.check(this, source); }));
                break;
            case FOUND:
                if (wide) words("版本 " + version(o), facts(o));   // else the card over the notes says it
                buttons(main("立即更新", () -> Updates.download(this, false)), other("稍后", this::finish), other("跳过 " + o.version, () -> { Updates.skip(this); finish(); }));
                break;
            case RUNNING:
                words("正在下载 " + o.version, null);
                progress();
                PUi.add(state, PUi.small(this, "你可以离开此页面，应用运行期间下载会在后台继续。"), 10);
                buttons(other("暂停", Updates::pause));
                primaryWord = "暂停";
                break;
            case PAUSED:
                words("下载已暂停", "已下载的部分会保留，关闭应用也不会丢失。");
                progress();
                buttons(main("继续下载", () -> Updates.download(this, false)), other("删除下载", () -> Updates.discard(this)));
                break;
            case READY:
                words("已下载并校验完成", "Android 会弹出一次安装确认。确认后应用会关闭，下次启动即升级为 " + o.version + "。");
                buttons(main("安装", () -> Updates.install(this)), other("稍后", this::finish));
                break;
            case INSTALLING:
                words(Updates.asks() ? "等待系统安装确认" : "正在移交系统安装", Updates.asks() ? "请在系统弹窗中确认安装。未经你确认不会安装任何内容。" : "正在再次校验下载文件。");
                if (Updates.asks()) buttons(main("重新弹出确认", () -> Updates.install(this)));
                else { ProgressBar w = Strip.card(this); w.setIndeterminate(true); PUi.add(state, w, 14); }
                break;
            default:
                failed(o, p);
                break;
        }
        if (refocus || !followed) state.post(() -> { View f = SettingsPage.firstClickable(state); if (f != null && !f.isInTouchMode()) f.requestFocus(); });
        followed = true;
        explain(o, p);
    }

    private String named(String text) {
        return text == null ? null : text.replace("Peanuts Native", getString(R.string.app_name));
    }

    private void failed(Offer o, Problem p) {
        words(named(p.why.title), named(p.text));
        boolean check = Updates.failedIn() == Updates.Phase.CHECKING, install = Updates.failedIn() == Updates.Phase.INSTALLING;
        if (!check && !install && Updates.done() > 0 && Updates.done() < Updates.total()) progress();
        Runnable again = check ? () -> { if (source != null) Updates.check(this, source); } : install ? () -> Updates.install(this) : () -> Updates.download(this, false);
        String word = check ? "再次检查" : install ? "安装" : Updates.done() > 0 ? "继续下载" : "重试";
        View page = o != null && o.page != null ? other("打开发布页", () -> Updates.openPage(this)) : null;
        switch (p.why.next) {
            case ANYWAY: buttons(main("立即下载", () -> Updates.download(this, true)), other("暂不下载", this::finish)); break;
            case STORAGE: buttons(main("打开存储设置", () -> Updates.openStorage(this)), other(word, again)); break;
            case AGAIN: buttons(main("重新下载", () -> Updates.download(this, false)), page); break;
            case PAGE: buttons(page != null ? main("打开发布页", () -> Updates.openPage(this)) : main(word, again), p.why == Problem.Why.BLOCKED ? other("安装", again) : null); break;
            default:
                if (p.why == Problem.Why.NOT_ALLOWED) buttons(main("打开系统设置", () -> Updates.openPermission(this)));
                else if (p.why == Problem.Why.BUILD_RUNS) buttons(main("安装", again), other("打开构建页面", this::builds));
                else buttons(main(word, again), p.why == Problem.Why.ABORTED || p.why == Problem.Why.GAME_RUNS ? null : page);
                break;
        }
    }

    /** The Builds page, as a build's notification opens it */
    private void builds() {
        Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (i != null) startActivity(i.putExtra(dev.peanuts.build.BuildPipeline.OPEN_BUILDS, "now"));
        finish();
    }

    private void words(String title, String text) {
        if (followed) state.announceForAccessibility(text == null ? title : title + ". " + text);
        TextView t = PUi.heading(this, title);
        t.setAccessibilityHeading(true);
        PUi.add(state, t, 0);
        if (text != null && !text.isEmpty()) PUi.add(state, PUi.body(this, text), 4);
    }

    private void progress() {
        if (wide) { percent = PUi.text(this, "", 34, R.color.bn_text, 700); PUi.add(state, percent, 8); }
        bar = Strip.card(this);
        bar.setMax(1000);
        PUi.add(state, bar, 8);
        amount = PUi.small(this, "");
        PUi.add(state, amount, 6);
        left = PUi.small(this, "");
        PUi.add(state, left, 0);
        for (View v : new View[] {percent, bar, amount, left}) if (v != null) v.setImportantForAccessibility(v == amount ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** The download's numbers, in place */
    private void numbers() {
        if (bar == null) return;
        long all = Math.max(1, Updates.total()), n = Math.min(Updates.done(), all);
        bar.setProgress((int) (n * 1000 / all));
        if (percent != null) percent.setText(n * 100 / all + "%");
        amount.setText((wide ? "" : n * 100 / all + "%，") + Math.round(n / 1048576.0) + " / " + Problem.mb(all));
        long s = Updates.left();
        left.setText(s < 0 ? "" : s < 50 ? "剩余不到 1 分钟" : s < 90 ? "剩余约 1 分钟" : "剩余约 " + (s + 30) / 60 + " 分钟");
        left.setVisibility(s < 0 ? View.GONE : View.VISIBLE);
        explain(Updates.offer(), Updates.problem());
    }

    private Button main(String label, Runnable r) {
        primary = r;
        primaryWord = label;
        return PUi.button(this, label, PUi.Kind.PRIMARY, Haptics.on(Haptics.Word.CLICK, v -> r.run()));
    }

    private Button other(String label, Runnable r) { return PUi.button(this, label, PUi.Kind.TONAL, Haptics.on(Haptics.Word.CLICK, v -> r.run())); }

    /** The main button first; under each other, on a phone held upright at most two side by side */
    private void buttons(View... bs) {
        if (wide) { for (View b : bs) if (b != null) PUi.add(state, b, b == bs[0] ? 16 : 8); return; }
        LinearLayout row = PUi.row(this);
        int n = 0;
        for (View b : bs) {
            if (b == null) continue;
            if (n == 2) { PUi.add(state, row, 12); row = PUi.row(this); n = 0; }
            LinearLayout.LayoutParams lp = PUi.weight();
            if (n > 0) lp.leftMargin = PUi.dp(this, 10);
            row.addView(b, lp);
            n++;
        }
        PUi.add(state, row, 12);
    }

    private static boolean isIn(View v, View group) {
        for (Object o = v; o instanceof View; o = ((View) o).getParent()) if (o == group) return true;
        return false;
    }

    // ---- The second screen: what the main button does, and where the download is

    private void explain(Offer o, Problem p) {
        if (notesOnly) return;
        BottomScreen.Explain e = new BottomScreen.Explain();
        e.key = "update:" + Updates.phase();
        e.icon = "update";
        e.place = "应用更新";
        switch (Updates.phase()) {
            case FOUND:
                e.title = "下载并安装 " + version(o);
                e.text = (o.beta ? "测试版本：通常会在约一天后转为正式版。" : "") + "将下载 " + Problem.mb(o.apk.size) + " 并校验文件，随后 Android 会弹出一次确认安装提示，未经确认不会安装。";
                break;
            case RUNNING:
                e.title = "正在下载 " + o.version;
                e.value = Updates.done() * 100 / Math.max(1, Updates.total()) + " %";
                e.text = "如果应用关闭或网络中断，下次可从此处继续下载。提交给系统安装前会校验文件完整性。";
                break;
            case READY: e.title = "安装 " + o.version; e.text = "游戏、构建包、存档、模组与设置均会保留。应用将关闭，下次启动即运行新版本。"; break;
            case FAILED: e.title = named(p.why.title); e.text = named(p.text); break;
            case PAUSED: e.title = "已暂停"; e.text = "已下载的部分会保留，关闭应用也不会丢失。"; break;
            case INSTALLING: e.title = "系统安装确认"; e.text = "请在系统弹窗中确认安装。未经你确认不会安装任何内容。"; break;
            case CHECKING: e.title = "正在检查更新"; e.text = "应用正在从 GitHub 获取最新版本信息。"; break;
            default: e.title = "当前已是最新版本"; e.text = newest(); break;
        }
        List<String[]> keys = new ArrayList<>();
        if (!primaryWord.isEmpty()) keys.add(new String[] {"A", primaryWord});
        keys.add(new String[] {"B", "返回"});
        e.keys = keys;
        BottomScreen.pageExplain(e);
    }

    // ---- The notes

    /** The running version's, from this device or, the first time, from the releases */
    private void changelog() {
        notes.removeAllViews();
        ProgressBar wait = Strip.card(this);
        wait.setIndeterminate(true);
        notes.addView(wait, PUi.fill());
        Updates.changelog(this, source, (md, bad) -> {
            if (isDestroyed()) return;
            if (bad == null) { notes(md, BuildConfig.VERSION_NAME); return; }
            notes.removeAllViews();
            PUi.add(notes, PUi.heading(this, named(bad.why.title)), 0);
            PUi.add(notes, PUi.body(this, bad.why == Problem.Why.CHECK_OFFLINE ? "更新日志将从 GitHub 获取并在本地缓存。请联网后重试。" : named(bad.text)), 4);
            PUi.add(notes, main("重试", this::changelog), 14, PUi.wrap());
        });
    }

    private void notes(String md, String of) {
        notes.removeAllViews();
        if (md == null || md.trim().isEmpty()) {
            notes.addView(PUi.small(this, notesOnly || of.isEmpty() || Updates.offer() == null ? "此版本的更新日志请前往发布页查看。" : "此版本暂无更新说明。"));
            return;
        }
        ProgressBar wait = Strip.card(this);
        wait.setIndeterminate(true);
        notes.addView(wait, PUi.fill());
        LinearLayout into = notes;
        new Thread(() -> {
            List<GitHubText.Block> bs = GitHubText.parseRelease(md);
            into.post(() -> {
                if (isDestroyed() || into != notes) return;
                into.removeAllViews();
                try { ReleaseView.fill(this, into, bs, source); }
                catch (RuntimeException e) {   // the notes are extra: whatever is in them, the page and its buttons stay
                    Log.e(TAG, "the notes did not show", e);
                    into.removeAllViews();
                    into.addView(PUi.small(this, "无法显示更新日志，请前往发布页查看。"));
                }
            });
        }, "release-notes").start();
    }

    /** Test builds: the page with a sample body and no download (adb --ez release_page_sample true) */
    public static boolean sample(Activity a, Offer o, Updates.Source src) {
        if (BuildConfig.NX_RELEASE) return true;
        source = src;
        Updates.sample(o);
        open(a);
        return true;
    }
}
