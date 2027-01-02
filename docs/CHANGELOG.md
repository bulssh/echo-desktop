# Nouveautés

Versions stables précédentes : [0.3.0](releases/v0.3.0.md), [0.2.0](releases/v0.2.0.md), [0.1.0](releases/v0.1.0.md).
Préversions de référence de la 0.4.0 : [dev.158](releases/v0.4.0-dev.158.md), [dev.150](releases/v0.4.0-dev.150.md), [dev.116](releases/v0.4.0-dev.116.md), [dev.82](releases/v0.4.0-dev.82.md), [dev.42](releases/v0.4.0-dev.42.md).

## Prochaine version

### Nouveau
- **Sous-titres en direct des radios** (style Material 3, Windows) : l'onglet « Sous-titres » du lecteur écrit ce qui se dit en français, en anglais, en allemand ou en espagnol, chaque mot s'allumant quand il est entendu, et peut le traduire dans une cinquantaine de langues. Tout se fait sur l'ordinateur, sans compte. La langue est téléchargée au premier usage (58 Mo, 125 Mo pour l'espagnol, environ 23 Mo par traduction) ([détails](SOUS-TITRES.md)).

## [0.15.0](releases/v0.15.0.md)

### Nouveau
- **Moins de pubs à la radio, à l'essai (PC)** : Echo baisse le son au dixième pendant les pubs, puis le rend. Il se sert de ce que la station annonce et, pour les autres, reconnaît les pubs à leur son, sur l'ordinateur et sans rien envoyer. Un bouton « C'est une pub » fait de même à la demande. Les réglages sont dans ceux du mode développeur ([mesures et limites](RADIO.md)).
- **Paroles mot par mot dans plus de langues** : le calage par écoute comprend aussi le néerlandais, le portugais, le catalan, le roumain, le suédois, le danois, le norvégien et le polonais, et se débrouille avec les autres langues en lettres latines. Une ligne dans une autre langue que le reste de la chanson suit ses propres règles. Sans aucun temps donné, davantage de chansons se calent aussi en français, en anglais, en espagnol et en allemand ([mesures](PAROLES.md)).
- **Android : paroles mot par mot par l'écoute, expérimental** (Paramètres, Lecture) : éteint au départ. Un avertissement prévient que la fonction consomme beaucoup de ressources ; rien n'est téléchargé ni lancé avant d'avoir accepté.

### Amélioré
- **Une ligne par radio** : Radio Browser est rempli par ses utilisateurs, et une même radio y figure souvent plusieurs fois. Echo réunit ces fiches, garde le meilleur flux et passe au suivant s'il ne répond pas ; les autres se choisissent dans le lecteur. Le pays et la qualité sont écrits sous le nom. Les radios du même nom dans d'autres pays restent séparées, et les favoris et les stations épinglées sont conservés. Les mentions techniques comme « (AAC 192) » quittent les noms.
- **Logos des radios** : les logos au format SVG s'affichent. Quand une station n'a pas de logo ou que son adresse est morte, Echo le cherche dans les autres fiches de la même radio, puis sur son site, et écrit sinon ses initiales. L'icône d'un réseau social n'est plus prise pour celle d'une station, et un logo en largeur est montré en entier dans les listes.
- **Retour à l'accueil** : en revenant d'une page, l'accueil et les listes se retrouvent à l'endroit où ils ont été quittés, sans se recharger. Au bout d'une demi-heure, l'accueil est demandé à nouveau.
- **Images manquantes** : une pochette absente ou impossible à charger laisse un symbole de lecture au lieu d'une forme vide.
- **Recherche de radios** : les stations qui portent le nom cherché viennent en premier, avant les pays et les catégories.

### Corrigé
- **Lecteur d'une radio (Android)** : les onglets ne sont plus coupés et le bouton de la minuterie garde sa forme sur un écran étroit.
- **File d'attente (Android)** : un titre saisi près du bord de la liste ne la fait plus défiler tout seul, et le défilement est plus lent et régulier.
- **Choisir d'autres paroles** : une source qui n'a rien pour le titre n'apparaît plus dans la liste. Les résultats s'affichent dès que chaque source répond. Si un texte ne peut pas être chargé, un message court dans la langue d'Echo remplace l'erreur de l'extension.

