# Les pubs à la radio

Pendant une pub, Echo baisse la station au dixième de son volume, puis rend le son. Trois façons de le savoir, chacune avec son interrupteur dans les réglages de développement (PC seulement) :

| Source | Ce qui se passe | Limites |
|---|---|---|
| La station l'annonce dans son flux | Baisse dès le premier son, pour la durée annoncée | Surtout à la connexion ; presque aucune station française n'annonce ses coupures |
| Le son | Echo écoute la station sur l'ordinateur, quelques secondes avant qu'elle soit entendue | Voir les mesures |
| Le bouton « C'est une pub » | Baisse jusqu'à la prochaine chanson annoncée, la fin des pubs ou 4 minutes | |

## Reconnaître une pub à son son

Rien ne quitte l'ordinateur. Chaque seconde, un modèle général des sons décrit les cinq dernières en 192 nombres ; un second, tout petit, en tire la chance que ce soit de la pub, d'après cette description et sa moyenne sur 3, 8 et 20 secondes. Le son baisse au-dessus de 95 %, et revient en dessous de 50 %. Une chanson annoncée ne suffit pas à rendre le son : les stations envoient souvent son titre trop tôt. « Remettre le son » laisse passer la coupure en cours.

Le code est dans `StationEar.kt` (module `voice`) et `AdBreaks.kt` (module `core`). Coût mesuré : 7 ms de calcul par seconde de radio.

| Fichier | Origine | Licence | Taille |
|---|---|---|---|
| `listen.int8.onnx` | [CED-tiny](https://github.com/RicherMans/CED), converti par [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), coupé avant sa dernière couche par `tools/advert_model.py` | Apache 2.0 | 6 Mo |
| `adverts.bin` | Appris par `tools/advert_model.py` sur des stations enregistrées, qui ne sont pas publiées | celle d'Echo | 3 Ko |

### Mesures

37 stations, 20 heures, un même jour. Chaque station est jugée par un modèle qui ne l'a jamais entendue :

- les 40 coupures sont reconnues, la moitié dans les 3 premières secondes, presque 9 sur 10 dans les 6 premières ;
- 93 % du temps de pub est baissé ;
- le son revient en général moins de 10 secondes après la dernière pub, au pire 31 ;
- 581 secondes sont baissées à tort, environ une demi-minute par heure. Plus de la moitié vient d'un récit dit sur fond de musique, à Europe 1.

Les mêmes pubs passent sur plusieurs stations le même jour : d'autres annonceurs seront un peu moins bien reconnus. Les stations étrangères n'ont été essayées que quelques minutes, sans pub.

```
python tools/advert_model.py measure <enregistrements>
ECHO_RECORDED=<dossier de .mp3> ./gradlew :app:test --tests '*HeardAdvertsTest' -i
```
