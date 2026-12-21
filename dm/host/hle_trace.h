#ifndef DM_HLE_TRACE_H
#define DM_HLE_TRACE_H
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
enum { DM_HLE_TRACE_N = 16, DM_HLE_TRACE_SERVICE = 24, DM_HLE_TRACE_FUNCTION = 48, DM_HLE_TRACE_DETAIL = 48 };
typedef struct { _Atomic uint64_t stamp; _Atomic unsigned char service[DM_HLE_TRACE_SERVICE], function[DM_HLE_TRACE_FUNCTION], detail[DM_HLE_TRACE_DETAIL]; } dm_hle_trace_entry;
typedef struct { _Atomic uint64_t next; dm_hle_trace_entry e[DM_HLE_TRACE_N]; } dm_hle_trace;
static inline void dm_hle_trace_text(_Atomic unsigned char *d, size_t n, const char *s) {
    size_t i = 0; if (!s) s = "?"; for (; i + 1 < n && s[i]; i++) atomic_store_explicit(&d[i], (unsigned char)s[i], memory_order_relaxed);
    atomic_store_explicit(&d[i++], 0, memory_order_relaxed); for (; i < n; i++) atomic_store_explicit(&d[i], 0, memory_order_relaxed);
}
static inline void dm_hle_trace_add(dm_hle_trace *t, const char *service, const char *function, const char *detail) {
    uint64_t seq = atomic_fetch_add_explicit(&t->next, 1, memory_order_relaxed) + 1;
    dm_hle_trace_entry *e = &t->e[(seq - 1) % DM_HLE_TRACE_N];
    atomic_store_explicit(&e->stamp, 0, memory_order_relaxed);
    dm_hle_trace_text(e->service, DM_HLE_TRACE_SERVICE, service); dm_hle_trace_text(e->function, DM_HLE_TRACE_FUNCTION, function); dm_hle_trace_text(e->detail, DM_HLE_TRACE_DETAIL, detail);
    atomic_store_explicit(&e->stamp, seq, memory_order_release);
}
static inline int dm_hle_trace_read(const dm_hle_trace *t, uint64_t seq, char *s, size_t sn, char *f, size_t fn, char *d, size_t dn) {
    const dm_hle_trace_entry *e = &t->e[(seq - 1) % DM_HLE_TRACE_N];
    if (atomic_load_explicit(&e->stamp, memory_order_acquire) != seq) return 0;
    char *out[] = {s, f, d}; const size_t cap[] = {sn, fn, dn}; const _Atomic unsigned char *in[] = {e->service, e->function, e->detail};
    for (int k = 0; k < 3; k++) { if (!out[k] || !cap[k]) continue; size_t i = 0; for (; i + 1 < cap[k]; i++) { out[k][i] = (char)atomic_load_explicit(&in[k][i], memory_order_relaxed); if (!out[k][i]) break; } out[k][i < cap[k] ? i : cap[k] - 1] = 0; }
    return atomic_load_explicit(&e->stamp, memory_order_acquire) == seq;
}
#endif