## [0.14.1](releases/v0.14.1.md)

### Nouveau
- **Icône de l'application au choix** (Paramètres, Apparence) : dix couleurs de la fleur, sous Windows comme sous Android. Sous Windows, l'icône suit le lecteur par défaut, maintenant aussi dans la barre des tâches et sur les raccourcis, et une image personnelle (PNG, JPEG, WebP, ICO…) peut la remplacer dans la barre des tâches, la zone de notification et les raccourcis. Android n'affiche que des icônes contenues dans l'application : une image personnelle y devient un raccourci sur l'écran d'accueil.

## [0.14.0](releases/v0.14.0.md)

### Nouveau
- **Extensions installées toutes seules** : au premier lancement, sous Windows comme sous Android, Echo télécharge Deezer, YouTube Music, Spotify, Radio Browser, Better Lyrics et Genius depuis les publications de leurs auteurs. Aucune n'est contenue dans l'application. Une extension déjà installée n'est pas touchée, une extension désinstallée ne revient pas, et sans réseau Echo réessaie plus tard. La liste est dans `app.json` et se vide dans `config.json`.
- **Épingler à l'accueil** : une playlist, un mix, un album, un artiste ou une station s'épingle depuis son menu ou sa page. Les pochettes épinglées sont en haut de l'accueil, tous services réunis.
- **Recherche de radios** : le champ de Radio Browser trouve ensemble les pays, les catégories et les stations. Une catégorie et un pays se combinent (« jazz france »), et les pays se cherchent aussi dans la langue de l'interface.
- **File d'attente (Android)** : un appui long affiche trois barres à gauche des titres, à glisser pour les déplacer ; les points à droite ouvrent le menu d'un titre.

### Corrigé
- **« Lire ensuite »** : les titres ajoutés se suivent dans l'ordre où ils sont ajoutés. Le dernier ajouté passait devant les autres.
- **Flow et les ambiances de Deezer** : toucher leur pochette lance la lecture, qui continue avec d'autres titres à la fin. Rien ne se passait, car Echo ouvrait une page sans titres.
- **Titres aimés de Deezer (Android)** : ils sont en premier dans « Playlists suivies » même quand l'extension ne donne pas la playlist qui les contient ; Echo la compose alors avec l'onglet des titres de la bibliothèque.
- **Mises à jour des extensions** : Echo retient la dernière version publiée, et non la première de la liste de GitHub, qui n'est pas toujours dans l'ordre. Il pouvait proposer une version plus ancienne (Spotify) ou ne rien voir derrière une préversion sans fichier (Genius).

### Amélioré
- **Premier lancement** : Echo s'ouvre sur Unified, qui réunit les sources, quelle que soit la première extension installée.

## [0.13.0](releases/v0.13.0.md)

### Nouveau
- **Application Android** : Echo existe maintenant pour les téléphones Android 8 et plus, à partir du même code que la version Windows. Interface Material 3 à trois onglets, lecteur aux couleurs de la pochette, extensions `.eapk`, radios, paroles, égaliseur, téléchargements et commandes sur l'écran verrouillé. Construction et choix techniques : [ADR-003](ADR-003-portage-android.md).

### Amélioré
- **Paroles mot par mot** : quand la fiche d'un titre chez LRCLIB n'a pas les heures des mots, Echo cherche les autres fiches du même titre et de la même durée. Les réponses des services sont comparées et la plus complète est gardée. Des paroles sans aucun temps (Genius) prennent ceux d'un service si le texte est le même.

### Corrigé
- **Titre coupé avant la fin, ou passage au suivant après un saut** : avec les extensions qui livrent elles-mêmes le son, comme Deezer, Echo prenait ce qui restait à lire pour la taille du fichier dès que la lecture reprenait en cours de titre.
- **Ligne de paroles donnée d'un seul bloc** : ses mots s'allument un par un, au lieu de toute la ligne d'un coup.

## [0.12.6](releases/v0.12.6.md)

