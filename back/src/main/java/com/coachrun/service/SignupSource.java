package com.coachrun.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Origine d'une inscription : d'où venait la personne la première fois qu'elle a ouvert le site.
 *
 * <p>Le front note ce premier contact (campagne {@code utm_source}, site d'où vient le lien, page
 * d'arrivée, essai ouvert) et le joint à l'inscription dans l'en-tête {@code X-Signup-Source},
 * sous la forme d'une petite chaîne de requête ({@code trial=1&ref=google.com&landing=/coachs}).
 * Rien n'est stocké côté visiteur au-delà de ce navigateur, et rien n'est envoyé ailleurs.</p>
 *
 * <p>Le classement en catégories se fait ici, pour pouvoir l'affiner sans redéployer le front.
 * Ce que le serveur sait mieux que le front l'emporte : une invitation reste une invitation.</p>
 */
public record SignupSource(String source, String detail) {

    public static final String HEADER = "X-Signup-Source";

    public static final String DIRECTORY = "annuaire";
    public static final String INVITATION = "invitation";
    public static final String TRIAL = "essai";
    public static final String SEARCH = "recherche";
    public static final String SOCIAL = "reseaux";
    public static final String LINK = "lien";
    public static final String CAMPAIGN = "campagne";
    public static final String HOME = "accueil";
    public static final String ADMIN = "admin";

    private static final Set<String> SEARCH_HOSTS = Set.of("google", "bing", "duckduckgo", "qwant", "ecosia",
            "yahoo", "startpage", "brave", "lilo");
    private static final Set<String> SOCIAL_HOSTS = Set.of("facebook", "instagram", "linkedin", "t.co", "twitter",
            "x.com", "strava", "whatsapp", "messenger", "youtube", "tiktok", "threads", "reddit", "lnkd.in");

    /** L'origine annoncée par la requête en cours, ou « accueil » quand le front ne dit rien. */
    public static SignupSource fromCurrentRequest() {
        String raw = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpServletRequest request = attrs.getRequest();
            raw = request.getHeader(HEADER);
        }
        return parse(raw);
    }

    /** Une origine imposée par le parcours (invitation, annuaire), avec le détail du front s'il y en a un. */
    public static SignupSource forced(String source) {
        SignupSource s = fromCurrentRequest();
        return new SignupSource(source, s.detail());
    }

    static SignupSource parse(String raw) {
        Map<String, String> p = new HashMap<>();
        if (raw != null && raw.length() <= 600) {
            for (String pair : raw.split("&")) {
                int i = pair.indexOf('=');
                if (i > 0) {
                    p.put(pair.substring(0, i), URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
                }
            }
        }
        String utm = clean(p.get("utm"));
        String ref = clean(p.get("ref"));
        String landing = clean(p.get("landing"));
        if ("1".equals(p.get("trial"))) {
            return new SignupSource(TRIAL, cut(firstOf(utm, ref, landing)));
        }
        if (utm != null) {
            return new SignupSource(CAMPAIGN, cut(utm));
        }
        if (ref != null) {
            String host = ref.toLowerCase(Locale.ROOT);
            if (SEARCH_HOSTS.stream().anyMatch(host::contains)) {
                return new SignupSource(SEARCH, cut(host));
            }
            if (SOCIAL_HOSTS.stream().anyMatch(host::contains)) {
                return new SignupSource(SOCIAL, cut(host));
            }
            return new SignupSource(LINK, cut(host));
        }
        if (landing != null && (landing.startsWith("/coachs") || landing.startsWith("/c/"))) {
            return new SignupSource(DIRECTORY, cut(landing));
        }
        if (landing != null && (landing.startsWith("/rejoindre") || landing.startsWith("/j/")
                || landing.startsWith("/invitation") || landing.startsWith("/coach-invitation"))) {
            return new SignupSource(INVITATION, cut(landing));
        }
        return new SignupSource(HOME, cut(landing));
    }

    /** Libellé français d'une catégorie, pour l'écran d'administration. */
    public static String label(String source) {
        if (source == null) {
            return "Avant le suivi";
        }
        return switch (source) {
            case DIRECTORY -> "Annuaire des coachs";
            case INVITATION -> "Invitation";
            case TRIAL -> "Après un essai";
            case SEARCH -> "Moteur de recherche";
            case SOCIAL -> "Réseaux sociaux";
            case LINK -> "Lien partagé";
            case CAMPAIGN -> "Campagne";
            case HOME -> "Page d'accueil";
            case ADMIN -> "Créé par l'équipe";
            case "demande" -> "Demande de club validée";
            default -> source;
        };
    }

    private static String firstOf(String... values) {
        for (String v : values) {
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static String clean(String v) {
        if (v == null) {
            return null;
        }
        String t = v.replaceAll("[\\p{Cntrl}<>\"]", "").trim();
        return t.isEmpty() ? null : t;
    }

    private static String cut(String v) {
        return v == null ? null : v.length() > 160 ? v.substring(0, 160) : v;
    }
}
