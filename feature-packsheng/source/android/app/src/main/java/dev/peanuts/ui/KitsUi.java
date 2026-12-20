package dev.peanuts.ui;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Collection;

import dev.peanuts.PeanutsPrefs;
import dev.peanuts.build.BuildLogBundle;
import dev.peanuts.build.KitNotes;
import dev.peanuts.build.Kits;
import dev.peanuts.build.KitsAhead;
import dev.peanuts.build.ModKits;

/**
 * 设置 › 应用 › 更新 › 构建套件 / 模组套件（KitsUi）。
 */
final class KitsUi {
    private KitsUi() {}

    private static final String[] MODES = {"mine", "all", "build"};
    private static final String[] LABELS = {"仅限我的游戏", "全部游戏", "仅在构建时下载"};

    static View row(Activity a) {
        PUi.Setting r = new PUi.Setting(a, "", "构建套件", null).chevron(a);
        r.value(line(a));
        r.view.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> sheet(a, () -> r.value(line(a)))));
        return r.view;
    }

    private static String line(Activity a) {
        if (!Kits.allowed(a)) return "已关闭，不会下载任何套件";
        String m = PeanutsPrefs.kitsAhead(a);
        if (m.equals("build")) return "在构建游戏时下载所需套件";
        return LABELS[m.equals("all") ? 1 : 0] + (PeanutsPrefs.kitsMobile(a) ? "（Wi-Fi 或移动网络）" : "（仅限 Wi-Fi）");
    }

    static View sheetRow(Activity a, String titleId, String name, java.io.File pack) {
        if (!Kits.remote()) return null;
        String now = Kits.version(a, titleId);
        if (now.isEmpty()) return null;
        String built = Kits.keptVersion(pack);
        java.util.List<KitNotes.Version> h = Kits.history(a, titleId);
        String date = h.isEmpty() || !h.get(0).version.equals(now) ? null : day(h.get(0).date);
        String value = !built.isEmpty() && KitNotes.compare(built, now) < 0 ? "构建时使用版本 " + built + "，最新版本 " + now + " 已就绪，重新构建即可使用。"
                : Kits.isUnchecked(a, titleId) ? "未校验（你的本地套件文件）" : now + (date == null ? "" : "，" + date) + (h.isEmpty() ? "" : "。查看更新内容");
        PUi.Setting r = new PUi.Setting(a, "", "构建套件", null).value(value);
        if (!h.isEmpty()) { r.chevron(a); r.view.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> history(a, titleId, name, built))); }
        Icons.tile((TextView) r.view.getChildAt(0), "kit");
        return r.view;
    }

    static void history(Activity a, String titleId, String name, String inUse) {
        java.util.List<KitNotes.Version> h = Kits.history(a, titleId);
        String now = Kits.version(a, titleId);
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        PUi.add(wrap, PUi.body(a, name), 0);
        LinearLayout older = new LinearLayout(a);
        older.setOrientation(LinearLayout.VERTICAL);
        int n = 0;
        for (KitNotes.Version v : h) {
            String d = day(v.date);
            View e = version(a, v.version + (v.version.equals(inUse) ? "（当前使用）" : v.version.equals(now) && !inUse.isEmpty() && KitNotes.compare(inUse, now) < 0 ? "（已就绪）" : ""),
                    (d == null ? "" : d + "，") + "始于版本 " + v.app, v.notes, false);
            PUi.add(n++ < SHOWN ? wrap : older, e, 10);
        }
        if (n > SHOWN) {
            android.widget.Button more = PUi.button(a, n == SHOWN + 1 ? "显示更早的 1 个版本" : "显示更早的 " + (n - SHOWN) + " 个版本", PUi.Kind.QUIET, null);
            more.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> {
                more.setVisibility(View.GONE);
                older.setVisibility(View.VISIBLE);
                older.requestFocus();
            }));
            PUi.add(wrap, more, 4, PUi.wrap());
            older.setVisibility(View.GONE);
            older.setFocusable(true);
            wrap.addView(older, PUi.fill());
        }
        if (h.isEmpty()) PUi.add(wrap, PUi.body(a, "该游戏的构建套件暂无历史记录。"), 10);
        PUi.sheet(a, "构建套件更新内容", wrap).setPositiveButton("关闭", null).show();
    }

    private static final int SHOWN = 3;

    static LinearLayout version(Activity a, String title, String below, java.util.List<KitNotes.Note> notes, boolean mod) {
        LinearLayout e = new LinearLayout(a);
        e.setOrientation(LinearLayout.VERTICAL);
        e.setBackground(PUi.round(PUi.col(a, dev.nxnative.android.R.color.bn_tint), PUi.dp(a, 16), 0, 0));
        e.setPadding(PUi.dp(a, 16), PUi.dp(a, 12), PUi.dp(a, 16), PUi.dp(a, 12));
        if (title != null) e.addView(PUi.text(a, title, 15, dev.nxnative.android.R.color.bn_text, 700), PUi.wrap());
        if (below != null) e.addView(PUi.small(a, below), PUi.wrap());
        java.util.List<KitNotes.Note> told = new java.util.ArrayList<>();
        for (KitNotes.Note n : notes) if (n.kind.equals(KitNotes.ABOUT)) PUi.add(e, PUi.text(a, n.text, 15, dev.nxnative.android.R.color.bn_text_2, 400), 3); else told.add(n);
        String kind = "";
        for (int i = 0; i < told.size(); i++) {
            KitNotes.Note n = told.get(i);
            String head = heading(n.kind, mod);
            if (!n.kind.equals(kind) && !head.isEmpty()) PUi.add(e, PUi.text(a, head, 13, dev.nxnative.android.R.color.bn_accent, 700), 8);
            kind = n.kind;
            PUi.add(e, PUi.body(a, n.text), head.isEmpty() ? 8 : 3);
            String by = KitNotes.by(n.authors);
            if (!by.isEmpty() && (i + 1 == told.size() || !told.get(i + 1).authors.equals(n.authors))) PUi.add(e, PUi.small(a, by), 3);
        }
        return e;
    }

    private static String heading(String kind, boolean mod) {
        switch (kind) {
            case KitNotes.NEW: return "新增";
            case KitNotes.GAME: return "游戏版本";
            case KitNotes.FIXED: return "修复";
            case KitNotes.CHANGED: return "变更";
            case KitNotes.SHADERS: return "着色器";
            case KitNotes.NOT: return mod ? "不包含" : "不再包含";
            default: return "";
        }
    }

    static String day(String iso) {
        try {
            java.time.LocalDate d = java.time.LocalDate.parse(iso);
            String f = d.getYear() == java.time.LocalDate.now().getYear() ? "M 月 d 日" : "yyyy 年 M 月 d 日";
            return d.format(java.time.format.DateTimeFormatter.ofPattern(f, java.util.Locale.SIMPLIFIED_CHINESE));
        } catch (RuntimeException e) { return null; }
    }

    static View modRow(Activity a) {
        PUi.Setting r = new PUi.Setting(a, "", "模组套件", null).chevron(a);
        Runnable line = () -> r.value(Kits.allowed(a) ? "在 Wi-Fi 下自动下载新版" : "已关闭，不会下载任何套件");
        line.run();
        r.view.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> modSheet(a, line)));
        return r.view;
    }

    private static void modSheet(Activity a, Runnable changed) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        PUi.add(wrap, PUi.body(a, "模组套件可将诸如 CTGP Deluxe 等完整模组自动适配转换至你的游戏版本。应用自带模组套件，仅在你允许后才会下载更新，已安装的模组也只会在你到游戏的“模组与金手指”中手动更新时变动。"), 0);
        android.widget.Switch allow = new android.widget.Switch(a);
        allow.setText(PUi.joined("下载模组套件", "来自 " + a.getString(dev.nxnative.android.R.string.app_name) + " 的 GitHub Releases。关闭时不会下载任何内容"));
        allow.setChecked(Kits.allowed(a));
        allow.setMinHeight(PUi.dp(a, 48));
        PUi.add(wrap, allow, 8);
        TextView state = PUi.body(a, "");
        state.setVisibility(View.GONE);
        PUi.add(wrap, state, 8);
        PUi.Setting check = new PUi.Setting(a, "", "立即检查", null).chevron(a);
        Runnable show = () -> { boolean on = Kits.allowed(a); check.view.setEnabled(on); check.view.setAlpha(on ? 1f : 0.4f); };
        Runnable look = () -> {
            state.setText("正在检查。");
            state.setVisibility(View.VISIBLE);
            android.content.Context app = a.getApplicationContext();
            new Thread(() -> {
                int before = ModKits.count(app);
                boolean ok = ModKits.refresh(app, s -> android.util.Log.i("peanuts", s));
                boolean more = ModKits.count(app) > before;
                a.runOnUiThread(() -> state.setText(!ok ? "无法获取模组套件列表。设备上原有的模组套件均保持不变。"
                        : more ? "检查完成，发现新的模组套件。请前往对应游戏的“模组与金手指”查看。" : "检查完成，暂无新的模组套件。"));
            }, "mod-kits").start();
        };
        check.view.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> look.run()));
        show.run();
        allow.setOnCheckedChangeListener((x, on) -> {
            Haptics.play(x, Haptics.Word.CLICK);
            boolean now = Kits.allow(a, on);
            KitsAhead.schedule(a);
            if (now) look.run(); else state.setVisibility(View.GONE);
            show.run(); changed.run();
        });
        Icons.tile((TextView) check.view.getChildAt(0), "update");
        PUi.add(wrap, check.view, 8);
        PUi.Setting file = new PUi.Setting(a, "", "使用本地套件文件…", Haptics.on(Haptics.Word.TICK, v -> KitImportUi.pick(a, null)))
                .value("使用从其他设备下载的模组套件").chevron(a);
        Icons.tile((TextView) file.view.getChildAt(0), "folder");
        PUi.add(wrap, file.view, 4);
        PUi.sheet(a, "模组套件", wrap).setPositiveButton("完成", null).show();
    }

    private static void sheet(Activity a, Runnable changed) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        PUi.add(wrap, PUi.body(a, "游戏的构建套件包含着色器列表和适配修复方案。提前储存在手机中后，构建可立即开始且无需联网。模组套件也会随之一同检查更新。"), 0);
        android.widget.Switch allow = new android.widget.Switch(a);
        allow.setText(PUi.joined("下载构建套件", "来自 " + a.getString(dev.nxnative.android.R.string.app_name) + " 的 GitHub Releases。关闭时不会联网下载，仅可使用本地已有或手动导入的套件文件"));
        allow.setChecked(Kits.allowed(a));
        allow.setMinHeight(PUi.dp(a, 48));
        PUi.add(wrap, allow, 8);
        long[] every = Kits.status(a, Kits.all(a));
        String[] hints = {"仅为你游戏库中的游戏保持最新", "全部 " + every[1] + " 款游戏，总计约 " + BuildLogBundle.size(every[3]), "仅在你点击构建某个游戏时再下载"};
        android.widget.RadioGroup g = new android.widget.RadioGroup(a);
        String cur = PeanutsPrefs.kitsAhead(a);
        for (int i = 0; i < MODES.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(a);
            rb.setId(View.generateViewId());
            rb.setText(PUi.joined(LABELS[i], hints[i]));
            rb.setMinHeight(PUi.dp(a, 48));
            rb.setTag(MODES[i]);
            g.addView(rb);
            if (MODES[i].equals(cur)) rb.setChecked(true);
        }
        PUi.add(wrap, g, 8);
        android.widget.Switch mobile = new android.widget.Switch(a);
        mobile.setText("允许使用移动网络");
        mobile.setChecked(PeanutsPrefs.kitsMobile(a));
        mobile.setMinHeight(PUi.dp(a, 48));
        PUi.add(wrap, mobile, 8);
        TextView state = PUi.body(a, "");
        PUi.add(wrap, state, 8);
        Runnable[] after = new Runnable[1];   // 下载弹窗结束时同时刷新设置表与设置行
        PUi.Setting check = new PUi.Setting(a, "", "立即检查", Haptics.on(Haptics.Word.TICK, v -> { KitsAhead.now(a); download(a, after[0]); })).chevron(a);
        Runnable show = () -> {
            boolean on = Kits.allowed(a);
            Collection<String> want = KitsAhead.wanted(a);
            long[] s = Kits.status(a, want);
            state.setText(!on ? "在开启“下载构建套件”前，不会下载任何内容。" : PeanutsPrefs.kitsAhead(a).equals("build") || s[1] == 0 ? ""
                    : s[0] == 0 ? "目前这 " + s[1] + " 款游戏的构建套件尚未下载到本地。" : "本机已有 " + s[0] + " / " + s[1] + " 份构建套件（" + BuildLogBundle.size(s[2]) + "）。");
            state.setVisibility(state.length() == 0 ? View.GONE : View.VISIBLE);
            for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).setEnabled(on);
            boolean ahead = on && !PeanutsPrefs.kitsAhead(a).equals("build");   // Only when I build: nothing to download now
            mobile.setEnabled(ahead);
            check.view.setEnabled(ahead);
            check.view.setAlpha(ahead ? 1f : 0.4f);
        };
        after[0] = () -> { show.run(); changed.run(); };
        show.run();
        allow.setOnCheckedChangeListener((x, on) -> {
            Haptics.play(x, Haptics.Word.CLICK);
            if (Kits.allow(a, on)) { KitsAhead.schedule(a); KitsAhead.now(a); if (!PeanutsPrefs.kitsAhead(a).equals("build")) download(a, after[0]); }
            else KitsAhead.schedule(a);   // 关闭下载：取消定时检查，并在当前套件完成后停止后续任务
            show.run(); changed.run();
        });
        g.setOnCheckedChangeListener((x, id) -> {
            View v = g.findViewById(id);
            if (v == null) return;
            Haptics.play(v, Haptics.Word.CLICK);
            PeanutsPrefs.kitsAhead(a, (String) v.getTag());
            KitsAhead.schedule(a);
            KitsAhead.now(a);
            if (v.getTag().equals("build")) KitsAhead.stop(a); else download(a, after[0]);
            show.run(); changed.run();
        });
        mobile.setOnCheckedChangeListener((x, on) -> {
            Haptics.play(x, Haptics.Word.CLICK);
            PeanutsPrefs.kitsMobile(a, on);
            KitsAhead.schedule(a);
            KitsAhead.now(a);
            if (on) download(a, after[0]);   // off: a run goes on only on Wi-Fi from its next kit (KitsAhead's network)
            show.run(); changed.run();
        });
        Icons.tile((TextView) check.view.getChildAt(0), "update");
        PUi.add(wrap, check.view, 8);
        PUi.Setting file = new PUi.Setting(a, "", "使用本地套件文件…", Haptics.on(Haptics.Word.TICK, v -> KitImportUi.pick(a, show)))
                .value("使用从其他设备下载的套件离线构建").chevron(a);
        Icons.tile((TextView) file.view.getChildAt(0), "folder");
        PUi.add(wrap, file.view, 4);
        if (Kits.uncheckedCount(a) > 0) {
            PUi.Setting stop = new PUi.Setting(a, "", "停用未校验的本地套件文件", null).chevron(a)
                    .value(Kits.uncheckedCount(a) + " 款游戏正使用未校验文件构建");
            Icons.tile((TextView) stop.view.getChildAt(0), "close");
            stop.view.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> { Kits.removeUnchecked(a); stop.view.setVisibility(View.GONE); show.run(); }));
            PUi.add(wrap, stop.view, 4);
        }
        PUi.sheet(a, "构建套件", wrap).setPositiveButton("完成", null).show();
        if (KitsAhead.running()) progress(a, after[0]);   // 若有下载正在进行，同步重新展示当前进度弹窗
    }

    /** 玩家触发的构建套件下载弹窗（after 可为 null） */
    static void download(Activity a, Runnable after) {
        KitsAhead.start(a, false);
        progress(a, after);
    }

    private static android.app.AlertDialog shown;

    private static void progress(Activity a, Runnable after) {
        if (shown != null && shown.isShowing() && shown.getWindow().getDecorView().isAttachedToWindow()) return;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView head = PUi.body(a, "");
        head.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        PUi.add(box, head, 0);
        android.widget.ProgressBar bar = PUi.progress(a);
        bar.setMax(1000);
        PUi.add(box, bar, 14, PUi.fill());
        TextView amount = PUi.small(a, ""), game = PUi.small(a, "");
        PUi.add(box, amount, 8);
        PUi.add(box, game, 2);
        android.app.AlertDialog d = PUi.sheet(a, "正在下载构建套件", box).setPositiveButton("后台隐藏", null).setNegativeButton("取消", null).show();
        shown = d;
        android.widget.Button yes = d.getButton(android.app.AlertDialog.BUTTON_POSITIVE), no = d.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            Kits.Tally t = KitsAhead.run();
            if (a.isDestroyed() || t == null) { KitsAhead.unlisten(fill[0]); return; }
            boolean on = t.end == null;
            d.setTitle(on ? "正在下载构建套件" : "构建套件");
            amount.setVisibility(on && t.of > 0 ? View.VISIBLE : View.GONE);
            game.setVisibility(on && t.now != null ? View.VISIBLE : View.GONE);
            bar.setIndeterminate(on && t.of == 0);
            bar.setProgress(t.permille());
            bar.setVisibility(on || t.end != Kits.Tally.End.OFF && t.of > 0 ? View.VISIBLE : View.GONE);
            if (on) {
                head.setText(t.stop ? "正在停止。" : t.of == 0 ? "正在检查缺失的构建套件。" : "本机已有 " + t.have + " / " + t.of + " 份构建套件");
                amount.setText(BuildLogBundle.size(t.bytes()) + " / " + BuildLogBundle.size(t.ofBytes));
                if (t.now != null) game.setText("正在下载 " + Upstream.profiles().getOrDefault(t.now, t.now));
                button(yes, "后台隐藏", d::dismiss);
                button(no, "取消", t.stop ? null : () -> { KitsAhead.stop(a); fill[0].run(); });
            } else {
                long[] s = t.of > 0 ? new long[] {t.have, t.of, t.haveBytes, t.ofBytes} : Kits.status(a, KitsAhead.wanted(a));
                String here = "本机已有 " + s[0] + " / " + s[1] + " 份构建套件。";
                Runnable again = () -> { KitsAhead.start(a, false); fill[0].run(); };
                switch (t.end) {
                    case ALL:
                        head.setText(s[1] == 0 ? "当前游戏库中暂无需要下载的构建套件。" : "全部 " + s[1] + " 份构建套件均已下载到本机（" + BuildLogBundle.size(s[2]) + "）。");
                        button(yes, "完成", d::dismiss); button(no, null, null);
                        break;
                    case METERED:
                        head.setText("当前未连接 Wi-Fi 且已关闭“使用移动数据”，构建套件将等待 Wi-Fi 后再下载。" + here);
                        button(yes, "本次使用移动数据", () -> { KitsAhead.start(a, true); fill[0].run(); });
                        button(no, "等待 Wi-Fi", () -> { KitsAhead.now(a); d.dismiss(); });
                        break;
                    case OFFLINE:
                        head.setText("无法连接 GitHub，已中止下载。请检查网络连接后重试。" + here);
                        button(yes, "再试一次", again); button(no, "关闭", d::dismiss);
                        break;
                    case STOPPED:
                        head.setText("已停止。" + here + "正在下载的那份套件未保留。");
                        button(yes, "继续", again); button(no, "关闭", d::dismiss);
                        break;
                    case OFF:
                        head.setText("已关闭“下载构建套件”，未下载任何内容。");
                        button(yes, "关闭", d::dismiss); button(no, null, null);
                        break;
                    default:
                        head.setText(t.failed + " 份构建套件未能下载。" + here);
                        button(yes, "重试", again); button(no, "关闭", d::dismiss);
                        break;
                }
            }
            View f = d.getCurrentFocus();
            if (f == null || !f.isShown() || !f.isEnabled()) yes.requestFocus();
        };
        KitsAhead.listen(fill[0]);
        d.setOnDismissListener(x -> { KitsAhead.unlisten(fill[0]); if (shown == d) shown = null; if (after != null) after.run(); });
        fill[0].run();
    }

    private static void button(android.widget.Button b, String label, Runnable r) {
        b.setVisibility(label == null ? View.GONE : View.VISIBLE);
        if (label != null) b.setText(label);
        b.setEnabled(r != null);
        b.setOnClickListener(r == null ? null : Haptics.on(Haptics.Word.TICK, v -> r.run()));
    }
}
