// PEANUTS: LsfgCheck on the JVM (peanuts/tests/test_lsfg_check.py); prints "ok <n>" or throws
package dev.peanuts;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Arrays;

public final class LsfgCheckJvmTest {
    private static int n;

    private static void yes(boolean b, String what) {
        n++;
        if (!b) throw new AssertionError(what);
    }

    private static void eq(Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) throw new AssertionError("\nwant: " + want + "\n got: " + got);
    }

    private static File writeTemp(byte[] data) throws Exception {
        File f = File.createTempFile("lsfg_test_", ".dll");
        f.deleteOnExit();
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(data); }
        return f;
    }

    private static void put16(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >>> 8) & 0xFF);
    }

    private static void put32(byte[] b, int off, long v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >>> 8) & 0xFF);
        b[off + 2] = (byte) ((v >>> 16) & 0xFF);
        b[off + 3] = (byte) ((v >>> 24) & 0xFF);
    }

    private static byte[] spirv(boolean validMagic, int len) {
        byte[] b = new byte[len];
        if (len >= 4) put32(b, 0, validMagic ? 0x07230203L : 0xDEADBEEFL);
        if (len >= 8) put32(b, 4, 0x00010000L);
        return b;
    }

    private static byte[] buildPe(boolean pe32Plus, int[] ids, byte[][] payloads, boolean zeroRsrcDir, long overrideRsrcRva) throws Exception {
        int lfanew = 0x80;
        int osz = pe32Plus ? 240 : 224;
        int ddOff = pe32Plus ? 112 : 96;
        int opt = lfanew + 24;
        int secTab = opt + osz;
        int rawOff = 0x400;
        int rsrcVa = 0x2000;

        int cnt = ids.length;
        int l1Off = 0;
        int l2Off = 16 + 8;
        int l3Start = l2Off + 16 + cnt * 8;
        int leafStart = l3Start + cnt * (16 + 8);
        int dataStart = leafStart + cnt * 16;

        ByteArrayOutputStream rsrc = new ByteArrayOutputStream();
        byte[] hdr = new byte[dataStart];
        // Level 1: 1 ID entry (type = 10 RCDATA -> level 2)
        put16(hdr, l1Off + 14, 1);
        put32(hdr, l1Off + 16, 10L);
        put32(hdr, l1Off + 20, 0x80000000L | l2Off);
        // Level 2: cnt ID entries
        put16(hdr, l2Off + 14, cnt);
        int curData = dataStart;
        for (int i = 0; i < cnt; i++) {
            int l3 = l3Start + i * 24;
            int leaf = leafStart + i * 16;
            put32(hdr, l2Off + 16 + i * 8, ids[i] & 0xFFFFFFFFL);
            put32(hdr, l2Off + 20 + i * 8, 0x80000000L | l3);
            put16(hdr, l3 + 14, 1);
            put32(hdr, l3 + 16, 0x0409L);
            put32(hdr, l3 + 20, leaf);
            put32(hdr, leaf, (long) rsrcVa + curData);
            put32(hdr, leaf + 4, payloads[i].length);
            curData += payloads[i].length;
        }
        rsrc.write(hdr);
        for (byte[] p : payloads) rsrc.write(p);
        byte[] rsrcBytes = rsrc.toByteArray();

        byte[] img = new byte[rawOff + rsrcBytes.length];
        img[0] = 'M'; img[1] = 'Z';
        put32(img, 0x3C, lfanew);
        put32(img, lfanew, 0x00004550L);
        put16(img, lfanew + 6, 1);
        put16(img, lfanew + 20, osz);
        put16(img, opt, pe32Plus ? 0x020B : 0x010B);
        put32(img, opt + ddOff - 4, 16);
        if (!zeroRsrcDir) {
            put32(img, opt + ddOff + 2 * 8, overrideRsrcRva >= 0 ? overrideRsrcRva : rsrcVa);
            put32(img, opt + ddOff + 2 * 8 + 4, rsrcBytes.length);
        }
        img[secTab] = '.'; img[secTab + 1] = 'r'; img[secTab + 2] = 's'; img[secTab + 3] = 'r'; img[secTab + 4] = 'c';
        put32(img, secTab + 8, rsrcBytes.length);
        put32(img, secTab + 12, rsrcVa);
        put32(img, secTab + 16, rsrcBytes.length);
        put32(img, secTab + 20, rawOff);
        System.arraycopy(rsrcBytes, 0, img, rawOff, rsrcBytes.length);
        return img;
    }

    public static void main(String[] args) throws Exception {
        eq(25, LsfgCheck.REQUIRED_IDS.length);

        yes(LsfgCheck.validate(null) != null, "null file rejected");
        yes(LsfgCheck.validate(new File("/nonexistent/Lossless.dll")) != null, "missing file rejected");
        yes(LsfgCheck.validate(writeTemp(new byte[32])) != null, "tiny file rejected");
        yes(LsfgCheck.validate(writeTemp("PK\u0003\u0004not a dll".getBytes("UTF-8"))) != null, "zip rejected");

        int[] req = LsfgCheck.REQUIRED_IDS;
        int[] withExtra = new int[req.length + 2];
        withExtra[0] = 1;
        System.arraycopy(req, 0, withExtra, 1, req.length);
        withExtra[withExtra.length - 1] = 999;
        byte[][] validPayloads = new byte[withExtra.length][];
        for (int i = 0; i < withExtra.length; i++) validPayloads[i] = spirv(true, 20);

        eq("null", LsfgCheck.validate(writeTemp(buildPe(true, withExtra, validPayloads, false, -1))));
        eq("null", LsfgCheck.validate(writeTemp(buildPe(false, withExtra, validPayloads, false, -1))));

        // Zero resource directory
        String noRsrc = LsfgCheck.validate(writeTemp(buildPe(true, withExtra, validPayloads, true, -1)));
        yes(noRsrc != null && noRsrc.contains("着色器"), "zero resource dir rejected: " + noRsrc);

        // Bad resource RVA
        yes(LsfgCheck.validate(writeTemp(buildPe(true, withExtra, validPayloads, false, 0x99990000L))) != null, "bad rsrc RVA rejected");

        // Unrelated RCDATA only
        String wrongDll = LsfgCheck.validate(writeTemp(buildPe(true, new int[] {1, 2}, new byte[][] {spirv(true, 20), spirv(true, 20)}, false, -1)));
        yes(wrongDll != null && wrongDll.contains("不包含"), "unrelated DLL rejected: " + wrongDll);

        // Missing 1 module (24 / 25)
        int[] missingOne = new int[24];
        byte[][] payloads24 = new byte[24][];
        for (int i = 0; i < 24; i++) { missingOne[i] = req[i]; payloads24[i] = spirv(true, 20); }
        String partErr = LsfgCheck.validate(writeTemp(buildPe(true, missingOne, payloads24, false, -1)));
        yes(partErr != null && partErr.contains("24 / 25"), "24/25 missing rejected: " + partErr);

        // Invalid SPIR-V magic on 1 module
        byte[][] badMagic = new byte[req.length][];
        for (int i = 0; i < req.length; i++) badMagic[i] = spirv(i != 0, 20);
        String badMagicErr = LsfgCheck.validate(writeTemp(buildPe(true, req, badMagic, false, -1)));
        yes(badMagicErr != null && badMagicErr.contains("24 / 25"), "bad magic rejected: " + badMagicErr);

        // Unaligned SPIR-V payload on 1 module
        byte[][] badAlign = new byte[req.length][];
        for (int i = 0; i < req.length; i++) badAlign[i] = spirv(true, i == 5 ? 22 : 20);
        String badAlignErr = LsfgCheck.validate(writeTemp(buildPe(true, req, badAlign, false, -1)));
        yes(badAlignErr != null && badAlignErr.contains("24 / 25"), "unaligned SPIR-V rejected: " + badAlignErr);

        // Both PE32 and PE32+ resource-only Lossless DLLs are legal: the app consumes embedded SPIR-V, not Windows machine code.
        byte[][] validRequired = Arrays.copyOf(validPayloads, req.length);
        byte[] valid = buildPe(true, req, validRequired, false, -1);
        File installed = File.createTempFile("lsfg_install_", ".dll"); installed.deleteOnExit();
        Files.write(installed.toPath(), "previous-valid-copy".getBytes("UTF-8"));
        eq("null", LsfgImport.install(new ByteArrayInputStream(valid), installed));
        eq("null", LsfgCheck.validate(installed));
        byte[] beforeBadImport = Files.readAllBytes(installed.toPath());
        String importError = LsfgImport.install(new ByteArrayInputStream("not a dll".getBytes("UTF-8")), installed);
        yes(importError != null && importError.contains("PE"), "bad imported file has a visible validation error");
        yes(Arrays.equals(beforeBadImport, Files.readAllBytes(installed.toPath())), "failed import preserves the previous valid DLL");

        byte[] wrongArch = valid.clone(); put16(wrongArch, 0x80 + 24, 0x7777);
        String archErr = LsfgCheck.validate(writeTemp(wrongArch));
        yes(archErr != null, "unsupported PE optional-header architecture rejected");

        System.out.println("ok " + n);
    }
}
