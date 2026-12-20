// PEANUTS: ResourceSizeTable (RESTBL) parser, merger, and overlay size-grower.
// Layout of a decompressed RESTBL, little-endian:
//   "RESTBL" (6), u32 version (1), u32 name_len (160), u32 nhashed, u32 nnamed
//   hashed entries { u32 crc32, u32 size } * nhashed (sorted by crc32)
//   named entries  { char key[name_len], u32 size } * nnamed
#include "peanuts_restbl.h"

#include <dirent.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#ifdef DM_NUP_ZSTD
#define ZSTD_CONTENTSIZE_UNKNOWN (0ULL - 1)
#define ZSTD_CONTENTSIZE_ERROR   (0ULL - 2)
typedef struct ZSTD_DCtx_s ZSTD_DStream;
typedef struct ZSTD_DDict_s ZSTD_DDict;
typedef struct ZSTD_inBuffer_s {
    const void *src;
    size_t size;
    size_t pos;
} ZSTD_inBuffer;
typedef struct ZSTD_outBuffer_s {
    void *dst;
    size_t size;
    size_t pos;
} ZSTD_outBuffer;
unsigned long long ZSTD_getFrameContentSize(const void *src, size_t srcSize);
size_t ZSTD_decompress(void *dst, size_t dstCapacity, const void *src, size_t compressedSize);
unsigned ZSTD_getDictID_fromFrame(const void *src, size_t srcSize);
ZSTD_DDict *ZSTD_createDDict(const void *dictBuffer, size_t dictSize);
size_t ZSTD_freeDDict(ZSTD_DDict *ddict);
ZSTD_DStream *ZSTD_createDStream(void);
size_t ZSTD_initDStream(ZSTD_DStream *zds);
size_t ZSTD_DCtx_refDDict(ZSTD_DStream *dctx, const ZSTD_DDict *ddict);
size_t ZSTD_decompressStream(ZSTD_DStream *zds, ZSTD_outBuffer *output, ZSTD_inBuffer *input);
size_t ZSTD_freeDStream(ZSTD_DStream *zds);
unsigned ZSTD_isError(size_t code);
#endif

enum { RESTBL_MAX_RAW = 64u << 20 };

typedef struct {
    uint32_t hash;
    uint32_t size;
} RestblHashed;

struct Restbl {
    uint32_t version;
    uint32_t name_len;
    RestblHashed *hashed;
    size_t nhashed;
    size_t hashed_cap;
    uint8_t *named;
    size_t nnamed;
};

static uint16_t rd16(const uint8_t *p) {
    return (uint16_t)p[0] | ((uint16_t)p[1] << 8);
}

static uint32_t rd32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static void wr32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)v;
    p[1] = (uint8_t)(v >> 8);
    p[2] = (uint8_t)(v >> 16);
    p[3] = (uint8_t)(v >> 24);
}

static uint32_t crc32_of(const char *s) {
    uint32_t c = ~0u;
    for (; *s; s++) {
        c ^= (uint8_t)*s;
        for (int k = 0; k < 8; k++) c = (c >> 1) ^ (0xEDB88320u & (0u - (c & 1u)));
    }
    return ~c;
}

static int hashed_cmp(const void *a, const void *b) {
    const RestblHashed *ha = (const RestblHashed *)a;
    const RestblHashed *hb = (const RestblHashed *)b;
    if (ha->hash < hb->hash) return -1;
    if (ha->hash > hb->hash) return 1;
    return 0;
}

Restbl *restbl_parse(const uint8_t *data, size_t n) {
    if (!data || n < 22 || memcmp(data, "RESTBL", 6)) return NULL;
    uint32_t version = rd32(data + 6);
    uint32_t name_len = rd32(data + 10);
    uint32_t nh = rd32(data + 14);
    uint32_t nn = rd32(data + 18);
    if (!name_len || name_len > 4096) return NULL;
    uint64_t expected = (uint64_t)nh * 8ull + (uint64_t)nn * ((uint64_t)name_len + 4ull);
    if (expected != (uint64_t)(n - 22)) return NULL;

    Restbl *t = calloc(1, sizeof *t);
    if (!t) return NULL;
    t->version = version;
    t->name_len = name_len;
    t->hashed_cap = nh ? (size_t)nh : 1;
    t->hashed = malloc(t->hashed_cap * sizeof *t->hashed);
    t->named = malloc((size_t)nn * ((size_t)name_len + 4) + 1);
    if (!t->hashed || !t->named) {
        restbl_free(t);
        return NULL;
    }
    int sorted = 1;
    for (uint32_t i = 0; i < nh; i++) {
        t->hashed[i].hash = rd32(data + 22 + (size_t)i * 8);
        t->hashed[i].size = rd32(data + 26 + (size_t)i * 8);
        if (i > 0 && t->hashed[i].hash < t->hashed[i - 1].hash) sorted = 0;
    }
    t->nhashed = nh;
    if (!sorted && t->nhashed > 1) {
        qsort(t->hashed, t->nhashed, sizeof *t->hashed, hashed_cmp);
        // Deduplicate identical hashes if an unsorted mod table carried duplicates, keeping max size.
        size_t w = 0;
        for (size_t i = 0; i < t->nhashed; i++) {
            if (w > 0 && t->hashed[w - 1].hash == t->hashed[i].hash) {
                if (t->hashed[i].size > t->hashed[w - 1].size) t->hashed[w - 1].size = t->hashed[i].size;
            } else {
                t->hashed[w++] = t->hashed[i];
            }
        }
        t->nhashed = w;
    }
    if (nn) memcpy(t->named, data + 22 + (size_t)nh * 8, (size_t)nn * ((size_t)name_len + 4));
    t->nnamed = nn;
    return t;
}

