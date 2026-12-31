package de.tum.cit.aet.artemis.calendar.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.ws.rs.BadRequestException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.calendar.dto.CalendarEventDTO;
import de.tum.cit.aet.artemis.calendar.service.CalendarSubscriptionService;
import de.tum.cit.aet.artemis.calendar.util.CalendarSubscriptionFilterOption;
import de.tum.cit.aet.artemis.calendar.util.CalendarUtil;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.CalendarSubscriptionTokenStoreRepository;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamApi;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.lecture.api.LectureApi;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupApi;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Lazy
@Profile(PROFILE_CORE)
@FeatureUsage(UserFeature.CALENDAR)
@RestController
@RequestMapping("api/calendar/")
public class CalendarResource {

    private static final Logger log = LoggerFactory.getLogger(CalendarResource.class);

    private final CalendarSubscriptionTokenStoreRepository calendarSubscriptionTokenStoreRepository;

    private final UserRepository userRepository;

    private final Optional<TutorialGroupApi> tutorialGroupApi;

    private final Optional<ExamApi> examApi;

    private final Optional<LectureApi> lectureApi;

    private final QuizExerciseService quizExerciseService;

    private final ExerciseService exerciseService;

    private final CourseRepository courseRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final CalendarSubscriptionService calendarSubscriptionService;

    public CalendarResource(CalendarSubscriptionTokenStoreRepository calendarSubscriptionTokenStoreRepository, UserRepository userRepository,
            Optional<TutorialGroupApi> tutorialGroupApi, Optional<ExamApi> examApi, Optional<LectureApi> lectureApi, ExerciseService exerciseService,
            QuizExerciseService quizExerciseService, CourseRepository courseRepository, AuthorizationCheckService authorizationCheckService,
            CalendarSubscriptionService calendarSubscriptionService) {
        this.calendarSubscriptionTokenStoreRepository = calendarSubscriptionTokenStoreRepository;
        this.userRepository = userRepository;
        this.tutorialGroupApi = tutorialGroupApi;
        this.examApi = examApi;
        this.lectureApi = lectureApi;
        this.quizExerciseService = quizExerciseService;
        this.exerciseService = exerciseService;
        this.courseRepository = courseRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.calendarSubscriptionService = calendarSubscriptionService;
    }

    /**
     * GET api/calendar/subscription-token : does the same as {@link #getOrCreateCalendarEventSubscriptionToken()}.
     *
     * @return {@code 200 (OK)} with the token.
     * @throws AccessForbiddenException {@code 403 (Forbidden)} if the user is not at least a student
     * @deprecated a GET request must not create the token. Only the iOS app still uses it; remove it as soon as the app sends the PUT request.
     */
    @Deprecated
    @GetMapping(value = "subscription-token", produces = "text/plain")
    @EnforceAtLeastStudent
    public ResponseEntity<String> getCalendarEventSubscriptionToken() {
        return getOrCreateCalendarEventSubscriptionToken();
    }

