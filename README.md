# DEM//OS for the AYN Thor

A home screen for the AYN Thor's two screens, laid out like a classic two-screen
handheld menu: your apps on the bottom, the one you picked on top. All art is original.

## Install

Download the APK from [Releases](../../releases/latest), or add this repo's address to
Obtainium for updates. Open it once and choose **DEM//OS** as the home app.

It only goes online for the weather widget, and only after you pick a city. Nothing else leaves the device.

## What it does

- **Five DEM styles** (Dem//Origin, Canvas, Amethyst, Mono, Lucent) and more, four ways to draw them
  (Mix, Flat, Glass, Ink), four main colors, your own wallpapers and fonts.
- **Widgets like stickers**: record player, picture, weather, Thor monitor, clock, keep playing, note and
  ink tank. Press **X** on an empty space. Move and resize them by hand or with the D-pad.
- **Folders in four looks**, for all of them or one at a time.
- **Pick a screen for each app** with **Y**. An app on one screen leaves the menu on the other.
- **Search, recent apps, music controls, files and a play log** along the top.
- **Everything works from the controller.** Settings, Screens, Button guide lists it all.

## If something goes wrong

- A screen that stops is restarted by itself.
- Hold **L + R** for 3 seconds to rebuild both screens.
- **Settings, Fix it, Run a full check-up** tests both screens, the buttons, layout and speed, repairs what it
  can, and restarts DEM//OS. Your setup is copied first and put back if anything interrupts it.
- **Settings, Fix it** also has single restarts, Safe mode, a way back to another home app, and a problem log.

## How it is built

- `TopActivity` is the home app. `BottomActivity` is the second screen's own home, so it keeps
  running whatever happens on top.
- The menu is drawn by the files in `app/src/main/assets/www`, one page per screen. The bottom
  page runs the menu and the top page follows it.
- Pushing to `main` builds a signed APK and publishes a release.
- Pushing to `thor-test` runs the app on an Android 13 emulator with a second, Thor-sized screen
  (`test/thor_test.py`).

## Good to know

- The record player shows the song and cover once you allow DEM//OS under notification access. It has every
  kind of notification switched off and only looks at what is playing.
- Android hides CPU and GPU temperatures on some devices. The monitor leaves out what it can't read.
- Weather data by [Open-Meteo.com](https://open-meteo.com/), CC BY 4.0.

Made by [DEM](https://dem-world.github.io/DEM/). [Instagram](https://www.instagram.com/dr.dem_/), [Ko-fi](https://ko-fi.com/drdem)