void restbl_free(Restbl *t) {
    if (!t) return;
    free(t->hashed);
    free(t->named);
    free(t);
}

static int ends_with(const char *s, const char *suf) {
    size_t sl = strlen(s), tl = strlen(suf);
    return sl >= tl && !strcmp(s + sl - tl, suf);
}

int restbl_is_compressed_name(const char *name) {
    return name && ends_with(name, ".zs");
}

int restbl_is_table_name(const char *leaf) {
    if (!leaf) return 0;
    return !strncmp(leaf, "ResourceSizeTable.", 18) && (ends_with(leaf, ".rsizetable") || ends_with(leaf, ".rsizetable.zs"));
}

static int restbl_is_mc(const char *path) {
    return path && ends_with(path, ".mc");
}

const char *restbl_key(const char *path, char *buf, size_t n) {
    if (!n) return "";
    if (!path) {
        buf[0] = 0;
        return buf;
    }
    while (*path == '/') path++;
    size_t len = strlen(path);
    if (len >= 3 && (!strcmp(path + len - 3, ".zs") || !strcmp(path + len - 3, ".mc"))) len -= 3;
    if (len >= n) len = n - 1;
    memcpy(buf, path, len);
    buf[len] = 0;
    return buf;
}

static uint8_t *named_of(const Restbl *t, const char *key) {
    size_t len = strlen(key);
    if (len >= t->name_len) return NULL;
    for (size_t i = 0; i < t->nnamed; i++) {
        uint8_t *e = t->named + i * ((size_t)t->name_len + 4);
        if (!memcmp(e, key, len + 1)) return e;
    }
    return NULL;
}

static size_t hashed_at(const Restbl *t, uint32_t hash) {
    size_t lo = 0, hi = t->nhashed;
    while (lo < hi) {
        size_t m = lo + (hi - lo) / 2;
        if (t->hashed[m].hash < hash) lo = m + 1;
        else hi = m;
    }
    return lo;
}

int restbl_get(const Restbl *t, const char *key, uint32_t *size_out) {
    if (!t || !key) return 0;
    const uint8_t *e = named_of(t, key);
    if (e) {
        if (size_out) *size_out = rd32(e + t->name_len);
        return 1;
    }
    uint32_t h = crc32_of(key);
    size_t i = hashed_at(t, h);
    if (i < t->nhashed && t->hashed[i].hash == h) {
        if (size_out) *size_out = t->hashed[i].size;
        return 1;
    }
    return 0;
}

static int raise_hash(Restbl *t, uint32_t h, uint32_t size) {
    size_t i = hashed_at(t, h);
    if (i < t->nhashed && t->hashed[i].hash == h) {
        if (t->hashed[i].size >= size) return 0;
        t->hashed[i].size = size;
        return 1;
    }
    if (t->nhashed == t->hashed_cap) {
        size_t cap = t->hashed_cap ? t->hashed_cap * 2 : 16;
        RestblHashed *grown = realloc(t->hashed, cap * sizeof *grown);
        if (!grown) return 0;
        t->hashed = grown;
        t->hashed_cap = cap;
    }
    if (i < t->nhashed) memmove(t->hashed + i + 1, t->hashed + i, (t->nhashed - i) * sizeof *t->hashed);
    t->hashed[i].hash = h;
    t->hashed[i].size = size;
    t->nhashed++;
    return 1;
}

int restbl_raise(Restbl *t, const char *key, uint32_t size) {
    if (!t || !key) return 0;
    uint8_t *e = named_of(t, key);
    if (!e) return raise_hash(t, crc32_of(key), size);
    if (rd32(e + t->name_len) >= size) return 0;
    wr32(e + t->name_len, size);
    return 1;
}

int restbl_merge(Restbl *t, const Restbl *base, const Restbl *shipped) {
    if (!t || !base || !shipped) return 0;
    int raised = 0;
    for (size_t i = 0; i < shipped->nhashed; i++) {
        RestblHashed s = shipped->hashed[i];
        size_t k = hashed_at(base, s.hash);
        if (k < base->nhashed && base->hashed[k].hash == s.hash && base->hashed[k].size >= s.size) continue;
        raised += raise_hash(t, s.hash, s.size);
    }
    if (shipped->name_len != t->name_len) return raised;
    for (size_t i = 0; i < shipped->nnamed; i++) {
        const uint8_t *e = shipped->named + i * ((size_t)shipped->name_len + 4);
        char key[4097];
        memcpy(key, e, shipped->name_len);
        key[shipped->name_len] = 0;
        uint32_t size = rd32(e + shipped->name_len), have = 0;
        if (restbl_get(base, key, &have) && have >= size) continue;
        uint8_t *mine = named_of(t, key);
        if (mine) {
            if (rd32(mine + t->name_len) < size) {
                wr32(mine + t->name_len, size);
                raised++;
            }
            continue;
        }
        uint8_t *grown = realloc(t->named, (t->nnamed + 1) * ((size_t)t->name_len + 4));
        if (!grown) return raised;
        t->named = grown;
        memcpy(t->named + t->nnamed * ((size_t)t->name_len + 4), e, (size_t)t->name_len + 4);
        t->nnamed++;
        raised++;
    }
    return raised;
}

