package com.coachrun.engine;

import com.coachrun.dto.response.CalculatedSessionResponse;
import com.coachrun.dto.response.CalculatedSessionResponse.CalculatedBlockEntry;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * Charge <strong>prévue</strong> d'une séance course, en unités arbitraires (UA).
 *
 * <p>Même méthode que la charge réalisée (sRPE de Foster : RPE × durée en minutes), mais
 * appliquée à la prescription : RPE de bloc × durée estimée du bloc. Permet d'afficher un total
 * hebdomadaire en charge à côté des kilomètres — le volume seul ne dit rien de la difficulté
 * d'une semaine.</p>
 *
 * <p>Les récupérations sont <b>exclues</b> du calcul (cf. {@code sectionLoad}) : la javadoc
 * annonçait l'inverse, alors qu'y plaquer le RPE du bloc gonflerait la charge d'un fractionné.</p>
 *
 * <p>Un bloc sans RPE prescrit ne contribue pas : mieux vaut une charge sous-estimée qu'une
 * valeur inventée. Un bloc qui porte un RPE mais dont la durée est inconnue (une distance, sans allure
 * de l'athlète) rend en revanche la charge de la séance <b>inconnue</b> : la somme des autres blocs
 * ne décrirait que l'échauffement. Logique pure, testable sans contexte Spring.</p>
 */
@Component
public class PlannedLoadEngine {

    /** Charge prévue en UA, ou {@code null} si aucun bloc n'est exploitable. */
    public Integer compute(CalculatedSessionResponse calc) {
        if (calc == null) {
            return null;
        }
        double load = 0;
        for (List<CalculatedBlockEntry> section
                : Arrays.asList(calc.warmup(), calc.main(), calc.cooldown())) {
            Double part = sectionLoad(section);
            if (part == null) {
                return null;
            }
            load += part;
        }
        return load > 0 ? (int) Math.round(load) : null;
    }

    /** Charge d'une section, ou {@code null} si un bloc noté n'a pas de durée connue. */
    private Double sectionLoad(List<CalculatedBlockEntry> entries) {
        if (entries == null) {
            return 0.0;
        }
        double total = 0;
        for (CalculatedBlockEntry e : entries) {
            if (e.block() == null || e.block().rpe() == null) {
                continue;
            }
            int rpe = e.block().rpe();
            Integer effortS = effortDurationS(e);
            if (effortS == null || effortS <= 0) {
                return null;
            }
            total += rpe * (effortS / 60.0);
            // Les récupérations ne portent pas de RPE prescrit : plaquer celui du bloc dessus
            // gonflerait artificiellement la charge d'un fractionné. Elles sont donc exclues,
            // ce qui rend la charge prévue légèrement conservatrice — c'est le bon sens d'erreur.
        }
        return total;
    }

    /**
     * Durée d'effort d'un bloc, répétitions comprises : celle du calcul, sinon celle qui est écrite.
     * Trente minutes de footing durent trente minutes, que l'athlète ait une allure ou non.
     */
    private Integer effortDurationS(CalculatedBlockEntry e) {
        if (e.block().isChain()) {
            return chainDurationS(e);
        }
        if (e.calc() != null && e.calc().estimatedDurationS() != null) {
            return e.calc().estimatedDurationS();
        }
        return e.block().durationS() == null ? null
                : e.block().durationS() * e.block().repCount() * e.block().setCount();
    }

    /** Un bloc enchaîné n'a pas de calcul à lui : sa durée est la somme de celles de ses étapes. */
    private Integer chainDurationS(CalculatedBlockEntry e) {
        int once = 0;
        for (var s : e.steps()) {
            Integer duration = s.calc() != null && s.calc().estimatedDurationS() != null
                    ? s.calc().estimatedDurationS() : s.step().durationS();
            if (duration == null) {
                return null;
            }
            once += duration;
        }
        return once * e.block().repCount() * e.block().setCount();
    }
}
