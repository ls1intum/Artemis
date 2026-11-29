package de.tum.cit.aet.artemis.lecture.web;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.apache.commons.io.FilenameUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLearningObjectLink;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AgentDraftRules;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AgentScope;
import de.tum.cit.aet.artemis.core.security.allowedScopes.AllowedScopes;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLecture.EnforceAtLeastEditorInLecture;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit.EnforceAtLeastEditorInLectureUnit;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureUnitSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentUpdateIntent;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.dto.AttachmentDTO;
import de.tum.cit.aet.artemis.lecture.dto.AttachmentVideoUnitDTO;
import de.tum.cit.aet.artemis.lecture.dto.HiddenPageInfoDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitSplitInformationDTO;
import de.tum.cit.aet.artemis.lecture.dto.SlideOrderDTO;
import de.tum.cit.aet.artemis.lecture.repository.AttachmentVideoUnitRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureRepository;
import de.tum.cit.aet.artemis.lecture.service.AttachmentVideoUnitService;
import de.tum.cit.aet.artemis.lecture.service.AttachmentVideoUnitSlideSplitJob;
import de.tum.cit.aet.artemis.lecture.service.LectureUnitProcessingService;
import de.tum.cit.aet.artemis.lecture.service.LectureUnitService;
import de.tum.cit.aet.artemis.lecture.service.SlideSplitterService;
import de.tum.cit.aet.artemis.notification.service.notifications.GroupNotificationService;
import de.tum.cit.aet.artemis.videosource.service.YouTubeUrlService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Conditional(LectureEnabled.class)
@Lazy
@FeatureUsage(UserFeature.LECTURE_AUTHORING)
@RestController
@RequestMapping("api/lecture/")
public class AttachmentVideoUnitResource {

    private static final Logger log = LoggerFactory.getLogger(AttachmentVideoUnitResource.class);

    private static final String ENTITY_NAME = "attachmentVideoUnit";

    /**
     * Schemes a videoSource may carry. The value ends up in an {@code <iframe src>} in the client, so this is the same
     * set the client's safeResourceUrl pipe accepts; keep the two in step.
     */
    private static final Set<String> EMBEDDABLE_VIDEO_SOURCE_SCHEMES = Set.of("http", "https");

    /** The scheme production from RFC 3986, anchored: a match means the value opens with a scheme. */
    private static final Pattern URL_SCHEME = Pattern.compile("^([A-Za-z][A-Za-z0-9+.\\-]*):");

    /** C0 controls and DEL. A browser drops some of these before parsing a URL, which can reveal a hidden scheme. */
    private static final Pattern URL_CONTROL_CHARACTERS = Pattern.compile("[\\u0000-\\u001F\\u007F]");

    private final AttachmentVideoUnitRepository attachmentVideoUnitRepository;

    private final LectureRepository lectureRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final GroupNotificationService groupNotificationService;

    private final AttachmentVideoUnitService attachmentVideoUnitService;

    private final LectureUnitProcessingService lectureUnitProcessingService;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    private final SlideSplitterService slideSplitterService;

    private final FileService fileService;

    private final LectureUnitService lectureUnitService;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    private final YouTubeUrlService youTubeUrlService;

    private final FileUploadService fileUploadService;

    public AttachmentVideoUnitResource(AttachmentVideoUnitRepository attachmentVideoUnitRepository, LectureRepository lectureRepository,
            LectureUnitProcessingService lectureUnitProcessingService, AuthorizationCheckService authorizationCheckService, GroupNotificationService groupNotificationService,
            AttachmentVideoUnitService attachmentVideoUnitService, Optional<CompetencyProgressApi> competencyProgressApi, SlideSplitterService slideSplitterService,
            FileService fileService, LectureUnitService lectureUnitService, Optional<SearchableEntityWeaviateService> searchableEntityWeaviateServiceOptional,
            YouTubeUrlService youTubeUrlService, FileUploadService fileUploadService) {
        this.attachmentVideoUnitRepository = attachmentVideoUnitRepository;
        this.lectureUnitProcessingService = lectureUnitProcessingService;
        this.lectureRepository = lectureRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.groupNotificationService = groupNotificationService;
        this.attachmentVideoUnitService = attachmentVideoUnitService;
        this.competencyProgressApi = competencyProgressApi;
        this.slideSplitterService = slideSplitterService;
        this.fileService = fileService;
        this.lectureUnitService = lectureUnitService;
        this.searchableEntityWeaviateService = searchableEntityWeaviateServiceOptional;
        this.youTubeUrlService = youTubeUrlService;
        this.fileUploadService = fileUploadService;
    }

