# Echo Desktop — notes de version

Portage Windows de l'application Echo (usage personnel, ne pas redistribuer l'installateur). Nouveautés : `docs/CHANGELOG.md`.

## Installation
- Installateur MSI **par utilisateur** (aucun droit administrateur) ; raccourci dans le menu Démarrer.
- L'installateur n'est **pas signé** : Windows SmartScreen affichera « Windows a protégé votre ordinateur ». Cliquer sur « Informations complémentaires » puis « Exécuter quand même ». Vérifier l'empreinte SHA-256 publiée avec la version (`Get-FileHash .\EchoDesktop-*.msi`).

## Désinstallation
Paramètres Windows → Applications → Echo Desktop → Désinstaller. Les données utilisateur restent (voir `docs/TESTS.md`, section désinstallation) :
- `%LOCALAPPDATA%\EchoDesktop` (réglages, comptes chiffrés, extensions installées, cache, journaux) ;
- `Musique\Echo` (morceaux téléchargés) ;
- la clé `HKCU\Software\Classes\echo` (protocole `echo://`).