uint8_t *restbl_write(const Restbl *t, size_t *n_out) {
    if (!t || !n_out) return NULL;
    size_t size = 22 + t->nhashed * 8 + t->nnamed * ((size_t)t->name_len + 4);
    uint8_t *out = malloc(size);
    if (!out) return NULL;
    memcpy(out, "RESTBL", 6);
    wr32(out + 6, t->version);
    wr32(out + 10, t->name_len);
    wr32(out + 14, (uint32_t)t->nhashed);
    wr32(out + 18, (uint32_t)t->nnamed);
    for (size_t i = 0; i < t->nhashed; i++) {
        wr32(out + 22 + i * 8, t->hashed[i].hash);
        wr32(out + 26 + i * 8, t->hashed[i].size);
    }
    if (t->nnamed) memcpy(out + 22 + t->nhashed * 8, t->named, t->nnamed * ((size_t)t->name_len + 4));
    *n_out = size;
    return out;
}

static unsigned type_factor(const char *key) {
    static const struct {
        const char *ext;
        unsigned f;
    } types[] = {
        {"bfres", 1500},   {"bkres", 2050}, {"bgyml", 3850}, {"asb", 1400},    {"bstar", 1200},
        {"bphsc", 1100},   {"byml", 1000},  {"txtg", 1000},  {"pack", 1000},   {"bntx", 1000},
        {"bphsh", 1000},   {"vsts", 1000},  {"ainb", 1000},  {"bphnm", 1000},  {"bars", 1000},
        {"chunk", 1000},   {"bfevfl", 1000},{"quad", 1000},  {"baev", 1000},   {"bcul", 1000},
        {"crbin", 1000},   {"wbr", 1000},   {"bhtmp", 1000}, {"dpi", 1000},    {"cai", 1000},
        {"png", 1000},     {"cutinfo", 1000},{"blwp", 1000}, {"sarc", 1000},   {"tscb", 1000},
        {"bfsha", 1000},   {"jpg", 1000},   {"beco", 1000},  {"bfarc", 1000},  {"blarc", 1000},
        {"belnk", 1000},   {"genvb", 1000}, {"bnsh", 1000},  {"bslnk", 1000},  {"baatarc", 1000},
        {"bagst", 1000},   {"bwav", 0},     {"webm", 0},
    };
    const char *slash = strrchr(key, '/');
    const char *leaf = slash ? slash + 1 : key;
    const char *dot = strrchr(leaf, '.');
    if (!dot) return 1500;
    for (size_t i = 0; i < sizeof types / sizeof *types; i++) {
        if (!strcmp(dot + 1, types[i].ext)) return types[i].f;
    }
    return 1500;
}

static uint32_t clamp32(uint64_t v) {
    return v > 0xFFFFFFF0u ? 0xFFFFFFF0u : (uint32_t)v;
}

uint32_t restbl_estimate(const char *key, uint64_t size) {
    unsigned f = type_factor(key);
    if (!f) return 0;
    uint64_t e = (size * f + 999) / 1000 + 8192;
    return clamp32((e + 4095) & ~(uint64_t)4095);
}

uint32_t restbl_grow(const char *key, uint32_t entry, uint64_t old_size, uint64_t new_size, int scaled) {
    if (new_size <= old_size) return entry;
    if (scaled) return clamp32(old_size ? ((uint64_t)entry * new_size + old_size - 1) / old_size : restbl_estimate(key, new_size * 8));
    unsigned f = type_factor(key);
    if (!f) return entry;
    uint64_t e = (uint64_t)entry + ((new_size - old_size) * f + 999) / 1000;
    return clamp32((e + 31) & ~(uint64_t)31);
}

uint64_t restbl_content_size(const uint8_t *head, size_t n, uint64_t total) {
    static const uint8_t did_bytes[4] = {0, 1, 2, 4};
    if (!head || n < 6 || rd32(head) != 0xFD2FB528u) return total;
    uint8_t fhd = head[4];
    int single = (fhd >> 5) & 1;
    int fcs = fhd >> 6;
    size_t at = 5 + (!single) + did_bytes[fhd & 3];
    size_t len = fcs ? (size_t)1u << fcs : (size_t)single;
    if (!len || at + len > n) return total * 4;
    uint64_t v = 0;
    for (size_t i = 0; i < len; i++) v |= (uint64_t)head[at + i] << (8 * i);
    return len == 2 ? v + 256 : v;
}

typedef struct {
    uint32_t ids[16];
#ifdef DM_NUP_ZSTD
    ZSTD_DDict *dd[16];
#endif
    size_t count;
} RestblDicts;

#ifdef DM_NUP_ZSTD
static const ZSTD_DDict *dicts_find(const RestblDicts *dicts, unsigned did) {
    if (!dicts || !did) return NULL;
    for (size_t i = 0; i < dicts->count; i++) {
        if (dicts->ids[i] == did) return dicts->dd[i];
    }
    return NULL;
}

