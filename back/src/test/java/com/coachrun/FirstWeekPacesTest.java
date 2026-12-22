package com.coachrun;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * La première semaine d'un coach : son athlète doit recevoir des allures dès la première séance,
 * avec le modèle de zones que l'application lui a choisi (vitesses critiques).
 */
@SpringBootTest
@ActiveProfiles("test")
class FirstWeekPacesTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private com.coachrun.service.ClockService clock;

    private MockMvc mvc;
    private String bearer;
    private String clubId;

    @BeforeEach
    void newCoach() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        JsonNode auth = objectMapper.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"fw-%s@test.fr","password":"password1234","fullName":"Coach","termsAccepted":true,"clubName":"FW %s"}
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andReturn().getResponse().getContentAsString());
        bearer = "Bearer " + auth.get("accessToken").asText();
        clubId = auth.get("user").get("clubId").asText();
    }

    /** VMA 16 km/h : le modèle par défaut n'en tirait rien, chaque séance partait « à renseigner ». */
    @Test
    void aVmaAloneGivesPacesToTheFirstSession() throws Exception {
        String athleteId = createAthlete(",\"vma\":16");
        JsonNode calc = plannedCalc(athleteId, schedule(athleteId, "Endurance 1 h"));

        assertThat(calc.get("computable").asBoolean()).isTrue();
        // EF à 65–80 % d'une vitesse de 16 km/h (3'45/km) : 4'41 à 5'46 au km.
        assertThat(calc.get("paceMinSecPerKm").asInt()).isBetween(278, 284);
        assertThat(calc.get("paceMaxSecPerKm").asInt()).isBetween(343, 350);
    }

    @Test
    void addingARaceTimeUpdatesTheSessionsAlreadyPlanned() throws Exception {
        String athleteId = createAthlete("");
        String workoutId = schedule(athleteId, "Endurance 1 h");
        assertThat(plannedCalc(athleteId, workoutId).get("computable").asBoolean()).isFalse();
        assertThat(guide().get("reference").asBoolean()).isFalse();
        assertThat(guide().get("sessionPlanned").asBoolean()).isTrue();

        post("/clubs/{c}/athletes/{a}/performances", "{\"distance\":\"D10KM\",\"timeSeconds\":2730}", athleteId);

        JsonNode calc = plannedCalc(athleteId, workoutId);
        assertThat(calc.get("computable").asBoolean()).isTrue();
        // 10 km en 45'30 : 4'33/km en course, l'endurance est nettement plus lente.
        assertThat(calc.get("paceMinSecPerKm").asInt()).isGreaterThan(290);
        // La séance porte une allure : le guide de démarrage s'efface.
        assertThat(guide()).isNull();
    }

    /** Un chrono prime sur la VMA : la valeur mesurée remplace l'estimation. */
    @Test
    void aRaceTimeTakesOverTheVma() throws Exception {
        String athleteId = createAthlete(",\"vma\":20");
        String workoutId = schedule(athleteId, "Endurance 1 h");
        int fromVma = plannedCalc(athleteId, workoutId).get("paceMinSecPerKm").asInt();

        post("/clubs/{c}/athletes/{a}/performances", "{\"distance\":\"D10KM\",\"timeSeconds\":3300}", athleteId);

        assertThat(plannedCalc(athleteId, workoutId).get("paceMinSecPerKm").asInt()).isGreaterThan(fromVma + 60);
    }

    @Test
    void theGuideStartsWithTheAthlete() throws Exception {
        assertThat(guide().get("athleteId").isNull()).isTrue();
        String athleteId = createAthlete(",\"vma\":16");
        assertThat(guide().get("athleteId").asText()).isEqualTo(athleteId);
        assertThat(guide().get("reference").asBoolean()).isTrue();
        assertThat(guide().get("sessionPlanned").asBoolean()).isFalse();
    }

    private String createAthlete(String extra) throws Exception {
        return post("/clubs/{c}/athletes", "{\"firstName\":\"Lea\",\"lastName\":\"Run\"" + extra + "}")
                .get("id").asText();
    }

    private String schedule(String athleteId, String templateName) throws Exception {
        for (JsonNode t : read(get("/clubs/{c}/workout-templates?size=50", clubId)).get("content")) {
            if (t.get("name").asText().equals(templateName)) {
                return post("/clubs/{c}/athletes/{a}/workout-templates/" + t.get("id").asText() + "/schedule",
                        "{\"date\":\"" + clock.today().plusDays(1) + "\"}", athleteId).get("id").asText();
            }
        }
        throw new AssertionError("Séance absente de la bibliothèque : " + templateName);
    }

    private JsonNode plannedCalc(String athleteId, String workoutId) throws Exception {
        return read(get("/clubs/{c}/athletes/{a}/workouts/{w}/prescription", clubId, athleteId, workoutId))
                .get("calculated").get("main").get(0).get("calc");
    }

    /** L'état du guide, ou {@code null} quand il a disparu. */
    private JsonNode guide() throws Exception {
        JsonNode g = read(get("/clubs/{c}/dashboard", clubId)).get("gettingStarted");
        return g == null || g.isNull() ? null : g;
    }

    private JsonNode post(String url, String body, String... ids) throws Exception {
        Object[] vars = new Object[ids.length + 1];
        vars[0] = clubId;
        System.arraycopy(ids, 0, vars, 1, ids.length);
        return read(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url, vars)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        return objectMapper.readTree(mvc.perform(request.header("Authorization", bearer))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString());
    }
}
