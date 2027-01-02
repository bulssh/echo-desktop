# Inventaire des fonctionnalités — Echo Android → Echo Desktop (Windows)

Source analysée : `brahmkshatriya/echo`, branche `main` (commit `f210820`, identique au fork `itsmechinmoy/echo-nightly`).
La branche amont `compose` (réécriture Kotlin/Native multiplateforme, en cours) a aussi été étudiée : elle ne contient pas encore de système d'extensions.

## Légende des statuts

| Statut | Signification |
|---|---|
| ⬜ À faire | Pas encore porté |
| 🟨 Fait | Implémenté, pas encore validé en scénario utilisateur |
| ✅ Testé | Validé en scénario utilisateur (voir `TESTS.md`) |
| 🔁 Adapté | Impossible à l'identique : équivalent Desktop le plus fidèle (détaillé dans la colonne « Équivalent Desktop ») |
| ⛔ Non portable | Sans équivalent sur Windows (raison donnée) |

Exigences du projet : **toutes les fonctionnalités sont requises**. Extensions de test de compatibilité (non fournies dans le dépôt) : Unified (intégrée), Deezer, Spotify, YouTube Music, EchoDown. Exigence en plus : **navigation au trackpad** soignée.

---

## A. Coquille de l'application et navigation

| # | Fonctionnalité | Description Android | Dépendance Android | Équivalent Desktop | Statut |
|---|---|---|---|---|---|
| A1 | Fenêtre unique + lecteur intégré | Activité unique, lecteur en panneau inférieur repliable | AppCompat, BottomSheet | Fenêtre Compose, mini-lecteur en bas + lecteur plein écran / panneau latéral | 🟨 |
| A2 | Navigation Accueil / Recherche / Bibliothèque | Barre du bas ou rail latéral (paysage) | NavigationRail | Rail latéral (fenêtre large) / barre (fenêtre étroite) | 🟨 |
| A3 | Flux d'accueil | `HomeFeedClient` + en-tête sélecteur d'extension | — | Identique | 🟨 |
| A4 | Recherche | Suggestions rapides, historique par extension, suppression, aperçu | — | Identique (une recherche récente ou toutes s'effacent), + raccourci `Ctrl+K` / `Ctrl+F` | 🟨 |
| A5 | Bibliothèque | Onglets, tri, création de playlist | — | Identique | 🟨 |
| A6 | Moteur de flux générique | Onglets, rangées de boutons, pagination, grille/liste, rafraîchir | Paging3, SwipeRefresh | Pagination Compose, listes longues dépliables, rafraîchir par bouton ou `F5` | 🟨 |
| A7 | Tri des flux | Titre, sous-titre, durée, date, date d'ajout, artistes, albums, nb pistes, inversé | — | Identique | 🟨 |
| A8 | Sélecteur d'extension musicale | Mémorise la dernière extension | — | Identique | 🟨 |
| A9 | Panneau Réglages global | Lecteur, Apparence, Autres, Téléchargements, Extensions, langue, liens | BottomSheet | Écran Réglages avec sections | 🟨 |
| A10 | Messages (snackbar) avec action | `MessageFlowProvider` | Snackbar | Snackbar Compose | 🟨 |
| A11 | Écran d'erreur détaillé | Titres lisibles (pas d'internet, extension périmée, connexion requise…) + trace | — | Identique, trace copiable | 🟨 |
| A12 | Partage de rapport d'erreur | Envoi de la trace sur paste.rs | OkHttp | Copie dans le presse-papiers par défaut ; envoi en ligne sur action explicite seulement (vie privée) | 🔁 |
| A13 | Actions « Se connecter / Se reconnecter » depuis une erreur | — | — | Identique | 🟨 |
| A14 | Transitions animées entre écrans | Container transform | Material | Transitions Compose | 🟨 |
| A15 | Retour prédictif | Geste retour animé | Android 14 | Bouton retour, `Alt+←`, bouton souris 4, balayage 2 doigts trackpad | 🔁 |
| A16 | Barre de défilement rapide | Option `scroll_bar` | lib fastscroll | Barre de défilement Compose (toujours dispo) | 🔁 |
| A17 | Animations de défilement | Option | — | Identique | 🟨 |
| A18 | Mise en page adaptative | Insets, paysage | Window insets | Fenêtre redimensionnable, mises en page compacte/large | 🔁 |
| A19 | Images de couverture | Cache mémoire + disque 100 Mo, flou, recadrage | Coil | Coil 3 (multiplateforme) | 🟨 |
| A20 | **Navigation trackpad / souris / clavier** | (absent sur Android) | — | Défilement fluide, balayages, zoom pincé sur pochettes, raccourcis clavier, focus visible (fait : balayage 2 doigts = précédent/suivant, boutons latéraux souris, raccourcis clavier, glisser-déposer de la file) | 🟨 |

