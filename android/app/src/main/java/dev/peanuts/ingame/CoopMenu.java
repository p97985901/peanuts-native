package dev.peanuts.ingame;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import dev.peanuts.online.CoopClient;

/** Server-only co-op controls shown from the in-game Players tab. */
public final class CoopMenu {
    private CoopMenu() {}
    public static void show(Context context) {
        CoopClient client=CoopClient.get(context);
        LinearLayout root=new LinearLayout(context); root.setOrientation(LinearLayout.VERTICAL); int pad=dp(context,16); root.setPadding(pad,pad,pad,pad);
        TextView connection=new TextView(context); connection.setTextSize(15); root.addView(connection);
        TextView room=new TextView(context); room.setTextSize(14); root.addView(room);
        TextView members=new TextView(context); members.setTextSize(14); root.addView(members);
        TextView error=new TextView(context); error.setTextColor(0xffcc5555); root.addView(error);
        EditText name=new EditText(context); name.setSingleLine(true); name.setHint("玩家名称"); root.addView(name);
        EditText code=new EditText(context); code.setSingleLine(true); code.setHint("房间码或邀请链接"); code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS); root.addView(code);
        LinearLayout actions=new LinearLayout(context); actions.setOrientation(LinearLayout.VERTICAL); root.addView(actions);
        Button create=button(context,"创建房间"); actions.addView(create);
        Button join=button(context,"输入房间码 / 链接加入"); actions.addView(join);
        Button probe=button(context,client.probeEnabled()?"关闭傀儡探针（下轮接入）":"开启傀儡探针（下轮接入）"); actions.addView(probe);
        Button leave=button(context,"断开连接"); actions.addView(leave);
        AlertDialog dialog=new AlertDialog.Builder(context).setTitle("服务器联机").setView(new ScrollView(context) {{ addView(root); }}).setNegativeButton("关闭",null).create();
        CoopClient.Listener listener=s -> {
            connection.setText("连接状态："+s.status+" · "+CoopClient.DEFAULT_URL);
            room.setText(s.room==null?"尚未加入房间":"房间码："+s.room+"\n邀请链接："+CoopClient.DEFAULT_URL+"?room="+s.room);
            members.setText("成员："+(s.members.isEmpty()?"暂无":android.text.TextUtils.join("、",s.members)));
            error.setText(s.error==null?"":"错误提示："+s.error);
        };
        client.listener(listener);
        create.setOnClickListener(v -> client.create(name.getText().toString()));
        join.setOnClickListener(v -> client.join(code.getText().toString(),name.getText().toString()));
        probe.setOnClickListener(v -> { client.probeEnabled(!client.probeEnabled()); probe.setText(client.probeEnabled()?"关闭傀儡探针（下轮接入）":"开启傀儡探针（下轮接入）"); });
        leave.setOnClickListener(v -> client.disconnect());
        dialog.setOnDismissListener(d -> client.listener(null));
        dialog.show();
    }
    private static Button button(Context c,String text) { Button b=new Button(c); b.setText(text); b.setGravity(Gravity.CENTER); return b; }
    private static int dp(Context c,int v) { return (int)(v*c.getResources().getDisplayMetrics().density+0.5f); }
}
