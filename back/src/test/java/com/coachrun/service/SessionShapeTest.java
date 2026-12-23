package com.coachrun.service;

import com.coachrun.dto.request.WorkoutStepRequest;
import com.coachrun.dto.response.SignatureSessionResponse.Part;
import com.coachrun.dto.response.SignatureSessionResponse.Segment;
import com.coachrun.dto.session.SessionStructure;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** La silhouette d'une séance : ce que la page, l'annuaire et les images de partage dessinent. */
class SessionShapeTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private SessionShape blocks(String json) throws Exception {
        return SessionShape.of(mapper.readValue(json, SessionStructure.class));
    }

    @Test
    void repetitionsAndRecoveriesAreInterleaved() throws Exception {
        SessionShape s = blocks("""
                {"warmup":[{"type":"warmup","durationS":1200,"rpe":3}],
                 "main":[{"type":"intervals","reps":6,"distanceM":1000,"rpe":7,
                          "recovery":{"type":"jog","durationS":90}}],
                 "cooldown":[{"type":"cooldown","durationS":600,"rpe":2}]}""");

        assertThat(s.segments().stream().map(Segment::level))
                .containsExactly(2, 4, 1, 4, 1, 4, 1, 4, 1, 4, 1, 4, 1);
        assertThat(s.efforts()).isEqualTo("6 × 1000 m");
        assertThat(s.parts().stream().map(Part::label))
                .containsExactly("20 min", "6 × 1000 m, récup 1:30", "10 min");
        assertThat(s.drawable()).isTrue();
        assertThat(s.hasRelief()).isTrue();
    }

    @Test
    void setsAndChainsAreWrittenAsACoachSaysThem() throws Exception {
        assertThat(blocks("""
                {"main":[{"type":"intervals","sets":2,"reps":4,"steps":[{"distanceM":200},{"distanceM":400}]}]}""")
                .efforts()).isEqualTo("2 × (4 × (200 m + 400 m))");
    }

    /** Un footing est la séance la plus donnée de tous les coachs, et son dessin ne dit rien. */
    @Test
    void anEasyRunHasNoRelief() throws Exception {
        SessionShape s = blocks("{\"main\":[{\"type\":\"easy\",\"durationS\":2400,\"rpe\":2}]}");
        assertThat(s.drawable()).isTrue();
        assertThat(s.hasRelief()).isFalse();
    }

    /** Une saisie démesurée ne doit ni remplir la page, ni occuper le serveur. */
    @Test
    void anAbsurdSessionIsNotDrawn() throws Exception {
        SessionShape s = blocks("""
                {"main":[{"type":"intervals","sets":100000,"reps":100000,"durationS":30,"rpe":9,
                          "recovery":{"type":"jog","durationS":30}}]}""");
        assertThat(s.drawable()).isFalse();
        assertThat(s.segments().size()).isLessThan(200);
        assertThat(blocks("{}").drawable()).isFalse();
    }

    @Test
    void theOlderStepFormatDrawsTheSameShape() throws Exception {
        SessionShape s = SessionShape.of(List.of(mapper.readValue("""
                [{"stepType":"WARMUP","repetitions":1,"zone":"Z2","durationS":900},
                 {"stepType":"REPETITION","repetitions":3,"zone":"Z5","distanceM":400},
                 {"stepType":"RECOVERY","repetitions":3,"zone":"Z1","distanceM":200},
                 {"stepType":"COOLDOWN","repetitions":1,"zone":"Z1","durationS":600}]""",
                WorkoutStepRequest[].class)));
        assertThat(s.segments().stream().map(Segment::level)).containsExactly(2, 5, 1, 5, 1, 5, 1);
        assertThat(s.efforts()).isEqualTo("3 × 400 m");
    }
}
