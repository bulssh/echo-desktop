# Essais rapides, sans GitHub

GitHub ne sert plus qu'aux versions validées. Une petite modification se voit et se vérifie sur la machine de développement.

## Quel outil pour quoi

| Besoin | Outil | Temps mesuré |
|---|---|---|
| Voir une modification de l'interface, version PC | Compose Hot Reload, `tools/dev.sh` | 1,4 à 3,7 s, sans relancer Echo |
| Ouvrir Echo depuis les sources | `tools/dev.sh start` | 10 à 12 s, 46 s à froid |
| Compiler l'application Android, essai | `:app:assembleDebug --configuration-cache` | 6 s |
| Compiler l'application Android, version | `:app:assembleRelease --configuration-cache` | 19 à 23 s |
| Tests de l'interface (`:app:test`) | Gradle | 31 s |
| Tous les tests et detekt | `./gradlew test detekt` | 1 min 24 s |
| Installateur `.msi`, tests sous Windows, publication | GitHub Actions | 5 à 6 min |

Mesures sur une machine Linux de 4 cœurs, Gradle déjà démarré. La première compilation après un démarrage à froid prend 1 à 3 min.

## Version PC

Compose Hot Reload est fourni par le plugin Compose (1.10 et suivants) : aucune dépendance à ajouter. Il demande un JetBrains Runtime, celui d'Android Studio (dossier `jbr`) convient.

```shell
export ECHO_JBR=/chemin/vers/jbr
tools/dev.sh start          # Echo s'ouvre ; chaque fichier enregistré s'y applique
tools/dev.sh shot vue.png   # capture ; signale une erreur de compilation
tools/dev.sh click 208 510
tools/dev.sh log
tools/dev.sh stop
```

Sous Linux, il faut aussi `libmpv2`, `xvfb`, `xdotool` et `imagemagick`. Echo utilise alors son propre dossier de données (`-Pecho.devHome`) : la version installée n'est pas touchée.

Sous Windows (pas encore essayé) :

```shell
gradlew.bat :app:hotRun --auto -Pcompose.reload.jbr.binary=<Android Studio>\jbr\bin\java.exe -Pecho.devHome=<dossier d'essai> -Pecho.devResources=<Echo installé>\app\resources
```

À relancer après une modification du démarrage (`Main.kt`), d'un état global ou d'une ressource.

## Android

`./android/gradlew -p android :app:assembleDebug --configuration-cache`, puis `adb install -r`. Laisser Gradle tourner entre deux essais.

Compose Hot Reload existe aussi pour Android, à titre expérimental. Il n'est pas retenu : il refuse la bibliothèque de compatibilité Java dont l'application se sert (`isCoreLibraryDesugaringEnabled`) et toute nouvelle fonction ou lambda.

## Ce que GitHub reste seul à vérifier

L'installateur, les tests propres à Windows (touches multimédias, barre des tâches), le démarrage de la version installée, l'audit des dépendances et la recherche de secrets.
