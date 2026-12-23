# Compte rendu — Echo Desktop (portage Windows d'Echo)

> État de la version 0.4.0. Le suivi détaillé est dans `PROGRESS.md`, les tests dans `TESTS.md`.

## 1. Objectif en une phrase

Faire tourner sur Windows 10/11 le lecteur de musique Android **Echo**, avec **ses extensions existantes, sans modification par leurs auteurs**, et le livrer sous forme d'installateur `.msi`.

## 2. Le problème de fond, expliqué simplement

Echo n'héberge aucune musique : ce sont des **extensions** (Deezer, Spotify, YouTube Music, EchoDown…) qui savent parler aux services. Ces extensions sont distribuées en `.eapk`, c'est-à-dire des **applications Android** :

| Ce que contient un `.eapk` | Problème sur Windows |
|---|---|
| Code au format **dex** (Dalvik, Android) | Une JVM de PC ne sait exécuter que du bytecode **Java** (`.class`) |
| Manifeste en **XML binaire** Android | Illisible sans un analyseur dédié |
| Appels à des classes Android (`Context`, `Uri`, `Log`…) | Ces classes n'existent pas sur PC |
| Parfois du code natif (`ffmpeg-kit` dans EchoDown) | Bibliothèques `.so` Android, inutilisables sous Windows |

La solution retenue : **convertir** les extensions au moment de l'installation et leur fournir une **petite couche Android** de remplacement.

```mermaid
flowchart LR
    A[".eapk (APK Android)"] --> B["Analyse du manifeste<br/>(XML binaire, analyseur maison)"]
    B --> C["Conversion dex → .class<br/>(dex2jar)"]
    C --> D["Réécriture du natif<br/>(ASM : ffmpeg-kit → ffmpeg.exe)"]
    D --> E["Cache .jar<br/>(empreinte SHA-256)"]
    E --> F["Chargeur de classes isolé<br/>+ couche Android (shims)"]
    F --> G["Extension prête :<br/>accueil, recherche, lecture…"]
```

## 3. Choix techniques (résumé de l'ADR-001)

| Besoin | Choix | Pourquoi |
|---|---|---|
| Langage / interface | **Kotlin/JVM 21 + Compose Desktop** | Même langage et même API d'extensions que l'original ; seule option qui exécute les extensions telles quelles |
| Moteur audio | **libmpv** (une DLL) | HLS/DASH, en-têtes HTTP, égaliseur, vitesse, contrôles média Windows intégrés |
| Connexion aux comptes | **Chromium intégré (JCEF)**, téléchargé au premier besoin | Les extensions ont besoin de lire cookies et en-têtes ; garde le `.msi` léger |
| Secrets | **AES-GCM**, clé protégée par **DPAPI** Windows | Exigence « aucune donnée sensible en clair » |
| Stockage | Fichiers **JSON** écrits de façon atomique | Peu de données ; un fichier corrompu est mis de côté sans bloquer le démarrage |
| Installateur | `jpackage` + WiX (**MSI par utilisateur**) | Pas de droits administrateur ; raccourci menu Démarrer |

## 4. Architecture

```mermaid
flowchart TB
    subgraph app["app — interface Compose"]
        UI["Écrans, navigation, trackpad, thème, FR/EN"]
        Builtin["Extensions intégrées : Unified, Hors-ligne, Téléchargeur"]
    end
    subgraph core["core — logique"]
        Player["Lecteur : file, aléatoire, radio, chapitres, minuteur"]
        Ext["Gestionnaire d'extensions"]
        DL["Téléchargements"]
        Cfg["Configuration (app.json + config.json)"]
    end
    subgraph extensions["extensions — chargement .eapk"]
        Loader["Analyse, conversion, isolation, mises à jour"]
    end
    subgraph playback["playback — audio"]
        Mpv["libmpv (JNA)"]
        Proxy["Proxy local 127.0.0.1"]
    end
    subgraph data["data — stockage"]
        Store["Réglages, comptes chiffrés"]
    end
    subgraph win["platform-windows"]
        DPAPI["DPAPI, protocole echo://"]
    end
    UI --> Player & Ext & DL
    Player --> Mpv & Proxy
    Ext --> Loader
    Store --> DPAPI
    app --> data
```

Règle suivie : **l'interface n'a pas de logique métier** ; elle appelle `core`, qui ne connaît ni Compose ni Windows.

### Avant et après : Android et Windows

```mermaid
flowchart LR
    subgraph A["Echo sur Android"]
        A1["Activité unique + fragments"] --> A2["ExoPlayer (Media3)"]
        A1 --> A3["DexClassLoader"]
        A2 --> A4["Service + notification média"]
        A3 --> A5["Extensions .eapk"]
        A6["Room, SharedPreferences"]
    end
    subgraph W["Echo Desktop"]
        W1["Fenêtre Compose"] --> W2["libmpv + proxy local"]
        W1 --> W3["dex2jar + chargeur isolé"]
        W2 --> W4["Contrôles média Windows"]
        W3 --> W5["Les mêmes .eapk"]
        W6["JSON atomique, secrets par DPAPI"]
    end
    A -. "mêmes rôles, autres outils" .-> W
```

