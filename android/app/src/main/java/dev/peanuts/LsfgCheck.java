package dev.peanuts;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure-Java PE32/PE32+ resource pre-check for Lossless.dll (matches dm/gfx/vk_android/lsfg/lsfg_dll.c).
 * Rejects non-PE files and DLLs missing the 25 performance-mode FP16 SPIR-V RCDATA shaders at import time.
 */
public final class LsfgCheck {
    private LsfgCheck() {}

    public static final int NATIVE_FP16_OFFSET = 49;
    public static final int SH_MIPMAPS = 255;
    public static final int SH_GENERATE = 256;
    public static final int MODULE_FIRST = 280;
    public static final int MODULE_LAST = 302;
    public static final int[] REQUIRED_IDS;
    private static final Set<Integer> REQUIRED_SET = new HashSet<>();

    static {
        REQUIRED_IDS = new int[2 + (MODULE_LAST - MODULE_FIRST + 1)];
        int k = 0;
        REQUIRED_IDS[k++] = SH_MIPMAPS + NATIVE_FP16_OFFSET;
        REQUIRED_IDS[k++] = SH_GENERATE + NATIVE_FP16_OFFSET;
        for (int id = MODULE_FIRST; id <= MODULE_LAST; id++) REQUIRED_IDS[k++] = id + NATIVE_FP16_OFFSET;
        for (int id : REQUIRED_IDS) REQUIRED_SET.add(id);
    }

    private static final int DOS_MAGIC = 0x5A4D;
    private static final long PE_SIGNATURE = 0x00004550L;
    private static final int PE32_MAGIC = 0x010B;
    private static final int PE32_PLUS_MAGIC = 0x020B;
    private static final int DOS_LFANEW_OFFSET = 0x3C;
    private static final int COFF_HEADER_SIZE = 20;
    private static final int OPTIONAL_HEADER_SIZE_OFFSET = 16;
    private static final int SECTION_HEADER_SIZE = 40;
    private static final int RESOURCE_DATA_DIRECTORY_INDEX = 2;
    private static final int DATA_DIRECTORY_ENTRY_SIZE = 8;
    private static final int RESOURCE_DIRECTORY_SIZE = 16;
    private static final int RESOURCE_NAMED_COUNT_OFFSET = 12;
    private static final int RESOURCE_ID_COUNT_OFFSET = 14;
    private static final int RESOURCE_ENTRY_SIZE = 8;
    private static final long RESOURCE_SUBDIRECTORY_FLAG = 0x80000000L;
    private static final long RESOURCE_TYPE_RCDATA = 10L;
    private static final long SPIRV_MAGIC = 0x07230203L;

    private static final String NOT_PE = "所选文件不是有效的 Windows DLL（PE 格式无效，请确认文件未损坏或未压缩打包）。";
    private static final String BAD_RES = "所选 DLL 的 PE 资源目录损坏，无法读取着色器资源。";
    private static final String NO_SHADERS = "该 DLL 不包含帧生成着色器资源（请确认选择的是 Lossless Scaling 的 Lossless.dll）。";

