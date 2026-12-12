#!/usr/bin/env bash
# Publie les applis Android sur GitHub, une version par appli :
#   android-tv-v<x>       JellyGames pour Android TV             (app-full, variante tv)
#   android-retroid-v<x>  JellyGames Retroid (Retroid Pocket 5)  (app-full, variante retroid)
#   android-tv-lite-v<x>  JellyGames Lite                        (app-lite)
#   android-phone-v<x>    JellyGames pour téléphone              (app-phone)
# Les numéros viennent de versionName dans le build.gradle.kts de chaque appli.
#
# Il faut : ta clé de publication (android/keystore.properties + la keystore), le SDK Android
# (ANDROID_HOME, sinon ~/Library/Android/sdk ou ~/Android/Sdk), et gh connecté au dépôt.
#
#   tools/release.sh --dry-run   compile, vérifie les signatures et liste ce qui serait publié
#   tools/release.sh             idem, puis crée les versions GitHub (tag sur main)
#
# Une version dont le tag existe déjà est sautée : changer versionName pour en publier une nouvelle.
set -euo pipefail

DRY=0
[ "${1:-}" = "--dry-run" ] && DRY=1
ROOT="$(cd "$(dirname "$0")/.." && pwd)"          # android/
NOTES="$ROOT/tools/release-notes"
OUT="$ROOT/build/release-assets"
cd "$ROOT"

die() { echo "✖ $*" >&2; exit 1; }
say() { echo "▸ $*"; }

# ---------------------------------------------------------------- vérifications de départ
[ -f keystore.properties ] || die "keystore.properties absent dans android/ : sans ta clé, les APK seraient signés avec la clé de debug."
command -v gh >/dev/null || die "gh (GitHub CLI) introuvable."
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[ -z "$SDK" ] && for d in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do [ -d "$d" ] && SDK="$d" && break; done
[ -n "$SDK" ] && [ -d "$SDK" ] || die "SDK Android introuvable : définis ANDROID_HOME."
APKSIGNER="$(ls -d "$SDK"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)"
[ -n "$APKSIGNER" ] || die "apksigner introuvable dans $SDK/build-tools."

BRANCH="$(git rev-parse --abbrev-ref HEAD)"
[ "$BRANCH" = "main" ] || die "Publie depuis main (branche actuelle : $BRANCH)."
git fetch -q origin main
[ -z "$(git status --porcelain)" ] || die "Des modifications ne sont pas commitées."
[ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || die "main n'est pas à jour avec origin/main (git pull, ou git push)."

version_of() { grep -m1 'versionName' "$1/build.gradle.kts" | sed -E 's/.*"([^"]+)".*/\1/'; }
V_TV="$(version_of app-full)"
V_LITE="$(version_of app-lite)"
V_PHONE="$(version_of app-phone)"
say "Versions : TV/Retroid $V_TV · Lite $V_LITE · téléphone $V_PHONE"

# ---------------------------------------------------------------- compilation
say "Compilation des APK signés…"
./gradlew --console=plain -q :app-full:assembleTvRelease :app-full:assembleRetroidRelease :app-lite:assembleRelease :app-phone:assembleRelease

rm -rf "$OUT"; mkdir -p "$OUT"
# copie <dossier des APK> <nom public> : app-<…>-<abi>-release.apk → <nom>-<version>-<abi>.apk
collect() {
  local dir="$1" name="$2" version="$3" n=0
  for apk in "$dir"/*-release.apk; do
    [ -e "$apk" ] || continue
    local abi; abi="$(basename "$apk" | sed -E 's/.*-(armeabi-v7a|arm64-v8a|x86_64|x86|universal)-release\.apk/\1/')"
    cp "$apk" "$OUT/$name-$version-$abi.apk"; n=$((n + 1))
  done
  [ "$n" -gt 0 ] || die "Aucun APK dans $dir"
}
collect app-full/build/outputs/apk/tv/release      JellyGames-TV        "$V_TV"
collect app-full/build/outputs/apk/retroid/release JellyGames-Retroid   "$V_TV"
collect app-lite/build/outputs/apk/release         JellyGames-Lite      "$V_LITE"
collect app-phone/build/outputs/apk/release        JellyGames-Telephone "$V_PHONE"

# ---------------------------------------------------------------- signatures
say "Vérification des signatures…"
CERT=""
for apk in "$OUT"/*.apk; do
  info="$("$APKSIGNER" verify --print-certs "$apk")" || die "Signature invalide : $(basename "$apk")"
  echo "$info" | grep -q "CN=Android Debug" && die "$(basename "$apk") est signé avec la clé de debug."
  sha="$(echo "$info" | grep -m1 'certificate SHA-256 digest' | awk '{print $NF}')"
  [ -z "$CERT" ] && CERT="$sha"
  [ "$sha" = "$CERT" ] || die "$(basename "$apk") n'est pas signé avec la même clé que les autres."
done
say "Toutes signées avec la même clé (SHA-256 ${CERT:0:16}…)."
ls -1 "$OUT"

# ---------------------------------------------------------------- versions GitHub
release() {   # tag titre fichier-de-notes motif-des-APK
  local tag="$1" title="$2" notes="$3" pattern="$4"
  if gh release view "$tag" >/dev/null 2>&1; then say "$tag existe déjà : sautée."; return; fi
  # every pattern looked up in $OUT (« A-*.apk B-*.apk » : both, not just the first)
  local files=() pat f
  for pat in $pattern; do
    for f in "$OUT"/$pat; do [ -e "$f" ] && files+=( "$f" ); done
  done
  [ "${#files[@]}" -gt 0 ] || die "$tag : aucun APK ne correspond à « $pattern »."
  if [ "$DRY" = 1 ]; then say "[essai] $tag « $title » : ${#files[@]} APK"; return; fi
  gh release create "$tag" --target main --title "$title" --notes-file "$notes" "${files[@]}"
  say "Publiée : $tag"
}
release "android-tv-v$V_TV"         "JellyGames pour Android TV $V_TV"     "$NOTES/android-tv.md"      "JellyGames-TV-*.apk"
release "android-retroid-v$V_TV"    "JellyGames Retroid $V_TV"             "$NOTES/android-retroid.md" "JellyGames-Retroid-*.apk"
release "android-tv-lite-v$V_LITE"  "JellyGames Lite $V_LITE"              "$NOTES/android-tv-lite.md" "JellyGames-Lite-*.apk"
release "android-phone-v$V_PHONE"   "JellyGames pour téléphone $V_PHONE"   "$NOTES/android-phone.md"   "JellyGames-Telephone-*.apk"
[ "$DRY" = 1 ] && say "Essai terminé : rien n'a été publié." || say "Terminé."
