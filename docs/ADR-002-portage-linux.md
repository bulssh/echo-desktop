# ADR-002 : portage Linux (étude)

| Champ | Valeur |
|---|---|
| Statut | Proposé (étude seule, aucun code modifié) |
| Date | 2026-12-18 |
| Portée | Ubuntu/Debian, Fedora, Arch, openSUSE ; x86_64 ; sessions X11 et Wayland (GNOME, KDE) |
| Décision recommandée | **GO**, par étapes : AppImage d'abord, puis Flatpak ; `.deb`/`.rpm` en option |

## 1. Résumé

L'application est déjà à ~85 % portable : Kotlin/JVM, Compose Desktop (Skiko), libmpv via JNA, extensions converties dex → JVM avec un shim Android en pur Java. Le CI compile et teste déjà les modules sur `ubuntu-latest`. Ce qui reste est concentré dans **un module (`platform-windows`) et une dizaine de points d'intégration** dans `app/` et `ci.yml`. Aucune fonctionnalité n'est impossible sous Linux ; trois sont **dégradées** selon le bureau (icône animée, barre de titre sombre, zone de notification sous GNOME).

```mermaid
flowchart LR
  subgraph Portable["Portable tel quel (≈85 %)"]
    UI[Compose UI / Skiko]
    CORE[core : lecture, file, EQ, mix]
    EXT[extensions : eapk → JVM + shim Android]
    DATA[data : réglages, base]
    PLEX[plex-extension]
    SI[Instance unique : socket loopback]
  end
  subgraph Adapter["À adapter"]
    PW[platform-windows → platform-linux]
    MPV[libmpv-2.dll → libmpv.so.2]
    FF[ffmpeg.exe → ffmpeg]
    TB[Barre de titre DWM]
    TRAY[Zone de notification]
    PKG[MSI WiX → AppImage / Flatpak / deb / rpm]
    CI[CI : job de packaging Linux]
  end
  subgraph Nouveau["À créer"]
    MPRIS[MPRIS D-Bus ≈ SMTC]
    SEC[Secret Service / libsecret ≈ DPAPI]
  end
  Portable --> Adapter --> Nouveau
```

## 2. Inventaire des parties spécifiques Windows

