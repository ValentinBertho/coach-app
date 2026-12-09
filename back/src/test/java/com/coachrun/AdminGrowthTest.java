package com.coachrun;

import com.coachrun.entity.Announcement;
import com.coachrun.entity.Club;
import com.coachrun.entity.ErrorEvent;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AnnouncementKind;
import com.coachrun.entity.enums.ClubStatus;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.repository.AnnouncementRepository;
import com.coachrun.repository.ClubRepository;
import com.coachrun.repository.ErrorEventRepository;
import com.coachrun.repository.FunnelCounterRepository;
import com.coachrun.repository.KpiSnapshotRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.service.AdminGrowthService;
import com.coachrun.service.AdminTechService;
import com.coachrun.service.AutoNudgeService;
import com.coachrun.service.DemoSeedService;
import com.coachrun.service.ErrorAlertService;
import com.coachrun.service.FunnelCounterService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pilotage, lot C : alerte sur pic d'erreurs, versions installées, photo hebdomadaire, origine des
 * inscriptions, conversion des essais, NPS et relances automatiques.
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminGrowthTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private UserRepository userRepository;
    @Autowired private ClubRepository clubRepository;
    @Autowired private ErrorEventRepository errorEvents;
    @Autowired private ErrorAlertService errorAlerts;
    @Autowired private AnnouncementRepository announcements;
    @Autowired private AutoNudgeService nudges;
    @Autowired private AdminGrowthService growth;
    @Autowired private KpiSnapshotRepository snapshots;
    @Autowired private FunnelCounterService funnelCounters;
    @Autowired private FunnelCounterRepository counterRepository;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void anErrorSpikeAlertsOnceAndAQuietErrorDoesNot() {
        Instant now = Instant.now();
        ErrorEvent loud = error("Pic " + UUID.randomUUID(), 25, now.minus(Duration.ofMinutes(20)));
        ErrorEvent quiet = error("Calme " + UUID.randomUUID(), 5, now.minus(Duration.ofMinutes(20)));
        // Ancienne erreur, revenue un peu : sa fenêtre repart de son compteur, pas de zéro.
        ErrorEvent old = error("Ancienne " + UUID.randomUUID(), 500, now.minus(Duration.ofDays(3)));

        assertThat(errorAlerts.check()).isGreaterThanOrEqualTo(1);
        assertThat(errorEvents.findById(loud.getId()).orElseThrow().getAlertedAt()).isNotNull();
        assertThat(errorEvents.findById(quiet.getId()).orElseThrow().getAlertedAt()).isNull();
        ErrorEvent oldAfter = errorEvents.findById(old.getId()).orElseThrow();
        assertThat(oldAfter.getAlertedAt()).isNull();
        assertThat(oldAfter.getAlertBaseline()).isEqualTo(500);

        // Elle continue : pas de seconde alerte avant 6 heures.
        ErrorEvent again = errorEvents.findById(loud.getId()).orElseThrow();
        Instant first = again.getAlertedAt();
        again.setOccurrences(again.getOccurrences() + 40);
        errorEvents.save(again);
        errorAlerts.check();
        assertThat(errorEvents.findById(loud.getId()).orElseThrow().getAlertedAt()).isEqualTo(first);
    }

    @Test
    void signupSourceIsRecordedAndTrialsAreCounted() throws Exception {
        String email = "growth-" + UUID.randomUUID() + "@test.fr";
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signup-Source", "trial=1&ref=www.google.com&landing=%2F")
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email, "password", "password1234", "fullName", "Coach Croissance",
                                "termsAccepted", true, "clubName", "Croissance " + UUID.randomUUID()))))
                .andExpect(status().isCreated());
        User user = userRepository.findByEmailIgnoreCase(email).orElseThrow();
        assertThat(user.getSignupSource()).isEqualTo("essai");
        assertThat(user.getSignupDetail()).isEqualTo("www.google.com");

        String other = "growth-" + UUID.randomUUID() + "@test.fr";
        mvc.perform(post("/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signup-Source", "landing=%2Fcoachs%2Fclaire")
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", other, "password", "password1234", "fullName", "Coach Annuaire",
                                "termsAccepted", true, "clubName", "Annuaire " + UUID.randomUUID()))))
                .andExpect(status().isCreated());
        assertThat(userRepository.findByEmailIgnoreCase(other).orElseThrow().getSignupSource()).isEqualTo("annuaire");

        long before = counterRepository.sumSince(FunnelCounterService.TRIAL_STARTED, LocalDate.now().minusDays(1));
        funnelCounters.increment(FunnelCounterService.TRIAL_STARTED);
        funnelCounters.increment(FunnelCounterService.TRIAL_STARTED);
        assertThat(counterRepository.sumSince(FunnelCounterService.TRIAL_STARTED, LocalDate.now().minusDays(1)))
                .isEqualTo(before + 2);

        JsonNode sources = json(mvc.perform(get("/admin/growth/sources?days=30")
                .header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))).andExpect(status().isOk()));
        assertThat(sources.get("trialSignups").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(sources.get("trialsStarted").asLong()).isGreaterThanOrEqualTo(2);
        boolean hasDirectory = false;
        for (JsonNode s : sources.get("sources")) {
            if ("annuaire".equals(s.path("source").asText())) hasDirectory = s.get("coaches").asLong() >= 1;
        }
        assertThat(hasDirectory).isTrue();
    }

    @Test
    void npsBannerTakesAScoreOnceAndTheAdminSeesTheResult() throws Exception {
        Announcement a = new Announcement();
        a.setTitle("Recommanderais-tu Darilab ? " + UUID.randomUUID());
        a.setKind(AnnouncementKind.NPS);
        a.setStartsAt(Instant.now().minus(Duration.ofHours(1)));
        announcements.save(a);
        String coach = bearer(DemoSeedService.HEAD_COACH_EMAIL);

        mvc.perform(post("/announcements/" + a.getId() + "/answer").header("Authorization", coach)
                .contentType(MediaType.APPLICATION_JSON).content("{\"score\":11}")).andExpect(status().isBadRequest());
        mvc.perform(post("/announcements/" + a.getId() + "/answer").header("Authorization", coach)
                .contentType(MediaType.APPLICATION_JSON).content("{\"score\":6}")).andExpect(status().isNoContent());
        // Répondre à nouveau corrige la note, sans compter deux fois.
        mvc.perform(post("/announcements/" + a.getId() + "/answer").header("Authorization", coach)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"score\":10,\"comment\":\"Le calendrier est top\"}")).andExpect(status().isNoContent());

        JsonNode nps = json(mvc.perform(get("/admin/announcements/" + a.getId() + "/nps")
                .header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))).andExpect(status().isOk()));
        assertThat(nps.get("answers").asLong()).isEqualTo(1);
        assertThat(nps.get("nps").asInt()).isEqualTo(100);
        assertThat(nps.get("distribution").get(10).asLong()).isEqualTo(1);
        assertThat(nps.get("verbatims").get(0).get("comment").asText()).isEqualTo("Le calendrier est top");

        // Le bandeau ne revient plus une fois la note donnée.
        String current = mvc.perform(get("/announcements/current").header("Authorization", coach))
                .andReturn().getResponse().getContentAsString();
        assertThat(current).doesNotContain(a.getId().toString());
    }

    @Test
    void autoNudgesStayOffUntilTurnedOnThenGoOncePerCoach() throws Exception {
        Club club = new Club();
        club.setName("Relance " + UUID.randomUUID());
        club.setSlug("relance-" + UUID.randomUUID());
        club.setStatus(ClubStatus.ACTIVE);
        club = clubRepository.save(club);
        User coach = new User();
        coach.setEmail("relance-" + UUID.randomUUID() + "@test.fr");
        coach.setFullName("Camille Relance");
        coach.setRole(UserRole.HEAD_COACH);
        coach.setStatus(UserStatus.ACTIVE);
        coach.setPasswordHash("{noop}x");
        coach.setClub(club);
        coach = userRepository.save(coach);
        jdbc.update("update users set created_at = ? where id = ?",
                java.sql.Timestamp.from(Instant.now().minus(Duration.ofDays(4))), coach.getId());
        UUID id = coach.getId();
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);

        mvc.perform(put("/admin/growth/nudges").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isOk());
        assertThat(nudges.candidates()).anyMatch(c -> c.coach().getId().equals(id)
                && c.kind().equals(AutoNudgeService.NO_ATHLETE));
        assertThat(nudges.run()).isZero();

        JsonNode on = json(mvc.perform(put("/admin/growth/nudges").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}")).andExpect(status().isOk()));
        assertThat(on.get("enabled").asBoolean()).isTrue();
        assertThat(nudges.run()).isGreaterThanOrEqualTo(1);
        assertThat(nudges.candidates()).noneMatch(c -> c.coach().getId().equals(id));
        mvc.perform(put("/admin/growth/nudges").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isOk());
    }

    @Test
    void weeklySnapshotFillsTheHistoryWithoutRewritingAWeek() throws Exception {
        growth.snapshot();
        long count = snapshots.count();
        assertThat(growth.snapshot()).isZero();
        assertThat(snapshots.count()).isEqualTo(count);
        JsonNode history = json(mvc.perform(get("/admin/growth/history?weeks=12")
                .header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))).andExpect(status().isOk()));
        assertThat(history.get("weeks").size()).isGreaterThanOrEqualTo(1);
        assertThat(history.get("metrics").get(0).get("key").asText()).isEqualTo("coaches-active");
    }

    @Test
    void versionsAreComparedPartByPart() throws Exception {
        assertThat(AdminTechService.compareVersions("0.10.0", "0.9.0")).isPositive();
        assertThat(AdminTechService.compareVersions("0.9.0", "0.9.0")).isZero();
        assertThat(AdminTechService.compareVersions("dev", "0.9.0")).isNegative();
        JsonNode v = json(mvc.perform(get("/admin/tech/versions?days=30")
                .header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))).andExpect(status().isOk()));
        assertThat(v.has("versions")).isTrue();
        assertThat(v.has("platforms")).isTrue();
    }

    private ErrorEvent error(String title, long occurrences, Instant firstSeen) {
        ErrorEvent e = new ErrorEvent();
        e.setFingerprint(UUID.randomUUID().toString().replace("-", ""));
        e.setSource(ErrorEventSource.values()[0]);
        e.setTitle(title);
        e.setOccurrences(occurrences);
        e.setFirstSeenAt(firstSeen);
        e.setLastSeenAt(Instant.now());
        return errorEvents.save(e);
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
