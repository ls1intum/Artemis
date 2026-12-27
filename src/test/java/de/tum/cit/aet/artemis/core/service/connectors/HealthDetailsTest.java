package de.tum.cit.aet.artemis.core.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

class HealthDetailsTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void readsTheVersionOfAnExternalHealthResponse() {
        assertThat(HealthDetails.versionFromJson(mapper, "{\"status\":\"ok\",\"version\":\"2.4.1\",\"modules\":{}}")).contains("2.4.1");
    }

    @Test
    void readsTheVersionNumberOfHermes() {
        assertThat(HealthDetails.versionFromJson(mapper, "{\"isApnsConnected\":true,\"versionNumber\":\"1.2.3\"}")).contains("1.2.3");
    }

    @Test
    void aResponseWithoutVersionOrNotJsonHasNoVersionAndDoesNotThrow() {
        assertThat(HealthDetails.versionFromJson(mapper, "{\"status\":\"ok\"}")).isEmpty();
        assertThat(HealthDetails.versionFromJson(mapper, "OK")).isEmpty();
        assertThat(HealthDetails.versionFromJson(mapper, "[1,2]")).isEmpty();
        assertThat(HealthDetails.versionFromJson(mapper, "null")).isEmpty();
        assertThat(HealthDetails.versionFromJson(mapper, "")).isEmpty();
        assertThat(HealthDetails.versionFromJson(mapper, null)).isEmpty();
    }

    @Test
    void aNumericVersionIsAccepted() {
        assertThat(HealthDetails.versionFromJson(mapper, "{\"version\":3}")).contains("3");
    }

    @Test
    void aBlankOrImplausiblyLongVersionIsDropped() {
        assertThat(HealthDetails.sanitizeVersion("  ")).isEmpty();
        assertThat(HealthDetails.sanitizeVersion("x".repeat(65))).isEmpty();
        assertThat(HealthDetails.sanitizeVersion(" 1.0 ")).contains("1.0");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            https://user:secret@athena.example.org:8443/api?token=abc#fragment | https://athena.example.org:8443/api
            jdbc:postgresql://user:secret@db.example.org:5432/artemis | jdbc:postgresql://db.example.org:5432/artemis
            jdbc:postgresql://db.example.org:5432/artemis?user=artemis&password=secret | jdbc:postgresql://db.example.org:5432/artemis
            jdbc:mysql://h:3306/db?useSSL=false | jdbc:mysql://h:3306/db
            jdbc:sqlserver://h:1433;databaseName=db;password=x | jdbc:sqlserver://h:1433
            redis://:secret@redis.example.org:6379 | redis://redis.example.org:6379
            user:secret@smtp.example.org:587 | smtp.example.org:587
            smtp.example.org:587 | smtp.example.org:587
            http://localhost:8080 | http://localhost:8080
            https://host?token=abc | https://host
            """)
    void anAddressIsShownWithoutCredentialsAndParameters(String configured, String shown) {
        assertThat(HealthDetails.displayUrl(configured)).isEqualTo(shown);
    }

    @ParameterizedTest
    @ValueSource(strings = { "jdbc:oracle:thin:scott/tiger@//db.example.org:1521/artemis", "https://host/path@somewhere", "?token=abc", "https://user:pa;ss@host/api",
            "https://host?token=prefix@suffix", "jdbc:mysql://(host=db,user=u,password=p)/x", "https://user:pa?ss@host/api", "https://user:pa#ss@host/api",
            "https://user:p/a?b@host", "https://host/api?token=a@b#c", "jdbc:sqlserver://h:1433;databaseName=db;password=p@ss" })
    void anAddressWithASecretThatIsNotRecognizedIsNotShownAtAll(String configured) {
        assertThat(HealthDetails.displayUrl(configured)).isNull();
    }

    @Test
    void aMissingAddressHasNothingToShow() {
        assertThat(HealthDetails.displayUrl(null)).isNull();
        assertThat(HealthDetails.displayUrl("  ")).isNull();
    }

    @Test
    void secretsInAMessageAreRemoved() {
        assertThat(HealthDetails.redactSecrets("failed for https://user:pw@host:8080/x?password=abc;token=def")).isEqualTo("failed for https://host:8080/x?password=***;token=***");
        assertThat(HealthDetails.redactSecrets("connection refused")).isEqualTo("connection refused");
    }

    @Test
    void aQueryValueWithAnAtSignIsMaskedAndKeepsTheHost() {
        assertThat(HealthDetails.redactSecrets("GET https://host?token=prefix@suffix failed")).isEqualTo("GET https://*** failed");
        assertThat(HealthDetails.redactSecrets("GET https://host/p?x=1&token=a@b")).isEqualTo("GET https://host/p?x=1&token=***");
    }

    @Test
    void aPasswordWithAQueryCharacterIsRemovedFromAMessage() {
        assertThat(HealthDetails.redactSecrets("failed for https://user:pa?ss@host/api")).isEqualTo("failed for https://***/api");
        assertThat(HealthDetails.redactSecrets("failed for https://user:pa#ss@host/api")).isEqualTo("failed for https://***/api");
        assertThat(HealthDetails.redactSecrets("failed for https://user:pa?key=abc@host/api")).isEqualTo("failed for https://***/api");
        assertThat(HealthDetails.redactSecrets("failed for https://host:8080?token=a@b")).isEqualTo("failed for https://***");
        assertThat(HealthDetails.redactSecrets("failed for https://user:p&w;x@host/api")).isEqualTo("failed for https://***/api");
        assertThat(HealthDetails.redactSecrets("failed for https://user:p&w@host/api")).isEqualTo("failed for https://host/api");
        assertThat(HealthDetails.redactSecrets("failed for jdbc:sqlserver://db:1433;password=a@b")).isEqualTo("failed for jdbc:sqlserver://***");
    }

    @Test
    void aVeryLongTextIsCutInsteadOfBeingSearchedForSecretsForever() {
        String text = "https://" + "a?".repeat(100_000);

        assertThat(HealthDetails.redactSecrets(text).length()).isLessThanOrEqualTo(4096);
    }

    @Test
    void aCutInsideAnAddressDoesNotLeaveAPartOfTheUserInfo() {
        String address = "https://user:secretpassword@host/api";
        String text = "x ".repeat(2000) + "y".repeat(4096 - 4000 - "https://user:secre".length()) + address;

        String redacted = HealthDetails.redactSecrets(text);

        assertThat(redacted).doesNotContain("secre").doesNotContain("user:");
        assertThat(redacted.length()).isLessThanOrEqualTo(4096);
    }

    @Test
    void aPasswordWithAnApostropheIsRemovedFromAMessage() {
        assertThat(HealthDetails.redactSecrets("failed for https://user:pa'ss@host/api")).isEqualTo("failed for https://host/api");
        assertThat(HealthDetails.redactSecrets("failed for https://us'er@host/api")).isEqualTo("failed for https://host/api");
    }

    @Test
    void anUnclosedQuoteMasksTheRestOfTheText() {
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token='abc def ghi")).isEqualTo("GET https://m/api?token=***");
        String longText = "x ".repeat(2040) + "https://m/api?token='abc def ghi jkl";
        assertThat(HealthDetails.redactSecrets(longText)).doesNotContain("abc").doesNotContain("def");
    }

    @Test
    void parametersInAFragmentAndKeyValueCredentialsInAMessageAreMasked() {
        assertThat(HealthDetails.redactSecrets("GET https://m/api#token=abc")).isEqualTo("GET https://m/api#token=***");
        assertThat(HealthDetails.redactSecrets("failed for jdbc:mysql://(host=db,user=u,password=abc)/x")).doesNotContain("abc");
    }

    @Test
    void parametersWhoseNameSaysSecretAreMasked() {
        assertThat(HealthDetails.redactSecrets("GET https://m/api?client_secret=abc&X-Amz-Signature=def&apikey=ghi&page=2"))
                .isEqualTo("GET https://m/api?client_secret=***&X-Amz-Signature=***&apikey=***&page=2");
    }

    @Test
    void parametersWithBracketsOrEncodedCharactersInTheirNameAreMasked() {
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token[]=abc&page=2")).isEqualTo("GET https://m/api?token[]=***&page=2");
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token%5B%5D=abc&page=2")).isEqualTo("GET https://m/api?token%5B%5D=***&page=2");
    }

    @Test
    void quotedAndOddSecretValuesAreRemovedCompletely() {
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token='abc def'&x=1")).isEqualTo("GET https://m/api?token=***&x=1");
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token=\"abc\"")).isEqualTo("GET https://m/api?token=***");
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token=abc'def")).isEqualTo("GET https://m/api?token=***");
        assertThat(HealthDetails.redactSecrets("GET https://m/api?token='unterminated")).isEqualTo("GET https://m/api?token=***");
    }
}
