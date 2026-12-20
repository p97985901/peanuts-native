// PEANUTS: ResourceSizeTable (RESTBL) parser, merger, and overlay size-grower.
// Keeps Switch 1 games (e.g. Tears of the Kingdom) from hitting buffer/heap
// exhaustion when RomFS mods replace files with larger ones, add new files, or
// ship overlapping ResourceSizeTable.*.rsizetable[.zs] overlays.
#pragma once

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct Restbl Restbl;

typedef struct {
    int (*lookup)(void *ctx, const char *guest_rel, uint64_t *total_out, uint8_t head_out[18], size_t *head_len_out);
    void *ctx;
    uint8_t *(*read_file)(void *ctx, const char *guest_rel, size_t *len_out, size_t cap);
} RestblBase;

// Parse raw decompressed RESTBL bytes ("RESTBL" + u32 version, name_len, nhashed, nnamed).
// Returns NULL if malformed; automatically sorts unsorted hashed entries via qsort.
Restbl *restbl_parse(const uint8_t *data, size_t n);
void restbl_free(Restbl *t);

// Unpack raw or zstd-compressed (.zs) RESTBL bytes; handles ZSTD_CONTENTSIZE_UNKNOWN via streaming.
Restbl *restbl_unpack(const void *data, size_t n, int compressed);
// Serialize raw RESTBL bytes or frame them in a zstd raw-block frame (.zs).
uint8_t *restbl_write(const Restbl *t, size_t *n_out);
uint8_t *restbl_pack(const Restbl *t, size_t *zn_out);

// Strip .zs / .mc compression suffix into key buffer.
const char *restbl_key(const char *path, char *buf, size_t n);
int restbl_is_table_name(const char *leaf);
int restbl_is_compressed_name(const char *name);

int restbl_get(const Restbl *t, const char *key, uint32_t *size_out);
int restbl_raise(Restbl *t, const char *key, uint32_t size);
int restbl_merge(Restbl *t, const Restbl *base, const Restbl *shipped);
uint32_t restbl_estimate(const char *key, uint64_t size);
uint32_t restbl_grow(const char *key, uint32_t entry, uint64_t old_size, uint64_t new_size, int scaled);
uint64_t restbl_content_size(const uint8_t *head, size_t n, uint64_t total);

// Merge all overlay System/Resource/ResourceSizeTable.*.rsizetable[.zs] tables and grow/estimate
// entries for all files in roots[0..nroots-1] (priority order) against base_raw[0..base_len].
// Writes <out_dir>/System/Resource/<base_name> atomically iff merged > 0 || raised > 0.
// Returns 1 if an output table was written, 0 if base already fits every overlay file, -1 on error.
int restbl_prepare(const char *out_dir,
                   const char *base_name,
                   const uint8_t *base_raw,
                   size_t base_len,
                   const RestblBase *base_lookup,
                   const char *const *roots,
                   size_t nroots,
                   int *out_merged,
                   int *out_raised,
                   int *out_estimated);

#ifdef __cplusplus
}
#endif