## B. Pages média

| # | Fonctionnalité | Description | Équivalent Desktop | Statut |
|---|---|---|---|---|
| B1 | Page média unifiée | Album, Artiste, Playlist, Piste, Radio, Utilisateur : pochette, métadonnées, compteurs, types (EP, Single…) | Identique | 🟨 |
| B2 | Onglets de détails | Liste des pistes, « Plus de… » | Identique | 🟨 |
| B3 | Boutons d'en-tête | Lire, Aléatoire, Radio, Suivre, Enregistrer, J'aime, Masquer | Identique | 🟨 |
| B4 | Menu « Plus » (appui long) | Lire, Ajouter ensuite / à la file, Radio, J'aime, Suivre, Enregistrer, Masquer, Partager, Télécharger, Supprimer le téléchargement, Ajouter à une playlist, Éditer / Supprimer playlist, Retirer | Clic droit ou bouton « … » ; J'aime, Enregistrer et Masquer indiquent l'état actuel | 🟨 |
| B5 | Partager | Lien via `ShareClient` | Copie du lien dans le presse-papiers | 🟨 |
| B6 | Créer une playlist | `PlaylistEditClient.createPlaylist` | Identique | 🟨 |
| B7 | Supprimer une playlist (confirmation) | — | Identique | 🟨 |
| B8 | Éditer une playlist | Nom, description, réordonner par glisser, retirer, annuler, couverture, confidentialité | Identique (dont playlist privée ou publique), déplacement par menu, sélecteur de fichier Windows pour la couverture | 🟨 |
| B9 | Ajouter des pistes depuis l'éditeur | Recherche intégrée | Identique | 🟨 |
| B10 | Ajouter à des playlists (multi-sélection) | — | Identique | 🟨 |
| B11 | Chapitres | Liste + saut | Identique | 🟨 |

## C. Interface du lecteur

