package com.coachrun.repository;

import com.coachrun.entity.Athlete;
import com.coachrun.entity.enums.AthleteStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AthleteRepository extends JpaRepository<Athlete, UUID> {

    /**
     * Les fiches rattachées à ce compte athlète — y compris celles d'une relation terminée.
     *
     * <p>{@code athletes.athlete_account_id} survit au détachement : c'est ce lien qui permet à
     * quelqu'un qui a quitté son coach de relire le fil qu'il a lui-même alimenté, alors que
     * {@code user.athlete} a été remis à nul.</p>
     */
    java.util.List<Athlete> findByAccountId(java.util.UUID accountId);

    /** Nombre de fiches par compte athlète, pour une page de liste (une requête, pas N). */
    @Query("""
            select a.account.id, count(a) from Athlete a
            where a.account.id in :accountIds
            group by a.account.id
            """)
    java.util.List<Object[]> countByAccountIds(@Param("accountIds") java.util.Collection<java.util.UUID> accountIds);


    /** Scoping tenant systématique (anti-IDOR) : jamais de findById nu. Club principal uniquement. */
    Optional<Athlete> findByIdAndClubId(UUID id, UUID clubId);

    /** Athlètes rattachés à un modèle de zones (le jeu porte déjà son club : scoping assuré). */
    java.util.List<Athlete> findByZoneSetId(UUID zoneSetId);

    /**
     * Scoping tenant aligné sur le modèle multi-club : l'athlète appartient au club soit comme
     * club principal, soit comme club additionnel — cohérent avec {@link #search}. À utiliser pour
     * tout accès athlète scopé par club (l'autorisation fine reste portée par
     * {@code @athleteAccessValidator}). Évite les faux 404 sur les athlètes multi-clubs.
     */
    @Query("""
            select distinct a from Athlete a
            left join a.additionalClubs ac
            where a.id = :athleteId and (a.club.id = :clubId or ac.id = :clubId)
            """)
    Optional<Athlete> findByIdAndClubMembership(@Param("athleteId") UUID athleteId,
                                                @Param("clubId") UUID clubId);

    Optional<Athlete> findByInviteToken(String inviteToken);

    /** Vrai si le coach est explicitement assigné à l'athlète (ManyToMany athlete_coaches). */
    boolean existsByIdAndCoaches_Id(UUID athleteId, UUID coachId);

    @Query(value = """
            select distinct a from Athlete a
            left join a.additionalClubs ac
            where (a.club.id = :clubId or ac.id = :clubId)
              and (:status is null or a.status = :status)
              and (:groupId is null or a.group.id = :groupId)
              and (lower(a.firstName) like lower(concat('%', :q, '%'))
                   or lower(a.lastName) like lower(concat('%', :q, '%')))
              and (:follow = 'ALL'
                   or (:follow = 'ENDED' and exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))
                   or (:follow = 'FOLLOWED' and not (exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))))
            """,
            countQuery = """
            select count(distinct a) from Athlete a
            left join a.additionalClubs ac
            where (a.club.id = :clubId or ac.id = :clubId)
              and (:status is null or a.status = :status)
              and (:groupId is null or a.group.id = :groupId)
              and (lower(a.firstName) like lower(concat('%', :q, '%'))
                   or lower(a.lastName) like lower(concat('%', :q, '%')))
              and (:follow = 'ALL'
                   or (:follow = 'ENDED' and exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))
                   or (:follow = 'FOLLOWED' and not (exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))))
            """)
    Page<Athlete> search(@Param("clubId") UUID clubId,
                         @Param("status") AthleteStatus status,
                         @Param("groupId") UUID groupId,
                         @Param("q") String q,
                         @Param("follow") String follow,
                         Pageable pageable);

    /**
     * La même recherche, <b>privée à son référent</b> pour les athlètes qui le sont.
     *
     * <h2>Ce que cette requête répare</h2>
     *
     * <p>Un athlète venu du hub est créé privé — {@code coach_athlete_relations.club_id IS NULL} —
     * et {@code AthleteAccessValidator} tient cette promesse sur sa fiche. La <b>liste</b>, elle,
     * ne la connaissait pas : elle ne filtrait que par club. Les collègues du coach choisi
     * voyaient donc le nom, le niveau et le groupe de quelqu'un qui, sur une place de marché
     * publique, avait choisi une personne nommée et n'avait jamais entendu parler d'eux.</p>
     *
     * <p>Avant le hub, un athlète privé était saisi par un coach <em>dans</em> le club, et sa
     * visibilité entre collègues allait de soi. C'est d'où ils viennent qui a changé, pas le
     * code.</p>
     *
     * <p>Deux méthodes plutôt qu'un drapeau booléen dans la requête : un paramètre qui
     * n'apparaîtrait qu'en face d'un littéral — {@code :includePrivate = true} — laisse PostgreSQL
     * sans moyen d'en déduire le type et fait échouer la requête (SQLSTATE 42P18), défaut que
     * {@code AdminAuditOnPostgresTest} documente déjà pour l'écran d'audit. Ici {@code :viewerId}
     * apparaît en face d'une colonne, donc son type se déduit.</p>
     */
    @Query(value = """
            select distinct a from Athlete a
            left join a.additionalClubs ac
            where (a.club.id = :clubId or ac.id = :clubId)
              and (:status is null or a.status = :status)
              and (:groupId is null or a.group.id = :groupId)
              and (lower(a.firstName) like lower(concat('%', :q, '%'))
                   or lower(a.lastName) like lower(concat('%', :q, '%')))
              and (not exists (select 1 from CoachAthleteRelation p
                                where p.athlete = a and p.referent = true and p.active = true
                                  and p.club is null)
                   or exists (select 1 from CoachAthleteRelation m
                               where m.athlete = a and m.referent = true and m.active = true
                                 and m.coach.id = :viewerId))
              and (:follow = 'ALL'
                   or (:follow = 'ENDED' and exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))
                   or (:follow = 'FOLLOWED' and not (exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))))
              and (not (exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))
                   or exists (select 1 from CoachAthleteRelation o
                               where o.athlete = a and o.referent = true and o.coach.id = :viewerId))
            """,
            countQuery = """
            select count(distinct a) from Athlete a
            left join a.additionalClubs ac
            where (a.club.id = :clubId or ac.id = :clubId)
              and (:status is null or a.status = :status)
              and (:groupId is null or a.group.id = :groupId)
              and (lower(a.firstName) like lower(concat('%', :q, '%'))
                   or lower(a.lastName) like lower(concat('%', :q, '%')))
              and (not exists (select 1 from CoachAthleteRelation p
                                where p.athlete = a and p.referent = true and p.active = true
                                  and p.club is null)
                   or exists (select 1 from CoachAthleteRelation m
                               where m.athlete = a and m.referent = true and m.active = true
                                 and m.coach.id = :viewerId))
              and (:follow = 'ALL'
                   or (:follow = 'ENDED' and exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))
                   or (:follow = 'FOLLOWED' and not (exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))))
              and (not (exists (select 1 from CoachAthleteRelation e where e.athlete = a and e.referent = true)
                   and not exists (select 1 from CoachAthleteRelation x
                                   where x.athlete = a and x.referent = true and x.active = true))
                   or exists (select 1 from CoachAthleteRelation o
                               where o.athlete = a and o.referent = true and o.coach.id = :viewerId))
            """)
    Page<Athlete> searchVisibleTo(@Param("clubId") UUID clubId,
                                  @Param("status") AthleteStatus status,
                                  @Param("groupId") UUID groupId,
                                  @Param("q") String q,
                                  @Param("viewerId") UUID viewerId,
                                  @Param("follow") String follow,
                                  Pageable pageable);

    /** Athlètes rattachés à un coach (modèle multi-club : « mes athlètes » transverse aux clubs). */
    @Query("""
            select distinct a from Athlete a join a.coaches co
            where co.id = :coachId
              and (lower(a.firstName) like lower(concat('%', :q, '%'))
                   or lower(a.lastName) like lower(concat('%', :q, '%')))
            """)
    Page<Athlete> searchByCoach(@Param("coachId") UUID coachId,
                                @Param("q") String q,
                                Pageable pageable);

    long countByGroupId(UUID groupId);

    /**
     * Membres <b>actifs</b> d'un groupe : ceux que le calendrier de groupe affiche et à qui une
     * séance « tout le groupe » est donnée. Compter les archivés annonçait « Marathon (4) » sur
     * une grille de deux lignes.
     */
    long countByGroupIdAndStatus(UUID groupId, com.coachrun.entity.enums.AthleteStatus status);

    /** Athlètes actifs d'un groupe (scopé club) — pour l'application en masse d'un plan/mésocycle. */
    @Query("""
            select a from Athlete a
            where a.group.id = :groupId and a.club.id = :clubId and a.status = :status
            order by a.lastName asc
            """)
    java.util.List<Athlete> findActiveByGroup(@Param("groupId") UUID groupId,
                                              @Param("clubId") UUID clubId,
                                              @Param("status") AthleteStatus status);

    java.util.List<Athlete> findByClubIdOrderByLastNameAsc(UUID clubId);

    /**
     * Les athlètes d'un club, <b>club additionnel compris</b>.
     *
     * <p>Contrepartie de {@link #findByIdAndClubMembership} et de la recherche paginée, qui
     * acceptent toutes deux le rattachement additionnel. {@code findByClubIdOrderByLastNameAsc}, lui,
     * ne regarde que le club principal — si bien qu'un athlète rattaché à un second club apparaissait
     * dans la <b>liste</b> de ce club mais pas dans son <b>tableau de bord</b>, ni dans ses alertes,
     * ni dans son bilan hebdomadaire. Le défaut dormait tant que rien ne permettait de créer cette
     * situation depuis l'interface ; le sélecteur de club la rend atteignable.</p>
     */
    @Query("""
            select distinct a from Athlete a
            left join a.additionalClubs ac
            where a.club.id = :clubId or ac.id = :clubId
            order by a.lastName asc
            """)
    java.util.List<Athlete> findByClubMembershipOrderByLastNameAsc(@Param("clubId") UUID clubId);

    // --- Admin (cross-club) ---
    /**
     * L'adresse entre dans la recherche : un ticket de support arrive presque toujours avec une
     * adresse e-mail, jamais avec l'orthographe exacte du nom.
     *
     * <p>La fiche d'espace personnel n'apparaît que si l'athlète n'est suivi nulle part ailleurs :
     * sinon elle doublait sa fiche chez son coach avec la mention « aucun coach ». Un athlète sans
     * coach reste visible, par cette fiche-là.</p>
     */
    @Query("""
            select a from Athlete a
            where (:clubId is null or a.club.id = :clubId)
              and (a.club.personal = false or a.account is null or not exists (
                    select b.id from Athlete b
                     where b.account = a.account and b.club.personal = false
                       and b.status = com.coachrun.entity.enums.AthleteStatus.ACTIVE))
              and (:status is null or a.status = :status)
              and (lower(a.firstName) like lower(concat('%', :q, '%'))
                   or lower(a.lastName) like lower(concat('%', :q, '%'))
                   or lower(coalesce(a.email, '')) like lower(concat('%', :q, '%')))
            """)
    Page<Athlete> searchAdmin(@Param("clubId") UUID clubId,
                              @Param("status") AthleteStatus status,
                              @Param("q") String q,
                              Pageable pageable);

    Page<Athlete> findByInviteTokenIsNotNull(Pageable pageable);

    long countByInviteTokenIsNotNull();

    long countByClubIdAndStatus(UUID clubId, AthleteStatus status);

    long countByClubIdAndInviteTokenIsNotNull(UUID clubId);

    long countByStatus(AthleteStatus status);

    long countByCreatedAtAfter(java.time.Instant since);

    /** Invitations athlète encore valides mais qui expirent bientôt : signal du pilotage. */
    @Query("""
            select count(a) from Athlete a
            where a.inviteToken is not null
              and a.inviteExpiresAt is not null
              and a.inviteExpiresAt between :now and :horizon
            """)
    long countInvitationsExpiringBefore(@Param("now") java.time.Instant now,
                                        @Param("horizon") java.time.Instant horizon);

    /** Invitations déjà périmées : elles ne mènent plus nulle part et doivent être renvoyées. */
    @Query("""
            select count(a) from Athlete a
            where a.inviteToken is not null
              and a.inviteExpiresAt is not null
              and a.inviteExpiresAt < :now
            """)
    long countExpiredInvitations(@Param("now") java.time.Instant now);

    /** Recherche libre bornée, pour la recherche globale du back-office. */
    @Query("""
            select a from Athlete a
            where lower(a.firstName) like lower(concat('%', :q, '%'))
               or lower(a.lastName) like lower(concat('%', :q, '%'))
               or lower(coalesce(a.email, '')) like lower(concat('%', :q, '%'))
            order by a.lastName, a.firstName
            """)
    java.util.List<Athlete> quickSearch(@Param("q") String q, Pageable pageable);

    long countByClubId(UUID clubId);

    /** Athlètes suivis par un coach : « combien de personnes ce compte encadre-t-il ? ». */
    @Query("select count(a) from Athlete a join a.coaches c where c.id = :coachId")
    long countByCoachId(@Param("coachId") UUID coachId);

    /**
     * Suppression par requête : la base emporte les lignes filles (ON DELETE CASCADE).
     * Un {@code delete(entity)} échoue sous Hibernate 6.6 dès qu'une entité chargée dans la même
     * transaction pointe encore vers la ligne supprimée (TransientObjectException). Les
     * modifications en attente sont écrites avant, et la session est vidée après.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Athlete e where e.id = :id")
    int hardDelete(@Param("id") UUID id);

    /** La fiche personnelle d'un compte athlète : celle de son espace à lui. */
    java.util.Optional<Athlete> findFirstByAccountIdAndClubPersonalTrue(UUID accountId);

    /** L'ancienne fiche d'une personne dans un espace : elle est reprise si elle y revient. */
    java.util.Optional<Athlete> findFirstByAccountIdAndClubIdOrderByCreatedAtDesc(UUID accountId, UUID clubId);

    /** Fiches suivies par un coach : les fiches d'espace personnel ne comptent pas comme athlètes. */
    long countByClubPersonalFalse();

    long countByStatusAndClubPersonalFalse(AthleteStatus status);

    long countByCreatedAtAfterAndClubPersonalFalse(java.time.Instant since);
}
