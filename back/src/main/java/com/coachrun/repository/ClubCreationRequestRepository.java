package com.coachrun.repository;

import com.coachrun.entity.ClubCreationRequest;
import com.coachrun.entity.enums.ClubRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ClubCreationRequestRepository extends JpaRepository<ClubCreationRequest, UUID> {

    /** File d'arbitrage, filtrable par statut. Paginée : elle grossit à chaque dépôt. */
    Page<ClubCreationRequest> findByStatusOrderByCreatedAtDesc(ClubRequestStatus status,
                                                               Pageable pageable);

    Page<ClubCreationRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    long countByStatus(ClubRequestStatus status);

    /**
     * La demande en attente d'une adresse donnée.
     *
     * <p>Sert à répondre « votre demande est déjà enregistrée » plutôt que d'empiler dix lignes
     * identiques : un candidat qui n'a pas de nouvelle renvoie le formulaire, c'est le
     * comportement normal.</p>
     */
    Optional<ClubCreationRequest> findFirstByEmailIgnoreCaseAndStatus(String email,
                                                                     ClubRequestStatus status);

    /** La demande la plus récente d'une adresse : rattache un e-mail reçu à sa demande. */
    Optional<ClubCreationRequest> findFirstByEmailIgnoreCaseOrderByCreatedAtDesc(String email);

    /** Recherche par nom, club ou adresse, pour ouvrir une conversation depuis la messagerie. */
    @org.springframework.data.jpa.repository.Query("""
            select r from ClubCreationRequest r
            where lower(r.email) like lower(concat('%', :q, '%'))
               or lower(r.fullName) like lower(concat('%', :q, '%'))
               or lower(r.clubName) like lower(concat('%', :q, '%'))
            order by r.createdAt desc
            """)
    java.util.List<ClubCreationRequest> searchForInbox(@org.springframework.data.repository.query.Param("q") String q,
                                                       Pageable pageable);
}
