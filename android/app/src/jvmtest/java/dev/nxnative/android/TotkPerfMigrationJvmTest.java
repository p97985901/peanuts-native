package dev.nxnative.android;

public final class TotkPerfMigrationJvmTest {
    private static void eq(int a, int b, String m) { if (a != b) throw new AssertionError(m + ": " + a + " != " + b); }
    public static void main(String[] args) {
        eq(60, TotkPerfMigration.cap(120), "TOTK old cap");
        eq(60, TotkPerfMigration.target(120), "LSFG target");
        eq(3, TotkPerfMigration.ndsr(4, 2), "SGSR choice migrates to forced Native");
        if (TotkPerfMigration.shouldMigrate(2)) throw new AssertionError("manual setting after v2 must not be migrated again");
        if (!TotkPerfMigration.shouldMigrate(1)) throw new AssertionError("v1 users must receive v2 migration");
        eq(45, TotkPerfMigration.cap(45), "other caps unchanged");
        eq(3, TotkPerfMigration.ndsr(4, 4), "migration always forces Native, independent of global SGSR");
        System.out.println("ok");
    }
}
