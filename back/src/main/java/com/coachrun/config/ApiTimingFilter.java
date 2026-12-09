package com.coachrun.config;

import com.coachrun.service.ApiTimingRecorder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;

/**
 * Mesure le temps de réponse de chaque appel d'API, rangé sous le <b>modèle</b> de route Spring
 * ({@code /clubs/{clubId}/athletes/{athleteId}}) : jamais l'URL réelle, donc aucun identifiant.
 *
 * <p>Ne fait qu'additionner en mémoire ({@link ApiTimingRecorder}) ; l'écriture en base est
 * groupée toutes les cinq minutes. Les flux longs (SSE) sont écartés : leur durée est celle de la
 * connexion, pas un temps de réponse. Les 404 sans route connue aussi.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@RequiredArgsConstructor
public class ApiTimingFilter extends OncePerRequestFilter {

    private final ApiTimingRecorder recorder;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            if (!request.isAsyncStarted()) {
                Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                if (pattern instanceof String route && !route.isBlank()) {
                    long ms = (System.nanoTime() - start) / 1_000_000;
                    recorder.record(request.getMethod(), route, ms, response.getStatus() >= 500);
                }
            }
        }
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }
}
