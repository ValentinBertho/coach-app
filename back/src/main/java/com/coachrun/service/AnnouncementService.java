package com.coachrun.service;

import com.coachrun.dto.request.AnnouncementRequest;
import com.coachrun.dto.request.NpsAnswerRequest;
import com.coachrun.dto.response.AdminNpsResponse;
import com.coachrun.dto.response.AdminAnnouncementResponse;
import com.coachrun.dto.response.AnnouncementResponse;
import com.coachrun.entity.Announcement;
import com.coachrun.entity.AnnouncementReceipt;
import com.coachrun.entity.NpsResponse;
import com.coachrun.entity.User;
import com.coachrun.entity.enums.AnnouncementKind;
import com.coachrun.entity.enums.AnnouncementAudience;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.exception.ApiException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.AnnouncementReceiptRepository;
import com.coachrun.repository.AnnouncementRepository;
import com.coachrun.repository.NpsResponseRepository;
import com.coachrun.repository.UserRepository;
import com.coachrun.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Annonces dans l'app : un bandeau que l'équipe publie (nouvelle fonction, maintenance prévue)
 * et que chaque compte peut fermer.
 *
 * <p>Une seule annonce à la fois par compte, la plus récente : deux bandeaux empilés au-dessus
 * de l'écran, c'est déjà une page de publicité. Les administrateurs et les sessions empruntées
 * n'en voient pas et ne comptent pas dans la portée.</p>
 */
@Service
@RequiredArgsConstructor
public class AnnouncementService {

    private final AnnouncementRepository announcements;
    private final AnnouncementReceiptRepository receipts;
    private final ClockService clock;
    private final NpsResponseRepository npsResponses;
    private final UserRepository users;

