# Quiet: a minimalist Android launcher (Android 8.0+)

Black screen, white text, no icons, no badges, no widgets.

## Use
- Home shows the time, the date and up to 6 favourite apps.
- Swipe up or tap "all apps" to open the searchable app list. Press the keyboard's Go key to launch the top match.
- Swipe down at the top of the list, or press Back, to close it.
- Long-press any app to add it to or remove it from home, hide it, open App info, or uninstall it.
- Long-press empty space on home for options (show hidden apps, default launcher settings, phone settings).

## Build
1. Install Android Studio and open this folder. It will fetch Gradle and the SDK.
2. Run the `app` configuration on a phone or emulator, or choose Build > Build APK(s).
3. Press Home and pick "Quiet" as the default launcher.

From the command line, with the Android SDK installed: `gradle assembleDebug`. The APK is at `app/build/outputs/apk/debug/`.

## Tweaks
All the code is in `app/src/main/java/com/quiet/launcher/MainActivity.java`. Change `MAX_FAVS`, the text sizes, or the colours (`FG` and `DIM`) at the top of the file.