static uint8_t *restbl_zstd_decompress_dicts(const RestblDicts *dicts, const uint8_t *z, size_t n, size_t *raw_out) {
    if (!z || n < 4 || rd32(z) != 0xFD2FB528u) return NULL;
    unsigned did = ZSTD_getDictID_fromFrame(z, n);
    const ZSTD_DDict *dd = NULL;
    if (did) {
        dd = dicts_find(dicts, did);
        if (!dd) return NULL;
    }
    unsigned long long known = ZSTD_getFrameContentSize(z, n);
    if (known == ZSTD_CONTENTSIZE_ERROR) return NULL;
    if (known != ZSTD_CONTENTSIZE_UNKNOWN && known > RESTBL_MAX_RAW) return NULL;

    ZSTD_DStream *zs = ZSTD_createDStream();
    if (!zs) return NULL;
    size_t init_r = ZSTD_initDStream(zs);
    if (ZSTD_isError(init_r) || (dd && ZSTD_isError(ZSTD_DCtx_refDDict(zs, dd)))) {
        ZSTD_freeDStream(zs);
        return NULL;
    }
    size_t cap = known != ZSTD_CONTENTSIZE_UNKNOWN ? (known ? (size_t)known : 1) : (n * 4 < 4096 ? 4096 : n * 4);
    if (cap > RESTBL_MAX_RAW) cap = RESTBL_MAX_RAW;
    uint8_t *buf = malloc(cap);
    if (!buf) {
        ZSTD_freeDStream(zs);
        return NULL;
    }
    ZSTD_inBuffer in = {z, n, 0};
    ZSTD_outBuffer out = {buf, cap, 0};
    int ok = 0;
    for (;;) {
        size_t ret = ZSTD_decompressStream(zs, &out, &in);
        if (ZSTD_isError(ret)) break;
        if (ret == 0 && in.pos == in.size) {
            ok = 1;
            break;
        }
        if (out.pos == out.size) {
            if (cap >= RESTBL_MAX_RAW) break;
            size_t next_cap = cap * 2;
            if (next_cap > RESTBL_MAX_RAW) next_cap = RESTBL_MAX_RAW;
            uint8_t *grown = realloc(buf, next_cap);
            if (!grown) break;
            buf = grown;
            cap = next_cap;
            out.dst = buf;
            out.size = cap;
        } else if (in.pos == in.size && ret > 0) {
            break;   // truncated stream
        }
    }
    ZSTD_freeDStream(zs);
    if (!ok) {
        free(buf);
        return NULL;
    }
    *raw_out = out.pos;
    return buf;
}

static uint8_t *restbl_zstd_decompress_stream(const void *z, size_t n, size_t *raw_out) {
    return restbl_zstd_decompress_dicts(NULL, (const uint8_t *)z, n, raw_out);
}
#endif

Restbl *restbl_unpack(const void *data, size_t n, int compressed) {
    if (!data || !n) return NULL;
    if (!compressed) {
        // Also tolerate raw RESTBL even if extension is .rsizetable, or zstd if magic matches
        if (n >= 6 && !memcmp(data, "RESTBL", 6)) return restbl_parse((const uint8_t *)data, n);
        if (n < 4 || rd32((const uint8_t *)data) != 0xFD2FB528u) return NULL;
    }
#ifdef DM_NUP_ZSTD
    unsigned long long raw = ZSTD_getFrameContentSize(data, n);
    if (raw == ZSTD_CONTENTSIZE_ERROR) return NULL;
    if (raw == ZSTD_CONTENTSIZE_UNKNOWN) {
        size_t dn = 0;
        uint8_t *d = restbl_zstd_decompress_stream(data, n, &dn);
        if (!d) return NULL;
        Restbl *t = restbl_parse(d, dn);
        free(d);
        return t;
    }
    if (raw > RESTBL_MAX_RAW) return NULL;
    uint8_t *d = malloc((size_t)raw ? (size_t)raw : 1);
    if (!d) return NULL;
    size_t got = ZSTD_decompress(d, (size_t)raw, data, n);
    Restbl *t = (!ZSTD_isError(got) && got == raw) ? restbl_parse(d, (size_t)raw) : NULL;
    free(d);
    return t;
#else
    return NULL;
#endif
}

static uint8_t *zstd_raw_frame(const uint8_t *raw, size_t n, size_t *zn_out) {
    const size_t block = 128u << 10;
    size_t cap = 13 + n + 3 * (n / block + 1);
    uint8_t *z = malloc(cap);
    if (!z) return NULL;
    wr32(z, 0xFD2FB528u);
    z[4] = 0xE0;   // single segment, 8-byte content size, no checksum/dict
    for (int i = 0; i < 8; i++) z[5 + i] = (uint8_t)((uint64_t)n >> (8 * i));
    size_t at = 13, off = 0;
    do {
        size_t c = (n - off < block) ? (n - off) : block;
        uint32_t hdr = (off + c == n ? 1u : 0u) | ((uint32_t)c << 3);
        z[at] = (uint8_t)hdr;
        z[at + 1] = (uint8_t)(hdr >> 8);
        z[at + 2] = (uint8_t)(hdr >> 16);
        at += 3;
        if (c) memcpy(z + at, raw + off, c);
        at += c;
        off += c;
    } while (off < n);
    *zn_out = at;
    return z;
}

uint8_t *restbl_pack(const Restbl *t, size_t *zn_out) {
    size_t rn = 0;
    uint8_t *raw = restbl_write(t, &rn);
    if (!raw) return NULL;
    uint8_t *z = zstd_raw_frame(raw, rn, zn_out);
    free(raw);
    return z;
}

