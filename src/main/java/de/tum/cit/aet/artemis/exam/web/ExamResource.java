package de.tum.cit.aet.artemis.exam.web;

import static de.tum.cit.aet.artemis.core.config.Constants.EXAM_START_WAIT_TIME_MINUTES;
import static de.tum.cit.aet.artemis.core.util.TimeLogUtil.formatDurationFrom;
import static java.time.ZonedDateTime.now;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.validation.Valid;
import jakarta.ws.rs.BadRequestException;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.repository.CustomAuditEventRepository;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageDTO;
import de.tum.cit.aet.artemis.assessment.dto.score.ScorePageRequestDTO;
import de.tum.cit.aet.artemis.assessment.service.AssessmentDashboardService;
import de.tum.cit.aet.artemis.assessment.service.ScorePageService;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.StatsForDashboardDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastStudentInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.messaging.InstanceMessageSendService;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.core.web.util.PaginationUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.domain.SuspiciousSessionsAnalysisOptions;
import de.tum.cit.aet.artemis.exam.dto.ActiveExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamChecklistDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamConductionCountsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamDeletionSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamForAssessmentDashboardDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamForImportListDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamForOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamForQuestionPoolDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamIdAndTitleDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamImportDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamImportResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamInformationDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamRegistrationResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamResponseDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoreSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.StudentResultDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamSidebarDataDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUserDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamWithExerciseGroupsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamWithIdAndCourseDTO;
import de.tum.cit.aet.artemis.exam.dto.LockedExamSubmissionDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamForConductionDTO;
import de.tum.cit.aet.artemis.exam.dto.SuspiciousExamSessionsDTO;
import de.tum.cit.aet.artemis.exam.dto.TestExamSolutionGroupDTO;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamWideAnnouncementEventDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.service.ExamAccessService;
import de.tum.cit.aet.artemis.exam.service.ExamArchiveService;
import de.tum.cit.aet.artemis.exam.service.ExamDateService;
import de.tum.cit.aet.artemis.exam.service.ExamDeletionService;
import de.tum.cit.aet.artemis.exam.service.ExamDeletionSummaryService;
import de.tum.cit.aet.artemis.exam.service.ExamImportService;
import de.tum.cit.aet.artemis.exam.service.ExamLiveEventsService;
import de.tum.cit.aet.artemis.exam.service.ExamRegistrationService;
import de.tum.cit.aet.artemis.exam.service.ExamScoreTable;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exam.service.ExamSessionService;
import de.tum.cit.aet.artemis.exam.service.StudentExamService;
import de.tum.cit.aet.artemis.exam.util.ExamDateUtil;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.EntityDeletionProgressDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseForPlagiarismCasesOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseGroupWithIdAndExamDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExamSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.localci.service.AutomaticAfterDueDateService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Exam.
 */
@Conditional(ExamEnabled.class)
@Lazy
@FeatureUsage(UserFeature.EXAM_AUTHORING)
@RestController
@RequestMapping("api/exam/")
public class ExamResource {

    private static final Logger log = LoggerFactory.getLogger(ExamResource.class);

    private static final String ENTITY_NAME = "exam";

    private static final int MAX_WORKING_TIME_SECONDS = 2_592_000;

    private final ChannelRepository channelRepository;

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    @Value("${artemis.course-archives-path}")
    private String examArchivesDirPath;

    private final UserRepository userRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final CourseRepository courseRepository;

    private final ScorePageService scorePageService;

    private final ExamService examService;

    private final ExamArchiveService examArchiveService;

    private final ExamDeletionService examDeletionService;

    private final ExamDeletionSummaryService examDeletionSummaryService;

    private final ExamDateService examDateService;

    private final ExamRegistrationService examRegistrationService;

    private final ExamRepository examRepository;

    private final ExamAccessService examAccessService;

    private final SubmissionService submissionService;

    private final InstanceMessageSendService instanceMessageSendService;

    private final AuthorizationCheckService authCheckService;

    private final AssessmentDashboardService assessmentDashboardService;

    private final ExamImportService examImportService;

    private final CustomAuditEventRepository auditEventRepository;

    private final ChannelService channelService;

    private final ExerciseRepository exerciseRepository;

    private final ExamSessionService examSessionService;

    private final ExamLiveEventsService examLiveEventsService;

    private final StudentExamService studentExamService;

    private final Optional<AutomaticAfterDueDateService> automaticAfterDueDateService;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    public ExamResource(UserRepository userRepository, CourseRepository courseRepository, ExamService examService, ExamArchiveService examArchiveService,
            ExamDeletionService examDeletionService, ExamAccessService examAccessService, InstanceMessageSendService instanceMessageSendService, ExamRepository examRepository,
            SubmissionService submissionService, AuthorizationCheckService authCheckService, ExamDateService examDateService, AssessmentDashboardService assessmentDashboardService,
            ExamRegistrationService examRegistrationService, ExamImportService examImportService, CustomAuditEventRepository auditEventRepository, ChannelService channelService,
            ChannelRepository channelRepository, ExerciseRepository exerciseRepository, ExamSessionService examSessionRepository, ExamLiveEventsService examLiveEventsService,
            StudentExamService studentExamService, Optional<AutomaticAfterDueDateService> automaticAfterDueDateService,
            Optional<SearchableEntityWeaviateService> searchableEntityWeaviateServiceOptional, StudentParticipationRepository studentParticipationRepository,
            ExamDeletionSummaryService examDeletionSummaryService, ScorePageService scorePageService) {
        this.scorePageService = scorePageService;
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.examService = examService;
        this.examArchiveService = examArchiveService;
        this.examDeletionService = examDeletionService;
        this.examDeletionSummaryService = examDeletionSummaryService;
        this.submissionService = submissionService;
        this.examDateService = examDateService;
        this.examRegistrationService = examRegistrationService;
        this.examRepository = examRepository;
        this.examAccessService = examAccessService;
        this.instanceMessageSendService = instanceMessageSendService;
        this.authCheckService = authCheckService;
        this.assessmentDashboardService = assessmentDashboardService;
        this.examImportService = examImportService;
        this.auditEventRepository = auditEventRepository;
        this.channelService = channelService;
        this.channelRepository = channelRepository;
        this.exerciseRepository = exerciseRepository;
        this.examSessionService = examSessionRepository;
        this.examLiveEventsService = examLiveEventsService;
        this.studentExamService = studentExamService;
        this.automaticAfterDueDateService = automaticAfterDueDateService;
        this.searchableEntityWeaviateService = searchableEntityWeaviateServiceOptional;
        this.studentParticipationRepository = studentParticipationRepository;
    }

    /**
     * POST /courses/{courseId}/exams : Create a new exam.
     *
     * @param courseId the course to which the exam belongs
     * @param examDTO  the exam DTO to create
     * @return the ResponseEntity with status 201 (Created) and with body the new exam, or with status 400 (Bad Request) if the exam has already an ID
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("courses/{courseId}/exams")
    @EnforceAtLeastInstructorInCourse
    @ApiResponse(responseCode = "201", description = "The exam was created.")
    public ResponseEntity<ExamDTO> createExam(@PathVariable Long courseId, @Valid @RequestBody ExamUpdateDTO examDTO) throws URISyntaxException {
        log.debug("REST request to create an exam : {}", examDTO);
        if (examDTO.id() != null) {
            throw new BadRequestAlertException("A new exam cannot already have an ID", ENTITY_NAME, "idExists");
        }
        checkExamTitleIsPresentElseThrow(examDTO.title());

        Course course = courseRepository.findByIdElseThrow(courseId);
        Exam exam = examDTO.toEntity();
        exam.setCourse(course);

        checkForExamConflictsElseThrow(courseId, exam);
        checkExamEndsBeforeCourseEndElseThrow(exam);

        // New exams don't have exercise groups, so no need to check

        Exam savedExam = examRepository.save(exam);
        channelService.createExamChannel(savedExam, Optional.ofNullable(examDTO.channelName()));
        searchableEntityWeaviateService.ifPresent(service -> service.upsertExamAsync(ExamSearchableEntityDTO.fromExam(savedExam)));
        return ResponseEntity.created(new URI("/api/exam/courses/" + courseId + "/exams/" + savedExam.getId())).body(ExamDTO.of(savedExam));
    }

    /**
     * PUT /courses/{courseId}/exams : Updates an existing exam.
     * This route does not save changes to the exercise groups. This should be done via the ExerciseGroupResource.
     *
     * @param courseId      the course to which the exam belongs
     * @param examUpdateDTO the exam update DTO containing the new values
     * @return the ResponseEntity with status 200 (OK) and with body the updated exam
     */
    @PutMapping("courses/{courseId}/exams")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamDTO> updateExam(@PathVariable Long courseId, @Valid @RequestBody ExamUpdateDTO examUpdateDTO) {
        log.debug("REST request to update an exam : {}", examUpdateDTO);

        if (examUpdateDTO.id() == null) {
            throw new BadRequestAlertException("An exam update must have an ID", ENTITY_NAME, "idMissing");
        }
        checkExamTitleIsPresentElseThrow(examUpdateDTO.title());

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examUpdateDTO.id());

        // Fetch the original exam from the database (this is the managed entity)
        Exam originalExam = examRepository.findByIdElseThrow(examUpdateDTO.id());
        var originalExamDuration = originalExam.getExamMode().isReal() ? originalExam.getDuration() : originalExam.getWorkingTime();
        ZonedDateTime originalVisibleDate = originalExam.getVisibleDate();
        ZonedDateTime originalStartDate = originalExam.getStartDate();
        ZonedDateTime originalEndDate = originalExam.getEndDate();
        Integer originalGracePeriod = originalExam.getGracePeriod();
        ZonedDateTime originalExampleSolutionPublicationDate = originalExam.getExampleSolutionPublicationDate();
        ZonedDateTime originalLatestEndDate = automaticAfterDueDateService.map(service -> service.getLatestExamEndDateWithGrace(originalExam)).orElse(null);

        // The Exam Mode cannot be changed after creation -> Compare request with version in the database
        if (examUpdateDTO.examMode() != originalExam.getExamMode()) {
            throw new ConflictException("The Exam Mode cannot be changed after creation", ENTITY_NAME, "examModeMismatch");
        }

