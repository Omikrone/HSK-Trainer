# Avancement de la refonte

Branche `refonte`, partie de `correctifs-bugs` (b815420). Design : [REFONTE.md](REFONTE.md).
Rien n'est compilé sur la Pi (pas de Gradle ni de SDK). La CI GitHub (`android-apk.yml`) ne se
déclenche pas sur un push vers `refonte` (seulement `main`, les tags `v*`, les pull requests et
« Run workflow ») et `gh` n'est pas connecté sur la Pi : à lancer à la main depuis GitHub,
onglet Actions → android-apk → Run workflow → branche `refonte`.

## Fait

- Document de design copié depuis la maquette (`docs/REFONTE.md`).
- `ea2d3f2` Thème de la maquette : palette claire/sombre, vert réservé à la réussite.
- `d4fa087` Séance : panneau de correction (« ✓ Juste » / « À revoir », réponse + pinyin +
  (français), « Continuer » manuel), étiquette d'exercice, aucune description des tons.
- `e90a494` Écriture : tracé réussi visible (cadre vert, caractère en vert, coche) jusqu'à
  « Continuer », bouton « Indice », tutoiement, plus aucun passage automatique.
- `3ad1f49` Séance : « Arrêter la séance ? Rien n'est perdu. », écran de fin (durée, cartes,
  % justes, nouveaux, reprises, « À revoir »), « Encore 5 min », minutes restantes en haut.
- File en vagues (`SessionWaves`) : nouveautés et révisions mêlées, ouverture sur une nouveauté,
  cartes faciles (Sens, Son) qui coupent les séries de tracés, une carte sûre sur trois, fin sur
  une carte facile ; une séance reprise garde l'ordre du matin. Tests : `SessionWavesTest`.
- `6d7fb0a` Reprise des erreurs : une carte ratée revient 4 cartes plus loin, deux fois au plus
  (ensuite, demain) ; même place après une réouverture ; jamais hors de son bloc.
- `ebb6ed3` Reprise, forme plus simple pour « Sens » : deux choix seulement ; étiquette
  « Reprise » rouge à bord pointillé ; « ↻ demain » quand les deux reprises sont épuisées.
- `4b51792` Reprise, forme plus simple pour « Son » : deux lectures à choisir, la bonne et la
  même au ton près (`PinyinDistractor`). Tests : `PinyinDistractorTest`.
- `14a168b` Reprise, forme plus simple pour « Phrase à trou » : deux mots à toucher, le bon et
  un leurre de même longueur (`rivalBlankWords`), plus de clavier à changer.
- `89d1d9b` Reprise, forme plus simple pour « Écris » (caractère ou mot) : repasser le modèle,
  case par case pour un mot ; le tracé complet compte comme juste.
- Nouveauté vue 3 fois : leurres (`799f2da`), phase `RECALL` (`f6b54a4`), découverte sans note
  qui laisse un état provisoire (`66b9b94`), « Retrouver » 3 cartes après la découverte
  (`9364ce0`), carte « Retrouver » (`9961682`), découverte qui montre et fait repasser
  (`088a934`). Tests : `ReviewRecorderTest`, `DailySessionPlannerTest`, `SessionResumeTest`,
  `SessionResumeEndToEndTest`, `TodayViewModelTest`, `SessionViewModelTest` (`a7de092` :
  découverte non notée, leurres, carte sautée sans leurre). Le rappel d'un mot
  (`loadWordRecall`) n'a pas de test.
- FSRS, seule la 1re réponse du jour compte : une reprise est journalisée sans toucher à l'état
  (`ReviewRecorder`). Tests : `ReviewRecorderTest`, non compilés.
- Journée d'étude de 4 h à 4 h (`StudyDay`) : calendrier FSRS, plan et compte du jour, série,
  activité, prévision, fiche d'un caractère. Tests : `StudyDayTest`, `FsrsSchedulerTest`,
  `ReviewRecorderTest`, `LearningRepositoryTest`, `ProgressReportTest`, non compilés.
- Fin de carte : l'échéance se compte en journées d'étude ; un intervalle de 2 jours
  s'annonçait « demain », 7 jours « dans 6 jours » (tranches de 24 h tronquées). Non compilé.
- Révisions étalées : l'échéance s'écarte d'au plus 5 % de l'intervalle dès 3 jours (`Fsrs`).
  Tests : `FsrsSchedulerTest`, non compilés ; leurs assertions ont été rejouées en Python
  (générateur Kotlin porté) : 50 cartes revues ensemble à 59 jours s'étalent sur 7 journées.
- `ec015db` Facile = juste, sans aide et plus rapide que le seuil de l'exercice, en révision
  seulement (`GradeEstimator.fastMillis`) ; la correction l'annonce : « Rapide → facile ».
  Tests : `GradeEstimatorTest` (fichier `StrokeValidatorTest.kt`), non compilés.
