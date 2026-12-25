# Tests

## 1. Tests automatisés (CI à chaque push)

| Module | Suite | Ce qui est vérifié |
|---|---|---|
| core | `KeyFileCipherTest`, `KeyValueStoreTest`, `AtomicFilesTest` | Chiffrement AES-GCM, falsification détectée, écritures atomiques, fichiers corrompus mis de côté |
| core | `PlayQueueTest` (dont 5 000 opérations aléatoires) | File de lecture, aléatoire réversible, modes de répétition, sauvegarde / restauration |
| core | `SourceResolverTest` | Refus DRM, schémas d'URL autorisés (http, https, file), injection CR/LF |
| core | `DownloadManagerTest` | Pipeline de téléchargement, noms de fichiers sûrs (CON, `:`, emoji), reprise après redémarrage, état corrompu, nouvelle tentative |
| extensions | `AxmlParserTest` (fuzzing 20 000 itérations) | Manifeste binaire malformé : jamais de plantage, toujours une erreur claire |
| extensions | `ExtensionLoadingTest` | Chargement dex → JVM réel, isolation entre extensions, classes de l'hôte cachées, archive cassée, dex corrompu, bombe zip |
| extensions | `RealExtensionsCompatTest` (job dédié) | Les 33 extensions du dépôt `extension` : chargement, démarrage, puis recherche, album, playlist, titre et flux sans compte |
| playback | `MpvEngineTest`, `StreamProxyTest` | Lecture jusqu'à la fin, fichier audio corrompu, proxy local (jetons, Range, 404) |
| platform-windows | `DpapiTest` (Windows uniquement) | Clé protégée par DPAPI, migration d'une clé non protégée |
| app | `LocalLibraryTest` | Bibliothèque locale : 120 fichiers audio abîmés, chemins longs et accentués, dossiers en double, index illisible, nouveaux fichiers sans redémarrage |
| core | `DiskSpaceTest`, `LyricsSearchTest` | Disque presque plein refusé, choix manuel des paroles |
| platform-windows | `WindowsNetworkTest`, `WindowsAudioOutputTest`, `WindowsAccentTest` | Connexion limitée, écouteurs débranchés, couleur de Windows |
| app | `DeepLinksTest` | Liens `echo://`, liens hostiles, 20 000 entrées aléatoires, fichiers Unicode, instance unique |
| CI `package` | Test de fumée MSI | Installation silencieuse, démarrage 25 s sans plantage, désinstallation, aucun fichier programme restant |

## 2. Scénarios utilisateur (Phase 3)

Exécutés sur une machine de test Windows le 16/12/2026 (MSI de la CI), en pilotant l'interface. Statut : ⬜ à faire · ✅ réussi · ❌ échec (avec ticket) · ⏭️ non applicable.

