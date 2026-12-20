package de.tum.cit.aet.artemis.core.web.open;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PublicSecurityTxtResourceTest {

    private static final Instant NOW = Instant.parse("2026-12-19T20:15:30.123Z");

    @Test
    void buildSecurityTxt_turnsAnEmailIntoAMailtoContactAndExpiresBelowOneYear() {
        var resource = new PublicSecurityTxtResource("security@example.org", "https://artemis.example.org");

        assertThat(resource.buildSecurityTxt(NOW)).isEqualTo("""
                Contact: mailto:security@example.org
                Expires: 2027-06-17T20:15:30Z
                Preferred-Languages: en, de
                Canonical: https://artemis.example.org/.well-known/security.txt
                """);
    }

    @Test
    void buildSecurityTxt_keepsAContactThatAlreadyHasAScheme() {
        assertThat(new PublicSecurityTxtResource("https://example.org/report", "https://artemis.example.org").buildSecurityTxt(NOW))
                .contains("Contact: https://example.org/report\n");
        assertThat(new PublicSecurityTxtResource("MAILTO:security@example.org", "https://artemis.example.org").buildSecurityTxt(NOW))
                .contains("Contact: MAILTO:security@example.org\n");
    }

    @Test
    void buildSecurityTxt_percentEncodesTheCharactersThatEndTheMailboxOfARawEmail() {
        assertThat(new PublicSecurityTxtResource("security#reports@example.org", "").buildSecurityTxt(NOW)).contains("Contact: mailto:security%23reports@example.org\n");
        assertThat(new PublicSecurityTxtResource("a?b%c d@example.org", "").buildSecurityTxt(NOW)).contains("Contact: mailto:a%3Fb%25c%20d@example.org\n");
        assertThat(new PublicSecurityTxtResource("s\u00fc@example.org", "").buildSecurityTxt(NOW)).contains("Contact: mailto:s%C3%BC@example.org\n");
    }

    @Test
    void buildSecurityTxt_leavesOutTheCanonicalLocationUnlessTheServerUsesHttps() {
        assertThat(new PublicSecurityTxtResource("security@example.org", "http://localhost:8080").buildSecurityTxt(NOW)).doesNotContain("Canonical");
        assertThat(new PublicSecurityTxtResource("security@example.org", "").buildSecurityTxt(NOW)).doesNotContain("Canonical");
        assertThat(new PublicSecurityTxtResource("security@example.org", "https://artemis.example.org/").buildSecurityTxt(NOW))
                .contains("Canonical: https://artemis.example.org/.well-known/security.txt\n");
    }

    @Test
    void getSecurityTxt_isNotFoundWithoutAContact() {
        assertThat(new PublicSecurityTxtResource("", "https://artemis.example.org").getSecurityTxt().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(new PublicSecurityTxtResource("   ", "https://artemis.example.org").getSecurityTxt().getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