| # | Fonctionnalité | Description | Équivalent Desktop | Statut |
|---|---|---|---|---|
| C1 | Mini-lecteur ↔ lecteur complet | Panneau repliable | Barre de lecture fixe + vue plein écran | 🟨 |
| C2 | Contrôles | Barre de progression avec tampon, lecture/pause, suivant/précédent, aléatoire, répétition (off/tout/un), J'aime, Plus | Identique + molette sur volume/position | 🟨 |
| C3 | Carrousel de pochettes | Balayage pour changer de piste | Balayage horizontal trackpad / flèches | 🟨 |
| C4 | Double-tap pour avancer/reculer | Geste | Double-clic + `←`/`→` | 🔁 |
| C5 | Couleurs dynamiques du lecteur | Palette extraite de la pochette | Identique (extraction de palette maison) | 🟨 |
| C6 | Thème d'application suivant la pochette | `player_app_color` | Identique | 🟨 |
| C7 | Fond flou + Ken Burns | Option `show_background` | Identique (flou Skia) | 🟨 |
| C8 | Vidéo / fond vidéo | `Streamable` vidéo | Rendu vidéo du moteur (libmpv) dans la fenêtre | 🟨 |
| C9 | « Lecture depuis… » | Lien vers le contexte, clic artiste | Identique | 🟨 |
| C10 | File d'attente | Réordonner, retirer, vider, sauter | Glisser-déposer, `Suppr` | 🟨 |
| C11 | Paroles | Synchronisées et statiques, défilement auto, choix et recherche d'extension de paroles | Identique ; le bouton loupe de l'onglet Paroles permet d'en choisir d'autres | 🟨 |
| C12 | Infos piste | Détails + flux associé | Identique | 🟨 |
| C13 | Onglets File / Paroles / Infos | Mémorise le dernier onglet | Panneau latéral à onglets | 🟨 |
| C14 | Choix qualité / source | Serveur, pistes audio/vidéo, fond, sous-titres, codec, débit | Identique | 🟨 |
| C15 | Sous-titres | — | Identique | 🟨 |
| C16 | Minuterie de sommeil | 15/30/45/60/120 min, fin de piste, heure précise | 15/30/45/60/90/120 min, fin de piste ou heure précise | 🟨 |
| C17 | Effets audio | Vitesse 0,1×–64×, hauteur liée, bass boost, égaliseur système, par piste ou global | Vitesse de 0,25× à 3× et hauteur, égaliseur 10 bandes et paramétrique, basses, via filtres libmpv ; vitesse, hauteur et basses réglables pour un seul titre (menu du titre) | 🟨 |

## D. Moteur de lecture

