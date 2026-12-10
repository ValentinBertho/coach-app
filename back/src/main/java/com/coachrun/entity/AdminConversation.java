package com.coachrun.entity;

import com.coachrun.entity.enums.ConversationStatus;
import com.coachrun.entity.enums.MessageDirection;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Un fil d'échange de l'équipe avec un contact, écrit depuis l'adresse Darilab et non depuis une
 * boîte personnelle. Le contact est un compte, l'auteur d'une demande de club, ou une simple
 * adresse (un prospect qui a écrit).
 *
 * <p>Le {@code replyToken} est la clé de routage des réponses : chaque fil a sa propre adresse de
 * réponse ({@code r-<jeton>@domaine-de-réception}), si bien qu'une réponse retrouve son fil même
 * quand le contact répond depuis une autre adresse ou change le sujet.</p>
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_conversations")
public class AdminConversation extends BaseEntity {

    @Column(name = "email", nullable = false, length = 255)
    private String email;

    @Column(name = "contact_name", length = 160)
    private String contactName;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "club_request_id")
    private UUID clubRequestId;

    @Column(name = "subject", length = 200)
    private String subject;

    @Column(name = "reply_token", nullable = false, length = 40, unique = true)
    private String replyToken;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ConversationStatus status = ConversationStatus.OPEN;

    @Column(name = "unread_count", nullable = false)
    private int unreadCount;

    @Column(name = "last_message_at", nullable = false)
    private Instant lastMessageAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_direction", length = 8)
    private MessageDirection lastDirection;

    @Column(name = "last_preview", length = 200)
    private String lastPreview;
}
