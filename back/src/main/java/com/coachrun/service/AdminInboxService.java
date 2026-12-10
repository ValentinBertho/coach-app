package com.coachrun.service;

import com.coachrun.dto.response.AdminInboxResponse.Contact;
import com.coachrun.dto.response.AdminInboxResponse.ContactOption;
import com.coachrun.dto.response.AdminInboxResponse.Detail;
import com.coachrun.dto.response.AdminInboxResponse.Message;
import com.coachrun.dto.response.AdminInboxResponse.Status;
import com.coachrun.dto.response.AdminInboxResponse.Summary;
import com.coachrun.entity.AdminConversation;
import com.coachrun.entity.AdminConversationMessage;
import com.coachrun.entity.ClubCreationRequest;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AdminAuditAction;
import com.coachrun.entity.enums.AdminAuditTarget;
import com.coachrun.entity.enums.ConversationStatus;
import com.coachrun.entity.enums.MailKind;
import com.coachrun.entity.enums.MessageDirection;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.UserStatus;
import com.coachrun.exception.ApiException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.integration.MailTemplate;
import com.coachrun.integration.ResendMailClient;
import com.coachrun.repository.AdminConversationMessageRepository;
import com.coachrun.repository.AdminConversationRepository;
import com.coachrun.repository.ClubCreationRequestRepository;
import com.coachrun.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * La messagerie de l'administration : échanger avec les coachs, les athlètes, les auteurs de
 * demandes de club et les prospects <b>depuis l'adresse Darilab</b>, sans passer par une boîte
 * personnelle.
 *
 * <p>Un fil par contact. Chaque fil a sa propre adresse de réponse
 * ({@code r-<jeton>@<domaine de réception>}) : la réponse du contact, reçue par Resend, revient
 * dans le bon fil même si le sujet a changé ou si elle part d'une autre adresse. Sans domaine de
 * réception configuré, l'envoi fonctionne quand même, et les réponses vont à l'adresse de réponse
 * générale ({@code MAIL_REPLY_TO}).</p>
 *
 * <p>Les appels HTTP au fournisseur se font <b>hors transaction</b> (une connexion du pool ne
 * reste jamais retenue pendant un envoi), d'où des méthodes publiques sans {@code @Transactional}
 * qui enchaînent des enregistrements courts.</p>
 */
@Slf4j
@Service
public class AdminInboxService {

