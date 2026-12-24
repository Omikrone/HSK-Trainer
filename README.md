# Hanzi Coach

[![APK Android](https://github.com/Omikrone/HSK-Trainer/actions/workflows/android-apk.yml/badge.svg)](https://github.com/Omikrone/HSK-Trainer/actions/workflows/android-apk.yml)
![Statut : prototype](https://img.shields.io/badge/statut-prototype-orange)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![Licence MIT](https://img.shields.io/badge/licence-MIT-blue)](LICENSE)

**Une application Android hors ligne pour apprendre à lire et à écrire le chinois simplifié, du HSK 1 au HSK 6.**

Hanzi Coach fait tracer les caractères au doigt et vérifie chaque trait. Il planifie les révisions avec l’algorithme de répétition espacée FSRS 6 et ajuste lui-même le rythme d’apprentissage d’après les performances mesurées. L’interface est en français.

> **Statut : prototype (v0.1.0).** L’application est fonctionnelle de bout en bout, mais elle n’est pas publiée sur le Play Store, et la base de progression peut encore changer d’une version à l’autre (une sauvegarde JSON permet de conserver sa progression).

## Aperçu

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/accueil.png" width="200" alt="Écran d'accueil : objectif, séance du jour et rythme"><br><sub>Accueil et séance du jour</sub></td>
    <td align="center"><img src="docs/screenshots/trace-guide.png" width="200" alt="Tracé guidé du caractère 点, trait 6 sur 9"><br><sub>Découverte : tracé guidé</sub></td>
    <td align="center"><img src="docs/screenshots/ecriture-memoire.png" width="200" alt="Caractère 书 écrit de mémoire à main levée"><br><sub>Révision : écriture de mémoire</sub></td>
    <td align="center"><img src="docs/screenshots/reconnaissance.png" width="200" alt="Carte de reconnaissance : sens de 天气 parmi quatre"><br><sub>Reconnaissance du sens</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/grille-caracteres.png" width="200" alt="Grille de maîtrise des caractères du HSK 1"><br><sub>Grille de maîtrise</sub></td>
    <td align="center"><img src="docs/screenshots/progression.png" width="200" alt="Statistiques, activité et charge de révision à venir"><br><sub>Progression et charge à venir</sub></td>
    <td align="center"><img src="docs/screenshots/hsk-blanc.png" width="200" alt="Question de compréhension d'un HSK blanc chronométré"><br><sub>HSK blanc chronométré</sub></td>
    <td align="center"><img src="docs/screenshots/hsk-blanc-resultat.png" width="200" alt="Résultat d'un HSK blanc : 87 sur 100"><br><sub>Résultat par partie</sub></td>
  </tr>
</table>

<details>
<summary>Thème sombre</summary>
<br>
<table>
  <tr>
    <td><img src="docs/screenshots/sombre-accueil.png" width="200" alt="Accueil en thème sombre"></td>
    <td><img src="docs/screenshots/sombre-caracteres.png" width="200" alt="Grille des caractères en thème sombre"></td>
    <td><img src="docs/screenshots/sombre-progression.png" width="200" alt="Progression en thème sombre"></td>
  </tr>
</table>
</details>

## Fonctionnalités

- **Écriture vérifiée trait par trait** : nombre, ordre, direction et géométrie de chaque trait sont contrôlés, en mode guidé ou libre. Un rattrapage manuel couvre les cas où la reconnaissance se trompe.
- **Cinq types d’exercice** : tracé d’un caractère, tracé d’un mot case par case, reconnaissance du sens parmi quatre propositions, saisie du pinyin avec les tons et phrases à trou tirées de phrases authentiques.
- **Répétition espacée FSRS 6**, avec un état séparé pour chaque compétence (écrire, reconnaître, prononcer) : savoir lire un caractère ne dit rien de la capacité à l’écrire.
- **Rythme adaptatif** : le nombre de nouveautés par jour n’est pas un réglage. Il est recalculé chaque jour à partir du retard accumulé et du taux de réussite sur les 14 derniers jours.
- **Objectif daté** : on choisit un niveau HSK et une date. L’application en déduit la durée de séance nécessaire et affiche chaque jour l’écart entre le rythme demandé et le rythme réellement tenu.
- **HSK blanc chronométré** : 30 questions en 20 minutes, sur le modèle des épreuves écrites officielles, générées à partir du corpus de phrases.
- **Diagnostic initial** pour déclarer ce qu’on sait déjà, puis confirmation progressive par les exercices.
- **Suivi de progression** : grilles de maîtrise par niveau, historique d’activité, sauvegarde et restauration complètes en JSON.
- **100 % hors ligne** : catalogue embarqué de 1 940 caractères, 5 374 mots et 15 730 phrases, sans compte ni réseau.

## Points techniques

| Domaine | Ce qui a été fait |
| --- | --- |
| **Algorithme** | Implémentation de FSRS 6 en Kotlin pur, un planificateur de séance qui répartit un budget de temps entre découvertes, révisions et rattrapages, et un régulateur de rythme à boucle de rétroaction. |
| **Reconnaissance du tracé** | Comparaison géométrique des traits saisis avec les médianes de Make Me a Hanzi (ordre, sens, position, forme). |
| **Données** | Pipeline Python reproductible qui fusionne la liste officielle HSK 3.0, le dictionnaire CFDICT et Tatoeba (conversion traditionnel → simplifié, segmentation). Chaque source est épinglée par empreinte SHA-256, et le résultat est compilé en base SQLite au build. |
| **Persistance** | Deux bases Room (catalogue en lecture seule, progression avec migrations testées) et DataStore pour les réglages. |
| **Qualité** | 363 tests unitaires JVM, 25 tests instrumentés (requêtes et migrations Room) et 58 tests Python. La CI vérifie que la base embarquée correspond au schéma Room compilé. |
| **Build** | Tâche Gradle personnalisée qui génère la base du catalogue avant le packaging, et APK release minifié avec R8. |

## Stack

Kotlin · Jetpack Compose · Material 3 · Room · DataStore · Coroutines/Flow · Navigation Compose · AlarmManager · Gradle (Kotlin DSL) · Python 3 · GitHub Actions

L’architecture est en couches `domain` (logique métier pure, sans dépendance Android), `data` (dépôts Room/DataStore) et `ui` (écrans Compose et ViewModels), avec une injection de dépendances manuelle (`di/AppContainer.kt`).

```
app/src/main/java/fr/hanzicoach/
├── domain/     FSRS, planificateur de séance, régulation du rythme, validation des traits, pinyin
├── data/       dépôts, bases Room (catalogue, progression), sauvegarde JSON
├── ui/         écrans Compose : accueil, séance, caractères, progrès, HSK blanc, paramètres
├── reminder/   rappel quotidien
└── di/         conteneur de dépendances
tools/          pipeline Python de génération du catalogue et du corpus
data/           catalogue source, corrections manuelles, attributions
docs/           journal de conception
```

## Installer

L’APK de chaque version est disponible dans les [Releases](https://github.com/Omikrone/HSK-Trainer/releases). Android 8.0 (API 26) ou plus récent est requis. Il faut autoriser l’installation depuis une source inconnue.

Android n’accepte une mise à jour que si elle est signée avec la même clé que la version installée. Sinon, il faut désinstaller l’application, ce qui efface la progression : avant toute désinstallation, l’exporter depuis l’onglet Progrès (section Sauvegarde, bouton « Exporter »), puis la réimporter après l’installation. N’installer que `app-release.apk` : l’APK de debug de la CI est signé avec une clé recréée à chaque exécution, comme la release tant qu’aucune clé stable n’est configurée.

## Compiler

Prérequis : JDK 17, Android SDK 37 et Python 3.

```sh
./gradlew assembleDebug                      # APK de debug
./gradlew testDebugUnitTest                  # tests unitaires
./gradlew connectedDebugAndroidTest          # tests instrumentés (appareil ou émulateur)
python3 -m unittest discover -s tools -p 'test_*.py'
```

Sans réglage, la release est signée avec la clé de debug. Pour une clé stable, définir les variables d’environnement `HANZI_KEYSTORE_PATH`, `HANZI_KEYSTORE_PASSWORD`, `HANZI_KEY_ALIAS` et `HANZI_KEY_PASSWORD` (toutes ou aucune). La CI les tire des secrets du dépôt `HANZI_KEYSTORE_BASE64` (le keystore encodé en base64), `HANZI_KEYSTORE_PASSWORD`, `HANZI_KEY_ALIAS` et `HANZI_KEY_PASSWORD`. Ni le keystore ni ses mots de passe ne vont dans le dépôt. En CI, le `versionCode` prend le numéro d’exécution, pour que chaque APK puisse remplacer le précédent.

## Pour aller plus loin

Le [journal de conception](docs/CONCEPTION.md) détaille chaque règle de l’application et le problème concret qui l’a motivée : pourquoi le temps de réponse n’entre pas dans la note, pourquoi l’écriture suit les listes officielles 书写 plutôt que 认读, comment le rythme se régule, etc.

## Licence et données

Le code est distribué sous [licence MIT](LICENSE). Le catalogue embarqué combine des sources sous licences distinctes (HSK officiel, CFDICT en CC BY-SA 3.0, Make Me a Hanzi sous Arphic Public License, Tatoeba en CC BY 2.0 FR). Les attributions complètes sont dans [`data/NOTICE.md`](data/NOTICE.md).

---

Projet personnel réalisé par **Roman Nitzsche**.
