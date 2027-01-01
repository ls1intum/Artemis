package de.tum.cit.aet.artemis.core.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.api.ConversationFileAccessApi;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.config.CoreLegacyFileRestPaths;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.dto.FileUploadResponseDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ApiProfileNotPresentException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastStudentInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInLectureUnit.EnforceAtLeastTutorInLectureUnit;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.file.FileDownloadService;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.FileHttpRequestValidator;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.api.ExamUserApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.dto.ExamUserFilesDTO;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.fileupload.api.FileUploadApi;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.lecture.api.LectureAttachmentApi;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.api.SlideApi;
import de.tum.cit.aet.artemis.lecture.config.LectureApiNotPresentException;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentType;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.dto.AttachmentVideoUnitFileDTO;
import de.tum.cit.aet.artemis.lecture.dto.SlideFileDTO;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestionContent;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.repository.QuizQuestionRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Files.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.LECTURE_UNITS)
@RestController
@RequestMapping("api/core/")
public class FileResource {

    private static final Logger log = LoggerFactory.getLogger(FileResource.class);

    private static final int DAYS_TO_CACHE = 1;

    private static final CacheControl CONVERSATION_FILE_CACHE_CONTROL = CacheControl.maxAge(Duration.ofDays(DAYS_TO_CACHE)).cachePrivate();

    private enum AttachmentCachePolicy {

        NONE, PRIVATE_ONE_DAY;

        private Optional<CacheControl> cacheControl() {
            return switch (this) {
                case NONE -> Optional.empty();
                case PRIVATE_ONE_DAY -> Optional.of(CacheControl.maxAge(Duration.ofDays(DAYS_TO_CACHE)).cachePrivate());
            };
        }
    }

    /**
     * Maximum number of bytes allowed in a single PDF range response to prevent oversized range downloads.
     */
    private static final int MAX_PDF_RANGE_BYTES = 16 * 1024 * 1024;

    private final FileService fileService;

    private final FileDownloadService fileDownloadService;

    private final FileUploadService fileUploadService;

    private final ConversationFileAccessApi conversationFileAccessApi;

    private final Optional<LectureRepositoryApi> lectureRepositoryApi;

    private final Optional<FileUploadApi> fileUploadApi;

    private final Optional<LectureAttachmentApi> lectureAttachmentApi;

    private final Optional<SlideApi> slideApi;

    private final UserRepository userRepository;

    private final Optional<ExamUserApi> examUserApi;

    private final Optional<ExamAccessApi> examAccessApi;

    private final AuthorizationCheckService authorizationCheckService;

    private final QuizQuestionRepository quizQuestionRepository;

    private final CourseRepository courseRepository;

    private final Optional<LectureUnitApi> lectureUnitApi;

    public FileResource(FileUploadService fileUploadService, AuthorizationCheckService authorizationCheckService, FileService fileService, FileDownloadService fileDownloadService,
            Optional<LectureRepositoryApi> lectureRepositoryApi, Optional<FileUploadApi> fileUploadApi, Optional<LectureAttachmentApi> lectureAttachmentApi,
            Optional<SlideApi> slideApi, UserRepository userRepository, Optional<ExamUserApi> examUserApi, QuizQuestionRepository quizQuestionRepository,
            CourseRepository courseRepository, Optional<LectureUnitApi> lectureUnitApi, Optional<ExamAccessApi> examAccessApi,
            ConversationFileAccessApi conversationFileAccessApi) {
        this.fileUploadService = fileUploadService;
        this.conversationFileAccessApi = conversationFileAccessApi;
        this.fileService = fileService;
        this.fileDownloadService = fileDownloadService;
        this.lectureRepositoryApi = lectureRepositoryApi;
        this.lectureAttachmentApi = lectureAttachmentApi;
        this.slideApi = slideApi;
        this.userRepository = userRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.examUserApi = examUserApi;
        this.examAccessApi = examAccessApi;
        this.quizQuestionRepository = quizQuestionRepository;
        this.courseRepository = courseRepository;
        this.lectureUnitApi = lectureUnitApi;
        this.fileUploadApi = fileUploadApi;
    }

    /**
     * POST /markdown-file-upload : Upload a new file for markdown.
     *
     * @param file         The file to save
     * @param keepFileName specifies if original file name should be kept
     * @param courseId     The id of the course in which the file is used, the user needs at least the tutor role there
     * @return The path of the file
     */
    @FeatureUsage(UserFeature.MARKDOWN_UPLOADS)
    @PostMapping(value = "markdown-file-upload", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastTutorInCourse
    // The mapping names no content type, so the specification would describe a JSON body.
    @RequestBody(required = true, content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE, schema = @Schema(type = "object", requiredProperties = "file"), schemaProperties = @SchemaProperty(name = "file", schema = @Schema(type = "string", format = "binary"))))
    @Operation(summary = "Upload a file for a Markdown text of a course")
    @ApiResponse(responseCode = "201", description = "The file is stored.")
    @ApiResponse(responseCode = "400", description = "The file or the ID of the course is missing, the ID is not a number, or the file type is not allowed.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not at least a tutor of the course.", content = @Content)
    @ApiResponse(responseCode = "413", description = "The file is larger than the server accepts.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file could not be stored.", content = @Content)
    public ResponseEntity<FileUploadResponseDTO> saveMarkdownFile(@RequestParam(value = "file") MultipartFile file,
            @Parameter(description = "Whether the stored name contains the original file name.") @RequestParam(defaultValue = "false") boolean keepFileName,
            @Parameter(description = "The course whose text uses the file.") @RequestParam Long courseId) {
        log.debug("REST request to upload file for markdown: {}", file.getOriginalFilename());
        URI uri = fileUploadService.saveMarkdownFile(file, keepFileName);
        return ResponseEntity.created(uri).body(new FileUploadResponseDTO(uri.toString()));
    }

