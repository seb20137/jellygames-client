#!/usr/bin/env bash
# Lance l'émulateur Android TV d'une des apps JellyGames, installe la dernière version et l'ouvre.
#   emulateur.sh full   → émulateur $JG_AVD_FULL (défaut « JellyGamesTV ») + JellyGames
#   emulateur.sh lite   → émulateur $JG_AVD_LITE (défaut « JellyGamesLite », 1 Go conseillé) + JellyGames Lite
# Créer les émulateurs (une image Android TV ou Google TV, API 34) :
#   avdmanager create avd -n JellyGamesTV   -k "system-images;android-34;google-tv;x86" -d tv_1080p
#   avdmanager create avd -n JellyGamesLite -k "system-images;android-34;google-tv;x86" -d tv_1080p
#   (pour la Lite : hw.ramSize=1024 et hw.cpu.ncore=2 dans ~/.android/avd/JellyGamesLite.avd/config.ini)
# SDK ailleurs que ~/Android/Sdk : ANDROID_HOME=/chemin/du/sdk
set -u
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
ADB="$SDK/platform-tools/adb"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
case "${1:-full}" in
  lite) AVD="${JG_AVD_LITE:-JellyGamesLite}"; PKG=org.jellygames.tv.lite; APP=app-lite; NAME="JellyGames Lite" ;;
  *)    AVD="${JG_AVD_FULL:-JellyGamesTV}";       PKG=org.jellygames.tv;      APP=app-full; NAME="JellyGames" ;;
esac
KIND="${1:-full}"
LOG="$HOME/.cache/jellygames-emulateur-$KIND.log"
ICON="$HOME/.local/share/icons/jellygames-$KIND.png"
exec >>"$LOG" 2>&1
echo "=== $(date) $NAME"
say() { echo "$*"; command -v notify-send >/dev/null && notify-send -a "$NAME" -i "$ICON" "$NAME" "$*" || true; }

serial_of() {   # numéro adb de l'émulateur qui fait tourner cet AVD
  for s in $("$ADB" devices | awk '/^emulator-/{print $1}'); do
    [ "$("$ADB" -s "$s" emu avd name 2>/dev/null | head -1 | tr -d '\r')" = "$AVD" ] && { echo "$s"; return; }
  done
}

"$ADB" start-server
S=$(serial_of)
if [ -z "$S" ]; then
  say "Démarrage de l'émulateur $AVD…"
  # service utilisateur à part : l'émulateur continue après la fin de ce script
  if command -v systemd-run >/dev/null; then
    systemd-run --user --collect --unit="jellygames-emulateur-$AVD-$$" "$SDK/emulator/emulator" -avd "$AVD" -gpu host -no-boot-anim
  else
    setsid "$SDK/emulator/emulator" -avd "$AVD" -gpu host -no-boot-anim >"$HOME/.cache/emulator-$AVD.log" 2>&1 < /dev/null &
  fi
  for _ in $(seq 1 120); do sleep 2; S=$(serial_of); [ -n "$S" ] && break; done
fi
[ -z "$S" ] && { say "L'émulateur $AVD n'a pas démarré (voir $LOG)."; exit 1; }
for _ in $(seq 1 150); do
  [ "$("$ADB" -s "$S" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2
done
# le lanceur Google TV exige un compte Google : on s'en passe, l'app est ouverte directement
"$ADB" -s "$S" shell pm disable-user --user 0 com.google.android.apps.tv.launcherx >/dev/null 2>&1

ABI=$("$ADB" -s "$S" shell getprop ro.product.cpu.abi | tr -d '\r')
# toujours la même signature : la version de publication si elle existe (passer de debug à
# publication oblige à désinstaller, ce qui efface les comptes enregistrés dans l'app)
APK="$ROOT/$APP/build/outputs/apk/release/$APP-$ABI-release.apk"
[ -f "$APK" ] || APK="$ROOT/$APP/build/outputs/apk/tv/release/$APP-tv-$ABI-release.apk"
[ -f "$APK" ] || APK="$ROOT/$APP/build/outputs/apk/debug/$APP-$ABI-debug.apk"
[ -f "$APK" ] || APK=""
if [ -n "$APK" ]; then
  STAMP="$HOME/.cache/jellygames-installed-$AVD-$PKG"
  if [ ! -f "$STAMP" ] || [ "$APK" -nt "$STAMP" ] || ! "$ADB" -s "$S" shell pm path "$PKG" | grep -q package; then
    echo "Installation de $APK"
    if ! "$ADB" -s "$S" install -r "$APK"; then
      # signature différente (debug ↔ publication) : on ne désinstalle pas tout seul (ça efface les comptes)
      say "Installation impossible : la version installée a une autre signature. Désinstalle-la d'abord (adb uninstall $PKG)."; exit 1
    fi
    touch "$STAMP"
  fi
else
  say "Aucun APK trouvé : compile d'abord ($APP)."
fi
"$ADB" -s "$S" shell am start -n "$PKG/$PKG.MainActivity" >/dev/null
echo "OK ($S)"
