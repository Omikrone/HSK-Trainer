# Sources de données

Le catalogue généré combine plusieurs sources dont les licences sont distinctes du code MIT de l’application.

- Le vocabulaire et les caractères HSK proviennent du service officiel Chinese Test, rubrique « New HSK Test Syllabus », synchronisé le 18 août 2026.
- Les définitions françaises proviennent de [CFDICT / Chine Informations](https://chine.in/mandarin/dictionnaire/CFDICT/), distribué sous licence [Creative Commons Attribution-ShareAlike 3.0](https://creativecommons.org/licenses/by-sa/3.0/). Les corrections de `corrections/fr.json` sont redistribuées sous la même licence.
- Les tracés et médianes proviennent de Make Me a Hanzi. `graphics.txt` est distribué sous l’Arphic Public License.
- Les radicaux et décompositions idéographiques proviennent du même projet, fichier `dictionary.txt`, sous la même licence. `data/decompositions.json` n’en retient que les 1 940 caractères du programme HSK ; son empreinte SHA-256 est consignée dans `sources.lock.json`.

Le fichier généré embarqué doit conserver ces attributions dans toute redistribution. La licence de Make Me a Hanzi est fournie dans son [référentiel source](https://github.com/skishore/makemeahanzi/blob/master/COPYING.md).
