# JellyGames for R36S

*[Version française](README.fr.md)*

A native JellyGames client for the **R36S** handheld and its clones running **ArkOS** or
**dArkOS** (RK3326, 640×480 screen), installed as a PortMaster-style port. It also runs on a
Linux PC, which is how it is developed and tested.

![Home](../docs/screenshots/r36s-home.png)

- **Rust + SDL2**, fullscreen on KMS/DRM, one binary: WebRTC
  ([libdatachannel](https://github.com/paullouisageneau/libdatachannel)), H.264 decoding
  (minimal static FFmpeg, NEON), Opus, OpenSSL and the font are built in; it only needs the
  console's SDL2 and a C library (glibc 2.28 or newer).
- Same protocol as the other apps: Jellyfin API + plugin routes, Selkies stream (video + data
  channel, audio), controller → `js,…` messages.
- The stream is requested at the **screen's size**: `Play?res=640x360` (plugin 1.0.1+, for this
  launch only — the player's saved quality is untouched). 640×360 fills the width of the 4:3
  screen and costs about 1 ms per frame to decode on a PC.

## Screens

- **Server**: address typed on the on-screen keyboard.
- **Sign in**: Quick Connect (a code to approve in Jellyfin) or user name + password.
- **Home**: a cover carousel per console (L/R), blurred background of the selected game, the
  running game first with an *EN COURS* badge, **X** resumes it.
- **Game page**: logo, details, description; *Play*, or *Resume* / *Stop the game*.
- **Launch**: the server's progress; **B** cancels (stops the session).
- **Game**: **Select + Start held 1 s** opens the menu — resume, reconnect the stream, stats,
  stop the game, back home with the game still running.
- **Settings**: stream quality (640×360, 854×480, 720p), bitrate, frame rate, which controller
  the game sees (Nintendo by default, as labelled on the R36S), confirm button on the right (A,
  Nintendo layout) or at the bottom, stats, clear cached images, sign out, quit.

**EmulationStation category**: on first launch JellyGames adds its own system to
`es_systems.cfg` (modelled on Ports, backup `es_systems.cfg.avant-jellygames`) with one entry per
game, its poster, description and year (`gamelist.xml`). A game started from there launches
directly, and leaving it returns to EmulationStation.

**Light and quick**: the last library shows at once (the server refreshes it behind); posters are
downloaded once, shrunk and kept in `conf/cache/`, the blurred background comes from the poster;
fonts are cut down to Latin. Measured on a PC (software rendering): ~22 MB of the app's own memory
idle, ~40 MB after browsing 41 games.

## Install on the console

1. Get `JellyGames-R36S-<version>.zip` (releases, or `tools/package.sh`) and unzip it.
2. Drag its `ports` folder into the SD card's ROMs partition (ArkOS: `EASYROMS`).
3. Start *Ports* → **JellyGames**. Wi-Fi is needed (a USB dongle if the console has none).

The package is a folder « JellyGames pour R36S » (and its zip): `1 - Lis-moi d'abord (tuto).pdf`, an illustrated step-by-step guide (French) for
non-technical people. For a friend, `tools/package.sh --server https://your-server` makes a zip
with the server address already set (`ports/jellygames/server.txt`): they only approve a Quick
Connect code. That zip contains your address: hand it over, don't publish it.

The launcher uses PortMaster's controller mapping when PortMaster is installed (it is on ArkOS),
otherwise SDL's own. Logs: `ports/jellygames/log.txt`. Settings and sign-in:
`ports/jellygames/conf/config.json`.

## Build

Everything builds in podman; nothing to install on the PC.

```sh
tools/pc.sh                    # PC build (Fedora 44 image), then runs the app if given arguments
tools/pc.sh --window 960x720   # the app in a bigger window
tools/arm.sh                   # aarch64 build for ArkOS (Debian buster image: glibc 2.28)
tools/package.sh               # dist/JellyGames-R36S-<version>.zip
```

PC keys: arrows, Enter = A, Backspace/Esc = B, F1 = Start, F2 = Select, F3/F4 = X/Y,
Page Up/Down = L/R; in a game, the keyboard is a controller (arrows, Enter, Backspace, ZQSD/WASD
stick…) and Esc opens the menu. Command line (development): `login <server> <user>`,
`quickconnect <server>`, `games`, `--play <game-id>`.

**Automated UI tests**: `JG_SCRIPT=file` plays one command per line (`wait 1.5`, `Right`,
`Accept`, `Back`, `Start`, `menu`, `type text`, `shot file.png`, `quit`); with
`SDL_VIDEODRIVER=offscreen SDL_AUDIODRIVER=dummy` no window opens. `JG_CONFIG_DIR` points to
another settings folder.

Diagnostics: `JG_RTC_LOG=info|debug` (libdatachannel), `JG_DECODE_THREADS=n`,
`JG_PAD_DB=gamecontrollerdb.txt`.

## Licence

GPL-3.0. Built in: libdatachannel (MPL-2.0), FFmpeg (LGPL-2.1+, decoder only), OpenSSL
(Apache-2.0), Opus (BSD), Noto Sans (SIL OFL 1.1, `assets/OFL.txt`).
