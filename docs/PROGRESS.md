# Suivi d'avancement

## Point d'étape — 2026-12-15 23:05 (fin de Phase 0)

| Élément | Contenu |
|---|---|
| Phase en cours / % estimé | Phase 0 terminée (100 %) ; Phase 1 démarrée (0 %). Global ≈ 8 % |
| Fait depuis le dernier point | Analyse amont (`main`, fork nightly identique, branche `compose`), analyse des extensions Deezer / Spotify / YouTube Music / EchoDown, `FEATURES.md` (≈ 140 fonctionnalités), `ADR-001` (Kotlin/JVM + Compose Desktop), licence UPL confirmée (dépôt privé, usage perso), squelette du dépôt |
| Nature de la réflexion en cours | Chargeur d'extensions `.eapk` (conversion dex → JVM + couche Android), squelette Gradle multi-modules |
| Points bloquants | Les Releases GitHub des extensions ne sont pas téléchargeables depuis l'environnement de dev : la compatibilité réelle sera validée dans la CI GitHub Actions (réseau ouvert) et sur le PC Windows |
| Temps restant estimé | ≈ 4 jours de travail effectif (échéance 20/12) |
| Outils / dépendances nécessaires | JDK 21, Gradle, Compose Multiplatform 1.13, dex2jar 2.4, libmpv, JCEF, WiX 3 (runner Windows CI), Rust (DLL Windows) |

## Journal

| Date | Phase | Résumé |
|---|---|---|
| 2026-12-15 | 0 | Étude, inventaire, choix technique |

## Reprise (pour la prochaine session)

1. Lire `docs/ADR-001-choix-technique.md` §3–4 (architecture et décisions).
2. Lire le dernier point d'étape ci-dessus et la section « Prochaines étapes ».

### Prochaines étapes
- Phase 1 : squelette Gradle (`core`, `extensions`, `playback`, `data`, `platform-windows`, `app`), CI GitHub Actions.