    // --- Back-office -----------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<AdminAnnouncementResponse> list() {
        Map<UUID, AnnouncementReceiptRepository.Stats> stats = receipts.stats().stream()
                .collect(Collectors.toMap(AnnouncementReceiptRepository.Stats::getAnnouncementId, Function.identity()));
        Instant now = clock.instant();
        List<Announcement> all = announcements.findAllByOrderByStartsAtDesc();
        Map<UUID, List<NpsResponse>> answers = npsResponses.findByAnnouncementIdIn(all.stream()
                        .filter(a -> a.getKind() == AnnouncementKind.NPS).map(Announcement::getId).toList())
                .stream().collect(Collectors.groupingBy(NpsResponse::getAnnouncementId));
        return all.stream().map(a -> {
            AnnouncementReceiptRepository.Stats s = stats.get(a.getId());
            List<NpsResponse> rs = answers.getOrDefault(a.getId(), List.of());
            return AdminAnnouncementResponse.from(a, now,
                    s == null ? 0 : nz(s.getSeen()), s == null ? 0 : nz(s.getClicked()),
                    s == null ? 0 : nz(s.getDismissed()), rs.size(), npsOf(rs));
        }).toList();
    }

    @Transactional
    public AdminAnnouncementResponse create(AnnouncementRequest request, UUID adminId) {
        Announcement a = new Announcement();
        a.setCreatedBy(adminId);
        apply(a, request);
        announcements.save(a);
        return AdminAnnouncementResponse.from(a, clock.instant(), 0, 0, 0);
    }

    @Transactional
    public AdminAnnouncementResponse update(UUID id, AnnouncementRequest request) {
        Announcement a = announcements.findById(id).orElseThrow(() -> new NotFoundException("Annonce introuvable"));
        apply(a, request);
        return list().stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseGet(() -> AdminAnnouncementResponse.from(a, clock.instant(), 0, 0, 0));
    }

    @Transactional
    public void delete(UUID id) {
        if (!announcements.existsById(id)) {
            throw new NotFoundException("Annonce introuvable");
        }
        announcements.deleteById(id);
    }

    private void apply(Announcement a, AnnouncementRequest r) {
        Instant start = r.startsAt() != null ? r.startsAt() : (a.getStartsAt() != null ? a.getStartsAt() : clock.instant());
        if (r.endsAt() != null && !r.endsAt().isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La fin doit suivre le début.");
        }
        a.setTitle(r.title().trim());
        a.setBody(blankToNull(r.body()));
        a.setAudience(r.audience() != null ? r.audience() : AnnouncementAudience.ALL);
        a.setLinkUrl(blankToNull(r.linkUrl()));
        a.setLinkLabel(a.getLinkUrl() == null ? null : blankToNull(r.linkLabel()));
        a.setStartsAt(start);
        a.setEndsAt(r.endsAt());
        if (r.active() != null) {
            a.setActive(r.active());
        }
        if (r.kind() != null) {
            a.setKind(r.kind());
        }
        if (a.getKind() == AnnouncementKind.NPS) {
            // La question porte la réponse : un lien détournerait de la note, qu'on veut d'un geste.
            a.setLinkUrl(null);
            a.setLinkLabel(null);
        }
    }

    // --- NPS -------------------------------------------------------------------------------

    /**
     * Note donnée dans un bandeau NPS. Une réponse par compte : répondre à nouveau remplace la
     * première (on corrige une note mal tapée). Le bandeau est ensuite considéré comme fermé.
     */
    @Transactional
    public void answer(AuthPrincipal principal, UUID announcementId, NpsAnswerRequest request) {
        if (principal == null || principal.impersonated() || principal.role() == UserRole.PLATFORM_ADMIN) {
            return;
        }
        Announcement a = announcements.findById(announcementId)
                .orElseThrow(() -> new NotFoundException("Annonce introuvable"));
        if (a.getKind() != AnnouncementKind.NPS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Cette annonce ne pose pas de question.");
        }
        NpsResponse r = npsResponses.findByAnnouncementIdAndUserId(announcementId, principal.userId())
                .orElseGet(() -> {
                    NpsResponse n = new NpsResponse();
                    n.setAnnouncementId(announcementId);
                    n.setUserId(principal.userId());
                    return n;
                });
        r.setRole(principal.role() == UserRole.ATHLETE ? "ATHLETE" : "COACH");
        r.setScore(request.score());
        r.setComment(blankToNull(request.comment()));
        npsResponses.save(r);
        mark(principal, announcementId, Interaction.DISMISSED);
    }

    /** Résultat détaillé d'un bandeau NPS, pour le back-office. */
    @Transactional(readOnly = true)
    public AdminNpsResponse nps(UUID announcementId) {
        Announcement a = announcements.findById(announcementId)
                .orElseThrow(() -> new NotFoundException("Annonce introuvable"));
        List<NpsResponse> rs = npsResponses.findByAnnouncementIdOrderByCreatedAtDesc(announcementId);
        long seen = receipts.stats().stream().filter(s -> s.getAnnouncementId().equals(announcementId))
                .findFirst().map(s -> nz(s.getSeen())).orElse(0L);
        List<Long> distribution = new ArrayList<>();
        for (int i = 0; i <= 10; i++) {
            final int score = i;
            distribution.add(rs.stream().filter(x -> x.getScore() == score).count());
        }
        long promoters = rs.stream().filter(x -> x.getScore() >= 9).count();
        long detractors = rs.stream().filter(x -> x.getScore() <= 6).count();
        List<AdminNpsResponse.RoleScore> byRole = new ArrayList<>();
        for (String role : List.of("COACH", "ATHLETE")) {
            List<NpsResponse> of = rs.stream().filter(x -> role.equals(x.getRole())).toList();
            byRole.add(new AdminNpsResponse.RoleScore(role, of.size(), npsOf(of)));
        }
        Map<UUID, String> names = users.findAllById(rs.stream().map(NpsResponse::getUserId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId, u -> u.getFullName() == null ? "" : u.getFullName()));
        List<AdminNpsResponse.Verbatim> verbatims = rs.stream()
                .filter(x -> x.getComment() != null)
                .map(x -> new AdminNpsResponse.Verbatim(x.getUpdatedAt(), x.getScore(), x.getComment(), x.getRole(),
                        x.getUserId(), names.get(x.getUserId())))
                .toList();
        return new AdminNpsResponse(a.getId(), a.getTitle(), rs.size(), seen, npsOf(rs),
                promoters, rs.size() - promoters - detractors, detractors, distribution, byRole, verbatims);
    }

    static Integer npsOf(List<NpsResponse> rs) {
        long promoters = rs.stream().filter(x -> x.getScore() >= 9).count();
        long detractors = rs.stream().filter(x -> x.getScore() <= 6).count();
        return AdminNpsResponse.score(promoters, detractors, rs.size());
    }

    // --- Côté utilisateur ------------------------------------------------------------------

    /** L'annonce à montrer à ce compte, s'il y en a une qu'il n'a pas fermée. */
    @Transactional(readOnly = true)
    public Optional<AnnouncementResponse> current(AuthPrincipal principal) {
        if (principal == null || principal.impersonated() || principal.role() == UserRole.PLATFORM_ADMIN) {
            return Optional.empty();
        }
        List<Announcement> live = announcements.findLive(clock.instant()).stream()
                .filter(a -> reaches(a.getAudience(), principal.role()))
                .toList();
        if (live.isEmpty()) {
            return Optional.empty();
        }
        Set<UUID> dismissed = receipts.findByUserIdAndAnnouncementIdIn(principal.userId(),
                        live.stream().map(Announcement::getId).toList()).stream()
                .filter(r -> r.getDismissedAt() != null)
                .map(AnnouncementReceipt::getAnnouncementId)
                .collect(Collectors.toSet());
        return live.stream().filter(a -> !dismissed.contains(a.getId())).findFirst().map(AnnouncementResponse::from);
    }

    public enum Interaction { SEEN, CLICKED, DISMISSED }

    /** Vue, clic ou fermeture. Idempotent : seule la première date est gardée. */
    @Transactional
    public void mark(AuthPrincipal principal, UUID announcementId, Interaction interaction) {
        if (principal == null || principal.impersonated() || principal.role() == UserRole.PLATFORM_ADMIN) {
            return;
        }
        if (!announcements.existsById(announcementId)) {
            throw new NotFoundException("Annonce introuvable");
        }
        AnnouncementReceipt r = receipts.findByAnnouncementIdAndUserId(announcementId, principal.userId())
                .orElseGet(() -> {
                    AnnouncementReceipt n = new AnnouncementReceipt();
                    n.setAnnouncementId(announcementId);
                    n.setUserId(principal.userId());
                    return n;
                });
        Instant now = clock.instant();
        if (r.getSeenAt() == null) {
            r.setSeenAt(now);
        }
        if (interaction == Interaction.CLICKED && r.getClickedAt() == null) {
            r.setClickedAt(now);
        }
        if (interaction == Interaction.DISMISSED && r.getDismissedAt() == null) {
            r.setDismissedAt(now);
        }
        receipts.save(r);
    }

    static boolean reaches(AnnouncementAudience audience, UserRole role) {
        return switch (audience == null ? AnnouncementAudience.ALL : audience) {
            case ALL -> true;
            case COACHES -> role == UserRole.HEAD_COACH || role == UserRole.COACH;
            case ATHLETES -> role == UserRole.ATHLETE;
        };
    }

    private static long nz(Long v) {
        return v == null ? 0 : v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
