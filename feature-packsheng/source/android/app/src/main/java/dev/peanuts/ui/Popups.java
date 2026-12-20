package dev.peanuts.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import dev.peanuts.ingame.Look;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 游戏内与应用界面的非打扰式弹窗通知卡片（队列规则见 PopupQueue）。
 */
public final class Popups {
    private Popups() {}

    public static void info(Activity a, String text, String key) { show(a, PopupQueue.Kind.INFO, text, key); }

    public static void success(Activity a, String text, String key) { show(a, PopupQueue.Kind.SUCCESS, text, key); }

    public static void warning(Activity a, String text, String key) { show(a, PopupQueue.Kind.WARNING, text, key); }

    static final String[] PLACES = {"顶部居中", "左上角", "右上角", "左下角", "底部居中", "右下角"};
    private static final int[] GRAVITY = {Gravity.TOP | Gravity.CENTER_HORIZONTAL, Gravity.TOP | Gravity.LEFT, Gravity.TOP | Gravity.RIGHT,
            Gravity.BOTTOM | Gravity.LEFT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, Gravity.BOTTOM | Gravity.RIGHT};

    private enum Edge { TOP, LEFT, BOTTOM, RIGHT }

    private static final Edge[] EDGE = {Edge.TOP, Edge.TOP, Edge.TOP, Edge.LEFT, Edge.BOTTOM, Edge.RIGHT};
    static final String[] TIMES = {"2 秒", "3 秒", "5 秒", "8 秒"};
    private static final int[] SECONDS = {2, 3, 5, 8};
    static final String[] SIZES = {"小", "标准", "大"};
    private static final float[] SP = {12, 14, 17};
    static final String[] AT_ONCE = {"最多 4 条", "最多 2 条", "每次 1 条"};
    private static final int[] MAX = {PopupQueue.ON_SCREEN, 2, 1};