    /** Adresse de réponse d'un fil : {@code r-<jeton>@…}. */
    static final Pattern TOKEN_ADDRESS = Pattern.compile("(?i)\\br-([a-z0-9]{16,40})@([a-z0-9.-]+)");
    private static final Pattern ANGLE_ADDRESS = Pattern.compile("<\\s*([^<>\\s]+@[^<>\\s]+)\\s*>");
    private static final Pattern BARE_ADDRESS = Pattern.compile("([A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] TOKEN_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
    /** Au plus une alerte par e-mail toutes les dix minutes, quel que soit le nombre de fils. */
    private static final Duration ALERT_MAIL_COOLDOWN = Duration.ofMinutes(10);

    private final AdminConversationRepository conversations;
    private final AdminConversationMessageRepository messages;
    private final UserRepository users;
    private final ClubCreationRequestRepository clubRequests;
    private final ResendMailClient mailClient;
    private final MailTemplate mailTemplate;
    private final MailLogService mailLog;
    private final AdminAuditService audit;
    private final ClockService clock;
    private final PushNotificationService push;
    private final NotificationService notifications;
    private final org.springframework.transaction.support.TransactionTemplate tx;

    private final boolean mailEnabled;
    private final String from;
    private final String inboundDomain;
    private final int retentionDays;
    private final AtomicReference<Instant> lastAlertMail = new AtomicReference<>(Instant.EPOCH);

    public AdminInboxService(AdminConversationRepository conversations,
                             AdminConversationMessageRepository messages,
                             UserRepository users,
                             ClubCreationRequestRepository clubRequests,
                             ResendMailClient mailClient,
                             MailTemplate mailTemplate,
                             MailLogService mailLog,
                             AdminAuditService audit,
                             ClockService clock,
                             PushNotificationService push,
                             NotificationService notifications,
                             org.springframework.transaction.support.TransactionTemplate tx,
                             @Value("${app.mail.enabled:false}") boolean mailEnabled,
                             @Value("${app.mail.inbox.from:}") String from,
                             @Value("${app.mail.inbox.inbound-domain:}") String inboundDomain,
                             @Value("${app.mail.inbox.retention-days:730}") int retentionDays) {
        this.conversations = conversations;
        this.messages = messages;
        this.users = users;
        this.clubRequests = clubRequests;
        this.mailClient = mailClient;
        this.mailTemplate = mailTemplate;
        this.mailLog = mailLog;
        this.audit = audit;
        this.clock = clock;
        this.push = push;
        this.notifications = notifications;
        this.tx = tx;
        this.mailEnabled = mailEnabled;
        this.from = from == null ? "" : from.trim();
        this.inboundDomain = inboundDomain == null ? "" : inboundDomain.trim().toLowerCase(Locale.ROOT);
        this.retentionDays = retentionDays;
    }

    // =========================================================================================
    // Lecture
    // =========================================================================================

    /** Ce que l'écran affiche en tête : d'où partent les messages, et si les réponses reviennent. */
    public Status status() {
        return new Status(mailEnabled, from.isEmpty() ? null : from, !inboundDomain.isEmpty(),
                inboundDomain.isEmpty() ? null : "r-…@" + inboundDomain, mailTemplate.replyTo());
    }

    /**
     * Les fils, du plus récent au plus ancien.
     *
     * @param filter {@code inbox} (ouverts), {@code unread}, {@code accounts}, {@code requests},
     *               {@code others} ou {@code archived}
     */
    @Transactional(readOnly = true)
    public List<Summary> list(String filter, String q) {
        String f = filter == null ? "inbox" : filter;
        ConversationStatus status = "archived".equals(f) ? ConversationStatus.ARCHIVED
                : "unread".equals(f) ? null : ConversationStatus.OPEN;
        String query = q == null ? "" : q.trim();
        List<AdminConversation> found = conversations.search(status, "unread".equals(f), query, PageRequest.of(0, 300));
        Map<UUID, User> byId = usersOf(found);
        Map<UUID, ClubCreationRequest> requests = requestsOf(found);
        List<Summary> out = new ArrayList<>();
        for (AdminConversation c : found) {
            Contact contact = contactOf(c, byId, requests);
            boolean keep = switch (f) {
                case "accounts" -> c.getUserId() != null;
                case "requests" -> c.getUserId() == null && c.getClubRequestId() != null;
                case "others" -> c.getUserId() == null && c.getClubRequestId() == null;
                default -> true;
            };
            if (keep) {
                out.add(new Summary(c.getId(), contact, c.getSubject(), c.getLastPreview(), c.getLastDirection(),
                        c.getLastMessageAt(), c.getUnreadCount(), c.getStatus()));
            }
        }
        return out;
    }

    /** Un fil et ses messages. L'ouvrir le marque comme lu. */
    @Transactional
    public Detail open(UUID id) {
        AdminConversation c = conversations.findById(id).orElseThrow(() -> new NotFoundException("Conversation introuvable."));
        if (c.getUnreadCount() > 0) {
            c.setUnreadCount(0);
        }
        return detail(c);
    }

    /** Somme des messages non lus : le badge du menu. */
    @Transactional(readOnly = true)
    public long unread() {
        return conversations.totalUnread();
    }

    /** Les fils d'un compte : le lien depuis sa fiche. */
    @Transactional(readOnly = true)
    public List<Summary> forUser(UUID userId) {
        return toSummaries(conversations.findByUserIdOrderByLastMessageAtDesc(userId));
    }

    /** Les fils d'une demande de club. */
    @Transactional(readOnly = true)
    public List<Summary> forClubRequest(UUID requestId) {
        return toSummaries(conversations.findByClubRequestIdOrderByLastMessageAtDesc(requestId));
    }

    /**
     * Destinataires possibles d'une nouvelle conversation : comptes et demandes de club dont le
     * nom, le club ou l'adresse contient la recherche.
     */
    @Transactional(readOnly = true)
    public List<ContactOption> contacts(String q) {
        String query = q == null ? "" : q.trim();
        if (query.length() < 2) return List.of();
        List<ContactOption> out = new ArrayList<>();
        for (User u : users.searchAdmin(null, null, null, null, query, PageRequest.of(0, 8)).getContent()) {
            if (u.getRole() == UserRole.PLATFORM_ADMIN || u.getEmail() == null || u.getEmail().endsWith(".invalid")) continue;
            out.add(new ContactOption("USER", u.getId(), u.getFullName(), u.getEmail(), userLabel(u)));
        }
        for (ClubCreationRequest r : clubRequests.searchForInbox(query, PageRequest.of(0, 6))) {
            out.add(new ContactOption("REQUEST", r.getId(), r.getFullName(), r.getEmail(), requestLabel(r)));
        }
        return out;
    }

    // =========================================================================================
    // Écriture
    // =========================================================================================

    /**
     * Écrit à un contact : un compte, une demande de club, ou une adresse libre. Un fil existe
     * déjà pour ce contact ? Le message s'y ajoute (un fil par contact, comme une messagerie).
     */
    public Detail start(UUID userId, UUID clubRequestId, String email, String name,
                        String subject, String body, UUID adminId) {
        String s = clean(subject, 200);
        String text = clean(body, 20000);
        if (s == null || text == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Sujet et message requis.");

        AdminConversation c;
        if (userId != null) {
            User u = users.findById(userId).orElseThrow(() -> new NotFoundException("Compte introuvable."));
            c = conversations.findByUserIdOrderByLastMessageAtDesc(userId).stream().findFirst()
                    .orElseGet(() -> newConversation(u.getEmail(), u.getFullName(), u.getId(), null));
        } else if (clubRequestId != null) {
            ClubCreationRequest r = clubRequests.findById(clubRequestId)
                    .orElseThrow(() -> new NotFoundException("Demande introuvable."));
            c = conversations.findByClubRequestIdOrderByLastMessageAtDesc(clubRequestId).stream().findFirst()
                    .orElseGet(() -> {
                        // L'auteur de la demande a peut-être déjà un compte (demande validée).
                        UUID linked = r.getCreatedUserId();
                        return newConversation(r.getEmail(), r.getFullName(), linked, r.getId());
                    });
        } else {
            String address = normalizeEmail(email);
            if (address == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Adresse e-mail invalide.");
            c = conversations.findByEmailIgnoreCaseOrderByLastMessageAtDesc(address).stream().findFirst()
                    .orElseGet(() -> {
                        User known = users.findByEmailIgnoreCase(address).orElse(null);
                        ClubCreationRequest req = known == null
                                ? clubRequests.findFirstByEmailIgnoreCaseOrderByCreatedAtDesc(address).orElse(null) : null;
                        String display = clean(name, 160);
                        if (display == null) display = known != null ? known.getFullName() : req != null ? req.getFullName() : null;
                        return newConversation(address, display, known != null ? known.getId() : null,
                                req != null ? req.getId() : null);
                    });
        }
        c.setSubject(s);
        c.setStatus(ConversationStatus.OPEN);
        c = conversations.save(c);
        deliver(c, s, text, adminId);
        return detailOf(c.getId());
    }

    /** Répond dans un fil. Le sujet reprend celui du fil, préfixé « Re : » s'il ne l'est pas. */
    public Detail reply(UUID conversationId, String body, UUID adminId) {
        String text = clean(body, 20000);
        if (text == null) throw new ApiException(HttpStatus.BAD_REQUEST, "Le message est vide.");
        AdminConversation c = conversations.findById(conversationId)
                .orElseThrow(() -> new NotFoundException("Conversation introuvable."));
        String base = c.getSubject() == null || c.getSubject().isBlank() ? "Darilab" : c.getSubject();
        String subject = base.matches("(?i)^(re|tr|fwd?)\\s?:.*") ? base : "Re : " + base;
        c.setStatus(ConversationStatus.OPEN);
        c.setUnreadCount(0);
        conversations.save(c);
        deliver(c, clean(subject, 200), text, adminId);
        return detailOf(c.getId());
    }

    /** Renvoie un message dont l'envoi a échoué. */
    public Detail retry(UUID messageId, UUID adminId) {
        AdminConversationMessage m = messages.findById(messageId)
                .orElseThrow(() -> new NotFoundException("Message introuvable."));
        if (m.getDirection() != MessageDirection.OUT || m.getDeliveryError() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Ce message est déjà parti.");
        }
        AdminConversation c = conversations.findById(m.getConversationId())
                .orElseThrow(() -> new NotFoundException("Conversation introuvable."));
        String error = send(c, m.getSubject(), m.getBody());
        m.setDeliveryError(error);
        messages.save(m);
        if (error != null) throw new ApiException(HttpStatus.BAD_GATEWAY, "L'envoi a encore échoué : " + error);
        return detailOf(c.getId());
    }

    @Transactional
    public void setStatus(UUID id, ConversationStatus status) {
        AdminConversation c = conversations.findById(id).orElseThrow(() -> new NotFoundException("Conversation introuvable."));
        c.setStatus(status);
    }

    @Transactional
    public void markUnread(UUID id) {
        AdminConversation c = conversations.findById(id).orElseThrow(() -> new NotFoundException("Conversation introuvable."));
        if (c.getUnreadCount() == 0) c.setUnreadCount(1);
    }

    @Transactional
    public void delete(UUID id) {
        AdminConversation c = conversations.findById(id).orElseThrow(() -> new NotFoundException("Conversation introuvable."));
        messages.deleteAll(messages.findByConversationIdOrderByCreatedAtAsc(id));
        conversations.delete(c);
    }

    // =========================================================================================
    // Réception
    // =========================================================================================

    /** Un e-mail reçu, tel que le fournisseur le décrit (corps déjà lu par l'API de réception). */
    public record Inbound(String providerId, String from, List<String> to, String subject,
                          String text, String html, String messageId, List<String> attachments) {
    }

    /**
     * Range un e-mail reçu dans son fil : par l'adresse de réponse du fil d'abord, par l'adresse
     * de l'expéditeur ensuite ; à défaut, un nouveau fil s'ouvre (un prospect qui écrit).
     *
     * @return le fil, ou vide si le message était déjà rangé (webhook rejoué)
     */
    @Transactional
    public Optional<UUID> receive(Inbound in) {
        if (in.providerId() != null && messages.existsByProviderId(in.providerId())) {
            return Optional.empty();
        }
        String fromAddress = normalizeEmail(in.from());
        String fromName = displayName(in.from());

        AdminConversation c = null;
        for (String to : in.to() == null ? List.<String>of() : in.to()) {
            Matcher m = TOKEN_ADDRESS.matcher(to == null ? "" : to);
            if (m.find() && (inboundDomain.isEmpty() || m.group(2).equalsIgnoreCase(inboundDomain))) {
                c = conversations.findByReplyToken(m.group(1).toLowerCase(Locale.ROOT)).orElse(null);
                if (c != null) break;
            }
        }
        if (c == null && fromAddress != null) {
            c = conversations.findByEmailIgnoreCaseOrderByLastMessageAtDesc(fromAddress).stream().findFirst().orElse(null);
        }
        if (c == null) {
            String address = fromAddress != null ? fromAddress : "inconnu@invalid";
            User known = fromAddress == null ? null : users.findByEmailIgnoreCase(fromAddress).orElse(null);
            ClubCreationRequest req = known == null && fromAddress != null
                    ? clubRequests.findFirstByEmailIgnoreCaseOrderByCreatedAtDesc(fromAddress).orElse(null) : null;
            String display = known != null ? known.getFullName() : req != null ? req.getFullName() : fromName;
            c = newConversation(address, display, known != null ? known.getId() : null, req != null ? req.getId() : null);
            c.setSubject(clean(in.subject(), 200));
        }

        String raw = in.text();
        if (!StringUtils.hasText(raw) && StringUtils.hasText(in.html())) raw = htmlToText(in.html());
        String[] parts = splitQuoted(raw == null ? "" : raw);
        String body = parts[0].isBlank() ? "(message vide)" : parts[0];

        AdminConversationMessage msg = new AdminConversationMessage();
        msg.setDirection(MessageDirection.IN);
        msg.setFromEmail(fromAddress);
        msg.setSubject(clean(in.subject(), 200));
        msg.setBody(truncate(body, 20000));
        msg.setQuoted(parts[1] == null ? null : truncate(parts[1], 20000));
        msg.setProviderId(in.providerId());
        msg.setMessageId(truncate(in.messageId(), 500));
        if (in.attachments() != null && !in.attachments().isEmpty()) {
            msg.setAttachments(truncate(String.join("\n", in.attachments()), 1000));
        }
        boolean wasRead = c.getUnreadCount() == 0;
        c.setUnreadCount(c.getUnreadCount() + 1);
        c.setStatus(ConversationStatus.OPEN);
        touch(c, MessageDirection.IN, body);
        if (c.getContactName() == null && fromName != null) c.setContactName(truncate(fromName, 160));
        c = conversations.save(c);
        msg.setConversationId(c.getId());
        messages.save(msg);

        if (wasRead) alertAdmins(c);
        return Optional.of(c.getId());
    }

    /** Fils sans activité depuis la durée de conservation : purgés la nuit. */
    @Transactional
    public int purgeExpired() {
        if (retentionDays <= 0) return 0;
        Instant cutoff = clock.instant().minus(retentionDays, ChronoUnit.DAYS);
        messages.deleteOfInactiveBefore(cutoff);
        return conversations.deleteInactiveBefore(cutoff);
    }

    // =========================================================================================
    // Envoi
    // =========================================================================================

    private void deliver(AdminConversation c, String subject, String text, UUID adminId) {
        String error = send(c, subject, text);
        AdminConversationMessage m = new AdminConversationMessage();
        m.setConversationId(c.getId());
        m.setDirection(MessageDirection.OUT);
        m.setSubject(subject);
        m.setBody(text);
        m.setAuthorId(adminId);
        m.setAuthorName(adminId == null ? null : users.findById(adminId).map(User::getFullName).orElse(null));
        m.setDeliveryError(error);
        messages.save(m);
        touch(c, MessageDirection.OUT, text);
        conversations.save(c);
        audit.recordDetached(AdminAuditAction.ADMIN_EMAIL_SENT,
                c.getUserId() != null ? AdminAuditTarget.USER : AdminAuditTarget.PLATFORM,
                c.getUserId(), c.getContactName() != null ? c.getContactName() : c.getEmail(),
                "Messagerie : « " + subject + " »" + (error != null ? " (échec)" : ""));
    }

    /** Envoie ; rend le motif d'échec, ou {@code null} quand le message est parti. */
    private String send(AdminConversation c, String subject, String text) {
        if (c.getEmail() == null || c.getEmail().endsWith(".invalid") || c.getEmail().endsWith("@invalid")) {
            return "Adresse non délivrable.";
        }
        MailTemplate.Rendered mail = mailTemplate.renderConversation(subject, paragraphs(text));
        if (!mailEnabled) {
            log.info("[mail désactivé] messagerie -> {} : {}", c.getEmail(), subject);
            return null;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        messages.findByConversationIdOrderByCreatedAtAsc(c.getId()).stream()
                .filter(m -> m.getDirection() == MessageDirection.IN && StringUtils.hasText(m.getMessageId()))
                .reduce((a, b) -> b)
                .ifPresent(last -> {
                    headers.put("In-Reply-To", last.getMessageId());
                    headers.put("References", last.getMessageId());
                });
        try {
            mailClient.sendConversation(from, c.getEmail(), subject, mail.html(), mail.text(), replyToOf(c), headers);
            mailLog.record(c.getEmail(), subject, MailKind.ADMIN_MESSAGE, MailTemplate.Audience.COACH, null);
            return null;
        } catch (RuntimeException ex) {
            mailLog.record(c.getEmail(), subject, MailKind.ADMIN_MESSAGE, MailTemplate.Audience.COACH, ex.getMessage());
            log.error("Échec d'envoi de la messagerie à {} : {}", c.getEmail(), ex.getMessage());
            return truncate(ex.getMessage() == null ? "Échec d'envoi." : ex.getMessage(), 500);
        }
    }

    /** Adresse de réponse du fil, ou l'adresse de réponse générale quand la réception n'est pas en place. */
    String replyToOf(AdminConversation c) {
        if (!inboundDomain.isEmpty()) {
            return "Darilab <r-" + c.getReplyToken() + "@" + inboundDomain + ">";
        }
        return mailTemplate.replyTo();
    }

    private void alertAdmins(AdminConversation c) {
        String who = c.getContactName() != null ? c.getContactName() : c.getEmail();
        String url = "/admin/messages?c=" + c.getId();
        for (User admin : users.findByRoleAndStatus(UserRole.PLATFORM_ADMIN, UserStatus.ACTIVE)) {
            try {
                if (push.canReach(admin.getId())) {
                    push.sendToUser(admin.getId(), "Nouvelle réponse", who + " a répondu dans la messagerie.", url);
                    continue;
                }
                Instant now = clock.instant();
                Instant last = lastAlertMail.get();
                if (Duration.between(last, now).compareTo(ALERT_MAIL_COOLDOWN) >= 0
                        && lastAlertMail.compareAndSet(last, now)) {
                    notifications.notifyInboxReply(admin, who, c.getId());
                }
            } catch (RuntimeException ex) {
                log.warn("Alerte de messagerie non envoyée à {} : {}", admin.getEmail(), ex.getMessage());
            }
        }
    }

    // =========================================================================================
    // Outils
    // =========================================================================================

    private AdminConversation newConversation(String email, String name, UUID userId, UUID clubRequestId) {
        AdminConversation c = new AdminConversation();
        c.setEmail(email.toLowerCase(Locale.ROOT));
        c.setContactName(truncate(name, 160));
        c.setUserId(userId);
        c.setClubRequestId(clubRequestId);
        c.setReplyToken(newToken());
        c.setLastMessageAt(clock.instant());
        return c;
    }

    private static String newToken() {
        char[] out = new char[24];
        for (int i = 0; i < out.length; i++) out[i] = TOKEN_CHARS[RANDOM.nextInt(TOKEN_CHARS.length)];
        return new String(out);
    }

    private void touch(AdminConversation c, MessageDirection direction, String text) {
        c.setLastMessageAt(clock.instant());
        c.setLastDirection(direction);
        c.setLastPreview(truncate(text.replaceAll("\\s+", " ").trim(), 200));
    }

    /** Relit le fil dans une transaction courte : les fiches liées (club du compte) se chargent à la demande. */
    private Detail detailOf(UUID id) {
        return tx.execute(status -> detail(conversations.findById(id).orElseThrow()));
    }

    private Detail detail(AdminConversation c) {
        Map<UUID, User> byId = usersOf(List.of(c));
        Map<UUID, ClubCreationRequest> requests = requestsOf(List.of(c));
        List<Message> list = messages.findByConversationIdOrderByCreatedAtAsc(c.getId()).stream()
                .map(m -> new Message(m.getId(), m.getDirection(), m.getCreatedAt(), m.getSubject(), m.getBody(),
                        m.getQuoted(), m.getFromEmail() != null && !m.getFromEmail().equalsIgnoreCase(c.getEmail()) ? m.getFromEmail() : null,
                        m.getAttachments() == null ? List.of() : List.of(m.getAttachments().split("\n")),
                        m.getAuthorName(), m.getDeliveryError()))
                .toList();
        return new Detail(c.getId(), contactOf(c, byId, requests), c.getSubject(), c.getStatus(), c.getUnreadCount(), list);
    }

    private List<Summary> toSummaries(List<AdminConversation> found) {
        Map<UUID, User> byId = usersOf(found);
        Map<UUID, ClubCreationRequest> requests = requestsOf(found);
        return found.stream().map(c -> new Summary(c.getId(), contactOf(c, byId, requests), c.getSubject(),
                c.getLastPreview(), c.getLastDirection(), c.getLastMessageAt(), c.getUnreadCount(), c.getStatus())).toList();
    }

    private Map<UUID, User> usersOf(List<AdminConversation> list) {
        Set<UUID> ids = list.stream().map(AdminConversation::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) return Map.of();
        return users.findAllById(ids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
    }

    private Map<UUID, ClubCreationRequest> requestsOf(List<AdminConversation> list) {
        Set<UUID> ids = list.stream().map(AdminConversation::getClubRequestId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) return Map.of();
        Map<UUID, ClubCreationRequest> out = new HashMap<>();
        clubRequests.findAllById(ids).forEach(r -> out.put(r.getId(), r));
        return out;
    }

    private Contact contactOf(AdminConversation c, Map<UUID, User> byId, Map<UUID, ClubCreationRequest> requests) {
        User u = c.getUserId() == null ? null : byId.get(c.getUserId());
        ClubCreationRequest r = c.getClubRequestId() == null ? null : requests.get(c.getClubRequestId());
        String name = c.getContactName();
        if (u != null) {
            String kind = u.getRole() == UserRole.ATHLETE ? "ATHLETE" : u.getRole() == UserRole.PLATFORM_ADMIN ? "ADMIN" : "COACH";
            return new Contact(kind, u.getFullName() != null ? u.getFullName() : name, c.getEmail(), userLabel(u),
                    u.getId(), r != null ? r.getId() : null);
        }
        if (r != null) {
            return new Contact("REQUEST", name != null ? name : r.getFullName(), c.getEmail(), requestLabel(r), null, r.getId());
        }
        return new Contact("CONTACT", name, c.getEmail(), "Contact", null, null);
    }

    private static String userLabel(User u) {
        String role = switch (u.getRole()) {
            case ATHLETE -> "Athlète";
            case HEAD_COACH -> "Coach responsable";
            case PLATFORM_ADMIN -> "Administrateur";
            default -> "Coach";
        };
        if (u.getClub() != null && !u.getClub().isPersonal() && u.getClub().getName() != null) {
            return role + " · " + u.getClub().getName();
        }
        return role;
    }

    private static String requestLabel(ClubCreationRequest r) {
        return "Demande de club · " + r.getClubName() + " (" + r.getStatus().label().toLowerCase(Locale.ROOT) + ")";
    }

    private static String paragraphs(String text) {
        StringBuilder out = new StringBuilder();
        for (String block : (text == null ? "" : text.trim()).split("\\n\\s*\\n")) {
            if (!block.isBlank()) {
                out.append("<p>").append(HtmlUtils.htmlEscape(block.trim(), "UTF-8").replace("\n", "<br>")).append("</p>");
            }
        }
        return out.toString();
    }

    /** {@code "Marie Dupont <marie@x.fr>"} ou {@code "marie@x.fr"} → {@code marie@x.fr}, en minuscules. */
    static String normalizeEmail(String raw) {
        if (raw == null) return null;
        Matcher angle = ANGLE_ADDRESS.matcher(raw);
        String candidate = angle.find() ? angle.group(1) : raw.trim();
        Matcher bare = BARE_ADDRESS.matcher(candidate);
        return bare.matches() || bare.find() ? bare.group(1).toLowerCase(Locale.ROOT) : null;
    }

    /** Nom d'affichage de {@code "Marie Dupont <marie@x.fr>"}, ou {@code null}. */
    static String displayName(String raw) {
        if (raw == null) return null;
        int lt = raw.indexOf('<');
        if (lt <= 0) return null;
        String name = raw.substring(0, lt).trim().replaceAll("^\"|\"$", "").trim();
        return name.isEmpty() ? null : name;
    }

    private static final List<Pattern> QUOTE_STARTS = List.of(
            // « Le jeu. 10 déc. 2026 à 18:00, Darilab <…> a écrit : » (parfois coupé sur deux lignes)
            Pattern.compile("(?im)^[ \\t>]*Le\\s.{4,300}?\\sa\\s+écrit\\s*:\\s*$"),
            Pattern.compile("(?im)^[ \\t>]*On\\s.{4,300}?\\swrote\\s*:\\s*$"),
            Pattern.compile("(?im)^[ \\t]*-{2,}\\s*(Original Message|Message d'origine|Message original)\\s*-{2,}"),
            // Outlook : « De : … » suivi d'un « Envoyé : » / « Objet : »
            Pattern.compile("(?im)^[ \\t]*(De|From)\\s*:.*\\R(.*\\R){0,3}?[ \\t]*(Envoyé|Sent|Date|Objet|Subject)\\s*:"),
            Pattern.compile("(?m)^[ \\t]*>"));

    /**
     * Sépare la réponse de la citation des échanges précédents. Rend {@code [réponse, citation]} ;
     * la citation vaut {@code null} quand il n'y en a pas.
     */
    static String[] splitQuoted(String text) {
        String t = text.replace("\r\n", "\n").replace('\r', '\n');
        int cut = -1;
        for (Pattern p : QUOTE_STARTS) {
            Matcher m = p.matcher(t);
            if (m.find() && (cut < 0 || m.start() < cut)) cut = m.start();
        }
        if (cut <= 0) {
            return new String[]{t.strip(), null};
        }
        String head = t.substring(0, cut).strip();
        String tail = t.substring(cut).strip();
        if (head.isEmpty()) return new String[]{t.strip(), null};
        return new String[]{head, tail.isEmpty() ? null : tail};
    }

    /** HTML reçu → texte : on ne rend jamais le HTML d'un expéditeur dans l'admin. */
    static String htmlToText(String html) {
        String s = html
                .replaceAll("(?is)<(head|style|script)[^>]*>.*?</\\1>", "")
                .replaceAll("(?is)<blockquote[^>]*>", "\n> ")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</(p|div|li|tr|h[1-6]|blockquote)>", "\n")
                .replaceAll("<[^>]+>", "");
        s = HtmlUtils.htmlUnescape(s);
        return s.replace('\u00a0', ' ').replaceAll("[ \\t]+\n", "\n").replaceAll("\n{3,}", "\n\n").strip();
    }

    private static String clean(String s, int max) {
        if (s == null) return null;
        String t = s.strip();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
