package com.coachrun.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Santé technique : synchros des montres et temps de réponse de l'API. */
public final class AdminTechResponse {

    private AdminTechResponse() {
    }

    // --- 7. Synchros par fournisseur -------------------------------------------------------

    /**
     * @param syncedLast24h connexions synchronisées avec succès dans les 24 h (Strava, COROS ;
     *                      Garmin pousse les sorties, il n'y a pas de synchro à mesurer)
     * @param inError       dernier essai en échec
     * @param stale         aucune synchro réussie depuis plus de 24 h (Strava, COROS)
     * @param lastActivityAt dernière sortie importée depuis ce fournisseur, tous athlètes confondus
     */
    public record ProviderHealth(String provider, boolean configured, long connections, long syncedLast24h,
                                 long inError, long stale, Instant lastActivityAt) {
    }

    /** Une connexion à regarder : en erreur, ou sans synchro depuis trop longtemps. */
    public record ConnectionIssue(UUID athleteId, String athleteName, String clubName, String provider,
                                  Instant connectedAt, Instant lastSyncAt, Instant lastErrorAt, String lastError,
                                  String kind) {
    }

    public record SyncHealth(List<ProviderHealth> providers, List<ConnectionIssue> issues) {
    }

    // --- 8. Temps de réponse ---------------------------------------------------------------

    /**
     * @param p95Under  borne haute de la tranche qui contient le 95e centile (100, 300, 1000,
     *                  3000 ms) ; {@code null} au-delà de 3 s
     * @param previousAvgMs moyenne sur la version précédente, pour voir une régression
     */
    public record RouteTiming(String method, String route, long calls, long avgMs, long maxMs,
                              Integer p95Under, double slowShare, long serverErrors, Long previousAvgMs) {
    }

    public record Timings(int days, String currentVersion, String previousVersion, long calls,
                          List<RouteTiming> routes) {
    }

    /** Une version du front et le nombre de comptes qui la font tourner. */
    public record VersionCount(String version, long users, boolean current) {
    }

    /** @param label « iOS · installée », « Windows · navigateur »… */
    public record PlatformCount(String os, String mode, String label, long users) {
    }

    /**
     * Un compte resté sur une version antérieure.
     *
     * @param stuck vu après la mise en ligne de la version actuelle, et pourtant toujours sur
     *              l'ancienne : une PWA qui ne se met pas à jour, pas seulement une visite d'avant
     */
    public record OutdatedUser(UUID id, String name, String email, String role, String version, String os,
                               String mode, Instant lastSeenAt, boolean stuck) {
    }

    /** @param deployedAt démarrage du serveur sur la version actuelle */
    public record Versions(int days, String currentVersion, Instant deployedAt, long users, long upToDate,
                           List<VersionCount> versions, List<PlatformCount> platforms,
                           List<OutdatedUser> outdated) {
    }
}