- `1af96c2` Son parmi quatre et Phrase en étiquettes : un ton encore fragile (stabilité < 3 j)
  se choisit parmi quatre lectures (carte « Son »), consolidé il se tape (« Pinyin ») ; une
  phrase se complète en touchant un mot parmi quatre à la découverte et tant qu'elle n'est pas
  acquise (< 21 j), au clavier ensuite. Tests : `PinyinDistractorTest`, `GradeEstimatorTest`
  (fichier `StrokeValidatorTest.kt`), non compilés. Le message du commit dit « la reprise du
  mardi » : lire « la reprise d'une séance interrompue ».
- `cf47a4b` + `cbacbe7` Paires : le sens d'un objet solide (stabilité ≥ 21 j) se révise en
  reliant 4 caractères (ou mots) à leur sens (`PairsCard`, `CardPairs.kt`). Tests :
  `DailySessionPlannerTest` (drapeau du plan), `GradeEstimatorTest` (2 s par lien), non
  compilés. Pas de test du ViewModel pour cette carte.
- `f8aafa7` Choix proches : les leurres de « Sens » et de « Retrouver » sont les plus proches de
  la réponse, par parties communes (clé, décomposition) et par lecture (`CloseRivals`) ; pour
  un mot, les mots qui partagent un de ses caractères passent d'abord. Tests :
  `CloseRivalsTest`, non compilés. Pas de test du ViewModel pour les voisins d'un mot.
- `b1fc0cd` Onglets : barre du bas Aujourd'hui · Lexique · Progrès · Réglages, pastille rouge
  pâle et libellé en gras pour l'onglet ouvert ; les réglages deviennent un onglet ; « Lexique »
  bascule pour l'instant entre les grilles d'avant. Non compilé.
- `efcf6d1` Aujourd'hui : carte « Séance du jour » (un bouton), « Séance faite » +
  « Demain · N cartes » + « Encore 5 min », jours pratiqués de la semaine, « À reprendre » ;
  examen blanc retiré de l'accueil (va dans Réglages). Non compilé.
- `d35665c` Réglages : objectif, durée, phrases, rappel, thème Auto/Clair/Sombre, mes données
  (sauvegarde venue de Progrès), examen blanc, triage ; `soundEnabled` prêt pour la voix ;
  `ui/Cards.kt` partagé. Non compilé.
- `f530371` Lexique : un onglet pour les caractères et les mots, segments Caractères · Mots ·
  À reprendre, pastilles HSK, une recherche, légende Fragile · En cours · Solide ; stades dans
  `ui/ItemStage.kt` (test `ItemStageTest`) ; anciennes grilles retirées. Non compilé.
- `3578579` Fiche : une feuille pour un caractère ou un mot, ouverte depuis « À reprendre » et
  le Lexique ; stade, échéance, « Composé de », mots ou caractères liés (une pastille ouvre
  l'autre fiche), « Acquis » ; requêtes `masteryFor` et `charactersOfWord` (test
  `CharacterSheetViewModelTest`). Non compilé.
- `960f0a4` Progrès : tuiles solides · en cours · fragiles, barres par niveau HSK, grille de
  4 semaines, cartes dues sur 7 jours, « Difficiles » (ouvre la fiche), 3 derniers examens
  blancs ; requête `answersSince` ; ancien `DayChart` retiré (tests `ProgressReportTest`,
  `ProgressViewModelTest`). Non compilé.
- `13ade9d` Voix : voix du téléphone en chinois, haut-parleur dans la fiche, au repassage d'une
  nouveauté et dans la barre de résultat ; interrupteur « Son » dans Réglages. Non compilé.
- `58a5e26` Premier lancement : objectif en trois dates proposées + « Autre date », triage
  « Je débute » / « Continuer », durée sans question de découpage, « Commencer » lance
  directement la première séance. Non compilé.

## Reste à faire

### Étape 1 : la séance
- [x] Retour après réponse : panneau « ✓ Juste » / « À revoir », réponse + pinyin + (français), « Continuer » toujours manuel.
- [x] Tracé réussi : caractère complet + coche, visibles jusqu'à « Continuer ».
- [x] Supprimer toute description des tons.
- [x] Traduction française entre parenthèses après chaque mot en caractères (après la réponse quand elle la donnerait).
- [x] File en vagues : mélange, jamais deux fois le même exercice d'affilée, au plus 2 difficiles d'affilée, fin facile.
- [x] Erreur reprise 3 à 5 cartes plus loin, 2 fois au plus, forme plus simple. Hors calendrier : une reprise n'est plus notée dans FSRS.
- [x] Nouveauté vue 3 fois (Découvrir, Repasser, Retrouver). Tests écrits, non compilés.
- [x] Nouveaux exercices : Retrouver, Son (choix), Phrase en étiquettes, Paires. Non compilés.
- [x] Choix proches (radical, décomposition, homophones). Non compilé.
- [x] FSRS : 1re réponse du jour seulement ; juste et rapide = facile ; étalement ~5 % ; journée à 4 h. Tests écrits, non compilés.
- [x] Quitter : « Arrêter la séance ? Rien n'est perdu. »
- [x] Écran de fin : durée, cartes, à revoir.

