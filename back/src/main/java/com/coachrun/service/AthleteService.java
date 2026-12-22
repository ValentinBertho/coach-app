package com.coachrun.service;

import com.coachrun.dto.request.AthleteRequest;
import com.coachrun.dto.response.AthleteInvitationResponse;
import com.coachrun.dto.response.AthleteResponse;
import com.coachrun.dto.response.AthleteSummaryResponse;
import com.coachrun.dto.response.InvitationInfoResponse;
import com.coachrun.dto.response.PageResponse;
import com.coachrun.dto.response.RefResponse;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.Club;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.AdminAuditTarget;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.security.AuthPrincipal;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.exception.ConflictException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.ClubRepository;
import com.coachrun.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Gestion des athlètes : CRUD scopé par club (anti-IDOR), archivage et invitation
 * par lien magique. Les données de santé sont chiffrées au repos via l'entité.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AthleteService {

    private static final int INVITE_VALIDITY_DAYS = 14;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AthleteRepository athleteRepository;
    private final ClubRepository clubRepository;
    private final UserRepository userRepository;
    private final com.coachrun.repository.TrainingGroupRepository groupRepository;
    private final com.coachrun.repository.CoachAthleteRelationRepository relationRepository;
    private final com.coachrun.security.AthleteAccessValidator accessValidator;
    private final ZoneValueSyncService zoneValueSyncService;
    private final UpcomingTargetsService upcomingTargetsService;
    private final NotificationService notificationService;
    private final com.coachrun.security.HealthDataConsentValidator consentValidator;
    private final com.coachrun.repository.WorkoutRepository workoutRepository;
    private final com.coachrun.repository.RaceObjectiveRepository raceRepository;
    private final ClockService clockService;
    /**
     * Journal. Trois gestes seulement y entrent : créer, archiver, inviter. Ce sont ceux qui
     * ouvrent ou ferment un dossier — le reste (une VMA corrigée, une zone retouchée) se compte en
     * dizaines par jour et se lit déjà sur la fiche de l'athlète.
     */
    private final AdminAuditService audit;
    private final org.springframework.beans.factory.ObjectProvider<CoachingRelationService> coachingRelations;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    /**
     * La liste des athlètes d'un club, telle que cette personne a le droit de la voir.
     *
     * <p>Les athlètes <b>privés</b> — ceux venus du hub, rattachés à leur seul référent — ne
     * figurent que dans la liste de ce référent. La promesse faite sur l'annuaire (« vous
     * choisissez un coach, pas un club ») était tenue sur la fiche par
     * {@code AthleteAccessValidator} et démentie par cette liste, qui ne filtrait que par club.</p>
     *
     * <p>{@code PLATFORM_ADMIN} garde sa vue transverse : c'est déjà la règle sur la fiche, et un
     * support qui ne voit pas la moitié d'un club ne peut pas faire son travail.</p>
     */
    public PageResponse<AthleteSummaryResponse> list(UUID clubId, AthleteStatus status,
                                                     UUID groupId, String query, Pageable pageable,
                                                     AuthPrincipal principal) {
        return list(clubId, status, groupId, query, null, pageable, principal);
    }

    /**
     * @param follow {@code FOLLOWED} (suivi en cours), {@code ENDED} (suivi terminé) ou rien
     *               (tous). Une fiche dont le suivi est terminé reste chez le coach qui l'a tenue,
     *               en lecture, mais ne doit plus passer pour un athlète « actif ».
     */
    public PageResponse<AthleteSummaryResponse> list(UUID clubId, AthleteStatus status,
                                                     UUID groupId, String query, String follow,
                                                     Pageable pageable, AuthPrincipal principal) {
        String q = StringUtils.hasText(query) ? query.trim() : "";
        String f = "FOLLOWED".equals(follow) || "ENDED".equals(follow) ? follow : "ALL";
        UUID viewerId = principal.userId();
        var page = principal.role() == UserRole.PLATFORM_ADMIN
                ? athleteRepository.search(clubId, status, groupId, q, f, pageable)
                : athleteRepository.searchVisibleTo(clubId, status, groupId, q, viewerId, f, pageable);
        var glances = glances(page.getContent().stream().map(Athlete::getId).toList());
        return PageResponse.from(page,
                a -> AthleteSummaryResponse.from(a, canWrite(viewerId, a.getId()), coachingEnded(a.getId()))
                        .withGlance(glances.get(a.getId())));
    }

    /**
     * Le coup d'œil de chaque carte, en deux requêtes pour toute la page (et non deux par
     * athlète) : les séances des 7 derniers jours et les courses à venir.
     */
    private java.util.Map<UUID, AthleteSummaryResponse.Glance> glances(List<UUID> ids) {
        if (ids.isEmpty()) return java.util.Map.of();
        java.time.LocalDate today = clockService.today();
        var byAthlete = new java.util.HashMap<UUID, List<com.coachrun.entity.Workout>>();
        for (var w : workoutRepository.findByAthleteIdInAndScheduledDateBetween(ids, today.minusDays(6), today)) {
            if (w.getType() == com.coachrun.entity.enums.WorkoutType.REST) continue;
            byAthlete.computeIfAbsent(w.getAthlete().getId(), k -> new java.util.ArrayList<>()).add(w);
        }
        var nextRace = new java.util.HashMap<UUID, com.coachrun.entity.RaceObjective>();
        for (var r : raceRepository.findByAthleteIdInAndRaceDateBetween(ids, today, today.plusYears(1))) {
            if (r.getStatus() != com.coachrun.entity.enums.RaceObjectiveStatus.UPCOMING) continue;
            nextRace.merge(r.getAthlete().getId(), r,
                    (a, b) -> a.getRaceDate().isAfter(b.getRaceDate()) ? b : a);
        }
        var out = new java.util.HashMap<UUID, AthleteSummaryResponse.Glance>();
        for (UUID id : ids) {
            var ws = byAthlete.getOrDefault(id, List.of());
            // Dernière séance déjà vécue : celle d'aujourd'hui ne compte que si elle est renseignée.
            var last = ws.stream()
                    .filter(w -> w.getScheduledDate().isBefore(today)
                            || w.getStatus() != com.coachrun.entity.enums.WorkoutStatus.PLANNED)
                    .max(java.util.Comparator.comparing(com.coachrun.entity.Workout::getScheduledDate))
                    .orElse(null);
            int done = (int) ws.stream()
                    .filter(w -> w.getStatus() == com.coachrun.entity.enums.WorkoutStatus.COMPLETED
                            || w.getStatus() == com.coachrun.entity.enums.WorkoutStatus.PARTIAL)
                    .count();
            var race = nextRace.get(id);
            out.put(id, new AthleteSummaryResponse.Glance(
                    last != null ? last.getScheduledDate() : null,
                    last != null ? last.getStatus().name() : null,
                    done, ws.size(),
                    race != null ? race.getName() : null,
                    race != null ? race.getRaceDate() : null));
        }
        return out;
    }

    /** Le suivi de cette fiche est-il terminé (une relation référente a existé, aucune n'est active) ? */
    private boolean coachingEnded(UUID athleteId) {
        return relationRepository.existsByAthleteIdAndReferentTrue(athleteId)
                && relationRepository.findByAthleteIdAndReferentTrueAndActiveTrue(athleteId).isEmpty();
    }

    /** Le coach peut-il prescrire/modifier cet athlète ? (cohérent avec @athleteAccessValidator) */
    private boolean canWrite(UUID coachId, UUID athleteId) {
        return accessValidator.effectiveLevel(coachId, athleteId)
                .map(l -> l.atLeast(com.coachrun.entity.enums.PermissionLevel.WRITE))
                .orElse(false);
    }

    public AthleteResponse get(UUID clubId, UUID athleteId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        return AthleteResponse.from(athlete,
                athlete.getAccount() != null || userRepository.findByAthleteId(athleteId).isPresent(),
                coachingEnded(athleteId));
    }

    // ---------------------------------------------------------------------
    // Relations many-to-many : coachs et clubs additionnels de l'athlète
    // ---------------------------------------------------------------------

    /** Coachs du club assignables à un athlète (pour l'UI de rattachement). */
    public List<RefResponse> assignableCoaches(UUID clubId) {
        return userRepository.findCoachesByClub(clubId).stream()
                .map(u -> new RefResponse(u.getId(), u.getFullName()))
                .toList();
    }

    @Transactional
    public AthleteResponse assignCoach(UUID clubId, UUID athleteId, UUID coachId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        User coach = userRepository.findById(coachId)
                .orElseThrow(() -> new NotFoundException("Coach introuvable."));
        if (coach.getRole() != UserRole.HEAD_COACH && coach.getRole() != UserRole.COACH) {
            throw new ConflictException("Seul un coach peut être rattaché à un athlète.");
        }
        athlete.getCoaches().add(coach);
        log.info("Coach {} rattaché à l'athlète {}", coachId, athleteId);
        return AthleteResponse.from(athlete);
    }

    @Transactional
    public AthleteResponse removeCoach(UUID clubId, UUID athleteId, UUID coachId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        athlete.getCoaches().removeIf(c -> c.getId().equals(coachId));
        return AthleteResponse.from(athlete);
    }

    @Transactional
    public AthleteResponse addClub(UUID clubId, UUID athleteId, UUID targetClubId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        if (targetClubId.equals(athlete.getClub().getId())) {
            throw new ConflictException("Ce club est déjà le club principal de l'athlète.");
        }
        Club target = clubRepository.findById(targetClubId)
                .orElseThrow(() -> new NotFoundException("Club introuvable."));
        athlete.getAdditionalClubs().add(target);
        log.info("Athlète {} rattaché au club additionnel {}", athleteId, targetClubId);
        return AthleteResponse.from(athlete);
    }

    @Transactional
    public AthleteResponse removeClub(UUID clubId, UUID athleteId, UUID targetClubId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        athlete.getAdditionalClubs().removeIf(c -> c.getId().equals(targetClubId));
        return AthleteResponse.from(athlete);
    }

    @Transactional
    public AthleteResponse create(UUID clubId, AthleteRequest request, UUID creatorCoachId) {
        Club club = clubRepository.getReferenceById(clubId);
        Athlete athlete = new Athlete();
        athlete.setClub(club);
        athlete.setStatus(AthleteStatus.ACTIVE);
        applyClubDefaults(athlete, club);
        apply(athlete, request);
        athlete = athleteRepository.save(athlete);
        boolean privat = Boolean.TRUE.equals(request.privateAthlete());
        createReferentRelation(athlete, club, creatorCoachId, privat);
        if (athlete.getVma() != null || athlete.getHrMax() != null) {
            // Sans cela, les zones n'étaient calculées qu'à la première visite de l'écran « Zones » :
            // une séance planifiée avant partait sans allure, VMA saisie ou non.
            athleteRepository.flush();
            zoneValueSyncService.resync(clubId, athlete.getId());
        }
        log.info("Athlète créé {} (club={}, référent={}, privé={})", athlete.getId(), clubId, creatorCoachId, privat);
        // Nom et prénom seulement : le reste de la fiche (poids, seuils, blessures) est de la
        // donnée de santé, qui n'entre jamais dans un journal.
        audit.record(AdminAuditAction.ATHLETE_CREATED, AdminAuditTarget.ATHLETE,
                athlete.getId(), athleteLabel(athlete),
                privat ? "Athlète privé (hors club)" : "Club « " + club.getName() + " »");
        return AthleteResponse.from(athlete);
    }

    /**
     * Applique les bornes de domaines d'intensité par défaut du club au nouvel athlète. Posées
     * AVANT la requête : un coach qui renseigne des valeurs à la création garde les siennes.
     */
    private void applyClubDefaults(Athlete athlete, Club club) {
        if (club.getDefaultVcDomain1Pct() != null) {
            athlete.setVcDomain1Pct(club.getDefaultVcDomain1Pct());
        }
        if (club.getDefaultVcDomain2Pct() != null) {
            athlete.setVcDomain2Pct(club.getDefaultVcDomain2Pct());
        }
        if (club.getDefaultFcDomain1Pct() != null) {
            athlete.setFcDomain1Pct(club.getDefaultFcDomain1Pct());
        }
        if (club.getDefaultFcDomain2Pct() != null) {
            athlete.setFcDomain2Pct(club.getDefaultFcDomain2Pct());
        }
    }

    /**
     * Crée la relation référent (coach créateur ↔ athlète) qui rend l'athlète pilotable par le modèle
     * multi-coach. {@code privat} = athlète privé (relation sans club → invisible des autres coachs).
     * Idempotent : ne recrée pas si elle existe déjà.
     */
    private void createReferentRelation(Athlete athlete, Club club, UUID coachId, boolean privat) {
        if (coachId == null) {
            return; // sécurité : pas de référent identifiable → l'athlète reste sur le fallback club.
        }
        if (relationRepository.findByCoachIdAndAthleteIdAndActiveTrue(coachId, athlete.getId()).isPresent()) {
            return;
        }
        User coach = userRepository.findById(coachId).orElse(null);
        if (coach == null) {
            return;
        }
        com.coachrun.entity.CoachAthleteRelation rel = new com.coachrun.entity.CoachAthleteRelation();
        rel.setAthlete(athlete);
        rel.setCoach(coach);
        rel.setClub(privat ? null : club);   // null = privé (coaching hors club)
        rel.setReferent(true);
        rel.setActive(true);
        relationRepository.save(rel);
    }

    @Transactional
    public AthleteResponse update(UUID clubId, UUID athleteId, AthleteRequest request) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        boolean anchorsChanged = !Objects.equals(athlete.getVma(), request.vma())
                || !Objects.equals(athlete.getHrMax(), request.hrMax())
                || !Objects.equals(athlete.getHrRest(), request.hrRest());
        apply(athlete, request);
        if (anchorsChanged) {
            // La VMA et la FC max ancrent des zones (1500 m, échelle cardio) : les cibles doivent
            // suivre la modification de la métrique, comme pour les seuils et les records.
            athleteRepository.flush();
            zoneValueSyncService.resync(clubId, athleteId);
            upcomingTargetsService.refresh(clubId, athleteId);
        }
        return AthleteResponse.from(athlete);
    }

    @Transactional
    public void archive(UUID clubId, UUID athleteId) {
        archive(clubId, athleteId, null);
    }

    @Transactional
    public void archive(UUID clubId, UUID athleteId, UUID byUserId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        AthleteStatus previous = athlete.getStatus();
        athlete.setStatus(AthleteStatus.ARCHIVED);
        // Si la personne se connecte à l'application, archiver met fin à son coaching : elle est
        // prévenue, ses montres sont débranchées, et elle redevient libre de chercher un coach.
        coachingRelations.getObject().endOnArchive(byUserId, athlete);
        // Un athlète archivé disparaît des listes du coach sans que rien ne dise qui l'a retiré
        // ni quand. C'est la question qui se pose quand un athlète revient six mois plus tard.
        audit.record(AdminAuditAction.ATHLETE_ARCHIVED, AdminAuditTarget.ATHLETE,
                athleteId, athleteLabel(athlete), "Statut " + previous + " → ARCHIVED");
    }

    @Transactional
    public AthleteInvitationResponse invite(UUID clubId, UUID athleteId) {
        Athlete athlete = requireAthlete(clubId, athleteId);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = Instant.now().plus(INVITE_VALIDITY_DAYS, ChronoUnit.DAYS);

        athlete.setInviteToken(token);
        athlete.setInviteExpiresAt(expiresAt);
        String url = frontendUrl + "/invitation/" + token;
        // L'URL reste dans la réponse : secours si l'e-mail n'arrive pas, et seul canal possible
        // pour un athlète sans adresse connue (le coach la transmet lui-même).
        String clubName = athlete.getClub() != null ? athlete.getClub().getName() : "votre club";
        notificationService.notifyAthleteInvitation(
                athlete.getEmail(), athlete.getFirstName(), clubName, url);
        log.info("Invitation générée pour l'athlète {} (expire {}, e-mail={})",
                athleteId, expiresAt, athlete.getEmail() != null);
        // Le lien lui-même n'entre pas au journal : c'est un jeton d'accès au compte.
        audit.record(AdminAuditAction.ATHLETE_INVITED, AdminAuditTarget.ATHLETE,
                athleteId, athleteLabel(athlete),
                "Invitation valable " + INVITE_VALIDITY_DAYS + " jours, envoi e-mail "
                        + (athlete.getEmail() != null ? "oui" : "non"));
        return new AthleteInvitationResponse(url, expiresAt);
    }

    /** Libellé de cible pour le journal : de quoi reconnaître la personne, rien de plus. */
    private static String athleteLabel(Athlete athlete) {
        return (athlete.getFirstName() + " " + athlete.getLastName()).trim();
    }

    /** Lecture publique des infos d'invitation (page d'acceptation athlète). */
    public InvitationInfoResponse invitationInfo(String token) {
        Athlete athlete = athleteRepository.findByInviteToken(token)
                .filter(a -> a.getInviteExpiresAt() != null
                        && a.getInviteExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> new NotFoundException("Invitation invalide ou expirée."));
        return new InvitationInfoResponse(athlete.getFirstName(), athlete.getClub().getName(), athlete.getEmail());
    }

    private Athlete requireAthlete(UUID clubId, UUID athleteId) {
        return athleteRepository.findByIdAndClubMembership(athleteId, clubId)
                .orElseThrow(() -> new NotFoundException("Athlète introuvable."));
    }

    private void apply(Athlete athlete, AthleteRequest request) {
        athlete.setFirstName(request.firstName());
        athlete.setLastName(request.lastName());
        athlete.setEmail(StringUtils.hasText(request.email()) ? request.email().toLowerCase() : null);
        athlete.setBirthDate(request.birthDate());
        athlete.setSex(request.sex());
        athlete.setLevel(request.level());
        athlete.setHrMax(request.hrMax());
        athlete.setHrRest(request.hrRest());
        athlete.setVma(request.vma());
        athlete.setWeightKg(request.weightKg());
        // Notes médicales : donnée de l'article 9. Le consentement n'est exigé que pour en
        // *écrire* une — effacer le champ reste toujours possible, y compris après un retrait.
        if (StringUtils.hasText(request.medicalNotes())) {
            consentValidator.requireConsent(athlete, "une note médicale");
            athlete.setMedicalNotes(request.medicalNotes());
        } else {
            athlete.setMedicalNotes(null);
        }
        if (request.groupId() != null) {
            athlete.setGroup(groupRepository.findByIdAndClubId(request.groupId(), athlete.getClub().getId())
                    .orElseThrow(() -> new NotFoundException("Groupe introuvable.")));
        } else {
            athlete.setGroup(null);
        }
    }
}