// ---- Overlay preparation helpers

static uint8_t *read_host_file(const char *path, size_t *n_out, size_t cap) {
    FILE *f = fopen(path, "rb");
    if (!f) return NULL;
    struct stat st;
    if (fstat(fileno(f), &st) || !S_ISREG(st.st_mode) || st.st_size < 0 || (uint64_t)st.st_size > cap) {
        fclose(f);
        return NULL;
    }
    size_t sz = (size_t)st.st_size;
    uint8_t *b = malloc(sz ? sz : 1);
    if (!b) {
        fclose(f);
        return NULL;
    }
    size_t got = sz ? fread(b, 1, sz, f) : 0;
    fclose(f);
    if (got != sz) {
        free(b);
        return NULL;
    }
    *n_out = sz;
    return b;
}

static int read_host_head(const char *path, uint64_t *total_out, uint8_t head_out[18], size_t *head_len_out) {
    struct stat st;
    if (stat(path, &st) || !S_ISREG(st.st_mode)) return 0;
    *total_out = (uint64_t)st.st_size;
    *head_len_out = 0;
    FILE *f = fopen(path, "rb");
    if (f) {
        *head_len_out = fread(head_out, 1, 18, f);
        fclose(f);
    }
    return 1;
}

static uint64_t fnv1a_str(const char *s) {
    uint64_t h = 1469598103934665603ull;
    while (*s) {
        h ^= (uint8_t)*s++;
        h *= 1099511628211ull;
    }
    return h;
}

typedef struct {
    char **keys;
    size_t count;
    size_t cap;   // power of 2
} SeenSet;

static int seen_add(SeenSet *set, const char *rel) {
    if ((set->count + 1) * 2 >= set->cap) {
        size_t ncap = set->cap ? set->cap * 2 : 128;
        char **nk = calloc(ncap, sizeof *nk);
        if (!nk) return -1;
        for (size_t i = 0; i < set->cap; i++) {
            if (!set->keys[i]) continue;
            size_t idx = (size_t)(fnv1a_str(set->keys[i]) & (ncap - 1));
            while (nk[idx]) idx = (idx + 1) & (ncap - 1);
            nk[idx] = set->keys[i];
        }
        free(set->keys);
        set->keys = nk;
        set->cap = ncap;
    }
    size_t idx = (size_t)(fnv1a_str(rel) & (set->cap - 1));
    while (set->keys[idx]) {
        if (!strcmp(set->keys[idx], rel)) return 0;   // already shadowed by higher-priority root
        idx = (idx + 1) & (set->cap - 1);
    }
    set->keys[idx] = strdup(rel);
    if (!set->keys[idx]) return -1;
    set->count++;
    return 1;
}

static void seen_free(SeenSet *set) {
    for (size_t i = 0; i < set->cap; i++) free(set->keys[i]);
    free(set->keys);
    memset(set, 0, sizeof *set);
}

static int mkdir_p(const char *dir) {
    char buf[1280];
    size_t n = strlen(dir);
    if (!n || n >= sizeof buf) return -1;
    memcpy(buf, dir, n + 1);
    for (char *p = buf + 1; *p; p++) {
        if (*p == '/') {
            *p = 0;
            if (mkdir(buf, 0755) && errno != EEXIST) return -1;
            *p = '/';
        }
    }
    if (mkdir(buf, 0755) && errno != EEXIST) return -1;
    return 0;
}

typedef struct {
    const Restbl *base;
    Restbl *out;
    const RestblBase *base_lookup;
    const RestblDicts *dicts;
    SeenSet *seen;
    int merged;
    int raised;
    int estimated;
} WalkCtx;

typedef struct {
    const char *name;
    const uint8_t *data;
    size_t len;
} SarcMember;

typedef struct {
    SarcMember *ents;
    size_t n;
} SarcView;

static const char *sarc_norm_name(const char *s) {
    while (*s == '/') s++;
    return s;
}

static int sarc_member_cmp(const void *a, const void *b) {
    const SarcMember *ma = (const SarcMember *)a;
    const SarcMember *mb = (const SarcMember *)b;
    return strcmp(sarc_norm_name(ma->name), sarc_norm_name(mb->name));
}

static int sarc_parse(const uint8_t *buf, size_t n, SarcView *out) {
    memset(out, 0, sizeof *out);
    if (!buf || n < 0x28 || memcmp(buf, "SARC", 4) != 0) return 0;
    uint16_t hdr_len = rd16(buf + 4);
    uint16_t bom = rd16(buf + 6);
    uint32_t data_off = rd32(buf + 12);
    if (hdr_len != 0x14 || bom != 0xFEFF || data_off > n) return 0;

    size_t sfat_off = hdr_len;
    if (sfat_off + 12 > n || memcmp(buf + sfat_off, "SFAT", 4) != 0) return 0;
    uint16_t sfat_hdr = rd16(buf + sfat_off + 4);
    uint16_t count = rd16(buf + sfat_off + 6);
    if (sfat_hdr < 12) return 0;

    size_t entries_off = sfat_off + sfat_hdr;
    uint64_t sfnt_off64 = (uint64_t)entries_off + (uint64_t)count * 16ull;
    if (sfnt_off64 + 8ull > data_off) return 0;
    size_t sfnt_off = (size_t)sfnt_off64;
    if (memcmp(buf + sfnt_off, "SFNT", 4) != 0 || rd16(buf + sfnt_off + 4) < 8) return 0;

    size_t names_off = sfnt_off + rd16(buf + sfnt_off + 4);
    size_t names_end = data_off;
    if (names_off > names_end) return 0;

    if (!count) return 1;
    out->ents = calloc(count, sizeof *out->ents);
    if (!out->ents) return 0;

    for (uint16_t i = 0; i < count; i++) {
        const uint8_t *e = buf + entries_off + (size_t)i * 16u;
        uint32_t name_word = rd32(e + 4);
        uint32_t start = rd32(e + 8);
        uint32_t end = rd32(e + 12);
        if (!((name_word >> 24) & 1u)) continue;
        size_t noff = (size_t)(name_word & 0xFFFFFFu) * 4u;
        if (noff >= names_end - names_off) continue;
        const char *nm = (const char *)(buf + names_off + noff);
        if (!memchr(nm, 0, names_end - (names_off + noff))) continue;
        if (start > end || (uint64_t)data_off + (uint64_t)end > n) continue;
        out->ents[out->n++] = (SarcMember){nm, buf + data_off + start, (size_t)(end - start)};
    }
    return 1;
}