### Déroulé des phases

| Phase | Résultat | Difficulté principale | Solution |
|---|---|---|---|
| 0. Étude | ADR-001, inventaire de 150 fonctionnalités | Extensions livrées en code Android | Rester sur la JVM et convertir le code |
| 1. Portage | Interface, lecteur, extensions, téléchargements | Classes Android absentes d'un PC | Petite couche de remplacement |
| 2. Robustesse | Secrets chiffrés, CI à chaque push | Erreurs de code tiers | Chaque appel d'extension est isolé et journalisé |
| 3. Usage réel | Défauts d'écran invisibles en CI | Zooms différents d'un écran à l'autre, sortie Bluetooth | Tests avec de vraies fenêtres sous Windows |
| 4. Casser l'application | Bugs corrigés, chacun avec son test | Flux coupé qui figeait la lecture | Reprise au bon octet |
| 5. Livraison | `.msi` par utilisateur, testé par la CI | Démarrage lent | Archive de classes préparée à la construction |

## 5. Ce qui est fait

| Domaine | État |
|---|---|
| Fonctionnalités Android portées | 137 sur 143 portables (119 🟨 faites, 18 🔁 adaptées) ; 6 ⬜ à faire, 7 ⛔ sans objet sur PC (voir `FEATURES.md`) |
| Extensions réelles | **Les 33 extensions du dépôt `extension` se chargent et passent le parcours recherche → album → playlist → titre sans erreur JVM**, dont YouTube Music, Deezer, Spotify, EchoDown (testé en CI à chaque push) ; Unified intégrée |
| Spécifique PC | Navigation trackpad (balayage = retour / titre suivant, pincement = zoom pochette), raccourcis clavier, boutons latéraux souris, glisser-déposer de la file, mini-lecteur toujours visible, zone de notification, liens `echo://` |
| Sécurité | Comptes et réglages d'extensions chiffrés, proxy limité à 127.0.0.1 avec jetons aléatoires, liens et fichiers validés, journaux sans jetons ni cookies |
| Qualité | CI GitHub Actions à chaque push : compilation stricte, tests Linux + Windows, detekt, audit des dépendances (OSV), détection de secrets (gitleaks), compatibilité des vraies extensions, **construction + installation + lancement + désinstallation du MSI** |

## 5 bis. Faire tourner du code Android sur le PC : les pièges rencontrés

Une extension Echo est un `.eapk` (un APK Android). Son code est en **bytecode Dalvik** (`.dex`), que la JVM du PC ne sait pas lire. L'application le convertit une fois en `.jar` (avec dex2jar), puis corrige automatiquement ce que la conversion casse :

```mermaid
flowchart LR
    A[".eapk"] --> R["Constructeurs<br/>supprimés par R8"]
    R --> B["dex2jar<br/>dex → .jar"]
    B --> C["Noms Kotlin<br/>_impl → -impl"]
    C --> D["Appels d'interface<br/>Methodref → InterfaceMethodref"]
    D --> E["Classes abstraites<br/>instanciées"]
    E --> F["Bibliothèques natives<br/>ffmpeg-kit → ffmpeg.exe"]
    F --> G[".jar en cache<br/>+ chargeur isolé"]
```

| Piège | Extension touchée | Symptôme | Correction |
|---|---|---|---|
| Fichiers `META-INF/services` supprimés | YouTube Music (Ktor) | « Failed to find HTTP client engine » | Conservés lors de la conversion |
| Noms Kotlin modifiés pour Android | SoundCloud, Khinsider | `NoSuchMethodError: constructor_impl` | Renommés vers le vrai nom JVM |
| Appel d'une méthode d'interface codé comme une méthode de classe | YouTube Music, AsmrOne | `IncompatibleClassChangeError` | Instruction réécrite en appel d'interface |
| Classe marquée `abstract` mais créée avec `new` | Saavn | `InstantiationError` | Marque retirée si la classe n'a aucune méthode abstraite |
| Constructeur appelé mais absent de la classe (autre forme d'optimisation R8) | Saavn | `NoSuchMethodError: <init>` | Tout constructeur appelé mais manquant est recréé (appel du parent) |
| Constructeur supprimé par l'optimiseur R8 : `new Foo()` devient « créer Foo, puis appeler le constructeur du parent », accepté par Android | Spotify, SoundCloud | « Object does not implement interface », `InstantiationError` | Appel réécrit vers `Foo.<init>` avant la conversion, et constructeur recréé dans la classe |
| Bibliothèque fournie par Android (`org.json`) | Bilibili | `ClassNotFoundException` | Fournie par l'application, comme sur Android |

Le dépôt se récupère comme sur Android : bouton **+** puis code court `extension` (résolu en `https://v.gd/extension`, qui renvoie la liste JSON du dépôt).

## 6. Ce que les tests de robustesse ont révélé

La phase 4 consistait à **essayer de casser l'application**. Trois vrais bugs sont sortis, tous corrigés avec un test qui empêche leur retour :

| Bug | Symptôme pour l'utilisateur | Cause | Correction |
|---|---|---|---|
| Coupure réseau pendant l'écoute | Lecture **figée sans fin** | Le serveur HTTP du JDK gardait la connexion du lecteur ouverte | Proxy réécrit : reprise automatique au bon octet (requête `Range`), sinon erreur immédiate |
| « Suivant » pendant un chargement | Mauvais titre surligné dans la file | Deux tâches modifiaient l'état en même temps (« mise à jour perdue ») | Mises à jour atomiques + test |
| Disque plein pendant un téléchargement | Fichiers temporaires laissés sur le disque | Pas de nettoyage en cas d'échec | Nettoyage systématique (jamais dans la bibliothèque de l'utilisateur) |

