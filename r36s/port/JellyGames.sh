#!/bin/bash
# JellyGames — tes jeux Jellyfin en streaming (R36S / ArkOS, dArkOS et autres firmwares PortMaster)

XDG_DATA_HOME=${XDG_DATA_HOME:-$HOME/.local/share}
if [ -d "/opt/system/Tools/PortMaster/" ]; then
  controlfolder="/opt/system/Tools/PortMaster"
elif [ -d "/opt/tools/PortMaster/" ]; then
  controlfolder="/opt/tools/PortMaster"
elif [ -d "$XDG_DATA_HOME/PortMaster/" ]; then
  controlfolder="$XDG_DATA_HOME/PortMaster"
else
  controlfolder="/roms/ports/PortMaster"
fi

# PortMaster donne la correspondance des boutons de la console (sdl_controllerconfig) ;
# sans lui, l'appli démarre quand même avec la correspondance intégrée à SDL.
if [ -f "$controlfolder/control.txt" ]; then
  source "$controlfolder/control.txt"
  [ -f "${controlfolder}/mod_${CFW_NAME}.txt" ] && source "${controlfolder}/mod_${CFW_NAME}.txt"
  get_controls
fi

SCRIPTDIR="$(cd "$(dirname "$0")" && pwd)"
GAMEDIR="$SCRIPTDIR/jellygames"
[ -d "$GAMEDIR" ] || GAMEDIR="/${directory:-roms}/ports/jellygames"
cd "$GAMEDIR" || exit 1

> "$GAMEDIR/log.txt" && exec > >(tee "$GAMEDIR/log.txt") 2>&1

[ -n "$sdl_controllerconfig" ] && export SDL_GAMECONTROLLERCONFIG="$sdl_controllerconfig"
[ -f "$GAMEDIR/gamecontrollerdb.txt" ] && export JG_PAD_DB="$GAMEDIR/gamecontrollerdb.txt"
export JG_CONFIG_DIR="$GAMEDIR/conf"
export HOME="${HOME:-$GAMEDIR}"

${ESUDO:-} chmod +x "$GAMEDIR/jellygames"
type pm_platform_helper >/dev/null 2>&1 && pm_platform_helper "$GAMEDIR/jellygames"

"$GAMEDIR/jellygames" --fullscreen

type pm_finish >/dev/null 2>&1 && pm_finish
printf "\033c" > /dev/tty1 2>/dev/null || true
