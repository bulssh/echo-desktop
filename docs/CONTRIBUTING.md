# Règles de travail

## Branches
- `main` est toujours constructible. Une branche par chantier, créée depuis `main`, supprimée une fois fusionnée.
- Fusionner avec `git merge` puis `git push`, jamais avec le bouton d'une pull request GitHub : il inscrit l'adresse e-mail du compte dans le commit.
- Ne pas réécrire l'historique de `main`.
- Regrouper les corrections : chaque push de code sur `main` construit et contrôle un installateur. Un push qui ne touche que `docs/` ou le README n'en construit pas (sauf `docs/TELEMETRIE.md` et `docs/releases/`).

## Les deux styles
- Light et Material 3 partagent les écrans et la logique. Ce qui diffère est derrière `Look.material3`, lu une fois au démarrage ; les composants propres à Material 3 sont dans `ui/m3/` et les fichiers `Expressive*.kt`.
- Une modification de Material 3 ne change pas une seule image du style Light. La CI dessine les deux : « Layout at every window size (light) » et « (material3) ».

## Commits
- Petits et indépendants, au format Conventional Commits : `type(portée): résumé`.
- Types : `feat`, `fix`, `perf`, `refactor`, `test`, `docs`, `ci`, `build`, `chore`.

## Avant de pousser
- Essayer d'abord en local, interface comprise : [ESSAIS-RAPIDES.md](ESSAIS-RAPIDES.md). La CI ne sert qu'aux versions validées ; un commit intermédiaire porte `[skip ci]`.
- `./gradlew test detekt` avant toute version.
- Un bug corrigé vient avec un test qui l'empêche de revenir.
- Aucune donnée personnelle dans le code, la documentation, les commits, les noms de branche ou les captures : ni nom, ni adresse, ni chemin local, ni détail de l'ordinateur, ni écoute réelle. Écrire « machine de test ».

## Versions
- Peu de versions, chacune utile. Pour en publier une : mettre à jour `app.version` dans `gradle.properties`, ajouter `docs/releases/v<version>.md`, pousser sur `main`. La CI publie si les tests sont verts ; sans ce fichier, elle ne publie rien.
- Notes de version : ce qui change pour l'utilisateur (Ajouté, Amélioré, Corrigé, Défauts connus), ton neutre, sans détail personnel.
- Garder environ cinq versions publiées : la dernière et des versions de référence.
- Une version défectueuse est signalée dans [ROLLBACK.md](ROLLBACK.md).
- Le numéro de version ne revient jamais en arrière, sinon Windows refuse la mise à jour.

## Où écrire quoi

| Document | Contenu | Mis à jour |
|---|---|---|
| [PROGRESS.md](PROGRESS.md) | État actuel, défauts, contrôles à faire. Une page | À la fin de chaque chantier |
| [HISTORIQUE.md](HISTORIQUE.md) | Constats, causes, mesures des chantiers | Nouvelle section en haut |
| [CHANGELOG.md](CHANGELOG.md) | Ce qui change pour l'utilisateur | À chaque version publiée |
| [TESTS.md](TESTS.md) | Contrôles automatiques et à l'écran, avec la version | Après chaque contrôle |
| [FEATURES.md](FEATURES.md) | Inventaire Android et statut | Quand un statut change |
| [ESSAIS-RAPIDES.md](ESSAIS-RAPIDES.md) | Voir et vérifier une modification sans GitHub | Quand l'outil change |
| [ADR-001](ADR-001-choix-technique.md), [ADR-002](ADR-002-portage-linux.md) | Décisions techniques | Nouvelle décision, nouveau fichier |
| [COMPTE-RENDU.md](COMPTE-RENDU.md) | Bilan pédagogique | À chaque version stable |
| [ROLLBACK.md](ROLLBACK.md) | Retour arrière, versions de référence | À chaque version de référence |
| [TELEMETRIE.md](TELEMETRIE.md), [PLEX.md](PLEX.md), [TRACKMIX.md](TRACKMIX.md) | Mode d'emploi d'une fonction | Avec la fonction |
| [THIRD-PARTY.md](THIRD-PARTY.md) | Composants et licences | À chaque nouvelle dépendance |
