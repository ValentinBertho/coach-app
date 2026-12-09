package com.coachrun.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Un réglage du back-office, modifiable sans redéploiement (relances automatiques…). */
@Getter
@Setter
@Entity
@NoArgsConstructor
@Table(name = "admin_settings")
public class AdminSetting extends BaseEntity {

    @Column(name = "setting_key", nullable = false, length = 60, unique = true)
    private String key;

    @Column(name = "setting_value", length = 400)
    private String value;

    @Column(name = "updated_by")
    private UUID updatedBy;
}
