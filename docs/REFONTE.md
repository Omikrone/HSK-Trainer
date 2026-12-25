# Refonte « Hanzi Coach » : ce que dit la maquette validée

Maquette validée par Roman le 25/12/2026 (artefact privé « Hanzi Coach — refonte », version 1798157076-ec94). Ce document en garde l'essentiel pour l'implémentation : décisions, écrans, règles de séance. L'avancement est suivi dans [REFONTE-AVANCEMENT.md](REFONTE-AVANCEMENT.md).

> Même méthode, nouveau visage. Un bouton pour démarrer, des séances courtes et variées.

## Exigences de Roman, partout dans l'application

- Plus simple et plus agréable pour un humain ; interface **et** séances vraiment adaptatives, jamais répétitives.
- Thème de la maquette (sobre, sans-serif, caractères mis en avant).
- **Jamais de passage automatique** après une réussite : on appuie sur « Continuer ».
- Très peu de texte.
- **Tout mot en caractères est suivi de sa traduction française entre parenthèses**, sauf si elle donne la réponse : elle s'affiche alors juste après la réponse.
- Après un tracé validé, la **réussite reste bien visible** jusqu'à « Continuer ».
- **Aucune description des tons**, pas même un mot.
- Données, progression et états FSRS conservés ; sauvegardes au même format.

## Ce qui ne va pas aujourd'hui

1. Paquets d'un même type de carte, longs et monotones.
2. Une erreur revient trop tard (15 cartes plus loin) et sans limite.
3. Une nouveauté n'est vue qu'une fois avant d'être interrogée.
4. Choix proposés au hasard, donc trop faciles.
5. Jamais « facile » : le temps de réponse est ignoré.
6. Trop de gestes : 3 à 4 appuis par carte.
7. Peu d'aide : pas de son, pas de bilan.

## Cinq idées

1. **Vagues variées** : 6 à 8 cartes mêlées.
2. **Erreur revue vite** : 3 à 5 cartes plus loin, sous une forme plus simple.
3. **Trois rencontres** pour chaque nouveau caractère.
4. **Temps tenu** : la séance finit sur une carte facile.
5. **Tu gardes la main** : juste ou faux, c'est toi qui appuies sur « Continuer ».

## Exemple de séance (après) : 35 cartes en 5 vagues

Codes : d Découvrir, m Sens, r Retrouver, s/t Son, e Écrire, p Phrase, a Paires, R Reprise, ! erreur.

- Vague 1 : `s:好 d:冷 m:吗! r:冷 d:热 R:吗 r:热 p:学生`
- Vague 2 : `e:字! a:水·山·大·人 d:雨 s:冷 R:字 r:雨 m:认识 p:很`
- Vague 3 : `d:给 s:没 t:热 r:给 m:呢! e:写 m:你 R:呢`
- Vague 4 : `d:天气 e:他们 s:雨 m:天气 d:明天 p:喝 r:明天`
- Vague 5 (facile) : `e:中国 m:是 p:吃 a:冷·热·雨·天气`

## Règles de la séance

- Vagues de 6 à 8 cartes, nouveautés et révisions mêlées.
- Jamais deux fois le même exercice d'affilée.
- Au plus 2 cartes difficiles d'affilée ; 1 carte sur 3 déjà sûre.
- Erreur : la carte revient 3 à 5 cartes plus loin, **2 fois au plus** (ensuite, demain), sous une forme plus simple (2 choix, ou modèle à repasser).
- Nouveauté : vue 3 fois (Découvrir, Repasser, Retrouver).
- Choix proches : même radical ou même clé, même son.
- « Continuer » : toujours l'utilisateur.

## Au fil des jours

