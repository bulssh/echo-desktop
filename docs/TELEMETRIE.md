# Télémétrie locale de debug

Un enregistreur très détaillé, qui écrit sur l'ordinateur et n'envoie rien. Un interrupteur l'active ou le coupe : Réglages > Mode développeur.
Il sert à trois choses : comprendre un bug, mesurer ce qu'une version coûte, et garder un historique d'écoute exploitable pour un futur Wrapped.

## Où le trouver dans l'application

Activer d'abord le **mode développeur**, tout en bas des Réglages. Ensuite : barre latérale > **Diagnostics**, ou « Ouvrir les diagnostics » sous l'interrupteur. Cacher ces outils ne coupe pas l'enregistrement.

| Onglet | Contenu |
|---|---|
| Vue d'ensemble | État et coût du traceur, réglages, effacement, liste des sessions |
| Chronologie | Tous les événements de la session, en direct, filtrables par catégorie ou par texte ; un clic ouvre le détail |
| Graphiques | Processeur, mémoire, images par seconde, réseau, disque, batterie |
| Erreurs | Les erreurs et avertissements avec leur pile d'appels |
| Tableaux | Analyses toutes prêtes (`v_*`), exportables en CSV |
| Écoutes | Analyses de l'historique d'écoute (`w_*`), exportables en CSV |

Boutons d'export, toujours visibles :

- **Copier le rapport pour un LLM** : résumé Markdown d'une session (machine, réglages, erreurs, lectures, coûts, chronologie), copié dans le presse-papiers et enregistré ;
- **Dossier de bug** : ZIP avec ce rapport, les événements, les mesures, les logs et les captures d'état de la session ;
- **CSV** : un ZIP avec un fichier par table, qui s'ouvre dans Excel ;
- **JSONL** : le même contenu, un objet JSON par ligne ;
- **Historique d'écoute** : les écoutes et tous les bilans `w_*` en CSV, plus `ecoutes.jsonl`.

## Fichiers

Dans `%LOCALAPPDATA%\EchoDesktop` :

| Fichier | Contenu | Durée de vie |
|---|---|---|
| `dev-telemetry\telemetry.db` | Journal de debug (SQLite, mode WAL) | 30 jours, 500 Mo au maximum |
| `dev-telemetry\config.json` | Réglages du traceur | |
| `dev-telemetry\exports\` | Fichiers exportés | Jamais supprimés par Echo |
| `listening\listening.db` | Registre d'écoute, schéma indépendant | Sans limite |

Aucun de ces fichiers n'est dans le dépôt : `.gitignore` les exclut, et les tests n'utilisent que des titres inventés.

## Activer, désactiver

- **Interrupteur général** : Réglages > Télémétrie (repris dans la vue d'ensemble des diagnostics). Actif par défaut, dans toutes les versions. Il s'applique tout de suite, sans redémarrage, et Echo s'en souvient.
- **Coupé** : plus rien n'est enregistré ni mesuré, historique d'écoute compris. Les fils de mesure sont arrêtés, et au lancement suivant aucune base n'est ouverte. Ce qui a déjà été enregistré reste consultable, exportable et effaçable.
- **Réglages fins** : dans la vue d'ensemble, le journal et l'historique d'écoute se coupent séparément.
- **Trace détaillée** : 30 minutes de mesures quatre fois par seconde, puis retour automatique au rythme normal.
- **Étiquette d'expérience** : un mot libre recopié dans `experiment_id` de chaque événement, pour comparer deux configurations.

`config.json` règle aussi `sampleMs` (1000), `hiddenSampleMs` (5000, fenêtre cachée ou réduite), `heartbeatMs` (5000), `retentionDays` et `maxSizeMb`.

## Architecture

```
application ──> Telemetry (façade, :core) ──> DevTelemetry (:telemetry) ──> file en mémoire bornée ──> telemetry-writer ──> SQLite
                                                       └── telemetry-sampler : mesures, seuils, veille, écrans, batterie, réseau