### Corrigé
- **Icône de la zone de notification** : avec le style Material 3, l'icône d'Echo près de l'horloge n'apparaissait pas. Elle était dessinée avant que le moteur graphique soit prêt, et l'échec était gardé jusqu'à la fermeture. Elle ne dépend plus de ce moteur, et un échec est noté dans le journal puis suivi d'un nouvel essai.

## [0.12.5](releases/v0.12.5.md)

### Corrigé
- **Changement d'écran** : la fenêtre principale gardait sa taille réelle en passant d'un grand écran à un petit, qu'elle couvrait presque entièrement. Elle s'adapte maintenant à l'écran où elle arrive et retrouve sa taille en revenant sur le précédent. Une fenêtre agrandie ou ancrée à un bord n'est pas touchée.

## [0.12.4](releases/v0.12.4.md)

### Corrigé
- **Blocage d'Echo sur certaines listes** : quand un service n'annonçait jamais la fin d'une playlist, d'un album ou d'une radio de titres, Echo la lisait sans fin, remplissait la mémoire puis se figeait. La lecture s'arrête maintenant dès que la même page revient ou que plus rien de nouveau n'arrive, et au plus tard à 200 titres pour une radio de titres et 20 000 pour une playlist ou un album.

## [0.12.3](releases/v0.12.3.md)

### Corrigé
- **Titre illisible** : un flux en morceaux dans un format inconnu (vu avec SoundCloud) provoquait une erreur par morceau, et les dernières étaient attribuées au titre suivant, ce qui faisait sauter le lecteur de l'un à l'autre. Il ne compte plus que pour une erreur, sans effet sur la suite de la file.
- **Autre flux du même titre** : quand un flux est dans un format inconnu, Echo essaie les autres flux proposés par le service avant d'afficher l'erreur.
- **Radios à plusieurs adresses** : une station qui donne une liste d'adresses n'est en erreur que si aucune ne répond.

## [0.12.2](releases/v0.12.2.md)

