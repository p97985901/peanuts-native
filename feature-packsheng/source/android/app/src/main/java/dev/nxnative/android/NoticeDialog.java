package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * PEANUTS: 后台公告的三种弹窗 (0.1.24, 0.1.26 换应用主题): a PadFocus/AlertDialog on Theme.Banana.Dialog — the rounded
 * cream card by day, the warm roasted-peel card at night, the theme's gold borderless buttons, every color from
 * R.color.bn_* (no hand-picked values). The server's HTML rides in a WebView (scripts off, a transparent background
 * so the card shows through, height fitted to the screen); the update prompt shows a version pill and its note. The
 * maintenance page's block flag (0.1.26): blocked cannot be dismissed and back (or the controller's B) exits the app;
 * without it the page closes like any notice.
 */
final class NoticeDialog {
    private NoticeDialog() {}

    /** kind: 1 the maintenance page, 2 the update prompt, 3 the announcement (NoticeFlow.pick's order) */
    static void show(Activity a, NoticeFlow.Cfg cfg, int kind) {
        if (a == null || a.isFinishing() || a.isDestroyed()) return;
        boolean force = kind == 2 && cfg.updateForce;
        boolean block = kind == 1 && cfg.maintBlock;

        PadFocus.Builder b = new PadFocus.Builder(a);
        b.setTitle(title(a, cfg, kind));

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(a, 20);
        box.setPadding(pad, Ui.dp(a, 8), pad, 0);
        box.addView(line(a, 0));   // under the title: the alert draws the title, this view and its buttons itself

        View body;
        if (kind == 2) {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            if (!cfg.updateVersion.isEmpty()) {
                TextView pill = Ui.text(a, "v" + cfg.updateVersion, 13, R.color.bn_accent, 700);
                pill.setBackground(Ui.round(Ui.col(a, R.color.bn_tint), Ui.dp(a, 999), 0, 0));
                pill.setPadding(Ui.dp(a, 12), Ui.dp(a, 4), Ui.dp(a, 12), Ui.dp(a, 4));
                col.addView(pill, Ui.wrap());
            }
            TextView t = Ui.text(a, TextUtils.isEmpty(cfg.updateNote) ? "后台已开启更新提示。" : cfg.updateNote,
                    14, R.color.bn_text_2, 400);
            LinearLayout.LayoutParams tlp = Ui.fill();
            tlp.topMargin = Ui.dp(a, 10);
            col.addView(t, tlp);
            body = col;
        } else {
            body = html(a, kind == 1 ? cfg.maintHtml : cfg.html);
        }
        LinearLayout.LayoutParams blp = Ui.fill();
        blp.topMargin = Ui.dp(a, 12);
        box.addView(body, blp);
        box.addView(line(a, Ui.dp(a, 14)));   // above the theme's button bar
        b.setView(box);

        if (kind == 1) {
            b.setPositiveButton("我已知悉，退出应用", (dd, w) -> a.finishAffinity());
        } else if (kind == 2) {
            if (!force) b.setNegativeButton("稍后", null);
            if (force) b.setPositiveButton("去更新", (dd, w) -> openUpdate(a, cfg));
            else b.setPositiveButton("去更新", null);   // replaced after show: without a browser the prompt stays
        } else {
            b.setPositiveButton("知道了", null);
        }

        AlertDialog d = b.create();
        // as in 0.1.24: the announcement only leaves through its button, the update prompt only when it is not
        // forced, the maintenance page closes freely — unless the block flag is on, where back/B exits the app
        d.setCancelable(kind == 1 ? !block : kind == 2 && !force);
        if (block) d.setOnKeyListener((di, k, e) -> {   // replaces PadFocus's listener: nothing cancels here
            if (k == KeyEvent.KEYCODE_BACK || PadFocus.isBack(k)) {
                if (e.getAction() == KeyEvent.ACTION_UP) a.finishAffinity();
                return true;
            }
            return false;
        });
        d.show();
        if (kind == 2 && !force) d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> openUpdate(a, cfg));
    }

    /** The update's download page: the prompt stays up when there is no browser to open it with */
    private static void openUpdate(Activity a, NoticeFlow.Cfg cfg) {
        if (TextUtils.isEmpty(cfg.updateUrl)) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(cfg.updateUrl)));
        } catch (Exception ignored) { /* no browser: the prompt stays, the server's note still says what is new */ }
    }

    /** The title: the server's own for the announcement, a warning dot on the maintenance page, plain words (no
     * emoji: each device draws those differently) */
    private static CharSequence title(Activity a, NoticeFlow.Cfg cfg, int kind) {
        String text = kind == 1 ? "停止维护" : kind == 2 ? "发现新版本"
                : TextUtils.isEmpty(cfg.title) ? "公告" : cfg.title;
        if (kind != 1) return text;
        SpannableStringBuilder s = new SpannableStringBuilder("● ").append(text);
        s.setSpan(new ForegroundColorSpan(Ui.col(a, R.color.bn_danger)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** The hairline under the title and above the buttons, the card's own edge colour */
    private static View line(Activity a, int topMargin) {
        View v = new View(a);
        v.setBackgroundColor(Ui.col(a, R.color.bn_card_stroke));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 1));
        lp.topMargin = topMargin;
        v.setLayoutParams(lp);
        return v;
    }

    /** The server's HTML in a WebView on the card (transparent: the card's colour shows through in both modes); its
     * text, tags stripped, where there is no WebView */
    private static View html(Activity a, String html) {
        try {
            WebView w = new WebView(a);
            WebSettings s = w.getSettings();
            s.setJavaScriptEnabled(false);   // the announcement is markup and pictures, never scripts
            s.setDomStorageEnabled(false);
            s.setLoadWithOverviewMode(true);
            s.setUseWideViewPort(true);
            w.setBackgroundColor(Color.TRANSPARENT);
            w.loadDataWithBaseURL(null, html == null ? "" : html, "text/html", "utf-8", null);
            int screenH = a.getResources().getDisplayMetrics().heightPixels;
            int h = Math.max(Ui.dp(a, 260), Math.min(Math.round(screenH * 0.5f), Ui.dp(a, 420)));
            LinearLayout wrap = new LinearLayout(a);
            wrap.addView(w, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));
            return wrap;
        } catch (Throwable noWebView) {   // a ROM without the webview: the words still show
            TextView t = Ui.text(a, html == null ? "" : html.replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim(),
                    14, R.color.bn_text_2, 400);
            t.setPadding(0, Ui.dp(a, 10), 0, 0);
            return t;
        }
    }
}