### Étape 2 : les écrans
- [x] Onglets Aujourd'hui · Lexique · Progrès · Réglages.
- [x] Aujourd'hui : une carte, un bouton ; « Séance faite » + « Encore 5 min ». Non compilé.
- [x] Lexique : caractères et mots, une recherche, segments, légende. Non compilé.
- [x] Fiche : sens, mots, acquis, pour un caractère comme pour un mot, haut-parleur. Non compilé.
- [x] Progrès : niveaux, 4 semaines, 7 prochains jours, difficiles, sans série. Non compilé.
- [x] Réglages simplifiés, examen blanc dedans. Non compilé.

### Étape 3 : les finitions
- [x] Thème de la maquette (palette claire/sombre, sans-serif).
- [x] Son : voix du téléphone (TTS), désactivable. Non compilé.
- [x] Premier lancement allégé. Non compilé.

## Choix faits à la place de Roman

Les 7 décisions de la maquette : option recommandée à chaque fois (liste dans `REFONTE.md`) :
style sobre, voix du téléphone désactivable, phrase en étiquettes puis clavier, une séance par
jour + « Encore 5 min », un seul onglet Lexique, jours cochés sans série, commencer par la séance.

Détails tranchés pendant l'implémentation :
- Tutoiement et textes courts partout dans la séance.
- Questions courtes en titre de carte (« Quel sens ? », « Écris « … » », « Repasse »…).
- « Sens » garde plusieurs essais et le bouton « C'était juste » ; choix sur 2 colonnes.
- Erreur de ton : « Presque », sans nommer le ton.
- « À revoir » aussi quand la réponse a été montrée (« Je ne sais pas »).
- Pinyin affiché pendant l'écriture, comme dans la maquette (l'ancienne règle le cachait).
- « Indice » montre le modèle en filigrane et le nombre de traits ; il compte comme indice pour
  la note FSRS (avec indice → difficile, comme avant), une fois par case pour un mot, même après
  « C'était juste ».
- Tracé validé : cadre vert, caractère vert, coche, « ✓ Bien tracé » et « Continuer ».
  Pas de bouton « Effacer » sur le tracé guidé.
- Caractère écrit juste : cadre vert jusqu'à « Continuer ». Pour un mot, une case juste
  intermédiaire montre « ✓ Juste » + « Continuer » ; la dernière mène directement à la
  correction ; « C'était juste » passe directement à la suite.
- Le grand caractère et la décomposition quittent la carte de séance (ils restent sur la fiche) ;
  « Mots courants » devient « Mots », montré seulement avec la correction.
- « Je ne me souviens plus » devient « Je ne sais pas ».
- La pratique du modèle après une erreur garde son effacement automatique (ce n'est pas une
  réussite à valider).
