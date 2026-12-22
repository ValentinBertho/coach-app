package com.coachrun.service;

import com.coachrun.dto.response.CalculatedSessionResponse;
import com.coachrun.dto.session.SessionStructure;
import com.coachrun.engine.PlannedLoadEngine;
import com.coachrun.entity.Workout;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.repository.WorkoutRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * Recalcule les cibles des séances <b>à venir</b> quand une référence de l'athlète change.
 *
 * <p>Les allures d'une séance sont figées à la planification. C'est juste pour une séance courue :
 * on la relit avec les allures du jour où elle a été prescrite. Pour une séance à faire, c'était un
 * piège : le coach planifiait, ajoutait ensuite le chrono de son athlète, et rien ne bougeait.</p>
 *
 * <p>Le contenu écrit par le coach n'est pas touché, seules les cibles qui en découlent le sont.
 * L'athlète n'est pas notifié : sa séance n'a pas changé, elle a une allure à jour.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UpcomingTargetsService {

    private final WorkoutRepository workoutRepository;
    private final SessionCalculatorService calculatorService;
    private final PlannedLoadEngine plannedLoadEngine;
    private final ObjectMapper objectMapper;
    private final ClockService clock;

    /** @return le nombre de séances recalculées */
    @Transactional
    public int refresh(UUID clubId, UUID athleteId) {
        int refreshed = 0;
        for (Workout w : workoutRepository.findByAthleteIdAndStatusAndScheduledDateGreaterThanEqual(
                athleteId, WorkoutStatus.PLANNED, clock.today())) {
            if (StringUtils.hasText(w.getSessionSnapshot()) && refresh(clubId, athleteId, w)) {
                refreshed++;
            }
        }
        if (refreshed > 0) {
            log.info("Cibles recalculées sur {} séance(s) à venir de l'athlète {}", refreshed, athleteId);
        }
        return refreshed;
    }

    private boolean refresh(UUID clubId, UUID athleteId, Workout w) {
        try {
            SessionStructure structure = objectMapper.readValue(w.getSessionSnapshot(), SessionStructure.class);
            CalculatedSessionResponse calc = calculatorService.calculateSession(clubId, athleteId, structure);
            w.setCalculatedPaces(objectMapper.writeValueAsString(calc));
            w.setPlannedLoadUa(plannedLoadEngine.compute(calc));
            if (calc.totalDistanceM() != null) {
                w.setTargetDistanceM(calc.totalDistanceM());
            }
            if (calc.totalDurationS() != null) {
                w.setTargetDurationS(calc.totalDurationS());
            }
            return true;
        } catch (JsonProcessingException e) {
            // Une séance illisible garde ses cibles d'avant ; les autres sont quand même recalculées.
            log.warn("Cibles non recalculées, prescription illisible pour la séance {}", w.getId());
            return false;
        }
    }
}
