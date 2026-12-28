package de.tum.cit.aet.artemis.lecture.web;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit.EnforceAtLeastEditorInLectureUnit;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit.EnforceAtLeastStudentInLectureUnit;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.InteractiveSlides;
import de.tum.cit.aet.artemis.lecture.dto.InteractiveSlidesDTO;
import de.tum.cit.aet.artemis.lecture.repository.AttachmentVideoUnitRepository;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesService;
import de.tum.cit.aet.artemis.lecture.service.InteractiveSlidesTokenService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * Manages the interactive HTML slides of attachment video units and hands students the address they run at.
 * <p>
 * The files of the slides are not served from here, see {@link de.tum.cit.aet.artemis.lecture.web.open.PublicInteractiveSlidesResource}. This resource decides who may
 * receive the address, and the address carries the proof of that decision.
 */
@Conditional(LectureEnabled.class)
@Lazy
@FeatureUsage(UserFeature.LECTURE_AUTHORING)
@RestController
@RequestMapping("api/lecture/")
public class InteractiveSlidesResource {

    private static final Logger log = LoggerFactory.getLogger(InteractiveSlidesResource.class);

    private static final String ENTITY_NAME = "interactiveSlides";

    /**
     * Where the files of the slides are served, below the server root. The token follows, then the path of the file in the bundle.
     */
    public static final String SERVED_PATH = "/api/lecture/public/interactive-slides/";

    private final AttachmentVideoUnitRepository attachmentVideoUnitRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final InteractiveSlidesService interactiveSlidesService;

    private final InteractiveSlidesTokenService interactiveSlidesTokenService;

    public InteractiveSlidesResource(AttachmentVideoUnitRepository attachmentVideoUnitRepository, AuthorizationCheckService authorizationCheckService,
            InteractiveSlidesService interactiveSlidesService, InteractiveSlidesTokenService interactiveSlidesTokenService) {
        this.attachmentVideoUnitRepository = attachmentVideoUnitRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.interactiveSlidesService = interactiveSlidesService;
        this.interactiveSlidesTokenService = interactiveSlidesTokenService;
    }

    /**
     * GET lectures/:lectureId/attachment-video-units/:attachmentVideoUnitId/interactive-slides : The interactive slides of a unit and the address they run at. The address is
     * valid for a few hours and was issued to the requesting user, so it is requested again when the slides are opened rather than stored.
     *
     * @param lectureId             the lecture the unit belongs to
     * @param attachmentVideoUnitId the unit
     * @return 200 with the slides, or 204 if the unit has none
     */
    @FeatureUsage(UserFeature.LECTURE_UNITS)
    @ApiResponse(responseCode = "200", description = "The slides and their access URL")
    @ApiResponse(responseCode = "204", description = "The unit has no interactive slides.", content = @Content)
    @GetMapping("lectures/{lectureId}/attachment-video-units/{attachmentVideoUnitId}/interactive-slides")
    @EnforceAtLeastStudentInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<InteractiveSlidesDTO> getInteractiveSlides(@PathVariable long lectureId, @PathVariable long attachmentVideoUnitId) {
        AttachmentVideoUnit unit = findUnitInLecture(lectureId, attachmentVideoUnitId);
        // The role check only covers the course; a student must not get the slides of a unit that is not released yet
        if (!authorizationCheckService.isAllowedToSeeLectureUnit(unit, null)) {
            throw new AccessForbiddenException("AttachmentVideoUnit", attachmentVideoUnitId);
        }
        return interactiveSlidesService.find(attachmentVideoUnitId).map(slides -> ResponseEntity.ok(InteractiveSlidesDTO.of(slides, addressOf(slides))))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * POST lectures/:lectureId/attachment-video-units/:attachmentVideoUnitId/interactive-slides : Uploads the interactive slides of a unit as a zip archive of a static web
     * site, replacing the slides the unit has.
     *
     * @param lectureId             the lecture the unit belongs to
     * @param attachmentVideoUnitId the unit
     * @param file                  the zip archive
     * @param entryPath             the page that is opened first, relative to the root of the archive, or empty for its start page
     * @return 200 with the stored slides
     */
    @PostMapping(value = "lectures/{lectureId}/attachment-video-units/{attachmentVideoUnitId}/interactive-slides", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<InteractiveSlidesDTO> uploadInteractiveSlides(@PathVariable long lectureId, @PathVariable long attachmentVideoUnitId,
            @RequestPart("file") MultipartFile file, @RequestParam(value = "entryPath", required = false) String entryPath) {
        log.debug("REST request to store interactive slides for attachment video unit {}", attachmentVideoUnitId);
        AttachmentVideoUnit unit = findUnitInLecture(lectureId, attachmentVideoUnitId);
        InteractiveSlides slides = interactiveSlidesService.store(unit, file, entryPath);
        return ResponseEntity.ok(InteractiveSlidesDTO.of(slides));
    }

    /**
     * DELETE lectures/:lectureId/attachment-video-units/:attachmentVideoUnitId/interactive-slides : Removes the interactive slides of a unit.
     *
     * @param lectureId             the lecture the unit belongs to
     * @param attachmentVideoUnitId the unit
     * @return 204, also if the unit had no slides
     */
    @ApiResponse(responseCode = "204", description = "The unit has no interactive slides.", content = @Content)
    @DeleteMapping("lectures/{lectureId}/attachment-video-units/{attachmentVideoUnitId}/interactive-slides")
    @EnforceAtLeastEditorInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<Void> deleteInteractiveSlides(@PathVariable long lectureId, @PathVariable long attachmentVideoUnitId) {
        log.debug("REST request to remove interactive slides of attachment video unit {}", attachmentVideoUnitId);
        findUnitInLecture(lectureId, attachmentVideoUnitId);
        interactiveSlidesService.remove(attachmentVideoUnitId);
        return ResponseEntity.noContent().build();
    }

    private AttachmentVideoUnit findUnitInLecture(long lectureId, long attachmentVideoUnitId) {
        AttachmentVideoUnit unit = attachmentVideoUnitRepository.findWithLectureAndCourseAndAttachmentById(attachmentVideoUnitId)
                .orElseThrow(() -> new EntityNotFoundException("AttachmentVideoUnit", attachmentVideoUnitId));
        if (unit.getLecture() == null || !Long.valueOf(lectureId).equals(unit.getLecture().getId())) {
            throw new BadRequestAlertException("The unit does not belong to the lecture", ENTITY_NAME, "interactiveSlidesUnitNotInLecture");
        }
        return unit;
    }

    /**
     * The address the slides run at for the requesting user: the token, then the page that opens first.
     */
    private String addressOf(InteractiveSlides slides) {
        String token = interactiveSlidesTokenService.issue(slides.getAttachmentVideoUnit().getId(), slides.getVersion(), Instant.now());
        String entryPath = slides.getEntryPath() == null ? "" : slides.getEntryPath();
        return SERVED_PATH + token + "/" + entryPath;
    }
}
