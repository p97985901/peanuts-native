#include <stdio.h>
#include "../../gfx/vk_android/vka_present_period.h"
int main(void) {
    int fail = 0;
#define C(x) do { if (!(x)) { fprintf(stderr, "FAIL line %d: %s\n", __LINE__, #x); fail = 1; } } while (0)
    C(vka_present_period_ns(16000000, 16666667, 0, 0) == 16000000); // native requested pace preserved
    C(vka_present_period_ns(8000000, 16666667, 60, 0) == 16666666); // host FPS cap stabilizes cadence
    C(vka_present_period_ns(5000000, 8333333, 0, 1) == 8333333); // generated frames no faster than refresh
    C(vka_present_period_ns(40000000, 16666667, 30, 1) == 40000000); // slower game cadence retained
    puts(fail ? "t_android_present_period: FAILED" : "t_android_present_period: ok");
    return fail;
}
