# Sous-titres en direct des radios

Style Material 3, Windows. Onglet « Sous-titres » du lecteur d'une station. Rien n'est écrit ni décodé tant que l'onglet n'est pas ouvert, et rien de ce qui est écouté ne quitte l'ordinateur.

```mermaid
flowchart LR
  R[Station] --> P[Relais local] --> L[Lecteur] --> H[Haut-parleurs]
  P --> S[Second décodeur, 16 kHz] --> T[Transcription] --> C[Lignes] --> E[Écran]
  C --> M[Traduction] --> E
```

## Délai

Le son est transcrit quand il est reçu, quelques secondes avant d'être entendu, car le lecteur garde une réserve. Chaque mot est donc déjà prêt dans la plupart des cas et s'allume quand il est prononcé (`StationClock`). Sur une station fictive servie en temps réel : mot prêt 2,6 s avant d'être entendu (médiane), 9 sur 10 au moins 0,3 s avant, le plus lent 0,6 s après. Une station qui n'envoie aucune avance, ou l'ouverture de l'onglet en cours d'écoute, donne un retard de l'ordre de la seconde au début.

## Modèles

| Rôle | Modèle | Téléchargement | Charge |
|---|---|---|---|
| Transcription | Kroko-ASR, Zipformer en continu, un par langue | 58 Mo (espagnol : 125 Mo) | environ 3 % d'un cœur |
| Traduction | modèles de Firefox (Marian, 8 bits) | 13 à 25 Mo par paire | 10 à 30 ms par phrase |

Erreurs de mots sur des phrases lues (FLEURS, 30 à 40 par langue) : espagnol 5,6 %, allemand 7,8 %, anglais 11,0 %, français 11,5 %. Avec une musique 10 dB plus bas, le français passe à environ 21 %. Les noms propres sont le point faible.

Sur de vraies radios parlées (deux stations françaises, 7 min en quatre extraits), 5 à 8 % des mots diffèrent d'une transcription faite après coup par Whisper large-v3 turbo, qui se trompe aussi. Mémoire : environ 250 Mo pour la transcription et 200 Mo par modèle de traduction, rendus à la fermeture de l'onglet.

Une phrase trop longue est coupée à une virgule, sinon avant un mot de liaison (`CaptionLines`). Un mot dont la fin n'a pas encore été reçue attend.

Sans paire directe, la traduction passe par l'anglais. Les 53 traductions depuis l'anglais ont toutes été essayées. Liste, tailles et empreintes : `voice/src/main/resources/translation/models.tsv`, refaite par `tools/subtitles/translation_models.py`. Les graphes qui exécutent ces modèles viennent de `tools/subtitles/translation_graph.py`, sans poids.

Écartés : **Nemotron 3.5 streaming** (475 Mo, une quarantaine de langues, 15 fois plus de processeur, pas plus exact en français), **Zipformer français de 2023** (moins exact), **Whisper** (travaille par blocs, pas en continu), et les **services en ligne** (compte, paiement à l'heure, son envoyé à un tiers).

## Limites

- Les chansons et le bruit ne donnent rien, ou du texte faux.
- Stations Ogg ou FLAC rejointes longtemps après leur début, et stations atteintes par une liste (`.m3u`, `.pls`) : son illisible pour les sous-titres.
- Pas d'italien, de portugais ni de néerlandais à l'écoute : Kroko ne les a pas dans cette version.

## Essais à la main

`SubtitlesTry` joue un enregistrement comme une station et mesure le délai des mots ; `RealSpeechTest`, `RealTranslationTest` et `CaptionPartsTest` (`ECHO_CAPTIONS_DOWNLOAD=fr-en`) emploient les vrais modèles. Variables d'environnement en tête de chaque fichier. Aucun modèle ni enregistrement de radio dans le dépôt.
