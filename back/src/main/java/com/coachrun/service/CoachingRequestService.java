package com.coachrun.service;

import com.coachrun.dto.request.CoachingRequestSubmission;
import com.coachrun.dto.response.CoachingRequestResponse;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.AthleteAccount;
import com.coachrun.entity.CoachAthleteRelation;
import com.coachrun.entity.CoachOffer;
import com.coachrun.entity.CoachProfile;
import com.coachrun.entity.Club;
import com.coachrun.entity.CoachingRequest;
import com.coachrun.entity.InviteLink;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.CoachingRequestStatus;
import com.coachrun.exception.ApiException;
import com.coachrun.exception.ConflictException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.CoachAthleteRelationRepository;
import com.coachrun.repository.CoachOfferRepository;
import com.coachrun.repository.CoachProfileRepository;
import com.coachrun.repository.AthleteAccountRepository;
import com.coachrun.repository.CoachingRequestRepository;
import com.coachrun.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * La mise en relation : demander, répondre, commencer à travailler.
 *
 * <h2>Ce que l'acceptation déclenche</h2>
 *
 * <p>C'est la charnière du produit, et elle est <b>atomique</b>. Une acceptation à moitié faite —
 * la demande passée à {@code ACCEPTED} mais la fiche jamais créée — laisserait un athlète persuadé
 * d'avoir un coach et un coach sans athlète, sans que rien ne signale l'écart. Dans une seule
 * transaction : la demande est tranchée, la fiche naît dans l'espace du coach, le compte de
 * l'athlète y est rattaché, la relation référente est posée <b>en privé</b>, et le consentement
 * santé est reporté.</p>
 *
 * <h2>Pourquoi la relation est privée</h2>
 *
 * <p>{@code club = null} sur la relation. Un athlète venu du hub a choisi <b>un coach</b>, pas une
 * organisation : dans un espace qui peut accueillir d'autres coachs, le rendre visible de tous
 * reviendrait à partager sans le lui demander ce qu'il a confié à une personne.</p>
 *
 * <h2>Le consentement, et pourquoi il voyage</h2>
 *
 * <p>Sans report du consentement santé du compte vers la fiche, {@code HealthDataConsentValidator}
 * refuserait la première mesure — et le coach découvrirait la règle en butant dessus, sur un
 * athlète qui a pourtant consenti à l'inscription.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CoachingRequestService {

    /** Aligné sur la validité d'une invitation athlète : deux semaines. */
    private static final int VALIDITY_DAYS = 14;

    /** Jours après le dépôt où l'on relance celui que la demande attend. */
    private static final int[] REMINDER_DAYS = {3, 10};

    /** Temps laissé au coach pour lire une réponse arrivée juste avant l'échéance. */
    private static final int ANSWER_GRACE_DAYS = 3;

    /** Demandes simultanément en attente. Au-delà, l'athlète arrose plutôt qu'il ne choisit. */
    private static final int MAX_PENDING = 5;

    /** Demandes sur 24 h. Le plafond glissant, contre l'envoi en rafale. */
    private static final int MAX_PER_DAY = 10;

    private final CoachingRequestRepository requestRepository;
    private final CoachProfileRepository profileRepository;
    private final CoachOfferRepository offerRepository;
    private final AthleteRepository athleteRepository;
    private final CoachAthleteRelationRepository relationRepository;
    private final UserRepository userRepository;
    private final AthleteAccountService accountService;
    private final AthleteAccountRepository accountRepository;
    private final NotificationService notificationService;
    private final ClockService clock;
    private final PersonalSpaceService personalSpace;
    private final AthleteCarryOverService carryOver;
    private final org.springframework.beans.factory.ObjectProvider<CoachingRelationService> coachingRelations;

    // ---------------------------------------------------------------- côté athlète

    /**
     * Envoie une demande à un coach.
     *
     * <p>Trois gardes, dans l'ordre où elles protègent quelqu'un : l'e-mail vérifié (le coach ne
     * doit pas recevoir de demande d'une adresse que personne ne contrôle), les plafonds (sa file
     * doit rester lisible), et l'unicité (une demande en attente à la fois par couple).</p>
     */
    @Transactional
    public CoachingRequestResponse submit(UUID userId, CoachingRequestSubmission submission,
                                          String ip, String userAgent) {
        AthleteAccount account = accountService.require(userId);
        User athleteUser = account.getUser();
        Optional<CoachAthleteRelation> current = currentRelation(athleteUser);
        if (current.isPresent() && !submission.switchCoach()) {
            throw new ConflictException("Vous êtes déjà suivi par " + current.get().getCoach().getFullName()
                    + ". Pour changer de coach, confirmez le changement : votre suivi actuel s'arrêtera "
                    + "si ce coach accepte.");
        }
        if (!athleteUser.isEmailVerified()) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Vérifiez votre adresse e-mail avant d'envoyer une demande : le coach doit "
                            + "pouvoir vous répondre.");
        }

        // Le filtre de visibilité est posé DANS la recherche, et pas seulement après : sans lui,
        // une fiche en brouillon, en attente ou suspendue se signalait par un 409 nommant son
        // coach, là où une fiche inexistante rendait 404. Un athlète qui devinait des slugs
        // distinguait donc l'existence et l'ÉTAT d'une fiche que la plateforme ne publie pas —
        // dont une fiche suspendue, c'est-à-dire une sanction. Même formulation que l'annuaire :
        // « pas publiée » et « n'existe pas » se répondent à l'identique.
        CoachProfile profile = profileRepository.findBySlug(submission.coachSlug())
                .filter(p -> p.getStatus().isVisible())
                .orElseThrow(() -> new NotFoundException("Ce coach n'existe pas ou n'est plus publié."));
        if (!profile.getStatus().acceptsRequests()) {
            // Reste le cas d'une fiche CLOSED : elle est publiquement consultable, son nom est
            // déjà lisible de tous, et dire « il ne prend personne en ce moment » est ici une
            // information utile plutôt qu'une fuite.
            throw new ConflictException(
                    profile.getCoach().getFullName() + " ne prend pas de nouveaux athlètes en ce moment.");
        }

        if (current.isPresent() && current.get().getCoach().getId().equals(profile.getCoach().getId())) {
            throw new ConflictException("Vous êtes déjà suivi par ce coach.");
        }

        Instant now = Instant.now();
        closeOverdue(now);

        if (requestRepository.existsByAthleteAccountIdAndCoachIdAndStatus(
                account.getId(), profile.getCoach().getId(), CoachingRequestStatus.PENDING)) {
            throw new ConflictException(
                    "Vous avez déjà une demande en attente auprès de ce coach. Laissez-lui le temps "
                            + "de vous répondre.");
        }
        if (requestRepository.countByAthleteAccountIdAndStatus(
                account.getId(), CoachingRequestStatus.PENDING) >= MAX_PENDING) {
            throw new ConflictException(
                    "Vous avez déjà " + MAX_PENDING + " demandes en attente. Attendez une réponse, "
                            + "ou retirez-en une avant d'en envoyer une autre.");
        }
        if (requestRepository.countByAthleteAccountIdAndCreatedAtAfter(
                account.getId(), now.minus(1, ChronoUnit.DAYS)) >= MAX_PER_DAY) {
            throw new ConflictException(
                    "Vous avez envoyé beaucoup de demandes aujourd'hui. Réessayez demain.");
        }

        CoachingRequest request = new CoachingRequest();
        request.setAthleteAccount(account);
        request.setCoach(profile.getCoach());
        request.setStatus(CoachingRequestStatus.PENDING);
        request.setMessage(submission.message().trim());
        request.setExpiresAt(now.plus(VALIDITY_DAYS, ChronoUnit.DAYS));
        request.setSwitchCoach(current.isPresent());
        request.setShareHistory(submission.sharesHistory());
        request.setIpAddress(truncate(ip, 64));
        request.setUserAgent(truncate(userAgent, 512));
        applyOffer(request, profile, submission.offerId());

        requestRepository.save(request);
        notificationService.notifyCoachingRequestReceived(profile.getCoach(), athleteName(request),
                request.getOfferLabel(), request.getOfferAmountCents(), request.getExpiresAt());
        log.info("Demande de coaching {} déposée (coach={})", request.getId(), profile.getCoach().getId());
        return render(request);
    }

    /**
     * Recopie la formule choisie, libellé et montant compris.
     *
     * <p>L'instantané, et pas seulement la clé : le coach peut changer sa grille, et l'accord
     * conclu doit rester lisible tel qu'il l'a été.</p>
     */
    private void applyOffer(CoachingRequest request, CoachProfile profile, UUID offerId) {
        if (offerId == null) {
            return;
        }
        CoachOffer offer = offerRepository.findByIdAndProfileId(offerId, profile.getId())
                .orElseThrow(() -> new NotFoundException("Cette formule n'existe pas chez ce coach."));
        request.setOffer(offer);
        request.setOfferLabel(offer.getName());
        request.setOfferAmountCents(offer.getAmountCents());
    }

    /**
     * Envoie la demande préparée à l'inscription, maintenant que l'e-mail est confirmé.
     *
     * <p>Appelée juste après la vérification de l'adresse, dans une transaction <b>à part</b> :
     * une demande qui ne peut pas partir ne doit pas défaire une vérification réussie.</p>
     *
     * <p>Elle passe par {@link #submit} et subit donc toutes ses gardes — fiche visible, coach qui
     * prend des athlètes, plafonds, unicité. Si l'une d'elles refuse (le coach a fermé sa fiche
     * entre-temps), le brouillon est abandonné : le rejouer à chaque visite ne le ferait pas
     * passer, et son texte reste lisible dans l'objectif du compte.</p>
     *
     * @return le nom du coach à qui la demande vient de partir, s'il y en avait une
     */
    @Transactional
    public Optional<String> sendPendingAfterVerification(UUID userId) {
        AthleteAccount account = accountRepository.findByUserId(userId).orElse(null);
        if (account == null || account.getPendingRequestCoachSlug() == null
                || !account.getUser().isEmailVerified()) {
            return Optional.empty();
        }
        String slug = account.getPendingRequestCoachSlug();
        String message = account.getPendingRequestMessage();
        account.setPendingRequestCoachSlug(null);
        account.setPendingRequestMessage(null);
        UUID offerId = account.getPendingRequestOfferId();
        account.setPendingRequestOfferId(null);
        try {
            CoachingRequestResponse sent = submit(userId,
                    new CoachingRequestSubmission(slug, offerId, message), null, null);
            return Optional.ofNullable(sent.coachName());
        } catch (ApiException e) {
            log.info("Demande préparée à l'inscription non envoyée (user={}, coach={}) : {}",
                    userId, slug, e.getMessage());
            return Optional.empty();
        }
    }

    // Écriture : la lecture fait d'abord expirer les demandes échues. En lecture seule,
    // PostgreSQL refuse l'UPDATE et la liste répondait 500 (H2, en test, ne le refuse pas).
    @Transactional
    public List<CoachingRequestResponse> myRequests(UUID userId) {
        AthleteAccount account = accountService.require(userId);
        // Filet : si l'envoi qui suit la vérification de l'e-mail n'a pas eu lieu (requête
        // interrompue), la demande préparée part à la première ouverture de cette liste.
        sendPendingAfterVerification(userId);
        closeOverdue(clock.instant());
        return requestRepository.findByAthleteAccountIdOrderByCreatedAtDesc(account.getId())
                .stream().map(this::render).toList();
    }

    /** L'athlète retire sa demande. Retirée n'est pas refusée : l'historique le distingue. */
    @Transactional
    public CoachingRequestResponse withdraw(UUID userId, UUID requestId) {
        CoachingRequest request = mineAsAthlete(userId, requestId);
        requireOpen(request);
        request.setStatus(CoachingRequestStatus.WITHDRAWN);
        request.setDecidedAt(Instant.now());
        return render(request);
    }

    /** L'unique réponse de l'athlète à l'unique question du coach. */
    @Transactional
    public CoachingRequestResponse answer(UUID userId, UUID requestId, String answer) {
        CoachingRequest request = mineAsAthlete(userId, requestId);
        requireOpen(request);
        if (!StringUtils.hasText(request.getCoachQuestion())) {
            throw new ConflictException("Le coach ne vous a pas posé de question.");
        }
        if (StringUtils.hasText(request.getAthleteAnswer())) {
            throw new ConflictException(
                    "Vous avez déjà répondu. La discussion se poursuivra dans la messagerie si le "
                            + "coach accepte votre demande.");
        }
        if (!StringUtils.hasText(answer)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La réponse ne peut pas être vide.");
        }
        request.setAthleteAnswer(answer.trim());
        // Une réponse donnée le treizième jour ne laissait qu'un jour au coach pour la lire.
        Instant grace = Instant.now().plus(ANSWER_GRACE_DAYS, ChronoUnit.DAYS);
        if (request.getExpiresAt().isBefore(grace)) {
            request.setExpiresAt(grace);
        }
        notificationService.notifyCoachingRequestAnswered(request.getCoach(), athleteName(request),
                request.getExpiresAt());
        return render(request);
    }

    // ---------------------------------------------------------------- côté coach

    // Écriture : la lecture fait d'abord expirer les demandes échues. En lecture seule,
    // PostgreSQL refuse l'UPDATE et la liste répondait 500 (H2, en test, ne le refuse pas).
    @Transactional
    public List<CoachingRequestResponse> received(UUID coachId) {
        closeOverdue(clock.instant());
        List<CoachingRequest> requests = requestRepository.findByCoachIdOrderByCreatedAtDesc(coachId);
        // Une fiche peut porter plusieurs demandes acceptées (l'athlète est parti puis revenu) :
        // seule la plus récente représente le suivi en cours, et seulement si la relation l'est.
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        String slug = profileRepository.findByCoachId(coachId).map(CoachProfile::getSlug).orElse(null);
        return requests.stream().map(r -> {
            Boolean active = null;
            if (r.getStatus() == CoachingRequestStatus.ACCEPTED) {
                UUID athleteId = r.getCreatedAthleteId();
                active = athleteId != null && seen.add(athleteId)
                        && relationRepository.findByCoachIdAndAthleteIdAndActiveTrue(coachId, athleteId)
                                .isPresent();
            }
            return CoachingRequestResponse.of(r, slug, clock.today(), active);
        }).toList();
    }

    public long pendingCount(UUID coachId) {
        return requestRepository.countAwaitingCoach(coachId, clock.instant());
    }

    /** L'unique question du coach avant de décider. */
    @Transactional
    public CoachingRequestResponse ask(UUID coachId, UUID requestId, String question) {
        CoachingRequest request = mineAsCoach(coachId, requestId);
        requireOpen(request);
        if (StringUtils.hasText(request.getCoachQuestion())) {
            throw new ConflictException(
                    "Vous avez déjà posé une question. Acceptez la demande pour poursuivre dans la "
                            + "messagerie.");
        }
        if (!StringUtils.hasText(question)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La question ne peut pas être vide.");
        }
        request.setCoachQuestion(question.trim());
        notificationService.notifyCoachingRequestQuestion(request.getAthleteAccount().getUser(),
                request.getCoach().getFullName(), request.getExpiresAt());
        return render(request);
    }

    @Transactional
    public CoachingRequestResponse decline(UUID coachId, UUID requestId, String reason) {
        CoachingRequest request = mineAsCoach(coachId, requestId);
        requireOpen(request);
        request.setStatus(CoachingRequestStatus.DECLINED);
        request.setDecidedAt(Instant.now());
        request.setDeclineReason(StringUtils.hasText(reason) ? reason.trim() : null);
        notificationService.notifyCoachingRequestDeclined(request.getAthleteAccount().getUser(),
                request.getCoach().getFullName(), request.getDeclineReason());
        log.info("Demande de coaching {} refusée", requestId);
        return render(request);
    }

    /**
     * Accepte : crée la fiche, la relation, et fait entrer l'athlète dans l'outil.
     *
     * <p>Tout ou rien. Les autres demandes en attente de cet athlète ne sont <b>pas</b> annulées :
     * il peut légitimement attendre deux réponses, et c'est à lui de retirer celles qui n'ont plus
     * d'objet — les fermer d'office déciderait à sa place.</p>
     */
    @Transactional
    public CoachingRequestResponse accept(UUID coachId, UUID requestId) {
        CoachingRequest request = mineAsCoach(coachId, requestId);
        requireOpen(request);

        User coach = request.getCoach();
        if (coach.getClub() == null) {
            // Impossible en pratique — tout coach ouvre un espace à l'inscription — mais la fiche
            // ne peut pas naître sans, et un NPE ici laisserait une demande à moitié acceptée.
            throw new ConflictException(
                    "Votre espace de travail est introuvable : contactez l'équipe avant d'accepter.");
        }

        AthleteAccount account = request.getAthleteAccount();
        // Accepter un athlète déjà suivi ailleurs remplaçait sa fiche courante sans clore la
        // relation précédente : deux coachs écrivaient sur deux fiches, et le premier n'en savait
        // rien. Tant que le changement de coach n'a pas son propre parcours, on refuse.
        if (currentRelation(account.getUser()).isPresent()) {
            if (!request.isSwitchCoach()) {
                throw new ConflictException("Cet athlète est suivi par un autre coach depuis sa demande. "
                        + "Il doit d'abord y mettre fin pour que vous puissiez l'accepter.");
            }
            // Il a demandé à changer : son suivi actuel s'arrête maintenant que vous acceptez.
            coachingRelations.getObject().endForSwitch(account.getUser(), coach.getFullName());
        }
        startCoaching(request);
        User athleteUser = account.getUser();
        notificationService.notifyCoachingRequestAccepted(athleteUser, coach.getFullName());
        log.info("Demande de coaching {} acceptée (athlète {} créé, relation {})",
                requestId, request.getCreatedAthleteId(), request.getCreatedRelationId());
        return render(request);
    }

    // ---------------------------------------------------------------- rappels et clôture

    /**
     * Relance, à trois puis dix jours, <b>celui que la demande attend</b> : le coach, ou l'athlète
     * quand une question est restée sans réponse. Relancer le coach dans ce second cas lui
     * demanderait une décision qu'il a justement suspendue.
     *
     * @return le nombre de rappels envoyés
     */
    @Transactional
    public int remindDue(Instant now) {
        int sent = 0;
        // Le dernier rappel d'abord : une demande de onze jours jamais relancée n'en reçoit qu'un.
        for (int stage = REMINDER_DAYS.length; stage >= 1; stage--) {
            Instant createdBefore = now.minus(REMINDER_DAYS[stage - 1], ChronoUnit.DAYS);
            for (UUID id : requestRepository.findDueForReminder(now, createdBefore, stage)) {
                if (requestRepository.claimReminder(id, stage) == 0) {
                    continue;
                }
                CoachingRequest r = requestRepository.findById(id).orElseThrow();
                boolean last = stage == REMINDER_DAYS.length;
                if (StringUtils.hasText(r.getCoachQuestion()) && !StringUtils.hasText(r.getAthleteAnswer())) {
                    notificationService.notifyCoachingRequestAthleteReminder(
                            r.getAthleteAccount().getUser(), r.getCoach().getFullName(), r.getExpiresAt());
                } else {
                    notificationService.notifyCoachingRequestCoachReminder(
                            r.getCoach(), athleteName(r), r.getExpiresAt(), last);
                }
                sent++;
            }
        }
        return sent;
    }

    /**
     * Clôt les demandes échues et prévient l'athlète : il attendait une réponse qui ne viendra plus.
     *
     * @return le nombre de demandes closes
     */
    @Transactional
    public int closeOverdue(Instant now) {
        int closed = 0;
        for (UUID id : requestRepository.findOverdueIds(now)) {
            if (requestRepository.expire(id, now) == 0) {
                continue;
            }
            CoachingRequest r = requestRepository.findById(id).orElseThrow();
            r.setStatus(CoachingRequestStatus.EXPIRED);
            notificationService.notifyCoachingRequestClosed(r.getAthleteAccount().getUser(),
                    r.getCoach().getFullName(), StringUtils.hasText(r.getCoachQuestion())
                            && !StringUtils.hasText(r.getAthleteAnswer()));
            closed++;
        }
        return closed;
    }

    private static String athleteName(CoachingRequest r) {
        AthleteAccount a = r.getAthleteAccount();
        return a.getFirstName() + " " + a.getLastName();
    }

    // ---------------------------------------------------------------- interne

    /**
     * Noue le coaching décrit par la demande : fiche dans l'espace du coach, relation référente,
     * compte rattaché, montres déplacées. Commun à l'acceptation par le coach et à l'entrée directe
     * par un lien d'invitation.
     */
    void startCoaching(CoachingRequest request) {
        User coach = request.getCoach();
        AthleteAccount account = request.getAthleteAccount();
        InviteLink link = request.getInviteLink();
        // L'espace du lien : un coach présent dans plusieurs clubs invite dans l'un d'eux.
        Club space = link != null ? link.getClub() : coach.getClub();
        User athleteUserNow = account.getUser();
        Athlete personalFiche = PersonalSpaceService.isPersonal(athleteUserNow.getAthlete())
                ? athleteUserNow.getAthlete() : null;
        // Un athlète qui revient chez un coach retrouve sa fiche d'avant, avec son historique, plutôt
        // qu'une fiche vierge à côté de l'ancienne.
        Athlete previous = athleteRepository
                .findFirstByAccountIdAndClubIdOrderByCreatedAtDesc(account.getId(), space.getId())
                .filter(a -> !PersonalSpaceService.isPersonal(a))
                .orElse(null);
        Athlete athlete = previous != null ? previous : new Athlete();
        athlete.setClub(space);
        athlete.setAccount(account);
        athlete.setFirstName(account.getFirstName());
        athlete.setLastName(account.getLastName());
        athlete.setEmail(account.getUser().getEmail());
        athlete.setBirthDate(account.getBirthDate());
        athlete.setSex(account.getSex());
        athlete.setLevel(account.getLevel());
        if (account.getDiscipline() != null) {
            athlete.setDiscipline(account.getDiscipline());
        }
        athlete.setStatus(AthleteStatus.ACTIVE);
        // Le consentement voyage avec la personne : sans lui, la première mesure serait refusée
        // par HealthDataConsentValidator, sur un athlète qui a pourtant consenti à l'inscription.
        athlete.setHealthDataConsentAt(account.getHealthDataConsentAt());
        if (link != null && link.getGroup() != null) {
            athlete.setGroup(link.getGroup());
        }
        athlete = athleteRepository.save(athlete);
        // Son profil le suit toujours : sans records ni seuils, le coach ne pourrait calculer
        // aucune zone.
        if (personalFiche != null) {
            carryOver.carryProfile(personalFiche, athlete);
        }
        // Son calendrier passé et ses sorties, s'il a choisi de les transmettre.
        if (request.isShareHistory() && personalFiche != null) {
            personalSpace.copyHistory(personalFiche, athlete);
        }

        CoachAthleteRelation relation = previous == null ? new CoachAthleteRelation()
                : relationRepository.findFirstByCoachIdAndAthleteId(coach.getId(), athlete.getId())
                        .orElseGet(CoachAthleteRelation::new);
        relation.reopen();
        relation.setAthlete(athlete);
        relation.setCoach(coach);
        // club = null : athlète PRIVÉ. Il a choisi un coach, pas une organisation. Seul un lien
        // d'invitation « club » le fait entrer dans le club lui-même.
        relation.setClub(link != null && link.isClubMembership() ? space : null);
        relation.setReferent(true);
        relation.setActive(true);
        relation = relationRepository.save(relation);

        // Le compte de l'athlète rejoint l'espace du coach : les fils de discussion en dépendent,
        // Conversation.club étant non nullable.
        User athleteUser = account.getUser();
        // Les montres branchées dans son espace personnel suivent : ses sorties doivent désormais
        // arriver chez son coach.
        if (PersonalSpaceService.isPersonal(athleteUser.getAthlete())) {
            personalSpace.moveDevices(athleteUser.getAthlete(), athlete);
        }
        athleteUser.setClub(space);
        athleteUser.setAthlete(athlete);

        request.setStatus(CoachingRequestStatus.ACCEPTED);
        request.setDecidedAt(Instant.now());
        request.setCreatedAthleteId(athlete.getId());
        request.setCreatedRelationId(relation.getId());

    }

    /** Le suivi en cours de la personne (relation référente active), s'il y en a un. */
    Optional<CoachAthleteRelation> currentRelation(User athleteUser) {
        Athlete current = athleteUser.getAthlete();
        if (current == null || PersonalSpaceService.isPersonal(current)) {
            return Optional.empty();
        }
        return relationRepository.findByAthleteIdAndReferentTrueAndActiveTrue(current.getId());
    }

    /** Refuse si la personne a encore une relation référente active. */
    void requireNoCurrentCoach(User athleteUser, String message) {
        Athlete current = athleteUser.getAthlete();
        if (current != null
                && relationRepository.findByAthleteIdAndReferentTrueAndActiveTrue(current.getId()).isPresent()) {
            throw new ConflictException(message);
        }
    }

    private CoachingRequest mineAsAthlete(UUID userId, UUID requestId) {
        AthleteAccount account = accountService.require(userId);
        return requestRepository.findByIdAndAthleteAccountId(requestId, account.getId())
                .orElseThrow(() -> new NotFoundException("Demande introuvable."));
    }

    private CoachingRequest mineAsCoach(UUID coachId, UUID requestId) {
        return requestRepository.findByIdAndCoachId(requestId, coachId)
                .orElseThrow(() -> new NotFoundException("Demande introuvable."));
    }

    /**
     * Refuse d'agir sur une demande déjà tranchée ou périmée.
     *
     * <p>Le message nomme l'état réel plutôt que de dire « impossible » : deux écrans ouverts côte
     * à côte suffisent à tomber ici, et l'utilisateur doit comprendre que ce n'est pas une panne.</p>
     */
    private void requireOpen(CoachingRequest request) {
        if (!request.getStatus().isOpen()) {
            throw new ConflictException(
                    "Cette demande est « " + request.getStatus().label() + " » : elle ne peut plus "
                            + "être modifiée.");
        }
        if (!request.getExpiresAt().isAfter(Instant.now())) {
            request.setStatus(CoachingRequestStatus.EXPIRED);
            throw new ConflictException("Cette demande a expiré, faute de réponse dans les "
                    + VALIDITY_DAYS + " jours.");
        }
    }

    private CoachingRequestResponse render(CoachingRequest r) {
        String slug = profileRepository.findByCoachId(r.getCoach().getId())
                .map(CoachProfile::getSlug).orElse(null);
        return CoachingRequestResponse.of(r, slug, clock.today());
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
