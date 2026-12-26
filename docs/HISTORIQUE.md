# Historique du développement

Archive : une section par chantier, la plus récente en haut, avec les constats, les causes, les mesures et les pistes écartées. Les mentions « à faire » et « à vérifier » valent à la date de la section. L'état actuel et la suite sont dans [PROGRESS.md](PROGRESS.md).

## Point d'étape : image de démarrage animée

- **Principe** : le lanceur montre aussitôt le point du logo (`splash.png`, transparent). `StartupSplash` le prend en main dès qu'Echo tourne : verre dépoli, puis logo « Fleur » (vinyle qui tourne dans le style Light). La fenêtre n'attend jamais l'animation, qui recommence si le démarrage dure.
- **Flou** : une copie de l'écran réduite à 48 × 48 pixels, floutée, assombrie selon sa clarté, puis étirée par Windows. C'est une image fixe : une vidéo derrière la vitre n'y bouge pas. Elle reste en mémoire et n'est ni gardée ni journalisée.
- **Écarté** : dessiner avec Java (`SplashScreen.createGraphics`). AWT n'est prêt qu'environ 0,1 s avant la fenêtre, et l'ouverture prenait 0,1 à 0,2 s de plus. `SplashCanvas` dessine donc avec GDI+ dans la fenêtre du lanceur.
- **JNA** écrivait sa bibliothèque dans un fichier temporaire à chaque lancement (environ 0,2 s sur la machine de la CI) : elle est maintenant livrée à côté de libmpv.
- **Mesures** (CI, 14 lancements de chaque dans le même job, avec l'archive) : premier affichage médian 744 ms avec l'animation, 715 ms sans.
- **Blocage de `startupClasses`** : la sortie d'Echo allait dans celle de Gradle, que rien ne lit en arrière-plan. Une fois le tube plein, l'application attendait sans fin à la ligne suivante. La sortie va dans `build/startup-training.log`.

## Point d'étape : lot de la version 0.4.0

- **Cache de lecture** (`StreamCache`, `StreamProxy`), comme sur Android. Un flux est découpé en morceaux de 1 Mo ; seuls ceux qui manquent sont demandés à la source, même après une avance dans le titre. La clé est le titre, le serveur et la qualité, pas l'adresse, qui expire. Le flux est oublié s'il ne se lit pas, ou si sa taille a changé à la source.
- **Limites** : l'extension est toujours interrogée avant la lecture, donc le cache évite le téléchargement mais ne permet pas l'écoute hors connexion. Ni HLS/DASH, ni radio, ni vidéo, ni titre sans durée connue.
- **Conséquence** : les flux gardés passent tous par le relais local et par OkHttp, y compris ceux que le moteur ouvrait lui-même. À surveiller avec chaque service.
- **Barre des tâches** : `WindowsTaskbarProgress`, au plus deux mises à jour par seconde.
- **Notification** de fin de série par l'icône de la zone de notification : rien si cette icône est désactivée.

## Point d'étape : défauts vus à l'écran sur la dev.141 et la dev.150

- **Raccourcis de la fenêtre sans effet** (`Alt`+flèches, mais aussi `F5` et `Ctrl+K`). Compose garde pour toujours le gestionnaire de touches donné à la création de la fenêtre. Depuis que la fenêtre est créée pendant la préparation des services, ce gestionnaire ne les voyait jamais. `latestKeyHandler` lui fait lire l'état du moment. `WindowsKeysTest` appuie sur de vraies touches sous Windows.
- **« Invalid memory access » à chaque clic sous la miniature** : le clic était transmis à la fenêtre Java, qui le prend pour un de ses menus. Il s'arrête maintenant dans `WindowsThumbButtons` ; `WindowsTaskbarTest` envoie un vrai clic.
- **« Précédent » : pas un défaut.** Au moment des trois appuis, la lecture avait dépassé 3 secondes (3,1 s, 10,4 s et 6,3 s) : le titre reprend au début, comme sur Android. Un second appui dans les 3 secondes revient au titre précédent.
- **Pause à la fermeture : pas un défaut.** C'est le réglage « Arrêter à la fermeture de la fenêtre », actif par défaut.
- **Icône** : jusqu'à 64 px, contour clair et centre plein (`VinylArt`, `tools/vinyl_icon.py`).
- **Erreurs internes d'une extension** : « X a rencontré une erreur interne » au lieu du texte technique de Java, qui reste dans le journal.

## Point d'étape : Unified complété

- **Enregistrer** : titres, albums, artistes, playlists de n'importe quel service, gardés dans Unified (`SavedItems`), comme sur Android.
- **Téléchargements** : un album ou une playlist téléchargé devient une playlist d'Unified, dans l'ordre d'origine, sans défaire ce que l'utilisateur y change. Un titre téléchargé seul n'en crée pas, comme sur Android. Les téléchargements plus anciens sont dans la rubrique Téléchargements, sans playlist.
- **Bibliothèque d'Unified** : rubriques Enregistrés et Téléchargements avant les playlists.
- **Lecture** : un titre téléchargé depuis son service est aussi lu depuis le disque quand il est lancé dans Unified, et inversement, paroles comprises.
- Écriture sûre commune aux playlists et aux éléments enregistrés : `BackedUpFile`.
- Tests : `SavedItemsTest`, `PlaylistStoreTest`, `UnifiedExtensionTest`.
- **À vérifier à l'écran** : menu « Enregistrer » dans Unified, les deux rubriques, un album téléchargé puis lu hors connexion dans Unified.

## Point d'étape : playlists et J'aime tenus par Echo

- **Constat** : la musique locale n'avait ni playlists ni J'aime, et Unified ne pouvait pas mélanger plusieurs services, contrairement à Android.
- **Musique locale** (`OfflineExtension`) : onglet Playlists, création, modification, image, ordre, suppression, J'aime, radio d'une playlist.
- **Unified** : ses propres playlists, avec des titres de n'importe quel service et de la musique locale. « Ajouter des titres » cherche dans tous les services à la fois. Un J'aime est gardé dans Unified et transmis au service s'il l'accepte. Les playlists des services y sont en lecture seule, comme sur Android.
- **Stockage** (`PlaylistStore`, dossier de données `playlists/`) : un fichier par playlist, écrit de façon atomique avant de rendre la main, version précédente conservée (`.bak`), fichier abîmé mis de côté (`.corrupt`) et jamais effacé. Celles d'Unified sont chiffrées, comme la file d'attente, car un titre de service peut contenir un jeton d'accès.
- **Nouvelle analyse de la bibliothèque** : un fichier absent reste dans la playlist ; un fichier déplacé ou renommé est retrouvé si un seul fichier a le même titre, artiste, album et durée.
- La playlist « J'aime » se modifie, mais ne se renomme pas et ne se supprime pas.
- Tests : `PlaylistStoreTest`, `OfflinePlaylistsTest`, `UnifiedExtensionTest`.
- **À vérifier à l'écran** : cœur du lecteur sur un titre local, menu « Ajouter à une playlist », barre latérale, onglet « Mes playlists » d'Unified.

## Point d'étape : démarrage

- **Gardé, en parallèle** (`Main.kt`, `StartupWarmUp`) : le journal et les services se préparent pendant que la fenêtre se crée. L'icône n'est décodée qu'une fois, l'icône de notification attend la première image. Sur la machine de test, l'application met 0,8 s de son début à la première image, contre 2,3 s avant (cette mesure inclut l'effet du cache ci-dessous).
- **Java 25, avec une archive de démarrage faite sur place** (`StartupArchive.kt`) : la CI livre seulement la liste des classes (`startup.classes`, tâche `startupClasses`) ; 15 s après le premier lancement d'une version, un processus Java à part, de faible priorité, en tire `app.jsa` à côté de l'application, puis l'option est ajoutée à `Echo Desktop.cfg`. Le lancement suivant l'utilise. En cas d'échec ou de refus, Echo démarre sans elle et n'essaie plus pour cette version.
- **Mesure sur la machine de test**, 5 lancements à chaud en alternance : 2,57 s avec Java 21, 2,03 s avec Java 25 seul, 1,50 s avec une archive écrite sur place (par Java lui-même, mode `AppCdsAuto`) ; puis 2,64 s avant et **1,49 s avec l'archive faite à partir de la liste** (20 s de préparation, 91 Mo).
- **Archive liée d'avance** : elle est faite avec `-XX:+AOTClassLinking` et avec les options `--add-exports` de l'application, sans lesquelles Java la refuse en entier. Les classes et les lambdas sont alors déjà liées au lancement. Les polices de Java et l'icône se chargent à côté de la fenêtre, l'habillage Windows des composants Java seulement pour la fenêtre de connexion, et les boutons de la barre des tâches se préparent après la première image. Médianes de 10 lancements en alternance sur une même machine de CI : 1,27 s avant, 1,07 s avec l'archive liée, 1,00 s avec le reste (sans les boutons, déplacés après cette mesure).
- **Mesure sur la machine de test**, archive liée seule, 5 lancements en alternance : 1,56 s avant, **1,48 s après**. Java arrive 0,11 s plus tard dans l'application (il charge toutes les classes de l'archive), puis regagne ce temps et un peu plus.
- **Aucun blocage en 150 lancements** de suite dans la CI : 40 sans archive et 110 avec, dont une partie limitée à deux ou à un seul processeur.
- **Où passent les 1,48 s sur cette machine** : lancement de Java et de l'archive 0,33 s ; attente des bibliothèques de fenêtre et de dessin avant l'interface 0,51 s ; création de la fenêtre 0,25 s ; contenu, dessin et affichage 0,39 s. Le journal et les services se préparent à côté et ne retardent presque plus la fenêtre.
- **Pistes suivantes, gains estimés et non mesurés** :
  1. Les 0,51 s avant l'interface. Une partie vient de la recherche du journal de Java (`System.LoggerFinder`), qui ouvre tous les jars et retient la fenêtre (environ 50 ms en CI). Un profil sur la machine de test dirait le reste. Peut-être 0,1 à 0,2 s. Un premier essai, qui remplaçait aussi `logback.xml` par du code, s'est bloqué deux fois pendant le lancement d'apprentissage de la CI, sans que la cause soit trouvée : à expliquer et à couvrir par un test avant de le remettre.
  2. Une archive limitée aux classes de l'ouverture, contre des écrans un peu plus lents à leur première visite : environ 0,05 s.
  3. Préparer le premier écran à côté pendant la création de la fenêtre : peut-être 0,1 s, avec un risque de blocage entre fils.