    /**
     * GET lectures/:lectureId/attachment-video-units/:attachmentVideoUnitId : gets the attachment video unit with the specified id
     *
     * @param attachmentVideoUnitId the id of the attachmentVideoUnit to retrieve
     * @param lectureId             the id of the lecture to which the unit belongs
     * @return the ResponseEntity with status 200 (OK) and with body the attachment video unit, or with status 404 (Not Found)
     */
    @GetMapping("lectures/{lectureId}/attachment-video-units/{attachmentVideoUnitId}")
    @EnforceAtLeastEditorInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<AttachmentVideoUnitDTO> getAttachmentVideoUnit(@PathVariable Long attachmentVideoUnitId, @PathVariable Long lectureId) {
        log.debug("REST request to get AttachmentVideoUnit : {}", attachmentVideoUnitId);
        AttachmentVideoUnit attachmentVideoUnit = attachmentVideoUnitRepository.findWithSlidesAndCompetenciesByIdElseThrow(attachmentVideoUnitId);
        checkAttachmentVideoUnitCourseAndLecture(attachmentVideoUnit, lectureId);

        return ResponseEntity.ok().body(AttachmentVideoUnitDTO.of(attachmentVideoUnit));
    }

    /**
     * PUT lectures/:lectureId/attachment-video-units/:attachmentVideoUnitId : Updates an existing attachment video unit
     *
     * @param lectureId              the id of the lecture to which the attachment video unit belongs to update
     * @param attachmentVideoUnitId  the id of the attachment video unit to update
     * @param attachmentVideoUnitDTO the attachment video unit DTO with updated content
     * @param attachment             the attachment with updated content
     * @param file                   the optional file to upload
     * @param studentVersion         the optional student PDF matching the updated file and visibility
     * @param hiddenPages            the pages to be hidden in the attachment video unit
     * @param pageOrder              the new order of the edited attachment video unit
     * @param keepFilename           specifies if the original filename should be kept or not
     * @param notificationText       the message students are notified with. No notification will be sent if the parameter is not set; an empty one notifies
     *                                   students without a message
     * @return the ResponseEntity with status 200 (OK) and with body the updated attachmentVideoUnit
     */
    @PutMapping(value = "lectures/{lectureId}/attachment-video-units/{attachmentVideoUnitId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<AttachmentVideoUnitDTO> updateAttachmentVideoUnit(@PathVariable Long lectureId, @PathVariable Long attachmentVideoUnitId,
            @Valid @RequestPart("attachmentVideoUnit") AttachmentVideoUnitDTO attachmentVideoUnitDTO, @RequestPart(required = false) AttachmentDTO attachment,
            @RequestPart(required = false) MultipartFile file, @RequestPart(required = false) MultipartFile studentVersion,
            @RequestPart(required = false) List<HiddenPageInfoDTO> hiddenPages, @RequestPart(required = false) List<SlideOrderDTO> pageOrder,
            @RequestParam(defaultValue = "false") boolean keepFilename, @RequestParam(value = "notificationText", required = false) String notificationText) {
        log.debug("REST request to update an attachment video unit : {}", attachmentVideoUnitDTO);
        AttachmentVideoUnit existingAttachmentVideoUnit = attachmentVideoUnitRepository.findWithSlidesAndCompetenciesByIdElseThrow(attachmentVideoUnitId);
        checkAttachmentVideoUnitCourseAndLecture(existingAttachmentVideoUnit, lectureId);

        if (!validateHiddenSlidesDates(hiddenPages)) {
            throw new BadRequestAlertException("Hidden slide dates cannot be in the past", ENTITY_NAME, "invalidHiddenDates");
        }

        validateVideoSource(attachmentVideoUnitDTO.videoSource());
        AttachmentUpdateIntent updateIntent = attachmentVideoUnitDTO.attachmentUpdateIntent();
        validateAttachmentUpdateIntent(updateIntent, file, existingAttachmentVideoUnit, attachment);
        validateAtLeastOneVisibleSlide(updateIntent, hiddenPages, pageOrder, existingAttachmentVideoUnit, attachment);
        validateStudentVersionForHiddenSlides(updateIntent, hiddenPages, pageOrder, studentVersion);

        // Capture original competency IDs BEFORE updating links (for progress tracking)
        Set<Long> originalCompetencyIds = existingAttachmentVideoUnit.getCompetencyLinks().stream().map(CompetencyLearningObjectLink::getCompetency).map(c -> c.getId())
                .collect(Collectors.toSet());

        // The update service mutates the managed unit in place, so snapshot the content-bearing field first.
        String previousDescription = existingAttachmentVideoUnit.getDescription();

        // Update competency links using the proper mechanism
        lectureUnitService.updateCompetencyLinks(attachmentVideoUnitDTO, existingAttachmentVideoUnit, existingAttachmentVideoUnit.getLecture().getCourse().getId());

        // Build a transient attachment carrying only the client-provided fields; the service copies them onto the managed attachment
        Attachment attachmentUpdate = toTransientAttachment(attachment);
        AttachmentVideoUnit savedAttachmentVideoUnit = attachmentVideoUnitService.updateAttachmentVideoUnit(existingAttachmentVideoUnit, attachmentVideoUnitDTO, attachmentUpdate,
                file, studentVersion, keepFilename, hiddenPages, pageOrder, originalCompetencyIds);

        if (!Objects.equals(previousDescription, savedAttachmentVideoUnit.getDescription())) {
            lectureUnitService.publishContentChangedEvent(savedAttachmentVideoUnit);
        }

        if (notificationText != null && attachment != null) {
            // The unit lecture is already loaded with its course, which is what the notification resolves the recipients from.
            groupNotificationService.notifyStudentGroupAboutAttachmentChange(savedAttachmentVideoUnit.getAttachment(), savedAttachmentVideoUnit.getLecture(), notificationText);
        }

        searchableEntityWeaviateService.ifPresent(service -> {
            if (LectureUnitSearchableEntityDTO.isIndexable(savedAttachmentVideoUnit)) {
                service.upsertLectureUnitAsync(LectureUnitSearchableEntityDTO.fromLectureUnit(savedAttachmentVideoUnit));
            }
            else {
                service.deleteEntityAsync(SearchableEntitySchema.TypeValues.LECTURE_UNIT, savedAttachmentVideoUnit.getId());
            }
        });

        return ResponseEntity.ok(AttachmentVideoUnitDTO.of(savedAttachmentVideoUnit));
    }