| # | Scénario | Étapes | Résultat attendu | Statut |
|---|---|---|---|---|
| U1 | Premier lancement | Installer le MSI, lancer depuis le menu Démarrer | Fenêtre ouverte, extension « Offline » sélectionnée, aucun message d'erreur | ✅ installation sans droits administrateur, raccourci du menu Démarrer |
| U2 | Musique locale | Mettre des fichiers dans `Musique`, ouvrir Accueil puis Bibliothèque | Morceaux, albums et artistes listés avec pochettes et tags | ✅ v0.4.0-dev.116 : 777 titres listés avec pochettes et artistes |
| U3 | Lecture de base | Lire un album, pause (Espace), suivant (Ctrl+→), recherche dans la barre | Lecture fluide, position mise à jour, raccourcis actifs | ✅ (radio en direct : « Live », sans durée ni barre de position) |
| U4 | Touches multimédia | Touches Lecture/Suivant du clavier, superposition de volume Windows | Titre affiché par Windows, commandes prises en compte | ✅ |
| U5 | Installer une extension | Extensions → « + » → code de dépôt `extension`, cocher plusieurs extensions | Extensions listées, réglages affichés | ✅ 33 extensions proposées ; plusieurs extensions installées avec succès. **Bug trouvé et corrigé** : réponse du dépôt de taille inconnue refusée (`ExtensionUpdaterTest`) |
| U6 | Double-clic sur `.eapk` | Double-cliquer un `.eapk` dans l'Explorateur | Confirmation puis installation dans la fenêtre déjà ouverte | ⬜ |
| U7 | Connexion | Spotify / Deezer : se connecter | Compte enregistré (chiffré), contenu personnalisé | 🟡 v0.4.0-dev.116 : un compte déjà connecté lit en FLAC ; nouvelle connexion à faire à la main |
| U8 | Recherche | Ctrl+F, saisir une requête, Entrée | Résultats ; historique conservé après redémarrage | ✅ (la dernière recherche est gardée par extension) |
| U9 | File et radio | Ajouter à la file, réordonner, laisser finir la file | Radio démarrée automatiquement | 🟨 panneau de file vérifié ; radio automatique couverte par les tests, non vérifiée à la main |
| U10 | Paroles | Ouvrir le panneau file → Paroles | Paroles synchronisées qui défilent | ✅ v0.4.0-dev.116 (paroles locales hors ligne) |
| U11 | Téléchargement | Clic droit sur un album → Download | Fichiers dans `Musique\Echo`, visibles dans Offline | ✅ v0.4.0-dev.116 : FLAC + .lrc, passe en « Local » |
| U12 | Réglages | Thème sombre, couleur, égaliseur, vitesse | Appliqués immédiatement et conservés | ✅ **Bug trouvé et corrigé** : la barre de défilement des listes captait tous les clics (`fillMaxSize` → `fillMaxHeight`) |
| U13 | Navigation trackpad | Balayage à deux doigts gauche/droite, boutons latéraux de souris, Alt+← | Retour / avant dans l'historique | ❌ v0.4.0-dev.141 : Alt+← / Alt+→ toujours sans effet, depuis la page comme depuis le champ de recherche (flèches de l'interface OK) ; trackpad et boutons latéraux non testés |
| U14 | Reprise | Fermer pendant la lecture, relancer | File et position restaurées | ✅ v0.4.0-dev.141 après un arrêt forcé (position affichée sur deux relances, lecture reprise au même endroit) ; « Quitter » depuis la zone de notification non testé |
| U15 | Lien `echo://` | `Win+R` → `echo://music/offline` | Fenêtre au premier plan, extension sélectionnée | ✅ v0.4.0-dev.116 (lancé par Start-Process) |
| U18 | Version v0.1.0 (release) | Installer le MSI de la release par-dessus la version précédente, puis lire une playlist en ligne, rechercher et parcourir les extensions | Mise à jour sans perte de données, lecture et recherche fonctionnelles | ✅ (le tout premier titre lu après le démarrage a échoué une fois, « loading failed », puis a été lu normalement en le relançant) |
| U17 | Plein écran et mini-lecteur | F11, Échap, bouton mini-lecteur | Bascule fluide, mini-lecteur au premier plan | ✅ |
| U16 | Désinstallation | Paramètres → Applications → Désinstaller | Programme supprimé ; données utilisateur listées ci-dessous conservées | ✅ (désinstallation puis réinstallation : réglages et extensions retrouvés). **Bug trouvé et corrigé** : mise à jour refusée à version égale, chaque build a maintenant une version MSI croissante |

Les scénarios encore ⬜ demandent un compte, des fichiers locaux ou du matériel (touches multimédia, trackpad) : ils sont à rejouer manuellement ; leur logique est couverte par les tests automatisés.

### Vérification à l'écran v0.4.0-dev.158, v0.4.0 et v0.4.1

- ✅ dev.158 : Alt+← / Alt+→, Ctrl+K, Ctrl+→, F5 et Espace ; boutons de la miniature sans avertissement JNA ; icône d'Echo ; fenêtre de connexion en français ; « Précédent » deux fois revient en arrière. Démarrage médian 1,34 s à chaud.
- ✅ 0.4.1 : grand lecteur (fond coloré, onglets File / Paroles / Infos) ; plein écran depuis une fenêtre normale, quitté par Échap ; mode développeur désactivé par défaut, qui masque Diagnostics et le moniteur ; mini-lecteur ; Deezer et YouTube Music (lecture, déplacement, relance). Démarrage 1,33 s à chaud.
- ❌ 0.4.1 : plein écran depuis une fenêtre maximisée, Échap n'en sort pas (fenêtre sans bord, barre des tâches masquée, relance nécessaire).
- ❌ 0.4.1 : Spotify ne lit rien (« PlayPlay request failed: HTTP 403 »), cache de lecture actif ou non.
- ❌ 0.4.1 : Espace relance le dernier bouton cliqué au lieu de mettre en pause (régression par rapport à dev.158).
- 🟡 0.4.1 : « Retirer » un téléchargement laisse ses fichiers sur le disque ; taille du cache mise à jour seulement à la réouverture des Réglages.
- ⬜ Barre de progression sur l'icône et notification de fin de téléchargement : non vues. Clic droit sur l'icône et « Quitter » depuis la zone de notification : non testés.

### Vérification à l'écran v0.4.0-dev.141 et v0.4.0-dev.150

