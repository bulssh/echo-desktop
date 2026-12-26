# État du projet

Page courte, tenue à jour à la fin de chaque chantier. Le détail des chantiers passés est dans [HISTORIQUE.md](HISTORIQUE.md), les contrôles dans [TESTS.md](TESTS.md), les nouveautés dans [CHANGELOG.md](CHANGELOG.md).

| Élément | État au 25/12/2026 |
|---|---|
| Version de référence | v0.4.1, installée et contrôlée à l'écran |
| Fonctionnalités Android | Toutes portées ou adaptées, sauf la mise à jour depuis l'application (voir [FEATURES.md](FEATURES.md)) |
| Démarrage sur la machine de test | environ 1,2 s à chaud avec la v0.5.0 (médiane de 3) |
| En cours | v0.11.0 (titre en cours à la radio et titres entendus, défilement des paroles allégé sur un écran rapide, pochettes manquantes), à installer et à contrôler à l'écran |

## 1. Défauts à corriger

Aucun défaut connu dans Echo. Restent deux erreurs à corriger dans les extensions : Deezer (`getArlByEmail`) et Spotify (lecture refusée, « PlayPlay » HTTP 403, avec ou sans le cache de lecture).

## 2. À contrôler sur la machine de test

Codé et couvert par les tests, pas encore vu à l'écran :

- **Style unifié** : défilement et processeur avec la pochette floutée derrière chaque page (à comparer à la v0.4.1), menus du clic droit, mini-lecteur avec et sans paroles, changement de thème pendant la lecture, égaliseurs.
- **Style Material 3** : choix dans les Réglages puis redémarrage, icône de la fenêtre, de la barre des tâches et des raccourcis (épinglé compris), retour à Light, logo (ouverture, clic, survol, note, couleur de la pochette dans la fenêtre et la barre des tâches), paroles mot par mot, fluidité et processeur pendant la lecture. L'icône du programme lui-même reste celle de Light.
- **Image de démarrage** : point, verre dépoli puis logo, netteté à 125 %, temps de démarrage comparé à la version précédente.
- **Cache de lecture avec YouTube Music** : un titre écouté en entier doit être gardé, et relu sans téléchargement.
- **Plein écran** : bouton puis `Échap` avec une fenêtre agrandie.
- **Barre espace** après un clic sur un bouton, sur une zone vide et sur la barre de titre.
- **Téléchargements** : barre verte sur l'icône de la barre des tâches, notification à la fin avec Echo derrière une autre fenêtre ou fermé vers la zone de notification.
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

## Reprendre le travail

Lire cette page, puis [CONTRIBUTING.md](CONTRIBUTING.md) (branches, commits, versions, confidentialité), puis la section du chantier concerné dans [HISTORIQUE.md](HISTORIQUE.md).
