package com.coachrun.service;

import com.coachrun.dto.request.SessionCalcRequest;
import com.coachrun.dto.response.CalculatedBlockResponse;
import com.coachrun.dto.response.CalculatedSessionResponse;
import com.coachrun.dto.response.CalculatedSessionResponse.CalculatedBlockEntry;
import com.coachrun.dto.session.CourseBlock;
import com.coachrun.dto.session.CoursePrescription;
import com.coachrun.dto.session.CourseRecovery;
import com.coachrun.dto.session.SessionStructure;
import com.coachrun.engine.SessionCalculatorEngine;
import com.coachrun.engine.SessionCalculatorEngine.AthletePaceContext;
import com.coachrun.engine.SessionCalculatorEngine.PrescriptionInput;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.AthleteVdotPace;
import com.coachrun.entity.AthleteZoneValue;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.AthleteRepository;
import com.coachrun.repository.AthleteVdotPaceRepository;
import com.coachrun.entity.enums.RunDistance;
import com.coachrun.repository.AthleteZoneValueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Calcule les cibles d'entraînement pour un athlète : un bloc isolé (aperçu live de l'éditeur)
 * ou une séance entière. Deux chemins coexistent :
 * <ul>
 *   <li><b>Zone (Z3)</b> : la cible est <b>lue</b> directement depuis les {@code AthleteZoneValue}
 *       de l'athlète (plus de base × %) ;</li>
 *   <li><b>Legacy</b> : référentiel + fourchette % via le {@link SessionCalculatorEngine} — conservé
 *       pour l'affichage des snapshots figés et anciens modèles.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SessionCalculatorService {

    private final AthleteRepository athleteRepository;
    private final AthleteVdotPaceRepository vdotPaceRepository;
    private final AthleteZoneValueRepository zoneValueRepository;
    private final com.coachrun.repository.TrainingZoneRepository zoneRepository;
    private final SessionCalculatorEngine engine;
    private final com.coachrun.engine.VdotEngine vdotEngine;

    /**
     * Cibles de zone d'un athlète, indexées par zone puis par code de métrique (PACE/HR/RPE…).
     *
     * <p>Les zones sont aussi indexées <b>par nom</b>. Une séance de bibliothèque référence les
     * zones du modèle où elle a été écrite ; un athlète rattaché à un autre modèle de zones ne
     * porte pas ces identifiants — sans repli par nom, la séance s'afficherait sans aucune cible
     * alors que son échelle contient bien une « EF » ou un « Seuil ». Les synonymes d'un modèle à
     * l'autre (« Footing facile » / « Récupération » / « Régénération ») sont rapprochés par
     * {@link com.coachrun.util.ZoneNameKey}.</p>
     */
    private ZoneTargets zoneTargetsFor(UUID athleteId) {
        Map<UUID, Map<String, AthleteZoneValue>> byZone = new HashMap<>();
        Map<String, Map<String, AthleteZoneValue>> byName = new HashMap<>();
        for (AthleteZoneValue v : zoneValueRepository.findByAthleteId(athleteId)) {
            byZone.computeIfAbsent(v.getZone().getId(), z -> new HashMap<>())
                    .put(v.getMetricType().getCode(), v);
            byName.computeIfAbsent(normalized(v.getZone().getName()), z -> new HashMap<>())
                    .put(v.getMetricType().getCode(), v);
        }
        return new ZoneTargets(byZone, byName, zoneRepository);
    }

    /** Nom de zone ramené à sa clé de rapprochement entre modèles (casse, accents, synonymes). */
    private static String normalized(String name) {
        return com.coachrun.util.ZoneNameKey.of(name);
    }

    /**
     * Cibles d'un athlète, résolues par identifiant de zone puis, à défaut, par nom de zone
     * (séance écrite sur un autre modèle de zones que celui de l'athlète).
     */
    private record ZoneTargets(
            Map<UUID, Map<String, AthleteZoneValue>> byZone,
            Map<String, Map<String, AthleteZoneValue>> byName,
            com.coachrun.repository.TrainingZoneRepository zoneRepository) {

        Map<String, AthleteZoneValue> of(UUID zoneId) {
            if (zoneId == null) {
                return Map.of();
            }
            Map<String, AthleteZoneValue> direct = byZone.get(zoneId);
            if (direct != null) {
                return direct;
            }
            return zoneRepository.findById(zoneId)
                    .map(z -> byName.getOrDefault(normalized(z.getName()), Map.<String, AthleteZoneValue>of()))
                    .orElse(Map.of());
        }
    }

    /** Calcul d'un bloc isolé (aperçu live de l'éditeur). */
    public CalculatedBlockResponse calculate(UUID clubId, UUID athleteId, SessionCalcRequest req) {
        if (req.zoneId() != null) {
            return calcZone(req.zoneId(), req.hrZoneId(), req.reps(), req.distanceM(), req.durationS(),
                    zoneTargetsFor(athleteId));
        }
        AthletePaceContext ctx = contextFor(clubId, athleteId);
        PrescriptionInput input = new PrescriptionInput(
                req.ref(), req.minPct(), req.maxPct(), req.reps(), req.distanceM(), req.durationS());
        return CalculatedBlockResponse.from(engine.calculate(input, ctx));
    }

    /** Calcul d'une séance entière pour un athlète, avec totaux estimés. */
    public CalculatedSessionResponse calculateSession(UUID clubId, UUID athleteId, SessionStructure structure) {
        AthletePaceContext ctx = contextFor(clubId, athleteId);
        ZoneTargets zoneTargets = zoneTargetsFor(athleteId);
        SessionStructure s = structure == null ? SessionStructure.empty() : structure;

        Totals totals = new Totals();
        List<CalculatedBlockEntry> warmup = calcSection(s.warmup(), ctx, zoneTargets, totals);
        List<CalculatedBlockEntry> main = calcSection(s.main(), ctx, zoneTargets, totals);
        List<CalculatedBlockEntry> cooldown = calcSection(s.cooldown(), ctx, zoneTargets, totals);

        return new CalculatedSessionResponse(warmup, main, cooldown,
                totals.distanceM > 0 ? totals.distanceM : null,
                totals.durationS > 0 ? totals.durationS : null);
    }

    // --- Internes -------------------------------------------------------------

    private List<CalculatedBlockEntry> calcSection(List<CourseBlock> blocks, AthletePaceContext ctx,
                                                   ZoneTargets zoneTargets, Totals totals) {
        List<CalculatedBlockEntry> entries = new ArrayList<>();
        if (blocks == null) {
            return entries;
        }
        for (CourseBlock block : blocks) {
            entries.add(block.isChain()
                    ? calcChain(block, ctx, zoneTargets, totals)
                    : calcSimple(block, ctx, zoneTargets, totals));
        }
        return entries;
    }

    private CalculatedBlockEntry calcSimple(CourseBlock block, AthletePaceContext ctx,
                                            ZoneTargets zoneTargets, Totals totals) {
        CalculatedBlockResponse calc = calcBlock(block, ctx, zoneTargets);
        CalculatedBlockResponse recoveryCalc = calcRecovery(block.recovery(), ctx, zoneTargets);
        boolean computable = calc != null && calc.computable();
        Integer distance = computable ? calc.estimatedDistanceM() : null;
        Integer duration = computable ? calc.estimatedDurationS() : null;
        // Estimation d'abord, structure ensuite : chaque grandeur connue est comptée une fois.
        totals.distanceM += distance != null ? distance : writtenDistanceM(block);
        totals.durationS += duration != null ? duration : writtenDurationS(block);
        int setBoundaries = setBoundaries(block);
        addRecovery(totals, block.recovery(), recoveryCalc,
                block.repCount() * block.setCount() - setBoundaries);
        addSetRecovery(totals, block, setBoundaries);
        return new CalculatedBlockEntry(block, calc, recoveryCalc);
    }

    /**
     * Bloc enchaîné : chaque étape a sa propre allure, donc son propre calcul.
     *
     * <p>Une seule cible pour le bloc entier ne dirait rien de « 8 × (200 m / 400 m) » — les 200
     * se courent à 2'48/km et les 400 à 3'20/km, et c'est exactement pour cette raison que le bloc
     * simple ne suffisait pas. Le total du bloc, lui, s'additionne étape par étape et se multiplie
     * par les répétitions puis les séries, comme n'importe quel bloc.</p>
     */
    private CalculatedBlockEntry calcChain(CourseBlock block, AthletePaceContext ctx,
                                           ZoneTargets zoneTargets, Totals totals) {
        List<CalculatedSessionResponse.CalculatedStepEntry> steps = new ArrayList<>();
        int repeats = block.repCount() * block.setCount();
        int setBoundaries = setBoundaries(block);
        int remaining = block.stepList().size();
        for (com.coachrun.dto.session.CourseStep step : block.stepList()) {
            remaining--;
            // Le calcul d'une étape est celui d'un bloc d'une seule répétition : ce sont les
            // répétitions du bloc qui la répètent, et les compter ici les compterait deux fois.
            CalculatedBlockResponse calc = calcPrescription(step.prescription(), 1,
                    step.distanceM(), step.durationS(), ctx, zoneTargets);
            CalculatedBlockResponse recoveryCalc = calcRecovery(step.recovery(), ctx, zoneTargets);
            boolean computable = calc != null && calc.computable();
            Integer distance = computable ? calc.estimatedDistanceM() : step.distanceM();
            Integer duration = computable ? calc.estimatedDurationS() : step.durationS();
            totals.distanceM += (distance == null ? 0 : distance) * repeats;
            totals.durationS += (duration == null ? 0 : duration) * repeats;
            // La récup de série remplace, aux frontières de séries, celle de la dernière étape.
            addRecovery(totals, step.recovery(), recoveryCalc,
                    repeats - (remaining == 0 ? setBoundaries : 0));
            steps.add(new CalculatedSessionResponse.CalculatedStepEntry(step, calc, recoveryCalc));
        }
        addSetRecovery(totals, block, setBoundaries);
        // Pas de cible au niveau du bloc : elle appartient aux étapes, et en inventer une
        // reviendrait à moyenner deux allures qui n'ont rien à voir.
        return new CalculatedBlockEntry(block, null, null, steps);
    }

    /**
     * Volume <b>écrit dans le bloc</b>, séries et répétitions comprises.
     *
     * <p>Un bloc de 20 minutes dure 20 minutes pour tout le monde, et 6 × 1000 m font 6 km quel que
     * soit celui qui court : ces grandeurs ne dépendent pas de l'athlète, seule leur <i>conversion</i>
     * (une durée déduite d'une distance, ou l'inverse) en dépend. Les totaux ne retenaient pourtant
     * que les blocs <b>calculables</b> : une séance prescrite à un athlète dont le profil ne permet
     * pas encore de calculer d'allure repartait donc avec {@code targetDistanceM} et
     * {@code targetDurationS} nuls.</p>
     *
     * <p>Les conséquences ne s'arrêtaient pas à l'affichage. Une séance sans volume cible n'est
     * comparable à rien : le rapprochement automatique d'une sortie importée
     * ({@code MatchingService}) la laisse de côté par construction, la séance reste
     * {@code PLANNED} pour toujours et le coach ne retrouve jamais ce qui a été fait. Le volume
     * prévu de la semaine affichait 0 km en regard d'un réalisé bien réel.</p>
     */
    private int writtenDistanceM(CourseBlock block) {
        return block.distanceM() == null ? 0 : block.distanceM() * block.repCount() * block.setCount();
    }

    private int writtenDurationS(CourseBlock block) {
        return block.durationS() == null ? 0 : block.durationS() * block.repCount() * block.setCount();
    }

    /**
     * Récupérations ajoutées aux totaux : <b>durée et distance</b>, estimation d'abord, valeur écrite
     * sinon — la même règle que pour les efforts.
     *
     * <p><b>Chaque répétition est suivie de sa récupération, la dernière comprise</b> : une côte se
     * termine en haut, la descente est due après la dixième aussi. Entre deux séries, c'est la récup
     * de série qui remplace celle de la répétition : « 2 × (6 × 1000 m) r90 s R5' » vaut 11 × 90 s
     * + 1 × 5 min.</p>
     *
     * <p>Une récup trottée a une allure, donc une distance. Seule sa durée était comptée ici, alors
     * que l'éditeur ajoutait aussi ses kilomètres : la même séance annonçait 13,1 km pendant qu'on
     * l'écrivait et 11,6 km une fois planifiée.</p>
     */
    private void addRecovery(Totals totals, CourseRecovery recovery,
                             CalculatedBlockResponse calc, int times) {
        if (recovery == null || times <= 0) {
            return;
        }
        boolean computable = calc != null && calc.computable();
        Integer distance = computable && calc.estimatedDistanceM() != null
                ? calc.estimatedDistanceM() : recovery.distanceM();
        Integer duration = computable && calc.estimatedDurationS() != null
                ? calc.estimatedDurationS() : recovery.durationS();
        totals.distanceM += (distance == null ? 0 : distance) * times;
        totals.durationS += (duration == null ? 0 : duration) * times;
    }

    /** Récupérations entre séries : un temps, sans allure, donc sans distance. */
    private void addSetRecovery(Totals totals, CourseBlock block, int setBoundaries) {
        if (setBoundaries > 0) {
            totals.durationS += block.setRecovery().durationS() * setBoundaries;
        }
    }

    /** Nombre de frontières entre séries portant leur propre récupération (0 sinon). */
    private int setBoundaries(CourseBlock block) {
        boolean hasSetRecovery = block.setCount() > 1 && block.setRecovery() != null
                && block.setRecovery().durationS() != null;
        return hasSetRecovery ? block.setCount() - 1 : 0;
    }

    /**
     * Cibles d'un bloc. Les répétitions passées au moteur incluent les séries : pour le volume,
     * « 2 × (6 × 400 m) » vaut 12 × 400 m, et c'est cette estimation que reprennent ensuite les
     * totaux de séance et la charge prévue.
     */
    private CalculatedBlockResponse calcBlock(CourseBlock block, AthletePaceContext ctx,
                                              ZoneTargets zoneTargets) {
        return calcPrescription(block.prescription(), block.repCount() * block.setCount(),
                block.distanceM(), block.durationS(), ctx, zoneTargets);
    }

    /**
     * Cœur du calcul, partagé par un bloc et par une étape d'enchaînement : les deux prescrivent
     * de la même façon (zone, ou fourchette écrite à la main), seul leur volume diffère.
     */
    private CalculatedBlockResponse calcPrescription(CoursePrescription p, int reps,
                                                     Integer distanceM, Integer durationS,
                                                     AthletePaceContext ctx, ZoneTargets zoneTargets) {
        if (p == null) {
            return null;
        }
        // Fourchette écrite par le coach : elle prime sur la zone, y compris sur celle que la
        // migration douce a pu déduire du même couple ref + %.
        if (p.isCustomRange()) {
            return CalculatedBlockResponse.from(engine.calculate(new PrescriptionInput(
                    p.ref(), p.minPct(), p.maxPct(), reps, distanceM, durationS), ctx));
        }
        if (p.hasZone()) {
            return calcZone(p.zoneId(), p.hrZoneId(), reps, distanceM, durationS, zoneTargets);
        }
        if (p.ref() == null || p.minPct() == null || p.maxPct() == null) {
            return null;
        }
        PrescriptionInput input = new PrescriptionInput(
                p.ref(), p.minPct(), p.maxPct(), reps, distanceM, durationS);
        return CalculatedBlockResponse.from(engine.calculate(input, ctx));
    }

    private CalculatedBlockResponse calcRecovery(CourseRecovery recovery, AthletePaceContext ctx,
                                                 ZoneTargets zoneTargets) {
        if (recovery == null || recovery.prescription() == null) {
            return null;
        }
        CoursePrescription p = recovery.prescription();
        if (p.isCustomRange()) {
            return CalculatedBlockResponse.from(engine.calculate(new PrescriptionInput(
                    p.ref(), p.minPct(), p.maxPct(), null, recovery.distanceM(), recovery.durationS()), ctx));
        }
        if (p.hasZone()) {
            return calcZone(p.zoneId(), p.hrZoneId(), null, recovery.distanceM(), recovery.durationS(),
                    zoneTargets);
        }
        if (p.ref() == null || p.minPct() == null || p.maxPct() == null) {
            return null;
        }
        PrescriptionInput input = new PrescriptionInput(
                p.ref(), p.minPct(), p.maxPct(), null, recovery.distanceM(), recovery.durationS());
        return CalculatedBlockResponse.from(engine.calculate(input, ctx));
    }

    /**
     * Chemin Z3 : lecture directe des cibles de zone de l'athlète. Quand le bloc porte une
     * <b>zone cardio</b> en plus de sa zone d'allure ({@code hrZoneId}), la FC vient de celle-ci —
     * les deux échelles étant indépendantes, c'est le seul moyen d'afficher allure <i>et</i> FC.
     */
    private CalculatedBlockResponse calcZone(UUID zoneId, UUID hrZoneId, Integer reps, Integer distanceM,
                                             Integer durationS,
                                             ZoneTargets zoneTargets) {
        Map<String, AthleteZoneValue> byCode = zoneTargets.of(zoneId);
        Map<String, AthleteZoneValue> hrCodes = hrZoneId == null ? byCode : zoneTargets.of(hrZoneId);
        AthleteZoneValue pace = byCode.get("PACE");
        AthleteZoneValue hr = hrCodes.get("HR");
        AthleteZoneValue rpe = byCode.get("RPE");
        return CalculatedBlockResponse.from(engine.calculateFromZone(
                toInt(pace == null ? null : pace.getValueMin()),
                toInt(pace == null ? null : pace.getValueMax()),
                toInt(hr == null ? null : hr.getValueMin()),
                toInt(hr == null ? null : hr.getValueMax()),
                toInt(rpe == null ? null : rpe.getValueMin()),
                toInt(rpe == null ? null : rpe.getValueMax()),
                reps, distanceM, durationS));
    }

    private Integer toInt(Double v) {
        return v == null ? null : (int) Math.round(v);
    }

    /** Assemble le contexte physio d'un athlète (seuils + allures VDOT) — réutilisable (ex. resync des zones). */
    public AthletePaceContext contextFor(UUID clubId, UUID athleteId) {
        Athlete a = athleteRepository.findByIdAndClubMembership(athleteId, clubId)
                .orElseThrow(() -> new NotFoundException("Athlète introuvable."));
        AthleteVdotPace paces = vdotPaceRepository.findByAthleteId(athleteId)
                .filter(p -> p.getVdot() != null)
                .orElseGet(() -> pacesFromVma(toDouble(a.getVma())));
        return new AthletePaceContext(
                toDouble(a.getLt1Ms()), toDouble(a.getLt2Ms()), toDouble(a.getVcMs()),
                a.getFcLt1(), a.getFcLt2(), a.getHrMax(),
                pct(a.getFcDomain1Pct(), 80), pct(a.getFcDomain2Pct(), 90),
                paces == null ? null : paces.getPace800mS(),
                paces == null ? null : paces.getPace1500mS(),
                paces == null ? null : paces.getPace3000mS(),
                paces == null ? null : paces.getPace5kmS(),
                paces == null ? null : paces.getPace10kmS(),
                paces == null ? null : paces.getPace15kmS(),
                paces == null ? null : paces.getPaceSemiS(),
                paces == null ? null : paces.getPaceMarathonS(),
                a.getHrRest(),
                toDouble(a.getVma()));
    }

    /**
     * Allures de course déduites de la VMA, quand aucun chrono n'est connu — jamais enregistrées.
     *
     * <p>Un coach qui saisissait la VMA de son athlète n'obtenait aucune allure : le modèle de zones
     * par défaut s'ancre sur la vitesse critique et les allures de course, que seul un chrono
     * donnait. La VMA se tient à peu près le temps d'un 3000 m, équivalence déjà retenue par le
     * moteur dans l'autre sens : on la lit donc comme un chrono sur 3000 m, et tout le reste suit la
     * même formule qu'un vrai chrono. Dès qu'il y en a un, c'est lui qui prime.</p>
     */
    private AthleteVdotPace pacesFromVma(Double vmaKmh) {
        if (vmaKmh == null || vmaKmh <= 0) {
            return null;
        }
        double vdot = vdotEngine.vdot(RunDistance.D3000.meters(),
                (int) Math.round(RunDistance.D3000.meters() * 3.6 / vmaKmh));
        AthleteVdotPace p = new AthleteVdotPace();
        p.applyRacePaces(d -> vdotEngine.racePaceSecPerKm(vdot, d.meters()));
        return p;
    }

    private Double toDouble(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    private double pct(BigDecimal v, double fallback) {
        return v == null ? fallback : v.doubleValue();
    }

    private static final class Totals {
        int distanceM;
        int durationS;
    }
}
