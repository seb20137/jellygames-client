# JellyGames for Android TV

*[Version française](README.fr.md)*

Two native Android TV apps to play the games of a Jellyfin server running the **JellyGames** plugin,
with a controller, on the TV. They are clients: the games run on the server, the apps receive the
Selkies stream (H.264 video, Opus audio, data channel) over **native WebRTC** — no WebView — and the
video is decoded by the TV's hardware decoder.

| App | Package | For | Interface |
|---|---|---|---|
| **JellyGames** (`app-full`) | `org.jellygames.tv` | Android TV / Google TV 9+ | Compose, Apple TV look: featured carousel, background that follows the selection, frosted glass (Android 12+) |
| **JellyGames Lite** (`app-lite`) | `org.jellygames.tv.lite` | TVs with 1 GB of RAM, Android 7+ | Classic Views, no blur, light images; about 80 MB in game |
| **JellyGames phone** (`app-phone`) | `org.jellygames.phone` | Phones and tablets, Android 9+ | Compose, Liquid Glass look like the Full app, customizable touch controls (see [Phone app](#phone-app)) |

Both can be installed side by side. Neither contains a server address: everyone types their own.
**JellyGames Retroid** (`org.jellygames.retroid`, the `retroid` flavor of `app-full`) is made for
**Android handhelds** with a built-in controller and a touch screen, such as the Retroid Pocket 5:

- touching the picture is the game's mouse (the Wii U GamePad's touch screen in Cemu), and the
  Android keyboard types text into the game; small ⌨ / ☰ buttons appear for 3 s on each touch;
- the console's volume buttons set the sound during a game;
- a *Consoles* row (console logos on bright gradients) and a page per console (games in a grid);
  rows show 7 games then *Show all*; console logos as row titles and game names are settings;
- in the pause menu, the game's chat sits on the right: text field, quick messages, hold-to-talk
  voice messages (microphone permission), an open mic for the salon (kept on per person) and
  *Manage the salon*, where someone refused by mistake
  can still be allowed in;
- the stick LEDs take the colours of the console (on firmwares with the vendor LED service, as on
  Retroid and AYN devices), or live the dominant colour of the game's picture (left half to the
  left stick, right half to the right one), as a setting with a red/green/blue test; your own colour
  comes back when you leave the app;
- *Set up my buttons*: a wizard that learns each button by position, saved per person and per
  controller model.

## Requirements

