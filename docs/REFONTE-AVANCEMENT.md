# Avancement de la refonte

Branche `refonte`, partie de `correctifs-bugs` (b815420). Design : [REFONTE.md](REFONTE.md).
Rien n'est compilé sur la Pi (pas de Gradle ni de SDK) : la vérification passe par la CI GitHub quand elle est disponible.

## Fait

- Document de design copié depuis la maquette (`docs/REFONTE.md`).

## Reste à faire

### Étape 1 : la séance
- [ ] Retour après réponse : panneau « ✓ Juste » / « À revoir », réponse + pinyin + (français), « Continuer » toujours manuel.
- [ ] Tracé réussi : caractère complet + coche, visibles jusqu'à « Continuer ».
- [ ] Supprimer toute description des tons.
- [ ] Traduction française entre parenthèses après chaque mot en caractères (après la réponse quand elle la donnerait).
- [ ] File en vagues : mélange, jamais deux fois le même exercice d'affilée, au plus 2 difficiles d'affilée, fin facile.
- [ ] Erreur reprise 3 à 5 cartes plus loin, 2 fois au plus, forme plus simple.
- [ ] Nouveauté vue 3 fois (Découvrir, Repasser, Retrouver).
- [ ] Nouveaux exercices : Retrouver, Son (choix), Paires, Phrase en étiquettes.
- [ ] Choix proches (radical, décomposition, homophones).
- [ ] FSRS : 1re réponse du jour seulement ; juste et rapide = facile ; étalement ~5 % ; journée à 4 h.
- [ ] Quitter : « Arrêter la séance ? Rien n'est perdu. »
- [ ] Écran de fin : durée, cartes, à revoir.

### Étape 2 : les écrans
- [ ] Onglets Aujourd'hui · Lexique · Progrès · Réglages.
- [ ] Aujourd'hui : une carte, un bouton ; « Séance faite » + « Encore 5 min ».
- [ ] Lexique : caractères et mots, une recherche, segments, légende.
- [ ] Fiche : sens, son, mots.
- [ ] Progrès : niveau, semaine, jours cochés, sans série.
- [ ] Réglages simplifiés, examen blanc dedans.

### Étape 3 : les finitions
- [ ] Thème de la maquette (palette claire/sombre, sans-serif).
- [ ] Son : voix du téléphone (TTS), désactivable.
- [ ] Premier lancement allégé.

## Choix faits à la place de Roman

Les 7 décisions de la maquette : option recommandée à chaque fois (liste dans `REFONTE.md`).
