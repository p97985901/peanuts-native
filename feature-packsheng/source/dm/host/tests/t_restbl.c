// PEANUTS: unit tests for dm/peanuts/peanuts_restbl.{h,c}
#include "../../peanuts/peanuts_restbl.h"

#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

static int pass_count;
#define CHECK(cond) do { \
    if (!(cond)) { fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); exit(1); } \
    pass_count++; \
} while (0)

static void wr32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)v;
    p[1] = (uint8_t)(v >> 8);
    p[2] = (uint8_t)(v >> 16);
    p[3] = (uint8_t)(v >> 24);
}

static uint32_t crc32_str(const char *s) {
    uint32_t c = ~0u;
    for (; *s; s++) {
        c ^= (uint8_t)*s;
        for (int k = 0; k < 8; k++) c = (c >> 1) ^ (0xEDB88320u & (0u - (c & 1u)));
    }
    return ~c;
}

static size_t build_raw_restbl(uint8_t *buf, uint32_t name_len,
                               const uint32_t *hashes, const uint32_t *hsizes, size_t nh,
                               const char *const *names, const uint32_t *nsizes, size_t nn) {
    memcpy(buf, "RESTBL", 6);
    wr32(buf + 6, 1);
    wr32(buf + 10, name_len);
    wr32(buf + 14, (uint32_t)nh);
    wr32(buf + 18, (uint32_t)nn);
    size_t off = 22;
    for (size_t i = 0; i < nh; i++) {
        wr32(buf + off, hashes[i]);
        wr32(buf + off + 4, hsizes[i]);
        off += 8;
    }
    for (size_t i = 0; i < nn; i++) {
        memset(buf + off, 0, name_len);
        snprintf((char *)(buf + off), name_len, "%s", names[i]);
        wr32(buf + off + name_len, nsizes[i]);
        off += name_len + 4;
    }
    return off;
}

// Build a zstd raw-block frame WITHOUT frame content size (ZSTD_CONTENTSIZE_UNKNOWN)
// to verify the streaming ZSTD_DStream fallback in restbl_unpack.
static size_t build_unknown_size_zstd(const uint8_t *raw, size_t n, uint8_t *out) {
    wr32(out, 0xFD2FB528u);
    out[4] = 0x00;   // single_segment=0, fcs_flag=0 -> ZSTD_CONTENTSIZE_UNKNOWN
    out[5] = 0x00;   // window descriptor
    uint32_t hdr = 1u | ((uint32_t)n << 3);   // last=1, type=0 (raw), size=n
    out[6] = (uint8_t)hdr;
    out[7] = (uint8_t)(hdr >> 8);
    out[8] = (uint8_t)(hdr >> 16);
    memcpy(out + 9, raw, n);
    return 9 + n;
}

static size_t build_sized_zstd(const uint8_t *raw, size_t n, uint8_t *out) {
    wr32(out, 0xFD2FB528u);
    out[4] = 0xE0;   // single_segment=1, fcs=8 bytes
    for (int i = 0; i < 8; i++) out[5 + i] = (uint8_t)((uint64_t)n >> (8 * i));
    uint32_t hdr = 1u | ((uint32_t)n << 3);
    out[13] = (uint8_t)hdr;
    out[14] = (uint8_t)(hdr >> 8);
    out[15] = (uint8_t)(hdr >> 16);
    memcpy(out + 16, raw, n);
    return 16 + n;
}

static void write_file(const char *path, const void *data, size_t n) {
    FILE *f = fopen(path, "wb");
    CHECK(f != NULL);
    CHECK(fwrite(data, 1, n, f) == n);
    CHECK(fclose(f) == 0);
}

typedef struct {
    const char *rel;
    const uint8_t *data;
    size_t len;
} BaseEntry;

typedef struct {
    const BaseEntry *entries;
    size_t count;
} FakeBaseCtx;

static int fake_lookup(void *ctx_, const char *rel, uint64_t *total_out, uint8_t head_out[18], size_t *head_len_out) {
    FakeBaseCtx *ctx = (FakeBaseCtx *)ctx_;
    for (size_t i = 0; i < ctx->count; i++) {
        if (!strcmp(ctx->entries[i].rel, rel)) {
            *total_out = ctx->entries[i].len;
            size_t hl = ctx->entries[i].len < 18 ? ctx->entries[i].len : 18;
            memcpy(head_out, ctx->entries[i].data, hl);
            *head_len_out = hl;
            return 1;
        }
    }
    return 0;
}