    /**
     * POST /files/courses/{courseId}/conversations/{conversationId} : Upload a new file for use in a conversation.
     *
     * @param file           The file to save. The size must not exceed Constants.MAX_FILE_SIZE_COMMUNICATION.
     * @param courseId       The ID of the course the conversation belongs to.
     * @param conversationId The ID of the conversation the file is used in.
     * @return The path of the file.
     */
    @FeatureUsage(UserFeature.MESSAGING)
    @PostMapping(value = "files/courses/{courseId}/conversations/{conversationId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudentInCourse
    // The mapping names no content type, so the specification would describe a JSON body.
    @RequestBody(required = true, content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE, schema = @Schema(type = "object", requiredProperties = "file"), schemaProperties = @SchemaProperty(name = "file", schema = @Schema(type = "string", format = "binary"))))
    @Operation(summary = "Upload a file for a message in a conversation")
    @ApiResponse(responseCode = "201", description = "The file is stored.")
    @ApiResponse(responseCode = "400", description = "The file is missing, its type is not allowed, its name is longer than 512 characters, or an ID is not a number.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not in the course, or may not use the files of the conversation.", content = @Content)
    @ApiResponse(responseCode = "413", description = "The file is larger than 5 MB.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file could not be stored.", content = @Content)
    public ResponseEntity<FileUploadResponseDTO> saveMarkdownFileForConversation(@RequestParam(value = "file") MultipartFile file, @PathVariable Long courseId,
            @PathVariable Long conversationId) {
        log.debug("REST request to upload file for markdown in conversation: {} for conversation {} in course {}", file.getOriginalFilename(), conversationId, courseId);
        if (file.getSize() > Constants.MAX_FILE_SIZE_COMMUNICATION) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "The file is too large. Maximum file size is " + Constants.MAX_FILE_SIZE_COMMUNICATION + " bytes.");
        }
        conversationFileAccessApi.checkCanAccessConversationFilesElseThrow(courseId, conversationId, userRepository.getUserIdElseThrow());
        URI uri = fileUploadService.saveConversationFile(file, courseId, conversationId);
        return ResponseEntity.created(uri).body(new FileUploadResponseDTO(uri.toString()));
    }

    /**
     * GET /files/courses/{courseId}/conversations/{conversationId}/{filename} : Get the markdown file with the given filename for the given conversation.
     *
     * @param courseId       The ID of the course the conversation belongs to.
     * @param conversationId The ID of the conversation the file is used in.
     * @param filename       The filename of the file to get.
     * @return The requested file, or 404 if the file doesn't exist. Only the browser of the user may cache the response.
     */
    @FeatureUsage(UserFeature.MESSAGING)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("files/courses/{courseId}/conversations/{conversationId}/{filename}")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<byte[]> getMarkdownFileForConversation(@PathVariable Long courseId, @PathVariable Long conversationId, @PathVariable String filename) {
        sanitizeFilenameElseThrow(filename);
        conversationFileAccessApi.checkCanReadConversationFileElseThrow(courseId, conversationId, filename, userRepository.getUser());
        log.debug("REST request to get file for markdown in conversation: File {} for conversation {} in course {}", filename, conversationId, courseId);

        var serverFilePath = FilePathConverter.getMarkdownFilePathForConversation(courseId, conversationId);
        var downloadName = fileUploadService.conversationDownloadName(courseId, conversationId, filename);
        return buildFileResponse(serverFilePath, filename, downloadName, CONVERSATION_FILE_CACHE_CONTROL, true);
    }

    /**
     * GET /files/markdown/:filename : Get the markdown file with the given filename
     *
     * @param filename The filename of the file to get
     * @return The requested file, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.MARKDOWN_UPLOADS)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("files/markdown/{filename}")
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getMarkdownFile(@PathVariable String filename) {
        log.debug("REST request to get file : {}", filename);
        sanitizeFilenameElseThrow(filename);
        return buildFileResponse(FilePathConverter.getMarkdownFilePath(), filename, 30);
    }

    /**
     * Pictures of a course quiz are only available for students once the quiz is released, those of an exam quiz once the exam content is available to them.
     *
     * @param questionId the owning question
     * @param itemId     the question-local item ID, or null for the background
     * @return the file name if present
     */
    @Nullable
    private String quizPicture(long questionId, @Nullable Long itemId) {
        var picture = quizQuestionRepository.findPictureByQuestionId(questionId).orElseThrow(() -> new EntityNotFoundException("QuizQuestion", questionId));
        if (picture.exerciseGroupId() != null) {
            examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class)).checkExamContentAvailableForStudentElseThrow(picture.exerciseId(),
                    userRepository.getUserWithCourseRolesAndAuthorities());
        }
        else {
            if (picture.courseId() == null) {
                throw new AccessForbiddenException();
            }
            boolean released = picture.releaseDate() == null || picture.releaseDate().isBefore(ZonedDateTime.now());
            authorizationCheckService.getCurrentUserWithCourseAccessElseThrow(picture.courseId(), released ? CourseRole.STUDENT : CourseRole.TEACHING_ASSISTANT);
        }
        if (itemId == null) {
            return picture.backgroundFilePath();
        }
        if (picture.content() instanceof DragAndDropQuestionContent content) {
            return content.getDragItems().stream().filter(item -> itemId.equals(item.getId())).findFirst().map(DragItem::getPictureFilePath).orElse(null);
        }
        return null;
    }

    /**
     * GET /files/drag-and-drop/questions/:questionId/backgrounds/:filename : Get the background file with the given name for the given drag and drop question
     *
     * @param questionId ID of the drag and drop question, the file belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.QUIZ_LIVE)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping({ "files/drag-and-drop/questions/{questionId}/backgrounds/*", CoreLegacyFileRestPaths.DRAG_AND_DROP_BACKGROUND })
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getDragAndDropBackgroundFile(@PathVariable Long questionId) {
        log.debug("REST request to get background for drag and drop question : {}", questionId);
        String backgroundFilePath = quizPicture(questionId, null);
        if (backgroundFilePath == null) {
            throw new EntityNotFoundException("Drag and drop question " + questionId + " has no background file");
        }
        return responseEntityForFilePath(new FileSystemLocation.DragAndDropBackground(backgroundFilePath).path());
    }

    /**
     * GET /files/drag-and-drop/questions/:questionId/drag-items/:dragItemId/:filename : Get the drag item file with the given name for the given drag item.
     * <p>
     * The drag item id is question-scoped (drag items are stored inside the question's JSON content, not as their own entity), so the owning question id is part of the path.
     * Access
     * control resolves through the question, mirroring the drag-and-drop background endpoint. A mapping keyed on the drag item alone is not possible for the same reason: the id
     * does not identify a drag item globally, so there would be nothing to authorize against. The question id is not stored anywhere near the picture: {@code DragItem} holds
     * the filename alone, and the owning question supplies its id when the URL is built, in {@code DragItemDTO#of}.
     *
     * @param questionId ID of the drag and drop question the drag item belongs to
     * @param dragItemId question-scoped ID of the drag item, the file belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.QUIZ_LIVE)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("files/drag-and-drop/questions/{questionId}/drag-items/{dragItemId}/*")
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getDragItemFile(@PathVariable Long questionId, @PathVariable Long dragItemId) {
        log.debug("REST request to get file for drag item {} of question {}", dragItemId, questionId);
        String pictureFilePath = quizPicture(questionId, dragItemId);
        if (pictureFilePath == null) {
            throw new EntityNotFoundException("Drag item " + dragItemId + " has no picture file");
        }
        return responseEntityForFilePath(new FileSystemLocation.DragItem(pictureFilePath).path());
    }

    /**
     * GET /files/file-upload/submission/:submissionId/:filename : Get the file upload exercise submission file
     *
     * @param submissionId id of the submission, the file belongs to
     * @param exerciseId   id of the exercise, the file belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.FILE_UPLOAD_EXERCISES)
    @GetMapping("files/file-upload-exercises/{exerciseId}/submissions/{submissionId}/*")
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getFileUploadSubmission(@PathVariable Long exerciseId, @PathVariable Long submissionId) {
        log.debug("REST request to get file for file upload submission : {}", exerciseId);

        FileUploadApi api = fileUploadApi.orElseThrow(() -> new ApiProfileNotPresentException(FileUploadApi.class, PROFILE_CORE));
        FileUploadSubmission submission = api.findWithTeamStudentsAndParticipationAndExerciseByIdAndExerciseIdElseThrow(submissionId, exerciseId);
        FileUploadExercise exercise = (FileUploadExercise) submission.getParticipation().getExercise();

        // check if the participation is a StudentParticipation before the following cast
        if (!(submission.getParticipation() instanceof StudentParticipation)) {
            return ResponseEntity.badRequest().build();
        }
        // user or team members that submitted the exercise
        Set<User> usersOfTheSubmission = ((StudentParticipation) submission.getParticipation()).getStudents();
        if (usersOfTheSubmission.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }

        User requestingUser = userRepository.getUserWithAuthorities();
        // auth check - either the user that submitted the exercise or the requesting user is at least a tutor for the exercise
        if (!usersOfTheSubmission.contains(requestingUser) && !authorizationCheckService.isAtLeastTeachingAssistantForExercise(exercise)) {
            throw new AccessForbiddenException();
        }

        return buildFileResponse(new FileSystemLocation.FileUploadSubmission(exerciseId, submissionId, submission.getFilePath()).path(), false);
    }

    /**
     * GET /files/courses/:courseId/icons/:filename : Get the course image
     *
     * @param courseId ID of the course, the image belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.COURSE_DASHBOARD)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping({ "files/courses/{courseId}/icons/*", CoreLegacyFileRestPaths.COURSE_ICON })
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getCourseIcon(@PathVariable Long courseId) {
        log.debug("REST request to get icon for course : {}", courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        // A course without an icon has no file to serve; building the location from a null filename would end in a 500 instead of a 404.
        if (course.getCourseIcon() == null) {
            throw new EntityNotFoundException("CourseIcon", courseId);
        }
        // NOTE: we do not enforce a check if the user is a student in the course here, because the course icon is not criticial and we do not want to waste resources
        return responseEntityForFilePath(new FileSystemLocation.CourseIcon(course.getCourseIcon()).path());
    }

    /**
     * GET /files/users/:userId/profile-pictures/:filename : Get the user image
     *
     * @param userId ID of the user the image belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.ACCOUNT_SETTINGS)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping({ "files/users/{userId}/profile-pictures/*", CoreLegacyFileRestPaths.PROFILE_PICTURE })
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getProfilePicture(@PathVariable Long userId) {
        log.debug("REST request to get profile picture for user : {}", userId);
        User user = userRepository.findByIdElseThrow(userId);
        // A client can still hold the URL of a picture the user has removed since
        if (user.getImageUrl() == null) {
            throw new EntityNotFoundException("ProfilePicture", userId);
        }
        return responseEntityForFilePath(new FileSystemLocation.ProfilePicture(user.getImageUrl()).path());
    }

    /**
     * GET /files/exam-users/:examUserId/signatures/:filename : Get the exam user signature
     *
     * @param examUserId ID of the exam user, the image belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.EXAM_ATTENDANCE)
    @GetMapping({ "files/exam-users/{examUserId}/signatures/*", CoreLegacyFileRestPaths.EXAM_USER_SIGNATURE })
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<byte[]> getUserSignature(@PathVariable Long examUserId) {
        log.debug("REST request to get signature for exam user : {}", examUserId);
        ExamUserApi api = examUserApi.orElseThrow(() -> new ExamApiNotPresentException(ExamUserApi.class));

        ExamUserFilesDTO examUser = api.findFilesByIdElseThrow(examUserId);
        authorizationCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, examUser.courseId());

        String signingImagePath = examUser.signingImagePath();
        if (signingImagePath == null) {
            throw new EntityNotFoundException("ExamUserSignature", examUserId);
        }
        return buildFileResponse(new FileSystemLocation.ExamUserSignature(signingImagePath).path(), 30);
    }

    /**
     * GET /files/exam-users/:examUserId/:filename : Get the image of exam user
     *
     * @param examUserId ID of the exam user, the image belongs to
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @FeatureUsage(UserFeature.EXAM_ATTENDANCE)
    @GetMapping({ "files/exam-users/{examUserId}/*", CoreLegacyFileRestPaths.EXAM_USER_IMAGE })
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<byte[]> getExamUserImage(@PathVariable long examUserId) {
        log.debug("REST request to get image for exam user : {}", examUserId);
        ExamUserApi api = examUserApi.orElseThrow(() -> new ExamApiNotPresentException(ExamUserApi.class));

        ExamUserFilesDTO examUser = api.findFilesByIdElseThrow(examUserId);
        authorizationCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, examUser.courseId());

        String studentImagePath = examUser.studentImagePath();
        if (studentImagePath == null) {
            throw new EntityNotFoundException("ExamUserImage", examUserId);
        }
        return buildFileResponse(new FileSystemLocation.ExamUserImage(examUserId, studentImagePath).path(), 30);
    }

    /**
     * GET /files/attachments/lectures/:lectureId/:filename : Get a file of one of the lecture's attachments, addressed by the lecture
     * <p>
     * Attachments are no longer attached to a lecture directly, and the ones that were now belong to an attachment video unit. Their files stayed under
     * {@code uploads/attachments/lecture/{lectureId}} because a changelog cannot move files, and the links to them that instructors wrote into markdown over the years point
     * here. The route resolves the attachment through the units of the lecture and lets the attachment say where its own file is, so it keeps answering after
     * {@code MigrationEntry20260907_175735} has moved that file into the unit's directory.
     * <p>
     * The response may be stored in a private cache for one day and is revalidated via Last-Modified after it becomes stale.
     *
     * @param lectureId      ID of the lecture, the attachment belongs to
     * @param attachmentName the filename of the file
     * @param requestHeaders request headers, used for optional HTTP range requests
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @GetMapping({ "files/attachments/lectures/{lectureId}/{attachmentName}", CoreLegacyFileRestPaths.LECTURE_ATTACHMENT })
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getLectureAttachment(@PathVariable Long lectureId, @PathVariable String attachmentName, @RequestHeader HttpHeaders requestHeaders) {
        log.debug("REST request to get lecture attachment : {}", attachmentName);
        LectureAttachmentApi api = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));

        List<AttachmentVideoUnitFileDTO> lectureAttachments = api.findFilesInLecture(lectureId);
        // The oldest match wins, rather than whichever row the query happened to return first. All this URL carries is the display name, which nothing makes unique within a
        // lecture, so two attachments can answer to it. Until the files were moved out of the lecture directory the candidates were narrowed to the ones stored under it,
        // which usually left one; that filter cannot survive the move, so the tie is broken here instead. The lowest id is the oldest attachment, which is the one a link
        // written years ago was written for.
        AttachmentVideoUnitFileDTO attachment = lectureAttachments.stream().filter(lectureAttachment -> lectureAttachment.name().equals(FilenameUtils.getBaseName(attachmentName)))
                .min(Comparator.comparing(AttachmentVideoUnitFileDTO::attachmentId)).orElseThrow(() -> new EntityNotFoundException("Attachment", attachmentName));

        // check if the user is authorized to access the requested attachment and the unit it belongs to. The user is loaded once for all checks.
        User user = userRepository.getUserWithCourseRolesAndAuthorities();
        checkAttachmentAndUnitAvailableOrThrow(attachment, user);

        // Users below teaching assistant receive the version without hidden slides, like on the route of the unit
        if (!authorizationCheckService.isAtLeastTeachingAssistantInCourse(attachment.courseId(), user)) {
            return buildStudentVersionResponse(api, attachment, requestHeaders);
        }

        return buildAttachmentFileResponse(storedFileLocationElseThrow(attachment), attachment.downloadFilename(), AttachmentCachePolicy.PRIVATE_ONE_DAY, requestHeaders);
    }

    /**
     * GET /files/attachments/lectures/{lectureId}/merge-pdf : Get the lecture units
     * PDF attachments merged
     *
     * @param lectureId       ID of the lecture, the lecture units belongs to
     * @param markAsCompleted whether the user completes the merged lecture units. The default is only meant for the iOS and Android apps: a GET request must not write, so
     *                            other clients send false and use {@link #completeMergedLecturePdfUnits(Long)}. Remove the parameter as soon as the apps do the same.
     * @return The merged PDF file, 403 if the logged-in user is not allowed to
     *         access it, or 404 if the files to be merged do not exist
     */
    @GetMapping("files/attachments/lectures/{lectureId}/merge-pdf")
    @EnforceAtLeastStudent
    @Operation(summary = "Download the PDF files of a lecture as one file", description = "Contains the PDF files that the user may see, in the order of the lecture. Only files whose name ends in .pdf in lower case count as PDF files. Changes nothing unless markAsCompleted is true.")
    @ApiResponse(responseCode = "200", description = "The merged PDF file.", content = @Content(mediaType = MediaType.APPLICATION_PDF_VALUE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "The ID is not a number, or markAsCompleted is neither true nor false.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not in the course of the lecture.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no such lecture, or it has no PDF file that the user may see.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The files could not be merged.", content = @Content)
    public ResponseEntity<byte[]> getLecturePdfAttachmentsMerged(@PathVariable Long lectureId,
            @Parameter(description = "Whether the units that hold the files count as completed afterwards. Only the apps for iOS and Android rely on the default. Other clients send false and store the completion with a second request.") @RequestParam(defaultValue = "true") boolean markAsCompleted) {
        log.debug("REST request to get merged pdf files for a lecture with id : {}", lectureId);
        LectureRepositoryApi api = lectureRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureRepositoryApi.class));
        LectureUnitApi unitApi = lectureUnitApi.orElseThrow(() -> new LectureApiNotPresentException(LectureUnitApi.class));
        LectureAttachmentApi attachmentApi = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));

        User user = userRepository.getUserWithCourseRolesAndAuthorities();
        List<AttachmentVideoUnit> lectureAttachments = findUnitsOfMergedPdfElseThrow(lectureId, user);

        attachmentApi.ensureStudentVersionsAvailable(lectureAttachments);

        // Modified to use studentVersion if available
        List<Path> attachmentLinks = lectureAttachments.stream().map(unit -> {
            Attachment attachment = unit.getAttachment();
            // The attachment says where its own file is: a unit created for an attachment that used to hang off a lecture still has it under that lecture's directory.
            if (attachment.getStudentVersion() != null) {
                return new FileSystemLocation.StudentVersionSlides(unit.getId(), attachment.getStudentVersion()).path();
            }
            return attachment.fileLocation().orElseThrow().path();
        }).toList();

        if (attachmentLinks.isEmpty() || attachmentLinks.stream().anyMatch(path -> !Files.isRegularFile(path))) {
            return ResponseEntity.notFound().build();
        }

        Optional<byte[]> file = FileUtil.mergePdfFiles(attachmentLinks, api.getLectureTitle(lectureId));
        if (file.isEmpty()) {
            log.error("Failed to merge PDF lecture units for lecture with id {}", lectureId);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }

        if (markAsCompleted) {
            unitApi.setCompletedForAllLectureUnits(lectureAttachments, user);
        }
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(file.get());
    }

    /**
     * PUT /files/attachments/lectures/{lectureId}/merge-pdf/completion : Mark the lecture units whose files are in the merged PDF as completed. The client calls it after the
     * download.
     *
     * @param lectureId ID of the lecture, the lecture units belongs to
     * @return 200, or 403 if the logged-in user is not allowed to access the lecture
     */
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @PutMapping("files/attachments/lectures/{lectureId}/merge-pdf/completion")
    @EnforceAtLeastStudent
    @Operation(summary = "Complete the lecture units of the merged PDF file", description = "The client calls this after the download. It completes the units whose files the merged PDF holds for the user.")
    @ApiResponse(responseCode = "200", description = "The units count as completed.")
    @ApiResponse(responseCode = "400", description = "The ID is not a number.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not in the course of the lecture.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no such lecture, or it has no unit with a file.", content = @Content)
    public ResponseEntity<Void> completeMergedLecturePdfUnits(@PathVariable Long lectureId) {
        log.debug("REST request to complete the lecture units of the merged pdf file for a lecture with id : {}", lectureId);
        LectureUnitApi unitApi = lectureUnitApi.orElseThrow(() -> new LectureApiNotPresentException(LectureUnitApi.class));
        User user = userRepository.getUserWithCourseRolesAndAuthorities();
        unitApi.setCompletedForAllLectureUnits(findUnitsOfMergedPdfElseThrow(lectureId, user), user);
        return ResponseEntity.ok().build();
    }

    /** Finds the units with a stored PDF file that the user may see. */
    private List<AttachmentVideoUnit> findUnitsOfMergedPdfElseThrow(long lectureId, User user) {
        LectureRepositoryApi api = lectureRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureRepositoryApi.class));
        LectureAttachmentApi attachmentApi = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));
        Lecture lecture = api.findByIdElseThrow(lectureId);

        authorizationCheckService.checkHasAtLeastRoleForLectureElseThrow(Role.STUDENT, lecture, user);

        // Below teaching assistant, a unit contributes only if its attachment is available as well, as on the routes that serve a single attachment
        boolean staff = authorizationCheckService.isAtLeastTeachingAssistantInCourse(lecture.getCourse(), user);
        return attachmentApi.findAllByLectureIdAndAttachmentTypeElseThrow(lectureId, AttachmentType.FILE).stream()
                .filter(unit -> authorizationCheckService.isAllowedToSeeLectureUnit(unit, user) && (staff || unit.getAttachment().isVisibleToStudents())
                        && "pdf".equals(StringUtils.substringAfterLast(unit.getAttachment().getLink(), ".")))
                // External PDF links contribute no stored file and must not be marked complete by downloading the lecture's own PDFs.
                .filter(unit -> unit.getAttachment().getStudentVersion() != null || unit.getAttachment().fileLocation().isPresent()).toList();
    }

    /**
     * GET files/attachments/attachment-video-units/:attachmentVideoUnitId/:filename : Get the lecture unit attachment
     * Accesses to this endpoint are created by the server itself in the FilePathService
     * The response may be stored in a private cache for one day and is revalidated via Last-Modified after it becomes stale.
     *
     * @param attachmentVideoUnitId ID of the attachment video unit, the attachment belongs to
     * @param requestHeaders        request headers, used for optional HTTP range requests
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @GetMapping({ "files/attachments/attachment-video-units/{attachmentVideoUnitId}/*", CoreLegacyFileRestPaths.ATTACHMENT_VIDEO_UNIT_FILE })
    @EnforceAtLeastTutorInLectureUnit(resourceIdFieldName = "attachmentVideoUnitId")
    public ResponseEntity<byte[]> getAttachmentVideoUnitAttachment(@PathVariable Long attachmentVideoUnitId, @RequestHeader HttpHeaders requestHeaders) {
        log.debug("REST request to get the file for attachment video unit {} for tutors", attachmentVideoUnitId);
        LectureAttachmentApi api = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));

        AttachmentVideoUnitFileDTO attachment = api.findFileOfAttachmentVideoUnitElseThrow(attachmentVideoUnitId);

        // check if the user is authorized to access the requested attachment video unit
        checkAttachmentAuthorizationOrThrow(attachment, null);
        return buildAttachmentFileResponse(storedFileLocationElseThrow(attachment), attachment.downloadFilename(), AttachmentCachePolicy.PRIVATE_ONE_DAY, requestHeaders);
    }

    /**
     * GET files/courses/{courseId}/attachment-video-units/{attachmentVideoUnitId} : Returns the file associated with the
     * given attachmentVideoUnit ID as a downloadable resource
     *
     * @param courseId              The ID of the course that the Attachment belongs to
     * @param attachmentVideoUnitId the ID of the attachment to retrieve
     * @param requestHeaders        request headers, used for optional HTTP range requests
     * @return ResponseEntity containing the file as a resource
     */
    @FeatureUsage(UserFeature.LECTURE_AUTHORING)
    @GetMapping("files/courses/{courseId}/attachment-video-units/{attachmentVideoUnitId}")
    @EnforceAtLeastEditorInCourse
    @Operation(summary = "Download the file of an attachment video unit", description = "For editors, so the file contains hidden slides too. Requests for a part of the file and conditional requests work as usual in HTTP and are not described here.")
    @ApiResponse(responseCode = "200", description = "The file, with its name in the Filename header.", content = @Content(mediaType = MediaType.ALL_VALUE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "400", description = "An ID is not a number.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The user is not at least an editor of the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = "There is no such unit in the course, or it has no attachment with a stored file.", content = @Content)
    @ApiResponse(responseCode = "500", description = "The file could not be read.", content = @Content)
    public ResponseEntity<byte[]> getAttachmentVideoUnitFile(@PathVariable Long courseId, @PathVariable Long attachmentVideoUnitId,
            @Parameter(hidden = true) @RequestHeader HttpHeaders requestHeaders) {
        log.debug("REST request to get the file for attachment video unit {} for editors", attachmentVideoUnitId);
        LectureAttachmentApi api = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));
        AttachmentVideoUnitFileDTO attachment = api.findFileOfAttachmentVideoUnitElseThrow(attachmentVideoUnitId);
        if (attachment.courseId() != courseId) {
            throw new EntityNotFoundException("This attachment video unit does not exist in this course.");
        }

        return buildAttachmentFileResponse(storedFileLocationElseThrow(attachment), attachment.downloadFilename(), AttachmentCachePolicy.NONE, requestHeaders);
    }

    /**
     * GET files/attachments/attachment-video-units/{attachmentVideoUnitId}/slide/{slideNumber} : Get the lecture unit attachment slide by slide number
     *
     * @param attachmentVideoUnitId ID of the attachment video unit, the attachment belongs to
     * @param slideNumber           the slideNumber of the file
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @GetMapping({ "files/attachments/attachment-video-units/{attachmentVideoUnitId}/slide/{slideNumber}", CoreLegacyFileRestPaths.ATTACHMENT_VIDEO_UNIT_SLIDE })
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getAttachmentVideoUnitAttachmentSlide(@PathVariable Long attachmentVideoUnitId, @PathVariable String slideNumber) {
        log.debug("REST request to get the slide {} in attachment video unit {}", slideNumber, attachmentVideoUnitId);
        LectureAttachmentApi api = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));
        SlideApi sApi = slideApi.orElseThrow(() -> new LectureApiNotPresentException(SlideApi.class));

        checkAttachmentAndUnitAvailableOrThrow(api.findFileOfAttachmentVideoUnitElseThrow(attachmentVideoUnitId), userRepository.getUserWithCourseRolesAndAuthorities());

        int sNumber = Integer.parseInt(slideNumber);

        SlideFileDTO slide = sApi.findFileOfCurrentSlide(attachmentVideoUnitId, sNumber).orElseThrow(() -> new EntityNotFoundException("Slide", (long) sNumber));

        return getSlideResponse(slide, sNumber);
    }

    /**
     * GET files/slides/{slideId} : Get the lecture unit attachment slide by slide id
     *
     * @param slideId the id of the slide that wanted to be retrieved
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @GetMapping("files/slides/{slideId}")
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getSlideById(@PathVariable long slideId) {
        log.debug("REST request to get the slide with id {}", slideId);
        SlideApi api = slideApi.orElseThrow(() -> new LectureApiNotPresentException(SlideApi.class));

        SlideFileDTO slide = api.findSlideFileByIdElseThrow(slideId);

        // The slide is requested on its own, so the attachment and the unit it belongs to decide whether it is available for this request, as for the lecture attachment
        LectureAttachmentApi attachmentApi = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));
        checkAttachmentAndUnitAvailableOrThrow(attachmentApi.findFileOfAttachmentVideoUnitElseThrow(slide.attachmentVideoUnitId()),
                userRepository.getUserWithCourseRolesAndAuthorities());

        return getSlideResponse(slide, slideId);
    }

    /**
     * GET files/slides/{slideIdOrNumber} : Get the lecture unit attachment slide by slide id or number
     *
     * @param slideIdOrNumber the id or number of the slide that wanted to be retrieved
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    private ResponseEntity<byte[]> getSlideResponse(SlideFileDTO slide, long slideIdOrNumber) {
        if (slide.hidden() != null) {
            throw new AccessForbiddenException("Slide is hidden");
        }

        // A slide image is always a rendered PNG, so a stored value naming anything else belongs to a slide whose image was never written.
        String filename = FileSystemLocation.filenameOf(slide.slideImagePath());
        if (!filename.endsWith(".png")) {
            throw new EntityNotFoundException("Slide", slideIdOrNumber);
        }

        return buildFileResponse(new FileSystemLocation.Slide(slide.attachmentVideoUnitId(), slide.slideNumber(), filename).path(), false);
    }

    /**
     * GET files/attachments/attachment-video-units/{attachmentVideoUnitId}/student/* : Get the student version of attachment video unit by attachment video unit id
     * The response may be stored in a private cache for one day. The student-version path changes whenever the derived PDF is regenerated, so changed content uses a new cache key.
     *
     * @param attachmentVideoUnitId ID of the attachment video unit, the student version belongs to
     * @param requestHeaders        request headers, used for optional HTTP range requests
     * @return The requested file, 403 if the logged-in user is not allowed to access it, or 404 if the file doesn't exist
     */
    @GetMapping({ "files/attachments/attachment-video-units/{attachmentVideoUnitId}/student/*", CoreLegacyFileRestPaths.ATTACHMENT_VIDEO_UNIT_STUDENT_VERSION })
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getAttachmentVideoUnitStudentVersion(@PathVariable long attachmentVideoUnitId, @RequestHeader HttpHeaders requestHeaders) {
        log.debug("REST request to get the student version of attachment video unit : {}", attachmentVideoUnitId);
        LectureAttachmentApi api = lectureAttachmentApi.orElseThrow(() -> new LectureApiNotPresentException(LectureAttachmentApi.class));

        AttachmentVideoUnitFileDTO attachment = api.findFileOfAttachmentVideoUnitElseThrow(attachmentVideoUnitId);
        checkAttachmentAndUnitAvailableOrThrow(attachment, userRepository.getUserWithCourseRolesAndAuthorities());

        return buildStudentVersionResponse(api, attachment, requestHeaders);
    }

    /** Serves the version without hidden slides, or the full file if it hides no slides. */
    private ResponseEntity<byte[]> buildStudentVersionResponse(LectureAttachmentApi api, AttachmentVideoUnitFileDTO attachment, HttpHeaders requestHeaders) {
        Path file = attachment.studentVersionLocation().map(FileSystemLocation::path).orElseGet(() -> {
            api.ensureStudentVersionAvailable(attachment.attachmentVideoUnitId());
            return storedFileLocationElseThrow(attachment);
        });
        return buildAttachmentFileResponse(file, attachment.downloadFilename(), AttachmentCachePolicy.PRIVATE_ONE_DAY, requestHeaders);
    }

    /**
     * Where an attachment's file lies, for an endpoint that serves that file.
     * <p>
     * An attachment may point at a document hosted elsewhere, and such an attachment has no file to serve: the client follows the link itself. Answering with the location its
     * last path segment resolves to would serve whichever unrelated attachment file happens to share that filename, under this attachment's visibility, so this is a 404
     * instead. See {@link AttachmentVideoUnitFileDTO#fileLocation()}.
     *
     * @param attachment the attachment whose file was requested
     * @return the location of the file on disk
     */
    private static Path storedFileLocationElseThrow(AttachmentVideoUnitFileDTO attachment) {
        return attachment.fileLocation().orElseThrow(() -> new EntityNotFoundException("Stored file of attachment", attachment.attachmentId())).path();
    }

    /**
     * Parses HTTP range headers and maps malformed range syntax to a client error response.
     *
     * @param requestHeaders request headers that may contain a Range entry
     * @return parsed list of HTTP ranges (empty if no Range header was sent)
     */
    private List<HttpRange> parseRequestedRangesOrThrowBadRequest(HttpHeaders requestHeaders) {
        String rangeHeader = requestHeaders.getFirst(HttpHeaders.RANGE);
        try {
            return HttpRange.parseRanges(rangeHeader);
        }
        catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Range header", ex);
        }
    }

    /**
     * Builds an attachment response for a path that already contains the filename.
     *
     * @param path            file path including the file name
     * @param replaceFilename replaces the downloaded file's name, if provided
     * @param cachePolicy     cache policy for the response
     * @param requestHeaders  request headers used for conditional and range requests
     * @return response entity for full or partial attachment download
     */
    private ResponseEntity<byte[]> buildAttachmentFileResponse(Path path, Optional<String> replaceFilename, AttachmentCachePolicy cachePolicy, HttpHeaders requestHeaders) {
        return buildAttachmentFileResponse(path.getParent(), path.getFileName().toString(), replaceFilename, cachePolicy, requestHeaders);
    }

    /**
     * Builds an attachment response for the given directory and filename with optional range support.
     * Private cached responses remain fresh for one day and vary by authentication headers so browser entries are isolated between login sessions. Conditional requests are
     * answered before the file body is read. Range requests are only honored when an optional If-Range date matches the current file timestamp.
     *
     * @param path            directory path of the file
     * @param filename        file name to serve from {@code path}
     * @param replaceFilename replaces the downloaded file's name, if provided
     * @param cachePolicy     cache policy for the response
     * @param requestHeaders  request headers used for conditional and range requests
     * @return response entity for full or partial attachment download
     */
    private ResponseEntity<byte[]> buildAttachmentFileResponse(Path path, String filename, Optional<String> replaceFilename, AttachmentCachePolicy cachePolicy,
            HttpHeaders requestHeaders) {
        Path actualPath = path.resolve(filename);
        long lastModified = FileHttpRequestValidator.getLastModified(actualPath);
        if (lastModified >= 0 && FileHttpRequestValidator.isNotModified(requestHeaders, lastModified)) {
            // The container sends no content type with a 304, but the security headers are chosen by it, and browsers copy them onto the cached file
            var response = ResponseEntity.status(HttpStatus.NOT_MODIFIED).lastModified(lastModified).contentType(fileDownloadService.getMediaTypeFromFilename(filename));
            Optional<CacheControl> cacheControl = cachePolicy.cacheControl();
            if (cacheControl.isPresent()) {
                response = response.cacheControl(cacheControl.orElseThrow()).varyBy(HttpHeaders.AUTHORIZATION, HttpHeaders.COOKIE);
            }
            return response.build();
        }

        List<HttpRange> ranges = parseRequestedRangesOrThrowBadRequest(requestHeaders);
        if (!ranges.isEmpty() && !FileHttpRequestValidator.ifRangeMatches(requestHeaders, lastModified)) {
            ranges = List.of();
        }

        var payload = fileDownloadService.prepareAttachmentDownload(path, filename, replaceFilename, ranges, MAX_PDF_RANGE_BYTES);
        var response = ResponseEntity.status(payload.status()).headers(payload.headers()).contentType(payload.mediaType()).header("filename", filename)
                .contentLength(payload.content().length);
        if (payload.contentRange().isPresent()) {
            response = response.header(HttpHeaders.CONTENT_RANGE, payload.contentRange().get());
        }
        Optional<CacheControl> cacheControl = cachePolicy.cacheControl();
        if (cacheControl.isPresent()) {
            response = response.cacheControl(cacheControl.orElseThrow()).varyBy(HttpHeaders.AUTHORIZATION, HttpHeaders.COOKIE);
        }
        if (lastModified >= 0 && (payload.status() == HttpStatus.OK || payload.status() == HttpStatus.PARTIAL_CONTENT)) {
            response = response.lastModified(lastModified);
        }
        return response.body(payload.content());
    }

    /**
     * Builds the response with headers, body and content type for specified path containing the file name
     *
     * @param path  to the file including the file name
     * @param cache true if the response should contain a header that allows caching; false otherwise
     * @return response entity
     */
    private ResponseEntity<byte[]> buildFileResponse(Path path, boolean cache) {
        return buildFileResponse(path.getParent(), path.getFileName().toString(), Optional.empty(), cache);
    }

    /**
     * Builds the response with headers, body and content type for specified path containing the file name
     *
     * @param path      to the file including the file name
     * @param cacheDays the number of days to cache the response
     * @return response entity
     */
    private ResponseEntity<byte[]> buildFileResponse(Path path, int cacheDays) {
        return buildFileResponse(path.getParent(), path.getFileName().toString(), Optional.empty(), cacheDays);
    }

    /**
     * Builds the response with headers, body and content type for specified path containing the file name
     *
     * @param path      to the file including the file name
     * @param filename  the name of the file
     * @param cacheDays the number of days to cache the response
     * @return response entity
     */
    private ResponseEntity<byte[]> buildFileResponse(Path path, String filename, int cacheDays) {
        return buildFileResponse(path, filename, Optional.empty(), cacheDays);
    }

    /**
     * Builds the response with headers, body and content type for specified path and file name
     *
     * @param path            to the file
     * @param filename        the name of the file
     * @param replaceFilename replaces the downloaded file's name, if provided
     * @param cache           true if the response should contain a header that allows caching; false otherwise
     * @return response entity
     */
    private ResponseEntity<byte[]> buildFileResponse(Path path, String filename, Optional<String> replaceFilename, boolean cache) {
        return buildFileResponse(path, filename, replaceFilename, cache ? DAYS_TO_CACHE : 0);
    }

    /**
     * Builds the response with headers, body and content type for specified path and file name
     *
     * @param path            to the file
     * @param filename        the name of the file
     * @param replaceFilename replaces the downloaded file's name, if provided
     * @param cacheDays       the number of days to cache the response (0 for no caching)
     * @return response entity
     */
    private ResponseEntity<byte[]> buildFileResponse(Path path, String filename, Optional<String> replaceFilename, int cacheDays) {
        return buildFileResponse(path, filename, replaceFilename, cacheDays > 0 ? CacheControl.maxAge(Duration.ofDays(cacheDays)).cachePublic() : null, false);
    }

    /**
     * Builds the response with headers, body and content type for specified path and file name
     *
     * @param path                to the file
     * @param filename            the name of the file
     * @param replaceFilename     replaces the downloaded file's name, if provided
     * @param cacheControl        the caching policy of the response, or null for none
     * @param varyByAuthorization true if a cached response depends on who asks, which is the case when the access to the file is checked per user
     * @return response entity
     */
    private ResponseEntity<byte[]> buildFileResponse(Path path, String filename, Optional<String> replaceFilename, CacheControl cacheControl, boolean varyByAuthorization) {
        try {
            Path actualPath = path.resolve(filename);
            byte[] file = fileService.getFileForPath(actualPath);
            if (file == null) {
                return ResponseEntity.notFound().build();
            }

            HttpHeaders headers = fileDownloadService.createFileHeaders(filename, replaceFilename);

            var response = ResponseEntity.ok().headers(headers).contentType(fileDownloadService.getMediaTypeFromFilename(filename)).header("filename", filename);
            if (cacheControl != null) {
                response = response.cacheControl(cacheControl);
            }
            if (varyByAuthorization) {
                response = response.varyBy(HttpHeaders.AUTHORIZATION, HttpHeaders.COOKIE);
            }
            return response.body(file);
        }
        catch (IOException ex) {
            log.error("Failed to download file: {} on path: {}", filename, path, ex);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * Checks that the user may access the attachment: students only after its release.
     *
     * @param attachment the attachment to access
     * @param user       the user to check, or null for the logged-in user
     */
    private void checkAttachmentAuthorizationOrThrow(AttachmentVideoUnitFileDTO attachment, @Nullable User user) {
        boolean allowed = attachment.isAttachmentVisibleToStudents() ? authorizationCheckService.isAtLeastStudentInCourse(attachment.courseId(), user)
                : authorizationCheckService.isAtLeastTeachingAssistantInCourse(attachment.courseId(), user);
        if (!allowed) {
            throw new AccessForbiddenException("Course", attachment.courseId());
        }
    }

    /**
     * Checks that the user may access the content of the attachment of a unit: the attachment has to be available for the user, and so does the unit that holds it.
     * Every route that serves content of a unit to students applies this one check, so that the release dates of the attachment and of the unit decide alike on all of them.
     *
     * @param attachment the attachment that holds the requested content
     * @param user       the user to check
     */
    private void checkAttachmentAndUnitAvailableOrThrow(AttachmentVideoUnitFileDTO attachment, User user) {
        checkAttachmentAuthorizationOrThrow(attachment, user);
        if (!attachment.isUnitVisibleToStudents() && !authorizationCheckService.isAtLeastTeachingAssistantInCourse(attachment.courseId(), user)) {
            throw new AccessForbiddenException("AttachmentVideoUnit", attachment.attachmentVideoUnitId());
        }
    }

    /**
     * Reads the file and turns it into a ResponseEntity
     *
     * @param filePath the path for the file to read
     * @return ResponseEntity with status 200 and the file as byte stream, status 404 if the file doesn't exist, or status 500 if there is an error while reading the file
     */
    private ResponseEntity<byte[]> responseEntityForFilePath(Path filePath) {
        try {
            var file = fileService.getFileForPath(filePath);
            if (file == null) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok().cacheControl(CacheControl.maxAge(30, TimeUnit.DAYS)) // Cache for 30 days;
                    .contentType(fileDownloadService.getMediaTypeFromFilename(filePath.getFileName().toString())).body(file);
        }
        catch (IOException e) {
            log.error("Failed to return requested file with path {}", filePath, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * removes illegal characters and compares the resulting with the original file name
     * If both are not equal, it throws an exception
     *
     * @param filename the filename which is validated
     */
    private static void sanitizeFilenameElseThrow(String filename) {
        // Older timestamps generated on an exact second can include the '+' of the UTC offset.
        String nameWithoutOffsetSign = filename.replace('+', '_');
        if (!FileUtil.sanitizeFilename(nameWithoutOffsetSign).equals(nameWithoutOffsetSign)) {
            throw new EntityNotFoundException("The filename contains invalid characters. Only characters a-z, A-Z, 0-9, '_', '.', '+' and '-' are allowed!");
        }
    }
}
