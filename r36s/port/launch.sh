#!/bin/bash
# JellyGames — lanceur commun : Ports, et la catégorie « JellyGames » d'EmulationStation
# (un script par jeu y appelle « launch.sh --play <jeu> »).

GAMEDIR="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"

XDG_DATA_HOME=${XDG_DATA_HOME:-$HOME/.local/share}
for d in /opt/system/Tools/PortMaster /opt/tools/PortMaster "$XDG_DATA_HOME/PortMaster" /roms/ports/PortMaster; do
  [ -d "$d" ] && { controlfolder="$d"; break; }
done
# correspondance des boutons de la console donnée par PortMaster (sinon celle de SDL)
if [ -n "$controlfolder" ] && [ -f "$controlfolder/control.txt" ]; then
  source "$controlfolder/control.txt"
  [ -f "${controlfolder}/mod_${CFW_NAME}.txt" ] && source "${controlfolder}/mod_${CFW_NAME}.txt"
  get_controls
fi

cd "$GAMEDIR" || exit 1
mkdir -p conf
> "$GAMEDIR/log.txt" && exec > >(tee "$GAMEDIR/log.txt") 2>&1

# root sans mot de passe (ArkOS, dArkOS) ; jamais de question bloquante
as_root() { "$@" 2>/dev/null || { [ "$(id -u)" != 0 ] && sudo -n "$@"; }; }

[ -n "$sdl_controllerconfig" ] && export SDL_GAMECONTROLLERCONFIG="$sdl_controllerconfig"
[ -f "$GAMEDIR/gamecontrollerdb.txt" ] && export JG_PAD_DB="$GAMEDIR/gamecontrollerdb.txt"
[ -f "$GAMEDIR/server.txt" ] && export JG_DEFAULT_SERVER="$(head -n1 "$GAMEDIR/server.txt" | tr -d '\r')"
export JG_CONFIG_DIR="$GAMEDIR/conf"
export JG_LAUNCHER="$GAMEDIR/launch.sh"
# catégorie à côté de « ports » : /roms/ports/jellygames → /roms/jellygames
export JG_ES_DIR="$(dirname "$(dirname "$GAMEDIR")")/jellygames"
export HOME="${HOME:-$GAMEDIR}"
# moins de zones mémoire par fil : l'appli reste légère sur 1 Go de RAM
export MALLOC_ARENA_MAX=2

chmod +x "$GAMEDIR/jellygames" 2>/dev/null || as_root chmod +x "$GAMEDIR/jellygames"

# première fois : la catégorie JellyGames dans EmulationStation
mkdir -p "$JG_ES_DIR/images"
[ -f "$JG_ES_DIR/images/jellygames.png" ] || cp "$GAMEDIR/jellygames.png" "$JG_ES_DIR/images/" 2>/dev/null
for f in "$HOME/.emulationstation/es_systems.cfg" /etc/emulationstation/es_systems.cfg; do
  [ -f "$f" ] && { ESCFG="$f"; break; }
done
if [ -n "$ESCFG" ] && ! grep -q "<name>jellygames</name>" "$ESCFG"; then
  if "$GAMEDIR/jellygames" --es-install "$ESCFG" /tmp/jellygames_es_systems.cfg "$JG_ES_DIR"; then
    [ -f "$ESCFG.avant-jellygames" ] || as_root cp "$ESCFG" "$ESCFG.avant-jellygames"
    if as_root cp /tmp/jellygames_es_systems.cfg "$ESCFG"; then
      touch conf/es_reload; echo "catégorie JellyGames ajoutée à $ESCFG"
    else
      echo "impossible de modifier $ESCFG (droits)"
    fi
  fi
fi

type pm_platform_helper >/dev/null 2>&1 && pm_platform_helper "$GAMEDIR/jellygames"

"$GAMEDIR/jellygames" --fullscreen "$@"

type pm_finish >/dev/null 2>&1 && pm_finish
{ printf "\033c" > /dev/tty1; } 2>/dev/null

# la catégorie a changé (premier lancement, jeux ajoutés) : EmulationStation la relit
if [ -f conf/es_reload ]; then
  rm -f conf/es_reload
  as_root systemctl --no-block --no-ask-password restart emulationstation 2>/dev/null || echo "redémarre la console pour voir la catégorie JellyGames"
fi
exit 0