    @SuppressWarnings("deprecation")
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("peanuts", Context.MODE_MULTI_PROCESS);
    }

    private static int pick(Context c, String key, int n, int deflt) {
        int i = prefs(c).getInt(key, deflt);
        return i >= 0 && i < n ? i : deflt;
    }

    /** 设置 › 应用 › 弹窗通知 中的配置项（行标题须与 SettingsSections 一致） */
    public static void rows(Activity a, LinearLayout card) {
        toggle(a, card, "弹窗通知", "popups_on", "在游戏上层显示的简短提示，例如隐藏或显示副屏时的状态通知。");
        choice(a, card, "弹窗位置", "popups_place", PLACES, 0);
        choice(a, card, "弹窗停留时间", "popups_time", TIMES, 1);
        choice(a, card, "弹窗大小", "popups_size", SIZES, 1);
        choice(a, card, "同时显示数量", "popups_at_once", AT_ONCE, 0);
        toggle(a, card, "弹窗音效", "popups_sound", "开启“界面音效”时，弹窗出现播放柔和提示音。");
    }

    private static void toggle(Activity a, LinearLayout card, String title, String key, String line) {
        PUi.Setting r = new PUi.Setting(a, "", title, null).value(line)
                .toggle(a, prefs(a).getBoolean(key, true), (b, on) -> { Feel.toggled(b, on); prefs(a).edit().putBoolean(key, on).apply(); if (on) sample(a); });
        r.view.setOnClickListener(v -> r.toggle.toggle());
        card.addView(r.view);
    }

    private static void choice(Activity a, LinearLayout card, String title, String key, String[] words, int deflt) {
        PUi.Setting r = new PUi.Setting(a, "", title, null).chevron(a).value(words[pick(a, key, words.length, deflt)]);
        r.view.setOnClickListener(Haptics.on(Haptics.Word.TICK, v -> new AlertDialog.Builder(a).setTitle(title)
                .setSingleChoiceItems(words, pick(a, key, words.length, deflt), (d, w) -> {
                    prefs(a).edit().putInt(key, w).apply();
                    r.value(words[w]);
                    d.dismiss();
                    sample(a);
                })
                .setNegativeButton("取消", null)
                .show()));
        card.addView(r.view);
    }

    private static void sample(Activity a) {
        if (now != null) now.clear();
        info(a, "弹窗提示显示效果预览", "sample");
    }

    private static final int[] TINT = {Look.YELLOW, 0xFF81C995, Look.BAD};
    private static final DecelerateInterpolator OUT = new DecelerateInterpolator(1f);
    private static final Path RING = new Path();
    static {
        RING.setFillType(Path.FillType.EVEN_ODD);
        RING.addCircle(32, 32, 16, Path.Direction.CW);
        RING.addCircle(32, 32, 13.09f, Path.Direction.CW);
    }

    private static Screen now;

    private static void show(Activity a, PopupQueue.Kind kind, String text, String key) {
        if (a == null || text == null || text.isEmpty()) return;
        if (Looper.myLooper() != Looper.getMainLooper()) { a.runOnUiThread(() -> show(a, kind, text, key)); return; }
        if (a.isFinishing() || a.isDestroyed() || !prefs(a).getBoolean("popups_on", true)) return;
        if (now != null && (now.a != a || now.layer.getParent() == null)) now.clear();
        if (now == null) {
            ViewGroup content = a.findViewById(android.R.id.content);
            if (content == null) return;
            now = new Screen(a, content);
        }
        int ms = SECONDS[pick(a, "popups_time", SECONDS.length, 1)] * 1000;
        AccessibilityManager am = a.getSystemService(AccessibilityManager.class);
        if (am != null) ms = am.getRecommendedTimeoutMillis(ms, AccessibilityManager.FLAG_CONTENT_TEXT);
        PopupQueue.Item same = now.q.push(kind, text, key, ms, SystemClock.uptimeMillis());
        Card c = same == null ? null : now.cards.get(same);
        if (c != null) c.retext();
        now.pump();
    }

    private static Runnable after(int n, Runnable r) {
        int[] left = {n};
        return () -> { if (--left[0] == 0) r.run(); };
    }

    private static final class Screen {
        final Activity a;
        final FrameLayout layer;
        final PopupQueue q = new PopupQueue();
        final Map<PopupQueue.Item, Card> cards = new HashMap<>();
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable pump = this::pump;
        final List<Runnable> afterMove = new ArrayList<>();
        ValueAnimator move;
        final int gravity, max, dir;
        final Edge edge;
        final boolean across;
        final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        final float L, one, two, line, lead, gap, margin, side, drop, radius;

        Screen(Activity a, ViewGroup content) {
            this.a = a;
            int place = pick(a, "popups_place", PLACES.length, 0);
            gravity = GRAVITY[place];
            edge = EDGE[place];
            across = edge == Edge.TOP || edge == Edge.BOTTOM;
            dir = place < 3 ? 1 : -1;
            max = MAX[pick(a, "popups_at_once", MAX.length, 0)];
            paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SP[pick(a, "popups_size", SP.length, 1)], a.getResources().getDisplayMetrics()));
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
            paint.setColor(Look.TEXT);
            L = paint.getFontSpacing();
            one = Math.round(L * 1.92f);
            two = Math.round(L * 3.84f);
            line = Math.max(1, Math.round(L * 0.12f));
            lead = edge == Edge.LEFT ? L * 0.384f : L * 0.3f;
            gap = Math.max(1, Math.round(a.getResources().getDisplayMetrics().density * 2));
            margin = L * 2.67f;
            side = L * 0.56f;
            drop = L * 0.96f;
            radius = L * 0.4f;
            layer = new FrameLayout(a);
            content.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        float room(boolean twoLines) {
            View p = (View) layer.getParent();
            int w = p != null && p.getWidth() > 0 ? p.getWidth() : a.getResources().getDisplayMetrics().widthPixels;
            return w - 2 * side - start(twoLines) - end(twoLines);
        }

        float start(boolean twoLines) { return lead + L * (twoLines ? 3.886f : 2.066f); }

        float end(boolean twoLines) { return L * (twoLines ? 1.17f : 1.07f) + (edge == Edge.RIGHT ? line : 0); }

        void pump() {
            if (now != this) return;
            h.removeCallbacks(pump);
            if (a.isDestroyed() || layer.getParent() == null) { clear(); return; }
            PopupQueue.Step s = q.next(SystemClock.uptimeMillis(), max);
            if (s != null) { if (s.in) enter(s.item); else leave(s.item); return; }
            if (q.moving()) return;
            if (q.idle()) { clear(); return; }
            long w = q.wake();
            if (w != Long.MAX_VALUE) h.postAtTime(pump, w);
        }

        void settle() { q.still(); pump(); }

        void enter(PopupQueue.Item it) {
            Card c = new Card(this, it);
            cards.put(it, c);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
            WindowInsets wi = ((View) layer.getParent()).getRootWindowInsets();
            DisplayCutout cut = wi == null ? null : wi.getDisplayCutout();
            lp.topMargin = Math.round(Math.max(margin, cut == null ? 0 : cut.getSafeInsetTop() + side));
            lp.bottomMargin = Math.round(Math.max(margin, cut == null ? 0 : cut.getSafeInsetBottom() + side));
            lp.leftMargin = Math.round(Math.max(side, cut == null ? 0 : cut.getSafeInsetLeft() + side));
            lp.rightMargin = Math.round(Math.max(side, cut == null ? 0 : cut.getSafeInsetRight() + side));
            Runnable done = after(2, this::settle);
            switch (edge) {
                case TOP: c.setTranslationY(-(lp.topMargin + c.h)); done.run(); break;
                case BOTTOM: c.setTranslationY(lp.bottomMargin + c.h); done.run(); break;
                case LEFT: c.setTranslationX(-(lp.leftMargin + c.w)); break;
                case RIGHT: c.setTranslationX(lp.rightMargin + c.w); break;
            }
            layer.addView(c, lp);
            layer.bringToFront();
            if (!across) c.animate().translationX(0).setDuration(PopupQueue.MOVE_MS).setInterpolator(OUT).withEndAction(done);
            c.post(() -> c.setContentDescription(it.text));
            relayout(done);
            if (prefs(a).getBoolean("popups_sound", true)) { Sounds.refresh(a); Sounds.play(a, UiTones.OPEN); }
        }

        void leave(PopupQueue.Item it) {
            Card c = cards.get(it);
            Runnable gone = () -> {
                if (c != null) layer.removeView(c);
                cards.remove(it);
                q.gone(it);
                relayout(this::settle);
            };
            if (c == null) { gone.run(); return; }
            float dx = edge == Edge.LEFT ? -drop : edge == Edge.RIGHT ? drop : 0, dy = edge == Edge.TOP ? -drop : edge == Edge.BOTTOM ? drop : 0;
            c.animate().translationXBy(dx).translationYBy(dy).alpha(0f).setDuration(PopupQueue.MOVE_MS).setInterpolator(OUT).withEndAction(gone);
        }

        void relayout(Runnable done) {
            if (done != null) afterMove.add(done);
            if (move != null) { move.removeAllListeners(); move.cancel(); move = null; }
            List<Card> cs = new ArrayList<>();
            List<float[]> ys = new ArrayList<>();
            boolean moves = false;
            for (PopupQueue.Item i : q.shown()) {
                Card c = cards.get(i);
                if (c == null || i.leaving()) continue;
                float to = dir * q.offset(i, x -> cards.containsKey(x) ? cards.get(x).th : one, gap);
                cs.add(c);
                ys.add(new float[] {c.getTranslationY(), to});
                moves |= c.getTranslationY() != to;
            }
            if (!moves) { h.post(this::moved); return; }
            move = ValueAnimator.ofFloat(0f, 1f).setDuration(PopupQueue.MOVE_MS);
            move.setInterpolator(OUT);
            move.addUpdateListener(v -> {
                float f = (float) v.getAnimatedValue();
                for (int k = 0; k < cs.size(); k++) cs.get(k).setTranslationY(ys.get(k)[0] + (ys.get(k)[1] - ys.get(k)[0]) * f);
            });
            move.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator x) { move = null; moved(); }
            });
            move.start();
        }

        void moved() {
            if (move != null) return;
            List<Runnable> run = new ArrayList<>(afterMove);
            afterMove.clear();
            for (Runnable r : run) r.run();
        }

        void clear() {
            h.removeCallbacksAndMessages(null);
            if (move != null) { move.removeAllListeners(); move.cancel(); move = null; }
            for (Card c : cards.values()) c.animate().cancel();
            ViewGroup p = (ViewGroup) layer.getParent();
            if (p != null) p.removeView(layer);
            if (now == this) now = null;
        }
    }

    private static final class Card extends View {
        final Screen s;
        final PopupQueue.Item item;
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        StaticLayout text, old;
        int w, h, tw, th;
        float swap = 1;
        ValueAnimator grow;

        Card(Screen s, PopupQueue.Item item) {
            super(s.a);
            this.s = s;
            this.item = item;
            text = lay(item.text);
            w = tw = width(text);
            h = th = height(text);
            setFocusable(false);
            setClickable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        }

        StaticLayout lay(String t) {
            String wrapped = PopupQueue.wrap(t, s.room(false), x -> s.paint.measureText(x));
            boolean twoLines = wrapped.indexOf('\n') >= 0 || s.paint.measureText(wrapped) > s.room(false);
            int room = (int) Math.max(1, s.room(twoLines));
            return StaticLayout.Builder.obtain(wrapped, 0, wrapped.length(), s.paint, room)
                    .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build();
        }

        static boolean twoLines(StaticLayout l) { return l.getLineCount() > 1; }

        int width(StaticLayout l) {
            float most = 0;
            for (int i = 0; i < l.getLineCount(); i++) most = Math.max(most, l.getLineWidth(i));
            return (int) Math.ceil(s.start(twoLines(l)) + most + s.end(twoLines(l)));
        }

        int height(StaticLayout l) { return (int) ((twoLines(l) ? s.two : s.one) + (s.across ? s.line : 0)); }

        void retext() {
            if (grow != null) { grow.removeAllListeners(); grow.cancel(); }
            old = text;
            text = lay(item.text);
            int fw = w, fh = h;
            tw = width(text);
            th = height(text);
            grow = ValueAnimator.ofFloat(0f, 1f).setDuration(PopupQueue.MOVE_MS);
            grow.setInterpolator(OUT);
            grow.addUpdateListener(v -> {
                swap = (float) v.getAnimatedValue();
                w = Math.round(fw + (tw - fw) * swap);
                h = Math.round(fh + (th - fh) * swap);
                requestLayout();
                invalidate();
            });
            grow.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator x) { old = null; swap = 1; grow = null; invalidate(); }
            });
            grow.start();
            setContentDescription(item.text);
            s.relayout(null);
        }

        @Override protected void onMeasure(int wSpec, int hSpec) { setMeasuredDimension(w, h); }

        @Override protected void onDraw(Canvas c) {
            int tint = TINT[item.kind.ordinal()];
            float r = s.radius, ln = s.line;
            float top = s.edge == Edge.TOP ? ln : 0, base = h - (s.across ? ln : 0);
            fill.setColor(Look.SHEET);
            c.drawRoundRect(0, 0, w, h, r, r, fill);
            c.save();
            switch (s.edge) {
                case TOP: c.clipRect(0, 0, w, ln); break;
                case BOTTOM: c.clipRect(0, h - ln, w, h); break;
                case LEFT: c.clipRect(0, 0, ln, h); break;
                case RIGHT: c.clipRect(w - ln, 0, w, h); break;
            }
            fill.setColor(tint);
            c.drawRoundRect(0, 0, w, h, r, r, fill);
            c.restore();
            c.save();
            c.translate(s.lead, top);
            c.scale(base / 64f, base / 64f);
            if (item.kind == PopupQueue.Kind.WARNING) c.rotate(180, 32, 32);
            c.drawPath(RING, fill);
            c.drawRect(30, 30, 34, 40, fill);
            c.drawRect(30, 24, 34, 28, fill);
            c.restore();
            c.save();
            c.clipRect(s.edge == Edge.LEFT ? ln : 0, top, w - (s.edge == Edge.RIGHT ? ln : 0), top + base);
            if (old != null) drawText(c, old, top, base, swap * base / 2f, 1 - swap);
            drawText(c, text, top, base, (swap - 1) * base / 2f, swap);
            c.restore();
        }

        private void drawText(Canvas c, StaticLayout l, float top, float base, float dy, float alpha) {
            c.save();
            c.translate(s.start(twoLines(l)), top + (base - l.getHeight()) / 2f + dy);
            s.paint.setAlpha(Math.round(255 * alpha));
            l.draw(c);
            s.paint.setAlpha(255);
            c.restore();
        }
    }
}
