# JellyGames pour Apple TV

> Dossier **`apple-tv/`** de [JellyGames Client](../README.fr.md), les applis de
> [JellyGames](https://github.com/seb20137/jellyfin-games) (le plugin Jellyfin, l'agent et les
> sessions de jeu sont dans ce dépôt-là).
>
> **Télécharger l'app** : [Releases](https://github.com/seb20137/jellygames-client/releases?q=apple-tv)
> → `JellyGames.ipa` (avec le bandeau de l'écran d'accueil) ou `JellyGames-sans-bandeau.ipa`.
> Ces fichiers ne sont pas signés : installe-les avec atvloadly, Sideloadly ou Xcode (voir plus bas).

App **tvOS native** pour jouer en streaming aux jeux du plugin **JellyGames** de Jellyfin
(émulateurs, recomps, Steam via Proton), à la manette, sur une Apple TV.

C'est un **client** : les jeux tournent sur le serveur (Unraid, Linux…). L'app affiche la
bibliothèque, lance une partie et reçoit le flux WebRTC (Selkies-GStreamer) en natif. Elle
n'utilise pas de WebView, puisque tvOS n'en a pas.

> Il faut un serveur Jellyfin avec le plugin JellyGames et son agent. L'app ne contient aucune
> adresse : chacun saisit celle de son serveur.

## Fonctionnalités

- **Connexion** par Connexion rapide (code à valider sur le téléphone) ou par mot de passe.
- **Accueil** au style Apple TV :
  - carrousel de jeux à la une (le dernier jeu lancé, puis des jeux au hasard) ;
  - rayons « Reprendre », « En direct », puis un rayon par console ;
  - fond qui suit le jeu sélectionné ;
  - badges En cours, Bientôt, Indisponible, Installation.
- **Onglets en Liquid Glass** : Jeux · En direct · Ajouter · Réglages.
- **Jouer** :
  - écran de chargement avec le logo du jeu et la progression envoyée par le serveur ;
  - vidéo H.264 décodée par la puce vidéo de l'Apple TV, son Opus ;
  - jusqu'à 4 manettes (Xbox, PlayStation, Switch Pro, 8BitDo…) et le clavier ;
  - disposition Nintendo.
- **Menu en jeu** (bouton Home, Select + Start maintenus, Menu de la télécommande ou Échap) :
  - qualité d'image (résolution, débit, images par seconde) ;
  - manettes, chat, salon (accepter ou refuser un ami, le retirer) ;
  - redémarrer, retour à la bibliothèque sans arrêter la partie, quitter ;
  - pour la VM de jeux : la garder allumée ou l'éteindre.
- **En direct** : rejoindre la partie d'un ami comme joueur 2 à 4, ou la regarder.
- **Ajouter** :
  - jeux Steam (cocher, installer, partager) et connexion de son compte Steam par QR code ;
  - **ROM depuis le téléphone** : l'Apple TV affiche un QR code, le téléphone envoie les
    fichiers, l'Apple TV les transmet au serveur.
- **Bandeau de l'écran d'accueil** (Top Shelf) : derniers jeux lancés, en jaquettes, en grand
  fond, ou en grand fond avec la jaquette. Voir plus bas.

## Compiler

