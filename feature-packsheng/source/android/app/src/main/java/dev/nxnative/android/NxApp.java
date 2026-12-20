package dev.nxnative.android;

import android.app.Application;

/** Runs first in every process of the app (the launcher, :game, :pack, :readiness, :selftest): a .nup picked in place opens there as any .nup (PickedNup) */
public final class NxApp extends Application {
    private static volatile android.content.Context app;

    static android.content.Context context() { return app; }

    @Override public void onCreate() {
        super.onCreate();
        app = this;
        dev.peanuts.StartupLog.install(this);   // PEANUTS: capture startup & uncaught exceptions across all 5 processes (:main, :game, :readiness, :selftest, :pack) and mirror logs to Download/PeanutsNative/logs/
        PickedNup.install(this);
        dev.peanuts.ui.AppScreens.install(this);   // PEANUTS: the app's pages in other processes keep the second display's page (dev.peanuts.ui.AppScreens)
        dev.peanuts.build.Kits.attach(this);   // PEANUTS: build kits: every process reads a fix release's game index (Kits.index), the packer's version check too
    }
}
