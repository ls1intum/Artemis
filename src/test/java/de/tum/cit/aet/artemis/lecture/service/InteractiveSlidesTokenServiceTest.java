package de.tum.cit.aet.artemis.lecture.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.config.ArtemisProperties;
import de.tum.cit.aet.artemis.core.management.SecurityMetersService;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesTokenService.VerifiedAccess;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Unit tests for {@link InteractiveSlidesTokenService}: the token that is the only proof of access the sandboxed frame of interactive slides has.
 */
class InteractiveSlidesTokenServiceTest {

    private static final String BASE64_SECRET = "fd54a45s65fds737b9aafcb3412e07ed99b267f33413274720ddbb7f6c5e64e9f14075f2d7ed041592f0b7657baf8";

    private static final String VERSION = "4b6f0e0c-55f1-4a4e-9a0e-6f7c0f6d2b11";

    private static final Instant NOW = Instant.parse("2026-12-08T10:20:30Z");

    private TokenProvider tokenProvider;

    private InteractiveSlidesTokenService service;

    private static TokenProvider tokenProvider(String base64Secret) {
        ArtemisProperties properties = new ArtemisProperties();
        properties.getSecurity().getAuthentication().getJwt().setBase64Secret(base64Secret);
        properties.getSecurity().getAuthentication().getJwt().setTokenValidityInSeconds(60);
        properties.getSecurity().getAuthentication().getJwt().setTokenValidityInSecondsForRememberMe(600);
        TokenProvider provider = new TokenProvider(properties, new SecurityMetersService(new SimpleMeterRegistry()));
        provider.init();
        return provider;
    }

    @BeforeEach
    void setUp() {
        tokenProvider = tokenProvider(BASE64_SECRET);
        service = new InteractiveSlidesTokenService(tokenProvider);
    }

    @Test
    void verifiesATokenItIssued() {
        String token = service.issue(42, VERSION, NOW);

        VerifiedAccess access = service.verify(token, NOW).orElseThrow();

        assertThat(access.attachmentVideoUnitId()).isEqualTo(42);
        assertThat(access.version()).isEqualTo(VERSION);
    }

    @Test
    void aTokenIsValidForAtLeastTheMinimumAndAtMostOneHourMore() {
        // The expiry is rounded to a full hour, so the validity depends on where in the hour the token was issued.
        for (Instant issued : new Instant[] { Instant.parse("2026-12-08T10:00:00Z"), NOW, Instant.parse("2026-12-08T10:59:59Z") }) {
            String token = service.issue(42, VERSION, issued);
            Instant expires = service.verify(token, issued).orElseThrow().expires();

            Duration validity = Duration.between(issued, expires);
            assertThat(validity).isGreaterThan(Duration.ofHours(InteractiveSlidesTokenService.MINIMUM_VALIDITY_HOURS));
            assertThat(validity).isLessThanOrEqualTo(Duration.ofHours(InteractiveSlidesTokenService.MINIMUM_VALIDITY_HOURS + 1));
            assertThat(expires.getEpochSecond() % 3600).as("expiry is a full hour").isZero();
        }
    }

    @Test
    void theSameUserGetsTheSameTokenWithinOneHourSoTheBrowserCanCacheTheFiles() {
        String first = service.issue(42, VERSION, Instant.parse("2026-12-08T10:00:01Z"));
        String second = service.issue(42, VERSION, Instant.parse("2026-12-08T10:59:00Z"));
        String nextHour = service.issue(42, VERSION, Instant.parse("2026-12-08T11:00:01Z"));

        assertThat(second).isEqualTo(first);
        assertThat(nextHour).isNotEqualTo(first);
    }

    @Test
    void aTokenOfAnotherVersionOrUnitDiffers() {
        String token = service.issue(42, VERSION, NOW);

        assertThat(service.issue(42, "another-version", NOW)).isNotEqualTo(token);
        assertThat(service.issue(43, VERSION, NOW)).isNotEqualTo(token);
    }

    @Test
    void anExpiredTokenIsRefused() {
        String token = service.issue(42, VERSION, NOW);
        Instant expires = service.verify(token, NOW).orElseThrow().expires();

        assertThat(service.verify(token, expires.minusSeconds(1))).isPresent();
        assertThat(service.verify(token, expires.plusSeconds(1))).isEmpty();
    }

