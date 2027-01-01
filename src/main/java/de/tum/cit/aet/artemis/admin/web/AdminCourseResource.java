package de.tum.cit.aet.artemis.admin.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Optional;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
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

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.service.BonusService;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.dto.DomainObjectDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAdmin;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.file.FileUploadService;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseCreateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForRoleAssignmentDTO;
import de.tum.cit.aet.artemis.course.dto.CourseOperationProgressDTO;
import de.tum.cit.aet.artemis.course.dto.CourseSummaryDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.course.service.CourseAdminService;
import de.tum.cit.aet.artemis.course.service.CourseDeletionService;
import de.tum.cit.aet.artemis.course.service.CourseOperationClaim;
import de.tum.cit.aet.artemis.course.service.CourseOperationProgressService;
import de.tum.cit.aet.artemis.course.service.CourseResetService;
import de.tum.cit.aet.artemis.course.service.CourseValidator;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.CourseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;

/**
 * REST controller for administrative course management operations.
 * <p>
 * This controller provides endpoints for admin-only operations on courses, including:
 * <ul>
 * <li>Creating new courses with optional course icons</li>
 * <li>Deleting courses and all associated data</li>
 * <li>Resetting courses to remove student data while preserving structure</li>
 * <li>Retrieving summaries of what will be affected by delete/reset operations</li>
 * <li>Searching all courses to choose one in which a course role is assigned to a user</li>
 * </ul>
 * <p>
 * All endpoints in this controller require admin privileges (enforced by {@link EnforceAdmin}).
 * Operations are logged via Spring's audit event repository for compliance tracking.
 *
 * @see CourseDeletionService for course deletion logic
 * @see CourseResetService for course reset logic
 * @see CourseAdminService for summary calculations
 */
@Profile(PROFILE_CORE)
@EnforceAdmin
@Lazy
@FeatureUsage(UserFeature.COURSE_RESET_DELETE)
@RestController
@RequestMapping("api/admin/")
public class AdminCourseResource {

    private static final Logger log = LoggerFactory.getLogger(AdminCourseResource.class);

    private static final int MAX_TITLE_LENGTH = 255;

    private static final int MAX_SEARCH_TERM_LENGTH = 100;

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final UserRepository userRepository;

    private final CourseAdminService courseAdminService;

    private final ChannelService channelService;

    private final CourseRepository courseRepository;

    private final AuditEventRepository auditEventRepository;

    private final CourseDeletionService courseDeletionService;

    private final BonusService bonusService;

    private final CourseResetService courseResetService;

    private final CourseOperationProgressService progressService;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    private final FileUploadService fileUploadService;

    public AdminCourseResource(UserRepository userRepository, CourseAdminService courseAdminService, CourseRepository courseRepository, AuditEventRepository auditEventRepository,
            ChannelService channelService, CourseDeletionService courseDeletionService, BonusService bonusService, CourseResetService courseResetService,
            CourseOperationProgressService progressService, Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService, FileUploadService fileUploadService) {
        this.courseAdminService = courseAdminService;
        this.courseRepository = courseRepository;
        this.auditEventRepository = auditEventRepository;
        this.userRepository = userRepository;
        this.channelService = channelService;
        this.courseDeletionService = courseDeletionService;
        this.bonusService = bonusService;
        this.courseResetService = courseResetService;
        this.progressService = progressService;
        this.searchableEntityWeaviateService = searchableEntityWeaviateService;
        this.fileUploadService = fileUploadService;
    }