    /**
     * PUT api/calendar/subscription-token : retrieves the subscription token associated to the logged-in user or creates one if not already present.
     * The token is a unique, shared secret between the user and the server and is embedded into the URLs of the iCalendar subscriptions to enable
     * authentication and authorization.
     *
     * @return {@code 200 (OK)} with the token.
     * @throws AccessForbiddenException {@code 403 (Forbidden)} if the user is not at least a student
     */
    @UsageInteraction(FeatureInteraction.VIEW)
    @PutMapping(value = "subscription-token", produces = "text/plain")
    @EnforceAtLeastStudent
    public ResponseEntity<String> getOrCreateCalendarEventSubscriptionToken() {
        String userLogin = userRepository.getCurrentUserLogin();
        Optional<String> token = calendarSubscriptionTokenStoreRepository.findTokenByUserLogin(userLogin);
        return token.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.ok(calendarSubscriptionService.createSubscriptionTokenForUser(userLogin)));
    }

    /**
     * POST api/calendar/subscription-token/rotate : replaces the subscription token of the logged-in user with a new one.
     * Subscription links that contain the previous token stop working, so users have to subscribe again with the new link.
     *
     * @return {@code 200 (OK)} with the new token.
     * @throws AccessForbiddenException {@code 403 (Forbidden)} if the user is not at least a student
     */
    @PostMapping(value = "subscription-token/rotate", produces = "text/plain")
    @EnforceAtLeastStudent
    public ResponseEntity<String> rotateCalendarEventSubscriptionToken() {
        String userLogin = userRepository.getCurrentUserLogin();
        return ResponseEntity.ok(calendarSubscriptionService.rotateSubscriptionTokenForUser(userLogin));
    }

    /**
     * GET api/calendar/courses/:courseId/calendar-events-ics : gets all {@link CalendarEventDTO}s associated to the given course
     * that are visible to the user and returns them as an .ics file.
     *
     * @param courseId      the id of the course for which the events should be fetched
     * @param token         a shared secret between user and server that enables authentication/authorization
     * @param filterOptions a list of options that determines what DTOs are included in the .ics file
     * @param language      the language that is used to localize Vevent summaries
     * @return {@code 200 (OK)} with an .ics file containing Vevents representing the DTOs.
     * @throws EntityNotFoundException  {@code 404 (Not Found)} if no course exists for the provided courseId
     * @throws AccessForbiddenException {@code 403 (Forbidden)} if the user associated to the token is not at least student in the course or if no user is associated to the token
     */
    @GetMapping(value = "courses/{courseId}/calendar-events-ics", produces = "text/calendar")
    public ResponseEntity<String> getCalendarEventSubscriptionFile(@PathVariable long courseId, @RequestParam("token") String token,
            @RequestParam("filterOptions") Set<CalendarSubscriptionFilterOption> filterOptions, @RequestParam("language") Language language) {
        User user = userRepository.findOneWithAuthoritiesByCalendarSubscriptionToken(token).orElseThrow(() -> new AccessForbiddenException("Invalid token!"));
        Course course = courseRepository.findByIdElseThrow(courseId);
        boolean userIsStudent = authorizationCheckService.checkCourseAccessAndIsOnlyStudent(courseId, user);

        boolean includeTutorialEvents = filterOptions.contains(CalendarSubscriptionFilterOption.TUTORIALS);
        boolean includeExamEvents = filterOptions.contains(CalendarSubscriptionFilterOption.EXAMS);
        boolean includeLectureEvents = filterOptions.contains(CalendarSubscriptionFilterOption.LECTURES);
        boolean includeExerciseEvents = filterOptions.contains(CalendarSubscriptionFilterOption.EXERCISES);

        Function<TutorialGroupApi, Set<CalendarEventDTO>> tutorialEventSupplier = api -> api.getCalendarEventDTOsFromTutorialsGroups(user.getId(), courseId);
        Function<ExamApi, Set<CalendarEventDTO>> examEventSupplier = api -> api.getCalendarEventDTOsFromExams(courseId, userIsStudent, language);
        Function<LectureApi, Set<CalendarEventDTO>> lectureEventSupplier = api -> api.getCalendarEventDTOsFromLectures(courseId, userIsStudent, language);
        Supplier<Set<CalendarEventDTO>> quizExerciseEventSupplier = () -> quizExerciseService.getCalendarEventDTOsFromQuizExercises(courseId, userIsStudent, language);
        Supplier<Set<CalendarEventDTO>> otherExerciseEventSupplier = () -> exerciseService.getCalendarEventDTOsFromNonQuizExercises(courseId, userIsStudent, language);

        Set<CalendarEventDTO> tutorialEventDTOs = getEventsIfShouldBeIncludedAndApiAvailable(includeTutorialEvents, tutorialGroupApi, tutorialEventSupplier);
        Set<CalendarEventDTO> examEventDTOs = getEventsIfShouldBeIncludedAndApiAvailable(includeExamEvents, examApi, examEventSupplier);
        Set<CalendarEventDTO> lectureEventDTOs = getEventsIfShouldBeIncludedAndApiAvailable(includeLectureEvents, lectureApi, lectureEventSupplier);
        Set<CalendarEventDTO> quizExerciseEventDTOs = getEventsIfShouldBeIncluded(includeExerciseEvents, quizExerciseEventSupplier);
        Set<CalendarEventDTO> otherExerciseEventDTOs = getEventsIfShouldBeIncluded(includeExerciseEvents, otherExerciseEventSupplier);

        Set<CalendarEventDTO> calendarEventDTOs = Stream.of(tutorialEventDTOs, lectureEventDTOs, examEventDTOs, quizExerciseEventDTOs, otherExerciseEventDTOs).flatMap(Set::stream)
                .collect(Collectors.toSet());

        String icsFileString = calendarSubscriptionService.getICSFileAsString(course.getShortName(), language, calendarEventDTOs);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/calendar; charset=utf-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"calendar-events.ics\"; filename*=UTF-8''calendar-events.ics").body(icsFileString);
    }

    /**
     * Uses the supplier to retrieve a set of {@link CalendarEventDTO}s if include is true.
     *
     * @param include  a flag indicating whether the supplier should be used
     * @param supplier a function that returns a set of DTOs
     * @return the set retrieved by the supplier if include is true, otherwise and empty set
     */
    private Set<CalendarEventDTO> getEventsIfShouldBeIncluded(boolean include, Supplier<Set<CalendarEventDTO>> supplier) {
        return include ? supplier.get() : Set.of();
    }

    /**
     * Uses the supplier to retrieve a set of {@link CalendarEventDTO}s if include is true and the api is available.
     *
     * @param include     a flag indicating whether the supplier should be used
     * @param apiOptional an optional that encapsulates the api on which the supplier should be called
     * @param supplier    a function that returns a set of DTOs
     * @return the set retrieved by the supplier if include is true and the api is available, otherwise and empty set
     */
    private <A> Set<CalendarEventDTO> getEventsIfShouldBeIncludedAndApiAvailable(boolean include, Optional<A> apiOptional, Function<A, Set<CalendarEventDTO>> supplier) {
        if (!include) {
            return Set.of();
        }
        return apiOptional.map(supplier).orElseGet(Collections::emptySet);
    }

    /**
     * GET api/calendar/courses/:courseId/calendar-events : gets all {@link CalendarEventDTO}s associated to the given course falling into the requested month
     * that are visible to the logged-in user.
     *
     * @param courseId  the id of the course for which the events should be fetched
     * @param monthKeys a list of ISO 8601 formatted strings representing months
     * @param timeZone  the clients time zone as IANA time zone ID
     * @param language  the language that is used to localize DTO titles
     * @return {@code 200 (OK)} with a map of DTOs keyed by day from client timezone perspective. All timestamps conform to ISO 8601 format.
     * @throws EntityNotFoundException  {@code 404 (Not Found)} if no course exists for the provided courseId
     * @throws AccessForbiddenException {@code 403 (Forbidden)} if the user does not have at least student role or if the user is not at least student in the course
     * @throws BadRequestException      {@code 400 (Bad Request)} if the monthKeys are empty or formatted incorrectly or if the timeZone is formatted incorrectly.
     */
    @GetMapping("courses/{courseId}/calendar-events")
    @Operation(summary = "Get calendar events grouped by month", responses = {
            @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/json", schema = @Schema(type = "object", additionalProperties = Schema.AdditionalPropertiesValue.USE_ADDITIONAL_PROPERTIES_ANNOTATION, additionalPropertiesSchema = CalendarEventDTO[].class))) })
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, List<CalendarEventDTO>>> getCalendarEventsOverlappingMonths(@PathVariable long courseId, @RequestParam List<String> monthKeys,
            @RequestParam String timeZone, @RequestParam Language language) {
        log.debug("REST request to get calendar events falling into: {}", monthKeys);

        if (!courseRepository.existsById(courseId)) {
            throw new EntityNotFoundException("Course", courseId);
        }
        User user = userRepository.getUserWithAuthorities();
        boolean userIsStudent = authorizationCheckService.checkCourseAccessAndIsOnlyStudent(courseId, user);
        Set<YearMonth> months = CalendarUtil.deserializeMonthKeysOrElseThrow(monthKeys);
        ZoneId clientTimeZone = CalendarUtil.deserializeZoneIdOrElseThrow(timeZone);
        Long userId = user.getId();

        Set<CalendarEventDTO> tutorialEventDTOs = tutorialGroupApi.map(api -> api.getCalendarEventDTOsFromTutorialsGroups(userId, courseId)).orElse(Set.of());
        Set<CalendarEventDTO> examEventDTOs = examApi.map(api -> api.getCalendarEventDTOsFromExams(courseId, userIsStudent, language)).orElse(Set.of());
        Set<CalendarEventDTO> lectureEventDTOs = lectureApi.map(api -> api.getCalendarEventDTOsFromLectures(courseId, userIsStudent, language)).orElse(Set.of());
        Set<CalendarEventDTO> quizExerciseEventDTOs = quizExerciseService.getCalendarEventDTOsFromQuizExercises(courseId, userIsStudent, language);
        Set<CalendarEventDTO> otherExerciseEventDTOs = exerciseService.getCalendarEventDTOsFromNonQuizExercises(courseId, userIsStudent, language);

        Set<CalendarEventDTO> calendarEventDTOs = Stream.of(tutorialEventDTOs, lectureEventDTOs, examEventDTOs, quizExerciseEventDTOs, otherExerciseEventDTOs).flatMap(Set::stream)
                .collect(Collectors.toSet());
        Set<CalendarEventDTO> filteredDTOs = CalendarUtil.filterForEventsOverlappingMonths(calendarEventDTOs, months, clientTimeZone);
        Set<CalendarEventDTO> splitDTOs = CalendarUtil.splitEventsSpanningMultipleDaysIfNecessary(filteredDTOs, clientTimeZone);
        List<CalendarEventDTO> sortedDTOs = splitDTOs.stream().sorted(Comparator.comparing(CalendarEventDTO::startDate)).toList();
        Map<String, List<CalendarEventDTO>> calendarEventDTOsByDay = sortedDTOs.stream()
                .collect(Collectors.groupingBy(dto -> dto.startDate().withZoneSameInstant(clientTimeZone).toLocalDate().toString()));

        return ResponseEntity.ok(calendarEventDTOsByDay);
    }
}