    @Test
    void aTokenSignedWithAnotherSecretIsRefused() {
        TokenProvider otherProvider = tokenProvider(
                Base64.getEncoder().encodeToString("another-secret-that-is-long-enough-for-hs512-signatures-0123456789012345".getBytes(StandardCharsets.UTF_8)));
        String foreign = new InteractiveSlidesTokenService(otherProvider).issue(42, VERSION, NOW);

        assertThat(service.verify(foreign, NOW)).isEmpty();
    }

    @Test
    void aTamperedPayloadIsRefused() {
        String[] parts = service.issue(42, VERSION, NOW).split("\\.");
        // The same header and signature with the payload of another unit.
        String otherPayload = service.issue(43, VERSION, NOW).split("\\.")[1];

        assertThat(service.verify(parts[0] + "." + otherPayload + "." + parts[2], NOW)).isEmpty();
    }

    @Test
    void aSessionTokenIsNotASlidesToken() {
        // The slides key is derived for this purpose alone, so a token signed with the key of the sessions does not verify here.
        SecretKey sessionKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(BASE64_SECRET));
        String sessionLikeToken = Jwts.builder().issuer(InteractiveSlidesTokenService.ISSUER).audience().add(InteractiveSlidesTokenService.AUDIENCE).and().subject("42")
                .claim(InteractiveSlidesTokenService.VERSION_CLAIM, VERSION).expiration(Date.from(NOW.plus(Duration.ofHours(3)))).signWith(sessionKey, Jwts.SIG.HS512).compact();

        assertThat(service.verify(sessionLikeToken, NOW)).isEmpty();
    }

    @Test
    void aTokenWithAnotherAudienceOrIssuerIsRefused() {
        SecretKey key = tokenProvider.deriveSigningKey(InteractiveSlidesTokenService.KEY_PURPOSE);
        String wrongAudience = Jwts.builder().issuer(InteractiveSlidesTokenService.ISSUER).audience().add("something-else").and().subject("42")
                .claim(InteractiveSlidesTokenService.VERSION_CLAIM, VERSION).expiration(Date.from(NOW.plus(Duration.ofHours(3)))).signWith(key, Jwts.SIG.HS512).compact();
        String wrongIssuer = Jwts.builder().issuer("someone").audience().add(InteractiveSlidesTokenService.AUDIENCE).and().subject("42")
                .claim(InteractiveSlidesTokenService.VERSION_CLAIM, VERSION).expiration(Date.from(NOW.plus(Duration.ofHours(3)))).signWith(key, Jwts.SIG.HS512).compact();

        assertThat(service.verify(wrongAudience, NOW)).isEmpty();
        assertThat(service.verify(wrongIssuer, NOW)).isEmpty();
    }

    @Test
    void aTokenWithoutVersionUserOrExpiryIsRefused() {
        SecretKey key = tokenProvider.deriveSigningKey(InteractiveSlidesTokenService.KEY_PURPOSE);
        var base = Jwts.builder().issuer(InteractiveSlidesTokenService.ISSUER).audience().add(InteractiveSlidesTokenService.AUDIENCE).and().subject("42");

        String noVersion = base.expiration(Date.from(NOW.plus(Duration.ofHours(3)))).signWith(key, Jwts.SIG.HS512).compact();
        String noExpiry = Jwts.builder().issuer(InteractiveSlidesTokenService.ISSUER).audience().add(InteractiveSlidesTokenService.AUDIENCE).and().subject("42")
                .claim(InteractiveSlidesTokenService.VERSION_CLAIM, VERSION).signWith(key, Jwts.SIG.HS512).compact();

        assertThat(service.verify(noVersion, NOW)).isEmpty();
        assertThat(service.verify(noExpiry, NOW)).isEmpty();
    }

    @Test
    void anUnsignedTokenIsRefused() {
        String unsigned = Jwts.builder().issuer(InteractiveSlidesTokenService.ISSUER).audience().add(InteractiveSlidesTokenService.AUDIENCE).and().subject("42")
                .claim(InteractiveSlidesTokenService.VERSION_CLAIM, VERSION).expiration(Date.from(NOW.plus(Duration.ofHours(3)))).compact();

        assertThat(service.verify(unsigned, NOW)).isEmpty();
    }

    @Test
    void garbageIsRefused() {
        assertThat(service.verify("", NOW)).isEmpty();
        assertThat(service.verify("not-a-token", NOW)).isEmpty();
        assertThat(service.verify("a.b.c", NOW)).isEmpty();
    }
}
