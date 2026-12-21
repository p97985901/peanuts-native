package dev.nxnative.android;

/** Pure LSFG policy over native's two-second window of GPU samples from >=1000-draw frames. */
final class LsfgPolicy {
    private LsfgPolicy() {}
    static final class State { int multiplier = 2; long coolSince = -1; }

    static int sample(State s, int highCount, float p50, float p90, float max, long now, boolean yellow, boolean red, int requested) {
        // Adaptive scheduling is never allowed to turn off a user-enabled LSFG chain or request 1x.
        // Thermal red/severe caps the multiplier at 2x; the user can still turn LSFG off explicitly.
        int ceiling = red || yellow ? 2 : Math.max(2, Math.min(4, requested));
        int old = Math.max(2, s.multiplier);
        int wanted = Math.min(Math.max(2, requested), ceiling);
        if (yellow || red) s.coolSince = -1;
        if (highCount > 0 && Float.isFinite(p90) && p90 >= 0) {
            if (p90 > 40) wanted = Math.min(wanted, 2);
            else if (p90 > 28 && wanted > 2) wanted = Math.max(2, wanted - 1);
            boolean clear = p50 >= 0 && p50 < 16 && max >= 0 && max <= 28 && !yellow && !red;
            if (clear) {
                if (s.coolSince < 0) s.coolSince = now;
                wanted = old;
                if (now - s.coolSince >= 10_000) {
                    wanted = Math.min(Math.max(2, requested), old + 1);
                    if (wanted > old) s.coolSince = now;
                }
            } else s.coolSince = -1;
        } else {
            // No representative world/high-draw sample: never infer that the GPU has recovered from menu frames.
            s.coolSince = -1;
            if (old < ceiling) wanted = old;
        }
        s.multiplier = wanted;
        return wanted;
    }
}
