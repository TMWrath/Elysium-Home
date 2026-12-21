# Elysium Home

Elysium Home is an Android launcher with two home screen styles. Choose **Simple** to browse apps by name or **Normal** to arrange apps, folders, and widgets yourself.

## Launcher styles: Simple and Normal

Choose a style during setup or switch anytime in **Settings → Launcher mode**. Trying Simple keeps your Normal layout intact.

### Simple

Find apps by name instead of scanning a grid of icons. A digital clock, search field, and alphabetical list of app names sit over your wallpaper. Press and hold an app to **Add to favorites** or **Add to folder**. Swipe across the clock to bring up media controls.

To return to your saved layout, press and hold the clock and choose **Switch to normal launcher**.

### Normal

Arrange your home screen around what you want to see at a glance. Put a calendar widget above your dock, group apps into folders, and keep your most-used apps in the Favorites bar. Press and hold a favorite, then slide it to change its position.

Use gestures and the Sideblade drawer for quick access, or set up [Workspaces (Spaces)](#workspaces-spaces) to switch between entire layouts.

## Workspaces (Spaces)

Keep a calendar widget and project folders on your **Work** home screen, then switch to **Music** for playback controls and a dock full of audio apps. Switch back to Work and your calendar is right where you left it.

Elysium lets you keep up to **five personal Spaces**. Each saves its own home screen layout, folders, widgets, widget sidebar, dock, wallpaper, and gestures.

1. Open **Settings → Workspaces → New workspace** and give your Space a name.
2. Tap its name to switch to it. New Spaces start empty, so you can build a layout without rearranging your current one.
3. To switch back, tap another Space in **Workspaces**. For a shortcut, assign a home screen gesture to the Space you want to open.

Press and hold a Space to rename or delete it. The built-in **Demo Showcase** is separate from your five personal Spaces.

## Folders and subfolders

A folder can hold **both apps and other folders**. Keep the apps you reach for most at the top, then group the rest by what you use them for. For example, a single **Travel** folder could look like this:

```text
Travel
├── Maps
├── Flights
│   ├── Delta
│   └── United
└── Getting around
    ├── Lyft
    └── Uber
```

Open **Travel** to launch Maps right away. When it’s time to check in, open **Travel → Flights** to see just your airline apps. Only **Travel** needs a spot in the main app drawer.

### How to nest folders

1. In **Folders**, tap **+ New folder** and name it **Flights**. Open **Items**, choose your airline apps under **Select items**, then tap **Create Folder**. Repeat for **Getting around** with your ride apps.
2. Create **Travel**. Under **Items → Select items**, choose **Maps** alongside the **Flights** and **Getting around** folders, then tap **Create Folder**.
3. To organize an existing folder, open it in **Folders**, update its **Items**, and tap **Save Changes**. You can add a whole folder without selecting its apps again.

## Sideblade

Open another app without going back to your home screen. For example, while reading a recipe in your browser, swipe in from the edge, search for **Clock**, and open it to set a timer. If you just want to check a folder, tap outside the drawer to return to the recipe.

1. Open **Settings → Sideblade**, grant permission to display over other apps, and turn on **Enable Sideblade**.
2. Choose the left or right edge. Adjust the handle’s width, height, distance from the top, and opacity so it sits within thumb reach.
3. Tap the handle or swipe inward to open the drawer. Pick a favorite, browse folders, or slide along the alphabet rail to jump to a letter.

Sideblade follows your launcher style. **Simple** shows apps and favorites by name. **Normal** shows app icons, package names, and an icon-based Favorites bar.

Under **Sideblade gestures**, assign separate actions to a tap and to inward, upward, and downward swipes. For example, keep the inward swipe for the drawer, swipe up to launch an app, and swipe down to switch [Spaces](#workspaces-spaces).

## Theming

Open **Settings → Theme** to customize folders and app icons, pick your own colors, or let your home wallpaper set the palette.

### Folders

In **Folders**, turn on **Show App Preview Grid** to see up to four apps on each folder. Prefer a single symbol? Turn the grid off and choose a built-in icon or a custom image. Empty folders always use the folder icon.

Set a default shape, border, opacity, and text color for your folders. You can also give an individual folder its own style without changing the others.

<img src="media/view-1.jpg" alt="Folder shape and built-in icon controls" width="340"> <img src="media/view-2.jpg" alt="Folder theme preview and color options" width="340">

[Watch the six-second screenshot reel](media/preview.mp4) · Captured Android interface, shown without personal content.

### Icons

In **Icons**, preview the original app icons, the built-in Elysium pack, or a compatible icon pack installed on your device. Turn on **Themed icons** to use your accent and surface colors across the launcher and Sideblade. Turn it off to return to your previous icon source.

On Android 13 and newer, Elysium looks for the app’s own monochrome artwork first. If that’s missing, it tries the adaptive foreground or the original icon. If it can’t extract a usable mark, it keeps the original artwork.

### Colors

In **Global**, turn off **Match wallpaper colors** to choose two colors independently:

- **Accent color** highlights details such as icons and headers.
- **Surface tint** sets the background color of the dock, Sideblade, folders, and cards. Choose **Blackout** for pure black.

### Automatic theming from your wallpaper

Open **Global → Wallpaper colors** and turn on **Match wallpaper colors**. Each time you apply a new home wallpaper, Elysium updates the accent and surface colors to match. If **Themed icons** is on, your icons follow the new palette too.

For example, switch from a sunset photo to a forest scene and the launcher picks up the new colors without you having to choose swatches again.

## Build the launcher

Use JDK 21 and Android SDK Platform 35. Set `ANDROID_HOME` or point `sdk.dir` in `local.properties` to your Android SDK. From the repository root on Linux or macOS:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. It uses your local Android debug key, so it cannot update an installation signed with a different key. Use a separate test device or emulator if you want to keep an existing installation.

The `app` module contains Elysium Home. The `wallpaper` module contains the companion wallpaper app. To run the additional integration checks, use `python3 -m unittest discover -s tests`.
