#include <stdio.h>
#include "../../gfx/vk_android/vka_adpf.h"
int main(void) {
    int fail = 0;
#define C(x) do { if (!(x)) { fprintf(stderr, "FAIL line %d: %s\n", __LINE__, #x); fail = 1; } } while (0)
    C(vka_adpf_cpu_work(0, 900) == 0);                 // no first interval
    C(vka_adpf_cpu_work(100, 900) == 800);             // CPU work only
    C(vka_adpf_cpu_work(900, 800) == 0);               // clock reset cannot become a huge duration
    C(vka_adpf_target_changed(16666667, 16666667) == 0); // don't re-report unchanged target
    C(vka_adpf_target_changed(16666667, 33333333) == 1);
    C(vka_adpf_target_changed(0, 0) == 0);
    puts(fail ? "t_android_adpf: FAILED" : "t_android_adpf: ok");
    return fail;
}
