package com.coachrun;

import com.coachrun.dto.request.SignatureSettingsRequest;
import com.coachrun.dto.response.SignatureSessionResponse;
import com.coachrun.entity.Club;
import com.coachrun.entity.CoachProfile;
import com.coachrun.entity.User;
import com.coachrun.entity.WorkoutTemplate;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.WorkoutType;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.ClubRepository;
import com.coachrun.repository.WorkoutTemplateRepository;
import com.coachrun.service.SignatureSessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Quelle séance la page d'un coach montre, et ce qu'elle laisse dans la bibliothèque. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SignatureSessionTest {

    private static final String INTERVALS = """
            {"warmup":[{"type":"warmup","durationS":1200,"rpe":3}],
             "main":[{"type":"intervals","reps":6,"distanceM":1000,"rpe":7,"note":"Nina : attention au tendon",
                      "recovery":{"type":"jog","durationS":90}}]}""";
    private static final String EASY = "{\"main\":[{\"type\":\"easy\",\"durationS\":2400,\"rpe\":2}]}";

    @Autowired private SignatureSessionService service;
    @Autowired private WorkoutTemplateRepository templates;
    @Autowired private ClubRepository clubs;

    private Club club;
    private CoachProfile profile;

    @BeforeEach
    void setUp() {
        club = club(true);
        User coach = new User();
        coach.setFullName("Claire Vasseur");
        coach.setRole(UserRole.HEAD_COACH);
        coach.setClub(club);
        profile = new CoachProfile();
        profile.setCoach(coach);
    }

    private Club club(boolean solo) {
        Club c = new Club();
        c.setName("Espace");
        c.setSlug("espace-" + UUID.randomUUID());
        c.setSoloPractice(solo);
        return clubs.save(c);
    }

    private WorkoutTemplate template(Club owner, String name, int uses, String structure) {
        WorkoutTemplate t = new WorkoutTemplate();
        t.setClub(owner);
        t.setName(name);
        t.setTitle(name);
        t.setType(WorkoutType.INTERVALS);
        t.setUseCount(uses);
        t.setStructureJson(structure);
        return templates.saveAndFlush(t);
    }

    /** Le nom de travail et la note portent celui d'une athlète : ni l'un ni l'autre ne sortent. */
    @Test
    void theMostGivenSessionShowsItsEffortsNotItsWorkingName() {
        template(club, "Footing", 40, EASY);
        template(club, "Séance de Nina", 7, INTERVALS);

        SignatureSessionResponse s = service.forProfile(profile);

        assertThat(s.name()).isEqualTo("6 × 1000 m");
        assertThat(s.caption()).isEqualTo("La séance que Claire donne le plus souvent, hors footings");
        assertThat(s.toString()).doesNotContain("Nina");
    }

    /** Les modèles fournis à l'ouverture sont les mêmes pour tous : non donnés, ils ne disent rien du coach. */
    @Test
    void anUnusedLibraryShowsNothing() {
        template(club, "Modèle fourni", 0, INTERVALS);
        assertThat(service.forProfile(profile)).isNull();
    }

    /** Dans un club, le compteur additionne tous les coachs : la page n'attribue pas la séance à un seul. */
    @Test
    void inAClubTheCaptionDoesNotClaimWhatIsNotMeasured() {
        club.setSoloPractice(false);
        template(club, "Fractionné", 7, INTERVALS);
        assertThat(service.forProfile(profile).caption()).isEqualTo("Une séance de sa bibliothèque");
    }

    @Test
    void theCoachChoosesNamesAndHides() {
        WorkoutTemplate chosen = template(club, "Mes six mille", 0, INTERVALS);
        service.apply(profile, new SignatureSettingsRequest(chosen.getId(), " Je commence par elle. ", false));

        assertThat(service.forProfile(profile).name()).isEqualTo("Mes six mille");
        assertThat(service.forProfile(profile).note()).isEqualTo("Je commence par elle.");

        service.apply(profile, new SignatureSettingsRequest(chosen.getId(), null, true));
        assertThat(service.forProfile(profile)).isNull();
    }

    @Test
    void anotherSpacesSessionCannotBeShown() {
        WorkoutTemplate foreign = template(club(true), "Ailleurs", 9, INTERVALS);
        assertThatThrownBy(() -> service.apply(profile, new SignatureSettingsRequest(foreign.getId(), null, false)))
                .isInstanceOf(NotFoundException.class);

        // Le coach a changé d'espace depuis son choix : la séance de l'ancien n'est plus la sienne.
        profile.setSignatureTemplateId(foreign.getId());
        assertThat(service.forProfile(profile)).isNull();
    }
}
