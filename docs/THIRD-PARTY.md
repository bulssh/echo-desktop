# Composants tiers

| Composant | Usage | Licence |
|---|---|---|
| Echo (brahmkshatriya/echo) | Application d'origine, API des extensions (`common`) | UPL (GPLv3 + exigence de source publique) |
| Kotlin, kotlinx.coroutines, kotlinx.serialization | Langage et bibliothèques | Apache 2.0 |
| Compose Multiplatform (JetBrains) | Interface | Apache 2.0 |
| OkHttp / Okio | Réseau | Apache 2.0 |
| JSON-java (org.json) | API org.json d'Android pour les extensions | Domaine public |
| Coil 3 | Chargement d'images | Apache 2.0 |
| dex2jar (de.femtopedia) | Conversion dex → JVM des extensions | Apache 2.0 |
| NewPipeExtractor (TeamNewPipe) | Lecture de YouTube et YouTube Music | GPL 3.0 ou ultérieure |
| nanojson, jsoup, Rhino, Protocol Buffers | Dépendances de NewPipeExtractor ; jsoup lit aussi les pages de Genius | Apache 2.0 ou MIT, MIT, MPL 2.0, BSD |
| Better Lyrics, LRCLIB, Genius (services en ligne) | Paroles, interrogées sans compte | Aucun contenu fourni avec l'application |
| Radio Browser (service en ligne) | Annuaire de stations | Domaine public |
| JNA / JNA Platform | Accès à libmpv et aux API Windows (DPAPI, registre) | Apache 2.0 / LGPL 2.1 |
| libmpv (mpv) | Lecture audio, contrôles média Windows | GPL (la DLL fournie contient Rubber Band) |
| Rubber Band (inclus dans libmpv) | Ralenti sans changement de hauteur | GPL 2.0+ |
| jaudiotagger | Lecture / écriture des tags audio | LGPL 2.1 |
| ONNX Runtime (Microsoft) | Exécution des modèles de voix | MIT |
| Spleeter (Deezer), modèle converti par sherpa-onnx | Isole la voix pour les paroles mot par mot ([détails](PAROLES.md)) | MIT |
| LyricsAlignment-Multilingual (J. Huang, E. Benetos, S. Ewert), modèle converti | Reconnaît les sons chantés | MIT |
| Google Sans Flex (coupes de la police) | Texte du style Material 3 | SIL OFL 1.1 ([texte](../app/src/main/resources/material3/OFL.txt)) |
| Material Symbols (contours) | Icônes du style Material 3 | Apache 2.0 |
| Formes Material (contours) | Boutons, pochettes et repères du style Material 3 | Apache 2.0 |
| SLF4J, Logback | Journalisation | MIT / EPL 1.0 – LGPL 2.1 |
| JUnit 5 | Tests | EPL 2.0 |
| ffmpeg (optionnel, non fourni) | Téléchargement HLS/DASH, EchoDown | LGPL / GPL selon build |

## Services interrogés

| Service | Usage | Ce qui est envoyé |
|---|---|---|
| [Better Lyrics](https://betterlyrics.org), [LRCLIB](https://lrclib.net) | Minutage des mots des paroles, style Material 3 seulement, quand les paroles trouvées n'ont que celui des lignes | Titre, artiste, album et durée du morceau |

Aucune extension de contenu tierce n'est fournie avec l'application.
