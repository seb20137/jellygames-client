#!/usr/bin/env bash
# Compile JellyGames pour la R36S (aarch64, ArkOS/dArkOS) dans podman. Sortie : target/arm/…/jellygames-r36s
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
IMG=jellygames-r36s-arm
if ! podman image exists "$IMG"; then
  echo "Préparation de l'image de compilation ARM (une seule fois, ~10 min)…" >&2
  podman build -t "$IMG" -f tools/Containerfile.arm tools >&2
fi
mkdir -p .cache/cargo
podman run --rm --userns=keep-id -v "$PWD":/src:Z -v "$PWD/.cache/cargo":/cargo:Z -w /src "$IMG" \
  cargo build --release --target aarch64-unknown-linux-gnu --target-dir target/arm >&2
echo "$PWD/target/arm/aarch64-unknown-linux-gnu/release/jellygames-r36s"