static void test_parse_unsorted_and_zstd(void) {
    const char *k1 = "Actor/Weapon_Sword.bgyml";
    const char *k2 = "Model/Hero.bfres";
    uint32_t h1 = crc32_str(k1), h2 = crc32_str(k2);
    // Deliberately put hashes out of order + a duplicate with higher value
    uint32_t hashes[3] = {h1 > h2 ? h1 : h2, h1 < h2 ? h1 : h2, h1};
    uint32_t hsizes[3] = {h1 > h2 ? 111 : 222, h1 < h2 ? 111 : 222, 333};
    const char *nkeys[1] = {"Collide/NamedCollision.bphsc"};
    uint32_t nsizes[1] = {4444};

    uint8_t raw[1024];
    size_t rlen = build_raw_restbl(raw, 160, hashes, hsizes, 3, nkeys, nsizes, 1);

    Restbl *t = restbl_parse(raw, rlen);
    CHECK(t != NULL);
    uint32_t got = 0;
    CHECK(restbl_get(t, k1, &got) && got == 333);
    CHECK(restbl_get(t, k2, &got) && got == 222);
    CHECK(restbl_get(t, nkeys[0], &got) && got == 4444);

    // Pack via zstd_raw_frame and unpack via restbl_unpack
    size_t zn = 0;
    uint8_t *z = restbl_pack(t, &zn);
    CHECK(z != NULL && zn > 16);
    Restbl *t2 = restbl_unpack(z, zn, 1);
    CHECK(t2 != NULL);
    CHECK(restbl_get(t2, k1, &got) && got == 333);
    CHECK(restbl_get(t2, k2, &got) && got == 222);
    CHECK(restbl_get(t2, nkeys[0], &got) && got == 4444);
    free(z);

    // Streaming ZSTD_DStream fallback when frame content size is unknown
    uint8_t uz[2048];
    size_t ulen = build_unknown_size_zstd(raw, rlen, uz);
    Restbl *t3 = restbl_unpack(uz, ulen, 1);
    CHECK(t3 != NULL);
    CHECK(restbl_get(t3, k1, &got) && got == 333);
    CHECK(restbl_get(t3, nkeys[0], &got) && got == 4444);

    restbl_free(t);
    restbl_free(t2);
    restbl_free(t3);
}

static void test_key_and_estimates(void) {
    char buf[128];
    CHECK(!strcmp(restbl_key("/Actor/A.bgyml.zs", buf, sizeof buf), "Actor/A.bgyml"));
    CHECK(!strcmp(restbl_key("Model/B.bfres.mc", buf, sizeof buf), "Model/B.bfres"));
    CHECK(!strcmp(restbl_key("Sound/S.bwav", buf, sizeof buf), "Sound/S.bwav"));
    CHECK(restbl_is_table_name("ResourceSizeTable.Product.143.rsizetable.zs"));
    CHECK(restbl_is_table_name("ResourceSizeTable.Nin_NX_NVN.rsizetable"));
    CHECK(!restbl_is_table_name("Other.rsizetable.zs"));

    CHECK(restbl_estimate("Sound/S.bwav", 50000) == 0);
    CHECK(restbl_estimate("Video/V.webm", 50000) == 0);
    CHECK(restbl_estimate("Actor/A.bgyml", 1000) >= 1000 * 3 + 8192);
    CHECK(restbl_grow("Actor/A.bgyml", 16000, 1000, 3000, 0) >= 16000 + 2000 * 3);
    CHECK(restbl_grow("Model/B.bfres", 10000, 500, 1500, 1) == 30000);
}