- A Jellyfin server with the **JellyGames plugin 0.22.4 or later** and its agent (see the
  [server README](https://github.com/seb20137/jellyfin-games#readme)).
- An Android TV, Google TV or Android box, and a controller (Xbox, PlayStation, Switch Pro, 8BitDo…)
  or a Bluetooth keyboard.

## Install

Build the APKs (below), then install the one that matches the TV's processor: most TVs and boxes take
`armeabi-v7a`, recent ones `arm64-v8a`.

```sh
adb connect <tv-ip>          # developer options → network debugging on the TV
adb install app-full-armeabi-v7a-release.apk
```

Without a computer: put the APK on a USB stick or a web server and open it with a file manager or the
*Downloader* app on the TV (allow installing unknown apps).

## Features

- **Sign in** with Quick Connect (a code approved on the phone) or a password; servers on the local
  network are found automatically.
- **Profiles — who's playing?** Everyone who signed in on the TV is kept (account, server, encrypted
  token, controllers). With two people or more the app opens on *Who's playing?*; the person's name
  in the tab bar switches, *Add a person* signs in someone else, a long press forgets a person.
- **Library**: carousel of featured games (Full), rows *Resume*, *Live* and one per console,
  badges (playing, coming soon, unavailable, installing), availability refreshed every 10 s.
- **Play**: loading screen with the server's progress, native stream, up to 4 controllers, in-game
  menu: picture quality, controllers, Nintendo layout, restart, back to the library (the game keeps
  running), quit; for games VMs, keep the VM ready or shut it down. Full also has chat and lobby
  (accept or refuse a friend who wants to join or watch).
- **Live**: join a friend's game as player 2 to 4, or watch it.
- **Add**: **retro games (ROMs)** sent from a phone by QR code; Full also takes them from a USB stick
  or the TV's storage, and adds Steam games (pick, install, share) and connecting one's Steam account
  by QR code.
- **Android TV home screen**: *Continue* (Watch Next) for the running game; the Full app also
  publishes a *Recent games* channel (some launchers, such as Google TV, don't show app channels).

## Controllers

- **Before each game, the player says which controller they hold**: Xbox, PlayStation or Nintendo
  (and keyboard / mouse when both are plugged in). The server then gives the game the letters of
  that controller: the button marked A does A everywhere. The apps never swap buttons themselves.
- The choice is **remembered per person and per controller model**, and preselected next time; a
  Nintendo controller is checked once per model with *Press the A button*.
- A controller is plugged into the game on its **first press** (no ghost controllers).
- **Home**, **Select + Start held for 1 s**, or **Back** on the remote: the app's menu. **B never
  closes the player.** While a game loads, **Back or B cancels** (the server stops it).
- Pause menu: *My controller* (switch Xbox / PlayStation / Nintendo during the game), *Steam menu* and
  *Steam quick access* for Steam games.
- Keyboard: Enter/Space = A, Backspace = B, arrows = D-pad, WASD (ZQSD on AZERTY) = left stick,
  Esc = menu.

## Sending ROMs from a phone (secure)

The TV opens no port and never sees the files. It asks the server for a **temporary upload link**
(`POST Games/Me/DropLink`) and shows it as a QR code; the phone sends its files **straight to
Jellyfin**, on behalf of the TV's user, without signing in:

- random 256-bit token, valid for 15 minutes of inactivity (2 hours at most), 2 active links per account;
- revoked as soon as the TV leaves the screen; 2 uploads at a time per link;
- the upload page is served with `no-store`, a strict nonce-based CSP, `no-referrer` and `noindex`;
- encrypted when the server address is https — the TV warns in red otherwise.

Large disc images go through your reverse proxy: allow big request bodies (nginx:
`client_max_body_size 0;`).

## Phone app

**JellyGames for phones** (`app-phone`, package `org.jellygames.phone`, Android 9+): a third app, for
phones and tablets, that installs next to the two TV apps. Same features as the Apple TV app, adapted
to touch, built on the same core (`core-*`) and the same native WebRTC stream. Same look as the TV
app: Liquid Glass (frosted glass with sheen and rim light on Android 12+, translucent glass before),
Inter font, tvOS spinner, floating glass tab bar.

- **Navigation** in portrait (tablets: any orientation, bigger posters), bottom bar: *Games*, *Live*,
  *Add*, *Settings*. Featured carousel (swipe, auto-advance), rows *Resume*, *Live* and one per
  console, pull to refresh. Game page with Play / Resume / Stop the game and the YouTube trailer
  (opened in YouTube).
- **Like the Retroid app**: a *Consoles* row (logos on vivid gradients), rows of 7 games then
  “Show all”, console logos as row titles, a page per console (blurred console photo, games grid);
  logos and game names are settings, remembered per person.
- **Player** in full-screen landscape, screen kept on. The in-game menu (Pause, Controllers, Picture
  quality, Chat, Lobby, Restart, Quit) opens with the ☰ corner button, the Back gesture, or Home /
  Select + Start held on a controller. The game chat sits to the right of the menu: text, quick
  messages, voice messages (hold the mic), open lobby mic (remembered per person); the lobby can
  still let in someone refused by mistake.
- **Set up my buttons** (Settings or in-game menu): the Retroid app's wizard learns each button of a
  Bluetooth controller by its position, per person and controller model.
- **Touch controls** over the video, sent to the server like a real controller (W3C format, 17
  buttons, 4 axes): D-pad, A/B/X/Y, L/R, L2/R2, Start/Select, two sticks, C buttons. Default layout
  per console (Game Boy, NES, Super Nintendo, N64, PlayStation 1/2, GameCube, Switch/recomps,
  PC/Steam) with only the useful buttons. Multi-touch: several buttons at once, slide across the
  D-pad or from one button to another.
- **Layout editor** (in-game menu, game page, Settings): drag to move, pinch or slider to resize,
  hide / show, overall opacity and size, fixed or floating stick, vibration, reset, *Try* (see what
  goes to the game), share / paste a layout (a `jellygames-layout:…` text to send to a friend). One
  layout per console, or per game.
- **Bluetooth controller**: touch controls hide when it connects and come back when it disconnects;
  “🎮 Touch” brings them back.
- **Profiles** (*Who's playing?*): each person keeps their account, preferred controller (touch
  button labels), Bluetooth controllers, layouts, picture quality and vibration. These settings are
  **synced with the server** in the account's Jellyfin display preferences
  (`/DisplayPreferences/jellygames-phone`, client `jellygames-phone`): nothing to add to the plugin,
  and they follow you to another phone.
- **Mobile data**: before playing off Wi-Fi, the app warns and offers a reduced quality (adjustable;
  720p, 30 fps, 4 Mb/s by default).
- **Add**: Steam games (pick, install, share, sign in by QR code or link); ROMs picked on the phone
  and uploaded to the server in resumable chunks with progress.

```sh
./gradlew :app-phone:assembleRelease
# → app-phone/build/outputs/apk/release/app-phone-<abi>-release.apk (arm64-v8a, armeabi-v7a, x86_64)
adb install app-phone-arm64-v8a-release.apk
./gradlew :app-phone:connectedDebugAndroidTest   # multi-touch tests, on an emulator or a phone
```

## Build

JDK 21 and the Android SDK (platform 37, build-tools 36).

```sh
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew :app-full:assembleTvRelease :app-full:assembleRetroidRelease :app-lite:assembleRelease :app-phone:assembleRelease
# → app-full/build/outputs/apk/{tv,retroid}/release/app-full-<flavor>-<abi>-release.apk, app-lite/…, app-phone/…
```

One APK per processor: `armeabi-v7a`, `arm64-v8a`, `x86` and `x86_64` (emulators); the phone app
has no `x86`.

**Signing**: without a key, release builds are signed with the debug key (fine for testing). For
updates people can install over the previous version, create **your own** key and keep it:

```sh
keytool -genkeypair -keystore jellygames-release.keystore -alias jellygames -keyalg RSA -keysize 4096 -validity 36500
cat > keystore.properties <<EOF
storeFile=jellygames-release.keystore
storePassword=<password>
keyAlias=jellygames
keyPassword=<password>
EOF
```

Both files are ignored by git: never commit them.

**Publishing on GitHub**: `tools/release.sh --dry-run` builds the four apps, checks they are signed
with your key (never the debug key) and lists what would be published; `tools/release.sh` then
creates one release per app (`android-tv-v…`, `android-retroid-v…`, `android-tv-lite-v…`, `android-phone-v…`)
using the notes in `tools/release-notes/`. Run it from an up-to-date `main` with `gh` signed in.

## Test in an emulator

`tools/emulateur.sh full|lite` starts an Android TV emulator (creating it is described at the top of
the script), installs the latest APK and opens the app. The emulator's keyboard works as a
controller; a real controller connected to the computer works too.

## Code

```
core-api      Jellyfin client + Games/* routes, models, token encrypted with the Android Keystore, log
core-stream   native Selkies: signalling (OkHttp WebSocket), libwebrtc, data channel,
              controllers (InputDevice → js,… messages), in-game menu routes (__jg/*), reconnections
core-domain   app state (library, availability, carousel), launching a game, player controller,
              ROM import (upload link + file picker), Android TV home screen
app-full      Compose interface
app-lite      Views interface
app-phone     phone / tablet interface (Compose + Material 3), touch controller (touch/),
              phone profiles and sync (store/)
```

## Known limitations

- Fonts and icons: Inter and Material Symbols Rounded (Apple's SF Pro and SF Symbols are Apple-only).
- Live blur needs Android 12; older devices get translucent glass. The in-game menu blurs a small
  snapshot of the video refreshed every 300 ms (a `SurfaceView` can't be blurred live).
- **Your own game on a second screen**: if it is already open elsewhere (a browser…), the server
  refuses the TV; the app says so and takes over as soon as the other screen closes.
- Tested in emulators against a real server; real TVs and controllers vary — reports welcome.

## Licences

The apps are under the repository's licence (GPL-3.0). Third-party components:
[stream-webrtc-android](https://github.com/GetStream/webrtc-android) (libwebrtc, BSD / Apache-2.0),
OkHttp, kotlinx.coroutines, kotlinx.serialization, Coil, Haze, ZXing (Apache-2.0),
Glide (BSD, part MIT and Apache-2.0), AndroidX and Jetpack Compose (Apache-2.0),
the [Inter](https://rsms.me/inter/) font (SIL OFL 1.1) and
[Material Symbols](https://github.com/google/material-design-icons) (Apache-2.0).
Console logos and photos in the Retroid app are public domain, from Wikimedia Commons (photos by
Evan-Amos); trademarks belong to their owners.
