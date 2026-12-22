package com.coachrun.service;

import com.coachrun.dto.response.ActivityLapsResponse;
import com.coachrun.dto.response.CalculatedSessionResponse;
import com.coachrun.dto.response.CalculatedSessionResponse.CalculatedBlockEntry;
import com.coachrun.dto.response.ComplianceResponse;
import com.coachrun.engine.ComplianceEngine;
import com.coachrun.engine.ComplianceEngine.PrescribedEffort;
import com.coachrun.engine.ComplianceEngine.RealizedLap;
import com.coachrun.entity.Activity;
import com.coachrun.entity.Workout;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.ActivityRepository;
import com.coachrun.repository.WorkoutRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * « Séance tenue ? » — le rapprochement des fourchettes prescrites et des tours réellement courus.
 *
 * <h2>Deux colonnes qui ne s'étaient jamais rencontrées</h2>
 *
 * <p>{@code Workout.calculatedPaces} porte, figées depuis l'assignation, les fourchettes d'allure de
 * chaque bloc calculées <b>pour cet athlète</b>. {@code Activity.lapsJson} porte les tours relevés
 * par sa montre. Les deux étaient en base, stockées côte à côte, et rien ne les confrontait : une
 * séance était validée sur son volume total, si bien qu'un 10 × 400 couru à l'allure du dimanche
 * comptait pour 100 %.</p>
 *
 * <p>Le calcul se fait <b>à la lecture</b>, comme le temps-en-zone : les fourchettes appartiennent
 * à la séance et ne bougent plus, mais la sortie rattachée, elle, peut changer (rapprochement
 * corrigé, tours réimportés). Stocker le score le figerait sur un appariement qui a pu être défait.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ComplianceService {

    private final WorkoutRepository workoutRepository;
    private final ActivityRepository activityRepository;
    private final ActivityService activityService;
    private final ComplianceEngine engine;
    private final ObjectMapper objectMapper;

    /** Conformité d'une séance vue par le coach (scopée club ET athlète de l'adresse). */
    public ComplianceResponse forCoach(UUID clubId, UUID athleteId, UUID workoutId) {
        Workout w = workoutRepository.findByIdAndClubIdAndAthleteId(workoutId, clubId, athleteId)
                .orElseThrow(() -> new NotFoundException("Séance introuvable."));
        return compute(w);
    }

    /** Conformité d'une de mes séances (portail athlète). */
    public ComplianceResponse forAthlete(UUID athleteId, UUID workoutId) {
        Workout w = workoutRepository.findById(workoutId)
                .filter(x -> x.getAthlete().getId().equals(athleteId))
                .orElseThrow(() -> new NotFoundException("Séance introuvable."));
        return compute(w);
    }

    /**
     * Conformité d'une séance, ou une réponse vide quand l'un des deux côtés manque.
     *
     * <p>Vide, et non « 0 % » : une séance sans sortie rattachée n'est pas une séance ratée, et une
     * séance sans fourchette prescrite n'est pas jugeable. Un score qui punit l'absence de données
     * est un score que personne ne croit deux fois.</p>
     */
    public ComplianceResponse compute(Workout w) {
        CalculatedSessionResponse calc = readCalculated(w);
        if (calc == null) {
            return ComplianceResponse.empty();
        }
        Activity activity = activityRepository
                .findByAthleteIdAndMatchedWorkoutId(w.getAthlete().getId(), w.getId())
                .orElse(null);
        if (activity == null) {
            return ComplianceResponse.empty();
        }

        List<PrescribedEffort> prescribed = flatten(calc);
        if (prescribed.isEmpty()) {
            return ComplianceResponse.empty();
        }

        List<RealizedLap> laps = lapsOf(w, activity);
        if (laps.isEmpty()) {
            return ComplianceResponse.empty();
        }

        var result = engine.evaluate(prescribed, laps);
        return ComplianceResponse.from(result, activity.getId());
    }

    /**
     * Les efforts prescrits, à plat et dans l'ordre — <b>corps de séance seulement</b>.
     *
     * <p>Échauffement et retour au calme sont exclus volontairement : personne ne juge une séance
     * sur son échauffement, et les inclure ferait chuter le score de toute séance dont on a démarré
     * l'échauffement plus vite que prescrit, ce que tout le monde fait.</p>
     *
     * <p>Un bloc à répétitions produit autant d'efforts que de répétitions : c'est ce qui permet de
     * dire « les deux dernières ont dérivé » plutôt que « le bloc n'est pas tenu ».</p>
     */
    private List<PrescribedEffort> flatten(CalculatedSessionResponse calc) {
        List<PrescribedEffort> out = new ArrayList<>();
        for (CalculatedBlockEntry entry : calc.main()) {
            if (entry.block() == null) {
                continue;
            }
            // Un bloc enchaîné n'a pas de cible à lui : ce sont ses étapes qui en portent une,
            // et chacune doit produire son effort. Sans ce cas, « 8 × (200 / 400) » disparaissait
            // entièrement du calcul de conformité — le corps de séance n'était plus jugé du tout.
            if (entry.block().isChain()) {
                flattenChain(entry, out);
                continue;
            }
            if (entry.calc() == null || !entry.calc().computable()) {
                continue;
            }
            var b = entry.block();
            var c = entry.calc();
            int reps = b.repCount() * b.setCount();
            // La durée/distance calculée porte déjà les répétitions : on redescend à l'unité, sans
            // quoi chaque effort serait comparé au volume du bloc entier.
            Integer unitDistance = b.distanceM();
            Integer unitDuration = b.durationS() != null ? b.durationS()
                    : (c.estimatedDurationS() != null && reps > 0 ? c.estimatedDurationS() / reps : null);

            for (int i = 1; i <= reps; i++) {
                String label = reps > 1 ? label(b) + " (" + i + "/" + reps + ")" : label(b);
                out.add(new PrescribedEffort(label,
                        c.paceMinSecPerKm(), c.paceMaxSecPerKm(), unitDistance, unitDuration));
            }
        }
        return out;
    }

    /**
     * Efforts d'un bloc enchaîné : les étapes dans l'ordre, autant de fois que le bloc se répète.
     * L'ordre compte — c'est lui qui permet de dire « c'est le troisième 400 qui a lâché ».
     */
    private void flattenChain(CalculatedBlockEntry entry, List<PrescribedEffort> out) {
        var b = entry.block();
        int repeats = b.repCount() * b.setCount();
        for (int i = 1; i <= repeats; i++) {
            for (var stepEntry : entry.steps()) {
                var c = stepEntry.calc();
                if (c == null || !c.computable()) {
                    continue;
                }
                var st = stepEntry.step();
                String label = label(st.distanceM(), st.durationS(), null)
                        + (repeats > 1 ? " (" + i + "/" + repeats + ")" : "");
                out.add(new PrescribedEffort(label, c.paceMinSecPerKm(), c.paceMaxSecPerKm(),
                        st.distanceM(), st.durationS() != null ? st.durationS() : c.estimatedDurationS()));
            }
        }
    }

    private String label(com.coachrun.dto.session.CourseBlock b) {
        return label(b.distanceM(), b.durationS(), b.type());
    }

    /** « 400 m », « 1 km », « 5 min » — le volume d'un effort, bloc ou étape d'enchaînement. */
    private String label(Integer distanceM, Integer durationS, String type) {
        if (distanceM != null) {
            return distanceM >= 1000 && distanceM % 1000 == 0
                    ? (distanceM / 1000) + " km" : distanceM + " m";
        }
        if (durationS != null) {
            return (durationS / 60) + " min";
        }
        return type == null ? "Bloc" : type;
    }

    /**
     * Les tours de la montre, ou rien.
     *
     * <p>Un verdict par effort demande de savoir où chaque effort commence et finit. Les splits
     * kilométriques ne le disent pas : ils découpent la sortie depuis le premier mètre, échauffement
     * et récupérations compris. Ils servaient pourtant de repli, et un 6 × 1000 m parfaitement couru
     * sortait « non tenu à 17 % » parce que ses répétitions étaient comparées aux kilomètres de
     * l'échauffement. Les tours automatiques d'une montre laissée sur « 1 km » sont la même découpe.
     * Dans les deux cas on ne sait pas, donc on ne juge pas.</p>
     */
    private List<RealizedLap> lapsOf(Workout w, Activity activity) {
        ActivityLapsResponse laps = activityService.laps(
                w.getClub().getId(), activity.getAthlete().getId(), activity.getId(), ActivityLapsResponse.Kind.DEVICE);
        // La lecture retombe d'elle-même sur les splits quand la montre n'a rien relevé.
        if (laps == null || laps.kind() != ActivityLapsResponse.Kind.DEVICE) {
            return List.of();
        }
        List<RealizedLap> realized = laps.laps().stream()
                .map(l -> new RealizedLap(l.index(), l.distanceM(), l.durationS(), l.paceSPerKm(),
                        l.avgHr()))
                .toList();
        return ComplianceEngine.automaticLaps(realized) ? List.of() : realized;
    }

    private CalculatedSessionResponse readCalculated(Workout w) {
        if (w.getCalculatedPaces() == null || w.getCalculatedPaces().isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(w.getCalculatedPaces(), CalculatedSessionResponse.class);
        } catch (Exception e) {
            log.debug("Cibles calculées illisibles pour la séance {}", w.getId());
            return null;
        }
    }
}
