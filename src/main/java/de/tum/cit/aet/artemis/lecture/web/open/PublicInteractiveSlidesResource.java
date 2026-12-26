package de.tum.cit.aet.artemis.lecture.web.open;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.EnforceNothing;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesService;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesService.ServedFile;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesTokenService;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesTokenService.VerifiedAccess;
import de.tum.cit.aet.artemis.lecture.web.InteractiveSlidesResource;
import io.swagger.v3.oas.annotations.Hidden;

/**
 * Serves the files of interactive slides to the sandboxed frame that runs them.
 * <p>
 * The frame has no credentials of the user, by design: the slides are code from a lecturer and must not act as the student. The token in the path is the only proof of access,
 * and it was issued by {@link InteractiveSlidesResource} to a user who may see the unit. Everything this resource answers carries the response headers of
 * {@link de.tum.cit.aet.artemis.core.security.InteractiveSlidesHeaderWriter}, which keep the slides in their sandbox however the address is opened.
 * <p>
 * This class is excluded from the debug logging of arguments and return values in {@link de.tum.cit.aet.artemis.core.config.LoggingAspect}, because the token is a
 * credential.
 */
@Hidden // The browser loads these files as the source of a frame; no client calls them.
@Conditional(LectureEnabled.class)
@Lazy
@FeatureUsage(UserFeature.LECTURE_UNITS)
@RestController
@RequestMapping("api/lecture/public/")
public class PublicInteractiveSlidesResource {

    private static final Logger log = LoggerFactory.getLogger(PublicInteractiveSlidesResource.class);

    private static final Duration MAX_CACHE_DURATION = Duration.ofHours(1);

    private final InteractiveSlidesService interactiveSlidesService;

    private final InteractiveSlidesTokenService interactiveSlidesTokenService;

    public PublicInteractiveSlidesResource(InteractiveSlidesService interactiveSlidesService, InteractiveSlidesTokenService interactiveSlidesTokenService) {
        this.interactiveSlidesService = interactiveSlidesService;
        this.interactiveSlidesTokenService = interactiveSlidesTokenService;
    }

    /**
     * GET interactive-slides/:token/** : A file of the interactive slides the token was issued for. The path below the token is the path of the file in the bundle, so the
     * slides load their own files through relative and base path addresses as they would from any web server.
     *
     * @param token   the token that was issued for the slides
     * @param path    the path of the file in the bundle, empty for its start page
     * @param request the request, for the context path the server runs at
     * @return the file, 403 if the token is not valid, or 404 if the bundle has no such file
     */
    @GetMapping("interactive-slides/{token}/{*path}")
    @EnforceNothing
    public ResponseEntity<?> getFile(@PathVariable String token, @PathVariable String path, HttpServletRequest request) {
        Instant now = Instant.now();
        Optional<VerifiedAccess> access = interactiveSlidesTokenService.verify(token, now);
        if (access.isEmpty()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        Optional<ServedFile> served = interactiveSlidesService.findFile(access.get().attachmentVideoUnitId(), access.get().version(), path);
        if (served.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        Duration remaining = Duration.between(now, access.get().expires());
        CacheControl cacheControl = CacheControl.maxAge(remaining.compareTo(MAX_CACHE_DURATION) < 0 ? remaining : MAX_CACHE_DURATION).cachePrivate();
        MediaType mediaType = MediaType.parseMediaType(served.get().type().contentType());
        try {
            if (served.get().type().rewritesBase() && Files.size(served.get().path()) <= InteractiveSlidesService.MAX_REWRITTEN_FILE_BYTES) {
                String basePath = request.getContextPath() + InteractiveSlidesResource.SERVED_PATH + token + "/";
                byte[] content = InteractiveSlidesService.rewriteBasePath(Files.readAllBytes(served.get().path()), basePath);
                return ResponseEntity.ok().cacheControl(cacheControl).contentType(mediaType).body(content);
            }
        }
        catch (IOException e) {
            log.warn("Could not read a file of interactive slides of unit {}: {}", access.get().attachmentVideoUnitId(), e.getMessage());
            return ResponseEntity.notFound().build();
        }
        // The resource lets the server answer range requests, which a browser sends to play a video
        return ResponseEntity.ok().cacheControl(cacheControl).contentType(mediaType).body(new FileSystemResource(served.get().path()));
    }
}
