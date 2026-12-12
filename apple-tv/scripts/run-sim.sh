#!/bin/zsh
# Compile JeuxTV pour le simulateur Apple TV, l'installe et la lance.
set -euo pipefail
cd "$(dirname "$0")/.."
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer

xcodegen generate --quiet
mkdir -p build

# Simulateur Apple TV 4K (créé au besoin)
DEV=$(xcrun simctl list devices available | grep -m1 "Apple TV 4K" | sed -E 's/.*\(([0-9A-F-]{36})\).*/\1/' || true)
if [[ -z "$DEV" ]]; then
  RT=$(xcrun simctl list runtimes | grep -m1 tvOS | sed -E 's/.* - (com\.apple[^ ]+).*/\1/')
  TYPE=$(xcrun simctl list devicetypes | grep -m1 "Apple TV 4K" | sed -E 's/.*\((com\.apple[^)]+)\).*/\1/')
  DEV=$(xcrun simctl create "Apple TV 4K" "$TYPE" "$RT")
fi
xcrun simctl boot "$DEV" 2>/dev/null || true
open -a "/Applications/Xcode.app/Contents/Applications/DeviceHub.app" || true

xcodebuild -project JeuxTV.xcodeproj -scheme JeuxTV -configuration Debug \
  -sdk appletvsimulator -destination "id=$DEV" -derivedDataPath build/sim \
  CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM= build > build/sim.log 2>&1 \
  || { grep -E "error:" build/sim.log | head -30; echo "Échec : voir build/sim.log"; exit 1; }

APP=build/sim/Build/Products/Debug-appletvsimulator/JeuxTV.app
xcrun simctl install "$DEV" "$APP"
xcrun simctl terminate "$DEV" org.jellygames.tv 2>/dev/null || true
xcrun simctl launch "$DEV" org.jellygames.tv "$@"
echo "Lancée sur le simulateur $DEV"
