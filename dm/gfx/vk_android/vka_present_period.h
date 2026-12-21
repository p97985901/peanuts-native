// Stable present cadence floor: the game's requested period cannot outrun its explicit host FPS cap; frame generation submits no faster than panel refresh.
#ifndef VKA_PRESENT_PERIOD_H
#define VKA_PRESENT_PERIOD_H
#include <stdint.h>
static inline uint64_t vka_present_period_ns(uint64_t requested, uint64_t refresh, int cap_fps, int framegen) {
    uint64_t p = requested;
    if (cap_fps > 0) { uint64_t cap = 1000000000ull / (uint64_t)cap_fps; if (p < cap) p = cap; }
    if (framegen && refresh && p < refresh) p = refresh;
    return p;
}
#endif
