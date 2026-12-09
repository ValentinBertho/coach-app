package com.coachrun.entity;

import com.coachrun.entity.enums.CrmTargetType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** « Rappeler Claire le 15 » : un rappel daté sur un compte ou un club, coché une fois fait. */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_reminders")
public class AdminReminder extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 16)
    private CrmTargetType targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;

    @Column(name = "body", nullable = false, length = 500)
    private String body;

    @Column(name = "done_at")
    private Instant doneAt;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_by_name", length = 160)
    private String createdByName;
}
