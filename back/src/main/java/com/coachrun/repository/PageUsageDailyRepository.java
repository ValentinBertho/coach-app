package com.coachrun.repository;

import com.coachrun.entity.PageUsageDaily;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PageUsageDailyRepository extends JpaRepository<PageUsageDaily, UUID> {

    Optional<PageUsageDaily> findByDayAndUserIdAndRoute(LocalDate day, UUID userId, String route);

    /** Une ligne par (écran, rôle) sur la période : temps, arrivées, comptes distincts. */
    @Query("""
            select p.route as route, p.role as role, sum(p.seconds) as seconds,
                   sum(p.views) as views, count(distinct p.userId) as users
            from PageUsageDaily p
            where p.day >= :since
            group by p.route, p.role
            """)
    List<RouteTotals> totalsByRoute(@Param("since") LocalDate since);

    /** Une ligne par (compte, écran) sur la période, pour le classement par utilisateur. */
    @Query("""
            select p.userId as userId, p.route as route, sum(p.seconds) as seconds,
                   sum(p.views) as views, max(p.day) as lastDay
            from PageUsageDaily p
            where p.day >= :since
            group by p.userId, p.route
            """)
    List<UserRouteTotals> totalsByUserAndRoute(@Param("since") LocalDate since);

    /** Les écrans d'un compte sur la période. */
    @Query("""
            select p.userId as userId, p.route as route, sum(p.seconds) as seconds,
                   sum(p.views) as views, max(p.day) as lastDay
            from PageUsageDaily p
            where p.day >= :since and p.userId = :userId
            group by p.userId, p.route
            """)
    List<UserRouteTotals> totalsForUser(@Param("userId") UUID userId, @Param("since") LocalDate since);

    /** Temps actif quotidien, tous comptes confondus : la courbe de la page. */
    @Query("""
            select p.day as day, sum(p.seconds) as seconds, count(distinct p.userId) as users
            from PageUsageDaily p
            where p.day >= :since
            group by p.day
            order by p.day
            """)
    List<DayTotals> totalsByDay(@Param("since") LocalDate since);

    @Modifying
    @Query("delete from PageUsageDaily p where p.day < :before")
    int deleteByDayBefore(@Param("before") LocalDate before);

    interface RouteTotals {
        String getRoute();
        String getRole();
        Long getSeconds();
        Long getViews();
        Long getUsers();
    }

    interface UserRouteTotals {
        UUID getUserId();
        String getRoute();
        Long getSeconds();
        Long getViews();
        LocalDate getLastDay();
    }

    interface DayTotals {
        LocalDate getDay();
        Long getSeconds();
        Long getUsers();
    }
}