        // Apply DTO values to the managed entity
        examUpdateDTO.applyTo(originalExam);
        examDateService.checkSupervisedSessionStartChangeAllowedElseThrow(originalExam.getExamMode(), originalStartDate, originalExam.getStartDate(), now());
        if (originalStartDate != null && originalExam.getStartDate() != null) {
            examDateService.checkSupervisedSessionEndChangeAllowedElseThrow(originalExam.getId(), originalExam.getExamMode(),
                    Exam.supervisedSessionEndDate(originalStartDate, originalExamDuration), originalExam.getSupervisedSessionEndDate(), now());
        }

        // Validate the updated exam
        checkForExamConflictsElseThrow(courseId, originalExam);
        // An exam that already ends after its course stays editable, only moving its end date is checked, so that old exams do not get stuck
        if (originalEndDate == null || !originalEndDate.isEqual(originalExam.getEndDate())) {
            checkExamEndsBeforeCourseEndElseThrow(originalExam);
        }
        // Separate from the generic conflict checks because it needs the pre-update duration: a duration change rescales
        // the individual working time extensions further down, so the invariant has to hold for the PROJECTED state.
        checkExamSummaryPublicationDateAfterIndividualEndDatesElseThrow(originalExam, originalExamDuration, originalExampleSolutionPublicationDate);

        Channel updatedChannel = channelService.updateExamChannel(originalExam);

        Exam savedExam = examRepository.save(originalExam);
        channelService.notifyExamChannelOfDateChange(originalVisibleDate, savedExam);

        User instructor = userRepository.getUser();
        final var auditEvent = new AuditEvent(instructor.getLogin(), Constants.UPDATE_EXAM, "exam=" + savedExam.getId());
        auditEventRepository.add(auditEvent);

        // NOTE: We have to get exercises and groups as we need them for re-scheduling
        Exam examWithExercises = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(savedExam.getId(), false);

        Comparator<ZonedDateTime> comparator = ExamDateUtil.truncatedComparator();
        boolean visibleOrStartDateChanged = comparator.compare(originalVisibleDate, savedExam.getVisibleDate()) != 0
                || comparator.compare(originalStartDate, savedExam.getStartDate()) != 0;
        boolean endDateChanged = comparator.compare(originalEndDate, savedExam.getEndDate()) != 0;
        boolean gracePeriodChanged = !Objects.equals(originalGracePeriod, savedExam.getGracePeriod());

        // NOTE: if the end date was changed, we need to update student exams and re-schedule exercises
        int savedExamDuration = savedExam.getExamMode().isReal() ? savedExam.getDuration() : savedExam.getWorkingTime();
        int workingTimeChange = savedExamDuration - originalExamDuration;
        if (workingTimeChange != 0) {
            Exam examWithStudentExams = examRepository.findOneWithEagerExercisesGroupsAndStudentExams(savedExam.getId());
            examService.updateStudentExamsAndRescheduleExercises(examWithStudentExams, originalExamDuration, workingTimeChange);
        }
        // If the schedule (start/end date) changed but the working time did not, the block above did not run, so
        // conducting students are never told about the new schedule. Push a schedule update carrying the new dates so
        // their pre-start countdown and start-based content visibility recompute. Only relevant while students may be in
        // the pre-start conduction window (from the original start minus EXAM_START_WAIT_TIME_MINUTES until the exam
        // ends); a routine edit of a far-future exam reaches no conducting student and is skipped.
        else {
            boolean startDateChanged = comparator.compare(originalStartDate, savedExam.getStartDate()) != 0;
            ZonedDateTime now = now();
            boolean withinConductionWindow = originalStartDate != null && savedExam.getEndDate() != null
                    && now.isAfter(originalStartDate.minusMinutes(EXAM_START_WAIT_TIME_MINUTES)) && now.isBefore(savedExam.getEndDate());
            // Practice exams have no instructor-controlled pre-start countdown and their clients do not subscribe to these
            // updates, so skip them to avoid persisting unused events.
            if ((startDateChanged || endDateChanged) && withinConductionWindow && savedExam.getExamMode().isReal()) {
                Exam examWithStudentExams = examRepository.findOneWithEagerExercisesGroupsAndStudentExams(savedExam.getId());
                examService.sendScheduleUpdateToStudentExams(examWithStudentExams);
            }
        }

