# Plex dans Echo Desktop

Echo reste un lecteur : il ne contient aucun service de musique. Jellyfin est pris en charge par une
**extension Echo tierce** (dépôt d'extensions « extension »). Aucune extension Echo pour Plex n'existant,
ce dépôt en fournit une, construite exactement comme les autres extensions et **installée à part**.

| Élément | Choix |
|---|---|
| Où | Module Gradle `plex-extension/` (Kotlin, API Echo `common`) |
| Livraison | `echo-plex-extension.eapk`, publié à côté du `.msi` dans chaque release ; jamais inclus dans l'installateur |
| Chargement | Même chemin que toute extension : `.eapk` → conversion dex → JVM → chargeur isolé (testé en CI) |
| Lecture | Fichier original du serveur (lecture directe, FLAC compris), aucun transcodage |
| Données | Jeton dans un en-tête `X-Plex-Token`, jamais dans une URL |

## Installer et se connecter

1. Télécharger `echo-plex-extension.eapk` depuis la release GitHub.
2. Echo → **Extensions** → **Installer depuis un fichier** (ou double-clic sur le fichier `.eapk`).
3. Extension **Plex** → **Réglages** → **Comptes**, puis au choix :

| Méthode | Champs | Quand l'utiliser |
|---|---|---|
| Compte Plex | e-mail ou nom d'utilisateur, mot de passe, code 2FA si activé | Cas général : tous les serveurs du compte (possédés ou partagés) sont proposés |
| Adresse + jeton | `http://IP:32400` et `X-Plex-Token` | Serveur local sans passer par plex.tv |

Chaque serveur devient un « compte » Echo : on change de serveur comme on change de compte.

## Fonctionnalités

| Fonction | Plex utilisé |
|---|---|
| Accueil : ajoutés récemment, écoutés récemment, les plus écoutés, playlists | `/library/sections/{id}/all` triés |
| Bibliothèque : albums, artistes, titres, playlists (pagination 50) | idem + `/playlists?playlistType=audio` |
| Recherche (musique uniquement) | `/hubs/search` |
| Pages album, artiste, playlist | `/library/metadata/{id}`, `/children`, `/allLeaves`, `/playlists/{id}/items` |
| J'aime ↔ note 5 étoiles | `PUT /:/rate` |
| « En cours de lecture » dans Plex, marquer comme écouté | `/:/timeline`, `/:/scrobble` |
| Plusieurs bibliothèques musicales | fusionnées, libellées par bibliothèque à l'accueil |
| Changement de réseau | adresses essayées dans l'ordre : locale, distante, relais Plex |

Non pris en charge (pas d'équivalent nécessaire pour l'usage visé) : modification des playlists Plex,
radios Plex, paroles Plex, transcodage.

## Sécurité

| Risque | Mesure |
|---|---|
| Mot de passe Plex | Envoyé une seule fois à `https://plex.tv`, jamais stocké |
| Jeton d'accès | Stocké uniquement dans le compte Echo, chiffré (AES-GCM, clé protégée par DPAPI) |
| Jeton dans les fichiers d'état | `queue.json` et `downloads.json` sont désormais chiffrés eux aussi (ils contiennent les en-têtes des requêtes d'images) |
| Jeton vers un autre hôte | Redirections HTTP non suivies, jeton jamais dans les URL |
| Entrées | Adresses `http(s)` uniquement, sans identifiants intégrés ; identifiants Plex numériques uniquement (pas de traversée de chemin) ; réponses limitées à 32 Mo |

## Développement

```bash
./gradlew :plex-extension:test     # tests (faux serveur Plex + chargement du .eapk comme l'application)
./gradlew :plex-extension:eapk     # produit plex-extension/build/eapk/plex.eapk
```
