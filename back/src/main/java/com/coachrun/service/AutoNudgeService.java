package com.coachrun.service;

import com.coachrun.dto.response.AdminGrowthResponse;
import com.coachrun.entity.AdminNote;
import com.coachrun.entity.AdminSetting;
import com.coachrun.entity.AutoNudge;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.AdminNoteKind;
import com.coachrun.entity.enums.CrmTargetType;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.repository.AdminNoteRepository;
import com.coachrun.repository.AdminSettingRepository;
import com.coachrun.repository.AutoNudgeRepository;
import com.coachrun.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Relances automatiques des coachs qui n'ont pas démarré.
 *
 * <ul>
 *   <li>{@code NO_ATHLETE} : inscrit depuis 3 jours, toujours aucun athlète ;</li>
 *   <li>{@code NO_WORKOUT} : inscrit depuis 7 jours, des athlètes mais aucune séance posée.</li>
 * </ul>
 *
 * <p>Coupées par défaut : c'est l'équipe qui les active depuis le back-office, après avoir lu ce
 * qui partirait. Une seule relance par coach et par motif, jamais aux essais, jamais à qui a
 * coupé ses e-mails, et seulement aux inscrits des 30 derniers jours : activer les relances ne
 * doit pas écrire d'un coup à tous les comptes dormants. Chaque envoi laisse une note sur la
 * fiche du coach, comme un e-mail écrit à la main.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AutoNudgeService {

    public static final String SETTING_ENABLED = "auto-nudges.enabled";
    public static final String NO_ATHLETE = "NO_ATHLETE";
    public static final String NO_WORKOUT = "NO_WORKOUT";
    static final Duration MAX_AGE = Duration.ofDays(30);

    @PersistenceContext
    private EntityManager em;

    private final AdminSettingRepository settings;
    private final AutoNudgeRepository nudges;
    private final AdminNoteRepository notes;
    private final UserRepository users;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final ClockService clock;

    /** Un coach à relancer, et pour quel motif. */
    public record Candidate(User coach, String kind) {
    }

    @Transactional(readOnly = true)
    public boolean enabled() {
        return settings.findByKey(SETTING_ENABLED).map(s -> "true".equals(s.getValue())).orElse(false);
    }

    @Transactional
    public void setEnabled(boolean enabled, UUID adminId) {
        AdminSetting s = settings.findByKey(SETTING_ENABLED).orElseGet(() -> {
            AdminSetting n = new AdminSetting();
            n.setKey(SETTING_ENABLED);
            return n;
        });
        boolean changed = !String.valueOf(enabled).equals(s.getValue());
        s.setValue(String.valueOf(enabled));
        s.setUpdatedBy(adminId);
        settings.save(s);
        if (changed) {
            audit.recordPlatform(AdminAuditAction.AUTO_NUDGES_TOGGLED,
                    enabled ? "Relances automatiques activées" : "Relances automatiques coupées");
        }
    }

    /** Les coachs qui recevraient une relance maintenant. */
    @Transactional(readOnly = true)
    public List<Candidate> candidates() {
        Instant now = clock.instant();
        List<Object[]> rows = em.createQuery("""
                        select u,
                               (select count(a) from Athlete a where a.club = u.club),
                               (select count(w) from Workout w where w.club = u.club)
                        from User u
                        where u.role = :role and u.status = :active and u.club is not null
                          and u.notifyEmailEnabled = true and u.createdAt >= :since and u.createdAt <= :minAge
                          and lower(u.email) not like '%.essai.invalid'
                          and u.club.trialExpiresAt is null
                        order by u.createdAt
                        """, Object[].class)
                .setParameter("role", UserRole.HEAD_COACH)
                .setParameter("active", UserStatus.ACTIVE)
                .setParameter("since", now.minus(MAX_AGE))
                .setParameter("minAge", now.minus(Duration.ofDays(3)))
                .getResultList();
        List<Candidate> out = new ArrayList<>();
        for (Object[] r : rows) {
            User u = (User) r[0];
            long athletes = ((Number) r[1]).longValue();
            long workouts = ((Number) r[2]).longValue();
            String kind = null;
            if (athletes == 0) {
                kind = NO_ATHLETE;
            } else if (workouts == 0 && !u.getCreatedAt().isAfter(now.minus(Duration.ofDays(7)))) {
                kind = NO_WORKOUT;
            }
            if (kind != null && !nudges.existsByUserIdAndKind(u.getId(), kind)) {
                out.add(new Candidate(u, kind));
            }
        }
        return out;
    }

    /** Passage quotidien : n'envoie rien tant que les relances ne sont pas activées. */
    @Transactional
    public int run() {
        if (!enabled()) {
            return 0;
        }
        int sent = 0;
        for (Candidate c : candidates()) {
            send(c);
            sent++;
        }
        return sent;
    }

    private void send(Candidate c) {
        User u = c.coach();
        String first = firstName(u.getFullName());
        String subject;
        String text;
        String ctaLabel;
        String ctaPath;
        if (NO_ATHLETE.equals(c.kind())) {
            subject = "Ton premier athlète sur Darilab";
            text = "Bonjour " + first + ",\n\n"
                    + "Tu as ouvert ton espace sur Darilab il y a quelques jours, merci ! Je vois que tu n'as pas encore "
                    + "ajouté d'athlète : c'est l'étape qui débloque tout le reste (calendrier, séances, retours).\n\n"
                    + "Le plus simple : partage ton lien d'invitation, l'athlète crée son compte en une minute et "
                    + "arrive directement chez toi. Tu peux aussi créer sa fiche toi-même et l'inviter ensuite.\n\n"
                    + "Si quelque chose bloque, réponds simplement à cet e-mail, je lis tout.\n\nAnne";
            ctaLabel = "Inviter un athlète";
            ctaPath = "/app/invitations";
        } else {
            subject = "Ta première séance sur Darilab";
            text = "Bonjour " + first + ",\n\n"
                    + "Tes athlètes sont bien arrivés sur Darilab, mais aucune séance n'est encore posée dans leur "
                    + "calendrier. Une première séance suffit pour qu'ils la voient sur leur téléphone (et sur leur "
                    + "montre s'ils l'ont connectée).\n\n"
                    + "Tu peux partir d'un modèle de la bibliothèque et le glisser sur le calendrier, c'est rapide.\n\n"
                    + "Une question ? Réponds à cet e-mail, je lis tout.\n\nAnne";
            ctaLabel = "Ouvrir le calendrier";
            ctaPath = "/app/calendar";
        }
        notifications.sendAutoNudge(u, subject, text, ctaLabel, ctaPath);
        AutoNudge n = new AutoNudge();
        n.setUserId(u.getId());
        n.setKind(c.kind());
        nudges.save(n);
        AdminNote note = new AdminNote();
        note.setTargetType(CrmTargetType.USER);
        note.setTargetId(u.getId());
        note.setKind(AdminNoteKind.EMAIL);
        note.setSubject(subject);
        note.setBody(text);
        note.setAuthorName("Relance automatique");
        notes.save(note);
        log.info("Relance automatique {} envoyée (user={})", c.kind(), u.getId());
    }

    @Transactional(readOnly = true)
    public AdminGrowthResponse.Nudges overview() {
        List<AutoNudge> recent = nudges.findTop20ByOrderByCreatedAtDesc();
        Map<UUID, User> byId = users.findAllById(recent.stream().map(AutoNudge::getUserId).toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<AdminGrowthResponse.NudgeSent> sent = recent.stream()
                .map(n -> new AdminGrowthResponse.NudgeSent(n.getUserId(),
                        byId.containsKey(n.getUserId()) ? byId.get(n.getUserId()).getFullName() : null,
                        n.getKind(), n.getCreatedAt()))
                .toList();
        List<AdminGrowthResponse.NudgePending> pending = candidates().stream()
                .map(c -> new AdminGrowthResponse.NudgePending(c.coach().getId(), c.coach().getFullName(), c.kind(),
                        c.coach().getCreatedAt()))
                .toList();
        return new AdminGrowthResponse.Nudges(enabled(), nudges.countByKind(NO_ATHLETE), nudges.countByKind(NO_WORKOUT),
                sent, pending);
    }

    static String firstName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "";
        }
        return fullName.trim().split("\\s+")[0];
    }
}
