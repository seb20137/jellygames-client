#!/usr/bin/env bash
# JellyGames R36S sur le PC Fedora : compile dans podman (rien à installer), puis lance.
#   tools/pc.sh                      compile seulement
#   tools/pc.sh login <serveur> <utilisateur>
#   tools/pc.sh games
#   tools/pc.sh play <id-du-jeu> [--res 1280x720 --fps 60 --bitrate 6000 --window 640x480 --stop]
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
IMG=jellygames-r36s-pc
if ! podman image exists "$IMG"; then
  echo "Préparation de l'image de compilation (une seule fois, ~5 min)…" >&2
  podman build -t "$IMG" -f tools/Containerfile.pc tools >&2
fi
mkdir -p .cache/cargo
podman run --rm --userns=keep-id -v "$PWD":/src:Z -v "$PWD/.cache/cargo":/cargo:Z -w /src "$IMG" \
  cargo build --release --target-dir target/pc >&2
BIN=target/pc/release/jellygames-r36s
[ $# -eq 0 ] && { echo "Compilé : $PWD/$BIN" >&2; exit 0; }
exec "$BIN" "$@"
