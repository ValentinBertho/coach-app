package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Une relance automatique déjà envoyée : un coach ne reçoit chaque motif qu'une fois. */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "auto_nudges")
public class AutoNudge extends BaseEntity {

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** {@code NO_ATHLETE} ou {@code NO_WORKOUT}. */
    @Column(name = "kind", nullable = false, length = 32)
    private String kind;
}
