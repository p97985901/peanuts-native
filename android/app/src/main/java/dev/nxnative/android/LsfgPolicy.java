package dev.nxnative.android;

/** Pure LSFG policy over native's two-second window of GPU samples from >=1000-draw frames. */
final class LsfgPolicy {
    private LsfgPolicy() {}
    static final class State { int multiplier = 2; long coolSince = -1; int thermalBand = -1, thermalCandidate = -1; long thermalCandidateSince = -1; }

    // Escalate immediately for safety; only relax a thermal cap after five seconds of continuously lower readings.
    // Android thermal status can wobble at a boundary and the native cap/LSFG policy must not flap with it.
    static int stableThermalBand(State s, int raw, long now) {
        if (raw < 0) return s.thermalBand < 0 ? 0 : s.thermalBand; // unavailable is not evidence of cooling
        raw = Math.min(2, raw);
        if (s.thermalBand < 0 || raw > s.thermalBand) {
            s.thermalBand = raw; s.thermalCandidate = -1; s.thermalCandidateSince = -1; return raw;
        }
        if (raw >= s.thermalBand) { s.thermalCandidate = -1; s.thermalCandidateSince = -1; return s.thermalBand; }
        if (s.thermalCandidate != raw) { s.thermalCandidate = raw; s.thermalCandidateSince = now; return s.thermalBand; }
        if (now >= s.thermalCandidateSince && now - s.thermalCandidateSince >= 5_000) {
            s.thermalBand = raw; s.thermalCandidate = -1; s.thermalCandidateSince = -1;
        }
        return s.thermalBand;
    }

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
