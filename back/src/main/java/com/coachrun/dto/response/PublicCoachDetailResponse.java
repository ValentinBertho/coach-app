package com.coachrun.dto.response;

import com.coachrun.dto.CoachLinks;
import com.coachrun.entity.CoachProfile;
import com.coachrun.entity.enums.AthleteLevel;
import com.coachrun.entity.enums.CoachSpecialty;
import com.coachrun.entity.enums.Discipline;

import java.util.List;
import java.util.Set;

/**
 * La fiche publique d'un coach, telle qu'un visiteur la lit.
 *
 * <p>Mêmes retenues que pour la liste : aucune coordonnée, aucun identifiant technique. Le slug
 * suffit à composer l'adresse, et la demande de coaching se pose depuis cette page.</p>
 *
 * <p>Les diplômes sont rendus <b>tels que déclarés</b>, et l'objet le dit : {@code certificationsDeclared}
 * n'est pas un drapeau de configuration mais un rappel, transporté avec la donnée, que la
 * plateforme ne s'en porte pas garante. Un champ qu'on lit à côté de la valeur a plus de chances
 * d'être affiché qu'une règle écrite dans une documentation.</p>
 */
public record PublicCoachDetailResponse(
        String slug,
        String name,
        String headline,
        String bio,
        Set<Discipline> disciplines,
        Set<CoachSpecialty> specialties,
        List<String> specialtyLabels,
        Set<AthleteLevel> levels,
        Set<String> languages,
        String city,
        String country,
        boolean remote,
        boolean inPerson,
        Integer experienceYears,
        Integer capacityMax,
        String photoUrl,
        /** Délai médian de réponse, en heures. {@code null} si l'échantillon est trop mince. */
        Integer medianResponseHours,
        /**
         * Part des demandes auxquelles ce coach a répondu, en pourcentage.
         *
         * <p>C'est ici que pèse le silence : une demande laissée expirer compte au dénominateur et
         * pas au numérateur. Un coach qui répond vite mais laisse filer une demande sur deux le
         * montre — ce qu'un délai médian seul cacherait.</p>
         */
        Integer responseRatePercent,
        boolean acceptingAthletes,
        List<CoachCertificationResponse> certifications,
        /** Toujours vrai : les diplômes sont déclaratifs, et l'écran doit le dire. */
        boolean certificationsDeclared,
        List<CoachOfferResponse> offers,
        /** Site et réseaux : sur la fiche seulement, jamais dans la liste de résultats. */
        CoachLinks links,
        /** Les mots d'athlètes que le coach a choisi de publier (sans note, sans étoiles). */
        List<com.coachrun.service.CoachTestimonialService.Published> testimonials,
        /** La séance dessinée en couverture ; {@code null} quand il n'y a rien à montrer. */
        SignatureSessionResponse signatureSession) {

    public static PublicCoachDetailResponse of(CoachProfile p,
                                               String photoUrl,
                                               Integer responseRatePercent,
                                               List<CoachCertificationResponse> certifications,
                                               List<CoachOfferResponse> offers,
                                               List<com.coachrun.service.CoachTestimonialService.Published> testimonials,
                                               SignatureSessionResponse signatureSession) {
        return new PublicCoachDetailResponse(
                p.getSlug(),
                p.getCoach() != null ? p.getCoach().getFullName() : null,
                p.getHeadline(),
                p.getBio(),
                p.getDisciplines(),
                p.getSpecialties(),
                p.getSpecialties().stream().map(CoachSpecialty::label).sorted().toList(),
                p.getLevels(),
                p.getLanguages(),
                p.getCity(),
                p.getCountry(),
                p.isRemote(),
                p.isInPerson(),
                p.getExperienceYears(),
                p.getCapacityMax(),
                photoUrl,
                p.getMedianResponseHours(),
                responseRatePercent,
                p.getStatus().acceptsRequests(),
                certifications,
                true,
                offers,
                CoachLinks.of(p),
                testimonials,
                signatureSession);
    }
}