    private void validateAttachmentUpdateIntent(AttachmentUpdateIntent updateIntent, MultipartFile file, AttachmentVideoUnit existingAttachmentVideoUnit,
            AttachmentDTO attachment) {
        boolean hasFile = file != null && !file.isEmpty();
        if (updateIntent == null) {
            throw new BadRequestAlertException("Attachment update intent is required", ENTITY_NAME, "attachmentUpdateIntentRequired");
        }
        boolean isFileChange = updateIntent == AttachmentUpdateIntent.FILE_UPLOAD || updateIntent == AttachmentUpdateIntent.EDITOR_PDF_CONTENT_CHANGED;
        if (isFileChange && attachment == null) {
            throw new BadRequestAlertException("File update requests must include attachment metadata", ENTITY_NAME, "attachmentRequiredForFileChange");
        }
        if (isStaleAttachmentPartWithoutFile(updateIntent, file, existingAttachmentVideoUnit, attachment)) {
            throw new BadRequestAlertException("Creating an attachment requires a file", ENTITY_NAME, "fileRequiredForNewAttachment");
        }
        if (updateIntent == AttachmentUpdateIntent.NO_FILE_CHANGE && file != null) {
            throw new BadRequestAlertException("NO_FILE_CHANGE requests must not include a file", ENTITY_NAME, "fileNotAllowedForNoFileChange");
        }
        if (isFileChange && !hasFile) {
            throw new BadRequestAlertException("File update requests must include a file", ENTITY_NAME, "fileRequiredForFileChange");
        }
    }

    private void validateStudentVersionForHiddenSlides(AttachmentUpdateIntent updateIntent, List<HiddenPageInfoDTO> hiddenPages, List<SlideOrderDTO> pageOrder,
            MultipartFile studentVersion) {
        boolean isFileChange = updateIntent == AttachmentUpdateIntent.FILE_UPLOAD || updateIntent == AttachmentUpdateIntent.EDITOR_PDF_CONTENT_CHANGED;
        if (!isFileChange) {
            return;
        }
        // A basic file replacement (without pageOrder) creates a fresh, fully visible slide generation. Hidden-page metadata only survives an editor update with a page order.
        boolean hasHiddenSlidesAfterUpdate = pageOrder != null && hiddenPages != null && hiddenPages.stream().anyMatch(page -> page.date() != null);
        if (hasHiddenSlidesAfterUpdate && (studentVersion == null || studentVersion.isEmpty())) {
            throw new BadRequestAlertException("A matching student PDF is required when an updated PDF contains hidden slides", ENTITY_NAME,
                    "studentVersionRequiredForHiddenSlides");
        }
    }