static void test_prepare_multi_mod_and_priority(void) {
    const char *td = getenv("TMPDIR");
    char root[512];
    snprintf(root, sizeof root, "%s/t_restbl_XXXXXX", (td && *td) ? td : "/tmp");
    CHECK(mkdtemp(root) != NULL);

    char out_dir[640], mod1[640], mod2[640], tmp[1024];
    snprintf(out_dir, sizeof out_dir, "%s/out", root);
    snprintf(mod1, sizeof mod1, "%s/mod1", root);
    snprintf(mod2, sizeof mod2, "%s/mod2", root);
    mkdir(mod1, 0755);
    mkdir(mod2, 0755);

    const char *k_rep = "Actor/Rep.bgyml";
    const char *k_shadow = "Model/Hero.bfres";
    const char *k_mc = "Model/Mesh.bfres";
    const char *k_keep = "Pack/Same.pack";
    const char *k_new_mod1 = "Actor/Mod1Only.bgyml";
    const char *k_new_mod2 = "Actor/Mod2Only.bgyml";
    const char *k_added = "Model/BrandNew.bfres";

    // Base table
    uint32_t bh[4] = {crc32_str(k_rep), crc32_str(k_shadow), crc32_str(k_mc), crc32_str(k_keep)};
    uint32_t bs[4] = {20000, 20000, 10000, 99999};
    // Sort bh/bs
    for (int i = 0; i < 4; i++) {
        for (int j = i + 1; j < 4; j++) {
            if (bh[j] < bh[i]) {
                uint32_t th = bh[i], ts = bs[i];
                bh[i] = bh[j]; bs[i] = bs[j];
                bh[j] = th; bs[j] = ts;
            }
        }
    }
    uint8_t base_raw[512], base_zs[600];
    size_t br_len = build_raw_restbl(base_raw, 160, bh, bs, 4, NULL, NULL, 0);
    size_t bz_len = build_sized_zstd(base_raw, br_len, base_zs);

    uint8_t dummy_small[500], dummy_big[2500];
    memset(dummy_small, 'a', sizeof dummy_small);
    memset(dummy_big, 'b', sizeof dummy_big);
    uint8_t dummy_zs_small[600], dummy_zs_big[2700];
    size_t dz_small = build_sized_zstd(dummy_small, sizeof dummy_small, dummy_zs_small);
    size_t dz_big = build_sized_zstd(dummy_big, sizeof dummy_big, dummy_zs_big);

    BaseEntry bent[3] = {
        {"Actor/Rep.bgyml.zs", dummy_zs_small, dz_small},
        {"Model/Hero.bfres.zs", dummy_zs_big, dz_big},
        {"Model/Mesh.bfres.mc", dummy_small, 500},
    };
    FakeBaseCtx bctx = {bent, 3};
    RestblBase bl = {fake_lookup, &bctx, NULL};

    // Mod1 ships its own RESTBL raising k_new_mod1 and trying to lower k_keep,
    // plus overrides Actor/Rep.bgyml.zs (bigger) and Model/Hero.bfres.zs (smaller than mod2!),
    // plus adds a brand-new Model/BrandNew.bfres.
    snprintf(tmp, sizeof tmp, "%s/System", mod1); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/System/Resource", mod1); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/Actor", mod1); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/Model", mod1); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/Sound", mod1); mkdir(tmp, 0755);

    uint32_t m1h[2] = {crc32_str(k_keep), crc32_str(k_new_mod1)};
    uint32_t m1s[2] = {1234, 55555};
    if (m1h[1] < m1h[0]) { uint32_t th = m1h[0], ts = m1s[0]; m1h[0] = m1h[1]; m1s[0] = m1s[1]; m1h[1] = th; m1s[1] = ts; }
    uint8_t m1_raw[256], m1_zs[320];
    size_t m1_len = build_raw_restbl(m1_raw, 160, m1h, m1s, 2, NULL, NULL, 0);
    size_t m1z_len = build_sized_zstd(m1_raw, m1_len, m1_zs);
    snprintf(tmp, sizeof tmp, "%s/System/Resource/ResourceSizeTable.Product.143.rsizetable.zs", mod1);
    write_file(tmp, m1_zs, m1z_len);

    snprintf(tmp, sizeof tmp, "%s/Actor/Rep.bgyml.zs", mod1);
    write_file(tmp, dummy_zs_big, dz_big);
    snprintf(tmp, sizeof tmp, "%s/Model/Hero.bfres.zs", mod1);
    write_file(tmp, dummy_zs_small, dz_small);   // mod1 overrides Hero smaller; mod2's huge Hero must stay shadowed!
    snprintf(tmp, sizeof tmp, "%s/Model/BrandNew.bfres", mod1);
    write_file(tmp, dummy_big, sizeof dummy_big);
    snprintf(tmp, sizeof tmp, "%s/Sound/Music.bwav", mod1);
    write_file(tmp, dummy_big, sizeof dummy_big);

    // Mod2 ALSO ships a RESTBL raising k_new_mod2, overrides Model/Mesh.bfres.mc (3x larger),
    // and has a giant Model/Hero.bfres.zs that is shadowed by mod1.
    snprintf(tmp, sizeof tmp, "%s/System", mod2); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/System/Resource", mod2); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/Model", mod2); mkdir(tmp, 0755);
    uint32_t m2h[1] = {crc32_str(k_new_mod2)};
    uint32_t m2s[1] = {66666};
    uint8_t m2_raw[256], m2_zs[320];
    size_t m2_len = build_raw_restbl(m2_raw, 160, m2h, m2s, 1, NULL, NULL, 0);
    size_t m2z_len = build_sized_zstd(m2_raw, m2_len, m2_zs);
    snprintf(tmp, sizeof tmp, "%s/System/Resource/ResourceSizeTable.Product.143.rsizetable.zs", mod2);
    write_file(tmp, m2_zs, m2z_len);

    uint8_t huge[8192];
    memset(huge, 'z', sizeof huge);
    snprintf(tmp, sizeof tmp, "%s/Model/Hero.bfres.zs", mod2);
    write_file(tmp, huge, sizeof huge);
    snprintf(tmp, sizeof tmp, "%s/Model/Mesh.bfres.mc", mod2);
    write_file(tmp, huge, 1500);

    const char *roots[2] = {mod1, mod2};
    int merged = 0, raised = 0, estimated = 0;
    int rc = restbl_prepare(out_dir, "ResourceSizeTable.Product.143.rsizetable.zs", base_zs, bz_len, &bl, roots, 2, &merged, &raised, &estimated);
    CHECK(rc == 1);
    CHECK(merged == 2);   // k_new_mod1 + k_new_mod2 (k_keep ignored because base > shipped)
    CHECK(estimated == 1);   // BrandNew.bfres only (Music.bwav ignored)

    // Read back generated RESTBL and verify merged/grown entries
    snprintf(tmp, sizeof tmp, "%s/System/Resource/ResourceSizeTable.Product.143.rsizetable.zs", out_dir);
    FILE *f = fopen(tmp, "rb");
    CHECK(f != NULL);
    uint8_t got_buf[8192];
    size_t got_n = fread(got_buf, 1, sizeof got_buf, f);
    fclose(f);
    Restbl *out = restbl_unpack(got_buf, got_n, 1);
    CHECK(out != NULL);

    uint32_t sz = 0;
    CHECK(restbl_get(out, k_keep, &sz) && sz == 99999);
    CHECK(restbl_get(out, k_new_mod1, &sz) && sz == 55555);
    CHECK(restbl_get(out, k_new_mod2, &sz) && sz == 66666);
    CHECK(restbl_get(out, k_rep, &sz) && sz >= 20000 + (2500 - 500) * 3);
    CHECK(restbl_get(out, k_shadow, &sz) && sz == 20000);   // mod1 shadowed mod2's huge file
    CHECK(restbl_get(out, k_mc, &sz) && sz == 30000);   // 500 -> 1500 => 10000 -> 30000
    CHECK(restbl_get(out, k_added, &sz) && sz >= restbl_estimate(k_added, sizeof dummy_big));
    CHECK(!restbl_get(out, "Sound/Music.bwav", &sz));
    restbl_free(out);

    // No-op case: empty overlay root -> returns 0 and unlinks stale output file
    char empty[640];
    snprintf(empty, sizeof empty, "%s/empty", root);
    mkdir(empty, 0755);
    const char *eroot[1] = {empty};
    rc = restbl_prepare(out_dir, "ResourceSizeTable.Product.143.rsizetable.zs", base_zs, bz_len, &bl, eroot, 1, &merged, &raised, &estimated);
    CHECK(rc == 0);
    CHECK(access(tmp, F_OK) != 0);
}

