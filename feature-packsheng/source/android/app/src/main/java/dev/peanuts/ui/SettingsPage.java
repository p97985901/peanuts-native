package dev.peanuts.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.nxnative.android.R;

/**
 * 将原本单长页设置整理为十个分区（SettingsSections）。
 * 请勿在本文件字符串中添加 ·、•、 - 、–、—、! 或 emoji（test_settings_sections.py / test_settings_search.py 校验规则）。
 */
public final class SettingsPage {
    private SettingsPage() {}

    static final int WIDE_DP = 600, SIDEBAR_DP = 196, PAGE_DP = 900;

    private static String current = "library";
    private static Activity owner;
    private static LinearLayout pane;
    private static boolean wide;
    private static DeviceScreens.Kind kind = DeviceScreens.Kind.PHONE;
    private static final Map<View, String> rowIcons = new HashMap<>();
    private static boolean tablet;
    private static boolean atHub = true;
    private static LinearLayout hubPage;
    private static final Map<String, LinearLayout> pages = new HashMap<>();
    private static final List<View> entries = new ArrayList<>();
    private static Dialog drawer;

    private static final class Item {
        final View view;
        final String title, heading;
        final List<View> after = new ArrayList<>();
        Item(View view, String title, String heading) { this.view = view; this.title = title; this.heading = heading; }
    }

    public static void lay(Activity a, LinearLayout content) {
        if (owner != a) a.registerActivityLifecycleCallbacks(new Gone());
        dev.peanuts.mods.CheatsPage.left();
        GamePage.left();
        owner = a;
        pane = content;
        tablet = a.getResources().getConfiguration().smallestScreenWidthDp >= WIDE_DP;
        wide = !tablet && a.getResources().getConfiguration().screenWidthDp >= WIDE_DP;
        kind = ScreensCard.kind(a);
        rowIcons.clear();
        if (drawer != null) { drawer.dismiss(); drawer = null; }
        places.clear();
        lastFocus.clear();
        explained = null;
        buildTag = null;
        Map<String, Map<String, List<Item>>> placed = new LinkedHashMap<>();
        Map<String, List<Item>> loose = new HashMap<>();
        for (Item it : collect(content)) {
            if (it.title == null) {
                String sec = SettingsSections.ofHeading(it.heading).key;
                if (sec.equals("about")) { buildTag = firstText(it.view); continue; }
                loose.computeIfAbsent(sec, k -> new ArrayList<>()).add(it);
                continue;
            }
            SettingsSections.Place p = SettingsSections.place(it.title, it.heading);
            placed.computeIfAbsent(p.section.key, k -> new LinkedHashMap<>()).computeIfAbsent(p.group, k -> new ArrayList<>()).add(it);
            likeUpstream(it.view);
            places.put(it.view, new Explained(it.title, p));
            rowIcon(it.view);
        }
        content.removeAllViews();
        pages.clear();
        for (SettingsSections.Section s : SettingsSections.ALL)
            pages.put(s.key, column(a, s, placed.getOrDefault(s.key, new HashMap<>()), loose.getOrDefault(s.key, new ArrayList<>())));
        entries.clear();
        if (wide) sidebar(a, content);
        if (SettingsSections.section(current) == null) current = "library";
        hubPage = tablet ? hub(a) : null;
        if (tablet && atHub) showHub(false);
        else show(current, false);
        if (wide && !content.isInTouchMode()) content.post(() -> {
            if (pane != content) return;
            for (View e : entries) if (e.isSelected()) { e.requestFocus(); break; }
        });
        bottom(a, content);
    }

    private static final class Gone implements android.app.Application.ActivityLifecycleCallbacks {
        @Override public void onActivityDestroyed(Activity x) { forget(x); }
        @Override public void onActivityCreated(Activity x, android.os.Bundle b) {}
        @Override public void onActivityStarted(Activity x) {}
        @Override public void onActivityResumed(Activity x) {}
        @Override public void onActivityPaused(Activity x) {}
        @Override public void onActivityStopped(Activity x) {}
        @Override public void onActivitySaveInstanceState(Activity x, android.os.Bundle b) {}
    }

    static void forget(Activity a) {
        if (a != owner) return;
        if (drawer != null) { try { drawer.dismiss(); } catch (RuntimeException ignored) { } }
        if (search != null) { try { search.dismiss(); } catch (RuntimeException ignored) { } }
        drawer = null;
        search = null;
        owner = null;
        focusWatched = null;
        pane = null;
        hubPage = null;
        explained = null;
        buildTag = null;
        pages.clear();
        entries.clear();
        rowIcons.clear();
        places.clear();
        lastFocus.clear();
        ScreensCard.forget(a);
    }

    static int paneDp(android.content.Context c) {
        int w = Math.min(c.getResources().getConfiguration().screenWidthDp, PAGE_DP) - 40;
        return wide ? w - SIDEBAR_DP - 18 : w;
    }

    static void homeBuilt() { atHub = true; }

    public static String current() { return tablet && atHub ? "hub" : current; }

    public static boolean onBack(Activity a) {
        if (SetupPage.onBack(a)) return true;
        if (dev.peanuts.mods.CheatsPage.onBack(a)) return true;
        if (GamePage.onBack(a)) return true;
        if (BuildsPage.onBack(a)) return true;
        if (!tablet || atHub || a != owner || pane == null || !pane.isAttachedToWindow()) return false;
        toHub();
        return true;
    }