| # | Élément | Où dans le code | Équivalent Linux | Difficulté | Effort |
|---|---|---|---|---|---|
| 1 | Installateur MSI (WiX via jpackage) | `app/build.gradle.kts` (`TargetFormat.Msi`, bloc `windows {}`) | `TargetFormat.Deb`/`Rpm` (jpackage) + AppImage (appimagetool) + Flatpak (manifeste) | Moyenne | 1–2 j |
| 2 | Démarrage avec la session (clé `HKCU\…\Run`) | `platform-windows/AutoStart.kt` | Fichier `~/.config/autostart/echo-desktop.desktop` (XDG Autostart) | Faible | 0,5 j |
| 3 | Protocole `echo://` (registre HKCU) | `platform-windows/ProtocolRegistration.kt` | `MimeType=x-scheme-handler/echo;` dans le `.desktop` + `xdg-mime default` | Faible | 0,5 j |
| 4 | Association `.eapk` | `fileAssociation(...)` dans Gradle | Type MIME `application/vnd.echo.extension` (fichier `mime/packages/*.xml`) + `.desktop` | Faible | 0,5 j |
| 5 | Protection de la clé (DPAPI) | `platform-windows/Dpapi.kt`, `Main.kt:99` | Secret Service (GNOME Keyring / KWallet) via D-Bus ; repli : fichier `0600` + avertissement | Moyenne | 1 j |
| 6 | Barre de titre sombre (DWM) | `app/ui/WindowsTitleBar.kt` | X11 : propriété `_GTK_THEME_VARIANT=dark` ; Wayland : dépend du compositeur. Option fidèle : fenêtre non décorée + barre Compose | Moyenne | 1 j |
| 7 | Zone de notification (`Tray` Compose = AWT `SystemTray`) | `Main.kt:158-187` | AWT utilise XEmbed : OK sur KDE/XFCE, **absent sous GNOME** sans extension AppIndicator. Option robuste : StatusNotifierItem via D-Bus | Moyenne | 1–2 j |
| 8 | Icône de barre des tâches animée (vinyle) | `Main.kt:242-261` (`TaskbarVinyl`) | X11 : `_NET_WM_ICON` change bien. GNOME/Wayland : l'icône vient du `.desktop` → **pas d'animation** | — (dégradé) | 0,5 j (désactiver proprement) |
| 9 | Splash du lanceur (`-splash:`) | `jvmArgs` | Fonctionne sous X11/XWayland ; à vérifier en Wayland natif | Faible | 0,25 j |
| 10 | AppCDS pré-généré (`app.jsa`) | `buildTypes.release.aot` | Identique (HotSpot Linux) ; à régénérer par plate-forme dans le CI | Faible | 0,25 j |
| 11 | Chemins `%LOCALAPPDATA%` | `core/AppPaths.kt` | **Déjà géré** : `$XDG_DATA_HOME/EchoDesktop`. À affiner : cache → `$XDG_CACHE_HOME`, réglages → `$XDG_CONFIG_HOME` ; dossier Musique via `xdg-user-dir MUSIC` | Faible | 0,5 j |
| 12 | Moteur audio libmpv (`libmpv-2.dll`) | `playback/mpv/MpvLibrary.kt`, `ci.yml:132-147` | Noms déjà tentés (`mpv`, `libmpv`) → JNA trouve `libmpv.so.2`. Paquet système (`libmpv2` Debian/Ubuntu 24.04, `mpv-libs` Fedora, `mpv` Arch) ou embarqué dans AppImage/Flatpak. Sortie audio : PipeWire/Pulse/ALSA gérée par mpv | Faible | 0,5 j |
| 13 | ffmpeg (EchoDown, shim ffmpeg-kit) | `extensions/shim/FfmpegKitNatives.kt`, `NativeBridge.ffmpeg()` | Code déjà neutre (`.exe` seulement si présent). Utiliser `ffmpeg` du `PATH` ou embarqué (Flatpak : extension `org.freedesktop.Platform.ffmpeg-full`) | Faible | 0,5 j |
| 14 | Touches multimédia / contrôles système (SMTC) | `FEATURES.md` D7, D13, D25 (🟨 encore à faire sous Windows) | **MPRIS2** sur D-Bus (bibliothèque `dbus-java`) : touches, casques Bluetooth, applet son GNOME/KDE, écran verrouillé, pochette | Moyenne | 2 j |
| 15 | Script de retour arrière | `app/resources/windows/tools/rollback.ps1` | AppImage : garder les anciens fichiers (rien à désinstaller) ; Flatpak : `flatpak update --commit=…` ; deb : `apt install ./ancien.deb`. Doc dans `ROLLBACK.md` | Faible | 0,5 j |
| 16 | Connexion web (JCEF) | `app/web/JcefWebView.kt`, `jcefmaven` | `jcefmaven` fournit `linux-amd64` (téléchargé au premier usage, comme sous Windows). Wayland : passe par XWayland. Flatpak : bac à sable à vérifier (`--share=ipc`, `/dev/shm`) | Moyenne | 1 j |
| 17 | Rendu Compose / Skiko | toute l'UI | Skiko Linux x64 en OpenGL (ou logiciel). Voir §3 | Faible | 0,5 j (tests) |
| 18 | CI | `.github/workflows/ci.yml` | Matrice déjà `ubuntu-latest` + `windows-latest` pour build/tests. Ajouter un job « Package Linux » (AppImage + deb/rpm) et un smoke test sous `xvfb-run` | Faible | 1 j |

**Déjà portable, rien à faire :** instance unique (socket loopback + jeton), journalisation (logback, fichier dans le dossier de données), proxy de flux, base de données, réglages, téléchargements, égaliseurs (filtres mpv), conversion dex → JVM, shim Android, extension Plex, mise à jour des extensions.

## 3. Compose / Skiko sur X11 et Wayland

