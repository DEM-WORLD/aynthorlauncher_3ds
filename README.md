# Hinge Home

A dual-screen home screen for the AYN Thor, laid out like a classic
two-screen handheld menu: your apps on the bottom screen, a big preview of
the selected app on the top screen. Original design; no Nintendo art,
logos or sounds.

## What it does

- **Bottom screen:** every app on the Thor in a grid that scrolls sideways.
  Tap once to select, tap again to open.
- **Top screen:** clock, date, battery, and a large card for the selected app or folder.
- **No stuck bottom screen:** the menu leaves the bottom screen as soon as an
  app opens, and comes back when you press Home.
- **Controller:** D-pad or left stick to move, **A** open, **B** back,
  **X** options, **Y** open on the other screen, **L/R** scroll a page,
  **Start** settings, **Select** change icon size.
- **Folders and order:** hold a tile, then drag it. Drop it between tiles to
  move it, or hold it over the middle of another app to make a folder.
- **Settings:** rows of icons, 5 color themes, sort A to Z, hidden apps,
  and a shortcut to change your home app back.

## Build

Every push to `main` builds a signed APK with GitHub Actions and publishes
it as a GitHub Release, so Obtainium can install and update it.
