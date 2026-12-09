package com.coachrun.dto.response;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Temps passé par écran sur une période : de quoi repérer les écrans utiles, ceux qu'on n'ouvre
 * jamais, et les habitudes de chaque compte.
 *
 * <p>Le temps est du temps <b>actif</b> (onglet visible et interaction dans les deux dernières
 * minutes) : un onglet oublié ouvert toute la nuit ne compte pas.</p>
 *
 * @param totalSeconds temps actif cumulé, tous comptes et écrans
 * @param activeUsers  comptes mesurés au moins une fois sur la période
 */
public record AdminPageUsageResponse(
        int days,
        LocalDate since,
        long totalSeconds,
        long activeUsers,
        List<DayPoint> daily,
        List<RouteRow> routes,
        List<UserRow> users) {

    public record DayPoint(LocalDate day, long seconds, long users) {
    }

    /**
     * Un écran. {@code users} compte les comptes distincts, tous rôles confondus ; la ventilation
     * coach / athlète dit à qui l'écran sert vraiment.
     */
    public record RouteRow(
            String route,
            long seconds,
            long views,
            long users,
            long coachSeconds,
            long athleteSeconds) {
    }

    /** Un compte : son temps, ses écrans, celui où il passe le plus de temps. */
    public record UserRow(
            UUID userId,
            String fullName,
            String email,
            String role,
            long seconds,
            long views,
            int pages,
            String topRoute,
            long topRouteSeconds,
            LocalDate lastDay) {
    }

    /** Un écran d'un compte, pour sa fiche. */
    public record UserPageRow(String route, long seconds, long views, LocalDate lastDay) {
    }
}
