package com.coachrun.service;

import com.coachrun.dto.request.WorkoutStepRequest;
import com.coachrun.dto.response.SignatureSessionResponse.Part;
import com.coachrun.dto.response.SignatureSessionResponse.Segment;
import com.coachrun.dto.session.CourseBlock;
import com.coachrun.dto.session.CourseRecovery;
import com.coachrun.dto.session.CourseStep;
import com.coachrun.dto.session.SessionStructure;
import com.coachrun.entity.enums.WorkoutStepType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * La silhouette d'une séance de la bibliothèque, sans athlète : largeur = durée, hauteur =
 * intensité.
 *
 * <p>Pendant serveur de {@code session-profile.model.ts}, avec les mêmes règles (effort perçu
 * d'abord, type de bloc sinon). Il existe parce que l'aperçu WhatsApp et la story sont dessinés
 * ici, et doivent montrer la même forme que la page.</p>
 *
 * @param segments les marches du dessin
 * @param parts    échauffement, corps, retour au calme
 * @param efforts  les efforts en toutes lettres : « 6 × 1000 m »
 */
record SessionShape(List<Segment> segments, List<Part> parts, String efforts) {

    /** Au-delà, les marches sont plus fines qu'un pixel sur un téléphone. */
    private static final int MAX_SEGMENTS = 90;

    /** En dessous, ce n'est pas une séance mais un exercice rangé là. */
    private static final int MIN_DURATION_S = 600;

    /** Vitesse indicative par intensité (km/h), pour donner une durée à un bloc écrit en distance. */
    private static final double[] NOMINAL_KMH = {0, 9.5, 11, 12.5, 14, 16};

    private static final Map<String, Integer> TYPE_LEVEL = Map.of(
            "warmup", 2, "cooldown", 1, "easy", 2, "recovery", 1, "long", 2, "run", 2,
            "tempo", 3, "threshold", 4, "intervals", 5);

    int durationS() {
        return segments.stream().mapToInt(Segment::durationS).sum();
    }

    boolean drawable() {
        return !segments.isEmpty() && segments.size() <= MAX_SEGMENTS && durationS() >= MIN_DURATION_S;
    }

    /** Une séance avec du relief : un footing dessine un rectangle, qui ne dit rien du coach. */
    boolean hasRelief() {
        return segments.size() >= 3 && segments.stream().anyMatch(s -> s.level() >= 3);
    }

    // ---------------------------------------------------------------- séance en blocs

    static SessionShape of(SessionStructure structure) {
        Builder b = new Builder();
        structure.warmup().forEach(x -> b.block(x));
        int warmup = b.total;
        structure.main().forEach(x -> b.block(x));
        int main = b.total - warmup;
        structure.cooldown().forEach(x -> b.block(x));
        int cooldown = b.total - warmup - main;

        List<String> efforts = structure.main().stream().map(SessionShape::effort)
                .filter(s -> !s.isEmpty()).toList();
        String label = joined(efforts);
        CourseBlock only = structure.main().size() == 1 ? structure.main().get(0) : null;
        String recovery = only == null || only.repCount() < 2 ? "" : recovery(only.recovery());
        return new SessionShape(b.out, parts(warmup, label + recovery, main, cooldown), label);
    }

    /** « 6 × 1000 m », « 8 × (200 m + 400 m) », « 3 × (10 × 400 m) », « 20 min ». */
    private static String effort(CourseBlock b) {
        String once = b.isChain()
                ? String.join(" + ", b.stepList().stream()
                        .map(s -> volume(s.distanceM(), s.durationS())).filter(s -> !s.isEmpty()).toList())
                : volume(b.distanceM(), b.durationS());
        if (once.isEmpty()) {
            return "";
        }
        String label = once;
        if (b.repCount() > 1) {
            label = b.repCount() + " × " + (b.isChain() && b.stepList().size() > 1 ? "(" + once + ")" : once);
        }
        return b.setCount() > 1 ? b.setCount() + " × (" + label + ")" : label;
    }

    private static String recovery(CourseRecovery r) {
        if (r == null) {
            return "";
        }
        if (r.durationS() != null && r.durationS() > 0) {
            int s = r.durationS();
            return ", récup " + (s % 60 == 0 ? s / 60 + " min" : s < 60 ? s + " s"
                    : s / 60 + ":" + String.format("%02d", s % 60));
        }
        return r.distanceM() != null && r.distanceM() > 0 ? ", récup " + r.distanceM() + " m" : "";
    }

    // ---------------------------------------------------------------- ancien format, en pas

    static SessionShape of(List<WorkoutStepRequest> steps) {
        Builder b = new Builder();
        List<String> efforts = new ArrayList<>();
        int warmup = 0;
        int cooldown = 0;
        for (int i = 0; i < steps.size(); i++) {
            WorkoutStepRequest s = steps.get(i);
            int before = b.total;
            int reps = Math.max(1, s.repetitions());
            WorkoutStepRequest next = i + 1 < steps.size() ? steps.get(i + 1) : null;
            // « 8× Répétitions » puis « 8× Récupération » : entrelacées, comme sur la piste.
            boolean paired = reps > 1 && next != null && next.repetitions() == reps
                    && next.stepType() == WorkoutStepType.RECOVERY;
            for (int r = 0; r < reps && b.open(); r++) {
                b.push(width(s.durationS(), s.distanceM(), level(s)), level(s));
                if (paired) {
                    b.push(width(next.durationS(), next.distanceM(), level(next)), level(next));
                }
            }
            if (paired) {
                i++;
            }
            if (s.stepType() == WorkoutStepType.WARMUP) {
                warmup += b.total - before;
            } else if (s.stepType() == WorkoutStepType.COOLDOWN) {
                cooldown += b.total - before;
            } else if (s.stepType() != WorkoutStepType.RECOVERY) {
                String once = volume(s.distanceM(), s.durationS());
                if (!once.isEmpty()) {
                    efforts.add(reps > 1 ? reps + " × " + once : once);
                }
            }
        }
        String label = joined(efforts);
        return new SessionShape(b.out, parts(warmup, label, b.total - warmup - cooldown, cooldown), label);
    }

    private static int level(WorkoutStepRequest s) {
        if (s.zone() != null) {
            return s.zone().ordinal() + 1;
        }
        return s.stepType() == WorkoutStepType.REPETITION ? 4 : s.stepType() == WorkoutStepType.STEADY ? 2 : 1;
    }

    // ---------------------------------------------------------------- commun

    private static int level(Integer rpe, String type) {
        if (rpe != null && rpe > 0) {
            return (int) Math.min(5, Math.max(1, Math.round(rpe / 2.0)));
        }
        return type == null ? 2 : TYPE_LEVEL.getOrDefault(type, 2);
    }

    private static int width(Integer durationS, Integer distanceM, int level) {
        if (durationS != null && durationS > 0) {
            return durationS;
        }
        return distanceM == null || distanceM <= 0 ? 0
                : (int) Math.round(distanceM / 1000.0 / NOMINAL_KMH[level] * 3600);
    }

    private static String volume(Integer distanceM, Integer durationS) {
        if (distanceM != null && distanceM > 0) {
            // Une distance de piste se dit en mètres, une sortie en kilomètres.
            return distanceM > 3000 || (distanceM > 1000 && distanceM % 1000 == 0)
                    ? String.valueOf(distanceM / 1000.0).replaceAll("\\.0$", "").replace('.', ',') + " km"
                    : distanceM + " m";
        }
        return durationS == null || durationS <= 0 ? "" : duration(durationS);
    }

    /** « 45 s », « 20 min », « 1 h 05 ». */
    static String duration(int seconds) {
        if (seconds < 60) {
            return seconds + " s";
        }
        if (seconds < 600 && seconds % 60 != 0) {
            return seconds / 60 + ":" + String.format("%02d", seconds % 60);
        }
        int m = Math.round(seconds / 60f);
        return m < 60 ? m + " min" : m / 60 + " h " + String.format("%02d", m % 60);
    }

    /** Deux efforts au plus : au-delà, la phrase ne tient plus sous le dessin. */
    private static String joined(List<String> efforts) {
        return efforts.size() <= 2 ? String.join(" + ", efforts)
                : efforts.get(0) + " + " + efforts.get(1) + "…";
    }

    private static List<Part> parts(int warmup, String mainLabel, int main, int cooldown) {
        List<Part> parts = new ArrayList<>();
        if (warmup > 0) {
            parts.add(new Part(duration(warmup), warmup));
        }
        if (main > 0) {
            parts.add(new Part(mainLabel.isEmpty() ? duration(main) : mainLabel, main));
        }
        if (cooldown > 0) {
            parts.add(new Part(duration(cooldown), cooldown));
        }
        return parts;
    }

    private static final class Builder {
        private final List<Segment> out = new ArrayList<>();
        private int total;

        /** Une séance démesurée ne sera pas dessinée : inutile d'en dérouler les répétitions. */
        boolean open() {
            return out.size() <= MAX_SEGMENTS;
        }

        void push(int durationS, int level) {
            if (durationS <= 0) {
                return;
            }
            total += durationS;
            int last = out.size() - 1;
            if (last >= 0 && out.get(last).level() == level) {
                out.set(last, new Segment(out.get(last).durationS() + durationS, level));
            } else {
                out.add(new Segment(durationS, level));
            }
        }

        void recovery(CourseRecovery r) {
            if (r != null) {
                push(width(r.durationS(), r.distanceM(), 1), 1);
            }
        }

        void block(CourseBlock b) {
            for (int set = 0; set < b.setCount() && open(); set++) {
                for (int rep = 0; rep < b.repCount() && open(); rep++) {
                    if (b.isChain()) {
                        for (CourseStep s : b.stepList()) {
                            int l = level(s.rpe() != null ? s.rpe() : b.rpe(), b.type());
                            push(width(s.durationS(), s.distanceM(), l), l);
                            recovery(s.recovery());
                        }
                    } else {
                        int l = level(b.rpe(), b.type());
                        push(width(b.durationS(), b.distanceM(), l), l);
                    }
                    if (rep < b.repCount() - 1) {
                        recovery(b.recovery());
                    }
                }
                if (set < b.setCount() - 1) {
                    recovery(b.setRecovery());
                }
            }
        }
    }
}
