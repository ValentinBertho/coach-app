package com.coachrun.entity.enums;

/** État d'un fil de la messagerie d'administration. */
public enum ConversationStatus {
    /** Dans la boîte : en cours, ou en attente d'une réponse. */
    OPEN,
    /** Rangé. Une nouvelle réponse du contact le rouvre. */
    ARCHIVED
}
