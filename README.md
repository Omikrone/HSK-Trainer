# Hanzi Coach

Application Android native et hors ligne d’apprentissage du chinois simplifié (HSK 3.0, niveaux 1–6). L’interface est en français et repose sur Kotlin, Jetpack Compose et Material 3.

## État de la V1

La V1 comprend la navigation téléphone/tablette, les quatre espaces principaux, le diagnostic adaptatif, Room, DataStore, Hilt, WorkManager, les sauvegardes JSON et un modèle FSRS 6 séparé par compétence. Les séances reprennent après recréation de l’activité et combinent révisions dues, difficultés et nouveautés. Une fois la séance du jour épuisée, sa carte passe en « Séance terminée » et une révision libre reste offerte juste en dessous : elle rejoue les caractères déjà rencontrés, les plus fragiles d’abord, sans écrire le moindre état FSRS ni compter pour la validation d’un niveau — on peut donc enchaîner les séances dans la journée. L’écriture guidée/libre contrôle nombre, ordre, direction et géométrie des traits. Le catalogue embarqué contient 1 940 caractères et 5 399 entrées de vocabulaire HSK 3.0 des niveaux 1 à 6, avec pinyin, définitions françaises, tracés et médianes. Deux grilles de maîtrise, une par nature, colorent le catalogue niveau par niveau selon la stabilité FSRS ; celle du vocabulaire ne montre que les mots glossables, les seuls à recevoir une carte. La séance mêle caractères et vocabulaire : une carte de mot affiche le sens français et fait tracer le mot chinois case par case. Un mot n’est proposé qu’une fois tous ses caractères validés en écriture, et les particules, classificateurs et démonstratifs nus en sont exclus — leur traduction ne désigne aucune réponse exigible (champ `glossable`, curé dans `data/corrections/glossable.json`). La séance se termine par des **phrases à trou** : une phrase authentique dont un mot est masqué, à saisir au clavier chinois. C'est l'exercice qui enseigne les particules, que rien d'autre ne peut gloser. Une phrase n'est proposée que si tout ce qu'elle emploie est su et si son mot masqué est produisible. Ces cartes forment un bloc unique en fin de séance : Android ne permet pas de changer d'IME par programme, l'utilisateur ne bascule donc son clavier qu'une fois. Chacune des trois natures a son propre quota quotidien et son propre seuil de retard ; la progression de niveau HSK, elle, reste pilotée par les caractères seuls.

`tools/sync_catalog.py` fabrique un catalogue déterministe depuis le service officiel HSK, CFDICT et Make Me a Hanzi. `tools/sync_sentences.py` fabrique le corpus de phrases depuis les exports Tatoeba : jointure des trois fichiers `cmn`/`fra`, conversion du traditionnel en simplifié (`opencc-python-reimplemented`), puis segmentation gloutonne sur les mots du catalogue — 15 810 phrases retenues sur 19 291, dont 1 185 au niveau 1. Les deux fichiers produits sont commités ; ni le réseau ni opencc ne sont nécessaires pour compiler l'application. La génération échoue sur les doublons, champs linguistiques absents et caractères sans traits/médianes. Les versions sont enregistrées par empreinte SHA-256 dans l’asset généré. Voir `data/NOTICE.md` pour les attributions.

## Construire

Prérequis : JDK 17 ou 21 et Android SDK 35.

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew connectedDebugAndroidTest # avec un appareil ou émulateur actif
python3 -m unittest discover -s tools -p 'test_*.py'
```

## Import du catalogue

```sh
python3 tools/sync_catalog.py \
  --words 'https://www.chinesetest.cn/api/hsk/outline/glossaryPage?type=1&current=1&size=20000' \
  --characters 'https://www.chinesetest.cn/api/hsk/outline/hanziPage?current=1&size=20000' \
  --cfdict 'https://chine.in/assets/cfdict/cfdict.u8' \
  --graphics /chemin/vers/makemeahanzi/graphics.txt \
  --output app/src/main/assets/catalog-v1.json
```

Les corrections françaises doivent rester dans les sources versionnées afin que chaque version du catalogue soit reproductible et auditée.