| Session | Fonctionnement | Points d'attention |
|---|---|---|
| X11 | Natif (AWT XToolkit), accélération OpenGL via Skiko | Mise à l'échelle HiDPI : `GDK_SCALE` / `sun.java2d.uiScale`, entiers seulement |
| Wayland (GNOME, KDE ≥ 6) | **Via XWayland** avec le JDK Temurin actuel : marche partout | Mise à l'échelle fractionnaire (125 %, 150 %) : texte flou sous XWayland, sauf si le compositeur gère la mise à l'échelle X11 (KDE le fait, GNOME en option expérimentale) |
| Wayland natif | Possible avec le **JetBrains Runtime** (`-Dawt.toolkit.name=WLToolkit`), utilisé par défaut dans les IDE JetBrains depuis 2026.1 | Expérimental pour Compose : pas de `SystemTray`, pas de splash, positionnement de fenêtre limité. À garder en option, pas par défaut |

La performance (objectif ouverture ~0,5 s, défilement fluide) devrait être comparable : même JVM, même AppCDS, Skiko en OpenGL. Le pilote graphique (Mesa, NVIDIA propriétaire) est la principale variable ; repli logiciel possible avec `-Dskiko.renderApi=SOFTWARE`.

## 4. Options de packaging

| Format | Distros couvertes | Outil | libmpv / ffmpeg | Mises à jour | Bac à sable | Avis |
|---|---|---|---|---|---|---|
| **AppImage** | Toutes (glibc ≥ celle du CI) | jpackage `app-image` + `appimagetool` | Embarqués dans l'image | Manuelles (ou `AppImageUpdate`) | Non | **Premier choix** : un seul fichier, rien à installer, retour arrière trivial |
| **Flatpak** | Toutes avec Flatpak (Fedora, Mint, Ubuntu après ajout) | `flatpak-builder` + runtime `org.freedesktop.Platform` | libmpv compilé dans le manifeste ; ffmpeg via extension du runtime | `flatpak update` | Oui (portails) | **Deuxième étape** : intégration propre (MPRIS, notifications, portails fichiers), mais manifeste plus long à mettre au point (JCEF, réseau, D-Bus) |
| `.deb` | Debian, Ubuntu, Mint | `TargetFormat.Deb` (jpackage, natif Compose) | Dépendances `libmpv2`, `ffmpeg` déclarées | Manuelles | Non | Option simple, mais noms de paquets différents selon les versions (`libmpv1` sur 22.04) |
| `.rpm` | Fedora, openSUSE | `TargetFormat.Rpm` | `mpv-libs` (RPM Fusion sur Fedora) | Manuelles | Non | Option ; dépend de RPM Fusion pour mpv |
| AUR (Arch) | Arch, Manjaro | `PKGBUILD` qui reprend l'AppImage ou le tar | Paquet `mpv` | `yay` | Non | Plus tard, si besoin |
| Snap | Ubuntu | snapcraft | — | Auto | Oui | Non recommandé (confinement strict, démarrage plus lent) |

Comme pour le `.msi`, ces paquets restent pour **usage personnel uniquement** (choix de licence UPL déjà pris) : publication dans les Releases privées, jamais sur Flathub ni dans un dépôt public.

```mermaid
flowchart TD
  A[gradle :app:createReleaseDistributable<br/>ubuntu-latest] --> B[AppCDS training run<br/>sous xvfb-run]
  B --> C[ajout libmpv.so.2 + ffmpeg]
  C --> D[appimagetool → Echo-Desktop-x86_64.AppImage]
  A --> E[packageReleaseDeb / packageReleaseRpm]
  C --> F[flatpak-builder → .flatpak]
  D & E & F --> G[smoke test xvfb + SHA-256]
  G --> H[GitHub Release privée]
```

## 5. Compatibilité des extensions

