package com.coachrun.entity;

import com.coachrun.entity.enums.AdminNoteKind;
import com.coachrun.entity.enums.CrmTargetType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Mémoire de la relation avec un compte ou un club : ce qui s'est dit au téléphone, ce qui a été
 * promis, et chaque e-mail envoyé depuis le back-office. Visible des seuls administrateurs.
 */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_notes")
public class AdminNote extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 16)
    private CrmTargetType targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 16)
    private AdminNoteKind kind = AdminNoteKind.NOTE;

    /** Sujet, pour un e-mail. */
    @Column(name = "subject", length = 200)
    private String subject;

    @Column(name = "body", nullable = false, length = 8000)
    private String body;

    @Column(name = "author_id")
    private UUID authorId;

    /** Nom recopié : la note reste signée si le compte de l'auteur disparaît. */
    @Column(name = "author_name", length = 160)
    private String authorName;
}
