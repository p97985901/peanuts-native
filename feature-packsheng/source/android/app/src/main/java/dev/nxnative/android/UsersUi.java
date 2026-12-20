package dev.nxnative.android;

import android.app.Activity;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.util.List;

/**
 * Settings › Users: the console's users (Users) as a list; tap one to rename it, make it the user games start with, or remove it; Add user makes a new one.
 * A game that keeps a save per user (Super Mario Bros. Wonder's save files) offers them in its user selector (UserPicker), each with a save of its own.
 */
final class UsersUi {
    private UsersUi() {}

    /** The row's value: how many users and who games start with */
    static String summary(Activity a) {
        List<Users.User> l = Users.list(a); String def = Users.defaultUid(a);
        String name = l.get(0).name; for (Users.User u : l) if (u.uid.equals(def)) name = u.name;
        return l.size() == 1 ? name : l.size() + " 位用户 · 默认以 " + name + " 启动";
    }

    static void dialog(Activity a, Runnable changed) {
        List<Users.User> l = Users.list(a); String def = Users.defaultUid(a);
        String[] items = new String[l.size()];
        for (int i = 0; i < l.size(); i++) items[i] = l.get(i).name + (l.get(i).uid.equals(def) ? "  ·  默认启动用户" : "");
        PadFocus.Builder b = new PadFocus.Builder(a);
        b.setTitle("用户档案").setItems(items, (d, w) -> user(a, l.get(w), changed)).setNegativeButton("关闭", null);
        if (l.size() < Users.MAX) b.setPositiveButton("添加用户", (d, w) -> name(a, "添加用户", "", n -> { Users.add(a, n); changed.run(); dialog(a, changed); }));
        b.show();
    }

    private static void user(Activity a, Users.User u, Runnable changed) {
        boolean first = u.uid.equals(Users.FIRST), isDef = u.uid.equals(Users.defaultUid(a));
        String[] items = first ? new String[] {"重命名", "设为默认启动用户"} : new String[] {"重命名", "设为默认启动用户", "移除"};
        new PadFocus.Builder(a).setTitle(u.name).setItems(items, (d, w) -> {
            if (w == 0) name(a, "重命名", u.name, n -> { Users.rename(a, u.uid, n); changed.run(); dialog(a, changed); });
            else if (w == 1) { if (!isDef) Users.setDefault(a, u.uid); changed.run(); dialog(a, changed); }
            else Ui.confirmDanger(a, "移除 " + u.name + "？", "游戏将不再显示此用户，但该用户的存档仍保留在设备中（位于各游戏存档目录下的 _user_" + u.uid.substring(0, 8)
                    + "…）。若以相同 ID 恢复仍可读取。", "移除", () -> { Users.remove(a, u.uid); changed.run(); dialog(a, changed); });
        }).setNegativeButton("返回", (d, w) -> dialog(a, changed)).show();
    }

    private static void name(Activity a, String title, String initial, java.util.function.Consumer<String> done) {
        EditText f = new EditText(a);
        f.setSingleLine(true); f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        f.setText(initial); f.setSelection(f.getText().length()); f.setHint("用户名");
        FrameLayout box = new FrameLayout(a);
        int p = Ui.dp(a, 20); box.setPadding(p, Ui.dp(a, 8), p, 0); box.addView(f);
        new PadFocus.Builder(a).setTitle(title).setView(box).setPositiveButton("确定", (d, w) -> {
            String n = Users.clean(f.getText().toString());
            if (n.isEmpty()) { Toast.makeText(a, "用户名不能为空", Toast.LENGTH_SHORT).show(); return; }
            done.accept(n);
        }).setNegativeButton("取消", null).show();
    }
}
