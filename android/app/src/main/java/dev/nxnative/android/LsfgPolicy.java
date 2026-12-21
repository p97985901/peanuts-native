package dev.nxnative.android;

import java.util.ArrayDeque;

/** Pure adaptive LSFG policy; multiplier 1 means frame generation off (native supports 2x–4x). */
final class LsfgPolicy {
    private LsfgPolicy() {}
    private static final class Point { final float ms; final long at; Point(float m, long t) { ms=m; at=t; } }
    static final class State {
        int multiplier = 2;
        long coolSince = -1;
        final ArrayDeque<Point> samples = new ArrayDeque<>();
        double sum;
    }
    static int sample(State s, float gpuMs, long now, boolean yellow, boolean red, int requested) {
        if (Float.isFinite(gpuMs) && gpuMs >= 0) {
            s.samples.addLast(new Point(gpuMs, now)); s.sum += gpuMs;
        }
        while (s.samples.size() > 60 || (!s.samples.isEmpty() && now - s.samples.peekFirst().at > 2_000)) s.sum -= s.samples.removeFirst().ms;
        int ceiling = red ? 1 : yellow ? 2 : 4;
        int wanted = Math.min(Math.max(1, requested), ceiling), old = s.multiplier;
        if (yellow || red) s.coolSince = 0;
        if (!s.samples.isEmpty()) {
            double avg = s.sum / s.samples.size();
            if (avg > 40) wanted = Math.min(wanted, 2);
            else if (avg > 28 && wanted > 1) wanted = Math.max(1, wanted - 1);
            if (avg < 16 && !yellow && !red) {
                if (s.coolSince < 0) s.coolSince = now;
                wanted = old;
                if (now - s.coolSince >= 10_000) { wanted = Math.min(Math.max(1, requested), old + 1); if (wanted > old) s.coolSince = now; }
            } else s.coolSince = -1;
        }
        s.multiplier = wanted;
        return wanted;
    }
}
