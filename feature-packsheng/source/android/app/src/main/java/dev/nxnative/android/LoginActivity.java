package dev.nxnative.android;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Peanuts-themed launcher gate: handles login, registration with passphrase,
 * strict online session check on every start, and LibKey fetch for encrypted libs.
 */
public final class LoginActivity extends Activity {
    private BananaBackgroundView bananas;
    private EditText user, pass, phrase;
    private TextView subtitle, status;
    private ProgressBar spinner;
    private LinearLayout statusRow;
    private Button primary, toggle, retryCheck;
    private boolean registering;
    private boolean busy;
    private boolean blocked;
    private boolean showPass;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        String problem = Integrity.problem(this);
        if (problem != null) {
            blocked = true;
            buildBlocked(problem);
            return;
        }
        buildUi();
        startAutoCheck();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (!blocked && !busy) startAutoCheck();
    }

    @Override protected void onResume() {
        super.onResume();
        if (bananas != null) bananas.setRunning(true);
    }

    @Override protected void onPause() {
        super.onPause();
        if (bananas != null) bananas.setRunning(false);
    }

    private void buildBlocked(String problem) {
        getWindow().setDecorFitsSystemWindows(false);
        FrameLayout frame = new FrameLayout(this);
        bananas = new BananaBackgroundView(this);
        frame.addView(bananas, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = Ui.page(this, frame, 460);
        LinearLayout card = Ui.card(this);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(dev.peanuts.ui.Themes.badge(this, 56));
        TextView title = Ui.heading(this, "应用校验未通过，无法启动");
        title.setGravity(Gravity.CENTER);
        Ui.add(card, title, 14, Ui.wrap());
        TextView msg = Ui.body(this, "请从官方渠道重新安装。\n（代码 " + problem + "）");
        msg.setGravity(Gravity.CENTER);
        msg.setTextColor(Ui.col(this, R.color.bn_danger));
        Ui.add(card, msg, 10, Ui.fill());
        Ui.add(card, Ui.button(this, "退出", Ui.Kind.DANGER, v -> finishAffinity()), 18);
        LinearLayout.LayoutParams lp = Ui.fill();
        lp.topMargin = Ui.dp(this, 48);
        content.addView(card, lp);
        setContentView(frame);
        PadFocus.watch(getWindow());
    }

    private void buildUi() {
        getWindow().setDecorFitsSystemWindows(false);
        FrameLayout frame = new FrameLayout(this);
        bananas = new BananaBackgroundView(this);
        frame.addView(bananas, new FrameLayout.LayoutParams(-1, -1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER);

        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 22), Ui.dp(this, 24), Ui.dp(this, 22), Ui.dp(this, 22));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.addView(dev.peanuts.ui.Themes.badge(this, 64));

        TextView title = Ui.title(this, getString(R.string.app_name));
        title.setGravity(Gravity.CENTER);
        Ui.add(head, title, 12, Ui.wrap());

        subtitle = Ui.small(this, "账号登录");
        subtitle.setGravity(Gravity.CENTER);
        Ui.add(head, subtitle, 4, Ui.wrap());

        TextView group = Ui.chip(this, "QQ 群：" + Auth.GROUP + "（点击复制）");
        group.setOnClickListener(v -> copyGroup());
        group.setFocusable(true);
        group.setClickable(true);
        Ui.add(head, group, 10, Ui.wrap());
        card.addView(head, Ui.fill());

        user = inputField("用户名（字母、数字、下划线，3 至 20 位）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                EditorInfo.IME_ACTION_NEXT);
        Ui.add(card, user, 18);

        pass = inputField("密码（6 至 72 位）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                EditorInfo.IME_ACTION_DONE);
        pass.setOnEditorActionListener((v, actionId, ev) -> {
            if (!registering && actionId == EditorInfo.IME_ACTION_DONE) { submit(); return true; }
            return false;
        });
        LinearLayout passWrap = new LinearLayout(this);
        passWrap.setOrientation(LinearLayout.HORIZONTAL);
        passWrap.setGravity(Gravity.CENTER_VERTICAL);
        passWrap.addView(pass, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button eye = Ui.button(this, "显示", Ui.Kind.QUIET, null);
        eye.setMinimumWidth(Ui.dp(this, 56));
        eye.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        eye.setOnClickListener(v -> {
            showPass = !showPass;
            int sel = pass.getSelectionEnd();
            pass.setInputType(InputType.TYPE_CLASS_TEXT | (showPass
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            pass.setTypeface(Ui.face(400));
            if (sel >= 0) pass.setSelection(Math.min(sel, pass.length()));
            eye.setText(showPass ? "隐藏" : "显示");
        });
        LinearLayout.LayoutParams elp = Ui.wrap();
        elp.leftMargin = Ui.dp(this, 6);
        passWrap.addView(eye, elp);
        Ui.add(card, passWrap, 10);

        phrase = inputField("注册口令（由管理员提供）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                EditorInfo.IME_ACTION_DONE);
        phrase.setOnEditorActionListener((v, actionId, ev) -> {
            if (registering && actionId == EditorInfo.IME_ACTION_DONE) { submit(); return true; }
            return false;
        });
        phrase.setVisibility(View.GONE);
        Ui.add(card, phrase, 10);

        statusRow = Ui.row(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        spinner = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18));
        slp.rightMargin = Ui.dp(this, 8);
        spinner.setVisibility(View.GONE);
        statusRow.addView(spinner, slp);
        status = Ui.small(this, "");
        status.setTextColor(Ui.col(this, R.color.bn_danger));
        statusRow.addView(status, Ui.weight());
        statusRow.setVisibility(View.GONE);
        Ui.add(card, statusRow, 12);

        primary = Ui.button(this, "登录", Ui.Kind.PRIMARY, v -> submit());
        Ui.add(card, primary, 14);

        retryCheck = Ui.button(this, "重新联网校验已登录账号", Ui.Kind.TONAL, v -> startAutoCheck());
        retryCheck.setVisibility(View.GONE);
        Ui.add(card, retryCheck, 8);

        toggle = Ui.button(this, "没有账号？去注册", Ui.Kind.QUIET, v -> toggleMode());
        Ui.add(card, toggle, 8);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                Math.min(Ui.dp(this, 440), ViewGroup.LayoutParams.MATCH_PARENT),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        outer.addView(card, clp);
        scroll.addView(outer, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        scroll.setOnApplyWindowInsetsListener((v, in) -> {
            Insets sys = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets ime = in.getInsets(WindowInsets.Type.ime());
            int w = getResources().getDisplayMetrics().widthPixels;
            int gutter = Ui.dp(this, 20);
            int maxW = Ui.dp(this, 440);
            int side = Math.max(gutter, (w - sys.left - sys.right - maxW) / 2);
            int bottom = Math.max(sys.bottom, ime.bottom) + Ui.dp(this, 24);
            v.setPadding(side + sys.left, sys.top + Ui.dp(this, 16), side + sys.right, bottom);
            return in;
        });
        frame.requestApplyInsets();

        setContentView(frame);
        PadFocus.watch(getWindow());
    }

    private EditText inputField(String hint, int inputType, int ime) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setTypeface(Ui.face(400));
        e.setTextSize(15);
        e.setTextColor(Ui.col(this, R.color.bn_text));
        e.setHintTextColor(Ui.col(this, R.color.bn_text_2));
        e.setSingleLine(true);
        e.setImeOptions(ime);
        e.setMinHeight(Ui.dp(this, 48));
        int p = Ui.dp(this, 14);
        e.setPadding(p, Ui.dp(this, 10), p, Ui.dp(this, 10));
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused},
                Ui.round(Ui.col(this, R.color.bn_tint), Ui.dp(this, 12), Ui.col(this, R.color.bn_accent), Ui.dp(this, 2)));
        bg.addState(new int[]{},
                Ui.round(Ui.col(this, R.color.bn_tint), Ui.dp(this, 12), Ui.col(this, R.color.bn_card_stroke), Ui.dp(this, 1)));
        e.setBackground(bg);
        return e;
    }

    private void copyGroup() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("QQ 群", Auth.GROUP));
            Toast.makeText(this, "已复制 QQ 群号：" + Auth.GROUP, Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleMode() {
        registering = !registering;
        subtitle.setText(registering ? "注册账号" : "账号登录");
        phrase.setVisibility(registering ? View.VISIBLE : View.GONE);
        primary.setText(registering ? "注册" : "登录");
        toggle.setText(registering ? "已有账号？去登录" : "没有账号？去注册");
        pass.setImeOptions(registering ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
        retryCheck.setVisibility(View.GONE);
        setStatus("", false, false);
    }

    private void setBusy(boolean b, String msg) {
        busy = b;
        primary.setEnabled(!b);
        toggle.setEnabled(!b);
        retryCheck.setEnabled(!b);
        user.setEnabled(!b);
        pass.setEnabled(!b);
        phrase.setEnabled(!b);
        setStatus(msg, b, false);
    }

    private void setStatus(String msg, boolean loading, boolean ok) {
        if ((msg == null || msg.isEmpty()) && !loading) {
            statusRow.setVisibility(View.GONE);
            spinner.setVisibility(View.GONE);
            status.setText("");
            return;
        }
        statusRow.setVisibility(View.VISIBLE);
        spinner.setVisibility(loading ? View.VISIBLE : View.GONE);
        status.setTextColor(Ui.col(this, loading ? R.color.bn_text_2 : ok ? R.color.bn_leaf : R.color.bn_danger));
        status.setText(msg == null ? "" : msg);
    }

    private void startAutoCheck() {
        if (!Auth.hasSession(this)) return;
        String cached = Auth.username(this);
        if (user.getText().length() == 0 && !cached.isEmpty()) user.setText(cached);
        retryCheck.setVisibility(View.GONE);
        setBusy(true, "正在联网校验登录状态…");
        new Thread(() -> {
            Auth.Result r = Auth.check(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (r.ok()) {
                    String canonical = r.body != null ? r.body.optString("username", "") : "";
                    if (!canonical.isEmpty() && !canonical.equals(Auth.username(this))) {
                        Auth.saveSession(this, canonical, Auth.token(this));
                    }
                    enterApp();
                } else if (r.code == 401 || r.code == 403) {
                    Auth.clearSession(this);
                    setBusy(false, explain(r));
                } else {
                    setBusy(false, "无法连接登录服务器，请检查网络后重试（需要联网登录）");
                    retryCheck.setVisibility(Auth.hasSession(this) ? View.VISIBLE : View.GONE);
                }
            });
        }, "nx-auth-check").start();
    }

    private void submit() {
        String u = user.getText().toString().trim();
        String p = pass.getText().toString();
        String ph = phrase.getText().toString().trim();
        if (u.isEmpty() || p.isEmpty() || (registering && ph.isEmpty())) {
            setStatus("请填写完整信息", false, false);
            return;
        }
        retryCheck.setVisibility(View.GONE);
        setBusy(true, registering ? "正在注册账号…" : "正在登录…");
        new Thread(() -> {
            Auth.Result r = registering ? Auth.register(u, p, ph) : Auth.login(this, u, p);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (registering) {
                    if (r.ok()) {
                        toggleMode();
                        user.setText(u);
                        pass.setText("");
                        phrase.setText("");
                        setBusy(false, "");
                        setStatus("注册成功，请点击登录", false, true);
                    } else {
                        setBusy(false, explain(r));
                    }
                    return;
                }
                if (r.ok()) enterApp();
                else setBusy(false, explain(r));
            });
        }, "nx-auth-submit").start();
    }

    private void enterApp() {
        if (!LibKey.encrypted(this)) {
            Auth.markVerified();
            launchTarget();
            return;
        }
        setBusy(true, "正在获取运行密钥…");
        new Thread(() -> {
            Auth.Result r = Auth.libKey(this);
            String hex = r.ok() && r.body != null ? r.body.optString("key", "") : "";
            boolean ok = r.ok() && LibKey.set(hex);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (ok) {
                    Auth.markVerified();
                    launchTarget();
                    return;
                }
                if (r.code == 401 || r.code == 403) {
                    Auth.clearSession(this);
                    setBusy(false, explain(r));
                } else {
                    setBusy(false, r.code < 0
                            ? "无法连接服务器获取运行密钥，请检查网络"
                            : "无法获取运行密钥：" + r.error());
                    retryCheck.setVisibility(Auth.hasSession(this) ? View.VISIBLE : View.GONE);
                }
            });
        }, "nx-auth-key").start();
    }

    private void launchTarget() {
        Intent cur = getIntent();
        PendingIntent pi = Auth.getPendingExtra(cur, Auth.EXTRA_AFTER_PENDING);
        if (pi != null) {
            try {
                pi.send();
                finish();
                return;
            } catch (PendingIntent.CanceledException ignored) {}
        }
        Intent after = Auth.getIntentExtra(cur, Auth.EXTRA_AFTER_INTENT);
        if (after != null) {
            String targetPkg = after.getComponent() != null ? after.getComponent().getPackageName() : after.getPackage();
            String targetCls = after.getComponent() != null ? after.getComponent().getClassName() : "";
            if (getPackageName().equals(targetPkg) && !LoginActivity.class.getName().equals(targetCls)) {
                after.removeExtra(Auth.EXTRA_AFTER_INTENT);
                after.removeExtra(Auth.EXTRA_AFTER_PENDING);
                startActivity(after);
                finish();
                return;
            }
        }
        // Plain MAIN + LAUNCHER intent (zero extras) so GameReturn.back() still recognizes it.
        Intent home = new Intent(this, MainActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER);
        startActivity(home);
        finish();
    }

    private String explain(Auth.Result r) {
        String e = r.error();
        if (r.code < 0) return "无法连接登录服务器，请检查网络";
        if (e.contains("device limit")) return "该账号已达到设备数量上限，请加 QQ 群 " + Auth.GROUP + " 处理";
        if (e.contains("disabled")) return "该账号已被停用，请加 QQ 群 " + Auth.GROUP + " 处理";
        if (e.contains("invalid passphrase")) return "注册口令无效，请加 QQ 群 " + Auth.GROUP + " 获取";
        if (e.contains("registration is closed")) return "当前未开放注册，请加 QQ 群 " + Auth.GROUP + " 咨询";
        if (e.contains("username taken")) return "该用户名已被注册";
        if (e.contains("bad credentials")) return "用户名或密码错误";
        if (e.contains("session expired") || e.contains("no active session")) return "登录已过期，请重新登录";
        if (e.contains("username must be")) return "用户名需为 3 至 20 位字母、数字或下划线";
        if (e.contains("password must be")) return "密码需为 6 至 72 位";
        return e;
    }
}
