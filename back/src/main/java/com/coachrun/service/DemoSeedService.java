package com.coachrun.service;

import com.coachrun.entity.Activity;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.Club;
import com.coachrun.entity.RaceObjective;
import com.coachrun.entity.TrainingPlan;
import com.coachrun.entity.User;
import com.coachrun.entity.Workout;
import com.coachrun.entity.WorkoutStep;
import com.coachrun.entity.enums.ActivitySource;
import com.coachrun.entity.enums.ActivityStatus;
import com.coachrun.entity.enums.AthleteLevel;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.ClubStatus;
import com.coachrun.entity.enums.IntensityZone;
import com.coachrun.entity.enums.Sex;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.AthleteAccount;
import com.coachrun.entity.CoachCertification;
import com.coachrun.entity.CoachOffer;
import com.coachrun.entity.CoachProfile;
import com.coachrun.entity.CoachingRequest;
import com.coachrun.entity.enums.CoachProfileStatus;
import com.coachrun.entity.enums.CoachSpecialty;
import com.coachrun.entity.enums.CoachingRequestStatus;
import com.coachrun.entity.enums.OfferPeriodicity;
import java.util.Set;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.entity.enums.WorkoutStepType;
import com.coachrun.entity.enums.WorkoutType;
import com.coachrun.entity.enums.RaceObjectiveStatus;
import com.coachrun.entity.enums.RacePriority;
import com.coachrun.entity.enums.Discipline;
import com.coachrun.entity.enums.RunDrillCategory;
import com.coachrun.entity.enums.EquipmentType;
import com.coachrun.entity.enums.ExerciseCategory;
import com.coachrun.entity.enums.MuscleGroup;
import com.coachrun.entity.enums.RunDistance;
import com.coachrun.entity.enums.TestType;
import com.coachrun.entity.Athlete1rmProfile;
import com.coachrun.entity.EstimatedOneRm;
import com.coachrun.entity.StrengthLoadTracking;
import com.coachrun.entity.PpExercise;
import com.coachrun.entity.SessionCategory;
import com.coachrun.entity.StrengthSession;
import com.coachrun.entity.WorkoutTemplate;
import com.coachrun.entity.enums.RmFormula;
import com.coachrun.dto.request.LactateTestRequest;
import com.coachrun.dto.request.LactateTestStepRequest;
import com.coachrun.dto.request.PerformanceRequest;
import com.coachrun.dto.request.PhysioProfileRequest;
import com.coachrun.repository.ActivityRepository;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.ClubRepository;
import com.coachrun.repository.RaceObjectiveRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.repository.WorkoutRepository;
import com.coachrun.util.SlugUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Jeu de données de démonstration (réaliste, en français). Réutilisé au démarrage
 * (profil dev) et par la RAZ. Idempotent : ne régénère pas si l'admin existe déjà.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoSeedService {

    public static final String ADMIN_EMAIL = "admin@coachrun.fr";
    public static final String HEAD_COACH_EMAIL = "demo@coachrun.fr";
    public static final String COACH_EMAIL = "coach@coachrun.fr";
    public static final String ATHLETE_EMAIL = "athlete@coachrun.fr";

    /** Coach indépendant, fiche PUBLIÉE : c'est lui qu'on trouve dans l'annuaire. */
    public static final String SOLO_COACH_EMAIL = "sarah@coachrun.fr";

    /** Second coach indépendant publié : sans lui, l'annuaire n'a rien à filtrer. */
    public static final String SOLO_COACH_2_EMAIL = "malik@coachrun.fr";

    /** Coach dont la fiche attend une validation : la file du back-office aurait été vide. */
    public static final String PENDING_COACH_EMAIL = "julie@coachrun.fr";

    /** Athlète du hub SANS coach : il arrive sur l'annuaire, comme un vrai visiteur inscrit. */
    public static final String HUB_ATHLETE_EMAIL = "nina@coachrun.fr";

    /** Athlète du hub dont la demande attend : la file du coach aurait été vide elle aussi. */
    public static final String HUB_ATHLETE_PENDING_EMAIL = "tom@coachrun.fr";
    public static final String DEMO_PASSWORD = "password1234";

    private static final String[] FIRST_M = {
            "Lucas", "Hugo", "Nathan", "Théo", "Antoine", "Maxime", "Julien", "Clément",
            "Romain", "Pierre", "Thomas", "Alexandre", "Mathis", "Gabriel", "Raphaël"};
    private static final String[] FIRST_F = {
            "Emma", "Léa", "Chloé", "Manon", "Camille", "Sarah", "Julie", "Laura",
            "Marie", "Pauline", "Inès", "Clara", "Lucie", "Anaïs", "Justine"};
    private static final String[] LAST = {
            "Martin", "Bernard", "Dubois", "Durand", "Moreau", "Laurent", "Simon", "Michel",
            "Lefebvre", "Garcia", "Roux", "Fontaine", "Rousseau", "Girard", "Bonnet",
            "Dupont", "Lambert", "Fournier", "Mercier", "Blanc"};
    private static final String[] CLUBS = {
            "Running Club Lyon", "Trail Académie Annecy", "Marathon Team Paris"};

    private final ClubRepository clubRepository;
    private final ClockService clock;
    private final UserRepository userRepository;
    private final AthleteRepository athleteRepository;
    private final WorkoutRepository workoutRepository;
    private final ActivityRepository activityRepository;
    private final RaceObjectiveRepository raceRepository;
    private final com.coachrun.repository.AthleteUnavailabilityRepository unavailabilityRepository;
    private final com.coachrun.repository.TrainingGroupRepository groupRepository;
    private final com.coachrun.repository.WorkoutTemplateRepository templateRepository;
    private final com.coachrun.repository.TrainingZoneRepository trainingZoneRepository;
    private final com.coachrun.repository.SessionCategoryRepository sessionCategoryRepository;
    private final com.coachrun.repository.RunDrillRepository runDrillRepository;
    private final com.coachrun.repository.MessageRepository messageRepository;
    private final com.coachrun.repository.PushSubscriptionRepository pushSubscriptionRepository;
    private final com.coachrun.repository.TrainingPlanRepository planRepository;
    private final AthletePhysioService physioService;
    private final LactateTestService lactateTestService;
    private final StrengthScheduleService strengthScheduleService;
    private final com.coachrun.repository.PpExerciseRepository exerciseRepository;
    private final com.coachrun.repository.Athlete1rmProfileRepository profile1rmRepository;
    private final com.coachrun.repository.StrengthSessionRepository strengthSessionRepository;
    private final com.coachrun.repository.EstimatedOneRmRepository estimatedRepository;
    private final com.coachrun.repository.StrengthTestRepository strengthTestRepository;
    private final com.coachrun.repository.StrengthLoadTrackingRepository strengthLoadRepository;
    private final com.coachrun.repository.ClubMemberRepository clubMemberRepository;
    private final com.coachrun.repository.CoachAthleteRelationRepository relationRepository;
    private final com.coachrun.repository.AthleteCoachPermissionRepository permissionRepository;
    private final com.coachrun.repository.CoachProfileRepository coachProfileRepository;
    private final com.coachrun.repository.CoachOfferRepository coachOfferRepository;
    private final com.coachrun.repository.CoachCertificationRepository coachCertificationRepository;
    private final com.coachrun.repository.AthleteAccountRepository athleteAccountRepository;
    private final PersonalSpaceService personalSpace;
    private final com.coachrun.repository.CoachingRequestRepository coachingRequestRepository;
    private final ConversationService conversationService;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    private final Random random = new Random(42);

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    /**
     * Pendant la création d'un espace d'essai : le domaine qui remplace celui de chaque adresse
     * du jeu de démonstration (« demo@coachrun.fr » → « demo@&lt;essai&gt;.essai.invalid »), et
     * le mot de passe, tiré au hasard, de ses comptes. Nuls le reste du temps.
     *
     * <p>Le service est un singleton : ces deux champs, comme {@link #random}, ne sont modifiés
     * que sous le verrou de {@link #seedTrialClub}.</p>
     */
    private String trialDomain;
    /** Pendant {@link #seedTrialClub} : le mot de passe haché des comptes de l'essai. */
    private String trialPassword;

    public boolean isSeeded() {
        return userRepository.existsByEmailIgnoreCase(ADMIN_EMAIL);
    }

    /** Idempotent : ne fait rien si déjà seedé. Retourne true si des données ont été créées. */
    @Transactional
    public boolean seed() {
        if (isSeeded()) {
            return false;
        }
        // Réinitialise la séquence pseudo-aléatoire : le service étant un singleton, chaque appel
        // à seed() doit produire un jeu de données identique (déterminisme inter-tests).
        random.setSeed(42);
        // Administrateur plateforme (sans club)
        userRepository.save(account(ADMIN_EMAIL, "Admin Plateforme", UserRole.PLATFORM_ADMIN, null, null));

        List<Club> demoClubs = new java.util.ArrayList<>();
        for (int c = 0; c < CLUBS.length; c++) {
            Club club = newClub(CLUBS[c]);
            seedClub(club, c == 0);
            demoClubs.add(club);
        }
        seedRelations(demoClubs.get(0), demoClubs.get(1));
        log.info("[seed démo] Jeu de données de démonstration généré.");
        return true;
    }

    /** Purge toutes les données applicatives puis recharge le jeu de démo. */
    @Transactional
    public void reset() {
        purge();
        // seed() court-circuite si isSeeded() ; après purge, plus d'admin → régénère.
        seed();
        // Et le hub avec, pour que `reset()` reste cohérent avec ce que produit un démarrage.
        // NB : plus aucun écran n'appelle cette méthode — la remise à zéro du back-office a été
        // retirée (cf. README), et seul un test l'exerce encore. Pour repartir de zéro en local,
        // on recrée la base (`docker compose down -v`).
        seedHub();
        log.warn("[RAZ démo] Données purgées et jeu de démo rechargé.");
    }

    /**
     * Vide la base de démonstration.
     *
     * <h2>Le défaut que les tables du hub ont révélé</h2>
     *
     * <p>Cette méthode n'avait pas suivi les lots 1, 2, 4 et 7 : `coach_profiles`,
     * `athlete_accounts`, `coaching_requests` et `coach_profile_reports` référencent `users` sans
     * suppression en cascade, si bien que `delete from users` butait sur une contrainte
     * d'intégrité. <b>La remise à zéro de la démonstration échouait</b> dès qu'un coach avait une
     * fiche — en production comme en test.</p>
     *
     * <p>L'ordre ci-dessous n'est donc pas décoratif, il suit le graphe des clés étrangères :
     * les enfants avant les parents, et `athletes.athlete_account_id` détaché avant que les
     * comptes athlètes ne disparaissent, puisque les fiches sont supprimées plus bas.</p>
     */
    @Transactional
    public void purge() {
        // Le hub, des feuilles vers la racine. En SQL plutôt qu'en dépôts : sept injections de
        // plus dans un constructeur qui en compte déjà trente, pour une opération de maintenance
        // dont l'ORDRE est précisément ce qu'il faut pouvoir lire d'un coup d'œil.
        jdbcTemplate.update("delete from coach_profile_reports");
        jdbcTemplate.update("delete from coaching_requests");
        jdbcTemplate.update("delete from coach_photos");
        jdbcTemplate.update("delete from coach_certifications");
        jdbcTemplate.update("delete from coach_offers");
        jdbcTemplate.update("delete from coach_profiles");   // facettes supprimées par cascade FK
        // Les fiches d'athlètes ne partent qu'en fin de purge : on détache d'abord le lien vers
        // le compte, sans quoi la suppression des comptes buterait dessus.
        jdbcTemplate.update("update athletes set athlete_account_id = null");
        jdbcTemplate.update("delete from athlete_accounts");

        pushSubscriptionRepository.deleteAllInBatch();
        messageRepository.deleteAllInBatch();
        activityRepository.deleteAllInBatch();
        workoutRepository.deleteAllInBatch();   // workout_steps supprimés par cascade FK
        planRepository.deleteAllInBatch();      // training_plan_athletes supprimés par cascade FK
        userRepository.deleteAllInBatch();
        athleteRepository.deleteAllInBatch();    // détache d'abord les athlètes des groupes
        groupRepository.deleteAllInBatch();
        templateRepository.deleteAllInBatch();
        clubRepository.deleteAllInBatch();
    }

    // ----------------------------------------------------------------------

    /**
     * Le jeu de démonstration <b>du hub</b> : coachs indépendants publiés, comptes athlètes
     * autoportés, demandes en attente.
     *
     * <h2>Pourquoi il est séparé de {@link #seed()}</h2>
     *
     * <p>{@code seed()} est appelé par cent-cinquante-huit classes de tests. Y verser des fiches
     * coachs publiées changerait ce que voit l'annuaire dans chacune d'elles, et casserait celles
     * qui comptent — c'est exactement de cette façon qu'une classe voisine a déjà fait échouer
     * {@code CoachDirectoryTest}. Le hub se sème donc à part, au démarrage seulement.</p>
     *
     * <p>Idempotent, comme {@code seed()} : rien n'est recréé si le coach indépendant existe.</p>
     *
     * <h2>Ce qu'il permet d'essayer, et qui était sinon inatteignable</h2>
     *
     * <p>Sans lui l'annuaire est vide, aucune fiche n'est consultable, aucune file d'arbitrage n'a
     * de dossier, et il n'existe aucun compte athlète du hub pour se connecter : la moitié du
     * produit livré ce mois-ci ne pouvait pas se regarder tourner.</p>
     *
     * @return vrai si des données ont été créées
     */
    @Transactional
    public boolean seedHub() {
        if (userRepository.existsByEmailIgnoreCase(SOLO_COACH_EMAIL)) {
            return false;
        }

        // --- Deux coachs indépendants publiés : l'annuaire a de quoi montrer et de quoi filtrer.
        CoachProfile sarah = independentCoach(
                SOLO_COACH_EMAIL, "Sarah Lemoine", "Coach route et marathon",
                "Douze ans à accompagner des coureurs de tous niveaux, du premier 10 km au "
                        + "marathon sous les 3 heures. Je travaille surtout à distance, avec un "
                        + "point hebdomadaire et un plan ajusté chaque semaine.",
                "Lyon", 12,
                Set.of(Discipline.ROUTE),
                Set.of(CoachSpecialty.MARATHON, CoachSpecialty.SEMI_MARATHON,
                        CoachSpecialty.CINQ_DIX_KM),
                Set.of(AthleteLevel.BEGINNER, AthleteLevel.INTERMEDIATE, AthleteLevel.ADVANCED));
        offer(sarah, "Suivi mensuel", "Plan hebdomadaire, ajustements, messagerie.",
                9000, OfferPeriodicity.MONTHLY, 0);
        offer(sarah, "Préparation marathon", "16 semaines, du bilan à la ligne d'arrivée.",
                48000, OfferPeriodicity.ONE_OFF, 1);
        // Un domaine réservé (.example) : le jeu de démonstration ne doit pointer chez personne.
        sarah.setWebsiteUrl("https://sarah-lemoine.example");
        certification(sarah, "BEES 1er degré athlétisme", "Ministère des Sports", 2013);
        certification(sarah, "Coach FFA — Running", "Fédération Française d'Athlétisme", 2018);

        CoachProfile malik = independentCoach(
                SOLO_COACH_2_EMAIL, "Malik Fournier", "Trail et ultra, du 30 km au 100 miles",
                "Ancien coureur d'ultra passé de l'autre côté. J'accompagne en présentiel autour "
                        + "de Grenoble et à distance partout ailleurs. Beaucoup de dénivelé, "
                        + "beaucoup de patience.",
                "Grenoble", 7,
                Set.of(Discipline.TRAIL),
                Set.of(CoachSpecialty.TRAIL, CoachSpecialty.ULTRA,
                        CoachSpecialty.PREPARATION_PHYSIQUE),
                Set.of(AthleteLevel.INTERMEDIATE, AthleteLevel.ADVANCED, AthleteLevel.ELITE));
        malik.setInPerson(true);
        offer(malik, "Accompagnement trail", "Plan, sorties longues, stratégie de course.",
                11000, OfferPeriodicity.MONTHLY, 0);
        certification(malik, "DEJEPS Athlétisme", "Ministère des Sports", 2019);

        // --- Une fiche EN ATTENTE : sans elle, la file de validation s'ouvre vide.
        CoachProfile julie = independentCoach(
                PENDING_COACH_EMAIL, "Julie Ferrand", "Reprise du sport et retour de blessure",
                "Je travaille avec des coureurs qui reviennent — d'une blessure, d'une longue "
                        + "pause, ou d'un rapport au sport qui s'était abîmé. Patience et "
                        + "progressivité.",
                "Nantes", 5,
                Set.of(Discipline.ROUTE),
                Set.of(CoachSpecialty.RETOUR_DE_BLESSURE, CoachSpecialty.REPRISE_DU_SPORT,
                        CoachSpecialty.DEBUTANT),
                Set.of(AthleteLevel.BEGINNER, AthleteLevel.INTERMEDIATE));
        offer(julie, "Reprise en douceur", "Six semaines pour retrouver une habitude.",
                6000, OfferPeriodicity.ONE_OFF, 0);
        julie.setStatus(CoachProfileStatus.PENDING);
        julie.setSubmittedAt(Instant.now().minus(2, ChronoUnit.DAYS));
        julie.setPublishedAt(null);

        // --- Deux comptes athlètes du hub. Le premier n'a pas de coach : c'est l'état dans lequel
        //     on arrive sur l'annuaire, et celui qu'aucun compte de démo ne permettait d'essayer.
        AthleteAccount nina = hubAthlete(HUB_ATHLETE_EMAIL, "Nina", "Roy", 29,
                "Finir mon premier marathon au printemps prochain.");

        // --- Le second a une demande EN ATTENTE chez Sarah : la file du coach a un dossier.
        AthleteAccount tom = hubAthlete(HUB_ATHLETE_PENDING_EMAIL, "Tom", "Bertrand", 34,
                "Passer sous les 40 minutes au 10 km, après deux ans d'arrêt.");
        CoachingRequest request = new CoachingRequest();
        request.setAthleteAccount(tom);
        request.setCoach(sarah.getCoach());
        request.setStatus(CoachingRequestStatus.PENDING);
        request.setMessage("Bonjour, j'ai repris la course il y a six mois après deux ans d'arrêt. "
                + "Je vise 40 minutes au 10 km cet automne et je bloque autour de 44. "
                + "J'aimerais un plan qui tienne compte de mes trois séances par semaine.");
        request.setExpiresAt(Instant.now().plus(14, ChronoUnit.DAYS));
        coachingRequestRepository.save(request);

        log.info("[seed démo] Hub prêt — annuaire : {} et {} ; en attente de validation : {} ; "
                        + "athlètes du hub : {} (sans coach) et {} (demande en attente)",
                SOLO_COACH_EMAIL, SOLO_COACH_2_EMAIL, PENDING_COACH_EMAIL,
                HUB_ATHLETE_EMAIL, HUB_ATHLETE_PENDING_EMAIL);
        // `nina` n'a volontairement aucune demande : c'est le compte avec lequel on parcourt
        // l'annuaire et on en dépose une soi-même.
        return nina != null;
    }

    // ----------------------------------------------------------------------

    /** Prénom et nom de la coach de démonstration (compte {@link #HEAD_COACH_EMAIL}). */
    public static final String SHOWCASE_COACH_NAME = "Claire Vasseur";
    public static final String SHOWCASE_ASSISTANT_NAME = "Hugo Perrin";
    public static final String SHOWCASE_PROSPECT_EMAIL = "lea@coachrun.fr";

    /**
     * La couche « présentation » : ce qui fait du club de démo une histoire qu'on peut montrer.
     *
     * <h2>Pourquoi elle est séparée</h2>
     *
     * <p>Même raison que {@link #seedHub()} : {@code seed()} nourrit toute la suite de tests, qui
     * compte des retours, des noms et des fils. Cette couche ne tourne qu'au démarrage en profil
     * {@code dev} — c'est-à-dire là où l'on fait des démonstrations, des captures et des vidéos.</p>
     *
     * <h2>Ce qu'elle corrige dans ce que voit un visiteur</h2>
     *
     * <ul>
     *   <li>« Bonjour Coach Démo » : la coach et son assistant ont un vrai nom ;</li>
     *   <li>plus d'une centaine de « retours à traiter » : seuls ceux des deux derniers jours
     *       restent ouverts, comme chez une coach qui suit ses athlètes ;</li>
     *   <li>une messagerie vide : les messages du jeu de base n'étaient rattachés à aucun fil, donc
     *       invisibles ; de vraies conversations sont créées ;</li>
     *   <li>un calendrier vide après la semaine en cours : deux semaines sont planifiées ;</li>
     *   <li>une coach absente de l'annuaire et sans demande : elle a sa fiche publique et une
     *       demande l'attend ;</li>
     *   <li>un annuaire de deux noms : quatre coachs de plus.</li>
     * </ul>
     *
     * <p>Idempotente : ne fait rien si la fiche publique de la coach existe déjà.</p>
     *
     * @return vrai si des données ont été créées
     */
    @Transactional
    public boolean seedShowcase() {
        User head = userRepository.findByEmailIgnoreCase(HEAD_COACH_EMAIL).orElse(null);
        if (head == null || head.getClub() == null
                || coachProfileRepository.findByCoachId(head.getId()).isPresent()) {
            return false;
        }
        showcaseClub(head, head.getClub());
        showcaseDirectory(head);
        log.info("[seed démo] Présentation prête — coach : {} ({}), demande en attente de {}",
                SHOWCASE_COACH_NAME, HEAD_COACH_EMAIL, SHOWCASE_PROSPECT_EMAIL);
        return true;
    }

    /**
     * Ce qui, dans la présentation, ne concerne que le club : vrais noms, retours déjà lus,
     * semaines planifiées, conversations. C'est aussi ce que reçoit un espace d'essai
     * ({@link #seedTrialClub}) : l'annuaire, lui, n'a pas à voir passer les essais.
     */
    private void showcaseClub(User head, Club club) {
        LocalDate today = clock.today();

        // --- De vrais noms.
        head.setFullName(SHOWCASE_COACH_NAME);
        userRepository.save(head);
        userRepository.findByEmailIgnoreCase(mail(COACH_EMAIL)).ifPresent(u -> {
            u.setFullName(SHOWCASE_ASSISTANT_NAME);
            userRepository.save(u);
        });
        // Le modèle « hérité » sert à tester une migration ; en démonstration, il s'appelle
        // comme une séance.
        jdbcTemplate.update("update workout_templates set name = ? where club_id = ? and name = ?",
                "Endurance active 1 h", club.getId(), "Séance héritée (réf + %)");

        List<Athlete> athletes = athleteRepository.findByClubIdOrderByLastNameAsc(club.getId());

        // --- Les retours : la coach a tout vu, sauf ceux d'hier et d'aujourd'hui de cinq
        //     athlètes — une matinée normale, pas une pile de cent.
        java.sql.Timestamp seen = java.sql.Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS));
        workoutRepository.flush();
        for (int i = 0; i < athletes.size(); i++) {
            LocalDate before = i < 5 ? today.minusDays(1) : today.plusDays(1);
            jdbcTemplate.update("update workouts set coach_reviewed_at = ? where athlete_id = ? "
                            + "and status = 'COMPLETED' and scheduled_date < ? "
                            + "and coach_reviewed_at is null",
                    seen, athletes.get(i).getId(), java.sql.Date.valueOf(before));
        }
        Athlete star = athletes.stream()
                .filter(a -> mail(ATHLETE_EMAIL).equalsIgnoreCase(a.getEmail()))
                .findFirst().orElse(null);

        // --- Deux semaines planifiées pour chacun : le calendrier ne s'arrête plus à vendredi.
        LocalDate nextMonday = today.with(java.time.DayOfWeek.MONDAY).plusWeeks(1);
        WorkoutType[] week = {
                WorkoutType.ENDURANCE, WorkoutType.INTERVALS, WorkoutType.RECOVERY,
                WorkoutType.TEMPO, WorkoutType.REST, WorkoutType.LONG_RUN, WorkoutType.REST};
        for (Athlete a : athletes) {
            if (a.getInviteToken() != null) {
                continue;   // pas encore arrivé : rien à lui planifier
            }
            for (int d = 0; d < 14; d++) {
                WorkoutType type = week[d % 7];
                if (type == WorkoutType.REST) {
                    continue;
                }
                Workout w = new Workout();
                w.setClub(club);
                w.setAthlete(a);
                w.setScheduledDate(nextMonday.plusDays(d));
                w.setType(type);
                w.setTitle(titleFor(type));
                w.setTargetDistanceM(distanceFor(type));
                w.setTargetDurationS(distanceFor(type) / 3);
                w.setStatus(WorkoutStatus.PLANNED);
                w.replaceSteps(stepsFor(type));
                workoutRepository.save(w);
            }
        }

        // --- Des conversations : avec l'athlète connectable et trois autres.
        if (star != null) {
            User starUser = userRepository.findByEmailIgnoreCase(mail(ATHLETE_EMAIL)).orElse(null);
            conversation(star, head, starUser, new String[][]{
                    {"C", "Salut ! J'ai regardé ta sortie longue de dimanche : allure très régulière, "
                            + "c'est exactement ce qu'on cherchait.", "50"},
                    {"A", "Merci ! Les 5 derniers km étaient durs mais j'ai tenu l'allure.", "49"},
                    {"C", "C'est normal à ce stade de la préparation. Cette semaine on allège un peu "
                            + "avant le bloc spécifique marathon.", "48"},
                    {"A", "Top. Je peux décaler la séance de seuil à jeudi ? J'ai un déplacement "
                            + "mardi.", "3"},
                    {"C", "Aucun souci, je l'ai déplacée dans ton calendrier. Bon déplacement !", "2"},
                    {"A", "Parfait, merci Claire 🙏", "1"}});
        }
        String[][][] threads = {
                {{"A", "Petite douleur au tendon d'Achille après le fractionné d'hier, rien de "
                        + "grave je pense.", "20"},
                 {"C", "Merci de me le dire tout de suite. On remplace la séance de demain par du "
                        + "vélo ou un footing très souple, et tu me redis jeudi.", "18"}},
                {{"C", "Bravo pour ton record sur 10 km ce week-end ! 🎉", "30"},
                 {"A", "Merci ! Je ne pensais pas passer sous les 45 minutes aussi vite.", "29"}},
                {{"A", "Je pars en vacances du 20 au 27, je pourrai courir mais sans montre.", "6"}}};
        int t = 0;
        for (Athlete a : athletes) {
            if (t >= threads.length) {
                break;
            }
            if (a == star || a.getInviteToken() != null || a.getEmail() != null) {
                continue;
            }
            // Un compte pour écrire : un athlète sans compte ne peut pas envoyer de message.
            String email = mail(slugify(a.getFirstName() + "." + a.getLastName()) + "@coachrun.fr");
            a.setEmail(email);
            athleteRepository.save(a);
            User user = userRepository.save(account(email,
                    a.getFirstName() + " " + a.getLastName(), UserRole.ATHLETE, club, a));
            conversation(a, head, user, threads[t++]);
        }
        // Le groupe et le club ont chacun un message, pour que leurs fils ne s'ouvrent pas vides.
        groupRepository.findByClubIdOrderByNameAsc(club.getId()).stream()
                .findFirst()
                .ifPresent(g -> post(conversationService.group(g.getId()), club, null, head,
                        "Sortie longue collective dimanche 9 h au parc de la Tête d'Or. "
                                + "Allure footing, on regroupe tous les 5 km !", 26));
        post(conversationService.club(club.getId()), club, null, head,
                "Bienvenue aux trois nouveaux du mois ! Pensez à remplir votre profil et vos "
                        + "disponibilités.", 72);
    }

    /** La coach dans l'annuaire, avec une demande qui l'attend, et quatre confrères. */
    private void showcaseDirectory(User head) {
        // --- La coach dans l'annuaire, avec une demande qui l'attend.
        CoachProfile profile = new CoachProfile();
        profile.setCoach(head);
        profile.setSlug(slugify(SHOWCASE_COACH_NAME));
        profile.setHeadline("Coach route, du premier 10 km au marathon");
        profile.setBio("Entraîneuse au Running Club Lyon depuis neuf ans. J'accompagne une "
                + "quinzaine de coureurs, sur place et à distance : un plan construit autour de "
                + "votre semaine, ajusté chaque lundi selon vos retours.");
        profile.setCity("Lyon");
        profile.setCountry("FR");
        profile.setExperienceYears(9);
        profile.getDisciplines().add(Discipline.ROUTE);
        profile.getSpecialties().addAll(Set.of(CoachSpecialty.MARATHON,
                CoachSpecialty.SEMI_MARATHON, CoachSpecialty.CINQ_DIX_KM, CoachSpecialty.DEBUTANT));
        profile.getLanguages().add("fr");
        profile.setInPerson(true);
        profile.setMedianResponseHours(4);
        profile.setStatus(CoachProfileStatus.PUBLISHED);
        profile.setSubmittedAt(Instant.now().minus(30, ChronoUnit.DAYS));
        profile.setPublishedAt(Instant.now().minus(29, ChronoUnit.DAYS));
        // La séance dessinée en couverture de sa page, et pourquoi elle l'aime.
        templateRepository.findByClubIdAndNameContainingIgnoreCase(head.getClub().getId(),
                "6 × 1000 m au seuil", org.springframework.data.domain.PageRequest.of(0, 1))
                .forEach(t -> profileSignature(profile, t, "Je commence souvent par elle. Si les six "
                        + "kilomètres sont réguliers, on sait tout de suite où vous en êtes, et on "
                        + "construit la suite là-dessus."));
        coachProfileRepository.save(profile);
        offer(profile, "Suivi mensuel", "Plan sur mesure, ajusté chaque semaine, messagerie.",
                7500, OfferPeriodicity.MONTHLY, 0);
        offer(profile, "Objectif semi ou marathon", "12 à 16 semaines jusqu'au jour J.",
                39000, OfferPeriodicity.ONE_OFF, 1);
        certification(profile, "DEJEPS Athlétisme", "Ministère des Sports", 2016);

        AthleteAccount lea = hubAthlete(SHOWCASE_PROSPECT_EMAIL, "Léa", "Garnier", 31,
                "Courir mon premier semi-marathon en moins de 2 heures.");
        CoachingRequest request = new CoachingRequest();
        request.setAthleteAccount(lea);
        request.setCoach(head);
        request.setStatus(CoachingRequestStatus.PENDING);
        request.setMessage("Bonjour Claire, je cours trois fois par semaine depuis un an et je "
                + "voudrais préparer le semi de Lyon en octobre. J'habite Villeurbanne, des "
                + "séances sur place de temps en temps seraient idéales.");
        request.setExpiresAt(Instant.now().plus(13, ChronoUnit.DAYS));
        coachingRequestRepository.save(request);

        // --- Quatre coachs de plus : l'annuaire a de quoi chercher et trier.
        CoachProfile antoine = independentCoach("antoine@coachrun.fr", "Antoine Leclerc",
                "Débuter et progresser sur 5 et 10 km",
                "Ancien coureur de demi-fond, je fais aimer la course à ceux qui commencent. "
                        + "Trois séances par semaine, jamais plus que ce que votre vie permet.",
                "Bordeaux", 4, Set.of(Discipline.ROUTE),
                Set.of(CoachSpecialty.DEBUTANT, CoachSpecialty.CINQ_DIX_KM,
                        CoachSpecialty.REPRISE_DU_SPORT),
                Set.of(AthleteLevel.BEGINNER, AthleteLevel.INTERMEDIATE));
        antoine.setMedianResponseHours(6);
        givenSession(antoine, "Course et marche", WorkoutType.INTERVALS,
                "{\"id\":\"m\",\"type\":\"tempo\",\"reps\":8,\"durationS\":120,\"rpe\":5,"
                        + "\"recovery\":{\"type\":\"walk\",\"durationS\":60}}");
        offer(antoine, "Premiers pas", "Plan de 8 semaines pour courir 30 minutes sans s'arrêter.",
                4500, OfferPeriodicity.ONE_OFF, 0);
        offer(antoine, "Suivi mensuel", "Plan hebdomadaire et un appel par mois.",
                6000, OfferPeriodicity.MONTHLY, 1);

        CoachProfile camille = independentCoach("camille@coachrun.fr", "Camille Roussel",
                "Trail et montagne autour d'Annecy",
                "Guide et coach trail. Je prépare aux formats de 20 à 80 km, avec un vrai travail "
                        + "de descente et de renforcement.",
                "Annecy", 8, Set.of(Discipline.TRAIL),
                Set.of(CoachSpecialty.TRAIL, CoachSpecialty.ULTRA,
                        CoachSpecialty.PREPARATION_PHYSIQUE),
                Set.of(AthleteLevel.INTERMEDIATE, AthleteLevel.ADVANCED));
        camille.setInPerson(true);
        camille.setMedianResponseHours(12);
        givenSession(camille, "Côtes longues", WorkoutType.INTERVALS,
                "{\"id\":\"m\",\"type\":\"threshold\",\"reps\":5,\"durationS\":360,\"rpe\":8,"
                        + "\"recovery\":{\"type\":\"jog\",\"durationS\":240}}");
        offer(camille, "Prépa trail", "Plan, renforcement et stratégie de course.",
                9500, OfferPeriodicity.MONTHLY, 0);
        certification(camille, "DE Accompagnateur en montagne", "Ministère des Sports", 2017);

        CoachProfile yanis = independentCoach("yanis@coachrun.fr", "Yanis Benali",
                "Piste, cross et performance",
                "Entraîneur de demi-fond en club, je suis aussi des athlètes confirmés à distance "
                        + "qui veulent descendre leurs chronos du 1 500 m au semi.",
                "Paris", 11, Set.of(Discipline.ROUTE),
                Set.of(CoachSpecialty.PISTE, CoachSpecialty.CROSS, CoachSpecialty.CINQ_DIX_KM),
                Set.of(AthleteLevel.ADVANCED, AthleteLevel.ELITE));
        yanis.setMedianResponseHours(3);
        givenSession(yanis, "Séries de 300 m", WorkoutType.INTERVALS,
                "{\"id\":\"m\",\"type\":\"intervals\",\"sets\":3,\"reps\":5,\"distanceM\":300,\"rpe\":10,"
                        + "\"recovery\":{\"type\":\"jog\",\"durationS\":45},"
                        + "\"setRecovery\":{\"type\":\"jog\",\"durationS\":240}}");
        offer(yanis, "Suivi performance", "Plan individualisé, analyse des séances chaque semaine.",
                12000, OfferPeriodicity.MONTHLY, 0);
        certification(yanis, "DESJEPS Athlétisme", "Ministère des Sports", 2012);

        CoachProfile elodie = independentCoach("elodie@coachrun.fr", "Élodie Marchand",
                "Course et triathlon, reprise après grossesse",
                "Triathlète et coach, j'accompagne surtout des femmes qui reprennent la course "
                        + "après une grossesse ou une longue pause.",
                "Marseille", 6, Set.of(Discipline.ROUTE),
                Set.of(CoachSpecialty.TRIATHLON, CoachSpecialty.REPRISE_DU_SPORT,
                        CoachSpecialty.SEMI_MARATHON),
                Set.of(AthleteLevel.BEGINNER, AthleteLevel.INTERMEDIATE, AthleteLevel.ADVANCED));
        elodie.setMedianResponseHours(24);
        givenSession(elodie, "Tempo en trois blocs", WorkoutType.TEMPO,
                "{\"id\":\"m\",\"type\":\"tempo\",\"reps\":3,\"durationS\":480,\"rpe\":6,"
                        + "\"recovery\":{\"type\":\"jog\",\"durationS\":120}}");
        offer(elodie, "Reprise accompagnée", "Trois mois pour revenir à son niveau.",
                8000, OfferPeriodicity.MONTHLY, 0);
    }

    private static void profileSignature(CoachProfile profile, WorkoutTemplate template, String note) {
        profile.setSignatureTemplateId(template.getId());
        profile.setSignatureNote(note);
    }

    /** Une séance déjà donnée par ce coach : sa page et l'annuaire en dessinent la silhouette. */
    private void givenSession(CoachProfile profile, String name, WorkoutType type, String main) {
        WorkoutTemplate t = new WorkoutTemplate();
        t.setClub(profile.getCoach().getClub());
        t.setName(name);
        t.setTitle(name);
        t.setType(type);
        t.setUseCount(9);
        t.setStructureJson("""
                {"warmup":[{"id":"w","type":"warmup","durationS":1200,"rpe":3}],
                 "main":[%s],
                 "cooldown":[{"id":"c","type":"cooldown","durationS":600,"rpe":2}]}""".formatted(main));
        templateRepository.save(t);
    }

    /** Une adresse du jeu de démonstration, transposée dans le domaine de l'essai en cours. */
    private String mail(String email) {
        return trialDomain == null ? email : email.replaceAll("@.*$", "@" + trialDomain);
    }

    /** Les deux comptes d'un espace d'essai : la coach, et l'athlète dont on peut prendre la place. */
    public record TrialAccounts(Club club, User coach, User athlete) {}

    /**
     * Un espace d'essai jetable : un club complet, rempli comme celui de Claire Vasseur (athlètes,
     * séances, bibliothèque, charge, conversations), avec ses propres comptes.
     *
     * <p>Rien n'en sort : les adresses sont en {@code .invalid} (domaine réservé, jamais
     * délivrable), les mots de passe sont tirés au hasard et jamais montrés — on y entre par la
     * session que rend {@code TrialService} — et la fiche publique de l'annuaire n'est pas créée.</p>
     *
     * <p>Sérialisé : le générateur pseudo-aléatoire et le domaine de l'essai sont des champs du
     * singleton. Une création prend une à deux secondes ; le débit est de toute façon borné en
     * amont (limite par adresse IP et plafond d'essais actifs).</p>
     *
     * @param tag        identifiant de l'essai, repris dans les adresses et le slug du club
     * @param expiresAt  date de suppression du club
     */
    @Transactional
    public synchronized TrialAccounts seedTrialClub(String tag, Instant expiresAt) {
        trialDomain = tag + ".essai.invalid";
        // Un mot de passe que personne ne connaît (on n'entre dans un essai que par sa session), haché
        // une seule fois : chaque hachage coûte, et l'essai crée une dizaine de comptes.
        trialPassword = passwordEncoder.encode(UUID.randomUUID().toString());
        try {
            random.setSeed(42);
            Club club = new Club();
            club.setName("Running Club Lyon");
            club.setSlug("essai-" + tag);
            club.setStatus(ClubStatus.ACTIVE);
            club.setTrialExpiresAt(expiresAt);
            club = clubRepository.save(club);
            seedClub(club, true);
            workoutRepository.flush();
            User head = userRepository.findByEmailIgnoreCase(mail(HEAD_COACH_EMAIL)).orElseThrow();
            showcaseClub(head, club);
            User athlete = userRepository.findByEmailIgnoreCase(mail(ATHLETE_EMAIL)).orElseThrow();
            return new TrialAccounts(club, head, athlete);
        } finally {
            trialDomain = null;
            trialPassword = null;
        }
    }

    /**
     * Un fil coach ↔ athlète. Chaque ligne : auteur ("C" coach, "A" athlète), texte, il y a combien
     * d'heures. Rien n'est marqué lu : la boîte de réception de la coach montre ce qui l'attend.
     */
    private void conversation(Athlete athlete, User coach, User athleteUser, String[][] lines) {
        com.coachrun.entity.Conversation c =
                conversationService.athleteCoach(athlete.getId(), coach.getId());
        for (String[] line : lines) {
            post(c, athlete.getClub(), athlete, "C".equals(line[0]) ? coach : athleteUser,
                    line[1], Integer.parseInt(line[2]));
        }
    }

    /** Un message daté de {@code hoursAgo} heures. */
    private com.coachrun.entity.Message post(com.coachrun.entity.Conversation c, Club club,
                                             Athlete athlete, User sender, String body,
                                             int hoursAgo) {
        com.coachrun.entity.Message m = new com.coachrun.entity.Message();
        m.setClub(club);
        m.setAthlete(athlete);
        m.setConversation(c);
        m.setSenderUserId(sender.getId());
        m.setSenderRole(sender.getRole());
        m.setSenderName(sender.getFullName());
        m.setBody(body);
        // Écrit tout de suite : la date est réécrite en SQL juste après, et un INSERT resté en
        // attente jusqu'à la fin de la transaction l'écraserait.
        m = messageRepository.saveAndFlush(m);
        Instant at = Instant.now().minus(hoursAgo, ChronoUnit.HOURS);
        jdbcTemplate.update("update messages set created_at = ? where id = ?",
                java.sql.Timestamp.from(at), m.getId());
        if (c.getLastMessageAt() == null || c.getLastMessageAt().isBefore(at)) {
            c.setLastMessageAt(at);
        }
        return m;
    }

    /** Un coach qui exerce seul : son espace porte son nom, pas celui d'un club. */
    private CoachProfile independentCoach(String email, String fullName, String headline,
                                          String bio, String city, int experienceYears,
                                          Set<Discipline> disciplines,
                                          Set<CoachSpecialty> specialties,
                                          Set<AthleteLevel> levels) {
        Club club = new Club();
        club.setName(fullName);
        club.setSlug(slugify(fullName));
        club.setStatus(ClubStatus.ACTIVE);
        // Le drapeau qui fait cesser à l'interface de parler de « club » à quelqu'un qui n'en a pas.
        club.setSoloPractice(true);
        club = clubRepository.save(club);

        User coach = account(email, fullName, UserRole.HEAD_COACH, club, null);
        coach.setEmailVerified(true);
        coach = userRepository.save(coach);

        CoachProfile profile = new CoachProfile();
        profile.setCoach(coach);
        profile.setSlug(slugify(fullName));
        profile.setHeadline(headline);
        profile.setBio(bio);
        profile.setCity(city);
        profile.setCountry("FR");
        profile.setExperienceYears(experienceYears);
        profile.getDisciplines().addAll(disciplines);
        profile.getSpecialties().addAll(specialties);
        profile.getLevels().addAll(levels);
        profile.getLanguages().add("fr");
        profile.setStatus(CoachProfileStatus.PUBLISHED);
        profile.setSubmittedAt(Instant.now().minus(10, ChronoUnit.DAYS));
        profile.setPublishedAt(Instant.now().minus(9, ChronoUnit.DAYS));
        return coachProfileRepository.save(profile);
    }

    private void offer(CoachProfile profile, String name, String description,
                       int amountCents, OfferPeriodicity periodicity, int position) {
        CoachOffer o = new CoachOffer();
        o.setProfile(profile);
        o.setName(name);
        o.setDescription(description);
        o.setAmountCents(amountCents);
        o.setPeriodicity(periodicity);
        o.setPosition(position);
        coachOfferRepository.save(o);
    }

    private void certification(CoachProfile profile, String label, String organisation, int year) {
        CoachCertification c = new CoachCertification();
        c.setProfile(profile);
        c.setLabel(label);
        c.setOrganisation(organisation);
        c.setObtainedYear(year);
        coachCertificationRepository.save(c);
    }

    /** Un compte athlète autoporté : il existe sans fiche, et c'est tout l'objet du hub. */
    private AthleteAccount hubAthlete(String email, String firstName, String lastName,
                                      int age, String goal) {
        User user = account(email, firstName + " " + lastName, UserRole.ATHLETE, null, null);
        user.setEmailVerified(true);
        user = userRepository.save(user);

        AthleteAccount a = new AthleteAccount();
        a.setUser(user);
        a.setFirstName(firstName);
        a.setLastName(lastName);
        a.setBirthDate(clock.today().minusYears(age));
        a.setGoal(goal);
        a.setTermsAcceptedAt(Instant.now().minus(3, ChronoUnit.DAYS));
        a.setHealthDataConsentAt(Instant.now().minus(3, ChronoUnit.DAYS));
        a = athleteAccountRepository.save(a);
        // Comme à toute inscription : sans coach, l'athlète a son espace personnel.
        personalSpace.attach(user, a);
        userRepository.save(user);
        return a;
    }

    /** Minuscules, accents retirés, espaces en tirets — assez pour un jeu de démonstration. */
    private static String slugify(String value) {
        String normalized = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return normalized.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
    }

    private void seedClub(Club club, boolean isPrimary) {
        // Coachs
        if (isPrimary) {
            userRepository.save(account(mail(HEAD_COACH_EMAIL), "Coach Démo", UserRole.HEAD_COACH, club, null));
            userRepository.save(account(mail(COACH_EMAIL), "Assistant Coach", UserRole.COACH, club, null));
        } else {
            String slug = club.getSlug();
            userRepository.save(account("head-" + slug + "@coachrun.fr", randomName(true), UserRole.HEAD_COACH, club, null));
            userRepository.save(account("coach-" + slug + "@coachrun.fr", randomName(true), UserRole.COACH, club, null));
        }

        int count = 10 + random.nextInt(6); // 10-15 athlètes
        List<Athlete> athletes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            athletes.add(athleteRepository.save(newAthlete(club, i)));
        }

        // États d'invitation variés
        Athlete invited = athletes.get(0);
        invited.setInviteToken("DEMO-" + UUID.randomUUID());
        invited.setInviteExpiresAt(Instant.now().plus(14, ChronoUnit.DAYS));

        // Groupe d'entraînement + affectation de quelques athlètes
        com.coachrun.entity.TrainingGroup group = new com.coachrun.entity.TrainingGroup();
        group.setClub(club);
        group.setName(isPrimary ? "Marathon" : "Groupe principal");
        group = groupRepository.save(group);
        for (int i = 0; i < Math.min(4, athletes.size()); i++) {
            athletes.get(i).setGroup(group);
        }

        // Éducatifs de course (gammes) — réutilisés dans les structures de séance.
        UUID warmupDrillId = seedRunDrills(club);

        // Une séance héritée (prescription legacy « réf + % ») pour valider la migration douce
        // vers les zones nommées à la lecture. Le reste de la bibliothèque est prescrit par zones
        // (seedé après le physio, quand les zones du club existent).
        WorkoutTemplate legacy = seedTemplate(club, "Séance héritée (réf + %)",
                WorkoutType.ENDURANCE, "Ancien format, migré à la lecture", 12000);
        seedCourseStructure(legacy, warmupDrillId);

        // Compte athlète connectable (uniquement sur le club principal)
        if (isPrimary) {
            Athlete demoAthlete = athletes.get(1);
            demoAthlete.setEmail(mail(ATHLETE_EMAIL));
            User athleteUser = account(mail(ATHLETE_EMAIL),
                    demoAthlete.getFirstName() + " " + demoAthlete.getLastName(),
                    UserRole.ATHLETE, club, demoAthlete);
            athleteUser = userRepository.save(athleteUser);
            User headCoach = userRepository.findByEmailIgnoreCase(mail(HEAD_COACH_EMAIL)).orElse(null);
            // États de forme variés pour une démo réaliste du cockpit (vert / orange / rouge).
            seedTraining(club, demoAthlete, 4, 0);                  // sain
            seedTraining(club, athletes.get(2), 9, 1);             // fatigue élevée + charge → rouge
            seedTraining(club, athletes.get(3), 6, 5);             // douleur signalée → alerte
            seedTraining(club, athletes.get(4), 5, 0);             // à surveiller (orange)
            seedTraining(club, athletes.get(5), 2, 0);             // vert
            if (athletes.size() > 6) {
                seedPlannedWeek(club, athletes.get(6));            // silencieux → alerte de suivi
            }
            // Les autres athlètes ont aussi une semaine chargée : le calendrier et la fiche ne
            // s'ouvrent jamais sur du vide, quel que soit l'athlète sélectionné par défaut.
            for (int i = 7; i < athletes.size(); i++) {
                seedTraining(club, athletes.get(i), 3 + (i % 4), (i % 5 == 0) ? 2 : 0);
            }
            seedTraining(club, athletes.get(0), 4, 0);
            seedRace(club, demoAthlete, "Marathon de Paris", 42195, 42);
            seedRace(club, athletes.get(2), "Semi de Lyon", 21097, 70);
            seedUnavailability(club, athletes.get(3), com.coachrun.entity.enums.UnavailabilityReason.INJURY,
                    -3, 10, "Entorse cheville — reprise progressive");
            if (headCoach != null) {
                seedMessage(club, demoAthlete, headCoach, "Bravo pour ta semaine, on garde le rythme ! 💪");
                seedMessage(club, demoAthlete, athleteUser, "Merci coach, je me sens en forme.");
            }
            // Données DARI Lab : physiologie (VDOT, seuils), test lactate, préparation physique.
            if (trialDomain != null) {
                // Essai : ce qui précède (des centaines de séances) est écrit puis lâché par la
                // session. Sinon chacune des quelque cent requêtes de seedPhysio repasse toutes ces
                // entités en revue avant de partir : sept secondes d'attente pour le visiteur.
                entityManager.flush();
                entityManager.clear();
                List<UUID> ids = athletes.stream().map(Athlete::getId).toList();
                UUID demoId = demoAthlete.getId();
                athletes = new ArrayList<>(ids.stream().map(id -> athleteRepository.findById(id).orElseThrow()).toList());
                demoAthlete = athletes.stream().filter(a -> a.getId().equals(demoId)).findFirst().orElseThrow();
                club = clubRepository.findById(club.getId()).orElseThrow();
            }
            seedPhysio(club, athletes, demoAthlete);
            // Modèle de fractionné prescrit par zones (après le seed physio → zones du club en place).
            seedZoneBasedTemplate(club, warmupDrillId);
            seedPreparationPhysique(club, demoAthlete);
            seedClubMembership(club, athletes, demoAthlete);
        }

        // Dates d'inscription échelonnées (createdAt non modifiable via JPA → SQL)
        for (Athlete a : athletes) {
            backdate(a.getId(), random.nextInt(330) + 5);
        }
    }

    /** Profil physiologique DARI Lab : discipline, seuils, performances (→ VDOT) et test lactate. */
    private void seedPhysio(Club club, List<Athlete> athletes, Athlete demoAthlete) {
        // Tous les athlètes ont un profil complet (seuils + chronos → VDOT) : chaque fiche athlète a
        // donc ses zones pré-remplies, y compris les allures de compétition (5k/3k/1500/800/400).
        for (int i = 0; i < athletes.size(); i++) {
            Athlete a = athletes.get(i);
            Discipline discipline = (i % 3 == 0) ? Discipline.TRAIL : Discipline.ROUTE;
            int lvl = i % 8;                                            // niveaux variés, bornés
            // Tout le profil découle d'un même niveau, exprimé par le chrono 5 km : les seuils, la
            // VC et la VMA sont déduits des équivalences de Riegel sur ce chrono. Sans cela les
            // deux échelles se contredisent (seuil plus rapide que l'allure 5 km, zone 1500 m plus
            // rapide que la zone 800 m) et la démo n'est pas lisible.
            int fiveK = 1080 + lvl * 40;                                // 18:00 et plus
            double paceSemi = riegel(fiveK, 5000, 21097) / 21.097;      // ≈ allure LT2
            double pace10k = riegel(fiveK, 5000, 10000) / 10.0;         // ≈ vitesse critique
            double pace1500 = riegel(fiveK, 5000, 1500) / 1.5;          // ≈ allure VMA
            double lt2Ms = 1000.0 / paceSemi;
            double lt1Ms = lt2Ms * 0.90;                                // LT1 ≈ 90 % de LT2
            double vcMs = 1000.0 / pace10k;
            int fcMax = 188 - lvl;
            a.setVma(BigDecimal.valueOf(Math.round(3600.0 / pace1500 * 10) / 10.0));
            athleteRepository.save(a);
            physioService.updateProfile(club.getId(), a.getId(), new PhysioProfileRequest(
                    discipline,
                    round2(lt1Ms), round2(lt2Ms), round2(vcMs),
                    fcMax, (int) Math.round(fcMax * 0.82), (int) Math.round(fcMax * 0.90),
                    null, null, null, null));
            // Historique de records réaliste (800 m → marathon), étalé sur l'année, dérivé du niveau
            // par équivalence de Riegel. Saisir/retirer un record recalcule le VDOT et les allures.
            // Un seul recalcul VDOT + zones pour tout l'historique (et non un par record).
            List<PerformanceRequest> records = new java.util.ArrayList<>();
            records.add(record(RunDistance.D800, riegel(fiveK, 5000, 800), 200 + i));
            records.add(record(RunDistance.D1500, riegel(fiveK, 5000, 1500), 160 + i));
            records.add(record(RunDistance.D3000, riegel(fiveK, 5000, 3000), 120 + i));
            records.add(record(RunDistance.D5KM, fiveK + 25, 90 + i));          // ancien 5 km, moins bon
            records.add(record(RunDistance.D10KM, riegel(fiveK, 5000, 10000), 60 + i));
            records.add(record(RunDistance.D5KM, fiveK, 30 + i));               // record 5 km récent
            if (i % 3 == 0) {
                records.add(record(RunDistance.SEMI, riegel(fiveK, 5000, 21097), 45 + i));
            }
            if (i % 5 == 0) {
                records.add(record(RunDistance.MARATHON, riegel(fiveK, 5000, 42195), 150 + i));
            }
            physioService.addPerformances(club.getId(), a.getId(), records);
        }
        // Test lactate complet pour l'athlète démo.
        lactateTestService.create(club.getId(), demoAthlete.getId(), new LactateTestRequest(
                TestType.LACTATE, clock.today().minusDays(30), "Test de terrain sur piste",
                BigDecimal.valueOf(0.8), 60, 188, true, List.of(
                lactateStep(3.0, 130, 1.0), lactateStep(3.3, 140, 1.2), lactateStep(3.6, 150, 1.8),
                lactateStep(3.9, 160, 3.0), lactateStep(4.2, 170, 5.5), lactateStep(4.5, 178, 8.0))));
    }

    private PerformanceRequest record(RunDistance distance, int seconds, int daysAgo) {
        return new PerformanceRequest(distance, seconds, clock.today().minusDays(daysAgo));
    }

    private BigDecimal round2(double value) {
        return BigDecimal.valueOf(Math.round(value * 100) / 100.0);
    }

    /** Équivalence de Riegel : temps prédit sur {@code toM} à partir d'un temps sur {@code fromM}. */
    private int riegel(int seconds, int fromM, int toM) {
        return (int) Math.round(seconds * Math.pow((double) toM / fromM, 1.06));
    }

    private LactateTestStepRequest lactateStep(double speedMs, int hr, double lactate) {
        return new LactateTestStepRequest(BigDecimal.valueOf(speedMs), hr, BigDecimal.valueOf(lactate), null, 180);
    }

    /** Bibliothèque d'exercices de force + séance structurée + 1RM + historique e1RM. */
    private void seedPreparationPhysique(Club club, Athlete demoAthlete) {
        PpExercise squat = newExercise(club, "Squat barre", ExerciseCategory.FORCE_MAX,
                MuscleGroup.QUADRICEPS, EquipmentType.BARRE);
        newExercise(club, "Soulevé de terre", ExerciseCategory.FORCE_MAX, MuscleGroup.ISCHIOS, EquipmentType.BARRE);
        PpExercise gainage = newExercise(club, "Gainage planche", ExerciseCategory.GAINAGE, MuscleGroup.TRONC, EquipmentType.POIDS_DU_CORPS);
        PpExercise fentes = newExercise(club, "Fentes haltères", ExerciseCategory.PUISSANCE, MuscleGroup.FESSIERS, EquipmentType.HALTERES);

        Athlete1rmProfile rm = new Athlete1rmProfile();
        rm.setAthlete(demoAthlete);
        rm.setExerciseId(squat.getId());
        rm.setRmKg(BigDecimal.valueOf(120));
        rm.setSource("tested");
        profile1rmRepository.save(rm);

        // Séance de force structurée multi-blocs : activation (circuit) → principal (squat) → accessoire (iso).
        StrengthSession session = new StrengthSession();
        session.setClub(club);
        session.setName("Force max bas du corps");
        session.setFavorite(true);
        session.setStructureJson(("""
                {"blocks":[
                  {"id":"b0","blockType":"ACTIVATION","format":"CIRCUIT","rounds":3,"workSec":40,"restSec":20,"exercises":[
                    {"exerciseId":"%s","exerciseName":"Fentes haltères","setType":"STANDARD",
                     "prescription":{"chargeRefType":"KG_FIXE","chargeKgMin":12,
                                     "effortRefType":"RPE","rpeMin":7,"sets":3,"repsFixed":10,"restSecMin":20,"restSecMax":20}}]},
                  {"id":"b1","blockType":"PRINCIPAL","format":"CLASSIQUE","exercises":[
                    {"exerciseId":"%s","exerciseName":"Squat barre","setType":"STANDARD",
                     "prescription":{"chargeRefType":"PCT_RM_RANGE","chargePctRmMin":80,"chargePctRmMax":85,
                                     "effortRefType":"RIR_RANGE","rirMin":1,"rirMax":3,"sets":4,"repsFixed":5,
                                     "tempo":"3-1-X-1","restSecMin":120,"restSecMax":180}}]},
                  {"id":"b2","blockType":"ACCESSOIRE","format":"ISOMETRIE","exercises":[
                    {"exerciseId":"%s","exerciseName":"Gainage planche","setType":"ISO_YIELDING",
                     "prescription":{"effortRefType":"RPE","rpeMin":8,"sets":3,"durationSec":45,"restSecMin":45,"restSecMax":60}}]}]}""")
                .formatted(fentes.getId(), squat.getId(), gainage.getId()));
        session = strengthSessionRepository.save(session);

        // Assignation de la séance de force au calendrier de l'athlète démo (cette semaine).
        strengthScheduleService.schedule(club.getId(), demoAthlete.getId(), session.getId(),
                clock.today().plusDays(2), com.coachrun.entity.enums.FieldsPreset.AVANCE);

        // Historique e1RM (courbe de progression) sur le Squat.
        int[] daysAgo = {70, 45, 20, 5};
        double[] values = {110.0, 113.5, 116.0, 118.5};
        for (int i = 0; i < daysAgo.length; i++) {
            EstimatedOneRm h = new EstimatedOneRm();
            h.setAthlete(demoAthlete);
            h.setExerciseId(squat.getId());
            h.setChargeKg(BigDecimal.valueOf(100));
            h.setReps(5);
            h.setRpeOrRir("RIR2");
            h.setFormulaUsed(RmFormula.NUZZO);
            h.setE1rmKg(BigDecimal.valueOf(values[i]));
            h = estimatedRepository.save(h);
            jdbcTemplate.update("update estimated_1rm set created_at = ? where id = ?",
                    java.sql.Timestamp.from(Instant.now().minus(daysAgo[i], ChronoUnit.DAYS)), h.getId());
        }

        // Tests de force datés (protocoles DARI Lab) sur le Squat.
        seedStrengthTest(demoAthlete, squat.getId(),
                com.coachrun.entity.enums.StrengthTestProtocol.REP_TEST_3_5, 100, 5, 70, 116.0);
        seedStrengthTest(demoAthlete, squat.getId(),
                com.coachrun.entity.enums.StrengthTestProtocol.TRUE_1RM, 120, 1, 5, 120.0);

        // Suivi de charge interne (UA méca/métab) sur les dernières séances de force.
        int[] loadDaysAgo = {28, 21, 14, 7, 2};
        double[] meca = {1850, 2100, 1980, 2240, 2050};
        double[] metab = {360, 400, 380, 420, 390};
        for (int i = 0; i < loadDaysAgo.length; i++) {
            StrengthLoadTracking load = new StrengthLoadTracking();
            load.setAthlete(demoAthlete);
            load.setSessionDate(clock.today().minusDays(loadDaysAgo[i]));
            load.setMechanicalLoad(BigDecimal.valueOf(meca[i]));
            load.setMetabolicLoad(BigDecimal.valueOf(metab[i]));
            strengthLoadRepository.save(load);
        }
    }

    private void seedStrengthTest(Athlete athlete, java.util.UUID exerciseId,
                                  com.coachrun.entity.enums.StrengthTestProtocol protocol,
                                  double weightKg, int reps, int daysAgo, double e1rm) {
        com.coachrun.entity.StrengthTest t = new com.coachrun.entity.StrengthTest();
        t.setAthlete(athlete);
        t.setExerciseId(exerciseId);
        t.setProtocol(protocol);
        t.setTestDate(clock.today().minusDays(daysAgo));
        t.setWeightKg(BigDecimal.valueOf(weightKg));
        t.setReps(reps);
        t.setComputedE1rmKg(BigDecimal.valueOf(e1rm));
        strengthTestRepository.save(t);
    }

    /** Multi-coach DARI Lab : rôles club, coach référent, statut privé/club, permission accordée. */
    private void seedClubMembership(Club club, List<Athlete> athletes, Athlete demoAthlete) {
        User owner = userRepository.findByEmailIgnoreCase(mail(HEAD_COACH_EMAIL)).orElse(null);
        User assistant = userRepository.findByEmailIgnoreCase(mail(COACH_EMAIL)).orElse(null);
        if (owner == null || assistant == null) {
            return;
        }
        clubMemberRepository.save(member(club, owner, com.coachrun.entity.enums.ClubRole.OWNER));
        clubMemberRepository.save(member(club, assistant, com.coachrun.entity.enums.ClubRole.COACH_ASSISTANT));

        // Coach référent = owner ; les 2 derniers athlètes sont privés, le reste rattaché au club.
        for (int i = 0; i < athletes.size(); i++) {
            Athlete a = athletes.get(i);
            com.coachrun.entity.CoachAthleteRelation r = new com.coachrun.entity.CoachAthleteRelation();
            r.setCoach(owner);
            r.setAthlete(a);
            r.setClub(i >= athletes.size() - 2 ? null : club);
            r.setReferent(true);
            relationRepository.save(r);
        }

        // L'assistant reçoit une permission "lecture" sur l'athlète démo (athlète club).
        com.coachrun.entity.AthleteCoachPermission perm = new com.coachrun.entity.AthleteCoachPermission();
        perm.setAthlete(demoAthlete);
        perm.setCoach(assistant);
        perm.setPermission(com.coachrun.entity.enums.PermissionLevel.READ);
        perm.setGrantedBy(owner);
        permissionRepository.save(perm);
    }

    private com.coachrun.entity.ClubMember member(Club club, User coach, com.coachrun.entity.enums.ClubRole role) {
        com.coachrun.entity.ClubMember m = new com.coachrun.entity.ClubMember();
        m.setClub(club);
        m.setCoach(coach);
        m.setClubRole(role);
        return m;
    }

    /**
     * Éducatifs de course (gammes technique/amplitude) du club, distincts du renforcement (CDC §9).
     * Renvoie l'id d'un éducatif d'échauffement, à attacher au bloc d'échauffement des séances.
     */
    private UUID seedRunDrills(Club club) {
        UUID montees = newRunDrill(club, "Montées de genoux", RunDrillCategory.TECHNIQUE,
                "Genoux hauts, gainage actif, contact pied dynamique.").getId();
        newRunDrill(club, "Talons-fesses", RunDrillCategory.TECHNIQUE,
                "Ramener le talon sous la fesse, buste droit.");
        newRunDrill(club, "Foulées bondissantes", RunDrillCategory.AMPLITUDE,
                "Grandes foulées, poussée complète, suspension.");
        newRunDrill(club, "Pas chassés", RunDrillCategory.AMPLITUDE,
                "Travail latéral, hanches mobiles.");
        return montees;
    }

    private com.coachrun.entity.RunDrill newRunDrill(Club club, String name, RunDrillCategory category,
                                                     String description) {
        com.coachrun.entity.RunDrill d = new com.coachrun.entity.RunDrill();
        d.setClub(club);
        d.setName(name);
        d.setCategory(category);
        d.setDescription(description);
        d.setVideoUrl("https://www.youtube.com/results?search_query=" + name.replace(' ', '+') + "+course");
        return runDrillRepository.save(d);
    }

    /**
     * Structure DARI Lab (prescription en fourchettes) attachée à un modèle de séance course, adaptée
     * au type, avec un éducatif de course attaché à l'échauffement (intégration éducatifs ↔ séance).
     */
    private void seedCourseStructure(WorkoutTemplate t, UUID warmupDrillId) {
        t.setDiscipline(Discipline.ROUTE);
        String warmup = """
                {"id":"wu1","type":"warmup","durationS":900,
                 "prescription":{"ref":"PCT_LT1","minPct":75,"maxPct":88},
                 "drillIds":["%s"]}""".formatted(warmupDrillId);
        String main = switch (t.getType()) {
            case INTERVALS -> """
                {"id":"m1","type":"intervals","reps":10,"distanceM":400,
                 "prescription":{"ref":"PCT_PACE_5KM","minPct":100,"maxPct":108},
                 "recovery":{"type":"jog","durationS":60,
                             "prescription":{"ref":"PCT_LT1","minPct":60,"maxPct":75}}}""";
            case LONG_RUN -> """
                {"id":"m1","type":"long","distanceM":18000,
                 "prescription":{"ref":"PCT_LT1","minPct":70,"maxPct":82}}""";
            default -> """
                {"id":"m1","type":"easy","durationS":2400,
                 "prescription":{"ref":"PCT_LT1","minPct":72,"maxPct":85}}""";
        };
        t.setStructureJson("""
                {"warmup":[%s],
                 "main":[%s],
                 "cooldown":[{"id":"cd1","type":"cooldown","durationS":600,
                              "prescription":{"ref":"PCT_LT1","minPct":60,"maxPct":80}}]}"""
                .formatted(warmup, main));
    }

    /**
     * Modèle de fractionné prescrit <b>par zones</b> (et non plus en réf + %), avec récupération
     * inter-répétitions : dans l'éditeur, chaque bloc arrive avec sa zone pré-sélectionnée et sa
     * cible lue, ce qui met en valeur le sélecteur de zone (V2-5). À appeler après le seed physio
     * (les zones du club sont alors provisionnées).
     */
    private void seedZoneBasedTemplate(Club club, UUID warmupDrillId) {
        List<com.coachrun.entity.TrainingZone> zones =
                trainingZoneRepository.findByClubIdOrderBySortOrderAscNameAsc(club.getId());
        if (zones.isEmpty()) {
            return;
        }
        java.util.Map<String, UUID> byName = new java.util.HashMap<>();
        for (com.coachrun.entity.TrainingZone z : zones) {
            byName.put(z.getName(), z.getId());
        }
        UUID fallback = zones.get(0).getId();
        // Échelle Allure
        UUID footing = byName.getOrDefault("Footing facile", fallback);
        UUID ef = byName.getOrDefault("EF", fallback);
        UUID steady = byName.getOrDefault("Steady", fallback);
        UUID tempo = byName.getOrDefault("Tempo", fallback);
        UUID seuil2 = byName.getOrDefault("Seuil 2 bas", fallback);
        UUID p3km = byName.getOrDefault("3 km", fallback);
        UUID p10km = byName.getOrDefault("10 km", fallback);
        // Échelle Cardio
        UUID cardioEndurance = byName.getOrDefault("Endurance aérobie", fallback);
        UUID cardioSeuil = byName.getOrDefault("Seuil", fallback);

        // Catégories de bibliothèque (rangement façon Nolio) : chaque séance en a une.
        SessionCategory cFooting = seedCategory(club, "Footing facile", 1);
        SessionCategory cEndurance = seedCategory(club, "Endurance", 2);
        SessionCategory cSeuil = seedCategory(club, "Seuil / Tempo", 3);
        SessionCategory cVma = seedCategory(club, "VMA / Fractionné", 4);
        SessionCategory cLongue = seedCategory(club, "Sortie longue", 5);
        SessionCategory cCompet = seedCategory(club, "Compétition / Test", 6);

        // --- Séances simples (un seul bloc : ni échauffement ni retour au calme) ---
        simpleSession(club, cFooting, "Footing récupération 40 min", "Footing très facile", 2400, footing, 2,
                "Vraiment facile : on doit pouvoir tenir une conversation. Objectif = récupérer.");
        simpleSession(club, cEndurance, "Endurance 1 h", "Endurance fondamentale", 3600, ef, 4,
                "Allure d'endurance, respiration confortable. Rester dans la fourchette basse si fatigue.");
        simpleSession(club, cEndurance, "Endurance cardio 1 h (FC)", "Endurance pilotée par la FC", 3600,
                cardioEndurance, 4,
                "Séance pilotée par le cardio : rester dans la bande FC, l'allure suit le terrain.");

        // --- Séance structurée : sortie longue avec progression ---
        WorkoutTemplate longue = seedTemplate(club, "Sortie longue 1 h 45", WorkoutType.LONG_RUN,
                "Sortie longue avec fin en Steady", 21000);
        longue.setDiscipline(Discipline.ROUTE);
        longue.setCategory(cLongue);
        longue.setNotes("Sortie longue : 1 h en EF puis 30 min en Steady, retour au calme facile. "
                + "Boire toutes les 20 min, tester la nutrition de course.");
        longue.setStructureJson("""
                {"warmup":[],
                 "main":[{"id":"m1","type":"long","durationS":3600,"prescription":{"zoneId":"%s"},"rpe":4},
                         {"id":"m2","type":"tempo","durationS":1800,"prescription":{"zoneId":"%s"},"rpe":6,
                          "note":"Fin de sortie en Steady, rester relâché"}],
                 "cooldown":[{"id":"cd1","type":"cooldown","durationS":900,
                              "prescription":{"zoneId":"%s"},"rpe":2}]}"""
                .formatted(ef, steady, footing));

        // --- Séance structurée : tempo continu au seuil ---
        WorkoutTemplate tempoS = seedTemplate(club, "Tempo 20 min", WorkoutType.TEMPO,
                "Tempo continu au seuil 1", 12000);
        tempoS.setDiscipline(Discipline.ROUTE);
        tempoS.setCategory(cSeuil);
        tempoS.setNotes("Tempo continu : trouver l'allure « confortablement difficile », "
                + "sans jamais basculer en seuil 2.");
        tempoS.setStructureJson("""
                {"warmup":[{"id":"wu1","type":"warmup","durationS":900,
                            "prescription":{"zoneId":"%s"},"rpe":3,"drillIds":["%s"]}],
                 "main":[{"id":"m1","type":"tempo","durationS":1200,"prescription":{"zoneId":"%s"},"rpe":6}],
                 "cooldown":[{"id":"cd1","type":"cooldown","durationS":600,
                              "prescription":{"zoneId":"%s"},"rpe":2}]}"""
                .formatted(ef, warmupDrillId, tempo, footing));

        // --- Séance structurée : fractionné long au seuil (favori) ---
        WorkoutTemplate seuilFrac = seedTemplate(club, "6 × 1000 m au seuil", WorkoutType.INTERVALS,
                "6×1000 m, récup 90 s", 12000);
        seuilFrac.setDiscipline(Discipline.ROUTE);
        seuilFrac.setCategory(cSeuil);
        seuilFrac.setFavorite(true);
        seuilFrac.setUseCount(7);
        seuilFrac.setNotes("Séance clé de la semaine. Rester régulier : les deux derniers 1000 m "
                + "doivent être les plus rapides. Récup en trot, pas d'arrêt.");
        // Le bloc d'effort porte les deux échelles : zone d'allure + zone cardio (« hrZoneId »),
        // donc la cible affichée est « allure · FC » — la démo du double pilotage.
        seuilFrac.setStructureJson("""
                {"warmup":[{"id":"wu1","type":"warmup","durationS":1200,
                            "prescription":{"zoneId":"%s"},"rpe":3,"drillIds":["%s"]}],
                 "main":[{"id":"m1","type":"intervals","reps":6,"distanceM":1000,
                          "prescription":{"zoneId":"%s","hrZoneId":"%s"},"rpe":7,
                          "note":"Régularité : même temps à ±2 s",
                          "recovery":{"type":"jog","durationS":90,"prescription":{"zoneId":"%s"}}}],
                 "cooldown":[{"id":"cd1","type":"cooldown","durationS":600,
                              "prescription":{"zoneId":"%s"},"rpe":2}]}"""
                .formatted(ef, warmupDrillId, seuil2, cardioSeuil, footing, footing));

        // --- Séance structurée : VMA courte (favori) ---
        WorkoutTemplate vmaCourte = seedTemplate(club, "10 × 400 m VMA", WorkoutType.INTERVALS,
                "10×400 m, récup 1 min", 9000);
        vmaCourte.setDiscipline(Discipline.ROUTE);
        vmaCourte.setCategory(cVma);
        vmaCourte.setFavorite(true);
        vmaCourte.setUseCount(12);
        vmaCourte.setNotes("VMA courte : viser l'allure 3 km, relâché haut du corps. "
                + "Si les 3 derniers ralentissent, arrêter la séance.");
        vmaCourte.setStructureJson("""
                {"warmup":[{"id":"wu1","type":"warmup","durationS":1200,
                            "prescription":{"zoneId":"%s"},"rpe":3,"drillIds":["%s"]}],
                 "main":[{"id":"m1","type":"intervals","reps":10,"distanceM":400,
                          "prescription":{"zoneId":"%s"},"rpe":9,
                          "recovery":{"type":"jog","durationS":60,"prescription":{"zoneId":"%s"}}}],
                 "cooldown":[{"id":"cd1","type":"cooldown","durationS":600,
                              "prescription":{"zoneId":"%s"},"rpe":2}]}"""
                .formatted(ef, warmupDrillId, p3km, footing, footing));

        // --- Séance structurée : test / allure spécifique 10 km ---
        WorkoutTemplate specif = seedTemplate(club, "3 × 2 km allure 10 km", WorkoutType.INTERVALS,
                "Spécifique 10 km, récup 2 min", 12000);
        specif.setDiscipline(Discipline.ROUTE);
        specif.setCategory(cCompet);
        specif.setUseCount(3);
        specif.setNotes("Spécifique course : caler l'allure 10 km et la sensation de course. "
                + "Récup complète entre les blocs.");
        specif.setStructureJson("""
                {"warmup":[{"id":"wu1","type":"warmup","durationS":1200,
                            "prescription":{"zoneId":"%s"},"rpe":3,"drillIds":["%s"]}],
                 "main":[{"id":"m1","type":"intervals","reps":3,"distanceM":2000,
                          "prescription":{"zoneId":"%s"},"rpe":8,
                          "recovery":{"type":"jog","durationS":120,"prescription":{"zoneId":"%s"}}}],
                 "cooldown":[{"id":"cd1","type":"cooldown","durationS":600,
                              "prescription":{"zoneId":"%s"},"rpe":2}]}"""
                .formatted(ef, warmupDrillId, p10km, footing, footing));
    }

    /** Catégorie de bibliothèque (domaine course) — idempotente par nom au sein du club. */
    private SessionCategory seedCategory(Club club, String name, int order) {
        SessionCategory c = new SessionCategory();
        c.setClub(club);
        c.setName(name);
        c.setSortOrder(order);
        return sessionCategoryRepository.save(c);
    }

    /**
     * Séance « simple » : un unique bloc, sans échauffement ni retour au calme — l'éditeur
     * n'impose alors pas les trois sections (cas du footing).
     */
    private void simpleSession(Club club, SessionCategory category, String name, String title,
                               int durationS, UUID zoneId, int rpe, String notes) {
        WorkoutTemplate t = seedTemplate(club, name, WorkoutType.ENDURANCE, title, durationS / 5 * 1000);
        t.setDiscipline(Discipline.ROUTE);
        t.setCategory(category);
        t.setNotes(notes);
        t.setStructureJson("""
                {"warmup":[],
                 "main":[{"id":"m1","type":"easy","durationS":%d,"prescription":{"zoneId":"%s"},"rpe":%d}],
                 "cooldown":[]}"""
                .formatted(durationS, zoneId, rpe));
        // Séance simple : un seul effort continu, donc une seule étape héritée aussi — la carte ne
        // doit pas annoncer « 3 étapes » là où il n'y a ni échauffement ni retour au calme.
        t.setStepsJson("""
                [{"stepType":"STEADY","repetitions":1,"zone":null,"distanceM":null,"durationS":%d}]"""
                .formatted(durationS));
    }

    private PpExercise newExercise(Club club, String name, ExerciseCategory category,
                                  MuscleGroup muscle, EquipmentType equipment) {
        PpExercise e = new PpExercise();
        e.setClub(club);
        e.setName(name);
        e.setCategory(category);
        e.setMuscleGroups(new java.util.HashSet<>(java.util.Set.of(muscle)));
        e.setEquipment(new java.util.HashSet<>(java.util.Set.of(equipment)));
        return exerciseRepository.save(e);
    }

    /**
     * Démonstration du modèle ouvert (many-to-many) : un athlète a plusieurs coachs,
     * un plan est attribué à plusieurs athlètes, des coachs/athlètes appartiennent à
     * plusieurs clubs.
     *
     * <p>Les clubs sont ceux que {@link #seed()} vient de créer, passés tels quels. Les retrouver
     * par leur nom ne suffit pas : un espace d'essai ({@link #seedTrialClub}) s'appelle lui aussi
     * « Running Club Lyon ». Quand un essai existait déjà au moment du seed, le plan partagé et
     * les athlètes à plusieurs coachs pouvaient atterrir dans l'essai au lieu du club de démo,
     * selon l'ordre (non garanti) de {@code findAll()}.</p>
     */
    private void seedRelations(Club primary, Club second) {
        User headCoach = userRepository.findByEmailIgnoreCase(HEAD_COACH_EMAIL).orElse(null);
        User assistant = userRepository.findByEmailIgnoreCase(COACH_EMAIL).orElse(null);
        List<Athlete> athletes = athleteRepository.findByClubIdOrderByLastNameAsc(primary.getId());

        // Coach démo multi-club : il intervient aussi dans un second club.
        if (headCoach != null && second != null) {
            headCoach.getAdditionalClubs().add(second);
        }

        // Plusieurs coachs sur un même athlète.
        for (int i = 0; i < Math.min(5, athletes.size()); i++) {
            Athlete a = athletes.get(i);
            if (headCoach != null) {
                a.getCoaches().add(headCoach);
            }
            if (assistant != null && i % 2 == 0) {
                a.getCoaches().add(assistant);
            }
        }

        // Athlète multi-club.
        if (second != null && !athletes.isEmpty()) {
            athletes.get(0).getAdditionalClubs().add(second);
        }

        // Plan attribué à plusieurs athlètes.
        if (!athletes.isEmpty()) {
            TrainingPlan plan = new TrainingPlan();
            plan.setClub(primary);
            plan.setName("Prépa 10 km — 8 semaines");
            plan.setDescription("Plan de démonstration attribué à plusieurs athlètes.");
            plan.setDurationWeeks(8);
            plan.setItemsJson("[]");
            for (int i = 0; i < Math.min(3, athletes.size()); i++) {
                plan.getAthletes().add(athletes.get(i));
            }
            planRepository.save(plan);
        }
    }

    private void seedTraining(Club club, Athlete athlete) {
        seedTraining(club, athlete, 4, 0); // profil sain par défaut
    }

    /**
     * Historique d'entraînement sur 3 semaines (réalisé + retours), avec un état de forme cible
     * ({@code peakFatigue}, {@code peakPain} portés par le dernier retour) — pour une démo réaliste
     * du cockpit coach (pastilles de forme, alertes, charge, analytics).
     */
    private void seedTraining(Club club, Athlete athlete, int peakFatigue, int peakPain) {
        LocalDate monday = clock.today().with(java.time.DayOfWeek.MONDAY).minusWeeks(2);
        WorkoutType[] week = {
                WorkoutType.ENDURANCE, WorkoutType.INTERVALS, WorkoutType.RECOVERY,
                WorkoutType.TEMPO, WorkoutType.REST, WorkoutType.LONG_RUN, WorkoutType.RECOVERY};
        Workout lastCompleted = null;
        // Jusqu'à vendredi de la semaine en cours au moins, et toujours jusqu'à aujourd'hui : le
        // samedi et le dimanche, « Aujourd'hui » de l'athlète s'ouvrait sur « aucune séance ».
        LocalDate today = clock.today();
        int days = Math.max(19, (int) ChronoUnit.DAYS.between(monday, today) + 1);
        for (int d = 0; d < days; d++) {
            LocalDate date = monday.plusDays(d);
            WorkoutType type = week[d % 7];
            if (type == WorkoutType.REST) {
                // Le vendredi est jour de repos, sauf aujourd'hui et hier : l'athlète a toujours
                // une séance du jour, et la coach un retour récent à lire (le samedi, il n'y en
                // avait aucun). Les tests de bout en bout en dépendent, quel que soit le jour.
                if (!date.equals(today) && !date.equals(today.minusDays(1))) {
                    continue;
                }
                type = WorkoutType.ENDURANCE;
            }
            Workout w = new Workout();
            w.setClub(club);
            w.setAthlete(athlete);
            w.setScheduledDate(date);
            w.setType(type);
            w.setTitle(titleFor(type));
            w.setTargetDistanceM(distanceFor(type));
            w.setTargetDurationS(distanceFor(type) / 3); // ~allure indicative
            w.setStatus(date.isBefore(clock.today())
                    ? (random.nextInt(6) == 0 ? WorkoutStatus.MISSED : WorkoutStatus.COMPLETED)
                    : WorkoutStatus.PLANNED);
            if (w.getStatus() == WorkoutStatus.COMPLETED) {
                w.setRpe(4 + random.nextInt(5));
                w.setFatigue(Math.max(1, Math.min(10, peakFatigue - 2 + random.nextInt(3))));
                w.setPain(peakPain == 0 ? 0 : Math.max(0, Math.min(10, peakPain - 1 + random.nextInt(2))));
            }
            w.replaceSteps(stepsFor(type));
            workoutRepository.save(w);
            if (w.getStatus() == WorkoutStatus.COMPLETED) {
                lastCompleted = w;
                if (random.nextBoolean()) {
                    activityRepository.save(matchedActivity(club, athlete, w));
                }
            }
        }
        // Le dernier retour porte l'état de forme cible (pilote la pastille + les alertes).
        if (lastCompleted != null) {
            lastCompleted.setFatigue(peakFatigue);
            lastCompleted.setPain(peakPain);
        }
        // une activité non rattachée
        Activity orphan = baseActivity(club, athlete, clock.today().minusDays(3));
        orphan.setStatus(ActivityStatus.UNMATCHED);
        orphan.setTitle("Sortie libre");
        activityRepository.save(orphan);
    }

    /** Semaine planifiée sans retour (athlète « silencieux » → alerte de suivi). */
    private void seedPlannedWeek(Club club, Athlete athlete) {
        LocalDate monday = clock.today().with(java.time.DayOfWeek.MONDAY).minusWeeks(1);
        WorkoutType[] week = {WorkoutType.ENDURANCE, WorkoutType.TEMPO, WorkoutType.LONG_RUN};
        for (int i = 0; i < week.length; i++) {
            Workout w = new Workout();
            w.setClub(club);
            w.setAthlete(athlete);
            w.setScheduledDate(monday.plusDays(i * 2L));
            w.setType(week[i]);
            w.setTitle(titleFor(week[i]));
            w.setTargetDistanceM(distanceFor(week[i]));
            w.setTargetDurationS(distanceFor(week[i]) / 3);
            w.setStatus(WorkoutStatus.PLANNED);
            w.replaceSteps(stepsFor(week[i]));
            workoutRepository.save(w);
        }
    }

    private void seedUnavailability(Club club, Athlete athlete,
                                    com.coachrun.entity.enums.UnavailabilityReason reason,
                                    int startOffset, int endOffset, String notes) {
        com.coachrun.entity.AthleteUnavailability u = new com.coachrun.entity.AthleteUnavailability();
        u.setClub(club);
        u.setAthlete(athlete);
        u.setStartDate(clock.today().plusDays(startOffset));
        u.setEndDate(clock.today().plusDays(endOffset));
        u.setReason(reason);
        u.setNotes(notes);
        unavailabilityRepository.save(u);
    }

    private void seedRace(Club club, Athlete athlete, String name, int distanceM, int daysAhead) {
        RaceObjective race = new RaceObjective();
        race.setClub(club);
        race.setAthlete(athlete);
        race.setName(name);
        race.setDistanceM(distanceM);
        race.setRaceDate(clock.today().plusDays(daysAhead));
        race.setPriority(RacePriority.A);
        race.setStatus(RaceObjectiveStatus.UPCOMING);
        raceRepository.save(race);
    }

    private WorkoutTemplate seedTemplate(Club club, String name, WorkoutType type, String title, int distanceM) {
        WorkoutTemplate t = new WorkoutTemplate();
        t.setClub(club);
        t.setName(name);
        t.setType(type);
        t.setTitle(title);
        t.setTargetDistanceM(distanceM);
        try {
            t.setStepsJson(objectMapper.writeValueAsString(stepsFor(type).stream().map(s -> {
                java.util.Map<String, Object> m = new java.util.HashMap<>();
                m.put("stepType", s.getStepType().name());
                m.put("repetitions", s.getRepetitions());
                m.put("zone", s.getZone() == null ? null : s.getZone().name());
                m.put("distanceM", s.getDistanceM());
                m.put("durationS", s.getDurationS());
                return m;
            }).toList()));
        } catch (Exception ignored) {
            t.setStepsJson("[]");
        }
        return templateRepository.save(t);
    }

    private void seedMessage(Club club, Athlete athlete, User sender, String body) {
        com.coachrun.entity.Message m = new com.coachrun.entity.Message();
        m.setClub(club);
        m.setAthlete(athlete);
        m.setSenderUserId(sender.getId());
        m.setSenderRole(sender.getRole());
        m.setSenderName(sender.getFullName());
        m.setBody(body);
        messageRepository.save(m);
    }

    private Club newClub(String name) {
        Club club = new Club();
        club.setName(name);
        club.setSlug(uniqueSlug(name));
        club.setStatus(ClubStatus.ACTIVE);
        return clubRepository.save(club);
    }

    private User account(String email, String fullName, UserRole role, Club club, Athlete athlete) {
        User u = new User();
        u.setEmail(email);
        u.setFullName(fullName);
        u.setRole(role);
        u.setStatus(UserStatus.ACTIVE);
        u.setPasswordHash(trialPassword != null ? trialPassword : passwordEncoder.encode(DEMO_PASSWORD));
        u.setClub(club);
        u.setAthlete(athlete);
        return u;
    }

    private Athlete newAthlete(Club club, int index) {
        boolean male = random.nextBoolean();
        Athlete a = new Athlete();
        a.setClub(club);
        a.setFirstName(male ? pick(FIRST_M) : pick(FIRST_F));
        a.setLastName(pick(LAST));
        a.setSex(male ? Sex.MALE : Sex.FEMALE);
        a.setLevel(AthleteLevel.values()[random.nextInt(AthleteLevel.values().length)]);
        a.setStatus(switch (random.nextInt(8)) {
            case 0 -> AthleteStatus.PAUSED;
            case 1 -> AthleteStatus.ARCHIVED;
            default -> AthleteStatus.ACTIVE;
        });
        if (index % 4 != 0) { // ~75 % avec email
            a.setEmail(mail(a.getFirstName().toLowerCase() + "." + a.getLastName().toLowerCase()
                    + index + "@example.fr"));
        }
        // Consentement au traitement des données de santé : le jeu de démo contient des tests de
        // lactate, des douleurs et des indisponibilités médicales, que le serveur refuse
        // désormais sans base légale. Un athlète de démonstration représente un athlète ayant
        // accepté son invitation — c'est le seul état cohérent avec les données qu'on lui pose.
        a.setHealthDataConsentAt(java.time.Instant.now());
        a.setHrMax(180 + random.nextInt(25));
        a.setHrRest(45 + random.nextInt(15));
        // La VMA n'est pas tirée au hasard : elle est déduite du niveau dans seedPhysio, en même
        // temps que les seuils, pour rester cohérente avec les records (cf. zone « 1500 m »).
        a.setWeightKg(BigDecimal.valueOf(52 + random.nextInt(35)));
        return a;
    }

    private Activity matchedActivity(Club club, Athlete athlete, Workout w) {
        Activity act = baseActivity(club, athlete, w.getScheduledDate());
        act.setStatus(ActivityStatus.MATCHED);
        act.setMatchedWorkoutId(w.getId());
        act.setTitle(w.getTitle());
        int target = w.getTargetDistanceM() == null ? 8000 : w.getTargetDistanceM();
        act.setDistanceM(target + random.nextInt(800) - 400);
        // Flux FC/allure cohérent avec le type de séance → barres temps-en-zone réalistes (V2-7).
        act.setStreamJson(demoStreamJson(w.getType(), act.getDurationS(), act.getAvgHr()));
        return act;
    }

    private Activity baseActivity(Club club, Athlete athlete, LocalDate date) {
        Activity act = new Activity();
        act.setClub(club);
        act.setAthlete(athlete);
        act.setSource(ActivitySource.STRAVA);
        act.setExternalId("seed-" + UUID.randomUUID());
        act.setActivityDate(date);
        act.setDistanceM(6000 + random.nextInt(9000));
        act.setDurationS(1800 + random.nextInt(3600));
        act.setAvgHr(135 + random.nextInt(40));
        act.setElevationGainM(random.nextInt(400));
        act.setStatus(ActivityStatus.IMPORTED);
        act.setStreamJson(demoStreamJson(WorkoutType.ENDURANCE, act.getDurationS(), act.getAvgHr()));
        return act;
    }

    /**
     * Flux échantillonné synthétique [elapsedS, hr, paceSecPerKm] (~1 point / 30 s), modulé par le
     * type de séance (échauffement, corps, retour au calme), pour que le temps-en-zone réalisé soit
     * réaliste et varié d'une séance à l'autre. Cf. PROPOSITION-ZONES §3.7 / E7 (V2-7).
     */
    private String demoStreamJson(WorkoutType type, Integer durationS, Integer avgHr) {
        int dur = durationS == null ? 2400 : Math.max(600, durationS);
        int hr0 = avgHr == null ? 150 : avgHr;
        int n = Math.max(8, Math.min(160, dur / 30));
        int stepS = dur / n;
        List<int[]> stream = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double f = (double) i / (n - 1);             // 0 → 1 sur la séance
            boolean warmup = f < 0.12, cooldown = f > 0.9;
            int hr;
            int pace;
            if (warmup) {
                hr = hr0 - 22; pace = 350;
            } else if (cooldown) {
                hr = hr0 - 28; pace = 370;
            } else {
                switch (type) {
                    case INTERVALS -> {
                        boolean rep = ((i / 2) % 2) == 0;   // alterne bloc rapide / récup
                        hr = rep ? hr0 + 20 : hr0 - 12;
                        pace = rep ? 205 : 360;
                    }
                    case TEMPO -> { hr = hr0 + 6; pace = 250; }
                    case LONG_RUN -> { hr = hr0 - 4; pace = 315; }
                    case RECOVERY -> { hr = hr0 - 16; pace = 355; }
                    default -> { hr = hr0; pace = 300; }     // ENDURANCE
                }
            }
            hr += random.nextInt(5) - 2;                     // léger bruit
            stream.add(new int[] {i * stepS, Math.max(90, hr), pace});
        }
        try {
            return objectMapper.writeValueAsString(stream);
        } catch (Exception e) {
            return null;
        }
    }

    private List<WorkoutStep> stepsFor(WorkoutType type) {
        List<WorkoutStep> steps = new ArrayList<>();
        steps.add(step(WorkoutStepType.WARMUP, 1, IntensityZone.Z2, null, 900));
        if (type == WorkoutType.INTERVALS) {
            steps.add(step(WorkoutStepType.REPETITION, 8, IntensityZone.Z5, 400, null));
            steps.add(step(WorkoutStepType.RECOVERY, 8, IntensityZone.Z1, 200, null));
        } else if (type == WorkoutType.TEMPO) {
            steps.add(step(WorkoutStepType.STEADY, 1, IntensityZone.Z3, 5000, null));
        } else {
            // Le bloc continu laisse la place à l'échauffement et au retour au calme (25 min,
            // soit environ 4 km) : sans cette soustraction, « Footing récupération 6 km »
            // détaillait en réalité 15 min + 6 km + 10 min, près de 10 km.
            steps.add(step(WorkoutStepType.STEADY, 1, IntensityZone.Z2, distanceFor(type) - 4000, null));
        }
        steps.add(step(WorkoutStepType.COOLDOWN, 1, IntensityZone.Z1, null, 600));
        return steps;
    }

    private WorkoutStep step(WorkoutStepType t, int rep, IntensityZone z, Integer dist, Integer dur) {
        WorkoutStep s = new WorkoutStep();
        s.setStepType(t);
        s.setRepetitions(rep);
        s.setZone(z);
        s.setDistanceM(dist);
        s.setDurationS(dur);
        return s;
    }

    private String titleFor(WorkoutType type) {
        return switch (type) {
            case INTERVALS -> "VMA 8×400m";
            case TEMPO -> "Tempo 5 km au seuil";
            case LONG_RUN -> "Sortie longue";
            case RECOVERY -> "Footing récupération";
            default -> "Endurance fondamentale";
        };
    }

    private int distanceFor(WorkoutType type) {
        return switch (type) {
            case LONG_RUN -> 18000;
            case INTERVALS -> 9000;
            case TEMPO -> 10000;
            case RECOVERY -> 6000;
            default -> 12000;
        };
    }

    private void backdate(UUID athleteId, int daysAgo) {
        jdbcTemplate.update("UPDATE athletes SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minus(daysAgo, ChronoUnit.DAYS)), athleteId);
    }

    private String uniqueSlug(String name) {
        String base = SlugUtil.slugify(name);
        String slug = base;
        int i = 1;
        while (clubRepository.existsBySlug(slug)) {
            slug = base + "-" + (++i);
        }
        return slug;
    }

    private String randomName(boolean male) {
        return (male ? pick(FIRST_M) : pick(FIRST_F)) + " " + pick(LAST);
    }

    private String pick(String[] arr) {
        return arr[random.nextInt(arr.length)];
    }
}
