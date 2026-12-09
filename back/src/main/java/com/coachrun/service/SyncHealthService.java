package com.coachrun.service;

import com.coachrun.entity.enums.DeviceProvider;
import com.coachrun.repository.DeviceConnectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Note l'issue des synchros planifiées sur la connexion elle-même, pour le tableau de santé
 * technique du back-office.
 *
 * <p>Avant, un échec ne laissait qu'une ligne WARN dans les journaux : une montre déconnectée
 * côté fournisseur pouvait rester des semaines sans rien importer, et on l'apprenait de l'athlète.
 * Transaction à part : la synchro qui a échoué a pu annuler la sienne, la trace doit rester.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SyncHealthService {

    private final DeviceConnectionRepository connections;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(UUID athleteId, DeviceProvider provider, String message) {
        try {
            connections.findByAthleteIdAndProvider(athleteId, provider).ifPresent(c -> {
                c.setLastSyncErrorAt(Instant.now());
                String m = message == null ? "Erreur inconnue" : message;
                c.setLastSyncError(m.length() > 500 ? m.substring(0, 500) : m);
                connections.save(c);
            });
        } catch (RuntimeException ex) {
            log.debug("Échec de synchro non noté : {}", ex.getMessage());
        }
    }

    /** Synchro réussie sans que le service n'ait posé lui-même {@code lastSyncAt} (COROS). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(UUID athleteId, DeviceProvider provider) {
        try {
            connections.findByAthleteIdAndProvider(athleteId, provider).ifPresent(c -> {
                c.setLastSyncAt(Instant.now());
                connections.save(c);
            });
        } catch (RuntimeException ex) {
            log.debug("Synchro réussie non notée : {}", ex.getMessage());
        }
    }
}