static void sarc_free(SarcView *s) {
    free(s->ents);
    s->ents = NULL;
    s->n = 0;
}

static const SarcMember *sarc_find(const SarcView *sorted, const char *name) {
    if (!sorted || !sorted->n || !name) return NULL;
    SarcMember key = {name, NULL, 0};
    return (const SarcMember *)bsearch(&key, sorted->ents, sorted->n, sizeof *sorted->ents, sarc_member_cmp);
}

static uint8_t *unpack_payload_alloc(const RestblDicts *dicts, const uint8_t *raw, size_t rn, size_t *out_n, int *owned) {
    *owned = 0;
    if (!raw || rn < 4) return NULL;
    if (!memcmp(raw, "SARC", 4)) {
        *out_n = rn;
        return (uint8_t *)(uintptr_t)raw;
    }
#ifdef DM_NUP_ZSTD
    if (rd32(raw) == 0xFD2FB528u) {
        uint8_t *dec = restbl_zstd_decompress_dicts(dicts, raw, rn, out_n);
        if (dec) *owned = 1;
        return dec;
    }
#else
    (void)dicts;
#endif
    return NULL;
}

static void dicts_load_from_sarc(RestblDicts *dicts, const uint8_t *zb, size_t zn) {
#ifdef DM_NUP_ZSTD
    if (!zb || zn < 4) return;
    size_t sn = 0;
    int owned = 0;
    uint8_t *sb = unpack_payload_alloc(NULL, zb, zn, &sn, &owned);
    if (!sb) return;
    SarcView sv;
    if (sarc_parse(sb, sn, &sv)) {
        for (size_t i = 0; i < sv.n && dicts->count < 16; i++) {
            const uint8_t *m = sv.ents[i].data;
            size_t ml = sv.ents[i].len;
            if (ml < 8 || rd32(m) != 0xEC30A437u) continue;
            uint32_t did = rd32(m + 4);
            if (!did || dicts_find(dicts, did)) continue;
            ZSTD_DDict *dd = ZSTD_createDDict(m, ml);
            if (dd) {
                dicts->ids[dicts->count] = did;
                dicts->dd[dicts->count] = dd;
                dicts->count++;
            }
        }
        sarc_free(&sv);
    }
    if (owned) free(sb);
#else
    (void)dicts; (void)zb; (void)zn;
#endif
}

static void dicts_load(RestblDicts *dicts, const char *const *roots, size_t nroots, const RestblBase *base_lookup) {
    memset(dicts, 0, sizeof *dicts);
    for (size_t i = 0; i < nroots && dicts->count < 16; i++) {
        if (!roots[i] || !*roots[i]) continue;
        char p[1536];
        if (snprintf(p, sizeof p, "%s/Pack/ZsDic.pack.zs", roots[i]) >= (int)sizeof p) continue;
        size_t zn = 0;
        uint8_t *zb = read_host_file(p, &zn, RESTBL_MAX_RAW);
        if (zb) {
            dicts_load_from_sarc(dicts, zb, zn);
            free(zb);
            if (dicts->count > 0) return;
        }
    }
    if (base_lookup && base_lookup->read_file) {
        size_t zn = 0;
        uint8_t *zb = base_lookup->read_file(base_lookup->ctx, "Pack/ZsDic.pack.zs", &zn, RESTBL_MAX_RAW);
        if (zb) {
            dicts_load_from_sarc(dicts, zb, zn);
            free(zb);
        }
    }
}

static void dicts_free(RestblDicts *dicts) {
#ifdef DM_NUP_ZSTD
    for (size_t i = 0; i < dicts->count; i++) ZSTD_freeDDict(dicts->dd[i]);
#endif
    memset(dicts, 0, sizeof *dicts);
}

static int is_sarc_pack_name(const char *rel) {
    return rel && (ends_with(rel, ".pack") || ends_with(rel, ".pack.zs") || ends_with(rel, ".sarc") || ends_with(rel, ".sarc.zs"));
}