    private static boolean isStaleAttachmentPartWithoutFile(AttachmentUpdateIntent updateIntent, MultipartFile file, AttachmentVideoUnit existingAttachmentVideoUnit,
            AttachmentDTO attachment) {
        boolean hasFile = file != null && !file.isEmpty();
        return existingAttachmentVideoUnit.getAttachment() == null && attachment != null && updateIntent == AttachmentUpdateIntent.NO_FILE_CHANGE && !hasFile;
    }

    private static void validateAtLeastOneVisibleSlide(AttachmentUpdateIntent updateIntent, List<HiddenPageInfoDTO> hiddenPages, List<SlideOrderDTO> pageOrder,
            AttachmentVideoUnit existingAttachmentVideoUnit, AttachmentDTO attachment) {
        if (hiddenPages == null || attachment == null || existingAttachmentVideoUnit.getAttachment() == null) {
            return;
        }

        Set<String> hiddenSlideIds = hiddenPages.stream().filter(hiddenPage -> hiddenPage.date() != null).map(HiddenPageInfoDTO::slideId).collect(Collectors.toSet());
        if (hiddenSlideIds.isEmpty()) {
            return;
        }
        boolean hasVisibleSlide;
        if (updateIntent == AttachmentUpdateIntent.NO_FILE_CHANGE || pageOrder == null) {
            // Superseded slides belong to an earlier file of the unit and are not part of what students can see.
            hasVisibleSlide = existingAttachmentVideoUnit.getSlides().stream().filter(slide -> !slide.isSuperseded()).map(slide -> String.valueOf(slide.getId()))
                    .anyMatch(slideId -> !hiddenSlideIds.contains(slideId));
        }
        else {
            hasVisibleSlide = pageOrder.stream().map(SlideOrderDTO::slideId).anyMatch(slideId -> !hiddenSlideIds.contains(slideId));
        }
        if (!hasVisibleSlide) {
            throw new BadRequestAlertException("Cannot create a student version with no visible pages", ENTITY_NAME, "noVisiblePages");
        }
    }

