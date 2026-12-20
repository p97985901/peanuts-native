package dev.nxnative.android;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import dev.peanuts.mods.ModsTab;

/**
 * PEANUTS: the in-game panel's Mods tab (SPEC-mod-menu.md Package C; dev.peanuts.mods.ModsTab) in upstream's SidePanel, whose tabs, close and look are
 * package-private. A Peanuts Native file in upstream's launcher package, as CheatsBridge.java. SidePanel's hooks:
 * <ul>
 * <li>open: {@link #opening} gives the tabs (Performance, Display, Controls, Mods, General; Mods only when the game has cheats or mods and neither Settings ›
 *     App › Mods tab nor the game's Show in the game hides it) and the tab to open on (the last one shown, by name, kept across runs);</li>   <!-- PEANUTS: #827 -->
 * <li>build: {@link #build} builds the Mods tab when it is the one shown, and keeps which tab shows;</li>
 * <li>the Peanuts tab (InGamePeanuts, dev.peanuts.ingame.PeanutsTab) first on the rail, Performance and Display after it;</li>
 * <li>Peanuts Local: the Players tab (dev.peanuts.ingame.PlayersTab) while the run has a co-op node, or its game is one Nextendo knows (its Online card), after
 *     Mods and before Controls;</li>
 * <li>General: its cheat switches only when there is no Mods tab ({@link #shows});</li>
 * <li>padKey: Y and X on the Mods tab ({@link #padKey});</li>
 * <li>tabBar: with five tabs each as wide as its label, and the tab text fit after the bar's layout ({@link #afterLayout}).</li>
 * </ul>
 */
final class ModsPanel {
    private ModsPanel() {}

    static final String MODS = "模组", CHEATS = "金手指", PLAYERS = "玩家";
    private static final String[] BASE = {"性能", "显示", "控制", "通用"};
    private static boolean shows, opened;

    static int opening(SidePanel p, Activity a, String titleId, int tab) {
        String was = SidePanel.TAB_NAMES[Math.min(tab, SidePanel.TAB_NAMES.length - 1)];
        // The quick menu's tabs (InGamePanel, dev.peanuts.ingame.Rail): Peanuts (InGamePeanuts), Performance, Display, Cheats, Mods, Players, Controls, General (the menu's own
        // settings). Cheats and Mods each only when there is something to show (ModsTab.wanted, by half); Players while the run has Peanuts Local
        String g = a.getIntent().getStringExtra("game"), pk = a.getIntent().getStringExtra("pack");
        shows = ModsTab.wanted(a, titleId, g, pk, ModsTab.CHEATS);
        boolean mods = ModsTab.wanted(a, titleId, g, pk, ModsTab.MODS);
        java.util.List<String> names = new java.util.ArrayList<>(java.util.Arrays.asList(InGamePeanuts.TAB, "性能", "显示"));
        if (shows) names.add(CHEATS);
        if (mods) names.add(MODS);
        if (dev.peanuts.amiibo.AmiiboTab.wanted(a, titleId)) names.add(dev.peanuts.amiibo.AmiiboTab.NAME);   // PEANUTS: the amiibo tab for a game that uses amiibo (#582)
        if (dev.peanuts.local.LocalStart.on() || dev.peanuts.Bridge.localRoomSafe().present || dev.peanuts.play.PlayMode.online().offered()) names.add(PLAYERS);   // Peanuts Local: who is in the room (dev.peanuts.ingame.PlayersTab); PEANUTS: from the start, not only once the game made its node
        names.add("控制");
        names.add("通用");
        SidePanel.TAB_NAMES = names.toArray(new String[0]);
        SidePanel.TAB_PERF = names.indexOf("性能");
        SidePanel.TAB_DISPLAY = names.indexOf("显示");
        SidePanel.TAB_CONTROLS = names.indexOf("控制");
        SidePanel.TAB_GENERAL = SidePanel.TAB_NAMES.length - 1;
        String want = dev.peanuts.amiibo.AmiiboTab.openOn(opened ? was : ModsTab.lastTab(a));   // PEANUTS: amiibo
        if ("Performance".equals(want)) want = "性能";
        else if ("Display".equals(want)) want = "显示";
        else if ("Mods".equals(want)) want = MODS;
        else if ("Cheats".equals(want)) want = CHEATS;
        else if ("Players".equals(want)) want = PLAYERS;
        else if ("Controls".equals(want)) want = "控制";
        else if ("General".equals(want)) want = "通用";
        opened = true;
        for (int i = 0; i < SidePanel.TAB_NAMES.length; i++) if (SidePanel.TAB_NAMES[i].equals(want)) return i;
        return Math.min(tab, SidePanel.TAB_NAMES.length - 1);
    }