static uint8_t *read_base_pack(const RestblBase *base_lookup, const char *rel, size_t *len_out) {
    if (!base_lookup || !base_lookup->read_file || !rel) return NULL;
    uint8_t *b = base_lookup->read_file(base_lookup->ctx, rel, len_out, RESTBL_MAX_RAW);
    if (b) return b;
    char alt[1088];
    size_t rl = strlen(rel);
    if (ends_with(rel, ".zs") && rl > 3 && rl - 3 < sizeof alt) {
        memcpy(alt, rel, rl - 3);
        alt[rl - 3] = 0;
        return base_lookup->read_file(base_lookup->ctx, alt, len_out, RESTBL_MAX_RAW);
    }
    if (!ends_with(rel, ".zs") && rl + 3 < sizeof alt) {
        snprintf(alt, sizeof alt, "%s.zs", rel);
        return base_lookup->read_file(base_lookup->ctx, alt, len_out, RESTBL_MAX_RAW);
    }
    return NULL;
}

static void inspect_sarc_pack(WalkCtx *ctx, const char *rel, const char *full) {
    if (!strcmp(rel, "Pack/ZsDic.pack.zs")) return;
    size_t fn = 0;
    uint8_t *fb = read_host_file(full, &fn, RESTBL_MAX_RAW);
    if (!fb) return;

    size_t raw_n = 0;
    int raw_owned = 0;
    uint8_t *raw = unpack_payload_alloc(ctx->dicts, fb, fn, &raw_n, &raw_owned);
    if (!raw) {
        free(fb);
        return;
    }

    SarcView ov;
    if (!sarc_parse(raw, raw_n, &ov) || !ov.n) {
        sarc_free(&ov);
        if (raw_owned) free(raw);
        free(fb);
        return;
    }

    uint8_t *base_raw_file = NULL, *base_sarc_buf = NULL;
    int base_sarc_owned = 0;
    SarcView base_sv = {0};
    int have_base = 0;
    size_t bfn = 0;
    base_raw_file = read_base_pack(ctx->base_lookup, rel, &bfn);
    if (base_raw_file) {
        size_t bsn = 0;
        base_sarc_buf = unpack_payload_alloc(ctx->dicts, base_raw_file, bfn, &bsn, &base_sarc_owned);
        if (base_sarc_buf && sarc_parse(base_sarc_buf, bsn, &base_sv)) {
            if (base_sv.n > 1) qsort(base_sv.ents, base_sv.n, sizeof *base_sv.ents, sarc_member_cmp);
            have_base = 1;
        }
    }

    for (size_t i = 0; i < ov.n; i++) {
        const SarcMember *m = &ov.ents[i];
        const char *mname = sarc_norm_name(m->name);
        if (!mname[0]) continue;
        char mkey[1024];
        restbl_key(mname, mkey, sizeof mkey);
        int mc = restbl_is_mc(mname);
        uint64_t new_size = mc ? (uint64_t)m->len : restbl_content_size(m->data, m->len < 18 ? m->len : 18, (uint64_t)m->len);

        uint32_t entry = 0;
        if (restbl_get(ctx->base, mkey, &entry)) {
            const SarcMember *bm = have_base ? sarc_find(&base_sv, mname) : NULL;
            uint32_t want;
            if (bm) {
                uint64_t old_size = mc ? (uint64_t)bm->len : restbl_content_size(bm->data, bm->len < 18 ? bm->len : 18, (uint64_t)bm->len);
                want = restbl_grow(mkey, entry, old_size, new_size, mc);
            } else {
                want = restbl_estimate(mkey, mc ? new_size * 8 : new_size);
            }
            if (want > entry) ctx->raised += restbl_raise(ctx->out, mkey, want);
        } else {
            uint32_t want = restbl_estimate(mkey, mc ? new_size * 8 : new_size);
            if (want) {
                uint32_t cur = 0;
                int existed = restbl_get(ctx->out, mkey, &cur);
                if (restbl_raise(ctx->out, mkey, want)) {
                    ctx->raised++;
                    if (!existed) ctx->estimated++;
                }
            }
        }
    }

    sarc_free(&base_sv);
    if (base_sarc_owned) free(base_sarc_buf);
    free(base_raw_file);
    sarc_free(&ov);
    if (raw_owned) free(raw);
    free(fb);
}

