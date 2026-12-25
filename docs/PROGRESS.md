# État du projet

Page courte, tenue à jour à la fin de chaque chantier. Le détail des chantiers passés est dans [HISTORIQUE.md](HISTORIQUE.md), les contrôles dans [TESTS.md](TESTS.md), les nouveautés dans [CHANGELOG.md](CHANGELOG.md).

| Élément | État au 25/12/2026 |
|---|---|
| Version de référence | v0.4.0-dev.150, installée et contrôlée à l'écran |
| Fonctionnalités Android | Toutes portées ou adaptées, sauf la mise à jour depuis l'application (voir [FEATURES.md](FEATURES.md)) |
| Démarrage sur la machine de test | 1,40 s à chaud (médiane de 5), 4,2 s au premier lancement d'une version |
| En cours | Correction des défauts ci-dessous, livrés ensemble dans une prochaine version |

## 1. Défauts à corriger

Dans l'ordre. Constats à l'écran dans [TESTS.md](TESTS.md) ; ici, ce que dit la lecture du code.

1. **Boutons de la barre des tâches, « Invalid memory access » à chaque clic** (`WindowsThumbButtons`). Cause probable : le clic (`WM_COMMAND`, code `THBN_CLICKED`) est transmis ensuite à la procédure de fenêtre de Java, qui cherche un menu portant ce numéro et n'en trouve pas. Correction : après `onClick`, rendre 0 sans appeler `CallWindowProc`. Ajouter un test qui envoie ce message à une fenêtre.
2. **Alt+← et Alt+→ sans effet** (`Main.kt`, `onPreviewKeyEvent`). Deux corrections ont déjà échoué, cause inconnue : noter d'abord si l'événement arrive, avec quelle touche et si `isAltPressed` est vrai.
3. **« Précédent » rejoue le même titre** (`PlayerController.previous`). C'est le comportement écrit quand le titre est le premier de la file (`previousIndex()` vaut null), et l'aléatoire met le titre en cours en tête de file. À vérifier : position dans la file et aléatoire au moment du défaut, puis position donnée par le moteur.
4. **Pause à la fermeture vers la zone de notification** : sans doute le réglage « Arrêter à la fermeture de la fenêtre », actif par défaut comme sur Android. Vérifier l'état du réglage avant d'y voir un défaut.
5. **Fenêtre de connexion** : icône générique, sous-titre en anglais. **Icône d'Echo** peu visible en petit sur fond sombre.
6. **Bibliothèque Deezer, `NullPointerException` dans `getArlByEmail`** : dans l'extension. Voir si Echo peut afficher un message clair.

## 2. À contrôler sur la machine de test

Codé et couvert par les tests, pas encore vu à l'écran :

- **Fenêtre** : clic droit sur l'icône de la barre des tâches, « Quitter » depuis la zone de notification, fenêtre étroite (tiroir, menu « plus »).
- **Mini-lecteur** : masquer et afficher les paroles une vingtaine de fois, couleur des paroles en passant sur une fenêtre blanche, défilement à la main des paroles sans minutage.
- **Musique locale** : copier un album dans `Musique` puis revenir à l'accueil, déposer un fichier sur la fenêtre, débrancher les écouteurs pendant la lecture, dossier accentué.
- **Playlists et J'aime** : musique locale, playlists mélangées d'Unified, album téléchargé puis lu hors connexion.
- **Son** : batterie ralentie à 0,5× et moins, basses adaptées à chaque titre.
- **Clavier** : curseurs aux flèches, barre espace pendant une saisie.
- **Vidéo** dans le lecteur plein écran.

## 3. En attente d'une décision

- Continuer à accélérer l'ouverture : 1,1 à 1,3 s au mieux selon l'estimation. Les essais non repris sont sur la branche `claude/project-thread-8p174y`, à garder jusqu'à la décision.
- Mise à jour depuis l'application.
- Portage Linux, en pause jusqu'à ce que la version Windows soit mûre ([ADR-002](ADR-002-portage-linux.md)).

## 4. Plus tard

- Écran « Wrapped » à partir du registre d'écoute.
- Relecture des traductions par des locuteurs natifs.
- Publication de la version 0.4.0 stable, une fois les parties 1 et 2 terminées.

## Reprendre le travail

Lire cette page, puis [CONTRIBUTING.md](CONTRIBUTING.md) (branches, commits, versions, confidentialité), puis la section du chantier concerné dans [HISTORIQUE.md](HISTORIQUE.md).
