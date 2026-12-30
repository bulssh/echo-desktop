# ADR-003 : portage Android

| Champ | Valeur |
|---|---|
| Statut | Accepté, première version en cours d'essai |
| Date | 2026-12-29 |
| Portée | Téléphones Android 8 (API 26) et plus, de 16:9 à 21:9, tenus droits ou à l'horizontale |

## Décision

L'application Android reprend le code de la version de bureau. `android/` est un projet Gradle séparé, avec son propre wrapper (AGP 9 et compileSdk 37.1, demandés par Compose 1.13) :

```
./android/gradlew -p android :app:assembleRelease
```

- Les modules `core`, `data`, `playback`, `voice` et `app/src/main/kotlin` sont compilés tels quels, sauf les fichiers de la liste `desktopOnly` de `android/app/build.gradle.kts`.
- Chaque fichier exclu qui reste nécessaire a un remplaçant du même nom dans `android/app/src/main/kotlin` : lecture par Media3 au lieu de mpv, session multimédia, WebView, extensions chargées par `DexClassLoader`.
- Dans le code partagé, ce qui ne vaut que pour un téléphone est derrière `!IS_DESKTOP` ; la version de bureau ne change pas.

## Interface

- Les pages défilent sous les barres : `LocalPageRoom` donne la place à laisser, nulle sur le bureau.
- Le verre dépoli (`ui/Glass.kt`) redessine la page avec le flou du système à partir d'Android 12 ; avant, la barre est seulement un peu transparente.
- L'en-tête pendant le défilement a quatre formes, au choix dans le mode développeur (`TopBarStyle`).
- La notification de lecture tient sur une ligne : depuis Android 13, le système dessine lui-même les cartes multimédias, en grand format. Exception : sur les téléphones Samsung à partir d'Android 15, le style multimédia est gardé, car il remplit la petite bulle de l'écran verrouillé.

## Conséquences

- Une modification du code partagé doit compiler des deux côtés : les workflows `CI` et `Android` le vérifient, le second essaie aussi l'APK sur un téléphone simulé (API 28 et 35).
- Pas encore portés : calage des paroles par l'écoute, moniteur de ressources, diagnostics.
- L'APK est signé avec une clé d'essai gardée dans le cache du CI. Si elle est perdue, une mise à jour demande de désinstaller l'application.
