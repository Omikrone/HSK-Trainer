# Hanzi Coach

Application Android native et hors ligne d’apprentissage du chinois simplifié (HSK 3.0, niveaux 1–6). L’interface est en français et repose sur Kotlin, Jetpack Compose et Material 3.

## État de la V1

La V1 comprend la navigation téléphone/tablette, les quatre espaces principaux, le diagnostic adaptatif, Room, DataStore, Hilt, WorkManager, les sauvegardes JSON et un modèle FSRS 6 séparé par compétence. Les séances reprennent après recréation de l’activité et combinent révisions dues, difficultés et nouveautés. Une fois la séance du jour épuisée, sa carte passe en « Séance terminée » et une révision libre reste offerte juste en dessous : elle rejoue les caractères déjà rencontrés, les plus fragiles d’abord, sans écrire le moindre état FSRS ni compter pour la validation d’un niveau — on peut donc enchaîner les séances dans la journée. L’écriture guidée/libre contrôle nombre, ordre, direction et géométrie des traits. Le catalogue embarqué contient 1 940 caractères et 5 399 entrées de vocabulaire HSK 3.0 des niveaux 1 à 6, avec pinyin, définitions françaises, tracés et médianes. Deux grilles de maîtrise, une par nature, colorent le catalogue niveau par niveau selon la stabilité FSRS ; celle du vocabulaire ne montre que les mots glossables, les seuls à recevoir une carte. La séance mêle caractères et vocabulaire : une carte de mot affiche le sens français et fait tracer le mot chinois case par case. Un mot n’est proposé qu’une fois tous ses caractères validés en écriture, et trois familles en sont exclues : les particules, classificateurs et démonstratifs nus, dont la traduction ne désigne aucune réponse exigible (champ `glossable`, curé dans `data/corrections/glossable.json`) ; et les mots d’un seul caractère, dont la carte poserait exactement la question de celle de leur caractère — ils sont réputés sus dès que leur caractère est validé en écriture, règle qu’appliquent aussi bien le déblocage des phrases à trou que la grille de vocabulaire. Une troisième carte demande la **prononciation** : l’objet est montré, sa lecture se tape au clavier latin, en chiffres (`wai4`) ou en accents (`wài`), le ton compris. Elle s’ouvre pour un caractère comme pour un mot dès que son écriture est validée, et sa première échéance est celle de la révision qui vient, pour n’alourdir aucune journée. Les lectures acceptées viennent de la liste HSK et non du dictionnaire, qui ne donne du caractère que sa première lecture — 的 y est `di2`, 行 `hang2` ; un caractère polyphonique accepte donc chacune de ses lectures, hors contexte aucune ne prime. La séance se termine par des **phrases à trou** : une phrase authentique dont un mot est masqué, à saisir au clavier chinois. C'est l'exercice qui enseigne les particules, que rien d'autre ne peut gloser. Une phrase n'est proposée que si tout ce qu'elle emploie est su et si son mot masqué est produisible. Ces cartes forment un bloc unique en fin de séance : Android ne permet pas de changer d'IME par programme, l'utilisateur ne bascule donc son clavier qu'une fois. Chacune des trois natures a son propre quota quotidien et son propre seuil de retard ; la progression de niveau HSK, elle, reste pilotée par les caractères seuls. L'installation ne pose plus qu'une question, la durée d'une séance : c'est le seul réglage sur lequel on ait un avis avant d'avoir travaillé une seule carte. Tout le reste — nouveaux caractères, mots et phrases par jour, exigence de mémorisation, thème sombre, reprise du triage — vit dans les **paramètres**, ouverts par l'engrenage en haut à droite ; chaque réglage s'y enregistre seul, les curseurs une fois immobiles. L'onglet « Progrès » porte en bas la **sauvegarde** : l'export écrit toute la progression — états FSRS, journal de révision, déclarations de triage et réglages — dans un fichier JSON déposé où l'on veut par le sélecteur de documents du système, et l'import le relit en remplaçant l'existant. C'est ce qui permet de réinstaller l'APK sans repartir de zéro, la base de progression étant en migration destructive. Rien de ce qui a été travaillé dans une séance du jour ne revient avant le lendemain, quelle que soit la compétence par laquelle on y reviendrait : sans cette règle, la vérification d’une déclaration de triage libérait le jour même les autres compétences du même caractère, échues ensemble, et une séance en appelait aussitôt une autre, à l’identique.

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
