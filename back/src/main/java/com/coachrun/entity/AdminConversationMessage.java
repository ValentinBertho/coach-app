package com.coachrun.entity;

import com.coachrun.entity.enums.MessageDirection;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Un message d'un fil de la messagerie d'administration. Texte seul : aucun HTML reçu n'est rendu. */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_conversation_messages")
public class AdminConversationMessage extends BaseEntity {

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 8)
    private MessageDirection direction;

    /** Expéditeur réel d'un message reçu (peut différer de l'adresse du fil). */
    @Column(name = "from_email", length = 255)
    private String fromEmail;

    @Column(name = "subject", length = 200)
    private String subject;

    /** Le message, sans la citation des échanges précédents. */
    @Column(name = "body", nullable = false, length = 20000)
    private String body;

    /** La citation retirée du corps (« Le … a écrit : »), affichable à la demande. */
    @Column(name = "quoted", length = 20000)
    private String quoted;

    /** Noms des pièces jointes reçues, séparés par des retours à la ligne. Les fichiers ne sont pas conservés. */
    @Column(name = "attachments", length = 1000)
    private String attachments;

    @Column(name = "author_id")
    private UUID authorId;

    @Column(name = "author_name", length = 160)
    private String authorName;

    /** Identifiant chez le fournisseur : dédoublonne un webhook rejoué. */
    @Column(name = "provider_id", length = 100, unique = true)
    private String providerId;

    /** En-tête Message-ID d'un message reçu, repris en In-Reply-To pour que la réponse s'enfile. */
    @Column(name = "message_id", length = 500)
    private String messageId;

    /** Motif d'échec d'un envoi ; vide quand le message est parti. */
    @Column(name = "delivery_error", length = 500)
    private String deliveryError;
}
