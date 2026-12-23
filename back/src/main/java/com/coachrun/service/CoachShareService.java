package com.coachrun.service;

import com.coachrun.dto.response.PublicCoachDetailResponse;
import com.coachrun.dto.response.SignatureSessionResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Ce qu'un lien de coach montre quand on le colle dans WhatsApp, un SMS ou Instagram.
 *
 * <h2>Pourquoi le serveur s'en charge</h2>
 *
 * <p>La page {@code /coachs/<slug>} pose bien ses balises d'aperçu, mais depuis Angular, dans le
 * navigateur. Les robots de prévisualisation (WhatsApp, iMessage, LinkedIn, Facebook) ne
 * l'exécutent pas : ils lisent le {@code index.html} brut, et tout lien de coach partagé
 * s'affichait comme la page d'accueil. Le lien court {@code /c/<slug>} est donc servi ici : une
 * page minuscule qui porte les balises du coach, puis renvoie le visiteur humain vers sa fiche.</p>
 *
 * <h2>L'image de partage</h2>
 *
 * <p>Dessinée à la volée plutôt que stockée : elle suit la fiche (photo, titre, spécialités) sans
 * qu'aucun geste ne l'invalide, et son coût — quelques millisecondes — est absorbé par le cache
 * des robots, qui ne la redemandent pas à chaque affichage.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CoachShareService {

    /** Format des aperçus de liens (Open Graph). */
    public static final int CARD_W = 1200;
    public static final int CARD_H = 630;
    /** Format story (Instagram, WhatsApp) : à télécharger et publier tel quel. */
    public static final int STORY_W = 1080;
    public static final int STORY_H = 1920;

    private static final Color PRIMARY = new Color(0x0e6e78);
    private static final Color NIGHT = new Color(0x0a1518);
    private static final Color NIGHT_2 = new Color(0x0f2125);
    private static final Color NIGHT_INK = new Color(0xf1f5f4);
    private static final Color NIGHT_INK_2 = new Color(0x9fb0b2);

    /** Intensités 1 à 5 (l'indice 0 ne sert pas) : mêmes couleurs et hauteurs que la page. */
    private static final Color[] ZONES = {null, new Color(0xaeb9cc), new Color(0x18b377),
            new Color(0xf5cd3d), new Color(0xe0701c), new Color(0xa8231c)};
    private static final double[] LEVEL_HEIGHT = {0, 0.28, 0.45, 0.62, 0.8, 1};

    private static final Font TITLE = load("darilab-titre.ttf");
    private static final Font TEXT = load("darilab-texte.ttf");

    private final CoachDirectoryService directory;
    private final CoachPhotoService photoService;

    @Value("${app.frontend-url}")
    private String frontendUrl;

    /** Adresse courte et partageable d'une fiche. */
    public String shortLink(String slug) {
        return base() + "/c/" + slug;
    }

    /**
     * La page d'aperçu : les balises du coach, et un renvoi immédiat vers sa fiche.
     *
     * <p>Le renvoi passe par {@code meta refresh}, pas par un script : la politique de sécurité du
     * site n'autorise aucun script en ligne, et les robots ignorent l'un comme l'autre.</p>
     *
     * <p>{@code via=lien} : le visiteur vient du lien de ce coach, la page ne lui propose pas d'aller
     * voir les autres.</p>
     */
    public String previewHtml(String slug) {
        PublicCoachDetailResponse c = directory.bySlug(slug);
        String target = base() + "/coachs/" + c.slug();
        String title = c.name() + ", coach sur Darilab";
        String description = description(c);
        String image = base() + "/api/public/share/coach/" + c.slug() + "/card.png";
        return """
                <!doctype html>
                <html lang="fr">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%1$s</title>
                <meta name="description" content="%2$s">
                <meta property="og:type" content="profile">
                <meta property="og:site_name" content="Darilab">
                <meta property="og:locale" content="fr_FR">
                <meta property="og:title" content="%1$s">
                <meta property="og:description" content="%2$s">
                <meta property="og:url" content="%3$s">
                <meta property="og:image" content="%4$s">
                <meta property="og:image:width" content="%5$d">
                <meta property="og:image:height" content="%6$d">
                <meta property="og:image:alt" content="%7$s">
                <meta name="twitter:card" content="summary_large_image">
                <meta name="twitter:title" content="%1$s">
                <meta name="twitter:description" content="%2$s">
                <meta name="twitter:image" content="%4$s">
                <link rel="canonical" href="%8$s">
                <meta http-equiv="refresh" content="0; url=%8$s?via=lien">
                </head>
                <body>
                <p><a href="%8$s?via=lien">Voir la fiche de %7$s sur Darilab</a></p>
                </body>
                </html>
                """.formatted(esc(title), esc(description), esc(shortLink(c.slug())), esc(image),
                CARD_W, CARD_H, esc(c.name()), esc(target));
    }

    /**
     * L'aperçu d'un lien d'invitation (/j/&lt;jeton&gt;) : ce que WhatsApp ou le SMS affiche sous le
     * lien. La carte du coach quand sa fiche est publiée, l'image de la marque sinon.
     */
    public String invitePreviewHtml(com.coachrun.dto.response.InvitePreviewResponse p, String token) {
        String target = base() + "/rejoindre/" + token;
        String title = p.independentCoach() || !p.clubMembership()
                ? p.coachName() + " vous invite sur Darilab"
                : p.clubName() + " vous invite sur Darilab";
        String description = p.valid()
                ? (p.directEntry() ? "Créez votre compte et rejoignez " : "Demandez à rejoindre ")
                        + (p.clubMembership() ? p.clubName() : p.coachName())
                        + (p.groupName() != null ? " (groupe " + p.groupName() + ")" : "")
                        + " : calendrier, séances et suivi au même endroit."
                : p.reason();
        String image = p.coachSlug() != null
                ? base() + "/api/public/share/coach/" + p.coachSlug() + "/card.png"
                : base() + "/assets/og-image.png";
        return """
                <!doctype html>
                <html lang="fr">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%1$s</title>
                <meta name="description" content="%2$s">
                <meta name="robots" content="noindex">
                <meta property="og:type" content="website">
                <meta property="og:site_name" content="Darilab">
                <meta property="og:locale" content="fr_FR">
                <meta property="og:title" content="%1$s">
                <meta property="og:description" content="%2$s">
                <meta property="og:image" content="%3$s">
                <meta name="twitter:card" content="summary_large_image">
                <meta name="twitter:title" content="%1$s">
                <meta name="twitter:description" content="%2$s">
                <meta name="twitter:image" content="%3$s">
                <meta http-equiv="refresh" content="0; url=%4$s">
                </head>
                <body>
                <p><a href="%4$s">Ouvrir l'invitation</a></p>
                </body>
                </html>
                """.formatted(esc(title), esc(description), esc(image), esc(target));
    }

    /** Une ligne lisible : titre, puis ville et spécialités, ce qu'un athlète cherche d'abord. */
    static String description(PublicCoachDetailResponse c) {
        List<String> parts = new ArrayList<>();
        if (StringUtils.hasText(c.headline())) {
            parts.add(c.headline().trim());
        }
        if (StringUtils.hasText(c.city())) {
            parts.add(c.city().trim());
        }
        if (c.specialtyLabels() != null && !c.specialtyLabels().isEmpty()) {
            parts.add(String.join(", ", c.specialtyLabels().subList(0, Math.min(3, c.specialtyLabels().size()))));
        }
        String text = parts.isEmpty() ? "Coach course à pied et préparation physique." : String.join(" · ", parts);
        return text + " Demandez-lui de vous accompagner sur Darilab.";
    }

    /**
     * L'image d'aperçu, 1200 × 630 : le nom du coach, et la silhouette de sa séance sur toute la
     * largeur. La même forme que la page qu'ouvre le lien.
     */
    public byte[] card(String slug) {
        PublicCoachDetailResponse c = directory.bySlug(slug);
        BufferedImage img = new BufferedImage(CARD_W, CARD_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(img);
        try {
            g.setColor(NIGHT);
            g.fillRect(0, 0, CARD_W, CARD_H);
            drawBrand(g, 64, 48, 44);

            BufferedImage photo = loadPhoto(c);
            int photoSize = 170;
            int maxW = CARD_W - 128 - (photo == null ? 0 : photoSize + 40);
            if (photo != null) {
                drawPhoto(g, photo, CARD_W - 64 - photoSize, 48, photoSize);
            }
            SignatureSessionResponse session = c.signatureSession();
            int nameSize = session == null ? 124 : 104;
            int y = session == null ? 270 : 206;
            g.setColor(NIGHT_INK);
            y = drawWrapped(g, c.name(), title(fitting(g, c.name(), nameSize, maxW)), 60, y, maxW, 1, 0);
            g.setColor(NIGHT_INK_2);
            String line = headline(c);
            if (!line.isEmpty()) {
                y = drawWrapped(g, line, text(34), 64, y + 58, CARD_W - 128, session == null ? 3 : 1, 46);
            }
            if (session == null) {
                g.setColor(PRIMARY);
                g.fillRect(0, CARD_H - 28, CARD_W, 28);
            } else {
                g.setColor(NIGHT_INK);
                drawWrapped(g, session.name(), title(36), 64, CARD_H - 268, CARD_W - 128, 1, 0);
                drawProfile(g, session, CARD_W, CARD_H - 48, 190, 6);
                g.setColor(NIGHT_2);
                g.fillRect(0, CARD_H - 48, CARD_W, 48);
                g.setColor(NIGHT_INK_2);
                g.setFont(text(24));
                g.drawString(host() + "/c/" + c.slug(), 64, CARD_H - 16);
            }
        } finally {
            g.dispose();
        }
        return png(img);
    }

    /**
     * Le format story, 1080 × 1920, à publier tel quel. Haut et bas restent sans texte utile : les
     * boutons d'Instagram et de WhatsApp les recouvrent.
     */
    public byte[] story(String slug) {
        PublicCoachDetailResponse c = directory.bySlug(slug);
        BufferedImage img = new BufferedImage(STORY_W, STORY_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(img);
        try {
            g.setColor(NIGHT);
            g.fillRect(0, 0, STORY_W, STORY_H);
            int x = 80;
            int maxW = STORY_W - 2 * x;
            drawBrand(g, x, 250, 60);

            BufferedImage photo = loadPhoto(c);
            if (photo != null) {
                drawPhoto(g, photo, STORY_W - x - 200, 230, 200);
            }
            g.setColor(NIGHT_INK);
            // Prénom puis nom, l'un sous l'autre : c'est la couverture de la page.
            String longest = java.util.Arrays.stream(c.name().trim().split("\\s+"))
                    .max(java.util.Comparator.comparingInt(String::length)).orElse(c.name());
            int size = fitting(g, longest, 168, maxW);
            int y = drawWrapped(g, c.name(), title(size), x - 6, 400 + size, maxW, 3, (int) (size * 0.94));
            g.setColor(NIGHT_INK_2);
            String line = headline(c);
            if (!line.isEmpty()) {
                y = drawWrapped(g, line, text(44), x, y + 84, maxW, 3, 58);
            }

            SignatureSessionResponse session = c.signatureSession();
            int ground = STORY_H - 340;
            if (session != null) {
                drawProfile(g, session, STORY_W, ground, 400, 7);
                g.setColor(NIGHT_INK);
                drawWrapped(g, session.name(), title(56), x, ground - 460, maxW, 1, 0);
                g.setColor(NIGHT_INK_2);
                g.setFont(text(38));
                g.drawString("Sa séance signature", x, ground - 532);
            }
            g.setColor(PRIMARY);
            g.fillRect(0, ground, STORY_W, STORY_H - ground);
            g.setColor(Color.WHITE);
            String link = host() + "/c/" + c.slug();
            drawWrapped(g, link, title(fitting(g, link, 50, maxW)), x, ground + 100, maxW, 1, 0);
        } finally {
            g.dispose();
        }
        return png(img);
    }

    // ---------------------------------------------------------------- dessin

    /** « Coach route, du premier 10 km au marathon » ; à défaut, ville et spécialités. */
    private static String headline(PublicCoachDetailResponse c) {
        if (StringUtils.hasText(c.headline())) {
            return c.headline().trim();
        }
        List<String> parts = new ArrayList<>();
        if (c.specialtyLabels() != null) {
            c.specialtyLabels().stream().limit(2).forEach(parts::add);
        }
        if (StringUtils.hasText(c.city())) {
            parts.add(c.city().trim());
        }
        return String.join(", ", parts);
    }

    /** La silhouette, posée au sol sur toute la largeur : largeur = durée, hauteur = intensité. */
    private static void drawProfile(Graphics2D g, SignatureSessionResponse session, int width, int ground,
                                    int height, int gap) {
        List<SignatureSessionResponse.Segment> segments = session.segments();
        double usable = width - (double) gap * (segments.size() - 1);
        double x = 0;
        for (SignatureSessionResponse.Segment s : segments) {
            double w = Math.max(3, usable * s.durationS() / session.durationS());
            double h = height * LEVEL_HEIGHT[s.level()];
            g.setColor(ZONES[s.level()]);
            // Arrondi en haut seulement : le bas est coupé par le sol.
            java.awt.geom.Area bar = new java.awt.geom.Area(
                    new RoundRectangle2D.Double(x, ground - h, w, h + 12, 12, 12));
            bar.intersect(new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(x, ground - h, w, h)));
            g.fill(bar);
            x += w + gap;
        }
    }

    /** Le logo et le nom de la marque. Mêmes tracés que {@code LogoComponent}, sur une grille de 1024. */
    private static void drawBrand(Graphics2D g, int x, int y, int size) {
        java.awt.geom.AffineTransform old = g.getTransform();
        g.translate(x, y);
        g.scale(size / 1024.0, size / 1024.0);
        g.setColor(PRIMARY);
        g.fill(new RoundRectangle2D.Double(0, 0, 1024, 1024, 464, 464));
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(76, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
        path.moveTo(250, 720);
        path.curveTo(420, 700, 540, 580, 770, 360);
        g.draw(path);
        Ellipse2D dot = new Ellipse2D.Double(788 - 86, 338 - 86, 172, 172);
        g.setColor(new Color(0x16c47f));
        g.fill(dot);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(22));
        g.draw(dot);
        g.setTransform(old);
        g.setColor(NIGHT_INK_2);
        g.setFont(title(Math.round(size * 0.62f)));
        g.drawString("Darilab", x + size + size / 3, y + Math.round(size * 0.72f));
    }

    private static Graphics2D graphics(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        return g;
    }

    private static void drawPhoto(Graphics2D g, BufferedImage photo, int x, int y, int size) {
        java.awt.Shape old = g.getClip();
        g.setClip(new Ellipse2D.Double(x, y, size, size));
        double scale = Math.max((double) size / photo.getWidth(), (double) size / photo.getHeight());
        int w = (int) Math.round(photo.getWidth() * scale);
        int h = (int) Math.round(photo.getHeight() * scale);
        g.drawImage(photo, x + (size - w) / 2, y + (size - h) / 2, w, h, null);
        g.setClip(old);
    }

    private BufferedImage loadPhoto(PublicCoachDetailResponse c) {
        if (!StringUtils.hasText(c.photoUrl())) {
            return null;
        }
        try {
            UUID id = UUID.fromString(c.photoUrl().substring(c.photoUrl().lastIndexOf('/') + 1));
            return ImageIO.read(new ByteArrayInputStream(photoService.require(id).getData()));
        } catch (IOException | RuntimeException e) {
            // Une photo illisible ne doit pas priver le coach de son aperçu : les initiales suffisent.
            log.warn("Photo illisible pour l'aperçu de {} : {}", c.slug(), e.getMessage());
            return null;
        }
    }

    /** Écrit un texte sur au plus {@code maxLines} lignes, et rend la ligne de base de la dernière. */
    private static int drawWrapped(Graphics2D g, String text, Font font, int x, int y, int maxW,
                                   int maxLines, int lineHeight) {
        g.setFont(font);
        List<String> lines = wrap(g.getFontMetrics(), text, maxW, maxLines);
        for (String line : lines) {
            g.drawString(line, x, y);
            y += lineHeight;
        }
        return y - lineHeight;
    }

    static List<String> wrap(FontMetrics fm, String text, int maxW, int maxLines) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (fm.stringWidth(candidate) <= maxW || line.isEmpty()) {
                line = new StringBuilder(candidate);
            } else {
                lines.add(line.toString());
                line = new StringBuilder(word);
            }
        }
        if (!line.isEmpty()) {
            lines.add(line.toString());
        }
        if (lines.size() > maxLines) {
            List<String> kept = new ArrayList<>(lines.subList(0, maxLines));
            String last = kept.get(maxLines - 1);
            while (!last.isEmpty() && fm.stringWidth(last + "…") > maxW) {
                last = last.substring(0, last.length() - 1);
            }
            kept.set(maxLines - 1, last.stripTrailing() + "…");
            return kept;
        }
        return lines;
    }

    /** La plus grande taille, en partant de {@code max}, où le texte tient sur une ligne. */
    private static int fitting(Graphics2D g, String text, int max, int maxW) {
        int size = max;
        while (size > 28 && g.getFontMetrics(title(size)).stringWidth(text) > maxW) {
            size -= 4;
        }
        return size;
    }

    private static Font title(int size) {
        return TITLE.deriveFont((float) size);
    }

    private static Font text(int size) {
        return TEXT.deriveFont((float) size);
    }

    /** Les polices du site, embarquées : le serveur n'a que DejaVu, qui ne ressemble à rien d'ici. */
    private static Font load(String file) {
        try (java.io.InputStream in = CoachShareService.class.getResourceAsStream("/fonts/" + file)) {
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (Exception e) {
            log.error("Police {} illisible : les images de partage prennent celle du système", file, e);
            return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        }
    }

    private static byte[] png(BufferedImage img) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String base() {
        return frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    }

    /** Le domaine sans le protocole, tel qu'on l'écrit sur une affiche. */
    private String host() {
        return base().replaceFirst("^https?://", "");
    }

    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s == null ? "" : s, "UTF-8");
    }
}
