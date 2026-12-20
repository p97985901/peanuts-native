package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.widget.Toast;

import dev.peanuts.PeanutsPrefs;

/**
 * 快捷菜单快捷键设置（设置 › 控制 › 手柄 › 快捷菜单按键）。
 * 请勿在本文件字符串中添加 —、–、·、 • 、...、…、! 或 emoji（test_ingame_menus.py 校验规则）。
 */
public final class QuickButton {
    private QuickButton() {}

    public static int key(Context c) { return PeanutsPrefs.quickKey(c); }

    public static String label(Context c) {
        int k = key(c);
        return k == 0 ? "未设置：长按 Home 键（AYN Thor 为返回键）呼出快捷菜单" : "游戏内呼出快捷菜单：" + name(k);
    }

    public static String name(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_BUTTON_A: return "A";
            case KeyEvent.KEYCODE_BUTTON_B: return "B";
            case KeyEvent.KEYCODE_BUTTON_X: return "X";
            case KeyEvent.KEYCODE_BUTTON_Y: return "Y";
            case KeyEvent.KEYCODE_BUTTON_L1: return "L";
            case KeyEvent.KEYCODE_BUTTON_R1: return "R";
            case KeyEvent.KEYCODE_BUTTON_L2: return "ZL";
            case KeyEvent.KEYCODE_BUTTON_R2: return "ZR";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "左摇杆按下";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "右摇杆按下";
            case KeyEvent.KEYCODE_BUTTON_START: return "+ (Start)";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "− (Select)";
            case KeyEvent.KEYCODE_BUTTON_C: return "C";
            case KeyEvent.KEYCODE_BUTTON_Z: return "Z";
            case KeyEvent.KEYCODE_DPAD_UP: return "十字键上";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "十字键下";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "十字键左";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "十字键右";
            case KeyEvent.KEYCODE_DPAD_CENTER: return "十字键中";
            default:
                if (k >= KeyEvent.KEYCODE_BUTTON_1 && k <= KeyEvent.KEYCODE_BUTTON_16) return "按键 " + (k - KeyEvent.KEYCODE_BUTTON_1 + 1);
                String s = KeyEvent.keyCodeToString(k).replace("KEYCODE_", "").replace("BUTTON_", "").replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
                return s.isEmpty() ? "按键 " + k : Character.toUpperCase(s.charAt(0)) + s.substring(1);
        }
    }

    static boolean games(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_BUTTON_B: case KeyEvent.KEYCODE_BUTTON_X: case KeyEvent.KEYCODE_BUTTON_Y:
            case KeyEvent.KEYCODE_BUTTON_L1: case KeyEvent.KEYCODE_BUTTON_R1: case KeyEvent.KEYCODE_BUTTON_L2: case KeyEvent.KEYCODE_BUTTON_R2:
            case KeyEvent.KEYCODE_BUTTON_THUMBL: case KeyEvent.KEYCODE_BUTTON_THUMBR: case KeyEvent.KEYCODE_BUTTON_START: case KeyEvent.KEYCODE_BUTTON_SELECT:
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return true;
            default:
                return false;
        }
    }

    public static boolean moves(int k) {
        return games(k) && k != KeyEvent.KEYCODE_BUTTON_L2 && k != KeyEvent.KEYCODE_BUTTON_R2 && k != KeyEvent.KEYCODE_BUTTON_THUMBL && k != KeyEvent.KEYCODE_BUTTON_THUMBR;
    }

    static String refused(int k) {
        if (k == KeyEvent.KEYCODE_BUTTON_MODE) return "Home 键已用于短按打开游戏菜单、长按打开快捷菜单。";
        if (k == KeyEvent.KEYCODE_HOME || k == KeyEvent.KEYCODE_APP_SWITCH || k == KeyEvent.KEYCODE_POWER) return "Android 系统保留了该按键。";
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE) return "该按键用于调节音量。";
        return null;
    }

    public static boolean fromController(KeyEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return true;
        InputDevice d = e.getDevice();
        return d != null && !d.isVirtual() && (d.supportsSource(InputDevice.SOURCE_GAMEPAD) || d.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    public static void row(Activity a, Runnable done) {
        int k = key(a);
        if (k == 0) { setUp(a, done); return; }
        new AlertDialog.Builder(a)
                .setTitle("快捷菜单按键：" + name(k))
                .setItems(new CharSequence[] {"更换按键", "取消设置"}, (d, w) -> {
                    if (w == 0) setUp(a, done);
                    else { PeanutsPrefs.quickKey(a, 0); if (done != null) done.run(); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    public static void setUp(Activity a, Runnable done) {
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle("请按下按键")
                .setMessage("请按下你想用于在游戏内打开快捷菜单的手柄按键。按返回键可取消。")
                .setNegativeButton("取消", null)
                .create();
        d.setOnKeyListener((dlg, k, e) -> {
            if (k == KeyEvent.KEYCODE_BACK || !fromController(e)) return false;
            if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return true;
            String no = refused(k);
            if (no != null) { d.setMessage(no + " 请按其他按键，或按返回键取消。"); return true; }
            d.dismiss();
            if (games(k)) warn(a, k, done); else take(a, k, done);
            return true;
        });
        d.show();
    }

    private static void warn(Activity a, int k, Runnable done) {
        new AlertDialog.Builder(a)
                .setTitle(name(k) + " 是游戏常用按键")
                .setMessage("将它设为快捷菜单按键后，游戏内将不再响应此按键原本的功能。建议改用游戏未占用的按键（如手柄背键）。")
                .setPositiveButton("仍然使用", (x, w) -> take(a, k, done))
                .setNegativeButton("改选其他按键", (x, w) -> setUp(a, done))
                .show();
    }

    private static void take(Activity a, int k, Runnable done) {
        PeanutsPrefs.quickKey(a, k);
        Toast.makeText(a, "已设置通过 " + name(k) + " 呼出快捷菜单", Toast.LENGTH_SHORT).show();
        if (done != null) done.run();
    }
}
