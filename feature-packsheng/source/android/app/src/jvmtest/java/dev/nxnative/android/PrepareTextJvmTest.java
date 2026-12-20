package dev.nxnative.android;

import java.util.Locale;

/**
 * 准备/构建流程的玩家向说明文案校验（PrepareText.java、Profile.missing）。
 * 由 dm/tools/tests/test_android_preparetext.py 编译运行。
 */
public final class PrepareTextJvmTest {
    static int n;

    static void check(boolean ok, String what) {
        if (!ok) { System.out.println("FAIL: " + what); System.exit(1); }
        n++;
    }

    static void plain(String s, String what) {
        check(!s.contains("/") && !s.contains("[RED]") && !s.contains("exit code") && !s.contains("log:"), what + ": no technical part in the main text: " + s);
        check(s.split("。").length <= 5, what + ": short: " + s);
    }

    public static void main(String[] a) {
        Locale.setDefault(Locale.US);
        String log = "/storage/emulated/0/Switch2/0400A3A01EE4C000-work/ondevice/logs/shaders.log";

        PrepareText.Failure f = PrepareText.toolStopped("转换着色器", 1, "[RED] 12 of 8157 shaders did not build: no library written (DMSH_VK_REQUIRE_ALL)", log);
        plain(f.text, "shaders that did not build");
        check(f.fix.equals(PrepareText.FIX_ANYWAY) && f.detail.contains(log) && f.detail.contains("12 of 8157") && f.detail.contains("退出码：1"), "Try anyway, the tool's line in Details: " + f.detail);

        f = PrepareText.toolStopped("查找着色器", 1, "[RED] MemoryError in 0x38f972af.fdata", log);
        plain(f.text, "memory");
        check(f.fix.equals(PrepareText.FIX_RETRY) && f.text.contains("内存不足") && f.text.contains("重试"), "memory: close apps, Retry: " + f.text);

        f = PrepareText.toolStopped("转换着色器", 1, "[RED] 3 of the 8157 shaders to build are not in the package /x/pkg: it is not a split", log);
        plain(f.text, "not in the package");
        check(f.fix.equals(PrepareText.FIX_RETRY) && f.text.contains("重新提取游戏文件"), "a dump of other shaders: dump again: " + f.text);

        long[] miss = PrepareText.missingShaders("[RED] 120 of the 8161 shaders to build are not in the package /x/pkg (a game version the profile's shader_map.tsv was not made from): "
                + "the library is written without them (DMSH_VK_REQUIRE_ALL=0). abc: not in the package");
        check(miss != null && miss[0] == 120 && miss[1] == 8161, "missing shaders counted");
        String keep = PrepareText.keepText(12000, 42800);
        check(keep.equals(String.format("正在保留此前已编译的着色器：%,d / %,d", 12000, 42800)), "a delta's kept shaders counted: " + keep);
        check(PrepareText.keepText(0, 0).equals("正在保留此前已编译的着色器"), "no count before the first line: " + PrepareText.keepText(0, 0));
        check(PrepareText.withNote("查找着色器", "读取游戏程序", "").equals("查找着色器：读取游戏程序"), "a stage line on the card");
        check(PrepareText.withNote("完成数据包制作", "", "").equals("完成数据包制作"), "no stage: the step alone");
        check(PrepareText.withNote("查找着色器", "读取 1,442 个文件", "203 / 1,442 个文件").equals("查找着色器：读取 1,442 个文件，203 / 1,442 个文件"), "stage and count");
        check(PrepareText.countText(true, 203, 1442, null).equals(String.format("%,d / %,d 个文件", 203, 1442)), "a file count alone");
        check(PrepareText.countText(true, 1, 5, "40%").equals("1 / 5 个文件，大文件进度 40%"), "inside a large file: " + PrepareText.countText(true, 1, 5, "40%"));
        check(PrepareText.countText(false, 0, 0, null).isEmpty(), "no count yet");
        check(PrepareText.quietText(59).isEmpty(), "under a minute: nothing");
        check(PrepareText.quietText(180).equals("，仍在后台处理中（3 分钟未更新进度）"), "quiet for 3 min: " + PrepareText.quietText(180));
        check(PrepareText.quietText(3900).equals("，仍在后台处理中（1 小时 05 分钟未更新进度）"), "quiet for over an hour: " + PrepareText.quietText(3900));
        check(PrepareText.missingShaders("[RED] 3 of the 8157 shaders to build are not in the package /x/pkg: it is not a split") == null, "the stop is not a count");
        String mt = PrepareText.missingShadersText(120, 8161, "update 655360");
        plain(mt, "missing shaders");
        check(mt.contains("8,161") && mt.contains("120") && mt.contains("update 655360"), "missing shaders text: " + mt);

        String[] stale = {"[RED] translator does not match the lock file: translator library: embedded source c55667af1b257a46 / lock a50d55af6f34ac59 / in repo a50d55af6f34ac59",
                "[RED] translator does not match the lock file: translator library: built from source tree 0295868e4589b4fa, this tree is e67cccd60c5f19ae (dmsh_xlate_android/build.sh builds it again)"};
        PrepareText.StopReason xr = new PrepareText.StopReason();
        for (String l : stale) xr.line(l);
        check(stale[1].equals(xr.reason), "the last refusal line is the reason: " + xr.reason);
        for (String red : new String[] {xr.reason, stale[0],
                "[RED] translator does not match the lock file: translator library: built from source tree unknown (no --tree-sha: exit code 1, a library from before it), this tree is e67cccd60c5f19ae (dmsh_xlate_android/build.sh builds it again)",
                "[RED] translator does not match the lock file: dmsh_xlate.dll: lock 0123456789abcdef / actual fedcba9876543210"}) {
            f = PrepareText.toolStopped("转换着色器", 1, red, log);
            plain(f.text, "a translator that does not match its tools");
            check(f.fix.equals(PrepareText.FIX_UPDATE), "app build mismatch: its own fix, not Retry: " + f.fix + " for " + red);
            check(f.text.equals("转换着色器已中止。" + PrepareText.XLATE_MISMATCH_TEXT), "the mismatch text: " + f.text);
            check(!f.text.contains("点击“重试”") && !f.text.contains("仍要构建"), "no Retry offered: " + f.text);
            check(f.detail.contains(red.substring(6)) && f.detail.endsWith("日志：" + log), "the tool's line and the log in Details: " + f.detail);
        }
        f = PrepareText.toolStopped("转换着色器", 1, "[RED] shader 1234: translator does not match the lock file: a phrase inside another line", log);
        check(f.fix.equals(PrepareText.FIX_RETRY), "only the refusal's own line, at its start");

        f = PrepareText.toolStopped("转换游戏代码", 2, null, log);
        plain(f.text, "any other stop");
        check(f.fix.equals(PrepareText.FIX_RETRY) && f.text.startsWith("转换游戏代码已中止。") && f.detail.endsWith("日志：" + log), "any other stop: Retry, Details has the log: " + f.detail);
        check(f.id.equals(PrepareText.ID_STOPPED) && f.detail.startsWith("build-tool-stopped: 转换游戏代码, code 2\n"), "its id, and Details starts with the technical line: " + f.detail);

        String[] traced = {"targeted split: 1,442 of 186,583 RomFS files hold the shaders", "[RED] /Shader/a.bfsha: bad header (its shaders are left out)",
                "progress: 16/1442", "Traceback (most recent call last):", "File \"/x/repo/dm/gfx/tools/shader_split.py\", line 3150, in main",
                "want, why = profile_files(files, main_v)", "~~~~~~~~~~~~~^^^^^^^^^^^^^^^^", "raise KeyError(s)", "KeyError: 'Shader/b.bfsha'"};
        PrepareText.StopReason sr = new PrepareText.StopReason();
        for (String l : traced) sr.line(l);
        check("KeyError: 'Shader/b.bfsha'".equals(sr.reason), "the traceback's last line, after an earlier red line: " + sr.reason);
        sr.line("[RED] KeyError: 'Shader/b.bfsha' (shader_split.py:3150)");
        check("[RED] KeyError: 'Shader/b.bfsha' (shader_split.py:3150)".equals(sr.reason), "the runner's red line: " + sr.reason);
        f = PrepareText.toolStopped("查找着色器", 1, sr.reason, log);
        plain(f.text, "an uncaught exception");
        check(f.fix.equals(PrepareText.FIX_UPDATE) && f.id.equals(PrepareText.ID_TOOL_BUG) && f.detail.startsWith("build-tool-bug: 查找着色器, code 1, KeyError: 'Shader/b.bfsha' (shader_split.py:3150)\n"
                + "查找着色器结束，退出码：1。\n最后错误：KeyError: 'Shader/b.bfsha' (shader_split.py:3150)\n日志："), "its reason in Details, after the technical line: " + f.detail);   // PEANUTS: build text in the player's words (0.1.8)
        sr = new PrepareText.StopReason();
        for (String l : new String[] {"Traceback (most recent call last):", "File \"t.py\", line 1, in <module>", "MemoryError"}) sr.line(l);
        f = PrepareText.toolStopped("查找着色器", 1, sr.reason, log);
        check(f.text.contains("内存不足"), "a MemoryError traceback: the memory text: " + f.text);
        sr = new PrepareText.StopReason();
        for (String l : new String[] {"KeyError: 'x'", "shaders: 42848 (compute 4125)", "SystemExit"}) sr.line(l);
        check(sr.reason == null, "no traceback, no reason: " + sr.reason);
        check(sr.line("[RED] the dump has no RomFS") && !sr.line("progress: 1/2"), "red lines are said so (the Tail's missing-shader count)");

        f = PrepareText.crashed("转换着色器", "java.io.IOException: /data/user/0/x: EACCES");
        plain(f.text, "an exception");
        check(f.detail.contains("EACCES") && f.fix.equals(PrepareText.FIX_RETRY), "the exception in Details");

        f = PrepareText.killed("转换游戏代码", 2);
        plain(f.text, "killed");
        check(f.text.contains("2 次") && !f.text.contains("内存") && f.fix.equals(PrepareText.FIX_RETRY), "killed: " + f.text);

        f = PrepareText.shadersDiffer("Pokemon Pokopia", "update 655360", "The split's shader_map.tsv differs from the app's dm/games/0400A3A01EE4C000/shader_map.tsv.");
        plain(f.text, "shaders differ");
        check(f.fix.equals(PrepareText.FIX_ANYWAY) && f.text.contains("仍要构建"), "shaders differ: Try anyway");

        f = PrepareText.addonNotImported("Some Game", 12, 3400, "/Course/Extra_Town/course.ptcl", true, "detail");
        plain(f.text, "add-on content not imported");
        check(f.text.contains("3,400 个着色器中有 12 个缺失") && f.text.contains("Course › Extra_Town › course.ptcl") && f.text.contains("添加 DLC 文件夹"), "add-on content: " + f.text);
        check(f.cause.equals(PrepareText.CAUSE_ADDON) && f.lacks == 12 && f.of == 3400, "add-on content: the cause and its counts");
        check(f.fix.equals(PrepareText.FIX_ANYWAY) && f.text.contains("仍要构建") && !f.text.contains("重新提取"), "add-on content: " + f.text);
        f = PrepareText.addonNotImported("Some Game", 12, 3400, "/Course/Extra_Town/course.ptcl", false, "detail");
        plain(f.text, "add-on content not in a dump folder");
        check(f.text.contains("未在你的游戏文件中") || f.text.contains("游戏文件中不存在的目录"), "a dump folder");
        check(f.text.contains("重新提取") && !f.text.contains(".nup"), "a dump folder: " + f.text);
        check(f.cause.equals(PrepareText.CAUSE_ADDON), "a dump folder: the same cause");
        f = PrepareText.shadersDiffer("Pokemon Pokopia", "version 1.2.0", 7, 131426, "/shader/a.bfsha", "detail");
        plain(f.text, "shaders differ, counted");
        check(f.text.contains("131,426 个着色器中有 7 个") && f.text.contains("shader › a.bfsha") && !f.text.contains("DLC"), "shaders differ, counted: " + f.text);
        String byKey = PrepareText.shadersDiffer("X", "", 1, 2, "00000000000000aa", "").text;
        check(!byKey.contains("00000000000000aa") && byKey.contains("2 个着色器中有 1 个"), "a shader without a file: " + byKey);
        check(!PrepareText.shadersDiffer("Pokemon Pokopia", "", "detail").text.contains("update"), "no raw version number on the main line");
        f = PrepareText.shadersDifferUnread("Pokemon Pokopia", "version 1.2.0", "detail");
        plain(f.text, "shaders differ, the dump not read");
        check(f.text.startsWith(PrepareText.shadersDiffer("Pokemon Pokopia", "version 1.2.0", "detail").text) && f.text.contains("DLC") && f.fix.equals(PrepareText.FIX_ANYWAY), "the dump not read: " + f.text);
        check(f.cause.isEmpty() && PrepareText.shadersDiffer("X", "base game", 1, 2, "/a", "").cause.isEmpty() && PrepareText.crashed("Split", "x").cause.isEmpty(),
                "only add-on content that was not imported carries a cause");
        f = PrepareText.noShadersRead("Some Game", "detail");
        plain(f.text, "no shader read");
        check(f.text.contains("未在 Some Game") && f.fix.equals(PrepareText.FIX_RETRY) && f.cause.isEmpty() && !f.text.contains("仍要构建"),
                "no shader read: no pack, and no Try anyway: " + f.text);

        String missing = Profile.missing("0400A3A01EE4C000", "Pokemon Pokopia");
        check(missing.equals("当前应用版本未包含Pokemon Pokopia。请安装包含该游戏的应用版本。"), "Profile.missing: " + missing);
        check(Profile.missing("0400A3A01EE4C000", null).startsWith("当前应用版本未包含此游戏（0400A3A01EE4C000）"), "Profile.missing without a name");
        check(Profile.missing("040074A01BF12000", "Donkey Kong Bananza") == null, "a game the APK has");
        f = PrepareText.notIncluded(missing);
        check(f.fix.equals(PrepareText.FIX_NONE) && f.text.equals(missing), "not included: nothing to retry");

        String old = "cannot compare the dump's shaders with the app's list: /data/user/0/dev.nxnative.android/files/pack/d8f39dfec5d562c3/repo/dm/games/0400A3A01EE4C000/shader_map.tsv";
        String text = PrepareText.failedText("转换着色器", old, false);
        plain(text, "an older job's card");
        check(text.equals("构建在转换着色器阶段中止。请点击“重试”，详情中记录了具体原因。"), "older job: " + text);
        check(PrepareText.failedDetail(old, "", false).equals(old), "older job: its error in Details");
        check(PrepareText.failedText("转换着色器", "Some text.", true).equals("Some text.") && PrepareText.failedDetail("Some text.", "d", true).equals("d"), "a job of this version");

        String step = "查找着色器";
        f = PrepareText.toolStopped(step, 1, "[RED] ValueError: invalid shader archive", log);
        String said = PrepareText.failureSummary(step, f.text, f.detail);
        check(said.equals(step + "因意外异常而中止。" + PrepareText.RETRY_SHARE) && f.detail.contains("ValueError: invalid shader archive") && f.fix.equals(PrepareText.FIX_RETRY)
                && f.id.equals(PrepareText.ID_EXCEPTION), "a ValueError (damaged or cut game data, frostbite.py, ttdat.py): Retry, as before: " + said);
        for (String retry : new String[] {"[RED] IndexError: index out of range (ttdat.py:80)", "[RED] ImportError: dlopen failed: Out of memory (nxlz4.py:3)",
                "[RED] ModuleNotFoundError: No module named 'nxlz4' (shader_split.py:12)"}) {
            PrepareText.Failure k = PrepareText.toolStopped(step, 1, retry, log);
            check(k.fix.equals(PrepareText.FIX_RETRY) && k.id.equals(PrepareText.ID_EXCEPTION), "keeps Retry: " + retry + " -> " + k.id + " " + k.fix);
        }
        f = PrepareText.toolStopped(step, 1, "[RED] TypeError: unsupported operand type(s) for +: 'int' and 'NoneType' (shader_split.py:4410)", log);
        check(f.text.equals(step + "因应用工具内部错误（TypeError）而中止，重试仍会在此停止。请前往“设置 › 更新”检查是否有新版本，或分享构建日志反馈。") && f.fix.equals(PrepareText.FIX_UPDATE) && f.id.equals(PrepareText.ID_TOOL_BUG), "a bug in a tool: no Retry: " + f.text);
        plain(said, "an exception's card");
        // the Hades build of 0.1.10: a profile without shader_groups (games/game.py's KeyError), Retry offered and tried nine times
        f = PrepareText.toolStopped(step, 1, "[RED] KeyError: '/data/data/dev.nxnative.android.peanuts/files/pack/0713c1c492aa248f/repo/dm/games/0100535012974000/game.tsv "
                + "has no key shader_groups' (game.py:30)", log);
        plain(f.text, "a profile without a key");
        check(f.id.equals(PrepareText.ID_PROFILE_KEY) && f.fix.equals(PrepareText.FIX_UPDATE) && f.text.equals(step + "已中止：当前应用版本对该游戏的配置缺少 \"shader_groups\" 项，重试仍会在此停止。请前往“设置 › 更新”检查是否有新版本，或分享构建日志反馈。"), "a profile key: " + f.text);
        check(f.detail.startsWith("build-profile-key: " + step + ", code 1, KeyError: 'dm/games/0100535012974000/game.tsv has no key shader_groups' (game.py:30)\n"),
                "the technical line with the repository's own path: " + f.detail);
        f = PrepareText.toolStopped(step, 1, "[RED] EOFError: Compressed file ended before the end-of-stream marker was reached (nsz.py:88)", log);
        plain(f.text, "a file that could not be read");
        check(f.id.equals(PrepareText.ID_READ) && f.fix.equals(PrepareText.FIX_RETRY) && f.text.contains("（EOFError）") && f.text.contains("重试"), "a read error: Retry: " + f.text);
        f = PrepareText.toolStopped(step, 1, "[RED] lz4.frame.LZ4FrameError: frame corrupt (nxlz4.py:12)", log);
        check(f.id.equals(PrepareText.ID_EXCEPTION) && f.fix.equals(PrepareText.FIX_RETRY), "another exception: as before, Retry: " + f.text);
        f = PrepareText.toolStopped(step, 9, null, log);
        check(PrepareText.failureSummary(step, f.text, f.detail).equals(step + "已中止。" + PrepareText.RETRY_SHARE), "no reason in the log");
        f = PrepareText.toolStopped(step, 1, "[RED] ENOSPC while writing", log);
        String full = PrepareText.failureSummary(step, f.text, f.detail);
        check(full.contains("清理部分空间") && !full.contains("ENOSPC") && f.detail.contains("ENOSPC while writing"), "the recovery action on the card: " + full);
        f = PrepareText.toolStopped(step, -9, "Killed", log);
        check(f.text.contains("系统强制结束") && !f.text.contains("内存不足") && f.id.equals(PrepareText.ID_KILLED), "killed: Android closed it, no claim of why: " + f.text);
        check(PrepareText.failureSummary(step, "Legacy error", "").equals("Legacy error"), "old job without separate details");
        check(PrepareText.failureSummary(step, "", "").equals(step + "已中止。" + PrepareText.RETRY_SHARE), "empty failure");

        f = PrepareText.toolStopped(step, 1, "[RED] /arc/data.trpfs: the game file is damaged: its index points outside it (4 bytes at 0x2081e2f5a lie outside the "
                + "0x11b5a1290 bytes of the file). Copy or dump the game again, then import it again", log);
        plain(f.text, "a damaged game file");
        check(f.fix.equals(PrepareText.FIX_NONE) && f.cause.equals(PrepareText.CAUSE_DAMAGED) && f.text.contains("arc › data.trpfs") && !f.text.contains("重试")
                && f.detail.contains("0x2081e2f5a"), "a damaged game file: no Retry, its cause: " + f.text);
        check(PrepareText.failureSummary(step, f.text, f.detail).equals(f.text), "a damaged game file: the card's line");

        check(PrepareText.progressLine(18, false, 0, 0, "", 0).equals("18%"), "no total: " + PrepareText.progressLine(18, false, 0, 0, "", 0));
        check(PrepareText.progressLine(5, false, 0, 22852, "", 0).equals("5%，待处理 22,852 个着色器"), PrepareText.progressLine(5, false, 0, 22852, "", 0));
        check(PrepareText.progressLine(37, true, 1304, 22852, "剩余约 35 分钟", 70).equals("37%，剩余 21,548 个着色器，剩余约 35 分钟（已复用 70 个）"),
                PrepareText.progressLine(37, true, 1304, 22852, "剩余约 35 分钟", 70));
        check(PrepareText.progressLine(100, false, 0, 0, "", 22852).equals("100%，着色器已是最新"),
                PrepareText.progressLine(100, false, 0, 0, "", 22852));
        check(PrepareText.progressLine(40, false, 1234, 22852, "剩余约 1 分钟", 0).equals("40%，已完成 1,234 / 22,852 个着色器"), "outside the step: no time left");

        check(PrepareText.stepCountText("查找着色器", true, 1203, 1890, "").equals("查找着色器：1,203 / 1,890 个文件"), PrepareText.stepCountText("查找着色器", true, 1203, 1890, ""));
        check(PrepareText.stepCountText("查找着色器", true, 0, 1, "").equals("查找着色器：0 / 1 个文件"), "one file");
        check(PrepareText.stepCountText("查找着色器", true, 0, 0, "").equals("查找着色器"), "no count yet");
        check(PrepareText.stepCountText("查找着色器", true, 2, 5, "40%").equals("查找着色器：2 / 5 个文件，大文件进度 40%"), PrepareText.stepCountText("查找着色器", true, 2, 5, "40%"));
        check(PrepareText.stepCountText("转换游戏代码", false, 3, 12, "").equals("转换游戏代码：3 / 12"), "other steps: a count with no slash");
        plain(PrepareText.stepCountText("转换游戏代码", false, 3, 12, ""), "a step's count");
        check(PrepareText.stepCountText("检查游戏文件", false, 1, 1, "identify").equals("检查游戏文件"), "a step of one");

        check(PrepareText.needsPreparing(false, false, true).contains("继续准备"), "a stopped Prepare continues");
        check(PrepareText.needsPreparing(true, true, false).contains("未完成"), "unfinished code");
        check(PrepareText.needsPreparing(true, false, false).contains("无法读取"), "unreadable pack");
        check(PrepareText.needsPreparing(false, false, false).startsWith("尚未构建"), "no pack");

        System.out.println("ok " + n);
    }
}
