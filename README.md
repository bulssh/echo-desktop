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

## Configuration

Les réglages de fonctionnement (délais réseau, intervalle de vérification des mises à jour, taille de tampon, reprises de flux) ne sont pas dans le code : les valeurs par défaut sont dans [`app/src/main/resources/app.json`](app/src/main/resources/app.json). Pour en changer une, créer `%LOCALAPPDATA%\EchoDesktop\config.json` avec uniquement les clés voulues, par exemple :

```json
{ "network": { "readTimeoutSeconds": 120 } }
```

Les valeurs hors plage sont ramenées dans des bornes sûres ; un fichier invalide est ignoré (voir le journal). Les limites de sécurité (taille des fichiers, analyse des extensions) ne sont pas réglables.
