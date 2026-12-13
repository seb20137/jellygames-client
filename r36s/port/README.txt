JellyGames pour R36S (ArkOS / dArkOS)
=====================================

Tes jeux Jellyfin (plugin JellyGames) en streaming sur la console.

Installation
  Copie JellyGames.sh et le dossier jellygames/ dans le dossier « ports » de la carte SD
  (ArkOS : partition EASYROMS → ports/), puis redémarre EmulationStation ou la console.
  « JellyGames » apparaît dans Ports.

Il faut le Wi-Fi (dongle USB sur la R36S) et un serveur Jellyfin avec le plugin JellyGames
1.0.1 ou plus récent (pour le mode 640x360 adapté à l'écran).

Premier lancement
  1. Adresse du serveur : A pour l'écrire au clavier à l'écran (START pour valider).
  2. Connexion rapide : un code s'affiche, valide-le dans Jellyfin (ton profil → Connexion rapide),
     ou nom d'utilisateur + mot de passe.

Commandes
  Accueil : ◀ ▶ jeux, L/R (ou ▲ ▼) consoles, A ouvrir, X reprendre la partie en cours,
            START réglages, B quitter.
  En jeu  : SELECT + START tenus 1 s = menu (reprendre, reconnecter, statistiques,
            arrêter la partie, revenir à l'accueil en laissant la partie tourner).

Fichiers
  jellygames/conf/config.json   serveur, jeton de connexion, réglages
  jellygames/conf/cache/        images des jeux déjà réduites
  jellygames/log.txt            journal du dernier lancement (à joindre en cas de souci)

Manette non reconnue : le journal affiche « manette sans correspondance SDL » avec son guid ;
ajoute une ligne SDL pour elle dans jellygames/gamecontrollerdb.txt.

Police : Noto Sans (SIL Open Font License 1.1, voir OFL.txt).
