#!/usr/bin/env bash
# Paquet à copier sur la carte SD de la console.
#
#   tools/package.sh                                   → dist/JellyGames-R36S-<version>.zip
#   tools/package.sh --server https://jellyfin.exemple.fr
#        → dist/JellyGames-R36S-<version>-jellyfin.exemple.fr.zip : l'adresse est déjà réglée,
#          la personne n'a plus qu'à se connecter (à donner à un proche, pas à publier).
#
# Résultat : un dossier « JellyGames pour R36S » (à copier tel quel sur une clé, ou à envoyer en zip) :
#   1 - Lis-moi d'abord (tuto).pdf     le tuto illustré (HTML si Chrome n'est pas là pour le PDF)
#   2 - À copier sur la carte/ports/   à glisser dans EASYROMS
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
FOLDER="JellyGames pour R36S"
STAGE="dist/$NAME"
OUT="$STAGE/$FOLDER"
CARD="$OUT/2 - À copier sur la carte"
rm -rf "$STAGE" && mkdir -p "$CARD/ports/jellygames"
cp port/JellyGames.sh "$CARD/ports/"
cp port/launch.sh port/jellygames.png port/README.txt assets/OFL.txt "$CARD/ports/jellygames/"
cp "$BIN" "$CARD/ports/jellygames/jellygames"
[ -f port/gamecontrollerdb.txt ] && cp port/gamecontrollerdb.txt "$CARD/ports/jellygames/"
[ -n "$SERVER" ] && printf '%s\n' "$SERVER" > "$CARD/ports/jellygames/server.txt"
chmod +x "$CARD/ports/JellyGames.sh" "$CARD/ports/jellygames/launch.sh" "$CARD/ports/jellygames/jellygames"

# tuto : images intégrées (un seul fichier), parties selon que le serveur est réglé ou non
img() { printf '<img alt="%s" src="data:image/jpeg;base64,%s">' "$2" "$(base64 -w0 "$1")"; }
if [ -n "$SERVER" ]; then DROP=SANS_SERVEUR; else DROP=AVEC_SERVEUR; fi
HTML="$STAGE/tuto.html"
sed "/<!--$DROP-->/,/<!--FIN-->/d; /<!--\(SANS\|AVEC\)_SERVEUR-->/d; /<!--FIN-->/d" port/tuto.html \
  | IMG_CODE="$(img port/tuto/code.jpg "Le code de connexion rapide")" IMG_HOME="$(img port/tuto/home.jpg "L'accueil de JellyGames")" \
    python3 -c 'import os,sys; t=sys.stdin.read(); t=t.replace("{{IMG_CODE}}",os.environ["IMG_CODE"]).replace("{{IMG_HOME}}",os.environ["IMG_HOME"]); sys.stdout.write(t)' \
  > "$HTML"
TUTO="$OUT/1 - Lis-moi d'abord (tuto)"
pdf() {  # Chrome sans fenêtre (installé ou en Flatpak) imprime le tuto en PDF
  local src="file://$PWD/$HTML" dst="$PWD/$STAGE/tuto.pdf" args=(--headless --disable-gpu --no-pdf-header-footer --print-to-pdf="$PWD/$STAGE/tuto.pdf")
  for c in google-chrome chromium chromium-browser; do command -v $c >/dev/null && { $c "${args[@]}" "$src" >/dev/null 2>&1; [ -s "$dst" ] && return 0; }; done
  for a in com.google.Chrome io.github.ungoogled_software.ungoogled_chromium org.chromium.Chromium; do
    flatpak info $a >/dev/null 2>&1 && { flatpak run --filesystem="$PWD/$STAGE" $a "${args[@]}" "$src" >/dev/null 2>&1; [ -s "$dst" ] && return 0; }
  done
  return 1
}
if pdf; then mv "$STAGE/tuto.pdf" "$TUTO.pdf"; else cp "$HTML" "$TUTO.html"; echo "(pas de Chrome : tuto en HTML)" >&2; fi
rm -f "$HTML"

ZIP="$PWD/dist/$NAME.zip"
rm -f "$ZIP"
(cd "$STAGE" && zip -qr -X "$ZIP" "$FOLDER")
echo "$PWD/$OUT"
echo "$ZIP"
