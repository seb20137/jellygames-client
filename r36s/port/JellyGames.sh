#!/bin/bash
# JellyGames — tes jeux Jellyfin en streaming (R36S / ArkOS, dArkOS et autres firmwares PortMaster)
SCRIPTDIR="$(cd "$(dirname "$0")" && pwd)"
exec "$SCRIPTDIR/jellygames/launch.sh" "$@"
