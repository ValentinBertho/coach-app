package com.coachrun.controller;

import com.coachrun.service.InboundMailService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Webhook {@code email.received} de Resend : les réponses à la messagerie d'administration.
 * Route {@code /public/**} (Resend appelle sans jeton) ; l'authenticité tient à la signature.
 * Adresse à déclarer dans Resend : {@code https://www.darilab.app/api/public/mail/inbound}.
 *
 * <p>Réponses : 200 pour tout ce qui est traité ou volontairement ignoré (Resend ne réessaie
 * pas), 401 pour une signature fausse, 404 tant que la réception n'est pas configurée, 500 si le
 * corps n'a pas pu être lu chez Resend (Resend réessaie).</p>
 */
@Slf4j
@Tag(name = "Messagerie — réception (webhook)")
@RestController
@RequestMapping("/public/mail/inbound")
@RequiredArgsConstructor
public class InboundMailWebhookController {

    private final InboundMailService inbound;

    @PostMapping
    public ResponseEntity<Void> receive(@RequestBody(required = false) String body,
                                        @RequestHeader(name = "svix-id", required = false) String id,
                                        @RequestHeader(name = "svix-timestamp", required = false) String timestamp,
                                        @RequestHeader(name = "svix-signature", required = false) String signature) {
        try {
            return switch (inbound.handle(body, id, timestamp, signature)) {
                case DISABLED -> ResponseEntity.notFound().build();
                case REJECTED -> ResponseEntity.status(401).build();
                default -> ResponseEntity.ok().build();
            };
        } catch (RuntimeException ex) {
            log.warn("Réception d'un e-mail impossible pour l'instant : {}", ex.getMessage());
            return ResponseEntity.internalServerError().build();
        }
    }
}
