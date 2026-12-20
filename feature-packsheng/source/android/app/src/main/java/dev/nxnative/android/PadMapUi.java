package dev.nxnative.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/**
 * 按键映射编辑器（PadMap）。
 */
final class PadMapUi {
    private PadMapUi() {}

    /** 设置 › 控制 › 按键映射：全局默认映射 */
    static void forDefault(Activity a, Runnable done) {
        edit(a, "按键映射", "适用于所有未单独配置映射的游戏，将在下次启动时生效。", Prefs.padMap(a), 0,
                spec -> { Prefs.padMapDefault(a, spec); done.run(); }, "恢复默认", () -> { Prefs.padMapReset(a); done.run(); });
    }

    /** 游戏设置 › 按键映射：当前游戏独立映射 */
    static void forGame(Activity a, Game g, Runnable done) {
        String id = g.titleId;
        edit(a, "按键映射 · " + g.name, "仅对 " + g.name + " 生效，下次启动游戏后应用。“恢复默认”将沿用全局设置中的按键映射。", Prefs.padMap(a, id),
                0, spec -> { Prefs.padMap(a, id, spec); done.run(); }, "恢复默认", () -> { Prefs.padMap(a, id, null); done.run(); });
    }

    /** 设置行显示的当前值 */
    static String label(Activity a, String titleId) {
        if (titleId == null) return PadMap.summary(Prefs.padMap(a));
        return PadMap.gameLabel(Prefs.ownPadMap(a, titleId), Prefs.padMap(a, titleId));
    }

    private static void edit(Activity a, String title, String note, String spec, int labelled, Consumer<String> save, String resetName, Runnable reset) {
        PadMap m = PadMap.parse(spec, labelled);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, note + " 点击某一个 Switch 按键，然后按下手柄上对应的按键即可绑定。"));
        Ui.Setting[] rows = new Ui.Setting[PadMap.SWITCH.length];
        Runnable refresh = () -> { for (int sw : PadMap.EDIT_ORDER) rows[sw].value("手柄按键：" + m.pressedBy(sw)); };
        for (int sw : PadMap.EDIT_ORDER) {
            rows[sw] = new Ui.Setting(a, "🎮", "Switch " + PadMap.SWITCH_NAMES[sw], v -> capture(a, sw, src -> { m.assign(src, sw); refresh.run(); })).chevron(a);
            Ui.add(box, rows[sw].view, 0);
        }
        refresh.run();
        Ui.sheet(a, title, box).setPositiveButton("保存", (x, w) -> save.accept(m.edited() ? m.spec() : ""))
                .setNeutralButton(resetName, (x, w) -> reset.run()).setNegativeButton("取消", null).show();
    }

    private static void capture(Activity a, int sw, java.util.function.IntConsumer picked) {
        FrameLayout f = new FrameLayout(a);
        TextView t = Ui.small(a, "请按下手柄上要映射为 Switch " + PadMap.SWITCH_NAMES[sw] + " 的按键。");
        t.setTextSize(16);
        f.addView(t);
        f.setFocusable(true);
        f.setFocusableInTouchMode(true);
        AlertDialog d = Ui.sheet(a, "Switch " + PadMap.SWITCH_NAMES[sw], f).setNegativeButton("取消", null).create();
        boolean[] done = {false};
        java.util.function.IntConsumer take = src -> {
            if (done[0] || src < 0) return;
            done[0] = true;
            picked.accept(src);
            d.dismiss();
        };
        d.setOnKeyListener((x, code, e) -> {
            int src = PadMap.sourceOfKey(code);
            if (src < 0) return false;
            if (e.getAction() == KeyEvent.ACTION_UP) take.accept(src);
            return true;
        });
        f.setOnGenericMotionListener((v, e) -> {
            if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK || e.getAction() != MotionEvent.ACTION_MOVE) return false;
            if (Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f) take.accept(PadMap.source("BUTTON_L2"));
            else if (Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f) take.accept(PadMap.source("BUTTON_R2"));
            else if (e.getAxisValue(MotionEvent.AXIS_HAT_X) < -0.5f) take.accept(PadMap.source("DPAD_LEFT"));
            else if (e.getAxisValue(MotionEvent.AXIS_HAT_X) > 0.5f) take.accept(PadMap.source("DPAD_RIGHT"));
            else if (e.getAxisValue(MotionEvent.AXIS_HAT_Y) < -0.5f) take.accept(PadMap.source("DPAD_UP"));
            else if (e.getAxisValue(MotionEvent.AXIS_HAT_Y) > 0.5f) take.accept(PadMap.source("DPAD_DOWN"));
            return true;
        });
        d.setOnShowListener(x -> f.requestFocus());
        d.show();
    }
}
