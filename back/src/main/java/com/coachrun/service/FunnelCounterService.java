package com.coachrun.service;

import com.coachrun.entity.FunnelCounter;
import com.coachrun.repository.FunnelCounterRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;

/**
 * Compteurs anonymes par jour (essais ouverts…). Ce qu'on compte disparaît (un essai est supprimé
 * au bout de 24 heures) : seul ce nombre permet ensuite de mesurer combien d'essais deviennent
 * des inscriptions.
 *
 * <p>Écrit dans sa propre transaction, et un échec est oublié : un compteur ne doit jamais faire
 * échouer l'action qu'il compte.</p>
 */
@Slf4j
@Service
public class FunnelCounterService {

    public static final String TRIAL_STARTED = "TRIAL_STARTED";

    @PersistenceContext
    private EntityManager em;

    private final FunnelCounterRepository counters;
    private final ClockService clock;
    private final TransactionTemplate tx;

    public FunnelCounterService(FunnelCounterRepository counters, ClockService clock,
                                PlatformTransactionManager txManager) {
        this.counters = counters;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void increment(String kind) {
        LocalDate day = clock.today();
        try {
            if (bump(day, kind) == 0) {
                try {
                    tx.executeWithoutResult(s -> {
                        FunnelCounter c = new FunnelCounter();
                        c.setDay(day);
                        c.setKind(kind);
                        c.setValue(1);
                        counters.saveAndFlush(c);
                    });
                } catch (RuntimeException race) {
                    // Une autre instance a créé la ligne du jour entre-temps : on l'incrémente.
                    bump(day, kind);
                }
            }
        } catch (RuntimeException ex) {
            log.debug("Compteur {} non incrémenté : {}", kind, ex.getMessage());
        }
    }

    private int bump(LocalDate day, String kind) {
        Integer n = tx.execute(s -> em.createQuery(
                        "update FunnelCounter c set c.value = c.value + 1 where c.day = :day and c.kind = :kind")
                .setParameter("day", day).setParameter("kind", kind).executeUpdate());
        return n == null ? 0 : n;
    }

    public long sumSince(String kind, LocalDate from) {
        return counters.sumSince(kind, from);
    }
}
