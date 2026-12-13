#!/usr/bin/env bash
# Paquet à copier sur la carte SD de la console.
#
#   tools/package.sh                                   → dist/JellyGames-R36S-<version>.zip
#   tools/package.sh --server https://jellyfin.exemple.fr
#        → dist/JellyGames-R36S-<version>-jellyfin.exemple.fr.zip : l'adresse est déjà réglée,
#          la personne n'a plus qu'à se connecter (à donner à un proche, pas à publier).
#
# Contenu : « ports/ » (à glisser dans EASYROMS) + « Tuto JellyGames.html ».
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
SERVER=""
while [ $# -gt 0 ]; do
  case "$1" in
    --server) SERVER="${2%/}"; shift 2 ;;
    *) echo "option inconnue : $1" >&2; exit 2 ;;
  esac
done
case "$SERVER" in ""|http://*|https://*) ;; *) SERVER="https://$SERVER" ;; esac

BIN=$(tools/arm.sh)
VER=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
NAME="JellyGames-R36S-$VER"
[ -n "$SERVER" ] && NAME="$NAME-$(echo "$SERVER" | sed -E 's#^https?://##; s#[/:]+#_#g')"
OUT=dist/stage/$NAME
rm -rf dist/stage && mkdir -p "$OUT/ports/jellygames"
cp port/JellyGames.sh "$OUT/ports/"
cp port/launch.sh port/jellygames.png port/README.txt assets/OFL.txt "$OUT/ports/jellygames/"
cp "$BIN" "$OUT/ports/jellygames/jellygames"
[ -f port/gamecontrollerdb.txt ] && cp port/gamecontrollerdb.txt "$OUT/ports/jellygames/"
[ -n "$SERVER" ] && printf '%s\n' "$SERVER" > "$OUT/ports/jellygames/server.txt"
chmod +x "$OUT/ports/JellyGames.sh" "$OUT/ports/jellygames/launch.sh" "$OUT/ports/jellygames/jellygames"

# tuto : images intégrées (un seul fichier), parties selon que le serveur est réglé ou non
img() { printf '<img alt="%s" src="data:image/jpeg;base64,%s">' "$2" "$(base64 -w0 "$1")"; }
if [ -n "$SERVER" ]; then DROP=SANS_SERVEUR; else DROP=AVEC_SERVEUR; fi
sed "/<!--$DROP-->/,/<!--FIN-->/d; /<!--\(SANS\|AVEC\)_SERVEUR-->/d; /<!--FIN-->/d" port/tuto.html \
  | IMG_CODE="$(img port/tuto/code.jpg "Le code de connexion rapide")" IMG_HOME="$(img port/tuto/home.jpg "L'accueil de JellyGames")" \
    python3 -c 'import os,sys; t=sys.stdin.read(); t=t.replace("{{IMG_CODE}}",os.environ["IMG_CODE"]).replace("{{IMG_HOME}}",os.environ["IMG_HOME"]); sys.stdout.write(t)' \
  > "$OUT/Tuto JellyGames.html"

ZIP="$PWD/dist/$NAME.zip"
rm -f "$ZIP"
(cd dist/stage && zip -qr -X "$ZIP" "$NAME")
rm -rf dist/stage
echo "$ZIP"