    static boolean build(SidePanel p, Activity a, LinearLayout box, int tab) {
        String name = SidePanel.TAB_NAMES[Math.min(tab, SidePanel.TAB_NAMES.length - 1)];
        ModsTab.lastTab(a, name);
        if (dev.peanuts.amiibo.AmiiboTab.NAME.equals(name)) { ModsTab.left(); dev.peanuts.amiibo.AmiiboTab.fill(a, box, host(p, a)); return true; }   // PEANUTS: the amiibo tab (#582)
        if (PLAYERS.equals(name)) { ModsTab.left(); dev.peanuts.ingame.PlayersTab.fill(a, box, v -> style(a, v), device -> InGamePanel.keys(a, device), dev.peanuts.ingame.OnlineCard.CARD); return true; }
        if (!MODS.equals(name) && !CHEATS.equals(name)) { ModsTab.left(); return InGamePeanuts.build(a, box, name); }
        ModsTab.fill(a, box, new ModsTab.Host() {
            @Override public void close() { p.close(); }
            @Override public void style(View v) { ModsPanel.style(a, v); }
            @Override public void action(String key, String label, Runnable run) { InGamePanel.action(p, key, label, run); }
        }, CHEATS.equals(name) ? ModsTab.CHEATS : ModsTab.MODS);
        return true;
    }

    private static ModsTab.Host host(SidePanel p, Activity a) {
        return new ModsTab.Host() {
            @Override public void close() { p.close(); }
            @Override public void style(View v) { ModsPanel.style(a, v); }
            @Override public void action(String key, String label, Runnable run) { InGamePanel.action(p, key, label, run); }
        };
    }

    static boolean shows() { return shows; }

    static boolean padKey(int k, View focus, int confirm) {
        if (dev.peanuts.amiibo.AmiiboTab.padKey(k, confirm)) return true;   // PEANUTS: X 移开 amiibo (#582)
        if (!shows) return false;
        boolean nintendo = confirm == KeyEvent.KEYCODE_BUTTON_B;
        int y = nintendo ? KeyEvent.KEYCODE_BUTTON_X : KeyEvent.KEYCODE_BUTTON_Y, x = nintendo ? KeyEvent.KEYCODE_BUTTON_Y : KeyEvent.KEYCODE_BUTTON_X;
        return ModsTab.padKey(k == y ? 'Y' : k == x ? 'X' : 0, focus, confirm, nintendo ? KeyEvent.KEYCODE_BUTTON_A : KeyEvent.KEYCODE_BUTTON_B);
    }

    static void afterLayout(View v, Runnable r) {
        if (v instanceof LinearLayout && SidePanel.TAB_NAMES.length > BASE.length) widths((LinearLayout) v);
        Object old = v.getTag();
        if (old instanceof View.OnLayoutChangeListener) v.removeOnLayoutChangeListener((View.OnLayoutChangeListener) old);
        View.OnLayoutChangeListener fit = new View.OnLayoutChangeListener() {
            boolean first = true;
            @Override public void onLayoutChange(View x, int l, int t, int rt, int b, int ol, int ot, int or, int ob) {
                if (!first && rt - l == or - ol) return;
                first = false;
                x.post(r);
            }
        };
        v.setTag(fit);
        v.addOnLayoutChangeListener(fit);
        v.requestLayout();
    }

    private static void widths(LinearLayout bar) {
        android.graphics.Paint p = new android.graphics.Paint();
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(16 * bar.getResources().getDisplayMetrics().scaledDensity);
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            if (!(c instanceof TextView) || !(c.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            if (lp.weight <= 0) continue;
            TextView t = (TextView) c;
            lp.weight = p.measureText(t.getText().toString()) + t.getPaddingLeft() + t.getPaddingRight();
        }
    }

    static void style(Context c, View v) {
        float dp = c.getResources().getDisplayMetrics().density;
        look(v, PanelLook.textScale(Prefs.panelText(c)), PanelLook.rowPx(Prefs.panelSize(c), dp));
        dev.peanuts.ui.PanelPolish.apply(v);
    }
    private static void look(View v, float text, int row) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (text != 1f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, t.getTextSize() * text);
            if (v instanceof Button || v instanceof CompoundButton) t.setMinHeight(row);
        } else if (v instanceof SeekBar) v.setMinimumHeight(row);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) look(((ViewGroup) v).getChildAt(i), text, row);
    }

    static void restart(Activity a) {
        Intent again = new Intent(a.getIntent()).setClass(a, a.getClass()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(a, 4711, again, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT);
        AlarmManager am = (AlarmManager) a.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.set(AlarmManager.ELAPSED_REALTIME, android.os.SystemClock.elapsedRealtime() + 800, pi);
        Native.note("restarted by the user (the in-game panel's Mods tab)");
        ExitWatch.stopped();
        dev.peanuts.online.OnlineBeat.end(a);   // PEANUTS: the kill skips onDestroy, so the online start's end goes to Nextendo here
        dev.peanuts.launch.PlayTime.stopped(a);   // PEANUTS: the kill skips onDestroy, so the play time and Last run are written here
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
