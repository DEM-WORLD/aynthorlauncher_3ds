# DEM//OS for the AYN Thor

A home screen for the AYN Thor's two screens, laid out like a classic two-screen
handheld menu: your apps on the bottom, the one you picked on top. All art is original.

## Install

Download the APK from [Releases](../../releases/latest), or add this repo's address to
Obtainium for updates. Open it once and choose **DEM//OS** as the home app.

It never goes online: the app has no internet permission.

## What it does

- **Four styles** (Mix, Flat, Glass, Ink) that work with any theme, four main colors,
  your own wallpapers and fonts.
- **Pick a screen for each app** with **Y**. An app on one screen leaves the menu on the other.
- **Search, recent apps, music controls, files and a play log** along the top.
- **Everything works from the controller.** Settings, Screens, Button guide lists it all.

## If something goes wrong

- A screen that stops is restarted by itself.
- Hold **L + R** for 3 seconds to rebuild both screens.
- **Settings, Fix it** has restarts, Safe mode, a way back to another home app, and a problem log.

## How it is built

- `TopActivity` is the home app. `BottomActivity` is the second screen's own home, so it keeps
  running whatever happens on top.
- The menu is drawn by the files in `app/src/main/assets/www`, one page per screen. The bottom
  page runs the menu and the top page follows it.
- Pushing to `main` builds a signed APK and publishes a release.
- Pushing to `thor-test` runs the app on an Android 13 emulator with a second, Thor-sized screen
  (`test/thor_test.py`).