    /**
     * POST lectures/:lectureId/attachment-video-units : creates a new attachment video unit.
     *
     * @param lectureId              the id of the lecture to which the attachment video unit should be added
     * @param attachmentVideoUnitDTO the attachment video unit that should be created
     * @param attachment             the attachment that should be created
     * @param file                   the file to upload
     * @param keepFilename           specifies if the original filename should be kept or not
     * @return the ResponseEntity with status 201 (Created) and with body the new attachment video unit
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping(value = "lectures/{lectureId}/attachment-video-units", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInLecture
    @AllowedScopes(AgentScope.LECTURES_WRITE)
    @Operation(summary = "Add a unit with slides or a video to a lecture", description = """
            Adds an attachment video unit to a lecture. Send multipart/form-data with the part attachmentVideoUnit (JSON: name, \
            releaseDate, description, videoSource), and for slides the part attachment (JSON: name, attachmentType FILE, \
            releaseDate) together with the part file (the PDF). A request with a personal access token must set releaseDate to a \
            time in the future, on the unit and on the attachment. The material becomes visible automatically when its release dates \
            have passed, so the instructor must review it before those dates and can move them in the Artemis web interface. The unit is \
            returned at once; splitting the PDF into slides and indexing it for Iris continue in the background, and their progress \
            is reported by the lecture unit status endpoint.""")
    @ApiResponse(responseCode = "201", description = "The unit was created as a draft.")
    public ResponseEntity<AttachmentVideoUnitDTO> createAttachmentVideoUnit(@PathVariable Long lectureId,
            @Valid @RequestPart("attachmentVideoUnit") AttachmentVideoUnitDTO attachmentVideoUnitDTO, @RequestPart(required = false) AttachmentDTO attachment,
            @RequestPart(required = false) MultipartFile file, @RequestParam(defaultValue = "false") boolean keepFilename) throws URISyntaxException {
        log.debug("REST request to create AttachmentVideoUnit {} with Attachment {}", attachmentVideoUnitDTO, attachment);
        AgentDraftRules.requireDraftDatesForCreate(attachmentVideoUnitDTO.releaseDate(), null);
        if (attachment != null) {
            // The attachment has a release date of its own, so a hidden unit must not hold a file that is already visible.
            AgentDraftRules.requireDraftDatesForCreate(attachment.releaseDate(), null);
        }
        if (attachmentVideoUnitDTO.id() != null) {
            throw new BadRequestAlertException("A new attachment video unit cannot already have an ID", ENTITY_NAME, "idexists");
        }

        if (attachment != null && attachment.id() != null) {
            throw new BadRequestAlertException("A new attachment cannot already have an ID", ENTITY_NAME, "idexists");
        }

        // A unit may start without a PDF and a video, so its video can be uploaded to TUM.Live once it exists.
        if (attachment != null && (file == null || file.isEmpty()) && !StringUtils.hasText(attachment.link())) {
            throw new BadRequestAlertException("A fileless attachment must include a link", ENTITY_NAME, "attachmentLinkRequired");
        }

        validateVideoSource(attachmentVideoUnitDTO.videoSource());

        // The file is split into slides after the unit is saved, so reject one that cannot be read before a unit without slides is created.
        if (file != null && "pdf".equalsIgnoreCase(FilenameUtils.getExtension(file.getOriginalFilename()))) {
            lectureUnitProcessingService.validatePdfElseThrow(file);
        }

        Lecture lecture = lectureRepository.findByIdWithLectureUnitsElseThrow(lectureId);
        if (lecture.getCourse() == null) {
            throw new BadRequestAlertException("Specified lecture is not part of a course", ENTITY_NAME, "courseMissing");
        }

        // Build the managed entity server-side and copy only the client-provided fields (never deserialize an entity from the client)
        AttachmentVideoUnit attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.setName(attachmentVideoUnitDTO.name());
        attachmentVideoUnit.setReleaseDate(attachmentVideoUnitDTO.releaseDate());
        attachmentVideoUnit.setDescription(attachmentVideoUnitDTO.description());
        attachmentVideoUnit.setVideoSource(attachmentVideoUnitDTO.videoSource());
        lectureUnitService.updateCompetencyLinks(attachmentVideoUnitDTO, attachmentVideoUnit, lecture.getCourse().getId());

        lecture.addLectureUnit(attachmentVideoUnit);
        Lecture updatedLecture = lectureRepository.saveAndFlush(lecture);

        Attachment attachmentToCreate = toTransientAttachment(attachment);
        AttachmentVideoUnit persistedUnit = attachmentVideoUnitService.saveAttachmentVideoUnit((AttachmentVideoUnit) updatedLecture.getLectureUnits().getLast(), attachmentToCreate,
                file, keepFilename);
        // Split PDF into slides asynchronously (non-blocking for user request)
        if (attachment != null && file != null && "pdf".equalsIgnoreCase(FilenameUtils.getExtension(file.getOriginalFilename()))) {
            slideSplitterService.splitAttachmentVideoUnitIntoSingleSlides(AttachmentVideoUnitSlideSplitJob.of(persistedUnit, null, null));
        }
        attachmentVideoUnitService.prepareAttachmentVideoUnitForClient(persistedUnit);
        competencyProgressApi.ifPresent(api -> api.updateProgressByLearningObjectAsync(persistedUnit));

        // A newly created attachment/video unit with a non-blank description carries learning-relevant text; notify the pipeline.
        if (persistedUnit.getDescription() != null && !persistedUnit.getDescription().isBlank()) {
            lectureUnitService.publishContentChangedEvent(persistedUnit);
        }

        searchableEntityWeaviateService.ifPresent(service -> {
            if (LectureUnitSearchableEntityDTO.isIndexable(persistedUnit)) {
                service.upsertLectureUnitAsync(LectureUnitSearchableEntityDTO.fromLectureUnit(persistedUnit));
            }
            else {
                service.deleteEntityAsync(SearchableEntitySchema.TypeValues.LECTURE_UNIT, persistedUnit.getId());
            }
        });

        return ResponseEntity.created(new URI("/api/attachment-video-units/" + persistedUnit.getId())).body(AttachmentVideoUnitDTO.of(persistedUnit));
    }

    /**
     * POST lectures/:lectureId/attachment-video-units/upload : Temporarily uploads a file which will be processed into lecture units
     *
     * @param file      the file that will be processed
     * @param lectureId the id of the lecture to which the attachment video units will be added
     * @return the ResponseEntity with status 200 (ok) and with body filename of the uploaded file
     */
    @FeatureUsage(UserFeature.LECTURE_SLIDE_PROCESSING)
    @PostMapping(value = "lectures/{lectureId}/attachment-video-units/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInLecture
    public ResponseEntity<String> uploadSlidesForProcessing(@PathVariable Long lectureId, @RequestPart("file") MultipartFile file) {
        // time until the temporary file gets deleted. Must be greater or equal than MINUTES_UNTIL_DELETION in attachment-video-units.component.ts
        int minutesUntilDeletion = 30;
        String originalFilename = FileUtil.sanitizeFilename(file.getOriginalFilename());
        log.debug("REST request to upload file: {}", originalFilename);
        if (!Objects.equals(FilenameUtils.getExtension(originalFilename), "pdf")) {
            throw new BadRequestAlertException("The file must be a pdf", ENTITY_NAME, "wrongFileType");
        }
        try {
            lectureUnitProcessingService.validatePdfElseThrow(file);
            String filename = fileUploadService.saveTemporaryLectureFile(lectureId, file, minutesUntilDeletion);
            // Explicitly set JSON content type to prevent XSS — the filename derives from user input
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(JsonObjectMapper.get().writeValueAsString(filename));
        }
        catch (IOException e) {
            log.error("Could not save file {}", originalFilename, e);
            throw new InternalServerErrorException("Could not create file");
        }
    }

    /**
     * POST lectures/:lectureId/attachment-video-units/split : creates new attachment video units from the given file and lecture unit information
     *
     * @param lectureId                      the id of the lecture to which the attachment video units will be added
     * @param lectureUnitSplitInformationDTO the units that will be created
     * @param filename                       the name of the lecture file, located in the temp folder
     * @return the ResponseEntity with status 200 (ok) and with body the newly created attachment video units
     */
    @FeatureUsage(UserFeature.LECTURE_SLIDE_PROCESSING)
    @PostMapping("lectures/{lectureId}/attachment-video-units/split/{filename}")
    @EnforceAtLeastEditorInLecture
    public ResponseEntity<List<AttachmentVideoUnitDTO>> createAttachmentVideoUnits(@PathVariable Long lectureId,
            @RequestBody LectureUnitSplitInformationDTO lectureUnitSplitInformationDTO, @PathVariable String filename) {
        log.debug("REST request to create AttachmentVideoUnits {} with lectureId {} for file {}", lectureUnitSplitInformationDTO, lectureId, filename);
        checkLectureElseThrow(lectureId);
        Path filePath = fileUploadService.getTemporaryLectureFilePath(lectureId, filename);
        checkFile(filePath);

        try {
            byte[] fileBytes = fileService.getFileForPath(filePath);
            var lecture = lectureRepository.findByIdWithLectureUnitsElseThrow(lectureId);
            var savedUnits = lectureUnitProcessingService.splitAndSaveUnits(lectureUnitSplitInformationDTO, fileBytes, lecture);
            savedUnits.forEach(attachmentVideoUnitService::prepareAttachmentVideoUnitForClient);

            competencyProgressApi.ifPresent(api -> savedUnits.forEach(api::updateProgressByLearningObjectAsync));
            searchableEntityWeaviateService.ifPresent(service -> savedUnits.forEach(unit -> {
                if (LectureUnitSearchableEntityDTO.isIndexable(unit)) {
                    service.upsertLectureUnitAsync(LectureUnitSearchableEntityDTO.fromLectureUnit(unit));
                }
                else {
                    service.deleteEntityAsync(SearchableEntitySchema.TypeValues.LECTURE_UNIT, unit.getId());
                }
            }));
            return ResponseEntity.ok().body(savedUnits.stream().map(AttachmentVideoUnitDTO::of).toList());
        }
        catch (IOException e) {
            log.error("Could not create attachment video units automatically", e);
            throw new InternalServerErrorException("Could not create attachment video units automatically");
        }
    }

    /**
     * GET lectures/:lectureId/attachment-video-units : Calculates lecture units by splitting up the given file
     *
     * @param lectureId the id of the lecture to which the file is going to be split
     * @param filename  the name of the lecture file to be split, located in the temp folder
     * @return the ResponseEntity with status 200 (ok) and with body attachmentVideoUnitsData
     */
    @FeatureUsage(UserFeature.LECTURE_SLIDE_PROCESSING)
    @GetMapping("lectures/{lectureId}/attachment-video-units/data/{filename}")
    @EnforceAtLeastEditorInLecture
    public ResponseEntity<LectureUnitSplitInformationDTO> getAttachmentVideoUnitsData(@PathVariable Long lectureId, @PathVariable String filename) {
        log.debug("REST request to split lecture file : {}", filename);

        Path filePath = fileUploadService.getTemporaryLectureFilePath(lectureId, filename);
        checkFile(filePath);

        try {
            byte[] fileBytes = fileService.getFileForPath(filePath);
            LectureUnitSplitInformationDTO attachmentVideoUnitsData = lectureUnitProcessingService.getSplitUnitData(fileBytes);
            return ResponseEntity.ok().body(attachmentVideoUnitsData);
        }
        catch (IOException e) {
            log.error("Could not calculate lecture units automatically", e);
            throw new InternalServerErrorException("Could not calculate lecture units automatically");
        }
    }

    /**
     * GET lectures/:lectureId/attachment-video-units/slides-to-remove : gets the slides to be removed
     *
     * @param lectureId                the id of the lecture to which the unit belongs
     * @param filename                 the name of the file to be parsed, located in the temp folder
     * @param commaSeparatedKeyPhrases the comma seperated keyphrases to be removed
     * @return the ResponseEntity with status 200 (OK) and with body the list of slides to be removed
     */
    @FeatureUsage(UserFeature.LECTURE_SLIDE_PROCESSING)
    @GetMapping("lectures/{lectureId}/attachment-video-units/slides-to-remove/{filename}")
    @EnforceAtLeastEditorInLecture
    public ResponseEntity<List<Integer>> getSlidesToRemove(@PathVariable Long lectureId, @PathVariable String filename, @RequestParam String commaSeparatedKeyPhrases) {
        log.debug("REST request to get slides to remove for lecture file : {} and keywords : {}", filename, commaSeparatedKeyPhrases);
        Path filePath = fileUploadService.getTemporaryLectureFilePath(lectureId, filename);
        checkFile(filePath);

        try {
            byte[] fileBytes = fileService.getFileForPath(filePath);
            List<Integer> slidesToRemove = this.lectureUnitProcessingService.getSlidesToRemoveByKeyphrase(fileBytes, commaSeparatedKeyPhrases);
            return ResponseEntity.ok().body(slidesToRemove);
        }
        catch (IOException e) {
            log.error("Could not calculate slides to remove", e);
            throw new InternalServerErrorException("Could not calculate slides to remove");
        }
    }

    /**
     * PUT lectures/:lectureId/attachment-video-units/:attachmentVideoUnitId/student-version : Updates the student version file for an existing attachment video unit
     * This compatibility endpoint is retained for API clients that upload an independently generated student PDF. The current web PDF editor sends the student PDF together
     * with the main update request.
     *
     * @param lectureId             the id of the lecture to which the attachment video unit belongs
     * @param attachmentVideoUnitId the id of the attachment video unit to update
     * @param studentVersionFile    the file containing the student version of the attachment
     * @return the ResponseEntity with status 200 (OK) and with body the updated attachmentUnit
     */
    @FeatureUsage(UserFeature.LECTURE_SLIDE_PROCESSING)
    @PutMapping(value = "lectures/{lectureId}/attachment-video-units/{attachmentVideoUnitId}/student-version", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<AttachmentVideoUnitDTO> updateAttachmentVideoUnitStudentVersion(@PathVariable Long lectureId, @PathVariable Long attachmentVideoUnitId,
            @RequestParam("studentVersion") MultipartFile studentVersionFile) {

        AttachmentVideoUnit existingAttachmentUnit = attachmentVideoUnitRepository.findWithSlidesAndCompetenciesByIdElseThrow(attachmentVideoUnitId);
        checkAttachmentVideoUnitCourseAndLecture(existingAttachmentUnit, lectureId);
        Attachment attachment = existingAttachmentUnit.getAttachment();

        try {
            attachmentVideoUnitService.handleStudentVersionFile(studentVersionFile, attachment, existingAttachmentUnit.getId());
            return ResponseEntity.ok(AttachmentVideoUnitDTO.of(existingAttachmentUnit));
        }
        catch (Exception e) {
            log.error("Could not set the Student Version of the Attachment Video Unit", e);
            throw new InternalServerErrorException("Could not set the Student Version of the Attachment Video Unit");
        }
    }

    /**
     * Builds a transient {@link Attachment} carrying only the fields the client may set via the {@link AttachmentDTO} part.
     * The service copies these onto the managed attachment; the client never deserializes an entity directly.
     *
     * @param attachmentDTO the attachment part from the request, or {@code null} if none was sent
     * @return a new transient attachment, or {@code null} if {@code attachmentDTO} is {@code null}
     */
    private static Attachment toTransientAttachment(AttachmentDTO attachmentDTO) {
        if (attachmentDTO == null) {
            return null;
        }
        Attachment attachment = new Attachment();
        attachment.setName(attachmentDTO.name());
        attachment.setReleaseDate(attachmentDTO.releaseDate());
        attachment.setAttachmentType(attachmentDTO.attachmentType());
        // Preserve the client-provided link (used by URL-based attachments without a file upload); on file uploads the service overrides it
        attachment.setLink(attachmentDTO.link());
        return attachment;
    }

    /**
     * Checks that the attachment video unit belongs to the specified lecture.
     *
     * @param attachmentVideoUnit The attachment video unit to check
     * @param lectureId           The id of the lecture to check against
     */
    private void checkAttachmentVideoUnitCourseAndLecture(AttachmentVideoUnit attachmentVideoUnit, Long lectureId) {
        if (attachmentVideoUnit.getLecture() == null || attachmentVideoUnit.getLecture().getCourse() == null) {
            throw new BadRequestAlertException("Lecture unit must be associated to a lecture of a course", ENTITY_NAME, "lectureOrCourseMissing");
        }
        if (!attachmentVideoUnit.getLecture().getId().equals(lectureId)) {
            throw new BadRequestAlertException("Requested lecture unit is not part of the specified lecture", ENTITY_NAME, "lectureIdMismatch");
        }
    }

    /**
     * Checks that the lecture exists and is part of a course, and that the user is at least editor in the course
     *
     * @param lectureId The id of the lecture
     */
    private void checkLectureElseThrow(Long lectureId) {
        Lecture lecture = lectureRepository.findByIdWithLectureUnitsElseThrow(lectureId);
        if (lecture.getCourse() == null) {
            throw new BadRequestAlertException("Specified lecture is not part of a course", ENTITY_NAME, "courseMissing");
        }
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.EDITOR, lecture.getCourse(), null);
    }

    /**
     * Checks the file exists on the server and is a .pdf
     *
     * @param filePath the path of the file
     */
    private void checkFile(Path filePath) {
        if (!Files.exists(filePath)) {
            throw new EntityNotFoundException(ENTITY_NAME, filePath.toString());
        }
        if (!filePath.toString().endsWith(".pdf")) {
            throw new BadRequestAlertException("The file must be a pdf", ENTITY_NAME, "wrongFileType");
        }
    }

    /**
     * Validates the videoSource of a request payload.
     * <p>
     * Two checks, in order:
     * <ol>
     * <li>the scheme must be http or https. A videoSource is rendered into an {@code <iframe src>} in the client, so a
     * scheme such as {@code javascript:} would execute there. The client pipe that marks the URL as safe rejects the
     * same set, but the value is persisted and served to every viewer of the lecture, so it is refused on the way in
     * rather than only on the way out.</li>
     * <li>a URL on a recognized YouTube host must parse to a valid 11-character video id.</li>
     * </ol>
     * A blank or {@code null} source passes: the field is optional.
     *
     * @param videoSource the videoSource URL from the request payload
     */
    private void validateVideoSource(String videoSource) {
        if (videoSource == null || videoSource.isBlank()) {
            return;
        }
        if (!hasEmbeddableScheme(videoSource)) {
            throw new BadRequestAlertException("The video source must be an http or https URL", ENTITY_NAME, "invalidVideoSourceScheme");
        }
        if (youTubeUrlService.hasYouTubeHost(videoSource) && youTubeUrlService.extractYouTubeVideoId(videoSource).isEmpty()) {
            throw new BadRequestAlertException("Invalid YouTube URL format", ENTITY_NAME, "invalidYouTubeUrl");
        }
    }

    /**
     * Whether the given source carries a scheme that is safe to load into an embedding context.
     * <p>
     * Deliberately not implemented with {@code new URI(...)}. That parser rejects any URL containing a character which
     * would need percent-encoding, so a perfectly ordinary lecture recording link with a space or an umlaut in its path
     * came back as "not an http or https URL" — a rejection for the wrong reason, and one that had never been made
     * before. Only the scheme is of interest here, so only the scheme is read.
     *
     * @param videoSource a non-blank videoSource URL
     * @return true if the URL carries no scheme, or one that may be embedded
     */
    private static boolean hasEmbeddableScheme(String videoSource) {
        String candidate = videoSource.strip();
        // Browsers strip tabs and line breaks out of a URL before parsing it, so "java\nscript:alert(1)" reaches the
        // page as "javascript:alert(1)". Reject rather than normalise: normalising for the check while persisting the
        // original would just move the mismatch to the client. Nothing legitimate carries a control character.
        if (URL_CONTROL_CHARACTERS.matcher(candidate).find()) {
            return false;
        }
        Matcher scheme = URL_SCHEME.matcher(candidate);
        // A value with no scheme is accepted. "google.com" is a shape instances already store, so rejecting it would
        // refuse existing data, and it cannot execute: the client resolves it against the Artemis origin, where it is
        // at worst a broken frame. What this check exists to stop is a scheme that runs.
        return !scheme.find() || EMBEDDABLE_VIDEO_SOURCE_SCHEMES.contains(scheme.group(1).toLowerCase(Locale.ROOT));
    }

    /**
     * Validates that all hidden slide dates are not in the past
     */
    private boolean validateHiddenSlidesDates(List<HiddenPageInfoDTO> hiddenPages) {
        if (hiddenPages == null || hiddenPages.isEmpty()) {
            return true;
        }

        ZonedDateTime now = ZonedDateTime.now();
        for (HiddenPageInfoDTO page : hiddenPages) {
            if (page.date() != null && page.date().isBefore(now)) {
                return false;
            }
        }
        return true;
    }
}
