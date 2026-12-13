# JellyGames Client — play your Jellyfin games on TV, handhelds and phones

*[Version française](README.fr.md)*

Native apps for **[JellyGames](https://github.com/seb20137/jellyfin-games)**, the Jellyfin plugin
that streams recomps, emulated and Steam games from your server. The games run on the server; the
apps show the library, launch a game and receive the stream over **native WebRTC** (H.264 video
decoded by the device's hardware, Opus audio, controllers over a data channel). No WebView.

> You need a Jellyfin server with the JellyGames plugin and its agent: see
> [jellyfin-games](https://github.com/seb20137/jellyfin-games). The apps contain no server
> address: everyone types their own. No games are included.

| App | For | System | Download |
|---|---|---|---|
| [**JellyGames for Apple TV**](#apple-tv) | Apple TV 4K | tvOS 26+ | [`.ipa`](https://github.com/seb20137/jellygames-client/releases?q=apple-tv) |
| [**JellyGames for Android TV**](#android-tv) | Android TV, Google TV, boxes | Android 9+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-tv-v) |
| [**JellyGames Lite**](#lite) | Small TVs and boxes (1 GB of RAM) | Android 7+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-tv-lite) |
| [**JellyGames Retroid**](#retroid) | Android handhelds: Retroid Pocket 5, AYN… | Android 9+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-retroid) |
| [**JellyGames for phones**](#phone) | Phones and tablets | Android 9+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-phone) |
| [**JellyGames for R36S**](#r36s) | R36S and clones (RK3326 handhelds) | ArkOS, dArkOS | [`.zip`](https://github.com/seb20137/jellygames-client/releases?q=r36s) |

All of them can be installed side by side. In a browser, JellyGames needs no app: it is part of
Jellyfin's web page.

## What every app does

- **Sign in** with Quick Connect (a code approved on the phone) or a password; **profiles** —
  *Who's playing?* — each person keeps their account, controllers and picture quality.
- **Library**: featured carousel, rows *Resume*, *Live* and one per console, badges (playing,
  coming soon, unavailable, installing), availability refreshed every 10 s.
- **Play**: loading screen with the server's progress, up to 4 controllers, in-game menu (picture
  quality, controllers, chat and salon, restart, back to the library while the game keeps running,
  quit).
- **Controllers**: before a game, say which one you hold (Xbox, PlayStation or Nintendo); the
  server gives the game that controller's letters, so the button marked A does A everywhere. The
  choice is remembered per person and per controller model.
- **Live**: join a friend's game as player 2 to 4, or watch it.
- **Add games**: Steam games (pick, install, share, sign in to Steam by QR code) and ROMs sent from
  a phone through a short-lived, single-account upload link shown as a QR code.

## Apple TV

A tvOS app in SwiftUI with the Apple TV look: Liquid Glass tabs, featured carousel, background
that follows the selection.

- Video decoded by the Apple TV's chip, up to 4 controllers (Xbox, PlayStation, Switch Pro,
  8BitDo…) and a keyboard; the Siri Remote's *Menu* opens the in-game menu.
- **Top Shelf**: the home screen banner shows your latest games (covers, backgrounds, or both).
- ROMs from the phone: the Apple TV shows a QR code, the phone sends the files, the Apple TV passes
  them to the server.

**Install**: the `.ipa` files aren't signed. Install them with
[atvloadly](https://github.com/bitxeno/atvloadly) (renews the app automatically with a free Apple
account), Sideloadly or Xcode. `JellyGames-sans-bandeau.ipa` has no Top Shelf, for Apple accounts
that refuse the app group it needs.
**Build** (a Mac with Xcode 26 and XcodeGen): see [`apple-tv/`](apple-tv/README.md).

## Android TV

The full app for the TV, in Jetpack Compose with the same Apple TV look (frosted glass on
Android 12+).

- Controllers, a Bluetooth keyboard, or the remote for the menus; **Home**, **Select + Start held
  1 s** or **Back** opens the in-game menu, and **B never closes the player**.
- ROMs from a phone by QR code, from a USB stick or the TV's storage.
- **Android TV home screen**: *Continue* for the running game and a *Recent games* channel.

## Lite

For modest TVs and boxes: the same features in classic Android Views, no blur, light images —
about 80 MB of memory in a game.

![JellyGames Lite](docs/screenshots/lite-home.jpg)

## Retroid

**JellyGames Retroid** is made for Android handhelds with a built-in controller and a touch
screen, such as the **Retroid Pocket 5**:

- **touch** is the game's mouse (the Wii U GamePad's screen in Cemu) and the Android keyboard types
  into the game; the console's **volume buttons** set the game's sound;
- a **Consoles** row and a page per console, rows of 7 games then *Show all*;
- the **pause menu** has the game's chat on the right: text, quick messages, hold-to-talk voice
  messages, an open mic for the salon (remembered per person), and *Manage the salon* to let in
  someone refused by mistake;
- the **stick LEDs** take the console's colours, or follow the dominant colour of the game's
  picture live (left half → left stick, right half → right stick), with a red/green/blue test;
  your own colours come back when you leave the app (firmwares with the vendor LED service, as on
  Retroid and AYN devices);
- **Set up my buttons**: a wizard that learns each button by its position, per person and per
  controller model; a known controller is no longer asked for at each game.

| Home | Consoles |
|---|---|
| ![Retroid home](docs/screenshots/retroid-home.jpg) | ![Consoles row](docs/screenshots/retroid-consoles.jpg) |
| **A console's page** | **Game page** |
| ![Console page](docs/screenshots/retroid-console-page.jpg) | ![Game page](docs/screenshots/retroid-game-page.jpg) |

## Phone

For phones and tablets, with the same Liquid Glass look:

- **touch controls** over the game with a layout per console (only the useful buttons), and an
  editor to move, resize or hide them, per console or per game; layouts can be shared as text;
- they step aside when a Bluetooth controller connects, and come back when it disconnects;
- each person's settings (layouts, controllers, picture quality) are **synced with their Jellyfin
  account**, so they follow you to another phone;
- off Wi-Fi, the app offers a reduced quality (720p, 30 fps, 4 Mb/s by default).

![Touch controls](docs/screenshots/phone-touch-controls.jpg)

## R36S

**JellyGames for R36S** is a small native Linux app (Rust, SDL2) for the R36S and its clones
under **ArkOS** or **dArkOS**, installed as a PortMaster-style port in *Ports*:

- made for the 640×480 screen and the console's buttons only: server address on an on-screen
  keyboard, Quick Connect, a cover carousel per console, game page, settings;
- the game is streamed at **640×360**, the screen's width (`Play?res=`, plugin 1.0.1+), decoded
  by the processor — about 3 Mb/s;
- **Select + Start held 1 s**: resume, reconnect, stats, stop the game, or back home with the game
  still running;
- one binary that only needs the console's SDL2; it also runs on a Linux PC for testing.

**Install**: unzip `JellyGames-R36S-<version>.zip` at the root of the SD card's ROMs partition
(`ports/JellyGames.sh` + `ports/jellygames/`), then restart EmulationStation. Wi-Fi is needed (a
USB dongle on the R36S). **Build and test on a PC**: see [`r36s/`](r36s/README.md).

| Home | Game page |
|---|---|
| ![R36S home](docs/screenshots/r36s-home.png) | ![R36S game page](docs/screenshots/r36s-game-page.png) |
| **Quick Connect** | **Settings** |
| ![R36S Quick Connect](docs/screenshots/r36s-quick-connect.png) | ![R36S settings](docs/screenshots/r36s-settings.png) |

## Install an Android app

Pick the APK that matches the processor: `arm64-v8a` for recent devices (Retroid Pocket 5,
phones), `armeabi-v7a` for most TVs and boxes. Then:

```sh
adb install JellyGames-TV-<version>-armeabi-v7a.apk
```

or open the APK on the device (USB stick, the *Downloader* app on a TV) after allowing unknown
apps. All APKs are signed with the same key, so updates install over the previous version.

## Repository

```
apple-tv/   the tvOS app (SwiftUI, XcodeGen project, LiveKit WebRTC) — build: apple-tv/README.md
android/    the four Android apps on a shared core (Kotlin, Compose, stream-webrtc-android):
            app-full (Android TV + Retroid flavors), app-lite, app-phone, core-*  — build: android/README.md
r36s/       the R36S app (Rust, SDL2, libdatachannel, FFmpeg) — build and PC tests: r36s/README.md
docs/       screenshots
```

## Licence

GPL-3.0, like the server. Third-party components and their licences are listed in each app's
README.
