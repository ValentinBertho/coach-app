package com.coachrun.service;

import com.coachrun.integration.ResendMailClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Réception des réponses de la messagerie d'administration, par le webhook {@code email.received}
 * de Resend.
 *
 * <p>Le webhook est public : il n'est cru que s'il porte une signature valide (format Svix, celui
 * de Resend) calculée avec le secret du webhook ({@code RESEND_WEBHOOK_SECRET}), et récente de
 * moins de cinq minutes (un webhook capturé ne se rejoue pas). Il ne transporte que des
 * métadonnées : le corps se lit ensuite par l'API de réception.</p>
 */
@Slf4j
@Service
public class InboundMailService {

    static final long TOLERANCE_SECONDS = 300;

    public enum Outcome { ACCEPTED, DUPLICATE, IGNORED, REJECTED, DISABLED }

    private final AdminInboxService inbox;
    private final ResendMailClient mailClient;
    private final ObjectMapper json;
    private final ClockService clock;
    private final String secret;

    public InboundMailService(AdminInboxService inbox, ResendMailClient mailClient, ObjectMapper json,
                              ClockService clock, @Value("${app.mail.inbox.webhook-secret:}") String secret) {
        this.inbox = inbox;
        this.mailClient = mailClient;
        this.json = json;
        this.clock = clock;
        this.secret = secret == null ? "" : secret.trim();
    }

    public boolean enabled() {
        return !secret.isEmpty();
    }

    /**
     * Traite un appel du webhook. Une erreur de lecture du corps chez Resend remonte en exception :
     * le contrôleur répond alors 500 et Resend réessaie plus tard.
     */
    public Outcome handle(String rawBody, String id, String timestamp, String signature) {
        if (!enabled()) return Outcome.DISABLED;
        if (!verify(secret, id, timestamp, signature, rawBody, clock.instant())) {
            log.warn("Webhook de réception refusé : signature absente, invalide ou trop ancienne.");
            return Outcome.REJECTED;
        }
        JsonNode event;
        try {
            event = json.readTree(rawBody);
        } catch (Exception ex) {
            log.warn("Webhook de réception illisible : {}", ex.getMessage());
            return Outcome.IGNORED;
        }
        if (!"email.received".equals(event.path("type").asText())) return Outcome.IGNORED;
        JsonNode data = event.path("data");
        String emailId = data.path("email_id").asText(null);
        if (!StringUtils.hasText(emailId)) return Outcome.IGNORED;

        Map<String, Object> full = mailClient.fetchReceived(emailId);
        AdminInboxService.Inbound in = new AdminInboxService.Inbound(
                emailId,
                str(full, "from", data.path("from").asText(null)),
                list(full.get("to"), data.path("to")),
                str(full, "subject", data.path("subject").asText(null)),
                str(full, "text", null),
                str(full, "html", null),
                str(full, "message_id", data.path("message_id").asText(null)),
                attachmentNames(full.get("attachments")));
        return inbox.receive(in).isPresent() ? Outcome.ACCEPTED : Outcome.DUPLICATE;
    }

    /** Vérifie une signature Svix : {@code v1,<base64(HMAC-SHA256(id.timestamp.corps))>}. */
    static boolean verify(String secret, String id, String timestamp, String signatureHeader, String body, Instant now) {
        if (!StringUtils.hasText(id) || !StringUtils.hasText(timestamp) || !StringUtils.hasText(signatureHeader) || body == null) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp.trim());
        } catch (NumberFormatException ex) {
            return false;
        }
        if (Math.abs(now.getEpochSecond() - ts) > TOLERANCE_SECONDS) return false;
        try {
            String raw = secret.startsWith("whsec_") ? secret.substring(6) : secret;
            byte[] key = Base64.getDecoder().decode(raw);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] expected = mac.doFinal((id + "." + ts + "." + body).getBytes(StandardCharsets.UTF_8));
            for (String part : signatureHeader.trim().split("\\s+")) {
                int comma = part.indexOf(',');
                if (comma < 0 || !"v1".equals(part.substring(0, comma))) continue;
                byte[] given;
                try {
                    given = Base64.getDecoder().decode(part.substring(comma + 1));
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                if (MessageDigest.isEqual(expected, given)) return true;
            }
            return false;
        } catch (Exception ex) {
            log.warn("Secret du webhook de réception inutilisable : {}", ex.getMessage());
            return false;
        }
    }

    private static String str(Map<String, Object> map, String key, String fallback) {
        Object v = map == null ? null : map.get(key);
        return v == null ? fallback : v.toString();
    }

    private static List<String> list(Object value, JsonNode fallback) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> l) {
            l.forEach(v -> out.add(String.valueOf(v)));
        } else if (value != null) {
            out.add(value.toString());
        } else if (fallback != null && fallback.isArray()) {
            fallback.forEach(n -> out.add(n.asText()));
        }
        return out;
    }

    private static List<String> attachmentNames(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> l) {
            for (Object a : l) {
                if (a instanceof Map<?, ?> m && m.get("filename") != null) out.add(m.get("filename").toString());
            }
        }
        return out;
    }
}