static uint8_t *fake_read_file(void *ctx_, const char *rel, size_t *len_out, size_t cap) {
    FakeBaseCtx *ctx = (FakeBaseCtx *)ctx_;
    for (size_t i = 0; i < ctx->count; i++) {
        if (!strcmp(ctx->entries[i].rel, rel) && ctx->entries[i].len <= cap) {
            uint8_t *b = malloc(ctx->entries[i].len ? ctx->entries[i].len : 1);
            if (!b) return NULL;
            if (ctx->entries[i].len) memcpy(b, ctx->entries[i].data, ctx->entries[i].len);
            *len_out = ctx->entries[i].len;
            return b;
        }
    }
    return NULL;
}

static size_t build_sarc(uint8_t *out, const char *const *names, const uint8_t *const *datas, const size_t *lens, size_t n) {
    uint8_t sfnt_names[1024];
    uint32_t noffs[16];
    size_t npos = 0;
    for (size_t i = 0; i < n; i++) {
        noffs[i] = (uint32_t)(npos / 4);
        size_t sl = strlen(names[i]) + 1;
        memcpy(sfnt_names + npos, names[i], sl);
        npos += sl;
        while (npos & 3) sfnt_names[npos++] = 0;
    }
    size_t head = 0x14 + 0x0C + n * 16 + 8 + npos;
    size_t doff = (head + 0xFF) & ~(size_t)0xFF;
    memset(out, 0, doff);
    memcpy(out, "SARC", 4);
    out[4] = 0x14;
    out[6] = 0xFF; out[7] = 0xFE;
    wr32(out + 12, (uint32_t)doff);

    size_t sfat = 0x14;
    memcpy(out + sfat, "SFAT", 4);
    out[sfat + 4] = 0x0C;
    out[sfat + 6] = (uint8_t)n;
    wr32(out + sfat + 8, 0x65);

    size_t dpos = 0;
    for (size_t i = 0; i < n; i++) {
        size_t e = sfat + 0x0C + i * 16;
        wr32(out + e, (uint32_t)i);
        wr32(out + e + 4, 0x01000000u | noffs[i]);
        wr32(out + e + 8, (uint32_t)dpos);
        wr32(out + e + 12, (uint32_t)(dpos + lens[i]));
        if (lens[i]) memcpy(out + doff + dpos, datas[i], lens[i]);
        dpos += lens[i];
        while (dpos & 0xFF) { out[doff + dpos++] = 0; }
    }
    size_t sfnt = sfat + 0x0C + n * 16;
    memcpy(out + sfnt, "SFNT", 4);
    out[sfnt + 4] = 8;
    memcpy(out + sfnt + 8, sfnt_names, npos);
    wr32(out + 8, (uint32_t)(doff + dpos));
    return doff + dpos;
}

