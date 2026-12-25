# État du projet

Page courte, tenue à jour à la fin de chaque chantier. Le détail des chantiers passés est dans [HISTORIQUE.md](HISTORIQUE.md), les contrôles dans [TESTS.md](TESTS.md), les nouveautés dans [CHANGELOG.md](CHANGELOG.md).

| Élément | État au 25/12/2026 |
|---|---|
| Version de référence | v0.4.0-dev.158, installée et contrôlée à l'écran |
| Fonctionnalités Android | Toutes portées ou adaptées, sauf la mise à jour depuis l'application (voir [FEATURES.md](FEATURES.md)) |
| Démarrage sur la machine de test | 1,40 s à chaud (médiane de 5), 4,2 s au premier lancement d'une version |
| En cours | v0.4.1, à installer et à contrôler à l'écran avec les nouveautés de la v0.4.0 ; style unifié de l'application pour la version suivante |

## 1. Défauts à corriger

Aucun défaut connu dans Echo. Reste une erreur de l'extension Deezer (`getArlByEmail`), à corriger dans l'extension ; Echo affiche désormais un message clair.

## 2. À contrôler sur la machine de test

Codé et couvert par les tests, pas encore vu à l'écran :

- **Grand lecteur** : nouveau style, onglets, plein écran par le bouton en haut à droite, sortie par `Échap`, retour à la taille de fenêtre d'avant.
- **Mode développeur** : interrupteur tout en bas des Réglages, outils cachés quand il est désactivé.
- **Cache de lecture** : écouter un titre en entier, le relancer, voir la taille augmenter dans les Réglages ; avancer dans un titre ; sources Deezer, Spotify et YouTube Music.
- **Téléchargements** : barre verte sur l'icône de la barre des tâches, notification à la fin avec Echo derrière une autre fenêtre ou fermé vers la zone de notification.
- **Fenêtre** : clic droit sur l'icône de la barre des tâches, « Quitter » depuis la zone de notification, fenêtre étroite (tiroir, menu « plus »).
- **Mini-lecteur** : le bouton de la fenêtre principale ouvre l'accueil ; masquer et afficher les paroles une vingtaine de fois, couleur des paroles en passant sur une fenêtre blanche, défilement à la main des paroles sans minutage.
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

- Refaire les images du README (`docs/screenshots`) après le style unifié ; celle des paroles montre l'ancien grand lecteur.
- Écran « Wrapped » à partir du registre d'écoute.
- Relecture des traductions par des locuteurs natifs.

## Reprendre le travail

Lire cette page, puis [CONTRIBUTING.md](CONTRIBUTING.md) (branches, commits, versions, confidentialité), puis la section du chantier concerné dans [HISTORIQUE.md](HISTORIQUE.md).
