-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# BuildConfig & resources looked up via reflection / getIdentifier
-keep class dev.nxnative.android.BuildConfig { *; }
-keepclassmembers class dev.nxnative.android.R$* {
    public static <fields>;
}

# Manifest / entry components
-keep class dev.nxnative.android.AuthBridgeProvider { *; }
-keep class dev.nxnative.android.LoginActivity { *; }

# Manifest components & launchers
-keep class dev.nxnative.android.NxApp { *; }
-keep class dev.nxnative.android.MainActivity { *; }
-keep class dev.nxnative.android.FrontendLaunch { *; }
-keep class dev.nxnative.android.GameActivity { *; }
-keep class dev.nxnative.android.ReadinessActivity { *; }
-keep class dev.nxnative.android.SelftestActivity { *; }
-keep class dev.nxnative.android.LogProvider { *; }
-keep class dev.nxnative.android.PackService { *; }
-keep class dev.peanuts.** extends android.app.Activity { *; }
-keep class dev.peanuts.** extends android.app.Service { *; }
-keep class dev.peanuts.** extends android.content.ContentProvider { *; }
-keep class dev.peanuts.** extends android.content.BroadcastReceiver { *; }

# JNI entrypoints and classes looked up / called back from C/C++
-keep class dev.nxnative.android.Native { *; }
-keep class dev.nxnative.android.Native$* { *; }
-keep class dev.nxnative.android.PackEngine { *; }
-keep class dev.nxnative.android.PackNative { *; }
-keep class dev.nxnative.android.TextInput { *; }
-keep class dev.nxnative.android.UserPicker { *; }
-keep class dev.nxnative.android.CtrlScreen { *; }
-keep class dev.nxnative.android.Rumble { *; }
-keep class dev.peanuts.Bridge { *; }
-keep class dev.peanuts.importer.Native { *; }
-keep class dev.peanuts.importer.Native$* { *; }
-keep class io.github.davdxpx.mistel.mncf.** { *; }

# Cross-package reflection targets (dev.peanuts.* <-> dev.nxnative.android.*)
-keep class dev.nxnative.android.Game { *; }
-keep class dev.nxnative.android.Game$* { *; }
-keep class dev.nxnative.android.GameList { *; }
-keep class dev.nxnative.android.GameList$* { *; }
-keep class dev.nxnative.android.GameCopy { *; }
-keep class dev.nxnative.android.GameSettings { *; }
-keep class dev.nxnative.android.GameSettings$* { *; }
-keep class dev.nxnative.android.GamePagePort { *; }
-keep class dev.nxnative.android.GameUpscaler { *; }
-keep class dev.nxnative.android.Profile { *; }
-keep class dev.nxnative.android.Profile$* { *; }
-keep class dev.nxnative.android.Pack { *; }
-keep class dev.nxnative.android.Pack$* { *; }
-keep class dev.nxnative.android.PackCheck { *; }
-keep class dev.nxnative.android.PackFind { *; }
-keep class dev.nxnative.android.PackFind$* { *; }
-keep class dev.nxnative.android.PackUi { *; }
-keep class dev.nxnative.android.PackZip { *; }
-keep class dev.nxnative.android.BuildCheck { *; }
-keep class dev.nxnative.android.BuildCheck$* { *; }
-keep class dev.nxnative.android.DumpCheck { *; }
-keep class dev.nxnative.android.DumpCheck$* { *; }
-keep class dev.nxnative.android.Job { *; }
-keep class dev.nxnative.android.Job$* { *; }
-keep class dev.nxnative.android.Folders { *; }
-keep class dev.nxnative.android.Nup { *; }
-keep class dev.nxnative.android.Nup$* { *; }
-keep class dev.nxnative.android.PickedNup { *; }
-keep class dev.nxnative.android.AppStorage { *; }
-keep class dev.nxnative.android.CopyPlan { *; }
-keep class dev.nxnative.android.SaveStore { *; }
-keep class dev.nxnative.android.SaveUi { *; }
-keep class dev.nxnative.android.PathUtil { *; }
-keep class dev.nxnative.android.Prefs { *; }
-keep class dev.nxnative.android.CpuCores { *; }
-keep class dev.nxnative.android.GpuDriver { *; }
-keep class dev.nxnative.android.GpuDriver$* { *; }
-keep class dev.nxnative.android.GpuGl { *; }
-keep class dev.nxnative.android.DriverFetch { *; }
-keep class dev.nxnative.android.DriverFetch$* { *; }
-keep class dev.nxnative.android.DriverZip { *; }
-keep class dev.nxnative.android.ScreenMode { *; }
-keep class dev.nxnative.android.ResScale { *; }
-keep class dev.nxnative.android.LinkPlay { *; }
-keep class dev.nxnative.android.PadFocus { *; }
-keep class dev.nxnative.android.Ui { *; }
-keep class dev.nxnative.android.TotkSaveBridge { *; }
-keep class dev.peanuts.saveedit.totk.** { *; }
-keep class dev.nxnative.android.Ui$* { *; }
-keep class dev.nxnative.android.Users { *; }
-keep class dev.nxnative.android.Users$* { *; }
-keep class dev.nxnative.android.Ondevice { *; }
-keep class dev.nxnative.android.Ondevice$* { *; }
-keep class dev.nxnative.android.AdvancedSettings { *; }
-keep class dev.nxnative.android.AdvancedTable { *; }
-keep class dev.nxnative.android.AdvancedTable$* { *; }
-keep class dev.nxnative.android.Streams { *; }
-keep class dev.peanuts.Catalog { *; }
-keep class dev.peanuts.Catalog$* { *; }
-keep class dev.peanuts.Installer { *; }
-keep class dev.peanuts.Installer$* { *; }
-keep class dev.peanuts.build.Kits { *; }
-keep class dev.peanuts.build.NspDirect { *; }
-keep class android.os.Build$VERSION { *; }

-dontwarn java.awt.**
-dontwarn javax.swing.**
