**JellyGames Retroid 1.0**, pour les consoles portables Android à manette intégrée et écran tactile : **Retroid Pocket 5**, AYN… (Android 9+). Elle s'installe à côté des autres applis JellyGames.

### Télécharger
- **`JellyGames-Retroid-…-arm64-v8a.apk`** : Retroid Pocket 5 et la plupart des consoles portables récentes.
- `armeabi-v7a` : anciens appareils 32 bits ; `x86` / `x86_64` : émulateurs.

Installation : ouvre l'APK sur la console (autorise l'installation d'applis inconnues), ou `adb install <fichier>.apk`. Détails dans le [README Android](https://github.com/seb20137/jellygames-client/tree/main/android#readme).

### Nouveau depuis la 0.2.5
- LED des sticks : elles suivent chaque changement de jeu, et peuvent prendre en direct la couleur dominante de l'image (moitié gauche → stick gauche, moitié droite → stick droit) ; test rouge/vert/bleu et état dans les Réglages
- La fiche d'un jeu garde toujours ses boutons entiers

### Au programme
- Toucher l'image = la souris du jeu (l'écran tactile du GamePad Wii U dans Cemu) ; le clavier Android tape dans le jeu ; petits boutons ⌨ / ☰ pendant 3 s à chaque toucher
- Boutons de volume de la console pendant la partie
- Bibliothèque : rayon *Consoles*, page par console (jeux en grille), 7 jeux par rayon puis « Afficher tout »
- Menu pause avec le chat du jeu à droite : messages, messages vocaux, micro ouvert du salon, gestion du salon
- LED des sticks aux couleurs de la console ou du jeu en direct (Retroid, AYN), ta couleur revient en quittant l'appli
- Assistant « Configurer mes boutons », retenu par personne et par modèle de manette
- Comme l'appli TV : profils « Qui joue ? », choix de la manette avant chaque partie, menu en jeu, parties en direct, ajout de jeux

Il faut un serveur avec le plugin JellyGames 1.0 (0.22.4 au minimum) ([jellyfin-games](https://github.com/seb20137/jellyfin-games)).
