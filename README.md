# Echo Tube

Édition d'Echo Desktop avec YouTube intégré : rien à installer, pas d'extension `.eapk`, pas de compte.

- YouTube et YouTube Music : recherche, albums, artistes, playlists, mix, musique tendance
- Fichiers de musique de l'ordinateur
- Titres aimés et playlists gardés sur l'ordinateur
- Paroles synchronisées (LRCLIB)
- Même interface et même lecteur audio qu'Echo Desktop

S'installe à côté d'Echo Desktop, sans partager ses données. Windows 10 et 11, 64 bits.

## Construire
`./gradlew check detekt`, puis `./gradlew :app:packageReleaseMsi` sous Windows. La CI joint l'installateur à chaque exécution (`echo-tube-installer`).

Vérifier que YouTube répond toujours comme prévu : `./gradlew :youtube:test -Pecho.liveYoutube`.

## Choix techniques et licence
Voir [ADR-003](docs/ADR-003-youtube-integre.md) et [composants tiers](docs/THIRD-PARTY.md). Licence UPL (GPL 3.0), comme Echo. NewPipeExtractor est sous GPL 3.0 ou ultérieure. Sans lien avec YouTube ni Google.
