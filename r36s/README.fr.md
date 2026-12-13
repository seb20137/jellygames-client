# JellyGames pour R36S

*[English version](README.md)*

Client JellyGames natif pour la console portable **R36S** et ses clones sous **ArkOS** ou
**dArkOS** (RK3326, écran 640×480), installé comme un port PortMaster. Il tourne aussi sur un PC
Linux, ce qui sert à le développer et le tester.

- **Rust + SDL2**, plein écran en KMS/DRM, un seul binaire : WebRTC
  ([libdatachannel](https://github.com/paullouisageneau/libdatachannel)), décodage H.264 (FFmpeg
  minimal statique, NEON), Opus, OpenSSL et la police sont intégrés ; il ne lui faut que le SDL2
  de la console et une bibliothèque C (glibc 2.28 ou plus récente).
- Même protocole que les autres applis : API Jellyfin + routes du plugin, stream Selkies (vidéo +
  canal de données, audio), manette → messages `js,…`.
- Le stream est demandé **à la taille de l'écran** : `Play?res=640x360` (plugin 1.0.1+, pour ce
  lancement seulement — la qualité enregistrée du joueur ne change pas). 640×360 remplit la
  largeur de l'écran 4:3 et coûte environ 1 ms de décodage par image sur un PC.

## Écrans

- **Serveur** : adresse tapée au clavier à l'écran.
- **Connexion** : Connexion rapide (un code à valider dans Jellyfin) ou nom + mot de passe.
- **Accueil** : carrousel d'affiches par console (L/R), fond flou du jeu choisi, la partie en
  cours en premier avec un badge *EN COURS*, **X** pour la reprendre.
- **Fiche du jeu** : logo, infos, description ; *Jouer*, ou *Reprendre* / *Arrêter la partie*.
- **Lancement** : progression donnée par le serveur ; **B** annule (arrête la session).
- **En jeu** : **Select + Start tenus 1 s** ouvrent le menu — reprendre, reconnecter le stream,
  statistiques, arrêter la partie, revenir à l'accueil en laissant la partie tourner.
- **Réglages** : qualité (640×360, 854×480, 720p), débit, images/s, manette vue par le jeu
  (Nintendo par défaut, comme les lettres de la R36S), bouton « valider » à droite (A, disposition
  Nintendo) ou en bas, statistiques, effacer les images, déconnexion, quitter.

**Catégorie dans EmulationStation** : au premier lancement, JellyGames ajoute sa catégorie à
`es_systems.cfg` (sur le modèle de Ports, sauvegarde `es_systems.cfg.avant-jellygames`) avec un
raccourci par jeu, son affiche, sa description et son année (`gamelist.xml`). Un jeu lancé de là
démarre directement, et quitter la partie ramène à EmulationStation.

**Léger et rapide** : la bibliothèque du dernier lancement s'affiche tout de suite (le serveur la
rafraîchit derrière) ; les affiches sont téléchargées une fois, réduites et gardées dans
`conf/cache/`, le fond flou est tiré de l'affiche ; polices réduites aux caractères latins. Mesuré
sur PC (rendu logiciel) : ~22 Mo de mémoire propre au repos, ~40 Mo en parcourant 41 jeux.

![Accueil](../docs/screenshots/r36s-home.png)

## Installer sur la console

1. Récupère `JellyGames-R36S-<version>.zip` (releases, ou `tools/package.sh`) et décompresse-le.
2. Glisse son dossier `ports` dans la partition des ROMs de la carte SD (ArkOS : `EASYROMS`).
3. Lance *Ports* → **JellyGames**. Il faut le Wi-Fi (dongle USB si la console n'en a pas).

Le paquet est un dossier « JellyGames pour R36S » (et son zip) : `1 - Lis-moi d'abord (tuto).pdf`, un tuto illustré pour quelqu'un qui n'y connaît rien, et `2 - À copier sur la carte/ports`.
Pour un proche, `tools/package.sh --server https://ton-serveur` prépare un zip où l'adresse du
serveur est déjà réglée (`ports/jellygames/server.txt`) : il n'a plus qu'à valider un code de
Connexion rapide. Ce zip-là contient ton adresse : donne-le, ne le publie pas.

Le lanceur prend la correspondance des boutons de PortMaster s'il est installé (c'est le cas sur
ArkOS), sinon celle de SDL. Journal : `ports/jellygames/log.txt`. Réglages et connexion :
`ports/jellygames/conf/config.json`.

## Tester sur le PC (Fedora)

Rien à installer : tout se compile dans podman (images préparées au premier lancement).

```sh
cd ~/jellyfin-games/r36s
tools/pc.sh                      # compile seulement
target/pc/release/jellygames-r36s                  # l'appli en fenêtre 640×480 (écran de la R36S)
target/pc/release/jellygames-r36s --window 960x720 # plus grande
tools/arm.sh                     # binaire aarch64 pour ArkOS (image Debian buster : glibc 2.28)
tools/package.sh                 # dist/JellyGames-R36S-<version>.zip (+ --server URL : serveur pré-réglé)
```

Touches du PC : flèches, Entrée = A, Retour arrière/Échap = B, F1 = Start, F2 = Select,
F3/F4 = X/Y, Page préc./suiv. = L/R ; en jeu, le clavier est une manette (flèches, Entrée, Retour
arrière, ZQSD/WASD pour le stick…) et Échap ouvre le menu. Une manette branchée au PC marche
aussi. Ligne de commande (développement) : `login <serveur> <utilisateur>`, `quickconnect
<serveur>`, `games`, `--play <id-du-jeu>`.

Les réglages du PC sont dans `~/.config/jellygames-r36s/` (`JG_CONFIG_DIR` pour un autre dossier).

**Tests automatiques de l'interface** : `JG_SCRIPT=fichier` joue une commande par ligne
(`wait 1.5`, `Right`, `Accept`, `Back`, `Start`, `menu`, `type texte`, `shot fichier.png`,
`quit`) ; avec `SDL_VIDEODRIVER=offscreen SDL_AUDIODRIVER=dummy`, aucune fenêtre ne s'ouvre.

Diagnostic : `JG_RTC_LOG=info|debug` (libdatachannel), `JG_DECODE_THREADS=n`,
`JG_PAD_DB=gamecontrollerdb.txt`.

## Licence

GPL-3.0. Intégrés : libdatachannel (MPL-2.0), FFmpeg (LGPL-2.1+, décodeur seul), OpenSSL
(Apache-2.0), Opus (BSD), Noto Sans (SIL OFL 1.1, `assets/OFL.txt`).
