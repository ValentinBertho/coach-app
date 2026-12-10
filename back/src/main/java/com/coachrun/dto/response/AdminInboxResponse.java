package com.coachrun.dto.response;

import com.coachrun.entity.enums.ConversationStatus;
import com.coachrun.entity.enums.MessageDirection;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Réponses de la messagerie d'administration. */
public final class AdminInboxResponse {

    private AdminInboxResponse() {
    }

    /**
     * Configuration visible en tête d'écran.
     *
     * @param sendEnabled     l'envoi d'e-mails est activé
     * @param from            l'expéditeur des messages (vide : celui des e-mails transactionnels)
     * @param inboundEnabled  les réponses reviennent dans l'admin
     * @param replyAddress    forme de l'adresse de réponse d'un fil, quand la réception est en place
     * @param fallbackReplyTo adresse de réponse générale, utilisée sans réception
     */
    public record Status(boolean sendEnabled, String from, boolean inboundEnabled, String replyAddress,
                         String fallbackReplyTo) {
    }

    /**
     * Le contact d'un fil.
     *
     * @param kind {@code COACH}, {@code ATHLETE}, {@code ADMIN}, {@code REQUEST} (auteur d'une
     *             demande de club) ou {@code CONTACT} (adresse libre)
     */
    public record Contact(String kind, String name, String email, String label, UUID userId, UUID clubRequestId) {
    }

    public record Summary(UUID id, Contact contact, String subject, String preview, MessageDirection lastDirection,
                          Instant lastMessageAt, int unread, ConversationStatus status) {
    }

    public record Message(UUID id, MessageDirection direction, Instant at, String subject, String body,
                          String quoted, String otherSender, List<String> attachments, String authorName,
                          String deliveryError) {
    }

    public record Detail(UUID id, Contact contact, String subject, ConversationStatus status, int unread,
                         List<Message> messages) {
    }

    /** Destinataire proposé pour une nouvelle conversation. {@code kind} : {@code USER} ou {@code REQUEST}. */
    public record ContactOption(String kind, UUID id, String name, String email, String label) {
    }

    public record Unread(long count) {
    }
}
