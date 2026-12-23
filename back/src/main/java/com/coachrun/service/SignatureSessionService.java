package com.coachrun.service;

import com.coachrun.dto.request.SignatureSettingsRequest;
import com.coachrun.dto.request.WorkoutStepRequest;
import com.coachrun.dto.response.SignatureSessionResponse;
import com.coachrun.dto.response.SignatureSettingsResponse;
import com.coachrun.dto.session.SessionStructure;
import com.coachrun.entity.Club;
import com.coachrun.entity.CoachProfile;
import com.coachrun.entity.WorkoutTemplate;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.WorkoutTemplateRepository;
import com.coachrun.util.SwallowedError;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;

/**
 * La séance signature : celle que la page publique d'un coach dessine en couverture.
 *
 * <h2>Laquelle</h2>
 *
 * <p>Celle que le coach a choisie ; à défaut, celle qu'il pose le plus souvent parmi les séances
 * qui ont du relief. Un footing est presque toujours le plus donné, et son dessin est un
 * rectangle. Tant qu'aucune séance n'a servi, la page n'en montre pas : les modèles fournis à
 * l'ouverture d'un espace sont les mêmes pour tous, et les afficher ferait passer la séance de
 * Darilab pour celle du coach.</p>
 *
 * <h2>Ce qui est publié</h2>
 *
 * <p>La forme et les efforts, jamais les notes ni les allures. Le <b>nom</b> de la bibliothèque
 * n'est repris que si le coach a choisi la séance lui-même : un nom de travail peut porter celui
 * d'un athlète.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SignatureSessionService {

    private final WorkoutTemplateRepository templates;
    private final ObjectMapper objectMapper;

    /** La séance à dessiner pour cette fiche, ou {@code null} s'il n'y a rien à montrer. */
    public SignatureSessionResponse forProfile(CoachProfile p) {
        Club club = p.getCoach() == null ? null : p.getCoach().getClub();
        if (p.isSignatureHidden() || club == null) {
            return null;
        }
        if (p.getSignatureTemplateId() != null) {
            // Cherchée dans l'espace actuel du coach : la séance d'un club quitté reste au club.
            Optional<SignatureSessionResponse> chosen = templates
                    .findByIdAndClubId(p.getSignatureTemplateId(), club.getId())
                    .flatMap(t -> Optional.of(shape(t)).filter(SessionShape::drawable)
                            .map(s -> response(t.getName(), null, p.getSignatureNote(), s)));
            if (chosen.isPresent()) {
                return chosen.get();
            }
        }
        return mostGiven(p, club);
    }

    /** La séance que la page montre quand le coach n'en a choisi aucune. */
    private SignatureSessionResponse mostGiven(CoachProfile p, Club club) {
        List<SessionShape> given = templates
                .findTop40ByClubIdAndArchivedFalseOrderByUseCountDescNameAsc(club.getId()).stream()
                .filter(t -> t.getUseCount() > 0)
                .map(this::shape)
                .filter(s -> s.drawable() && !s.efforts().isEmpty())
                .toList();
        Optional<SessionShape> withRelief = given.stream().filter(SessionShape::hasRelief).findFirst();
        SessionShape shape = withRelief.or(() -> given.stream().findFirst()).orElse(null);
        if (shape == null) {
            return null;
        }
        // Le compteur d'usage est celui de l'espace : dans un club, il additionne tous les coachs.
        String caption = !club.isSoloPractice() ? "Une séance de sa bibliothèque"
                : "La séance que " + firstName(p) + " donne le plus souvent"
                        + (withRelief.isPresent() ? ", hors footings" : "");
        return response(shape.efforts(), caption, null, shape);
    }

    public SignatureSettingsResponse settings(CoachProfile p) {
        Club club = p.getCoach().getClub();
        List<SignatureSettingsResponse.Choice> choices = club == null ? List.of() : templates
                .findTop40ByClubIdAndArchivedFalseOrderByUseCountDescNameAsc(club.getId()).stream()
                .map(t -> new Shaped(t, shape(t)))
                .filter(s -> s.shape().drawable())
                .map(s -> new SignatureSettingsResponse.Choice(s.template().getId(), s.template().getName(),
                        s.template().getUseCount(), s.shape().durationS(), s.shape().segments()))
                .toList();
        return new SignatureSettingsResponse(p.isSignatureHidden(), p.getSignatureTemplateId(),
                p.getSignatureNote(), club == null ? null : mostGiven(p, club), choices);
    }

    /** Écrit le choix sur la fiche. L'appelant a vérifié qu'elle est modifiable. */
    @Transactional
    public void apply(CoachProfile p, SignatureSettingsRequest r) {
        if (r.templateId() != null) {
            Club club = p.getCoach().getClub();
            if (club == null || templates.findByIdAndClubId(r.templateId(), club.getId()).isEmpty()) {
                throw new NotFoundException("Cette séance n'est pas dans votre bibliothèque.");
            }
        }
        p.setSignatureTemplateId(r.templateId());
        p.setSignatureNote(StringUtils.hasText(r.note()) ? r.note().trim() : null);
        p.setSignatureHidden(r.hidden());
    }

    private record Shaped(WorkoutTemplate template, SessionShape shape) {
    }

    private static SignatureSessionResponse response(String name, String caption, String note, SessionShape s) {
        return new SignatureSessionResponse(name, caption, note, s.durationS(), s.segments(), s.parts());
    }

    private static String firstName(CoachProfile p) {
        return p.getCoach().getFullName().trim().split("\\s+")[0];
    }

    /** Une séance illisible n'est pas dessinée : la page s'affiche sans elle plutôt que d'échouer. */
    private SessionShape shape(WorkoutTemplate t) {
        try {
            if (StringUtils.hasText(t.getStructureJson())) {
                return SessionShape.of(objectMapper.readValue(t.getStructureJson(), SessionStructure.class));
            }
            if (StringUtils.hasText(t.getStepsJson())) {
                return SessionShape.of(List.of(
                        objectMapper.readValue(t.getStepsJson(), WorkoutStepRequest[].class)));
            }
        } catch (Exception e) {
            SwallowedError.report(SignatureSessionService.class,
                    "séance " + t.getId() + " illisible, non dessinée", e);
        }
        return new SessionShape(List.of(), List.of(), "");
    }
}
