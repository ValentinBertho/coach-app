package com.coachrun;

import com.coachrun.entity.AdminConversation;
import com.coachrun.entity.Club;
import com.coachrun.entity.ClubCreationRequest;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.ClubStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.repository.AdminConversationRepository;
import com.coachrun.repository.ClubCreationRequestRepository;
import com.coachrun.repository.ClubRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.service.AdminInboxService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Messagerie de l'administration : écrire à un compte, à une demande de club ou à une adresse
 * libre ; les réponses reçues retrouvent leur fil ; seuls les administrateurs y ont accès.
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminInboxTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoSeedService demoSeedService;
    @Autowired private ClubRepository clubRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ClubCreationRequestRepository requestRepository;
    @Autowired private AdminConversationRepository conversationRepository;
    @Autowired private AdminInboxService inbox;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        demoSeedService.seed();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void anAdminWritesToAnAccountAndTheReplyComesBackInTheSameThread() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        User coach = newCoach();

        JsonNode started = json(mvc.perform(post("/admin/inbox/conversations").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("userId", coach.getId().toString(),
                        "subject", "Bienvenue sur Darilab", "body", "Bonjour Marie,\n\nBienvenue !"))))
                .andExpect(status().isCreated()));
        String id = started.get("id").asText();
        assertThat(started.get("contact").get("kind").asText()).isEqualTo("COACH");
        assertThat(started.get("messages")).hasSize(1);
        assertThat(started.get("messages").get(0).get("direction").asText()).isEqualTo("OUT");
        assertThat(started.get("messages").get(0).get("deliveryError").isNull()).isTrue();

        // Un second envoi au même compte s'ajoute au même fil.
        JsonNode again = json(mvc.perform(post("/admin/inbox/conversations").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("userId", coach.getId().toString(),
                        "subject", "Un coup de main ?", "body", "Je peux t'aider."))))
                .andExpect(status().isCreated()));
        assertThat(again.get("id").asText()).isEqualTo(id);

        // La réponse arrive sur l'adresse du fil, depuis une autre adresse : elle retrouve son fil.
        AdminConversation c = conversationRepository.findById(UUID.fromString(id)).orElseThrow();
        inbox.receive(new AdminInboxService.Inbound("re_" + UUID.randomUUID(), "Marie <autre@ailleurs.fr>",
                List.of("Darilab <r-" + c.getReplyToken() + "@in.darilab.app>"), "Re : Un coup de main ?",
                "Avec plaisir !\n\nLe jeu. 10 déc. 2026, Darilab a écrit :\n> Je peux t'aider.", null, "<m1@mail>",
                List.of("planning.pdf")));

        JsonNode unread = json(mvc.perform(get("/admin/inbox/unread").header("Authorization", admin)));
        assertThat(unread.get("count").asLong()).isGreaterThanOrEqualTo(1);
        JsonNode list = json(mvc.perform(get("/admin/inbox/conversations?filter=unread").header("Authorization", admin)));
        assertThat(contains(list, id)).isTrue();

        JsonNode thread = json(mvc.perform(get("/admin/inbox/conversations/" + id).header("Authorization", admin))
                .andExpect(status().isOk()));
        JsonNode received = thread.get("messages").get(2);
        assertThat(received.get("direction").asText()).isEqualTo("IN");
        assertThat(received.get("body").asText()).isEqualTo("Avec plaisir !");
        assertThat(received.get("quoted").asText()).contains("Je peux t'aider.");
        assertThat(received.get("otherSender").asText()).isEqualTo("autre@ailleurs.fr");
        assertThat(received.get("attachments").get(0).asText()).isEqualTo("planning.pdf");
        // L'ouvrir l'a marqué comme lu.
        assertThat(conversationRepository.findById(UUID.fromString(id)).orElseThrow().getUnreadCount()).isZero();

        JsonNode replied = json(mvc.perform(post("/admin/inbox/conversations/" + id + "/messages").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Parfait, à jeudi.\"}"))
                .andExpect(status().isOk()));
        assertThat(replied.get("messages")).hasSize(4);
        assertThat(replied.get("messages").get(3).get("subject").asText()).isEqualTo("Re : Un coup de main ?");

        // Le fil se retrouve depuis la fiche du compte.
        JsonNode forUser = json(mvc.perform(get("/admin/inbox/users/" + coach.getId()).header("Authorization", admin)));
        assertThat(contains(forUser, id)).isTrue();

        mvc.perform(patch("/admin/inbox/conversations/" + id + "?status=ARCHIVED").header("Authorization", admin))
                .andExpect(status().isNoContent());
        JsonNode archived = json(mvc.perform(get("/admin/inbox/conversations?filter=archived").header("Authorization", admin)));
        assertThat(contains(archived, id)).isTrue();
    }

    @Test
    void clubRequestsAndUnknownSendersGetTheirOwnThreads() throws Exception {
        String admin = bearer(DemoSeedService.ADMIN_EMAIL);
        ClubCreationRequest req = new ClubCreationRequest();
        req.setClubName("AC Inbox " + UUID.randomUUID().toString().substring(0, 6));
        req.setFullName("Paul Demande");
        req.setEmail("paul-" + UUID.randomUUID() + "@club.fr");
        req = requestRepository.save(req);

        JsonNode options = json(mvc.perform(get("/admin/inbox/contacts?q=Paul Demande").header("Authorization", admin)));
        assertThat(contains(options, req.getId().toString())).isTrue();

        JsonNode started = json(mvc.perform(post("/admin/inbox/conversations").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("clubRequestId", req.getId().toString(),
                        "subject", "Votre demande", "body", "Bonjour Paul"))))
                .andExpect(status().isCreated()));
        assertThat(started.get("contact").get("kind").asText()).isEqualTo("REQUEST");
        JsonNode requests = json(mvc.perform(get("/admin/inbox/conversations?filter=requests").header("Authorization", admin)));
        assertThat(contains(requests, started.get("id").asText())).isTrue();

        // Un prospect écrit directement, sans fil : un nouveau fil s'ouvre, à son nom.
        String prospect = "prospect-" + UUID.randomUUID() + "@exemple.fr";
        UUID opened = inbox.receive(new AdminInboxService.Inbound("re_" + UUID.randomUUID(),
                "Julie Prospect <" + prospect + ">", List.of("contact@darilab.app"), "Une question",
                null, "<p>Bonjour, votre outil gère-t-il les groupes ?</p>", null, List.of())).orElseThrow();
        AdminConversation c = conversationRepository.findById(opened).orElseThrow();
        assertThat(c.getEmail()).isEqualTo(prospect);
        assertThat(c.getContactName()).isEqualTo("Julie Prospect");
        JsonNode others = json(mvc.perform(get("/admin/inbox/conversations?filter=others").header("Authorization", admin)));
        assertThat(contains(others, opened.toString())).isTrue();

        // Le même e-mail rejoué par le fournisseur n'est rangé qu'une fois.
        String providerId = "re_" + UUID.randomUUID();
        AdminInboxService.Inbound twice = new AdminInboxService.Inbound(providerId, prospect, List.of(), "Re", "Encore moi", null, null, List.of());
        assertThat(inbox.receive(twice)).isPresent();
        assertThat(inbox.receive(twice)).isEmpty();

        // Écrire à une adresse libre déjà connue rejoint son fil.
        JsonNode free = json(mvc.perform(post("/admin/inbox/conversations").header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", prospect.toUpperCase(),
                        "subject", "Re : Une question", "body", "Oui, tout à fait."))))
                .andExpect(status().isCreated()));
        assertThat(free.get("id").asText()).isEqualTo(opened.toString());
    }

    @Test
    void onlyAdminsReachTheInboxAndTheWebhookIsClosedUntilConfigured() throws Exception {
        String coach = bearer(DemoSeedService.HEAD_COACH_EMAIL);
        mvc.perform(get("/admin/inbox/conversations").header("Authorization", coach)).andExpect(status().isForbidden());
        mvc.perform(get("/admin/inbox/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(post("/public/mail/inbound").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
        JsonNode status = json(mvc.perform(get("/admin/inbox/status").header("Authorization", bearer(DemoSeedService.ADMIN_EMAIL))));
        assertThat(status.get("inboundEnabled").asBoolean()).isFalse();
        assertThat(status.get("from").asText()).contains("contact@darilab.app");
    }

    private User newCoach() {
        Club club = new Club();
        club.setName("Inbox " + UUID.randomUUID());
        club.setSlug("inbox-" + UUID.randomUUID());
        club.setStatus(ClubStatus.ACTIVE);
        club = clubRepository.save(club);
        User coach = new User();
        coach.setEmail("inbox-" + UUID.randomUUID() + "@test.fr");
        coach.setFullName("Marie Inbox");
        coach.setRole(UserRole.COACH);
        coach.setStatus(UserStatus.ACTIVE);
        coach.setPasswordHash("{noop}x");
        coach.setClub(club);
        return userRepository.save(coach);
    }

    private static boolean contains(JsonNode array, String id) {
        for (JsonNode n : array) if (n.hasNonNull("id") && n.get("id").asText().equals(id)) return true;
        return false;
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