- **Conclusion** : ces pistes mèneraient vers 1,1 à 1,3 s. Les 0,5 s ne sont pas atteignables par elles pour un démarrage complet ; elles le sont presque pour la réouverture depuis la zone de notification (0,6 s à la dernière mesure).
- **Piège** : l'archive est refusée si la date d'un jar change ; rien ne doit donc y toucher après l'installation (`InstalledJars` est retiré).
- **Écarté : `AppCdsAuto`** tel quel. Tant que l'archive manque, Java enregistre pendant qu'Echo tourne et la première image met 10 s, à chaque lancement, jusqu'à ce qu'Echo soit vraiment quitté.
- **Ne plus livrer de cache fait par la CI** : il retient le dossier de construction. Java 21 le refusait (`AppCdsPrebuild`) ; Java 25 l'acceptait (`AotPrebuild`) mais cherchait ce dossier environ 5 400 fois par lancement, ce qui donnait 14 à 16 s sur la machine de test, où la lettre `D:` est un lecteur amovible vide.
- **Garde-fou** : la CI installe sans le dossier de construction, attend que l'archive soit faite, vérifie que le lancement suivant l'utilise et échoue si la première image dépasse 8 s.
- **Corrigé** : au tout premier lancement, l'interface pouvait lire l'état de l'économie d'énergie pendant sa création (« Reading a state that was created after the snapshot was taken »).
- Au passage : l'identifiant de session, vide dans le journal (`[-]`), est de nouveau écrit.

## Point d'étape : écarts entre la mission et le code

Le code a été relu face à `FEATURES.md` ; les statuts faux sont corrigés.

| Manque trouvé | État |
|---|---|
| Listes de titres coupées à 10, sans suite | Bouton « Tout afficher » |
| Nouveaux fichiers ou dossiers locaux ignorés jusqu'au redémarrage | Dossiers surveillés par Windows (`LibraryWatcher`), `F5` et bouton Actualiser |
| `.eapk` installé et désinstallé sans confirmation | Fenêtre avec auteur, version et SHA-256 ; confirmation avant de désinstaller |
| Espace disque jamais vérifié | `DiskSpace`, avant chaque téléchargement |
| Masquer, état du J'aime, playlist privée, effacer l'historique | Ajoutés aux menus |
| Paroles fausses impossibles à changer | Choix manuel (`LyricsPicker`) ; un titre téléchargé garde le choix |
| Connexion limitée jamais détectée | `WindowsNetwork` et second réglage de qualité |
| Musique qui continue sur les haut-parleurs, écouteurs débranchés | `WindowsAudioOutput`, réglable |
| Glisser-déposer annoncé mais absent | Fichiers audio et `.eapk` déposés sur la fenêtre |
| Couleur personnalisée ou de Windows | Réglages, Apparence |

- **Derniers textes en anglais** : « Unknown artist », les réglages de Offline et du téléchargeur intégré, et les messages fabriqués hors de l'interface (`I18n.message` retrouve leur modèle) sont traduits. Douze d'entre eux le sont dans toutes les langues ; les erreurs rares ne le sont qu'en français. Les textes venus d'extensions tierces restent tels que l'extension les écrit.
- **Langues, liste vérifiée** : comparée aux dossiers `values-*` d'Echo Android. Neuf manquaient et sont ajoutées (catalan, persan, letton, malais, sanskrit, cingalais, slovaque, hindi et biélorusse en lettres latines) ; huit ne sont pas dans Echo Android et restent (tchèque, danois, grec, finnois, norvégien, néerlandais, roumain, suédois). Corrigé : singulier et pluriel inversés dans les nombres de titres et de bandes en biélorusse, grec, finnois, hébreu, hindi, serbe et tamoul. Le serbe est ici en cyrillique, en lettres latines dans Echo Android. Le biélorusse latin est converti depuis le cyrillique : à refaire si `be.json` change.
- **Langues** : 43 traductions ajoutées à l'anglais et au français (`app/src/main/resources/i18n/<code>.json`, clés = textes anglais) ; un texte absent reste en anglais. Arabe, hébreu et persan s'affichent de droite à gauche ; lecture, égaliseur et graphiques restent de gauche à droite (`LeftToRight`). Traductions non relues par des locuteurs natifs.
- **Défauts vus à l'écran sur v0.4.0-dev.116, corrigés** (à revérifier) : Alt+← / Alt+→ pris par le champ de recherche ; position remise à 0 après un redémarrage (la file restaurée était enregistrée aussitôt avec la position du moteur vide) ; « Enregistrés » de Unified non relu après un retrait ; source de secours gardée quand la dernière utilisée arrivait après elle ; pastilles de « Mes playlists » empilées.
- **Laissé tel quel** : avec Deezer, « Enregistrer dans la bibliothèque » met le titre en J'aime. C'est l'extension qui le fait, l'application ne fait que lui demander d'enregistrer.
- **Reste** : mise à jour depuis l'application.
- **À vérifier sur la machine de test** : débrancher les écouteurs pendant la lecture ; déposer un fichier sur la fenêtre ; copier un album dans `Musique` puis revenir à l'accueil.

## Point d'étape : ralenti propre sans changement de hauteur

- **Constat** : au ralenti, hauteur conservée, le son était rugueux et saccadé. Le filtre par défaut de mpv (`scaletempo2`) répète des morceaux de 12 ms.
- **Correction** (`AudioFilters.stretches`) : Rubber Band, moteur « finer », déjà présent dans la libmpv fournie. Seulement sous 1× avec la hauteur conservée ; hauteur liée, vitesse normale et accéléré inchangés. Placé avant le limiteur. Sans Rubber Band dans la libmpv, retour au filtre de mpv.
- **Mesure** (mpv 0.37, signaux de synthèse, écart au même son généré directement au ralenti, plus bas = mieux) :

| Signal | 0,5× avant | 0,5× après | 0,8× avant | 0,8× après |
|---|---|---|---|---|
| Voix | -15,7 dB | -21,5 dB | -13,9 dB | -20,5 dB |
| Nappe d'accords | -3,4 dB | -4,3 dB | -4,1 dB | -4,5 dB |
| Mélange complet | -5,1 dB | -5,5 dB | -4,9 dB | -5,5 dB |
| Batterie | -0,9 dB | 0,2 dB | -3,9 dB | -6,4 dB |
| Accord pur | -13,5 dB | -11,9 dB | -15,1 dB | -13,2 dB |

- **Coût** : environ 13 % d'un cœur au lieu de 1 % à 0,7×, seulement pendant ce ralenti. Des fenêtres plus longues dans `scaletempo2` ne corrigeaient pas le défaut.
- **À juger à l'oreille** : batterie à 0,5× et moins (attaques un peu adoucies).

## Point d'étape : basses adaptées à chaque titre (option)

Nouvelle option « Adapter les basses à chaque titre » sous le curseur des basses, désactivée par défaut (le renforcement fixe reste identique). Activée : même filtre de basses, mais seulement sur la bande sous 200 Hz (`acrossover` 4e ordre), suivi d'un compresseur lent (`acompressor` seuil 0 dBFS RMS, ratio 3, attaque 0,3 s, relâche 3 s), puis recombinaison ; limiteur inchangé. Mesure FFmpeg 6.1, basses +15 dB, signaux test :

| Signal | Graves, fixe | Graves, adapté | Médiums |
|---|---|---|---|
| Pauvre en basses | +14 dB | +12 dB | inchangés |
| Moyen | +14 dB | +9 dB | inchangés |
| Riche en basses | +14 dB | +6 dB | inchangés |

Test `MpvEngineTest` avec la vraie libmpv : lecture, pause avec libération de la sortie, reprise, recherche et titre suivant.

## Point d'étape : le mini-lecteur ne disparaît plus en changeant de vue