    /**
     * POST /courses : Create a new course.
     * <p>
     * Creates a new course using the provided DTO, which ensures a clean, server-controlled
     * entity state. The course goes through several validation steps:
     * <ul>
     * <li>Title length validation (max 255 characters)</li>
     * <li>Short name format and uniqueness validation</li>
     * <li>Enrollment and complaint configuration validation</li>
     * <li>Date range validation (start date before end date)</li>
     * </ul>
     * <p>
     * Permanent default configurations are created for every course, including offline courses.
     * Default channels (announcements, general, etc.) are created for the course.
     *
     * @param courseDTO the DTO containing the course data to create (multipart form part "course")
     * @param file      the optional course icon file (PNG/JPG image)
     * @return the ResponseEntity with status 201 (Created) and the id of the new course in the body; the client loads the course itself,
     *         or status 400 (Bad Request) if validation fails
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @FeatureUsage(UserFeature.COURSE_CREATION)
    @PostMapping(value = "courses", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DomainObjectDTO> createCourse(@RequestPart("course") @Valid CourseCreateDTO courseDTO, @RequestPart(required = false) MultipartFile file)
            throws URISyntaxException {
        log.debug("REST request to save Course : {}", courseDTO.title());

        if (courseDTO.title().length() > MAX_TITLE_LENGTH) {
            throw new BadRequestAlertException("The course title is too long", Course.ENTITY_NAME, "courseTitleTooLong");
        }

        // Convert DTO to entity - this ensures a clean, server-controlled entity state
        Course course = courseDTO.toCourse();

        CourseValidator.validateShortName(course);

        List<Course> coursesWithSameShortName = courseRepository.findAllByShortName(course.getShortName());
        if (!coursesWithSameShortName.isEmpty()) {
            return ResponseEntity.badRequest().headers(
                    HeaderUtil.createAlert(applicationName, "A course with the same short name already exists. Please choose a different short name.", "shortnameAlreadyExists"))
                    .body(null);
        }

        CourseValidator.validateEnrollmentConfirmationMessage(course);
        CourseValidator.validateComplaintsAndRequestMoreFeedbackConfig(course);
        CourseValidator.validateOnlineCourseAndEnrollmentEnabled(course);
        CourseValidator.validateAccuracyOfScores(course);
        CourseValidator.validatePointBounds(course);
        CourseValidator.validateStartAndEndDate(course);
        CourseValidator.validateSemester(course);
        CourseValidator.validateTimeZone(course.getTimeZone());

        // Stored before the course, so a rejected icon leaves no course behind
        if (file != null) {
            course.setCourseIcon(fileUploadService.saveCourseIcon(file));
        }

        Course createdCourse = courseRepository.createWithConfiguration(course, courseDTO.toCourseConfiguration());

        channelService.createDefaultChannels(createdCourse);

        searchableEntityWeaviateService.ifPresent(service -> service.upsertCourseAsync(CourseSearchableEntityDTO.fromCourse(createdCourse)));

        return ResponseEntity.created(new URI("/api/admin/courses/" + createdCourse.getId())).body(DomainObjectDTO.of(createdCourse));
    }

    /**
     * GET courses/for-role-assignment : search the courses in which an administrator can assign a course role to a user.
     * Matches the title and the short name of all courses, ignoring case. A blank search term finds nothing.
     * A course whose short name equals the term comes first, then those whose short name starts with it, then the others, the most recently started first.
     *
     * @param searchTerm the text to look for in the title and the short name of the courses, at most 100 characters
     * @param size       the maximum number of courses to return
     * @return the ResponseEntity with status 200 (OK) and the matching courses in that order
     */
    @FeatureUsage(UserFeature.USER_MANAGEMENT)
    @GetMapping("courses/for-role-assignment")
    public ResponseEntity<List<CourseForRoleAssignmentDTO>> getCoursesForRoleAssignment(@RequestParam(defaultValue = "") @Size(max = MAX_SEARCH_TERM_LENGTH) String searchTerm,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        log.debug("REST request to search courses for the assignment of a course role: {}", searchTerm);
        return ResponseEntity.ok(courseRepository.searchForRoleAssignment(searchTerm, PageRequest.of(0, size)));
    }

    /**
     * DELETE /courses/:courseId : Delete a course and all associated data.
     * <p>
     * Permanently deletes the course and all associated elements including:
     * <ul>
     * <li>All exercises with their participations, submissions, and results</li>
     * <li>All programming exercise repositories and build plans</li>
     * <li>All lectures with their attachments</li>
     * <li>All exams with student exam data</li>
     * <li>All conversations, posts, and messages</li>
     * <li>All competencies and student progress</li>
     * <li>All Iris chat sessions and LLM usage traces</li>
     * <li>All course role memberships</li>
     * </ul>
     * <p>
     * The operation is logged as an audit event for compliance purposes.
     * This action cannot be undone.
     *
     * @param courseId the ID of the course to delete
     * @return the ResponseEntity with status 202 (Accepted) when the deletion was started in the background,
     *         status 400 (Bad Request) if an exam of another course uses its grades as a bonus, status 404 (Not Found) if the course does not exist, or status 409 (Conflict) if
     *         another operation on the course is running
     */
    @DeleteMapping("courses/{courseId}")
    public ResponseEntity<Void> deleteCourse(@PathVariable long courseId) {
        log.info("REST request to delete Course : {}", courseId);

        // Load only minimal data needed for audit logging and cleanup
        String courseTitle = courseRepository.getCourseTitle(courseId);
        if (courseTitle == null) {
            throw new EntityNotFoundException("Course", courseId);
        }
        bonusService.checkCourseIsNoBonusSourceOfOtherCourses(courseId);
        String courseIcon = courseRepository.getCourseIconById(courseId);

        User user = userRepository.getUserWithAuthorities();
        // The claim comes first: another operation on the course is refused with a conflict before anything is audited or deleted.
        CourseOperationClaim operationClaim = courseDeletionService.startDeletion(courseId);
        boolean deletionScheduled = false;
        try {
            var auditEvent = new AuditEvent(user.getLogin(), Constants.DELETE_COURSE, "course=" + courseTitle);
            auditEventRepository.add(auditEvent);
            log.info("User {} has requested to delete the course {}", user.getLogin(), courseTitle);

            courseDeletionService.deleteAsync(courseId, courseIcon, operationClaim, user);
            deletionScheduled = true;
        }
        catch (RuntimeException e) {
            progressService.failOperation(operationClaim, "Deletion failed", 0, CourseDeletionService.TOTAL_DELETE_STEPS, 0, e.getMessage(), 0);
            throw e;
        }
        finally {
            if (!deletionScheduled) {
                progressService.releaseOperationClaim(operationClaim);
            }
        }
        // The course is deleted in the background, the progress is reported over the websocket and the clients show the result when it is done.
        return ResponseEntity.accepted().build();
    }

