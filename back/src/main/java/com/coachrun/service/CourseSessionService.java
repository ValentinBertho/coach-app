package com.coachrun.service;

import com.coachrun.dto.request.CourseStructureRequest;
import com.coachrun.dto.response.CalculatedSessionResponse;
import com.coachrun.dto.response.CourseStructureResponse;
import com.coachrun.dto.response.WorkoutResponse;
import com.coachrun.dto.session.PrescribedWorkout;
import com.coachrun.dto.session.SessionStructure;
import com.coachrun.entity.WorkoutTemplate;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.SessionCategoryRepository;
import com.coachrun.repository.WorkoutTemplateRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Structure DARI Lab d'une séance de bibliothèque (blocs en fourchettes) + calcul pour un athlète.
 * La structure est sérialisée en JSON dans {@code workout_templates.structure_json}, à l'image
 * des étapes existantes (pas de table dédiée).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CourseSessionService {

    private final WorkoutTemplateRepository templateRepository;
    private final com.coachrun.repository.WorkoutRepository workoutRepository;
    private final com.coachrun.engine.PlannedLoadEngine plannedLoadEngine;
    private final SessionCategoryRepository categoryRepository;
    private final SessionCalculatorService calculatorService;
    private final WorkoutService workoutService;
    private final PrescriptionZoneMapper zoneMapper;
    private final ObjectMapper objectMapper;

    /**
     * Structure d'un modèle pour l'éditeur. Migration douce Z4 : les blocs legacy ({@code ref + %})
     * reçoivent à la lecture un {@code zoneId} déduit (les champs legacy sont conservés) afin que
     * l'éditeur épuré affiche la zone ; l'enregistrement persiste la migration.
     */
    @Transactional
    public CourseStructureResponse getStructure(UUID clubId, UUID templateId) {
        WorkoutTemplate t = require(clubId, templateId);
        return CourseStructureResponse.of(t, zoneMapper.withZones(clubId, readStructure(t.getStructureJson(), "structure du modèle de séance " + t.getId())));
    }

    /**
     * Enregistre la structure et, si le payload les porte, les métadonnées d'identité. Chaque
     * champ absent est laissé tel quel : l'éditeur auto-sauvegarde la structure toutes les
     * quelques secondes, et un champ manquant ne doit jamais valoir « efface ».
     */
    @Transactional
    public CourseStructureResponse putStructure(UUID clubId, UUID templateId, CourseStructureRequest req) {
        WorkoutTemplate t = require(clubId, templateId);
        if (StringUtils.hasText(req.name())) {
            t.setName(req.name().trim());
        }
        if (StringUtils.hasText(req.title())) {
            t.setTitle(req.title().trim());
        }
        if (req.discipline() != null) {
            t.setDiscipline(req.discipline());
        }
        if (req.favorite() != null) {
            t.setFavorite(req.favorite());
        }
        if (req.notes() != null) {
            t.setNotes(req.notes().isBlank() ? null : req.notes());
        }
        // Zéro efface, absent laisse en place : l'éditeur auto-sauvegarde et n'envoie pas
        // toujours tous les champs (même convention que la catégorie et les notes).
        if (req.targetRpe() != null) {
            t.setTargetRpe(req.targetRpe() == 0 ? null : req.targetRpe());
        }
        if (Boolean.TRUE.equals(req.clearCategory())) {
            t.setCategory(null);
        } else if (req.categoryId() != null) {
            t.setCategory(categoryRepository.findByIdAndClubId(req.categoryId(), clubId)
                    .orElseThrow(() -> new NotFoundException("Catégorie introuvable.")));
        }
        // Payload de renommage seul : la structure absente laisse les blocs en place.
        SessionStructure structure = req.structure() == null
                ? readStructure(t.getStructureJson(), "structure du modèle de séance " + t.getId())
                : req.structure();
        t.setStructureJson(writeStructure(structure));
        return CourseStructureResponse.of(t, structure);
    }

    /** Calcule toute la séance pour un athlète donné (allures/FC/RPE par bloc + totaux). */
    public CalculatedSessionResponse calculateForAthlete(UUID clubId, UUID athleteId, UUID templateId) {
        WorkoutTemplate t = require(clubId, templateId);
        return calculatorService.calculateSession(clubId, athleteId, readStructure(t.getStructureJson(), "structure du modèle de séance " + t.getId()));
    }

    /**
     * Assigne une séance de bibliothèque au calendrier d'un athlète : fige la prescription
     * (snapshot) et les cibles calculées, incrémente le compteur d'usage du modèle.
     */
    @Transactional
    public WorkoutResponse scheduleForAthlete(UUID clubId, UUID athleteId, UUID templateId, LocalDate date) {
        WorkoutTemplate t = require(clubId, templateId);
        SessionStructure structure = readStructure(t.getStructureJson(), "structure du modèle de séance " + t.getId());
        CalculatedSessionResponse calc = calculatorService.calculateSession(clubId, athleteId, structure);

        String snapshotJson = writeStructure(structure);
        String calculatedJson = writeJson(calc);
        Integer distance = calc.totalDistanceM() != null ? calc.totalDistanceM() : t.getTargetDistanceM();
        Integer duration = calc.totalDurationS() != null ? calc.totalDurationS() : t.getTargetDurationS();

        // Compteur d'usage par requête directe : le modèle n'est pas modifié, sa date de
        // modification ne doit pas bouger (voir WorkoutTemplateRepository#markUsed).
        templateRepository.markUsed(t.getId(), Instant.now());

        PrescribedWorkout data = new PrescribedWorkout(
                date, t.getType(), t.getTitle(), t.getNotes(), distance, duration, t.getTargetRpe(),
                t.getId(), snapshotJson, calculatedJson, plannedLoadEngine.compute(calc), t.getColor());
        return workoutService.createPrescribed(clubId, athleteId, data);
    }

    /**
     * Copie une séance <b>déjà planifiée</b> sur le calendrier d'un <b>autre</b> athlète, en
     * recalculant ses cibles pour lui.
     *
     * <p><b>Pourquoi ce chemin existe.</b> Le copier-coller du calendrier ne savait recopier une
     * séance que chez son propre athlète, et la vue groupe n'en avait donc aucun : un coach de
     * club qui voulait donner à Julie le fractionné qu'il venait d'écrire pour Marc n'avait que
     * le glisser-déposer depuis la bibliothèque — ce qui suppose que la séance y soit, et ne dit
     * rien de l'adaptation faite pour Marc ce jour-là. C'est le manque remonté en bêta :
     * « sur les séances de groupe, juste les copier-coller qui sont pas possible ».
     *
     * <p><b>Pourquoi on recalcule au lieu de recopier.</b> {@code calculatedPaces} est figé
     * <b>pour l'athlète source</b> : « 6 × 1000 à 102–106 % de VC » vaut 3'42–3'34 chez Marc et
     * autre chose chez Julie. Recopier le snapshot tel quel donnerait à Julie les allures de
     * Marc — silencieusement, et sur toute la prescription. On reprend donc la <b>structure</b>
     * (les fourchettes, qui sont la prescription du coach) et on la recalcule pour la cible,
     * exactement comme le ferait la même séance sortie de la bibliothèque.</p>
     *
     * <p>Chez le <b>même</b> athlète, rien ne change : on délègue à la copie existante, qui
     * reprend la prescription figée à l'identique — une adaptation faite pour lui doit se
     * dupliquer telle quelle, pas se recalculer sur des valeurs de référence qui ont pu bouger
     * depuis.</p>
     *
     * <p>Sans structure enregistrée (séance ancienne, ou saisie en volume simple), il n'y a rien
     * à recalculer : on recopie les volumes et le titre. Mieux vaut une séance nue chez le bon
     * athlète qu'un refus.</p>
     */
    @Transactional
    public WorkoutResponse copyToAthlete(UUID clubId, UUID targetAthleteId, UUID sourceWorkoutId,
                                         LocalDate date,
                                         java.util.function.Predicate<UUID> canReadSourceAthlete) {
        com.coachrun.entity.Workout source = workoutRepository.findByIdAndClubId(sourceWorkoutId, clubId)
                // On ne colle que ce qu'on a le droit de lire : la source est vérifiée sur SON
                // athlète, pas seulement sur le club. Même réponse qu'une séance absente.
                .filter(w -> canReadSourceAthlete.test(w.getAthlete().getId()))
                .orElseThrow(() -> new NotFoundException("Séance à copier introuvable."));
        if (source.getAthlete().getId().equals(targetAthleteId)) {
            return workoutService.copyToDate(clubId, targetAthleteId, sourceWorkoutId, date);
        }

        SessionStructure structure = readStructure(source.getSessionSnapshot(), "prescription de la séance " + source.getId());
        boolean empty = structure.warmup().isEmpty() && structure.main().isEmpty()
                && structure.cooldown().isEmpty();
        if (empty) {
            return workoutService.createPrescribed(clubId, targetAthleteId, new PrescribedWorkout(
                    date, source.getType(), source.getTitle(), source.getNotes(),
                    source.getTargetDistanceM(), source.getTargetDurationS(), source.getTargetRpe(),
                    source.getSourceTemplateId(), null, null, null, source.getColor()));
        }

        CalculatedSessionResponse calc =
                calculatorService.calculateSession(clubId, targetAthleteId, structure);
        Integer distance = calc.totalDistanceM() != null ? calc.totalDistanceM() : source.getTargetDistanceM();
        Integer duration = calc.totalDurationS() != null ? calc.totalDurationS() : source.getTargetDurationS();
        return workoutService.createPrescribed(clubId, targetAthleteId, new PrescribedWorkout(
                date, source.getType(), source.getTitle(), source.getNotes(),
                distance, duration, source.getTargetRpe(), source.getSourceTemplateId(),
                writeStructure(structure), writeJson(calc), plannedLoadEngine.compute(calc),
                source.getColor()));
    }

    /**
     * Verse dans la bibliothèque une séance construite directement au calendrier. Une séance
     * improvisée pour un athlète se retrouvait sans issue : la refaire de zéro pour en garder un
     * modèle. On recopie ici son snapshot tel quel dans un nouveau modèle du club.
     */
    @Transactional
    public CourseStructureResponse saveWorkoutAsTemplate(UUID clubId, UUID athleteId, UUID workoutId,
                                                         com.coachrun.dto.request.SaveAsTemplateRequest req) {
        com.coachrun.entity.Workout w = workoutRepository.findByIdAndClubIdAndAthleteId(workoutId, clubId, athleteId)
                .orElseThrow(() -> new NotFoundException("Séance introuvable."));
        // Le modèle reçoit la STRUCTURE de l'adaptation, pas ce qui n'appartenait qu'à l'athlète.
        SessionStructure structure = withoutAthleteNotes(readStructure(w.getSessionSnapshot(), "prescription de la séance " + w.getId()));

        WorkoutTemplate t = new WorkoutTemplate();
        t.setClub(w.getClub());
        t.setName(req.name());
        t.setTitle(req.title());
        t.setType(w.getType());
        t.setTargetDistanceM(w.getTargetDistanceM());
        t.setTargetDurationS(w.getTargetDurationS());
        // L'effort annoncé fait partie de ce qu'on verse : une adaptation gardée sans son RPE
        // reviendrait à jeter la moitié de la consigne au moment même où on la met de côté.
        t.setTargetRpe(w.getTargetRpe());
        t.setColor(w.getColor());
        t.setStructureJson(writeStructure(structure));
        if (req.categoryId() != null) {
            t.setCategory(categoryRepository.findByIdAndClubId(req.categoryId(), clubId)
                    .orElseThrow(() -> new NotFoundException("Catégorie introuvable.")));
        }
        return CourseStructureResponse.of(templateRepository.save(t), structure);
    }

    /**
     * La même séance, débarrassée des consignes écrites pour un athlète.
     *
     * <p><b>Le défaut.</b> Un coach adapte la séance de quelqu'un, y écrit « allure 3'47-3'42 » —
     * un chiffre calculé pour LUI — puis verse l'adaptation en bibliothèque pour la resservir. La
     * consigne partait avec, et reparaissait ensuite chez chaque athlète à qui le modèle était
     * prescrit. Un mot destiné à une personne devenait une instruction de club.</p>
     *
     * <p><b>Le parti pris.</b> On verse la structure — répétitions, distances, allures en
     * fourchettes, récupérations, RPE : tout ce qui fait la séance — et on laisse les mots. Une
     * consigne écrite pendant qu'on adapte pour quelqu'un parle de cette personne-là ; celle qui
     * vaut pour tous s'écrit dans le modèle, où l'éditeur annonce désormais sa portée. Le
     * contraire — verser les mots et espérer que le coach les relise — est précisément ce qui
     * vient d'échouer.</p>
     *
     * <p>La séance de l'athlète, elle, n'est pas touchée : rien n'est déplacé, seule la copie est
     * allégée.</p>
     */
    private SessionStructure withoutAthleteNotes(SessionStructure s) {
        if (s == null) {
            return SessionStructure.empty();
        }
        return new SessionStructure(
                stripNotes(s.warmup()), stripNotes(s.main()), stripNotes(s.cooldown()));
    }

    private java.util.List<com.coachrun.dto.session.CourseBlock> stripNotes(
            java.util.List<com.coachrun.dto.session.CourseBlock> blocks) {
        if (blocks == null) {
            return java.util.List.of();
        }
        return blocks.stream()
                .map(b -> new com.coachrun.dto.session.CourseBlock(
                        b.id(), b.type(), b.reps(), b.distanceM(), b.durationS(),
                        b.prescription(), b.recovery(), b.rpe(),
                        null,
                        b.drillIds(), b.sets(), b.setRecovery(), stripStepNotes(b.stepList())))
                .toList();
    }

    /** Même règle à l'étage des étapes : la structure passe, les mots écrits pour quelqu'un non. */
    private java.util.List<com.coachrun.dto.session.CourseStep> stripStepNotes(
            java.util.List<com.coachrun.dto.session.CourseStep> steps) {
        return steps.stream()
                .map(st -> new com.coachrun.dto.session.CourseStep(
                        st.id(), st.distanceM(), st.durationS(), st.prescription(),
                        st.recovery(), st.rpe(), null))
                .toList();
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Sérialisation des cibles calculées impossible.", e);
        }
    }

    private WorkoutTemplate require(UUID clubId, UUID templateId) {
        return templateRepository.findByIdAndClubId(templateId, clubId)
                .orElseThrow(() -> new NotFoundException("Modèle introuvable."));
    }

    private String writeStructure(SessionStructure structure) {
        try {
            return objectMapper.writeValueAsString(structure);
        } catch (Exception e) {
            throw new IllegalStateException("Sérialisation de la structure impossible.", e);
        }
    }

    /** Relit une structure enregistrée ; illisible, elle est rendue vide, et l'échec est tracé. */
    private SessionStructure readStructure(String json, String what) {
        if (!StringUtils.hasText(json)) {
            return SessionStructure.empty();
        }
        try {
            return objectMapper.readValue(json, SessionStructure.class);
        } catch (Exception e) {
            com.coachrun.util.SwallowedError.report(CourseSessionService.class, what + " illisible, rendue vide", e);
            return SessionStructure.empty();
        }
    }
}