### Corrigé
- **YouTube Music, « loading failed »** : quand le service refuse l'adresse d'un titre, Echo en demande jusqu'à trois autres au lieu d'une seule avant d'afficher l'erreur. La cause du refus (code HTTP, format, date d'expiration) est notée dans le journal, sans l'adresse.

## [0.12.1](releases/v0.12.1.md)

### Corrigé
- **Radios et processeur** : pendant une station, le lecteur se redessinait à chaque paquet de son reçu, plus de 25 fois par seconde, même fenêtre réduite. La durée d'un direct, qui change sans cesse et ne sert à rien, n'est plus suivie.
- **Qualité affichée** : un morceau qui commence par un silence n'affiche plus un débit de 1 kbps. Le débit est relu un peu plus tard.
- **Paroles des vidéos YouTube Music** : elles reviennent quand une source les donne synchronisées, ce qui est le cas de la plupart des titres des playlists. Seul un texte sans temps, que l'écoute place mal sur une vidéo, n'est plus montré ; la recherche à la main reste possible.

## [0.12.0](releases/v0.12.0.md)

### Modifié
- **Écran de démarrage** : le logo s'anime sur une vitre dépolie qui laisse voir le bureau flouté, à la place de l'image sombre. Dans le style Light, le vinyle tourne.
- **Vidéos YouTube Music sans paroles** : une vidéo n'a souvent pas le même montage que la chanson, et aucune source ne donne de paroles calées dessus. Comme pour les radios, Echo n'y propose plus l'onglet ni le bouton « Paroles ». Rien ne change pour les chansons de YouTube Music ni pour les autres sources.
- **Lecteur en mode radio** (style Material 3) : le grand lecteur, le mini lecteur et la barre du bas ont leur propre présentation pendant une station. Une ligne « En direct » remplace la barre de temps, les favoris et l'arrêt programmé remplacent l'aléatoire et la répétition. Le logo de la station n'est plus rogné et son nom tient sur deux lignes. Le panneau montre les titres entendus et les stations en tuiles, avec leur cœur ; l'onglet « Infos » disparaît pour une radio.
- **Arrêt programmé** : « Fin du titre » n'est plus proposé pendant une station, dans les deux styles.

### Corrigé
- **Station précédente** : le bouton « Précédent » passe à la station d'avant même après quelques secondes d'écoute.

## [0.11.0](releases/v0.11.0.md)

### Ajouté
- **Titre en cours à la radio** : quand une station annonce ce qu'elle passe, le lecteur, le grand lecteur, le mini lecteur et les commandes multimédias de Windows montrent le titre et l'artiste, suivis du nom de la station. La pochette est cherchée sur Deezer, ou sur un autre service installé. Un texte qui ne se découpe pas en artiste et titre est montré tel quel ; une publicité ou le nom de la station est ignoré.
- **Titres entendus à la radio** : ils sont gardés avec leur heure et leur station, dans l'Historique et dans l'onglet « Infos » de la station. Un clic les recherche dans Deezer ; le menu relance la station ou copie l'artiste et le titre.

### Amélioré
- **Paroles sur un écran rapide** : au-delà de 90 Hz, le défilement des paroles n'utilise plus toutes les images de l'écran, environ 80 par seconde au lieu de 240. Il redessinait toute la fenêtre à chaque fois. Rien ne change à 60 Hz.

### Corrigé
- **Pochettes manquantes** : la recherche continue quand le titre quitte l'écran. Une pochette aperçue un instant n'était jamais remplacée.

## [0.10.2](releases/v0.10.2.md)

### Modifié
- **Radios sans paroles** : pendant une station, Echo ne propose plus l'onglet ni le bouton « Paroles », dans les deux styles, et n'en cherche plus. Le panneau et le grand lecteur montrent la file d'attente ; le mini lecteur referme ses paroles. Tout revient au titre suivant, comme on l'avait laissé.

### Corrigé
- **Bloc « Reprendre »** : plus de point isolé devant « 1 / 18 » quand le titre n'a pas d'artiste.
- **Pochettes manquantes** : la recherche d'une autre pochette sur Deezer lit maintenant les bons onglets de résultats. Si Deezer n'en a aucune, les autres sources installées sont essayées ; sans résultat, un carré aux couleurs du thème remplace le disque gris. Même correction pour la recherche de titres à ajouter à une playlist.
- **Paroles mot par mot** : plus de morceaux de lettres isolés pendant que la lumière avance. Le bas d'un « g » ou d'un « y » garde la couleur de son mot, et un mot soulevé n'emporte plus de bouts des mots voisins.
- **Paroles des vidéos YouTube Music** : un titre ou une vidéo lancé depuis la recherche est maintenant écouté comme les autres, et ses paroles se calent. L'extension n'y donne pas la durée : Echo prenait le titre pour une radio possible et ne le gardait pas dans le cache de lecture. Il demande maintenant sa longueur au serveur.

## [0.10.1](releases/v0.10.1.md)

### Corrigé
- **Bouton « Effets audio » du lecteur, style Material 3** : un second clic revient à la page ouverte avant les réglages. Le bouton reste allumé tant que les effets sont affichés.

## [0.10.0](releases/v0.10.0.md)

### Ajouté
- **Favoris des radios** : Echo garde lui-même les favoris des sources qui n'ont pas de « J'aime », comme Radio Browser. Un cœur sur chaque station et dans le lecteur l'ajoute ou la retire. Les favoris sont en tête de l'accueil, dans la Bibliothèque et, avec le style Material 3, dans le menu latéral déplié : un clic lance la station, « suivant » passe à la favorite suivante.
- **Recherche dans la page** : pour ces mêmes sources, un champ en haut de l'accueil et des longues listes filtre les pays, les catégories et les stations pendant la saisie, sans tenir compte des accents, et cherche aussi dans toute la source.

### Corrigé
- **Pochettes manquantes** : pour certains albums, souvent d'anciennes éditions, Deezer envoie un disque gris à la place de la pochette. Echo cherche alors sur Deezer le même titre, du même artiste, dans un autre album, et montre sa pochette. Elle est aussi écrite dans les nouveaux téléchargements.
- **Radios** : plus de point isolé devant la qualité du flux quand la station n'a pas d'artiste.
- **Couleur de la pochette** : elle est maintenant lue aussi pour les fichiers locaux et téléchargés, dans les deux styles ; le lecteur gardait la couleur du thème. Dans le style Material 3, une pochette en noir, blanc ou gris donne des couleurs neutres au lieu du bleu.
- **Icône YouTube Music du style Material 3** : le signe est centré.
- **Paroles sans aucun temps** : elles se calent aussi sur un clip qui ajoute une introduction ou une coupure, et sur des voix rappées. Le texte d'une autre chanson est encore mieux reconnu.
- **Paroles après un passage musical** : le premier mot de la ligne suivante attend que le chant reprenne, au lieu de s'allumer lentement pendant la musique. La note reste affichée jusque-là.

## [0.9.0](releases/v0.9.0.md)

### Ajouté
- **Paroles sans aucun temps** (Genius par exemple) : Echo écoute la voix pour trouver quand chaque ligne est chantée, dans les deux styles. Le début se cale en quelques secondes, pendant que le titre joue. Le texte d'une autre chanson est reconnu et reste affiché sans synchronisation ; les passages mal entendus s'allument ligne par ligne.
- **Titres en ligne, mot par mot** (style Material 3) : quand aucun service ne donne le temps des mots, Echo écoute le titre au fur et à mesure de son téléchargement. Rien n'est téléchargé deux fois. Il faut que le cache de lecture soit activé.

### Modifié
- **Logo du style Material 3** : une fleur unie, en haut du menu latéral, dans la couleur du lecteur. Elle suit le thème et la couleur de la pochette. À l'ouverture d'Echo et au clic, un point éclate en ondes qui rebondissent, reviennent et s'ouvrent en fleur ; au survol, elle vibre en s'inclinant. Le triangle devient une note pendant la lecture. L'icône de la barre des tâches prend aussi la couleur du lecteur, et ses pétales ne tournent plus.

### Amélioré
- **Fichiers téléchargés et locaux** : les premiers mots sont en place après quelques secondes, sans attendre la fin du calcul.

## [0.8.0](releases/v0.8.0.md)

### Ajouté
- **Passages instrumentaux dans les paroles** : quand la voix s'arrête, la ligne chantée s'estompe et des notes de musique animées prennent sa place. Elles s'allument une à une jusqu'à la reprise du chant. Une simple respiration entre deux lignes ne change rien. Vaut pour les deux styles, dans le panneau, le grand lecteur et le mini lecteur, dès que les paroles sont synchronisées.
- **Pochettes des playlists** : une playlist sans vraie image, que le service représente par une couleur unie et son nom, est montrée avec les pochettes de ses titres. « Coups de cœur » garde la sienne, et rien n'est modifié sur le service.
- **Première ouverture** : une nouvelle installation s'ouvre avec le style Material 3 et propose, dans un petit avis en haut, de choisir l'autre style ou d'ignorer. Une installation existante garde son style.

### Modifié
- **Pochettes du style Material 3** : dans les rangées de titres et d'albums, comme « Mixes inspirés par » et « Nouveautés pour toi », chaque place a sa propre forme. Au survol, celle d'un album s'ouvre pour montrer plus de l'image.
- **Icônes des sources du style Material 3** : dans le menu latéral et la liste des sources, un signe redessiné remplace le logo du service, avec une forme et une teinte pour chacun.
- **Mini-lecteur du style Material 3** : les paroles flottent sur le bureau, sans fond, comme dans le style Light.

### Corrigé
- **Curseurs** (son, avancement, égaliseur) : le contour ne reste plus après un clic. Il n'apparaît que pour un curseur atteint avec `Tab`.
- **Accueil Deezer** : « Nouveautés pour toi » avant Flow aussi dans l'onglet Deezer d'Unified.
- **Paroles mot par mot** : l'écoute de la voix rend plus vite la mémoire qu'elle utilise.
- **Mémoire** : la réserve d'images de la carte graphique est limitée à 96 Mo au lieu de 256.
- **Paroles d'une autre chanson, parfois dans une autre langue** : une source qui ne donne que le titre peut répondre avec un homonyme. Son texte est maintenant comparé à celui d'une source qui nomme l'artiste. S'ils diffèrent, Echo affiche les bonnes paroles, synchronisées si elles existent, sinon en texte simple. Vaut pour les deux styles et pour les nouveaux téléchargements ; les paroles choisies à la main ou déjà enregistrées ne changent pas.
- **Mini-lecteur du style Material 3** : la ligne de lecture ne passe plus sur la pochette et les boutons.
- **Mini-lecteur** : il prend les couleurs de la pochette en cours, comme la fenêtre principale, quand ce réglage est actif.

## [0.7.0](releases/v0.7.0.md)

### Amélioré
- **Paroles mot par mot** (style Material 3) des fichiers téléchargés et locaux : Echo écoute la voix du morceau, sur l'ordinateur et sans aucun serveur, pour allumer chaque mot quand il est chanté, au lieu de l'estimer d'après les syllabes. Sur 79 chansons annotées, le temps passé à deux mots ou plus du bon passe de 12,7 % à 1,6 %. Le calcul a lieu une fois par chanson, puis il est gardé. [Fonctionnement et mesures](PAROLES.md).
- **Paroles toutes en avance ou en retard** : recalées sur la voix pour ces mêmes fichiers.
- **Démarrage du style Material 3** : ses éléments font maintenant partie de la préparation du démarrage rapide, qui ne connaissait que ceux du style Light.

## [0.6.1](releases/v0.6.1.md)

### Modifié
- **Style Material 3** : l'onde musicale et son réglage n'y sont plus. Le style Light les garde.
- **Pochettes du style Material 3** : une forme par contenu. Carré arrondi pour un album, trèfle pour une playlist, biscuit pour une radio ou un mix. Le nom est centré dessous, et seuls les contenus présents sur l'ordinateur portent un repère. La première rangée de l'accueil suit la même règle.

### Amélioré
- **Accueil Deezer** : « Nouveautés pour toi » prend la place de « Flow, la bande-son de tes émotions », qui passe tout en bas.
- **Animations** : elles avancent toutes au même rythme, ce qui redessine la fenêtre moins souvent pendant la lecture.

### Corrigé
- **Style Material 3** : le coin arrondi des cartes ne coupe plus la première lettre du texte sous les pochettes.
- **Reprise** : quand le premier chargement échoue après l'ouverture d'Echo, le titre reprend à la position enregistrée au lieu du début.
- **Premier démarrage d'une version** : la préparation du démarrage rapide s'arrête quand Echo se ferme. Deux préparations pouvaient tourner en même temps.

## [0.6.0](releases/v0.6.0.md)

### Ajouté
- **Deux styles au choix** dans Réglages > Apparence : « Light », l'interface habituelle, inchangée, et « Material 3 », une interface entièrement différente. Le changement s'applique au redémarrage d'Echo, proposé sur place ; la file et la position sont gardées.
- **Style Material 3** : menu latéral extensible, bloc « Reprendre » à l'accueil, barre de lecture à onde, réglages rangés par catégories, grand lecteur avec pochette découpée, boutons qui changent de forme.
- **Icône propre au style Material 3** : une fleur dont les pétales tournent pendant la lecture et dont le triangle devient une note. Elle s'applique à la fenêtre, à la barre des tâches et aux raccourcis d'Echo.
- **Paroles mot par mot** (style Material 3) : avec le vrai minutage des mots quand une extension de paroles, Better Lyrics ou la base ouverte LRCLIB le donne, sinon avec un minutage calculé à partir de celui de la ligne, selon les syllabes et le rythme de la chanson. Le vrai minutage est enregistré avec les nouveaux téléchargements ; un fichier qui a déjà ses paroles n'interroge aucun serveur.

### Corrigé
- **Réglages** : un fichier de réglages, de configuration, de paroles ou d'égaliseur enregistré avec le Bloc-notes ou PowerShell est lu normalement. Les réglages étaient pris pour abîmés et remis à zéro.
- **Cache de lecture** : garde aussi les titres dont l'extension n'indique la durée que dans ses listes.
- **Diagnostics** : un titre qui ne s'ouvre pas n'est plus compté comme un premier son.

## [0.5.0](releases/v0.5.0.md)

### Amélioré
- **Style unifié** : tous les écrans reprennent celui du grand lecteur, avec le fond flouté aux couleurs de la pochette, les mêmes boutons, champs, menus et arrondis, et cinq tailles de texte. La couleur d'accent ne sert plus qu'aux interrupteurs et à l'onde sonore. Le thème clair et le mini-lecteur suivent les mêmes règles.

### Corrigé
- **Plein écran** : une fenêtre agrandie redevient normale avec `Échap` ou le bouton.
- **Barre espace** : lecture et pause même après un clic sur un bouton. Après un déplacement avec `Tab`, elle active le bouton choisi.
- **Téléchargements** : le bouton s'appelle « Retirer de la liste », car les fichiers restent sur le disque.
- **Réglages** : la taille du cache de lecture se met à jour sans rouvrir la page.

## [0.4.1](releases/v0.4.1.md)

### Ajouté
- **Grand lecteur en plein écran** : bouton en haut à droite, `Échap` pour en sortir.
- **Mode développeur**, tout en bas des Réglages, désactivé par défaut : diagnostics, moniteur de ressources et journaux n'apparaissent qu'une fois activé. Leurs réglages ne changent pas.

### Amélioré
- **Grand lecteur** redessiné : un seul fond aux couleurs de la pochette, commandes compactes à gauche, grandes paroles à droite, onglets File, Paroles et Infos en haut. L'onde sonore reste dans la barre latérale.
- **Mini-lecteur** : le bouton qui rouvre la fenêtre principale affiche l'accueil. Un double-clic sur la pochette ou le titre ouvre toujours le grand lecteur.

## [0.4.0](releases/v0.4.0.md)

### Ajouté
- **Playlists et J'aime** pour la musique locale ; playlists mélangeant plusieurs services, « Enregistrer » et téléchargements dans Unified.
- **45 langues** d'interface, dont l'arabe, l'hébreu et le persan de droite à gauche.
- **Barre des tâches** : boutons sous la miniature et sources au clic droit.
- **Réglages audio propres à un titre**, basses adaptées à chaque titre (option), qualité selon la connexion.
- **Musique locale** : nouveaux fichiers vus sans redémarrer, `F5`, fichiers déposés sur la fenêtre.
- **Paroles** : choix à la main, et lecture hors ligne des paroles enregistrées avec un fichier.
- **Cache de lecture** : un titre déjà écouté est relu sans être téléchargé à nouveau. Taille réglable, 250 Mo par défaut.
- **Téléchargements** : progression sur l'icône de la barre des tâches, notification Windows à la fin si Echo n'est pas au premier plan.
- **Minuterie de sommeil** de 120 minutes.
- **Diagnostics locaux**, à couper dans les Réglages. Rien n'est envoyé.
- Confirmation avant d'installer ou de retirer une extension, contrôle de l'espace disque, couleur personnalisée.

### Amélioré
- **Démarrage** : 1,40 s à chaud sur la machine de test, contre 2,8 s au début de la 0.4.0.
- **Mini-lecteur** : paroles sur fond transparent, lisibles sur tout fond ; double-clic, volume, retour à la fenêtre.
- **Ralenti** sans changement de hauteur : son propre.
- **Bluetooth Multipoint** : la sortie audio est libérée en pause.

### Corrigé
- Raccourcis de la fenêtre (`Alt`+flèches, `F5`, `F11`, `Ctrl+K`, `Ctrl`+flèches), redevenus actifs.
- Icône d'Echo visible en petit sur fond sombre, fenêtre de connexion traduite, message clair quand une extension échoue.
- Touches média du clavier, bouton répéter, ouverture en pause.
- Volume qui baissait en renforçant les basses.
- Titres sautés quand le flux est coupé.
- Paroles décalées ou sans rapport avec le titre.
- Pochettes des fichiers locaux et de la file restaurée.
