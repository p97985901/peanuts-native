// Pure ADPF accounting helpers (vka_perf.c): use replay-thread CPU time, never the wall gap between presents (which contains FIFO/vsync waits).
#ifndef VKA_ADPF_H
#define VKA_ADPF_H
#include <stdint.h>
static inline int64_t vka_adpf_cpu_work(int64_t previous, int64_t current) { return previous > 0 && current > previous ? current - previous : 0; }
static inline int vka_adpf_target_changed(int64_t previous, int64_t next) { return next > 0 && next != previous; }
#endif