- Phrase à compléter : « Pas encore : N caractère(s) attendu(s). »
- Quitter : la croix et le retour ouvrent la feuille « Arrêter la séance ? » seulement quand une
  carte est affichée (pendant le chargement et sur l'écran de fin, on sort directement).
  « Arrêter » montre le bilan s'il y a au moins une carte faite (titre « Séance arrêtée »),
  sinon sort.
- Barre du haut : progression + « ≈ N min » restantes (coût estimé des cartes) ; cachée sur
  l'écran de fin.
- Écran de fin : « % justes » sur les premières réponses (hors reprises d'erreur), « – » s'il
  n'y en a pas ; « nouveaux » = objets découverts ; « reprises » = erreurs rejouées ; singulier
  et pluriel ; chiffres montrés seulement si au moins une carte a été faite ; durée en secondes
  sous la minute. Lignes « À revoir » sans lien vers la fiche (elle s'ouvre depuis Aujourd'hui
  et le Lexique).
- Écran de fin sans ligne « Demain · N cartes » : la calculer passe par une fonction qui écrit
  en base. L'accueil en montre une estimation en lecture seule (voir « Aujourd'hui »).
- « Encore 5 min » : reprend le reste du jour, 5 min au plus (une carte au moins) ; journée
  finie, 5 min de révision libre en mode entraînement (ni FSRS ni calendrier touchés). Les
  chiffres du bilan repartent de zéro. Caché quand une révision libre n'a rien trouvé.
- Blocs (encore réglables jusqu'à l'étape 2) : bilan minimal « Bloc N sur M fait », « Reste ≈ X
  min aujourd'hui. » et « Bloc suivant » à la place de « Encore 5 min ».
- File en vagues : quatre familles qui alternent, Leçon (découverte, ré-enseignement), Écrire
  (caractère ou mot), Sens, Son. Les vagues sont un mélange continu, sans groupes explicites de
  6 à 8 cartes. Les règles sont tenues au mieux : une journée faite surtout de tracés ne peut pas
  éviter deux « Écris » d'affilée.
- La séance s'ouvre sur une nouveauté quand il y en a ; les leçons sont placées le plus tôt
  possible, les cartes faciles le plus tard possible (c'est ce qui coupe le mieux les tracés).
- Le ré-enseignement prend les places des leçons, après les découvertes du jour : il vient donc
  plus tard qu'avant (il suivait directement la découverte).
- « Déjà sûre » = stabilité FSRS d'au moins 7 jours ; dans chaque famille, une carte sur trois
  est prise parmi les sûres (s'il y en a), les autres de la plus fragile à la plus sûre.
- Fin facile : la carte Sens ou Son la plus sûre du jour, placée après le bloc des phrases à trou
  (qui reste groupé à la fin pour un seul changement de clavier).
- Blocs : la fin facile appartient à la journée, donc au dernier bloc seulement ; en contrepartie
  chaque bloc reçoit maintenant sa part de nouveautés (avant, le premier bloc les avait toutes).
- Reprise d'une erreur : 4 places plus loin (3 cartes entre les deux), ou en dernier s'il reste
  moins de cartes ; 2 reprises au plus par carte et par jour, une 3e erreur attend demain (FSRS
  la reprogramme déjà). Une reprise ratée revient à son tour, avec le même écart.
- Réouverture : les reprises dues sont recomposées d'après l'ordre des réponses du jour, à la même
  place que dans la séance quittée. Une reprise compte au prix de la carte ratée.
- Blocs : seules les cartes prévues comptent pour la limite d'un bloc. Une reprise qui tombe après
  la limite revient à la fin du bloc ; un bloc dont le travail prévu est fini n'est pas terminé
  tant qu'il doit des reprises.
- Reprise « Sens » : deux choix, la bonne réponse et un leurre. Un appui faux arrête la carte
  sur « À revoir » (il ne reste que la réponse) ; le bouton « C'était juste » n'est donc pas
  proposé dans ce cas.
- Étiquette « Reprise » rouge à bord pointillé, aussi pour le ré-enseignement (maquette).
- Retour d'une reprise ratée : « ↻ demain » quand la carte a déjà eu ses deux reprises.
- Reprise « Son » : deux lectures, la bonne et la même avec un seul ton changé (l'erreur
  réelle) ; jamais un 3e ton changé en 2e devant un autre 3e ton, jamais une lecture que la
  correction accepterait (autre lecture du caractère, ton de 不 ou 一 en tête de mot). Le
  modèle est la première lecture. Lectures sans couleur, sans « C'était juste ». Côte à côte
  jusqu'à 8 lettres, l'une sous l'autre au-delà. Sans leurre possible (« le », « ma » : ton
  neutre seulement), la carte garde la saisie.
- Reprise « Phrase à trou » : deux mots à toucher au lieu du clavier. Le leurre a la même
  longueur que le bon mot (la taille du trou ne trahit rien), un niveau au plus égal à celui de
  la phrase, et il est glossable (une particule irait souvent dans la phrase elle aussi). Tiré au
  hasard ; la traduction française départage un leurre qui irait aussi. Un appui faux arrête la
  carte sur « À revoir », sans « C'était juste ». Sans leurre, la carte garde le clavier.
- Reprise « Écris » (caractère ou mot) : on repasse le modèle, sans réécrire de mémoire ensuite
  (ce sera pour demain). Le tracé complet compte comme juste, la carte ne revient donc pas une
  3e fois. La correction s'affiche sous le tracé réussi, toujours encadré, avec son propre
  « Continuer ». Pas de « Je ne sais pas » pendant le repassage. Pour un mot, toutes les cases
  sont repassées (la reprise ne sait pas lesquelles étaient fausses).
- Nouveauté vue 3 fois : « Découvrir » montre le caractère (ou le mot) et le fait repasser,
  sans réécriture de mémoire ce jour-là (la grille la place aux étapes suivantes). Le tracé
  complet affiche « ✓ Bien tracé » puis « Continuer », sans note. « Retrouver » arrive 3 cartes
  plus loin (ou en fin de séance s'il reste moins de 3 cartes), dans la compétence découverte.
- Les « Retrouver » sont du temps prévu : 12 s chacun, pris sur la part des révisions. Le nombre
  de nouveautés ne change pas. Un « Retrouver » peut tomber dans le bloc suivant.
- Un « Retrouver » reste dû tant qu'il n'est pas joué : le rattrapage d'une ancienne découverte
  ratée ne le remplace pas. Il n'entre jamais dans le bloc phrases/clavier : il passe avant, quitte
  à venir moins de 3 cartes après sa découverte. Raté, il revient sous forme de « Retrouver »
  (12 s, 2 choix). L'état provisoire d'une découverte ne devient jamais une révision le même jour.
- Une découverte n'est plus notée : elle crée un état provisoire, dû tout de suite (l'objet
  compte comme vu, il ne revient pas en découverte), et c'est « Retrouver » qui donne la 1re
  note FSRS (juste → revu dans ~3 jours, faux → reprise puis demain). Le ré-enseignement ne
  change pas (repasser puis écrire de mémoire). Une phrase découverte reste notée comme avant.
- « Retrouver » : titre « Lequel ? » puis le sens (jusqu'à 3, sans parenthèses : c'est la
  question, pas une traduction), 4 caractères (ou mots) à toucher en 2 colonnes, 2 en reprise.
  Pas de pinyin avant la réponse : il ferait choisir à l'oreille. Un seul essai : un appui faux
  redonne le leurre en rouge avec son propre sens, puis « À revoir » et la bonne réponse avec
  son pinyin. « Je ne sais pas » compte comme faux. Pas de « C'était juste ».
  Leurres : les plus proches de la réponse (voir « Choix proches »), pris parmi les caractères
  du même niveau ; pour un mot, parmi les mots de même longueur, de niveau au plus égal,
  glossables (au-delà du niveau s'il n'y en a pas). Un leurre qui partage un sens avec la
  réponse est écarté (ce serait une 2e bonne réponse). Sans leurre, la carte est sautée.
- Séance reprise après une fermeture : un « Retrouver » encore dû (découverte faite, pas encore
  retrouvée) est remis à sa place. Sur l'écran du jour, « Nouveaux » compte une nouveauté
  jusqu'à son « Retrouver » (une seule fois par objet), et la durée affichée inclut les
  « Retrouver ».
- « Seule la 1re réponse du jour compte » : c'est la phase qui décide. Une reprise (`RECOVERY`)
  est journalisée (la séance recomposée s'en sert) mais ne touche pas l'état FSRS, et la fin de
  carte annonce l'échéance fixée par la 1re réponse. Pas de garde générale « déjà revue
  aujourd'hui » : le tri du premier lancement date les états de la déclaration, une vérification
  du jour même aurait été ignorée ; le plan ne sert de toute façon jamais deux fois la même
  compétence d'un objet dans la journée, hors reprise et « Retrouver ». Effet de bord corrigé :
  la reprise d'une vérification ratée recréait un état de reconnaissance pour une déclaration
  infirmée, ce qui tenait le caractère hors de la découverte.
- Journée d'étude de 4 h à 4 h, comme Anki : une séance qui déborde après minuit compte pour la
  soirée qu'elle prolonge (1re réponse du jour, reprises, compte du jour, série, activité). Heure
  murale : les jours de changement d'heure durent 23 h ou 25 h. Les dates d'objectif (examen,
  date visée) restent des jours du calendrier : entre minuit et 4 h, le compte à rebours peut
  avoir un jour d'écart. Seul raté, une fois : si l'ancienne version a ouvert la journée entre
  minuit et 4 h, la nouvelle, ouverte avant 4 h la même nuit, recalcule les nouveautés sans les
  retenir et laisse le rythme tel quel ; tout rentre dans l'ordre à 4 h.
- Étalement : ±5 % sur l'instant de l'échéance, à la seconde, et non sur un nombre entier de
  jours (que ±5 % ne changeait pas sous 10 jours) ; c'est la journée d'étude où tombe l'échéance
  qui décide de la séance. Rien sous 3 jours d'intervalle : une carte fragile revient au jour
  dit. Le tirage dépend de la carte, de la compétence et de l'instant de la réponse : la même
  réponse donne la même échéance (tests reproductibles), deux cartes revues ensemble s'écartent.
- Facile : seulement en révision (`REVIEW`) hors entraînement libre, pour une réponse juste du
  premier coup, sans indice ni aide, plus rapide que le seuil de l'exercice. Seuils :
  reconnaissance 4 s ; son 2,5 s + 2,5 s par caractère ; écriture 2 s + 0,8 s par trait ; mot
  écrit, idem + 1,5 s par case en plus (le « Continuer » entre deux cases) ; phrase à trou 5 s +
  2 s par caractère manquant. Valeurs estimées, sévères exprès, jamais mesurées : à ajuster à
  l'usage. Le chrono part à l'affichage de la carte et s'arrête à la correction. La lenteur ne
  baisse jamais la note, la vitesse ne rachète aucune erreur. Pas de « facile » à la
  vérification (c'est la 1re note : environ 8 jours au lieu de 2 sur une seule réponse), à la
  découverte, au « Retrouver », au ré-enseignement ni en reprise.
- Son parmi quatre : tant que la stabilité du ton est sous 3 jours, la carte propose quatre
  lectures (la bonne et jusqu'à trois autres qui n'en diffèrent que par le ton d'une syllabe ;
  sans leurre possible, comme `le`, le clavier), au-delà le pinyin se tape. Les tons semés au
  premier lancement (3 jours) commencent donc au clavier. Lectures sans couleur ni
  icône de ton. Titre « Quel ton ? » (choix) ou « Quel pinyin ? » (clavier), étiquette « Son »
  ou « Pinyin ». « Je ne sais pas » reste. La reprise garde ses deux choix. Coût inchangé.
- Phrase en étiquettes : à la découverte d'une phrase et tant qu'elle n'est pas acquise
  (< 21 j), le trou se complète en touchant un mot parmi quatre (les autres : même longueur,
  niveau au plus celui de la phrase) ; ensuite au clavier. Faute de mot rival, le clavier. Un
  rival peut convenir à la phrase : « C'était juste » le rattrape. Pas d'explication ni de
  traduction par étiquette. Les phrases restent groupées en fin de séance. Coût inchangé.
- Choix (son et phrase) : une option fausse se barre et se grise ; quand il ne reste que la
  bonne, la carte se termine sur « À revoir ». 0 erreur → juste (facile si rapide), 1 ou 2 →
  difficile, 3 → à revoir. « C'était juste » s'offre après une erreur, jamais après
  « À revoir ». Seuils de « facile » : 4 s pour le son, 7 s pour la phrase, estimés.
  Non compilé.
- Paires : seulement pour le sens (`RECOGNITION`) d'un objet solide (≥ 21 j), en révision et
  en entraînement libre. Titre « Relie », 4 caractères (ou mots) à gauche, leurs sens à droite,
  aucun sens en face de son objet. Écart avec la maquette, qui ratait la carte au premier lien
  faux : essais illimités, seuls les liens faux qui touchent l'objet dû comptent (0 → juste,
  facile si rapide, 2 s par lien ; 1 ou 2 → difficile ; 3 et plus → à revoir, donc une reprise
  « Sens » à deux choix). Une erreur entre deux voisins clignote en rouge (650 ms) sans compter.
  Pas de « Je ne sais pas » ; « C'était juste » s'offre après une erreur et la remet à zéro.
  Limite connue : relié en dernier, l'objet dû se trouve par élimination. Voisins : caractères
  du même niveau, mots de même longueur et de niveau au plus égal ; un voisin qui partage un
  sens ou dont le sens est vide est écarté. Sens coupés à 28 lettres ; caractères en 30 sp
  (24 sp pour un mot de 3 ou 4 caractères) ; texte des cases à l'encre, pas en rouge comme
  les autres choix. Faute de 3 voisins, la carte « Sens » ordinaire. Non compilé.
- Choix proches (« Sens » et « Retrouver ») : un candidat reçoit 2 points par partie commune
  avec la réponse (le caractère lui-même, sa clé, sa décomposition au premier niveau ; un trait
  isolé ne compte que s'il est l'un des deux caractères, comme 一 pour 三), plus 3 si la lecture
  est la même, ton compris, ou 2 si seules les lettres le sont. À score égal, le nombre de
  traits le plus proche passe devant. Le tirage se fait parmi les deux fois plus proches qu'il
  n'en faut, pour que les leurres changent d'une révision à l'autre. Exemples : 天 → 大, 太, 夫 ;
  他 → 她 (5), 它 (3) ; 情 → 晴 (5), 请 (4). Pour un mot : 2 points par caractère commun, plus
  la lecture (学生 → 学校, 医生). Une reprise tire son seul leurre parmi les 2 plus proches :
  c'est une paire minimale, à confronter à la « forme plus simple » voulue. Le filtre « même
  sens » vaut désormais aussi pour « Sens ».
  Candidats : 500 caractères du niveau, soit tout le niveau (441 au plus, au HSK 4) ; pour un
  mot, d'abord les mots qui partagent un de ses caractères (50 par caractère, même longueur,
  niveau au plus égal, glossables), puis 500 mots tirés au hasard, de même longueur et de
  niveau au plus égal (au-delà s'il n'y en a pas). Avant, « Sens » prenait des mots du même
  niveau, de toute longueur. Les requêtes `rivalMeanings` et `rivalWordMeanings`, devenues
  inutiles, sont supprimées.
  Limites : 入 (autre niveau) n'est jamais opposé à 人 ; 八 et 人, sans partie commune, ne
  passent pas pour proches ; un mot d'un caractère n'est classé que par le son ; un homophone
  de mot n'est trouvé que s'il est parmi les 500 tirés. Une liste de confusions faite à la
  main pourrait compléter. Le calcul tourne sur le fil principal (quelques centaines de
  candidats par carte) : le passer sur `Dispatchers.Default` si l'affichage saccade.
  « Paires » garde des voisins tirés au hasard. Non compilé.
- Onglets : « Réglages » devient un onglet (plus de roue dentée, d'écran à part ni de barre du
  haut). « Retour » ramène à « Aujourd'hui » avant de quitter l'application. La barre reste
  cachée pendant une séance et un examen (plein écran). Un triage relancé depuis les réglages
  ramène sur l'onglet « Réglages ». Pastille de l'onglet ouvert à la taille Material par défaut
  (64 × 32 au lieu de 56 × 28), barre de 80 dp. Provisoire : « Lexique » montre un titre et une
  bascule Caractères / Mots au-dessus des anciennes grilles (avec leurs onglets HSK) ; l'examen
  blanc se lance encore depuis « Aujourd'hui ». Remplacé depuis : Lexique refait, examen blanc
  dans Réglages (voir plus bas).
- Aujourd'hui : comme la maquette, en-tête (sceau 汉, « Hanzi Coach », « Objectif HSK N »),
  carte « Séance du jour », « Cette semaine », « À reprendre » (3 lignes au plus, cachée si
  vide). Retirés : carte d'examen, révision libre, chiffres, leviers de rythme et d'objectif.
  Compteurs : « nouveaux » = objets à découvrir, « révisions » = révisions et vérifications,
  « à reprendre » = reprises et réapprentissages ; un compteur à zéro est caché. Journée en
  blocs : durée du bloc suivant, compteurs de toute la journée, bouton « Commencer le bloc N ».
  « Reprendre » si une carte a déjà été faite aujourd'hui. Plus rien à faire : « Séance faite »
  (au moins une réponse aujourd'hui) ou « À jour », puis « Demain · N cartes » (objets dus d'ici
  la fin de la journée de demain, nouveaux non comptés) et « Encore 5 min », qui fait comme le
  bouton de l'écran de fin (mode de séance `MORE`). Semaine : lundi à dimanche de la semaine
  d'étude (journée à 4 h) ; un jour est coché dès une réponse, révision libre comprise ; pas de
  série. « À reprendre » : objets en difficulté (2 ratés au moins, dernière réponse ratée), les
  plus ratés d'abord ; chaque ligne, caractère ou mot, ouvre sa fiche.
  L'examen blanc quitte l'accueil pour les Réglages. Coût : tous les états sont lus à chaque
  retour sur l'écran (quelques milliers de lignes), `lastMissedIn` reçoit 60 objets au plus.
  Le test du ViewModel ne vérifie que `hasWork`, `doneForToday` et `newCount`. Non compilé.
- Réglages : un onglet en panneaux, dans l'ordre Objectif (niveau 1 à 6, date, une ligne
  « Dans les temps · N min par jour », « N jours de retard · … », « Date très serrée · … » ou
  « Niveau acquis »), Séance (durée en puces 10 · 15 · 20 · 30 min, plus la valeur d'avant si
  elle n'y est pas ; interrupteur « Phrases »), Rappel (interrupteur, puis l'heure avec − et +,
  de 6 h à 23 h ; « Notifications refusées dans Android. » si Android refuse), Thème (Auto ·
  Clair · Sombre), Mes données (Sauvegarder, Restaurer), puis « Examen blanc HSK N » et
  « Reprendre le triage ». L'examen porte sur le niveau de l'objectif, sinon sur le niveau
  en cours. Ne se montrent plus : intensité, rythmes, rétention, blocs et textes d'aide ; ces
  valeurs restent enregistrées et continuent de se régler seules. Le rappel se replanifie seul
  quand on change ces réglages (comme avant).
- Thème : `theme` (Auto, Clair, Sombre ; Auto par défaut) remplace l'interrupteur sombre.
  L'ancienne clé `dark_theme` n'est plus que lue : vraie → Sombre, fausse → Clair, absente →
  Auto. La sauvegarde écrit `theme` et encore `darkTheme`, pour qu'une ancienne version de
  l'application la relise ; une ancienne sauvegarde sans `theme` suit la même règle. Test
  `an old dark switch becomes a theme`, non compilé.
- `soundEnabled` (vrai par défaut) est ajouté aux réglages et à la sauvegarde ; son
  interrupteur « Son » est dans le panneau « Séance », avant « Phrases ».
- La sauvegarde quitte Progrès pour Réglages, en panneau « Mes données », avec des messages
  courts (« Sauvegarde enregistrée. », « Progression restaurée. ») ; la confirmation avant de
  remplacer la progression reste. Le triage garde son bouton d'import.
- Panneaux et boutons partagés dans `ui/Cards.kt` : `Panel`, `PanelTitle` (`CardTitle` existe
  déjà dans la séance), `BigButton`, `GhostButton`, `plural`.
- Stades (lexique, fiche, progrès, `ui/ItemStage.kt`) : jamais vu → « Nouveau » (pas de
  marque) ; à reprendre (2 ratés au moins, dernière réponse ratée, la règle d'Aujourd'hui) →
  « Fragile » ; sinon la meilleure stabilité parmi les compétences qui satisfont ce que le
  programme demande (l'écriture vaut lecture) : moins de 3 jours → « Fragile », de 3 à
  21 jours → « En cours », 21 jours et plus → « Solide ». Reconnu mais jamais tracé quand le
  tracé est demandé → « En cours ». Marques : point ambre, anneau jade, point jade.
- Lexique : sans recherche, un niveau à la fois (pastilles HSK 1 à 6, niveau en cours au
  départ) ; une recherche porte sur tous les niveaux du segment et cache les pastilles.
  Recherche : un caractère chinois cherche dans les hanzi, sinon dans le pinyin (tons et espaces
  ignorés, « lv » et « lu » trouvent « lü ») et le français (accents ignorés) ; ordre : hanzi, puis pinyin, puis
  français, puis niveau. « N éléments » à droite de la légende, caché pendant le chargement.
  « À reprendre » réunit caractères et
  mots de tous niveaux, sans pastilles ; vide : « Rien à reprendre ». Sans résultat :
  « Rien trouvé ». Une case : hanzi, pinyin en couleurs de tons, premier sens entre
  parenthèses, marque du stade dans le coin ; chaque case ouvre sa fiche, caractère ou mot.
  Coût : catalogue lu une fois (gardé tant que l'objectif ne change pas), états relus à chaque
  retour sur l'onglet.
- Fiche : une feuille par-dessus l'onglet, la même pour un caractère et pour un mot (fichiers
  `CharacterSheet` gardés, ouverts par identifiant : caractère d'abord, puis mot, sinon
  « Fiche introuvable »). En haut : hanzi (le toucher montre ou cache le tracé animé), pinyin
  en couleurs de tons, sens entre parenthèses (3 au plus, séparés par « · »), croix « Fermer ».
  Puis la pastille du stade et l'échéance : « à apprendre », « ↻ aujourd'hui », « ↻ demain »,
  « ↻ N jours », « ↻ N semaines », « ↻ N mois », plus « · raté N× » ; « nouveau » n'est pas
  affiché (la date de découverte n'est pas enregistrée). « Composé de » seulement avec au moins
  2 composants connus. « Mots » : 6 au plus, de plus d'un caractère et traduisibles ; pour un
  mot, « Caractères ». Une pastille ouvre l'autre fiche à la place, dans la même feuille.
  « Acquis » (caractère seulement) : Sens (la lecture, ou l'écriture qui la vaut), Ton,
  Écriture (« hors HSK N » quand le tracé n'est pas demandé). Pas de bouton « Ajouter à la
  séance » : rien ne permet aujourd'hui d'ajouter un objet à une séance, et changer le
  planificateur sans pouvoir compiler est trop risqué. Les boutons « Je le reconnais » /
  « Je sais l'écrire » de l'ancienne fiche disparaissent (le triage reste dans Réglages). Le
  haut-parleur suit le pinyin. Test `CharacterSheetViewModelTest`, non compilé.
- Progrès : de haut en bas, trois tuiles (solides · en cours · fragiles), « Niveaux »,
  « 4 semaines », « 7 prochains jours » avec sa bannière, « Difficiles », « Examens blancs ».
  Les mots comptent avec les caractères (tuiles et barres). Barre d'un niveau : solide en plein,
  en cours et fragile en clair, pourcentage de solides ; niveaux montrés jusqu'au plus haut de
  l'objectif, du but et du dernier niveau entamé (entre 1 et 6). Grille : une case par journée
  d'étude (bascule à 4 h), teinte selon le temps passé comparé à la durée de séance (chaque
  réponse compte 2 min au plus) : pleine si la durée est atteinte, moyenne dès la moitié,
  claire en dessous ; les jours à venir sont seulement cerclés. « 7 prochains jours » : cartes
  dues (pas les nouvelles), retards comptés aujourd'hui. Bannière : « À jour · demain : N
  cartes » ou « Aujourd'hui : N cartes ». Une carte due plus tard dans la journée compte
  aujourd'hui, même quand « Aujourd'hui » affiche « Séance faite » ; et le « Demain » de
  « Aujourd'hui » compte aussi les cartes en retard et celles du jour, donc les deux chiffres
  peuvent différer. « Difficiles » : 5 au plus, les plus souvent ratés d'abord puis l'échéance la plus
  proche ; une ligne ouvre la fiche. « Examens blancs » : les 3 derniers, caché s'il n'y en a
  pas ; l'examen se lance depuis Réglages (pas de « S'entraîner » en double). Ni série, ni
  minutes, ni taux de réussite. Tests `ProgressReportTest` et `ProgressViewModelTest`, non
  lancés ; non compilé.
- Voix : la synthèse vocale du téléphone (`speech/Speech.kt`), chinois simplifié, vitesse 0,8,
  comme la maquette. Trois messages brefs : « Pas de voix ici » (aucun moteur), « Pas de voix
  chinoise ici », « Lecture impossible ». Le haut-parleur (44 dp, `ui/SpeakButton.kt`) n'est
  placé que là où la réponse est déjà sous les yeux, pour ne jamais la souffler : dans la fiche
  après le pinyin, sur la carte de découverte (le repassage, modèle visible) après le pinyin, et
  dans la barre de résultat avant « Continuer ». Pas de haut-parleur sur une question : le son
  donnerait la lecture. « Son » coupé, aucun haut-parleur ne paraît. Le moteur démarre au
  premier haut-parleur affiché, jamais avant ; il n'est pas coupé en cours de route (il vit avec
  l'application). La langue est vérifiée à chaque lecture : une voix chinoise installée entre
  deux appuis sert tout de suite ; sans moteur, l'appui suivant réessaie. Déclaration
  `<queries>` du service de synthèse, exigée depuis Android 11. Non compilé.
- Premier lancement : aucune maquette ne le montrait. Les trois écrans restent (objectif,
  triage, durée), dans cet ordre parce que chacun sert au suivant, mais avec bien moins de texte
  et au tutoiement. Objectif : trois dates proposées (1, 3, 6 mois) et une puce « Autre date »
  qui ouvre le calendrier ; « Niveau déjà atteint » quand il ne reste rien. Triage : à
  l'installation, « Je débute » tant que rien n'est coché, « Continuer » ensuite ; relancé
  depuis les réglages, « Terminer » et retour arrière comme avant. Durée : plus de question de
  découpage (décision 4 : une séance par jour, « Encore 5 min ») ; l'écran n'écrit plus
  `dailyBlocks`, si bien qu'un ancien utilisateur ou une sauvegarde importée garde ses blocs.
  « Commencer » étale les vérifications du triage sur la durée choisie, demande la séance, puis
  clôt l'installation : on arrive dans la séance, sans passer par Aujourd'hui. Pareil après un
  import lancé depuis le triage, qui repasse par la durée. Non compilé.