- Seule la **1re réponse du jour** compte pour FSRS ; les reprises sont hors calendrier.
- Juste et rapide = facile (la carte s'espace), seuil propre à chaque exercice.
- Rythme annoncé (« 6 nouveaux aujourd'hui »).
- Révisions étalées (environ 5 % d'aléa sur l'intervalle).
- La journée commence à **4 h**.
- Après une pause, le retard est étalé sur plusieurs jours.

## Quatre étapes par caractère (étape = stabilité FSRS)

| Étape | Stabilité | Exercices |
|---|---|---|
| Nouveau | jamais vu | Découvrir, Repasser, Retrouver |
| Fragile | < 3 j | Sens, Son, Retrouver |
| En cours | 3 à 21 j | Pinyin, Écrire avec indice, Phrase |
| Solide | > 21 j | Écrire, Phrase au clavier, Paires |

## Pour le code (selon la maquette)

- Pas de nouvelle donnée : 9 exercices posés sur les 5 compétences déjà suivies.
- File construite vague par vague.
- Étape = stabilité FSRS : < 3 j, 3–21 j, > 21 j.
- FSRS : 1re réponse du jour ; reprises hors calendrier, 2 au plus.
- Facile = juste et rapide, seuil par exercice.
- Intervalles étalés d'environ 5 %.
- Journée à 4 h.
- Ton travaillé dès la découverte.
- Choix proches : radicaux, décomposition, homophones.
- Son : voix Android (TTS), désactivable.
- Bases et sauvegardes inchangées.

## Exercices et couleurs

| Exercice | Ce qu'on fait | Couleur (clair / sombre) |
|---|---|---|
| Découvrir | voir le caractère, son sens, ses mots | #9a6700 / #f2c94c |
| Sens | caractère montré, choisir le sens | #1d4ed8 / #8fb3ff |
| Retrouver | sens montré, choisir le caractère parmi des proches | #0e7490 / #67d4ea |
| Son | choisir la bonne prononciation | #c2410c / #ffab70 |
| Écrire | tracer de mémoire | #374151 / #d1d5db |
| Phrase | compléter une phrase (étiquettes, puis clavier) | #7c3aed / #c4a5ff |
| Paires | associer caractères et sens | #be185d / #ff9cc6 |
| Reprise | erreur reposée plus simplement | rouge, bord pointillé |

## Écrans

- **Aujourd'hui** : un seul bouton. Carte « Séance du jour ≈ N min » avec « 4 nouveaux · 22 révisions · 3 à reprendre » et « Commencer ». Une fois faite : « Séance faite », « Demain · 20 cartes », bouton « Encore 5 min ».
- **Séance** : une carte, un geste, « Continuer ». Quitter ouvre « Arrêter la séance ? Rien n'est perdu. » avec « Reprendre » / « Arrêter ».
- **Retour** après réponse : « ✓ Juste » (vert) ou « À revoir » (rouge), réponse en caractères + pinyin + (français), bouton son, « Continuer ».
- **Tracé réussi** : le caractère complet et une coche, qui restent jusqu'à « Continuer ».
- **Erreur** : la bonne réponse, puis « Continuer ».
- **Fin** : « Séance terminée », N min · N cartes, ce qui est à revoir.
- **Lexique** : caractères et mots dans un seul onglet, une seule recherche (« 天, tian ou ciel »), segments Caractères / Mots / À reprendre, légende Fragile / En cours / Solide.
- **Fiche** : sens, son, mots.
- **Progrès** : niveau et semaine, jours cochés, **pas de série** ; solides / en cours / fragiles.
- **Réglages** : peu de réglages, en mots simples ; thème sombre ; l'examen blanc y est rangé.

Onglets : Aujourd'hui · Lexique · Progrès · Réglages.

## Ce qui ne change pas

- Progression : mêmes bases, même FSRS.
- Sauvegardes au même format (en faire une avant la mise à jour).
- Contenu : 1 940 caractères, mots, phrases.
- Hors ligne, sans compte.
- Examen blanc (dans Réglages).

## Étapes

1. **La séance** : déroulé et exercices.
2. **Les écrans** : onglets, Lexique, fiches, Progrès.
3. **Les finitions** : son, premier lancement, thème.

## Les 7 décisions (option recommandée retenue, faute de réponse)

1. Style : **sobre, comme la maquette** (les caractères ressortent).
2. Son : **voix du téléphone, désactivable** (gratuit, hors ligne).
3. Phrases : **étiquettes, puis clavier** (rapide, puis exigeant).
4. Séances par jour : **une séance, avec « Encore 5 min »** (reprend où on s'est arrêté).
5. Caractères et mots : **un seul onglet Lexique** (une seule recherche).
6. Régularité : **jours cochés, sans série** (pas de culpabilité).
7. Par quoi commencer : **par la séance** (le plus gros gain).

## Thème (palette de la maquette)

| Rôle | Clair | Sombre |
|---|---|---|
| fond | #f3f4f6 | #0f1115 |
| fond appli | #f7f8fa | #121418 |
| papier (cartes) | #ffffff | #181b20 |
| papier 2 | #f1f3f6 | #22262d |
| encre | #15171c | #eceef2 |
| texte atténué | #5a606c | #a5abb6 |
| filet | #dfe2e7 | #30353e |
| rouge (erreur) | #cf3a22 | #ff6d52 |
| rouge doux | #fdebe7 | #3b201b |
| jade (réussite, ce qui grandit) | #1f8259 | #53c99c |
| jade doux | #e2f3eb | #16332a |
| ambre | #b45309 | #f5a14a |
| bouton | #15171c | #eceef2 |
| texte de bouton | #ffffff | #15171c |
| focus | #2457c5 | #93b4ff |

Police système sans empattement ; caractères chinois en police CJK (Noto Sans SC). Cartes arrondies (rayon 14 à 16), filets de 1 px, cibles de 44 px au moins, pastilles teintées à 14 % de leur couleur. Le vert est réservé à ce qui grandit et aux réussites.
