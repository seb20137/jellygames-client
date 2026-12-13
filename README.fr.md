# JellyGames Client — jouer aux jeux de ton Jellyfin sur la TV, les consoles portables et les téléphones

*[English version](README.md)*

Les applis natives de **[JellyGames](https://github.com/seb20137/jellyfin-games)**, le plugin
Jellyfin qui diffuse depuis ton serveur des recomps, des jeux émulés et des jeux Steam. Les jeux
tournent sur le serveur ; les applis affichent la bibliothèque, lancent une partie et reçoivent le
flux en **WebRTC natif** (vidéo H.264 décodée par la puce de l'appareil, son Opus, manettes par
canal de données). Pas de WebView.

> Il faut un serveur Jellyfin avec le plugin JellyGames et son agent : voir
> [jellyfin-games](https://github.com/seb20137/jellyfin-games). Les applis ne contiennent aucune
> adresse de serveur : chacun saisit la sienne. Aucun jeu n'est fourni.

| Appli | Pour | Système | Télécharger |
|---|---|---|---|
| [**JellyGames pour Apple TV**](#apple-tv) | Apple TV 4K | tvOS 26+ | [`.ipa`](https://github.com/seb20137/jellygames-client/releases?q=apple-tv) |
| [**JellyGames pour Android TV**](#android-tv) | Android TV, Google TV, box | Android 9+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-tv-v) |
| [**JellyGames Lite**](#lite) | Petites TV et box (1 Go de RAM) | Android 7+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-tv-lite) |
| [**JellyGames Retroid**](#retroid) | Consoles portables Android : Retroid Pocket 5, AYN… | Android 9+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-retroid) |
| [**JellyGames pour téléphone**](#téléphone) | Téléphones et tablettes | Android 9+ | [`.apk`](https://github.com/seb20137/jellygames-client/releases?q=android-phone) |
| [**JellyGames pour R36S**](#r36s) | R36S et ses clones (consoles RK3326) | ArkOS, dArkOS | [`.zip`](https://github.com/seb20137/jellygames-client/releases?q=r36s) |

Toutes s'installent côte à côte. Dans un navigateur, JellyGames n'a pas besoin d'appli : il fait
partie de la page web de Jellyfin.

## Ce que font toutes les applis

- **Connexion** par Connexion rapide (un code validé sur le téléphone) ou mot de passe ;
  **profils** — *Qui joue ?* — chacun garde son compte, ses manettes et sa qualité d'image.
- **Bibliothèque** : carrousel à la une, rayons *Reprendre*, *En direct* et un par console, badges
  (en cours, bientôt, indisponible, installation), disponibilité rafraîchie toutes les 10 s.
- **Jouer** : écran de chargement avec la progression du serveur, jusqu'à 4 manettes, menu en jeu
  (qualité d'image, manettes, chat et salon, redémarrer, retour à la bibliothèque sans arrêter la
  partie, quitter).
- **Manettes** : avant une partie, on dit laquelle on tient (Xbox, PlayStation ou Nintendo) ; le
  serveur donne au jeu les lettres de cette manette, le bouton marqué A fait A partout. Le choix est
  retenu par personne et par modèle de manette.
- **En direct** : rejoindre la partie d'un ami comme joueur 2 à 4, ou la regarder.
- **Ajouter des jeux** : jeux Steam (choisir, installer, partager, connexion à Steam par QR code) et
  ROM envoyées depuis un téléphone par un lien d'envoi temporaire, propre au compte, affiché en
  QR code.

## Apple TV

Une appli tvOS en SwiftUI au style Apple TV : onglets en Liquid Glass, carrousel à la une, fond
qui suit la sélection.

- Vidéo décodée par la puce de l'Apple TV, jusqu'à 4 manettes (Xbox, PlayStation, Switch Pro,
  8BitDo…) et un clavier ; *Menu* de la télécommande Siri ouvre le menu en jeu.
- **Bandeau de l'écran d'accueil** (Top Shelf) : tes derniers jeux (jaquettes, grands fonds, ou
  les deux).
- ROM depuis le téléphone : l'Apple TV affiche un QR code, le téléphone envoie les fichiers,
  l'Apple TV les transmet au serveur.

**Installer** : les `.ipa` ne sont pas signés. Installe-les avec
[atvloadly](https://github.com/bitxeno/atvloadly) (qui renouvelle l'appli tout seul avec un compte
Apple gratuit), Sideloadly ou Xcode. `JellyGames-sans-bandeau.ipa` n'a pas le bandeau, pour les
comptes Apple qui refusent le groupe d'apps qu'il demande.
**Compiler** (un Mac avec Xcode 26 et XcodeGen) : voir [`apple-tv/`](apple-tv/README.md).

## Android TV

L'appli complète pour la TV, en Jetpack Compose avec le même style Apple TV (verre dépoli sur
Android 12+).

- Manettes, clavier Bluetooth, ou télécommande pour les menus ; **Home**, **Select + Start
  maintenus 1 s** ou **Retour** ouvrent le menu en jeu, et **B ne ferme jamais le lecteur**.
- ROM depuis un téléphone par QR code, depuis une clé USB ou le stockage de la TV.
- **Écran d'accueil Android TV** : *Continuer* pour la partie en cours et une chaîne *Jeux récents*.

## Lite

Pour les TV et box modestes : les mêmes fonctions en vues Android classiques, sans flou, images
légères — environ 80 Mo de mémoire en jeu.

![JellyGames Lite](docs/screenshots/lite-home.jpg)

## Retroid

**JellyGames Retroid** est faite pour les consoles portables Android avec manette intégrée et
écran tactile, comme la **Retroid Pocket 5** :

- le **tactile** est la souris du jeu (l'écran du GamePad Wii U dans Cemu) et le clavier Android
  écrit dans le jeu ; les **boutons de volume** de la console règlent le son du jeu ;
- un rayon **Consoles** et une page par console, des rayons de 7 jeux puis *Afficher tout* ;
- le **menu pause** a le chat du jeu à droite : texte, messages rapides, messages vocaux (rester
  appuyé), micro ouvert pour le salon (retenu par personne), et *Gérer le salon* pour laisser entrer
  quelqu'un refusé par erreur ;
- les **LED des sticks** prennent les couleurs de la console, ou suivent en direct la couleur
  dominante de l'image du jeu (moitié gauche → stick gauche, moitié droite → stick droit), avec un
  test rouge/vert/bleu ; tes couleurs reviennent quand tu quittes l'appli (firmwares avec le service
  LED du constructeur, comme chez Retroid et AYN) ;
- **Configurer mes boutons** : un assistant qui apprend chaque bouton par sa position, par personne
  et par modèle de manette ; une manette connue n'est plus redemandée à chaque partie.

| Accueil | Consoles |
|---|---|
| ![Accueil Retroid](docs/screenshots/retroid-home.jpg) | ![Rayon Consoles](docs/screenshots/retroid-consoles.jpg) |
| **Page d'une console** | **Fiche d'un jeu** |
| ![Page d'une console](docs/screenshots/retroid-console-page.jpg) | ![Fiche d'un jeu](docs/screenshots/retroid-game-page.jpg) |

## Téléphone

Pour téléphones et tablettes, au même style Liquid Glass :

- **commandes tactiles** par-dessus le jeu, avec une disposition par console (seulement les
  boutons utiles), et un éditeur pour les déplacer, les redimensionner ou les masquer, par console
  ou par jeu ; une disposition se partage en texte ;
- elles s'effacent quand une manette Bluetooth se connecte, et reviennent quand elle se déconnecte ;
- les réglages de chacun (dispositions, manettes, qualité d'image) sont **synchronisés avec son
  compte Jellyfin** : ils te suivent sur un autre téléphone ;
- hors Wi-Fi, l'appli propose une qualité réduite (720p, 30 i/s, 4 Mb/s par défaut).

![Commandes tactiles](docs/screenshots/phone-touch-controls.jpg)

## R36S

**JellyGames pour R36S** est une petite appli Linux native (Rust, SDL2) pour la R36S et ses
clones sous **ArkOS** ou **dArkOS**, installée comme un port PortMaster dans *Ports* :

- pensée pour l'écran 640×480 et les seuls boutons de la console : adresse du serveur au clavier
  à l'écran, Connexion rapide, carrousel d'affiches par console, fiche du jeu, réglages ;
- le jeu est diffusé en **640×360**, la largeur de l'écran (`Play?res=`, plugin 1.0.1+), décodé
  par le processeur — environ 3 Mbit/s ;
- **Select + Start tenus 1 s** : reprendre, reconnecter, statistiques, arrêter la partie, ou
  revenir à l'accueil en laissant la partie tourner ;
- un seul binaire qui n'a besoin que du SDL2 de la console ; il tourne aussi sur un PC Linux pour
  les tests.

**Installer** : décompresse `JellyGames-R36S-<version>.zip` à la racine de la partition des ROMs
de la carte SD (`ports/JellyGames.sh` + `ports/jellygames/`), puis redémarre EmulationStation. Il
faut le Wi-Fi (dongle USB sur la R36S). **Compiler et tester sur un PC** : voir
[`r36s/`](r36s/README.fr.md).

| Accueil | Fiche du jeu |
|---|---|
| ![Accueil R36S](docs/screenshots/r36s-home.png) | ![Fiche du jeu R36S](docs/screenshots/r36s-game-page.png) |
| **Connexion rapide** | **Réglages** |
| ![Connexion rapide R36S](docs/screenshots/r36s-quick-connect.png) | ![Réglages R36S](docs/screenshots/r36s-settings.png) |

## Installer une appli Android

Prends l'APK qui correspond au processeur : `arm64-v8a` pour les appareils récents (Retroid
Pocket 5, téléphones), `armeabi-v7a` pour la plupart des TV et box. Puis :

```sh
adb install JellyGames-TV-<version>-armeabi-v7a.apk
```

ou ouvre l'APK sur l'appareil (clé USB, l'appli *Downloader* sur une TV) après avoir autorisé les
applis inconnues. Tous les APK sont signés avec la même clé : les mises à jour s'installent
par-dessus la version précédente.

## Contenu du dépôt

```
apple-tv/   l'appli tvOS (SwiftUI, projet XcodeGen, WebRTC LiveKit) — compiler : apple-tv/README.md
android/    les quatre applis Android sur un tronc commun (Kotlin, Compose, stream-webrtc-android) :
            app-full (variantes Android TV + Retroid), app-lite, app-phone, core-* — compiler : android/README.md
r36s/       l'appli R36S (Rust, SDL2, libdatachannel, FFmpeg) — compilation et tests sur PC : r36s/README.fr.md
docs/       captures d'écran
```

## Licence

GPL-3.0, comme le serveur. Les composants tiers et leurs licences sont listés dans le README de
chaque appli.
