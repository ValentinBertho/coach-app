/**
 * Contenu du centre d'aide intégré, par profil (athlète / coach / admin).
 *
 * Documentation utilisateur — volontairement séparée du code des écrans pour rester
 * facile à relire et à faire évoluer sans toucher au rendu. Le composant
 * `HelpCenterComponent` consomme ces données et les rend en accordéon recherchable.
 *
 * Ton : tutoiement côté athlète (cohérent avec l'UI du portail), vouvoiement côté
 * coach et admin. Chaque section reste autonome et lisible « en diagonale ».
 */

export type HelpTone = 'tip' | 'info' | 'warn';

export interface HelpBlock {
  /** text = paragraphe · steps = liste numérotée · list = puces · callout = encart. */
  kind: 'text' | 'steps' | 'list' | 'callout';
  text?: string;
  items?: string[];
  tone?: HelpTone;
}

export interface HelpSection {
  id: string;
  /** Nom d'icône Lucide (cf. app.config.ts). */
  icon: string;
  title: string;
  /** Résumé d'une ligne, affiché sous le titre et indexé par la recherche. */
  summary: string;
  blocks: HelpBlock[];
}

export type HelpAudience = 'athlete' | 'coach' | 'admin';

export interface HelpGuide {
  audience: HelpAudience;
  title: string;
  subtitle: string;
  sections: HelpSection[];
}