| # | Fonctionnalité | Description | Dépendance Android | Équivalent Desktop | Statut |
|---|---|---|---|---|---|
| D1 | Service de lecture en arrière-plan | MediaLibraryService | Media3 | Moteur dans le processus ; continue fenêtre réduite / zone de notification | 🟨 |
| D2 | Moteur audio | ExoPlayer | Media3 | **libmpv** (HTTP, HLS, DASH, en-têtes, vidéo, filtres audio) | 🟨 |
| D3 | Saut des silences | `skip_silence` | SilenceSkippingAudioProcessor | Filtre `silenceremove` libmpv | 🟨 |
| D4 | Déchargement audio (offload) | Économie batterie | AudioOffload | Sans objet sur PC : option masquée | ⛔ Sans objet sur PC (pas de DSP d'offload) |
| D5 | Focus audio | Pause / reprise sur perte transitoire | AudioFocus | Windows ne gère pas de focus audio entre applis ; la sortie audio est libérée 2 s après une pause (bascule des écouteurs Bluetooth Multipoint) | 🔁 |
| D6 | Pause au débranchement du casque | Becoming noisy | — | Pause quand la sortie utilisée disparaît (écouteurs débranchés, Bluetooth coupé), réglable. Un PC qui garde la même sortie pour la prise casque et les haut-parleurs ne le signale pas | 🟨 |
| D7 | Notification média + écran verrouillé | MediaSession | Media3 | **Contrôles média Windows (SMTC)** : overlay volume, écran verrouillé, touches multimédia | 🟨 |
| D8 | Boutons J'aime / Répétition dans la notification | — | — | Précédent, lecture, suivant, J'aime et Répéter sous la miniature de la barre des tâches (et dans le mini-lecteur) | 🔁 |
| D9 | Repli si service non démarrable | — | Android 12+ | Sans objet | ⛔ Sans objet |
| D10 | Ouverture du lecteur depuis la notification | PendingIntent | — | Clic sur SMTC / icône de la zone de notification | 🔁 |
| D11 | Commandes de session personnalisées | J'aime, répétition, radio, minuterie… | Media3 | API interne + touches multimédia | 🔁 |
| D12 | Note « pouce » | ThumbRating | — | Via bouton J'aime | 🔁 |
| D13 | Boutons matériels / Bluetooth | MEDIA_BUTTON | — | Touches multimédia du clavier et casques via SMTC | 🟨 |
| D14 | Pipeline de flux | Résolution des `Streamable` (HTTP, DASH/HLS, brut, fusion audio+vidéo, sous-titres) + cache | Media3 DataSource | Proxy HTTP local (127.0.0.1, jeton) qui sert les flux bruts et ajoute les en-têtes ; libmpv lit l'URL locale ; cache disque | 🟨 |
| D15 | Qualité de flux | Haute / moyenne / basse, + réglage réseau non limité, + par extension | Connectivity | Identique ; connexion limitée lue auprès de Windows toutes les minutes | 🟨 |
| D16 | Cache de lecture | 200–1000 Mo, LRU | SimpleCache | Identique (`StreamCache`) : 250 à 2 000 Mo ou désactivé, les titres écoutés depuis le plus longtemps partent en premier. Titres progressifs seulement : ni HLS/DASH, ni radio, ni vidéo. Les pochettes ont leur propre cache | 🟨 |
| D17 | Priorité aux fichiers téléchargés | — | — | Identique | 🟨 |
| D18 | Persistance de la file et reprise | `keep_queue` | Media3 | Identique (sauvegarde atomique sur disque) | 🟨 |
| D19 | Aléatoire (ordre d'origine conservé) | ShufflePlayer | — | Identique | 🟨 |
| D20 | Répétition off / tout / un | — | — | Tout : la file tourne en boucle. Un (« 1 ») : le titre est rejoué une fois, puis la lecture continue | 🟨 |
| D21 | Radio / lecture auto en fin de file | `auto_start_radio` | — | Identique | 🟨 |
| D22 | Reprise sur erreur | 1 réessai puis saut, max 3 erreurs identiques | — | Identique | 🟨 |
| D23 | Trackers (scrobbling) | Changement de piste, lecture/pause, « marquer comme écouté » | — | Identique | 🟨 |
| D24 | Fermer le lecteur à la fermeture | `close_player` | onTaskRemoved | « Fermer la fenêtre = quitter » ou « réduire dans la zone de notification » | 🔁 |
| D25 | Pochette pour notification | BitmapLoader | — | Pochette dans SMTC | 🔁 |
| D26 | Android Auto / Automotive | Arborescence de navigation, recherche vocale | Android Auto | Aucun équivalent sur PC Windows | ⛔ Android Auto n'existe que sur Android |
| D27 | Lecteur de musique système (intents) | MEDIA_PLAY_FROM_SEARCH, APP_MUSIC | Intents | Association du protocole `echo://` et des fichiers `.eapk`, fichiers déposés sur la fenêtre | 🟨 |

## E. Téléchargements

| # | Fonctionnalité | Description | Dépendance Android | Équivalent Desktop | Statut |
|---|---|---|---|---|---|
| E1 | Gestionnaire de téléchargements | Ajouter piste / album / playlist / radio, annuler, relancer, tout annuler, supprimer | WorkManager | File de tâches coroutines persistée en base | 🟨 |
| E2 | Travail en arrière-plan + notification de progression | Contraintes réseau et stockage | WorkManager | Progression dans l'écran Téléchargements ; espace disque vérifié avant d'écrire (200 Mo gardés libres) ; barre de progression sur l'icône de la barre des tâches | 🟨 |
| E3 | Pipeline par piste | Chargement → Téléchargement → Fusion → Tags → Ajout à Unified | — | Identique | 🟨 |
| E4 | Limite de concurrence | `concurrentDownloads` | — | Identique | 🟨 |
| E5 | Notification de fin avec pochette | — | Notification | Message dans l'application à la fin de la série, et notification Windows si Echo n'est pas au premier plan (sans pochette) | 🔁 |
| E6 | Journal d'erreurs par tâche | — | — | Identique (dans `%LOCALAPPDATA%`) | 🟨 |
| E7 | Base des téléchargements | Room | Room | SQLite (SQLDelight ou Room KMP) | 🟨 |
| E8 | Extension de téléchargement (MISC, ex. EchoDown) | `DownloadClient` | — | Identique ; **EchoDown** : `ffmpeg-kit` Android remplacé par un `ffmpeg.exe` fourni par l'utilisateur ou téléchargé à la demande (voir ADR) | 🟨 |
| E9 | Écran Téléchargements | — | — | Identique | 🟨 |
| E10 | Téléchargements lisibles hors ligne via Unified | — | — | Identique | 🟨 |

## F. Système d'extensions

| # | Fonctionnalité | Description | Dépendance Android | Équivalent Desktop | Statut |
|---|---|---|---|---|---|
| F1 | Types : Musique, Tracker, Paroles, Divers | `uses-feature` du manifeste | — | Identique | 🟨 |
| F2 | Extensions installées comme applis Android | `AppRepository`, PackageManager | PackageManager | **Non portable** : pas d'applis Android sur Windows. Remplacé par l'import de fichiers `.eapk` | ⛔→🔁 |
| F3 | Extensions fichiers (`.eapk`) | Dossier `extensions/` | — | Dossier `%LOCALAPPDATA%\Echo\extensions` | 🟨 |
| F4 | Chargement du code (DexClassLoader) | Bytecode Dalvik | Dalvik | **Conversion dex → bytecode JVM** à l'installation (dex2jar), chargement isolé par `URLClassLoader` + couche de compatibilité Android minimale (`Application`, `ActivityThread`, `Environment`, `LruCache`…) | 🟨 |
| F5 | Lecture du manifeste | id, nom, version, auteur, icône, URL de mise à jour, classe | PackageManager | Analyseur maison du manifeste binaire (AXML) | 🟨 |
| F6 | Installation depuis fichier, lien, code court, liste de dépôt | Sélecteur de fichiers, `v.gd/<code>` | PackageInstaller | Sélecteur de fichiers Windows, glisser-déposer, lien / code court, listes de dépôt | 🟨 |
| F7 | Liste de dépôt d'extensions (JSON) | Tout sélectionner, état « installé » | — | Identique | 🟨 |
| F8 | Fenêtre de confirmation d'installation | Nom, auteur, type, version | — | Identique + empreinte SHA-256 ; la désinstallation demande aussi confirmation | 🟨 |
| F9 | Liens supportés (ouvrir par défaut) | ApkLinkParser | App links | Liens interceptés via le protocole `echo://` et le collage d'URL | 🔁 |
| F10 | Ouvrir un `.eapk` depuis l'explorateur | ExtensionOpenerActivity | Intents | Association de fichier `.eapk` dans l'installateur | 🟨 |
| F11 | Mise à jour auto des extensions (toutes les 2 h) | GitHub releases / updateUrl | — | Identique | 🟨 |
| F12 | Vérification manuelle par extension | — | — | Identique | 🟨 |
| F13 | Désinstaller une extension | ACTION_DELETE | — | Suppression du fichier + données associées | 🟨 |
| F14 | Gestion : onglets par type, activer/désactiver, priorité par glisser | Room + prefs | — | Identique | 🟨 |
| F15 | Page d'une extension + réglages dynamiques | Catégorie, interrupteur, curseur, liste, choix multiple, texte, action ; export/import JSON | — | Identique | 🟨 |
| F16 | Composants de préférences personnalisés | Sélecteur de couleur… | Pikolo | Composants Compose | 🔁 |
| F17 | Connexion multi-comptes | Liste d'utilisateurs, changement, déconnexion, mode incognito | Room | Identique ; **identifiants chiffrés (DPAPI Windows)** | 🟨 |
| F18 | Connexion par WebView | Interception requêtes / cookies / en-têtes | WebView | Navigateur intégré **JCEF (Chromium)**, téléchargé au premier besoin | 🟨 |
| F19 | Connexion par formulaire | E-mail, mot de passe, nombre, URL, texte + validation | — | Identique | 🟨 |
| F20 | `WebViewClientProvider` pour extensions | Requêtes headless / visibles | WebView | JCEF headless / fenêtre | 🟨 |
| F21 | Contournement nom de paquet Chromium | Hack WebView | WebView | Sans objet avec JCEF | ⛔ Sans objet |
| F22 | Injection de fournisseurs | Métadonnées, messages, réglages, WebView, réseau, listes d'extensions | — | Identique | 🟨 |
| F23 | Cycle de vie (`onInitialize`, `onExtensionSelected`) | — | — | Identique | 🟨 |
| F24 | Cache et préférences par extension | — | SharedPreferences | Fichiers JSON par extension | 🟨 |
| F25 | Raccourcis d'application par extension | `echo://music/<id>` | ShortcutManager | Clic droit sur l'icône de la barre des tâches : une entrée par source active | 🔁 |
| F26 | **Isolation des extensions** | (aucune sur Android hors processus) | — | Chargeur de classes isolé, liste blanche de paquets partagés, dossier de données dédié, journalisation des erreurs ; voir ADR | 🟨 |
| F27 | Extensions du premier lancement | Absent de l'original | — | Liste de `app.json` téléchargée chez les auteurs, une seule fois par extension | 🟨 |

## G. Extensions intégrées

| # | Fonctionnalité | Description | Dépendance Android | Équivalent Desktop | Statut |
|---|---|---|---|---|---|
| G1 | Extension Hors ligne (bibliothèque locale) | Accueil, recherche, bibliothèque, pages, radio, J'aime, playlists, filtres (durée min, dossiers exclus, mots-clés, séparateurs d'artistes), arborescence de dossiers | MediaStore | Dossiers choisis (par défaut `Musique`), tags lus par jaudiotagger ; fichiers et réglages modifiés pris en compte sans redémarrer ; playlists et J'aime tenus par Echo (`PlaylistStore`) | 🟨 |
| G2 | Extension Unified | Agrège toutes les extensions musicales, onglets par extension, bibliothèque locale, playlists, téléchargements | Room | Playlists mélangeant les services et J'aime tenus par Echo (`PlaylistStore`) ; « Enregistrer » pour tous les services ; une playlist par album ou playlist téléchargé | 🟨 |
| G3 | Extensions de test | Désactivées en production | — | Utilisées uniquement dans les tests automatisés | 🟨 |
| G4 | Repli sur la première extension activée | — | — | Identique | 🟨 |
| G5 | Bases de données | extension-db, download-db, Unified | Room | Fichiers JSON écrits de façon atomique (un par playlist) | 🔁 |
| G6 | Serveur Plex (ajout Desktop) | Bibliothèques musicales d'un Plex Media Server, comme l'extension Jellyfin | — (aucune extension Echo Plex n'existe) | Extension Echo dédiée, module `plex-extension`, livrée à part en `.eapk` (jamais dans le `.msi`), voir `docs/PLEX.md` | 🟨 |
| G7 | Favoris et recherche des sources sans « J'aime » (ajout Desktop) | Radio Browser et autres sources de radios : retrouver une station sans reparcourir les catégories | — (aucun équivalent) | Favoris tenus par Echo (`Favourites`, un fichier chiffré par source) ; champ de recherche dans l'accueil et les longues listes (`ShelfFilter`, puis recherche de l'extension). Aucune parole proposée pendant une station (`PlayerUiState.isStation`) | 🟨 |
| G8 | Titre en cours d'une station (ajout Desktop) | Savoir ce que passe une radio et le retrouver | — (aucun équivalent) | Titres ICY et tags Ogg lus par libmpv (`AudioEngine.streamTitle`), aussi à travers le relais local ; découpage dans `OnAirSong`, 500 derniers titres dans `HeardSongs`. Pochette et recherche par le service de musique installé, Deezer d'abord. Aucune reconnaissance audio : une station muette garde son nom | 🟨 |
| G9 | Sous-titres en direct des radios (ajout Desktop) | Lire ce qui se dit sur une station, et le traduire | — (aucun équivalent) | Onglet « Sous-titres » du lecteur radio, style Material 3, Windows seulement. Transcription et traduction sur l'ordinateur (`StationCaptions`, `LiveCaptions`), langues téléchargées à la demande, voir `docs/SOUS-TITRES.md` | 🟨 |

## H. Réglages

| # | Clé(s) | Description | Équivalent Desktop | Statut |
|---|---|---|---|---|
| H1 | `theme` | Clair / sombre / système | Identique (suit le thème Windows) | 🟨 |
| H2 | `custom_theme`, `color` | Couleur d'accent personnalisée | Identique : palette, code couleur ou couleur de Windows | 🟨 |
| H2b | `app_style` (ajout Desktop) | Style Light ou Material 3, avec son icône | — ; appliqué au redémarrage | 🟨 |
| H3 | `amoled` | Noir pur | Identique | 🟨 |
| H4 | `navbar_gradient`, `bg_gradient` | Dégradés | `bg_gradient` porté ; `navbar_gradient` sans objet (pas de barre du bas) | 🟨 |
| H5 | `dynamic_player` | Couleurs dynamiques | Identique | 🟨 |
| H6 | `big_cover` | Grande pochette | Identique | 🟨 |
| H7 | `scroll_bar`, `show_background` | Barre de défilement, fond | Identique | 🟨 |
| H8 | `back_anim`, `animations`, `shared_element` | Animations | Identique (back_anim → animation de retour) | 🟨 |
| H9 | `audio_fx` | Effets audio | Identique (voir C17) | 🟨 |
| H10 | `stream_quality`, `unmetered_stream_quality` | Qualité | Identique | 🟨 |
| H11 | `keep_queue`, `close_player`, `skip_silence`, `auto_start_radio` | Comportement | Identique | 🟨 |
| H12 | `offload` | Déchargement audio | Sans objet (voir D4) | ⛔ |
| H13 | `cache_size` | Taille du cache | Identique | 🔁 |
| H14 | `check_for_updates` | Mises à jour app + extensions | Identique | 🟨 |
| H15 | `export`, `import` | Export / import des réglages JSON | Identique (sans données sensibles) | 🟨 |
| H16 | `language` | 37 langues + système | Anglais, français et 43 autres langues + système, choisies dans un menu : toutes celles d'Echo Android, et 8 de plus ; arabe, hébreu et persan de droite à gauche | 🟨 |
| H17 | Préférences internes | `sleep_timer`, `last_extension`, `priority_<type>`, `search_history`, `last_lyrics_client`, `player_app_color` | Identique | 🟨 |

## I. Niveau application / système

| # | Fonctionnalité | Description | Dépendance Android | Équivalent Desktop | Statut |
|---|---|---|---|---|---|
| I1 | Liens profonds `echo://` | Extension, pages média | Intents | Protocole `echo://` enregistré par l'installateur (par utilisateur) | 🟨 |
| I2 | Ouvrir un fichier | `file://`, `content://` | Intents | Argument de ligne de commande + instance unique | 🟨 |
| I3 | Gestion des nouveaux intents | singleTop | — | Instance unique : un 2ᵉ lancement transmet ses arguments à la fenêtre existante | 🟨 |
| I4 | Permissions à l'exécution | Notifications, audio, stockage | Runtime perms | Pas de permissions sur Windows ; dossiers choisis explicitement par l'utilisateur | 🟨 |
| I5 | Mise à jour de l'application | GitHub releases / nightly | PackageInstaller | Rien dans l'application : la nouvelle version s'installe avec le `.msi` | ⬜ |
| I6 | Version / architecture copiables | — | — | Identique | 🟨 |
| I7 | Widgets d'écran d'accueil (3 formats) | Pochette, titre, contrôles, J'aime, répétition | AppWidget | Pas de widgets d'écran d'accueil sur Windows : **mini-lecteur compact « toujours au premier plan »** + contrôles SMTC + boutons de miniature | 🟨 |
| I8 | Traductions (38 dossiers) | — | — | Un fichier par langue (`app/src/main/resources/i18n`), écrit pour cette application ; pas de relecture par des locuteurs natifs. Liste comparée avec le projet amont : rien ne manque | 🔁 |
| I9 | Rapports de plantage | Firebase Crashlytics (optionnel à la compilation) | Firebase | **Aucune télémétrie** ; journaux locaux dans `%LOCALAPPDATA%\Echo\logs` | 🟨 |
| I10 | Gestion des caches | Lecture, images, APK temporaires | — | Identique + bouton « Vider le cache » | 🟨 |
| I11 | Injection de dépendances | Koin | — | Koin (multiplateforme) | 🟨 |
| I12 | FileProvider | Partage de fichiers | — | Sans objet | ⛔ Sans objet |
| I13 | Interface edge-to-edge, Material 3, couleurs dynamiques | — | — | Material 3 Compose, couleur d'accent Windows | 🟨 |
| I14 | Détection de capture d'écran | Permission déclarée, non utilisée | — | Sans objet | ⛔ Non utilisée par l'original |
| I15 | Mode économie d'énergie (ajout desktop) | — | — | Réglages > Énergie et performances : Désactivé / Toujours / Automatique (batterie ou économiseur Windows). Mode efficacité Windows (EcoQoS), vinyle et icône immobiles, visualiseur 10 i/s, pas de transitions ; badge vert « eco » en haut | 🟨 |
| I16 | Moniteur de ressources (ajout desktop) | — | — | Barre du haut : mini-graphe CPU + CPU % + RAM ; au clic : processeur (fils les plus actifs), mémoire (Windows + JVM), réseau, disque, lecture, énergie, coût du moniteur | 🟨 |

## J. Compatibilité des extensions tierces ciblées

| Extension | Cœur | Partie Android | Particularités | Équivalent Desktop |
|---|---|---|---|---|
| Unified | Intégrée à l'app | — | — | Portée telle quelle |
| Deezer (`deezerall`) | Kotlin/JVM pur | `Opener` (activité de liens) | Connexion WebView + formulaire | JCEF ; liens via `echo://` |
| Spotify | Kotlin/JVM pur | `ADSpotifyExtension` : `filesDir`, flux Widevine activés | Flux MP4 protégés **Widevine** | Couche `Application` fournie ; flux Widevine **non lisibles** (pas de CDM utilisable hors navigateur) → l'extension est configurée pour ne proposer que les flux non-Widevine (comportement de son mode JVM par défaut) |
| YouTube Music | Kotlin/JVM pur | — | — | Directement compatible après conversion dex |
| EchoDown | Kotlin/JVM pur | `AndroidED` : `cacheDir`, `Environment`, `BitmapFactory`, **ffmpeg-kit** (bibliothèques natives Android) | Fusion et tags via FFmpeg | Couche de compatibilité `Application`/`Environment`, remplacement de `ffmpeg-kit` par un adaptateur `ffmpeg.exe` ; dossier de sortie `Musique\Echo` |
| Jellyfin | Kotlin/JVM pur (extension tierce, dépôt GitLab) | — | Connexion par formulaire (adresse, utilisateur, mot de passe) | Chargée comme les autres extensions |
| Plex | Extension développée ici (`plex-extension`) | — | Connexion compte Plex ou adresse + jeton | `.eapk` séparé à installer depuis l'écran Extensions |