- **Constat** : le mini-lecteur disparaissait environ 0,5 s à l'ouverture et à la fermeture des paroles. L'ancienne fenêtre était fermée avant que la nouvelle soit dessinée.
- **Correction** (`MiniPlayerWindows`) : la nouvelle fenêtre s'ouvre sous l'ancienne, passe devant une fois dessinée, puis l'ancienne se ferme.
- **Paroles irrégulières** : la ligne chantée pouvait être presque invisible en arrivant au bord, et ses voisines disparaissaient quand une ligne prenait deux rangées. La bande passe de 88 à 130 dp (trois paroles de deux rangées, toujours entières), la ligne chantée n'est jamais estompée, la place du gras est réservée d'avance et le défilement s'accélère quand les lignes se suivent vite. Test : `MiniLyricLinesTest`.
- Test : `MiniPlayerWindowsTest`, avec de vraies fenêtres sous Windows (l'écran est relu en continu pendant les bascules).

## Point d'étape : paroles sans minutage

- **Constat** : quand seules des paroles sans minutage existent (Genius), le mini-lecteur restait figé sur la première ligne, sans explication.
- **Mini-lecteur** : il l'indique (« Paroles non synchronisées ») et le texte se fait défiler à la molette ou au pavé tactile. Aucun défilement automatique : il ferait croire à un suivi de la voix. L'onglet Paroles le précise aussi à côté de la source.
- **Recherche** (`LyricsFetcher`) : si une extension ne trouve rien avec l'album, la recherche est refaite sans lui avant de passer à la suivante.
- **Demandes en double** : l'onglet et le mini-lecteur ouverts ensemble partagent une seule recherche par titre.
- Tests : `LyricsFetcherTest`. Le défilement à la main reste à vérifier sur une machine de test.

## Point d'étape : paroles du mini-lecteur lisibles sur tout fond

- **Couleur adaptée au fond** : texte clair et halo sombre sur fond sombre, l'inverse sur fond clair, fondu de 600 ms. La luminosité de l'écran sous les paroles est relevée une fois par seconde (toutes les 3 s en économie d'énergie), seulement quand les paroles sont ouvertes. Windows réduit l'image à 64 × 16 points avant lecture ; rien n'est journalisé ni enregistré (`WindowsScreen.lightness`). Deux seuils différents évitent le clignotement (`darkTextOver`).
- **Bas du mini-lecteur coupé** (artiste tronqué, boutons absents) : d'après les proportions d'une capture, la fenêtre avait la taille en pixels d'un écran à 100 % et un contenu dessiné à 125 %. La taille réelle est maintenant contrôlée et corrigée (`WindowsScreen.keepSize`).
- **Confirmé par deux autres captures** : 340 × 174 pixels pour un contenu à 125 %, donc aussi pochette rognée et temps coupé à droite ; et, paroles masquées, une fenêtre restée à 174 pixels de haut (le rectangle blanc).
- **Paroles tranchées au bord** : une ligne qui ne tient pas en entier s'efface au lieu d'être coupée en deux (`wholeLineAlpha`).
- **À vérifier sur la machine de test** : passer les paroles d'un fond sombre à une fenêtre blanche ; ouvrir et fermer les paroles sur chaque écran si les zooms diffèrent.

## Point d'étape : paroles sans rapport, connexion Deezer

- **Paroles** (`LyricsMatch`, `LyricsText`) : certaines sources répondent toujours quelque chose. Le titre et l'artiste de chaque réponse sont maintenant comparés à ceux du titre joué : un autre titre est écarté sans être téléchargé ; le même titre par un autre artiste n'est gardé que synchronisé et faute de mieux. Un texte trop long pour être chanté dans la durée du titre (pièce de théâtre) est refusé. Le journal dit pourquoi (« refused »).
- **Limites** : un titre écrit dans un autre alphabet n'est jugé que sur l'artiste. Un mauvais texte déjà enregistré à côté d'un fichier téléchargé (`.lrc`) n'est pas retiré.
- **Connexion Deezer** : l'extension (`DeezerApi.getSid`) lit un cookie dans les en-têtes d'une réponse sans jamais la fermer. `UnclosedResponseFixer` la ferme à la conversion de l'extension. Les extensions sont donc reconverties une fois au premier lancement de cette version, qui sera un peu plus long.
- **À vérifier sous Windows** : plus de ligne « was leaked » pour deezer.com au démarrage ; le titre concerné n'affiche plus la pièce de théâtre.

## Point d'étape : rectangle blanc du mini-lecteur

- **Constat** : en masquant les paroles du mini-lecteur, un rectangle blanc pouvait rester à leur place.
- **Cause (lue dans le code, pas reproduite)** : la nouvelle fenêtre, opaque, s'ouvrait à la taille de l'ancienne puis était réduite. Si l'événement « redimensionnée » de son ouverture arrivait entre-temps, il rétablissait l'ancienne taille pour de bon. La zone vide montrait le fond par défaut de la fenêtre, blanc.
- **Correction** : chaque fenêtre a son propre état et s'ouvre directement à sa taille finale (`MiniPlayerWindow`) ; son fond natif a la couleur du lecteur, et le contenu peint toute la fenêtre. Test : `MiniPlayerWindowTest`.
- **À vérifier sur la machine de test** : masquer et afficher les paroles une vingtaine de fois de suite ; ni rectangle ni éclair blanc, bord bas immobile.

## Point d'étape : interrupteur de télémétrie, accueil, pochettes locales

- **Télémétrie** : l'interrupteur était déjà dans les Réglages, mais presque en bas de page ; la section est maintenant juste sous « Apparence ». Il reste aussi dans Diagnostics.
- **Accueil** : la première rangée (« Ajouté récemment ») affiche ses 6 tuiles, trois par ligne ; avant, la première de chaque ligne prenait toute la largeur.
- **Pochettes des fichiers locaux** : Coil 3.3 lit mal les adresses de fichier sous forme de texte. Sous Windows, `file:/C:/…` n'est jamais reconnu (toutes les pochettes locales concernées, accent ou non) ; ailleurs, un accent avec un espace suffit à casser le chemin. L'intercepteur de `LocalCovers` donne maintenant le fichier lui-même. Limite : chemins réseau `\\serveur\partage` non testés.
- Tests : `LocalCoversTest` (vrai chargeur d'images, Windows et Linux) ; les images de mise en page montrent l'accueil avec une bibliothèque d'exemple. À voir sur la machine de test au prochain MSI.

## Point d'étape : basses, baisse de volume revenue

Constat : avec le renforcement des basses à 15 dB, le son redevenait faible. Cause : les niveaux du limiteur changés par `af-command` étaient perdus quand mpv reconstruit les filtres depuis l'option `af` (recherche, reprise après pause qui change de sortie audio, titre suivant), et l'`af-command` échouait sans lecture en cours. Correctif dans `MpvEngine` : l'option `af` est réécrite avec les niveaux du volume actuel juste avant ces reconstructions (`syncChain`), et directement quand rien ne joue ; `af-command` vise `alimiter` (plus de faux avertissement). Test `MpvEngineTest` avec la vraie libmpv : volume réglé avant lecture, entre deux fichiers et avant une recherche.

## Point d'étape : télémétrie et paroles vérifiées (v0.4.0-dev.42)

- **Vérifié sur la machine de test** : démarrage à chaud 2,8 s jusqu'au premier affichage (5,2 s en dev.32 ; 5,7 s au premier lancement à froid après installation). Diagnostics rempli (sessions, chronologie). Interrupteur : une fois coupé, plus aucune écriture dans telemetry.db ni son WAL. Export « Dossier de bug (ZIP) » OK. Paroles d'un titre dont la version longue était proposée : première réponse écartée, seconde recherche acceptée, synchronisée, source affichée exacte, note BetterLyrics disparue.
- **Défaut noté** : Genius peut accepter un texte sans rapport (une pièce de théâtre de plus de 1400 lignes acceptée comme paroles). Piste : écarter les textes anormalement longs pour la durée du titre, ou vérifier artiste et titre de la page.
- **Suite** : avertissements af-command au changement de volume ; paroles cherchées en triple et seulement à l'ouverture de l'onglet ; connexion Deezer non fermée au démarrage ; mesure CPU en longue lecture avec et sans télémétrie.

## Point d'étape : titres sautés en pause, pochettes, recherche

- **Fait et vérifié sur la machine de test (v0.4.0-dev.32)** : un flux coupé en cours de route n'est plus pris pour la fin du titre ; il est rechargé là où il s'est arrêté, en pause s'il l'était (journal : « ended early »). Pochettes des titres téléchargés (accueil Offline, barre du lecteur, file restaurée). Échap masque les suggestions de recherche. La recherche est relancée après un changement de source. La mémoire des paroles est rendue après fermeture (tas Java 41 à 74 Mo).
- **Suite** : avertissements « mpv af-command failed » au changement de volume ; paroles cherchées seulement à l'ouverture de l'onglet et en triple ; étiquette de source des paroles (affiche Better Lyrics au lieu de Genius) ; connexion Deezer non fermée au démarrage (OkHttp « connection leaked »). Prochaine installation groupée : télémétrie + seconde recherche de paroles (vérifier Diagnostics, interrupteur, export, temps de démarrage).

## Point d'étape : télémétrie locale de debug

- **Quoi** : un enregistreur local très détaillé, activable ou non par un interrupteur dans les Réglages, avec un écran **Diagnostics** (sessions, chronologie, graphiques, erreurs, tableaux, exports). Rien n'est envoyé. Mode d'emploi, schéma, requêtes et coût : [TELEMETRIE.md](TELEMETRIE.md).
- **Où** : façade dans `:core` (`telemetry/`), enregistreur dans le module `:telemetry`, branchement dans `app/telemetry/`. La CI vérifie sur la version installée qu'il enregistre, puis qu'il n'écrit plus rien une fois coupé.
- **Registre d'écoute** : base séparée et durable (`listening.db`) avec les bilans d'un futur Wrapped ; l'écran du Wrapped lui-même reste à faire.
- **Pour un bug** : Diagnostics > « Copier le rapport pour un LLM » ou « Dossier de bug ».
- **Coût mesuré par la CI** : environ 60 ms de plus jusqu'à la première image, 0,15 % d'un cœur en continu.
- **Restait à faire à cette date** : réduire ces 60 ms (`AppTelemetry.install` et `connect` sur le fil principal) ; mesurer la lecture prolongée et la consommation sur batterie.

## Point d'étape : paroles synchronisées sur la bonne version

- **Constat** : pour un titre joué en streaming, les deux lecteurs affichaient des paroles décalées d'environ une minute. La position de lecture n'est pas en cause : les paroles reçues étaient minutées pour une version plus longue du titre (confirmé par le journal : dernière ligne à 4:26 pour un titre de 3:33).
- **Correction** (`LyricsFetcher`, `LyricsTiming`) : la durée du titre est toujours transmise à l'extension ; des paroles qui dépassent la fin du titre sont écartées et les réponses suivantes, puis la même recherche sans l'album (qui peut désigner la version longue) et les autres extensions, sont essayées. Sans meilleure réponse, le texte s'affiche sans synchronisation.
- **Limite** : des paroles minutées pour une version plus courte ou de même durée ne sont pas détectables par la durée seule.
- **« Passer les silences »** : le filtre retire des échantillons sans avancer l'horloge de mpv (mesuré : 3 s de retard après un silence de 4 s). `SkippedSilence` compte les échantillons avant et après le filtre et corrige la position (barre, paroles, reprise).
- Tests : `LyricsFetcherTest`, `SkippedSilenceTest`, `MpvEngineTest` (silence passé, avec le vrai mpv).

## Point d'étape : paroles du mini-lecteur sur fond transparent

- **Fond transparent** : avec les paroles ouvertes, la fenêtre du mini-lecteur devient transparente ; les lignes flottent sur le bureau (texte blanc, halo sombre pour rester lisible sur tout fond d'écran) et seul le lecteur garde son panneau aux coins arrondis. La fenêtre est recréée à l'ouverture / fermeture des paroles (la transparence ne peut pas changer après affichage).
- **Défilement fluide** : liste des paroles centrée sur la ligne chantée, même animation que le grand lecteur (700 ms, `centerOn`), lignes voisines réduites et estompées, fondu en haut et en bas.
- **Titre** : il était noir sur fond sombre (couleur par défaut), il suit maintenant la couleur du thème.
- À vérifier sur la machine de test au prochain MSI (transparence Windows).

## Point d'étape : bouton répéter

- **Avant** : « 1 » rejouait le titre sans fin ; sans « 1 », la file ne bouclait jamais tant qu'un TrackMix tournait (il ajoute des titres en continu), et rien n'indiquait le mode choisi.
- **Maintenant** : sans « 1 », la file tourne en boucle (un titre seul aussi) et un TrackMix en cours s'arrête. Avec « 1 », le titre est rejoué une fois, puis le bouton s'éteint et la lecture continue. Une infobulle dit le mode en cours (les boutons du lecteur n'en avaient aucune).
- Suivant / précédent et touches média gardent le mode choisi.
- Tests : `PlayQueueTest`, `PlayerControllerTest`.

## Point d'étape : renforcement des basses sans baisse de volume

Constat : avec le renforcement des basses, tout le reste (voix, médiums) baissait d'environ 10 dB, quel que soit le volume. Cause : la marge prise avant l'égaliseur ignorait que mpv applique son volume après les filtres. Le limiteur lent (même réglage, attaque 50 ms / relâche 1 s, même filtre de basses) suit maintenant le volume du lecteur : `alimiter` `level_in`/`level_out` mis à jour en direct par `af-command` (`AudioFilters.limiterLevels`, `MpvEngine.setVolume`). Chaîne en flottant (`aformat`) pour ne pas écrêter avant le limiteur.

Mesure FFmpeg 6.1 (signal test riche en basses, basses +15 dB, volume du lecteur simulé après la chaîne) :

| Volume | Médiums sans boost | Médiums, ancienne chaîne | Médiums, nouvelle chaîne | Basses, nouvelle chaîne |
|---|---|---|---|---|
| 20 | −60,4 LUFS | −70,0 | **−60,5** | +14 dB |
| 50 | −36,6 | −49,9 | **−36,6** | +14 dB |
| 70 | −27,8 | −41,1 | −33,5 | +8 dB |
| 100 | −18,5 | −31,8 | −32,3 | ≈ 0 (plus de marge) |

À fort volume il n'y a physiquement plus de place sous 0 dBFS : le comportement reste celui d'avant.

## Point d'étape — 2026-12-22 : touches média du clavier

- **Cause** : les contrôles média de mpv agissaient sur sa liste interne d'un seul fichier (suivant / précédent désactivés) et ne transmettaient rien à Echo.
- **Correction** : Echo possède sa session média Windows (`WindowsMediaControls`) ; lecture, pause, stop, suivant, précédent et le curseur de l'overlay passent par `PlayerController`. Titre, artiste, pochette et position y sont publiés. Fonctionne en arrière-plan, sans dépendre du flux audio.
- Tests : `PlayerControllerTest`, `WindowsMediaControlsTest` (vraies touches simulées, sous Windows seulement).

## Point d'étape — 2026-12-22 : sortie audio libérée en pause (Bluetooth Multipoint)

- **Constat** : à la pause, mpv arrêtait bien le flux WASAPI, mais le gardait ouvert tant que l'application tournait.
- **Correction** (`MpvEngine`) : le flux s'arrête tout de suite à la pause ; après 2 s, la sortie est fermée pour de bon et Echo n'a plus de session audio. « Lecture » la rouvre au même endroit, sans recharger le titre. Une pause plus courte reste instantanée.
- Un titre chargé en pause n'ouvre plus la sortie audio. En fin de file, mpv la ferme lui-même.
- Mode partagé et absence de flux silencieux fixés explicitement (`audio-exclusive=no`, `audio-stream-silence=no`).
- Pas de gestionnaire Bluetooth : la bascule est décidée par les écouteurs et le système.
- Tests : `MpvEngineTest` (libération, reprise au même endroit, pause courte, chargement en pause). Contrôle sous Linux avec PulseAudio : le flux d'Echo disparaît de la liste du système après la pause et revient à la reprise.

### À faire (Bluetooth Multipoint)
- [x] Libérer la sortie audio en pause
- [ ] Vérification sous Windows avec des écouteurs multipoint, au prochain MSI

## Point d'étape — 2026-12-22 : la barre espace n'interrompt plus la musique pendant la saisie

- **Cause** : le raccourci global Espace = lecture/pause se déclenchait aussi quand un champ de texte avait le focus.
- **Correction** : `TypingGuard` (ui/components) suit les sessions de saisie de Compose, donc tous les champs (recherche, dialogues, réglages, connexion), sans code dans chaque champ. La touche média lecture/pause reste active pendant la saisie.
- Test : `TypingGuardTest`. À vérifier sur une machine de test au prochain MSI.

## Point d'étape — 2026-12-22 : état au démarrage, mini-lecteur (double-clic, volume)

- **« Ça joue » au démarrage sans son** : mpv démarre avec `pause=no` même sans fichier ; la file restaurée affichait donc le bouton pause et le CD tournait. Le moteur démarre maintenant en pause (`MpvEngine`), et repasse en pause quand plus rien ne joue (fin de file, titre en échec, file vidée). La touche média « Lecture » charge le titre restauré au lieu de seulement lever la pause.
- **Double-clic** sur la pochette ou le titre du mini-lecteur : ouvre le grand lecteur (`Modifier.onDoubleClick`, ne consomme rien : le glisser de la fenêtre marche toujours).
- **Volume** : icône dans le mini-lecteur (28 dp, taille de la fenêtre inchangée). Le slider vertical s'ouvre dans sa propre petite fenêtre au-dessus de l'icône (`MiniVolume.kt`) ; clic, glisser, molette, flèches ; se ferme au clic ailleurs ou avec Échap.
- Tests : `PlayerControllerTest`, `MpvEngineTest`, `MiniPlayerControlsTest`. À vérifier sur une machine de test au prochain MSI.

## Point d'étape — 2026-12-22 : mini-lecteur, retour à la fenêtre et paroles

- **Fermer la fenêtre principale ne coupe plus la musique** quand le mini-lecteur est ouvert : seule la fenêtre se cache. Fermer ensuite le mini-lecteur agit comme fermer la fenêtre (zone de notification, pause si « arrêter à la fermeture », sinon quitter).
- **Bouton « Ouvrir la fenêtre principale »** dans le mini-lecteur : réaffiche, restaure et met au premier plan la grande fenêtre, et ferme le mini-lecteur.
- **Paroles en direct dans le mini-lecteur** (bouton Paroles) : bande de 88 dp au-dessus du lecteur, la fenêtre grandit vers le haut (bord bas fixe). Ligne précédente estompée, ligne chantée en gras (2 lignes max), ligne suivante. Même source que l'onglet Paroles (`rememberTrackLyrics` : .lrc local, puis BetterLyrics, puis autres extensions). Choix mémorisé (`mini_player_lyrics`). Ne recompose qu'au changement de ligne.
- À vérifier sur une machine de test au prochain MSI.

### À faire (mini-lecteur)
- [x] Musique en pause quand on ferme la fenêtre principale avec le mini-lecteur ouvert
- [x] Bouton pour passer du mini-lecteur à la fenêtre principale
- [x] Paroles en direct, vue compacte
- [ ] Vérification à l'écran sur une machine de test

## Point d'étape — 2026-12-22 : nouvelles formes d'onde et taille des fichiers locaux

- **Visualiseur** : 7 formes en plus, d'après la planche de référence (14 au total) : Aiguilles (traits fins en miroir), Oscilloscope (trait en zigzag avec halo), Barres d'égaliseur (depuis le bas), Flammes, Collines (3 couches translucides depuis le bas), Vagues superposées (3 couches en miroir), Fils (5 fils qui s'entrelacent), puis 4 autres après comparaison vignette par vignette : Barres lumineuses (cœur vif, pointes douces), Pics (forme pleine en dents de scie, en miroir), Poussière d'étoiles (traits pâles et points lumineux), Peigne (traits espacés sur une ligne centrale) ; 18 formes au total. Dégradés en plus : Or, Glace, Prisme, Violet, Bleu-blanc-rouge. Choix dans Réglages > Effets audio, aperçu en direct. Coût CPU : chemins réutilisés (aucune allocation par image), même cadence qu'avant (30 i/s, 10 en économie d'énergie, rien fenêtre cachée). Test `WaveStylesTest` (chaque forme × chaque palette dessine, silence sans erreur).
- **Disponibles localement** : ligne « N titres · X Go sur le disque » sous le titre, calculée hors du fil d'interface en même temps que la vérification des fichiers (un fichier téléchargé deux fois n'est compté qu'une fois). Test `OfflineSizeTest`.
- À vérifier sur une machine de test au prochain MSI.

### À faire
- [x] Taille totale occupée dans « Disponibles localement »
- [x] Formes d'onde au choix (planche de référence)
- [ ] Vérification à l'écran sur une machine de test

## Point d'étape — 2026-12-19 : pochettes et accueil façon Deezer sur Offline / Unified

- **Pochettes locales** : l'extension Offline ne fournissait aucune image (carrés gris). Nouveau `LocalCovers` : image du dossier (`cover`/`folder`/`front`/`album`/`albumart` .jpg/.png/.webp) sinon pochette intégrée aux tags (jaudiotagger). Extraction paresseuse, seulement quand la pochette s'affiche (intercepteur Coil), mise en cache dans `cache/local-covers` ; un fichier vide marque « sans pochette » pour ne jamais relire le fichier. Albums, pistes et artistes (pochette du premier album) en profitent, Unified aussi (son onglet Offline).
- **Badge** : les éléments Offline portent `echo_local_file` → « Local » (coche verte) au lieu de « En ligne ».
- **Accueil façon Deezer** : tuiles larges « Ajouté récemment » (6 derniers albums), puis étagères de cartes « Nouveaux titres », « À redécouvrir » (15 albums au hasard, si > 12 albums), « Albums », « Artistes ». Fini le long tableau « Recently added ». Les pages « Tout voir » sont construites à l'ouverture seulement.
- CI verte (Linux + Windows, detekt, tests `LocalCoversTest`). À vérifier sur une machine de test au prochain MSI.

## Point d'étape — 2026-12-19 : tous les curseurs au clavier

| Curseur | Flèches | Maj+flèche / Page | Début / Fin |
|---|---|---|---|
| Position (barre et plein écran) | ±5 s | ±30 s | début / fin |
| Volume | ±5 % | ±25 % | 0 / 100 % |
| Vitesse | ±0,05× | ±0,25× | 0,25× / 3× |
| Bass boost, bandes de l'égaliseur | ±1 dB | ±5 dB | min / max |
| Préampli (EQ paramétrique) | ±0,5 dB | ±2,5 dB | min / max |
| Réglages d'extension | ±1 | ±10 % de la plage | min / max |

Un clic ou Tab donne le focus au curseur (anneau visible) ; Ctrl/Alt+flèches restent aux raccourcis globaux. Modificateur commun `sliderKeys` (ui/components/SliderKeys.kt), test SliderKeysTest. À vérifier sur une machine de test.
## Point d'étape — 2026-12-19 : clic droit sur « Écouté récemment »

- Les tuiles larges de l'accueil (« Écouté récemment ») et les étagères à un seul élément (album, playlist, artiste) ouvrent maintenant le menu contextuel au clic droit, comme les cartes et les pistes (`FeedView.QuickTile`, `ShelfView`).
- Vérifié : cartes, lignes de pistes et playlists de la barre latérale avaient déjà le menu.
- À tester sur une machine de test au prochain MSI.

## Point d'étape — 2026-12-19 : basses sans perte de volume

Constat : basses propres mais volume trop bas (20 → 40 pour +15 dB). Mesure avec FFmpeg 6.1 (55 Hz pulsé + 1 kHz + bruit, basses +15 dB) : la distorsion venait de l'attaque de 5 ms du limiteur, qui déforme chaque onde grave. Nouvelle chaîne : préampli = moitié du boost seulement + `alimiter` attaque 50 ms / relâche 1 s.

| Variante | Niveau RMS | Distorsion |
|---|---|---|
| Sans marge, limiteur par défaut (avant) | −6,5 dB | −26 dB (~5 %) |
| Marge complète −16,9 dB (correctif précédent) | −17,0 dB | −85 dB |
| Demi-marge + limiteur lent (retenu) | −11,2 dB | −53 dB (~0,2 %) |

## Point d'étape — 2026-12-19 : étude n°3, panneau Paroles (dev.239)

Mesuré sur une machine de test (même titre, éco désactivé, 3×60 s, % d'un cœur) :

| Technique | Gain mesuré | Impact UI | Gardé |
|---|---|---|---|
| Cache du flou par ligne (blurCache) | −4 pts (43,0 → 38,6 %) | aucun | oui |
| Fondu des bords par ligne (lyricsFade) | ±0 | aucun | oui (coût nul) |
| Cache de chaque rayon de flou + mélange | ±0 (39,4 %), plus de mémoire | aucun | non, retiré |
| Estompage dans le dessin au lieu d'un calque alpha par ligne | −5 pts (39,4 → 34,6 %) | aucun (captures identiques) | oui |

Paroles fermées : 17,2 %. Aussi corrigé : téléchargements dans un dossier accentué (chemin UTF-8 vers libmpv) et repli sur le streaming si la copie locale échoue.

Suite : (1) mémoire des paroles (~250 Mo) non rendue après fermeture ; (2) page Recherche qui garde les anciens résultats après changement de source ; (3) coût restant des paroles (~17 pts) : surtout l'envoi des images au GPU.

## Point d'étape — 2026-12-19 : lecture locale et mauvais titre

| Élément | Contenu |
|---|---|
| Bugs | MP3 local qui charge sans fin ; parfois un autre titre que celui choisi se lance |
| Causes | Chemins accentués mal encodés vers mpv (corrigé par 42f8b19) ; erreur mpv d'un fichier remplacé attribuée au nouveau titre (relance/saut du mauvais titre) ; `isBuffering` jamais remis à faux sur échec ; FeedView lançait le 1er titre si le titre cliqué n'était pas retrouvé |
| Correctifs | MpvEngine ignore l'erreur d'un fichier remplacé (compteurs loadfile/START_FILE) et arrête le spinner ; PlayerController n'agit que sur l'erreur du titre réellement chargé et affiche l'erreur finale ; FeedView retrouve le titre cliqué par identité |
| Tests | PlayerControllerTest (+2), MpvEngineTest (+2, libmpv en CI) |
| À vérifier sur une machine de test | Lecture d'un titre d'un dossier accentué de `Musique\Echo` et changements rapides de titre |
## Point d'étape — 2026-12-19 : basses qui saturent

Monter le curseur des basses (ou les bandes graves de l'égaliseur) poussait le signal au-dessus de 0 dBFS, et le limiteur final l'écrasait : distorsion audible au lieu de basses plus fortes. La chaîne baisse désormais d'abord le niveau du pic de la réponse combinée (égaliseur simple + basses + égaliseur paramétrique, préampli compris) + 1 dB de marge (`AudioFilters.headroomDb`). Le volume global baisse donc un peu quand on monte les basses : c'est voulu (comme le « Preamp » d'Equalizer APO). Test de non-régression dans `ParametricEqTest`.

## Point d'étape — 2026-12-19 : mode éco mesuré sur une machine de test (dev.209)

| Lecture YouTube Music (% d'un cœur, 3 × 30 s) | CPU |
|---|---|
| Éco désactivé | 18,8 à 24,4 |
| Éco activé avec EcoQoS | 12,0 à 13,3 |
| Éco activé sans EcoQoS | **8,4** |
| Moniteur désactivé (vs activé) | dans le bruit (coût affiché 0,3 %) |
| Paroles ouvertes | ~40 (+20 pts), mémoire 557 → 850 Mo non rendue |

Décision : EcoQoS retiré du mode éco par défaut (`-Decho.perf.ecoQos=true` pour le remettre). Session expirée côté fournisseur : message « Session expirée » + « Se reconnecter » ajouté.

## Point d'étape — 2026-12-18 : interface responsive

| Élément | Contenu |
|---|---|
| Fait | Fenêtre redimensionnable jusqu'à **360 × 360** (avant 800 × 560). < 640 dp : barre latérale en **tiroir** (bouton menu), barre du haut sur deux lignes (boutons puis recherche). < 760 dp : barre de lecture sur deux lignes (position, puis titre + précédent/lecture/suivant + file + **menu « plus »** : aléatoire, répétition, TrackMix, j'aime, télécharger, mini-lecteur, plein écran, volume). 760–1000 dp : menu « plus » pour mini-lecteur, plein écran, volume. Fenêtre basse (< 600 dp) : la barre latérale défile en entier. Lecteur plein écran : panneau file/paroles par-dessus sous 900 dp (bouton en haut à droite), pochette réduite puis masquée et colonne qui défile en fenêtre basse, boutons qui passent à la ligne. En-têtes de pages et rangées de boutons qui passent à la ligne (`AdaptiveHeader`, `WrappingRow`). Ultra-large : réglages et extensions limités à une largeur lisible (`readableWidth`). Source dans la barre du haut seulement à partir de 900 dp (toujours dans la barre latérale). |
| Vérification | Nouveau job CI **« Layout at every window size »** : `LayoutShotsTest` rend la vraie interface (bibliothèque de test, file en lecture) à 9 tailles (360×640, 480×360, 640×420, 800×560, 1024×300, 1280×800, 1920×1080, 3440×1440, 700×1400) × 9 écrans ; images en artefact `layout-shots` et dans le journal (`tools/layout-shots.sh <log> <dossier>` pour les extraire). |
| Reste | Vérifier à l'écran sur une machine de test au prochain MSI (redimensionner à la main, tiroir, menu « plus »). Les caractères CJK apparaissent en carrés dans les captures CI (police absente sur Linux, pas sur Windows). |

## Point d'étape — 2026-12-18 : mini-lecteur

Mini-lecteur refait (`ui/player/MiniPlayer.kt`) : fenêtre sans cadre 340 × 86 dp (avant 440 × 210 avec barre de titre), coins arrondis par DWM (`WindowsTitleBar.roundFrameless`, Windows 11), fond Verre (pochette floutée en cache, comme la fenêtre principale), boutons de la barre de lecture (`BarButton`, icônes `LineIcons`), progression en filet le long du bord bas (épaissie au survol, clic/glisser pour chercher), déplacement par glisser n'importe où, bouton fermer. Coût : aucune animation ; seuls le filet et le temps lisent la position. Reste : vérifier à l'écran sur une machine de test (prochain MSI).

## Point d'étape — 2026-12-18 : étude A/B n°2

dev.187, lecture YouTube Music, paroles ouvertes (2 × 30 s) :

| Config | 1re image | CPU 60 s au démarrage | CPU lecture + paroles | Mémoire (WS) | Décision |
|---|---|---|---|---|---|
| Référence | 2,2-2,9 s (5,5 s à froid) | 38 % | 44,6 % | 797 Mo | — |
| Sans bords en fondu des paroles | 2,9 s | 44 % | **26,8 %** | 819 Mo | fondu refait ligne par ligne (même dégradé), à mesurer |
| `-XX:TieredStopAtLevel=1` | 2,2 s | **26,8 %** | 43,4 % | 770 Mo | pas adopté sans test du scroll (code compilé moins optimisé) |
| `-Xmx512m` + déduplication | 2,7 s | 41 % | 43 % | 800 Mo | sans effet (mémoire surtout native : Skia) |
| `-XX:+UseSerialGC` | — | — | — | — | non testable (G1 imposé par le .cfg) |

À vérifier : la référence (44,6 %) est au-dessus de dev.165 (33,5 %) : coût probable du moniteur de ressources (fil éco prévenu). Un échec de démarrage de la JVM ne laisse aucune trace : à signaler.

## Point d'étape — 2026-12-18 : mode éco et moniteur de ressources

| Élément | Contenu |
|---|---|
| Fait | **Mode économie d'énergie** (Réglages > Énergie et performances : Désactivé / Toujours / Automatique = sur batterie ou économiseur Windows ; `EnergySaver`, `core/energy`) : mode efficacité Windows (EcoQoS via `SetProcessInformation`, `WindowsResources`), vinyle de la barre latérale et icône de la barre des tâches immobiles, visualiseur à 10 i/s, indicateurs de chargement à 15 i/s, pas de transitions de pages, moniteur échantillonné toutes les 5 s. Badge vert « eco » + batterie allongée à gauche de la source (clic : Réglages). **Moniteur de ressources** (`ResourceMonitor`, `ResourceSampler`) : mini-graphe CPU + CPU % (comme le Gestionnaire des tâches) + RAM (plage de travail) ; au clic : processeur (part d'un cœur, tout le PC, fils les plus actifs + natif), mémoire (Windows + tas JVM, hors tas, tampons, ramasse-miettes, bouton libérer), réseau (octets reçus par le client HTTP d'Echo, `TrafficInterceptor`), disque (E/S du processus, taille du cache et des journaux), lecture (diagnostics mpv), énergie, coût du moniteur lui-même. Désactivable (Réglages). |
| Coût du moniteur | Une lecture toutes les 2 s (5 s en éco) uniquement fenêtre visible : quelques compteurs noyau/JVM ; fils et CPU global seulement panneau ouvert (1 s). Affiché en bas du panneau. |
| Reste | Installer sur une machine de test et mesurer : CPU en lecture éco vs normal, coût réel du moniteur, absence de coupures audio avec EcoQoS. |

## Point d'étape — 2026-12-18 : étude A/B du rendu

Mesuré sur une machine de test (dev.156, YouTube Music, même morceau, panneau Paroles ouvert, 20 s d'attente puis 3 × 30 s) :

| Technique | CPU (% d'un cœur) | Écart / tout activé | Impact visuel | Décision |
|---|---|---|---|---|
| Tout activé | 30,8 | — | — | référence |
| Cache bitmap du flou des paroles (désactivé) | 37,8 | cache = −7 pts | aucun (captures A/B) | **gardé** |
| Calques séparés + vinyle tourné par calque (désactivés) | 22,3 | calques = +8,5 pts | aucun | **retiré** |
| Horloge commune des animations (désactivée) | 32,6 | dans le bruit (±6) | aucun | **retiré** |
| OpenGL au lieu de DirectX | 39,5 | +9 pts | aucun | DirectX (défaut) gardé |
| Paroles fermées | 18,8 | paroles = +12 pts | — | référence |

Bugs vus pendant l'étude : capture d'une ligne de paroles de taille nulle (corrigé, `CachedBlur`) ; « loading failed » à la reprise d'un morceau après relance ou clics rapides sur « précédent » (2 fois sur 6, relance auto 1,4 s après) : à corriger.

Suite : installer la build sans calques ni horloge (vérifier ~22 % en lecture paroles ouvertes) ; corriger « loading failed » à la reprise ; puis coquille légère au démarrage et lanceur natif (voir plus bas).

## Point d'étape — 2026-12-18 : performance, mesures sur une machine de test

Mesures réalisées sur une machine de test Windows 11 :

| Mesure | v0.2.98 | dev.132 |
|---|---|---|
| Écran de démarrage | — | 0,1 s |
| Fenêtre visible, 1er lancement après installation | 413 s | 10 s (analyse antivirus des nouveaux fichiers) |
| Fenêtre visible, lancements suivants | 12 à 70 s | **2,6 à 2,8 s** |
| Réouverture par le raccourci (Echo dans la zone de notification) | 1,8 s | **0,6 s** |
| CPU caché dans la zone de notification | 0,9 % | 0,6 % |
| CPU fenêtre visible, en lecture | ~40 % | 35-39 % (avant le correctif « horloge commune ») |

Fait (commits `perf(...)`) : archive AppCDS préconstruite par un lancement d'apprentissage en CI (`AppCdsPrebuild`, `TRAINING_RUN` dans Main.kt) ; services lancés après la 1re image ; 2e lancement sans logback ni Skiko ; indicateurs de chargement à 30 i/s (`Spinner`) ; position de lecture par pas de 200 ms et plus de recomposition de toute la fenêtre à chaque position ; horloge commune des animations décoratives (`awaitDecorFrame`) ; journaux `Startup:` détaillés et `CPU:` (fils les plus actifs) toutes les 30 s au-delà de 8 %.
Essayé et écarté : JDK 25 + cache AOT (`AotPrebuild`) : 5,2 s contre 1,6 s en CI.

Ajouts : accueil défilé ligne par ligne (`FeedEntry`, saccades constatées sur l'accueil seulement). **Smart App Control** peut bloquer un exécutable non signé : signature de code ou machine de test dédiée à prévoir. Mesure dev.132 en lecture : **35 % d'un cœur panneau Paroles ouvert, 17 % fermé**.

Scroll de l'accueil fluide en test manuel (dev.139). Poussé mais **pas encore installé ni mesuré** : flou des paroles en cache bitmap (`cachedWhiteBlur`), widgets animés dans leurs calques et vinyle tourné par `rotationZ`, interrupteurs A/B `PerfFlags` (CI du commit 12cc4eb à vérifier au redémarrage).

### Suite à faire (prochaine session)
0. Vérifier la CI de 12cc4eb (corriger si rouge), installer le MSI et faire l'**étude A/B du rendu** : en lecture, paroles ouvertes, 90 s par configuration lancée avec `JAVA_TOOL_OPTIONS` : tout activé / `-Decho.perf.blurCache=false` / `-Decho.perf.layers=false` / `-Decho.perf.decorClock=false` / `-Dskiko.renderApi=OPENGL` / paroles fermées. Lire `Perf flags:` et `CPU:` dans le log, vérifier à l'écran que le rendu est identique. Rendre un tableau technique / gain mesuré / impact UI / gardée ; retirer tout ce qui ne gagne rien (exigence : zéro dégradation UI/UX).
1. Mesurer la CPU en lecture avec l'horloge commune (paroles ouvertes et fermées) et vérifier le scroll de l'accueil.
2. Paroles : les lignes floutées (`Modifier.blur`, ~10 visibles) sont re-floutées à chaque image de la fenêtre (vinyle et visualiseur à 30 i/s) et doublent la CPU. Piste : enregistrer chaque ligne une fois (`rememberGraphicsLayer` + `toImageBitmap`), la flouter sur CPU (`core/util/BoxBlur`) et dessiner le bitmap tant que la ligne ne change pas. À vérifier à l'écran (rendu identique).
3. Démarrage : la plus grosse étape restante est « interface créée → contenu de la fenêtre » (~0,9 s, initialisation Skiko/DirectX et 1re composition). Piste : composer d'abord une coquille légère (barre latérale + barre de lecture), puis le contenu.
4. 0,5 s pour un vrai démarrage à froid n'est pas atteignable sur la JVM (Java seul prend 0,25 s, Skiko ~1 s). Ce qui est atteint : écran de démarrage 0,1 s, réouverture 0,6 s. Piste pour la réouverture : petit lanceur natif qui réveille Echo sans démarrer Java (~0,1 s), à faire avec soin pour le regroupement dans la barre des tâches.
5. Scroll : juger la fluidité à l'écran sur une longue playlist (non jugeable sur des captures).

## Point d'étape — 2026-12-18 : playlists, téléchargements, visualiseur

| Élément | Contenu |
|---|---|
| Fait | Bouton « Télécharger » sur les pages playlist/album (choix de qualité) ; menu clic droit des playlists de la barre latérale (`AppActions.playlistMenu`) ; écrans séparés « Disponibles localement » (`Screen.Offline`, groupé par album/playlist) et « Téléchargements en cours » (`Screen.Downloads`, sections repliables par statut) ; visualiseur : 7 formes × 11 modes de couleur (`WaveStyle`, `WaveColors`, `WaveLook`, clés `wave_style`, `wave_colors`, `wave_fixed_color`), aperçu dans Paramètres |
| Reste | Vérifier à l'écran sur une machine de test (prochain MSI) |

## Point d'étape — 2026-12-17 : performance

Objectif : ouverture en 0,5 s, scroll fluide, faible consommation, sans perdre de fonctionnalité.

Fait (commits `perf(...)` après v0.2.0, CI verte sauf MSI en cours) :
- Fonds flous (glass, plein écran) calculés une fois sur une copie 64 px (`BlurredBackdrop`, `core/util/BoxBlur`) au lieu d'un flou 80–110 dp à chaque image.
- Vinyle et waveform à 30 i/s, arrêtés fenêtre réduite ou cachée (`LocalUiActive`) ; icône de barre des tâches arrêtée en zone de notification.
- Pistes des albums/playlists en éléments paresseux (`FeedView.extraItems`), `contentType` sur le flux, requêtes Coil mémorisées.
- Démarrage : splash du lanceur (`-splash`, `tools/splash.py`), AppCDS (`AotMode.AppCdsAuto`), Skiko chargé en parallèle, GC périodique au repos.
- « Ouverture instantanée » (réglage, activé par défaut) : démarre avec Windows caché (`--background`, clé HKCU Run), fermer = masquer.
- Logs : `Startup: services ready N ms` et `Startup: first frame N ms`.

Reste à faire :
- Installer le MSI de la dernière CI sur une machine de test, relever les deux lignes `Startup:` du log à froid, au 2e lancement et à la réouverture, comparer aux ~4 s de v0.2.0.
- Vérifier le scroll sur une longue playlist et la CPU au repos (Gestionnaire des tâches).
- Mettre à jour `docs/TESTS.md` (ligne démarrage) et le README (ouverture instantanée ; la clé Run est supprimée en désactivant le réglage).
- Un démarrage à froid JVM en 0,5 s n'est pas réaliste : objectif honnête = splash < 0,5 s et réouverture instantanée.

## Point d'étape — 2026-12-17

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Corrections après la v0.1.0. Global ≈ 92 % |
| Fait depuis le dernier point | Refonte UI et lot de retours (texte net, logo vinyle animé, centre de notifications, égaliseur paramétrique, historique, actions groupées des téléchargements, journaux détaillés) ; curseurs centrés ; bouton « télécharger le titre en cours » ; image de playlist modifiable ; retour arrière en une étape (`rollback.ps1`, `docs/ROLLBACK.md`) ; thème « Verre » ; barre de titre Windows sombre ; badge de qualité réel (FLAC, MP3 320 kbps…) ; waveform normalisée sur le volume du morceau ; file d'attente lisible en plein écran. Testé à l'écran sur une machine de test (dev.78) : barre de titre et badge OK |
| Nature de la réflexion en cours | Installation de la version suivante et vérification à l'écran (waveform, menus en mode verre, file) ; intégration de TrackMix et Plex quand leurs fils sont terminés |
| Points bloquants | Spotify : HTTP 403 « PlayPlay » côté serveurs Spotify (extension à mettre à jour par son auteur, pas un bug de l'app) |
| Temps restant estimé | ≈ 0,5 jour hors TrackMix / Plex |
| Outils / dépendances nécessaires | JNA (déjà présent) pour la barre de titre DWM |

## Point d'étape — 2026-12-16

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 3 ≈ 70 %, Phase 5 : release v0.1.0 en préparation. Global ≈ 85 % |
| Fait depuis le dernier point | Scénarios utilisateur rejoués sur une machine de test (installation sans droits admin, dépôt `extension`, recherche, lecture, file, plein écran, mini-lecteur, réglages, mise à jour et désinstallation) ; 3 bugs trouvés et corrigés (dépôt de taille inconnue, barre de défilement qui captait les clics, mise à jour MSI à version égale) ; conversion dex : constructeurs supprimés par R8 restaurés (Spotify, SoundCloud) ; `org.json` fourni par l'hôte (Bilibili) puis mis à jour (avis GHSA-ghc9-756g-vrcv) ; traductions françaises complétées |
| Nature de la réflexion en cours | Dernière extension incompatible (Saavn : constructeur introuvable) ; release v0.1.0 ; compte rendu final |
| Points bloquants | Aucun. À faire : tests avec un compte ; mettre `main` par défaut |
| Temps restant estimé | ≈ 0,5 jour |
| Outils / dépendances nécessaires | `org.json:json` 20261213 (domaine public) |

## Point d'étape — 2026-12-16

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 1 ≈ 93 %, Phase 2 ≈ 85 %, Phase 4 ≈ 85 %, Phase 5 : MSI validé en CI (release à faire). Global ≈ 72 % |
| Fait depuis le dernier point | Codes de dépôt courts (ex. `extension`) dans l'app et en CI ; la CI télécharge et charge **tout** le dépôt `extension` (35 fichiers `.eapk`, 33 extensions) : **toutes chargent**, dont YouTube Music. Conversion dex → JVM corrigée : fichiers `META-INF/services` conservés (moteur HTTP Ktor), noms Kotlin `_impl`, appels de méthodes d'interface (`InterfaceMethodref`), classes `abstract` instanciées. Le test de compatibilité démarre les extensions comme l'app (fournisseurs puis `onInitialize`) |
| Nature de la réflexion en cours | Scénarios utilisateur sur une machine de test ; release v0.1.0 |
| Points bloquants | Aucun. À faire : mettre `main` par défaut |
| Temps restant estimé | ≈ 1 jour de travail effectif |
| Outils / dépendances nécessaires | Inchangés |

## Point d'étape — 2026-12-16

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 1 ≈ 92 %, Phase 2 ≈ 85 %, Phase 4 ≈ 80 %, Phase 5 : MSI validé en CI (release à faire). Global ≈ 70 % |
| Fait depuis le dernier point | Phase 4 : disque plein, dossier non inscriptible, chemins longs Unicode, fuzzing du proxy (bug de fichiers temporaires corrigé) ; audit des dépendances OSV en CI ; detekt (règles de correction) bloquant en CI ; configuration hors du code (`app.json` + `%LOCALAPPDATA%\EchoDesktop\config.json`) ; ADR mis à jour ; `COMPTE-RENDU.md` (version intermédiaire) ; MSI reconstruit et vérifié avec toutes les nouveautés |
| Nature de la réflexion en cours | Vidéo de fond ; scénarios utilisateur sur une machine de test ; release v0.1.0 |
| Points bloquants | Aucun. À confirmer : `.eapk` YouTube Music à cibler ; mettre `main` par défaut |
| Temps restant estimé | ≈ 1 jour de travail effectif |
| Outils / dépendances nécessaires | Inchangés ; detekt-cli 1.23.8 (Maven Central) |

## Point d'étape — 2026-12-16

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 1 ≈ 90 % (≈ 120 fonctionnalités sur ≈ 140 marquées 🟨 ou 🔁). Phase 4 démarrée. Phase 5 : MSI construit, installé, lancé et désinstallé en CI. Global ≈ 60 % |
| Fait depuis le dernier point | Smoke test MSI corrigé (dossier des logs fixé avant le premier logger) ; file réordonnable par glisser-déposer ; suggestions de recherche ; tri des listes ; chapitres (saut auto / à la demande) ; pochette : balayage trackpad = titre suivant/précédent, pincement = zoom ; couleurs de l'interface selon la pochette ; lecture prioritaire des titres téléchargés ; dépôts d'extensions (sélection multiple) ; cache disque des pochettes (taille réglable) ; transitions animées ; options d'apparence (dégradé, barre de défilement, grande pochette) ; « Se connecter » depuis une erreur ; zone de notification (option) ; ajout de titres depuis l'éditeur de playlist. **Bugs trouvés et corrigés** : course dans le lecteur (l'index de la file pouvait être écrasé, tests ajoutés) ; proxy de flux qui laissait le lecteur bloqué après une coupure réseau (réécrit, reprise par requête Range, tests ajoutés) |
| Nature de la réflexion en cours | Phase 4 (coupure réseau ✓, disque plein, chemins longs/Unicode), puis `TESTS.md`, vidéo de fond (libmpv dans la fenêtre) |
| Points bloquants | Aucun. À confirmer : `.eapk` YouTube Music à cibler ; mettre `main` par défaut |
| Temps restant estimé | ≈ 1,5 jour de travail effectif |
| Outils / dépendances nécessaires | Inchangés (`jdk.httpserver` n'est plus nécessaire dans le runtime embarqué) |

## Point d'étape — 2026-12-16

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 1 ≈ 80 % (89 fonctionnalités sur ≈ 140 marquées 🟨 dans `FEATURES.md`). Phase 5 : MSI déjà construit et testé en CI. Global ≈ 50 % |
| Fait depuis le dernier point | Interface compilée et verte en CI (Windows + Linux) ; MSI par utilisateur construit, installé, lancé 25 s et désinstallé automatiquement en CI (libmpv épinglé par SHA-256) ; contrôles média Windows (SMTC via mpv) ; instance unique, liens `echo://`, ouverture de `.eapk` et de fichiers audio ; connexion web par Chromium intégré (JCEF) ; mises à jour d'extensions + installation par lien ; playlists, j'aime, suivre ; EchoDown : code natif ffmpeg-kit réécrit vers `ffmpeg.exe` ; extension Unified ; lecteur plein écran + mini-lecteur toujours visible ; couleurs tirées de la pochette |
| Nature de la réflexion en cours | Fonctionnalités restantes (traduction FR, minuterie dans l'interface, sous-titres/vidéo, chapitres, file glisser-déposer), puis durcissement (phase 2) et tests de robustesse (phase 4) |
| Points bloquants | Aucun. À confirmer : `.eapk` YouTube Music à cibler ; mettre `main` par défaut |
| Temps restant estimé | ≈ 2 jours de travail effectif |
| Outils / dépendances nécessaires | Inchangés ; `ffmpeg.exe` optionnel (EchoDown, HLS) à placer à côté de l'application ou dans le PATH |

## Point d'étape — 2026-12-16

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 1 ≈ 60 %. Global ≈ 35 % |
| Fait depuis le dernier point | Chargeur `.eapk` (dex→JVM, shims Android, isolation par extension) ; CI Windows + Linux + gitleaks + compatibilité réelle (Deezer, Spotify, EchoDown se chargent) ; gestionnaire d'extensions, réglages et comptes chiffrés (AES-GCM, clé protégée par DPAPI sous Windows) ; moteur libmpv + proxy local ; contrôleur de lecture (file, aléatoire, répétition, radio, trackers, minuteur, reprise) ; interface Compose (accueil, bibliothèque, recherche, pages média, lecteur, file/paroles, extensions, connexion par formulaire, réglages, égaliseur) ; extension hors-ligne intégrée ; gestionnaire de téléchargements + téléchargeur intégré |
| Nature de la réflexion en cours | Vérification de la compilation de l'interface en CI (l'environnement de dev ne peut pas télécharger les dépendances `androidx` de Compose) ; ensuite intégration Windows et MSI |
| Points bloquants | Aucun bloquant dur. À demander : `.eapk` YouTube Music à cibler (le public `echo-youtube-extension-old` vise une ancienne API) ; mettre `main` comme branche par défaut |
| Temps restant estimé | ≈ 3 jours de travail effectif (échéance 20/12) |
| Outils / dépendances nécessaires | JDK 21, Gradle 8.14, Compose 1.13, dex2jar 2.4, libmpv (à embarquer dans le MSI), ffmpeg (optionnel, HLS/DASH et EchoDown), JCEF (connexion web), WiX (runner Windows CI) |

## Point d'étape — 2026-12-15 (fin de Phase 0)

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 0 terminée (100 %) ; Phase 1 démarrée (0 %). Global ≈ 8 % |
| Fait depuis le dernier point | Analyse amont (`main`, fork nightly identique, branche `compose`), analyse des extensions Deezer / Spotify / YouTube Music / EchoDown, `FEATURES.md` (≈ 140 fonctionnalités), `ADR-001` (Kotlin/JVM + Compose Desktop), licence UPL confirmée, squelette du dépôt |
| Nature de la réflexion en cours | Chargeur d'extensions `.eapk` (conversion dex → JVM + couche Android), squelette Gradle multi-modules |
| Points bloquants | Les Releases GitHub des extensions ne sont pas téléchargeables depuis l'environnement de dev : la compatibilité réelle sera validée dans la CI GitHub Actions (réseau ouvert) et sur une machine de test Windows |
| Temps restant estimé | ≈ 4 jours de travail effectif (échéance 20/12) |
| Outils / dépendances nécessaires | JDK 21, Gradle, Compose Multiplatform 1.13, dex2jar 2.4, libmpv, JCEF, WiX 3 (runner Windows CI), Rust (DLL Windows) |

## Journal

| Date | Phase | Résumé |
|---|---|---|
| 2026-12-15 | 0 | Étude, inventaire, choix technique |
| 2026-12-15/16 | 1 | Extensions, cœur, lecture, interface, téléchargements |

## Anciennes consignes de reprise (16/12, périmées)

1. Lire `docs/ADR-001-choix-technique.md` §3–4 (architecture et décisions).
2. Lire le dernier point d'étape ci-dessus et la section « Prochaines étapes ».
3. L'application ne compile pas localement dans l'environnement cloud (Google Maven bloqué) : vérifier la compilation de `:app` via la CI (`gh api repos/<owner>/<repo>/actions/jobs/<id>/logs`).
4. Les extensions converties exigent les options JVM `-XX:+UnlockDiagnosticVMOptions -XX:-BytecodeVerificationRemote` (déjà dans les tests et dans `app/build.gradle.kts`).

### Prochaines étapes
- Scénarios utilisateur sur une machine de test (U1–U16 de `TESTS.md`) avec les extensions ciblées ; installer le MSI de la dernière préversion (onglet Releases).
- Vidéo de fond : `SwingPanel` + `Canvas`, `MpvEngine.setVideoWindow(hwnd)`, couper la vidéo avant de détruire la fenêtre.
- Tag `v0.1.0` (le job `package` publie la Release avec notes et SHA-256).
- Finaliser `COMPTE-RENDU.md`.

### Anciennes étapes
- Intégration Windows : instance unique, protocole `echo://` et association `.eapk`, contrôles média système (SMTC), notifications.
- Connexion web des extensions (JCEF) ; shim `ffmpeg-kit` pour EchoDown.
- Job CI `packageMsi` (windows-latest) avec libmpv embarqué ; Release GitHub.
- Phases 2 à 5 : durcissement, `docs/TESTS.md`, tests de robustesse, MSI.
