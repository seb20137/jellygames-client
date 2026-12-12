**JellyGames pour Android TV 1.0**, pour les TV et boîtiers Android TV / Google TV. Pour les TV modestes (1 Go de RAM), prends plutôt **JellyGames Lite** ; pour la Retroid Pocket 5, **JellyGames Retroid**.

### Télécharger
- **`JellyGames-TV-…-armeabi-v7a.apk`** : la plupart des TV et boîtiers Android TV / Google TV (Android 9+).
- **`JellyGames-TV-…-arm64-v8a.apk`** : les TV et boîtiers récents en 64 bits.
- Les fichiers `x86` / `x86_64` servent aux émulateurs.

Installation : `adb install <fichier>.apk`, ou ouvre l'APK depuis une clé USB ou l'appli *Downloader* (autorise les applis inconnues). Détails dans le [README Android](https://github.com/seb20137/jellygames-client/tree/main/android#readme).

### Nouveau depuis la 0.2.5
- La fiche d'un jeu garde toujours ses boutons entiers (le résumé se raccourcit quand la place manque)

### Au programme
- Bibliothèque au style Apple TV : carrousel à la une, rayons par console, fond qui suit la sélection, verre flouté
- Stream Selkies en WebRTC natif (H.264 décodé par la TV), jusqu'à 4 manettes
- Profils « Qui joue ? », choix de la manette avant chaque partie, retenu par personne
- Menu en jeu : qualité, manettes, chat, salon, redémarrer, quitter (VM de jeux comprise)
- En direct : rejoindre ou regarder la partie d'un ami
- Ajouter : jeux Steam, ROM depuis un téléphone (QR code) ou une clé USB
- Écran d'accueil Android TV : *Continuer* et chaîne *Derniers jeux*

Il faut un serveur avec le plugin JellyGames 1.0 (0.22.4 au minimum) ([jellyfin-games](https://github.com/seb20137/jellyfin-games)).
