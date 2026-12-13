JellyGames pour R36S (ArkOS / dArkOS)
=====================================

Tes jeux Jellyfin (plugin JellyGames) en streaming sur la console.
Le tuto illustré pas à pas : « 1 - Lis-moi d'abord (tuto).pdf », à côté de ce dossier.

Installation
  Glisse le dossier « ports » dans la partition EASYROMS de la carte SD (fusionner : rien n'est
  effacé), puis lance Ports → JellyGames. Il faut le Wi-Fi (dongle USB si la console n'en a pas)
  et un serveur Jellyfin avec le plugin JellyGames 1.0.1 ou plus récent.

Catégorie JellyGames
  Au premier lancement, JellyGames ajoute sa catégorie à EmulationStation (copie de sauvegarde :
  es_systems.cfg.avant-jellygames) et y met un raccourci par jeu avec son affiche (dossier
  jellygames/ à côté de ports/). En quittant, EmulationStation redémarre pour l'afficher ; la
  liste suit ensuite la bibliothèque du serveur.

Commandes
  Accueil : ◀ ▶ jeux, L/R consoles, A ouvrir, X reprendre la partie en cours, START réglages, B quitter.
  En jeu  : SELECT + START tenus 1 s = menu (reprendre, reconnecter, statistiques, arrêter la
            partie, revenir en laissant la partie tourner).

Fichiers
  jellygames/server.txt         adresse du serveur pré-réglée (facultatif)
  jellygames/conf/config.json   serveur, jeton de connexion, réglages
  jellygames/conf/              bibliothèque et images déjà réduites (démarrage instantané)
  jellygames/log.txt            journal du dernier lancement (à joindre en cas de souci)

Manette non reconnue : le journal affiche « manette sans correspondance SDL » avec son guid ;
ajoute une ligne SDL pour elle dans jellygames/gamecontrollerdb.txt.

Police : Noto Sans réduite aux caractères latins (SIL Open Font License 1.1, voir OFL.txt).