```

- Les appelants ajoutent seulement en mémoire. Un seul fil, de faible priorité, écrit par groupes toutes les 2 s ; une erreur ou la fin d'une écoute part tout de suite.
- File pleine (8 000 écritures) : les événements ordinaires sont perdus et comptés (`tracer.overload`, compteur « Perdus ») ; les événements critiques et les écoutes ont une réserve égale.
- Processus tué : ce qui est écrit reste. Au lancement suivant, la session est marquée `unclean` et `app.unclean_end` donne ses derniers événements et le fichier de crash de Java s'il existe.
- Base illisible : elle est renommée `…-corrupt-<date>.db`, jamais supprimée, et une nouvelle est créée.
- Seuils (processeur, mémoire, image très lente, interface bloquée) : une copie des fils d'exécution est gardée dans `snapshots`.

## Secrets

Titres, artistes, recherches, chemins et nom de la machine sont gardés en clair, volontairement. Ne sont **jamais** enregistrés, et sont remplacés par `[SECRET]` :
mots de passe, jetons, cookies, en-têtes d'autorisation, secrets OAuth, paramètres d'URL signés ou porteurs de secrets, longues valeurs aléatoires dans une URL.
L'adresse d'un serveur Plex ou d'une machine désignée par son adresse IP devient `[server]`. Le texte saisi au clavier n'est jamais lu : seuls les raccourcis le sont, et les recherches une fois lancées.
Pour les réglages des extensions, seul le nom est gardé, avec la valeur des interrupteurs et des petits nombres. Le masquage est fait avant l'écriture (`Redactor.kt`, `RedactorTest`).

## Journal de debug

| Table | Une ligne par | Colonnes principales |
|---|---|---|
| `sessions` | lancement | version, machine, démarrage, temps au premier plan, fin, coût du traceur |
| `session_details` | description | JSON : `machine`, `settings`, `extensions`, `telemetry` |
| `events` | événement | `name`, `severity`, `origin`, `screen`, `duration_ms`, `ok`, `message`, `props` (JSON), identifiants |
| `samples` | mesure (1 s) | processeur, mémoire, tas, images, réseau, disque, batterie, écran et fonctions actives |
| `thread_samples` | fil actif | part d'un cœur par fil |
| `playbacks` | lecture | délai du premier son, temps écouté, coupures, raison de fin, codec |
| `heartbeats` | 5 s de lecture | position, tampon, débit, propriétés de mpv |
| `logs` | ligne de log | application et moteur audio (`source`) |
| `snapshots` | capture d'état | fils d'exécution, derniers événements |

Identifiants communs : `session_id`, `playback_id`, `track_uid`, `request_id`, `ui_action_id`, `queue_op_id`, `download_id`, `extension_op_id`, `experiment_id`.
`ui_action_id` relie un clic ou un raccourci à ce qui se passe dans la seconde et demie qui suit : c'est un lien par le temps, pas une preuve.
Suffixes : `_ms` durées, `_mb` et `_bytes` tailles, `_pct` pourcentages (`cpu_core_pct` : part d'un cœur, 100 = un cœur entier).

### Événements

| Événement | Version | Sens | Propriétés |
|---|---|---|---|
| `app.start` | 1 | Lancement | `launch_number`, `source`, `arguments`, `windows_uptime_s`, `previous_version`, `previous_end` |
| `app.startup_step` | 1 | Étape du démarrage ; duration_ms compte depuis le lancement du processus | `step` |
| `app.window` | 1 | Fenêtre au premier plan, en arrière-plan, réduite ou cachée | `from`, `to`, `previous_state_ms` |
| `app.window_size` | 1 | Fenêtre redimensionnée, déplacée ou agrandie | `width`, `height`, `x`, `y`, `placement` |
| `app.launch_request` | 1 | Lien, fichier ou second lancement reçu | `kind`, `target` |
| `app.close` | 1 | Fin normale de la session | `reason`, `minutes`, `events`, `dropped` |
| `app.unclean_end` | 1 | La session précédente s'est arrêtée sans prévenir (crash, arrêt forcé) | `previous_session`, `last_seen`, `last_events`, `crash_file` |
| `system.sleep` | 1 | Réveil après une mise en veille (écart entre deux mesures) | `gap_ms` |
| `system.screens` | 1 | Écrans branchés, débranchés ou reconfigurés | `screens` |
| `system.power` | 1 | Secteur ou batterie | `on_battery`, `battery_pct`, `windows_saver` |
| `system.network` | 1 | Connexion réseau trouvée ou perdue | `online`, `interfaces` |
| `ui.screen` | 1 | Écran ouvert ; previous_ms = temps passé sur le précédent | `screen`, `from`, `how`, `depth`, `previous_ms`, `item_type`, `item_title`, `source` |
| `ui.click` | 1 | Clic : élément touché (texte ou description), bouton, position | `target`, `role`, `button`, `count`, `x`, `y`, `window`, `lookup_us` |
| `ui.drag` | 1 | Glissement (curseur, réorganisation, barre de défilement) | `target`, `role`, `dx`, `dy`, `window` |
| `ui.shortcut` | 1 | Raccourci clavier ou touche spéciale (jamais le texte saisi) | `shortcut`, `window` |
| `ui.scroll` | 1 | Défilement regroupé jusqu'à une pause | `units`, `horizontal`, `events` |
| `ui.feature` | 1 | Fonction visible activée ou fermée | `feature`, `active` |
| `ui.notification` | 1 | Message ou erreur affichés | `title`, `error`, `detail` |
| `ui.dialog` | 1 | Boîte de dialogue ouverte ou fermée | `dialog`, `open` |
| `ui.freeze` | 1 | Interface bloquée ; la pile d'appels est dans snapshots | `stack` |
| `settings.changed` | 1 | Réglage modifié (les mouvements d'un curseur sont regroupés) | `setting`, `old`, `new`, `changes`, `scope` |
| `playback.command` | 1 | Commande de lecture reçue | `command`, `value`, `position_ms` |
| `playback.started` | 1 | Un titre devient le titre en cours | `reason`, `start_position_ms`, `play`, `context_type`, `context_title` |
| `playback.state` | 1 | Transition : resolving, buffering, playing, paused, stalled, ended | `from`, `to`, `previous_state_ms`, `reason` |
| `playback.source` | 1 | Source choisie et remise au moteur | `mode`, `url`, `label`, `is_video`, `extra_audio`, `subtitles`, `resolve_ms`, `preferred_quality`, `offered_qualities`, `chosen_quality`, `server`, `servers` |
| `playback.format` | 1 | Format réellement décodé | `codec`, `bitrate_bps`, `sample_rate_hz` |
| `playback.first_sound` | 1 | Premier son | `first_sound_ms`, `resolve_ms` |
| `playback.seek` | 1 | Déplacement dans le titre | `from_ms`, `to_ms`, `delta_ms` |
| `playback.error` | 1 | Échec et suite donnée (retry, skip, stop) | `stage`, `error`, `action`, `attempt` |
| `playback.ended` | 1 | Fin de l'écoute | `reason`, `listened_ms`, `listened_pct`, `end_position_ms`, `duration_ms`, `pauses`, `seeks`, `stalls`, `completed`, `skipped`, `before_first_sound` |
| `queue.changed` | 1 | File modifiée | `operation`, `added`, `before`, `after`, `index`, `from`, `to`, `context_type`, `context_title`, `titles` |
| `queue.restored` | 1 | File de la session précédente reprise | `items`, `position_ms` |
| `trackmix.batch` | 1 | TrackMix : démarrage, recharge ou arrêt | `operation`, `seed`, `added`, `titles` |
| `preference.set` | 1 | Like, bibliothèque, playlist, téléchargement, partage | `kind`, `value`, `item_type`, `item_id`, `title`, `source` |
| `search.submitted` | 1 | Recherche lancée | `query`, `characters`, `words`, `source` |
| `search.suggestions` | 1 | Suggestions reçues | `query`, `results`, `source` |
| `search.results` | 1 | Première page de résultats | `query`, `results`, `sections`, `source` |
| `feed.page` | 1 | Page d'un flux chargée (accueil, bibliothèque, artiste…) | `items`, `first`, `more`, `tab`, `contents` |
| `feed.error` | 1 | Chargement d'un flux échoué | `first` |
| `extension.call` | 1 | Appel à une extension | `extension`, `operation`, `type`, `results`, `result` |
| `extension.inventory` | 1 | Extensions installées | `extensions`, `load_errors` |
| `extension.selected` | 1 | Source de musique choisie | `extension`, `manual` |
| `extension.enabled` | 1 | Extension activée ou désactivée | `extension`, `type`, `enabled` |
| `extension.version` | 1 | Choix entre la version intégrée et le .eapk installé | `extension`, `type`, `file` |
| `extension.loaded` | 1 | Extension convertie et chargée | `extension`, `version`, `file`, `size_bytes`, `sha256` |
| `extension.installed` | 1 | Extension installée ou mise à jour | `extension`, `version`, `previous_version`, `file` |
| `extension.uninstalled` | 1 | Extension désinstallée | `extension`, `delete_data` |
| `network.request` | 1 | Requête HTTP du client d'Echo (secrets masqués) | `method`, `host`, `url`, `status`, `protocol`, `dns_ms`, `connect_ms`, `tls_ms`, `ttfb_ms`, `received_bytes`, `sent_bytes`, `purpose`, `reused_connection`, `error` |
| `network.stream_resumed` | 1 | Flux audio coupé par le serveur puis repris | `written_bytes`, `attempt` |
| `network.stream_refused` | 1 | Flux audio refusé par le serveur | `host`, `status`, `details` |
| `download.requested` | 1 | Téléchargement demandé | `source`, `tracks`, `added`, `quality` |
| `download.state` | 1 | Téléchargement : changement d'état ou d'étape | `title`, `artists`, `source`, `status`, `step`, `previous`, `file`, `size_bytes`, `quality`, `speed_kb_s` |
| `library.scan` | 1 | Analyse de la bibliothèque locale | `files`, `errors`, `folder` |
| `lyrics.result` | 1 | Paroles cherchées | `found`, `from`, `synced`, `video`, `lines`, `title` |
| `error.uncaught` | 1 | Exception non rattrapée | `breadcrumbs` |
| `error.reported` | 1 | Erreur montrée à l'utilisateur | `breadcrumbs` |
| `tracer.settings` | 1 | Réglages de la télémétrie modifiés | `enabled`, `recording`, `listening`, `trace`, `sample_ms`, `experiment` |
| `tracer.overload` | 1 | Événements perdus faute de place dans la file | `dropped` |

## Registre d'écoute (futur Wrapped)

Base séparée : vider le journal ne la touche pas. Une écoute n'est inscrite que si un son est sorti, et son temps est celui réellement écouté (pauses, chargements et déplacements exclus).

- `tracks` : métadonnées de chaque titre (`track_uid` : même source et même titre ; `song_uid` : même morceau entre sources, par ISRC ou titre + artiste) ;
- `listens` : une ligne par écoute, avec le même `playback_id` que le journal ;
- `preferences` : likes, bibliothèque, playlists, téléchargements, abonnements, partages.

La table à donner à un tableur ou à un LLM est **`w_listens`**. Les bilans prêts : `w_years`, `w_months`, `w_days`, `w_top_songs`, `w_top_artists`, `w_top_albums`, `w_top_genres`, `w_decades`, `w_hours`, `w_discoveries`, `w_rediscoveries`, `w_streaks`, `w_sessions`, `w_repeats`, `w_first_of_year`, `w_sources`, `w_contexts`, `w_preferences`.

## Requêtes utiles

Avec n'importe quel client SQLite, application ouverte ou non.

```sql
-- Démarrage : évolution d'une version à l'autre
SELECT * FROM v_startup WHERE step = 'first_frame';
-- Lectures qui ont mis plus de 3 s à sonner
SELECT local, title, source, mode, first_sound_ms, retries, last_error FROM playbacks WHERE first_sound_ms > 3000;
-- Tout ce qui entoure une lecture
SELECT local, name, message, props FROM events WHERE playback_id = '…' ORDER BY seq;
-- Coût du panneau des paroles
SELECT features LIKE '%lyrics%' AS paroles, AVG(cpu_core_pct), AVG(frame_p95_ms) FROM samples WHERE player_state = 'playing' GROUP BY 1;
-- Journal et écoutes ensemble
ATTACH 'listening.db' AS w;
SELECT p.title, p.first_sound_ms, l.listened_ms FROM playbacks p JOIN w.listens l USING (playback_id);
```

Parquet : DuckDB lit directement les fichiers, sans ajouter de dépendance à Echo.

```sql
INSTALL sqlite; LOAD sqlite;
COPY (SELECT * FROM sqlite_scan('listening.db', 'w_listens')) TO 'ecoutes.parquet';
```

## Coût

Mesuré par la CI sur l'application installée (Windows Server 2025, 4 cœurs virtuels), 4 lancements avec et 4 sans, en alternance, 8 s chacun, sans lecture :

| Moyenne | Activée | Coupée | Écart |
|---|---|---|---|
| Services prêts | 577 ms | 497 ms | +80 ms |
| Première image | 1077 ms | 1016 ms | +61 ms |
| Temps processeur des 8 premières secondes | 3,55 s | 3,21 s | +0,34 s |
| Mémoire | 247 Mo | 243 Mo | +4 Mo |

En continu, l'écriture prend 0,15 % d'un cœur en moyenne. Enregistrer un événement prend environ 1 µs à l'appelant (99 % sous 6,5 µs), sans accès au disque.

Coupée, les fichiers du journal ne changent pas : la CI le vérifie à chaque installateur. Le tableau de ces lancements est affiché à la fin de l'étape « Smoke test ».

Pas encore mesuré : la lecture prolongée et la consommation sur batterie d'un vrai PC.

## Limites connues

- Les extensions ouvrent leurs propres connexions : leurs requêtes HTTP ne sont pas vues, seulement la durée et le résultat de chaque appel.
- Pas de mesure de la mémoire ni de la charge de la carte graphique. Le temps d'une image est celui de son dessin, sans l'affichage par la carte.
- La puissance en watts n'existe que sur batterie, et vient de Windows.
- Le nom du périphérique audio est celui que donne mpv.
- Télémétrie coupée, l'historique d'écoute du futur Wrapped a un trou. Réactivée pendant un titre, elle reprend au titre suivant.
- Pas d'export Parquet intégré (voir DuckDB ci-dessus).

## Ajouter un événement

1. `Telemetry.event("categorie.nom") { this["propriete"] = valeur }` à l'endroit voulu ;
2. une ligne dans `EventCatalog.kt` ;
3. le tableau ci-dessus : `EventCatalogTest` échoue et donne le texte attendu si le code, le catalogue et ce document diffèrent.

Une propriété dont le sens change fait monter la version de l'événement.
