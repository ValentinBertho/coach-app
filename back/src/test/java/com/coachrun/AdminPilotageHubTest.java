package com.coachrun;

import com.coachrun.config.ErrorEventCapture;
import com.coachrun.entity.DeviceConnection;
import com.coachrun.entity.ErrorEvent;
import com.coachrun.entity.enums.DeviceProvider;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.ErrorEventStatus;
import com.coachrun.repository.DeviceConnectionRepository;
import com.coachrun.repository.ErrorEventRepository;
import com.coachrun.repository.PageUsageDailyRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.service.DemoSeedService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Le hub de pilotage du back-office : temps passé par écran, journal d'erreurs, montres.
 *
 * <p>Comptes créés pour chaque test, et contenus uniques (messages, routes) : les classes de test
 * partagent la même base, et un test qui compterait des lignes globales dépendrait de l'ordre.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminPilotageHubTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private UserRepository userRepository;
    @Autowired private PageUsageDailyRepository pageUsageRepository;
    @Autowired private ErrorEventRepository errorEventRepository;
    @Autowired private DeviceConnectionRepository deviceConnectionRepository;
    @Autowired private ErrorEventCapture errorEventCapture;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // --- Temps par écran ----------------------------------------------------------------------

    @Test
    void timeSpentOnAScreenShowsUpPerScreenAndPerAccount() throws Exception {
        String email = "pilotage-" + UUID.randomUUID() + "@test.fr";
        String token = "Bearer " + registerCoach(email);
        String route = "/app/pilotage-" + UUID.randomUUID().toString().substring(0, 8) + "/:athleteId";

        sendPages(token, route, 120, 2).andExpect(status().isNoContent());
        // Un second lot le même jour se cumule sur la même ligne.
        sendPages(token, route, 30, 1).andExpect(status().isNoContent());

        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        JsonNode usage = json(mvc.perform(get("/admin/usage/pages").param("days", "7")
                .header("Authorization", admin)).andExpect(status().isOk()));
        JsonNode row = find(usage.get("routes"), "route", route);
        assertThat(row).as("l'écran mesuré figure dans le classement").isNotNull();
        assertThat(row.get("seconds").asLong()).isEqualTo(150);
        assertThat(row.get("views").asLong()).isEqualTo(3);
        assertThat(row.get("users").asLong()).isEqualTo(1);
        assertThat(row.get("coachSeconds").asLong()).isEqualTo(150);

        UUID userId = userRepository.findByEmailIgnoreCase(email).orElseThrow().getId();
        JsonNode mine = json(mvc.perform(get("/admin/users/{id}/page-usage", userId)
                .header("Authorization", admin)).andExpect(status().isOk()));
        assertThat(find(mine, "route", route).get("seconds").asLong()).isEqualTo(150);
    }

    @Test
    void aRealUrlIsRefusedOnlyRoutePatternsAreAccepted() throws Exception {
        String token = "Bearer " + registerCoach("pilotage-" + UUID.randomUUID() + "@test.fr");
        // Un point, un « ? » : ce n'est pas un modèle de route, c'est une adresse.
        sendPages(token, "/app/athletes/3f2a?tab=zones", 10, 1).andExpect(status().isBadRequest());
        sendPages(token, "/app/x", 99_999, 1).andExpect(status().isBadRequest());
    }

    @Test
    void anAdministratorsOwnBrowsingIsNotMeasured() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        String route = "/admin/pilotage-" + UUID.randomUUID().toString().substring(0, 8);
        sendPages(admin, route, 60, 1).andExpect(status().isNoContent());

        JsonNode usage = json(mvc.perform(get("/admin/usage/pages").header("Authorization", admin))
                .andExpect(status().isOk()));
        assertThat(find(usage.get("routes"), "route", route)).isNull();
    }

    @Test
    void usageScreensAreForAdministratorsOnly() throws Exception {
        String token = "Bearer " + registerCoach("pilotage-" + UUID.randomUUID() + "@test.fr");
        mvc.perform(get("/admin/usage/pages").header("Authorization", token)).andExpect(status().isForbidden());
        mvc.perform(get("/admin/errors").header("Authorization", token)).andExpect(status().isForbidden());
    }

    // --- Journal d'erreurs --------------------------------------------------------------------

    @Test
    void aBrowserErrorIsGroupedAndReopensWhenItComesBackAfterBeingResolved() throws Exception {
        String token = "Bearer " + registerCoach("pilotage-" + UUID.randomUUID() + "@test.fr");
        String message = "Cannot read properties of undefined (reading 'zones') " + UUID.randomUUID();

        sendClientError(token, message).andExpect(status().isNoContent());
        sendClientError(token, message).andExpect(status().isNoContent());

        ErrorEvent event = clientEvent(message);
        assertThat(event.getOccurrences()).as("deux occurrences, une seule ligne").isEqualTo(2);
        assertThat(event.getStatus()).isEqualTo(ErrorEventStatus.OPEN);

        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        mvc.perform(patch("/admin/errors/{id}", event.getId()).header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"RESOLVED\",\"note\":\"corrigé\"}"))
                .andExpect(status().isOk());
        assertThat(clientEvent(message).getStatus()).isEqualTo(ErrorEventStatus.RESOLVED);

        sendClientError(token, message).andExpect(status().isNoContent());
        ErrorEvent back = clientEvent(message);
        assertThat(back.getStatus()).as("une erreur résolue qui revient se rouvre").isEqualTo(ErrorEventStatus.OPEN);
        assertThat(back.isReopened()).isTrue();
        assertThat(back.getNote()).isEqualTo("corrigé");

        JsonNode list = json(mvc.perform(get("/admin/errors").param("status", "OPEN")
                .header("Authorization", admin)).andExpect(status().isOk()));
        assertThat(find(list.get("content"), "id", back.getId().toString())).isNotNull();
    }

    @Test
    void anErrorLoggedByTheServerLandsInTheJournal() {
        String marker = UUID.randomUUID().toString();
        LoggerFactory.getLogger("com.coachrun.test.PilotageProbe")
                .error("Synchro de test en échec " + marker, new IllegalStateException("panne " + marker));
        // La file se vide aussi toutes les dix secondes sur le planificateur : on retente un peu
        // plutôt que de dépendre de qui, du test ou de la tâche, la vide le premier.
        ErrorEvent event = null;
        for (int i = 0; i < 50 && event == null; i++) {
            errorEventCapture.flush();
            event = errorEventRepository.findAll().stream()
                    .filter(e -> e.getSource() == ErrorEventSource.SERVER)
                    .filter(e -> e.getTitle().contains(marker))
                    .findFirst().orElse(null);
            if (event == null) {
                try { Thread.sleep(100); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
        }
        assertThat(event).as("l'ERROR journalisé hors requête est capté").isNotNull();
        assertThat(event.getExceptionClass()).isEqualTo(IllegalStateException.class.getName());
        assertThat(event.getStackTrace()).contains("panne " + marker);
    }

    // --- Montres ------------------------------------------------------------------------------

    @Test
    void garminAndCorosConnectionsAreVisibleInTheListAndTheFiche() throws Exception {
        var user = userRepository.findByEmailIgnoreCase(DemoSeedService.ATHLETE_EMAIL).orElseThrow();
        DeviceConnection conn = new DeviceConnection();
        conn.setAthlete(user.getAthlete());
        conn.setProvider(DeviceProvider.COROS);
        conn.setAccessToken("access");
        conn.setRefreshToken("refresh");
        conn.setExpiresAt(4_000_000_000L);
        var existing = deviceConnectionRepository
                .findByAthleteIdAndProvider(user.getAthlete().getId(), DeviceProvider.COROS);
        DeviceConnection saved = existing.orElseGet(() -> deviceConnectionRepository.save(conn));
        try {
            String admin = bearer(DemoSeedService.ADMIN_EMAIL);
            JsonNode list = json(mvc.perform(get("/admin/users").param("q", DemoSeedService.ATHLETE_EMAIL)
                    .header("Authorization", admin)).andExpect(status().isOk()));
            JsonNode row = find(list.get("content"), "email", DemoSeedService.ATHLETE_EMAIL);
            assertThat(row).isNotNull();
            assertThat(texts(row.get("watchProviders"))).contains("COROS");

            JsonNode detail = json(mvc.perform(get("/admin/users/{id}/detail", user.getId())
                    .header("Authorization", admin)).andExpect(status().isOk()));
            assertThat(texts(detail.get("usage").get("watch").get("connections"), "provider")).contains("COROS");
        } finally {
            if (existing.isEmpty()) {
                deviceConnectionRepository.delete(saved);
            }
        }
    }

    // --- Outils -------------------------------------------------------------------------------

    private org.springframework.test.web.servlet.ResultActions sendPages(String bearer, String route,
                                                                        long seconds, int views) throws Exception {
        return mvc.perform(post("/usage/pages").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("entries",
                        List.of(Map.of("route", route, "seconds", seconds, "views", views))))));
    }

    private org.springframework.test.web.servlet.ResultActions sendClientError(String bearer, String message)
            throws Exception {
        return mvc.perform(post("/usage/client-errors").header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                        "name", "TypeError", "message", message,
                        "stack", "TypeError: boom\n    at main.js:1:1",
                        "route", "/app/athletes/:athleteId/zones", "appVersion", "0.6.0"))));
    }

    private ErrorEvent clientEvent(String message) {
        return errorEventRepository.findAll().stream()
                .filter(e -> e.getSource() == ErrorEventSource.CLIENT)
                .filter(e -> e.getLastMessage() != null && e.getLastMessage().equals(message))
                .findFirst().orElseThrow();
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

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }

    private static List<String> texts(JsonNode array, String field) {
        return StreamSupport.stream(array.spliterator(), false).map(n -> n.get(field).asText()).toList();
    }
}
