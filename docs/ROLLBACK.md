# Revenir à une version précédente

L'onglet **Releases** garde la dernière version et quelques versions de référence, avec leurs notes.
Les modifications sont de petits commits : une brique peut aussi être retirée seule dans le code.

## Versions de référence

| Version | Intérêt |
|---|---|
| v0.4.0-dev.158 | Dernière version contrôlée à l'écran, à préférer ; avant le cache de lecture |
| v0.4.0-dev.150 | Contrôlée à l'écran ; raccourcis de la fenêtre sans effet |
| v0.4.0-dev.116 | Contrôlée à l'écran ; avant l'ajout des langues et de l'archive de démarrage |
| v0.4.0-dev.82 | Avant les playlists locales et les boutons de la barre des tâches |
| v0.4.0-dev.42 | Contrôlée à l'écran ; première version avec les diagnostics |

Les autres préversions de la 0.4.0 ont été retirées. Un installateur dev.99, dev.101, dev.103 ou dev.105 encore présent sur un ordinateur ne doit pas être installé : l'ouverture y dure 14 à 16 s.

## Sur le PC (2 minutes)

1. Récupérer le MSI voulu (onglet Releases, préversions comprises), ou en choisir un déjà gardé
   dans `%LOCALAPPDATA%\EchoDesktop\installers`.
2. Lancer le script installé avec l'application :

   ```powershell
   $s = Get-ChildItem "$env:LOCALAPPDATA\Echo Desktop" -Recurse -Filter rollback.ps1 | Select-Object -First 1
   powershell -ExecutionPolicy Bypass -File $s.FullName
   ```

   Sans argument, il liste les installateurs gardés et demande lequel installer.
   Avec `-Msi <fichier>`, il installe ce fichier. Il désinstalle d'abord la version en place
   (Windows Installer refuse d'installer une version plus ancienne par-dessus une plus récente),
   puis installe la version choisie. Les réglages, comptes, téléchargements et journaux
   (`%LOCALAPPDATA%\EchoDesktop`) sont conservés.

Chaque MSI installé par le script y est copié, pour pouvoir y revenir plus tard.

## Dans le code

Les commits sont petits et indépendants (Conventional Commits). Pour retirer une brique :
`git revert <commit>` puis push : la CI reconstruit un MSI sans cette brique.
