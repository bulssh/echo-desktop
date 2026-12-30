<p align="center">
  <img src="docs/images/banniere.jpg" alt="Echo Desktop, lecteur de musique à extensions pour Windows : logo en forme de fleur et page d'accueil dans le style Material 3" width="100%">
</p>

# Echo Desktop

[Télécharger](../../releases) · [Nouveautés](docs/CHANGELOG.md) · [Fonctionnalités](#fonctionnalités) · [Licence UPL](LICENSE.md)

[**Echo**](https://github.com/brahmkshatriya/echo), le lecteur de musique Android à extensions, en application Windows 10/11 : fichiers locaux, services de streaming, radios et serveur Plex dans une seule interface, en 45 langues.

Ce projet part de l'application de [brahmkshatriya](https://github.com/brahmkshatriya/echo) et de son système d'extensions. Il y ajoute une interface de bureau, un moteur audio mpv, l'intégration à Windows et des outils de confort.

> Projet personnel, **non officiel et non commercial**. Echo Desktop n'héberge aucun contenu et ne fournit aucune extension tierce : comme l'original, c'est un lecteur, et les sources sont des extensions. Au premier lancement, Echo télécharge les plus courantes depuis les publications de leurs auteurs ; les autres s'ajoutent à la main. Voir [NOTICE](NOTICE).

Une [application Android](docs/ADR-003-portage-android.md) reprend le même code pour les téléphones ; elle est en cours d'essai.

## Aperçu

Echo Desktop a deux styles, à choisir dans les Réglages. Une nouvelle installation s'ouvre en Material 3 et propose le choix.

### Material 3

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screenshots/Material3-Accueil.jpg"><img src="docs/screenshots/Material3-Accueil.jpg" alt="Page d'accueil dans le style Material 3" width="100%"></a><br>
      <strong>Accueil</strong><br><sub>Reprise de la lecture en un clic, pochettes aux formes variées</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screenshots/Material3-Paroles.jpg"><img src="docs/screenshots/Material3-Paroles.jpg" alt="Grand lecteur et paroles dans le style Material 3" width="100%"></a><br>
      <strong>Grand lecteur et paroles</strong><br><sub>Les mots s'allument au fil du chant</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screenshots/Material3-Album.jpg"><img src="docs/screenshots/Material3-Album.jpg" alt="Page d'un album dans le style Material 3" width="100%"></a><br>
      <strong>Album</strong><br><sub>Lecture, aléatoire, radio et tri des titres</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screenshots/Material3-Theme-clair.jpg"><img src="docs/screenshots/Material3-Theme-clair.jpg" alt="Style Material 3 en thème clair" width="100%"></a><br>
      <strong>Thème clair</strong><br><sub>Le même style, en clair</sub>
    </td>
  </tr>
</table>

### Light

<table>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screenshots/Accueil.jpg"><img src="docs/screenshots/Accueil.jpg" alt="Page d'accueil dans le style Light" width="100%"></a><br>
      <strong>Accueil</strong><br><sub>Sources, bibliothèque et lecture en cours</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screenshots/Paroles.jpg"><img src="docs/screenshots/Paroles.jpg" alt="Grand lecteur avec paroles synchronisées dans le style Light" width="100%"></a><br>
      <strong>Grand lecteur et paroles</strong><br><sub>La ligne chantée reste au centre, le fond est la pochette floutée</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <a href="docs/screenshots/Theme-clair.jpg"><img src="docs/screenshots/Theme-clair.jpg" alt="Style Light en thème clair" width="100%"></a><br>
      <strong>Thèmes</strong><br><sub>Clair (ici), Sombre, Sombre pur et Verre</sub>
    </td>
    <td align="center" width="50%">
      <a href="docs/screenshots/Effets-audio.jpg"><img src="docs/screenshots/Effets-audio.jpg" alt="Réglages de lecture et effets audio" width="100%"></a><br>
      <strong>Réglages</strong><br><sub>Vitesse, basses, égaliseur, visualiseur</sub>
    </td>
  </tr>
</table>

<p align="center"><sub>Captures de la vraie interface, avec une bibliothèque de démonstration : artistes, titres, paroles et pochettes sont inventés.</sub></p>

## Installer

| Quoi | Où |
|---|---|
| Installateur Windows (`EchoDesktop-<version>-x64.msi`) | [Releases](../../releases) du dépôt, avec les changements de chaque version |
| Empreintes SHA-256 | `SHA256SUMS.txt`, à côté du `.msi` |
| Extension Plex (facultative) | `echo-plex-extension.eapk`, à côté du `.msi` (jamais incluse dans l'installateur) |
| Nouveautés de chaque version | [docs/CHANGELOG.md](docs/CHANGELOG.md) |

L'installation se fait pour l'utilisateur courant, **sans droits administrateur**, dans `%LOCALAPPDATA%\Echo Desktop`, avec un raccourci dans le menu Démarrer. Lancer un `.msi` plus récent met à jour l'application en gardant les données.

### Avertissement SmartScreen

L'installateur n'est pas signé : Windows affiche « Windows a protégé votre ordinateur ». Cliquer sur **Informations complémentaires**, puis **Exécuter quand même**, après avoir vérifié l'empreinte.

### Vérifier le fichier téléchargé

```powershell
Get-FileHash .\EchoDesktop-<version>-x64.msi -Algorithm SHA256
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

### Écouter
- **Extensions Echo** : les `.eapk` Android sont convertis pour le PC au chargement et isolés les uns des autres. Dépôts d'extensions par code court (par exemple `extension`), mises à jour automatiques.
- **Lecture** : moteur mpv, file d'attente à glisser-déposer, répétition, aléatoire, radio en fin de file, reprise de la file au démarrage.
- **TrackMix** : mix sans fin à partir du titre en cours, nourri par les extensions, les fichiers locaux et l'historique ([docs/TRACKMIX.md](docs/TRACKMIX.md)).
- **Paroles synchronisées** : ligne chantée centrée, mots allumés au fil du chant, notes animées pendant les passages instrumentaux, clic sur une ligne pour y sauter, plein écran. Quand aucune source ne donne le temps des mots ou des lignes, Echo écoute la voix sur l'ordinateur pour les placer ([docs/PAROLES.md](docs/PAROLES.md)). Les paroles enregistrées avec un fichier fonctionnent hors ligne.
- **Radios** : favoris gardés par Echo pour les sources sans « J'aime », comme Radio Browser, et recherche dans la page pendant la saisie.
- **Téléchargements** : choix de la qualité parmi celles que le titre propose, actions groupées, bibliothèque hors ligne séparée.
- **Plex** : extension séparée pour les bibliothèques musicales Plex Media Server ([docs/PLEX.md](docs/PLEX.md)).

### Régler le son
- **Égaliseur** : 10 bandes, ou paramétrique avec import AutoEQ / Equalizer APO ; vitesse, basses et saut des silences.
- **Qualité** : plafond de qualité de flux, badge de la qualité réellement décodée, préférence pour les fichiers locaux.
- **Visualiseur** : 18 formes et 16 modes de couleur, avec aperçu en direct.

### Au quotidien sous Windows
- **Deux styles** : Material 3, avec un logo en forme de fleur qui prend la couleur du lecteur, ou Light, avec un vinyle. Le choix se fait dans les Réglages.
- **Interface** : thèmes Clair, Sombre, Sombre pur (AMOLED) et Verre (par défaut), fond flouté aux couleurs de la pochette (uni avec le thème Sombre), couleur d'accent au choix pour les interrupteurs et l'onde sonore, fenêtre utilisable jusqu'à 360 × 360, mini-lecteur toujours visible.
- **Navigation** : trackpad, souris et raccourcis clavier (`Ctrl+K`, `Espace`, `F11`…).
- **Intégration** : touches multimédia, icône de barre des tâches animée, boutons sous sa miniature et sources au clic droit, liens `echo://`, lecture en arrière-plan dans la zone de notification.
- **Économe** : démarrage accéléré, animations arrêtées quand la fenêtre est cachée, mode économie d'énergie, moniteur de ressources (mode développeur).
- **Diagnostics locaux** : journal, mesures et historique d'écoute enregistrés sur l'ordinateur seulement, exportables en CSV ou JSONL, et désactivables (Réglages > Mode développeur, [docs/TELEMETRIE.md](docs/TELEMETRIE.md)).

Inventaire complet et statut de chaque fonctionnalité Android : [docs/FEATURES.md](docs/FEATURES.md).

## Comment ça marche

```mermaid
flowchart LR
    E["Extensions .eapk"] -->|"conversion et isolation"| C["Logique : file, TrackMix, téléchargements"]
    L["Fichiers locaux"] --> C
    C --> I["Interface Compose Desktop"]
    C --> P["Moteur audio mpv"]
    C --> W["Windows : touches multimédia, DPAPI, echo://"]
```

## Organisation du dépôt

| Dossier | Contenu |
|---|---|
| [`app/`](app) | Application Compose Desktop : interface, réglages, extensions intégrées, empaquetage MSI |
| [`android/`](android) | Application Android : projet Gradle séparé qui reprend le code des autres modules ([docs/ADR-003-portage-android.md](docs/ADR-003-portage-android.md)) |
| [`core/`](core) | Logique sans interface : file de lecture, TrackMix, téléchargements, réglages chiffrés, historique |
| [`extensions/`](extensions) | Chargement des `.eapk` : lecture du manifeste, conversion dex → JVM, isolation, couche de compatibilité Android |
| [`playback/`](playback) | Moteur audio mpv (libmpv par JNA), proxy de flux local, filtres audio |
| [`data/`](data) | Bibliothèque locale et base de données |
| [`platform-windows/`](platform-windows) | DPAPI, enregistrement du protocole `echo://`, intégrations Windows |
| [`telemetry/`](telemetry) | Télémétrie locale, activable dans les Réglages ([docs/TELEMETRIE.md](docs/TELEMETRIE.md)) |
| [`plex-extension/`](plex-extension) | Extension Plex, construite en `.eapk` séparé |
| [`config/`](config) | detekt, liste des extensions testées en CI, exceptions d'audit des dépendances |
| [`docs/`](docs) | Documentation, notes de version, captures, bannière |

## Développer

Prérequis : JDK 21 (Temurin) et Windows 10/11 x64 pour l'installateur. L'application livrée embarque Java 25, pris dans `JAVA_HOME_25_X64` ; sans cette variable, le JDK courant est utilisé. Les modules hors interface se compilent et se testent aussi sous Linux.

### Lancer l'application

```powershell
.\gradlew :app:run
```

### Construire l'installateur Windows

```powershell
.\gradlew :app:packageReleaseMsi
```

Le `.msi` est dans `app\build\compose\binaries\main-release\msi\`. L'extension Plex : `.\gradlew :plex-extension:eapk`.

### Construire l'application Android

```powershell
.\android\gradlew.bat -p android :app:assembleRelease
```

Il faut le SDK Android 37.1. L'APK, pour Android 8 et plus, est dans `android\build\app\outputs\apk\release\` ; il est signé avec la clé d'essai de l'ordinateur qui le construit.

### Tests

```powershell
.\gradlew check detekt
```

La CI (GitHub Actions) exécute à chaque push : compilation, tests et analyse statique sous Windows et Linux, compatibilité des 33 extensions du dépôt `extension`, audit des dépendances (OSV), recherche de secrets (gitleaks), puis construction, installation silencieuse, démarrage, retour arrière et désinstallation du `.msi`. Détail des tests : [docs/TESTS.md](docs/TESTS.md).

### Refaire les captures du README

Elles sont rendues par [`ReadmeShotsTest`](app/src/test/kotlin/dev/echodesktop/app/ui/ReadmeShotsTest.kt), à partir d'une bibliothèque générée par le test (libmpv et une sortie audio sont nécessaires) :

```powershell
.\gradlew :app:test --tests '*ReadmeShotsTest*' "-Pecho.readmeShots=build/readme-shots" "-Pecho.style=light"
.\gradlew :app:test --tests '*ReadmeShotsTest*' "-Pecho.readmeShots=build/readme-shots" "-Pecho.style=material3"
```

La bannière et l'aperçu des liens partagés sont des pages HTML de [`docs/images/`](docs/images), qui reprennent ces captures. Après les avoir changées, refaire les deux images depuis la racine du dépôt (Node.js est nécessaire) :

```powershell
npx playwright install chromium
npx playwright screenshot --viewport-size=2560,960 docs/images/banniere.html docs/images/banniere.jpg
npx playwright screenshot --viewport-size=1280,640 docs/images/apercu-social.html docs/images/apercu-social.jpg
```

### Configuration

Les valeurs par défaut (délais réseau, tampon, reprises de flux, extensions du premier lancement) sont dans [`app/src/main/resources/app.json`](app/src/main/resources/app.json). Pour en changer une, créer `%LOCALAPPDATA%\EchoDesktop\config.json` avec uniquement les clés voulues :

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

## Documentation

État du projet : [docs/PROGRESS.md](docs/PROGRESS.md). Règles de travail et liste des documents : [docs/CONTRIBUTING.md](docs/CONTRIBUTING.md). Choix techniques : [docs/ADR-001-choix-technique.md](docs/ADR-001-choix-technique.md).

## Licence et crédits

Licence UPL (GPLv3 avec obligation de publier le code en cas de distribution), héritée du projet d'origine : voir [LICENSE.md](LICENSE.md) et [NOTICE](NOTICE). Usage personnel ; l'installateur n'est pas redistribué.

Echo est créé par [brahmkshatriya](https://github.com/brahmkshatriya/echo). Lecture audio par [mpv](https://mpv.io). Bibliothèques tierces : [docs/THIRD-PARTY.md](docs/THIRD-PARTY.md).
