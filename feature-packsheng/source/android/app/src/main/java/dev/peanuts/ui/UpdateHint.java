package dev.peanuts.ui;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import dev.nxnative.android.R;
import dev.peanuts.update.Offer;
import dev.peanuts.update.Problem;
import dev.peanuts.update.Updates;

/** A newer version of the app on Home (a button in its header, its caption says where the download is) and in Settings (App › Updates › App update) */
final class UpdateHint {
    private UpdateHint() {}

    /** Runs now and at every change of the update while v is in a window */
    static void follow(View v, Runnable r) {
        r.run();
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { Updates.listen(r); r.run(); }
            @Override public void onViewDetachedFromWindow(View x) { Updates.unlisten(r); }
        });
    }

    /** Home's button: hidden while there is nothing newer or the player skipped it; space lays the header out again when it comes or goes */
    static View button(Activity a, Runnable space) {
        View b = Library.headerAction(a, R.drawable.ic_build, "更新", "更新", null, Haptics.on(Haptics.Word.CLICK, v -> UpdatePage.open(a)));
        ImageView icon = (ImageView) ((ViewGroup) b).getChildAt(0);
        TextView caption = (TextView) ((ViewGroup) b).getChildAt(1);
        Drawable d = Icons.get(a, "download", Icons.Ink.NORMAL);
        if (d != null) icon.setImageDrawable(d);
        follow(b, () -> {
            int was = b.getVisibility();
            b.setVisibility(Updates.hint(a) ? View.VISIBLE : View.GONE);
            Offer o = Updates.offer();
            if (o != null) {
                caption.setText(word());
                icon.setContentDescription("更新 " + o.version + "。" + line());
            }
            if (was != b.getVisibility()) space.run();
        });
        b.post(space);   // beside the header's other buttons, once they are there
        return b;
    }

    private static String word() {
        switch (Updates.phase()) {
            case RUNNING: return Updates.done() * 100 / Math.max(1, Updates.total()) + "%";
            case PAUSED: return "已暂停";
            case READY: case INSTALLING: return "安装";
            default: return "更新";
        }
    }

    /** Where the update is, as a row's value */
    static String line() {
        Offer o = Updates.offer();
        if (o == null) return "";
        String v = "版本 " + o.version + (o.beta ? "（测试版）" : ""), part = Math.round(Updates.done() / 1048576.0) + " / " + Problem.mb(Updates.total());
        switch (Updates.phase()) {
            case RUNNING: return v + "，正在下载，" + part;
            case PAUSED: return v + "，已暂停（" + part + "）";
            case READY: return v + " 已下载完成，可进行安装";
            case INSTALLING: return v + " 正在安装";
            case FAILED: return v + "。" + Updates.problem().why.title;
            default: return v + " 可用，" + Problem.mb(o.apk.size);
        }
    }
}
