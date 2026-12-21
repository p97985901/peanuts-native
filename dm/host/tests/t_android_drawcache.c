#include <stdio.h>
#include "../../gfx/vk_android/vka_drawcache.h"
int main(void) {
    uint8_t *raw = NULL; uint32_t *out = NULL; size_t cap = 0;
    if (!vka_drawcache_reserve(&raw, &out, &cap, 10)) return 1;
    void *r = raw, *o = out; size_t c = cap;
    if (!vka_drawcache_reserve(&raw, &out, &cap, 10) || raw != r || out != o || cap != c) return 2;
    if (!vka_drawcache_reserve(&raw, &out, &cap, 2000) || cap <= c) return 3;
    free(raw); free(out); puts("t_android_drawcache: ok"); return 0;
}