| Point | Analyse | Risque |
|---|---|---|
| Format `.eapk` → JVM | Conversion dex → JVM en pur Java : indépendante de l'OS | Nul |
| Drapeaux JVM (`-XX:-BytecodeVerificationRemote`) | Identiques sur HotSpot Linux | Nul |
| Chemins (`filesDir`, `cacheDir`) | Fournis par `AppPaths` : déjà XDG | Nul |
| Bibliothèques natives Android dans l'eapk | Déjà réécrites par le shim (`NativeBridge`) ; ffmpeg-kit → processus `ffmpeg` | Faible |
| Extensions de Yanis (Unified, Deezer, Spotify, YouTube Music, EchoDown) | Le job CI de compatibilité (33 extensions) tourne **déjà sur Ubuntu** : elles se chargent et passent les tests de recherche | Faible |
| Connexions web (Spotify, YouTube…) | JCEF Linux ; à tester en vrai sur une session Wayland | Moyen |

## 6. Effort estimé

| Lot | Contenu | Effort (j de travail) |
|---|---|---|
| L1 – Socle | `platform-linux` (autostart, protocole, MIME, chemins XDG), libmpv/ffmpeg Linux, désactivation propre des fonctions Windows | 2,5 |
| L2 – AppImage + CI | job ubuntu, AppCDS Linux, AppImage, smoke test `xvfb-run`, Release | 2 |
| L3 – Intégration bureau | MPRIS, Secret Service, zone de notification (SNI), barre de titre | 4,5 |
| L4 – Flatpak | manifeste, libmpv, ffmpeg, JCEF dans le bac à sable | 2 |
| L5 – deb/rpm (option) | jpackage + dépendances par distro | 1 |
| L6 – Tests utilisateur | Ubuntu 24.04 GNOME Wayland, Fedora KDE, Arch ; mise à jour `TESTS.md` | 1,5 |
| **Total** | | **≈ 13,5 j** (≈ 8 j pour une première version AppImage utilisable : L1 + L2 + MPRIS + L6) |

Le travail d'abstraction (interface `Platform` avec une implémentation Windows et une Linux) profite aussi à la version Windows : SMTC (D7) et MPRIS partagent la même interface « contrôles média ».

## 7. Risques

| Risque | Probabilité | Impact | Parade |
|---|---|---|---|
| Texte flou en mise à l'échelle fractionnaire sous XWayland | Élevée (GNOME) | Moyen | Documenter l'option GNOME `xwayland-native-scaling` ; suivre le Wayland natif JBR |
| Pas de zone de notification sous GNOME | Élevée | Moyen | StatusNotifierItem (D-Bus) ; si absent, fermer = quitter |
| JCEF dans Flatpak / Wayland | Moyenne | Élevé (logins) | Commencer par AppImage ; JCEF via XWayland |
| Versions de libmpv/glibc différentes selon les distros | Moyenne | Moyen | Embarquer libmpv dans l'AppImage, construire sur la plus ancienne Ubuntu LTS supportée |
| Pas de machine Linux pour tester comme un utilisateur | Élevée | Moyen | `xvfb-run` dans le CI + tests manuels de Yanis ; plus tard, VM WSL2/WSLg sur son PC |
| Dispersion de l'effort avant la fin du lot Windows (échéance 20/12) | Moyenne | Élevé | Démarrer Linux **après** la v0.1.0 Windows |

## 8. Recommandation

**GO**, mais en deuxième temps, après la livraison Windows :

1. **Préparer sans risque maintenant** : extraire une interface `Platform` (autostart, protocole, clé, contrôles média, barre de titre) dont `platform-windows` est l'implémentation ; aucun changement visible sous Windows.
2. **Version 1 Linux = AppImage** (≈ 8 j) : un seul fichier qui marche sur toutes les distros que Yanis utilise, avec libmpv embarqué, MPRIS et les extensions.
3. **Ensuite Flatpak** pour une intégration plus propre et les mises à jour ; `.deb`/`.rpm` seulement si le besoin apparaît.
4. Les trois dégradations (icône animée, barre de titre sombre selon le bureau, zone de notification sous GNOME) sont **acceptables** et seront signalées dans `FEATURES.md` avec le statut « 🔁 adapté ».

## Sources

- [JetBrains : Wayland par défaut dans les IDE 2026.1](https://blog.jetbrains.com/platform/2026/02/wayland-by-default-in-2026-1-eap/)
- [Compose Multiplatform : distributions natives](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html)
- [jpackage : vue d'ensemble (JDK 25)](https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html)
