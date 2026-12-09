package com.coachrun.service;

import com.coachrun.dto.request.AnnouncementRequest;
import com.coachrun.dto.response.AdminAnnouncementResponse;
import com.coachrun.dto.response.AnnouncementResponse;
import com.coachrun.entity.Announcement;
import com.coachrun.entity.AnnouncementReceipt;
import com.coachrun.entity.enums.AnnouncementAudience;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.exception.ApiException;
import com.coachrun.exception.NotFoundException;
import com.coachrun.repository.AnnouncementReceiptRepository;
import com.coachrun.repository.AnnouncementRepository;
import com.coachrun.security.AuthPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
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

    // --- Back-office -----------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<AdminAnnouncementResponse> list() {
        Map<UUID, AnnouncementReceiptRepository.Stats> stats = receipts.stats().stream()
                .collect(Collectors.toMap(AnnouncementReceiptRepository.Stats::getAnnouncementId, Function.identity()));
        Instant now = clock.instant();
        return announcements.findAllByOrderByStartsAtDesc().stream().map(a -> {
            AnnouncementReceiptRepository.Stats s = stats.get(a.getId());
            return AdminAnnouncementResponse.from(a, now,
                    s == null ? 0 : nz(s.getSeen()), s == null ? 0 : nz(s.getClicked()),
                    s == null ? 0 : nz(s.getDismissed()));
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
