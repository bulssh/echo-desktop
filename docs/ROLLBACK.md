# Revenir à une version précédente

Chaque modification est un petit commit, et chaque push sur `main` publie un installateur
(`EchoDesktop-<version>-dev.<n>-x64.msi`) dans une préversion de l'onglet **Releases**.
On peut donc revenir à n'importe quelle brique qui marchait.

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