- ✅ Unified reste la source après redémarrage ; « Enregistrés » se met à jour au retrait ; pastilles de « Mes playlists » alignées.
- ✅ Langues : arabe et persan en miroir (commandes de lecture de gauche à droite), cinghalais et sanskrit lisibles ; onglets de la musique locale traduits en français.
- ✅ Boutons de la miniature de la barre des tâches : les cinq agissent et suivent l'état, encore présents après passage par la zone de notification (dev.150 : présents au survol).
- ❌ Chaque clic sur un bouton de la miniature journalise un WARN JNA « Invalid memory access » dans `CallWindowProc` (`WindowsThumbButtons.kt:66`).
- ❌ « Précédent » relance le titre en cours au lieu de revenir au précédent, même au début du titre.
- ❌ Fermer la fenêtre dans la zone de notification pendant la lecture met en pause environ 3 s plus tard.
- ❌ Fenêtre de connexion : icône générique au lieu de celle d'Echo, sous-titre resté en anglais.
- 🟡 Icône d'Echo peu visible en petit sur fond sombre (barre de titre).
- 🟡 Bibliothèque Deezer : NullPointerException venant de l'extension (`DeezerApi.getArlByEmail`).
- ⬜ Clic droit sur l'icône de la barre des tâches et « Quitter » depuis la zone de notification : non testés.
- Démarrage dev.150 sur la machine de test : premier affichage médian 1,40 s à chaud (1,60 s en dev.141), 4,2 s au premier lancement, aucun blocage.

## 3. Données conservées après désinstallation

| Emplacement | Contenu | Supprimer manuellement |
|---|---|---|
| `%LOCALAPPDATA%\EchoDesktop` | Réglages, comptes chiffrés, extensions installées, cache, journaux | Oui, pour tout effacer |
| `%USERPROFILE%\Music\Echo` | Morceaux téléchargés | Selon le besoin |
| `HKCU\Software\Classes\echo` | Association du protocole `echo://` | `reg delete HKCU\Software\Classes\echo /f` |

## 4. Tests de robustesse (Phase 4)

| Attaque / panne | Méthode | Résultat | Test de non-régression |
|---|---|---|---|
| Manifeste binaire malformé | Fuzzing 20 000 itérations | Erreur claire, aucun plantage | `AxmlParserTest` |
| Archive `.eapk` piégée (bombe zip, entrées énormes) | Archive générée | Refusée avant décompression | `ExtensionLoadingTest` |
| Dex corrompu | Octets aléatoires | Erreur « extension invalide » | `ExtensionLoadingTest` |
| Fichier audio corrompu | WAV tronqué | Erreur affichée, lecture suivante | `MpvEngineTest` |
| Requêtes HTTP aléatoires vers le proxy local | 300 requêtes malformées (octets aléatoires, ligne de 20 000 caractères, chemins `..`) | Ignorées, le proxy continue de servir | `StreamProxyTest` |
| Liens `echo://` hostiles | Chemins `..`, encodage invalide, 5 000 caractères, aléatoire | Ignorés | `DeepLinksTest` |
| Noms de fichiers Windows | `CON`, `:`, `?`, emoji coupés | Noms sûrs | `DownloadManagerTest` |
| Fichiers d'état corrompus | JSON invalide | Mis de côté, démarrage normal | `KeyValueStoreTest`, `DownloadManagerTest` |
| Coupure réseau pendant la lecture | Serveur de test qui coupe la connexion au milieu du flux | **Bug trouvé** : le lecteur restait bloqué indéfiniment. Corrigé : reprise automatique par requête `Range` (3 essais), sinon fermeture immédiate et erreur affichée | `StreamProxyTest` |
| Serveur injoignable | Port fermé | Erreur claire, pas de blocage | `StreamProxyTest`, `ExtensionUpdaterTest` |
| Coupure pendant le téléchargement d'une extension | Connexion coupée à mi-fichier | Erreur, **aucun fichier partiel** (corrigé) | `ExtensionUpdaterTest` |
| Disque plein pendant une sauvegarde | Écriture qui échoue avec « No space left on device » | Ancien fichier conservé, fichier temporaire supprimé (corrigé) | `AtomicFilesTest` |
| Disque presque plein avant un téléchargement | Espace libre simulé | Refus avant d'écrire, message clair, rien sur le disque | `DownloadManagerTest`, `DiskSpaceTest` |
| Fichiers audio abîmés dans la bibliothèque | En-têtes réels suivis d'octets aléatoires, fichier vide | Listés par leur nom ou ignorés, l'analyse continue | `LocalLibraryTest` |
| Dossier non inscriptible | Un fichier à la place du dossier | Échec propre, rien n'est écrasé | `AtomicFilesTest` |
| Dossier de téléchargements inutilisable | Un fichier à la place du dossier | Tâches en échec avec message ; **fichiers temporaires supprimés** (corrigé : ils restaient sur le disque) | `DownloadManagerTest` |
| Chemins longs et Unicode | Arborescence > 260 caractères, accents, idéogrammes, emoji | Lecture / écriture correctes (Windows : chemins UTF-16, préfixe long géré par le JDK) | `AtomicFilesTest` (exécuté en CI Windows) |
| Changement de titre pendant un chargement | « Suivant » pendant que le titre précédent se charge | **Bug trouvé** : la position dans la file pouvait être écrasée. Corrigé (mises à jour atomiques) | `PlayerControllerTest` |
| Erreur d'une extension en cours de lecture | `loadTrack` qui lève une exception | Erreur affichée, passage au titre suivant | `PlayerControllerTest` |
| Chapitres hostiles | Négatifs, fin avant début, doublons, noms de 1 000 caractères | Filtrés / tronqués | `ChaptersTest` |