// ===========================================================================
// ATHLÈTE
// ===========================================================================
const ATHLETE: HelpGuide = {
  audience: 'athlete',
  title: 'Guide de l\'athlète',
  subtitle: 'Tout pour suivre ton entraînement au quotidien, depuis ton téléphone.',
  sections: [
    {
      id: 'demarrer',
      icon: 'rocket',
      title: 'Bien démarrer',
      summary: 'Rejoindre ton coach, installer l\'app, activer les rappels.',
      blocks: [
        { kind: 'text', text: 'Ton coach t\'envoie un lien d\'invitation (par message ou e-mail). C\'est ta porte d\'entrée : il te crée un accès personnel et sécurisé.' },
        {
          kind: 'steps', items: [
            'Ouvre le lien d\'invitation sur ton téléphone.',
            'Choisis ton e-mail et un mot de passe (12 caractères minimum) pour pouvoir te reconnecter plus tard.',
            'Coche le consentement pour le suivi de tes données physiologiques (obligatoire, exigence RGPD).',
            'Tu arrives directement sur ton calendrier : tout ton mois d\'entraînement, d\'un coup d\'œil.',
          ],
        },
        { kind: 'callout', tone: 'tip', text: 'Installe l\'app sur ton écran d\'accueil : touche « Installer » dans l\'en-tête (ou « Partager → Ajouter à l\'écran d\'accueil » sur iPhone). Elle s\'ouvre alors en plein écran, comme une vraie application, et reste consultable même hors connexion.' },
        { kind: 'callout', tone: 'info', text: 'Active les notifications depuis ton profil : c\'est par elles que tu es prévenu d\'une nouvelle séance, d\'un retour de ton coach et du rappel de la veille. Sur iPhone, installe d\'abord l\'app sur l\'écran d\'accueil (Partager → Ajouter à l\'écran d\'accueil) : les notifications n\'y fonctionnent qu\'une fois installée. Sans elles, tu retrouves tout dans l\'app, et le rappel de séance t\'est envoyé par e-mail.' },
      ],
    },
    {
      id: 'seance-jour',
      icon: 'house',
      title: 'Ma séance du jour',
      summary: 'Lire la prescription, comprendre les fourchettes, noter ton retour.',
      blocks: [
        { kind: 'text', text: 'L\'onglet « Aujourd\'hui » affiche ce que tu as à faire dans la journée : course, renforcement, ou les deux. Si tu as une double séance, chaque séance apparaît sur sa propre carte. C\'est aussi là que vivent ton check-in du matin, tes retours en attente et la synchro de ta montre.' },
        { kind: 'text', text: 'Tes cibles sont données en fourchettes (allure, fréquence cardiaque, RPE) et en zones d\'intensité colorées. Reste dans la fourchette : c\'est volontairement une plage, pas une valeur unique à atteindre au centième.' },
        { kind: 'list', items: [
          'Zones colorées = intensité visée pour chaque bloc (échauffement, corps, retour au calme).',
          'Renforcement : saisis tes séries réalisées (charge, répétitions, RIR) — ta force estimée (e1RM) se met à jour toute seule.',
          'Une suggestion de progression de ton coach peut apparaître pour la prochaine fois.',
        ] },
        { kind: 'text', text: 'Une fois la séance faite, touche « Noter mon retour » :' },
        { kind: 'steps', items: [
          'Indique ton effort perçu (RPE de 1 à 10) en un tap.',
          'Renseigne ta fatigue et une éventuelle douleur.',
          'Ajoute un commentaire si tu veux (optionnel).',
          'Valide « Séance réalisée » — ou « Partiellement » si tu n\'as pas tout fait.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Pas de réseau ? Aucun souci : ton retour est enregistré sur ton téléphone et envoyé automatiquement dès que la connexion revient.' },
        { kind: 'callout', tone: 'tip', text: 'Ton état de forme est calculé à partir de ta fatigue et de tes douleurs — jamais à partir du RPE. Sois honnête sur ces deux curseurs, c\'est ce qui aide ton coach à ajuster.' },
        { kind: 'callout', tone: 'info', text: 'Tu n\'as pas à y penser : dès qu\'une sortie arrive de ta montre, l\'application te propose d\'elle-même de la débriefer, sur n\'importe quel écran. Si la sortie n\'était pas au programme, on te demande directement ton RPE et un mot pour ton coach — il n\'y a pas de séance prescrite pour les porter.' },
      ],
    },
    {
      id: 'agenda',
      icon: 'calendar-days',
      title: 'Mon calendrier',
      summary: 'Ton mois d\'un coup d\'œil, le détail d\'un jour, déplacer une séance.',
      blocks: [
        { kind: 'text', text: 'C\'est l\'écran qui s\'ouvre quand tu lances l\'application : ton mois entier, une case par jour, avec la durée et la distance de chaque séance. Les flèches changent de mois, la boucle revient à aujourd\'hui, et le jour même est entouré.' },
        { kind: 'text', text: 'Touche un jour pour l\'ouvrir : tu y trouves le détail de chaque séance, ses blocs et ses cibles, le bouton pour la déplacer, et tes sorties réellement effectuées. La bascule « Semaine » donne la même chose en liste verticale, jour après jour.' },
        { kind: 'text', text: 'Une séance de renforcement se lit aussi à l\'avance : touche-la pour voir les exercices, les charges et « Comment faire », et préparer ton matériel. Le jour même, tu la démarres depuis « Aujourd\'hui » ou depuis cette fenêtre.' },
        { kind: 'text', text: 'Trois lectures, au choix : « Prévu » (le programme de ton coach), « Réalisé » (tes sorties réelles, y compris celles qui n\'étaient pas prévues — une course, un footing improvisé), et « Les deux » pour comparer d\'un coup d\'œil. Une sortie qui ne correspond à aucune séance est marquée « hors programme » ; touche-la pour ouvrir son détail.' },
        { kind: 'text', text: 'Tu peux déplacer une séance (par exemple décaler la sortie longue d\'un jour) :' },
        { kind: 'steps', items: [
          'Touche « déplacer » sous la séance.',
          'Dans la fenêtre qui s\'ouvre, choisis le nouveau jour.',
          'C\'est fait — ton coach voit le changement.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Tu peux déplacer une séance, mais pas en modifier le contenu ni la supprimer : seul ton coach construit les séances. C\'est voulu, pour garder un programme cohérent.' },
      ],
    },
    {
      id: 'sorties',
      icon: 'footprints',
      title: 'Mes sorties',
      summary: 'Enregistrer une course : à la main, par fichier, ou depuis ta montre (Strava, Garmin, COROS).',
      blocks: [
        { kind: 'text', text: 'L\'onglet « Sorties » regroupe tes activités réelles. Trois façons de les ajouter :' },
        { kind: 'list', items: [
          'À la main : « Ajouter une sortie » → date, distance, durée, dénivelé.',
          'Par fichier : « Importer un fichier » (formats FIT, GPX et TCX) — le tracé s\'affiche sur une carte.',
          'Automatiquement : relie Strava, Garmin ou COROS et tes sorties arrivent toutes seules, sans doublon.',
        ] },
        { kind: 'text', text: 'Pour relier ta montre : Profil → « Gérer mes connexions ». Avec Garmin ou COROS, c\'est aussi dans l\'autre sens : les séances de tes 14 prochains jours partent sur ta montre (course et renforcement pour Garmin, course pour COROS). Garmin et COROS sont en bêta : si quelque chose cloche, dis-le à ton coach.' },
        { kind: 'text', text: 'Tu viens de rentrer de sortie et tu ne veux pas attendre ? « Synchroniser » (Strava) ou « Importer mes sorties maintenant » (COROS) va chercher tes dernières activités immédiatement. Garmin, lui, envoie la sortie dès que ta montre s\'est synchronisée.' },
        { kind: 'text', text: 'Tes sorties sont classées par mois, de la plus récente à la plus ancienne, comme ton historique. Touche l\'une d\'elles pour l\'ouvrir : tu y trouves le tracé, le temps passé par zone, et le détail tour par tour — l\'allure, le temps et la FC de chaque répétition. Si ta montre n\'a pas découpé la sortie en tours, le détail est présenté au kilomètre.' },
        { kind: 'text', text: 'Une sortie ouverte se corrige et se note : « Modifier / noter » permet de changer le titre, de poser ton effort perçu (RPE) et de laisser un mot à ton coach. C\'est surtout utile sur une sortie qui n\'était pas au programme — une course, un footing improvisé : sans séance prescrite pour l\'accueillir, c\'est le seul endroit où ton ressenti peut s\'écrire. Tu peux aussi supprimer une sortie en double ou saisie par erreur.' },
        { kind: 'callout', tone: 'info', text: 'Sur une sortie venue de ta montre, la distance, la durée et le dénivelé ne se modifient pas : ce sont des mesures, et c\'est sur elles que ton coach lit ta charge. Le titre, le RPE et le commentaire restent à toi.' },
      ],
    },
    {
      id: 'progres',
      icon: 'trending-up',
      title: 'Mes progrès',
      summary: 'VDOT, allures, charge d\'entraînement, records, historique, tests.',
      blocks: [
        { kind: 'text', text: 'L\'onglet « Progrès » est ton tableau de bord personnel pour mieux te connaître :' },
        { kind: 'list', items: [
          'VDOT et allures d\'entraînement : à quelle allure courir selon l\'intensité visée.',
          'Ma charge : ACWR (avec une bande de sécurité), fatigue/forme, monotonie — pour éviter la blessure.',
          'Mon volume hebdomadaire et mes records par distance.',
          'Mon historique de séances avec mon ressenti dans le temps.',
          'Mes tests lactate (si ton coach en réalise) avec ta courbe de profil.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Une étiquette indique toujours si une valeur est « mesurée » (issue d\'un test) ou « estimée/calculée » (déduite de tes performances). Les deux sont utiles, mais ne se valent pas.' },
        { kind: 'callout', tone: 'tip', text: 'Pas encore d\'allures affichées ? Ajoute un chrono récent (5 ou 10 km) dans « Mes performances » : tes allures de travail se débloquent immédiatement.' },
      ],
    },
    {
      id: 'charge',
      icon: 'activity',
      title: 'Ma charge : ACWR, monotonie, UA',
      summary: 'À quoi servent ces chiffres, et comment lire les tiens.',
      blocks: [
        { kind: 'text', text: 'Ces repères servent à une seule chose : progresser sans te blesser. Ils ne disent pas ta forme du jour — c\'est ton ressenti qui la porte — mais la façon dont ta charge d\'entraînement évolue d\'une semaine à l\'autre.' },
        { kind: 'text', text: 'Tout part de la même unité, l\'« UA » (unité arbitraire) : la charge d\'une séance, c\'est son effort perçu multiplié par sa durée en minutes. Une heure à RPE 5 vaut 300 UA. Ce chiffre n\'a de sens que comparé à tes propres semaines, jamais à celles de quelqu\'un d\'autre.' },
        { kind: 'list', items: [
          'Charge aiguë (7 jours) : le total de ta semaine. Seule, elle ne se juge pas.',
          'Charge chronique (28 jours) : ta moyenne hebdomadaire sur quatre semaines — le niveau que ton corps a appris à encaisser. Elle monte lentement, et c\'est elle qui te protège.',
          'ACWR : le rapport entre les deux. En fais-tu soudainement beaucoup plus que d\'habitude ? Entre 0,8 et 1,3 la progression est régulière ; au-dessus de 1,5, c\'est le terrain sur lequel les blessures se produisent.',
          'Monotonie : est-ce que tes journées se ressemblent toutes ? À volume égal, tout faire pareil fatigue plus qu\'alterner dur et facile. En dessous de 1,5 c\'est bien contrasté, à partir de 2 la routine devient elle-même un facteur de fatigue.',
        ] },
        { kind: 'callout', tone: 'info', text: 'L\'ACWR reste vide au début : calculé sur trop peu d\'historique, il dirait n\'importe quoi. Il faut environ un mois d\'entraînement enregistré, et il apparaît tout seul. Ce n\'est pas une panne.' },
        { kind: 'callout', tone: 'tip', text: 'Sur l\'écran « Progrès », le bouton « Comprendre ces chiffres » te donne la lecture de tes propres valeurs, mises à jour à chaque séance.' },
        { kind: 'callout', tone: 'warn', text: 'Un ACWR élevé n\'est pas une sanction : c\'est un signal à partager avec ton coach avant la prochaine séance dure, pas une raison d\'arrêter de toi-même.' },
      ],
    },
    {
      id: 'objectifs',
      icon: 'flag',
      title: 'Mes objectifs',
      summary: 'Tes courses cibles et le compte à rebours J-XX.',
      blocks: [
        { kind: 'text', text: 'Tes courses cibles apparaissent avec un compte à rebours (J-XX) sur ta séance du jour et dans ton profil. Elles sont priorisées A (objectif majeur), B ou C par ton coach.' },
        { kind: 'text', text: 'Tu peux aussi gérer tes propres objectifs depuis l\'onglet dédié.' },
      ],
    },
    {
      id: 'messages',
      icon: 'message-square',
      title: 'Messages',
      summary: 'Échanger avec ton coach en direct.',
      blocks: [
        { kind: 'text', text: 'L\'onglet « Messages » est ta discussion directe avec ton coach, en temps réel. Tu peux y joindre des images ou des PDF (résultat d\'examen, photo d\'une douleur, etc.).' },
        { kind: 'callout', tone: 'tip', text: 'Un doute sur une séance, une douleur, une question d\'allure ? Écris à ton coach plutôt que de deviner.' },
      ],
    },
    {
      id: 'profil',
      icon: 'lock',
      title: 'Profil & confidentialité',
      summary: 'Tes connexions, tes données (RGPD), la suppression de compte.',
      blocks: [
        { kind: 'text', text: 'Depuis l\'onglet « Profil », tu gères tes connexions (Strava, Garmin, COROS) et tes données personnelles.' },
        { kind: 'list', items: [
          'Exporter mes données : télécharge l\'ensemble de tes données au format JSON (portabilité RGPD).',
          'Supprimer mon compte : efface définitivement ton profil, tes séances et tes activités.',
        ] },
        { kind: 'callout', tone: 'warn', text: 'La suppression de compte est irréversible. Une fois confirmée, tes données ne peuvent pas être récupérées.' },
      ],
    },
    {
      id: 'mon-coach',
      icon: 'users',
      title: 'Trouver, changer ou quitter son coach',
      summary: 'Ton espace sans coach, rejoindre par un lien, changer de coach, quitter, ton historique.',
      blocks: [
        { kind: 'text', text: 'Sans coach, ton espace fonctionne déjà : agenda, sorties de ta montre, séances que tu ajoutes toi-même (seul ou depuis le catalogue), objectifs et progrès. Tu cherches un coach quand tu veux, dans l\'annuaire « Coachs ».' },
        { kind: 'steps', items: [
          'Ton coach t\'a envoyé un lien (SMS, WhatsApp, e-mail) : ouvre-le, crée ton compte ou connecte-toi, puis « Rejoindre ».',
          'Sans lien : choisis un coach dans l\'annuaire et envoie-lui une demande avec ton objectif. Tu es prévenu de sa réponse.',
          'Dès qu\'il accepte, tes séances arrivent dans ton agenda et ta montre le suit (Garmin, COROS, Strava).',
        ] },
        { kind: 'list', items: [
          'Changer de coach : envoie ta demande au nouveau coach et confirme le changement. Ton suivi actuel continue jusqu\'à ce qu\'il accepte, puis s\'arrête de lui-même. Ton ancien coach est prévenu.',
          'Ce qui te suit toujours : tes montres et Strava, tes records, tes seuils (VMA, FC, lactate) et tes objectifs. Le nouveau coach en a besoin pour calculer tes zones.',
          'Ton calendrier passé et tes sorties : tu choisis de les transmettre ou non au nouveau coach (case cochée par défaut, tu peux la décocher).',
          'Quitter ton coach : Profil → « Mon coaching » → « Gérer mon coaching ». C\'est immédiat, sans motif. Ta montre, ton profil, ton calendrier passé et tes sorties restent dans ton espace personnel.',
          'Si ton coach met fin au suivi : il le fait avec 7 jours de préavis, tu reçois un rappel la veille, et ton espace personnel prend le relais.',
          'Club : tu peux quitter le club en gardant ton coach (Profil → « Quitter le club, garder mon coach »). Si ton coach quitte le club, soit tu le suis dans son nouvel espace (athlète privé), soit un autre coach du club prend le relais (athlète du club) : tu es prévenu dans les deux cas.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Tes séances à venir avec un coach que tu quittes sont retirées de ton agenda (elles étaient prévues pour lui). Tes séances passées et tes sorties, elles, restent.' },
      ],
    },
    {
      id: 'faq',
      icon: 'circle-help',
      title: 'Questions fréquentes',
      summary: 'Mot de passe, séance invisible, allures, notifications.',
      blocks: [
        { kind: 'text', text: 'J\'ai oublié mon mot de passe. — Utilise « Mot de passe oublié » sur l\'écran de connexion si tu reçois les e-mails ; sinon demande à ton coach de te renvoyer un lien d\'invitation.' },
        { kind: 'text', text: 'Je ne vois pas de séance aujourd\'hui. — Soit c\'est un jour de repos (« Repos aujourd\'hui »), soit ton coach n\'a pas encore planifié la journée. Regarde ton agenda pour la suite de la semaine.' },
        { kind: 'text', text: 'Je n\'ai pas d\'allures d\'entraînement. — Ajoute un chrono récent dans « Mes performances » : le calcul se fait aussitôt.' },
        { kind: 'text', text: 'Je n\'ai pas de notifications sur iPhone. — Installe d\'abord l\'app sur ton écran d\'accueil (Partager → Ajouter à l\'écran d\'accueil), puis autorise les notifications.' },
        { kind: 'text', text: 'L\'app marche-t-elle sans réseau ? — Oui pour consulter ta séance et noter ton retour : tout se synchronise au retour de la connexion.' },
        { kind: 'text', text: 'Ma séance n\'est pas sur ma montre. — Synchronise ta montre avec son application (Garmin Connect ou COROS). Seules les séances des 14 prochains jours sont envoyées ; avec Garmin, vérifie aussi que tu as autorisé l\'envoi d\'entraînements. Une erreur s\'affiche sinon sur la carte de ta montre, dans « Gérer mes connexions ».' },
        { kind: 'text', text: 'Une séance « Annulée par ton coach » reste sur ma montre COROS. — COROS ne permet pas de retirer une séance envoyée : ton coach l\'a supprimée ou déplacée, ignore-la.' },
      ],
    },
  ],
};

// ===========================================================================
// COACH
// ===========================================================================
const COACH: HelpGuide = {
  audience: 'coach',
  title: 'Guide du coach',
  subtitle: 'Prescrire, suivre et communiquer — de la physiologie au terrain.',
  sections: [
    {
      id: 'demarrer',
      icon: 'rocket',
      title: 'Premiers pas',
      summary: 'Connexion, vérification e-mail, tour du tableau de bord.',
      blocks: [
        { kind: 'text', text: 'Connecte-toi depuis la page de connexion. Si un bandeau t\'invite à confirmer ton e-mail, fais-le : cela sécurise ton compte et active les notifications.' },
        { kind: 'text', text: '« Ma journée » s\'ouvre en premier : les athlètes à voir ce matin, les retours à lire, les messages et les séances du jour. Le menu mène ensuite au Tableau de bord, aux Athlètes, au Calendrier, aux Messages et à la Bibliothèque.' },
        { kind: 'callout', tone: 'tip', text: 'Ton espace n\'est pas vide à l\'ouverture : zones d\'intensité, 23 séances de course types (footing, seuil, VMA, over-under, spécifiques 10 km, semi et marathon, tests), 6 éducatifs, le catalogue d\'exercices et 3 séances de prépa physique (renforcement, gainage, prévention pied-cheville) sont déjà posés. Modifie-les ou supprime-les librement.' },
        { kind: 'callout', tone: 'info', text: 'Coach indépendant ou club : le fonctionnement est le même. Un coach solo correspond à un « club » à un seul membre — tes données sont toujours cloisonnées.' },
      ],
    },
    {
      id: 'athletes',
      icon: 'users',
      title: 'Gérer mes athlètes',
      summary: 'Créer, inviter par lien, renseigner le profil, archiver, grouper.',
      blocks: [
        { kind: 'steps', items: [
          'Athlètes → « Nouvel athlète » : son prénom, son nom, son e-mail et un chrono récent (ou sa VMA). Le reste peut attendre.',
          '« Créer et inviter » : l\'invitation part à son adresse. Il faut avoir confirmé ta propre adresse e-mail.',
          'Sans e-mail, ouvre sa fiche → « Inviter », copie le lien et envoie-le par SMS ou WhatsApp.',
          'Dès qu\'il l\'ouvre, il crée son accès et voit sa séance du jour.',
        ] },
        { kind: 'callout', tone: 'tip', text: 'Le lien d\'invitation se copie en un clic : tu n\'as pas besoin que l\'e-mail automatique soit activé pour faire entrer un athlète. Partage-le par le canal que tu préfères.' },
        { kind: 'list', items: [
          'Profil sportif : discipline (route/trail), niveau, antécédents, données physiologiques.',
          'Groupes d\'entraînement : rattachez des athlètes à un groupe pour les filtrer et les suivre ensemble.',
          'Archivage : un athlète qui arrête est archivé (jamais perdu), sans encombrer tes listes.',
        ] },
      ],
    },
    {
      id: 'physio',
      icon: 'heart-pulse',
      title: 'Profil physiologique & tests',
      summary: 'VDOT, allures, seuils LT1/LT2, tests lactate, transparence des données.',
      blocks: [
        { kind: 'text', text: 'Le profil physiologique est le moteur des prescriptions. Tout est recalculé automatiquement à la sauvegarde.' },
        { kind: 'list', items: [
          'Performances de référence (5 km, 10 km…) → VDOT + table d\'allures d\'équivalence.',
          'Fréquences cardiaques (max, seuils) pour les cibles en FC.',
          'Test lactate : saisissez les paliers → détection automatique de LT1 et LT2 (Dmax modifié).',
          'Domaines d\'intensité (1/2/3) et vitesse critique dérivés du profil.',
        ] },
        { kind: 'callout', tone: 'info', text: 'L\'app distingue toujours une allure « mesurée » (test lactate) d\'une allure « estimée » (VDOT). Sans test lactate, les prescriptions en seuils retombent proprement sur le VDOT — tu restes opérationnel dès le premier chrono.' },
      ],
    },
    {
      id: 'seances',
      icon: 'library',
      title: 'Bibliothèque & séances de course',
      summary: 'Éditeur de structure en fourchettes, calculateur live, éducatifs, modèles.',
      blocks: [
        { kind: 'text', text: 'Construis une séance structurée en trois temps (échauffement / corps / retour au calme). Chaque bloc se prescrit en fourchettes : % de LT1/LT2/VC ou d\'allure.' },
        { kind: 'list', items: [
          'Calculateur live : visualisez les cibles réelles (allure/FC/RPE) pour un athlète donné, en direct.',
          'Saisie simplifiée : bascule Distance/Durée, durée en minutes, blocs pré-remplis.',
          'Éducatifs de course (gammes, technique, amplitude) attachables aux blocs.',
          'Affichage en cartes compactes ou en liste dense, avec recherche et filtre par type.',
        ] },
        { kind: 'callout', tone: 'tip', text: 'Enregistre tes séances récurrentes comme modèles : tu les appliques ensuite au calendrier en un clic, pour un athlète ou un groupe.' },
      ],
    },
    {
      id: 'force',
      icon: 'dumbbell',
      title: 'Préparation physique (force)',
      summary: 'Exercices, 1RM, formats avancés, cycles, progression automatique.',
      blocks: [
        { kind: 'list', items: [
          'Bibliothèque d\'exercices : groupes musculaires, matériel, vidéo, progression/régression.',
          'Calcul de charge (1RM) : méthode Nuzzo par défaut (+ Epley / Brzycki / RIR), zones de travail.',
          'Tests 1RM (4 protocoles) → mise à jour automatique du profil de force.',
          'Formats avancés : Classique, EMOM, AMRAP, For Time, Circuit, Isométrie, Pliométrie — la durée d\'un EMOM ou d\'un AMRAP se saisit en minutes.',
          'Types de série : drop-set, super-set, myo-reps, cluster, iso — charge et effort indépendants.',
          'Volume au choix par exercice : répétitions, durée ou distance, en valeur exacte ou en fourchette.',
          'Latéralité : les deux côtés, alterné gauche / droite, ou volume par côté.',
          'Repos strict (« 90 s ») ou en fourchette (« 90 à 120 s »), au cas par cas.',
          'Commentaire par exercice : l\'athlète le lit sur l\'exercice, au moment de le faire.',
          'Le choix des exercices se range par catégorie, avec recherche — tes catégories d\'abord, puis les types.',
        ] },
        { kind: 'text', text: 'Les cycles de force (progression multi-semaines) s\'assignent au calendrier. La progression est suggérée automatiquement, avec des alertes (douleur, RPE, RIR, charge) qui remontent vers toi.' },
        { kind: 'text', text: 'Mettre un programme de musculation au calendrier, deux façons : une séance à la fois — ouvre le calendrier de l\'athlète, la bibliothèque latérale contient tes séances de force, glisse celle que tu veux sur le jour voulu (ou clique la case du jour puis choisis-la) ; ou tout un bloc d\'un coup — onglet Cycles, crée un cycle (semaines, séances, progression de charge), puis « Assigner » : choisis l\'athlète et la date de début, les séances de toutes les semaines se posent au calendrier.' },
        { kind: 'callout', tone: 'tip', text: 'Les charges d\'une séance planifiée sont calculées pour l\'athlète au moment où tu la poses, puis figées : le 1RM qui bougera après ne réécrit pas une séance déjà prescrite.' },
      ],
    },
    {
      id: 'calendrier',
      icon: 'calendar-days',
      title: 'Calendrier & planification',
      summary: 'Planifier, glisser-déposer, dupliquer la semaine, mésocycle.',
      blocks: [
        { kind: 'text', text: 'Le calendrier multi-types (course / force / test / objectif / indispo) est ton poste de pilotage.' },
        { kind: 'list', items: [
          'Glisse une séance depuis la bibliothèque latérale, ou crée une séance ad hoc.',
          'Replanifiez par glisser-déposer ; la prescription est figée en snapshot au moment de la planification.',
          'Dupliquez une semaine entière ou appliquez un mésocycle d\'un coup.',
          'Vues semaine et mois ; le drag & drop est conservé entre les deux.',
          'Vue groupe : clique « + tout le groupe » sur un jour pour donner une séance à chacun, avec ses propres allures.',
          'Donner la même semaine à tout un groupe : construis-la chez un athlète, puis « ⋯ » au bout de sa ligne et « Donner sa semaine à tout le groupe ». Chacun la reçoit avec ses allures, sans doublon s\'il a déjà une des séances.',
          'Corriger pour tous : clique la séance sur la ligne « Tout le groupe », puis modifie-la, déplace-la ou supprime-la. Un athlète dont tu as adapté la séance garde sa version, sauf si tu coches le contraire.',
          'Corriger pour un seul athlète : clic droit sur sa séance, puis « Modifier pour … seulement ». « Annuler » défait la dernière action, même pour tout le groupe.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Sur un athlète que tu consultes en lecture seule, les actions d\'écriture (planifier, dupliquer) sont désactivées — cohérent avec tes permissions.' },
      ],
    },
    {
      id: 'prescription',
      icon: 'shield-check',
      title: 'Règles de prescription DARI Lab',
      summary: 'Les principes appliqués partout dans l\'app.',
      blocks: [
        { kind: 'text', text: 'Ces règles ne sont pas des préférences : elles sont appliquées par le moteur sur tous les écrans, et expliquent la forme des données que tu vois.' },
        { kind: 'list', items: [
          'Prescription en fourchettes (min–max), jamais de valeur sèche : une cible unique donne une fausse précision.',
          'État de forme = fatigue + douleur, jamais le RPE : le RPE dit la difficulté d\'une séance, pas l\'état de l\'athlète.',
          'Charge unifiée course + force (sRPE de Foster : RPE × durée) : un seul score, pas deux compteurs séparés.',
          'L\'athlète peut déplacer une séance, jamais en modifier le contenu : la prescription reste celle du coach.',
          '1RM estimé par défaut avec la formule Nuzzo (Pr. Lacourpaille).',
        ] },
        { kind: 'callout', tone: 'info', text: 'Les bornes des domaines d\'intensité par défaut se règlent dans Paramètres ; elles s\'appliquent aux nouveaux athlètes, et restent ajustables athlète par athlète sur sa fiche physio.' },
      ],
    },
    {
      id: 'suivi',
      icon: 'activity',
      title: 'Suivi & charge',
      summary: 'Dashboard, pastilles de forme, ACWR/CTL/ATL, analytics, prévu vs réalisé.',
      blocks: [
        { kind: 'list', items: [
          'Tableau de bord : athlètes par discipline, pastilles de forme, prochaines courses, KPI cliquables.',
          'Pastille de forme : verte/orange/rouge, calculée sur fatigue + douleur (jamais le RPE).',
          'Charge : ACWR (ratio aigu/chronique), ATL/CTL, monotonie, répartition par domaine d\'intensité.',
          'Analytics : volume prévu/réalisé, distribution des zones, adhérence au programme.',
          'Rapprochement prévu ↔ réalisé : l\'activité importée se rattache à la séance, avec les écarts.',
        ] },
        { kind: 'callout', tone: 'tip', text: 'Surveille les athlètes dont l\'ACWR sort de la bande de sécurité ou dont la pastille passe au rouge : ce sont tes priorités d\'ajustement de la semaine.' },
      ],
    },
    {
      id: 'communication',
      icon: 'message-square',
      title: 'Communication',
      summary: 'Messagerie temps réel, pièces jointes, notifications.',
      blocks: [
        { kind: 'text', text: 'Échange avec chaque athlète via une messagerie en temps réel, avec pièces jointes (images, PDF).' },
        { kind: 'text', text: 'Le quotidien passe par les notifications push et le centre de notifications (icône cloche) : nouvelle séance, retour d\'un athlète, rappel de séance. Tu règles les canaux dans Réglages → Notifications.' },
        { kind: 'callout', tone: 'info', text: 'Les e-mails sont réservés à ce qui ne peut pas passer autrement : création de compte, mot de passe oublié, invitations, et le récapitulatif quotidien d\'alertes. Ce choix garde ta boîte mail lisible — et celle de tes athlètes.' },
      ],
    },
    {
      id: 'objectifs',
      icon: 'flag',
      title: 'Objectifs & courses',
      summary: 'Créer une course cible A/B/C avec compte à rebours.',
      blocks: [
        { kind: 'text', text: 'Crée les courses cibles d\'un athlète (date, distance, priorité A/B/C). Le compte à rebours J-XX s\'affiche côté athlète et oriente la planification (affûtage, calage du plan).' },
      ],
    },
    {
      id: 'integrations',
      icon: 'watch',
      title: 'Intégrations & export',
      summary: 'Strava, Garmin et COROS (côté athlète), import FIT/GPX/TCX, export PDF du programme.',
      blocks: [
        { kind: 'list', items: [
          'Strava, Garmin et COROS : la connexion est faite par l\'athlète, depuis Profil → « Gérer mes connexions ». Garmin et COROS sont en bêta.',
          'Garmin et COROS : les séances des 14 prochains jours partent sur la montre de l\'athlète, et ses sorties reviennent automatiquement. Garmin reçoit aussi le renforcement ; COROS, seulement la course.',
          'COROS ne permet pas de supprimer une séance envoyée : une séance retirée ou déplacée y reste, marquée « Annulée par ton coach ».',
          'Import de fichiers FIT, GPX et TCX, et saisie manuelle d\'activités côté athlète.',
          'Export PDF du programme d\'un athlète pour un partage hors-ligne.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Pour une autre montre, l\'export FIT de son application s\'importe tel quel : c\'est le format natif des montres, avec les totaux qu\'elles ont mesurés.' },
      ],
    },
    {
      id: 'club',
      icon: 'building-2',
      title: 'Gérer le club (responsable)',
      summary: 'Coachs, groupes et périmètre — pour les responsables de club.',
      blocks: [
        { kind: 'text', text: 'En tant que responsable de club, tu gères les coachs et les groupes d\'entraînement depuis l\'espace Club. Chaque coach ne voit que ses athlètes et ceux du club selon ses permissions ; les données restent cloisonnées par club.' },
      ],
    },
    {
      id: 'inviter',
      icon: 'link',
      title: 'Inviter et se faire connaître',
      summary: 'Liens d\'invitation par SMS/WhatsApp, QR code, page publique partageable.',
      blocks: [
        { kind: 'text', text: 'Athlètes → « Inviter par lien » ouvre vos liens d\'invitation. Deux réglages couvrent l\'essentiel :' },
        { kind: 'list', items: [
          'Pour une personne : entrée directe, un seul usage, 30 jours. L\'athlète ouvre le lien, crée son compte, et vous suit aussitôt.',
          'À partager largement (groupe WhatsApp, affiche, réseaux) : chaque arrivée est une demande que vous validez.',
          'Options : rejoindre le club ou rester votre athlète privé, groupe d\'arrivée, nombre d\'utilisations, durée. Un lien se désactive à tout moment.',
        ] },
        { kind: 'text', text: 'Votre page publique (/c/votre-nom) présente votre accompagnement, avec un aperçu propre dans WhatsApp, Instagram ou par e-mail. Le kit de partage propose le lien, un QR code et une image au format story.' },
        { kind: 'callout', tone: 'tip', text: 'Un athlète déjà suivi ailleurs peut ouvrir votre lien : il confirme le changement, et son ancien suivi s\'arrête quand il entre chez vous.' },
      ],
    },
    {
      id: 'fin-suivi',
      icon: 'door-open',
      title: 'Fin de suivi et départs',
      summary: 'Mettre fin à un suivi, préavis, athlète qui part, coach qui quitte le club.',
      blocks: [
        { kind: 'list', items: [
          'Mettre fin au suivi (fiche athlète) : l\'athlète a 7 jours de préavis, avec un rappel la veille. Vous pouvez annuler pendant ce délai, et choisir de laisser ses séances à venir.',
          'Un athlète qui part (ou change de coach) : vous êtes prévenu. Sa fiche reste chez vous en lecture, avec son historique.',
          'Un athlète qui revient : il retrouve sa fiche d\'avant, avec tout son historique.',
          'Un coach qui quitte le club (lui-même, ou retiré par le responsable) : l\'écran Club montre d\'abord ce qui va se passer. Les athlètes du club restent au club et passent au coach choisi ; ses athlètes privés le suivent dans son espace indépendant.',
        ] },
      ],
    },
    {
      id: 'faq',
      icon: 'circle-help',
      title: 'Questions fréquentes',
      summary: 'Invitation, allures sans test, lecture seule.',
      blocks: [
        { kind: 'text', text: 'Mon athlète n\'a pas reçu l\'invitation par e-mail. — Ouvre sa fiche, clique « Inviter » puis copie le lien et envoie-le toi-même (SMS/WhatsApp). L\'e-mail automatique n\'est pas indispensable.' },
        { kind: 'text', text: 'Je n\'ai pas de test lactate pour cet athlète. — Les prescriptions en seuils utilisent automatiquement le VDOT (à partir d\'un chrono). Saisis au moins une performance récente.' },
        { kind: 'text', text: 'Pourquoi certaines actions sont-elles grisées ? — Tu consultes probablement un athlète en lecture seule. L\'écriture (planifier, dupliquer) dépend de tes permissions sur cet athlète.' },
        { kind: 'text', text: 'La pastille de forme s\'appuie-t-elle sur le RPE ? — Non, jamais. Elle combine fatigue et douleur uniquement.' },
        { kind: 'text', text: 'Mes séances arrivent-elles sur la montre de l\'athlète ? — Oui s\'il a relié Garmin ou COROS (en bêta) : les 14 prochains jours, mis à jour toutes les 15 minutes. Avec Strava, seules ses sorties remontent.' },
      ],
    },
  ],
};

// ===========================================================================
// ADMINISTRATEUR PLATEFORME
// ===========================================================================
const ADMIN: HelpGuide = {
  audience: 'admin',
  title: 'Guide de l\'administrateur',
  subtitle: 'Superviser la plateforme : clubs, comptes, conformité et exploitation.',
  sections: [
    {
      id: 'role',
      icon: 'shield-check',
      title: 'Le rôle d\'administrateur',
      summary: 'Périmètre et responsabilités de l\'admin plateforme.',
      blocks: [
        { kind: 'text', text: 'L\'administrateur plateforme supervise l\'ensemble des clubs et des comptes. Il n\'entraîne pas d\'athlète : il assure le bon fonctionnement, le support et la conformité.' },
        { kind: 'callout', tone: 'warn', text: 'Tes actions sont transverses à tous les clubs. Manipule les suppressions de clubs et de comptes avec prudence : elles sont définitives.' },
      ],
    },
    {
      id: 'dashboard',
      icon: 'layout-dashboard',
      title: 'Tableau de bord & supervision',
      summary: 'Vue d\'ensemble : clubs, utilisateurs, athlètes, activité.',
      blocks: [
        { kind: 'text', text: 'Le tableau de bord admin montre d\'abord les anomalies à traiter (plafond d\'e-mails, comptes bloqués, invitations expirées, demandes de club en attente), puis les volumes et l\'usage. « Configuration » dit quelles intégrations sont actives (Strava, Garmin, COROS, e-mail, push), sans jamais afficher un secret.' },
      ],
    },
    {
      id: 'clubs',
      icon: 'building-2',
      title: 'Gérer les clubs',
      summary: 'Créer, consulter et administrer les clubs.',
      blocks: [
        { kind: 'text', text: 'Depuis « Clubs », créez et administrez les clubs de la plateforme. Chaque club est une frontière de données stricte : aucun coach ne voit au-delà de son club.' },
      ],
    },
    {
      id: 'users',
      icon: 'users',
      title: 'Gérer les utilisateurs',
      summary: 'Coachs et responsables de club, rôles et accès.',
      blocks: [
        { kind: 'text', text: 'La section « Utilisateurs » liste les comptes coach et responsable de club. Tu y gères leur rattachement et leurs accès.' },
        { kind: 'callout', tone: 'info', text: 'Les rôles sensibles (responsable de club, admin) ouvrent des actions de gestion supplémentaires. Attribuez-les avec discernement.' },
      ],
    },
    {
      id: 'athletes',
      icon: 'user',
      title: 'Gérer les athlètes',
      summary: 'Vue transverse des athlètes, multi-club.',
      blocks: [
        { kind: 'text', text: 'La vue « Athlètes » est transverse à tous les clubs (support et supervision). L\'édition d\'un athlète depuis l\'admin reste tracée et cloisonnée à son club d\'origine.' },
      ],
    },
    {
      id: 'invitations',
      icon: 'paperclip',
      title: 'Invitations',
      summary: 'Suivre l\'état des invitations (en attente, acceptées).',
      blocks: [
        { kind: 'text', text: 'Suis l\'état des invitations émises (en attente, acceptées, expirées) pour diagnostiquer un onboarding qui bloque.' },
      ],
    },
    {
      id: 'demo',
      icon: 'refresh-cw',
      title: 'Démo & essais',
      summary: 'Espaces d\'essai jetables et jeu de démonstration.',
      blocks: [
        { kind: 'text', text: '« Essayer sans inscription », sur la page d\'accueil, ouvre pour chaque visiteur un espace rempli comme la démonstration. Il est supprimé avec tout son contenu au bout de 24 heures. Ces espaces n\'apparaissent ni dans les listes ni dans les compteurs d\'administration.' },
        { kind: 'text', text: 'Un espace d\'essai ne peut ni inviter, ni relier une montre, ni envoyer de notification, ni écrire à un coach de l\'annuaire. L\'offre se ferme par la variable TRIAL_ENABLED.' },
        { kind: 'callout', tone: 'info', text: 'Le jeu de démonstration complet n\'existe qu\'en environnement de développement. Aucune réinitialisation n\'est possible depuis l\'administration : une plateforme qui accueille de vrais clubs n\'a pas de bouton pour les effacer.' },
      ],
    },
    {
      id: 'securite',
      icon: 'lock',
      title: 'Sécurité, RGPD & exploitation',
      summary: 'Secrets, chiffrement santé, sauvegardes, monitoring.',
      blocks: [
        { kind: 'list', items: [
          'Données de santé chiffrées au repos (AES-256-GCM) ; jetons d\'intégration chiffrés également.',
          'Consentement RGPD explicite à l\'onboarding ; export et suppression de compte côté athlète.',
          'Secrets de production obligatoires : l\'application refuse de démarrer avec des valeurs par défaut.',
          'Cloisonnement multi-club systématique (anti-IDOR) sur chaque ressource.',
        ] },
        { kind: 'callout', tone: 'info', text: 'Exploitation (sauvegardes base de données, monitoring d\'erreurs, supervision de santé) : la mise en place pas-à-pas est documentée pour l\'équipe technique. Vérifie que sauvegardes et remontée d\'erreurs sont actives avant toute montée en charge.' },
      ],
    },
    {
      id: 'faq',
      icon: 'circle-help',
      title: 'Questions fréquentes',
      summary: 'Onboarding bloqué, e-mails, périmètre des données.',
      blocks: [
        { kind: 'text', text: 'Un athlète ne reçoit pas son e-mail. — Tant que l\'envoi d\'e-mails n\'est pas configuré, le coach partage le lien d\'invitation manuellement (copie depuis la fiche athlète). Vérifie la configuration d\'envoi pour automatiser.' },
        { kind: 'text', text: 'Un coach voit-il les athlètes d\'un autre club ? — Non. Le cloisonnement par club est strict et vérifié sur chaque accès.' },
      ],
    },
  ],
};

export const HELP_GUIDES: Record<HelpAudience, HelpGuide> = {
  athlete: ATHLETE,
  coach: COACH,
  admin: ADMIN,
};
