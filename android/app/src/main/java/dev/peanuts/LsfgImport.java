package dev.peanuts;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Stages and validates a selected Lossless.dll before replacing the working copy. */
public final class LsfgImport {
    private LsfgImport() {}

    public static String install(InputStream in, File target) {
        if (in == null) return "无法打开所选文件。";
        if (target == null) return "无法确定 Lossless.dll 的保存位置。";
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return "无法创建应用的帧生成目录。";
        File staged = new File(target.getPath() + ".staged");
        File backup = new File(target.getPath() + ".previous");
        long total = 0; boolean badHeader = false, tooLarge = false;
        try (InputStream src = in; FileOutputStream out = new FileOutputStream(staged)) {
            int b0 = src.read(), b1 = b0 < 0 ? -1 : src.read();
            badHeader = b0 != 'M' || b1 != 'Z';
            if (!badHeader) {
                out.write(b0); out.write(b1); total = 2;
                byte[] buf = new byte[1 << 16]; int n;
                while ((n = src.read(buf)) > 0) {
                    total += n;
                    if (total > (256L << 20)) { tooLarge = true; break; }
                    out.write(buf, 0, n);
                }
            }
        } catch (IOException | SecurityException e) {
            staged.delete();
            return "无法读取所选文件：" + e.getMessage();
        }
        if (badHeader) { staged.delete(); return "所选文件不是有效的 Windows DLL（PE 文件头无效）。"; }
        if (tooLarge) { staged.delete(); return "所选文件超过 256 MB，拒绝导入。"; }
        if (staged.length() < 1024) { staged.delete(); return "所选文件过小，不是有效的 Windows DLL。"; }
        String validation = LsfgCheck.validate(staged);
        if (validation != null) { staged.delete(); return validation; }

        boolean backedUp = false;
        if (backup.exists() && !backup.delete()) { staged.delete(); return "无法清理旧的临时 DLL 文件。"; }
        if (target.exists()) {
            if (!target.renameTo(backup)) { staged.delete(); return "无法暂存当前 Lossless.dll。"; }
            backedUp = true;
        }
        if (!staged.renameTo(target)) {
            staged.delete();
            if (backedUp) backup.renameTo(target);
            return "无法保存 Lossless.dll 到应用目录。";
        }
        if (backedUp) backup.delete();
        return null;
    }
}
