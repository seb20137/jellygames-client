#!/usr/bin/env bash
# Lanceur du menu (test PC) : ouvre l'appli tout de suite, sans recompiler.
# Journal : ~/.cache/jellygames-r36s-pc.log
cd "$(dirname "$(readlink -f "$0")")/.."
BIN=target/pc/release/jellygames-r36s
LOG="$HOME/.cache/jellygames-r36s-pc.log"
mkdir -p "$HOME/.cache"
if [ ! -x "$BIN" ]; then
  notify-send -i input-gaming "JellyGames R36S" "Première compilation (quelques minutes)… la fenêtre s'ouvrira ensuite." 2>/dev/null
  tools/pc.sh >"$LOG" 2>&1 || { notify-send -i dialog-error "JellyGames R36S" "La compilation a échoué : voir $LOG" 2>/dev/null; exit 1; }
fi
"$BIN" --window 960x720 >"$LOG" 2>&1
code=$?
[ $code -ne 0 ] && notify-send -i dialog-error "JellyGames R36S" "L'appli s'est arrêtée (code $code) : voir $LOG" 2>/dev/null
exit $code
