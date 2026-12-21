package dev.nxnative.android;

public final class LsfgPolicyJvmTest {
    private static void eq(int want, int got, String why) { if (want != got) throw new AssertionError(why + ": expected " + want + ", got " + got); }
    public static void main(String[] args) {
        LsfgPolicy.State s = new LsfgPolicy.State();
        eq(4, LsfgPolicy.sample(s, 12, 28, 28, 28, 0, false, false, 4), "28 ms boundary does not lower");
        eq(3, LsfgPolicy.sample(s, 12, 28.1f, 28.1f, 28.1f, 500, false, false, 4), "above 28 lowers one tier");
        eq(2, LsfgPolicy.sample(s, 12, 90.9f, 104, 175, 1000, false, false, 4), "over 40 clamps to 2x or below");
        // Mixed menu/world periods: the native high-draw window excludes the 192 draws / 0.4 ms menu frames.
        // The high-draw data remains 4000 draws / ~90 ms, so it must not be diluted into an upshift.
        LsfgPolicy.State mixed = new LsfgPolicy.State(); mixed.multiplier = 4;
        eq(2, LsfgPolicy.sample(mixed, 1, 90, 90, 90, 1500, false, false, 4), "192-draw/0.4 ms menu cannot dilute 4000-draw/90 ms world: downgrade");
        eq(2, LsfgPolicy.sample(mixed, 0, -1, -1, -1, 2000, false, false, 4), "menu-only window with no high-draw samples never restores");

        LsfgPolicy.State r = new LsfgPolicy.State();
        eq(2, LsfgPolicy.sample(r, 10, 15, 15, 15, 1, false, false, 4), "cool period starts without immediate restore");
        eq(2, LsfgPolicy.sample(r, 10, 15, 15, 15, 9_999, false, false, 4), "under ten seconds stays put");
        eq(3, LsfgPolicy.sample(r, 10, 15, 15, 15, 10_001, false, false, 4), "ten seconds high-draw cool restores one step");
        eq(3, LsfgPolicy.sample(r, 0, -1, -1, -1, 20_002, false, false, 4), "no samples prevent another recovery step");
        eq(2, LsfgPolicy.sample(new LsfgPolicy.State(), 10, 10, 15, 28, 0, true, false, 4), "yellow caps at 2x");
        eq(2, LsfgPolicy.sample(new LsfgPolicy.State(), 10, 10, 15, 28, 0, false, true, 4), "red caps at 2x but never disables a user-enabled chain");
        eq(2, LsfgPolicy.sample(new LsfgPolicy.State(), 10, 65, 90, 120, 0, false, true, 4), "red plus a slow GPU still cannot reduce the adaptive multiplier below 2x");
        eq(2, LsfgPolicy.sample(new LsfgPolicy.State(), 10, 10, 15, 28, 0, false, true, 2), "red preserves the user's 2x selection");
        LsfgPolicy.State thermal = new LsfgPolicy.State();
        eq(2, LsfgPolicy.stableThermalBand(thermal, 2, 0), "moderate/severe thermal escalation is immediate");
        eq(2, LsfgPolicy.stableThermalBand(thermal, 1, 1_000), "one cooler sample cannot release thermal cap");
        eq(2, LsfgPolicy.stableThermalBand(thermal, 2, 2_000), "a returning hot sample cancels recovery dwell");
        eq(2, LsfgPolicy.stableThermalBand(thermal, 1, 3_000), "cooling dwell restarts after hotter reading");
        eq(1, LsfgPolicy.stableThermalBand(thermal, 1, 8_000), "sustained lower band releases after five seconds");
        eq(1, LsfgPolicy.stableThermalBand(thermal, -1, 20_000), "unavailable thermal status is not treated as cooling");
        eq(2, LsfgPolicy.stableThermalBand(thermal, 2, 8_001), "a severe status 2/3 class escalates immediately again");
        LsfgPolicy.State held = new LsfgPolicy.State(); held.multiplier = 2;
        eq(2, LsfgPolicy.sample(held, 0, -1, -1, -1, 2_000, false, true, 4), "initial thermal evaluation stays 2x without a representative sample");
        System.out.println("ok");
    }
}