static void walk_overlay(WalkCtx *ctx, const char *root_dir, const char *rel_prefix, int depth) {
    if (depth > 64) return;
    char dir_path[1280];
    if (rel_prefix[0]) snprintf(dir_path, sizeof dir_path, "%s/%s", root_dir, rel_prefix);
    else snprintf(dir_path, sizeof dir_path, "%s", root_dir);

    DIR *d = opendir(dir_path);
    if (!d) return;
    struct dirent *e;
    while ((e = readdir(d))) {
        if (!strcmp(e->d_name, ".") || !strcmp(e->d_name, "..")) continue;
        char rel[1024], full[1536];
        if (rel_prefix[0]) {
            if (snprintf(rel, sizeof rel, "%s/%s", rel_prefix, e->d_name) >= (int)sizeof rel) continue;
        } else {
            if (snprintf(rel, sizeof rel, "%s", e->d_name) >= (int)sizeof rel) continue;
        }
        if (snprintf(full, sizeof full, "%s/%s", root_dir, rel) >= (int)sizeof full) continue;

        struct stat st;
        if (stat(full, &st)) continue;
        if (S_ISDIR(st.st_mode)) {
            walk_overlay(ctx, root_dir, rel, depth + 1);
            continue;
        }
        if (!S_ISREG(st.st_mode)) continue;

        // Mod-shipped RESTBL files are merged separately rather than treated as generic data files.
        if (!strncmp(rel, "System/Resource/", 16) && restbl_is_table_name(e->d_name)) {
            size_t zn = 0;
            uint8_t *zb = read_host_file(full, &zn, RESTBL_MAX_RAW);
            Restbl *shipped = zb ? restbl_unpack(zb, zn, restbl_is_compressed_name(e->d_name)) : NULL;
            free(zb);
            if (shipped) {
                ctx->merged += restbl_merge(ctx->out, ctx->base, shipped);
                restbl_free(shipped);
            }
            continue;
        }

        // First overlay root providing `rel` wins at runtime.
        int added = seen_add(ctx->seen, rel);
        if (added <= 0) continue;

        char key[1024];
        restbl_key(rel, key, sizeof key);
        int mc = restbl_is_mc(rel);
        uint64_t new_total = 0;
        uint8_t nhead[18];
        size_t nhead_len = 0;
        if (!read_host_head(full, &new_total, nhead, &nhead_len)) continue;
        uint64_t new_size = mc ? new_total : restbl_content_size(nhead, nhead_len, new_total);

        uint32_t entry = 0;
        if (restbl_get(ctx->base, key, &entry)) {
            uint64_t old_total = 0;
            uint8_t ohead[18];
            size_t ohead_len = 0;
            if (ctx->base_lookup && ctx->base_lookup->lookup &&
                ctx->base_lookup->lookup(ctx->base_lookup->ctx, rel, &old_total, ohead, &ohead_len)) {
                uint64_t old_size = mc ? old_total : restbl_content_size(ohead, ohead_len, old_total);
                uint32_t want = restbl_grow(key, entry, old_size, new_size, mc);
                if (want > entry) ctx->raised += restbl_raise(ctx->out, key, want);
            } else {
                // Base entry exists by hash, even if exact path differed (e.g. compression wrapper changed):
                // grow safely to at least the standalone estimate for the new file.
                uint32_t est = restbl_estimate(key, mc ? new_size * 8 : new_size);
                if (est > entry) ctx->raised += restbl_raise(ctx->out, key, est);
            }
        } else {
            uint32_t want = restbl_estimate(key, mc ? new_size * 8 : new_size);
            if (want) {
                uint32_t cur = 0;
                int existed = restbl_get(ctx->out, key, &cur);
                if (restbl_raise(ctx->out, key, want)) {
                    ctx->raised++;
                    if (!existed) ctx->estimated++;
                }
            }
        }

        if (is_sarc_pack_name(rel)) inspect_sarc_pack(ctx, rel, full);
    }
    closedir(d);
}

int restbl_prepare(const char *out_dir,
                   const char *base_name,
                   const uint8_t *base_raw,
                   size_t base_len,
                   const RestblBase *base_lookup,
                   const char *const *roots,
                   size_t nroots,
                   int *out_merged,
                   int *out_raised,
                   int *out_estimated) {
    if (out_merged) *out_merged = 0;
    if (out_raised) *out_raised = 0;
    if (out_estimated) *out_estimated = 0;
    if (!out_dir || !*out_dir || !base_name || !*base_name || !base_raw || !base_len || !roots || !nroots) return 0;

    int comp = restbl_is_compressed_name(base_name);
    Restbl *base = restbl_unpack(base_raw, base_len, comp);
    Restbl *out = restbl_unpack(base_raw, base_len, comp);
    if (!base || !out) {
        restbl_free(base);
        restbl_free(out);
        return -1;
    }

    RestblDicts dicts;
    dicts_load(&dicts, roots, nroots, base_lookup);
    SeenSet seen = {0};
    WalkCtx ctx = {base, out, base_lookup, &dicts, &seen, 0, 0, 0};
    for (size_t i = 0; i < nroots; i++) {
        if (!roots[i] || !*roots[i]) continue;
        walk_overlay(&ctx, roots[i], "", 0);
    }
    seen_free(&seen);
    dicts_free(&dicts);
    restbl_free(base);

    char target_dir[1280], target[1408], tmp[1424];
    if (snprintf(target_dir, sizeof target_dir, "%s/System/Resource", out_dir) >= (int)sizeof target_dir ||
        snprintf(target, sizeof target, "%s/%s", target_dir, base_name) >= (int)sizeof target) {
        restbl_free(out);
        return -1;
    }

    if (!ctx.merged && !ctx.raised) {
        restbl_free(out);
        unlink(target);
        return 0;
    }

    size_t out_n = 0;
    uint8_t *out_bytes = comp ? restbl_pack(out, &out_n) : restbl_write(out, &out_n);
    restbl_free(out);
    if (!out_bytes) return -1;

    if (mkdir_p(target_dir) || snprintf(tmp, sizeof tmp, "%s.tmp", target) >= (int)sizeof tmp) {
        free(out_bytes);
        return -1;
    }
    FILE *f = fopen(tmp, "wb");
    int ok = 0;
    if (f) {
        ok = (out_n == 0 || fwrite(out_bytes, 1, out_n, f) == out_n);
        if (fclose(f) != 0) ok = 0;
    }
    free(out_bytes);
    if (!ok || rename(tmp, target) != 0) {
        unlink(tmp);
        return -1;
    }
    if (out_merged) *out_merged = ctx.merged;
    if (out_raised) *out_raised = ctx.raised;
    if (out_estimated) *out_estimated = ctx.estimated;
    return 1;
}
