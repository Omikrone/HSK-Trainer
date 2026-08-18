# Hanzi Coach

Application Android native et hors ligne d’apprentissage du chinois simplifié (HSK 3.0, niveaux 1–6). L’interface est en français et repose sur Kotlin, Jetpack Compose et Material 3.

## État de la V1

Le socle comprend la navigation téléphone/tablette, les quatre espaces principaux, Room, DataStore, Hilt, WorkManager, un modèle de progression séparé par compétence, la composition adaptative des séances, la normalisation français/pinyin et le contrôle géométrique des traits. Le catalogue embarqué contient 1 940 caractères et 5 399 entrées de vocabulaire HSK 3.0 des niveaux 1 à 6, avec pinyin, définitions françaises, tracés et médianes.

`tools/sync_catalog.py` fabrique un catalogue déterministe depuis le service officiel HSK, CFDICT et Make Me a Hanzi. La génération échoue sur les doublons, champs linguistiques absents et caractères sans traits/médianes. Les versions sont enregistrées par empreinte SHA-256 dans l’asset généré. Voir `data/NOTICE.md` pour les attributions.

## Construire

Prérequis : JDK 17 ou 21 et Android SDK 35.

```sh
./gradlew test assembleDebug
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
