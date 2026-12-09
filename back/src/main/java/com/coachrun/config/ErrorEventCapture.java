package com.coachrun.config;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import com.coachrun.entity.enums.ErrorEventSource;
import com.coachrun.service.ErrorEventService;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Capte toute ligne de journal de niveau ERROR et l'inscrit au journal d'erreurs du back-office.
 *
 * <p><b>Pourquoi le journal, et pas le seul gestionnaire d'exceptions.</b> Le gestionnaire ne voit
 * que les requêtes. Or une bonne part des pannes réelles arrive hors requête : synchro Strava ou
 * COROS planifiée, envoi d'e-mail, notification push. Elles se journalisent en ERROR et ne passent
 * par aucun {@code @ExceptionHandler}.</p>
 *
 * <p><b>Ne jamais ralentir ni casser l'application.</b> {@code append()} ne fait qu'empiler dans
 * une file bornée (une file pleine perd des occurrences, jamais une requête) ; l'écriture en base
 * se fait toutes les dix secondes, sur le thread des tâches planifiées, regroupée par empreinte.
 * Une écriture qui échoue est abandonnée sans rien journaliser en ERROR : sinon une base en panne
 * alimenterait la file qu'elle ne peut pas vider. Le drapeau {@link #WRITING} empêche de capter
 * ce que l'écriture elle-même journaliserait.</p>
 */
@Slf4j
@Component
public class ErrorEventCapture {

    private static final ThreadLocal<Boolean> WRITING = ThreadLocal.withInitial(() -> false);
    private static final int QUEUE_SIZE = 500;

    private final ErrorEventService service;
    private final TransactionTemplate transactions;
    private final BlockingQueue<ErrorEventService.Occurrence> queue = new ArrayBlockingQueue<>(QUEUE_SIZE);
    private final boolean enabled;
    private Appender appender;

    public ErrorEventCapture(ErrorEventService service,
                             PlatformTransactionManager transactionManager,
                             @Value("${app.errors.capture-enabled:true}") boolean enabled) {
        this.service = service;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.enabled = enabled;
    }

    /** Branché une fois le contexte prêt : Spring Boot a fini de (re)configurer Logback. */
    @EventListener(ApplicationReadyEvent.class)
    public void attach() {
        if (!enabled || !(LoggerFactory.getILoggerFactory() instanceof LoggerContext context)) {
            return;
        }
        appender = new Appender(this);
        appender.setContext(context);
        appender.setName("ERROR_EVENTS");
        appender.start();
        context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
    }

    @PreDestroy
    public void detach() {
        if (appender != null && LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            context.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(appender);
            appender.stop();
        }
    }

    /** Vide la file : une écriture par empreinte, avec le nombre d'occurrences cumulé. */
    @Scheduled(fixedDelayString = "${app.errors.flush-ms:10000}")
    public void flush() {
        if (queue.isEmpty()) {
            return;
        }
        List<ErrorEventService.Occurrence> batch = new ArrayList<>();
        queue.drainTo(batch);
        Map<String, ErrorEventService.Occurrence> last = new LinkedHashMap<>();
        Map<String, Long> counts = new LinkedHashMap<>();
        for (ErrorEventService.Occurrence o : batch) {
            last.put(o.groupingKey(), o);
            counts.merge(o.groupingKey(), 1L, Long::sum);
        }
        WRITING.set(true);
        try {
            last.forEach((key, o) -> {
                try {
                    transactions.executeWithoutResult(s -> service.record(o, counts.get(key)));
                } catch (RuntimeException ex) {
                    log.warn("Erreur non inscrite au journal du back-office : {}", ex.toString());
                }
            });
        } finally {
            WRITING.set(false);
        }
    }

    void offer(ILoggingEvent event) {
        if (WRITING.get()) {
            return;
        }
        try {
            queue.offer(toOccurrence(event));
        } catch (RuntimeException ignored) {
            // Une mesure ne doit jamais faire échouer la ligne de journal qu'elle observe.
        }
    }

    static ErrorEventService.Occurrence toOccurrence(ILoggingEvent event) {
        Map<String, String> mdc = event.getMDCPropertyMap();
        IThrowableProxy t = event.getThrowableProxy();
        String exceptionClass = t != null ? t.getClassName() : null;
        String firstFrame = t != null ? firstAppFrame(t) : "";
        String pattern = event.getMessage() == null ? "" : event.getMessage();
        String title = pattern.isBlank() || "{}".equals(pattern.trim())
                ? (exceptionClass != null ? exceptionClass : event.getLoggerName())
                : pattern;
        String message = event.getFormattedMessage();
        if (t != null && t.getMessage() != null) {
            message = message + " — " + t.getClassName() + ": " + t.getMessage();
        }
        String userId = mdc.get(LogContextFilter.USER_ID);
        UUID user = null;
        try {
            user = userId != null && !userId.isBlank() ? UUID.fromString(userId) : null;
        } catch (IllegalArgumentException ignored) {
            // Pas un identifiant de compte : on n'en garde rien.
        }
        String key = event.getLoggerName() + "|" + pattern + "|" + (exceptionClass == null ? "" : exceptionClass)
                + "|" + firstFrame;
        return new ErrorEventService.Occurrence(
                ErrorEventSource.SERVER,
                title,
                event.getLoggerName(),
                exceptionClass,
                message,
                t != null ? ThrowableProxyUtil.asString(t) : null,
                key,
                mdc.get("path"),
                mdc.get("method"),
                mdc.get(LogContextFilter.CORRELATION_ID),
                null,
                null,
                user,
                Instant.ofEpochMilli(event.getTimeStamp()));
    }

    /** Première ligne de notre propre code dans la pile : c'est elle qui distingue deux défauts. */
    private static String firstAppFrame(IThrowableProxy t) {
        IThrowableProxy current = t;
        while (current != null) {
            StackTraceElementProxy[] frames = current.getStackTraceElementProxyArray();
            if (frames != null) {
                for (StackTraceElementProxy f : frames) {
                    StackTraceElement el = f.getStackTraceElement();
                    if (el.getClassName().startsWith("com.coachrun.")) {
                        return el.getClassName() + "." + el.getMethodName();
                    }
                }
            }
            current = current.getCause();
        }
        return "";
    }

    /** L'appender lui-même : filtre ERROR et délègue. */
    static final class Appender extends UnsynchronizedAppenderBase<ILoggingEvent> {
        private final ErrorEventCapture capture;

        Appender(ErrorEventCapture capture) {
            this.capture = capture;
        }

        @Override
        protected void append(ILoggingEvent event) {
            if (!event.getLevel().isGreaterOrEqual(Level.ERROR)) {
                return;
            }
            String name = event.getLoggerName();
            if (name != null && (name.startsWith("com.logtail") || name.equals(ErrorEventCapture.class.getName()))) {
                return;
            }
            capture.offer(event);
        }
    }
}
