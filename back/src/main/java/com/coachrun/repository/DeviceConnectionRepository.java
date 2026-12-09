package com.coachrun.repository;

import com.coachrun.entity.DeviceConnection;
import com.coachrun.entity.enums.DeviceProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeviceConnectionRepository extends JpaRepository<DeviceConnection, UUID> {

    Optional<DeviceConnection> findByAthleteIdAndProvider(UUID athleteId, DeviceProvider provider);

    java.util.List<DeviceConnection> findByAthleteId(UUID athleteId);

    /** Identifiants (athlète + club) des connexions d'un provider, pour la synchro planifiée. */
    @Query("""
            select c.athlete.id as athleteId, c.athlete.club.id as clubId
            from DeviceConnection c
            where c.provider = :provider and c.athlete.club is not null
            """)
    List<AthleteClubIds> findAthleteClubIdsByProvider(@Param("provider") DeviceProvider provider);

    /**
     * Athlètes locaux rattachés à un compte externe donné, pour router un événement entrant.
     *
     * <p>Une liste, pas un {@code Optional} : rien n'interdit à deux athlètes de cette instance
     * d'être liés au même compte Strava (un coach qui teste sur sa propre fiche, par exemple), et
     * une contrainte d'unicité n'existe que sur le couple (athlète, provider).</p>
     *
     * <p>On ne renvoie que des identifiants : l'événement est traité hors requête, où la relation
     * paresseuse vers l'athlète ne serait plus chargeable.</p>
     */
    @Query("""
            select c.athlete.id from DeviceConnection c
            where c.provider = :provider and c.providerAthleteId = :providerAthleteId
            """)
    List<UUID> findAthleteIdsByProviderAndProviderAthleteId(@Param("provider") DeviceProvider provider,
                                                            @Param("providerAthleteId") String providerAthleteId);

    /** Projection légère pour la synchro (évite de charger les entités/tokens). */
    interface AthleteClubIds {
        UUID getAthleteId();
        UUID getClubId();
    }

    long countByProvider(DeviceProvider provider);

    /** Connexions d'appareil d'un club : « la synchro Strava est-elle en place ici ? ». */
    @Query("select count(c) from DeviceConnection c where c.athlete.club.id = :clubId")
    long countByClub(@Param("clubId") UUID clubId);

    /**
     * Fournisseurs branchés par compte, pour la liste du back-office.
     *
     * <p>Un compte peut avoir plusieurs fiches (espace perso, un coach, un club) : on regarde la
     * fiche du compte <b>et</b> toutes celles de son compte athlète, sans quoi une montre branchée
     * depuis l'espace d'un coach passerait pour absente.</p>
     */
    @Query("""
            select distinct u.id as userId, c.provider as provider
            from User u left join u.athlete ua, DeviceConnection c join c.athlete a left join a.account acc
            where u.id in :userIds and (a = ua or acc.user = u)
            """)
    List<UserProvider> findProvidersByUserIds(@Param("userIds") java.util.Collection<UUID> userIds);

    /** Toutes les connexions d'un compte, toutes fiches confondues (voir ci-dessus). */
    @Query("""
            select c from User u left join u.athlete ua, DeviceConnection c join c.athlete a left join a.account acc
            where u.id = :userId and (a = ua or acc.user = u)
            order by c.createdAt
            """)
    List<DeviceConnection> findAllForUser(@Param("userId") UUID userId);

    interface UserProvider {
        UUID getUserId();
        DeviceProvider getProvider();
    }
}
