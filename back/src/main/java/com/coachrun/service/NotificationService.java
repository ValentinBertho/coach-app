package com.coachrun.service;

import com.coachrun.dto.response.CoachAlertResponse;
import com.coachrun.entity.Athlete;
import com.coachrun.entity.CoachAthleteRelation;
import com.coachrun.entity.Message;
import com.coachrun.entity.Notification;
import com.coachrun.entity.User;
import com.coachrun.entity.Workout;
import com.coachrun.entity.enums.MailKind;
import com.coachrun.entity.enums.NotificationCategory;
import com.coachrun.entity.enums.UserRole;
import com.coachrun.entity.enums.WorkoutStatus;
import com.coachrun.integration.MailTemplate;
import com.coachrun.integration.MailTemplate.Audience;
import com.coachrun.integration.ResendMailClient;
import com.coachrun.repository.AlertDigestLogRepository;
import com.coachrun.repository.CoachAthleteRelationRepository;
import com.coachrun.repository.NotificationRepository;
import com.coachrun.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Déclencheur centralisé de notifications (cf. Techno.md §3). Les échecs d'envoi n'interrompent
 * jamais le métier, et aucune donnée de santé ne sort par e-mail.
 *
 * <h2>Répartition des canaux</h2>
 * Trois canaux, et un seul critère pour choisir : <strong>l'e-mail est réservé à ce qui ne peut
 * pas passer ailleurs</strong> — parce que le destinataire n'est pas encore connecté, ou parce
 * que le message porte un lien à usage unique.
 *
 * <table>
 *   <tr><th>Nature</th><th>Canal</th><th>Exemples</th></tr>
 *   <tr><td><b>Transactionnel</b> (le compte n'existe pas encore, ou le lien est la seule voie)</td>
 *       <td>e-mail</td>
 *       <td>vérification d'adresse, réinitialisation de mot de passe, invitation athlète,
 *           invitation coach</td></tr>
 *   <tr><td><b>Routine</b> (l'utilisateur a déjà un compte et l'app installée)</td>
 *       <td>in-app + push</td>
 *       <td>séance planifiée, commentaire du coach, retour d'un athlète, rappel de séance</td></tr>
 *   <tr><td><b>Récapitulatif</b> (une fois par jour, jamais par événement)</td>
 *       <td>push + e-mail</td>
 *       <td>digest d'alertes du coach (7 h), indisponibilité déclarée</td></tr>
 * </table>
 *
 * <p><strong>Pourquoi.</strong> Chaque séance planifiée, chaque rappel J-1 et chaque retour
 * d'athlète partaient auparavant en e-mail, un par événement. Pour 30 coachs et 240 athlètes,
 * cela représente de l'ordre de 11 000 e-mails par mois, contre 3 000/mois et 100/jour sur le
 * plan Resend utilisé : le plafond journalier tombe dès le premier jour — et il emporte avec lui
 * les réinitialisations de mot de passe et les invitations, c'est-à-dire précisément les envois
 * qu'on ne peut pas perdre. Basculer la routine en push ramène le volume à quelques centaines
 * par mois, et gagne en réactivité au passage.</p>
 *
 * <p><strong>Repli.</strong> Tout le monde n'accepte pas les notifications système — et sur
 * iPhone, le push n'existe même pas hors de l'application installée. Les flux dont l'absence se
 * remarque vraiment retombent donc sur l'e-mail quand aucun appareil ne peut être joint
 * ({@link PushNotificationService#canReach}) : le <b>rappel de séance</b> et tout ce qui porte un
 * <b>mot adressé à quelqu'un</b> — message du fil, <b>commentaire de séance</b>, réponse sur une
 * séance. Le commentaire de séance en était exclu, et c'est ce que la bêta a remonté en toutes
 * lettres : « je viens de voir ton message, je n'avais pas reçu d'alerte mail ». La question du
 * coach n'annonçait rien du tout à qui n'a pas d'appareil abonné, et elle a attendu trois jours.
 * Le repli ne s'applique jamais à qui a coupé la famille dans ses préférences — c'est un choix
 * explicite, pas une panne de canal. Les autres notifications de routine restent consultables
 * dans le centre de notifications, qui est toujours actif.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final ResendMailClient mailClient;
    private final MailTemplate mailTemplate;
    private final UserRepository userRepository;
    private final PushNotificationService pushService;
    private final CoachAthleteRelationRepository relationRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationStreamService streamService;
    private final AlertDigestLogRepository digestLogRepository;
    private final ClockService clock;
    private final MailLogService mailLog;
    /**
     * Composition des fils de discussion. La messagerie décidait ici de qui prévenir en devinant
     * d'après le rôle de l'expéditeur ; c'est au fil de le dire.
     */
    private final ConversationService conversations;

    @Value("${app.mail.enabled:false}")
    private boolean enabled;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    /** Calendrier de l'athlète : destination commune des notifications qui portent sur son programme. */
    private static final String ATHLETE_CALENDAR = "/athlete/calendar";

    /** Dates affichées aux utilisateurs : « samedi 12 juillet », pas « 2026-07-12 ». */
    private static final DateTimeFormatter DAY_FR =
            DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH);

    /**
     * Anti-rafale d'un fil de messagerie. Un échange vif — cinq messages en trois minutes — est
     * une conversation, pas cinq événements : le premier message fait sonner le téléphone, les
     * suivants se lisent dans le fil qu'il vient d'ouvrir.
     */
    private static final Duration MESSAGE_BURST_WINDOW = Duration.ofMinutes(10);

    /**
     * Anti-rafale des changements de programme. Un coach qui remanie une semaine déplace trois
     * séances et en supprime une en quelques minutes : l'athlète a besoin de savoir que son
     * programme a bougé, pas de recevoir quatre notifications pour un seul remaniement.
     */
    private static final Duration WORKOUT_CHANGE_BURST_WINDOW = Duration.ofMinutes(30);

    // ------------------------------------------------------------------------------------------
    // Point d'entrée unique des notifications de routine
    // ------------------------------------------------------------------------------------------

    /**
     * Dépose une notification de routine : trace au centre de notifications (<b>toujours</b>),
     * puis push si l'utilisateur l'accepte.
     *
     * <p>Ce couple {@code record(...)} + {@code if (isNotifyPushEnabled()) sendToUser(...)} était
     * recopié à l'identique dans chacun des déclencheurs. Toute règle transversale à venir —
     * heures de silence, préférence par catégorie, métrique de remise — aurait dû y être ajoutée
     * autant de fois, et oubliée à la suivante. Elle n'a désormais qu'un seul endroit où vivre.</p>
     */
    private void notifyUser(User target, String type, String title, String body, String link) {
        notifyUser(target, type, title, body, body, link, true);
    }

    /**
     * Variante à corps distincts. Le centre de notifications se lit posément et peut porter le
     * nom complet et la période ; la notification système est lue d'un coup d'œil sur un écran
     * verrouillé, et se contente de l'essentiel.
     */
    private void notifyUser(User target, String type, String title, String body, String pushBody,
                            String link) {
        notifyUser(target, type, title, body, pushBody, link, true);
    }

    /**
     * Forme complète. {@code push} à {@code false} dépose la trace sans interrompre : c'est le
     * réglage des notifications dont l'intérêt est réel mais l'urgence nulle — elles se découvrent
     * à la pastille de la cloche, quand l'utilisateur revient de lui-même.
     */
    private void notifyUser(User target, String type, String title, String body, String pushBody,
                            String link, boolean push) {
        notifyUser(target, type, title, body, pushBody, link, push, List.of());
    }

    /**
     * Forme complète avec <b>actions rapides</b> — les boutons que le système affiche sous la
     * notification.
     *
     * <p>Le dispositif existait, mais ne servait que l'athlète (le RPE du rappel de débriefing).
     * Côté coach, chaque notification ouvrait un écran de bureau pour un geste qui tient en un
     * tap : marquer un retour traité, répondre à un message. Les actions ne portent jamais de
     * donnée de santé — seulement une destination.</p>
     *
     * <p>Deux boutons au maximum en pratique ({@code Notification.maxActions}) : au-delà, le
     * système les tronque en silence, ce qui est pire qu'un seul bien choisi.</p>
     */
    private void notifyUser(User target, String type, String title, String body, String pushBody,
                            String link, boolean push,
                            List<PushNotificationService.QuickAction> actions) {
        if (target == null) {
            return;
        }
        record(target.getId(), type, title, body, link);
        if (!push) {
            return;
        }
        // Sans action, on emprunte la forme simple : une notification sans bouton ne doit pas
        // porter de tableau `actions` vide dans sa charge utile.
        if (actions.isEmpty()) {
            pushOnly(target, type, title, pushBody, link);
        } else {
            pushOnly(target, type, title, pushBody, link, actions);
        }
    }

    /**
     * Bouton d'action d'une notification. L'URL est <b>absolue</b> : le service worker navigue
     * dessus tel quel, là où le lien du corps, lui, est préfixé par {@code pushOnly}.
     */
    private PushNotificationService.QuickAction action(String id, String title, String path) {
        return new PushNotificationService.QuickAction(id, title, frontendUrl + path);
    }

    /**
     * Les deux gestes d'un retour d'athlète : le classer sans l'ouvrir, ou aller le lire.
     *
     * <p>« Traité » vise la file avec le retour désigné en clair
     * ({@code ?review=COURSE:<athlète>:<séance>}) : l'écran d'arrivée exécute l'accusé de lecture
     * et propose de l'annuler. L'identifiant de l'athlète voyage avec celui de la séance parce
     * que la route d'écriture est scopée par athlète — sans lui, il faudrait une recherche
     * inverse pour un geste qui doit être immédiat.</p>
     *
     * <p>Aucune donnée de santé dans ces URL : deux identifiants et un type de séance.</p>
     */
    private List<PushNotificationService.QuickAction> reviewActions(String kind, UUID athleteId,
                                                                   UUID sessionId, String openPath) {
        return List.of(
                action("traite", "Traité",
                        "/app/feedback?review=" + kind + ":" + athleteId + ":" + sessionId),
                action("ouvrir", "Ouvrir", openPath));
    }

    /**
     * Trace au centre de notifications, sans jamais faire sonner. Pour ce dont l'intérêt est réel
     * mais l'urgence nulle : l'utilisateur le découvre à la pastille de la cloche, quand il
     * revient de lui-même.
     */
    private void notifyInAppOnly(User target, String type, String title, String body, String link) {
        notifyUser(target, type, title, body, body, link, false);
    }

    /**
     * Push seul, sans trace in-app. Réservé à ce qui est périmé le lendemain : une ligne « Ta
     * séance est finie ? » relue trois jours plus tard n'a plus aucun sens.
     */
    private void pushOnly(User target, String type, String title, String body, String link) {
        if (!pushAllowed(target, type)) {
            return;
        }
        pushService.sendToUser(target.getId(), title, body, frontendUrl + link);
    }

    /**
     * Remise système, sous les trois conditions que l'utilisateur maîtrise : le push activé, la
     * catégorie non coupée, et l'heure hors de sa plage de silence.
     *
     * <p>Les deux derniers filtres ne touchent que ce canal. La trace in-app est déposée avant
     * l'appel et reste intacte : couper une famille ou dormir ne doit jamais faire perdre une
     * information, seulement l'interruption qui l'accompagnait.</p>
     */
    private void pushOnly(User target, String type, String title, String body, String link,
                          List<PushNotificationService.QuickAction> actions) {
        if (!pushAllowed(target, type)) {
            return;
        }
        pushService.sendToUser(target.getId(), title, body, frontendUrl + link, actions);
    }

    /** Variante regroupée par sujet ({@code tag}) : voir {@link PushNotificationService}. */
    private void pushOnly(User target, String type, String title, String body, String link,
                          List<PushNotificationService.QuickAction> actions, String tag) {
        if (!pushAllowed(target, type)) {
            return;
        }
        pushService.sendToUser(target.getId(), title, body, frontendUrl + link, actions, tag);
    }

    /** Préférences de l'utilisateur réunies : canal, catégorie, heure. */
    private boolean pushAllowed(User target, String type) {
        if (target == null || !target.isNotifyPushEnabled()) {
            return false;
        }
        if (target.mutedCategories().contains(NotificationCategory.of(type))) {
            return false;
        }
        // Heure locale du destinataire, pas celle du serveur : une plage de silence calculée à
        // Paris réveille la nuit un athlète installé ailleurs — exactement ce qu'elle évite ici.
        return !inQuietHours(target, java.time.LocalTime.now(clock.clockIn(target)));
    }

    /**
     * L'heure tombe-t-elle dans la plage de silence ? La plage traverse minuit dans le cas
     * courant (22 h → 7 h), d'où la comparaison en deux morceaux ; deux bornes identiques valent
     * « pas de silence », et non « silence permanent ».
     *
     * <p>Prédicat pur, exposé pour être éprouvé directement : le passage de minuit est le genre de
     * détail qu'on croit évident et qu'on écrit à l'envers une fois sur deux.</p>
     */
    public static boolean inQuietHours(User target, LocalTime now) {
        LocalTime start = target.getNotifyQuietStart();
        LocalTime end = target.getNotifyQuietEnd();
        if (start == null || end == null || start.equals(end)) {
            return false;
        }
        return start.isBefore(end)
                ? !now.isBefore(start) && now.isBefore(end)
                : !now.isBefore(start) || now.isBefore(end);
    }

    /**
     * Ce compte accepte-t-il ce push <em>maintenant</em>, et un appareil peut-il le recevoir ?
     * Condition du repli e-mail du rappel de séance : un rappel tombant en heures de silence doit
     * partir par e-mail plutôt que de disparaître.
     */
    private boolean pushReaches(User target, String type) {
        return pushAllowed(target, type) && pushService.canReach(target.getId());
    }

    /** Compte utilisateur d'un athlète, ou {@code null} s'il n'a pas encore activé son espace. */
    private User athleteUser(Athlete athlete) {
        return athlete == null ? null
                : userRepository.findByAthleteId(athlete.getId()).orElse(null);
    }

    /**
     * Une notification de même nature et de même destination a-t-elle déjà été déposée dans la
     * fenêtre ? Le couple (type, lien) identifie le sujet : le lien porte le fil de messagerie ou
     * le calendrier de l'athlète, donc deux sujets distincts ne se masquent jamais l'un l'autre.
     *
     * <p>En cas d'indisponibilité du dépôt, on notifie : rater une notification est pire que
     * d'en envoyer une de trop.</p>
     */
    private boolean recentlyNotified(UUID userId, String type, String link, Duration window) {
        try {
            return notificationRepository.existsByUserIdAndTypeAndLinkAndCreatedAtAfter(
                    userId, type, link, Instant.now().minus(window));
        } catch (RuntimeException ex) {
            log.warn("Anti-rafale indisponible ({}) : {}", type, ex.getMessage());
            return false;
        }
    }

    /** Date en toutes lettres, pour un corps de notification lu par un humain. */
    private static String fr(LocalDate date) {
        return date == null ? "" : DAY_FR.format(date);
    }

    private static String fullName(Athlete athlete) {
        return (athlete.getFirstName() + " " + athlete.getLastName()).trim();
    }

    // ------------------------------------------------------------------------------------------
    // Déclencheurs
    // ------------------------------------------------------------------------------------------

    /**
     * Séance planifiée → notifie l'athlète, <strong>in-app + push, sans e-mail</strong>.
     *
     * <p>C'est le geste quotidien du coach : déposer cinq séances depuis la bibliothèque
     * envoyait cinq e-mails à l'athlète dans la minute. La séance apparaît de toute façon dans
     * son agenda et dans « Aujourd'hui » ; l'e-mail n'apportait qu'un doublon, au prix du plus
     * gros poste de consommation du quota d'envoi.</p>
     *
     * <p>Ce déclencheur vaut pour une séance <b>posée à l'unité</b>. La génération en lot
     * (attribution d'un plan) le court-circuite et passe par {@link #notifyPlanAssigned} : voir
     * la javadoc de cette méthode.</p>
     */
    public void notifyWorkoutPlanned(Workout workout) {
        notifyUser(athleteUser(workout.getAthlete()), "WORKOUT_PLANNED", "Nouvelle séance",
                workout.getTitle() + " — " + fr(workout.getScheduledDate()), "/athlete/today");
    }

    /**
     * Attribution d'un plan → <strong>une seule</strong> notification pour tout le programme.
     *
     * <p>L'attribution génère une séance par item : douze semaines à quatre séances en produisent
     * une cinquantaine, chacune notifiée, en une salve. Pour un seul geste du coach, l'athlète
     * recevait cinquante notifications système — le moyen le plus sûr de lui faire couper le
     * canal qu'on cherche précisément à garder ouvert. Et comme l'attribution est
     * idempotente-régénérante, chaque réattribution rejouait la salve entière.</p>
     *
     * <p>Ce qui compte pour l'athlète n'est de toute façon pas la cinquantième séance prise
     * isolément, mais le fait qu'un programme l'attende.</p>
     */
    public void notifyPlanAssigned(Athlete athlete, String planName, int sessions, LocalDate lastDate) {
        if (sessions <= 0) {
            return;
        }
        String body = "« " + planName + " » — " + sessions + (sessions > 1 ? " séances" : " séance")
                + (lastDate == null ? "" : " jusqu'au " + fr(lastDate));
        notifyUser(athleteUser(athlete), "PLAN_ASSIGNED", "Nouveau plan d'entraînement",
                body, ATHLETE_CALENDAR);
    }

    /**
     * Séance modifiée ou déplacée par le coach → notifie l'athlète.
     *
     * <p>Le trou le plus visible du dispositif : un coach qui déplaçait la sortie longue du
     * dimanche au samedi ne prévenait personne. L'athlète découvrait le changement en ouvrant
     * l'application — ou ne le découvrait pas, et manquait sa séance.</p>
     *
     * <p>Dédoublonné par athlète sur {@link #WORKOUT_CHANGE_BURST_WINDOW} : remanier une semaine
     * est un seul geste, et le lien mène au calendrier, où tout le remaniement se lit d'un coup.
     * C'est aussi pourquoi modification, déplacement et annulation partagent un même type — seul
     * le libellé du premier événement de la salve est retenu.</p>
     */
    public void notifyWorkoutChanged(Workout workout, boolean moved) {
        notifyWorkoutChange(workout, moved ? "Séance déplacée" : "Séance modifiée");
    }

    /** Séance supprimée par le coach → notifie l'athlète (même anti-rafale que la modification). */
    public void notifyWorkoutCancelled(Workout workout) {
        notifyWorkoutChange(workout, "Séance annulée");
    }

    /**
     * Séance de renforcement déplacée ou déprogrammée par le coach → notifie l'athlète.
     *
     * <p>La même asymétrie que pour la planification, un cran plus loin : poser une séance de
     * force prévenait déjà, la déplacer ou la retirer ne prévenait personne. L'athlète se
     * présentait en salle pour une séance qui n'existait plus.</p>
     *
     * <p>Même type que la course, donc même anti-rafale : remanier une semaine — footing déplacé,
     * renfo décalé dans la foulée — reste un seul geste, et le lien mène au calendrier où tout se
     * lit d'un coup.</p>
     */
    public void notifyStrengthChanged(Athlete athlete, String sessionTitle, LocalDate date, boolean cancelled) {
        notifyCalendarChange(athleteUser(athlete),
                cancelled ? "Séance de renforcement annulée" : "Séance de renforcement déplacée",
                sessionTitle + " — " + fr(date));
    }

    /**
     * Le <b>contenu</b> d'une séance de renforcement a changé — pas son jour.
     *
     * <p>Sans ce libellé, réécrire une séance annonçait « Séance de renforcement déplacée » à un
     * athlète dont la séance n'avait pas bougé d'un jour : il ouvrait son calendrier pour y
     * chercher un déplacement qui n'existait pas, et n'avait aucune raison de relire la séance,
     * qui, elle, avait changé.</p>
     */
    public void notifyStrengthUpdated(Athlete athlete, String sessionTitle, LocalDate date) {
        notifyCalendarChange(athleteUser(athlete), "Séance de renforcement modifiée",
                sessionTitle + " — " + fr(date));
    }

    private void notifyWorkoutChange(Workout workout, String title) {
        notifyCalendarChange(athleteUser(workout.getAthlete()), title,
                workout.getTitle() + " — " + fr(workout.getScheduledDate()));
    }

    /** Remaniement du calendrier par le coach : un seul type, une seule salve, un seul lien. */
    private void notifyCalendarChange(User target, String title, String body) {
        if (target == null
                || recentlyNotified(target.getId(), "WORKOUT_UPDATED", ATHLETE_CALENDAR,
                        WORKOUT_CHANGE_BURST_WINDOW)) {
            return;
        }
        notifyUser(target, "WORKOUT_UPDATED", title, body, ATHLETE_CALENDAR);
    }

    /**
     * Nouveau message dans le fil coach ↔ athlète → notifie l'autre partie.
     *
     * <p>C'était le manque le plus criant du produit : la messagerie n'appelait jamais ce
     * service. Elle diffuse bien le message en temps réel, mais uniquement aux clients qui ont
     * déjà l'écran ouvert — c'est-à-dire exactement le cas où la notification est inutile. Un
     * athlète qui posait une question le soir n'avait aucun moyen de savoir que son coach avait
     * répondu.</p>
     *
     * <p><b>Le corps ne reprend jamais le texte du message</b>, seulement le nom de l'expéditeur.
     * Une conversation coach ↔ athlète parle de blessures et de fatigue : la faire apparaître sur
     * un écran verrouillé, ou la figer au centre de notifications, contreviendrait à l'invariant
     * que respectent déjà tous les autres déclencheurs.</p>
     */
    public void notifyNewMessage(Message message) {
        com.coachrun.entity.Conversation conversation = message.getConversation();
        if (conversation == null) {
            return;
        }
        // Le destinataire n'est plus déduit du rôle de l'expéditeur — ce qui, à plusieurs coachs,
        // faisait aboutir chaque question au seul référent — mais de la composition du fil.
        for (User target : conversations.participantsToNotify(conversation, message.getSenderUserId())) {
            // Un message qui parle d'une séance ne s'annonce pas comme un message de plus : il
            // mène à la séance, pas à la messagerie. Voir notifyWorkoutMessage.
            if (message.getWorkoutId() != null && message.getAthlete() != null) {
                notifyWorkoutMessage(target, message);
                continue;
            }
            String link = linkToConversation(target, conversation);
            // L'anti-rafale ne regroupe plus que la TRACE (cloche, e-mail de repli) : trois
            // messages en deux minutes font une ligne d'historique, pas trois.
            if (!recentlyNotified(target.getId(), "NEW_MESSAGE", link, MESSAGE_BURST_WINDOW)) {
                record(target.getId(), "NEW_MESSAGE", titleFor(conversation), message.getSenderName(), link);
                mailFallbackForMessage(target, message.getSenderName(), link,
                        target.getRole() != UserRole.ATHLETE);
            }
            // Le push, lui, part à CHAQUE message, comme une messagerie. Il était avalé par
            // l'anti-rafale : seul le premier message d'un échange sonnait, et la réponse arrivée
            // cinq minutes plus tard passait inaperçue jusqu'au lendemain. Le tag du fil fait
            // remplacer la notification précédente au lieu d'en empiler une par message.
            // « Répondre » ouvre le fil avec le champ de saisie déjà actif.
            boolean preview = target.isNotifyMessagePreview();
            pushOnly(target, "NEW_MESSAGE",
                    preview ? previewTitle(conversation, message) : titleFor(conversation),
                    preview ? previewOf(message) : message.getSenderName(),
                    link, List.of(action("repondre", "Répondre", link + "&reply=1")),
                    "fil-" + conversation.getId());
        }
    }

    /**
     * Message rattaché à une séance → la notification mène <b>à la séance</b>.
     *
     * <p><b>Ce qui n'allait pas.</b> Un coach commente la séance du mardi pour demander un
     * ressenti ; l'athlète répond depuis sa fiche de séance. Sa réponse partait dans le fil
     * général avec le titre « Nouveau message » et un lien vers la messagerie : le coach devait
     * ouvrir la boîte, retrouver la conversation, puis deviner de quelle séance on parlait. Pire,
     * l'anti-rafale de la messagerie (dix minutes, une seule destination pour tout un fil) faisait
     * disparaître la réponse derrière n'importe quel autre message du même échange. Un coach bêta
     * a attendu trois jours une réponse arrivée le soir même.</p>
     *
     * <p><b>Ce qui change.</b> Type propre, titre qui nomme la séance, et une destination par
     * séance. La trace de la cloche et le repli e-mail restent regroupés par séance ; le push part
     * à chaque message, avec l'aperçu du texte si le destinataire ne l'a pas coupé.</p>
     *
     * <p>La trace de la cloche et l'e-mail ne portent jamais le texte : l'historique se relit
     * longtemps après, et un e-mail transite chez un fournisseur tiers.</p>
     */
    private void notifyWorkoutMessage(User target, Message message) {
        boolean toAthlete = target.getRole() == UserRole.ATHLETE;
        String link = toAthlete
                ? "/athlete/workouts/" + message.getWorkoutId()
                : "/app/athletes/" + message.getAthlete().getId() + "/workouts/" + message.getWorkoutId();
        String title = toAthlete ? "Un mot de ton coach sur ta séance" : "Réponse sur une séance";
        if (!recentlyNotified(target.getId(), "WORKOUT_REPLY", link, MESSAGE_BURST_WINDOW)) {
            record(target.getId(), "WORKOUT_REPLY", title, message.getSenderName(), link);
            mailFallbackForMessage(target, message.getSenderName(), link, !toAthlete);
        }
        boolean preview = target.isNotifyMessagePreview();
        pushOnly(target, "WORKOUT_REPLY", title,
                preview ? senderOr(message) + " : " + previewOf(message) : message.getSenderName(),
                link, List.of(action("ouvrir", "Ouvrir la séance", link)),
                "seance-" + message.getWorkoutId());
    }

    /** Longueur de l'aperçu : deux lignes d'un écran verrouillé, à peu près. */
    private static final int PREVIEW_MAX = 140;

    /**
     * Titre d'une notification avec aperçu : <b>qui</b> écrit, comme une messagerie. Le texte
     * dit déjà qu'il s'agit d'un message ; c'est l'expéditeur qui manquait au premier coup d'œil.
     */
    private String previewTitle(com.coachrun.entity.Conversation conversation, Message message) {
        String who = senderOr(message);
        return switch (conversation.getKind()) {
            case GROUP -> (conversation.getGroup() == null ? "Groupe" : conversation.getGroup().getName())
                    + " · " + who;
            case CLUB -> "Annonce du club · " + who;
            default -> who;
        };
    }

    private static String senderOr(Message message) {
        String who = message.getSenderName();
        return who == null || who.isBlank() ? "Nouveau message" : who;
    }

    /**
     * Le texte du message, sur une ligne, coupé à {@link #PREVIEW_MAX}. Un message fait d'une
     * seule pièce jointe s'annonce comme tel : une photo de machine envoyée sans un mot ne doit
     * pas produire une notification vide.
     */
    public static String previewOf(Message message) {
        String text = message.getBody() == null ? "" : message.getBody().replaceAll("\\s+", " ").strip();
        if (text.isEmpty()) {
            String type = message.getAttachmentContentType();
            if (type != null && type.startsWith("image/")) {
                return "📷 Photo";
            }
            return message.getAttachmentFilename() != null
                    ? "📎 " + message.getAttachmentFilename() : "Nouveau message";
        }
        if (text.length() <= PREVIEW_MAX) {
            return text;
        }
        int cut = text.lastIndexOf(' ', PREVIEW_MAX - 1);
        return text.substring(0, cut > PREVIEW_MAX / 2 ? cut : PREVIEW_MAX - 1) + "…";
    }

    /**
     * Le lien mène au FIL, jamais à un écran générique : c'est le paramètre {@code c} qui
     * l'ouvre. Il dépend du rôle de la personne prévenue, pas de celui de l'expéditeur.
     */
    private String linkToConversation(User target, com.coachrun.entity.Conversation conversation) {
        String base = target.getRole() == UserRole.ATHLETE ? "/athlete/messages" : "/app/messages";
        return base + "?c=" + conversation.getId();
    }

    /** Un message de groupe se distingue d'un message privé dès le titre de la notification. */
    private String titleFor(com.coachrun.entity.Conversation conversation) {
        return switch (conversation.getKind()) {
            case GROUP -> conversation.getGroup() == null
                    ? "Message de groupe" : "Groupe " + conversation.getGroup().getName();
            case CLUB -> "Annonce du club";
            default -> "Nouveau message";
        };
    }

    /**
     * Repli e-mail d'un message, <b>quand aucun push ne peut arriver</b>.
     *
     * <p><b>Pourquoi il a fallu l'ajouter.</b> La messagerie ne partait qu'en push et au centre de
     * notifications. Pour qui n'a pas d'appareil abonné — un coach sur iPhone qui n'a pas installé
     * l'application, où le push système n'existe pas —, un message n'annonçait donc
     * <b>strictement rien</b> : il fallait ouvrir l'application pour découvrir qu'on avait reçu
     * quelque chose. Et le réglage « recevoir les e-mails », activé, ne changeait rien : aucun
     * flux de messagerie n'appelait l'envoi d'e-mail.</p>
     *
     * <p><b>Pourquoi seulement en repli.</b> C'est la règle du produit depuis l'audit des
     * notifications : l'e-mail est réservé à ce qui ne peut pas passer ailleurs. Quelqu'un dont le
     * téléphone sonne n'a pas besoin d'un second message dans sa boîte. S'y ajoute la contrainte
     * de volume : le plafond du plan d'envoi est ce qui protège les mots de passe oubliés et les
     * invitations, qu'on ne peut pas se permettre de perdre.</p>
     *
     * <p><b>Trois portes fermées, dans cet ordre.</b> Une famille coupée dans les préférences est
     * un choix explicite de ne pas être alerté : on n'y substitue pas un autre canal. Un appareil
     * joignable signifie que le push a fait son travail. Et l'e-mail refusé reste refusé.</p>
     *
     * <p>Le corps ne porte <b>jamais le contenu du message</b> : il peut parler de blessure, de
     * douleur ou de moral, et un e-mail se lit sur un écran verrouillé, chez un fournisseur tiers.
     * Un nom et un lien suffisent à faire revenir.</p>
     */
    private void mailFallbackForMessage(User target, String senderName, String link,
                                        boolean toCoach) {
        if (target == null) {
            return;
        }
        if (target.mutedCategories().contains(NotificationCategory.MESSAGES)) {
            return;
        }
        if (target.isNotifyPushEnabled() && pushService.canReach(target.getId())) {
            return;
        }
        if (target.getEmail() == null || !target.isNotifyEmailEnabled()) {
            return;
        }
        String who = senderName == null || senderName.isBlank() ? "Quelqu'un" : senderName;
        String html = "<p>Bonjour " + esc(target.getFullName()) + ",</p>"
                + "<p><strong>" + esc(who) + "</strong> vous a envoyé un message sur Darilab.</p>"
                + cta("Lire le message", frontendUrl + link);
        send(target.getEmail(), "Nouveau message de " + who,
                html, toCoach ? Audience.COACH : Audience.ATHLETE, MailKind.MESSAGE);
    }

    /**
     * Séance de renforcement planifiée → notifie l'athlète, comme une séance de course.
     *
     * <p>Le produit traitait ses deux disciplines différemment sans raison : poser un footing
     * prévenait l'athlète, poser une séance de force ne prévenait personne. L'asymétrie était
     * invisible côté coach — il fait le même geste — et déroutante côté athlète, qui découvrait
     * du renforcement dans son calendrier sans l'avoir vu arriver.</p>
     */
    public void notifyStrengthPlanned(Athlete athlete, String sessionTitle, LocalDate date) {
        notifyUser(athleteUser(athlete), "STRENGTH_PLANNED", "Nouvelle séance de renforcement",
                sessionTitle + " — " + fr(date), ATHLETE_CALENDAR);
    }

    /**
     * Retour sur une séance de renforcement → notifie le coach référent, mêmes règles que pour la
     * course : push seulement si le retour appelle une décision, sinon trace au centre.
     *
     * <p>Le pendant manquant de {@link #notifyAthleteFeedback} : le rappel de débriefing relançait
     * bien l'athlète sur ses séances de force, mais sa réponse n'arrivait nulle part.</p>
     */
    public void notifyStrengthFeedback(com.coachrun.entity.ScheduledStrengthSession session) {
        Athlete athlete = session.getAthlete();
        UUID clubId = session.getClub() != null ? session.getClub().getId() : null;
        // Le RPE de force est décimal (7,5 est une valeur courante), d'où la comparaison BigDecimal.
        boolean notable = (session.getSessionPain() != null && session.getSessionPain() >= PAIN_REPORTED)
                || (session.getSessionRpe() != null
                        && session.getSessionRpe().compareTo(java.math.BigDecimal.valueOf(RPE_MAXIMAL)) >= 0);
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> notifyUser(coach,
                "ATHLETE_FEEDBACK", "Renforcement mis à jour",
                fullName(athlete) + " — " + session.getTitle(),
                athlete.getFirstName() + " — renforcement",
                "/app/feedback", notable,
                reviewActions("STRENGTH", athlete.getId(), session.getId(),
                        "/app/athletes/" + athlete.getId() + "/programme")));
    }

    /**
     * Un athlète invité vient d'activer son espace → prévient le coach qui l'a invité.
     *
     * <p>Le coach envoyait l'invitation puis n'entendait plus rien : il devait rouvrir la fiche
     * de temps en temps pour voir si le statut avait changé. C'est pourtant le moment où il a
     * quelque chose à faire — poser les premières séances.</p>
     */
    public void notifyAthleteJoined(Athlete athlete) {
        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> {
            String name = fullName(athlete);
            notifyUser(coach, "ATHLETE_JOINED", "Nouvel athlète",
                    name + " a activé son espace.", name + " a rejoint ton groupe.",
                    "/app/athletes/" + athlete.getId());
        });
    }

    /**
     * Sortie remontée de la montre → notifie l'athlète, <strong>avec ses chiffres</strong>.
     *
     * <p>L'import tournait en silence : l'athlète ne savait pas si sa sortie était bien arrivée,
     * et l'apprenait quand son coach lui demandait pourquoi il n'avait rien couru.</p>
     *
     * <p>Le corps porte le nom, la durée et la distance. C'est ce qui distingue une confirmation
     * utile — « voilà ce que j'ai enregistré, ça correspond » — d'un simple accusé de réception :
     * l'athlète vérifie d'un coup d'œil que la bonne sortie est remontée, sans ouvrir l'app.</p>
     *
     * <p>Une seule notification par synchro. Quand plusieurs sorties arrivent ensemble — montre
     * restée sans réseau —, le détail laisse la place au décompte.</p>
     */
    public void notifyActivitiesImported(Athlete athlete,
                                         List<? extends ImportedActivitySummary> imported) {
        if (imported == null || imported.isEmpty()) {
            return;
        }
        String body = imported.size() == 1
                ? describe(imported.get(0))
                : imported.size() + " sorties récupérées depuis ta montre.";
        notifyUser(athleteUser(athlete), "ACTIVITY_IMPORTED", "Nouvelle sortie synchronisée",
                body, "/athlete/activities");
    }

    /**
     * Ce que sait dire une sortie importée. Interface plutôt que type concret : le service
     * d'import garde son propre résumé, sans que le service de notification ait à connaître
     * Strava — ni le prochain fournisseur de montre.
     */
    public interface ImportedActivitySummary {
        String title();

        Integer durationS();

        Integer distanceM();
    }

    /** « Afternoon Run · 1:12:31 · 14,4 km », en n'écrivant que ce qui est connu. */
    private String describe(ImportedActivitySummary a) {
        StringBuilder sb = new StringBuilder(a.title() == null ? "Sortie" : a.title());
        if (a.durationS() != null && a.durationS() > 0) {
            sb.append(" · ").append(duration(a.durationS()));
        }
        if (a.distanceM() != null && a.distanceM() > 0) {
            sb.append(" · ").append(String.format(Locale.FRENCH, "%.1f km", a.distanceM() / 1000.0));
        }
        return sb.toString();
    }

    /** « 1:12:31 », ou « 48:05 » sous l'heure. */
    private static String duration(int seconds) {
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        int s = seconds % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
    }

    /**
     * Record personnel battu → félicite l'athlète, informe son coach.
     *
     * <p>Le produit n'avait <b>aucun signal de réussite</b> : il savait dire une douleur, une
     * séance manquée, une charge inquiétante, un silence — jamais qu'un athlète venait de courir
     * plus vite qu'il ne l'avait jamais fait. C'est la seule notification du lot dont on peut
     * espérer qu'elle fasse plaisir à la recevoir.</p>
     *
     * <p>Côté coach, in-app sans push : ce n'est pas une décision à prendre dans l'heure, mais
     * c'est une information de suivi réelle — un nouveau record recalcule le VDOT, donc toutes les
     * allures prescrites.</p>
     */
    public void notifyPersonalRecord(Athlete athlete, String distanceLabel, String time) {
        String body = distanceLabel + " en " + time;
        notifyUser(athleteUser(athlete), "PERSONAL_RECORD", "Nouveau record personnel",
                body + " — bravo !", "/athlete/progress");

        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> notifyInAppOnly(coach,
                "PERSONAL_RECORD", "Record personnel",
                fullName(athlete) + " — " + body + " (VDOT et allures recalculés).",
                "/app/athletes/" + athlete.getId()));
    }

    /**
     * Course cible qui approche → prévient l'athlète.
     *
     * <p>Une date d'objectif dormait dans une fiche que personne n'ouvre la veille. J-7 est le
     * moment de l'affûtage, J-1 celui de la logistique : deux rappels, pas un de plus.</p>
     */
    public void notifyRaceApproaching(Athlete athlete, String raceName, int daysLeft) {
        String title = daysLeft <= 1 ? "Ta course, c'est demain" : "Ta course dans " + daysLeft + " jours";
        notifyUser(athleteUser(athlete), "RACE_REMINDER", title, raceName, "/athlete/races");
    }

    /**
     * Commentaire du coach sur une séance réalisée → notifie l'athlète,
     * <strong>in-app + push, sans e-mail</strong>.
     *
     * <p>Le corps ne reprend jamais le commentaire : il peut contenir des éléments de santé, et
     * ni le centre de notifications ni une notification système ne sont le bon canal pour ça —
     * on renvoie vers la séance.</p>
     */
    /**
     * Retour écrit du coach sur une séance → notifie l'athlète, in-app + push.
     *
     * <p><b>Le lien mène à la séance, pas à l'historique.</b> Il pointait sur
     * {@code /athlete/history} : la notification arrivait, l'athlète la touchait, et tombait sur
     * une liste où rien ne distinguait la séance commentée — il devait la retrouver de mémoire.
     * Une notification qui n'amène pas sur ce qu'elle annonce ne vaut guère mieux qu'aucune
     * notification, et c'est exactement ce qu'un coach pilote a signalé en bêta.</p>
     *
     * <p>Le corps porte le titre de la séance, jamais le commentaire lui-même : il peut évoquer
     * une douleur ou une contre-performance, et une notification s'affiche sur un écran
     * verrouillé, à la vue de qui passe.</p>
     */
    public void notifyCoachComment(Workout workout) {
        User athlete = athleteUser(workout.getAthlete());
        String link = "/athlete/workouts/" + workout.getId();
        notifyUser(athlete, "COACH_COMMENT", "Un mot de ton coach", workout.getTitle(), link);
        // Repli e-mail, exactement comme un message — parce que c'en est un.
        //
        // Il manquait, et c'est le défaut que la bêta a remonté en toutes lettres : « je viens de
        // voir ton message, je n'avais pas reçu d'alerte mail ». Le commentaire de séance ne
        // partait qu'en push, or sur un iPhone où l'application n'est pas installée le push
        // système n'existe pas : la question du coach n'annonçait alors strictement rien, et
        // attendait que l'athlète rouvre l'application de lui-même. Elle a attendu trois jours.
        //
        // Mêmes trois portes fermées que la messagerie (catégorie coupée, appareil joignable,
        // e-mail refusé) et même discrétion : ni le commentaire, ni le titre de la séance.
        mailFallbackForMessage(athlete, coachName(workout), link, false);
    }

    /** Nom du coach référent, pour un e-mail qui doit dire de qui vient le mot. Repli neutre. */
    private String coachName(Workout workout) {
        return coachToNotify(workout).map(User::getFullName).orElse("Ton coach");
    }

    /**
     * Le « vu 👏 » du coach sur une séance → notifie l'athlète, <b>in-app + push, sans e-mail</b>.
     *
     * <p>C'est le plus petit message du produit, et il comble le trou le plus visible de sa boucle
     * d'usage : l'athlète renseignait son ressenti, et n'entendait jamais rien en retour. Le
     * commentaire écrit existait, mais quinze retours demandent quinze phrases — donc personne ne
     * les écrit, et le silence devient la réponse par défaut.</p>
     *
     * <p>Pas d'e-mail : une reconnaissance qui arrive trois heures plus tard dans une boîte de
     * réception n'est plus une reconnaissance, et le plan d'envoi se garde pour ce qui n'a pas
     * d'autre canal.</p>
     *
     * @param sessionTitle intitulé de la séance — jamais le ressenti déclaré, qui peut porter une
     *                     douleur et n'a rien à faire dans le corps d'une notification système.
     */
    public void notifyCoachAcknowledgement(Athlete athlete, String sessionTitle, String link) {
        notifyUser(athleteUser(athlete), "COACH_ACK", "Ton coach a vu ta séance 👏",
                sessionTitle, link);
    }

    /**
     * Retour d'un athlète → notifie son coach <strong>référent</strong> (repli : head coach),
     * <strong>in-app + push, sans e-mail</strong>.
     *
     * <p>C'était le flux le plus volumineux côté coach : un e-mail par séance renseignée, soit
     * plusieurs dizaines par semaine pour un coach de club. Le besoin réel — « qu'est-ce qui
     * m'attend ce matin ? » — est déjà servi par la file « Retours à traiter », sa pastille de
     * navigation, et le digest quotidien de 7 h.</p>
     */
    public void notifyAthleteFeedback(Workout workout) {
        Athlete athlete = workout.getAthlete();
        String status = statusLabel(workout.getStatus());
        boolean notable = notable(workout);
        coachToNotify(workout).ifPresent(c -> notifyUser(c, "ATHLETE_FEEDBACK", "Séance mise à jour",
                fullName(athlete) + " — " + status,
                athlete.getFirstName() + " — " + status,
                "/app/feedback", notable,
                reviewActions("COURSE", athlete.getId(), workout.getId(),
                        "/app/athletes/" + athlete.getId() + "/workouts/" + workout.getId())));
    }

    /**
     * Ce retour mérite-t-il d'interrompre le coach, ou seulement d'attendre dans sa file ?
     *
     * <p>Un coach de vingt athlètes recevait une quinzaine de push par jour pour des séances
     * réalisées comme prévu — l'information la moins urgente du produit, et la première à faire
     * couper le canal. Elle est déjà servie par la file « Retours à traiter », sa pastille, et le
     * digest de 7 h.</p>
     *
     * <p>Reste ce qui appelle une décision le jour même : une douleur déclarée, une séance non
     * faite, un effort au bout du rouleau. Ces trois-là passent en push ; tout le reste se dépose
     * au centre de notifications, où le coach le trouvera quand il viendra.</p>
     */
    private boolean notable(Workout workout) {
        return (workout.getPain() != null && workout.getPain() >= PAIN_REPORTED)
                || workout.getStatus() == WorkoutStatus.MISSED
                || (workout.getRpe() != null && workout.getRpe() >= RPE_MAXIMAL);
    }

    /** Douleur à partir de laquelle un retour de séance mérite d'interrompre le coach. */
    private static final int PAIN_REPORTED = 3;

    /** Douleur à partir de laquelle le coach est prévenu <b>tout de suite</b>, hors digest. */
    private static final int PAIN_SEVERE = 5;

    /** RPE au-delà duquel l'effort mérite un regard le jour même. */
    private static final int RPE_MAXIMAL = 9;

    /** Une alerte de douleur n'est pas répétée à ce coach pour cet athlète avant ce délai. */
    private static final Duration PAIN_ALERT_WINDOW = Duration.ofDays(7);

    /**
     * Douleur élevée déclarée → prévient le coach référent <strong>immédiatement</strong>.
     *
     * <p>Une douleur 8/10 saisie au check-in de 8 h attendait le digest du lendemain matin :
     * vingt-trois heures pendant lesquelles l'athlète pouvait courir la séance qui aggrave la
     * blessure. C'est le seul signal du produit dont le délai coûte quelque chose de physique.</p>
     *
     * <p>Le corps ne porte <b>pas l'intensité</b>, seulement le nom et la catégorie — même
     * arbitrage que pour l'indisponibilité déclarée, dont le motif (« blessure ») est ce dont le
     * coach a besoin pour agir, là où « douleur 8/10 » est une mesure de santé qui n'a rien à
     * faire sur un écran verrouillé.</p>
     *
     * <p>L'envoi est inscrit dans la mémoire du digest : l'alerte n'est donc pas redite le
     * lendemain matin par un second canal, et elle revient d'elle-même après le délai de rappel
     * si la situation dure.</p>
     */
    /**
     * Un athlète demande quelque chose au sujet de sa séance du jour — un allègement, un report.
     *
     * <p>Une demande n'est pas une alerte : elle attend une réponse, et elle attend celle du jour
     * même. Elle porte donc jusqu'au coach référent sans passer par le digest du lendemain, et
     * elle mène droit à la file de propositions, où il tranche en un tap.</p>
     *
     * <p>Le corps ne dit ni la douleur ni la fatigue chiffrées : elles s'afficheraient sur un
     * écran verrouillé, et ce sont des données de l'article 9. Le motif complet attend le coach
     * dans l'application, où il est déjà autorisé à le lire.</p>
     */
    public void notifyAthleteProposalRequest(Athlete athlete, String title, String reason) {
        if (athlete == null) {
            return;
        }
        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> {
            String name = fullName(athlete);
            notifyUser(coach, "ATHLETE_REQUEST", "Demande d'adaptation",
                    name + " demande une adaptation de sa séance du jour.",
                    name + " — demande d'adaptation.",
                    "/app/journee");
        });
    }

    public void notifyPainAlert(Athlete athlete, Integer pain) {
        if (athlete == null || pain == null || pain < PAIN_SEVERE) {
            return;
        }
        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> {
            if (painAlreadySignalled(coach.getId(), athlete.getId())) {
                return;
            }
            String name = fullName(athlete);
            notifyUser(coach, "PAIN_ALERT", "Douleur signalée",
                    name + " — à regarder avant sa prochaine séance.",
                    name + " — à regarder.",
                    "/app/athletes/" + athlete.getId());
        });
    }

    /**
     * Blessure <b>nommée</b> au débrief → prévient le coach référent immédiatement.
     *
     * <p>Un curseur de douleur ne franchit pas toujours le seuil d'alerte : une entorse de
     * cheville déclarée avec une douleur à 4 passait donc inaperçue jusqu'au digest, alors que
     * l'athlète venait d'écrire noir sur blanc qu'il s'était blessé. Nommer la blessure est un
     * geste délibéré — il n'a pas de seuil à franchir.</p>
     *
     * <p>Comme pour la douleur, le corps ne porte <b>ni la nature ni la localisation</b> : elles
     * s'afficheraient sur un écran verrouillé. Le coach est invité à ouvrir la fiche, où la
     * déclaration est lisible en entier.</p>
     */
    public void notifyInjuryAlert(Athlete athlete, java.util.List<com.coachrun.dto.InjuryReport> injuries) {
        if (athlete == null || injuries == null || injuries.isEmpty()) {
            return;
        }
        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> {
            if (alreadySignalled(coach.getId(), athlete.getId(), "INJURY", PAIN_ALERT_WINDOW)) {
                return;
            }
            String name = fullName(athlete);
            // Une blessure déclarée appelle un mot, pas seulement une lecture : le bouton mène
            // droit au fil, champ de saisie ouvert.
            notifyUser(coach, "INJURY_ALERT", "Blessure déclarée",
                    name + " a déclaré une blessure sur sa séance — à regarder.",
                    name + " — blessure déclarée.",
                    "/app/athletes/" + athlete.getId(), true,
                    List.of(action("repondre", "Répondre",
                            "/app/athletes/" + athlete.getId() + "/messages?reply=1")));
        });
    }

    /**
     * Cette douleur a-t-elle déjà été signalée à ce coach ? Partage la mémoire du digest quotidien
     * ({@code alert_digest_log}, clé coach × athlète × type) : dire la même chose deux fois par
     * deux canaux est exactement le bruit que le digest avait été conçu pour supprimer.
     */
    private boolean painAlreadySignalled(UUID coachId, UUID athleteId) {
        return alreadySignalled(coachId, athleteId, "PAIN", PAIN_ALERT_WINDOW);
    }

    /**
     * Cette alerte a-t-elle déjà été envoyée à ce coach pour cet athlète dans la fenêtre donnée ?
     *
     * <p>Un type par nature d'alerte : une douleur signalée ne doit pas faire taire une blessure
     * déclarée le lendemain, ce sont deux informations différentes. La mémoire est celle du
     * digest quotidien, pour qu'aucune alerte immédiate ne soit redite le lendemain matin.</p>
     */
    private boolean alreadySignalled(UUID coachId, UUID athleteId, String alertType, Duration window) {
        try {
            Instant now = Instant.now();
            var previous = digestLogRepository.findByCoachId(coachId).stream()
                    .filter(row -> row.getAthleteId().equals(athleteId)
                            && alertType.equals(row.getAlertType()))
                    .findFirst();
            if (previous.isPresent()) {
                if (previous.get().getLastSentAt().isAfter(now.minus(window))) {
                    return true;
                }
                previous.get().setLastSentAt(now);
                return false;
            }
            var row = new com.coachrun.entity.AlertDigestLog();
            row.setCoachId(coachId);
            row.setAthleteId(athleteId);
            row.setAlertType(alertType);
            row.setLastSentAt(now);
            digestLogRepository.save(row);
            return false;
        } catch (RuntimeException ex) {
            log.warn("Mémoire des alertes indisponible : {}", ex.getMessage());
            return false;
        }
    }

    /**
     * Libellé français d'un état de séance.
     *
     * <p>Le code de l'énumération était concaténé tel quel : le coach lisait « Marie Durand —
     * COMPLETED », seul endroit du produit à parler en anglais et en majuscules.</p>
     */
    private String statusLabel(WorkoutStatus status) {
        if (status == null) {
            return "mise à jour";
        }
        return switch (status) {
            case PLANNED -> "à venir";
            case COMPLETED -> "réalisée";
            case PARTIAL -> "partiellement réalisée";
            case MISSED -> "non réalisée";
        };
    }

    /**
     * Le coach à prévenir au sujet d'une séance, s'il y en a un.
     *
     * <p>Tolère une séance incomplètement peuplée — sans athlète, ou sans club. Une notification
     * n'est jamais assez importante pour faire échouer l'action métier qui l'a déclenchée ; c'est
     * l'invariant de tout ce service, et cette méthode était le seul chemin qui pouvait le rompre
     * par un {@code NullPointerException}.</p>
     */
    private Optional<User> coachToNotify(Workout workout) {
        if (workout == null || workout.getAthlete() == null || workout.getClub() == null) {
            return Optional.empty();
        }
        return referentCoach(workout.getAthlete().getId(), workout.getClub().getId());
    }

    /**
     * Coach responsable d'un athlète : son coach <strong>référent</strong> (relation active),
     * sinon repli sur le head coach du club. Évite qu'en multi-coach une notif parte au mauvais coach.
     */
    /**
     * Persiste une notification in-app pour un utilisateur (centre de notifications). Best-effort :
     * un échec n'interrompt jamais l'action métier. {@code body} ne contient aucune donnée de santé.
     */
    public void record(UUID userId, String type, String title, String body, String link) {
        if (userId == null) {
            return;
        }
        try {
            User u = userRepository.findById(userId).orElse(null);
            if (u == null) {
                return;
            }
            Notification n = new Notification();
            n.setUser(u);
            n.setType(type);
            n.setTitle(title);
            n.setBody(body);
            n.setLink(link);
            notificationRepository.save(n);
            streamService.publishUnread(userId, notificationRepository.countByUserIdAndReadAtIsNull(userId));
        } catch (RuntimeException ex) {
            log.warn("Échec d'enregistrement d'une notification in-app ({}): {}", type, ex.getMessage());
        }
    }

    public Optional<User> referentCoach(UUID athleteId, UUID clubId) {
        Optional<User> referent = relationRepository
                .findByAthleteIdAndReferentTrueAndActiveTrue(athleteId)
                .map(CoachAthleteRelation::getCoach);
        if (referent.isPresent()) {
            return referent;
        }
        return clubId == null ? Optional.empty()
                : userRepository.findFirstByClubIdAndRole(clubId, UserRole.HEAD_COACH);
    }

    /**
     * Digest d'alertes pour un coach (push + email). Ne contient <strong>aucune donnée de santé</strong> :
     * uniquement le nom de l'athlète et une catégorie générique, avec un lien vers le tableau de bord.
     */
    public void notifyCoachAlertDigest(User coach, List<CoachAlertResponse> alerts) {
        if (coach == null || alerts == null || alerts.isEmpty()) {
            return;
        }
        // Une ligne par athlète (la plus grave d'abord, déjà triée).
        Map<UUID, CoachAlertResponse> perAthlete = new LinkedHashMap<>();
        for (CoachAlertResponse a : alerts) {
            perAthlete.putIfAbsent(a.athleteId(), a);
        }
        int count = perAthlete.size();

        // Destination : « Ma journée », pas le cockpit. Le digest part à 7 h — il est lu sur un
        // téléphone, et il annonce précisément ce que cet écran-là rassemble.
        notifyUser(coach, "COACH_ALERTS", "Alertes à traiter",
                count + (count > 1 ? " athlètes nécessitent votre attention" : " athlète nécessite votre attention"),
                count + (count > 1 ? " athlètes à surveiller" : " athlète à surveiller"),
                "/app/journee");

        if (coach.getEmail() == null || !coach.isNotifyEmailEnabled()) {
            return;
        }
        StringBuilder items = new StringBuilder();
        perAthlete.values().stream().limit(15).forEach(a -> items
                .append("<li>").append(esc(a.athleteName())).append(" — ")
                .append(esc(category(a.type()))).append("</li>"));
        String subject = count + (count > 1 ? " alertes à traiter" : " alerte à traiter") + " sur Darilab";
        String html = "<p>Bonjour " + esc(coach.getFullName()) + ",</p>"
                + "<p>" + count + (count > 1 ? " athlètes nécessitent" : " athlète nécessite")
                + " votre attention :</p><ul>" + items + "</ul>"
                + cta("Ouvrir ma journée", frontendUrl + "/app/journee");
        send(coach.getEmail(), subject, html, Audience.COACH, MailKind.ALERT_DIGEST);
    }

    /**
     * Les files d'arbitrage qui attendent l'équipe, une fois par jour.
     *
     * <h2>Le silence que cet envoi rompt</h2>
     *
     * <p>Les trois files du back-office étaient <b>passives</b> : rien ne disait qu'elles
     * contenaient du travail. L'unique e-mail parti sur une demande de club est un accusé de
     * réception <em>au demandeur</em>. Un coach inscrit vendredi soir attendait donc qu'on pense à
     * regarder — et, depuis le lot 7, une fiche accusée de porter un faux diplôme restait publiée
     * pendant ce temps.</p>
     *
     * <h2>Pourquoi un digest et non un envoi par événement</h2>
     *
     * <p>Le signalement est ouvert aux visiteurs sans compte : un e-mail par signalement se
     * déclencherait donc sur commande. Le plan d'envoi est à cent messages par jour et il porte
     * aussi les réinitialisations de mot de passe et les invitations — c'est-à-dire les envois
     * qu'on ne peut pas perdre. Un message quotidien est borné par construction.</p>
     *
     * <p>L'âge du plus ancien signalement est dit dans l'objet quand il dépasse deux jours. C'est
     * le seul chiffre qui distingue une file qui tourne d'une file qui dérape, et le mettre dans
     * l'objet le fait lire sans ouvrir.</p>
     */
    public void notifyModerationQueue(User admin, ModerationQueueService.ModerationSummary summary) {
        if (admin == null || summary == null || !summary.hasWork()) {
            return;
        }

        List<String> parts = new ArrayList<>();
        if (summary.pendingClubRequests() > 0) {
            parts.add(plural(summary.pendingClubRequests(), "demande de club", "demandes de club"));
        }
        if (summary.pendingCoachProfiles() > 0) {
            parts.add(plural(summary.pendingCoachProfiles(), "fiche coach", "fiches coachs"));
        }
        if (summary.openReports() > 0) {
            parts.add(plural(summary.openReports(), "signalement", "signalements"));
        }
        String what = String.join(", ", parts);

        notifyUser(admin, "MODERATION_QUEUE", "Files à traiter", what, what, "/admin/coach-profiles");

        if (admin.getEmail() == null || !admin.isNotifyEmailEnabled()) {
            return;
        }

        Long age = summary.oldestReportAgeDays();
        boolean stale = age != null && age >= 2;
        String subject = stale
                // L'urgence dans l'objet : un signalement qui dort est le seul de ces trois cas
                // qui laisse en ligne quelque chose que quelqu'un conteste.
                ? "Signalement en attente depuis " + plural(age, "jour", "jours") + " — Darilab"
                : what + " à traiter sur Darilab";

        StringBuilder items = new StringBuilder();
        if (summary.pendingClubRequests() > 0) {
            items.append(queueLine(summary.pendingClubRequests(), "demande de club",
                    "demandes de club", "/admin/club-requests"));
        }
        if (summary.pendingCoachProfiles() > 0) {
            items.append(queueLine(summary.pendingCoachProfiles(), "fiche coach à valider",
                    "fiches coachs à valider", "/admin/coach-profiles"));
        }
        if (summary.openReports() > 0) {
            items.append(queueLine(summary.openReports(), "signalement",
                    "signalements", "/admin/coach-reports"));
        }

        String html = "<p>Bonjour,</p><p>Ce qui attend un arbitrage ce matin :</p><ul>"
                + items + "</ul>"
                + (stale
                        ? "<p><strong>Le plus ancien signalement attend depuis "
                                + plural(age, "jour", "jours")
                                + ".</strong> Une fiche contestée reste publiée tant qu'elle n'a pas"
                                + " été regardée.</p>"
                        : "")
                + cta("Ouvrir le back-office", frontendUrl + "/admin/coach-profiles");
        send(admin.getEmail(), subject, html, Audience.ADMIN, MailKind.MODERATION_DIGEST);
    }

    /**
     * Résumé hebdomadaire du hub de pilotage. Chaque ligne renvoie vers l'écran qui détaille son
     * chiffre : l'e-mail dit où regarder, l'écran dit quoi faire.
     */
    public void notifyPilotageDigest(User admin, com.coachrun.service.AdminDigestService.Digest d) {
        if (admin == null || d == null || admin.getEmail() == null) {
            return;
        }
        String trend = d.activeUsersPrevious() == null ? ""
                : " (semaine d'avant : " + d.activeUsersPrevious() + ")";
        StringBuilder items = new StringBuilder();
        items.append(digestLine(plural(d.activeUsers(), "compte actif", "comptes actifs") + trend,
                "/admin/insights"));
        items.append(digestLine("Inscriptions : " + plural(d.newCoaches(), "coach", "coachs") + ", "
                + plural(d.newAthletes(), "athlète", "athlètes"), "/admin/insights"));
        if (d.coachesAtRisk() > 0) {
            items.append(digestLine(plural(d.coachesAtRisk(), "coach à relancer", "coachs à relancer"),
                    "/admin/insights"));
        }
        if (d.athletesWithoutPlan() > 0) {
            items.append(digestLine(plural(d.athletesWithoutPlan(), "athlète sans séance la semaine prochaine",
                    "athlètes sans séance la semaine prochaine"), "/admin/insights"));
        }
        if (d.feedbackRate() != null) {
            items.append(digestLine("Retours des athlètes : " + Math.round(d.feedbackRate() * 100)
                    + " % des " + plural(d.doneSessions(), "séance faite", "séances faites"), "/admin/insights"));
        }
        items.append(digestLine(plural(d.openErrors(), "erreur ouverte", "erreurs ouvertes")
                + (d.errorsThisWeek() > 0 ? ", dont " + d.errorsThisWeek() + " vue(s) cette semaine" : ""),
                "/admin/errors"));
        if (d.syncIssues() > 0) {
            items.append(digestLine(plural(d.syncIssues(), "montre à regarder", "montres à regarder"),
                    "/admin/tech"));
        }
        String subject = "Pilotage de la semaine : " + plural(d.activeUsers(), "compte actif", "comptes actifs")
                + (d.openErrors() > 0 ? ", " + plural(d.openErrors(), "erreur", "erreurs") : "");
        String html = "<p>Bonjour,</p><p>Les 7 derniers jours sur Darilab, jusqu'au "
                + d.to().format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.FRENCH))
                + " :</p><ul>"
                + items + "</ul>" + cta("Ouvrir le hub de pilotage", frontendUrl + "/admin/insights");
        send(admin.getEmail(), subject, html, Audience.ADMIN, MailKind.PILOTAGE_DIGEST);
    }

    /**
     * E-mail écrit par un administrateur depuis la fiche d'un compte. Le texte est saisi en clair :
     * chaque paragraphe devient un paragraphe HTML, tout est échappé.
     */
    public void sendAdminMessage(User to, String subject, String text) {
        if (to == null || to.getEmail() == null) {
            return;
        }
        send(to.getEmail(), subject, paragraphs(text), audienceOf(to), MailKind.ADMIN_MESSAGE);
    }

    /**
     * Un contact a répondu dans la messagerie d'administration. Le message lui-même ne voyage pas
     * dans cette alerte : il se lit dans l'admin, et l'alerte part vers la boîte de
     * l'administrateur, qui peut être personnelle.
     */
    public void notifyInboxReply(User admin, String contact, java.util.UUID conversationId) {
        if (admin == null || admin.getEmail() == null) {
            return;
        }
        String url = frontendUrl + "/admin/messages?c=" + conversationId;
        String html = "<p>Bonjour,</p><p><b>" + esc(contact) + "</b> a répondu dans la messagerie Darilab.</p>"
                + cta("Lire et répondre", url)
                + "<p style=\"color:#6b7280\">Le message n'est pas recopié ici : il reste dans l'administration.</p>";
        send(admin.getEmail(), "Nouvelle réponse de " + contact, html, Audience.ADMIN, MailKind.INBOX_ALERT);
    }

    /** Une erreur en pic, pour l'alerte : titre, occurrences dans l'heure, lien vers sa fiche. */
    public record ErrorSpike(java.util.UUID id, String title, long count, String path) {
    }

    /**
     * Alerte « pic d'erreurs » aux administrateurs : une ou plusieurs erreurs ont dépassé le seuil
     * en une heure. Transactionnelle (elle part même si l'administrateur a coupé les e-mails de
     * routine) : c'est l'équivalent d'un appel, pas d'une lettre d'information.
     */
    public void notifyErrorSpike(User admin, java.util.List<ErrorSpike> spikes, int threshold) {
        if (admin == null || admin.getEmail() == null || spikes == null || spikes.isEmpty()) {
            return;
        }
        StringBuilder items = new StringBuilder();
        for (ErrorSpike e : spikes) {
            items.append("<li><a href=\"").append(frontendUrl).append("/admin/errors\">")
                    .append(esc(e.title())).append("</a> : <b>").append(e.count()).append("</b> fois")
                    .append(e.path() != null ? " (" + esc(e.path()) + ")" : "").append("</li>");
        }
        ErrorSpike top = spikes.get(0);
        String subject = spikes.size() == 1
                ? "Pic d'erreurs : " + top.count() + " fois en une heure"
                : "Pic d'erreurs : " + spikes.size() + " erreurs au-dessus de " + threshold + " en une heure";
        String html = "<p>Bonjour,</p><p>" + (spikes.size() == 1 ? "Une erreur s'est produite" : "Ces erreurs se sont produites")
                + " au moins " + threshold + " fois dans la dernière heure :</p><ul>" + items + "</ul>"
                + "<p style=\"color:#6b7280\">Pas d'autre alerte pour la même erreur avant 6 heures.</p>"
                + cta("Ouvrir le journal des erreurs", frontendUrl + "/admin/errors");
        send(admin.getEmail(), subject, html, Audience.ADMIN, MailKind.ERROR_ALERT);
    }

    /**
     * Relance automatique d'un coach qui n'a pas démarré. Texte écrit à la main (tutoiement, signé
     * Anne) : il doit se lire comme un mot de l'équipe, pas comme une notification.
     */
    public void sendAutoNudge(User to, String subject, String text, String ctaLabel, String ctaPath) {
        if (to == null || to.getEmail() == null) {
            return;
        }
        send(to.getEmail(), subject, paragraphs(text) + cta(ctaLabel, frontendUrl + ctaPath),
                Audience.COACH, MailKind.AUTO_NUDGE);
    }

    /** Réponse de l'équipe à un retour de bêta, avec le retour d'origine rappelé en citation. */
    public void notifyFeedbackReply(User to, String original, String reply) {
        if (to == null || to.getEmail() == null) {
            return;
        }
        String quoted = original == null ? "" : original.length() > 600 ? original.substring(0, 599) + "…" : original;
        String html = paragraphs(reply)
                + "<p style=\"color:#6b7280;border-left:3px solid #e5e7eb;padding-left:12px;margin-top:24px\">"
                + "Ton retour :<br>" + esc(quoted).replace("\n", "<br>") + "</p>";
        send(to.getEmail(), "Réponse à ton retour sur Darilab", html, audienceOf(to), MailKind.FEEDBACK_REPLY);
    }

    private String paragraphs(String text) {
        StringBuilder out = new StringBuilder();
        for (String block : (text == null ? "" : text.trim()).split("\\n\\s*\\n")) {
            if (!block.isBlank()) {
                out.append("<p>").append(esc(block.trim()).replace("\n", "<br>")).append("</p>");
            }
        }
        return out.toString();
    }

    private static Audience audienceOf(User user) {
        return switch (user.getRole()) {
            case ATHLETE -> Audience.ATHLETE;
            case PLATFORM_ADMIN -> Audience.ADMIN;
            default -> Audience.COACH;
        };
    }

    private String digestLine(String text, String path) {
        return "<li><a href=\"" + frontendUrl + path + "\">" + esc(text) + "</a></li>";
    }

    /** « 1 signalement » / « 3 signalements » — le compte et son mot, accordés. */
    private static String plural(long count, String singular, String plural) {
        return count + " " + (count > 1 ? plural : singular);
    }

    private String queueLine(long count, String singular, String plural, String path) {
        return "<li><a href=\"" + frontendUrl + path + "\">"
                + esc(plural(count, singular, plural)) + "</a></li>";
    }

    /**
     * Bilan de la semaine de l'athlète, le dimanche soir → <b>in-app + push, sans e-mail</b>.
     *
     * <p>Le premier message du produit qui ne réclame rien. Tout le reste est événementiel — une
     * séance déposée, un rappel, une alerte — et demande donc quelque chose à celui qui le reçoit.
     * Celui-ci ne demande rien : il raconte. C'est aussi le seul qu'on ait envie de montrer à
     * quelqu'un, ce qui n'est pas un détail pour un produit qui se diffuse par le bouche-à-oreille
     * entre coureurs.</p>
     *
     * <p>Pas d'e-mail : l'athlète a l'application dans la poche, et un bilan hebdomadaire envoyé à
     * toute une cohorte est exactement le genre de volume que le plan d'envoi ne peut pas
     * absorber — au détriment, le jour venu, d'un lien de réinitialisation.</p>
     */
    public boolean notifyAthleteWeeklyRecap(Athlete athlete, WeeklyRecapService.AthleteRecap recap) {
        User user = athleteUser(athlete);
        // Un athlète sans compte — le coach saisit ses retours pour lui — n'a nulle part où lire
        // un bilan. On le dit à l'appelant plutôt que de le compter comme envoyé : un journal qui
        // annonce quarante bilans là où douze sont partis trompe le jour où l'on cherche pourquoi.
        if (user == null || recap.isEmpty()) {
            return false;
        }
        StringBuilder body = new StringBuilder();
        if (recap.km() > 0) {
            body.append(formatKm(recap.km())).append(" km");
        }
        if (recap.planned() > 0) {
            if (!body.isEmpty()) {
                body.append(" · ");
            }
            body.append(recap.done()).append(" séance").append(recap.done() > 1 ? "s" : "")
                    .append(" sur ").append(recap.planned());
        }
        String trend = switch (recap.feelTrend()) {
            case 1 -> " · sensations en hausse";
            case -1 -> " · sensations en baisse";
            default -> "";
        };
        notifyUser(user, "WEEKLY_RECAP", "Ta semaine", body + trend, "/athlete/progress");
        return true;
    }

    /**
     * Bilan de la semaine du coach, le lundi matin → in-app + push, <b>et e-mail</b>.
     *
     * <p>L'e-mail est justifié ici et pas côté athlète : un coach lit ses lundis matin dans sa
     * boîte, le volume est d'un envoi par coach et par semaine — quelques dizaines par mois pour
     * toute la cohorte, contre plusieurs milliers si l'on écrivait à chaque athlète.</p>
     *
     * <p>Aucun nom d'athlète, aucun détail : le bilan donne des nombres et un lien. Ce qui appelle
     * une décision se lit dans l'application, où le contexte existe.</p>
     */
    public void notifyCoachWeeklyRecap(User coach, WeeklyRecapService.CoachRecap recap) {
        if (coach == null || recap.isEmpty()) {
            return;
        }
        String body = recap.completionPct() + " % de séances réalisées"
                + (recap.toWatch() > 0
                        ? " · " + recap.toWatch() + " à surveiller" : "")
                + (recap.upcomingRaces() > 0
                        ? " · " + recap.upcomingRaces() + " course"
                                + (recap.upcomingRaces() > 1 ? "s" : "") + " en vue" : "");
        // « de club » n'a de sens que pour un coach qui en a un : pour un indépendant, le bilan
        // porte sur ses athlètes, et le mot décrit une organisation qui n'existe pas.
        String title = coach.getClub() != null && coach.getClub().isSoloPractice()
                ? "Ta semaine" : "Ta semaine de club";
        notifyUser(coach, "WEEKLY_RECAP", title, body, "/app/journee");

        if (coach.getEmail() == null || !coach.isNotifyEmailEnabled()) {
            return;
        }
        StringBuilder items = new StringBuilder()
                .append("<li><strong>").append(recap.completionPct()).append(" %</strong> de séances réalisées (")
                .append(recap.done()).append(" sur ").append(recap.planned()).append(")</li>")
                .append("<li><strong>").append(recap.athletes()).append("</strong> athlète")
                .append(recap.athletes() > 1 ? "s suivis" : " suivi").append("</li>");
        if (recap.toWatch() > 0) {
            items.append("<li><strong>").append(recap.toWatch()).append("</strong> athlète")
                    .append(recap.toWatch() > 1 ? "s à surveiller" : " à surveiller").append("</li>");
        }
        if (recap.upcomingRaces() > 0) {
            items.append("<li><strong>").append(recap.upcomingRaces()).append("</strong> course")
                    .append(recap.upcomingRaces() > 1 ? "s" : "").append(" dans les 15 jours</li>");
        }
        String html = "<p>Bonjour " + esc(coach.getFullName()) + ",</p>"
                + "<p>Voici la semaine qui vient de s'écouler :</p><ul>" + items + "</ul>"
                + cta("Ouvrir ma journée", frontendUrl + "/app/journee");
        send(coach.getEmail(), "Ta semaine sur Darilab", html, Audience.COACH, MailKind.WEEKLY_RECAP);
    }

    /** « 42 » plutôt que « 42.0 », « 42,5 » quand la décimale dit quelque chose. */
    private static String formatKm(double km) {
        return km == Math.rint(km)
                ? String.valueOf((long) km)
                : String.format(java.util.Locale.FRENCH, "%.1f", km);
    }

    /** Catégorie générique (sans détail de santé) d'une alerte, pour l'email. */
    private String category(String type) {
        return switch (type) {
            case "PAIN", "FATIGUE" -> "à surveiller";
            case "ACWR_HIGH", "ACWR_LOW", "MONOTONY" -> "charge à surveiller";
            case "MISSED" -> "séances manquées";
            case "SILENCE" -> "sans retour récent";
            default -> "à surveiller";
        };
    }

    /**
     * Rappel J-1 → notifie l'athlète d'une séance prévue le lendemain.
     *
     * <p><strong>Push d'abord, e-mail en repli.</strong> Ce rappel partait uniquement par e-mail,
     * un par séance et par jour, alors que c'est le message le plus typiquement « notification »
     * du produit : court, daté, sans pièce jointe, à lire sur un téléphone. C'était aussi le seul
     * flux à ne pas utiliser le push, pourtant câblé partout ailleurs. On ne retombe sur l'e-mail
     * que si l'athlète n'a aucun appareil abonné — sinon un athlète qui refuse les notifications
     * système ne serait plus prévenu du tout.</p>
     */
    public void notifyWorkoutReminder(Workout workout) {
        notifyWorkoutReminder(List.of(workout));
    }

    /**
     * Rappel J-1 groupé : <b>une notification par athlète</b>, quel que soit le nombre de séances
     * prévues le lendemain.
     *
     * <p>Le rappel partait par séance : un athlète qui a footing le matin et renforcement le soir
     * recevait deux notifications à la suite, à 18 h, disant la même chose. La veille au soir,
     * l'information utile est « demain, voilà ce qui t'attend » — une fois.</p>
     */
    public void notifyWorkoutReminder(List<Workout> workouts) {
        if (workouts == null || workouts.isEmpty()) {
            return;
        }
        notifyTomorrowProgram(workouts.get(0).getAthlete(),
                workouts.stream().map(Workout::getTitle).toList());
    }

    /**
     * Rappel J-1 sur le <b>programme complet</b> du lendemain, course et renforcement confondus.
     *
     * <p>Le rappel se construisait à partir des seules séances course, alors qu'il est écrit pour
     * annoncer « footing le matin et renforcement le soir » en une fois : un athlète dont le
     * lendemain ne portait que du renforcement n'était donc pas prévenu — et pire, tombait dans
     * l'annonce de repos. Prendre des intitulés plutôt que des entités permet aux deux natures de
     * séance d'entrer dans le même message.</p>
     *
     * @param titles intitulés des séances de demain, dans l'ordre d'affichage
     */
    public void notifyTomorrowProgram(Athlete athlete, List<String> titles) {
        if (athlete == null || titles == null || titles.isEmpty()) {
            return;
        }
        User athleteUser = athleteUser(athlete);
        int count = titles.size();
        String title = count > 1 ? count + " séances demain" : "Séance demain";
        String body = String.join(" · ", titles);

        if (athleteUser != null) {
            record(athleteUser.getId(), "WORKOUT_REMINDER", title, body, "/athlete/today");
            if (pushReaches(athleteUser, "WORKOUT_REMINDER")) {
                pushOnly(athleteUser, "WORKOUT_REMINDER", title, body, "/athlete/today");
                return;
            }
        }

        String email = athlete.getEmail();
        if (email == null || (athleteUser != null && !athleteUser.isNotifyEmailEnabled())) {
            return;
        }
        StringBuilder items = new StringBuilder();
        titles.forEach(t -> items.append("<li>").append(esc(t)).append("</li>"));
        send(email, count > 1 ? "Rappel : " + count + " séances demain" : "Rappel : séance demain",
                "<p>Bonjour " + esc(athlete.getFirstName()) + ",</p>"
                        + "<p>Rappel — demain :</p><ul>" + items + "</ul>"
                        + cta(count > 1 ? "Voir mes séances" : "Voir ma séance",
                                frontendUrl + "/athlete/today"),
                Audience.ATHLETE, MailKind.WORKOUT_REMINDER);
    }

    /**
     * Préparation résumée en trois nombres, pour la veille d'une course.
     *
     * @param weeks    semaines observées
     * @param sessions sorties effectivement courues sur la période
     * @param km       kilomètres parcourus, arrondis
     */
    public record RacePrep(int weeks, int sessions, int km) {

        /** Rien à raconter : compte neuf, ou aucune sortie importée sur la période. */
        public boolean isEmpty() {
            return sessions <= 0 || km <= 0;
        }
    }

    /**
     * Veille de course.
     *
     * <p><b>Le défaut qu'elle remplace.</b> Le point de programme du soir ne regardait que les
     * séances : la veille d'une course, un athlète recevait « Repos demain — rien de prévu ».
     * Littéralement faux le seul soir de l'année où ça compte, et démoralisant à proportion.</p>
     *
     * <p><b>Pourquoi ce contenu-là.</b> Un encouragement générique — « bonne course ! » — n'a
     * aucune valeur : n'importe quelle application sait l'écrire, et l'athlète le sait. Ce que
     * DARI Lab est seul à pouvoir dire, c'est ce qu'il a <b>déjà fait</b> : le nombre de sorties
     * et de kilomètres accumulés pendant sa préparation. La veille d'une course, on ne gagne plus
     * rien à s'entraîner ; le seul message utile est que le travail est derrière soi.</p>
     *
     * <p><b>Le ton suit la priorité de la course.</b> Un objectif A n'est pas un dossard du
     * dimanche, et annoncer « c'est LE jour » pour une course C que l'athlète court en
     * préparation sonnerait faux — ce qui est le meilleur moyen de faire ignorer les suivantes.</p>
     *
     * <p>Corps long au centre de notifications, corps court en push : l'écran verrouillé tronque,
     * et c'est le nom de la course qui doit survivre à la troncature.</p>
     */
    public void notifyRaceEve(Athlete athlete, com.coachrun.entity.RaceObjective race, RacePrep prep) {
        User athleteUser = athleteUser(athlete);
        if (athleteUser == null) {
            return;
        }
        String title = switch (race.getPriority()) {
            case A -> "Demain, c\u2019est le jour \uD83C\uDFC1";
            case B -> "Demain, tu as un dossard \uD83C\uDFC1";
            default -> "Demain, tu cours \uD83C\uDFC1";
        };

        StringBuilder facts = new StringBuilder(race.getName());
        if (race.getDistanceM() != null && race.getDistanceM() > 0) {
            facts.append(" \u00b7 ").append(kmLabel(race.getDistanceM()));
        }
        if (race.getTargetTimeS() != null && race.getTargetTimeS() > 0) {
            facts.append(" \u00b7 objectif ").append(clockLabel(race.getTargetTimeS()));
        }

        // La phrase de préparation est la seule qui appartienne à cet athlète-là. Sans données,
        // on se tait plutôt que d'inventer un encouragement interchangeable.
        String earned = prep.isEmpty()
                ? "Le travail est fait. Dors bien."
                : prep.weeks() + " semaines, " + prep.sessions() + " sorties, " + prep.km()
                        + " km. Tout est d\u00e9j\u00e0 dans les jambes.";

        // Le lien porte l'identifiant de la course, et pas seulement l'écran des courses :
        // l'anti-rafale déduplique sur le couple (type, lien), si bien qu'un lien commun à
        // toutes les courses ferait masquer la seconde par la première. L'écran ignore ce
        // paramètre — il ne sert qu'à désigner le sujet.
        notifyUser(athleteUser, "RACE_EVE", title,
                facts + ". " + earned,
                facts.toString(),
                "/athlete/races?race=" + race.getId());
    }

    /** « 15 km », « 21,1 km » — sans décimale inutile. */
    private static String kmLabel(int distanceM) {
        double km = distanceM / 1000.0;
        return km == Math.floor(km)
                ? ((int) km) + " km"
                : String.format(java.util.Locale.FRANCE, "%.1f km", km);
    }

    /** « 1 h 05 » ou « 42 min » — le chrono tel qu'un coureur l'annonce. */
    private static String clockLabel(int seconds) {
        int minutes = seconds / 60;
        return minutes >= 60
                ? String.format(java.util.Locale.FRANCE, "%d h %02d", minutes / 60, minutes % 60)
                : minutes + " min";
    }

    /**
     * Point de programme du soir quand <b>rien</b> n'est prévu le lendemain : « Repos demain ».
     *
     * <p>Le rappel du soir ne parlait qu'aux athlètes ayant une séance : ceux qui n'avaient rien
     * n'apprenaient rien, et devaient ouvrir l'application pour savoir que justement il n'y avait
     * rien. Or « demain, repos » est une information d'entraînement à part entière — c'est même
     * celle qui autorise à se coucher tard.</p>
     *
     * <p><b>Push seul, délibérément</b>, comme le rappel de débriefing : ni trace au centre de
     * notifications, ni repli e-mail. Une ligne « Repos demain » relue trois jours plus tard ne
     * veut plus rien dire, trois cent soixante-cinq lignes par an noieraient le centre, et un
     * e-mail quotidien pour annoncer qu'il n'y a rien à faire serait la définition du courrier
     * indésirable. Qui n'a pas le push n'a rien à y gagner.</p>
     */
    public void notifyRestDay(Athlete athlete) {
        User athleteUser = athleteUser(athlete);
        if (athleteUser == null) {
            return;
        }
        pushOnly(athleteUser, "WORKOUT_REMINDER", "Repos demain",
                "Rien de prévu — récupération.", "/athlete/calendar");
    }

    /**
     * Débriefing de séance : « Ta séance est finie ? », 2 h après l'heure habituelle, avec le
     * RPE en actions rapides.
     *
     * <p>Un retour non rempli est un bug produit, pas une négligence de l'athlète : le rappel
     * J-1 annonce une séance à venir, celui-ci récupère le ressenti pendant qu'il est encore
     * frais. Les trois crans proposés (3 / 6 / 8) couvrent l'essentiel des réponses réelles et
     * mènent à une feuille pré-remplie — l'athlète confirme fatigue et douleur, il ne saisit
     * pas tout depuis zéro.</p>
     *
     * <p>Pas d'e-mail : le canal est trop lent pour un ressenti à chaud. Mais une trace au centre
     * de notifications, désormais — le rappel était en push pur, si bien qu'un athlète ayant
     * refusé les notifications système n'avait <b>aucun</b> chemin vers sa feuille de ressenti,
     * et que celui qui les acceptait perdait le lien dès qu'il balayait la notification. La ligne
     * périme vite ; c'est la purge du centre qui s'en charge, pas son absence.</p>
     *
     * @param feedbackPath chemin front portant déjà un paramètre de requête (les actions y
     *                     ajoutent {@code &rpe=…}), ex. {@code /athlete/today?feedback=<id>}
     */
    public void notifySessionDebrief(User athleteUser, String sessionTitle, String feedbackPath) {
        if (athleteUser == null) {
            return;
        }
        List<PushNotificationService.QuickAction> actions = List.of(
                quickAction(3, "Facile", feedbackPath),
                quickAction(6, "Moyen", feedbackPath),
                quickAction(8, "Dur", feedbackPath));
        record(athleteUser.getId(), "SESSION_DEBRIEF", "Ta séance est finie ?",
                sessionTitle + " — note ton ressenti.", feedbackPath);
        pushOnly(athleteUser, "SESSION_DEBRIEF", "Ta séance est finie ?",
                sessionTitle + " — note ton ressenti en un tap.", feedbackPath, actions);
    }

    private PushNotificationService.QuickAction quickAction(int rpe, String label, String feedbackPath) {
        return new PushNotificationService.QuickAction("rpe-" + rpe, label + " (" + rpe + ")",
                frontendUrl + feedbackPath + "&rpe=" + rpe);
    }

    /** Vérification d'e-mail à l'inscription : e-mail avec le lien de confirmation. */
    public void notifyEmailVerification(String email, String fullName, String url) {
        if (email == null) {
            return;
        }
        String html = "<p>Bonjour " + esc(fullName) + ",</p>"
                + "<p>Bienvenue sur Darilab. Confirmez votre adresse e-mail pour sécuriser votre compte.</p>"
                + cta("Confirmer mon e-mail", url)
                + "<p>Ce lien expire dans 7 jours.</p>";
        send(email, "Confirmez votre adresse e-mail Darilab", html, Audience.COACH,
                MailKind.VERIFICATION);
    }

    /** Réinitialisation de mot de passe : e-mail avec le lien de redéfinition. */
    public void notifyPasswordReset(String email, String fullName, String url) {
        if (email == null) {
            return;
        }
        String html = "<p>Bonjour " + esc(fullName) + ",</p>"
                + "<p>Vous avez demandé à réinitialiser votre mot de passe Darilab.</p>"
                + cta("Choisir un nouveau mot de passe", url)
                + "<p>Ce lien expire dans 2 heures. Si vous n'êtes pas à l'origine de cette demande, ignorez cet e-mail.</p>";
        send(email, "Réinitialisation de votre mot de passe Darilab", html, Audience.COACH,
                MailKind.PASSWORD_RESET);
    }

    /** Invitation d'un coach au club : e-mail avec le lien d'acceptation (création de compte). */
    public void notifyCoachInvitation(String email, String fullName, String clubName, String url) {
        if (email == null) {
            return;
        }
        String subject = "Invitation à rejoindre " + clubName + " sur Darilab";
        String html = "<p>Bonjour " + esc(fullName) + ",</p>"
                + "<p>Vous êtes invité·e à rejoindre le club <strong>" + esc(clubName)
                + "</strong> en tant que coach sur Darilab.</p>"
                + cta("Accepter l'invitation et créer mon mot de passe", url)
                + "<p>Ce lien expire dans 14 jours.</p>";
        send(email, subject, html, Audience.COACH, MailKind.COACH_INVITATION);
    }

    /**
     * Invitation d'un athlète par son coach : e-mail avec le lien magique d'onboarding. Sans e-mail
     * (athlète sans adresse connue), rien n'est envoyé — le coach transmet l'URL renvoyée par l'API.
     */
    public void notifyAthleteInvitation(String email, String firstName, String clubName, String url) {
        if (email == null) {
            return;
        }
        String subject = "Votre coach vous invite sur Darilab";
        String html = "<p>Bonjour " + esc(firstName) + ",</p>"
                + "<p>Votre coach vous invite à rejoindre <strong>" + esc(clubName)
                + "</strong> sur Darilab pour suivre vos séances et partager vos ressentis.</p>"
                + cta("Activer mon espace athlète", url)
                + "<p>Ce lien expire dans 14 jours.</p>";
        send(email, subject, html, Audience.ATHLETE, MailKind.ATHLETE_INVITATION);
    }

    /** Vrai si l'instance envoie réellement des e-mails (cf. {@code MAIL_ENABLED}). */
    public boolean isMailEnabled() {
        return enabled;
    }

    // ================================================================================
    // Mise en relation (hub) — les quatre moments où quelqu'un attend une réponse.
    //
    // Chaque étape d'une demande part aussi par e-mail, vers celui qui doit agir ou apprendre la
    // suite. Sans e-mail, une demande se perdait en silence : le visiteur vient de s'inscrire, il
    // n'a ni l'application installée ni le réflexe d'y revenir. Le volume reste borné par les
    // plafonds de CoachingRequestService. Les événements d'un suivi en cours restent in-app.
    // ================================================================================

    /**
     * Un coaching vient de prendre fin.
     *
     * <p>Le motif n'est transmis que s'il a été écrit : personne n'est tenu de se justifier pour
     * partir. Le message ne dramatise pas et ne prend pas parti — c'est une fin de collaboration,
     * pas un incident.</p>
     *
     * @param byAthlete vrai quand c'est l'athlète qui a mis fin à la relation
     */
    public void notifyCoachingEnded(User target, String otherName, boolean byAthlete, String reason) {
        if (target == null) {
            return;
        }
        String body = byAthlete
                ? otherName + " a mis fin à votre collaboration."
                : otherName + " a mis fin à votre collaboration. Vous pouvez chercher un autre coach.";
        if (reason != null && !reason.isBlank()) {
            body = body + " Motif : " + reason;
        }
        notifyUser(target, "COACHING_ENDED", "Fin de collaboration", body,
                byAthlete ? "/app/athletes" : "/coachs");
    }

    /** Le coach annonce la fin du suivi : l'athlète a le préavis pour se retourner. */
    public void notifyCoachingEndPlanned(User athleteUser, String coachName, java.time.Instant endsAt, String reason) {
        if (athleteUser == null) {
            return;
        }
        String date = java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.FRENCH)
                .format(endsAt.atZone(java.time.ZoneId.of("Europe/Paris")));
        String body = coachName + " mettra fin à votre suivi le " + date + ". D'ici là, rien ne change ; "
                + "ensuite, vous retrouverez votre espace personnel avec l'historique de vos sorties.";
        if (reason != null && !reason.isBlank()) {
            body = body + " Son mot : " + reason;
        }
        notifyUser(athleteUser, "COACHING_ENDED", "Fin de suivi annoncée", body, "/athlete/demandes");
    }

    /** Le coach revient sur la fin annoncée. */
    public void notifyCoachingEndCancelled(User athleteUser, String coachName) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_ENDED", "Le suivi continue",
                coachName + " a annulé la fin de votre suivi : il continue normalement.", "/athlete/calendar");
    }

    /** Rappel, la veille de la fin annoncée. */
    public void notifyCoachingEndReminder(User athleteUser, String coachName) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_ENDED", "Dernier jour de suivi",
                "Votre suivi avec " + coachName + " se termine demain. Pensez à chercher un autre coach "
                        + "si vous le souhaitez : vos sorties vous suivent dans votre espace personnel.",
                "/coachs");
    }

    /** Club : le coach référent d'un athlète a quitté le club, un autre coach du club prend le relais. */
    public void notifyReferentChanged(User athleteUser, String formerCoach, String newCoach, String clubName) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_ENDED", "Nouveau coach au club",
                formerCoach + " a quitté " + clubName + ". " + newCoach + " prend le relais de votre suivi : "
                        + "votre historique reste là, rien à faire de votre côté.", "/athlete/calendar");
    }

    /** Club : le coach d'un athlète privé quitte le club, et l'emmène dans son espace. */
    public void notifyFollowedCoach(User athleteUser, String coachName, String clubName) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_ENDED", coachName + " continue en indépendant",
                coachName + " a quitté " + clubName + " et continue de vous suivre dans son propre espace. "
                        + "Votre montre et vos sorties vous ont suivi ; vos séances à venir seront replanifiées. "
                        + "Reconnectez-vous si l'application vous le demande.", "/athlete/today");
    }

    /** Au coach qui reprend des athlètes d'un collègue parti. */
    public void notifyAthletesHandedOver(User coach, String formerCoach, int count) {
        if (coach == null || count == 0) {
            return;
        }
        notifyUser(coach, "COACHING_REQUEST", count + " athlète(s) vous sont confiés",
                formerCoach + " a quitté le club : vous devenez le coach référent de " + count
                        + " de ses athlètes.", "/app/athletes");
    }

    /** Au coach qui quitte (ou est retiré d') un club. */
    public void notifyClubLeft(User coach, String clubName, int followers, boolean newSpace) {
        if (coach == null) {
            return;
        }
        notifyUser(coach, "COACHING_ENDED", "Vous avez quitté " + clubName,
                (newSpace ? "Votre espace indépendant est prêt. " : "")
                        + (followers > 0 ? followers + " athlète(s) privé(s) vous ont suivi. " : "")
                        + "Les athlètes du club restent au club.", "/app/athletes");
    }

    /** Un athlète quitte le club mais garde son coach. */
    public void notifyLeftClubKeptCoach(User coach, String athleteName, String clubName) {
        if (coach == null) {
            return;
        }
        notifyUser(coach, "COACHING_ENDED", athleteName + " quitte " + clubName,
                athleteName + " ne fait plus partie du club mais reste suivi par vous, en athlète privé.",
                "/app/athletes");
    }

    /** Un athlète a écrit (ou repris) un témoignage : au coach de décider s'il le publie. */
    public void notifyTestimonialWritten(User coach, String authorName) {
        if (coach == null) {
            return;
        }
        notifyUser(coach, "COACHING_REQUEST", "Nouveau témoignage",
                authorName + " a écrit quelques mots sur votre accompagnement. Publiez-le sur votre page "
                        + "si vous le souhaitez.", "/app/vitrine");
    }

    /** Le récapitulatif envoyé à l'athlète quand son coaching s'achève. */
    public void notifyCoachingRecap(User athleteUser, String coachName, long sessionsDone, int activitiesKept) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_ENDED", "Votre suivi avec " + coachName + " en résumé",
                sessionsDone + " séance(s) réalisée(s) avec " + coachName + ". " + activitiesKept
                        + " sortie(s) recopiée(s) dans votre espace personnel, où votre montre reste branchée.",
                "/athlete/progress");
    }

    /**
     * E-mail d'une étape de demande : un nom, une échéance, un bouton.
     *
     * <p><b>Jamais le texte libre</b> (message, question, réponse, motif) : on y parle de blessure
     * ou de santé, et l'e-mail passe par un prestataire. Le bouton mène à l'écran où il se lit.
     * Une famille coupée ou l'e-mail refusé restent respectés.</p>
     */
    private void mailRequestStep(User target, Audience audience, String subject, String bodyHtml,
                                 String button, String link) {
        if (target == null || target.getEmail() == null || !target.isNotifyEmailEnabled()
                || target.mutedCategories().contains(NotificationCategory.of("COACHING_REQUEST"))) {
            return;
        }
        send(target.getEmail(), subject, "<p>Bonjour " + esc(target.getFullName()) + ",</p>"
                + bodyHtml + cta(button, frontendUrl + link), audience, MailKind.COACHING_REQUEST);
    }

    /** « mercredi 6 janvier », à l'heure de la personne prévenue. */
    private String deadline(User target, Instant at) {
        return DAY_FR.format(at.atZone(clock.clockIn(target).getZone()));
    }

    /** Une demande vient d'arriver : c'est ce qui fait ouvrir la file au coach. */
    public void notifyCoachingRequestReceived(User coach, String athleteName, String offerLabel,
                                              Integer offerAmountCents, Instant expiresAt) {
        if (coach == null) {
            return;
        }
        notifyUser(coach, "COACHING_REQUEST",
                "Nouvelle demande de coaching",
                athleteName + " aimerait que vous l'accompagniez.",
                "/app/demandes");
        String offer = offerLabel == null ? "" : "<p>Formule choisie : <strong>" + esc(offerLabel)
                + "</strong>" + (offerAmountCents == null ? "" : ", " + euros(offerAmountCents)) + ".</p>";
        mailRequestStep(coach, Audience.COACH, athleteName + " aimerait que vous l'accompagniez",
                "<p><strong>" + esc(athleteName) + "</strong> vous a envoyé une demande depuis votre "
                        + "page Darilab.</p>" + offer
                        + "<p>Vous pouvez accepter, refuser ou poser une question. Sans réponse, la "
                        + "demande se fermera le " + deadline(coach, expiresAt) + ".</p>",
                "Lire sa demande", "/app/demandes");
    }

    /** L'athlète a répondu à la question du coach : c'est de nouveau à lui de décider. */
    public void notifyCoachingRequestAnswered(User coach, String athleteName, Instant expiresAt) {
        if (coach == null) {
            return;
        }
        notifyUser(coach, "COACHING_REQUEST", athleteName + " a répondu à votre question",
                "Sa demande attend votre décision.", "/app/demandes");
        mailRequestStep(coach, Audience.COACH, athleteName + " a répondu à votre question",
                "<p><strong>" + esc(athleteName) + "</strong> a répondu à votre question. Sa demande "
                        + "attend votre décision jusqu'au " + deadline(coach, expiresAt) + ".</p>",
                "Lire sa réponse", "/app/demandes");
    }

    /** Rappel au coach d'une demande restée sans décision ; {@code last} : c'est le dernier. */
    public void notifyCoachingRequestCoachReminder(User coach, String athleteName, Instant expiresAt,
                                                   boolean last) {
        if (coach == null) {
            return;
        }
        String day = deadline(coach, expiresAt);
        String title = last ? "Dernier rappel : " + athleteName + " attend votre réponse"
                : athleteName + " attend votre réponse";
        notifyUser(coach, "COACHING_REQUEST", title,
                "Sans réponse, sa demande se fermera le " + day + ".", "/app/demandes");
        mailRequestStep(coach, Audience.COACH, title,
                "<p><strong>" + esc(athleteName) + "</strong> vous a demandé de l'accompagner et n'a pas "
                        + "encore de réponse.</p><p>Même un refus l'aide à avancer. Sans réponse, la "
                        + "demande se fermera le " + day + ".</p>",
                "Lire sa demande", "/app/demandes");
    }

    /** Rappel à l'athlète d'une question restée sans réponse : c'est lui que la demande attend. */
    public void notifyCoachingRequestAthleteReminder(User athleteUser, String coachName, Instant expiresAt) {
        if (athleteUser == null) {
            return;
        }
        String day = deadline(athleteUser, expiresAt);
        notifyUser(athleteUser, "COACHING_REQUEST", coachName + " attend votre réponse",
                "Une question vous a été posée. Sans réponse, votre demande se fermera le " + day + ".",
                "/athlete/demandes");
        mailRequestStep(athleteUser, Audience.ATHLETE, coachName + " attend votre réponse",
                "<p><strong>" + esc(coachName) + "</strong> vous a posé une question avant de décider."
                        + "</p><p>Sans réponse, votre demande se fermera le " + day + ".</p>",
                "Répondre", "/athlete/demandes");
    }

    /**
     * La demande s'est fermée sans décision. Dit comme un silence, pas comme un refus.
     *
     * @param unanswered vrai quand c'est la question du coach qui est restée sans réponse
     */
    public void notifyCoachingRequestClosed(User athleteUser, String coachName, boolean unanswered) {
        if (athleteUser == null) {
            return;
        }
        String why = unanswered
                ? "La question de " + coachName + " est restée sans réponse."
                : coachName + " n'a pas répondu à temps. Ce n'est pas un refus.";
        notifyUser(athleteUser, "COACHING_REQUEST", "Votre demande s'est fermée",
                why + " Vous pouvez renvoyer une demande ou choisir un autre coach.",
                "/athlete/demandes");
        mailRequestStep(athleteUser, Audience.ATHLETE, "Votre demande à " + coachName + " s'est fermée",
                "<p>" + esc(why) + "</p><p>Vous pouvez renvoyer une demande, ou en parler à un autre "
                        + "coach : votre compte et votre calendrier restent à vous.</p>",
                "Voir mes demandes", "/athlete/demandes");
    }

    /** « 75 € », « 82,50 € ». */
    private static String euros(int cents) {
        return (cents % 100 == 0 ? String.valueOf(cents / 100)
                : String.format(Locale.FRENCH, "%.2f", cents / 100.0)) + " €";
    }

    /** Un athlète vient d'entrer par un lien d'invitation à entrée directe : il est déjà suivi. */
    public void notifyJoinedByInvite(User coach, String athleteName, String linkLabel) {
        if (coach == null) {
            return;
        }
        notifyUser(coach, "COACHING_REQUEST",
                "Un athlète vous a rejoint",
                athleteName + " vous a rejoint par votre lien d'invitation"
                        + (linkLabel == null || linkLabel.isBlank() ? "." : " « " + linkLabel + " »."),
                "/app/athletes");
    }

    /** Le coach a posé sa question : sans notification, l'athlète ne saurait pas qu'on l'attend. */
    public void notifyCoachingRequestQuestion(User athleteUser, String coachName, Instant expiresAt) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_REQUEST",
                "Une question sur votre demande",
                coachName + " vous demande une précision avant de décider.",
                "/athlete/demandes");
        mailRequestStep(athleteUser, Audience.ATHLETE, coachName + " a une question pour vous",
                "<p><strong>" + esc(coachName) + "</strong> a lu votre demande et vous pose une question "
                        + "avant de décider.</p><p>Vous avez jusqu'au " + deadline(athleteUser, expiresAt)
                        + " pour répondre.</p>",
                "Lire et répondre", "/athlete/demandes");
    }

    /**
     * Demande acceptée. C'est la notification la plus importante du hub : elle annonce que
     * l'athlète a un coach, et que son espace vient de changer de nature.
     */
    public void notifyCoachingRequestAccepted(User athleteUser, String coachName) {
        if (athleteUser == null) {
            return;
        }
        notifyUser(athleteUser, "COACHING_REQUEST",
                "Votre demande est acceptée",
                coachName + " vous suit désormais. Votre espace d'entraînement est ouvert.",
                "/athlete/calendar");
        mailRequestStep(athleteUser, Audience.ATHLETE, coachName + " accepte de vous accompagner",
                "<p><strong>" + esc(coachName) + "</strong> a accepté votre demande et devient votre "
                        + "coach.</p><p>Vos séances arriveront dans votre calendrier. En attendant, vous "
                        + "pouvez brancher votre montre et lui écrire depuis la messagerie.</p>",
                "Ouvrir mon calendrier", "/athlete/calendar");
    }

    /**
     * Demande refusée, avec son motif s'il y en a un.
     *
     * <p>Le motif est repris tel quel : un refus sans un mot est une porte close, et l'athlète
     * redemande la semaine suivante sans savoir ce qui n'allait pas.</p>
     */
    public void notifyCoachingRequestDeclined(User athleteUser, String coachName, String reason) {
        if (athleteUser == null) {
            return;
        }
        String body = coachName + " n'a pas retenu votre demande."
                + (reason == null || reason.isBlank() ? "" : " Motif : " + reason);
        notifyUser(athleteUser, "COACHING_REQUEST", "Réponse à votre demande", body,
                "/athlete/demandes");
        mailRequestStep(athleteUser, Audience.ATHLETE, coachName + " a répondu à votre demande",
                "<p><strong>" + esc(coachName) + "</strong> ne peut pas vous accompagner cette fois."
                        + (reason == null || reason.isBlank() ? "" : " Un mot vous attend sur Darilab.")
                        + "</p><p>D'autres coachs prennent des athlètes en ce moment, et votre compte "
                        + "reste ouvert.</p>",
                "Lire sa réponse", "/athlete/demandes");
    }

    /**
     * Accusé de réception d'une demande de création de club.
     *
     * <p>Il ne dit rien de la décision, et c'est délibéré : sans ce message, le candidat reste
     * devant un formulaire qui s'est vidé, sans savoir si sa demande est partie. C'est le moment
     * où l'on perd les gens.</p>
     */
    public void notifyClubRequestReceived(String email, String fullName, String clubName,
                                          boolean soloPractice) {
        if (email == null) {
            return;
        }
        // Le premier message que reçoit un coach indépendant ne doit pas lui parler d'un club
        // qu'il n'a pas : c'est ce que le lot « vocabulaire indépendant » corrige à l'écran, et
        // l'e-mail part du même formulaire.
        String what = soloPractice ? "d'ouverture de votre espace" : "de création du club";
        String html = "<p>Bonjour " + esc(fullName) + ",</p>"
                + "<p>Nous avons bien reçu votre demande " + what + " <strong>"
                + esc(clubName) + "</strong> sur Darilab.</p>"
                + "<p>Chaque demande est étudiée à la main : c'est ce qui nous permet de garder "
                + "la plateforme saine pendant la bêta. Vous recevrez un e-mail dès qu'elle aura "
                + "été examinée — inutile de la renvoyer entre-temps.</p>";
        send(email, soloPractice ? "Votre demande Darilab est bien enregistrée"
                                 : "Votre demande de club Darilab est bien enregistrée",
                html, Audience.COACH, MailKind.CLUB_REQUEST);
    }

    /**
     * Demande validée : le club et le compte existent, il reste à poser un mot de passe.
     *
     * <p>Le lien vaut activation. C'est lui, et non une case cochée à l'inscription, qui prouve
     * que le demandeur est bien le titulaire de l'adresse déposée.</p>
     */
    public void notifyClubRequestApproved(String email, String fullName, String clubName,
                                          String activationUrl, boolean soloPractice) {
        if (email == null) {
            return;
        }
        String what = soloPractice ? "Votre espace" : "Votre club";
        String html = "<p>Bonjour " + esc(fullName) + ",</p>"
                + "<p>" + what + " <strong>" + esc(clubName) + "</strong> est ouvert sur Darilab. "
                + "Il ne reste qu'à choisir votre mot de passe pour y entrer.</p>"
                + cta(soloPractice ? "Choisir mon mot de passe et ouvrir mon espace"
                                   : "Choisir mon mot de passe et ouvrir mon club", activationUrl)
                + "<p>Ce lien expire dans 7 jours. Passé ce délai, « mot de passe oublié » depuis "
                + "la page de connexion en renverra un nouveau.</p>";
        send(email, soloPractice ? "Votre espace Darilab est ouvert" : "Votre club Darilab est ouvert",
                html, Audience.COACH, MailKind.CLUB_REQUEST);
    }

    /**
     * Demande refusée, avec son motif quand il y en a un.
     *
     * <p>Le motif est recopié tel quel depuis le back-office : c'est un texte écrit par un
     * administrateur pour être lu par le demandeur. Sans lui, le message se réduit à une porte
     * close, et le candidat redépose la même demande la semaine suivante.</p>
     */
    public void notifyClubRequestRejected(String email, String fullName, String clubName,
                                          String reason, boolean soloPractice) {
        if (email == null) {
            return;
        }
        String what = soloPractice ? "d'ouverture de votre espace" : "de création du club";
        String html = "<p>Bonjour " + esc(fullName) + ",</p>"
                + "<p>Votre demande " + what + " <strong>" + esc(clubName)
                + "</strong> n'a pas été retenue.</p>"
                + (reason == null || reason.isBlank()
                ? ""
                : "<p><strong>Motif :</strong> " + esc(reason) + "</p>")
                + "<p>Si cette décision vous paraît tenir à un malentendu, répondez à cet e-mail : "
                + "nous réexaminerons votre demande.</p>";
        send(email, soloPractice ? "Votre demande Darilab" : "Votre demande de club Darilab",
                html, Audience.COACH, MailKind.CLUB_REQUEST);
    }

    /**
     * L'athlète déclare une indisponibilité → notifie son coach référent (in-app + push + email).
     * Le motif est une catégorie fermée (blessure, maladie, vacances, personnel) : ce n'est pas
     * une donnée de santé détaillée, et c'est précisément ce dont le coach a besoin pour
     * replanifier. Le commentaire libre, lui, reste dans l'application.
     */
    public void notifyAthleteUnavailability(com.coachrun.entity.Athlete athlete,
                                            com.coachrun.entity.AthleteUnavailability unavailability) {
        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> {
            String athleteName = fullName(athlete);
            String period = fr(unavailability.getStartDate()) + " → " + fr(unavailability.getEndDate());
            String reason = reasonLabel(unavailability.getReason());

            notifyUser(coach, "ATHLETE_UNAVAILABILITY", "Indisponibilité déclarée",
                    athleteName + " — " + reason + " (" + period + ")",
                    athleteName + " — " + reason, "/app/calendar");
            if (coach.getEmail() == null || !coach.isNotifyEmailEnabled()) {
                return;
            }
            String html = "<p>Bonjour " + esc(coach.getFullName()) + ",</p>"
                    + "<p><strong>" + esc(athleteName) + "</strong> a déclaré une indisponibilité : "
                    + esc(reason) + ", du " + unavailability.getStartDate()
                    + " au " + unavailability.getEndDate() + ".</p>"
                    + cta("Ouvrir le calendrier", frontendUrl + "/app/calendar");
            send(coach.getEmail(), athleteName + " est indisponible", html, Audience.COACH,
                    MailKind.UNAVAILABILITY);
        });
    }

    /**
     * L'athlète a retiré son consentement au traitement de ses données de santé → prévient son
     * coach référent (in-app + push, jamais d'e-mail).
     *
     * <p>Sans ce signal, le coach découvre une fiche qui s'est vidée — plus de tests de lactate,
     * plus de douleur déclarée — et ses prochaines saisies sont refusées, sans qu'il comprenne
     * pourquoi. Le message ne dit rien de l'état de santé de l'athlète : il annonce un changement
     * de droits, ce qui est précisément l'information dont le coach a besoin.</p>
     */
    public void notifyHealthConsentWithdrawn(com.coachrun.entity.Athlete athlete) {
        UUID clubId = athlete.getClub() != null ? athlete.getClub().getId() : null;
        referentCoach(athlete.getId(), clubId).ifPresent(coach -> {
            String athleteName = fullName(athlete);
            notifyUser(coach, "HEALTH_CONSENT_WITHDRAWN", "Consentement santé retiré",
                    athleteName + " ne partage plus ses données de santé (douleur, lactate).",
                    athleteName + " ne partage plus ses données de santé.",
                    "/app/athletes/" + athlete.getId());
        });
    }

    /** Libellé français d'un motif d'indisponibilité. */
    private String reasonLabel(com.coachrun.entity.enums.UnavailabilityReason reason) {
        if (reason == null) {
            return "indisponible";
        }
        return switch (reason) {
            case INJURY -> "blessure";
            case ILLNESS -> "maladie";
            case VACATION -> "vacances";
            case PERSONAL -> "raison personnelle";
            case OTHER -> "autre motif";
        };
    }

    /**
     * Enveloppe le fragment dans le gabarit transactionnel puis envoie HTML + texte, avec
     * {@code reply_to} et {@code List-Unsubscribe}. Un échec d'envoi ne casse jamais le métier.
     */
    private void send(String to, String subject, String bodyHtml, Audience audience, MailKind kind) {
        if (!enabled) {
            log.info("[mail désactivé] -> {} : {}", to, subject);
            return;
        }
        // Envoi APRÈS commit quand on est dans une transaction. Un appel HTTP fait au milieu d'une
        // transaction retient une connexion Hikari (pool de 10) pendant toute sa durée : quelques
        // envois lents suffisaient à assécher le pool et à figer l'API. Bénéfice secondaire : une
        // transaction qui échoue n'envoie plus d'e-mail annonçant une action qui n'a pas eu lieu.
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            dispatch(to, subject, bodyHtml, audience, kind);
                        }
                    });
            return;
        }
        dispatch(to, subject, bodyHtml, audience, kind);
    }

    /**
     * Envoi effectif (hors transaction) : rendu du gabarit, appel au client Resend, <b>et trace au
     * journal</b> — dans les deux issues.
     *
     * <p>Le journal est ce qui rend la consommation observable : sans lui, connaître le volume
     * demandait d'ouvrir la console du fournisseur, et un plafond atteint ne se découvrait que le
     * jour où quelqu'un signalait n'avoir jamais reçu son lien de réinitialisation.</p>
     */
    private void dispatch(String to, String subject, String bodyHtml, Audience audience, MailKind kind) {
        try {
            MailTemplate.Rendered mail = mailTemplate.render(subject, bodyHtml, audience);
            mailClient.send(to, subject, mail.html(), mail.text(),
                    mailTemplate.replyTo(), mailTemplate.listUnsubscribe(audience));
            mailLog.record(to, subject, kind, audience, null);
        } catch (RuntimeException ex) {
            mailLog.record(to, subject, kind, audience, ex.getMessage());
            // Idempotence/robustesse : un échec d'envoi ne casse pas l'action métier. Mais il ne
            // doit plus être silencieux : un quota Resend épuisé fait échouer *tous* les envois,
            // y compris les réinitialisations de mot de passe et les invitations. Sans remontée,
            // le coach voit « e-mail envoyé », rien n'arrive, et personne n'est prévenu.
            log.error("Échec d'envoi d'e-mail à {} (sujet « {} ») : {}", to, subject, ex.getMessage());
            io.sentry.Sentry.captureException(ex);
        }
    }

    /** Bouton d'action du gabarit (table stylée inline, cible ≥ 44 px). */
    private String cta(String label, String url) {
        return mailTemplate.button(label, url);
    }

    /** Échappe le HTML en gardant les accents littéraux (le gabarit est déclaré en UTF-8). */
    private String esc(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value, "UTF-8");
    }
}
