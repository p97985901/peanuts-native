package dev.peanuts.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;

import dev.peanuts.build.Kits;

/**
 * Use a kit file… (peanuts/docs/BUILD-KITS.md): the system's file picker for a build kit's or a mod kit's .zip, for a phone without internet. The file is taken only when a
 * manifest the app trusts names its SHA-256 (Kits.importFile), off the UI thread. The pick comes back through MainActivity.onActivityResult →
 * LibrarySettings.result → {@link #result}.
 */
public final class KitImportUi {
    private KitImportUi() {}

    static final int REQ_KIT = 91;
    private static Runnable after;   // what a kit that was taken goes on with (the build card's: build the game)
    private static Runnable ended;   // the end of the pick, taken or not (an install that waits for it: ModKitGet)

    public static void pick(Activity a, Runnable afterTaken) { pick(a, afterTaken, null); }

    static void pick(Activity a, Runnable afterTaken, Runnable atEnd) {
        ended = atEnd;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip-compressed", "application/octet-stream"});
        try { after = afterTaken; a.startActivityForResult(i, REQ_KIT); }
        catch (android.content.ActivityNotFoundException e) { after = null; Toast.makeText(a, "当前设备没有可用的文件选择器。", Toast.LENGTH_LONG).show(); end(); }
    }

    private static void end() { Runnable r = ended; ended = null; if (r != null) r.run(); }

    /** LibrarySettings.result: true when the request was this picker's */
    static boolean result(Activity a, int request, int result, Intent data) {
        if (request != REQ_KIT) return false;
        Runnable then = after;
        after = null;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) { end(); return true; }
        Uri u = data.getData();
        new Thread(() -> {
            String error = null;
            Kits.Taken taken = null;
            try (InputStream in = a.getContentResolver().openInputStream(u)) {
                if (in == null) throw new IOException("无法打开该文件。");
                taken = Kits.importFile(a, in);
            } catch (IOException | SecurityException e) {
                error = e.getMessage() == null ? "无法读取该文件。" : e.getMessage();
            } catch (RuntimeException e) {   // a provider's or a broken file's own failure: said, never the end of the app
                error = "无法读取该文件。";
            }
            String why = error;
            boolean checked = taken != null && taken.checked;
            dev.peanuts.build.ModKits.Kit mod = taken == null ? null : taken.mod;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed()) { end(); return; }
                if (why != null) { Feel.refused(a); new AlertDialog.Builder(a).setTitle("未能使用套件文件").setMessage(why).setPositiveButton("确定", null).setOnDismissListener(d -> end()).show(); return; }
                if (mod != null) Toast.makeText(a, "模组套件 " + mod.version + " 已校验通过，可在对应游戏的“模组与金手指”中使用。", Toast.LENGTH_LONG).show();
                else if (checked) Toast.makeText(a, "构建套件已校验通过，构建该游戏时将使用此套件。", Toast.LENGTH_LONG).show();
                else new AlertDialog.Builder(a).setTitle("未校验的套件")
                        .setMessage("该构建套件未在官方发布列表中登记，因此应用无法校验其来源。套件内不包含可执行代码，仅用于调整游戏构建参数表，构建该游戏时仍会使用此文件，并在构建卡片和日志中标明。可在“设置 › 应用 › 构建套件”中停用。")
                        .setPositiveButton("确定", null).show();
                if (then != null) then.run();
                end();
            });
        }, "kit-import").start();
        return true;
    }
}
