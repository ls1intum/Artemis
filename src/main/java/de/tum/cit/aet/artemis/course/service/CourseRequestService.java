package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.COURSE_SHORT_NAME_MAX_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.dto.CourseRequestsAdminOverviewDTO;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.domain.CourseRequest;
import de.tum.cit.aet.artemis.course.domain.CourseRequestStatus;
import de.tum.cit.aet.artemis.course.dto.CourseRequestCreateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestInstructorCourseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestInstructorCourseRowDTO;
import de.tum.cit.aet.artemis.course.dto.CourseRequestRequesterDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.course.repository.CourseRepository.NewCourse;
import de.tum.cit.aet.artemis.course.repository.CourseRequestRepository;
import de.tum.cit.aet.artemis.notification.dto.MailRecipientDTO;
import de.tum.cit.aet.artemis.notification.service.notifications.MailSendingService;

@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseRequestService {

    private static final Logger log = LoggerFactory.getLogger(CourseRequestService.class);

    /** Everything that is not a digit, removed to read the number out of a semester such as {@code WS24/25}. */
    private static final Pattern NON_DIGIT = Pattern.compile("[^0-9]");

    private static final int MAX_TITLE_LENGTH = 255;

    /** Prepended to the title of the additional test course that accepting a request can create. */
    private static final String TEST_COURSE_TITLE_PREFIX = "Test: ";

    /** Prepended to the short name of the additional test course, which must be unique like every short name. */
    /** The color of the additional test course, a red of the course color palette, so it stands out from the real course. */
    private static final String TEST_COURSE_COLOR = "#ff1a35";

    /**
     * The number of course requests of one user that can wait for a decision at the same time. Raise this value to allow more.
     */
    private static final int MAX_PENDING_REQUESTS_PER_USER = 5;

    private final ResourceLoaderService resourceLoaderService;

    @Value("${info.contact:}")
    private String contactEmail;

    private final CourseRequestRepository courseRequestRepository;

    private final CourseRepository courseRepository;

    private final UserRepository userRepository;

    private final CourseAccessService courseAccessService;

    private final ChannelService channelService;

    private final MailSendingService mailSendingService;

    private final AuthorizationCheckService authCheckService;

    private final CourseLinkService courseLinkService;

    public CourseRequestService(CourseRequestRepository courseRequestRepository, CourseRepository courseRepository, UserRepository userRepository,
            CourseAccessService courseAccessService, ChannelService channelService, MailSendingService mailSendingService, ResourceLoaderService resourceLoaderService,
            AuthorizationCheckService authCheckService, CourseLinkService courseLinkService) {
        this.authCheckService = authCheckService;
        this.courseLinkService = courseLinkService;
        this.courseRequestRepository = courseRequestRepository;
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
        this.courseAccessService = courseAccessService;
        this.channelService = channelService;
        this.mailSendingService = mailSendingService;
        this.resourceLoaderService = resourceLoaderService;
    }

    /**
     * Creates a new course request for the currently logged in user.
     *
     * @param createDTO the request data
     * @return the persisted request as DTO
     */
    public CourseRequestDTO createCourseRequest(CourseRequestCreateDTO createDTO) {
        var requester = userRepository.getUserWithAuthorities();
        validateShortNameUniqueness(createDTO.shortName(), createDTO.title(), createDTO.semester(), createDTO.additionalTestCourse(), null);
        boolean gradeRelevant = resolveGradeRelevant(createDTO);

        if (createDTO.title().length() > MAX_TITLE_LENGTH) {
            throw new BadRequestAlertException("The course title is too long", CourseRequest.ENTITY_NAME, "courseRequestTitleTooLong");
        }

        Course validationCourse = new Course();
        validationCourse.setShortName(createDTO.shortName());
        CourseValidator.validateShortName(validationCourse);
        validationCourse.setStartDate(createDTO.startDate());
        validationCourse.setEndDate(createDTO.endDate());
        CourseValidator.validateStartAndEndDate(validationCourse);
        validateAdditionalTestCourse(createDTO, null);
        validatePreviousCourse(createDTO, requester);

        CourseRequest courseRequest = new CourseRequest();
        courseRequest.setTitle(createDTO.title());
        courseRequest.setShortName(createDTO.shortName());
        courseRequest.setSemester(createDTO.semester());
        courseRequest.setStartDate(createDTO.startDate());
        courseRequest.setEndDate(createDTO.endDate());
        courseRequest.setTestCourse(createDTO.testCourse());
        courseRequest.setGradeRelevant(gradeRelevant);
        courseRequest.setAdditionalTestCourse(createDTO.additionalTestCourse());
        courseRequest.setPreviousCourseId(createDTO.previousCourseId());
        courseRequest.setReason(createDTO.reason());
        courseRequest.setRequester(requester);
        courseRequest.setCreatedDate(ZonedDateTime.now());
        courseRequest.setStatus(CourseRequestStatus.PENDING);

        courseRequest = courseRequestRepository.savePendingWithReservedNames(courseRequest, MAX_PENDING_REQUESTS_PER_USER);
        notifyContact(courseRequest);
        sendReceivedEmail(requester, courseRequest);

        // Re-fetch with eager loading to avoid LazyInitializationException when converting to DTO
        courseRequest = getRequestWithRequesterElseThrow(courseRequest.getId());
        return toDto(courseRequest);
    }

    /**
     * Accepts the course request and creates a course.
     *
     * @param requestId the request id
     * @return the updated course request DTO
     */
    public CourseRequestDTO acceptRequest(long requestId) {
        CourseRequest courseRequest = getRequestWithRequesterElseThrow(requestId);
        if (courseRequest.getStatus() != CourseRequestStatus.PENDING) {
            throw new BadRequestAlertException("The course request has already been processed", CourseRequest.ENTITY_NAME, "courseRequestProcessed");
        }

        validateShortNameUniqueness(courseRequest.getShortName(), courseRequest.getTitle(), courseRequest.getSemester(), courseRequest.isAdditionalTestCourse(),
                courseRequest.getId());
        if (courseRequest.isAdditionalTestCourse()) {
            // The short name of the test course can have been taken since the request was made, and no course may be created then
            validateTestCourseShortNameAvailable(testCourseShortName(courseRequest.getShortName()), courseRequest.getId());
        }

        // Save eagerly loaded requester before save() which calls merge() and replaces the association with an uninitialized lazy proxy
        User requester = courseRequest.getRequester();

        Course createdCourse;
        Course additionalTestCourse = null;
        if (courseRequest.isAdditionalTestCourse()) {
            // Both courses are stored together, so a failure of the second one does not leave the first one behind and block the next attempt
            List<Course> createdCourses = createCourses(courseRequest, buildCourseFromRequest(courseRequest), buildAdditionalTestCourse(courseRequest));
            createdCourse = createdCourses.get(0);
            additionalTestCourse = createdCourses.get(1);
        }
        else {
            createdCourse = createCourses(courseRequest, buildCourseFromRequest(courseRequest)).getFirst();
        }
        linkCreatedCourses(courseRequest, createdCourse, additionalTestCourse);
        courseRequest.setCreatedCourseId(createdCourse.getId());
        courseRequest.setStatus(CourseRequestStatus.ACCEPTED);
        courseRequest.setDecisionReason(null);
        courseRequest.setAdmin(SecurityUtils.getCurrentUserLogin().orElse(null));
        courseRequest.setProcessedDate(ZonedDateTime.now());
        courseRequest = courseRequestRepository.save(courseRequest);

        sendAcceptedEmail(requester, courseRequest, createdCourse, additionalTestCourse);
        // Re-fetch with eager loading to avoid LazyInitializationException when converting to DTO
        courseRequest = getRequestWithRequesterElseThrow(courseRequest.getId());
        return toDto(courseRequest);
    }

    /**
     * Rejects the course request.
     *
     * @param requestId      the request id
     * @param decisionReason the rejection reason
     * @return the updated course request DTO
     */
    public CourseRequestDTO rejectRequest(long requestId, String decisionReason) {
        CourseRequest courseRequest = getRequestWithRequesterElseThrow(requestId);
        if (courseRequest.getStatus() != CourseRequestStatus.PENDING) {
            throw new BadRequestAlertException("The course request has already been processed", CourseRequest.ENTITY_NAME, "courseRequestProcessed");
        }

        // Save eagerly loaded requester before save() which calls merge() and replaces the association with an uninitialized lazy proxy
        User requester = courseRequest.getRequester();

        courseRequest.setStatus(CourseRequestStatus.REJECTED);
        courseRequest.setDecisionReason(decisionReason != null ? decisionReason.trim() : null);
        courseRequest.setProcessedDate(ZonedDateTime.now());
        courseRequest.setAdmin(SecurityUtils.getCurrentUserLogin().orElse(null));
        courseRequest = courseRequestRepository.save(courseRequest);
        sendRejectedEmail(requester, courseRequest);

        // Re-fetch with eager loading to avoid LazyInitializationException when converting to DTO
        courseRequest = getRequestWithRequesterElseThrow(courseRequest.getId());
        return toDto(courseRequest);
    }

    /**
     * Updates a pending course request. Only admins can update requests.
     *
     * @param requestId the request id
     * @param updateDTO the updated course request data
     * @return the updated course request DTO
     */
    public CourseRequestDTO updateCourseRequest(long requestId, CourseRequestCreateDTO updateDTO) {
        CourseRequest courseRequest = getRequestWithRequesterElseThrow(requestId);
        if (courseRequest.getStatus() != CourseRequestStatus.PENDING) {
            throw new BadRequestAlertException("The course request has already been processed", CourseRequest.ENTITY_NAME, "courseRequestProcessed");
        }

        validateShortNameUniqueness(updateDTO.shortName(), updateDTO.title(), updateDTO.semester(), updateDTO.additionalTestCourse(), requestId);
        boolean gradeRelevant = resolveGradeRelevant(updateDTO);

        if (updateDTO.title().length() > MAX_TITLE_LENGTH) {
            throw new BadRequestAlertException("The course title is too long", CourseRequest.ENTITY_NAME, "courseRequestTitleTooLong");
        }

        Course validationCourse = new Course();
        validationCourse.setShortName(updateDTO.shortName());
        CourseValidator.validateShortName(validationCourse);
        validationCourse.setStartDate(updateDTO.startDate());
        validationCourse.setEndDate(updateDTO.endDate());
        CourseValidator.validateStartAndEndDate(validationCourse);
        validateAdditionalTestCourse(updateDTO, requestId);
        // A previous course that was set before is not checked again: it may have been deleted since, and that must not keep an admin from fixing a typo.
        if (updateDTO.testCourse() || !Objects.equals(updateDTO.previousCourseId(), courseRequest.getPreviousCourseId())) {
            validatePreviousCourse(updateDTO, userRepository.findByIdWithAuthoritiesElseThrow(courseRequest.getRequester().getId()));
        }
        else if (updateDTO.previousCourseId() != null && !updateDTO.startDate().equals(courseRequest.getStartDate())) {
            // The start date moved: the unchanged previous course must still start earlier, unless it was deleted since
            courseRepository.findById(updateDTO.previousCourseId()).ifPresent(previousCourse -> validatePreviousCourseStartsEarlier(previousCourse, updateDTO));
        }

        courseRequest.setTitle(updateDTO.title());
        courseRequest.setShortName(updateDTO.shortName());
        courseRequest.setSemester(updateDTO.semester());
        courseRequest.setStartDate(updateDTO.startDate());
        courseRequest.setEndDate(updateDTO.endDate());
        courseRequest.setTestCourse(updateDTO.testCourse());
        courseRequest.setGradeRelevant(gradeRelevant);
        courseRequest.setAdditionalTestCourse(updateDTO.additionalTestCourse());
        courseRequest.setPreviousCourseId(updateDTO.previousCourseId());
        courseRequest.setReason(updateDTO.reason());

        courseRequest = courseRequestRepository.savePendingWithReservedNames(courseRequest, MAX_PENDING_REQUESTS_PER_USER);
        // Re-fetch with eager loading to avoid LazyInitializationException when converting to DTO
        courseRequest = getRequestWithRequesterElseThrow(courseRequest.getId());
        // The admin replaces the row of the pending table with this response, so it keeps the instructor courses the row showed.
        return toDto(courseRequest, findInstructorCoursesOf(courseRequest.getRequester()));
    }

    /**
     * Checks that the additional test course of a request can be created as well. It must be possible to accept the request later, so the title and the short name
     * of the test course are checked against the same limits and for conflicts now, when the request is made or changed.
     *
     * @param requestData      the request data to check
     * @param currentRequestId the id of the request being changed, or {@code null} for a new request
     * @throws BadRequestAlertException if the request is for a test course itself, or the test course cannot be created next to the requested course
     */
    private void validateAdditionalTestCourse(CourseRequestCreateDTO requestData, Long currentRequestId) {
        if (!requestData.additionalTestCourse()) {
            return;
        }
        if (requestData.testCourse()) {
            throw new BadRequestAlertException("A test course cannot ask for an additional test course", CourseRequest.ENTITY_NAME, "courseRequestAdditionalTestCourseNotAllowed");
        }
        if ((TEST_COURSE_TITLE_PREFIX + requestData.title()).length() > MAX_TITLE_LENGTH) {
            throw new BadRequestAlertException("The title of the additional test course is too long", CourseRequest.ENTITY_NAME, "courseRequestTestCourseTitleTooLong");
        }
        String shortName = testCourseShortName(requestData.shortName());
        Course validationCourse = new Course();
        validationCourse.setShortName(shortName);
        CourseValidator.validateShortName(validationCourse);
        validateTestCourseShortNameAvailable(shortName, currentRequestId);
    }

    /**
     * Checks the previous course of a request. It must exist, be no test course and be a course the requester may edit. A request for a test course cannot have one,
     * because a test course is not an instance of a recurring course.
     *
     * @param requestData the request data to check
     * @param requester   the user the request is made for, with the authorities loaded
     * @throws BadRequestAlertException if the request is a test course, or the previous course is one or does not start before the requested course
     * @throws AccessForbiddenException if the requester is no editor of the previous course
     */
    private void validatePreviousCourse(CourseRequestCreateDTO requestData, User requester) {
        Long previousCourseId = requestData.previousCourseId();
        if (previousCourseId == null) {
            return;
        }
        if (requestData.testCourse()) {
            throw new BadRequestAlertException("A test course cannot continue an earlier course", CourseRequest.ENTITY_NAME, "courseRequestTestCourseWithPreviousCourse");
        }
        Course previousCourse = courseRepository.findByIdElseThrow(previousCourseId);
        if (!authCheckService.isAtLeastEditorInCourse(previousCourse, requester)) {
            throw new AccessForbiddenException("course", previousCourseId);
        }
        if (previousCourse.isTestCourse()) {
            throw new BadRequestAlertException("A test course cannot be the previous course", CourseRequest.ENTITY_NAME, "courseRequestPreviousCourseIsTestCourse");
        }
        validatePreviousCourseStartsEarlier(previousCourse, requestData);
    }

    /**
     * Checks that the previous course starts before the requested course. The link is derived from the start dates, so accepting the request could not link the
     * courses otherwise.
     */
    private static void validatePreviousCourseStartsEarlier(Course previousCourse, CourseRequestCreateDTO requestData) {
        if (!previousCourse.getStartDate().isBefore(requestData.startDate())) {
            throw new BadRequestAlertException("The previous course must start before the requested course", CourseRequest.ENTITY_NAME, "courseRequestPreviousCourseNotEarlier");
        }
    }

    /**
     * Links the courses an accepted request created: the requested course joins the series of its previous course, and the additional test course points at the requested
     * course. The previous course may have been deleted or changed since the request was made, then the course is created without that link, because the request is
     * accepted anyway.
     */
    private void linkCreatedCourses(CourseRequest courseRequest, Course createdCourse, @Nullable Course additionalTestCourse) {
        Long previousCourseId = courseRequest.getPreviousCourseId();
        if (previousCourseId != null) {
            try {
                Optional<Course> previousCourse = courseRepository.findById(previousCourseId);
                if (previousCourse.isPresent()) {
                    courseLinkService.joinSeriesOf(createdCourse, previousCourse.get());
                }
                else {
                    log.warn("The previous course {} of request {} no longer exists", previousCourseId, courseRequest.getId());
                }
            }
            catch (RuntimeException e) {
                // Both lookup and linking happen after course creation. A failure must still allow the request to be accepted.
                log.warn("The course {} created for request {} cannot continue course {}: {}", createdCourse.getId(), courseRequest.getId(), previousCourseId, e.getMessage());
            }
        }
        if (additionalTestCourse != null) {
            try {
                courseLinkService.setMainCourse(additionalTestCourse, createdCourse);
            }
            catch (RuntimeException e) {
                log.warn("The test course {} created for request {} cannot be linked to course {}: {}", additionalTestCourse.getId(), courseRequest.getId(), createdCourse.getId(),
                        e.getMessage());
            }
        }
    }

    private void validateTestCourseShortNameAvailable(String shortName, Long currentRequestId) {
        boolean existsInCourse = courseRepository.existsByShortNameIgnoreCase(shortName);
        var existingRequest = courseRequestRepository.findOneByShortNameIgnoreCase(shortName);
        boolean existsInRequest = existingRequest.isPresent() && (currentRequestId == null || !existingRequest.get().getId().equals(currentRequestId));
        if (existsInCourse || existsInRequest) {
            throw new BadRequestAlertException("A course or request with the short name of the additional test course already exists", CourseRequest.ENTITY_NAME,
                    "courseRequestTestCourseShortNameExists", Map.of("shortName", shortName));
        }
    }

    private static String testCourseShortName(String shortName) {
        return CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX + shortName;
    }

    /**
     * Determines whether the requested course is grade relevant. An omitted value defaults to grade relevant for a regular course and to not grade relevant for a test course.
     *
     * @param requestData the request data to resolve the value for
     * @return whether the course counts towards official grades
     * @throws BadRequestAlertException if the request is for a test course that is marked as grade relevant, because a test course can never count towards official grades
     */
    private static boolean resolveGradeRelevant(CourseRequestCreateDTO requestData) {
        boolean gradeRelevant = requestData.gradeRelevant() != null ? requestData.gradeRelevant() : !requestData.testCourse();
        if (requestData.testCourse() && gradeRelevant) {
            throw new BadRequestAlertException("A test course cannot be grade relevant", CourseRequest.ENTITY_NAME, "testCourseNotGradeRelevant");
        }
        return gradeRelevant;
    }

    private CourseRequest getRequestWithRequesterElseThrow(long requestId) {
        return courseRequestRepository.findOneWithEagerRelationshipsById(requestId).orElseThrow(() -> new EntityNotFoundException(CourseRequest.ENTITY_NAME, requestId));
    }

    private void validateShortNameUniqueness(String shortName, String title, String semester, boolean additionalTestCourse, Long currentRequestId) {
        boolean existsInCourse = courseRepository.existsByShortNameIgnoreCase(shortName);
        var existingRequest = courseRequestRepository.findOneByShortNameIgnoreCase(shortName);
        boolean existsInRequest = existingRequest.isPresent() && (currentRequestId == null || !existingRequest.get().getId().equals(currentRequestId))
                || isReservedForAdditionalTestCourse(shortName, currentRequestId);

        if (existsInCourse || existsInRequest) {
            String suggestedShortName = generateUniqueShortName(title, semester, additionalTestCourse);
            String errorKey = existsInCourse ? "courseShortNameExists" : "courseRequestShortNameExists";
            throw new BadRequestAlertException("A course or request with the same short name already exists", CourseRequest.ENTITY_NAME, errorKey,
                    Map.of("suggestedShortName", suggestedShortName));
        }
    }

    /**
     * Generates a unique short name based on the first letters of the title words and the semester number.
     * If the generated short name already exists, appends an incrementing number until a unique one is found.
     *
     * @param title                the course title
     * @param semester             the semester (e.g., "WS25/26", "SS24")
     * @param additionalTestCourse whether the short name of the additional test course must be free as well, so the suggestion can be used for the request as it is
     * @return a unique short name suggestion
     */
    private String generateUniqueShortName(String title, String semester, boolean additionalTestCourse) {
        // Extract first letters from title words (only alphanumeric characters)
        StringBuilder baseShortName = new StringBuilder();
        if (title != null && !title.isBlank()) {
            String[] words = title.split("\\s+");
            for (String word : words) {
                if (!word.isEmpty()) {
                    char firstChar = Character.toUpperCase(word.charAt(0));
                    if (Character.isLetterOrDigit(firstChar)) {
                        baseShortName.append(firstChar);
                    }
                }
            }
        }

        // Extract semester number (digits only)
        if (semester != null && !semester.isBlank()) {
            String semesterDigits = NON_DIGIT.matcher(semester).replaceAll("");
            if (!semesterDigits.isEmpty()) {
                baseShortName.append(semesterDigits);
            }
        }

        // Ensure minimum length of 3 characters by appending random uppercase letters
        String base = baseShortName.toString();
        if (base.length() < 3) {
            base = base + generateRandomLetters(3 - base.length());
        }

        // Find a unique short name by appending a number if necessary
        int maxLength = additionalTestCourse ? COURSE_SHORT_NAME_MAX_LENGTH - CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX.length() : COURSE_SHORT_NAME_MAX_LENGTH;
        String candidate = base.substring(0, Math.min(base.length(), maxLength));
        int counter = 1;
        while (isShortNameTaken(candidate) || additionalTestCourse && isShortNameTaken(testCourseShortName(candidate))) {
            String suffix = Integer.toString(counter);
            candidate = base.substring(0, Math.min(base.length(), maxLength - suffix.length())) + suffix;
            counter++;
        }

        return candidate;
    }

    private boolean isShortNameTaken(String shortName) {
        return courseRepository.existsByShortNameIgnoreCase(shortName) || courseRequestRepository.findOneByShortNameIgnoreCase(shortName).isPresent()
                || isReservedForAdditionalTestCourse(shortName, null);
    }

    /**
     * Determines whether the short name is the one of the additional test course of another request, so "test" followed by the short name of that request. A request that asks
     * for the additional test course keeps this short name, otherwise another request could take it and block the acceptance.
     */
    private boolean isReservedForAdditionalTestCourse(String shortName, Long currentRequestId) {
        if (!shortName.regionMatches(true, 0, CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX, 0, CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX.length())) {
            return false;
        }
        return courseRequestRepository.findOneByShortNameIgnoreCase(shortName.substring(CourseRequest.TEST_COURSE_SHORT_NAME_PREFIX.length()))
                .filter(CourseRequest::isAdditionalTestCourse).filter(other -> !other.getId().equals(currentRequestId)).isPresent();
    }

    private String generateRandomLetters(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append((char) ('A' + (int) (Math.random() * 26)));
        }
        return sb.toString();
    }

    private NewCourse buildCourseFromRequest(CourseRequest request) {
        return buildCourse(request, request.getTitle(), request.getShortName(), request.isTestCourse(), null);
    }

    /**
     * Builds the test course that comes with the requested course: the same course with the title and short name of a test course, in red. The requester is guided through
     * the setup of the requested course, so the test course is marked as onboarded and its link in the email opens the management page instead of a second setup wizard.
     */
    private NewCourse buildAdditionalTestCourse(CourseRequest request) {
        NewCourse testCourse = buildCourse(request, TEST_COURSE_TITLE_PREFIX + request.getTitle(), testCourseShortName(request.getShortName()), true, TEST_COURSE_COLOR);
        testCourse.course().setOnboardingDone(true);
        return testCourse;
    }

    private NewCourse buildCourse(CourseRequest request, String title, String shortName, boolean testCourse, String color) {
        Course course = new Course();

        course.setTitle(title);
        course.setShortName(shortName);
        course.setColor(color);
        course.setSemester(request.getSemester());
        course.setStartDate(request.getStartDate());
        course.setEndDate(request.getEndDate());
        course.setTestCourse(testCourse);
        // A test course is never asked for its grade relevance, so it keeps the safe default of the regular course creation (grade relevant, the longer
        // retention period). Persisting the request's "not grade relevant" would shorten the retention if the course is later turned into a regular one.
        CourseConfiguration configuration = new CourseConfiguration();
        configuration.setGradeRelevant(testCourse || request.isGradeRelevant());
        course.setOnlineCourse(Boolean.FALSE);
        course.setEnrollmentEnabled(Boolean.FALSE);
        course.setLearningPathsEnabled(false);
        course.setAccuracyOfScores(1);
        course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);

        var templatePath = Path.of("templates", "codeofconduct", "README.md");

        try {
            log.debug("Loading template: {}", templatePath);
            var resource = resourceLoaderService.getResource(templatePath);
            try (var inputStream = resource.getInputStream()) {
                var informationSharingMessageCodeOfConduct = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
                course.setCourseInformationSharingMessagingCodeOfConduct(informationSharingMessageCodeOfConduct);
            }
        }
        catch (IOException e) {
            log.warn("Could not load code of conduct template from path: {}", templatePath, e);
        }

        CourseValidator.validateShortName(course);
        CourseValidator.validateStartAndEndDate(course);
        CourseValidator.validateSemester(course);
        CourseValidator.validateEnrollmentStartAndEndDate(course);
        CourseValidator.validateUnenrollmentEndDate(course);
        CourseValidator.validateEnrollmentConfirmationMessage(course);
        CourseValidator.validateComplaintsAndRequestMoreFeedbackConfig(course);
        CourseValidator.validateOnlineCourseAndEnrollmentEnabled(course);
        CourseValidator.validateAccuracyOfScores(course);

        return new NewCourse(course, configuration);
    }

    /**
     * Stores the courses of a request, creates their default channels and makes the requester an instructor of each of them. Several courses are stored together or not at
     * all, a single course is stored as before.
     */
    private List<Course> createCourses(CourseRequest request, NewCourse... newCourses) {
        List<Course> createdCourses = newCourses.length > 1 ? courseRepository.createAllWithConfigurations(List.of(newCourses))
                : List.of(courseRepository.createWithConfiguration(newCourses[0].course(), newCourses[0].requestedConfiguration()));

        User requester = request.getRequester() != null ? userRepository.findByIdWithAuthoritiesElseThrow(request.getRequester().getId()) : null;
        for (Course createdCourse : createdCourses) {
            channelService.createDefaultChannels(createdCourse);
            if (requester != null) {
                courseAccessService.addUserToCourse(requester, createdCourse, CourseRole.INSTRUCTOR);
            }
        }
        return createdCourses;
    }

    private void notifyContact(CourseRequest request) {
        if (!StringUtils.hasText(contactEmail)) {
            log.warn("Contact email is not configured, skipping course request notification");
            return;
        }

        // Extract scalar values from entity before async call to avoid LazyInitializationException
        User requester = request.getRequester();
        String requesterName = requester != null ? requester.getName() : null;
        String requesterEmail = requester != null ? requester.getEmail() : null;
        String requesterLangKey = requester != null && requester.getLangKey() != null ? requester.getLangKey() : "en";

        var emailData = new ContactEmailData(request.getTitle(), request.getShortName(), request.getSemester(), request.getStartDate(), request.getEndDate(),
                request.isTestCourse(), request.isGradeRelevant(), request.isAdditionalTestCourse(), request.getReason(), requesterName, requesterEmail);

        MailRecipientDTO recipient = MailRecipientDTO.forUnnamed(contactEmail, requesterLangKey, "course-request-contact");
        mailSendingService.buildAndSendAsync(recipient, "email.courseRequest.contact.title", List.of(request.getTitle()), "mail/courseRequestContactEmail",
                Map.of("courseRequest", emailData));
    }

    /**
     * DTO for contact email template to avoid lazy loading issues in async context.
     * Contains only scalar values needed by the email template.
     */
    private record ContactEmailData(String title, String shortName, String semester, ZonedDateTime startDate, ZonedDateTime endDate, boolean testCourse, boolean gradeRelevant,
            boolean additionalTestCourse, String reason, String requesterName, String requesterEmail) {
    }

    /**
     * DTO for course request email templates to avoid lazy loading issues in async context.
     * The post-save entity returned by merge() may contain uninitialized lazy proxies, so we
     * extract all scalar values needed by the templates before passing to the async email method.
     */
    private record CourseRequestEmailData(String title, String shortName, String semester, ZonedDateTime startDate, ZonedDateTime endDate, boolean testCourse,
            boolean gradeRelevant, boolean additionalTestCourse, String reason, String decisionReason) {
    }

    private static CourseRequestEmailData toEmailData(CourseRequest request) {
        return new CourseRequestEmailData(request.getTitle(), request.getShortName(), request.getSemester(), request.getStartDate(), request.getEndDate(), request.isTestCourse(),
                request.isGradeRelevant(), request.isAdditionalTestCourse(), request.getReason(), request.getDecisionReason());
    }

    private void sendAcceptedEmail(User requester, CourseRequest request, Course course, @Nullable Course additionalTestCourse) {
        if (requester == null) {
            return;
        }
        // The template shows the test course only when it is part of the model
        Map<String, Object> model = additionalTestCourse == null ? Map.of("course", course, "courseRequest", toEmailData(request))
                : Map.of("course", course, "testCourse", additionalTestCourse, "courseRequest", toEmailData(request));
        mailSendingService.buildAndSendAsync(MailRecipientDTO.from(requester), "email.courseRequest.accepted.title", "mail/courseRequestAcceptedEmail", model);
    }

    private void sendRejectedEmail(User requester, CourseRequest request) {
        if (requester == null) {
            return;
        }
        mailSendingService.buildAndSendAsync(MailRecipientDTO.from(requester), "email.courseRequest.rejected.title", "mail/courseRequestRejectedEmail",
                Map.of("courseRequest", toEmailData(request)));
    }

    private void sendReceivedEmail(User requester, CourseRequest request) {
        if (requester == null) {
            return;
        }
        mailSendingService.buildAndSendAsync(MailRecipientDTO.from(requester), "email.courseRequest.received.title", "mail/courseRequestReceivedEmail",
                Map.of("courseRequest", toEmailData(request)));
    }

    private CourseRequestDTO toDto(CourseRequest courseRequest) {
        return toDto(courseRequest, null);
    }

    private CourseRequestDTO toDto(CourseRequest courseRequest, List<CourseRequestInstructorCourseDTO> instructorCourses) {
        CourseRequestRequesterDTO requesterDto = courseRequest.getRequester() != null ? new CourseRequestRequesterDTO(courseRequest.getRequester()) : null;
        Long createdCourseId = courseRequest.getCreatedCourseId();
        return new CourseRequestDTO(courseRequest.getId(), courseRequest.getTitle(), courseRequest.getShortName(), courseRequest.getSemester(), courseRequest.getStartDate(),
                courseRequest.getEndDate(), courseRequest.isTestCourse(), courseRequest.isGradeRelevant(), courseRequest.isAdditionalTestCourse(), courseRequest.getReason(),
                courseRequest.getStatus(), courseRequest.getCreatedDate(), courseRequest.getProcessedDate(), courseRequest.getDecisionReason(), requesterDto, createdCourseId,
                courseRequest.getPreviousCourseId(), instructorCourses != null ? instructorCourses.size() : null, instructorCourses);
    }

    /**
     * Retrieves the admin overview of course requests with pending requests (including the courses their requester instructs)
     * and decided requests with pagination.
     *
     * @param decidedPage     the page number for decided requests (0-indexed)
     * @param decidedPageSize the page size for decided requests
     * @return the admin overview DTO containing pending and decided requests
     */
    public CourseRequestsAdminOverviewDTO getAdminOverview(int decidedPage, int decidedPageSize) {
        // Get pending requests with the courses their requester instructs, for all requesters in one query
        List<CourseRequest> pendingRequests = courseRequestRepository.findAllByStatusOrderByCreatedDateDesc(CourseRequestStatus.PENDING);
        Set<Long> requesterIds = pendingRequests.stream().map(CourseRequest::getRequester).filter(Objects::nonNull).map(User::getId).collect(Collectors.toSet());
        Map<Long, List<CourseRequestInstructorCourseDTO>> instructorCourses = findInstructorCoursesByUserId(requesterIds);
        List<CourseRequestDTO> pendingDtos = pendingRequests.stream().map(request -> toDto(request, instructorCoursesOf(request.getRequester(), instructorCourses))).toList();

        // Get decided requests with pagination (without instructor courses)
        var pageable = PageRequest.of(decidedPage, decidedPageSize);
        var decidedPageResult = courseRequestRepository.findAllByStatusNotOrderByProcessedDateDesc(CourseRequestStatus.PENDING, pageable);
        List<CourseRequestDTO> decidedDtos = decidedPageResult.getContent().stream().map(this::toDto).toList();

        return new CourseRequestsAdminOverviewDTO(pendingDtos, decidedDtos, decidedPageResult.getTotalElements());
    }

    /**
     * Groups the instructor courses of the given users by user id, in the order the query returns them.
     * A user without instructor courses has no entry.
     */
    private Map<Long, List<CourseRequestInstructorCourseDTO>> findInstructorCoursesByUserId(Set<Long> userIds) {
        Map<Long, List<CourseRequestInstructorCourseDTO>> coursesByUserId = new LinkedHashMap<>();
        if (userIds.isEmpty()) {
            return coursesByUserId;
        }
        for (CourseRequestInstructorCourseRowDTO row : courseRepository.findInstructorCoursesForUsers(userIds)) {
            coursesByUserId.computeIfAbsent(row.userId(), userId -> new ArrayList<>()).add(row.toCourse());
        }
        return coursesByUserId;
    }

    private List<CourseRequestInstructorCourseDTO> findInstructorCoursesOf(User requester) {
        Map<Long, List<CourseRequestInstructorCourseDTO>> coursesByUserId = requester != null ? findInstructorCoursesByUserId(Set.of(requester.getId())) : Map.of();
        return instructorCoursesOf(requester, coursesByUserId);
    }

    /**
     * The count shown next to the list is the size of this list, so the two cannot disagree.
     */
    private List<CourseRequestInstructorCourseDTO> instructorCoursesOf(User requester, Map<Long, List<CourseRequestInstructorCourseDTO>> coursesByUserId) {
        if (requester == null) {
            return null;
        }
        return coursesByUserId.getOrDefault(requester.getId(), List.of());
    }
}