    private static void toHub() { showHub(true); }

    private static void showHub(boolean animate) {
        if (hubPage == null || pane == null) return;
        atHub = true;
        if (hubPage.getParent() != pane) {
            pane.removeAllViews();
            if (hubPage.getParent() instanceof ViewGroup) ((ViewGroup) hubPage.getParent()).removeView(hubPage);
            pane.addView(hubPage, PUi.fill());
        }
        if (pane.getParent() instanceof ScrollView) ((ScrollView) pane.getParent()).scrollTo(0, 0);
        if (animate) Motion.enterPage(hubPage, 1);
        explained = null;
        if (owner != null) BottomScreen.explain(owner, null);
        if (animate && !pane.isInTouchMode()) pane.post(() -> {
            for (int i = 0; i < hubPage.getChildCount(); i++) {
                View f = tileOf(hubPage.getChildAt(i), current);
                if (f != null) { f.requestFocus(); return; }
            }
        });
        dev.peanuts.ctl.Ctl.screen();
    }

    private static boolean isIn(View v, View group) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) if (x == group) return true;
        return false;
    }

    private static View tileOf(View v, String key) {
        if (v.getTag() instanceof Entry && key.equals(((Entry) v.getTag()).key)) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { View t = tileOf(((ViewGroup) v).getChildAt(i), key); if (t != null) return t; }
        return null;
    }

    private static LinearLayout hub(Activity a) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout h = PUi.row(a);
        h.setMinimumHeight(PUi.dp(a, 56));
        h.addView(PUi.back(a, v -> back(a)));
        TextView title = PUi.title(a, "设置");
        title.setAccessibilityHeading(true);
        title.setPadding(PUi.dp(a, 14), 0, PUi.dp(a, 8), 0);
        h.addView(title, PUi.weight());
        h.addView(iconButton(a, "search", R.drawable.ic_search, "搜索设置", v -> openSearch(a)));
        col.addView(h);
        int avail = Math.min(a.getResources().getConfiguration().screenWidthDp, PAGE_DP) - 40;
        int cols = Math.max(3, Math.min(5, avail / 160));
        LinearLayout row = null;
        int n = 0;
        for (SettingsSections.Section s : SettingsSections.ALL) {
            if (n % cols == 0) { row = PUi.row(a); row.setBaselineAligned(false); PUi.add(col, row, n == 0 ? 14 : 12); }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (n % cols > 0) lp.setMarginStart(PUi.dp(a, 12));
            row.addView(tile(a, s), lp);
            n++;
        }
        for (int k = n % cols; k > 0 && k < cols; k++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMarginStart(PUi.dp(a, 12));
            row.addView(new android.widget.Space(a), lp);
        }
        return col;
    }

    private static View tile(Activity a, SettingsSections.Section s) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setTag(new Entry(s.key, true));
        t.setMinimumHeight(PUi.dp(a, 148));
        int p = PUi.dp(a, 16);
        t.setPadding(p, p, p, p);
        t.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 20), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1))));
        ImageView ic = new ImageView(a);
        ic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ic.setImageDrawable(Icons.get(a, icon(s), Icons.Ink.NORMAL));
        t.addView(ic, new LinearLayout.LayoutParams(PUi.dp(a, 30), PUi.dp(a, 30)));
        TextView name = PUi.text(a, s.label, 17, R.color.bn_text, 700);
        PUi.add(t, name, 12);
        TextView line = PUi.text(a, SettingsSections.summary(s, kind), 14, R.color.bn_text_2, 400);
        line.setMaxLines(4);
        line.setEllipsize(android.text.TextUtils.TruncateAt.END);
        PUi.add(t, line, 4);
        t.setClickable(true);
        t.setFocusable(true);
        t.setContentDescription(s.label + "。" + SettingsSections.summary(s, kind));
        t.setOnClickListener(v -> {
            Haptics.play(v, Haptics.Word.CLICK);
            show(s.key, true);
            LinearLayout page = pages.get(s.key);
            if (page != null && !page.isInTouchMode()) page.post(() -> {
                for (View f : page.getFocusables(View.FOCUS_FORWARD)) if (!isIn(f, page.getChildAt(0))) { f.requestFocus(); return; }
            });
        });
        return t;
    }

    public static boolean go(Activity a, String name) {
        SettingsSections.Place p = SettingsSections.find(name);
        if (p == null || a != owner || pane == null || !pane.isAttachedToWindow()) return false;
        atHub = false;
        show(p.section.key, false);
        if (p.group != null) scrollToGroup(p.group);
        return true;
    }

    private static List<Item> collect(LinearLayout content) {
        List<Item> out = new ArrayList<>();
        String heading = null;
        for (int i = 0; i < content.getChildCount(); i++) {
            View v = content.getChildAt(i);
            if (v instanceof TextView && v.isAccessibilityHeading()) { heading = String.valueOf(((TextView) v).getText()).trim(); continue; }
            if (!(v instanceof LinearLayout) || ((LinearLayout) v).getOrientation() != LinearLayout.VERTICAL) continue;
            LinearLayout card = (LinearLayout) v;
            List<View> kids = new ArrayList<>();
            for (int k = 0; k < card.getChildCount(); k++) kids.add(card.getChildAt(k));
            boolean rows = false;
            for (View k : kids) if (title(k) != null) rows = true;
            if (!rows) { out.add(new Item(card, null, heading)); continue; }
            card.removeAllViews();
            Item last = null;
            for (View k : kids) {
                String t = title(k);
                if (t != null) { last = new Item(k, t, heading); out.add(last); }
                else if (last != null) last.after.add(k);
            }
        }
        return out;
    }

    static String title(View v) {
        if (!(v instanceof LinearLayout) || ((LinearLayout) v).getOrientation() != LinearLayout.HORIZONTAL) return null;
        LinearLayout r = (LinearLayout) v;
        if (r.getChildCount() < 2 || !(r.getChildAt(0) instanceof TextView) || !(r.getChildAt(1) instanceof LinearLayout)) return null;
        LinearLayout col = (LinearLayout) r.getChildAt(1);
        if (col.getOrientation() != LinearLayout.VERTICAL || col.getChildCount() == 0 || !(col.getChildAt(0) instanceof TextView)) return null;
        return String.valueOf(((TextView) col.getChildAt(0)).getText()).trim();
    }

    private static void likeUpstream(View row) {
        LinearLayout r = (LinearLayout) row;
        android.content.Context c = r.getContext();
        View tile = r.getChildAt(0);
        ViewGroup.LayoutParams lp = tile.getLayoutParams();
        int tileDp = PUi.dp(c, 36);
        if (lp == null || lp.width <= tileDp) return;
        lp.width = lp.height = tileDp;
        tile.setLayoutParams(lp);
        tile.setBackground(PUi.round(PUi.col(c, R.color.bn_tint), PUi.dp(c, 11), 0, 0));
        ((TextView) tile).setTextSize(17);
        r.setPadding(PUi.dp(c, 10), PUi.dp(c, 7), PUi.dp(c, 10), PUi.dp(c, 7));
        r.setMinimumHeight(PUi.dp(c, 52));
        r.setBackground(PUi.ripple(c, PUi.round(Color.TRANSPARENT, PUi.dp(c, 12), 0, 0)));
        LinearLayout col = (LinearLayout) r.getChildAt(1);
        col.setPadding(PUi.dp(c, 12), 0, PUi.dp(c, 8), 0);
        ((TextView) col.getChildAt(0)).setTextSize(15);
        if (col.getChildCount() > 1 && col.getChildAt(1) instanceof TextView) ((TextView) col.getChildAt(1)).setMaxLines(8);
    }

    private static String icon(SettingsSections.Section s) { return SettingsSections.icon(s, kind); }

    private static String iconNow(View row) {
        Explained x = places.get(row);
        if (x == null) return null;
        TextView v = value(row);
        android.widget.Switch sw = toggle(row);
        String i = SettingsSections.icon(x.place, x.title, v != null ? v.getText() : null, sw != null ? sw.isChecked() : null);
        return i != null ? i : icon(x.place.section);
    }

    private static void rowIcon(View row) {
        Explained x = places.get(row);
        if (x == null || x.place.icon == null) return;
        String i = iconNow(row);
        if (i.equals(rowIcons.get(row))) return;
        rowIcons.put(row, i);
        tileIcon(row, i);
    }

    private static void tileIcon(View row, String icon) {
        View t = ((LinearLayout) row).getChildAt(0);
        if (t instanceof TextView) Icons.tile((TextView) t, icon);
    }

    private static CharSequence buildTag;

    private static CharSequence firstText(View v) {
        if (v instanceof TextView) return ((TextView) v).getText();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { CharSequence t = firstText(((ViewGroup) v).getChildAt(i)); if (t != null) return t; }
        return null;
    }

    private static void press(String title) {
        for (Map.Entry<View, Explained> e : places.entrySet()) if (e.getValue().title.equals(title)) { e.getKey().performClick(); return; }
    }

    private static LinearLayout column(Activity a, SettingsSections.Section s, Map<String, List<Item>> groups, List<Item> loose) {
        LinearLayout col = new Page(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(top(a, s));
        if (!wide) PUi.add(col, line(a, s.line, 13), 4);
        if (s.key.equals("about")) { AboutPage.fill(a, col, wide || tablet, buildTag, () -> press("检查更新"), () -> press("常见问题")); return col; }
        if (s.key.equals("users")) {
            LinearLayout more = new LinearLayout(a);
            more.setOrientation(LinearLayout.VERTICAL);
            cards(a, s, groups, more, false, USERS_OWN);
            dev.peanuts.users.UsersPage.fill(a, col, wide || tablet, more.getChildCount() == 0 ? null : more);
            return col;
        }
        boolean screens = s.key.equals("screens");
        if (screens) PUi.add(col, ScreensCard.card(a, kind, paneDp(a) >= 520), 14);
        boolean first = cards(a, s, groups, col, !screens, java.util.Collections.emptyList());
        for (Item it : loose) PUi.add(col, it.view, first ? 14 : 18);
        View missing = screens ? ScreensCard.missing(a, kind) : null;
        if (missing != null) PUi.add(col, missing, 18);
        return col;
    }

    /** 由 UsersPage 自行绘制的分组标题（与 SettingsSections 中的“用户”分区分组一致） */
    private static final java.util.List<String> USERS_OWN = java.util.Arrays.asList("用户档案", "Mii 形象");

    private static boolean cards(Activity a, SettingsSections.Section s, Map<String, List<Item>> groups, LinearLayout into, boolean first, java.util.Collection<String> skip) {
        for (String label : SettingsSections.groupOrder(s)) {
            List<Item> items = groups.get(label);
            if (items == null || items.isEmpty() || skip.contains(label)) continue;
            items.sort((x, y) -> Integer.compare(SettingsSections.order(s, label, x.title), SettingsSections.order(s, label, y.title)));
            PUi.add(into, PUi.section(a, label), first ? 14 : 18);
            LinearLayout card = PUi.add(into, PUi.listCard(a), 6);
            for (Item it : items) {
                card.addView(it.view);
                for (View v : it.after) card.addView(v);
            }
            first = false;
        }
        return first;
    }

    private static View top(Activity a, SettingsSections.Section s) {
        LinearLayout h = PUi.row(a);
        h.setMinimumHeight(PUi.dp(a, wide ? 48 : 56));
        if (!wide) h.addView(tablet ? PUi.back(a, v -> toHub()) : iconButton(a, "menu", R.drawable.ic_more, "设置分区", v -> openDrawer(a)));
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(PUi.dp(a, wide ? 4 : 14), 0, PUi.dp(a, 8), 0);
        TextView title = wide ? PUi.heading(a, s.label) : PUi.text(a, s.label, 22, R.color.bn_text, 800);
        title.setAccessibilityHeading(true);
        t.addView(title);
        t.addView(wide ? line(a, s.line, 13) : line(a, "设置", 12));
        h.addView(t, PUi.weight());
        h.addView(iconButton(a, "search", R.drawable.ic_search, "搜索设置", v -> openSearch(a)));
        return h;
    }

    private static TextView line(Activity a, String s, float sp) {
        TextView t = PUi.text(a, s, sp, R.color.bn_text_2, 400);
        t.setPadding(PUi.dp(a, 2), PUi.dp(a, 1), 0, 0);
        return t;
    }

    private static ImageView iconButton(Activity a, String icon, int fallback, String description, View.OnClickListener l) {
        ImageView b = PUi.iconButton(a, fallback, description, PUi.Kind.TONAL, l);
        Drawable d = Icons.get(a, icon, Icons.Ink.NORMAL);
        if (d != null) b.setImageDrawable(d);
        return b;
    }

    private static void show(String key, boolean animate) {
        LinearLayout page = pages.get(key);
        if (page == null || pane == null) return;
        boolean changed = !key.equals(current) || (tablet && atHub);
        current = key;
        atHub = false;
        if (page.getParent() != pane) {
            pane.removeAllViews();
            if (page.getParent() instanceof ViewGroup) ((ViewGroup) page.getParent()).removeView(page);
            pane.addView(page, PUi.fill());
        }
        for (View e : entries) style(e, e.getTag() instanceof Entry && key.equals(((Entry) e.getTag()).key));
        if (changed && pane.getParent() instanceof ScrollView) ((ScrollView) pane.getParent()).scrollTo(0, 0);
        if (animate) Motion.enterPage(page, 1);
        if (changed) explainSection(key);
        dev.peanuts.ctl.Ctl.screen();
    }

    private static void picked(View v, String key) {
        if (key.equals(current)) return;
        Haptics.play(v, Haptics.Word.CLICK);
        show(key, true);
    }

    private static View scrollToGroup(String group) {
        LinearLayout page = pages.get(current);
        if (page == null || pane == null || !(pane.getParent() instanceof ScrollView)) return null;
        ScrollView sv = (ScrollView) pane.getParent();
        for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            if (v instanceof TextView && v.isAccessibilityHeading() && group.equalsIgnoreCase(String.valueOf(((TextView) v).getText()).trim())) {
                sv.post(() -> {
                    android.graphics.Rect r = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
                    sv.offsetDescendantRectToMyCoords(v, r);
                    sv.scrollTo(0, Math.max(0, r.top - PUi.dp(sv.getContext(), 8)));
                });
                return i + 1 < page.getChildCount() ? page.getChildAt(i + 1) : null;
            }
        }
        return null;
    }

    static void toGroup(String group) {
        View card = scrollToGroup(group);
        if (card == null) return;
        flash(card);
        if (!card.isInTouchMode()) card.post(() -> { View f = firstClickable(card); if (f != null) f.requestFocus(); });
    }

    private static final class Entry {
        final String key;
        final boolean big;
        Entry(String key, boolean big) { this.key = key; this.big = big; }
    }

    private static View entry(Activity a, SettingsSections.Section s, boolean big, View.OnClickListener l) {
        LinearLayout e = PUi.row(a);
        e.setTag(new Entry(s.key, big));
        e.setMinimumHeight(PUi.dp(a, big ? 48 : 34));
        int pad = PUi.dp(a, big ? 14 : 10);
        e.setPadding(pad, 0, pad, 0);
        ImageView ic = new ImageView(a);
        ic.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = PUi.dp(a, big ? 22 : 20);
        e.addView(ic, new LinearLayout.LayoutParams(size, size));
        TextView t = PUi.text(a, s.label, big ? 15 : 14, R.color.bn_text, 600);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tp = PUi.weight();
        tp.setMarginStart(PUi.dp(a, big ? 14 : 10));
        e.addView(t, tp);
        e.setFocusable(true);
        e.setClickable(true);
        e.setContentDescription(s.label);
        e.setOnClickListener(l);
        style(e, s.key.equals(current));
        return e;
    }

    private static void style(View e, boolean on) {
        Activity a = owner;
        if (a == null || !(e instanceof LinearLayout)) return;
        LinearLayout l = (LinearLayout) e;
        if (!(l.getTag() instanceof Entry)) return;
        Entry tag = (Entry) l.getTag();
        boolean big = tag.big;
        float r = PUi.dp(a, big ? 14 : 11);
        l.setBackground(on ? PUi.round(PUi.col(a, R.color.bn_banana), r, 0, 0) : PUi.ripple(a, PUi.round(Color.TRANSPARENT, r, 0, 0)));
        l.setSelected(on);
        SettingsSections.Section s = SettingsSections.section(tag.key);
        ((ImageView) l.getChildAt(0)).setImageDrawable(s == null ? null : Icons.get(a, icon(s), on ? Icons.Ink.ON_BANANA : big ? Icons.Ink.NORMAL : Icons.Ink.QUIET));
        TextView t = (TextView) l.getChildAt(1);
        t.setTextColor(PUi.col(a, on ? R.color.bn_on_banana : big ? R.color.bn_text : R.color.bn_text_2));
        t.setTypeface(PUi.face(on ? 700 : 600));
    }

    private static void sidebar(Activity a, LinearLayout content) {
        if (!(content.getParent() instanceof ScrollView) || !(content.getParent().getParent() instanceof FrameLayout)) return;
        ScrollView scroll = (ScrollView) content.getParent();
        FrameLayout frame = (FrameLayout) scroll.getParent();
        int at = frame.indexOfChild(scroll);
        View scrim = at + 1 < frame.getChildCount() ? frame.getChildAt(at + 1) : null;
        ScrollView side = new Side(a);
        side.setClipToPadding(false);
        side.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout h = PUi.row(a);
        h.setMinimumHeight(PUi.dp(a, 48));
        h.addView(PUi.back(a, v -> back(a)));
        TextView title = PUi.title(a, "设置");
        title.setAccessibilityHeading(true);
        title.setPadding(PUi.dp(a, 12), 0, 0, 0);
        h.addView(title, PUi.weight());
        col.addView(h);
        LinearLayout card = PUi.listCard(a);
        int p = PUi.dp(a, 5);
        card.setPadding(p, p, p, p);
        for (SettingsSections.Section s : SettingsSections.ALL) {
            View e = entry(a, s, false, v -> picked(v, s.key));
            entries.add(e);
            PUi.add(card, e, 1);
        }
        PUi.add(col, card, 6);
        side.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(PUi.dp(a, SIDEBAR_DP), ViewGroup.LayoutParams.MATCH_PARENT);
        frame.addView(side, at + 1, sp);
        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int w = a.getResources().getDisplayMetrics().widthPixels;
            int gutter = PUi.dp(a, a.getResources().getConfiguration().screenWidthDp < 360 ? 16 : 20);
            int edge = Math.max(gutter, (w - i.left - i.right - PUi.dp(a, PAGE_DP)) / 2);
            v.setPadding(edge + i.left + PUi.dp(a, SIDEBAR_DP + 18), i.top + PUi.dp(a, 8), edge + i.right, i.bottom + PUi.dp(a, 24));
            side.setPadding(0, i.top + PUi.dp(a, 8), 0, i.bottom + PUi.dp(a, 16));
            if (sp.leftMargin != edge + i.left) { sp.leftMargin = edge + i.left; side.setLayoutParams(sp); }
            if (scrim != null && scrim.getLayoutParams() != null && scrim.getLayoutParams().height != i.top) { scrim.getLayoutParams().height = i.top; scrim.requestLayout(); }
            return in;
        });
        frame.requestApplyInsets();
    }

    private static final Map<String, View> lastFocus = new HashMap<>();

    private static final class Page extends LinearLayout {
        Page(android.content.Context c) { super(c); }

        @Override public View focusSearch(View focused, int dir) {
            View next = super.focusSearch(focused, dir);
            if (!wide || focused == null || !isIn(focused, this)) return next;
            if (dir == FOCUS_DOWN && inTabs(focused)) {
                View d = byDefault(this);
                if (d != null && d != focused) return d;
            }
            if (next != null && isIn(next, this)) return next;
            if (dir == FOCUS_LEFT) {
                View e = selectedEntry();
                return e != null ? e : next;
            }
            if (dir == FOCUS_UP || dir == FOCUS_DOWN) {
                View in = android.view.FocusFinder.getInstance().findNextFocus(this, focused, dir);
                return in != null ? in : focused;
            }
            return next;
        }
    }

    private static final class Side extends ScrollView {
        Side(android.content.Context c) { super(c); }

        @Override public View focusSearch(View focused, int dir) {
            View next = super.focusSearch(focused, dir);
            if (focused == null || !isIn(focused, this)) return next;
            if (dir == FOCUS_RIGHT && focused.getTag() instanceof Entry) {
                View t = pageTarget();
                if (t != null) return t;
            }
            if ((dir == FOCUS_UP || dir == FOCUS_DOWN) && next != null && !isIn(next, this)) return focused;
            return next;
        }
    }

    private static View selectedEntry() {
        for (View e : entries) if (e.isSelected() && e.isShown()) return e;
        return null;
    }

    private static View pageTarget() {
        LinearLayout page = pages.get(current);
        if (page == null || !page.isShown()) return null;
        View last = lastFocus.get(current);
        if (last != null && last.isShown() && last.isFocusable() && isIn(last, page)) return last;
        View d = byDefault(page);
        if (d != null) return d;
        for (int i = 1; i < page.getChildCount(); i++) {
            View f = firstClickable(page.getChildAt(i));
            if (f != null) return f;
        }
        return null;
    }

    static View byDefault(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v.isFocusedByDefault() && v.isFocusable()) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = byDefault(((ViewGroup) v).getChildAt(i));
            if (f != null) return f;
        }
        return null;
    }

    static View firstClickable(View v) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v.isFocusable() && v.isClickable()) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = firstClickable(((ViewGroup) v).getChildAt(i));
            if (f != null) return f;
        }
        return null;
    }

    private static boolean inTabs(View v) {
        for (View x = v; x != null; x = x.getParent() instanceof View ? (View) x.getParent() : null) if (x instanceof PUi.Segmented) return true;
        return false;
    }

    @SuppressWarnings("deprecation")
    private static void back(Activity a) { a.onBackPressed(); }

    private static final class Explained {
        final String title;
        final SettingsSections.Place place;
        Explained(String title, SettingsSections.Place place) { this.title = title; this.place = place; }
    }

    private static final Map<View, Explained> places = new HashMap<>();
    private static View explained;
    private static boolean explainedOn;
    private static Activity focusWatched;
    private static final android.os.Handler UI = new android.os.Handler(android.os.Looper.getMainLooper());

    private static void bottom(Activity a, LinearLayout content) {
        if (focusWatched != a) {
            focusWatched = a;
            a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> focused(now));
        }
        for (View row : places.keySet()) watch(row);
        content.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}
            @Override public void onViewDetachedFromWindow(View v) {
                content.removeOnAttachStateChangeListener(this);
                UI.post(() -> { if (pane == content && !content.isAttachedToWindow()) { explained = null; BottomScreen.explain(a, null); } });
            }
        });
        content.post(() -> { if (pane == content && !focusedRow(a.getCurrentFocus())) explainSection(current); });
    }

    private static void watch(View row) {
        TextView v = value(row);
        if (v != null) v.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence x, int st, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable x) { rowIcon(row); if (explained == row) explainRow(row); }
        });
        android.widget.Switch sw = toggle(row);
        if (sw != null && SettingsSections.followsValue(places.get(row).title)) sw.setForeground(new Watch(() -> rowIcon(row)));
        row.setOnTouchListener((x, e) -> { if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) explainRow(row); return false; });
    }

    static void adopt(View row, String title) {
        if (pane == null || owner == null || owner != row.getContext()) return;
        SettingsSections.Place p = SettingsSections.place(title, "游戏库");
        likeUpstream(row);
        places.put(row, new Explained(title, p));
        rowIcon(row);
        watch(row);
    }

    static void drop(View row) {
        places.remove(row);
        rowIcons.remove(row);
        if (explained == row) { explained = null; if (owner != null) explainSection(current); }
    }

    private static final class Watch extends Drawable {
        private final Runnable changed;
        private boolean checked, known;
        Watch(Runnable changed) { this.changed = changed; }
        @Override public boolean isStateful() { return true; }
        @Override protected boolean onStateChange(int[] state) {
            boolean c = false;
            for (int x : state) if (x == android.R.attr.state_checked) c = true;
            if (known && c != checked) UI.post(changed);
            checked = c;
            known = true;
            return false;
        }
        @Override public void draw(android.graphics.Canvas canvas) {}
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSPARENT; }
    }

    private static void focused(View now) {
        if (now == null || pane == null || !pane.isAttachedToWindow()) return;
        LinearLayout page = pages.get(current);
        if (wide && page != null && isIn(now, page)) lastFocus.put(current, now);
        focusedRow(now);
    }

    private static boolean focusedRow(View now) {
        for (View v = now; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            if (places.containsKey(v)) { explainRow(v); return true; }
            if (v.getTag() instanceof Entry) { explained = null; explainSection(((Entry) v.getTag()).key); return true; }
        }
        return false;
    }

    private static TextView value(View row) {
        if (!(row instanceof LinearLayout) || ((LinearLayout) row).getChildCount() < 2 || !(((LinearLayout) row).getChildAt(1) instanceof LinearLayout)) return null;
        LinearLayout col = (LinearLayout) ((LinearLayout) row).getChildAt(1);
        return col.getChildCount() > 1 && col.getChildAt(1) instanceof TextView ? (TextView) col.getChildAt(1) : null;
    }

    private static android.widget.Switch toggle(View row) {
        if (!(row instanceof LinearLayout)) return null;
        LinearLayout r = (LinearLayout) row;
        View last = r.getChildAt(r.getChildCount() - 1);
        return last instanceof android.widget.Switch ? (android.widget.Switch) last : null;
    }

    private static void explainRow(View row) {
        Activity a = owner;
        Explained x = places.get(row);
        if (a == null || x == null) return;
        BottomScreen.Explain e = new BottomScreen.Explain();
        e.key = row;
        e.icon = iconNow(row);
        e.title = x.title;
        e.place = SettingsHelp.place(x.place.section);
        SettingsHelp.Help h = SettingsHelp.of(x.title);
        e.text = h != null ? h.text : "";
        e.deflt = h != null ? h.deflt : null;
        TextView v = value(row);
        e.value = v != null && v.getVisibility() == View.VISIBLE ? v.getText() : null;
        android.widget.Switch sw = toggle(row);
        if (sw != null) {
            e.on = sw.isChecked();
            e.flip = () -> { if (sw.isEnabled()) { sw.toggle(); explainRow(row); } };
            explainedOn = sw.isChecked();
        }
        boolean fresh = explained != row;
        explained = row;
        BottomScreen.explain(a, e);
        if (sw != null && fresh) UI.postDelayed(new Runnable() {
            @Override public void run() {
                if (explained != row || !row.isAttachedToWindow()) return;
                if (sw.isChecked() != explainedOn) explainRow(row);
                UI.postDelayed(this, 250);
            }
        }, 250);
    }

    private static void explainSection(String key) {
        Activity a = owner;
        SettingsSections.Section s = SettingsSections.section(key);
        if (a == null || s == null) return;
        BottomScreen.Explain e = new BottomScreen.Explain();
        e.key = s.key;
        e.icon = icon(s);
        e.title = s.label;
        if (s.key.equals("about")) e.cracked = Cracked.total(a);
        e.place = "设置";
        e.text = s.line;
        e.rows = new ArrayList<>();
        LinearLayout page = pages.get(key);
        if (page != null) for (int i = 0; i < page.getChildCount(); i++) {
            if (!(page.getChildAt(i) instanceof LinearLayout)) continue;
            LinearLayout card = (LinearLayout) page.getChildAt(i);
            for (int k = 0; k < card.getChildCount(); k++) {
                View r = card.getChildAt(k);
                Explained x = places.get(r);
                if (x == null || r.getVisibility() != View.VISIBLE) continue;
                android.widget.Switch sw = toggle(r);
                TextView v = value(r);
                CharSequence shown = sw != null ? (sw.isChecked() ? "已开启" : "已关闭") : v != null && v.getVisibility() == View.VISIBLE ? v.getText() : "";
                e.rows.add(new CharSequence[] {x.title, shown});
            }
        }
        explained = null;
        BottomScreen.explain(a, e);
    }

    private static android.app.AlertDialog search;

    private static void openSearch(Activity a) {
        if (search != null && search.isShowing()) return;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        android.widget.EditText q = new android.widget.EditText(a);
        q.setHint("搜索全部设置");
        q.setTextSize(15);
        q.setSingleLine(true);
        q.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        q.setOnEditorActionListener((v, id, ev) -> {
            boolean enter = ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN;
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            android.view.inputmethod.InputMethodManager im = a.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        box.addView(q, PUi.fill());
        LinearLayout results = new LinearLayout(a);
        results.setOrientation(LinearLayout.VERTICAL);
        PUi.add(box, results, 4);
        android.app.AlertDialog d = PUi.sheet(a, "搜索设置", box).setNegativeButton("关闭", null).create();
        q.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence x, int st, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable x) { results(a, d, results, x.toString()); }
        });
        results(a, d, results, "");
        d.setOnKeyListener((x, k, e) -> {
            if (k != KeyEvent.KEYCODE_BUTTON_B) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) x.cancel();
            return true;
        });
        d.setOnDismissListener(x -> { if (search == d) search = null; });
        Window w = d.getWindow();
        if (w != null) {
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            Motion.sheet(d);
        }
        search = d;
        d.show();
        if (w != null) watchFocus(w);
        q.requestFocus();
    }

    private static void results(Activity a, android.app.AlertDialog d, LinearLayout out, String query) {
        out.removeAllViews();
        if (SettingsSearch.words(query).length == 0) {
            PUi.add(out, PUi.small(a, "输入设置名称、功能关键词或当前值，同时也会检索高级开关。"), 8);
            return;
        }
        List<View> rows = new ArrayList<>();
        List<String> titles = new ArrayList<>(), texts = new ArrayList<>();
        for (SettingsSections.Section s : SettingsSections.ALL) {
            LinearLayout page = pages.get(s.key);
            if (page == null) continue;
            for (int i = 0; i < page.getChildCount(); i++) {
                if (!(page.getChildAt(i) instanceof LinearLayout)) continue;
                LinearLayout card = (LinearLayout) page.getChildAt(i);
                for (int k = 0; k < card.getChildCount(); k++) {
                    View r = card.getChildAt(k);
                    Explained x = places.get(r);
                    if (x == null || r.getVisibility() != View.VISIBLE) continue;
                    TextView v = value(r);
                    rows.add(r);
                    titles.add(x.title);
                    texts.add(SettingsSearch.text(x.title, s.label, SettingsSections.MORE.equals(x.place.group) ? null : x.place.group, v == null ? null : v.getText()));
                }
            }
        }
        List<Integer> hits = SettingsSearch.find(titles, texts, query);
        if (!hits.isEmpty()) {
            PUi.add(out, PUi.section(a, "设置"), 12);
            LinearLayout card = PUi.add(out, PUi.listCard(a), 6);
            for (int i : hits) {
                View row = rows.get(i);
                Explained x = places.get(row);
                String where = SettingsSections.MORE.equals(x.place.group) ? x.place.section.label : x.place.section.label + "，" + x.place.group;
                PUi.Setting r = new PUi.Setting(a, "", x.title, v -> { d.dismiss(); jump(row); }).value(where).chevron(a);
                likeUpstream(r.view);
                tileIcon(r.view, iconNow(row));
                card.addView(r.view);
            }
        }
        List<AdvancedPort.Hit> adv = AdvancedPort.find(a, query);
        if (!adv.isEmpty()) {
            PUi.add(out, PUi.section(a, "高级开关"), 16);
            LinearLayout card = PUi.add(out, PUi.listCard(a), 6);
            int shown = Math.min(adv.size(), 5);
            for (int i = 0; i < shown; i++) {
                AdvancedPort.Hit h = adv.get(i);
                PUi.Setting r = new PUi.Setting(a, "", h.title, v -> { d.dismiss(); AdvancedPort.open(a, query); })
                        .value(h.tryIf.isEmpty() ? null : "适用情形：" + h.tryIf + "。").chevron(a);
                likeUpstream(r.view);
                tileIcon(r.view, "settings");
                card.addView(r.view);
            }
            if (adv.size() > shown) {
                PUi.Setting more = new PUi.Setting(a, "", "在高级开关中查看全部 " + adv.size() + " 项", v -> { d.dismiss(); AdvancedPort.open(a, query); }).chevron(a);
                likeUpstream(more.view);
                tileIcon(more.view, "search");
                card.addView(more.view);
            }
        }
        if (hits.isEmpty() && adv.isEmpty()) PUi.add(out, PUi.small(a, "没有匹配的设置项。请换个关键词或输入描述该功能的词语试试。"), 8);
    }

    private static void jump(View row) {
        Explained x = places.get(row);
        if (x == null || pane == null) return;
        show(x.place.section.key, false);
        pane.post(() -> {
            if (!row.isAttachedToWindow() || !(pane.getParent() instanceof ScrollView)) return;
            ScrollView sv = (ScrollView) pane.getParent();
            android.graphics.Rect r = new android.graphics.Rect(0, 0, row.getWidth(), row.getHeight());
            sv.offsetDescendantRectToMyCoords(row, r);
            sv.smoothScrollTo(0, Math.max(0, r.top - PUi.dp(row.getContext(), 48)));
            if (!row.isInTouchMode()) row.requestFocus();
            else flash(row);
            explainRow(row);
        });
    }

    private static void flash(View row) {
        android.content.Context c = row.getContext();
        GradientDrawable g = PUi.round((PUi.col(c, R.color.bn_banana) & 0x00FFFFFF) | 0x40000000, PUi.dp(c, 12), 0, 0);
        row.setForeground(g);
        if (!Motion.on()) { row.postDelayed(() -> { if (row.getForeground() == g) row.setForeground(null); }, 1200); return; }
        android.animation.ObjectAnimator f = android.animation.ObjectAnimator.ofInt(g, "alpha", 255, 0);
        f.setStartDelay(Motion.EMPHASIS);
        f.setDuration(Motion.EMPHASIS * 2);
        f.setInterpolator(Motion.IN);
        f.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) { if (row.getForeground() == g) row.setForeground(null); }
        });
        f.start();
    }

    private static void watchFocus(Window w) {
        try {
            java.lang.reflect.Method m = Class.forName("dev.nxnative.android.PadFocus").getDeclaredMethod("watch", Window.class);
            m.setAccessible(true);
            m.invoke(null, w);
        } catch (ReflectiveOperationException ignored) { }
    }

    private static void openDrawer(Activity a) {
        if (drawer != null && drawer.isShowing()) return;
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        int r = PUi.dp(a, 24);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PUi.col(a, R.color.bn_card));
        bg.setCornerRadii(new float[] {0, 0, r, r, r, r, 0, 0});
        bg.setStroke(PUi.dp(a, 1), PUi.col(a, R.color.bn_card_stroke));
        panel.setBackground(bg);
        panel.setPadding(PUi.dp(a, 12), PUi.dp(a, 18), PUi.dp(a, 12), PUi.dp(a, 18));
        LinearLayout h = PUi.row(a);
        h.setPadding(PUi.dp(a, 6), 0, 0, PUi.dp(a, 14));
        h.addView(Themes.badge(a, 44));
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(PUi.dp(a, 12), 0, PUi.dp(a, 8), 0);
        t.addView(PUi.text(a, "设置", 22, R.color.bn_text, 800));
        t.addView(PUi.text(a, dev.nxnative.android.BuildConfig.NX_PEANUTS_ID.isEmpty() ? "" : dev.nxnative.android.BuildConfig.NX_PEANUTS_ID, 12, R.color.bn_text_2, 400));
        h.addView(t, PUi.weight());
        ImageView close = iconButton(a, "close", R.drawable.ic_back, "关闭", v -> d.cancel());
        close.setLayoutParams(new LinearLayout.LayoutParams(PUi.dp(a, 40), PUi.dp(a, 40)));
        h.addView(close);
        panel.addView(h);
        for (SettingsSections.Section s : SettingsSections.ALL)
            PUi.add(panel, entry(a, s, true, v -> { picked(v, s.key); d.dismiss(); }), 4);
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.addView(panel, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        d.setContentView(sv);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.START | Gravity.FILL_VERTICAL);
            w.setLayout(PUi.dp(a, 300), ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.65f);
            w.getDecorView().setPadding(0, 0, 0, 0);
            Motion.drawer(d);
            watchFocus(w);
        }
        d.setOnKeyListener((x, k, e) -> {
            if (k != KeyEvent.KEYCODE_BUTTON_B) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) x.cancel();
            return true;
        });
        d.setOnDismissListener(x -> { if (drawer == d) drawer = null; });
        drawer = d;
        d.show();
    }
}