    /** Returns null when f is a PE32/PE32+ DLL holding all 25 valid SPIR-V shaders, or a user-facing error message. */
    public static String validate(File f) {
        if (f == null || !f.isFile()) return "所选文件不存在或无法读取。";
        long len = f.length();
        if (len < 64) return "所选文件过小，不是有效的 Windows DLL。";
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            if (rd16(raf, 0, len) != DOS_MAGIC) return NOT_PE;
            long pe = rd32(raf, DOS_LFANEW_OFFSET, len);
            if (pe < 0 || pe > len - 4 - COFF_HEADER_SIZE || rd32(raf, pe, len) != PE_SIGNATURE) return NOT_PE;
            int nsec = rd16(raf, pe + 6, len);
            int osz = rd16(raf, pe + 4 + OPTIONAL_HEADER_SIZE_OFFSET, len);
            if (nsec < 0 || osz < 0) return NOT_PE;
            long opt = pe + 4 + COFF_HEADER_SIZE;
            int om = rd16(raf, opt, len);
            if (om != PE32_MAGIC && om != PE32_PLUS_MAGIC) return NOT_PE;
            int ddOff = om == PE32_MAGIC ? 96 : 112;
            int minOpt = ddOff + (RESOURCE_DATA_DIRECTORY_INDEX + 1) * DATA_DIRECTORY_ENTRY_SIZE;
            if (osz < minOpt) return NO_SHADERS;
            long dd = opt + ddOff;
            int ns = Math.min(nsec, 96);
            long[] vsize = new long[ns], va = new long[ns], rsize = new long[ns], raw = new long[ns];
            long tab = opt + osz;
            for (int i = 0; i < ns; i++) {
                long o = tab + (long) i * SECTION_HEADER_SIZE;
                vsize[i] = rd32(raf, o + 8, len);
                va[i] = rd32(raf, o + 12, len);
                rsize[i] = rd32(raf, o + 16, len);
                raw[i] = rd32(raf, o + 20, len);
                if (vsize[i] < 0 || va[i] < 0 || rsize[i] < 0 || raw[i] < 0) return NOT_PE;
            }
            long rrva = rd32(raf, dd + RESOURCE_DATA_DIRECTORY_INDEX * DATA_DIRECTORY_ENTRY_SIZE, len);
            if (rrva <= 0) return NO_SHADERS;
            long base = rvaToOff(vsize, va, rsize, raw, ns, rrva);
            if (base < 0) return NOT_PE;
            Set<Integer> found = new HashSet<>();
            int res = scanRcdata(raf, len, vsize, va, rsize, raw, ns, base, found);
            if (res < 0) return BAD_RES;
            if (found.size() == REQUIRED_IDS.length) return null;
            if (found.isEmpty()) return NO_SHADERS;
            return "该 Lossless.dll 缺少性能模式所需的全部着色器（仅找到 " + found.size() + " / " + REQUIRED_IDS.length + " 个，版本可能过旧或不完整）。";
        } catch (IOException | SecurityException e) {
            return "无法读取所选文件：" + e.getMessage();
        }
    }

    private static int scanRcdata(RandomAccessFile raf, long len, long[] vsize, long[] va, long[] rsize, long[] raw, int ns, long base, Set<Integer> found) throws IOException {
        int nt = dirCount(raf, base, len, 4096);
        if (nt < 0) return -1;
        for (int a = 0; a < nt; a++) {
            long te = base + RESOURCE_DIRECTORY_SIZE + (long) a * RESOURCE_ENTRY_SIZE;
            long typeId = rd32(raf, te, len), typeOff = rd32(raf, te + 4, len);
            if (typeId < 0 || typeOff < 0) return -1;
            if ((typeId & RESOURCE_SUBDIRECTORY_FLAG) != 0 || typeId != RESOURCE_TYPE_RCDATA || (typeOff & RESOURCE_SUBDIRECTORY_FLAG) == 0) continue;
            long nameDir = base + (typeOff & ~RESOURCE_SUBDIRECTORY_FLAG);
            int nn = dirCount(raf, nameDir, len, 4096);
            if (nn < 0) return -1;
            for (int b = 0; b < nn; b++) {
                long ne = nameDir + RESOURCE_DIRECTORY_SIZE + (long) b * RESOURCE_ENTRY_SIZE;
                long nameId = rd32(raf, ne, len), nameOff = rd32(raf, ne + 4, len);
                if (nameId < 0 || nameOff < 0) return -1;
                if ((nameId & RESOURCE_SUBDIRECTORY_FLAG) != 0 || (nameOff & RESOURCE_SUBDIRECTORY_FLAG) == 0) continue;
                int id = (int) nameId;
                if (!REQUIRED_SET.contains(id)) continue;
                long langDir = base + (nameOff & ~RESOURCE_SUBDIRECTORY_FLAG);
                int nl = dirCount(raf, langDir, len, 64);
                if (nl < 0) return -1;
                for (int c = 0; c < nl; c++) {
                    long le = langDir + RESOURCE_DIRECTORY_SIZE + (long) c * RESOURCE_ENTRY_SIZE;
                    long langOff = rd32(raf, le + 4, len);
                    if (langOff < 0) return -1;
                    if ((langOff & RESOURCE_SUBDIRECTORY_FLAG) != 0) continue;
                    long leaf = base + langOff;
                    long dataRva = rd32(raf, leaf, len), sz = rd32(raf, leaf + 4, len);
                    if (dataRva < 0 || sz < 0) return -1;
                    if (sz == 0) continue;
                    long off = rvaToOff(vsize, va, rsize, raw, ns, dataRva);
                    if (off < 0 || off > len || len - off < sz) continue;
                    if (sz >= 20 && (sz % 4) == 0 && rd32(raf, off, len) == SPIRV_MAGIC) found.add(id);
                    break;
                }
            }
        }
        return 0;
    }

    private static int dirCount(RandomAccessFile raf, long dir, long len, int max) throws IOException {
        int nn = rd16(raf, dir + RESOURCE_NAMED_COUNT_OFFSET, len);
        int ni = rd16(raf, dir + RESOURCE_ID_COUNT_OFFSET, len);
        if (nn < 0 || ni < 0) return -1;
        int total = nn + ni;
        return Math.min(total, max);
    }

    private static long rvaToOff(long[] vsize, long[] va, long[] rsize, long[] raw, int ns, long rva) {
        for (int i = 0; i < ns; i++) {
            long span = Math.max(vsize[i], rsize[i]);
            if (span == 0 || rva < va[i]) continue;
            long rel = rva - va[i];
            if (rel < span) return raw[i] + rel;
        }
        return -1;
    }

    private static int rd16(RandomAccessFile raf, long off, long len) throws IOException {
        if (off < 0 || off > len - 2) return -1;
        raf.seek(off);
        int b0 = raf.read(), b1 = raf.read();
        if (b0 < 0 || b1 < 0) return -1;
        return b0 | (b1 << 8);
    }

    private static long rd32(RandomAccessFile raf, long off, long len) throws IOException {
        if (off < 0 || off > len - 4) return -1;
        raf.seek(off);
        int b0 = raf.read(), b1 = raf.read(), b2 = raf.read(), b3 = raf.read();
        if ((b0 | b1 | b2 | b3) < 0) return -1;
        return (b0 & 0xFFL) | ((b1 & 0xFFL) << 8) | ((b2 & 0xFFL) << 16) | ((b3 & 0xFFL) << 24);
    }
}
