package com.coachrun;

import com.coachrun.entity.BetaFeedback;
import com.coachrun.entity.Club;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.FeedbackStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.repository.BetaFeedbackRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.service.AdminRelationService;
import com.coachrun.entity.enums.ClubStatus;
import com.coachrun.repository.ClubRepository;
import com.coachrun.service.DemoSeedService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Relation client du back-office : notes, étiquettes, rappels, e-mails types, fil de vie, santé
 * des clubs, réponse aux retours de bêta.
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminRelationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private ClubRepository clubRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private BetaFeedbackRepository feedbackRepository;
    @Autowired private AdminRelationService relations;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void notesTagsAndRemindersLiveOnAnAccountAndOnlyAdminsSeeThem() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        Club club = newClub();
        User coach = newCoach(club);
        String base = "/admin/relations/users/" + coach.getId();

        mvc.perform(post(base + "/notes").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"Appelée le 9 : veut importer ses 20 athlètes.\"}")).andExpect(status().isCreated());
        mvc.perform(put(base + "/tags/Pilote ").header("Authorization", admin)).andExpect(status().isNoContent());
        mvc.perform(put(base + "/tags/pilote").header("Authorization", admin)).andExpect(status().isNoContent());
        JsonNode reminder = json(mvc.perform(post(base + "/reminders").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dueOn\":\"2020-01-01\",\"body\":\"Rappeler pour l'import\"}")).andExpect(status().isCreated()));
        assertThat(reminder.get("overdue").asBoolean()).isTrue();

        JsonNode panel = json(mvc.perform(get(base).header("Authorization", admin)).andExpect(status().isOk()));
        assertThat(panel.get("tags")).hasSize(1);
        assertThat(panel.get("tags").get(0).asText()).as("étiquette normalisée").isEqualTo("pilote");
        assertThat(panel.get("notes")).hasSize(1);
        assertThat(panel.get("reminders")).hasSize(1);

        JsonNode open = json(mvc.perform(get("/admin/relations/reminders").header("Authorization", admin)));
        assertThat(contains(open, "id", reminder.get("id").asText())).isTrue();
        JsonNode overview = json(mvc.perform(get("/admin/overview").header("Authorization", admin)));
        assertThat(contains(overview.get("signals"), "key", "reminders-due")).isTrue();

        mvc.perform(patch("/admin/relations/reminders/" + reminder.get("id").asText()).param("done", "true")
                .header("Authorization", admin)).andExpect(status().isNoContent());
        open = json(mvc.perform(get("/admin/relations/reminders").header("Authorization", admin)));
        assertThat(contains(open, "id", reminder.get("id").asText())).isFalse();

        JsonNode tagged = json(mvc.perform(get("/admin/relations/tagged").param("tag", "pilote").header("Authorization", admin)));
        assertThat(contains(tagged, "targetId", coach.getId().toString())).isTrue();

        String coachToken = "Bearer " + registerCoach();
        mvc.perform(get(base).header("Authorization", coachToken)).andExpect(status().isForbidden());

        // Le compte supprimé, sa mémoire part avec lui à la purge nocturne.
        userRepository.delete(coach);
        relations.purgeOrphans();
        mvc.perform(get("/admin/relations/tagged").param("tag", "pilote").header("Authorization", admin))
                .andExpect(status().isOk());
        assertThat(contains(json(mvc.perform(get("/admin/relations/tagged").param("tag", "pilote")
                .header("Authorization", admin))), "targetId", coach.getId().toString())).isFalse();
    }

    @Test
    void anEmailSentFromTheFileLeavesATraceInTheTimeline() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        User coach = newCoach(newClub());
        JsonNode templates = json(mvc.perform(get("/admin/relations/templates").header("Authorization", admin)));
        assertThat(templates.size()).isGreaterThanOrEqualTo(3);

        mvc.perform(post("/admin/users/" + coach.getId() + "/email").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subject\":\"Un coup de main ?\",\"body\":\"Bonjour,\\n\\nOn s'appelle ?\"}"))
                .andExpect(status().isCreated());

        JsonNode panel = json(mvc.perform(get("/admin/relations/users/" + coach.getId()).header("Authorization", admin)));
        JsonNode note = panel.get("notes").get(0);
        assertThat(note.get("kind").asText()).isEqualTo("EMAIL");
        mvc.perform(delete("/admin/relations/notes/" + note.get("id").asText()).header("Authorization", admin))
                .andExpect(status().isBadRequest());

        JsonNode timeline = json(mvc.perform(get("/admin/users/" + coach.getId() + "/timeline")
                .header("Authorization", admin)).andExpect(status().isOk()));
        assertThat(contains(timeline, "kind", "SIGNUP")).isTrue();
        assertThat(contains(timeline, "kind", "ADMIN_MAIL")).isTrue();
    }

    @Test
    void everyRealClubGetsAHealthScoreFromZeroToHundred() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        Club club = newClub();
        newCoach(club);
        JsonNode list = json(mvc.perform(get("/admin/clubs/health").header("Authorization", admin)).andExpect(status().isOk()));
        assertThat(list.size()).isPositive();
        for (JsonNode c : list) {
            assertThat(c.get("score").asInt()).isBetween(0, 100);
            assertThat(c.get("parts")).hasSize(4);
        }
        JsonNode mine = json(mvc.perform(get("/admin/clubs/" + club.getId() + "/health").header("Authorization", admin)));
        assertThat(mine.get("level").asText()).as("club sans athlète").isEqualTo("EMPTY");
        for (int i = 1; i < list.size(); i++) {
            assertThat(list.get(i).get("score").asInt()).isGreaterThanOrEqualTo(list.get(i - 1).get("score").asInt());
        }
    }

    @Test
    void replyingToAFeedbackStoresTheReplyAndMovesItsStatus() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        User coach = newCoach(newClub());
        BetaFeedback f = new BetaFeedback();
        f.setUserId(coach.getId());
        f.setMessage("Ce serait bien d'exporter le calendrier.");
        f = feedbackRepository.save(f);

        mvc.perform(post("/admin/feedback/" + f.getId() + "/reply").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Bonne idée, c'est prévu pour janvier.\",\"status\":\"PLANNED\"}"))
                .andExpect(status().isNoContent());
        BetaFeedback after = feedbackRepository.findById(f.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(FeedbackStatus.PLANNED);
        assertThat(after.getReply()).contains("janvier");
        assertThat(after.getRepliedAt()).isNotNull();
    }

    private Club newClub() {
        Club club = new Club();
        club.setName("Relation " + UUID.randomUUID());
        club.setSlug("relation-" + UUID.randomUUID());
        club.setStatus(ClubStatus.ACTIVE);
        return clubRepository.save(club);
    }

    private User newCoach(Club club) {
        User coach = new User();
        coach.setEmail("relation-" + UUID.randomUUID() + "@test.fr");
        coach.setFullName("Coach Relation");
        coach.setRole(UserRole.COACH);
        coach.setStatus(UserStatus.ACTIVE);
        coach.setPasswordHash("{noop}x");
        coach.setClub(club);
        return userRepository.save(coach);
    }

    private static boolean contains(JsonNode array, String field, String value) {
        if (array == null) return false;
        for (JsonNode n : array) if (n.hasNonNull(field) && n.get(field).asText().equals(value)) return true;
        return false;
    }

    private String registerCoach() throws Exception {
        JsonNode auth = json(mvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "relation-" + UUID.randomUUID() + "@test.fr", "password", "password1234",
                                "fullName", "Coach Relation", "termsAccepted", true,
                                "clubName", "Relation " + UUID.randomUUID()))))
                .andExpect(status().isCreated()));
        return auth.get("accessToken").asText();
    }

    private String bearer(String email) throws Exception {
        JsonNode auth = json(mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\""
                                + DemoSeedService.DEMO_PASSWORD + "\"}"))
                .andExpect(status().isOk()));
        auth = MfaTestSupport.complete(mvc, context, email, auth);
        return "Bearer " + auth.get("accessToken").asText();
    }

    private JsonNode json(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }
}
