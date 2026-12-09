package com.coachrun.service;

import com.coachrun.dto.response.AdminRelationResponse.ClubHealth;
import com.coachrun.dto.response.AdminRelationResponse.HealthPart;
import com.coachrun.dto.response.AdminRelationResponse.Note;
import com.coachrun.dto.response.AdminRelationResponse.Panel;
import com.coachrun.dto.response.AdminRelationResponse.Reminder;
import com.coachrun.dto.response.AdminRelationResponse.TagCount;
import com.coachrun.dto.response.AdminRelationResponse.Tagged;
import com.coachrun.dto.response.AdminRelationResponse.Template;
import com.coachrun.dto.response.AdminRelationResponse.TimelineItem;
import com.coachrun.entity.AdminNote;
import com.coachrun.entity.AdminReminder;
import com.coachrun.entity.AdminTag;
import com.coachrun.entity.BetaFeedback;
import com.coachrun.entity.Club;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.AdminAuditTarget;
import com.coachrun.entity.enums.AdminNoteKind;
import com.coachrun.entity.enums.AthleteStatus;
import com.coachrun.entity.enums.CrmTargetType;
import com.coachrun.entity.enums.FeedbackStatus;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.exception.ApiException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.AdminNoteRepository;
import com.coachrun.repository.AdminReminderRepository;
import com.coachrun.repository.AdminTagRepository;
import com.coachrun.repository.BetaFeedbackRepository;
import com.coachrun.repository.ClubRepository;
import com.coachrun.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * La relation client dans le back-office : notes, étiquettes et rappels sur un compte ou un club,
 * e-mails types envoyés depuis la fiche, fil de vie d'un compte, score de santé des clubs,
 * réponses aux retours de bêta.
 *
 * <p><b>Pourquoi dans l'outil.</b> La mémoire de chaque relation vivait dans la tête, une boîte
 * mail et des notes éparses : impossible de savoir, en ouvrant la fiche d'un coach, qu'on lui
 * avait promis une fonction ou qu'il fallait le rappeler mardi. Tout ici reste réservé aux
 * administrateurs et ne s'affiche jamais à l'intéressé.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminRelationService {

    /** Étiquettes proposées à la saisie ; toute autre reste possible. */
    public static final List<String> SUGGESTED_TAGS = List.of("pilote", "bêta", "à relancer", "ambassadeur",
            "payant", "à risque", "partenaire");

    private static final List<UserRole> COACH_ROLES = List.of(UserRole.HEAD_COACH, UserRole.COACH);
    private static final List<WorkoutStatus> DONE = List.of(WorkoutStatus.COMPLETED, WorkoutStatus.PARTIAL);

    @PersistenceContext
    private EntityManager em;

    private final AdminNoteRepository notes;
    private final AdminTagRepository tags;
    private final AdminReminderRepository reminders;
    private final UserRepository users;
    private final ClubRepository clubs;
    private final BetaFeedbackRepository feedbacks;
    private final NotificationService notifications;
    private final AdminAuditService audit;
    private final ClockService clock;

    // =========================================================================================
    // Panneau d'une fiche
    // =========================================================================================

    @Transactional(readOnly = true)
    public Panel panel(CrmTargetType type, UUID id) {
        requireTarget(type, id);
        LocalDate today = clock.today();
        String label = label(type, id);
        return new Panel(type.name(), id,
                tags.findByTargetTypeAndTargetIdOrderByTagAsc(type, id).stream().map(AdminTag::getTag).toList(),
                notes.findByTargetTypeAndTargetIdOrderByCreatedAtDesc(type, id).stream().map(this::toNote).toList(),
                reminders.findByTargetTypeAndTargetIdOrderByDoneAtAscDueOnAsc(type, id).stream()
                        .map(r -> toReminder(r, label, today)).toList());
    }

    @Transactional
    public Note addNote(CrmTargetType type, UUID id, String body, UUID adminId) {
        requireTarget(type, id);
        String text = clean(body, 8000);
        if (text == null) throw new ApiException(HttpStatus.BAD_REQUEST, "La note est vide.");
        AdminNote n = new AdminNote();
        n.setTargetType(type);
        n.setTargetId(id);
        n.setKind(AdminNoteKind.NOTE);
        n.setBody(text);
        n.setAuthorId(adminId);
        n.setAuthorName(nameOf(adminId));
        return toNote(notes.save(n));
    }

    /** Seule une note peut être retirée : la trace d'un e-mail envoyé reste. */
    @Transactional
    public void deleteNote(UUID noteId) {
        AdminNote n = notes.findById(noteId).orElseThrow(() -> new NotFoundException("Note introuvable."));
        if (n.getKind() == AdminNoteKind.EMAIL) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La trace d'un e-mail envoyé ne se supprime pas.");
        }
        notes.delete(n);
    }

    @Transactional
    public void addTag(CrmTargetType type, UUID id, String raw, UUID adminId) {
        requireTarget(type, id);
        String tag = normalizeTag(raw);
        if (tags.findByTargetTypeAndTargetIdAndTag(type, id, tag).isPresent()) return;
        AdminTag t = new AdminTag();
        t.setTargetType(type);
        t.setTargetId(id);
        t.setTag(tag);
        t.setCreatedBy(adminId);
        tags.save(t);
    }

    @Transactional
    public void removeTag(CrmTargetType type, UUID id, String raw) {
        tags.findByTargetTypeAndTargetIdAndTag(type, id, normalizeTag(raw)).ifPresent(tags::delete);
    }

    @Transactional
    public Reminder addReminder(CrmTargetType type, UUID id, LocalDate dueOn, String body, UUID adminId) {
        requireTarget(type, id);
        String text = clean(body, 500);
        if (text == null || dueOn == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Un rappel demande une date et un texte.");
        }
        AdminReminder r = new AdminReminder();
        r.setTargetType(type);
        r.setTargetId(id);
        r.setDueOn(dueOn);
        r.setBody(text);
        r.setCreatedBy(adminId);
        r.setCreatedByName(nameOf(adminId));
        return toReminder(reminders.save(r), label(type, id), clock.today());
    }

    @Transactional
    public void setReminderDone(UUID reminderId, boolean done) {
        AdminReminder r = reminders.findById(reminderId)
                .orElseThrow(() -> new NotFoundException("Rappel introuvable."));
        r.setDoneAt(done ? clock.instant() : null);
    }

    @Transactional
    public void deleteReminder(UUID reminderId) {
        reminders.deleteById(reminderId);
    }

    // =========================================================================================
    // Vues transverses
    // =========================================================================================

    /** Les rappels ouverts, les plus urgents d'abord. */
    @Transactional(readOnly = true)
    public List<Reminder> openReminders() {
        LocalDate today = clock.today();
        List<AdminReminder> open = reminders.findByDoneAtIsNullOrderByDueOnAsc();
        Map<String, String> labels = labels(open.stream().map(r -> Map.entry(r.getTargetType(), r.getTargetId())).toList());
        return open.stream()
                .map(r -> toReminder(r, labels.get(r.getTargetType() + ":" + r.getTargetId()), today))
                .toList();
    }

    public long dueReminders() {
        return reminders.countByDoneAtIsNullAndDueOnLessThanEqual(clock.today());
    }

    @Transactional(readOnly = true)
    public List<TagCount> tagCounts() {
        return tags.countByTag().stream().map(r -> new TagCount((String) r[0], ((Number) r[1]).longValue())).toList();
    }

    /** Comptes et clubs portant une étiquette, avec toutes leurs étiquettes. */
    @Transactional(readOnly = true)
    public List<Tagged> tagged(String raw) {
        String tag = normalizeTag(raw);
        List<AdminTag> hits = tags.findByTagOrderByCreatedAtDesc(tag);
        List<Tagged> out = new ArrayList<>();
        for (CrmTargetType type : CrmTargetType.values()) {
            List<UUID> ids = hits.stream().filter(t -> t.getTargetType() == type).map(AdminTag::getTargetId).toList();
            if (ids.isEmpty()) continue;
            Map<UUID, List<String>> all = new HashMap<>();
            tags.findByTargetTypeAndTargetIdIn(type, ids)
                    .forEach(t -> all.computeIfAbsent(t.getTargetId(), k -> new ArrayList<>()).add(t.getTag()));
            if (type == CrmTargetType.USER) {
                users.findAllById(ids).forEach(u -> out.add(new Tagged("USER", u.getId(),
                        u.getFullName() != null ? u.getFullName() : u.getEmail(),
                        u.getEmail() + (u.getClub() != null && !u.getClub().isPersonal() ? " · " + u.getClub().getName() : ""),
                        sorted(all.get(u.getId())))));
            } else {
                clubs.findAllById(ids).forEach(c -> out.add(new Tagged("CLUB", c.getId(), c.getName(),
                        AdminCockpitService.offerLabel(c.getOffer()), sorted(all.get(c.getId())))));
            }
        }
        out.sort(Comparator.comparing(Tagged::label, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    // =========================================================================================
    // E-mails types
    // =========================================================================================

    /**
     * Modèles de départ. {@code {prenom}} est remplacé par le prénom du destinataire ; le texte se
     * relit et se retouche toujours avant l'envoi.
     */
    public List<Template> templates() {
        return List.of(
                new Template("welcome", "Bienvenue", "Bienvenue sur Darilab",
                        """
                        Bonjour {prenom},

                        Merci d'avoir rejoint Darilab ! Je suis Anne, je m'occupe de l'application.

                        Pour bien démarrer : ajoute un premier athlète, planifie-lui une séance, et demande-lui de noter son ressenti après l'avoir faite. C'est là que l'outil prend tout son sens.

                        Si tu as la moindre question, réponds simplement à cet e-mail.

                        Belle journée,
                        Anne"""),
                new Template("help", "Coup de main", "Un coup de main pour démarrer ?",
                        """
                        Bonjour {prenom},

                        J'ai vu que ton espace Darilab n'avait pas encore beaucoup servi. Est-ce que quelque chose t'a bloqué ?

                        Je peux t'aider à importer tes athlètes ou à préparer tes premières séances, en 15 minutes au téléphone si tu préfères. Dis-moi ce qui t'arrange.

                        Anne"""),
                new Template("follow-up", "Relance", "Des nouvelles de ton espace Darilab",
                        """
                        Bonjour {prenom},

                        Cela fait quelque temps que tu n'es pas passé sur Darilab. Tout va bien de ton côté ?

                        Si l'application ne répond pas à ce que tu attendais, j'aimerais beaucoup savoir pourquoi : ta réponse m'aide directement à l'améliorer.

                        Merci !
                        Anne"""),
                new Template("free", "Message libre", "", ""));
    }

    @Transactional
    public Note sendEmail(UUID userId, String subject, String body, UUID adminId) {
        User u = users.findById(userId).orElseThrow(() -> new NotFoundException("Compte introuvable."));
        String s = clean(subject, 200);
        String text = clean(body, 8000);
        if (s == null || text == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Sujet et message requis.");
        notifications.sendAdminMessage(u, s, text);
        AdminNote n = new AdminNote();
        n.setTargetType(CrmTargetType.USER);
        n.setTargetId(userId);
        n.setKind(AdminNoteKind.EMAIL);
        n.setSubject(s);
        n.setBody(text);
        n.setAuthorId(adminId);
        n.setAuthorName(nameOf(adminId));
        notes.save(n);
        audit.record(AdminAuditAction.ADMIN_EMAIL_SENT, AdminAuditTarget.USER, u.getId(),
                u.getFullName() != null ? u.getFullName() : u.getEmail(), "« " + s + " »");
        return toNote(n);
    }

    // =========================================================================================
    // Retours de bêta : réponse à l'auteur
    // =========================================================================================

    @Transactional
    public void replyToFeedback(UUID feedbackId, String reply, FeedbackStatus status, UUID adminId) {
        BetaFeedback f = feedbacks.findById(feedbackId).orElseThrow(() -> new NotFoundException("Retour introuvable."));
        String text = clean(reply, 4000);
        if (text == null) throw new ApiException(HttpStatus.BAD_REQUEST, "La réponse est vide.");
        if (f.getUserId() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "L'auteur de ce retour a supprimé son compte.");
        }
        User author = users.findById(f.getUserId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "L'auteur de ce retour a supprimé son compte."));
        f.setReply(text);
        f.setRepliedAt(clock.instant());
        f.setRepliedBy(adminId);
        // Répondre vaut lecture : un retour encore « nouveau » passe à l'état choisi, ou « classé ».
        if (status != null) f.setStatus(status);
        else if (f.getStatus() == FeedbackStatus.NEW) f.setStatus(FeedbackStatus.HANDLED);
        notifications.notifyFeedbackReply(author, f.getMessage(), text);
        audit.record(AdminAuditAction.FEEDBACK_REPLIED, AdminAuditTarget.USER, author.getId(),
                author.getFullName() != null ? author.getFullName() : author.getEmail(), null);
    }

    // =========================================================================================
    // Fil de vie d'un compte
    // =========================================================================================

    @Transactional(readOnly = true)
    public List<TimelineItem> timeline(UUID userId) {
        User u = users.findById(userId).orElseThrow(() -> new NotFoundException("Compte introuvable."));
        List<TimelineItem> out = new ArrayList<>();
        out.add(new TimelineItem(u.getCreatedAt(), "SIGNUP", "Inscription", roleLabel(u.getRole())
                + (u.getClub() != null && !u.getClub().isPersonal() ? " · " + u.getClub().getName() : "")));
        if (u.getLastSeenAt() != null) {
            out.add(new TimelineItem(u.getLastSeenAt(), "SEEN", "Dernière visite",
                    u.getLastAppVersion() != null ? "version " + u.getLastAppVersion() : null));
        }

        if (COACH_ROLES.contains(u.getRole()) && u.getClub() != null) {
            UUID club = u.getClub().getId();
            first("select min(a.createdAt) from Athlete a where a.club.id = :c", club)
                    .ifPresent(at -> out.add(new TimelineItem(at, "MILESTONE", "Premier athlète dans l'espace", null)));
            first("select min(w.createdAt) from Workout w where w.club.id = :c", club)
                    .ifPresent(at -> out.add(new TimelineItem(at, "MILESTONE", "Première séance planifiée", null)));
            first("""
                    select min(w.updatedAt) from Workout w where w.club.id = :c and w.status in :done
                    and (w.rpe is not null or w.feel is not null or w.athleteComment is not null)""", club)
                    .ifPresent(at -> out.add(new TimelineItem(at, "MILESTONE", "Premier retour d'athlète", null)));
        }
        if (u.getRole() == UserRole.ATHLETE) {
            em.createQuery("""
                            select d.createdAt, d.provider from DeviceConnection d
                            where d.athlete.account.user.id = :u order by d.createdAt""", Object[].class)
                    .setParameter("u", userId).getResultList()
                    .forEach(r -> out.add(new TimelineItem((Instant) r[0], "WATCH", "Montre connectée", String.valueOf(r[1]))));
            em.createQuery("""
                            select min(w.updatedAt) from Workout w where w.athlete.account.user.id = :u
                            and w.status in :done""", Instant.class)
                    .setParameter("u", userId).setParameter("done", DONE).getResultList().stream()
                    .filter(java.util.Objects::nonNull).findFirst()
                    .ifPresent(at -> out.add(new TimelineItem(at, "MILESTONE", "Première séance faite", null)));
        }

        em.createQuery("""
                        select m.sentAt, m.subject, m.kind, m.sent from MailLog m
                        where lower(m.recipient) = :e order by m.sentAt desc""", Object[].class)
                .setParameter("e", u.getEmail().toLowerCase(Locale.ROOT)).setMaxResults(40).getResultList()
                .forEach(r -> out.add(new TimelineItem((Instant) r[0], "MAIL",
                        (Boolean.TRUE.equals(r[3]) ? "E-mail reçu : " : "E-mail non parti : ") + r[1],
                        ((com.coachrun.entity.enums.MailKind) r[2]).label())));

        em.createQuery("""
                        select l.occurredAt, l.action, l.summary, l.actorEmail from AdminAuditLog l
                        where (l.targetId = :u or l.actorUserId = :u) and l.action not in :noisy
                        order by l.occurredAt desc""", Object[].class)
                .setParameter("u", userId)
                .setParameter("noisy", List.of(AdminAuditAction.LOGIN_SUCCEEDED, AdminAuditAction.LOGOUT,
                        AdminAuditAction.ADMIN_EMAIL_SENT))
                .setMaxResults(40).getResultList()
                .forEach(r -> out.add(new TimelineItem((Instant) r[0], "AUDIT", ((AdminAuditAction) r[1]).label(),
                        (String) r[2])));

        notes.findByTargetTypeAndTargetIdOrderByCreatedAtDesc(CrmTargetType.USER, userId).forEach(n ->
                out.add(new TimelineItem(n.getCreatedAt(), n.getKind() == AdminNoteKind.EMAIL ? "ADMIN_MAIL" : "NOTE",
                        n.getKind() == AdminNoteKind.EMAIL ? "E-mail envoyé : " + n.getSubject() : "Note",
                        shorten(n.getBody(), 160) + (n.getAuthorName() != null ? " (" + n.getAuthorName() + ")" : ""))));

        em.createQuery("select f.createdAt, f.kind, f.message from BetaFeedback f where f.userId = :u", Object[].class)
                .setParameter("u", userId).getResultList()
                .forEach(r -> out.add(new TimelineItem((Instant) r[0], "FEEDBACK", "Retour bêta envoyé",
                        shorten((String) r[2], 160))));

        out.removeIf(i -> i.at() == null);
        out.sort(Comparator.comparing(TimelineItem::at).reversed());
        return out.size() > 120 ? out.subList(0, 120) : out;
    }

    private java.util.Optional<Instant> first(String jpql, UUID club) {
        var q = em.createQuery(jpql, Instant.class).setParameter("c", club);
        if (jpql.contains(":done")) q.setParameter("done", DONE);
        return q.getResultList().stream().filter(java.util.Objects::nonNull).findFirst();
    }

    // =========================================================================================
    // Santé des clubs
    // =========================================================================================

    /**
     * Score de 0 à 100 par club, du plus fragile au plus solide. Quatre composantes, chacune
     * lisible : le coach vient-il (30), ses athlètes bougent-ils (25), ont-ils un plan pour la
     * semaine (25), répondent-ils (20). Les espaces personnels et d'essai sont écartés.
     */
    @Transactional(readOnly = true)
    public List<ClubHealth> clubHealth() {
        List<Club> list = em.createQuery("select c from Club c where c.personal = false and c.trialExpiresAt is null",
                Club.class).getResultList();
        return computeHealth(list);
    }

    @Transactional(readOnly = true)
    public ClubHealth clubHealth(UUID clubId) {
        Club c = clubs.findById(clubId).orElseThrow(() -> new NotFoundException("Club introuvable."));
        return computeHealth(List.of(c)).get(0);
    }

    private List<ClubHealth> computeHealth(List<Club> list) {
        if (list.isEmpty()) return List.of();
        Set<UUID> ids = new HashSet<>();
        list.forEach(c -> ids.add(c.getId()));
        LocalDate today = clock.today();
        Instant now = clock.instant();

        Map<UUID, Instant> coachSeen = new HashMap<>();
        BiConsumer<UUID, Instant> seen = (c, at) -> {
            if (c != null && at != null) coachSeen.merge(c, at, (a, b) -> a.isAfter(b) ? a : b);
        };
        em.createQuery("""
                        select c.id, max(u.lastSeenAt) from User u join u.club c
                        where u.role in :roles and c.id in :ids group by c.id""", Object[].class)
                .setParameter("roles", COACH_ROLES).setParameter("ids", ids).getResultList()
                .forEach(r -> seen.accept((UUID) r[0], (Instant) r[1]));
        em.createQuery("""
                        select c.id, max(u.lastSeenAt) from User u join u.additionalClubs c
                        where u.role in :roles and c.id in :ids group by c.id""", Object[].class)
                .setParameter("roles", COACH_ROLES).setParameter("ids", ids).getResultList()
                .forEach(r -> seen.accept((UUID) r[0], (Instant) r[1]));

        Map<UUID, Long> active = counts("""
                select a.club.id, count(a) from Athlete a
                where a.club.id in :ids and a.status = :active group by a.club.id""", ids, Map.of("active", AthleteStatus.ACTIVE));
        Map<UUID, Long> moving = counts("""
                select a.club.id, count(distinct a.id) from Athlete a
                where a.club.id in :ids and a.status = :active and (
                  exists (select 1 from Workout w where w.athlete = a and w.status in :done and w.scheduledDate >= :since)
                  or exists (select 1 from Activity x where x.athlete = a and x.activityDate >= :since))
                group by a.club.id""", ids, Map.of("active", AthleteStatus.ACTIVE, "done", DONE, "since", today.minusDays(13)));
        Map<UUID, Long> planned = counts("""
                select a.club.id, count(distinct a.id) from Athlete a
                where a.club.id in :ids and a.status = :active and exists (select 1 from Workout w where w.athlete = a
                  and w.scheduledDate >= :from and w.scheduledDate <= :to)
                group by a.club.id""", ids, Map.of("active", AthleteStatus.ACTIVE, "from", today, "to", today.plusDays(7)));
        Map<UUID, long[]> feedback = new HashMap<>();
        em.createQuery("""
                        select w.club.id, count(w), sum(case when (w.rpe is not null or w.feel is not null
                               or w.athleteComment is not null) then 1 else 0 end)
                        from Workout w where w.club.id in :ids and w.status in :done and w.scheduledDate >= :since
                        group by w.club.id""", Object[].class)
                .setParameter("ids", ids).setParameter("done", DONE).setParameter("since", today.minusDays(29))
                .getResultList()
                .forEach(r -> feedback.put((UUID) r[0], new long[]{num(r[1]), num(r[2])}));
        Map<UUID, List<String>> clubTags = new HashMap<>();
        tags.findByTargetTypeAndTargetIdIn(CrmTargetType.CLUB, ids)
                .forEach(t -> clubTags.computeIfAbsent(t.getTargetId(), k -> new ArrayList<>()).add(t.getTag()));

        List<ClubHealth> out = new ArrayList<>();
        for (Club c : list) {
            UUID id = c.getId();
            Instant last = coachSeen.get(id);
            long days = last == null ? Long.MAX_VALUE : Duration.between(last, now).toDays();
            int coach = days <= 2 ? 30 : days <= 7 ? 20 : days <= 14 ? 10 : 0;
            long a = active.getOrDefault(id, 0L);
            long mv = moving.getOrDefault(id, 0L);
            long pl = planned.getOrDefault(id, 0L);
            long[] fb = feedback.getOrDefault(id, new long[]{0, 0});
            int moveP = a == 0 ? 0 : (int) Math.round(25.0 * mv / a);
            int planP = a == 0 ? 0 : (int) Math.round(25.0 * pl / a);
            int fbP = fb[0] == 0 ? 0 : (int) Math.round(20.0 * fb[1] / fb[0]);
            List<HealthPart> parts = List.of(
                    new HealthPart("coach", "Coach présent", coach, 30,
                            last == null ? "jamais venu" : days == 0 ? "venu aujourd'hui" : "venu il y a " + days + " j"),
                    new HealthPart("moving", "Athlètes actifs", moveP, 25, mv + " sur " + a + " ont bougé en 14 j"),
                    new HealthPart("planned", "Plan de la semaine", planP, 25, pl + " sur " + a + " ont une séance prévue"),
                    new HealthPart("feedback", "Retours", fbP, 20,
                            fb[0] == 0 ? "aucune séance faite en 30 j" : fb[1] + " retours sur " + fb[0] + " séances faites"));
            int score = coach + moveP + planP + fbP;
            String level = a == 0 ? "EMPTY" : score >= 70 ? "GOOD" : score >= 40 ? "WATCH" : "RISK";
            String levelLabel = switch (level) {
                case "GOOD" -> "En forme";
                case "WATCH" -> "À surveiller";
                case "RISK" -> "Décroche";
                default -> "Sans athlète";
            };
            out.add(new ClubHealth(id, c.getName(), AdminCockpitService.offerLabel(c.getOffer()), score, level,
                    levelLabel, a, last, parts, sorted(clubTags.get(id))));
        }
        out.sort(Comparator.comparingInt(ClubHealth::score).thenComparing(ClubHealth::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private Map<UUID, Long> counts(String jpql, Set<UUID> ids, Map<String, Object> params) {
        var q = em.createQuery(jpql, Object[].class).setParameter("ids", ids);
        params.forEach(q::setParameter);
        Map<UUID, Long> out = new HashMap<>();
        q.getResultList().forEach(r -> out.put((UUID) r[0], num(r[1])));
        return out;
    }

    // =========================================================================================
    // Purge
    // =========================================================================================

    /** Retire notes, étiquettes et rappels d'un compte ou d'un club supprimé. */
    @Transactional
    public int purgeOrphans() {
        int n = notes.deleteOrphanUserNotes() + notes.deleteOrphanClubNotes()
                + tags.deleteOrphanUserTags() + tags.deleteOrphanClubTags()
                + reminders.deleteOrphanUserReminders() + reminders.deleteOrphanClubReminders();
        if (n > 0) log.info("[relation client] {} élément(s) orphelin(s) purgé(s)", n);
        return n;
    }

    // =========================================================================================

    private void requireTarget(CrmTargetType type, UUID id) {
        boolean exists = type == CrmTargetType.USER ? users.existsById(id) : clubs.existsById(id);
        if (!exists) throw new NotFoundException(type == CrmTargetType.USER ? "Compte introuvable." : "Club introuvable.");
    }

    private String label(CrmTargetType type, UUID id) {
        return labels(List.of(Map.entry(type, id))).get(type + ":" + id);
    }

    private Map<String, String> labels(Collection<Map.Entry<CrmTargetType, UUID>> targets) {
        Map<String, String> out = new LinkedHashMap<>();
        List<UUID> userIds = targets.stream().filter(e -> e.getKey() == CrmTargetType.USER).map(Map.Entry::getValue).toList();
        List<UUID> clubIds = targets.stream().filter(e -> e.getKey() == CrmTargetType.CLUB).map(Map.Entry::getValue).toList();
        if (!userIds.isEmpty()) {
            users.findAllById(userIds).forEach(u -> out.put("USER:" + u.getId(),
                    u.getFullName() != null ? u.getFullName() : u.getEmail()));
        }
        if (!clubIds.isEmpty()) {
            clubs.findAllById(clubIds).forEach(c -> out.put("CLUB:" + c.getId(), c.getName()));
        }
        return out;
    }

    private String nameOf(UUID adminId) {
        if (adminId == null) return null;
        return users.findById(adminId).map(u -> u.getFullName() != null ? u.getFullName() : u.getEmail()).orElse(null);
    }

    private Note toNote(AdminNote n) {
        return new Note(n.getId(), n.getKind().name(), n.getSubject(), n.getBody(), n.getAuthorName(), n.getCreatedAt());
    }

    private static Reminder toReminder(AdminReminder r, String label, LocalDate today) {
        return new Reminder(r.getId(), r.getTargetType().name(), r.getTargetId(), label, r.getDueOn(), r.getBody(),
                r.getDoneAt(), r.getCreatedByName(), r.getDoneAt() == null && !r.getDueOn().isAfter(today));
    }

    static String normalizeTag(String raw) {
        String t = raw == null ? "" : raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.FRENCH);
        if (t.isEmpty() || t.length() > 40) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Une étiquette fait de 1 à 40 caractères.");
        }
        return t;
    }

    private static List<String> sorted(List<String> l) {
        if (l == null) return List.of();
        return l.stream().sorted().toList();
    }

    private static String clean(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String shorten(String s, int max) {
        if (s == null) return "";
        String one = s.replaceAll("\\s+", " ").trim();
        return one.length() > max ? one.substring(0, max - 1) + "…" : one;
    }

    private static long num(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }

    private static String roleLabel(UserRole r) {
        return switch (r) {
            case PLATFORM_ADMIN -> "Admin plateforme";
            case HEAD_COACH -> "Responsable club";
            case COACH -> "Coach";
            case ATHLETE -> "Athlète";
        };
    }
}
