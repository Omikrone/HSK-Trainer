# Hanzi Coach

Application Android native et hors ligne d’apprentissage du chinois simplifié (HSK 3.0, niveaux 1–6). L’interface est en français et repose sur Kotlin, Jetpack Compose et Material 3.

## État de la V1

Le socle comprend la navigation téléphone/tablette, les quatre espaces principaux, Room, DataStore, Hilt, WorkManager, un modèle de progression séparé par compétence, la composition adaptative des séances, la normalisation français/pinyin et le contrôle géométrique des traits. Les écrans catalogue restent vides tant qu’un corpus validé n’a pas été produit.

Le corpus HSK n’est volontairement pas recopié dans ce dépôt initial. `tools/import_catalog.py` fabrique un catalogue déterministe à partir d’un export HSK enrichi de définitions françaises et des graphismes Make Me a Hanzi. La génération échoue sur les doublons, champs linguistiques absents et caractères sans traits/médianes.

## Construire

Prérequis : JDK 17 ou 21 et Android SDK 35.

```sh
./gradlew test assembleDebug
```

## Import du catalogue

```sh
python3 tools/import_catalog.py \
  --hsk data/source/hsk-fr.json \
  --graphics data/source/graphics.json \
  --output app/src/main/assets/catalog-v1.json
```

Les corrections françaises doivent rester dans les sources versionnées afin que chaque version du catalogue soit reproductible et auditée.

