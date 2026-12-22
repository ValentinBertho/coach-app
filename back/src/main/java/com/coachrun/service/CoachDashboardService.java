package com.coachrun.service;

import com.coachrun.dto.response.AthleteFormResponse;
import com.coachrun.dto.response.CoachAlertResponse;
import com.coachrun.dto.response.CoachDashboardResponse;
import com.coachrun.dto.response.CoachDaySessionResponse;
import com.coachrun.dto.response.CoachFormDashboardResponse;
import com.coachrun.dto.response.FeedbackQueueItemResponse;
import com.coachrun.dto.response.RaceObjectiveResponse;
import com.coachrun.engine.FormStatusEngine;
import com.coachrun.entity.enums.FormStatus;
import com.coachrun.repository.CoachAthleteRelationRepository;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.CoachAthleteRelation;
import com.coachrun.entity.ScheduledStrengthSession;
import com.coachrun.entity.Workout;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.Discipline;
import com.coachrun.entity.enums.RaceObjectiveStatus;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.RaceObjectiveRepository;
import com.coachrun.repository.ScheduledStrengthSessionRepository;
import com.coachrun.repository.WorkoutRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Agrégation des indicateurs du tableau de bord coach. */
@lombok.extern.slf4j.Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CoachDashboardService {

    private final AthleteRepository athleteRepository;
    private final WorkoutRepository workoutRepository;
    private final RaceObjectiveRepository raceRepository;
    private final FormStatusEngine formStatusEngine;
    private final CoachAthleteRelationRepository relationRepository;
    private final AthleteLoadService loadService;
    private final AthleteFeedbackService feedbackService;
    private final com.coachrun.security.AthleteAccessValidator accessValidator;
    private final ScheduledStrengthSessionRepository strengthRepository;
    private final ClockService clock;
    private final com.coachrun.repository.AthleteUnavailabilityRepository unavailabilityRepository;
    private final ProgressionService progressionService;

    /**
     * KPI du cockpit, restreints au périmètre choisi (all / mine / private / club) — comme la
     * jauge de forme et les alertes. Sans cela, changer de périmètre ne rechargeait que la
     * forme, et les KPI continuaient de décrire tout le club.
     */
    public CoachDashboardResponse compute(UUID clubId, String scope, UUID coachId) {
        LocalDate today = clock.today();
        LocalDate monday = today.with(DayOfWeek.MONDAY);
        LocalDate nextMonday = monday.plusWeeks(1);

        List<Athlete> athletes = athletesInScope(clubId, scope, coachId);
        List<UUID> ids = athletes.stream().map(Athlete::getId).toList();

        long activeAthletes = athletes.stream().filter(a -> a.getStatus() == AthleteStatus.ACTIVE).count();
        long pending = athletes.stream().filter(a -> a.getInviteToken() != null).count();
        // « Retours à traiter » : retours d'athlètes (RPE / douleur / commentaire) non encore vus.
        // Le KPI compte exactement les lignes de la file — il pointe dessus.
        long toReview = feedbackQueue(clubId, scope, coachId, DEFAULT_FEEDBACK_WINDOW_DAYS).size();

        if (ids.isEmpty()) {
            return new CoachDashboardResponse(0, 0, 0, 0, List.of(),
                    new CoachDashboardResponse.GettingStarted(null, null, false, false));
        }

        long completedThisWeek = workoutRepository.countByAthleteIdInAndStatusAndScheduledDateBetween(
                ids, WorkoutStatus.COMPLETED, monday, nextMonday);
        // Le nom de l'athlète accompagne chaque course : sur une liste multi-athlètes,
        // « Marathon de Paris » sans savoir de qui il s'agit ne dit rien au coach.
        var races = raceRepository
                .findTop5ByAthleteIdInAndStatusAndRaceDateGreaterThanEqualOrderByRaceDateAsc(
                        ids, RaceObjectiveStatus.UPCOMING, today)
                .stream().map(r -> RaceObjectiveResponse.from(r, displayName(r.getAthlete()), today)).toList();

        return new CoachDashboardResponse(activeAthletes, pending, toReview, completedThisWeek, races,
                gettingStarted(athletes, ids));
    }

    /**
     * Le guide de démarrage s'éteignait à la création du premier athlète, donc avant la seule étape
     * qui compte : une séance avec une allure. Il reste jusque-là. Un coach dont les athlètes
     * courent déjà ({@code COMPLETED}) n'en a pas besoin, même s'il prescrit sans allure.
     */
    private CoachDashboardResponse.GettingStarted gettingStarted(List<Athlete> athletes, List<UUID> ids) {
        if (workoutRepository.existsStarted(ids)) {
            return null;
        }
        Athlete target = athletes.stream()
                .filter(a -> a.getStatus() == AthleteStatus.ACTIVE)
                .min(java.util.Comparator.comparing(CoachDashboardService::hasReference)
                        .thenComparing(Athlete::getCreatedAt))
                .orElse(null);
        if (target == null) {
            return new CoachDashboardResponse.GettingStarted(null, null, false, false);
        }
        return new CoachDashboardResponse.GettingStarted(target.getId(), target.getFirstName(),
                hasReference(target), workoutRepository.existsByAthleteIdIn(ids));
    }

    private static boolean hasReference(Athlete a) {
        return a.getVdot() != null || a.getVma() != null || a.getLt1Ms() != null
                || a.getLt2Ms() != null || a.getVcMs() != null;
    }

    /**
     * File « retours à traiter » : tous athlètes du périmètre confondus, les séances réalisées
     * dont l'athlète a laissé un retour (RPE, douleur, commentaire) et que le coach n'a pas
     * encore marquées comme traitées. Course et force unifiées, triées du plus récent au plus
     * ancien.
     *
     * @param days profondeur de la fenêtre en jours (bornée entre 1 et 90, 14 par défaut).
     *             Sans borne, la file cumulait tout l'historique jamais marqué comme traité et
     *             cessait d'être lisible au bout de quelques semaines.
     */
    public List<FeedbackQueueItemResponse> feedbackQueue(UUID clubId, String scope, UUID coachId,
                                                        int days) {
        List<Athlete> athletes = activeOnly(athletesInScope(clubId, scope, coachId));
        if (athletes.isEmpty()) {
            return List.of();
        }
        java.time.LocalDate since = clock.today().minusDays(windowDays(days));
        Map<UUID, String> names = athletes.stream()
                .collect(java.util.stream.Collectors.toMap(Athlete::getId, CoachDashboardService::displayName));
        List<UUID> ids = List.copyOf(names.keySet());

        List<FeedbackQueueItemResponse> items = new ArrayList<>();
        for (Workout w : workoutRepository.findPendingFeedback(ids, since)) {
            items.add(new FeedbackQueueItemResponse(
                    "COURSE", w.getId(), w.getAthlete().getId(), names.get(w.getAthlete().getId()),
                    w.getTitle(), w.getScheduledDate(),
                    w.getRpe() == null ? null : w.getRpe().doubleValue(),
                    w.getFatigue(), w.getPain(), w.getFeel(),
                    com.coachrun.util.InjuryCodec.read(w.getInjuriesJson()),
                    w.getAthleteComment()));
        }
        for (ScheduledStrengthSession s : strengthRepository.findPendingFeedback(ids, since)) {
            items.add(new FeedbackQueueItemResponse(
                    "STRENGTH", s.getId(), s.getAthlete().getId(), names.get(s.getAthlete().getId()),
                    s.getTitle(), s.getScheduledDate(),
                    s.getSessionRpe() == null ? null : s.getSessionRpe().doubleValue(),
                    // Le débrief de force ne collecte encore ni sensation ni blessure : la file
                    // affiche donc ce qu'elle a, sans prétendre à une absence de déclaration.
                    s.getSessionFatigue(), s.getSessionPain(), null, java.util.List.of(),
                    s.getSessionComment()));
        }
        items.sort(java.util.Comparator
                .comparing(FeedbackQueueItemResponse::sessionDate).reversed()
                .thenComparing(FeedbackQueueItemResponse::athleteName));
        return items;
    }

    /**
     * La journée d'un coach : les séances de course prévues un jour donné, tous athlètes de son
     * périmètre confondus.
     *
     * <p>C'est l'information que le calendrier ne sait pas donner. Il se lit athlète par athlète ;
     * la question « qu'est-ce qui est prévu aujourd'hui, et pour qui » demandait donc d'ouvrir
     * autant de fiches que d'athlètes suivis — impraticable sur un téléphone, et déjà pénible
     * ailleurs.</p>
     *
     * <p>Course seulement : le renforcement a son propre écran, ses propres formats et son propre
     * débrief. L'unifier ici mêlerait deux gestes de coaching différents dans une liste dont la
     * seule promesse est de tenir sur un écran de téléphone.</p>
     */
    public List<CoachDaySessionResponse> day(UUID clubId, String scope, UUID coachId, LocalDate date) {
        // Athlètes actifs seulement, comme le compteur « Athlètes actifs » et la liste des
        // athlètes : un athlète archivé garde ses séances planifiées, et « Ma journée » en
        // affichait onze quand la page Athlètes en comptait six.
        List<Athlete> athletes = activeOnly(athletesInScope(clubId, scope, coachId));
        if (athletes.isEmpty()) {
            return List.of();
        }
        Map<UUID, String> names = athletes.stream()
                .collect(java.util.stream.Collectors.toMap(Athlete::getId, CoachDashboardService::displayName));
        LocalDate day = date == null ? clock.today() : date;

        return workoutRepository.findByAthletesAndDate(List.copyOf(names.keySet()), day).stream()
                .map(w -> CoachDaySessionResponse.from(w, names.get(w.getAthlete().getId())))
                .sorted(java.util.Comparator.comparing(CoachDaySessionResponse::athleteName,
                        java.util.Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    /** Fenêtre par défaut de la file de retours, bornée pour rester une file de travail. */
    public static final int DEFAULT_FEEDBACK_WINDOW_DAYS = 14;

    private static int windowDays(int days) {
        return Math.max(1, Math.min(days <= 0 ? DEFAULT_FEEDBACK_WINDOW_DAYS : days, 90));
    }

    /**
     * Marque d'un coup tous les retours en attente du périmètre et de la fenêtre courants.
     * Sans ça, vider la file demandait un clic par ligne — et personne ne le faisait.
     *
     * @return nombre de retours marqués (course + force)
     */
    @org.springframework.transaction.annotation.Transactional
    public int markAllFeedbackReviewed(UUID clubId, String scope, UUID coachId, int days) {
        List<Athlete> athletes = athletesInScope(clubId, scope, coachId);
        if (athletes.isEmpty()) {
            return 0;
        }
        List<UUID> ids = athletes.stream().map(Athlete::getId).toList();
        java.time.LocalDate since = clock.today().minusDays(windowDays(days));
        java.time.Instant now = java.time.Instant.now();

        int marked = 0;
        for (Workout w : workoutRepository.findPendingFeedback(ids, since)) {
            w.setCoachReviewedAt(now);
            marked++;
        }
        for (ScheduledStrengthSession s : strengthRepository.findPendingFeedback(ids, since)) {
            s.setCoachReviewedAt(now);
            marked++;
        }
        log.info("Retours marqués comme traités en masse : {} (club={}, scope={}, {} j)",
                marked, clubId, scope, windowDays(days));
        return marked;
    }

    /**
     * Marque comme traités les retours <b>sélectionnés</b> par le coach dans la boîte de tri.
     *
     * <p>Seuls les retours qui figurent dans la file du coach (même périmètre, même fenêtre)
     * sont touchés : un identifiant de séance hors de son périmètre est ignoré, pas traité. La
     * sélection vient du client ; l'autorisation, elle, se refait ici, par construction — on ne
     * marque que ce que {@link #feedbackQueue} lui aurait montré.</p>
     *
     * @param keys retours désignés par « KIND:sessionId » (COURSE ou STRENGTH)
     * @return nombre de retours effectivement marqués
     */
    @org.springframework.transaction.annotation.Transactional
    public int markFeedbackReviewed(UUID clubId, String scope, UUID coachId, int days,
                                    java.util.Set<String> keys) {
        if (keys.isEmpty()) {
            return 0;
        }
        List<Athlete> athletes = athletesInScope(clubId, scope, coachId);
        if (athletes.isEmpty()) {
            return 0;
        }
        List<UUID> ids = athletes.stream().map(Athlete::getId).toList();
        java.time.LocalDate since = clock.today().minusDays(windowDays(days));
        java.time.Instant now = java.time.Instant.now();

        int marked = 0;
        for (Workout w : workoutRepository.findPendingFeedback(ids, since)) {
            if (keys.contains("COURSE:" + w.getId())) {
                w.setCoachReviewedAt(now);
                marked++;
            }
        }
        for (ScheduledStrengthSession s : strengthRepository.findPendingFeedback(ids, since)) {
            if (keys.contains("STRENGTH:" + s.getId())) {
                s.setCoachReviewedAt(now);
                marked++;
            }
        }
        log.info("Retours sélectionnés marqués comme traités : {} sur {} demandés (club={}, scope={})",
                marked, keys.size(), clubId, scope);
        return marked;
    }

    /**
     * L'ACWR dit en français : « 1,60 » n'apprend rien à qui ne connaît pas le sigle, « 60 % au-dessus
     * de son habituel » se comprend sans formation. C'est le même chiffre.
     */
    static String loadGap(double ratio) {
        long pct = Math.round(Math.abs(ratio - 1) * 100);
        return "Charge " + pct + " % "
                + (ratio >= 1 ? "au-dessus" : "en dessous") + " de son habituel, sur 7 jours.";
    }

    private static String displayName(Athlete a) {
        return (a.getFirstName() + " " + a.getLastName()).trim();
    }

    /**
     * État de forme d'un athlète : la classification fatigue + douleur, <b>si le signal est encore
     * frais</b>.
     *
     * <p>Le moteur reste intact — il traduit deux nombres en couleur, c'est tout son rôle, et
     * l'invariant « jamais le RPE » lui appartient. La péremption est une décision de service :
     * elle dépend de la date du retour, que le moteur n'a pas à connaître.</p>
     *
     * <p>Sans elle, une valeur absente était lue comme un zéro et un athlète sans aucun retour
     * s'affichait vert ; et un rouge déclaré après une compétition restait rouge des semaines
     * durant, en tête de la file « à surveiller », devant les athlètes qui, eux, avaient signalé
     * quelque chose le matin même.</p>
     */
    private FormStatus formStatusOf(AthleteFeedbackService.LastFeedback last) {
        return last.isFresh(clock.today())
                ? formStatusEngine.classify(last.fatigue(), last.pain())
                : FormStatus.STALE;
    }

    /**
     * Tableau de bord « état de forme » : athlètes actifs répartis Route/Trail, chacun avec sa
     * pastille de forme (fatigue + douleur du dernier retour).
     */
    public CoachFormDashboardResponse formDashboard(UUID clubId, String scope, UUID coachId) {
        List<AthleteFormResponse> route = new ArrayList<>();
        List<AthleteFormResponse> trail = new ArrayList<>();

        for (Athlete a : athletesInScope(clubId, scope, coachId)) {
            if (a.getStatus() != AthleteStatus.ACTIVE) {
                continue;
            }
            // Course + force confondues : un retour de renforcement compte autant qu'une course.
            AthleteFeedbackService.LastFeedback last = feedbackService.lastFeedback(a.getId());
            AthleteFormResponse row = AthleteFormResponse.of(
                    a, formStatusOf(last),
                    last.fatigue(), last.pain(), last.date());

            if (a.getDiscipline() == Discipline.TRAIL) {
                trail.add(row);
            } else {
                route.add(row);
            }
        }

        return new CoachFormDashboardResponse(
                route.size() + trail.size(), route.size(), trail.size(), route, trail);
    }

    /**
     * Athlètes d'un périmètre : all = tout le club (ce que je peux voir) ; club = les athlètes du
     * club sur lesquels j'ai l'écriture ; private = mes athlètes privés ; mine = les deux.
     *
     * <p><b>« Tout le club » n'est pas « tous les athlètes du club ».</b> Ce chemin renvoyait la
     * table entière sans passer par
     * {@link com.coachrun.security.AthleteAccessValidator} — alors que le calendrier de groupe,
     * lui, filtre athlète par athlète. Comme le périmètre par défaut du cockpit est {@code all},
     * un coach assistant y lisait la fatigue et la douleur des athlètes <b>privés</b> de ses
     * collègues, sur l'écran le plus consulté du produit. Un athlète privé n'est jamais partagé :
     * c'est la règle du modèle multi-coach, et elle vaut ici comme ailleurs.</p>
     *
     * <p>Le filtrage utilise la variante par identifiant de coach, qui ne connaît pas le rôle
     * plateforme : un {@code PLATFORM_ADMIN} qui ouvrirait un cockpit de club n'y verrait donc pas
     * les athlètes privés. C'est volontaire — la supervision passe par le back-office
     * d'administration, pas par une vue de coach.</p>
     */
    /**
     * Même périmètre, exposé pour les écrans qui s'y adossent — la file de propositions notamment.
     * Passer par la même méthode garantit qu'une proposition ne peut pas concerner un athlète que
     * le coach n'a pas le droit de voir, exactement comme la jauge de forme et les alertes.
     */
    private static List<Athlete> activeOnly(List<Athlete> athletes) {
        return athletes.stream().filter(a -> a.getStatus() == AthleteStatus.ACTIVE).toList();
    }

    public List<Athlete> athletesInScopeFor(UUID clubId, String scope, UUID coachId) {
        return athletesInScope(clubId, scope, coachId);
    }

    private List<Athlete> athletesInScope(UUID clubId, String scope, UUID coachId) {
        if (scope == null || scope.isBlank() || "all".equalsIgnoreCase(scope)) {
            // Rattachement additionnel compris : la liste des athlètes et la recherche l'acceptent
            // depuis toujours, pas ce périmètre-ci. Un athlète rattaché à un second club figurait
            // donc dans la liste de ce club sans jamais apparaître dans son tableau de bord, ses
            // alertes ni son bilan hebdomadaire.
            List<Athlete> all = athleteRepository.findByClubMembershipOrderByLastNameAsc(clubId);
            if (coachId == null) {
                // Balayage serveur (digest quotidien) : pas de coach demandeur, donc rien à
                // filtrer. Le digest réachemine ensuite chaque alerte vers le coach référent.
                return all;
            }
            return all.stream()
                    .filter(a -> accessValidator.effectiveLevel(coachId, a.getId()).isPresent())
                    .toList();
        }
        // Les athlètes privés du coach : lui seul les voit, et il en est le référent par
        // construction. Ils ne peuvent venir que de ses relations.
        java.util.LinkedHashMap<UUID, Athlete> mine = new java.util.LinkedHashMap<>();
        if (!"club".equalsIgnoreCase(scope)) {
            relationRepository.findByCoachIdAndActiveTrue(coachId).stream()
                    .filter(rel -> rel.getClub() == null)
                    .map(CoachAthleteRelation::getAthlete)
                    .filter(a -> a.getClub() != null && clubId.equals(a.getClub().getId()))
                    .forEach(a -> mine.put(a.getId(), a));
        }

        // Ses athlètes CLUB : ceux sur lesquels il peut agir, et non les seuls qu'il a créés.
        //
        // Le périmètre ne regardait que les relations coach↔athlète. Un coach principal qui
        // n'avait créé personne — le cas d'un club dont le propriétaire a saisi les athlètes —
        // ouvrait donc « Mes athlètes » sur une liste vide, alors qu'il a l'écriture sur tout le
        // club. Écrire à quelqu'un, ce n'est pas la même chose que le suivre : c'est l'écriture
        // qui définit « les miens », pas la propriété de la fiche.
        if (!"private".equalsIgnoreCase(scope)) {
            for (Athlete a : athleteRepository.findByClubMembershipOrderByLastNameAsc(clubId)) {
                if (canWrite(coachId, a.getId()) && !isPrivateAthlete(a.getId())) {
                    mine.put(a.getId(), a);
                }
            }
        }

        return mine.values().stream()
                .sorted(java.util.Comparator.comparing(Athlete::getLastName,
                        java.util.Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    /** Le coach peut-il prescrire à cet athlète ? (même règle que les {@code @PreAuthorize}) */
    private boolean canWrite(UUID coachId, UUID athleteId) {
        return accessValidator.effectiveLevel(coachId, athleteId)
                .map(l -> l.atLeast(com.coachrun.entity.enums.PermissionLevel.WRITE))
                .orElse(false);
    }

    /**
     * L'athlète est-il <b>privé</b> ? Sa relation référente porte le rattachement : sans club,
     * il n'appartient qu'à son référent. Séparer les deux listes est ce qui permet à « Privés »
     * et « Club » de rester deux périmètres distincts.
     */
    private boolean isPrivateAthlete(UUID athleteId) {
        return relationRepository.findByAthleteIdAndReferentTrueAndActiveTrue(athleteId)
                .map(CoachAthleteRelation::isPrivate)
                .orElse(false);
    }

    /**
     * File d'alertes actionnables : pour chaque athlète actif du périmètre, détecte douleur, fatigue,
     * charge à risque (ACWR/monotonie), séances manquées et silence. Triées par gravité (rouge
     * d'abord). Transforme le tableau de bord « descriptif » en outil de pilotage par exception.
     */
    public List<CoachAlertResponse> alerts(UUID clubId, String scope, UUID coachId) {
        LocalDate today = clock.today();
        List<CoachAlertResponse> alerts = new ArrayList<>();
        List<Athlete> inScope = athletesInScope(clubId, scope, coachId);

        // --- Réponses d'athlètes en attente de lecture ---
        // En tête de file, avant tout le reste : c'est la seule ligne où quelqu'un attend une
        // réponse d'un humain. Les autres alertes décrivent un état (une douleur, une charge, un
        // silence) qui sera encore là demain ; celle-ci se périme — un athlète qui répond le soir
        // et n'obtient rien pendant trois jours cesse de répondre.
        alerts.addAll(pendingReplyAlerts(inScope, today));

        for (Athlete a : inScope) {
            if (a.getStatus() != AthleteStatus.ACTIVE) {
                continue;
            }
            String name = (a.getFirstName() + " " + a.getLastName()).trim();
            String discipline = a.getDiscipline() == Discipline.TRAIL ? "TRAIL" : "ROUTE";

            // Ce que le coach a déjà saisi ne doit pas lui revenir en alerte : une indisponibilité
            // déclarée explique à elle seule les séances non faites, le silence et la charge qui
            // retombe. Sans ce filtre, l'athlète blessé devenait le plus alarmant du club, tous les
            // matins, pendant toute la durée de sa blessure.
            List<com.coachrun.entity.AthleteUnavailability> unavailable = unavailabilityRepository
                    .findByAthleteIdAndEndDateGreaterThanEqualAndStartDateLessThanEqual(
                            a.getId(), today.minusDays(MISSED_WINDOW_DAYS), today);

            // --- Douleur (dernier retour, course ou force) ---
            AthleteFeedbackService.LastFeedback lastFeedback = feedbackService.lastFeedback(a.getId());
            // Une douleur périmée n'est pas une douleur d'aujourd'hui : elle ne doit plus lever
            // d'alerte, sinon un athlète qui a cessé de saisir reste en tête de file pour toujours.
            // Son silence, lui, est déjà couvert par l'alerte « athlète silencieux » plus bas.
            Integer pain = lastFeedback.isFresh(today) ? lastFeedback.pain() : null;
            if (pain != null && pain >= 5) {
                alerts.add(alert(a, name, discipline, "RED", "PAIN",
                        "Douleur élevée", "Douleur " + pain + "/10 au dernier retour."));
            } else if (pain != null && pain >= 3) {
                alerts.add(alert(a, name, discipline, "ORANGE", "PAIN",
                        "Douleur signalée", "Douleur " + pain + "/10 au dernier retour."));
            }

            // --- Fatigue (dernier retour) ---
            // Mêmes seuils que la pastille de forme (FormStatusEngine). Sans cette ligne, le tableau
            // de bord citait des athlètes que « Ma journée » ne montrait pas, et inversement.
            Integer fatigue = lastFeedback.isFresh(today) ? lastFeedback.fatigue() : null;
            if (fatigue != null && fatigue >= 5) {
                alerts.add(alert(a, name, discipline, fatigue >= 8 ? "RED" : "ORANGE", FATIGUE,
                        fatigue >= 8 ? "Grosse fatigue" : "Fatigue signalée",
                        "Fatigue " + fatigue + "/10 au dernier retour."));
            }

            // --- Charge (ACWR / monotonie) ---
            try {
                var load = loadService.load(clubId, a.getId());
                Double ratio = load.ratio();
                if (ratio != null && ratio > 1.5) {
                    alerts.add(alert(a, name, discipline, "RED", "ACWR_HIGH",
                            "Charge en forte hausse", loadGap(ratio) + " Risque de blessure."));
                } else if (ratio != null && ratio >= 1.3) {
                    alerts.add(alert(a, name, discipline, "ORANGE", "ACWR_HIGH",
                            "Charge en hausse", loadGap(ratio)));
                } else if (ratio != null && ratio < 0.8 && load.sessions28d() > 0
                        && unavailable.isEmpty()) {
                    // Une charge qui retombe pendant une coupure déclarée n'est pas un
                    // désentraînement subi : c'est le plan.
                    alerts.add(alert(a, name, discipline, "ORANGE", "ACWR_LOW",
                            "Charge en baisse", loadGap(ratio)));
                }
                if (load.monotony() != null && load.monotony() >= 2.0) {
                    alerts.add(alert(a, name, discipline, "ORANGE", "MONOTONY",
                            "Journées trop semblables",
                            "Il manque un vrai jour facile, ou du repos, entre les jours durs."));
                }
            } catch (RuntimeException e) {
                // un calcul de charge en échec ne doit pas masquer les autres alertes
                com.coachrun.util.SwallowedError.report(CoachDashboardService.class,
                        "calcul de charge en échec pour l'athlète " + a.getId()
                                + ", alertes de charge absentes du tableau de bord", e);
            }

            // --- Force : douleur, RPE proche de l'échec, RIR nul, charge sous la prescription ---
            // Ces alertes existaient déjà mais restaient enfermées dans l'écran d'une séance :
            // il fallait les ouvrir une par une pour les voir. Elles remontent ici, dédoublonnées
            // par type — trois séries douloureuses dans la semaine, c'est une alerte, pas trois.
            try {
                java.util.Set<String> seenStrength = new java.util.HashSet<>();
                for (var sa : progressionService.recentAlerts(a.getId(), today.minusDays(MISSED_WINDOW_DAYS))) {
                    if (!seenStrength.add(sa.code())) {
                        continue;
                    }
                    alerts.add(alert(a, name, discipline,
                            "HIGH".equals(sa.level()) ? "RED" : "ORANGE",
                            "STRENGTH_" + sa.code(), "Renforcement — " + sa.exerciseName(), sa.message()));
                }
            } catch (RuntimeException e) {
                // un snapshot de séance illisible ne doit pas masquer les autres alertes
                com.coachrun.util.SwallowedError.report(CoachDashboardService.class,
                        "alertes de renforcement en échec pour l'athlète " + a.getId()
                                + ", absentes du tableau de bord", e);
            }

            // --- Séances manquées (14 derniers jours) ---
            List<Workout> recent = workoutRepository
                    .findByClubIdAndAthleteIdAndScheduledDateBetweenOrderByScheduledDateAsc(
                            clubId, a.getId(), today.minusDays(MISSED_WINDOW_DAYS), today);
            long missed = recent.stream()
                    .filter(w -> w.getScheduledDate().isBefore(today)
                            && w.getStatus() == WorkoutStatus.PLANNED
                            && !fallsWithin(w.getScheduledDate(), unavailable))
                    .count();
            if (missed >= 3) {
                alerts.add(alert(a, name, discipline, "RED", "MISSED",
                        missed + " séances manquées", "Sur les 14 derniers jours."));
            } else if (missed == 2) {
                alerts.add(alert(a, name, discipline, "ORANGE", "MISSED",
                        "2 séances manquées", "Sur les 14 derniers jours."));
            }

            // --- Silence (aucun retour depuis longtemps alors qu'un programme tourne) ---
            boolean hasRecentProgram = !recent.isEmpty();
            LocalDate lastFb = lastFeedback.date();
            long silence = lastFb == null ? Long.MAX_VALUE : ChronoUnit.DAYS.between(lastFb, today);
            // Un athlète en coupure déclarée n'a rien à déclarer : son silence est attendu.
            if (hasRecentProgram && silence > 10 && unavailable.isEmpty()) {
                String detail = lastFb == null ? "Aucun retour de séance enregistré."
                        : "Dernier retour il y a " + silence + " jours.";
                alerts.add(alert(a, name, discipline, "ORANGE", "SILENCE", "Athlète silencieux", detail));
            }
        }

        // Tri : les réponses qui attendent d'abord — quelqu'un est au bout —, puis rouge avant
        // orange, puis par nom pour la stabilité.
        alerts.sort(java.util.Comparator
                .comparingInt((CoachAlertResponse al) -> REPLY.equals(al.type()) ? 0 : 1)
                .thenComparingInt(al -> "RED".equals(al.severity()) ? 0 : 1)
                .thenComparing(CoachAlertResponse::athleteName));
        return alerts;
    }

    /** Code d'alerte de fatigue. Le digest du matin n'en retient que les plus graves. */
    public static final String FATIGUE = "FATIGUE";

    /** Code d'alerte d'une réponse d'athlète non lue. Partagé par le tri et l'action attachée. */
    private static final String REPLY = "REPLY";

    /**
     * Profondeur de la file des réponses. Plus large que celle des retours : une réponse est un
     * mot adressé à quelqu'un, elle ne se périme pas en deux semaines comme un RPE.
     */
    private static final int REPLY_WINDOW_DAYS = 60;

    /**
     * Les réponses d'athlètes qu'aucun coach n'a encore lues, une alerte par séance.
     *
     * <p><b>Le trou que cela bouche.</b> Le coach commente une séance pour demander un ressenti ;
     * l'athlète répond depuis sa fiche. La réponse arrivait dans la messagerie, et nulle part
     * ailleurs : ni sur la séance commentée, ni sur le cockpit, ni dans le digest du matin. Le
     * seul moyen de la trouver était d'ouvrir la boîte de réception au bon moment. En bêta, une
     * réponse envoyée le soir même a été découverte trois jours plus tard.</p>
     *
     * <p>L'action mène <b>à la séance</b>, pas à la fiche de l'athlète ni à la messagerie :
     * c'est là que la question a été posée, c'est là que la réponse se lit, et l'ouvrir vaut
     * accusé de lecture.</p>
     */
    private List<CoachAlertResponse> pendingReplyAlerts(List<Athlete> inScope, LocalDate today) {
        if (inScope.isEmpty()) {
            return List.of();
        }
        Map<UUID, Athlete> byId = inScope.stream()
                .collect(java.util.stream.Collectors.toMap(Athlete::getId, a -> a));
        List<CoachAlertResponse> out = new ArrayList<>();
        for (Workout w : workoutRepository.findPendingReplies(
                List.copyOf(byId.keySet()), today.minusDays(REPLY_WINDOW_DAYS))) {
            Athlete a = byId.get(w.getAthlete().getId());
            if (a == null) {
                continue;
            }
            String name = displayName(a);
            String discipline = a.getDiscipline() == Discipline.TRAIL ? "TRAIL" : "ROUTE";
            // Le détail nomme la séance et sa date, jamais le texte de la réponse : le cockpit
            // s'ouvre en salle, et un ressenti peut parler de douleur ou de moral.
            out.add(new CoachAlertResponse(a.getId(), name, discipline, "ORANGE", REPLY,
                    "T'a répondu", w.getTitle() + ", " + w.getScheduledDate().format(DAY_FR),
                    new CoachAlertResponse.SuggestedAction("OPEN_REPLY", "Lire la réponse",
                            "/app/athletes/" + a.getId() + "/workouts/" + w.getId())));
        }
        return out;
    }

    private static final java.time.format.DateTimeFormatter DAY_FR =
            java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", java.util.Locale.FRANCE);

    /** Profondeur de la fenêtre « séances manquées », et donc de la recherche d'indisponibilités. */
    private static final int MISSED_WINDOW_DAYS = 14;

    /** La date tombe-t-elle dans l'une des périodes d'indisponibilité déclarées ? */
    private static boolean fallsWithin(LocalDate date,
                                       List<com.coachrun.entity.AthleteUnavailability> windows) {
        return windows.stream().anyMatch(u ->
                !date.isBefore(u.getStartDate()) && !date.isAfter(u.getEndDate()));
    }

    private CoachAlertResponse alert(Athlete a, String name, String discipline,
                                     String severity, String type, String title, String detail) {
        return new CoachAlertResponse(a.getId(), name, discipline, severity, type, title, detail,
                suggestedAction(a, type));
    }

    /**
     * Le geste que l'alerte appelle, attaché à la ligne qui le justifie.
     *
     * <p>L'écran du matin listait quatre inventaires : chaque ligne disait le problème et laissait
     * le coach chercher l'écran où le traiter. Sur un téléphone, ce détour est le parcours entier —
     * c'est pourquoi la file se lisait sans jamais se traiter.</p>
     *
     * <p>La correspondance est volontairement étroite : une douleur mène à la séance de demain
     * (celle qu'on peut encore changer), une charge trop haute mène à la semaine, un silence mène à
     * la conversation. Une alerte sans geste évident n'en reçoit pas — un bouton qui ne sert à rien
     * coûte plus cher que pas de bouton.</p>
     */
    private CoachAlertResponse.SuggestedAction suggestedAction(Athlete a, String type) {
        String athlete = "/app/athletes/" + a.getId();
        return switch (type) {
            case "PAIN" -> new CoachAlertResponse.SuggestedAction(
                    "REVIEW_TOMORROW", "Voir sa séance de demain", athlete + "/programme");
            case "ACWR_HIGH", "MONOTONY" -> new CoachAlertResponse.SuggestedAction(
                    "REVIEW_LOAD", "Revoir sa semaine", athlete + "/programme");
            case "MISSED" -> new CoachAlertResponse.SuggestedAction(
                    "RESCHEDULE_WEEK", "Replanifier", athlete + "/programme");
            case "SILENCE", FATIGUE -> new CoachAlertResponse.SuggestedAction(
                    "MESSAGE", "Lui écrire", athlete + "/messages?reply=1");
            case "ACWR_LOW" -> new CoachAlertResponse.SuggestedAction(
                    "REVIEW_LOAD", "Voir sa charge", athlete + "/load");
            default -> a == null ? null : new CoachAlertResponse.SuggestedAction(
                    "OPEN_ATHLETE", "Ouvrir la fiche", athlete);
        };
    }
}
