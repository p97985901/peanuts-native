package dev.nxnative.android;

public final class LsfgPolicyJvmTest {
    private static void eq(int want, int got, String why) { if (want != got) throw new AssertionError(why + ": expected " + want + ", got " + got); }
    public static void main(String[] args) {
        LsfgPolicy.State s = new LsfgPolicy.State();
        for (int i=0;i<12;i++) LsfgPolicy.sample(s, 28, i*33, false, false, 4);
        eq(4, s.multiplier, "28 ms boundary does not lower");
        LsfgPolicy.sample(s, 28.1f, 500, false, false, 4);
        eq(3, s.multiplier, "above 28 lowers one level");
        for (int i=0;i<60;i++) LsfgPolicy.sample(s, 41, 1000+i*33, false, false, 4);
        if (s.multiplier > 2) throw new AssertionError("over 40 ms clamps at 2x");
        // High load remains held; a single cool sample does not restore.
        LsfgPolicy.State r = new LsfgPolicy.State();
        for (int i=0;i<20;i++) LsfgPolicy.sample(r, 15, 1+i*500, false, false, 4);
        eq(2, r.multiplier, "cool period starts but does not immediately restore");
        LsfgPolicy.sample(r, 15, 10_001, false, false, 4);
        eq(3, r.multiplier, "10 seconds cool restores one level");
        LsfgPolicy.State h = new LsfgPolicy.State();
        eq(2, LsfgPolicy.sample(h, 10, 0, true, false, 4), "yellow caps at 2");
        eq(1, LsfgPolicy.sample(h, 10, 500, false, true, 4), "red forces 1x/off");
        eq(1, LsfgPolicy.sample(h, 10, 1000, false, false, 4), "green starts hysteresis, no instant restore");
        System.out.println("ok");
    }
}
