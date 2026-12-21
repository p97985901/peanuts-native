package dev.nxnative.android;

public final class TotkPerfMigrationJvmTest {
    private static void eq(int a, int b, String m) { if (a != b) throw new AssertionError(m + ": " + a + " != " + b); }
    public static void main(String[] args) {
        eq(60, TotkPerfMigration.cap(120), "TOTK old cap");
        eq(60, TotkPerfMigration.target(120), "LSFG target");
        eq(2, TotkPerfMigration.ndsr(4, 2), "SGSR choice migrates to global bilinear default");
        eq(60, TotkPerfMigration.cap(120), "post-migration manual 120 is not re-migrated by pure rule");
        eq(45, TotkPerfMigration.cap(45), "other caps unchanged");
        eq(4, TotkPerfMigration.ndsr(4, 4), "global default SGSR remains SGSR");
        System.out.println("ok");
    }
}
