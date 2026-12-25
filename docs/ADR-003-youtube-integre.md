# ADR-003 : YouTube intégré, sans extensions .eapk

Statut : accepté, pour l'édition Echo Tube uniquement. `main` garde les extensions.

## Contexte
Les extensions `.eapk` sont du code Android compilé, converti au chargement. Elles demandent une conversion dex vers JVM, une imitation d'Android et un vérificateur Java affaibli.

## Options

| Option | Pour | Contre |
|---|---|---|
| **NewPipeExtractor** (retenu) | Bibliothèque JVM pure, maintenue pour l'application NewPipe, YouTube et YouTube Music | GPL 3.0, à mettre à jour quand YouTube change |
| Écrire tout le code YouTube | Aucune dépendance | À réparer seul à chaque changement de YouTube |
| Reprendre un lecteur entier (Metrolist, SimpMusic) | Beaucoup de fonctions | Il faudrait refaire l'interface et l'intégration Windows |
| Lancer yt-dlp | Très suivi | Programme externe, un démarrage lent par titre |

## Décision
- Module `youtube` : `YoutubeCatalog` (ce que l'application demande) et `NewPipeCatalog` (la réponse de NewPipeExtractor). Changer de moteur ne touche que cette classe.
- La source YouTube utilise l'API interne d'Echo, comme la source Hors ligne : lecteur, file, cache et téléchargements sont inchangés.
- Sans compte : titres aimés, playlists et éléments enregistrés restent sur l'ordinateur.
- Paroles synchronisées : LRCLIB, intégré lui aussi.
- Les modules `extensions` et `plex-extension` sont supprimés, ainsi que les options Java qu'ils imposaient.

## Conséquences
- Licence : Echo est sous UPL, qui reprend la GPL 3.0. NewPipeExtractor est compatible. Qui distribue l'application doit en publier la source.
- Spotify, Deezer, Plex et les autres extensions ne sont pas disponibles dans cette édition.
- Quand YouTube change, la mise à jour consiste en général à relever `newpipe` dans `gradle/libs.versions.toml`.
- Installation à côté d'Echo Desktop : nom, code de mise à niveau, dossier `EchoTube`, dossier `Musique/Echo Tube` et liens `echotube://` distincts.
