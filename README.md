# Elysium Home

Elysium Home is an Android launcher with a customizable dock, favorites bar, widgets, and Sideblade drawer. Simple mode offers a label-first layout; hold a favorite and slide it to rearrange the bar.

## Folder appearance in the launcher’s theme editor

<img src="media/view-1.jpg" alt="Folder shape and built-in icon controls" width="340"> <img src="media/view-2.jpg" alt="Folder theme preview and color options" width="340">

[Watch the six-second screenshot reel](media/preview.mp4) · Captured Android interface, shown without personal content.

## Themed icons · 1.00.18

Turn on **Themed icons** in the theme editor’s **Icons** tab to match the launcher and Sideblade to your accent and surface colors. Change the palette or use Color Match to recolor the icons. Turn the switch off to return to your previous icon source.

On Android 13 and newer, Elysium looks for the app’s own monochrome artwork first. If that’s missing, it tries the adaptive foreground or the original icon. If it can’t extract a usable mark, it keeps the original artwork.

## Build the launcher

Use JDK 21 and Android SDK Platform 35. Set `ANDROID_HOME` or point `sdk.dir` in `local.properties` to your Android SDK. From the repository root on Linux or macOS:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. It uses your local Android debug key, so it cannot update an installation signed with a different key. Use a separate test device or emulator if you want to keep an existing installation.

The `app` module contains Elysium Home. The `wallpaper` module contains the companion wallpaper app. To run the additional integration checks, use `python3 -m unittest discover -s tests`.