        boolean scheduleRelevantExamSettingsChanged = visibleOrStartDateChanged || endDateChanged || workingTimeChange != 0 || gracePeriodChanged;
        if (scheduleRelevantExamSettingsChanged) {
            if (automaticAfterDueDateService.isPresent()) {
                automaticAfterDueDateService.orElseThrow().updateAndSaveBuildAndTestDateInProgrammingExercisesOfExam(examWithExercises, originalLatestEndDate);
            }
            final Set<Long> programmingExerciseIds = examWithExercises.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream())
                    .filter(ProgrammingExercise.class::isInstance).map(DomainObject::getId).collect(Collectors.toSet());
            // for all programming exercises in the exam, send their ids for scheduling
            programmingExerciseIds.forEach(instanceMessageSendService::sendProgrammingExerciseSchedule);
        }

        examService.syncExamExercisesMetadata(examWithExercises, visibleOrStartDateChanged, endDateChanged);

        if (updatedChannel != null) {
            savedExam.setChannelName(examUpdateDTO.channelName());
        }

        searchableEntityWeaviateService.ifPresent(service -> service.upsertExamAsync(ExamSearchableEntityDTO.fromExam(savedExam)));

        return ResponseEntity.ok(ExamDTO.of(savedExam));
    }

    /**
     * PATCH /courses/{courseId}/exams/{examId}/working-time : Update the working time of all exams
     *
     * @param courseId          the course ID to which the exam belong to
     * @param examId            the exam ID the working time should be extended for
     * @param workingTimeChange the working time change in seconds (can be positive or negative, but must not be 0)
     * @return the ResponseEntity with status 200 (OK) and with the updated exam as body
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @PatchMapping("courses/{courseId}/exams/{examId}/working-time")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamDTO> updateExamWorkingTime(@PathVariable Long courseId, @PathVariable Long examId, @RequestBody int workingTimeChange) {
        log.debug("REST request to update the working time of exam with id {}", examId);

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        if (workingTimeChange == 0) {
            throw new BadRequestException();
        }

        // NOTE: We have to get exercise groups as `scheduleModelingExercises` needs them.
        // We also need all student exams for updateStudentExamsAndRescheduleExercises.
        Exam exam = examRepository.findOneWithEagerExercisesGroupsAndStudentExams(examId);
        var originalExamDuration = exam.getDuration();
        int originalWorkingTime = exam.getWorkingTime();
        final ZonedDateTime originalLatestExamEndDateWithGrace = automaticAfterDueDateService.map(service -> service.getLatestExamEndDateWithGrace(exam)).orElse(null);

        // Validate before mutating, using long arithmetic so extreme deltas cannot wrap around.
        long newWorkingTime = (long) originalWorkingTime + workingTimeChange;
        long newDuration = (long) originalExamDuration + workingTimeChange;
        if (newWorkingTime <= 0 || newDuration <= 0 || (!exam.getExamMode().isReal() && newWorkingTime > newDuration)) {
            throw new BadRequestAlertException("The working time must be positive and fit within the exam's working window.", ENTITY_NAME, "examTimes");
        }
        if (newDuration > Integer.MAX_VALUE) {
            throw new BadRequestAlertException("The exam's working window exceeds the supported duration.", ENTITY_NAME, "examTimes");
        }
        checkExamWorkingTimeLimitElseThrow(newWorkingTime);
        if (exam.getStartDate() != null) {
            examDateService.checkSupervisedSessionEndChangeAllowedElseThrow(examId, exam.getExamMode(), Exam.supervisedSessionEndDate(exam.getStartDate(), originalWorkingTime),
                    Exam.supervisedSessionEndDate(exam.getStartDate(), (int) newWorkingTime), now());
        }
        if (exam.getExamMode().isReal()) {
            checkExamWorkingTimeLimitElseThrow(newDuration);
        }

        // Practice exams have an availability window independent of their regular working time.
        int originalRegularWorkingTime = exam.getExamMode().isReal() ? originalExamDuration : originalWorkingTime;
        // Validate every student projection before saving the exam, so overflow cannot leave a partial update.
        try {
            for (StudentExam studentExam : exam.getStudentExams()) {
                ExamDateService.projectWorkingTimeAfterDurationChange(studentExam.getWorkingTime(), originalRegularWorkingTime, workingTimeChange);
            }
        }
        catch (ArithmeticException exception) {
            throw new BadRequestAlertException("The resulting student working time exceeds the supported range.", ENTITY_NAME, "examTimes");
        }

        // 1. Update the end date & working time of the exam
        exam.setEndDate(exam.getEndDate().plusSeconds(workingTimeChange));
        exam.setWorkingTime((int) newWorkingTime);
        checkExamEndsBeforeCourseEndElseThrow(exam);

        // The submission overview must never become visible while a student is still writing, so validate against the
        // PROJECTED latest individual end date: step 2 rescales the existing individual extensions by the same duration
        // change, so checking only the new nominal end date would miss an extended student crossing the publication
        // date. Safe to validate after mutating: the exam is detached here, and throwing skips the save below.
        checkExamSummaryPublicationDateAfterIndividualEndDatesElseThrow(exam, originalExamDuration, exam.getExampleSolutionPublicationDate());
        checkExamForWorkingTimeConflictsElseThrow(exam);
        examRepository.save(exam);

        // 2. Re-calculate the working times of all student exams
        examService.updateStudentExamsAndRescheduleExercises(exam, originalRegularWorkingTime, workingTimeChange);
        if (automaticAfterDueDateService.isPresent()) {
            automaticAfterDueDateService.orElseThrow().updateAndSaveBuildAndTestDateInProgrammingExercisesOfExam(exam, originalLatestExamEndDateWithGrace)
                    .forEach(instanceMessageSendService::sendProgrammingExerciseSchedule);
        }

        // 3. Update Weaviate exercise metadata since the exam end date changed
        examService.syncExamExercisesMetadata(exam);

        searchableEntityWeaviateService.ifPresent(service -> service.upsertExamAsync(ExamSearchableEntityDTO.fromExam(exam)));

        return ResponseEntity.ok(ExamDTO.of(exam));
    }

    /**
     * @param courseId the course containing the exam
     * @param examId   the exam whose announcement history is requested
     * @return all exam-wide announcements, including their original timestamps
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @GetMapping("courses/{courseId}/exams/{examId}/announcements")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<ExamWideAnnouncementEventDTO>> getExamAnnouncements(@PathVariable Long courseId, @PathVariable Long examId) {
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        return ResponseEntity.ok(examLiveEventsService.getAnnouncements(examId));
    }

    /**
     * POST /courses/{courseId}/exams/{examId}/announcements : Create a new announcement for the exam.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the exam to which the announcement belongs
     * @param message  the message of the announcement
     * @return the ResponseEntity with status 200 (OK) and with the new announcement as body
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @PostMapping("courses/{courseId}/exams/{examId}/announcements")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamWideAnnouncementEventDTO> createExamAnnouncement(@PathVariable Long courseId, @PathVariable Long examId, @RequestBody String message) {
        long start = System.nanoTime();
        log.debug("REST request to create an announcement for exam with id {}", examId);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        var exam = examRepository.findByIdElseThrow(examId);

        if (!exam.isVisibleToStudents()) {
            throw new BadRequestAlertException("Exam is not visible to students", "exam", "examNotVisible");
        }

        var event = examLiveEventsService.createAndDistributeExamAnnouncementEvent(exam, message);
        log.debug("createExamAnnouncement took {} for exam {}", TimeLogUtil.formatDurationFrom(start), examId);
        return ResponseEntity.ok(event.asDTO());
    }

    /**
     * POST /courses/{courseId}/exam-import : Imports a new exam with exercises.
     *
     * @param courseId      the course to which the exam belongs
     * @param examImportDTO the exam import DTO containing the exam data and exercise group references
     * @param importId      an optional client-supplied id; when present, live import progress is sent to the importing user over a websocket
     * @return the ResponseEntity with status 201 (Created) and with body the newly imported exam, or with status 400 (Bad Request) if the exam has already an ID
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @PostMapping("courses/{courseId}/exam-import")
    @EnforceAtLeastInstructorInCourse
    @ApiResponse(responseCode = "201", description = "The exam was imported.")
    public ResponseEntity<ExamImportResultDTO> importExamWithExercises(@PathVariable Long courseId, @Valid @RequestBody ExamImportDTO examImportDTO,
            @RequestParam(required = false) String importId) throws URISyntaxException, IOException {
        log.debug("REST request to import an exam : {}", examImportDTO);
        checkExamTitleIsPresentElseThrow(examImportDTO.title());

        // Load the course and create the Exam entity from the DTO
        Course course = courseRepository.findByIdElseThrow(courseId);
        Exam examToBeImported = examImportDTO.toEntity(course);

        // The user also needs the editor role in the course of every source exercise
        examImportService.checkEditorAccessToSourceExercisesElseThrow(examToBeImported.getExerciseGroups());

        // Validate the Exam dates and configuration
        checkForExamConflictsElseThrow(courseId, examToBeImported);
        checkExamEndsBeforeCourseEndElseThrow(examToBeImported);

        // Import Exam with Exercises and create a channel for the exam. When the client supplies an importId, live progress
        // is reported to the importing user over a websocket so the UI can show a progress dialog while this request runs.
        ExamImportResultDTO importResult = examImportService.importExamWithExercises(examToBeImported, importId, userRepository.getCurrentUserLogin());
        ExamIdAndTitleDTO examCopied = importResult.exam();

        // The exam is always created. Any exercises that could not be imported are reported in the response body, split
        // into "skipped" (cleanly not imported) and "incomplete" (failed partway, may need review), so the client can
        // give precise feedback instead of the whole import failing.
        HttpHeaders headers = HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, examCopied.title());

        return ResponseEntity.created(new URI("/api/exam/courses/" + courseId + "/exams/" + examCopied.id())).headers(headers).body(importResult);
    }

    /**
     * Checks if the input values are set correctly. More details in the corresponding methods
     *
     * @param courseId the exam should belong to.
     * @param exam     which should be checked.
     */
    private void checkForExamConflictsElseThrow(Long courseId, Exam exam) {
        checkExamCourseIdElseThrow(courseId, exam);
        checkExamTitleLengthElseThrow(exam);
        checkExamTextLengthElseThrow(exam);
        checkExamForDatesConflictsElseThrow(exam);
        checkExamNumericFieldLimitsElseThrow(exam);
        checkExamForWorkingTimeConflictsElseThrow(exam);
        checkExamPointsAndCorrectionRoundsElseThrow(exam);

        checkExamAttendanceCheckSettings(exam);
    }

    /**
     * Checks that the exam start/end and confirmation texts do not exceed the allowed length. The client caps these too,
     * but crafted requests and import payloads bypass the UI.
     *
     * @param exam the exam to be checked
     */
    private void checkExamTextLengthElseThrow(Exam exam) {
        boolean anyTextTooLong = Stream.of(exam.getStartText(), exam.getEndText(), exam.getConfirmationStartText(), exam.getConfirmationEndText())
                .anyMatch(text -> text != null && text.length() > Constants.EXAM_TEXT_MAX_LENGTH);
        if (anyTextTooLong) {
            throw new BadRequestAlertException("An exam text is too long. Maximum allowed is " + Constants.EXAM_TEXT_MAX_LENGTH + " characters.", ENTITY_NAME, "examTextTooLong");
        }
    }

    /**
     * Checks that the correct course is present and set
     *
     * @param courseId the course to which the exam should be linked
     * @param exam     the exam to be checked
     */
    private void checkExamCourseIdElseThrow(Long courseId, Exam exam) {
        if (exam.getCourse() == null) {
            throw new BadRequestAlertException("An exam has to belong to a course.", ENTITY_NAME, "noCourse");
        }

        if (!exam.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The course id does not match the id of the course connected to the exam.", ENTITY_NAME, "wrongCourseId");
        }
    }

    /**
     * Checks that the exam title does not exceed the database column limit. The client caps this too, but crafted requests and import payloads bypass the UI.
     *
     * @param exam the exam to be checked
     */
    private void checkExamTitleLengthElseThrow(Exam exam) {
        if (exam.getTitle() != null && exam.getTitle().length() > Constants.EXAM_TITLE_MAX_LENGTH) {
            throw new BadRequestAlertException("The exam title is too long. Maximum allowed is " + Constants.EXAM_TITLE_MAX_LENGTH + " characters.", ENTITY_NAME,
                    "examTitleTooLong");
        }
    }

    /**
     * Checks that the exam title is present, so an exam is never created or updated with a missing or blank title. The client marks this too, but crafted requests and import
     * payloads bypass the UI. This validates the raw request title before it is mapped to an entity, because {@link Exam#setTitle} would throw on a null title during mapping.
     *
     * @param title the exam title from the request
     */
    private void checkExamTitleIsPresentElseThrow(String title) {
        if (title == null || title.isBlank()) {
            throw new BadRequestAlertException("The exam title must not be empty.", ENTITY_NAME, "examTitleEmpty");
        }
    }

    /**
     * Validates numeric field limits for exam configuration.
     * Maximum values:
     * - Working time: 2592000 seconds (30 days)
     * - Grace period: 3600 seconds (1 hour)
     * - Exam max points: 9999
     * - Number of exercises: 100
     *
     * @param exam the exam to be checked
     */
    private void checkExamNumericFieldLimitsElseThrow(Exam exam) {
        checkExamWorkingTimeLimitElseThrow(exam.getExamMode().isReal() ? exam.getDuration() : exam.getWorkingTime());

        // Grace period: max 1 hour = 3600 seconds
        if (exam.getGracePeriod() != null && exam.getGracePeriod() > 3600) {
            throw new BadRequestAlertException("The grace period is too long. Maximum allowed is 3600 seconds.", ENTITY_NAME, "examGracePeriodTooHigh");
        }

        // Max points: max MAX_GRADING_POINTS
        if (exam.getExamMaxPoints() > Constants.MAX_GRADING_POINTS) {
            throw new BadRequestAlertException("The maximum points value is too high. Maximum allowed is " + Constants.MAX_GRADING_POINTS + ".", ENTITY_NAME,
                    "examMaxPointsTooHigh");
        }

        // Number of exercises: max 100
        if (exam.getNumberOfExercisesInExam() != null && exam.getNumberOfExercisesInExam() > 100) {
            throw new BadRequestAlertException("The number of exercises is too high. Maximum allowed is 100.", ENTITY_NAME, "examNumberOfExercisesTooHigh");
        }
    }

    private void checkExamWorkingTimeLimitElseThrow(long workingTime) {
        if (workingTime > MAX_WORKING_TIME_SECONDS) {
            throw new BadRequestAlertException("The working time is too long. Maximum allowed is 30 days (43200 minutes).", ENTITY_NAME, "examWorkingTimeTooHigh");
        }
    }

    /**
     * Checks that the visible/start/end-dates are present and in the correct order.
     * visibleDate < startDate < endDate
     *
     * @param exam the exam to be checked
     */
    private void checkExamForDatesConflictsElseThrow(Exam exam) {
        if (exam.getVisibleDate() == null || exam.getStartDate() == null || exam.getEndDate() == null) {
            throw new BadRequestAlertException("An exam has to have times when it becomes visible, starts, and ends as well as a working time.", ENTITY_NAME, "examTimes");
        }

        if (!exam.getVisibleDate().isBefore(exam.getStartDate()) || !exam.getStartDate().isBefore(exam.getEndDate())) {
            throw new BadRequestAlertException("The visible date has to be before the start date and the start date has to be before the end date", ENTITY_NAME, "examTimes");
        }

        if (exam.getExampleSolutionPublicationDate() != null && exam.getExampleSolutionPublicationDate().isBefore(exam.getEndDate())) {
            throw new BadRequestAlertException("Example solutions cannot be published before the end date of an exam.", ENTITY_NAME, "examTimes");
        }

        if (exam.getExamSummaryPublicationDate() != null) {
            if (!exam.getExamSummaryPublicationDate().isAfter(exam.getEndDate())) {
                throw new BadRequestAlertException("The exam summary must be published after the end date of an exam.", ENTITY_NAME, "examTimes");
            }
            // the overview must never lag behind the grades: if a publish results date is set, the summary has to be visible no later than the results
            if (exam.getPublishResultsDate() != null && exam.getExamSummaryPublicationDate().isAfter(exam.getPublishResultsDate())) {
                throw new BadRequestAlertException("The exam summary cannot be published after the results are published.", ENTITY_NAME, "examTimes");
            }
        }
    }

    /**
     * Checks that the exam ends no later than its course. The template, solution, tests and auxiliary repositories of the programming exercises of an exam are read-only after the
     * course end, so an exam that ends later could no longer be fixed while it is running or being corrected.
     *
     * @param exam the exam to be checked, with its course and its dates set
     */
    private void checkExamEndsBeforeCourseEndElseThrow(Exam exam) {
        if (exam.getEndDate().isAfter(exam.getCourse().getEndDate())) {
            throw new BadRequestAlertException("The exam cannot end after the end date of its course.", ENTITY_NAME, "examEndAfterCourseEnd");
        }
    }

    /**
     * Checks that neither the submission overview nor the example solutions would become visible while a student with an individual working time extension is still writing.
     * <p>
     * {@link #checkExamForDatesConflictsElseThrow} only compares against the nominal end date, but individual extensions can push a student exam past it. When the update also
     * changes the exam duration, {@link ExamService#updateStudentExamsAndRescheduleExercises} rescales those extensions proportionally AFTER this validation runs, so the check
     * has to look at the PROJECTED working times: an extension that is still below the publication date today can cross it once recalculated. Skipped for exams that do not
     * exist yet (creation, so no student exams) and for exams without a configured publication date.
     *
     * <p>
     * Example solutions that are already published stay out of the check unless their date changes: their content cannot be withheld any more, and older exams whose
     * extensions reached past that date must stay editable.
     *
     * @param exam                                   the exam to be checked, already carrying the new dates
     * @param originalExamDuration                   the exam duration in seconds before this update
     * @param originalExampleSolutionPublicationDate the publication date of the example solutions before this update
     */
    private void checkExamSummaryPublicationDateAfterIndividualEndDatesElseThrow(Exam exam, int originalExamDuration,
            @Nullable ZonedDateTime originalExampleSolutionPublicationDate) {
        if (exam.getId() == null || !exam.getExamMode().isReal() || exam.getExamSummaryPublicationDate() == null && exam.getExampleSolutionPublicationDate() == null) {
            return;
        }
        ZonedDateTime latestIndividualExamEndDate = examDateService.getLatestIndividualExamEndDateAfterDurationChange(exam, originalExamDuration);
        if (exam.getExamSummaryPublicationDate() != null && !exam.getExamSummaryPublicationDate().isAfter(latestIndividualExamEndDate)) {
            throw new BadRequestAlertException("The exam summary must be published after the individual end date of every student, including working time extensions.", ENTITY_NAME,
                    "examSummaryPublicationDateBeforeIndividualEnd");
        }
        // the same holds for the example solutions, which are compared with the nominal end date only in the check of the dates
        ZonedDateTime exampleSolutionPublicationDate = exam.getExampleSolutionPublicationDate();
        boolean exampleSolutionPublicationPending = exampleSolutionPublicationDate != null && (exampleSolutionPublicationDate.isAfter(now())
                || originalExampleSolutionPublicationDate == null || !exampleSolutionPublicationDate.isEqual(originalExampleSolutionPublicationDate));
        if (exampleSolutionPublicationPending && exampleSolutionPublicationDate.isBefore(latestIndividualExamEndDate)) {
            throw new BadRequestAlertException("Example solutions cannot be published before the individual end date of every student, including working time extensions.",
                    ENTITY_NAME, "exampleSolutionPublicationDateBeforeIndividualEnd");
        }
    }

    /**
     * Validates the working time, which should be equal (real exams) or smaller / equal (practice exam) to the
     * difference between start- and endDate.
     *
     * @param exam the exam to be checked
     */
    private void checkExamForWorkingTimeConflictsElseThrow(Exam exam) {
        var examDuration = exam.getDuration();

        if (!exam.getExamMode().isReal()) {
            if (exam.getWorkingTime() > examDuration || exam.getWorkingTime() < 1) {
                throw new BadRequestAlertException("For practice exams, the working time must be at least 1 and at most the duration of the working window.", ENTITY_NAME,
                        "examTimes");
            }
        }
        else if (exam.getWorkingTime() != examDuration) {
            /*
             * Set the working time to the time difference for real exams, if not done by the client. This can be an issue if the working time calculation in the client is not
             * performed (e.g. for Cypress-2E2-Tests). However, since the working time currently depends on the start- and end-date, we can do a server-side assignment
             */
            exam.setWorkingTime(examDuration);
        }
    }

    /**
     * Checks if the exam has at least one point achievable
     *
     * @param exam the exam to be checked
     */
    private void checkExamPointsAndCorrectionRoundsElseThrow(Exam exam) {
        if (exam.getExamMaxPoints() <= 0) {
            throw new BadRequestAlertException("An exam cannot have negative points.", ENTITY_NAME, "negativePoints");
        }

        if (!exam.getExamMode().isReal() && exam.getNumberOfCorrectionRoundsInExam() != 0) {
            throw new BadRequestAlertException("A practiceExam has to have 0 correction rounds", ENTITY_NAME, "correctionRoundViolation");
        }

        if (exam.getExamMode().isReal() && (exam.getNumberOfCorrectionRoundsInExam() <= 0 || exam.getNumberOfCorrectionRoundsInExam() > 2)) {
            throw new BadRequestAlertException("A realExam has to have either 1 or 2 correction rounds", ENTITY_NAME, "correctionRoundViolation");
        }
    }

    /**
     * Checks if the practice exam doesn't have attendance check turned on
     *
     * @param exam the exam to be checked
     */
    private void checkExamAttendanceCheckSettings(Exam exam) {
        if (!exam.getExamMode().isReal() && exam.isExamWithAttendanceCheck()) {
            throw new BadRequestAlertException("A practice exam cannot have attendance check turned on", ENTITY_NAME, "attendanceCheckViolation");
        }
    }

    /**
     * GET /exams/active : Returns all currently active exams the user is allowed to access.
     *
     * <p>
     * <b>Usage:</b> This endpoint is exclusively used by the exam attendance check app
     * (mobile/tablet). It is not used by the Artemis web client.
     * </p>
     *
     * <p>
     * <b>Visibility rules:</b> An exam is considered <i>active</i> if its {@code visibleDate}
     * lies within a specific time window relative to the current time. The window depends
     * on the user’s role <b>in the corresponding course</b>:
     * <ul>
     * <li><b>Instructors</b> see exams visible from <i>now − 7 days</i> to <i>now + 7 days</i>.</li>
     * <li><b>Editors and tutors</b> see exams visible from <i>now</i> to <i>now + 7 days</i>.</li>
     * </ul>
     * These role-dependent windows ensure that instructors retain broader operational visibility,
     * while tutors and editors see only upcoming exams.
     * </p>
     *
     * @param pageable pagination parameters supplied by the client (page number, size, sort)
     * @return a {@link ResponseEntity} with status 200 (OK) and the list of visible active exams;
     *         the list may be empty if no active exams exist
     */
    @ApiResponse(responseCode = "200", headers = { @Header(name = "X-Total-Count", schema = @Schema(type = "integer")) })
    @GetMapping("exams/active")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<ActiveExamDTO>> getAllActiveExams(@ParameterObject Pageable pageable) {
        final var user = userRepository.getUserWithAuthorities();
        Page<ActiveExamDTO> page = examService.getAllActiveExams(pageable, user);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return new ResponseEntity<>(page.getContent(), headers, HttpStatus.OK);
    }

    /**
     * GET /exams : Find all exams the user is allowed to access for import
     *
     * <p>
     * This endpoint backs the exam / exercise-group import dialogs, which let a user pick a source exam to import from.
     * Creating and importing exams requires instructor access (see {@link #createExam} and {@link #importExamWithExercises}).
     * The search query restricts both results and page counts to courses where the caller currently holds the instructor
     * role. Other authenticated users receive an empty result.
     *
     * @param withExercises if only exams with at least one exercise Groups should be considered
     * @param search        Pageable with all relevant information
     * @return the ResponseEntity with status 200 (OK) and a list of exams. The list can be empty
     */
    // The generic sort column of the search object is not documented by springdoc on its own.
    @Parameter(name = "sortedColumn", in = ParameterIn.QUERY, schema = @Schema(type = "string"))
    @GetMapping("exams")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<SearchResultPageDTO<ExamForImportListDTO>> getAllExamsOnPage(@RequestParam(defaultValue = "false") boolean withExercises,
            @ParameterObject SearchTermPageableSearchDTO<String> search) {
        final var user = userRepository.getUserWithAuthorities();
        return ResponseEntity.ok(examService.getAllOnPageWithSize(search, user, withExercises));
    }

    /**
     * GET /exams/{examId} : Find an exam by id with exercises for the exam import
     *
     * @param examId the exam to find
     * @return the ResponseEntity with status 200 (OK) and with the found exam as body
     */
    @GetMapping("exams/{examId}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamWithExerciseGroupsDTO> getExamForImportWithExercises(@PathVariable Long examId) {
        log.debug("REST request to get exam : {} for import with exercises", examId);

        Exam exam = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(examId, true);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(exam.getCourse().getId(), examId);

        return ResponseEntity.ok(ExamWithExerciseGroupsDTO.ofImport(exam));
    }

    /**
     * GET /courses/{courseId}/exams/{examId} : Find an exam by id.
     *
     * @param courseId           the course to which the exam belongs
     * @param examId             the exam to find
     * @param withExerciseGroups boolean flag whether to include all exercise groups of the exam
     * @return the ResponseEntity with status 200 (OK) and with the found exam as body
     */
    @GetMapping("courses/{courseId}/exams/{examId}")
    @EnforceAtLeastStudent
    @ManualConfig
    @ApiResponse(responseCode = "200", description = "The exam, either the scalar core (withExerciseGroups=false) or the variant with its exercise groups (withExerciseGroups=true)", content = @Content(schema = @Schema(anyOf = {
            ExamDTO.class, ExamWithExerciseGroupsDTO.class })))
    public ResponseEntity<ExamResponseDTO> getExam(@PathVariable Long courseId, @PathVariable Long examId, @RequestParam(defaultValue = "false") boolean withExerciseGroups) {
        log.debug("REST request to get exam : {}", examId);

        examAccessService.checkCourseAndExamAccessForEditorElseThrow(courseId, examId);

        if (!withExerciseGroups) {
            Exam exam = examRepository.findByIdElseThrow(examId);
            Channel channel = channelRepository.findChannelByExamId(exam.getId());
            if (channel != null) {
                exam.setChannelName(channel.getName());
            }
            return ResponseEntity.ok(ExamDTO.of(exam));
        }

        Exam exam = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(examId, true);
        examService.setExamProperties(exam);
        return ResponseEntity.ok(ExamWithExerciseGroupsDTO.ofDetailed(exam));
    }

    /**
     * GET /exams/{examId}/title : Returns the title of the exam with the given id
     *
     * @param examId the id of the exam
     * @return the title of the exam wrapped in an ResponseEntity or 404 Not Found if no exam with that id exists
     */
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping(value = "exams/{examId}/title", produces = MediaType.TEXT_PLAIN_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<String> getExamTitle(@PathVariable Long examId) {
        long courseId = examRepository.findCourseIdById(examId).orElseThrow(() -> new EntityNotFoundException("Exam", examId));
        authCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.STUDENT, courseId);
        final var title = examRepository.getExamTitle(examId);
        return title == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(title);
    }

    /**
     * GET /courses/{courseId}/exams/{examId} : Find an exam by id.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the exam to find
     * @return the ResponseEntity with status 200 (OK) and with the found exam as body
     */
    @FeatureUsage(UserFeature.EXAM_SCORES)
    @GetMapping("courses/{courseId}/exams/{examId}/statistics")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<ExamChecklistDTO> getExamStatistics(@PathVariable Long courseId, @PathVariable Long examId) {
        examAccessService.checkCourseAndExamAccessForTeachingAssistantElseThrow(courseId, examId);
        return ResponseEntity.ok(examService.getStatsForChecklist(examId, false));
    }

    /**
     * Returns the full management checklist, including preparation and conduction counts.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the exam whose checklist is requested
     * @return the instructor checklist statistics
     */
    @FeatureUsage(UserFeature.EXAM_SCORES)
    @GetMapping("courses/{courseId}/exams/{examId}/statistics/for-instructor")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<ExamChecklistDTO> getExamStatisticsForInstructor(@PathVariable Long courseId, @PathVariable Long examId) {
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        return ResponseEntity.ok(examService.getStatsForChecklist(examId, true));
    }

    /**
     * Returns only the conduction counts, without loading exercises or assessment and complaint statistics.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the exam whose counts are requested
     * @return the generated, started and submitted student exam counts, excluding test runs
     */
    @FeatureUsage(UserFeature.EXAM_SCORES)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/exams/{examId}/statistics/conduction")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<ExamConductionCountsDTO> getExamConductionCounts(@PathVariable Long courseId, @PathVariable Long examId) {
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        return ResponseEntity.ok(examService.getConductionCounts(examId));
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/scores : Find scores for an exam by id.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the exam to find
     * @return the ResponseEntity with status 200 (OK) and with the found ExamScoreDTO as body
     */
    @FeatureUsage(UserFeature.EXAM_SCORES)
    @GetMapping("courses/{courseId}/exams/{examId}/scores")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamScoresDTO> getExamScore(@PathVariable Long courseId, @PathVariable Long examId) {
        long start = System.currentTimeMillis();
        log.info("REST request to get score for exam : {}", examId);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        ExamScoresDTO examScoresDTO = examService.calculateExamScores(examId);
        log.info("get scores for exam {} took {}ms", examId, System.currentTimeMillis() - start);
        return ResponseEntity.ok(examScoresDTO);
    }

    /**
     * Returns one page of exam results to an instructor. The export loads full details separately.
     *
     * @param courseId course the instructor manages
     * @param examId   exam in that course
     * @param request  filters, sort order and requested page
     * @return the matching rows and, on a fresh calculation, statistics for the complete roster
     */
    @FeatureUsage(UserFeature.EXAM_SCORES)
    @UsageInteraction(FeatureInteraction.VIEW)
    @PostMapping("courses/{courseId}/exams/{examId}/scores/page")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ScorePageDTO<StudentResultDTO, ExamScoreSummaryDTO>> getExamScorePage(@PathVariable Long courseId, @PathVariable Long examId,
            @Valid @RequestBody ScorePageRequestDTO request) {
        var course = examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        return ResponseEntity.ok(scorePageService.page("exam:" + courseId + ":" + examId, request, StudentResultDTO.class,
                () -> ExamScoreTable.table(examService.calculateExamScores(examId)), row -> ExamScoreTable.matches(request, row, course.getAccuracyOfScores()),
                ExamScoreTable.order(request.sort()), Comparator.comparingLong(StudentResultDTO::userId)));
    }

    /**
     * GET /courses/:courseId/exams/:examId/exam-for-assessment-dashboard
     *
     * @param courseId the id of the course to retrieve
     * @param examId   the id of the exam that contains the exercises
     * @return data about a course including all exercises, plus some data for the tutor as tutor status for assessment
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @GetMapping("courses/{courseId}/exams/{examId}/exam-for-assessment-dashboard")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<ExamForAssessmentDashboardDTO> getExamForAssessmentDashboard(@PathVariable long courseId, @PathVariable long examId) {
        log.debug("REST request /courses/{courseId}/exams/{examId}/exam-for-assessment-dashboard");

        Exam exam = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(examId, false);
        Course course = exam.getCourse();
        checkExamCourseIdElseThrow(courseId, exam);

        User user = userRepository.getUserWithAuthorities();
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, course, user);

        if (ZonedDateTime.now().isBefore(exam.getEndDate()) && authCheckService.isTeachingAssistantInCourse(course, user)) {
            // tutors cannot access the exercises before the exam ends
            throw new AccessForbiddenException("exam", examId);
        }

        Set<Exercise> exercises = new HashSet<>();
        // extract all exercises for all the exam
        for (ExerciseGroup exerciseGroup : exam.getExerciseGroups()) {
            exerciseGroup.setExercises(courseRepository.filterInterestingExercisesForAssessmentDashboards(exerciseGroup.getExercises()));
            exercises.addAll(exerciseGroup.getExercises());
        }
        var tutors = assessmentDashboardService.prepareDashboard(exercises, user.getId(), exam.getNumberOfCorrectionRoundsInExam());
        return ResponseEntity.ok(ExamForAssessmentDashboardDTO.of(exam, tutors));
    }

    /**
     * GET /courses/:courseId/exams/:examId/exam-for-test-run-assessment-dashboard
     *
     * @param courseId the id of the course to retrieve
     * @param examId   the id of the exam that contains the exercises
     * @return data about an exam test run including all exercises, plus some data for the tutor as tutor status for assessment
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @GetMapping("courses/{courseId}/exams/{examId}/exam-for-test-run-assessment-dashboard")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamForAssessmentDashboardDTO> getExamForTestRunAssessmentDashboard(@PathVariable long courseId, @PathVariable long examId) {
        log.debug("REST request /courses/{courseId}/exams/{examId}/exam-for-test-run-assessment-dashboard");

        Exam exam = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(examId, false);
        Course course = exam.getCourse();
        checkExamCourseIdElseThrow(courseId, exam);

        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, course, null);

        for (ExerciseGroup exerciseGroup : exam.getExerciseGroups()) {
            exerciseGroup.setExercises(courseRepository.filterInterestingExercisesForAssessmentDashboards(exerciseGroup.getExercises()));
        }

        return ResponseEntity.ok(ExamForAssessmentDashboardDTO.of(exam, Map.of()));
    }

    /**
     * GET /courses/:courseId/exams/:examId/stats-for-exam-assessment-dashboard A collection of useful statistics for the tutor course dashboard,
     * including: - number of submissions to the course - number of assessments - number of assessments assessed by the tutor - number of complaints
     *
     * @param courseId - the id of the course
     * @param examId   - the id of the exam to retrieve stats from
     * @return data about a course including all exercises, plus some data for the tutor as tutor status for assessment
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @GetMapping("courses/{courseId}/exams/{examId}/stats-for-exam-assessment-dashboard")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<StatsForDashboardDTO> getStatsForExamAssessmentDashboard(@PathVariable Long courseId, @PathVariable Long examId) {
        log.debug("REST request /courses/{courseId}/stats-for-exam-assessment-dashboard");

        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        Course course = courseRepository.findByIdElseThrow(courseId);

        return ResponseEntity.ok(examService.getStatsForExamAssessmentDashboard(course, examId));
    }

    /**
     * GET /courses/{courseId}/exams : Find all exams for the given course.
     *
     * @param courseId the course to which the exam belongs
     * @return the ResponseEntity with status 200 (OK) and a list of exams. The list can be empty
     */
    @GetMapping("courses/{courseId}/exams")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<List<ExamWithExerciseGroupsDTO>> getExamsForCourse(@PathVariable Long courseId) {
        log.debug("REST request to get all exams for Course : {}", courseId);

        // We need the exercise groups and exercises for the exam status now
        List<Exam> exams = examRepository.findByCourseIdWithExerciseGroupsAndExercises(courseId);
        examRepository.setNumberOfExamUsersForExams(exams);
        return ResponseEntity.ok(exams.stream().map(ExamWithExerciseGroupsDTO::ofExamManagementList).toList());
    }

    /**
     * Lists the exercise variants whose solutions course tutors can view for a test exam.
     *
     * @param courseId the course that owns the exam
     * @param examId   the test exam
     * @return the ordered exercise groups with their exercise summaries
     */
    @GetMapping("courses/{courseId}/exams/{examId}/solutions")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<List<TestExamSolutionGroupDTO>> getTestExamSolutionGroups(@PathVariable long courseId, @PathVariable long examId) {
        examAccessService.checkTutorSolutionAccessElseThrow(courseId, examId);
        return ResponseEntity.ok(examService.getTestExamSolutionGroups(examId));
    }

    /**
     * Retrieves the questions and correct answers of a quiz in a test exam for course tutors.
     *
     * @param courseId   the course that owns the exam
     * @param examId     the test exam
     * @param exerciseId the quiz exercise in that exam
     * @return the quiz questions with their solutions
     */
    @GetMapping("courses/{courseId}/exams/{examId}/solutions/quiz-exercises/{exerciseId}")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<List<QuizQuestionWithSolutionDTO>> getTestExamQuizSolution(@PathVariable long courseId, @PathVariable long examId, @PathVariable long exerciseId) {
        examAccessService.checkTutorSolutionAccessElseThrow(courseId, examId);
        return ResponseEntity.ok(examService.getQuizQuestionsWithSolutions(examId, exerciseId));
    }

    /**
     * GET /courses/{courseId}/exams-for-user : Find all exams with quiz-questions the user is allowed to access (Is at least Instructor)
     *
     * @param courseId the course to which the exam belongs
     * @return the ResponseEntity with status 200 (OK) and a list of exams. The list can be empty
     */
    @GetMapping("courses/{courseId}/exams-for-user")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<ExamForQuestionPoolDTO>> getExamsWithQuizExercisesForUser(@PathVariable Long courseId) {
        if (authCheckService.isCurrentUserAdminAccessEnabled()) {
            return ResponseEntity.ok(examRepository.findAllQuestionPoolExams());
        }
        User user = userRepository.getUserWithAuthorities();
        Course course = courseRepository.findByIdElseThrow(courseId);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, course, user);
        return ResponseEntity.ok(examRepository.findQuestionPoolExamsForInstructor(user.getId()));
    }

    /**
     * DELETE /courses/{courseId}/exams/{examId}/cleanup : Cleans up an exam by deleting all student submissions.
     *
     * @param courseId  id of the course which in includes the exam
     * @param examId    id of the exam to clean up
     * @param principal the user that wants to cleanup the exam
     * @return ResponseEntity with status
     */
    @FeatureUsage(UserFeature.EXAM_ARCHIVE)
    @DeleteMapping("courses/{courseId}/exams/{examId}/cleanup")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> cleanup(@PathVariable Long courseId, @PathVariable Long examId, Principal principal) {
        log.info("REST request to cleanup the exam : {}", examId);
        final Exam exam = examRepository.findByIdElseThrow(examId);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        // Forbid cleaning the course if no archive has been created
        if (!exam.hasExamArchive()) {
            throw new BadRequestAlertException("Failed to clean up exam " + examId + " because it needs to be archived first.", ENTITY_NAME, "archivenonexistent");
        }
        examService.cleanupExam(examId, principal);
        return ResponseEntity.ok().build();
    }

    /**
     * DELETE /courses/{courseId}/exams/{examId} : Delete the exam with the given id in the background. The progress is sent over the websocket topic of the exam.
     * The delete operation cascades to all student exams, exercise group, exercises and their participations.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the id of the exam to delete
     * @return the ResponseEntity with status 202 (Accepted), or 409 (Conflict) if the exam, or one of its exercise groups, is already being deleted
     */
    @FeatureUsage(UserFeature.EXAM_ARCHIVE)
    @DeleteMapping("courses/{courseId}/exams/{examId}")
    @EnforceAtLeastStudent
    @ManualConfig
    @ApiResponse(responseCode = "202", description = "The exam is being deleted in the background.")
    public ResponseEntity<Void> deleteExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.info("REST request to delete exam : {}", examId);

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        // The exam, its exercises and the signatures and images of the registered students are deleted in the background.
        examDeletionService.startAsyncDeletion(courseId, examId, userRepository.getUser().getLogin());

        return ResponseEntity.accepted().build();
    }

    /**
     * DELETE /courses/{courseId}/exams/{examId}/reset : Reset the exam with the given id.
     * The reset operation deletes all studentExams, participations, submissions and feedback and unregisters all students from the exam.
     * The exam itself, its exercise groups and exercises are kept, and so are the students in the course.
     *
     * @param courseId the course to which the exam belongs
     * @param examId   the id of the exam to reset
     * @return the ResponseEntity with status 200 (OK)
     */
    @FeatureUsage(UserFeature.EXAM_ARCHIVE)
    @DeleteMapping("courses/{courseId}/exams/{examId}/reset")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamWithExerciseGroupsDTO> resetExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.info("REST request to reset exam : {}", examId);

        var exam = examRepository.findByIdElseThrow(examId);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        examDeletionService.reset(exam.getId());
        Exam returnExam = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(examId, false);
        examService.setExamProperties(returnExam);

        return ResponseEntity.ok(ExamWithExerciseGroupsDTO.ofReset(returnExam));
    }

    /**
     * POST /courses/:courseId/exams/:examId/generate-student-exams : Generates the student exams randomly based on the exam configuration and the exercise groups
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return the list of student exams with their corresponding users
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @PostMapping("courses/{courseId}/exams/{examId}/generate-student-exams")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<StudentExamDTO>> generateStudentExams(@PathVariable Long courseId, @PathVariable Long examId) {
        long start = System.nanoTime();
        log.info("REST request to generate student exams for exam {}", examId);

        final var exam = checkAccessForStudentExamGenerationAndLogAuditEvent(courseId, examId, Constants.GENERATE_STUDENT_EXAMS);
        // Reset existing student exams and participations only after validating the exam configuration above.
        examDeletionService.deleteStudentExamsAndExistingParticipationsForExam(exam.getId());
        List<StudentExam> studentExams = studentExamService.generateStudentExams(exam);
        log.info("Generated {} student exams in {} for exam {}", studentExams.size(), formatDurationFrom(start), examId);
        return ResponseEntity.ok(studentExams.stream().map(StudentExamDTO::of).toList());
    }

    @NonNull
    private Exam checkAccessForStudentExamGenerationAndLogAuditEvent(Long courseId, Long examId, String auditEventAction) {
        // Without the exam users: validateForStudentExamGeneration below reads only the exercise groups, and the
        // generation itself reads the registered students as ids. Fetching them here pulled an ExamUser per student
        // and, through its eager user association, a select per student on top.
        final Exam exam = examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);

        if (exam.getExamMode() == ExamMode.PRACTICE || exam.getExamMode() == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION && !ZonedDateTime.now().isBefore(exam.getStartDate())) {
            throw new BadRequestAlertException("Generate student exams is only allowed for real exams", ENTITY_NAME, "generateStudentExamsOnlyForRealExams");
        }

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, exam);

        // Validate settings of the exam
        examService.validateForStudentExamGeneration(exam);

        User instructor = userRepository.getUser();
        AuditEvent auditEvent = new AuditEvent(instructor.getLogin(), auditEventAction, "examId=" + examId, "user=" + instructor.getLogin());
        auditEventRepository.add(auditEvent);
        return exam;
    }

    /**
     * POST /courses/:courseId/exams/:examId/generate-missing-student-exams:
     * Generates exams for students, who don't have an individual exam yet.
     * They are created randomly based on the exam configuration and the exercise groups.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return the list of student exams with their corresponding users
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @PostMapping("courses/{courseId}/exams/{examId}/generate-missing-student-exams")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<StudentExamDTO>> generateMissingStudentExams(@PathVariable Long courseId, @PathVariable Long examId) {
        long start = System.nanoTime();
        log.info("REST request to generate missing student exams for exam {}", examId);

        final var exam = checkAccessForStudentExamGenerationAndLogAuditEvent(courseId, examId, Constants.GENERATE_MISSING_STUDENT_EXAMS);
        List<StudentExam> studentExams = studentExamService.generateMissingStudentExams(exam);

        log.info("Generated {} missing student exams in {} for exam {}", studentExams.size(), formatDurationFrom(start), examId);
        // The client only counts the generated student exams; return the slim, exam-masked projection.
        return ResponseEntity.ok().body(studentExams.stream().map(StudentExamDTO::of).toList());
    }

    /**
     * POST /courses/{courseId}/exams/{examId}/student-exams/evaluate-quiz-exercises : Evaluate the quiz exercises of the exam
     *
     * @param courseId the course to which the exam belongs to
     * @param examId   the id of the exam
     * @return ResponseEntity the number of evaluated quiz exercises
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @PostMapping("courses/{courseId}/exams/{examId}/student-exams/evaluate-quiz-exercises")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Integer> evaluateQuizExercises(@PathVariable Long courseId, @PathVariable Long examId) {
        log.info("REST request to evaluate quiz exercises of exam {}", examId);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        if (examDateService.getLatestIndividualExamEndDate(examId).isAfter(ZonedDateTime.now())) {
            throw new BadRequestAlertException("There are still exams running, quizzes can only be evaluated once all exams are finished.", ENTITY_NAME,
                    "evaluateQuizExercisesTooEarly");
        }
        var exam = examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);
        if (!exam.getExamMode().isReal()) {
            throw new BadRequestAlertException("Evaluate quiz exercises is only allowed for real exams", ENTITY_NAME, "evaluateQuizExercisesOnlyForRealExams");
        }

        Integer numOfEvaluatedExercises = examService.evaluateQuizExercises(exam);
        log.info("Evaluated {} quiz exercises of exam {}", numOfEvaluatedExercises, examId);
        return ResponseEntity.ok().body(numOfEvaluatedExercises);
    }

    /**
     * POST /courses/:courseId/exams/:examId/students : Add multiple users to the students of the exam so that they can access the exam
     * The passed list of UserDTOs must include the registration number (the other entries are currently ignored and can be left out)
     * Note: registration based on other user attributes (e.g. email, name, login) is currently NOT supported
     * <p>
     * This method first tries to find the student in the internal Artemis user database (because the user is most probably already using Artemis).
     * In case the user cannot be found, we additionally search the (TUM) LDAP in case it is configured properly.
     *
     * @param courseId    the id of the course
     * @param examId      the id of the exam
     * @param studentDtos the list of students (with at least registration number) who should get access to the exam
     * @return the registration result
     */
    @FeatureUsage(UserFeature.EXAM_REGISTRATION)
    @PostMapping("courses/{courseId}/exams/{examId}/students")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamRegistrationResultDTO> addStudentsToExam(@PathVariable Long courseId, @PathVariable Long examId, @RequestBody List<ExamUserDTO> studentDtos) {
        log.debug("REST request to add {} as students to exam {}", studentDtos, examId);

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        return ResponseEntity.ok(examRegistrationService.registerStudentsForExam(courseId, examId, studentDtos));
    }

    /**
     * POST /courses/:courseId/exams/:examId/register-course-students : Add all users which are enrolled in the course to the exam so that the student can access the exam
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return status 200 for successful registration, or status 404 if the exam is absent
     */
    @FeatureUsage(UserFeature.EXAM_REGISTRATION)
    @PostMapping("courses/{courseId}/exams/{examId}/register-course-students")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> registerCourseStudents(@PathVariable Long courseId, @PathVariable Long examId) {
        // get all students enrolled in the course
        log.debug("REST request to add all students to exam {} with courseId {}", examId, courseId);
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        var exam = examRepository.findByIdElseThrow(examId);

        if (exam.isTestOrPractice(ZonedDateTime.now())) {
            throw new BadRequestAlertException("Registration of course students is only allowed for real exams", ENTITY_NAME, "AddCourseStudentsOnlyForRealExams");
        }

        examRegistrationService.addAllStudentsOfCourseToExam(exam);
        return ResponseEntity.ok().build();
    }

    /**
     * DELETE /courses/:courseId/exams/:examId/students/:studentLogin :
     * Remove one single given user (based on the login) from the students of the exam so that the student cannot access the exam anymore.
     * Optionally, also deletes participations and submissions of the student in the student exam.
     *
     * @param courseId                        the id of the course
     * @param examId                          the id of the exam
     * @param studentLogin                    the login of the user who should lose student access
     * @param withParticipationsAndSubmission request param deciding whether participations and submissions should also be deleted
     * @return empty ResponseEntity with status 200 (OK) or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.EXAM_REGISTRATION)
    @DeleteMapping("courses/{courseId}/exams/{examId}/students/{studentLogin:" + Constants.LOGIN_REGEX + "}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> removeStudentFromExam(@PathVariable Long courseId, @PathVariable Long examId, @PathVariable String studentLogin,
            @RequestParam(defaultValue = "false") boolean withParticipationsAndSubmission) {
        log.debug("REST request to remove {} as student from exam : {}", studentLogin, examId);

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        Optional<User> optionalStudent = userRepository.findOneWithAuthoritiesByLogin(studentLogin);
        if (optionalStudent.isEmpty()) {
            throw new EntityNotFoundException("User with login " + studentLogin + " does not exist");
        }

        var exam = examRepository.findByIdWithExamUsersElseThrow(examId);

        if (exam.isTestOrPractice(ZonedDateTime.now())) {
            throw new BadRequestAlertException("Deletion of users is only allowed for real exams", ENTITY_NAME, "unregisterStudentsOnlyForRealExams");
        }

        examRegistrationService.unregisterStudentFromExam(exam, withParticipationsAndSubmission, optionalStudent.get());
        return ResponseEntity.ok().body(null);
    }

    /**
     * DELETE /courses/{courseId}/exams/{examId}/students :
     * Remove all students of the exam so that they cannot access the exam anymore.
     * Optionally, also deletes participations and submissions of all students in their student exams.
     *
     * @param courseId                        the id of the course
     * @param examId                          the id of the exam
     * @param withParticipationsAndSubmission request param deciding whether participations and submissions should also be deleted
     * @return empty ResponseEntity with status 200 (OK) or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.EXAM_REGISTRATION)
    @DeleteMapping("courses/{courseId}/exams/{examId}/students")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> removeAllStudentsFromExam(@PathVariable Long courseId, @PathVariable Long examId,
            @RequestParam(defaultValue = "false") boolean withParticipationsAndSubmission) {
        log.debug("REST request to remove all students from exam {} with courseId {}", examId, courseId);

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        var exam = examRepository.findByIdWithExamUsersElseThrow(examId);

        if (exam.isTestOrPractice(ZonedDateTime.now())) {
            throw new BadRequestAlertException("Deregister students is only allowed for real exams", ENTITY_NAME, "unregisterAllOnlyForRealExams");
        }

        examRegistrationService.unregisterAllStudentFromExam(exam, withParticipationsAndSubmission);
        return ResponseEntity.ok().body(null);
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/own-student-exam: Get the own student exam for the exam
     * Real Exams: StudentExam needs to be generated by an instructor
     * Test Exam: StudentExam can be self-created by the user
     * Note: The Access control is performed in the {@link ExamAccessService#getOrCreateStudentExamElseThrow(Long, Long)} to limit the DB-calls
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return the ResponseEntity with status 200 (OK) and with the found student exam (without exercises) as body
     */
    @FeatureUsage(UserFeature.EXAM_TAKE)
    @GetMapping("courses/{courseId}/exams/{examId}/own-student-exam")
    @EnforceAtLeastStudent
    public ResponseEntity<StudentExamForConductionDTO> getOwnStudentExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.debug("REST request to get exam {} for conduction", examId);
        StudentExam exam = examAccessService.getOrCreateStudentExamElseThrow(courseId, examId);
        exam.getUser().setVisibleRegistrationNumber();
        return ResponseEntity.ok(StudentExamForConductionDTO.of(exam));
    }

    /**
     * GET /courses/{courseId}/exams-for-overview : Get the exams of a course that are visible to the requesting user.
     * <p>
     * Projected to what the sidebar renders. The visibility rules are unchanged: an exam is returned once its visible
     * date has passed and the user is registered for it, is at least a tutor in the course, or it is a practice exam.
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK) and the exams visible to the user as body
     */
    @FeatureUsage(UserFeature.EXAM_TAKE)
    @GetMapping("courses/{courseId}/exams-for-overview")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<Set<ExamForOverviewDTO>> getExamsForCourseOverview(@PathVariable long courseId) {
        log.debug("REST request to get the exams of course {} for the course overview", courseId);
        User user = userRepository.getUser();
        return ResponseEntity.ok(examRepository.findAllForOverviewByCourseIdForUser(courseId, user.getId(), ZonedDateTime.now()));
    }

    /**
     * GET /courses/{courseId}/real-exams-sidebar-data : Get sidebar data for real exams in a course.
     * For the content see {@link ExamSidebarDataDTO}
     *
     * @param courseId the id of the course
     * @return the ResponseEntity with status 200 (OK) and with the found sidebar data as body
     */
    @FeatureUsage(UserFeature.EXAM_TAKE)
    @GetMapping("courses/{courseId}/real-exams-sidebar-data")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<Set<ExamSidebarDataDTO>> getSidebarDataForRealExams(@PathVariable long courseId) {
        log.debug("REST request to get sidebar data for exams in course {}", courseId);
        User user = userRepository.getUser();
        Set<ExamSidebarDataDTO> sidebarData = examRepository.findSidebarDataForRealStudentExamsByCourseId(courseId, ZonedDateTime.now(), user.getId());
        return ResponseEntity.ok(sidebarData);
    }

    /**
     * PUT /courses/:courseId/exams/:examId/exercise-groups-order : Update the order of exercise groups. If a received
     * exercise group id does not belong to the exam the operation is aborted.
     * <p>
     * The body is the ids of the exam's exercise groups in the desired order (mirroring
     * {@code LectureUnitResource.updateLectureUnitsOrder}). The response carries no body: the caller already holds the
     * fully-detailed groups in exactly this order, so there is nothing to echo.
     *
     * @param courseId                the id of the course
     * @param examId                  the id of the exam
     * @param orderedExerciseGroupIds the ids of the exam's exercise groups in the desired order
     * @return 200 (OK) with an empty body once the order is persisted
     */
    @PutMapping("courses/{courseId}/exams/{examId}/exercise-groups-order")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> updateOrderOfExerciseGroups(@PathVariable Long courseId, @PathVariable Long examId, @RequestBody List<Long> orderedExerciseGroupIds) {
        log.debug("REST request to update the order of exercise groups of exam : {}", examId);

        examAccessService.checkCourseAndExamAccessForEditorElseThrow(courseId, examId);

        Exam exam = examRepository.findByIdWithExerciseGroupsElseThrow(examId);

        // Ensure that exactly as many exercise groups have been received as are currently related to the exam
        var groups = exam.getExerciseGroups();
        if (orderedExerciseGroupIds.size() != groups.size()) {
            throw new BadRequestAlertException("The number of exercise groups changed", ENTITY_NAME, "numberExerciseGroupsChanged");
        }

        // Build a map from ID to managed exercise group for reordering
        var managedGroupsById = new HashMap<Long, ExerciseGroup>();
        for (ExerciseGroup managedGroup : groups) {
            managedGroupsById.put(managedGroup.getId(), managedGroup);
        }

        // Ensure the received ids are exactly a permutation of the exam's group ids and build the reordered list using
        // managed entities. remove() (not get()) also rejects duplicate ids: together with the size check above, a
        // duplicate would mean another group is omitted from the rebuilt list — and with orphanRemoval on
        // Exam.exerciseGroups, saving such a list would delete the omitted group and its exercises.
        var reorderedManagedGroups = new ArrayList<ExerciseGroup>();
        for (Long exerciseGroupId : orderedExerciseGroupIds) {
            ExerciseGroup managedGroup = managedGroupsById.remove(exerciseGroupId);
            if (managedGroup == null) {
                throw new BadRequestAlertException("The exercise group is not related to the exam or appears more than once", ENTITY_NAME, "exerciseGroupNotRelatedToExam");
            }
            reorderedManagedGroups.add(managedGroup);
        }

        exam.setExerciseGroups(reorderedManagedGroups);
        examRepository.save(exam);

        return ResponseEntity.ok().build();
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/latest-end-date : Get an exam for conduction.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return the ResponseEntity with status 200 (OK) and with the found exam as body or NotFound if it could not be
     *         determined
     */
    @FeatureUsage(UserFeature.EXAM_CONDUCTION_MANAGEMENT)
    @GetMapping("courses/{courseId}/exams/{examId}/latest-end-date")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamInformationDTO> getLatestIndividualEndDateOfExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.debug("REST request to get latest individual end date of exam : {}", examId);

        examAccessService.checkCourseAndExamAccessForTeachingAssistantElseThrow(courseId, examId);

        var examInformation = new ExamInformationDTO(examDateService.getLatestIndividualExamEndDate(examId));
        return ResponseEntity.ok().body(examInformation);
    }

    /**
     * GET /courses/:courseId/exams/:examId/locked-submissions Get locked submissions for exam for user
     *
     * @param courseId - the id of the course
     * @param examId   - the id of the exam
     * @return the ResponseEntity with status 200 (OK) and with body the course, or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @GetMapping("courses/{courseId}/exams/{examId}/locked-submissions")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<LockedExamSubmissionDTO>> getLockedSubmissionsForExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.debug("REST request to get all locked submissions for course : {}", courseId);
        long start = System.currentTimeMillis();
        // The locked submissions are loaded by exam id alone, so authorizing the course on its own would let an
        // instructor pair a course they manage with another course's exam and read that exam's submissions.
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        User user = userRepository.getUserWithAuthorities();

        List<Submission> submissions = submissionService.getLockedSubmissions(examRepository.findExerciseIdsByExamId(examId), user);
        // one batched query for the submission counts the assessment-locks table renders; never one query per row
        List<Long> participationIds = submissions.stream().map(submission -> submission.getParticipation().getId()).distinct().toList();
        Map<Long, Integer> submissionCounts = studentParticipationRepository.countSubmissionsPerParticipationByIdsAsMap(participationIds);
        List<LockedExamSubmissionDTO> lockedSubmissions = submissions.stream().map(submission -> LockedExamSubmissionDTO.of(submission, submissionCounts)).toList();

        long end = System.currentTimeMillis();
        log.debug("Finished /courses/{}/submissions call in {}ms", courseId, end - start);
        return ResponseEntity.ok(lockedSubmissions);
    }

    /**
     * PUT /courses/{courseId}/exams/{examId}/archive : archive an existing exam asynchronously.
     * <p>
     * This method starts the process of archiving all exam exercises and submissions.
     * It immediately returns and runs this task asynchronously. When the task is done, the exam is marked as archived, which means the zip file can be downloaded.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam to archive
     * @return the ResponseEntity with status 200 (OK) if the archiving process has been started successfully
     */
    @FeatureUsage(UserFeature.EXAM_ARCHIVE)
    @PutMapping("courses/{courseId}/exams/{examId}/archive")
    @EnforceAtLeastStudent
    @ManualConfig
    @FeatureToggle(Feature.Exports)
    public ResponseEntity<Void> archiveExam(@PathVariable Long courseId, @PathVariable Long examId) {
        log.info("REST request to archive exam : {}", examId);

        final Exam exam = examRepository.findOneWithEagerExercisesGroupsAndStudentExams(examId);
        if (exam == null) {
            throw new EntityNotFoundException("exam", examId);
        }

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        // Archiving an exam is only possible after the exam is over
        if (now().isBefore(exam.getEndDate())) {
            throw new BadRequestAlertException("You cannot archive an exam that is not over.", ENTITY_NAME, "examNotOver", true);
        }

        examArchiveService.archiveExam(exam);
        return ResponseEntity.ok().build();
    }

    /**
     * Downloads the zip file of the archived exam if it exists. Throws a 404 if the exam doesn't exist.
     *
     * @param courseId The course id of the course
     * @param examId   The id of the archived exam
     * @return ResponseEntity with status
     */
    @FeatureUsage(UserFeature.EXAM_ARCHIVE)
    @GetMapping("courses/{courseId}/exams/{examId}/download-archive")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Resource> downloadExamArchive(@PathVariable Long courseId, @PathVariable Long examId) throws IOException {
        log.info("REST request to download archive of exam : {}", examId);
        final Exam exam = examRepository.findByIdElseThrow(examId);

        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);

        if (!exam.hasExamArchive()) {
            throw new EntityNotFoundException("exam", examId);
        }

        // The path is stored in the exam table
        Path archive = Path.of(examArchivesDirPath, exam.getExamArchivePath());

        File zipFile = archive.toFile();
        ContentDisposition contentDisposition = ContentDisposition.builder("attachment").filename(zipFile.getName()).build();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(contentDisposition);
        InputStreamResource resource = new InputStreamResource(Files.newInputStream(archive));
        return ResponseEntity.ok().headers(headers).contentLength(zipFile.length()).contentType(MediaType.APPLICATION_OCTET_STREAM).header("filename", zipFile.getName())
                .body(resource);
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/exercises-with-potential-plagiarism : Get all exercises with potential plagiarism for exam.
     * An exercise has potential plagiarism if Artemis supports plagiarism detection for it.
     * This applies to the exercise types TEXT, MODELING and PROGRAMMING.
     *
     * @param courseId the id of the course the exam belongs to
     * @param examId   the id of the exam for which to find exercises with potential plagiarism
     * @return the ResponseEntity with status 200 (OK) and with body the list of exercises with potential plagiarism
     */
    @FeatureUsage(UserFeature.EXAM_SUSPICIOUS_BEHAVIOR)
    @GetMapping("courses/{courseId}/exams/{examId}/exercises-with-potential-plagiarism")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<ExerciseForPlagiarismCasesOverviewDTO>> getAllExercisesWithPotentialPlagiarismForExam(@PathVariable long courseId, @PathVariable long examId) {
        log.debug("REST request to get all exercises with potential plagiarism cases for exam : {}", examId);
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        Set<Exercise> exercises = exerciseRepository.findAllExercisesWithPotentialPlagiarismByExamId(examId);
        return ResponseEntity.ok(exercises.stream().map(this::convertToDto).toList());
    }

    private ExerciseForPlagiarismCasesOverviewDTO convertToDto(Exercise exercise) {
        var courseDTO = new CourseWithIdDTO(exercise.getExerciseGroup().getExam().getCourse().getId());
        var examDTO = new ExamWithIdAndCourseDTO(exercise.getExerciseGroup().getExam().getId(), courseDTO);
        var exerciseGroupDTO = new ExerciseGroupWithIdAndExamDTO(exercise.getExerciseGroup().getId(), examDTO);
        return new ExerciseForPlagiarismCasesOverviewDTO(exercise.getId(), exercise.getTitle(), exercise.getType(), exerciseGroupDTO);
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/suspicious-sessions : Get all exam sessions that are suspicious for exam.
     * For an explanation when a session is suspicious, see {@link ExamSessionService#retrieveAllSuspiciousExamSessionsByExamId(long, SuspiciousSessionsAnalysisOptions, Optional)}
     *
     * @param courseId                                                             the id of the course
     * @param examId                                                               the id of the exam
     * @param analyzeSessionsWithTheSameIp                                         whether to analyze for sessions with the same IP address that belong to different student exams
     * @param analyzeSessionsWithTheSameBrowserFingerprint                         whether to analyze sessions with the same browser fingerprint that belong to different student
     *                                                                                 exams
     * @param analyzeSessionsForTheSameStudentExamWithDifferentIpAddresses         whether to analyze sessions with different IP addresses that belong to the same student exam
     * @param analyzeSessionsForTheSameStudentExamWithDifferentBrowserFingerprints whether to analyze sessions with different browser fingerprints that belong to the same student
     *                                                                                 exam
     * @param analyzeSessionsIpOutsideOfRange                                      whether to analyze sessions with IP addresses outside a given subnet
     *                                                                                 If this is true, the subnet needs to be provided as a request parameter
     * @param ipSubnet                                                             the subnet to use for analyzing sessions with IP addresses outside the subnet (optional)
     * @return the ResponseEntity with status 200 (OK) and with body a set containing all tuples of exam sessions that are suspicious.
     */
    @FeatureUsage(UserFeature.EXAM_SUSPICIOUS_BEHAVIOR)
    @GetMapping("courses/{courseId}/exams/{examId}/suspicious-sessions")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<Set<SuspiciousExamSessionsDTO>> getAllSuspiciousExamSessions(@PathVariable long courseId, @PathVariable long examId,
            @RequestParam("differentStudentExamsSameIPAddress") boolean analyzeSessionsWithTheSameIp,
            @RequestParam("differentStudentExamsSameBrowserFingerprint") boolean analyzeSessionsWithTheSameBrowserFingerprint,
            @RequestParam("sameStudentExamDifferentIPAddresses") boolean analyzeSessionsForTheSameStudentExamWithDifferentIpAddresses,
            @RequestParam("sameStudentExamDifferentBrowserFingerprints") boolean analyzeSessionsForTheSameStudentExamWithDifferentBrowserFingerprints,
            @RequestParam("ipOutsideOfRange") boolean analyzeSessionsIpOutsideOfRange, @RequestParam(required = false) String ipSubnet) {
        log.debug("REST request to get all exam sessions that are suspicious for exam : {}", examId);
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        if (analyzeSessionsIpOutsideOfRange) {
            if (ipSubnet == null) {
                throw new BadRequestAlertException("If you want to analyze sessions with IP outside of range, you need to provide a subnet", ENTITY_NAME,
                        "missingLowerOrUpperBoundIp");
            }
        }
        SuspiciousSessionsAnalysisOptions options = new SuspiciousSessionsAnalysisOptions(analyzeSessionsWithTheSameIp, analyzeSessionsWithTheSameBrowserFingerprint,
                analyzeSessionsForTheSameStudentExamWithDifferentIpAddresses, analyzeSessionsForTheSameStudentExamWithDifferentBrowserFingerprints,
                analyzeSessionsIpOutsideOfRange);
        return ResponseEntity.ok(examSessionService.retrieveAllSuspiciousExamSessionsByExamId(examId, options, Optional.ofNullable(ipSubnet)));
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/deletion-summary : Get a summary of the deletion of an exam.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return the ResponseEntity with status 200 (OK) and with body a summary of the deletion of the exam
     */
    @FeatureUsage(UserFeature.EXAM_ARCHIVE)
    @GetMapping("courses/{courseId}/exams/{examId}/deletion-summary")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ExamDeletionSummaryDTO> getDeletionSummary(@PathVariable long courseId, @PathVariable long examId) {
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        log.debug("REST request to get deletion summary for exam : {}", examId);
        return ResponseEntity.ok(examDeletionSummaryService.getExamDeletionSummary(examId));
    }

    /**
     * GET /courses/{courseId}/exams/{examId}/deletion-progress : Get the latest progress of the background deletion of the exam or of one of its exercise groups, for a client that
     * opens the page while the deletion runs.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam
     * @return the ResponseEntity with status 200 (OK) and the progress, or 204 (No Content) if neither the exam nor one of its exercise groups is being deleted
     */
    @GetMapping("courses/{courseId}/exams/{examId}/deletion-progress")
    @EnforceAtLeastStudent
    @ManualConfig
    @ApiResponse(responseCode = "200", description = "The latest progress of the running deletion.")
    @ApiResponse(responseCode = "204", description = "Neither the exam nor one of its exercise groups is being deleted.", content = @Content)
    public ResponseEntity<EntityDeletionProgressDTO> getDeletionProgress(@PathVariable long courseId, @PathVariable long examId) {
        examAccessService.checkCourseAndExamAccessForInstructorElseThrow(courseId, examId);
        log.debug("REST request to get the deletion progress of exam : {}", examId);
        return examDeletionService.getDeletionProgress(examId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }
}