## Extension Plex (`plex-extension`)

Faux serveur Plex et faux plex.tv en mémoire (`FakePlex`), réponses au format des vraies API.

| Fonctionnalité | Scénario | Attendu | Statut | Test |
|---|---|---|---|---|
| Connexion adresse + jeton | Adresse avec `/` final, jeton entouré d'espaces | Un compte « Maison », jeton et adresse normalisés | ✅ | `PlexExtensionTest` |
| Connexion compte Plex | Bon / mauvais mot de passe | Serveurs du compte (adresse locale d'abord, `file://` écartée) / message « Identifiants refusés » ; mot de passe jamais conservé | ✅ | `PlexExtensionTest` |
| Entrées hostiles | `file://`, `javascript:`, `user:pass@`, adresse vide, jeton de 10 000 caractères, ids `../../identity`, `1?x=2` | Refusés avec message clair | ✅ | `PlexExtensionTest` |
| Jeton expiré | Serveur qui répond 401 | `Unauthorized` (l'application redemande la connexion) | ✅ | `PlexExtensionTest` |
| Changement de réseau | Première adresse morte | Bascule sur l'adresse suivante | ✅ | `PlexExtensionTest` |
| Bibliothèque | 120 albums | 3 pages de 50, ordre conservé | ✅ | `PlexExtensionTest` |
| Recherche | Résultats films et autre bibliothèque mélangés | Musique uniquement | ✅ | `PlexExtensionTest` |
| Lecture | Titre FLAC | Fichier original, jeton dans l'en-tête seulement (jamais dans l'URL) ; flux vers un autre hôte refusé | ✅ | `PlexExtensionTest` |
| Réponses invalides | JSON cassé, 404 | Erreur, pas de plantage | ✅ | `PlexExtensionTest` |
| Chargement réel | `plex.eapk` construit → conversion dex → chargeur isolé de l'application | Connexion et recherche fonctionnent | ✅ | `PlexEapkLoadingTest` |
| Jetons dans les fichiers d'état | File d'attente / téléchargements sauvegardés | Chiffrés (AES-GCM) ; anciens fichiers en clair toujours relus | ✅ | `SealedFilesTest` |

## Campagne « casser l'app » — 17/12/2026 (machine de test Windows 11)

Tests manuels à l'écran, en essayant de mettre l'application en défaut.

| Scénario | Résultat | Statut |
|---|---|---|
| Barre de titre Windows | Sombre, assortie au thème, plus de bande blanche | ✅ |
| Badge de qualité | « FLAC » affiché pendant la lecture d'un titre sans perte | ✅ |
| Forme d'onde | Bloquée en haut pendant la première minute (dev.78) ; bouge dès le début après correctif | ✅ corrigé |
| Menu des sources en thème Verre | Transparent, texte superposé (dev.78) ; opaque et lisible après correctif | ✅ corrigé |
| File d'attente en plein écran | Titres coupés à quelques lettres par une colonne album en double ; corrigé | ✅ corrigé |
| TrackMix | Mix cohérent à partir d'un titre en cours de lecture | ✅ |
| « Suivant » / « Précédent » en rafale (6 clics) | Bon titre atteint, aucune erreur | ✅ |
| Fenêtre restaurée (bouton « Niveau inférieur ») | Plus grande que l'écran, barre de lecture cachée sous la barre des tâches ; corrigé (taille bornée à l'écran, centrée) | ✅ corrigé |
| Libellé sous les résultats | « À importer » peu clair pour un titre en streaming ; remplacé par « En ligne » | ✅ corrigé |
| En-tête du lecteur plein écran pendant un TrackMix | Affichait « Lecture depuis <album> » ; affiche « Lecture depuis TrackMix » | ✅ corrigé |
| Temps de démarrage | 1,5 s sur la machine de test avec Java 25 et une archive faite sur place ; 2 s au premier lancement d'une version | 🔁 |
| Spotify | Erreur « PlayPlay HTTP 403 » : refus des serveurs Spotify, à corriger par l'auteur de l'extension | ⛔ hors app |
| « 13 Songs » non traduit (page album d'une extension) | Texte fourni par l'extension, pas par l'application | ⛔ hors app |
