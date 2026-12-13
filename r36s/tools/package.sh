#!/usr/bin/env bash
# Paquet à copier sur la carte SD : dist/JellyGames-R36S-<version>.zip (ports/JellyGames.sh + ports/jellygames/)
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
BIN=$(tools/arm.sh)
VER=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
OUT=dist/stage
rm -rf "$OUT" && mkdir -p "$OUT/ports/jellygames"
cp port/JellyGames.sh "$OUT/ports/"
cp "$BIN" "$OUT/ports/jellygames/jellygames"
cp port/README.txt assets/OFL.txt "$OUT/ports/jellygames/"
[ -f port/gamecontrollerdb.txt ] && cp port/gamecontrollerdb.txt "$OUT/ports/jellygames/"
chmod +x "$OUT/ports/JellyGames.sh" "$OUT/ports/jellygames/jellygames"
ZIP="$PWD/dist/JellyGames-R36S-$VER.zip"
rm -f "$ZIP"
(cd "$OUT" && zip -qr -X "$ZIP" ports)
rm -rf "$OUT"
echo "$ZIP"
