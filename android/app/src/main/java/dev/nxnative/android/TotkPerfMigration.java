package dev.nxnative.android;

/** One-shot preference migration rules, separate from Android storage for JVM regression coverage. */
final class TotkPerfMigration {
    private TotkPerfMigration() {}
    static boolean shouldMigrate(int version) { return version < 2; }
    static int cap(int saved) { return saved > 60 ? 60 : saved; }
    static int target(int saved) { return saved > 60 ? 60 : saved; }
    static int ndsr(int saved, int globalDefault) { return 3; }
}
