package com.coachrun.repository;

import com.coachrun.entity.CoachingRequest;
import com.coachrun.entity.enums.CoachingRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CoachingRequestRepository extends JpaRepository<CoachingRequest, UUID> {

    List<CoachingRequest> findByAthleteAccountIdOrderByCreatedAtDesc(UUID athleteAccountId);

    List<CoachingRequest> findByCoachIdOrderByCreatedAtDesc(UUID coachId);

    Optional<CoachingRequest> findByIdAndAthleteAccountId(UUID id, UUID athleteAccountId);

    Optional<CoachingRequest> findByIdAndCoachId(UUID id, UUID coachId);

    /**
     * Une demande en attente existe-t-elle déjà pour ce couple ?
     *
     * <p>C'est la garde contre l'insistance : sans elle, un athlète pressé remplit la file d'un
     * coach de trente lignes identiques, et cette file devient inutilisable — donc ignorée.</p>
     */
    boolean existsByAthleteAccountIdAndCoachIdAndStatus(
            UUID athleteAccountId, UUID coachId, CoachingRequestStatus status);

    /** Combien de demandes cet athlète a-t-il en attente ? Le plafond global anti-spam. */
    Optional<CoachingRequest> findFirstByAthleteAccountIdAndCoachIdAndStatus(
            UUID athleteAccountId, UUID coachId, CoachingRequestStatus status);

    long countByAthleteAccountIdAndStatus(UUID athleteAccountId, CoachingRequestStatus status);

    /** Combien en a-t-il envoyées depuis telle date ? Le plafond glissant. */
    long countByAthleteAccountIdAndCreatedAtAfter(UUID athleteAccountId, Instant since);

    /**
     * Les demandes qui attendent une décision de ce coach : la pastille de sa file. Celles où il a
     * posé une question encore sans réponse n'en font pas partie, il n'a rien à y faire.
     */
    @Query("""
            select count(r) from CoachingRequest r
             where r.coach.id = :coachId
               and r.status = com.coachrun.entity.enums.CoachingRequestStatus.PENDING
               and r.expiresAt > :now
               and (r.coachQuestion is null or r.athleteAnswer is not null)
            """)
    long countAwaitingCoach(@Param("coachId") UUID coachId, @Param("now") Instant now);

    /**
     * Les demandes <b>tranchées</b> d'un coach, pour mesurer sa réactivité.
     *
     * <p>Acceptées et refusées seulement : un retrait par l'athlète ou une expiration ne disent
     * rien du coach — la première n'est pas de son fait, la seconde est justement l'absence de
     * réponse qu'on mesure ailleurs.</p>
     */
    @Query("""
            select r from CoachingRequest r
             where r.coach.id = :coachId
               and r.decidedAt is not null
               and r.status in (com.coachrun.entity.enums.CoachingRequestStatus.ACCEPTED,
                                com.coachrun.entity.enums.CoachingRequestStatus.DECLINED)
            """)
    List<CoachingRequest> findDecidedByCoach(@Param("coachId") UUID coachId);

    /**
     * Le dénominateur du taux de réponse : les demandes closes <b>que le coach pouvait trancher</b>.
     *
     * <p>Les expirations comptent — c'est tout l'intérêt, un silence doit peser quelque part. Les
     * retraits, non : l'athlète a repris sa demande, et rien ne dit que le coach n'allait pas
     * répondre. Les compter aurait fait baisser le taux d'un coach pour un geste qui n'est pas le
     * sien, sur une vitrine publique.</p>
     */
    @Query("""
            select count(r) from CoachingRequest r
             where r.coach.id = :coachId
               and r.status in (com.coachrun.entity.enums.CoachingRequestStatus.ACCEPTED,
                                com.coachrun.entity.enums.CoachingRequestStatus.DECLINED,
                                com.coachrun.entity.enums.CoachingRequestStatus.EXPIRED)
            """)
    long countAnswerableByCoach(@Param("coachId") UUID coachId);

    /** Les coachs ayant reçu au moins une demande : le balayage nocturne n'a pas à tous les lire. */
    @Query("select distinct r.coach.id from CoachingRequest r")
    List<UUID> findCoachIdsWithRequests();

    /** Les demandes échues, encore ouvertes : à clore une par une, l'athlète étant prévenu. */
    @Query("""
            select r.id from CoachingRequest r
             where r.status = com.coachrun.entity.enums.CoachingRequestStatus.PENDING
               and r.expiresAt < :now
            """)
    List<UUID> findOverdueIds(@Param("now") Instant now);

    /** Les demandes ouvertes déposées avant {@code createdBefore} et relancées moins de {@code stage} fois. */
    @Query("""
            select r.id from CoachingRequest r
             where r.status = com.coachrun.entity.enums.CoachingRequestStatus.PENDING
               and r.expiresAt > :now
               and r.createdAt < :createdBefore
               and r.remindersSent < :stage
            """)
    List<UUID> findDueForReminder(@Param("now") Instant now,
                                  @Param("createdBefore") Instant createdBefore,
                                  @Param("stage") int stage);

    /** Réserve le rappel : rend 1 à un seul appelant, qui est alors seul à écrire. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CoachingRequest r set r.remindersSent = :stage
             where r.id = :id and r.remindersSent < :stage
               and r.status = com.coachrun.entity.enums.CoachingRequestStatus.PENDING
            """)
    int claimReminder(@Param("id") UUID id, @Param("stage") int stage);

    /**
     * Périme une demande que personne n'a tranchée dans le délai.
     *
     * <p>Rend 1 au seul appelant qui l'a fait passer à EXPIRED : deux lectures simultanées ne
     * préviennent pas l'athlète deux fois. Une écriture plutôt qu'un statut calculé à la lecture : l'état doit être le même
     * pour tout le monde, et une demande « périmée à l'affichage mais PENDING en base » finirait
     * par être acceptée depuis un écran qui n'avait pas rafraîchi.</p>
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            update CoachingRequest r
               set r.status = com.coachrun.entity.enums.CoachingRequestStatus.EXPIRED
             where r.status = com.coachrun.entity.enums.CoachingRequestStatus.PENDING
               and r.id = :id
               and r.expiresAt < :now
            """)
    int expire(@Param("id") UUID id, @Param("now") Instant now);
}
