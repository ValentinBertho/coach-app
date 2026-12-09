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

import java.util.UUID;

/** Étiquette posée par un administrateur sur un compte ou un club (« pilote », « à relancer »). */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_tags")
public class AdminTag extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 16)
    private CrmTargetType targetType;

    @Column(name = "target_id", nullable = false)
    private UUID targetId;

    /** En minuscules, sans espace superflu : « Pilote » et « pilote » sont la même étiquette. */
    @Column(name = "tag", nullable = false, length = 40)
    private String tag;

    @Column(name = "created_by")
    private UUID createdBy;
}
