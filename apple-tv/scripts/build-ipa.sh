#!/bin/zsh
# Compile JeuxTV pour Apple TV (appareil réel) et produit un .ipa NON signé.
# atvloadly (sur ton serveur) se charge de le signer avec l'Apple ID gratuit et de le
# re-signer automatiquement tous les 7 jours.
set -euo pipefail
cd "$(dirname "$0")/.."

xcodegen generate --quiet

mkdir -p build && rm -rf build/Payload build/JeuxTV.ipa
xcodebuild \
  -project JeuxTV.xcodeproj \
  -scheme JeuxTV \
  -configuration Release \
  -sdk appletvos \
  -destination 'generic/platform=tvOS' \
  -derivedDataPath build/dd \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" \
  build > build/xcodebuild.log 2>&1 || { grep -E "error:" build/xcodebuild.log | head -30; echo "Échec : voir build/xcodebuild.log"; exit 1; }

APP=build/dd/Build/Products/Release-appletvos/JeuxTV.app
[[ -d "$APP" ]] || { echo "Échec de la compilation (relancer sans xcbeautify pour le détail)"; exit 1; }

# Signature ad hoc qui porte les droits (groupe d'apps de l'app et de l'extension Top Shelf) :
# atvloadly re-signe avec le compte Apple et reprend ces droits.
# NO_TOPSHELF=1 : version sans le bandeau (ni extension ni groupe d'apps), si le compte Apple
# refuse de créer le groupe d'apps.
GROUP=$(awk '/JG_APP_GROUP:/ {print $2; exit}' project.yml)
ENT=build/ent && mkdir -p $ENT
sed "s/\$(JG_APP_GROUP)/$GROUP/" JeuxTV/JeuxTV.entitlements > $ENT/app.entitlements
sed "s/\$(JG_APP_GROUP)/$GROUP/" TopShelf/TopShelf.entitlements > $ENT/topshelf.entitlements
codesign -f -s - "$APP/Frameworks/LiveKitWebRTC.framework" >/dev/null
if [[ "${NO_TOPSHELF:-0}" == 1 ]]; then
  rm -rf "$APP/PlugIns"
  codesign -f -s - "$APP" >/dev/null
else
  codesign -f -s - --entitlements $ENT/topshelf.entitlements "$APP/PlugIns/TopShelf.appex" >/dev/null
  codesign -f -s - --entitlements $ENT/app.entitlements "$APP" >/dev/null
fi

mkdir -p build/Payload
cp -R "$APP" build/Payload/
# Garde-fou : aucun chemin du Mac (il contient ton nom d'utilisateur) ne doit partir dans l'IPA
if grep -r -a -l "/Users/$USER" build/Payload >/dev/null 2>&1; then
  echo "✖ L'IPA contient encore des chemins /Users/$USER (réglages Release de project.yml ?) :"
  grep -r -a -l "/Users/$USER" build/Payload | head -5
  exit 1
fi
(cd build && zip -qry JeuxTV.ipa Payload)
rm -rf build/Payload
echo "IPA prête : $(pwd)/build/JeuxTV.ipa ($(du -h build/JeuxTV.ipa | cut -f1))"
