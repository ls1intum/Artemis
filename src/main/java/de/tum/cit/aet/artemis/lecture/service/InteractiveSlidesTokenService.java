package de.tum.cit.aet.artemis.lecture.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

import javax.crypto.SecretKey;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;

/**
 * Issues and verifies the tokens that give a browser access to the interactive slides of one lecture unit.
 * <p>
 * The slides run in a sandboxed frame without any credentials of the user, so the files of a bundle cannot be protected by the session. The token is the credential
 * instead, and it is part of the path of every file the slides load. It is a JWT signed by Artemis that names the unit, the uploaded version and the user it was issued
 * to, and it expires, so nothing has to be stored to check it. A token for one unit is useless for any other unit, and a new upload ends the validity of the tokens of the
 * previous one.
 * <p>
 * Expiry is rounded to a whole hour. Within one hour the same user therefore receives the same token for the same slides, which gives the browser the same URLs and lets it
 * cache the files of a bundle instead of fetching them again with every visit. A token is valid for at least {@link #MINIMUM_VALIDITY_HOURS} and at most one hour longer.
 * <p>
 * The key is derived from the session key for this purpose alone, so a session token never verifies as a slides token and the reverse. Neither a token that was issued nor
 * a presented one may be logged. This class is excluded from the debug logging of arguments and return values in {@link de.tum.cit.aet.artemis.core.config.LoggingAspect}
 * for that reason.
 */
@Lazy
@Service
@Conditional(LectureEnabled.class)
public class InteractiveSlidesTokenService {

    static final String KEY_PURPOSE = "artemis:lecture:interactive-slides-token:v1";

    static final String ISSUER = "artemis";

    static final String AUDIENCE = "interactive-slides";

    static final String VERSION_CLAIM = "ver";

    /**
     * A token is valid for at least this many hours.
     */
    static final long MINIMUM_VALIDITY_HOURS = 2;

    private static final Duration BUCKET = Duration.ofHours(1);

    private static final String ALGORITHM = Jwts.SIG.HS512.getId();

    private final TokenProvider tokenProvider;

    @Nullable
    private SecretKey key;

    public InteractiveSlidesTokenService(TokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    private SecretKey getKey() {
        if (key == null) {
            key = tokenProvider.deriveSigningKey(KEY_PURPOSE);
        }
        return key;
    }

    /**
     * Issues the token for one uploaded version of the slides of a unit. It names no user: the code of the slides can read the address, so a user id in it could be passed on,
     * and the token is the same for everyone who asks within the same hour.
     *
     * @param attachmentVideoUnitId the unit the slides belong to
     * @param version               the uploaded version of the slides
     * @param now                   the time of issue
     * @return the signed token
     */
    public String issue(long attachmentVideoUnitId, String version, Instant now) {
        // @formatter:off
        return Jwts.builder()
            .issuer(ISSUER)
            .audience().add(AUDIENCE).and()
            .subject(String.valueOf(attachmentVideoUnitId))
            .claim(VERSION_CLAIM, version)
            .expiration(Date.from(expiryFor(now)))
            .signWith(getKey(), Jwts.SIG.HS512)
            .compact();
        // @formatter:on
    }

    /**
     * The end of the validity of a token issued at the given time: the first full hour that is at least {@link #MINIMUM_VALIDITY_HOURS} hours away.
     *
     * @param now the time of issue
     * @return when the token expires
     */
    static Instant expiryFor(Instant now) {
        long bucketSeconds = BUCKET.getSeconds();
        long currentBucket = now.getEpochSecond() / bucketSeconds;
        // The current hour is partly over, so ending the token after the following MINIMUM_VALIDITY_HOURS full hours leaves it valid for that long at least
        return Instant.ofEpochSecond((currentBucket + MINIMUM_VALIDITY_HOURS + 1) * bucketSeconds);
    }

    /**
     * Verifies a presented token: the signature with the slides key and algorithm, the issuer, the audience, the expiry and that it names a unit and a version.
     *
     * @param token the presented token
     * @param now   the time of the request
     * @return what the token was issued for, or empty if the token is not valid
     */
    public Optional<VerifiedAccess> verify(String token, Instant now) {
        Jws<Claims> jws;
        try {
            jws = Jwts.parser().verifyWith(getKey()).requireIssuer(ISSUER).requireAudience(AUDIENCE).clock(() -> Date.from(now)).build().parseSignedClaims(token);
        }
        catch (JwtException | IllegalArgumentException e) {
            // Deliberately without the token and without the exception, whose message can quote token content.
            return Optional.empty();
        }
        if (!ALGORITHM.equals(jws.getHeader().getAlgorithm())) {
            return Optional.empty();
        }
        Claims claims = jws.getPayload();
        Object versionClaim = claims.get(VERSION_CLAIM);
        if (claims.getSubject() == null || claims.getExpiration() == null || !(versionClaim instanceof String version)) {
            return Optional.empty();
        }
        try {
            return Optional.of(new VerifiedAccess(Long.parseLong(claims.getSubject()), version, claims.getExpiration().toInstant()));
        }
        catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /**
     * What a valid token proves.
     *
     * @param attachmentVideoUnitId the unit the slides belong to
     * @param version               the uploaded version of the slides the token was issued for
     * @param expires               when the token stops being valid
     */
    public record VerifiedAccess(long attachmentVideoUnitId, String version, Instant expires) {
    }
}
