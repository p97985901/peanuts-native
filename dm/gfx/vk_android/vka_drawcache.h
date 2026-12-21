// Grow-only recording-thread scratch for CPU-expanded indices. Capacity is retained across draws to avoid per-draw heap churn.
#ifndef VKA_DRAWCACHE_H
#define VKA_DRAWCACHE_H
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
static inline int vka_drawcache_reserve(uint8_t **raw, uint32_t **out, size_t *cap, uint32_t count) {
    if ((size_t)count > (SIZE_MAX - 4) / 4) return 0;
    size_t need = 4 * (size_t)count + 4; if (need <= *cap) return 1;
    size_t nc = *cap ? *cap : 4096; while (nc < need && nc <= SIZE_MAX / 2) nc *= 2; if (nc < need) nc = need;
    uint8_t *nr = realloc(*raw, nc); if (!nr) return 0; *raw = nr;
    uint32_t *no = realloc(*out, nc); if (!no) return 0; *out = no; *cap = nc; return 1;
}
#endif
