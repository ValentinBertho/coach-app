package com.coachrun.service;

import com.coachrun.entity.ApiTimingDaily;
import com.coachrun.repository.ApiTimingDailyRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cumule en mémoire les temps de réponse de l'API, puis les verse en base toutes les cinq minutes
 * (une ligne par jour, version, méthode et route).
 *
 * <p>Écrire à chaque requête coûterait une écriture par appel ; ici, quelques dizaines toutes les
 * cinq minutes. Un redémarrage perd au plus cinq minutes de mesures, jamais une requête.</p>
 */
@Slf4j
@Component
public class ApiTimingRecorder {

    /** Une route de plus et on cesse d'en ouvrir : un robot qui explore ne doit pas tout remplir. */
    private static final int MAX_KEYS = 2_000;

    private record Key(LocalDate day, String method, String route) {
    }

    /** calls, totalMs, maxMs, errors, <100, <300, <1000, <3000, >=3000 */
    private final Map<Key, AtomicLong[]> pending = new ConcurrentHashMap<>();
    private final ApiTimingDailyRepository repository;
    private final ClockService clock;
    private final TransactionTemplate transactions;
    private final String version;

    public ApiTimingRecorder(ApiTimingDailyRepository repository, ClockService clock,
                             PlatformTransactionManager transactionManager,
                             @Value("${app.version:dev}") String version) {
        this.repository = repository;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.version = version.length() > 32 ? version.substring(0, 32) : version;
    }

    public void record(String method, String route, long ms, boolean serverError) {
        if (pending.size() > MAX_KEYS) {
            return;
        }
        String r = route.length() > 200 ? route.substring(0, 200) : route;
        AtomicLong[] acc = pending.computeIfAbsent(new Key(clock.today(), method, r), k -> {
            AtomicLong[] a = new AtomicLong[9];
            for (int i = 0; i < a.length; i++) a[i] = new AtomicLong();
            return a;
        });
        acc[0].incrementAndGet();
        acc[1].addAndGet(ms);
        acc[2].accumulateAndGet(ms, Math::max);
        if (serverError) acc[3].incrementAndGet();
        acc[bucket(ms)].incrementAndGet();
    }

    static int bucket(long ms) {
        if (ms < 100) return 4;
        if (ms < 300) return 5;
        if (ms < 1000) return 6;
        if (ms < 3000) return 7;
        return 8;
    }

    @Scheduled(fixedDelayString = "${app.timing.flush-ms:300000}")
    public void flush() {
        if (pending.isEmpty()) {
            return;
        }
        for (Key key : pending.keySet()) {
            AtomicLong[] acc = pending.remove(key);
            if (acc == null) {
                continue;
            }
            long[] v = new long[acc.length];
            for (int i = 0; i < acc.length; i++) v[i] = acc[i].get();
            try {
                transactions.executeWithoutResult(s -> {
                    ApiTimingDaily row = repository
                            .findByTimingDayAndAppVersionAndMethodAndRoute(key.day(), version, key.method(), key.route())
                            .orElseGet(() -> {
                                ApiTimingDaily created = new ApiTimingDaily();
                                created.setTimingDay(key.day());
                                created.setAppVersion(version);
                                created.setMethod(key.method());
                                created.setRoute(key.route());
                                return created;
                            });
                    row.setCalls(row.getCalls() + v[0]);
                    row.setTotalMs(row.getTotalMs() + v[1]);
                    row.setMaxMs(Math.max(row.getMaxMs(), v[2]));
                    row.setServerErrors(row.getServerErrors() + v[3]);
                    row.setUnder100(row.getUnder100() + v[4]);
                    row.setUnder300(row.getUnder300() + v[5]);
                    row.setUnder1000(row.getUnder1000() + v[6]);
                    row.setUnder3000(row.getUnder3000() + v[7]);
                    row.setOver3000(row.getOver3000() + v[8]);
                    repository.save(row);
                });
            } catch (RuntimeException ex) {
                log.debug("Temps de réponse non enregistrés pour {} : {}", key, ex.getMessage());
            }
        }
    }

    @PreDestroy
    public void flushOnShutdown() {
        try {
            flush();
        } catch (RuntimeException ignored) {
            // Arrêt : on n'insiste pas.
        }
    }
}
