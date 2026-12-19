# Echo Desktop — lecteur de musique Windows à extensions

Portage Windows 10/11 (x64) d'[Echo](https://github.com/brahmkshatriya/echo), le lecteur de musique Android basé sur des extensions : Deezer, YouTube Music, SoundCloud, radios, fichiers locaux… dans une seule application de bureau.

> Projet personnel, non officiel et non commercial. Echo Desktop n'héberge aucun contenu et ne fournit aucune extension tierce : comme l'original, c'est un lecteur, et les sources sont des extensions que l'utilisateur installe lui-même.

## Aperçu

[![Echo Desktop — album en cours de lecture](docs/screenshots/album.jpg)](docs/screenshots/album.jpg)

| | |
|:---:|:---:|
| [![Accueil](docs/screenshots/accueil.jpg)](docs/screenshots/accueil.jpg)<br>**Accueil** | [![Recherche](docs/screenshots/recherche.jpg)](docs/screenshots/recherche.jpg)<br>**Recherche** |
| [![Paroles synchronisées](docs/screenshots/paroles.jpg)](docs/screenshots/paroles.jpg)<br>**Paroles synchronisées** | [![Paroles en plein écran](docs/screenshots/paroles-plein-ecran.jpg)](docs/screenshots/paroles-plein-ecran.jpg)<br>**Paroles en plein écran** |
| [![Visualiseur en lecture](docs/screenshots/visualiseur.jpg)](docs/screenshots/visualiseur.jpg)<br>**Visualiseur en lecture** | [![Styles du visualiseur](docs/screenshots/visualiseur-reglages.jpg)](docs/screenshots/visualiseur-reglages.jpg)<br>**Styles du visualiseur** |
| [![Lecteur plein écran](docs/screenshots/lecteur-plein-ecran.jpg)](docs/screenshots/lecteur-plein-ecran.jpg)<br>**Lecteur plein écran** | [![File d'attente](docs/screenshots/file-attente.jpg)](docs/screenshots/file-attente.jpg)<br>**File d'attente** |
| [![Télécharger une playlist](docs/screenshots/playlist-telecharger.jpg)](docs/screenshots/playlist-telecharger.jpg)<br>**Télécharger une playlist** | [![Menu d'une playlist](docs/screenshots/playlist-menu.jpg)](docs/screenshots/playlist-menu.jpg)<br>**Menu d'une playlist** |
| [![Téléchargements](docs/screenshots/telechargements.jpg)](docs/screenshots/telechargements.jpg)<br>**Téléchargements** | [![TrackMix](docs/screenshots/trackmix.jpg)](docs/screenshots/trackmix.jpg)<br>**TrackMix** |
| [![Égaliseur paramétrique](docs/screenshots/egaliseur.jpg)](docs/screenshots/egaliseur.jpg)<br>**Égaliseur paramétrique** | [![Mini-lecteur](docs/screenshots/mini-lecteur.jpg)](docs/screenshots/mini-lecteur.jpg)<br>**Mini-lecteur** |
| [![Thème Verre](docs/screenshots/theme-verre.jpg)](docs/screenshots/theme-verre.jpg)<br>**Thème Verre** | [![Réglages et thèmes](docs/screenshots/reglages.jpg)](docs/screenshots/reglages.jpg)<br>**Réglages et thèmes** |

## Télécharger

| Quoi | Où |
|---|---|
| Installateur Windows (`EchoDesktop-<version>-x64.msi`) | Onglet **Releases** du dépôt, ou artefact `echo-desktop-msi` d'un build CI (conservé 30 jours) |
| Empreintes SHA-256 | `SHA256SUMS.txt`, à côté du `.msi` |
| Extension Plex (facultative) | `echo-plex-extension.eapk`, à côté du `.msi` (jamais incluse dans l'installateur) |
| Nouveautés de chaque version | [docs/RELEASE-NOTES.md](docs/RELEASE-NOTES.md) |

L'installation se fait pour l'utilisateur courant, **sans droits administrateur**, dans `%LOCALAPPDATA%\Echo Desktop`, avec un raccourci dans le menu Démarrer. Lancer un `.msi` plus récent met à jour l'application en gardant les données.

### Avertissement SmartScreen

L'installateur n'est pas signé : Windows affiche « Windows a protégé votre ordinateur ». Cliquer sur **Informations complémentaires**, puis **Exécuter quand même**, après avoir vérifié l'empreinte.

### Vérifier le fichier téléchargé

```powershell
Get-FileHash .\EchoDesktop-0.1.0-x64.msi -Algorithm SHA256
Get-Content .\SHA256SUMS.txt
```

Les deux valeurs doivent être identiques.

### Revenir à une version précédente

Chaque installateur est gardé dans `%LOCALAPPDATA%\EchoDesktop\installers`. Un script désinstalle la version actuelle et réinstalle celle choisie :

```powershell
& "$env:LOCALAPPDATA\Echo Desktop\app\resources\tools\rollback.ps1"
```

Détails : [docs/ROLLBACK.md](docs/ROLLBACK.md).

## Fonctionnalités

- **Extensions Echo** : les `.eapk` Android sont convertis en bytecode JVM au chargement et isolés les uns des autres. Dépôts d'extensions par code court (par exemple `extension`), mises à jour automatiques.
- **Lecture** : moteur mpv, file d'attente glisser-déposer, répétition, aléatoire, radio en fin de file, reprise de la file au démarrage.
- **TrackMix** : mix sans fin à partir du titre en cours, qui combine les recommandations des extensions, les fichiers locaux et l'historique ([docs/TRACKMIX.md](docs/TRACKMIX.md)).
- **Qualité** : plafond de qualité de flux, badge de la qualité réellement décodée, préférence pour les fichiers locaux.
- **Téléchargements** : choix de la qualité parmi celles que le titre propose vraiment, actions groupées (pause, reprise, annulation, nouvelle tentative), étiquettes des fichiers.
- **Égaliseur** : égaliseur simple 10 bandes et égaliseur paramétrique pro (import AutoEQ / Equalizer APO), vitesse, normalisation du volume.
- **Paroles** : paroles synchronisées (BetterLyrics et extensions) avec la ligne chantée centrée, les autres estompées et floutées, fond teinté par la pochette, clic sur une ligne pour y sauter, mode plein écran.
- **Visualiseur** : 7 formes et 11 modes de couleur (fixe, dégradés, pochette, énergie du son), avec aperçu en direct dans Paramètres > Effets audio.
- **Playlists** : bouton Télécharger sur les playlists et albums avec choix de la qualité, clic droit sur les playlists de la barre latérale, bibliothèque hors ligne séparée du gestionnaire de téléchargements.
- **Performances** : archive de démarrage livrée dans l'installateur, écran de démarrage immédiat, « ouverture instantanée » depuis la zone de notification, animations à 30 images/s arrêtées quand la fenêtre est cachée.
- **Énergie** : mode économie d'énergie (toujours, ou automatique sur batterie) et moniteur de ressources (CPU, mémoire, réseau) dans la barre du haut.
- **Interface responsive** : fenêtre utilisable jusqu'à 360 × 360, barre latérale en tiroir et barre de lecture compacte dans les petites fenêtres.
- **Interface** : thèmes Clair, Sombre, Sombre pur (AMOLED) et Verre ; couleurs tirées de la pochette ; forme d'onde en direct ; texte net en HiDPI ; barre de titre Windows assortie au thème ; navigation au trackpad ; mini-lecteur toujours visible ; raccourcis clavier (`Ctrl+K`, `Espace`, `F11`…).
- **Windows** : touches multimédia du clavier, icône de barre des tâches animée pendant la lecture, liens `echo://`, instance unique, lecture en arrière-plan dans la zone de notification.
- **Plex** : extension séparée pour les bibliothèques musicales Plex Media Server ([docs/PLEX.md](docs/PLEX.md)).
- **Journaux** : journal détaillé et horodaté dans `%LOCALAPPDATA%\EchoDesktop\logs`, centre de notifications pour les erreurs.

Inventaire complet et statut de chaque fonctionnalité Android : [docs/FEATURES.md](docs/FEATURES.md).

## Organisation du dépôt

| Dossier | Contenu |
|---|---|
| `app/` | Application Compose Desktop : interface, réglages, extensions intégrées, empaquetage MSI |
| `core/` | Logique sans interface : file de lecture, TrackMix, téléchargements, réglages chiffrés, historique |
| `extensions/` | Chargement des `.eapk` : lecture du manifeste, conversion dex → JVM, isolation, couche de compatibilité Android |
| `playback/` | Moteur audio mpv (libmpv par JNA), proxy de flux local, filtres audio |
| `data/` | Bibliothèque locale et base de données |
| `platform-windows/` | DPAPI, enregistrement du protocole `echo://`, intégrations Windows |
| `plex-extension/` | Extension Plex, construite en `.eapk` séparé |
| `config/` | detekt, liste des extensions testées en CI, exceptions d'audit des dépendances |
| `docs/` | Documentation, captures d'écran, notes de version |

## Développer

Prérequis : JDK 21 (Temurin) et Windows 10/11 x64 pour l'installateur. Les modules hors interface se compilent et se testent aussi sous Linux.

### Lancer l'application

```powershell
.\gradlew :app:run
```

### Construire l'installateur Windows

```powershell
.\gradlew :app:packageReleaseMsi
```

Le `.msi` est dans `app\build\compose\binaries\main-release\msi\`. L'extension Plex : `.\gradlew :plex-extension:eapk`.

### Tests

```powershell
.\gradlew check detekt
```

La CI (GitHub Actions) exécute à chaque push : compilation, tests et analyse statique sous Windows et Linux, compatibilité des 33 extensions du dépôt `extension`, audit des dépendances (OSV), recherche de secrets (gitleaks), puis construction, installation silencieuse, démarrage, retour arrière et désinstallation du `.msi`. Détail des tests : [docs/TESTS.md](docs/TESTS.md).

### Configuration

Les valeurs par défaut (délais réseau, tampon, reprises de flux) sont dans [`app/src/main/resources/app.json`](app/src/main/resources/app.json). Pour en changer une, créer `%LOCALAPPDATA%\EchoDesktop\config.json` avec uniquement les clés voulues :

```json
{ "network": { "readTimeoutSeconds": 120 } }
```

Les valeurs hors plage sont ramenées dans des bornes sûres ; un fichier invalide est ignoré (voir le journal).

## Données et désinstallation

Désinstallation : Paramètres Windows → Applications → Echo Desktop → Désinstaller. Les données sont **volontairement conservées** dans `%LOCALAPPDATA%\EchoDesktop`, pour une réinstallation sans perte :

| Dossier / fichier | Contenu |
|---|---|
| `extensions`, `extension-code`, `extension-data` | Extensions installées, leur code converti et leurs données |
| `settings`, `data`, `config.json` | Réglages (comptes chiffrés), bibliothèque, file d'attente chiffrée |
| `installers` | Copies des installateurs, pour le retour arrière |
| `cache`, `logs` | Pochettes, cache du lecteur, journaux |

Les titres téléchargés sont dans `Musique\Echo` et ne sont jamais supprimés. Pour tout effacer, supprimer `%LOCALAPPDATA%\EchoDesktop` et `%LOCALAPPDATA%\Echo Desktop` (cache de démarrage `app.jsa`) après la désinstallation.

## Sécurité

Une faille ? La signaler en privé (onglet **Security** du dépôt → *Report a vulnerability*), pas dans une issue publique.

- Identifiants et jetons des extensions chiffrés (AES-GCM), clé protégée par DPAPI Windows ; file d'attente et liste de téléchargements chiffrées.
- Extensions isolées : chargeur de classes séparé par extension, classes internes de l'application masquées, archives malformées et bombes zip refusées.
- Aucun secret dans le dépôt : `.gitignore` strict et analyse gitleaks à chaque push.
- Flux protégés par DRM refusés ; seuls les schémas `http`, `https` et `file` sont lus.

Choix techniques : [docs/ADR-001-choix-technique.md](docs/ADR-001-choix-technique.md). Avancement : [docs/PROGRESS.md](docs/PROGRESS.md).

## Licence et crédits

Licence UPL (GPLv3 avec obligation de publier le code en cas de distribution), héritée du projet d'origine : voir [LICENSE.md](LICENSE.md) et [NOTICE](NOTICE). Usage personnel ; l'installateur n'est pas redistribué.

Echo est créé par [brahmkshatriya](https://github.com/brahmkshatriya/echo). Lecture audio par [mpv](https://mpv.io). Bibliothèques tierces : [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).
