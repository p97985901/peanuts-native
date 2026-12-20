package dev.nxnative.android;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.util.Collections;
import java.util.List;

/** Opt-in phone-to-PC Link Play. Applied at the next start, before the game's typed environment lines (which win). */
final class LinkPlay {
    private LinkPlay() {}
    static boolean has(String titleId) { Profile p = Profile.of(titleId); return p != null && p.linkPlay; }

    private static SharedPreferences p(Context c) { return Prefs.of(c); }
    private static String k(String key, String id) { return Prefs.gameKey("lp_" + key, id); }
    private static String get(Context c, String key, String id) { return p(c).getString(k(key, id), ""); }

    static String mode(Context c, String id) { return "visit".equals(get(c, "mode", id)) ? "visit" : "off"; }

    // Preserve the join details from earlier test builds without shipping a list of private peers.
    private static String room(Context c, String id) {
        if (p(c).contains(k("room", id))) return get(c, "room", id);
        return get(c, "code_" + get(c, "friend", id), id);
    }
    private static boolean internet(Context c, String id) {
        return p(c).getBoolean(k("internet", id), !room(c, id).isEmpty());
    }

    static List<String> env(Context c, String id) {
        if (!has(id)) return Collections.emptyList();
        return LinkPlayConfig.env("visit".equals(mode(c, id)), get(c, "addr", id), internet(c, id), room(c, id));
    }

    static String label(Context c, String id) {
        if (!"visit".equals(mode(c, id))) return "关闭";
        if (!LinkPlayConfig.valid(get(c, "addr", id), internet(c, id), room(c, id))) return "加入电脑主机 - 需要设置";
        return internet(c, id) ? "加入电脑主机 - 互联网 / Tailscale" : "加入电脑主机 - 同局域网 Wi-Fi";
    }

    static void dialog(MainActivity a, Game g, Runnable done) {
        String id = g.titleId;
        new PadFocus.Builder(a).setTitle("联机游玩")
                .setSingleChoiceItems(new String[] {"关闭", "加入电脑主机"}, "visit".equals(mode(a, id)) ? 1 : 0, (x, w) -> {
                    x.dismiss();
                    if (w == 0) {
                        if (p(a).edit().putString(k("mode", id), "off").commit()) done.run();
                        else Toast.makeText(a, "无法保存联机游玩设置。", Toast.LENGTH_LONG).show();
                    } else visit(a, g, done);
                }).setNegativeButton("取消", null).show();
    }

    private static void visit(MainActivity a, Game g, Runnable done) {
        String id = g.titleId;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(Ui.small(a, "加入电脑端 Recompia 主持的世界。请输入主机的 IPv4 地址；若通过互联网 / Tailscale 联机，还需输入房间码。"));
        EditText addr = new EditText(a);
        addr.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        addr.setSingleLine(true);
        addr.setHint("主机 IPv4 地址（可选 :端口）");
        addr.setText(get(a, "addr", id));
        Ui.add(box, addr, 8);

        CheckBox inet = new CheckBox(a);
        inet.setText("互联网 / Tailscale");
        inet.setChecked(internet(a, id));
        Ui.add(box, inet, 8);
        box.addView(Ui.small(a, "请与电脑主机保持相同的互联网开关设置。开启此项时必须输入房间码。"));
        EditText code = new EditText(a);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setSingleLine(true);
        code.setTypeface(android.graphics.Typeface.MONOSPACE);
        code.setHint("主机房间码：XXXX-XXXX-XXXX-XXXX");
        code.setText(room(a, id));
        code.setEnabled(inet.isChecked());
        inet.setOnCheckedChangeListener((v, on) -> { code.setEnabled(on); code.setError(null); addr.setError(null); });
        Ui.add(box, code, 8);
        box.addView(Ui.small(a, "设置会持久保留，关闭联机后依然保存，并在下次启动游戏时生效。在游戏内：PC > 联机游玩 > 本地连接 > 访问。"));
        AlertDialog d = Ui.sheet(a, "加入电脑主机", box).setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        d.setOnShowListener(ignored -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String address = addr.getText().toString(), rawCode = code.getText().toString();
            String error = LinkPlayConfig.addressError(address, inet.isChecked());
            if (error != null) { addr.setError(error); addr.requestFocus(); return; }
            String normalizedCode = LinkPlayConfig.room(rawCode);
            if (inet.isChecked() && normalizedCode == null) {
                code.setError("请输入主机提供的 16 位字母/数字房间码。"); code.requestFocus(); return;
            }
            boolean saved = p(a).edit().putString(k("addr", id), LinkPlayConfig.address(address))
                    .putString(k("room", id), normalizedCode != null ? normalizedCode : rawCode.trim())
                    .putBoolean(k("internet", id), inet.isChecked()).putString(k("mode", id), "visit").commit();
            if (!saved) { Toast.makeText(a, "无法保存联机游玩设置。", Toast.LENGTH_LONG).show(); return; }
            d.dismiss();
            done.run();
        }));
        d.show();
    }
}
