package com.coachrun;

import com.coachrun.entity.Workout;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.repository.WorkoutRepository;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * File d'alertes du tableau de bord coach (Chantier 3) : un athlète avec plusieurs séances
 * passées non réalisées doit remonter une alerte « séances manquées » critique.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CoachAlertsTest {

    @Autowired private WebApplicationContext context;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private WorkoutRepository workoutRepository;

    private MockMvc mvc;
    private String bearer;
    private String clubId;

    @BeforeEach
    void setUp() throws Exception {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        JsonNode auth = objectMapper.readTree(mvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + DemoSeedService.HEAD_COACH_EMAIL
                                + "\",\"password\":\"" + DemoSeedService.DEMO_PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        bearer = "Bearer " + auth.get("accessToken").asText();
        clubId = auth.get("user").get("clubId").asText();
    }

    @Test
    void missedSessionsRaiseCriticalAlert() throws Exception {
        String athleteId = objectMapper.readTree(mvc.perform(post("/clubs/{c}/athletes", clubId)
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Léa\",\"lastName\":\"Manquée\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asText();

        // 3 séances passées laissées PLANIFIÉES ⇒ « manquées ».
        for (int daysAgo : new int[]{3, 5, 7}) {
            mvc.perform(post("/clubs/{c}/athletes/{a}/workouts", clubId, athleteId)
                            .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"scheduledDate\":\"" + LocalDate.now().minusDays(daysAgo)
                                    + "\",\"type\":\"ENDURANCE\",\"title\":\"Footing\"}"))
                    .andExpect(status().isCreated());
        }

        JsonNode alerts = objectMapper.readTree(mvc.perform(
                        get("/clubs/{c}/dashboard/alerts", clubId).header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        boolean missedRed = false;
        for (JsonNode al : alerts) {
            if (athleteId.equals(al.get("athleteId").asText())
                    && "MISSED".equals(al.get("type").asText())) {
                assertThat(al.get("severity").asText()).isEqualTo("RED");
                missedRed = true;
            }
        }
        assertThat(missedRed).as("alerte « séances manquées » critique pour l'athlète").isTrue();

        // Tri par gravité : la première alerte est rouge.
        if (alerts.size() > 0) {
            assertThat(alerts.get(0).get("severity").asText()).isEqualTo("RED");
        }
    }

    /**
     * Un athlète déclaré indisponible ne doit plus alimenter les alertes que son indisponibilité
     * explique déjà.
     *
     * <p>L'indisponibilité n'était consultée par personne : les séances de la période restaient
     * planifiées, et l'athlète blessé cumulait « séances manquées », « athlète silencieux » et
     * « charge en baisse » — renvoyés en outre chaque matin par le digest. Le coach recevait tous
     * les jours le rappel d'un fait qu'il avait lui-même saisi, et cessait de lire ses alertes.</p>
     */
    @Test
    void aDeclaredUnavailabilitySilencesTheAlertsItExplains() throws Exception {
        String athleteId = objectMapper.readTree(mvc.perform(post("/clubs/{c}/athletes", clubId)
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Marc\",\"lastName\":\"Blessé\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asText();

        for (int daysAgo : new int[]{3, 5, 7}) {
            mvc.perform(post("/clubs/{c}/athletes/{a}/workouts", clubId, athleteId)
                            .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"scheduledDate\":\"" + LocalDate.now().minusDays(daysAgo)
                                    + "\",\"type\":\"ENDURANCE\",\"title\":\"Footing\"}"))
                    .andExpect(status().isCreated());
        }
        assertThat(alertTypesFor(athleteId)).contains("MISSED");

        // Le coach déclare l'absence qui couvre toute la période. Motif non médical à dessein :
        // un athlète qui n'a pas encore accepté son invitation n'a pas consenti au traitement de
        // ses données de santé, et le garde-fou refuserait « blessure ». Ce sont deux règles
        // distinctes, et la mise en sourdine des alertes ne dépend pas du motif.
        mvc.perform(post("/clubs/{c}/athletes/{a}/unavailabilities", clubId, athleteId)
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startDate\":\"" + LocalDate.now().minusDays(10)
                                + "\",\"endDate\":\"" + LocalDate.now().plusDays(10)
                                + "\",\"reason\":\"VACATION\"}"))
                .andExpect(status().isCreated());

        assertThat(alertTypesFor(athleteId))
                .as("les séances de la période d'indisponibilité ne sont plus « manquées »")
                .doesNotContain("MISSED", "SILENCE", "ACWR_LOW");
    }

    /**
     * Le tableau de bord citait les athlètes fatigués, « Ma journée » non : le même matin, deux
     * listes différentes. La fatigue déclarée lève maintenant une alerte, aux seuils de la pastille
     * de forme, dite en mots simples.
     */
    @Test
    void aReportedFatigueIsOnTheMorningList() throws Exception {
        String athleteId = objectMapper.readTree(mvc.perform(post("/clubs/{c}/athletes", clubId)
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Julie\",\"lastName\":\"Fatiguée\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asText();
        UUID workoutId = UUID.fromString(objectMapper.readTree(mvc.perform(
                        post("/clubs/{c}/athletes/{a}/workouts", clubId, athleteId)
                                .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"scheduledDate\":\"" + LocalDate.now().minusDays(1)
                                        + "\",\"type\":\"ENDURANCE\",\"title\":\"Footing\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asText());
        Workout w = workoutRepository.findById(workoutId).orElseThrow();
        w.setStatus(WorkoutStatus.COMPLETED);
        w.setRpe(6);
        w.setFatigue(6);
        workoutRepository.flush();
        assertThat(alertTypesFor(athleteId)).contains("FATIGUE");

        w.setFatigue(4);
        workoutRepository.flush();
        assertThat(alertTypesFor(athleteId)).doesNotContain("FATIGUE");
    }

    /** Types d'alerte remontés pour un athlète donné. */
    private java.util.List<String> alertTypesFor(String athleteId) throws Exception {
        JsonNode alerts = objectMapper.readTree(mvc.perform(
                        get("/clubs/{c}/dashboard/alerts", clubId).header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        java.util.List<String> types = new java.util.ArrayList<>();
        for (JsonNode al : alerts) {
            if (athleteId.equals(al.get("athleteId").asText())) {
                types.add(al.get("type").asText());
            }
        }
        return types;
    }

    /**
     * Un athlète qui vient de commencer ne doit jamais déclencher d'alerte de charge. Sa charge
     * chronique est divisée par 4 semaines dont il n'en a vécu qu'une : l'ACWR sortait à ~4,0 et
     * le cockpit affichait « risque de blessure » dès la première semaine de coaching.
     */
    @Test
    void aNewAthleteNeverRaisesAnAcwrAlert() throws Exception {
        String athleteId = objectMapper.readTree(mvc.perform(post("/clubs/{c}/athletes", clubId)
                        .header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Nino\",\"lastName\":\"Débutant\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asText();

        // Une semaine de séances réalisées et renseignées : beaucoup de charge, aucun historique.
        // Le RPE est posé directement en base — seul l'athlète peut le renseigner via l'API, et
        // ce test porte sur le calcul de charge, pas sur le parcours de retour.
        for (int daysAgo : new int[]{1, 2, 3, 4, 5, 6}) {
            UUID workoutId = UUID.fromString(objectMapper.readTree(mvc.perform(
                            post("/clubs/{c}/athletes/{a}/workouts", clubId, athleteId)
                                    .header("Authorization", bearer)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"scheduledDate\":\"" + LocalDate.now().minusDays(daysAgo)
                                            + "\",\"type\":\"ENDURANCE\",\"title\":\"Footing\""
                                            + ",\"targetDurationS\":3600}"))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                    .get("id").asText());
            Workout w = workoutRepository.findById(workoutId).orElseThrow();
            w.setRpe(7);
            w.setStatus(WorkoutStatus.COMPLETED);
        }
        workoutRepository.flush();

        JsonNode load = objectMapper.readTree(mvc.perform(
                        get("/clubs/{c}/athletes/{a}/load", clubId, athleteId)
                                .header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(load.get("ratio").isNull()).as("pas d'ACWR sans historique suffisant").isTrue();
        assertThat(load.get("ratioReady").asBoolean()).isFalse();
        // La progression reste exposée pour l'affichage « ACWR en construction — n/28 jours ».
        assertThat(load.get("historyDays").asInt()).isBetween(1, 28);
        assertThat(load.get("chronicWindowDays").asInt()).isEqualTo(28);
        // Les charges brutes restent calculées : c'est bien le ratio seul qui est suspendu.
        assertThat(load.get("acuteLoad7d").asDouble()).isPositive();

        JsonNode alerts = objectMapper.readTree(mvc.perform(
                        get("/clubs/{c}/dashboard/alerts", clubId).header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode al : alerts) {
            if (athleteId.equals(al.get("athleteId").asText())) {
                assertThat(al.get("type").asText())
                        .as("aucune alerte de charge sur un athlète neuf")
                        .isNotIn("ACWR_HIGH", "ACWR_LOW");
            }
        }
    }
}
