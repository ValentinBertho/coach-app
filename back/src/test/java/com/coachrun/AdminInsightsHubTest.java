package com.coachrun;

import com.coachrun.repository.UserActivityDayRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.service.ApiTimingRecorder;
import com.coachrun.service.ClockService;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Les indicateurs du hub de pilotage (entonnoir, cohortes, adoption, coachs et athlètes à suivre,
 * retours, synchros, temps de réponse), le résumé hebdomadaire et les annonces dans l'app.
 *
 * <p>Comptes et contenus uniques par test : la base est partagée entre classes, un test ne compte
 * donc jamais de totaux globaux, seulement la présence de ce qu'il a lui-même créé.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminInsightsHubTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private UserRepository userRepository;
    @Autowired private UserActivityDayRepository activityDays;
    @Autowired private ApiTimingRecorder timingRecorder;
    @Autowired private ClockService clock;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void everyIndicatorAnswersForAnAdministratorAndOnlyForHim() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        String coach = "Bearer " + registerCoach("insights-" + UUID.randomUUID() + "@test.fr");
        List<String> paths = List.of("/admin/insights/funnel", "/admin/insights/cohorts", "/admin/insights/adoption",
                "/admin/insights/at-risk", "/admin/insights/unplanned", "/admin/insights/feedback",
                "/admin/tech/sync", "/admin/tech/timings", "/admin/digest/preview");
        for (String path : paths) {
            mvc.perform(get(path).header("Authorization", admin)).andExpect(status().isOk());
            mvc.perform(get(path).header("Authorization", coach)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/admin/digest/send").header("Authorization", admin)).andExpect(status().isNoContent());
    }

    @Test
    void aNewCoachEntersTheFunnelAndTheCoachCohort() throws Exception {
        registerCoach("insights-" + UUID.randomUUID() + "@test.fr");
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);

        JsonNode funnel = json(mvc.perform(get("/admin/insights/funnel").param("days", "30")
                .header("Authorization", admin)).andExpect(status().isOk()));
        assertThat(funnel.get("registered").asLong()).isPositive();
        assertThat(funnel.get("steps").size()).isGreaterThan(2);

        JsonNode cohorts = json(mvc.perform(get("/admin/insights/cohorts").param("role", "COACH")
                .header("Authorization", admin)).andExpect(status().isOk()));
        JsonNode last = cohorts.get("cohorts").get(0); // la plus récente en tête
        assertThat(last.get("size").asLong()).as("la cohorte de cette semaine compte le nouveau coach")
                .isPositive();
    }

    @Test
    void aVisitCountsAsAnActivityDay() throws Exception {
        String email = "insights-" + UUID.randomUUID() + "@test.fr";
        String token = "Bearer " + registerCoach(email);
        mvc.perform(get("/auth/me").header("Authorization", token));
        UUID userId = userRepository.findByEmailIgnoreCase(email).orElseThrow().getId();
        assertThat(activityDays.existsByUserIdAndActivityDay(userId, clock.today())).isTrue();
    }

    @Test
    void responseTimesAreGroupedByRoutePattern() throws Exception {
        String route = "/insights-" + UUID.randomUUID().toString().substring(0, 8) + "/{id}";
        timingRecorder.record("GET", route, 50, false);
        timingRecorder.record("GET", route, 450, false);
        timingRecorder.record("GET", route, 4000, true);
        timingRecorder.flush();

        JsonNode timings = json(mvc.perform(get("/admin/tech/timings").header("Authorization",
                bearer(DemoSeedService.ADMIN_EMAIL))).andExpect(status().isOk()));
        JsonNode row = find(timings.get("routes"), "route", route);
        assertThat(row).isNotNull();
        assertThat(row.get("calls").asLong()).isEqualTo(3);
        assertThat(row.get("maxMs").asLong()).isEqualTo(4000);
        assertThat(row.get("serverErrors").asLong()).isEqualTo(1);
    }

    // --- Annonces -----------------------------------------------------------------------------

    @Test
    void anAnnouncementReachesItsAudienceUntilDismissed() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        String title = "Nouveauté " + UUID.randomUUID();
        JsonNode created = json(mvc.perform(post("/admin/announcements").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("title", title, "audience", "COACHES",
                                "body", "Le hub de pilotage arrive.", "linkUrl", "/settings",
                                "linkLabel", "Voir"))))
                .andExpect(status().isCreated()));
        String id = created.get("id").asText();
        assertThat(created.get("live").asBoolean()).isTrue();

        String coach = "Bearer " + registerCoach("insights-" + UUID.randomUUID() + "@test.fr");
        JsonNode current = json(mvc.perform(get("/announcements/current").header("Authorization", coach))
                .andExpect(status().isOk()));
        assertThat(current.get("title").asText()).isEqualTo(title);

        // Ni l'athlète (hors audience) ni l'administrateur ne la voient.
        assertThat(currentTitle(bearer(DemoSeedService.ATHLETE_EMAIL))).isNotEqualTo(title);
        mvc.perform(get("/announcements/current").header("Authorization", admin)).andExpect(status().isNoContent());

        mvc.perform(post("/announcements/{id}/seen", id).header("Authorization", coach))
                .andExpect(status().isNoContent());
        mvc.perform(post("/announcements/{id}/click", id).header("Authorization", coach))
                .andExpect(status().isNoContent());
        mvc.perform(post("/announcements/{id}/dismiss", id).header("Authorization", coach))
                .andExpect(status().isNoContent());
        assertThat(currentTitle(coach)).as("fermée, elle ne revient pas").isNotEqualTo(title);

        JsonNode row = find(json(mvc.perform(get("/admin/announcements").header("Authorization", admin))
                .andExpect(status().isOk())), "id", id);
        assertThat(row.get("seen").asLong()).isEqualTo(1);
        assertThat(row.get("clicked").asLong()).isEqualTo(1);
        assertThat(row.get("dismissed").asLong()).isEqualTo(1);

        mvc.perform(delete("/admin/announcements/{id}", id).header("Authorization", admin))
                .andExpect(status().isNoContent());
    }

    @Test
    void anAnnouncementLinkCannotRunScript() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("title", "Piège");
        body.put("linkUrl", "javascript:alert(1)");
        mvc.perform(post("/admin/announcements").header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
        body.put("linkUrl", "//evil.example");
        mvc.perform(post("/admin/announcements").header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdministratorsPublishAnnouncements() throws Exception {
        String coach = "Bearer " + registerCoach("insights-" + UUID.randomUUID() + "@test.fr");
        mvc.perform(post("/admin/announcements").header("Authorization", coach)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    private String currentTitle(String bearer) throws Exception {
        String body = mvc.perform(get("/announcements/current").header("Authorization", bearer))
                .andReturn().getResponse().getContentAsString();
        return body.isBlank() ? "" : objectMapper.readTree(body).get("title").asText();
    }

    private String registerCoach(String email) throws Exception {
        JsonNode auth = json(mvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", "password1234",
                                "fullName", "Coach Pilotage", "termsAccepted", true,
                                "clubName", "Pilotage " + UUID.randomUUID()))))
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

    private JsonNode json(org.springframework.test.web.servlet.ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private static JsonNode find(JsonNode array, String field, String value) {
        if (array == null) return null;
        for (JsonNode n : array) {
            if (n.hasNonNull(field) && n.get(field).asText().equals(value)) return n;
        }
        return null;
    }

}
