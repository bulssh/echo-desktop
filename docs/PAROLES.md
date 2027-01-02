# Paroles mot par mot

Style Material 3. D'où viennent les temps des mots, dans l'ordre :

| Morceau | Source des temps |
|---|---|
| Fichier avec des paroles déjà minutées au mot (`.lrc` d'Echo) | le fichier |
| Morceau en ligne | Better Lyrics, puis LRCLIB, sinon **écoute de la voix** au fil du téléchargement (cache de lecture activé) |
| Fichier téléchargé ou local, sans temps des mots | **écoute de la voix sur l'ordinateur**, sans aucun serveur |
| Écoute impossible (écriture non latine, plus de 15 min, modèles absents, économie d'énergie) | estimation d'après les syllabes (`WordTimes`) |

## Fournisseurs des temps des mots

Seuls le titre, l'artiste, l'album et la durée sont envoyés, une fois par morceau, quand les paroles trouvées n'ont pas de temps pour les mots. De 1 à 10 petites requêtes, 15 à 60 Ko en général.

1. **Better Lyrics** : question exacte, puis plus large. Sans clé, seuls les titres déjà connus de son cache répondent.
2. **LRCLIB** : la fiche exacte. La même chanson y est souvent plusieurs fois et seules certaines fiches ont les mots : à défaut, Echo lit la liste légère du titre (`/api/v2/search`, encore en bêta), puis la même avec l'album si elle est pleine (20 fiches), et ouvre au plus trois fiches de même longueur à 2,5 s près, en commençant par la plus proche.

La réponse retenue doit tomber sur les mêmes lignes au même moment que les paroles affichées (`sameVersion`), ou avoir le même texte si celles-ci n'ont aucun temps (Genius) : ces paroles gagnent alors aussi les temps des lignes. Si le premier service n'a les mots que d'une partie des lignes, le second est interrogé et la réponse la plus complète est gardée. Une ligne donnée d'un seul bloc est estimée mot par mot.

Mesure du 30/12/2026 sur 42 chansons connues (`RealWordTimesTest`, 26 françaises) : Better Lyrics 30, LRCLIB 22 avec la seule fiche exacte et 27 avec les autres fiches, les deux ensemble 34 (81 %). Les autres fiches de LRCLIB servent surtout quand Better Lyrics ne répond pas : dans cet échantillon, il avait déjà ces 5 titres.

Écartés : **Unison** (base ouverte ; 4 titres sur 42, aucun des 8 manquants), **KuGou** par Better Lyrics (lignes seulement), **AMLL TTML DB** (3 500 titres, surtout chinois et japonais), et les relais qui servent les paroles d'Apple Music, Musixmatch, Spotify ou Deezer par des accès privés.

Aucune parole pour les radios, qui ont leurs [sous-titres en direct](SOUS-TITRES.md). Sur une vidéo YouTube Music, seules les paroles déjà synchronisées par une source sont montrées (`FoundLyrics.isReliable`) ; un texte sans temps y est écarté, sauf s'il est choisi à la main. Une vidéo a parfois une introduction, des scènes ou des coupures que la chanson n'a pas. YouTube Music fait correspondre les deux montages, mais ne donne pas cette table sans compte ; l'écoute seule laisse des lignes non placées. Une vidéo se reconnaît à sa pochette (`i.ytimg.com`) et à l'absence d'album (`PlayerUiState.isVideoClip`), car l'extension annonce le type « Song » pour tout.

## Paroles d'une autre chanson

Certaines sources ne renvoient que le titre demandé : un homonyme d'un autre artiste passe alors pour le bon. `LyricsFetcher.improve` compare leur texte à celui d'une extension qui nomme l'artiste, à défaut à celui de LRCLIB (style Material 3), interrogé avec l'artiste exact.

- Critère (`LyricsCompare`) : part des suites de deux mots en commun. Au plus 13 % entre 741 couples de chansons différentes de même langue, au moins 33 % pour une même chanson dont un tiers des mots est faux. Seuil : 20 %.
- Textes trop courts, ou peut-être le même en lettres latines : rien ne change.
- Textes différents : bonnes paroles synchronisées si une source les a, sinon en texte simple.
- Sans autre source qui connaît le titre, l'erreur n'est pas vue. Les paroles choisies à la main ou déjà enregistrées ne sont pas comparées.

## Écoute de la voix

```mermaid
flowchart LR
  F[Fichier audio] -->|libmpv| P[Son 44,1 kHz]
  P -->|Spleeter| V[Voix seule]
  V -->|modèle de sons| S[Sons probables<br>toutes les 35 ms]
  T[Lignes et leurs temps] -->|orthographe → sons| A
  S --> A[Calage des mots]
  A --> C[Temps gardés dans<br>cache/word-times]
```

- Le texte est connu : rien n'est transcrit. Il s'agit de trouver quand chaque mot est chanté, entre le début de sa ligne et celui de la suivante.
- Des paroles toutes en avance ou toutes en retard sont d'abord recalées ensemble.
- Où la voix est peu claire, la durée probable de chaque mot décide.
- Une fois par morceau et par texte, sur un seul fil de priorité minimale. Le morceau suivant de la file est préparé 30 s après le début du morceau en cours.
- Le son décodé est un fichier temporaire (environ 10 Mo par minute), effacé aussitôt.

## Au fil de la chanson

- `StreamProxy.follow` donne à un second lecteur les morceaux que le lecteur vient de garder dans le cache de lecture, et le fait attendre les suivants : aucune requête de plus. Quand l'extension ne donne pas la durée du titre (résultats de recherche YouTube Music), `StreamProxy.hasEnd` demande un octet au serveur : un fichier annonce sa longueur, une radio non.
- `VoiceListener` traite 12 s de musique à la fois, en 1 s environ. Les premiers mots arrivent donc après quelques secondes et le calcul prend vite de l'avance sur la musique.
- Précision mesurée avec ce découpage : la même qu'avec le titre entier (écart médian de 32 ms, 1 % des mots à plus d'une seconde).
- Un titre repris au milieu n'a pas tous ses morceaux : il reste estimé jusqu'à une écoute depuis le début.

## Paroles sans temps

`TextPlacer` cherche le meilleur passage par tout le texte. Une ligne peut manquer dans la chanson, et des voix hors du texte peuvent passer entre deux lignes, comme l'introduction parlée d'un clip. `LyricsFollower` compare ensuite le score avec celui des mêmes lignes dans six désordres différents : sans net avantage sur le meilleur d'entre eux, les paroles restent sans temps.

Sur les 79 chansons annotées, en retirant tous les temps :

| | Résultat |
|---|---|
| Chansons calées | 76 sur 79 (69 avant le mélange des sons voisins) |
| Lignes de ces chansons à plus d'une seconde de la bonne place | 5 % |
| Écart médian des mots | 32 ms |
| Paroles d'une autre chanson acceptées | 1 sur 787, à la limite du seuil |
| Début calé | après 20 à 60 s de musique écoutées, soit quelques secondes de calcul ; sinon à la fin de l'écoute |

Un passage mal entendu s'allume au rythme estimé d'après le nombre de lettres.

## Langues

Le modèle des sons a appris cinq langues : anglais, français, allemand, italien, espagnol. Il entend les autres à travers les sons qui leur ressemblent. Deux choses suffisent pour s'en servir :

- **L'orthographe.** `Spellings.kt` donne pour chaque langue ses mots courants, ses lettres accentuées et ses règles de prononciation : les cinq langues apprises, puis néerlandais, portugais, catalan, roumain, suédois, danois, norvégien et polonais. Les autres langues en lettres latines suivent des règles simples (`Other`). Sans lettres latines, les mots restent estimés.
- **Le mélange des sons voisins.** `Phonemes.heard` ajoute au score de chaque son la moitié de celui des sons avec lesquels il se confond. Pour les cinq langues apprises, un cinquième suffit, et seulement pour placer des lignes sans temps : à l'intérieur d'une ligne connue, ce mélange place les mots un peu moins bien.

La langue vient des mots du texte, un mot commun à plusieurs langues comptant peu. Une ligne écrite nettement dans une autre langue que la chanson suit les règles de la sienne.

Faute de chansons annotées dans ces langues, elles ont été essayées sur de la parole ([FLEURS](https://huggingface.co/datasets/google/fleurs), ralentie, trois textes de quatorze phrases par langue, sans aucun temps) :

| Langue | Ses règles seules | Avec les sons voisins |
|---|---|---|
| Français, allemand, italien, espagnol | 3 sur 3 | 3 sur 3 |
| Néerlandais, norvégien, portugais, roumain, catalan | 3 sur 3 | 3 sur 3, avec plus de marge |
| Polonais, suédois | 2 sur 3 | 3 sur 3 |
| Danois | 1 sur 3 | 3 sur 3 |
| Tchèque, finnois, indonésien (règles simples) | 1 sur 3 | 3 sur 3 |
| Turc, hongrois (règles simples) | 0 sur 3 | 3 sur 3 |
| Croate (règles simples, enregistrements mauvais) | 0 sur 3 | 1 sur 3 |

L'anglais n'y est pas jugé : ses enregistrements sont trop mauvais, les chansons annotées le mesurent. Avant ces règles, le néerlandais était pris pour de l'espagnol, et rien ne se calait.

De la parole n'est pas du chant : ces chiffres disent que la langue est comprise, pas avec quelle précision une chanson sera calée. Une seule chanson chantée a pu être vérifiée, en néerlandais : sans aucun temps donné, 26 lignes sur 27 tombent à moins d'une seconde de leur place.

## Lignes annoncées trop tôt

Beaucoup de paroles synchronisées donnent une ligne dès que la précédente est finie, même si la musique joue seule entre les deux. `WordAligner` laisse alors attendre le premier mot, et `LyricBreaks` montre la note jusqu'à lui. En avançant ainsi les 555 lignes qui suivent un silence, le premier mot s'allume plus d'une demi-seconde trop tôt dans 9 % des cas, contre 95 % avant.

## Passages instrumentaux

`LyricBreaks` ajoute une ligne « ♪ » quand la voix se tait au moins 4 s, au début et à la fin du morceau aussi. La fin de la voix vient des temps des mots, sinon de la fin de ligne donnée par la source, sinon d'une estimation à laquelle s'ajoute 1,5 s de marge.

Avec la seule estimation, le cas le moins favorable, sur les 79 chansons annotées : environ trois quarts des silences de 5 s ou plus sont trouvés, et la ligne s'estompe trop tôt pendant moins de 1 % du temps chanté.

## Mesures

79 chansons de [JamendoLyrics](https://github.com/f90/jamendolyrics) (anglais, français, espagnol, allemand), annotées à la main au mot près. Les temps des lignes sont donnés, ceux des mots sont à trouver. Écart sur le début des mots, premier mot de la ligne exclu :

| Méthode | Écart médian | Écart moyen | Plus de 0,5 s | Temps passé à 2 mots ou plus du bon |
|---|---|---|---|---|
| Estimation (0.6.0) | 219 ms | 380 ms | 23,1 % | 12,7 % |
| Écoute sans isoler la voix | 67 ms | 271 ms | 14,3 % | 8,2 % |
| **Écoute de la voix isolée (code d'Echo)** | **33 ms** | **92 ms** | **2,9 %** | **1,6 %** |
| La même, temps des lignes faux de ±0,3 s au hasard | 34 ms | 103 ms | 3,5 % | 2,0 % |

Les réglages du calage ont été choisis sur la moitié de ces chansons. L'italien n'a été essayé que sur de la parole. Coût : 7 à 14 s d'un cœur de processeur par chanson sur la machine de mesure.

## Sur Android

Une option des paramètres, éteinte au départ (`SongListening.kt`). Un avertissement dit ce qu'elle coûte ; avant qu'il soit accepté, rien n'est téléchargé, chargé ni calculé.

- **Téléchargement**, environ 38 Mo : ONNX Runtime pour le processeur du téléphone, pris seul dans l'archive de Maven Central, et `vocals.int8.onnx` dans l'archive de sherpa-onnx. Chaque fichier est vérifié par sa somme SHA-256. `sounds.int8.onnx` est dans l'application (3,4 Mo de plus dans l'APK). Éteindre l'option efface tout.
- **Écoute**, seulement pour la chanson en cours, paroles à l'écran et écran allumé. Elle s'arrête en économie d'énergie, sous 20 % de batterie sans chargeur, et quand Android signale que le téléphone chauffe.

Premier essai sur un téléphone de 2021 : premiers mots calés après 8 s, toute la chanson après 36 s, environ un cœur de processeur pendant ce temps, 583 Mo de mémoire au plus (228 Mo avant). Depuis, l'écoute ne garde plus que la fin de la voix déjà isolée (sur ordinateur aussi), et le téléphone lit les sons par parts de 8 s au lieu de 21 : 120 Mo de moins au plus haut, mesurés sur ordinateur, pour 511 lignes justes sur 633 contre 516 sur douze chansons. Ce gain reste à mesurer sur un téléphone.

Deuxième essai, avec un titre en FLAC de quatre minutes : l'écoute durait plus que la chanson, ou s'arrêtait faute de sons. Corrections, à confirmer sur un vrai téléphone : à la fin d'un FLAC, le lecteur d'Android redonnait sans fin le dernier morceau, et un FLAC en 24 bits durait une fois et demie trop longtemps (reproduit et corrigé sur un téléphone simulé, `tools/android-voice.sh`) ; les fils de l'écoute n'ont plus la priorité la plus basse, celle des tâches d'arrière-plan, le décodeur attend les sons que le lecteur n'a pas encore téléchargés, et une écoute commencée continue sur un téléphone tiède, et attend une minute quand Echo quitte l'écran. Le journal donne la durée de chaque étape, à chaque minute de musique.

Changer la version d'ONNX Runtime demande de refaire le tableau de `ListeningParts.kt`.

## Modèles

| Fichier | Origine | Licence | Taille |
|---|---|---|---|
| `vocals.int8.onnx` | [Spleeter](https://github.com/deezer/spleeter) (Deezer), converti par [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) ; pris à la construction, somme SHA-256 vérifiée | MIT | 26 Mo |
| `sounds.int8.onnx` | [LyricsAlignment-Multilingual](https://github.com/jhuang448/LyricsAlignment-Multilingual) (J. Huang, E. Benetos, S. Ewert), converti par `tools/voice_model.py` | MIT | 5 Mo |

Changer un modèle ou le calage demande d'augmenter `VERSION` dans `HeardWords.kt` : les temps déjà gardés sont alors recalculés.
