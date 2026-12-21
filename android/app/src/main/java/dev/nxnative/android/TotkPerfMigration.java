package dev.nxnative.android;

/** One-shot preference migration rules, separate from Android storage for JVM regression coverage. */
final class TotkPerfMigration {
    private TotkPerfMigration() {}
    static int cap(int saved) { return saved > 60 ? 60 : saved; }
    static int target(int saved) { return saved > 60 ? 60 : saved; }
    static int ndsr(int saved, int globalDefault) { return saved == 4 ? globalDefault : saved; }
}
