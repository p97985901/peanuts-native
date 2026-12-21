#include <stdio.h>
#include "../hle_trace.h"
int main(void) {
    dm_hle_trace t = {0}; char s[32], f[64], d[64];
    dm_hle_trace_add(&t, "fsp-srv", "nn::sf::hipc::SendSyncRequest", "object=1 cmd=0");
    if (!dm_hle_trace_read(&t, 1, s, sizeof s, f, sizeof f, d, sizeof d) || strcmp(s, "fsp-srv") || strcmp(f, "nn::sf::hipc::SendSyncRequest") || strcmp(d, "object=1 cmd=0")) return 1;
    for (int i = 0; i < 20; i++) { char x[24]; snprintf(x, sizeof x, "svc 0x%x", i); dm_hle_trace_add(&t, "SVC", x, "main+0x1234"); }
    if (dm_hle_trace_read(&t, 1, s, sizeof s, f, sizeof f, d, sizeof d)) return 2; // overwritten from bounded ring
    if (!dm_hle_trace_read(&t, 21, s, sizeof s, f, sizeof f, d, sizeof d) || strcmp(s, "SVC") || strcmp(f, "svc 0x13")) return 3;
    puts("t_hle_trace: ok"); return 0;
}
