package com.coachrun.dto.response;

import com.coachrun.entity.Athlete;
import com.coachrun.entity.enums.AthleteLevel;
import com.coachrun.entity.enums.AthleteStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Ligne de la liste des athlètes.
 *
 * <p>{@code inviteExpiresAt} et {@code coachCount} sont <b>ajoutés</b> : une invitation en attente
 * sans sa date d'expiration ne dit pas s'il faut la relancer, et un athlète que personne ne suit
 * n'était repérable nulle part.</p>
 */
public record AdminAthleteResponse(
        UUID id,
        String firstName,
        String lastName,
        String email,
        UUID clubId,
        String clubName,
        AthleteLevel level,
        AthleteStatus status,
        boolean invitationPending,
        Instant createdAt,
        Instant inviteExpiresAt,
        /**
         * Coachs qui suivent réellement cet athlète — les relations actives
         * ({@code CoachAthleteRelation}), pas les rattachements additionnels de
         * {@code athlete_coaches}, qui ne disent rien de l'encadrement effectif.
         */
        int coachCount,
        /**
         * Nature de l'espace : {@code CLUB}, {@code SOLO} (coach indépendant) ou
         * {@code PERSONAL} (espace sans coach de l'athlète). Le nom d'un espace solo est celui de
         * son coach, ce qui le faisait passer pour un club au nom d'une personne.
         */
        String spaceKind,
        /**
         * Autres fiches du même compte athlète. Une personne a une fiche par espace où elle a
         * été suivie : sans ce chiffre, deux lignes au même e-mail passaient pour deux comptes.
         */
        int otherFiches) {

    public static AdminAthleteResponse from(Athlete a, int coachCount) {
        return from(a, coachCount, 0);
    }

    public static AdminAthleteResponse from(Athlete a, int coachCount, int otherFiches) {
        return new AdminAthleteResponse(
                a.getId(), a.getFirstName(), a.getLastName(), a.getEmail(),
                a.getClub().getId(), a.getClub().getName(),
                a.getLevel(), a.getStatus(), a.getInviteToken() != null, a.getCreatedAt(),
                a.getInviteExpiresAt(),
                coachCount,
                a.getClub().isPersonal() ? "PERSONAL" : a.getClub().isSoloPractice() ? "SOLO" : "CLUB",
                otherFiches);
    }
}
