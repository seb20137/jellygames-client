# JellyGames pour Android TV

*[English version](README.md)*

Deux applis Android TV natives pour jouer, à la manette et sur la TV, aux jeux d'un serveur Jellyfin
équipé du plugin **JellyGames**. Ce sont des clients : les jeux tournent sur le serveur, les applis
reçoivent le flux Selkies (vidéo H.264, son Opus, canal de données) en **WebRTC natif**, sans WebView,
et la vidéo est décodée par la puce de la TV.

| Appli | Paquet | Pour | Interface |
|---|---|---|---|
| **JellyGames** (`app-full`) | `org.jellygames.tv` | Android TV / Google TV 9+ | Compose, style Apple TV : carrousel à la une, fond qui suit la sélection, verre flouté (Android 12+) |
| **JellyGames Lite** (`app-lite`) | `org.jellygames.tv.lite` | TV à 1 Go de RAM, Android 7+ | Views classiques, aucun flou, images légères ; environ 80 Mo en jeu |
| **JellyGames téléphone** (`app-phone`) | `org.jellygames.phone` | Téléphones et tablettes, Android 9+ | Compose, style Liquid Glass comme la Full, contrôles tactiles personnalisables (voir [Appli téléphone](#appli-téléphone)) |

Les deux s'installent côte à côte. Aucune ne contient d'adresse de serveur : chacun saisit la sienne.
**JellyGames Retroid** (`org.jellygames.retroid`, la variante `retroid` de `app-full`) est faite pour
les **consoles portables Android** à manette intégrée et écran tactile, comme la Retroid Pocket 5 :

- toucher l'image fait la souris du jeu (l'écran tactile du GamePad Wii U dans Cemu), et le clavier
  Android tape du texte dans le jeu ; de petits boutons ⌨ / ☰ apparaissent 3 s à chaque toucher ;
- les boutons de volume de la console règlent le son pendant la partie ;
- un rayon « Consoles » (logos sur des dégradés vifs) et une page par console (jeux en grille) ;
  les rayons montrent 7 jeux puis « Afficher tout » ; logos en titre des rayons et noms des jeux
  sont des réglages ;
- dans le menu pause, le chat de la partie est à droite : champ de texte, messages rapides, vocaux
  (maintenir le micro, autorisation micro), le micro ouvert du salon (retenu par personne) et
  « Gérer le salon », où l'on peut encore laisser entrer
  quelqu'un refusé par erreur ;
- les LED des sticks prennent les couleurs de la console (firmwares avec le service LED du
  constructeur, comme chez Retroid et AYN), ou en direct la couleur dominante de l'image du jeu
  (moitié gauche au stick gauche, moitié droite au stick droit), au choix dans les réglages avec un
  test rouge/vert/bleu ; ta couleur revient quand tu quittes l'appli ;
- « Configurer mes boutons » : un assistant qui apprend chaque bouton par sa position, retenu par
  personne et par modèle de manette.

## Ce qu'il faut

- Un serveur Jellyfin avec le **plugin JellyGames 0.22.4 ou plus récent** et son agent (voir le
  [README du serveur](https://github.com/seb20137/jellyfin-games/blob/main/README.fr.md)).
- Une TV Android TV ou Google TV, ou un boîtier Android, et une manette (Xbox, PlayStation,
  Switch Pro, 8BitDo…) ou un clavier Bluetooth.

## Installer

Compilez les APK (plus bas), puis installez celui qui correspond au processeur de la TV : la plupart
des TV et boîtiers prennent `armeabi-v7a`, les plus récents `arm64-v8a`.

```sh
adb connect <ip-de-la-tv>     # options pour les développeurs → débogage réseau sur la TV
adb install app-full-armeabi-v7a-release.apk
```

Sans ordinateur : mettez l'APK sur une clé USB ou un serveur web, puis ouvrez-le avec un gestionnaire
de fichiers ou l'appli *Downloader* de la TV (autorisez l'installation d'applis inconnues).

## Fonctionnalités

- **Connexion** par Connexion rapide (un code validé sur le téléphone) ou par mot de passe ; les
  serveurs du réseau local sont trouvés tout seuls.
- **Profils : « Qui joue ? »** Chaque personne qui s'est connectée sur la TV est gardée (compte,
  serveur, jeton chiffré, manettes). À partir de deux personnes, l'appli s'ouvre sur « Qui joue ? » ;
  le prénom dans la barre d'onglets permet de changer, « Ajouter une personne » connecte quelqu'un
  d'autre, un appui long oublie une personne.
- **Bibliothèque** : carrousel de jeux à la une (Full), rayons *Reprendre*, *En direct* et un par
  console, badges (en cours, bientôt, indisponible, installation), disponibilité mise à jour toutes
  les 10 s.
- **Jouer** : écran de chargement avec l'avancement du serveur, stream natif, jusqu'à 4 manettes, menu
  en jeu : qualité d'image, manettes, disposition Nintendo, redémarrer, retour à la bibliothèque (la
  partie continue), quitter ; pour les jeux en VM, garder la VM prête ou l'éteindre. La Full a aussi
  le chat et le salon (accepter ou refuser un ami qui veut rejoindre ou regarder).
- **En direct** : rejoindre la partie d'un ami comme joueur 2 à 4, ou la regarder.
- **Ajouter** : **jeux rétro (ROM)** envoyés depuis un téléphone par QR code ; la Full les prend aussi
  sur une clé USB ou le stockage de la TV, ajoute des jeux Steam (choisir, installer, partager) et
  connecte son compte Steam par QR code.
- **Écran d'accueil Android TV** : *Continuer* (Watch Next) pour la partie en cours ; la Full publie
  aussi une chaîne *Derniers jeux* (certains lanceurs, comme Google TV, n'affichent pas les chaînes
  des applis).

## Manettes

- **Avant chaque partie, le joueur dit quelle manette il tient** : Xbox, PlayStation ou Nintendo
  (et clavier / souris quand les deux sont branchés). Le serveur donne alors au jeu les lettres de
  cette manette : le bouton marqué A fait A partout. Les applis n'inversent jamais les boutons
  elles-mêmes.
- Le choix est **retenu par personne et par modèle de manette**, et présélectionné la fois suivante ;
  une manette Nintendo est vérifiée une fois par modèle avec « Appuie sur le bouton A ».
- Une manette est branchée au jeu à son **premier appui** (pas de manette fantôme).
- **Home**, **Select + Start maintenus 1 s**, ou **Retour** sur la télécommande : le menu de l'appli.
  **B ne ferme jamais le lecteur.** Pendant le chargement, **Retour ou B annule** (le serveur arrête
  la partie).
- Menu pause : « Ma manette » (passer de Xbox à PlayStation ou Nintendo pendant la partie), « Menu
  Steam » et « Accès rapide Steam » pour les jeux Steam.
- Clavier : Entrée/Espace = A, Retour arrière = B, flèches = croix, ZQSD (WASD en QWERTY) = stick
  gauche, Échap = menu.

## Envoyer des ROM depuis un téléphone (sécurisé)

La TV n'ouvre aucun port et ne voit pas passer les fichiers. Elle demande au serveur un **lien d'envoi
temporaire** (`POST Games/Me/DropLink`) et l'affiche en QR code ; le téléphone envoie ses fichiers
**directement à Jellyfin**, au nom du joueur de la TV, sans se connecter :

- jeton aléatoire de 256 bits, valable 15 minutes sans activité (2 heures au plus), 2 liens actifs par
  compte ;
- révoqué dès que la TV quitte l'écran ; 2 envois à la fois par lien ;
- la page d'envoi est servie avec `no-store`, une CSP stricte à nonce, `no-referrer` et `noindex` ;
- chiffré quand l'adresse du serveur est en https ; sinon la TV l'indique en rouge.

Les grosses images de disque passent par votre reverse proxy : autorisez les gros envois (nginx :
`client_max_body_size 0;`).

## Appli téléphone

**JellyGames pour téléphone** (`app-phone`, paquet `org.jellygames.phone`, Android 9+) : une troisième
appli, pour téléphones et tablettes, installable à côté des deux applis TV. Mêmes fonctions que l'Apple
TV, adaptées au tactile, avec le même cœur (`core-*`) et le même flux WebRTC natif. Même style que
l'appli TV : Liquid Glass (verre flouté avec reflet et liseré, Android 12+ ; verre translucide avant),
police Inter, roue de chargement tvOS, barre d'onglets en verre flottante.

- **Navigation** en portrait (tablette : libre, affiches plus grandes), barre en bas : *Jeux*, *En
  direct*, *Ajouter*, *Réglages*. Carrousel à la une (balayage, défilement auto), rayons *Reprendre*,
  *En direct* et un par console, tirer pour actualiser. Page d'un jeu avec Jouer / Reprendre / Arrêter
  la partie et la bande-annonce YouTube (ouverte dans YouTube).
- **Comme l'appli Retroid** : un rayon *Consoles* (logos sur des dégradés vifs), des rayons de 7 jeux
  puis « Afficher tout », les logos des consoles en titre des rayons, une page par console (photo de
  la console floutée, jeux en grille) ; logos et noms des jeux sont des réglages, retenus par personne.
- **Lecteur** en paysage plein écran, écran maintenu allumé. Le menu en jeu (Pause, Manettes, Qualité
  d'image, Chat, Salon, Redémarrer, Quitter) s'ouvre par le bouton ☰ du coin, le geste Retour, Home ou
  Select + Start maintenus sur une manette. Le chat de la partie est à droite du menu : texte,
  messages rapides, vocaux (maintenir le micro), micro ouvert du salon (retenu par personne) ; dans
  le salon, on peut encore laisser entrer quelqu'un refusé par erreur.
- **Configurer mes boutons** (Réglages ou menu en jeu) : l'assistant de l'appli Retroid apprend chaque
  bouton d'une manette Bluetooth par sa position, pour la personne et le modèle de manette.
- **Contrôles tactiles** par-dessus la vidéo, envoyés au serveur comme une vraie manette (format W3C,
  17 boutons, 4 axes) : croix, A/B/X/Y, L/R, L2/R2, Start/Select, deux sticks, boutons C. Disposition
  par défaut selon la console (Game Boy, NES, Super Nintendo, N64, PlayStation 1/2, GameCube,
  Switch/recomps, PC/Steam) avec seulement les boutons utiles. Multi-touch : plusieurs boutons à la
  fois, glisser sur la croix ou d'un bouton à l'autre.
- **Éditeur de disposition** (menu en jeu, page d'un jeu, Réglages) : déplacer au doigt, pincer ou
  curseur pour la taille, masquer / afficher, opacité et taille générales, stick fixe ou flottant,
  vibration, réinitialiser, *Essayer* (voir ce qui part au jeu), partager / coller une disposition
  (texte `jellygames-layout:…` à envoyer à un ami). Une disposition par console, ou par jeu.
- **Manette Bluetooth** : les contrôles tactiles se masquent quand elle se branche et reviennent quand
  elle se déconnecte ; « 🎮 Tactile » les réaffiche.
- **Profils** (« Qui joue ? ») : chaque personne garde son compte, sa manette préférée (libellés des
  boutons tactiles), ses manettes Bluetooth, ses dispositions, sa qualité d'image et sa vibration.
  Ces réglages sont **synchronisés avec le serveur** dans les préférences d'affichage Jellyfin du compte
  (`/DisplayPreferences/jellygames-phone`, client `jellygames-phone`) : rien à ajouter au plugin, on
  les retrouve sur un autre téléphone.
- **Réseau mobile** : avant de jouer hors Wi-Fi, l'appli prévient et propose une qualité réduite
  (réglable : 720p, 30 i/s, 4 Mb/s par défaut).
- **Ajouter** : jeux Steam (cocher, installer, partager, connexion par QR code ou lien) ; ROM choisies
  directement sur le téléphone et envoyées au serveur par morceaux, avec reprise et progression.

```sh
./gradlew :app-phone:assembleRelease
# → app-phone/build/outputs/apk/release/app-phone-<abi>-release.apk (arm64-v8a, armeabi-v7a, x86_64)
adb install app-phone-arm64-v8a-release.apk
./gradlew :app-phone:connectedDebugAndroidTest   # tests du multi-touch, sur un émulateur ou un téléphone
```

## Compiler

JDK 21 et le SDK Android (plateforme 37, build-tools 36).

```sh
cd android
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew :app-full:assembleTvRelease :app-full:assembleRetroidRelease :app-lite:assembleRelease :app-phone:assembleRelease
# → app-full/build/outputs/apk/{tv,retroid}/release/app-full-<variante>-<abi>-release.apk, app-lite/…, app-phone/…
```

Un APK par processeur : `armeabi-v7a`, `arm64-v8a`, `x86` et `x86_64` (émulateurs) ; l'appli
téléphone n'a pas de `x86`.

**Signature** : sans clé, les versions de publication sont signées avec la clé de debug (suffisant pour
tester). Pour des mises à jour qui s'installent par-dessus la version précédente, créez **votre propre**
clé et gardez-la :

```sh
keytool -genkeypair -keystore jellygames-release.keystore -alias jellygames -keyalg RSA -keysize 4096 -validity 36500
cat > keystore.properties <<EOF
storeFile=jellygames-release.keystore
storePassword=<mot de passe>
keyAlias=jellygames
keyPassword=<mot de passe>
EOF
```

Ces deux fichiers sont ignorés par git : ne les commitez jamais.

**Publier sur GitHub** : `tools/release.sh --dry-run` compile les quatre applis, vérifie qu'elles sont
signées avec ta clé (jamais la clé de debug) et liste ce qui serait publié ; `tools/release.sh` crée
ensuite une version par appli (`android-tv-v…`, `android-retroid-v…`, `android-tv-lite-v…`, `android-phone-v…`),
avec les notes de `tools/release-notes/`. Depuis `main`, à jour, avec `gh` connecté.

## Tester dans un émulateur

`tools/emulateur.sh full|lite` démarre un émulateur Android TV (sa création est expliquée en tête du
script), installe le dernier APK et ouvre l'appli. Le clavier de l'émulateur sert de manette ; une
vraie manette branchée à l'ordinateur marche aussi.

## Le code

```
core-api      client Jellyfin + routes Games/*, modèles, jeton chiffré par le Keystore Android, journal
core-stream   Selkies natif : signalisation (WebSocket OkHttp), libwebrtc, canal de données,
              manettes (InputDevice → messages js,…), routes du menu en jeu (__jg/*), reconnexions
core-domain   état de l'appli (bibliothèque, disponibilité, carrousel), lancement d'une partie,
              contrôleur du lecteur, import de ROM (lien d'envoi + sélecteur de fichiers),
              écran d'accueil Android TV
app-full      interface Compose
app-lite      interface Views
app-phone     interface téléphone / tablette (Compose + Material 3), manette tactile (touch/),
              profils du téléphone et synchronisation (store/)
```

## Limites connues

- Polices et icônes : Inter et Material Symbols Rounded (SF Pro et SF Symbols sont réservés à Apple).
- Le flou en temps réel demande Android 12 ; les appareils plus anciens ont un verre translucide. Le
  menu en jeu floute une petite capture de la vidéo, rafraîchie toutes les 300 ms (une `SurfaceView`
  ne peut pas être floutée en direct).
- **Sa propre partie sur un deuxième écran** : si elle est déjà ouverte ailleurs (un navigateur…), le
  serveur refuse la TV ; l'appli l'explique et prend le relais dès que l'autre écran se ferme.
- Testé dans des émulateurs face à un vrai serveur ; les vraies TV et manettes varient : les retours
  sont bienvenus.

## Licences

Les applis sont sous la licence du dépôt (GPL-3.0). Composants tiers :
[stream-webrtc-android](https://github.com/GetStream/webrtc-android) (libwebrtc, BSD / Apache-2.0),
OkHttp, kotlinx.coroutines, kotlinx.serialization, Coil, Haze, ZXing (Apache-2.0),
Glide (BSD, en partie MIT et Apache-2.0), AndroidX et Jetpack Compose (Apache-2.0),
la police [Inter](https://rsms.me/inter/) (SIL OFL 1.1) et
[Material Symbols](https://github.com/google/material-design-icons) (Apache-2.0).
Les logos et photos de consoles de l'appli Retroid sont dans le domaine public, issus de Wikimedia
Commons (photos d'Evan-Amos) ; les marques appartiennent à leurs propriétaires.