Les **scénarios utilisateur sur le PC** (phase 3) en ont trouvé trois autres, invisibles en CI :

| Bug | Symptôme | Cause | Correction |
|---|---|---|---|
| Ajout du dépôt `extension` | « Une erreur est survenue » | Réponse HTTP sans taille annoncée (envoi par morceaux) lue comme un bloc de taille fixe | Lecture jusqu'à la fin avec plafond de 4 Mo + test |
| Boutons et éléments des listes sans effet | Aucun clic pris en compte | La barre de défilement occupait **toute** la surface de la liste et captait les clics | Barre limitée à sa hauteur, à droite |
| Mise à jour de l'application | Échec de l'installateur (codes 1638 / 1603) | Windows Installer refuse une version égale | Chaque build CI a une version MSI croissante (`0.1.<n° de build>`) |

```mermaid
flowchart LR
    P[Scénario sur le PC] --> O{Comportement attendu ?}
    O -- oui --> V[✅ dans TESTS.md]
    O -- non --> L[Journal %LOCALAPPDATA%] --> F[Correctif + test] --> C[CI verte] --> M[Nouveau MSI] --> P
```

Le détail (fuzzing, fichiers corrompus, chemins longs Unicode…) est dans `TESTS.md`.

## 7. Limites connues

| Limite | Raison |
|---|---|
| Flux protégés par **Widevine** (certains MP4 Spotify) | Aucun module DRM utilisable hors navigateur certifié |
| Android Auto, widgets Android | Sans équivalent Windows |
| **Vidéo** dans le lecteur plein écran | Implémentée (option désactivée par défaut), pas encore vérifiée à l'écran sur le PC |
| Installateur **non signé** | Windows SmartScreen affiche un avertissement (« Informations complémentaires » → « Exécuter quand même ») |
| Extensions dans le même processus | Une extension malveillante aurait les droits de l'utilisateur : n'installer que des extensions de confiance (avertissement affiché) |

## 8. Ce qui reste

| À faire | Nature |
|---|---|
| Autres langues que le français et l'anglais | Développement |
| Boutons de la barre des tâches, Jump List, notification de fin de téléchargement | Développement |
| Mise à jour depuis l'application | Décision, puis développement |
| Rejouer les scénarios ⬜ de `TESTS.md` (musique locale, pavé tactile, téléchargement, reprise, liens `echo://`) | Test manuel |
| Vérifier la vidéo à l'écran | Test manuel |

## 9. Installer et désinstaller

| Étape | Comment |
|---|---|
| Installer | Ouvrir le `.msi` ; aucun droit administrateur. SmartScreen : « Informations complémentaires », puis « Exécuter quand même » |
| Vérifier le fichier | `Get-FileHash fichier.msi` doit donner la somme de `SHA256SUMS.txt` |
| Mettre à jour | Ouvrir le nouveau `.msi` : réglages, comptes et extensions restent |
| Revenir en arrière | Voir `ROLLBACK.md` |
| Désinstaller | Paramètres > Applications > Echo Desktop > Désinstaller |
| Tout effacer | Supprimer ensuite `%LOCALAPPDATA%\EchoDesktop` (réglages, comptes, extensions, journaux). La musique téléchargée reste dans `Musique\Echo` |

## 10. Notions à retenir

| Notion | Ce qu'elle a montré ici |
|---|---|
| Bytecode | Un même code Kotlin devient du dex (Android) ou du `.class` (PC) : il se convertit, avec des cas particuliers à réparer |
| Chargeur de classes | Il isole les extensions entre elles, mais ce n'est pas une barrière de sécurité : elles gardent les droits de l'utilisateur |
| Écriture atomique | Écrire à côté puis renommer : une coupure ne laisse jamais un fichier à moitié écrit |
| Concurrence | Deux tâches qui modifient le même état se marchent dessus : mise à jour atomique ou verrou |
| Fuzzing | Des données au hasard derrière un en-tête valide vont plus loin que du hasard pur |
| Mesurer avant d'optimiser | Deux démarrages sur le même PC varient du simple au double : comparer des séries, pas des essais isolés |
| Relire le code, pas la documentation | Plusieurs fonctions notées « faites » ne l'étaient pas ; seule la lecture du code l'a montré |
