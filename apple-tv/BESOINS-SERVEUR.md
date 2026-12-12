# Besoins côté serveur (JellyGames)

Choses que l'app Apple TV ne peut pas faire seule. Rien n'a été changé côté serveur : à décider.

## 1. Sa propre partie sur un deuxième écran

**Constat (22/11/2026)** : une partie ouverte dans un navigateur occupe la place de joueur
(peer Selkies `1` et `3`). Une autre app du même joueur (Apple TV) se fait refuser par
`signalling_web.py` (`Invalid uid '1'`, fermeture 1002 « invalid peer uid »).
`POST /api/live/{sid}/watch` refuse aussi le joueur lui-même (« C'est ta propre partie »).

**Ce que fait l'app aujourd'hui** : elle détecte ce refus, affiche « Ta partie est ouverte sur
un autre écran » et réessaie toutes les 5 s pour prendre le relais quand l'autre écran se ferme.

**Pistes** (au choix) :
- **Reprendre la main** : une route `POST {P}/__jg/takeover` (ou un paramètre de l'URL du
  stream) qui ferme la connexion de signalisation existante du joueur, pour que le nouvel écran
  s'enregistre. C'est ce que fait la plupart des services de jeu en streaming.
- **Se regarder soi-même** : autoriser `role=watch` pour le propriétaire de la session
  (place de spectateur), sans manettes.
