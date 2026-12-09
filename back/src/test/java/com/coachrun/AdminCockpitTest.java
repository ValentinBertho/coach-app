package com.coachrun;

import com.coachrun.entity.Club;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Le cockpit du tableau de bord admin : indicateurs sur 12 semaines, cibles, santé de
 * l'exploitation, fil du jour, offre des clubs. La base est partagée entre classes : on ne vérifie
 * que la forme des réponses et ce que le test a lui-même créé.
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminCockpitTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private ClubRepository clubRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void everyBlockAnswersForAnAdministratorOnly() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        String coach = "Bearer " + registerCoach("cockpit-" + UUID.randomUUID() + "@test.fr");
        for (String path : List.of("/admin/cockpit/kpis", "/admin/cockpit/health", "/admin/cockpit/tasks",
                "/admin/cockpit/feed")) {
            mvc.perform(get(path).header("Authorization", admin)).andExpect(status().isOk());
            mvc.perform(get(path).header("Authorization", coach)).andExpect(status().isForbidden());
        }
    }

    @Test
    void sixIndicatorsWithTwelveWeeksAndEditableTargets() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        JsonNode kpis = json(mvc.perform(get("/admin/cockpit/kpis").header("Authorization", admin))
                .andExpect(status().isOk()));
        assertThat(kpis.get("kpis")).hasSize(6);
        JsonNode coaches = find(kpis.get("kpis"), "coaches-active");
        assertThat(coaches.get("points")).hasSize(12);
        assertThat(coaches.get("points").get(11).get("partial").asBoolean()).as("semaine en cours").isTrue();
        assertThat(coaches.get("value").asDouble()).as("l'admin vient de se connecter, mais il n'est pas coach")
                .isGreaterThanOrEqualTo(0);
        assertThat(kpis.get("offers")).hasSize(4);

        mvc.perform(put("/admin/cockpit/targets/sessions-done").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":0.8}"))
                .andExpect(status().isNoContent());
        kpis = json(mvc.perform(get("/admin/cockpit/kpis").header("Authorization", admin)));
        assertThat(find(kpis.get("kpis"), "sessions-done").get("target").asDouble()).isEqualTo(0.8);

        mvc.perform(delete("/admin/cockpit/targets/sessions-done").header("Authorization", admin))
                .andExpect(status().isNoContent());
        kpis = json(mvc.perform(get("/admin/cockpit/kpis").header("Authorization", admin)));
        assertThat(find(kpis.get("kpis"), "sessions-done").get("target").isNull()).isTrue();

        mvc.perform(put("/admin/cockpit/targets/inconnu").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":3}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void healthListsTheScheduledTasks() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        JsonNode tasks = json(mvc.perform(get("/admin/cockpit/tasks").header("Authorization", admin))
                .andExpect(status().isOk()));
        assertThat(tasks.get("tasks").size()).as("les @Scheduled de l'application").isPositive();
        JsonNode health = json(mvc.perform(get("/admin/cockpit/health").header("Authorization", admin)));
        assertThat(health.get("tasks").asLong()).isEqualTo(tasks.get("tasks").size());
    }

    @Test
    void aNewCoachShowsInTheFeed() throws Exception {
        String email = "cockpit-" + UUID.randomUUID() + "@test.fr";
        registerCoach(email);
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        JsonNode feed = json(mvc.perform(get("/admin/cockpit/feed").header("Authorization", admin))
                .andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode item : feed) {
            if ("SIGNUP_COACH".equals(item.get("kind").asText()) && email.equals(item.path("detail").asText(""))
                    || item.path("title").asText("").contains("Coach Cockpit")) {
                found = true;
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    void theOfferIsSetFromTheClubFileAndCounted() throws Exception {
        Club club = new Club();
        club.setName("Offre " + UUID.randomUUID());
        club.setSlug("offre-" + UUID.randomUUID());
        club.setStatus(ClubStatus.ACTIVE);
        club = clubRepository.save(club);
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);

        JsonNode before = json(mvc.perform(get("/admin/cockpit/kpis").header("Authorization", admin)));
        long paidBefore = find(before.get("kpis"), "paid-clubs").get("value").asLong();

        JsonNode detail = json(mvc.perform(put("/admin/clubs/" + club.getId() + "/offer").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offer\":\"PAID\",\"endsAt\":\"2027-06-30\",\"note\":\"Abonnement annuel\"}"))
                .andExpect(status().isOk()));
        assertThat(detail.get("offer").asText()).isEqualTo("PAID");
        assertThat(detail.get("offerLabel").asText()).isEqualTo("Payant");
        assertThat(detail.get("offerEndsAt").asText()).isEqualTo("2027-06-30");

        JsonNode after = json(mvc.perform(get("/admin/cockpit/kpis").header("Authorization", admin)));
        assertThat(find(after.get("kpis"), "paid-clubs").get("value").asLong()).isEqualTo(paidBefore + 1);

        mvc.perform(put("/admin/clubs/" + club.getId() + "/offer").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"offer\":\"NOPE\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cronExpressionsReadInPlainFrench() {
        assertThat(com.coachrun.service.AdminCockpitService.cronLabel("0 30 3 * * *")).isEqualTo("chaque jour à 3 h 30");
        assertThat(com.coachrun.service.AdminCockpitService.cronLabel("0 0 8 * * MON")).isEqualTo("le lundi à 8 h");
        assertThat(com.coachrun.service.AdminCockpitService.cronLabel("0 */15 * * * *")).isEqualTo("toutes les 15 min");
        assertThat(com.coachrun.service.AdminCockpitService.cronLabel("0 7 * * * *")).isEqualTo("chaque heure à h07");
        assertThat(com.coachrun.service.AdminCockpitService.cronLabel("0 0 18 * * SUN")).isEqualTo("le dimanche à 18 h");
        assertThat(com.coachrun.service.AdminCockpitService.cronLabel("0 0 1 1 * *")).isEqualTo("0 0 1 1 * *");
    }

    private static JsonNode find(JsonNode kpis, String key) {
        for (JsonNode k : kpis) if (key.equals(k.get("key").asText())) return k;
        throw new AssertionError("indicateur absent : " + key);
    }

    private String registerCoach(String email) throws Exception {
        JsonNode auth = json(mvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", "password1234",
                                "fullName", "Coach Cockpit", "termsAccepted", true,
                                "clubName", "Cockpit " + UUID.randomUUID()))))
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