    /**
     * GET /courses/:courseId/summary : Get a comprehensive summary of all course data.
     * <p>
     * Returns counts of all entities in the course, including users, exercises, exams,
     * posts, competencies, and AI data. This unified endpoint is used by both the
     * deletion and reset confirmation dialogs to display impact information.
     * <p>
     * The client determines which fields to display based on the operation type:
     * <ul>
     * <li>For deletion: All data is shown (everything will be permanently removed)</li>
     * <li>For reset: Only student data is shown (course structure is preserved)</li>
     * </ul>
     *
     * @param courseId the ID of the course to get the summary for
     * @return the ResponseEntity with status 200 (OK) and the course summary in the body
     */
    @GetMapping("courses/{courseId}/summary")
    public ResponseEntity<CourseSummaryDTO> getCourseSummary(@PathVariable long courseId) {
        log.debug("REST request to get summary for course: {}", courseId);
        return ResponseEntity.ok().body(courseAdminService.getCourseSummary(courseId));
    }

    /**
     * POST /courses/:courseId/reset : Reset a course by removing all student data.
     * <p>
     * Resets the course by deleting all student-generated data while preserving the course structure.
     * This is useful for data privacy compliance (e.g., GDPR) or reusing course templates for new semesters.
     * <p>
     * <b>Preserved data:</b>
     * <ul>
     * <li>Course configuration and settings</li>
     * <li>Exercise, exam, and lecture definitions</li>
     * <li>Competency definitions</li>
     * <li>Conversation/channel structure (but not per-user membership)</li>
     * <li>Instructor course memberships (students, tutors, and editors are unenrolled)</li>
     * </ul>
     * <p>
     * <b>Deleted data:</b>
     * <ul>
     * <li>All participations, submissions, and results</li>
     * <li>All student exam data</li>
     * <li>All posts and messages in conversations</li>
     * <li>All competency progress records</li>
     * <li>All learner profiles</li>
     * <li>All Iris chat sessions and LLM usage traces</li>
     * <li>Student enrollments (the student role in the course is removed)</li>
     * </ul>
     * <p>
     * The operation is logged as an audit event for compliance purposes.
     * It is recommended to archive the course before resetting to preserve student data.
     * This action cannot be undone.
     *
     * @param courseId the ID of the course to reset
     * @return the ResponseEntity with status 200 (OK) on success,
     *         or status 404 (Not Found) if the course does not exist
     * @see CourseResetService#resetStudentData(long)
     */
    @PostMapping("courses/{courseId}/reset")
    public ResponseEntity<Void> resetCourse(@PathVariable long courseId) {
        log.info("REST request to reset Course : {}", courseId);

        String courseTitle = courseRepository.getCourseTitle(courseId);
        if (courseTitle == null) {
            throw new EntityNotFoundException("Course", courseId);
        }

        User user = userRepository.getUserWithAuthorities();
        var auditEvent = new AuditEvent(user.getLogin(), Constants.RESET_COURSE, "course=" + courseTitle);
        auditEventRepository.add(auditEvent);
        log.info("User {} has requested to reset the course {}", user.getLogin(), courseTitle);

        courseResetService.resetStudentData(courseId);

        return ResponseEntity.ok().headers(HeaderUtil.createAlert(applicationName, "artemisApp.course.reset.success", courseTitle)).build();
    }

    /**
     * GET /courses/:courseId/operation-progress : Get the progress of an ongoing operation.
     * <p>
     * Returns the current progress status of a delete, reset, or archive operation on the course.
     * This endpoint is used for polling when WebSocket connection is not available.
     * Real-time updates are available via WebSocket at /topic/courses/{courseId}/operation-progress
     *
     * @param courseId the ID of the course to get the operation progress for
     * @return the ResponseEntity with status 200 (OK) and the progress in the body,
     *         or status 204 (No Content) if no operation is in progress
     */
    @GetMapping("courses/{courseId}/operation-progress")
    public ResponseEntity<CourseOperationProgressDTO> getOperationProgress(@PathVariable long courseId) {
        log.debug("REST request to get operation progress for course: {}", courseId);
        return progressService.getOperationProgress(courseId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }
}
