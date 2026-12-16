# Echo Desktop

Portage Windows 10/11 (x64) d'[Echo](https://github.com/brahmkshatriya/echo), lecteur de musique basé sur des extensions.

> Echo Desktop n'héberge aucun contenu et ne fournit aucune extension tierce. Comme l'original, c'est un lecteur : les sources sont des extensions que l'utilisateur installe lui-même.

| Document | Contenu |
|---|---|
| [docs/FEATURES.md](docs/FEATURES.md) | Inventaire des fonctionnalités et statut de portage |
| [docs/ADR-001-choix-technique.md](docs/ADR-001-choix-technique.md) | Choix technique et comparatif |
| [docs/PROGRESS.md](docs/PROGRESS.md) | Avancement |
| [docs/TESTS.md](docs/TESTS.md) | Résultats des tests |

Licence : UPL (GPLv3 + obligation de code public en cas de distribution), héritée du projet d'origine. Voir [LICENSE.md](LICENSE.md) et [NOTICE](NOTICE).

## Installation, mise à jour, désinstallation

Windows affiche une version de la forme `0.1.<n° de build>` (par exemple 0.1.60 pour la release v0.1.0) : Windows Installer n'accepte une mise à jour que si ce numéro augmente.

| Étape | Ce qui se passe |
|---|---|
| Installation | Double-clic sur `EchoDesktop-<version>-x64.msi`. Installation pour l'utilisateur courant, **sans droits administrateur**, dans `%LOCALAPPDATA%\Echo Desktop`, avec un raccourci dans le menu Démarrer. L'installateur n'est pas signé : SmartScreen affiche un avertissement (« Informations complémentaires » → « Exécuter quand même »). Vérifier d'abord le SHA-256 avec `Get-FileHash` et `SHA256SUMS.txt`. |
| Mise à jour | Lancer le nouveau `.msi` : il remplace l'ancienne version (chaque build a un numéro de version Windows Installer plus élevé). Les données sont conservées. |
| Désinstallation | Paramètres Windows → Applications → Echo Desktop → Désinstaller. Le programme est supprimé. |

**Données conservées après désinstallation** (volontairement, pour ne rien perdre lors d'une réinstallation), toutes dans `%LOCALAPPDATA%\EchoDesktop` :

| Dossier / fichier | Contenu |
|---|---|
| `extensions`, `extension-code`, `extension-data` | Extensions installées, leur code converti et leurs données |
| `settings`, `data`, `config.json` | Réglages de l'application et des extensions (comptes chiffrés), bibliothèque, file d'attente |
| `cache` | Pochettes et cache du lecteur |
| `logs` | Journaux |

Les titres téléchargés sont dans `Musique\Echo` (dossier de l'utilisateur) et ne sont jamais supprimés par la désinstallation.

Pour tout effacer : supprimer ce dossier après la désinstallation.

## Configuration

Les réglages de fonctionnement (délais réseau, intervalle de vérification des mises à jour, taille de tampon, reprises de flux) ne sont pas dans le code : les valeurs par défaut sont dans [`app/src/main/resources/app.json`](app/src/main/resources/app.json). Pour en changer une, créer `%LOCALAPPDATA%\EchoDesktop\config.json` avec uniquement les clés voulues, par exemple :

```json
{ "network": { "readTimeoutSeconds": 120 } }
```

Les valeurs hors plage sont ramenées dans des bornes sûres ; un fichier invalide est ignoré (voir le journal). Les limites de sécurité (taille des fichiers, analyse des extensions) ne sont pas réglables.
