package dev.nxnative.android;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The graphics selftest, in a process of its own (":selftest"), with no game and no pack: a full-screen SurfaceView whose surface goes to nxhost_vk_selftest(window, 600)
 * on a thread of its own. The replay clears a texture in placed guest memory to a colour with a white 128x128 square, reads two texels back and presents it for 600 frames
 * (about 10 s) while the colour goes round the hues. The result is shown as PASS or FAIL with the return code, and the log (logs/selftest-*.log) is what Share log sends next.
 * The game's on-screen controls are drawn over it, so their layout and settings can be tried without a game.
 */
public final class SelftestActivity extends Activity implements SurfaceHolder.Callback {
    private static final int FRAMES = 600;

    private TextView status;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean running;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Auth.requireGate(this, getIntent())) { finish(); return; }
        dev.peanuts.StartupLog.log("selftest", "onCreate");
        try {
            Native.load(this, Profile.first().titleId);   // any game's host has the selftest: the APK's first game's
        } catch (RuntimeException e) {
            dev.peanuts.StartupLog.log("selftest", "Native.load failed", e);
            dev.peanuts.StartupLog.syncNow();
            status = new TextView(this);
            status.setTextColor(Color.RED);
            status.setTextSize(18);
            status.setPadding(24, 48, 24, 24);
            status.setText("失败：" + e.getMessage());
            setContentView(status);
            return;
        }
        FrameLayout root = new FrameLayout(this);
        SurfaceView surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        root.addView(surface);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setShadowLayer(4, 0, 0, Color.BLACK);
        status.setTextSize(20);
        status.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        status.setPadding(24, 48, 24, 24);
        root.addView(status);
        // The game's on-screen controls over the test picture, to try their layout, size and opacity without a game (their presses go nowhere)
        root.addView(new TouchControls(this, Native.hasInput()), new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        File log = new File(LogProvider.dir(this), "selftest-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".log");
        if (Native.openLog(log.getPath()) != 0) { dev.peanuts.StartupLog.log("selftest", "openLog failed: " + log); dev.peanuts.StartupLog.syncNow(); status.setText("失败：无法打开日志文件 " + log); return; }
        Native.mirrorLog(dev.peanuts.DownloadLogMirror.openFd(this, "logs/" + log.getName()));
        dev.peanuts.StartupLog.log("selftest", "log opened: " + log.getName());
        Native.note("graphics selftest: nxnative " + BuildConfig.VERSION_NAME + " (" + BuildConfig.NX_COMMIT + "); device " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), " + Build.SUPPORTED_ABIS[0]);
        status.setText(Native.hasSelftest() ? "图形自检：正在等待显示表面就绪" : "失败：当前宿主不包含 nxhost_vk_selftest");
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (running || !Native.hasSelftest()) { Native.setSurface(h.getSurface()); return; }
        running = true;
        status.setText("图形自检运行中（共 " + FRAMES + " 帧，约 " + FRAMES / 60 + " 秒）");
        Thread t = new Thread(null, () -> {
            // PEANUTS: the selftest runs on the GPU driver the player picked, as a game does (GpuDriver.env at a game's start). This process is its own and
            // took nothing from the launcher, so it tested the system's driver: a phone whose own driver is Vulkan 1.1 failed here with a working custom
            // driver picked (GitHub #15: Adreno 650 with Turnip)
            GpuDriver.Info drv = GpuDriver.selected(SelftestActivity.this);
            Native.note("graphics selftest: GPU driver: " + (drv == null ? "system" : drv.label() + " (" + drv.dir + ")"));
            java.util.ArrayList<String> senv = new java.util.ArrayList<>();
            if (drv != null) senv.add("DM_VK_DRIVER=" + drv.dir.getPath());
            if (LibKey.encrypted(SelftestActivity.this)) senv.add("DM_VK_HOOKDIR=" + LibKey.hookDir(SelftestActivity.this));
            Native.selftestEnv(senv.toArray(new String[0]));
            int rc = Native.selftest(h.getSurface(), FRAMES);
            dev.peanuts.StartupLog.log("selftest", "selftest finished rc=" + rc);
            dev.peanuts.StartupLog.syncNow();
            ui.post(() -> {
                status.setTextColor(rc == 0 ? Color.GREEN : Color.RED);
                status.setText((rc == 0 ? "通过" : "失败") + "（返回码 " + rc + "）\n按返回键退出；“分享日志”可发送本次运行日志。");
            });
        }, "nxselftest", 1 << 20);
        t.start();
    }

    @Override public void surfaceChanged(SurfaceHolder h, int format, int w, int ht) { if (running) Native.setSurface(h.getSurface()); }

    @Override public void surfaceDestroyed(SurfaceHolder h) { Native.setSurface(null); }

    /** The Vulkan device and the selftest's state live in this process: leaving ends it, so the next run starts fresh */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        Native.note("graphics selftest: left by the user");
        finish();
        ui.postDelayed(() -> Process.killProcess(Process.myPid()), 300);
    }
}
