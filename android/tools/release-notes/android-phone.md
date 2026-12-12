Première version de **JellyGames pour téléphone**, pour téléphones et tablettes Android (Android 9+). Elle s'installe à côté des applis TV.

### Télécharger
- **`JellyGames-Telephone-…-arm64-v8a.apk`** : presque tous les téléphones récents.
- **`JellyGames-Telephone-…-armeabi-v7a.apk`** : les anciens téléphones 32 bits.
- `x86_64` : émulateurs.

Ouvre l'APK sur le téléphone (autorise l'installation d'applis inconnues), ou `adb install <fichier>.apk`. Détails dans le [README Android](https://github.com/seb20137/jellygames-client/tree/main/android#appli-téléphone).

### Au programme
- Même style que l'appli TV : Liquid Glass, police Inter, barre d'onglets en verre flottante
- Bibliothèque comme l'appli Retroid : carrousel à la une, rayon *Consoles*, logos des consoles en titre, 7 jeux par rayon puis « Afficher tout », page par console (photo floutée, jeux en grille), tirer pour actualiser
- Chat à droite du menu pause : messages rapides, vocaux, micro ouvert du salon
- « Configurer mes boutons » pour les manettes Bluetooth
- Lecteur plein écran en paysage, stream WebRTC natif, menu en jeu (Pause, Manettes, Qualité, Chat, Salon, Redémarrer, Quitter)
- **Contrôles tactiles** par-dessus le jeu, disposition par console (Game Boy, NES, Super Nintendo, N64, PlayStation, GameCube, Switch, PC/Steam), multi-touch
- **Éditeur de disposition** : déplacer, redimensionner, masquer, opacité, stick flottant, vibration, *Essayer*, partager une disposition ; par console ou par jeu
- Manette Bluetooth : les contrôles tactiles s'effacent quand elle se branche et reviennent quand elle part
- Profils : chaque personne garde sa manette, ses dispositions et sa qualité, synchronisées avec son compte Jellyfin
- Hors Wi-Fi : avertissement et qualité réduite proposée
- Ajouter : jeux Steam, ROM choisies directement sur le téléphone

Il faut un serveur avec le plugin JellyGames 0.22.4 ou plus récent ([jellyfin-games](https://github.com/seb20137/jellyfin-games)).
