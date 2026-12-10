package com.coachrun.service;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/** Signature du webhook de réception, et lecture d'un e-mail reçu (adresse, citation, HTML). */
class InboundMailParsingTest {

    private static final byte[] KEY = "cle-de-test-du-webhook-32-octets".getBytes(StandardCharsets.UTF_8);
    private static final String SECRET = "whsec_" + Base64.getEncoder().encodeToString(KEY);

    @Test
    void aValidRecentSignatureIsAcceptedAndAnythingElseRefused() throws Exception {
        Instant now = Instant.parse("2026-12-10T18:00:00Z");
        String ts = String.valueOf(now.getEpochSecond());
        String body = "{\"type\":\"email.received\"}";
        String sig = "v1," + sign("msg_1." + ts + "." + body);

        assertThat(InboundMailService.verify(SECRET, "msg_1", ts, sig, body, now)).isTrue();
        assertThat(InboundMailService.verify(SECRET, "msg_1", ts, "v1,abc " + sig, body, now))
                .as("plusieurs signatures, dont la bonne").isTrue();
        assertThat(InboundMailService.verify(SECRET, "msg_1", ts, sig, body + " ", now)).as("corps modifié").isFalse();
        assertThat(InboundMailService.verify(SECRET, "msg_2", ts, sig, body, now)).as("autre identifiant").isFalse();
        assertThat(InboundMailService.verify(SECRET, "msg_1", ts, sig, body, now.plusSeconds(600)))
                .as("rejoué dix minutes plus tard").isFalse();
        assertThat(InboundMailService.verify(SECRET, "msg_1", ts, null, body, now)).isFalse();
    }

    @Test
    void theReplyIsSeparatedFromTheQuotedThread() {
        String[] fr = AdminInboxService.splitQuoted("""
                Merci Anne, ça marche pour jeudi !

                Marie

                Le jeu. 10 déc. 2026 à 18:00, Darilab <r-abc@in.darilab.app> a écrit :
                > Bonjour Marie,
                > On peut s'appeler jeudi ?""");
        assertThat(fr[0]).isEqualTo("Merci Anne, ça marche pour jeudi !\n\nMarie");
        assertThat(fr[1]).startsWith("Le jeu. 10 déc.");

        String[] en = AdminInboxService.splitQuoted("Sounds good.\n\nOn Thu, Dec 10, 2026 at 6:00 PM Darilab <x@y.z> wrote:\n> Hi");
        assertThat(en[0]).isEqualTo("Sounds good.");

        String[] outlook = AdminInboxService.splitQuoted("Ok pour moi.\n\nDe : Darilab <contact@darilab.app>\nEnvoyé : jeudi 10 décembre\nObjet : Bienvenue");
        assertThat(outlook[0]).isEqualTo("Ok pour moi.");

        String[] none = AdminInboxService.splitQuoted("Juste un mot.");
        assertThat(none[0]).isEqualTo("Juste un mot.");
        assertThat(none[1]).isNull();
    }

    @Test
    void addressesAndHtmlAreReadSafely() {
        assertThat(AdminInboxService.normalizeEmail("Marie Dupont <Marie.Dupont@Club.FR>")).isEqualTo("marie.dupont@club.fr");
        assertThat(AdminInboxService.normalizeEmail("marie@club.fr")).isEqualTo("marie@club.fr");
        assertThat(AdminInboxService.normalizeEmail("pas une adresse")).isNull();
        assertThat(AdminInboxService.displayName("\"Marie Dupont\" <marie@club.fr>")).isEqualTo("Marie Dupont");
        assertThat(AdminInboxService.displayName("marie@club.fr")).isNull();

        String text = AdminInboxService.htmlToText(
                "<html><head><style>p{}</style></head><body><p>Bonjour&nbsp;Anne,</p><div>À bientôt<br>Marie</div>"
                        + "<script>alert(1)</script></body></html>");
        assertThat(text).isEqualTo("Bonjour Anne,\nÀ bientôt\nMarie");

        assertThat(AdminInboxService.TOKEN_ADDRESS.matcher("Darilab <r-abcdefghij0123456789wxyz@in.darilab.app>").find()).isTrue();
    }

    private static String sign(String content) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(KEY, "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
    }
}
