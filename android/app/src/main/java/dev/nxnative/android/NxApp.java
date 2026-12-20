package dev.nxnative.android;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.LocaleList;

import java.util.Locale;

/** Runs first in every process of the app (the launcher, :game, :pack, :readiness, :selftest): a .nup picked in place opens there as any .nup (PickedNup) */
public final class NxApp extends Application {
    @Override protected void attachBaseContext(Context base) {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocales(LocaleList.forLanguageTags("zh-CN"));
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    @Override public void onCreate() {
        super.onCreate();
        PathUtil.app = this;   // a picked folder on an SD card or USB drive: its mount from StorageManager (PathUtil.listedMount)
        PickedNup.install(this);
        dev.peanuts.ui.AppScreens.install(this);   // PEANUTS: the app's pages in other processes keep the second display's page (dev.peanuts.ui.AppScreens)
        dev.peanuts.build.Kits.attach(this);   // PEANUTS: build kits: every process reads a fix release's game index (Kits.index), the packer's version check too
        dev.peanuts.ui.SystemBars.install(this);   // landscape: the launcher's pages without Android's status and navigation bars, as a game
    }
}