Prérequis : un Mac avec **Xcode 26 ou plus récent** et [XcodeGen](https://github.com/yonaskolb/XcodeGen)
(`brew install xcodegen`). L'Apple TV doit être sous **tvOS 26 ou plus récent**.

```sh
./scripts/build-ipa.sh                 # → build/JeuxTV.ipa (non signé, pour un outil d'installation)
NO_TOPSHELF=1 ./scripts/build-ipa.sh   # même chose sans le bandeau (voir plus bas)
./scripts/run-sim.sh                   # compile et lance dans le simulateur Apple TV
```

`build-ipa.sh` produit un `.ipa` signé « ad hoc ». Il porte les droits nécessaires (le groupe
d'apps) pour que l'outil d'installation les reprenne avec ton compte Apple.

La bibliothèque WebRTC pour tvOS (`Frameworks/LiveKitWebRTC.xcframework`, licence BSD) vient de
[livekit/webrtc-xcframework](https://github.com/livekit/webrtc-xcframework). Seules les parties
tvOS sont gardées.

## Installer sur l'Apple TV

| Méthode | Compte Apple | Renouvellement | Remarques |
|---|---|---|---|
| [atvloadly](https://github.com/bitxeno/atvloadly) (Docker, tourne sur le serveur) | gratuit | **automatique** tous les 7 jours | Appairer l'Apple TV (Réglages › Télécommandes et appareils › Application distante), puis déposer le `.ipa` |
| Xcode (ouvrir `JeuxTV.xcodeproj` après `xcodegen`) | gratuit ou payant | 7 jours (gratuit) ou 1 an (payant) | Choisir son équipe dans Signing & Capabilities |
| TestFlight | payant | 90 jours, mises à jour automatiques | Le plus confortable |

Avec un compte gratuit : 3 apps actives au plus. L'app et son extension comptent pour 2
identifiants d'app sur les 10 autorisés par semaine.

## Le bandeau de l'écran d'accueil (à lire si tu signes toi-même)

Le bandeau est une **extension** qui doit lire les derniers jeux enregistrés par l'app. Les deux
partagent un **groupe d'apps** (`JG_APP_GROUP` dans `project.yml`).

Les outils de signature ne traitent pas ce groupe de la même façon :

| Outil | Ce qu'il fait du groupe |
|---|---|
| Xcode, App Store, TestFlight | garde le nom tel quel |
| atvloadly (Plume Impactor) | ajoute un suffixe (`….<ÉQUIPE>`) **et** un groupe propre à chaque morceau (`group.<identifiant>.<ÉQUIPE>`) |
| autres outils | peuvent renommer, ajouter ou retirer des groupes |

**Comment l'app s'en sort, avec tous ces outils** : l'app et l'extension lisent les **deux**
profils de signature (le leur et celui de l'autre, inclus dans l'app) et prennent **le groupe
présent dans les deux**, de préférence celui qui commence par le nom demandé. Sans profil
(App Store, TestFlight), les noms ne changent pas et le nom demandé est utilisé.

**Si le bandeau reste sur l'image fixe**, ouvre Réglages › Écran d'accueil › Bandeau ›
**Diagnostic** :

| Ligne | Bon résultat | Sinon |
|---|---|---|
| Groupe utilisé | le groupe trouvé | — |
| Partage depuis l'app | OK | l'app n'a aucun groupe : l'outil a retiré les droits |
| Groupe du bandeau | « OK (même groupe que l'app) » | l'outil n'a pas donné de groupe commun à l'extension : bandeau impossible avec cet outil |
| Jeux préparés | un nombre > 0 | ouvre l'app une fois |
| Lu par l'Apple TV | une date | remets JellyGames dans la rangée du haut et reviens à l'accueil |

Si ton outil refuse de créer le groupe à l'installation (« Application Group … is not
available »), change `JG_APP_GROUP` pour un nom à toi, ou compile sans le bandeau
(`NO_TOPSHELF=1`).

### Adapter le projet à ta version

Dans `project.yml` :
- `JG_APP_GROUP` : le groupe d'apps (`group.` + un identifiant que tu possèdes) ;
- `PRODUCT_BUNDLE_IDENTIFIER` des deux cibles (`…` et `….topshelf`).

## Limites connues

- **Ta propre partie sur deux écrans** : si elle est déjà ouverte ailleurs (navigateur…), le
  serveur refuse l'Apple TV. L'app l'explique et prend le relais dès que l'autre écran se
  ferme. Voir [BESOINS-SERVEUR.md](BESOINS-SERVEUR.md).
- **ROM non reconnue automatiquement** : l'envoyer depuis la page web JellyGames, où l'on
  choisit la console.
- **Simulateur** : les manettes Bluetooth du Mac n'y envoient pas leurs boutons. Le clavier sert
  de manette (Entrée = A, Retour arrière = B, flèches, ZQSD…).

## Organisation du code

| Dossier | Contenu |
|---|---|
| `JeuxTV/API` | client Jellyfin et routes `Games/*`, Trousseau, réception des ROM |
| `JeuxTV/Stream` | Selkies en natif : signalisation, WebRTC, canal de données, manettes, menu de session (`__jg/*`) |
| `JeuxTV/Views` | écrans SwiftUI (accueil, carrousel, jeu, lecteur, menu, ajout, réglages) |
| `TopShelf` | extension du bandeau de l'écran d'accueil |
| `Shared` | données partagées app ↔ bandeau (groupe d'apps) |
| `scripts` | compilation, simulateur, génération de l'icône |

## Licence

GPL-3.0, comme le reste du projet JellyGames (voir `LICENSE`). La bibliothèque WebRTC incluse
(`Frameworks/LiveKitWebRTC.xcframework`) garde sa propre licence (BSD, fichier `LICENSE` du dossier).