static void test_sarc_pack_inner_members(void) {
    const char *td = getenv("TMPDIR");
    char root[512];
    snprintf(root, sizeof root, "%s/t_restbl_sarc_XXXXXX", (td && *td) ? td : "/tmp");
    CHECK(mkdtemp(root) != NULL);

    char out_dir[640], mod[640], tmp[1024];
    snprintf(out_dir, sizeof out_dir, "%s/out", root);
    snprintf(mod, sizeof mod, "%s/mod", root);
    mkdir(mod, 0755);
    snprintf(tmp, sizeof tmp, "%s/Pack", mod); mkdir(tmp, 0755);
    snprintf(tmp, sizeof tmp, "%s/Pack/Actor", mod); mkdir(tmp, 0755);

    const char *k_pack = "Pack/Actor/Armor_001_Head.pack";
    const char *k_cloth = "Phive/Cloth/Armor_001_Head.bphcl";
    const char *k_new = "Component/ModelInfo/ZgwArmor.bgyml";
    const char *k_zs_inner = "Actor/InnerZ.bgyml";

    uint32_t bh[2] = {crc32_str(k_pack), crc32_str(k_cloth)};
    uint32_t bs[2] = {50000, 148000};
    if (bh[1] < bh[0]) { uint32_t th = bh[0], ts = bs[0]; bh[0] = bh[1]; bs[0] = bs[1]; bh[1] = th; bs[1] = ts; }
    uint8_t base_raw[256], base_zs[384];
    size_t br_len = build_raw_restbl(base_raw, 160, bh, bs, 2, NULL, NULL, 0);
    size_t bz_len = build_sized_zstd(base_raw, br_len, base_zs);

    uint8_t old_cloth[1000], new_cloth[60000], new_bgyml[2000], inner_raw[4000], inner_zs[4100];
    memset(old_cloth, 'c', sizeof old_cloth);
    memset(new_cloth, 'C', sizeof new_cloth);
    memset(new_bgyml, 'g', sizeof new_bgyml);
    memset(inner_raw, 'z', sizeof inner_raw);
    size_t iz_len = build_sized_zstd(inner_raw, sizeof inner_raw, inner_zs);

    const char *bnames[1] = {k_cloth};
    const uint8_t *bdatas[1] = {old_cloth};
    size_t blens[1] = {sizeof old_cloth};
    static uint8_t base_sarc[4096], base_sarc_zs[4200];
    size_t bsarc_len = build_sarc(base_sarc, bnames, bdatas, blens, 1);
    size_t bsarc_zs_len = build_sized_zstd(base_sarc, bsarc_len, base_sarc_zs);

    BaseEntry bent[1] = {{"Pack/Actor/Armor_001_Head.pack.zs", base_sarc_zs, bsarc_zs_len}};
    FakeBaseCtx bctx = {bent, 1};
    RestblBase bl = {fake_lookup, &bctx, fake_read_file};

    const char *onames[3] = {k_cloth, k_new, "Actor/InnerZ.bgyml.zs"};
    const uint8_t *odatas[3] = {new_cloth, new_bgyml, inner_zs};
    size_t olens[3] = {sizeof new_cloth, sizeof new_bgyml, iz_len};
    static uint8_t ov_sarc[131072], ov_sarc_zs[132000];
    size_t osarc_len = build_sarc(ov_sarc, onames, odatas, olens, 3);
    size_t osarc_zs_len = build_sized_zstd(ov_sarc, osarc_len, ov_sarc_zs);
    snprintf(tmp, sizeof tmp, "%s/Pack/Actor/Armor_001_Head.pack.zs", mod);
    write_file(tmp, ov_sarc_zs, osarc_zs_len);

    const char *roots[1] = {mod};
    int merged = 0, raised = 0, estimated = 0;
    int rc = restbl_prepare(out_dir, "ResourceSizeTable.Product.143.rsizetable.zs", base_zs, bz_len, &bl, roots, 1, &merged, &raised, &estimated);
    CHECK(rc == 1);
    CHECK(estimated == 2);   // k_new + k_zs_inner

    snprintf(tmp, sizeof tmp, "%s/System/Resource/ResourceSizeTable.Product.143.rsizetable.zs", out_dir);
    FILE *f = fopen(tmp, "rb");
    CHECK(f != NULL);
    uint8_t got_buf[8192];
    size_t got_n = fread(got_buf, 1, sizeof got_buf, f);
    fclose(f);
    Restbl *out = restbl_unpack(got_buf, got_n, 1);
    CHECK(out != NULL);

    uint32_t sz = 0;
    CHECK(restbl_get(out, k_pack, &sz) && sz >= osarc_len);
    CHECK(restbl_get(out, k_cloth, &sz) && sz >= 148000 + (sizeof new_cloth - sizeof old_cloth));
    CHECK(restbl_get(out, k_new, &sz) && sz >= restbl_estimate(k_new, sizeof new_bgyml));
    CHECK(restbl_get(out, k_zs_inner, &sz) && sz >= restbl_estimate(k_zs_inner, sizeof inner_raw));
    restbl_free(out);
}

int main(void) {
    test_parse_unsorted_and_zstd();
    test_key_and_estimates();
    test_prepare_multi_mod_and_priority();
    test_sarc_pack_inner_members();
    printf("t_restbl: %d checks passed\n", pass_count);
    return 0;
}
