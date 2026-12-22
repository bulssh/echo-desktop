# ADR-001 — Choix du langage et du framework pour Echo Desktop (Windows)

| Champ | Valeur |
|---|---|
| Statut | **Accepté** |
| Date | 2026-12-15 |
| Décideur | Équipe du projet |
| Portée | Langage, framework UI, moteur audio, chargement des extensions, packaging `.msi` |

## 1. Contexte

- Echo Android est écrit en Kotlin. Son API d'extensions (`common`) est un module **Kotlin Multiplatform** publié sur Maven Central (`dev.brahmkshatriya.echo:common:1.0.0`, avec une variante `common-jvm`).
- Les extensions sont distribuées **uniquement sous forme de fichiers `.eapk`** (APK Android : bytecode Dalvik `classes.dex` + manifeste binaire).
- Analyse de 4 extensions tierces ciblées (Deezer, Spotify, YouTube Music, EchoDown) : leur cœur (`ext/`) est du **Kotlin/JVM pur** (`org.jetbrains.kotlin.jvm`), compilé contre `common`, `kotlin-stdlib`, `okhttp`, `kotlinx-*` fournis par l'hôte (`compileOnly`). Seules de fines classes Android les enveloppent (`ADSpotifyExtension`, `AndroidED`, `Opener`) et utilisent `Application.filesDir/cacheDir`, `Environment`, `ffmpeg-kit`.
- L'amont réécrit l'application en Compose Multiplatform (branche `compose`) mais la cible desktop y est **Kotlin/Native** (« we don't allow JVM here ») et **n'a pas encore de système d'extensions**.

**Conséquence clé :** pour exécuter les extensions existantes, il faut une **JVM** dans le processus. C'est le critère éliminatoire.

## 2. Options comparées

Notes de 1 (mauvais) à 5 (excellent).

| Critère (poids) | A. Kotlin/JVM + Compose Multiplatform Desktop | B. Kotlin/Native + Compose (branche amont `compose`) | C. Rust + Tauri (UI web) + JVM embarquée via JNI | D. Rust + Slint / egui + JVM embarquée | E. C# .NET (WinUI 3 / Avalonia) + IKVM | F. Electron (TS) + JVM sidecar |
|---|---|---|---|---|---|---|
| Compatibilité extensions (×5) | **5** : même langage, même API `common`, chargement direct après conversion dex→JVM | **1** : pas de JVM, extensions non chargeables | 3 : possible mais pont JNI pour chaque appel / objet Kotlin (coroutines, `Flow`, `PagedData`) | 3 : idem C | 2 : IKVM gère mal Kotlin coroutines / Java 17+ | 3 : sérialisation IPC de tout le modèle |
| Réutilisation du code amont (×4) | **5** : modèles, logique (file, aléatoire, radio, Unified, réglages) reprenables, `strings.xml` reprises | 3 : UI amont réutilisable mais tout le reste à écrire | 1 : tout réécrire en Rust + TS | 1 | 1 | 1 |
| Performances (×3) | 4 : JVM (démarrage ~1 s, RAM ~250 Mo), rendu Skia GPU | 5 | 4 : léger, mais JVM en plus | 4 | 4 | 2 : Chromium + JVM |
| Taille du binaire (×2) | 3 : JRE jlink ~50 Mo + libmpv ~30 Mo ≈ 90–110 Mo | 5 : ~30 Mo | 3 : Tauri ~10 Mo + JRE ~50 Mo | 3 | 3 | 1 : > 200 Mo |
| Packaging `.msi` (×3) | **5** : `packageMsi` natif (jpackage + WiX), installation par utilisateur (`perUserInstall`) | 3 : pas de MSI intégré | 4 : bundler MSI WiX intégré | 3 : WiX manuel | 4 | 3 |
| Maintenabilité (×3) | **5** : un seul langage, suit l'amont | 4 | 2 : 3 langages (Rust, TS, Kotlin) | 2 | 2 | 2 |
| **Score pondéré (/100)** | **93** | 63 | 55 | 52 | 50 | 42 |

Calcul : somme(note × poids) / (5 × 20) × 100.

### Pourquoi pas Rust par défaut ?
Rust est excellent pour un binaire natif léger, mais ici **toute** la valeur fonctionnelle est dans des extensions JVM. Une application Rust devrait embarquer une JVM *et* traduire chaque appel (objets Kotlin, coroutines suspendues, flux paginés) via JNI : plus de code, plus de surface de bugs, aucun gain fonctionnel. Rust est retenu **uniquement pour un petit module natif Windows** (voir §4).

## 3. Décision

**Kotlin/JVM (JDK 21) + Compose Multiplatform Desktop**, architecture en modules Gradle :

| Module | Rôle | Dépend de |
|---|---|---|
| `core` | Modèles applicatifs, logique (file d'attente, aléatoire, radio, Unified, réglages), interfaces des services | `common-jvm` |
| `extensions` | Lecture `.eapk`, analyse du manifeste binaire, conversion dex→JVM, chargeur isolé, couche de compatibilité Android, dépôt d'extensions, mises à jour | `core`, dex2jar |
| `playback` | Moteur libmpv (JNA), proxy HTTP local des flux, cache, minuterie, effets | `core` |
| `data` | Réglages et état en JSON (écritures atomiques), secrets chiffrés AES-GCM avec clé protégée par DPAPI | `core` |
| `platform-windows` | SMTC, boutons de miniature, Jump List, toasts, DPAPI, chemins `%LOCALAPPDATA%` | `core`, JNA, DLL native Rust |
| `app` | UI Compose (écrans, navigation, thème, gestes trackpad), injection Koin, point d'entrée, packaging MSI | tous |

Séparation UI / logique / données : l'UI (`app`) ne parle qu'à des ViewModels qui appellent `core`; aucune logique métier dans les composables. Configuration hors du code : `config/app.json` (URLs de mise à jour, limites, timeouts) lu au démarrage, surcharge possible dans `%APPDATA%\Echo\config.json`.

## 4. Décisions secondaires

| Sujet | Choix | Alternatives écartées | Justification |
|---|---|---|---|
| Chargement des extensions | **Conversion dex → `.jar` à l'installation** (dex2jar `de.femtopedia.dex2jar` 2.4.x), cache par SHA-256, puis `URLClassLoader` dédié | Interpréteur Dalvik sur JVM ; demander des `.jar` aux auteurs | Les auteurs ne publient que des `.eapk` ; la conversion est déterministe et faite une seule fois |
| Manifeste `.eapk` | Analyseur AXML maison (format binaire Android), borné et fuzzé | apktool (lourd, GPL) | Petit format, surface d'attaque contrôlée |
| Couche Android | Mini-implémentations : `android.app.Application`, `android.app.ActivityThread.currentApplication()`, `android.os.Environment`, `android.util.Log`, `android.util.LruCache`, `android.util.Base64`, `android.net.Uri`, adaptateur `com.arthenica.ffmpegkit` → `ffmpeg.exe` | Émulateur Android complet | Couvre les besoins réels mesurés dans les 4 extensions |
| Isolation des extensions | Un chargeur par extension, parent = chargeur « API » filtré (n'expose que `common`, Kotlin, kotlinx, OkHttp, protobuf, la couche Android) ; dossier de données propre ; appels exécutés sur un dispatcher dédié avec timeouts ; toute exception capturée et affichée | Processus séparé par extension | Le Security Manager Java n'existe plus (JDK 17+) ; l'isolation forte par processus imposerait un IPC sur tout le modèle. Choix documenté comme risque : une extension reste du code de confiance installé volontairement, avec empreinte SHA-256 affichée avant installation |
| Moteur audio/vidéo | **libmpv** (DLL) via JNA | VLCJ (≈ 100 Mo de plugins), JavaFX Media (pas d'Opus/DASH), FFmpeg JavaCV (> 150 Mo) | HLS/DASH, en-têtes HTTP, vidéo, filtres audio (égaliseur, vitesse, saut de silences), une seule DLL |
| Flux bruts / en-têtes | Proxy HTTP local `127.0.0.1:<port aléatoire>` avec jeton aléatoire par URL | Écriture en fichiers temporaires | Gère `Streamable.Source.Raw` (InputStream) et les en-têtes sans fuite sur le réseau |
| Widevine (Spotify MP4) | **Non pris en charge** | CDM Widevine | Aucun CDM utilisable légalement hors navigateur certifié ; les flux non-DRM restent disponibles |
| Connexion WebView | **JCEF** (`me.friwi:jcefmaven`), binaires Chromium téléchargés au premier usage | JavaFX WebView (pas d'interception d'en-têtes), WebView2 via JNA | Interception requêtes / cookies nécessaire à `WebViewRequest` ; garde le `.msi` léger |
| Contrôles média Windows (SMTC), miniature, Jump List | Petite DLL **Rust** (`windows` crate) appelée via JNA | COM/WinRT en JNA pur | WinRT très verbeux en JNA ; Rust + `windows-rs` donne un code court et sûr |
| Persistance | Fichiers JSON (kotlinx.serialization) écrits de façon atomique ; fichiers corrompus mis de côté (`.corrupt`) | SQLite / SQLDelight | Volume de données faible (réglages, file, téléchargements, index local) : pas besoin d'une base ; révisé le 16/12 |
| Secrets (jetons de connexion) | Chiffrés avec **DPAPI** (`Crypt32Util`, JNA) | Fichier en clair | Exigence « aucune donnée sensible en clair » |
| Images | Coil 3 | — | Même bibliothèque que l'amont |
| Injection | Koin | — | Même bibliothèque que l'amont |
| Journaux | SLF4J + Logback, fichiers tournants dans `%LOCALAPPDATA%\Echo\logs`, masquage des en-têtes `Authorization` / cookies | — | Exigence Phase 2 |
| Tests | JUnit 5 + kotlin-test, Compose UI test, fuzzing Jazzer sur AXML / `.eapk` / paroles | — | — |
| Qualité | detekt + ktlint (strict), OWASP Dependency-Check, gitleaks, `cargo audit` pour la DLL | — | Exigences Phase 2 |
| Packaging | `packageMsi` (jpackage + WiX 3) sur runner `windows-latest`, `perUserInstall = true`, raccourci menu Démarrer, `upgradeUuid` fixe | Installateur MSIX | MSIX demande une signature ; MSI demandé |

### Révision du 16/12 : vérificateur de bytecode

Le bytecode produit par dex2jar est correct à l'exécution mais certaines méthodes sont refusées par le vérificateur strict de la JVM (« Bad type on operand stack », « Call to wrong <init> »). Les extensions réelles (Deezer, Spotify, EchoDown) ne se chargent qu'avec `-XX:+UnlockDiagnosticVMOptions -XX:-BytecodeVerificationRemote`. Ce réglage ne concerne que les classes hors du chemin de démarrage (code des extensions) ; l'isolation repose sur le chargeur de classes dédié, les dossiers privés et le fait que l'utilisateur n'installe que des extensions de confiance (avertissement affiché).

### Révision du 16/12 : contrôles média Windows

Plutôt qu'une DLL Rust pour SMTC, on active l'intégration native de libmpv (`media-controls=yes`, mpv ≥ 0.39) : superposition Windows, écran verrouillé et touches multimédia. Les commandes « suivant / précédent » sont renvoyées au lecteur par `keybind` + `script-message`.

### Révision du 22/12 : contrôles média gérés par Echo

L'intégration de libmpv traite elle-même les boutons, sur sa propre liste de lecture qui ne contient qu'un fichier : « suivant » et « précédent » y sont désactivés, « stop » décharge le titre, et rien n'est renvoyé au lecteur (les `keybind` ne sont jamais appelés). Echo crée donc sa propre session SMTC (`WindowsMediaControls`, JNA pur, sans DLL Rust) et transmet chaque bouton au `PlayerController`. L'interface `SystemMediaControls` du module `core` servira aussi à MPRIS.

### Révision du 16/12 : écarts assumés par rapport au plan initial

| Prévu | Réalisé | Raison |
|---|---|---|
| Injection Koin | Conteneur explicite (`AppContainer`) | Une quinzaine de services seulement : un conteneur écrit à la main est plus lisible et sans réflexion |
| DLL Rust (SMTC, Jump List) | SMTC par JNA (`WindowsMediaControls`) ; pas de DLL Rust | Moins de code natif à maintenir (voir révision du 22/12) |
| `config/app.json` + `%APPDATA%\Echo\config.json` | Ressource `app.json` + `%LOCALAPPDATA%\EchoDesktop\config.json` (clés partielles, bornées) | Toutes les données de l'application sont sous `%LOCALAPPDATA%\EchoDesktop` (un seul dossier à documenter et à supprimer) |
| Journaux dans `%LOCALAPPDATA%\Echo\logs` | `%LOCALAPPDATA%\EchoDesktop\logs` | Idem |
| OWASP Dependency-Check | Audit OSV (`osv_audit.py` sur la liste des dépendances résolues) en CI | Dependency-Check exige une clé d'API NVD ; OSV couvre les avis GitHub et Maven |
| Fuzzing Jazzer | Fuzzing à graine fixe dans les tests JUnit (AXML, liens, proxy HTTP) | Reproductible en CI sans outil supplémentaire |
| Proxy de flux sur `com.sun.net.httpserver` | Petit serveur HTTP sur socket local (une requête par connexion) | Le serveur du JDK gardait la connexion ouverte quand un flux était coupé : le lecteur restait bloqué (bug trouvé en phase 4) |
| detekt + ktlint | Compilation stricte (`allWarningsAsErrors`, `-Xlint:all -Werror`) + detekt (règles de correction : bugs, exceptions, coroutines, performance ; `config/detekt.yml`) bloquant en CI | Les règles de pur formatage auraient produit des centaines de remarques sans gain de fiabilité |

## 5. Conséquences

- ✅ Les extensions existantes fonctionnent **sans modification** par leurs auteurs.
- ✅ Le code amont (logique, traductions) est réutilisable, sous réserve de la licence UPL (voir `NOTICE`).
- ⚠️ Taille du `.msi` ≈ 90–110 Mo (JRE + libmpv) ; Chromium (~150 Mo) n'est téléchargé que si une extension demande une connexion WebView.
- ⚠️ Les extensions s'exécutent dans le même processus : une extension malveillante aurait les droits de l'utilisateur. Atténuations : installation explicite avec empreinte, isolation de chargeur, liste blanche, journalisation.
- ⚠️ Flux Widevine et Android Auto non portables (voir `FEATURES.md`).
- ⚠️ La compatibilité dex→JVM est validée en CI sur les vrais `.eapk` (téléchargés dans le job, **jamais commités**).
