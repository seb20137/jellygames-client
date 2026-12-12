Première version publiée de **JellyGames Lite**, pour les TV Android modestes (1 Go de RAM, Android 7+).

### Télécharger
- **`JellyGames-Lite-…-armeabi-v7a.apk`** : la plupart des TV et boîtiers d'entrée de gamme.
- **`JellyGames-Lite-…-arm64-v8a.apk`** : les appareils 64 bits.
- Les fichiers `x86` / `x86_64` servent aux émulateurs.

Elle s'installe à côté de JellyGames (la version complète). Installation : `adb install <fichier>.apk`, ou ouvre l'APK depuis une clé USB ou l'appli *Downloader*. Détails dans le [README Android](https://github.com/seb20137/jellygames-client/tree/main/android#readme).

### Au programme
- Interface légère (Views classiques, aucun flou), environ 80 Mo en jeu
- Même stream WebRTC natif que la version complète, jusqu'à 4 manettes
- Profils « Qui joue ? », choix de la manette avant chaque partie
- Menu en jeu : qualité, manettes, redémarrer, quitter
- En direct : rejoindre ou regarder la partie d'un ami
- ROM envoyées depuis un téléphone par QR code

Il faut un serveur avec le plugin JellyGames 0.22.4 ou plus récent ([jellyfin-games](https://github.com/seb20137/jellyfin-games)).
