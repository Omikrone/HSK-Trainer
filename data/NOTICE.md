# Sources de données

Le catalogue généré combine plusieurs sources dont les licences sont distinctes du code MIT de l’application.

- Le vocabulaire et les caractères HSK proviennent du service officiel Chinese Test, rubrique « New HSK Test Syllabus », synchronisé le 18 août 2026.
- Les définitions françaises proviennent de [CFDICT / Chine Informations](https://chine.in/mandarin/dictionnaire/CFDICT/), distribué sous licence [Creative Commons Attribution-ShareAlike 3.0](https://creativecommons.org/licenses/by-sa/3.0/). Les corrections de `corrections/fr.json` sont redistribuées sous la même licence.
- Les tracés et médianes proviennent de Make Me a Hanzi. `graphics.txt` est distribué sous l’Arphic Public License.
- Les radicaux et décompositions idéographiques proviennent du même projet, fichier `dictionary.txt`, sous la même licence. `data/decompositions.json` n’en retient que les 1 940 caractères du programme HSK ; son empreinte SHA-256 est consignée dans `sources.lock.json`.

- Les phrases à trou proviennent de [Tatoeba](https://tatoeba.org/), exports `cmn`/`fra` du 20 août 2026, distribués sous licence [Creative Commons Attribution 2.0 France](https://creativecommons.org/licenses/by/2.0/fr/). L’attribution est obligatoire : le sous-corpus chinois placé en CC0 ne compte qu’une seule phrase. Les phrases retenues sont converties en caractères simplifiés et filtrées sur le programme HSK par `tools/sync_sentences.py` ; les empreintes SHA-256 des exports sont consignées dans `sentences-v1.json`.

Le fichier généré embarqué doit conserver ces attributions dans toute redistribution. La licence de Make Me a Hanzi est fournie dans son [référentiel source](https://github.com/skishore/makemeahanzi/blob/master/COPYING.md).
