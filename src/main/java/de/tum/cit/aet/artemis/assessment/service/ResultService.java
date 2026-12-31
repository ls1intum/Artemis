package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.SIZE_OF_UNSIGNED_TINYINT;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.Hibernate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.LongFeedbackText;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackAffectedStudentDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackAnalysisResponseDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDetailDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackPageableDTO;
import de.tum.cit.aet.artemis.assessment.dto.LatestVisibleResultRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultWithPointsPerGradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO;
import de.tum.cit.aet.artemis.assessment.repository.AssessmentNoteRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintResponseRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingInstructionRepository;
import de.tum.cit.aet.artemis.assessment.repository.LongFeedbackTextRepository;
import de.tum.cit.aet.artemis.assessment.repository.RatingRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.ScaFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.web.ResultWebsocketService;
import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.buildagent.dto.ResultBuildJob;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.NameSimilarity;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.api.StudentExamApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationVisibilityDTO;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionFilterService;
import de.tum.cit.aet.artemis.localci.repository.BuildJobRepository;
import de.tum.cit.aet.artemis.lti.api.LtiApi;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTask;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseNamesDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ResultService {

    private static final Logger log = LoggerFactory.getLogger(ResultService.class);

    private final UserRepository userRepository;

    private final ResultRepository resultRepository;

    private final AssessmentNoteRepository assessmentNoteRepository;

    private final Optional<LtiApi> ltiApi;

    private final ResultWebsocketService resultWebsocketService;

    private final ComplaintResponseRepository complaintResponseRepository;

    private final RatingRepository ratingRepository;

    private final FeedbackRepository feedbackRepository;

    private final GradingInstructionRepository gradingInstructionRepository;

    private final ComplaintRepository complaintRepository;

    private final AuthorizationCheckService authCheckService;

    private final ExerciseDateService exerciseDateService;

    private final Optional<StudentExamApi> studentExamApi;

    private final LongFeedbackTextRepository longFeedbackTextRepository;

    private final TestCaseFeedbackRepository testCaseFeedbackRepository;

    private final ScaFeedbackRepository scaFeedbackRepository;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    private final BuildJobRepository buildJobRepository;

    private final BuildLogEntryService buildLogEntryService;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ProgrammingExerciseTaskService programmingExerciseTaskService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private static final int MAX_FEEDBACK_IDS = 5;

    private static final double SIMILARITY_THRESHOLD = 0.7;

    private final SubmissionFilterService submissionFilterService;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    public ResultService(UserRepository userRepository, ResultRepository resultRepository, AssessmentNoteRepository assessmentNoteRepository, Optional<LtiApi> ltiApi,
            ResultWebsocketService resultWebsocketService, ComplaintResponseRepository complaintResponseRepository, RatingRepository ratingRepository,
            FeedbackRepository feedbackRepository, LongFeedbackTextRepository longFeedbackTextRepository, ComplaintRepository complaintRepository,
            AuthorizationCheckService authCheckService, ExerciseDateService exerciseDateService, Optional<StudentExamApi> studentExamApi, BuildJobRepository buildJobRepository,
            BuildLogEntryService buildLogEntryService, StudentParticipationRepository studentParticipationRepository, ProgrammingExerciseTaskService programmingExerciseTaskService,
            ProgrammingExerciseRepository programmingExerciseRepository, SubmissionFilterService submissionFilterService, TestCaseFeedbackRepository testCaseFeedbackRepository,
            ScaFeedbackRepository scaFeedbackRepository, ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService,
            GradingInstructionRepository gradingInstructionRepository, Optional<CompetencyProgressApi> competencyProgressApi) {
        this.competencyProgressApi = competencyProgressApi;
        this.userRepository = userRepository;
        this.resultRepository = resultRepository;
        this.assessmentNoteRepository = assessmentNoteRepository;
        this.ltiApi = ltiApi;
        this.resultWebsocketService = resultWebsocketService;
        this.complaintResponseRepository = complaintResponseRepository;
        this.ratingRepository = ratingRepository;
        this.feedbackRepository = feedbackRepository;
        this.gradingInstructionRepository = gradingInstructionRepository;
        this.longFeedbackTextRepository = longFeedbackTextRepository;
        this.complaintRepository = complaintRepository;
        this.authCheckService = authCheckService;
        this.exerciseDateService = exerciseDateService;
        this.studentExamApi = studentExamApi;
        this.buildJobRepository = buildJobRepository;
        this.buildLogEntryService = buildLogEntryService;
        this.studentParticipationRepository = studentParticipationRepository;
        this.programmingExerciseTaskService = programmingExerciseTaskService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.submissionFilterService = submissionFilterService;
        this.testCaseFeedbackRepository = testCaseFeedbackRepository;
        this.scaFeedbackRepository = scaFeedbackRepository;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * Handles the manual creation of a new result potentially including feedback.
     * <p>
     * <b>Precondition:</b> {@code result} is non-{@code null}.
     * <p>
     * <b>Postcondition:</b> the result is stored as a manual result and the corresponding notifications have been sent.
     *
     * @param result      newly created Result
     * @param ratedResult override value for rated property of result
     * @return updated result with eagerly loaded Submission and Feedback items.
     * @throws IllegalArgumentException                                       if {@code result} is {@code null}
     * @throws de.tum.cit.aet.artemis.core.exception.BadRequestAlertException if a feedback references a grading instruction of another exercise
     */
    public Result createNewManualResult(final Result result, final boolean ratedResult) {
        if (result == null) {
            throw new IllegalArgumentException("The manual result must not be null");
        }
        validateGradingInstructions(result.getFeedbacks(), result.getExerciseId());
        final User assessor = userRepository.getUserWithAuthorities();
        result.setAssessmentType(AssessmentType.MANUAL);
        result.setAssessor(assessor);
        result.setCompletionDate(ZonedDateTime.now());
        // Manual feedback is always rated, but can be overwritten for an external submission.
        result.setRated(ratedResult);
        result.getFeedbacks().forEach(feedback -> feedback.setResult(result));

        resultRepository.save(result);
        final Result savedResult = resultRepository.findWithSubmissionAndFeedbackAndTeamStudentsByIdElseThrow(result.getId());
        // The result of an example belongs to no student, so nobody has to be told about it.
        if (!savedResult.getSubmission().isExampleSubmission()) {
            if (savedResult.getSubmission().getParticipation() instanceof ProgrammingExerciseStudentParticipation && ltiApi.isPresent()) {
                ltiApi.get().onNewResult((StudentParticipation) savedResult.getSubmission().getParticipation());
            }
            resultWebsocketService.broadcastNewResult(savedResult.getSubmission().getParticipation(), savedResult);
        }
        return savedResult;
    }

    public void createNewRatedManualResult(Result result) {
        createNewManualResult(result, true);
    }

    /**
     * Rejects feedback referencing missing instructions or instructions from another exercise. Ownership is checked
     * against the database, not against instruction data supplied by the caller. Call before any assessment writes.
     *
     * @param feedbacks  the new feedback
     * @param exerciseId the trusted id of the exercise being assessed
     */
    public void validateGradingInstructions(Collection<Feedback> feedbacks, long exerciseId) {
        Set<Long> instructionIds = feedbacks.stream().map(Feedback::getGradingInstruction).filter(Objects::nonNull).map(GradingInstruction::getId).collect(Collectors.toSet());
        if (!instructionIds.isEmpty()
                && (instructionIds.contains(null) || gradingInstructionRepository.countByIdInAndGradingCriterionExerciseId(instructionIds, exerciseId) != instructionIds.size())) {
            throw new BadRequestAlertException("Every grading instruction must belong to the assessed exercise.", "feedback", "invalidGradingInstruction");
        }
    }

    /**
     * Reads the stored credits of the grading instructions the feedback links to, since the credits of an instruction sent by the client are not trusted.
     *
     * @param feedbacks the feedback whose instructions are read
     * @return the stored credits by instruction id; an instruction that does not exist is missing
     */
    public Map<Long, Double> getGradingInstructionCredits(Collection<Feedback> feedbacks) {
        Set<Long> instructionIds = feedbacks.stream().map(Feedback::getGradingInstruction).filter(Objects::nonNull).map(GradingInstruction::getId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (instructionIds.isEmpty()) {
            return Map.of();
        }
        return gradingInstructionRepository.findAllById(instructionIds).stream().collect(Collectors.toMap(GradingInstruction::getId, GradingInstruction::getCredits));
    }

    /**
     * Deletes a result and all its dependent data (feedbacks, long feedback texts, complaints, ratings, assessment notes).
     * <p>
     * Use cascade removal for initialized feedback and bulk deletion for uninitialized feedback.
     *
     * @param result result to remove
     */
    public void deleteResult(Result result) {
        deleteResultsOfParticipation(Set.of(result));
    }

    /**
     * All attempts for one participation affect the same learners and competencies. Mark them once
     * while the result is still visible and commit the marker with the deletions.
     *
     * @param results results belonging to a single participation
     */
    public void deleteResultsOfParticipation(Set<Result> results) {
        if (!results.isEmpty()) {
            removeResult(results.iterator().next().getId(), () -> results.forEach(this::deleteResultAndReferences));
        }
    }

    private void deleteResultAndReferences(Result result) {
        log.debug("Delete result {}", result.getId());
        Long resultId = result.getId();
        // Delete references that are NOT cascade-reachable from Result (complaints, ratings).
        deleteNonCascadedResultReferences(resultId);

        if (Hibernate.isInitialized(result.getFeedbacks())) {
            // Path 1: Feedbacks were eagerly loaded. Let Hibernate cascade handle feedbacks and long feedback texts.
            // Use deleteById (not delete(result)) to load a fresh managed entity into the persistence context,
            // avoiding em.merge() on a potentially detached entity.
            resultRepository.deleteById(resultId);
        }
        else {
            // Path 2: Feedbacks are an uninitialized lazy proxy. We MUST NOT touch the feedbacks
            // collection or call resultRepository.delete(result), as either would trigger lazy
            // loading. Instead, bulk-delete feedbacks and long feedback texts via JPQL, then
            // delete the result itself via JPQL, completely bypassing Hibernate's cascade logic.
            longFeedbackTextRepository.deleteByFeedbackResultId(resultId);
            feedbackRepository.deleteByResult_Id(resultId);
            testCaseFeedbackRepository.deleteByResultId(resultId);
            scaFeedbackRepository.deleteByResultId(resultId);
            assessmentNoteRepository.deleteByResultId(resultId);
            resultRepository.deleteResultById(resultId);
        }
    }

    /**
     * Deletes references to a result that are NOT cascade-deleted by Hibernate.
     * Complaints, complaint responses, and ratings have no cascade
     * relationship from Result and must be explicitly deleted.
     *
     * @param resultId the id of the result
     */
    private void deleteNonCascadedResultReferences(Long resultId) {
        complaintResponseRepository.deleteByComplaint_Result_Id(resultId);
        complaintRepository.deleteByResult_Id(resultId);
        ratingRepository.deleteByResult_Id(resultId);
    }

    void removeResult(long resultId, Runnable delete) {
        competencyProgressApi.ifPresentOrElse(api -> api.withResultRemoval(resultId, delete), delete);
    }

    /** Bulk-delete references before orphan removal from a submission. */
    void deleteResultReferences(Long resultId) {
        log.debug("Delete result references {}", resultId);
        deleteNonCascadedResultReferences(resultId);
        // Order matters: long_feedback_text has a FK to feedback, so delete it first.
        longFeedbackTextRepository.deleteByFeedbackResultId(resultId);
        feedbackRepository.deleteByResult_Id(resultId);
        testCaseFeedbackRepository.deleteByResultId(resultId);
        scaFeedbackRepository.deleteByResultId(resultId);
    }

    /**
     * Store the given feedback in the result, replacing previous items.
     * If the result is not saved (shouldSave = false), the caller is responsible to save the result (which will persist the feedback changes as well)
     *
     * @param result       the result with should be saved with the given feedback
     * @param feedbackList new feedback items which replace the existing feedback
     * @param shouldSave   whether the result should be saved or not
     * @return the updated (and potentially saved) result
     */
    public Result storeFeedbackInResult(@NonNull Result result, Collection<Feedback> feedbackList, boolean shouldSave) {
        var savedFeedbacks = prepareFeedback(result, new ArrayList<>(feedbackList), shouldSave);
        result.setFeedbacks(savedFeedbacks);
        return shouldSaveResult(result, shouldSave);
    }

    /**
     * Add the feedback to the result, retaining previous items.
     * If the result is not saved (shouldSave = false), the caller is responsible to save the result (which will persist the feedback changes as well)
     *
     * @param result       the result with should be saved with the given feedback
     * @param feedbackList new feedback items which should be added to the feedback
     * @param shouldSave   whether the result should be saved or not
     * @return the updated (and potentially saved) result
     */
    @NonNull
    public Result addFeedbackToResult(@NonNull Result result, @NonNull List<Feedback> feedbackList, boolean shouldSave) {
        List<Feedback> savedFeedbacks = prepareFeedback(result, feedbackList, shouldSave);
        result.addFeedbacks(savedFeedbacks);
        return shouldSaveResult(result, shouldSave);
    }

    /**
     * The feedback of some results as a viewer may see it.
     *
     * @param teachesExercise     whether the viewer may see staff content on the exercise, so that the response mapper can reuse the same decision
     * @param feedbackByResultId  the visible feedback items by result id; a result whose feedback was not loaded has no entry
     * @param testCountByResultId the number of visible tests by result id, only for programming results that are filtered for students: the stored numbers would reveal hidden
     *                                tests
     */
    public record VisibleFeedback(boolean teachesExercise, Map<Long, List<FeedbackItemDTO>> feedbackByResultId, Map<Long, VisibleTestCount> testCountByResultId) {

        public record VisibleTestCount(int total, int passed) {
        }

        /**
         * @param result one of the results
         * @return its visible feedback items, or null if its feedback was not loaded
         */
        public @Nullable List<FeedbackItemDTO> forResult(Result result) {
            return feedbackByResultId.get(result.getId());
        }
    }

    /**
     * Loads the feedback of the given result, including the automatic feedback of a programming result, as the current user may see it depending on the settings and the time.
     *
     * @param result the (detached) result, with its feedback loaded
     * @return the visible feedback items, sorted by their type
     */
    public List<FeedbackItemDTO> loadFeedbackForClient(Result result) {
        List<FeedbackItemDTO> visibleFeedback = loadVisibleFeedback(result.getSubmission().getParticipation(), List.of(result), null).forResult(result);
        return visibleFeedback == null ? List.of()
                : visibleFeedback.stream().sorted(Comparator.comparing(item -> Objects.requireNonNullElse(item.type(), FeedbackType.AUTOMATIC))).toList();
    }

    /**
     * Loads the feedback of the given results, including the automatic feedback of programming results, and removes what the viewer must not see (yet), see
     * {@link #filterSensitiveInformation}.
     *
     * @param participation the participation the results belong to
     * @param results       the (detached) results, with their feedback loaded
     * @param viewer        the viewer already authorized for this participation, or null to use the current user
     * @return the feedback the viewer may see
     */
    public VisibleFeedback loadVisibleFeedback(Participation participation, Collection<Result> results, @Nullable User viewer) {
        return filterSensitiveInformation(participation, results, programmingFeedbackSynthesizerService.loadFeedbackItems(results), viewer);
    }

    /**
     * Variant of {@link #loadVisibleFeedback(Participation, Collection, User)} for a caller that did not load the result.
     *
     * @param participation the participation the result belongs to
     * @param resultRows    the result once per row of its stored feedback, not empty
     * @param viewer        the viewer already authorized for this participation, or null to use the current user
     * @return the feedback the viewer may see
     */
    public VisibleFeedback loadVisibleFeedback(Participation participation, List<LatestVisibleResultRowDTO> resultRows, @Nullable User viewer) {
        var result = resultRows.getFirst().result();
        var storedItems = resultRows.stream().map(row -> row.feedback().item()).filter(item -> item.id() != null).toList();
        var items = programmingFeedbackSynthesizerService.loadFeedbackItems(Map.of(result.id(), participation), Map.of(result.id(), storedItems));
        Map<Long, AssessmentType> assessmentTypes = new HashMap<>();
        assessmentTypes.put(result.id(), result.assessmentType());
        return filterFeedback(participation, assessmentTypes, items, viewer);
    }

    private Map<Long, List<StoredFeedbackDTO>> loadStoredFeedback(Collection<Long> resultIds) {
        return resultIds.isEmpty() ? Map.of() : feedbackRepository.findStoredByResultIds(resultIds).stream().collect(Collectors.groupingBy(StoredFeedbackDTO::resultId));
    }

    private static Map<Long, List<FeedbackItemDTO>> itemsByResultId(Map<Long, List<StoredFeedbackDTO>> storedFeedback) {
        return storedFeedback.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().stream().map(StoredFeedbackDTO::item).toList()));
    }

    /**
     * Removes what the viewer must not see (yet). The assessor and the assessment note are removed from the results themselves. The feedback items are filtered into new lists.
     * Where the rules for students apply, the test counts of the results are set to the number of visible tests, because the real numbers would reveal hidden tests.
     *
     * @param participation      the participation the results belong to
     * @param results            the (detached) results of this participation
     * @param feedbackByResultId all feedback items of at least these results; a result whose feedback was not loaded has no entry
     * @param viewer             the user who will see the results, or null to use the current user
     * @return the feedback the viewer may see
     */
    public VisibleFeedback filterSensitiveInformation(Participation participation, Collection<Result> results, Map<Long, List<FeedbackItemDTO>> feedbackByResultId,
            @Nullable User viewer) {
        results.forEach(Result::filterSensitiveInformation);
        // only the results whose feedback was loaded
        Map<Long, AssessmentType> assessmentTypes = new LinkedHashMap<>();
        results.stream().filter(result -> feedbackByResultId.containsKey(result.getId())).forEach(result -> assessmentTypes.put(result.getId(), result.getAssessmentType()));
        var visibleFeedback = filterFeedback(participation, assessmentTypes, feedbackByResultId, viewer);
        for (Result result : results) {
            var testCount = visibleFeedback.testCountByResultId().get(result.getId());
            if (testCount != null) {
                result.setTestCaseCount(testCount.total());
                result.setPassedTestCaseCount(testCount.passed());
            }
        }
        return visibleFeedback;
    }

    private VisibleFeedback filterFeedback(Participation participation, Map<Long, AssessmentType> assessmentTypes, Map<Long, List<FeedbackItemDTO>> feedbackByResultId,
            @Nullable User viewer) {
        var exercise = participation.getExercise();
        boolean teachesExercise = viewer != null ? authCheckService.isAtLeastTeachingAssistantForExercise(exercise, viewer)
                : authCheckService.isAtLeastTeachingAssistantInCourse(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId());

        Map<Long, List<FeedbackItemDTO>> feedback = new LinkedHashMap<>();
        assessmentTypes.keySet().forEach(resultId -> feedback.put(resultId, feedbackByResultId.get(resultId)));
        Map<Long, VisibleFeedback.VisibleTestCount> testCounts = new HashMap<>();
        if (!feedback.isEmpty() && shouldFilterFeedback(participation, teachesExercise, viewer)) {
            filterForStudents(participation, assessmentTypes, feedback);
            if (exercise instanceof ProgrammingExercise) {
                feedback.forEach((resultId, items) -> testCounts.put(resultId, countVisibleTests(items)));
            }
        }
        feedback.replaceAll((_, items) -> items.stream().map(FeedbackItemDTO::withoutGradingInstructionDetails).toList());
        return new VisibleFeedback(teachesExercise, feedback, testCounts);
    }

    private static VisibleFeedback.VisibleTestCount countVisibleTests(List<FeedbackItemDTO> items) {
        List<FeedbackItemDTO> visibleTests = items.stream().filter(FeedbackItemDTO::isTestFeedback).toList();
        long passed = visibleTests.stream().filter(item -> Boolean.TRUE.equals(item.positive())).count();
        return new VisibleFeedback.VisibleTestCount(Math.min(visibleTests.size(), SIZE_OF_UNSIGNED_TINYINT), (int) Math.min(passed, SIZE_OF_UNSIGNED_TINYINT));
    }

    /**
     * An instructor conducting an exam test run is the participant of that run and simulates a student, so the run has to hide what the student exam hides as well. Instructors
     * who look at the test run of someone else (e.g. to assess it) keep seeing everything.
     *
     * @param participation   the participation whose feedback is being displayed
     * @param teachesExercise whether the viewer has teaching permissions for this exercise
     * @param user            the viewer, or null to resolve the current user
     * @return whether student feedback visibility rules apply
     */
    public boolean shouldFilterFeedback(Participation participation, boolean teachesExercise, @Nullable User user) {
        return !teachesExercise || (participation instanceof StudentParticipation studentParticipation && studentParticipation.isTestRun()
                && participation.getExercise().isExamExercise() && authCheckService.isOwnerOfParticipation(studentParticipation, user));
    }

    private void filterForStudents(Participation participation, Map<Long, AssessmentType> assessmentTypes, Map<Long, List<FeedbackItemDTO>> feedback) {
        // The test cases marked as after_due_date should only be shown after all
        // students can no longer submit so that no unfair advantage is possible.
        //
        // For course exercises, this applies only to automatic results. For manual ones the instructors
        // are responsible to set an appropriate assessment due date.
        //
        // For exams, we filter sensitive results until the results are published.
        // For practice exam exercises, this is the case when the student submitted the practice exam.

        Exercise exercise = participation.getExercise();
        if (exercise.isExamExercise()) {
            filterForStudentsInExamExercise(participation, feedback, exercise);
        }
        else {
            filterForStudentsInCourseExercise(participation, assessmentTypes, feedback, exercise);
        }
    }

    private void filterForStudentsInCourseExercise(Participation participation, Map<Long, AssessmentType> assessmentTypes, Map<Long, List<FeedbackItemDTO>> feedback,
            Exercise exercise) {
        boolean beforeLatestDueDate = exerciseDateService.isBeforeLatestDueDate(exercise);
        boolean participationBeforeDueDate = exerciseDateService.isBeforeDueDate(participation);
        feedback.replaceAll((resultId, items) -> {
            AssessmentType assessmentType = assessmentTypes.get(resultId);
            boolean isBeforeDueDateOrAutomaticAndBeforeLatestDueDate = participationBeforeDueDate || (AssessmentType.AUTOMATIC.equals(assessmentType) && beforeLatestDueDate);
            List<FeedbackItemDTO> visibleItems = FeedbackItemDTO.filterForStudents(items, isBeforeDueDateOrAutomaticAndBeforeLatestDueDate, exercise);

            // A tutor is allowed to access all feedback, but filter for a student the manual feedback if the assessment due date is not over yet
            if (ExerciseDateService.isAssessorFeedbackHidden(exercise, assessmentType)) {
                // filter all non-automatic feedbacks
                return visibleItems.stream().filter(item -> item.type() == FeedbackType.AUTOMATIC).toList();
            }
            return visibleItems;
        });
    }

    private void filterForStudentsInExamExercise(Participation participation, Map<Long, List<FeedbackItemDTO>> feedback, Exercise exercise) {
        boolean shouldResultsBePublished = areExamResultsPublished(ParticipationVisibilityDTO.of(participation));
        // Feedback of the assessment is shown together with the published results only. A test run is the exception: its summary shows what a student sees after publication.
        boolean holdBackAssessment = !shouldResultsBePublished && !(participation instanceof StudentParticipation studentParticipation && studentParticipation.isTestRun());
        feedback.replaceAll((_, items) -> FeedbackItemDTO.filterForStudents(items, !shouldResultsBePublished, exercise).stream()
                .filter(item -> !holdBackAssessment || item.type() == null || item.type() == FeedbackType.AUTOMATIC).toList());
    }

    private boolean areExamResultsPublished(ParticipationVisibilityDTO participation) {
        StudentExamApi api = studentExamApi.orElseThrow(() -> new ExamApiNotPresentException(StudentExamApi.class));
        if (Exam.areResultsPublished(participation.publishResultsDate())) {
            return true;
        }
        // the results of a practice exam are published as soon as the student submitted it
        return !participation.examMode().isReal() && participation.studentParticipation() && api.isSubmitted(participation.id()).orElse(false);
    }

    /**
     * Decides whether feedback marked {@code AFTER_DUE_DATE} still has to be hidden from the owner of the given participation. This is the same predicate the
     * filters for whole results apply ({@link #loadVisibleFeedback}) — callers that serve a single feedback item outside those filters (see
     * {@code LongFeedbackTextResource}) must use it so that an enumerable feedback id cannot expose what a full result would still hide.
     *
     * @param participation  the values of the participation the feedback belongs to; its exercise decides between the exam and the course rules
     * @param assessmentType the assessment type of the result the feedback belongs to
     * @return true if 'after due date' feedback has to be withheld
     */
    public boolean shouldHideAfterDueDateFeedback(ParticipationVisibilityDTO participation, @Nullable AssessmentType assessmentType) {
        if (participation.examExercise()) {
            return !areExamResultsPublished(participation);
        }
        // course exercises: hidden until this participation's own due date has passed, and for automatic results until the last student's individual due date has passed, so
        // that no one gains an unfair advantage
        return exerciseDateService.isAfterDueDateFeedbackHidden(participation.exerciseId(), participation.dueDate(), participation.individualDueDate(), assessmentType);
    }

    /**
     * Get the latest grade-relevant results for an exercise with their points, see {@link #calculatePointsPerGradingCriterion}.
     *
     * @param participations the participations with their exercise, submissions and results; the feedback of the results is loaded here only for the relevant ones, because loading
     *                           it for every result of the exercise multiplies the rows and then discards most of them
     * @param submittedOnly  whether to leave out results of submissions that were not submitted
     * @param course         the course of the exercise
     * @return the results with their feedback and points
     */
    public List<ResultWithPointsPerGradingCriterionDTO> getResultsWithPointsPerGradingCriterion(Set<StudentParticipation> participations, boolean submittedOnly, Course course) {
        Map<Long, Result> results = new LinkedHashMap<>();
        Map<Long, StudentParticipation> participationByResultId = new HashMap<>();
        for (StudentParticipation participation : participations) {
            if (participation.getParticipant() == null) {
                continue;
            }
            submissionFilterService.getLatestResultForExport(participation.getSubmissions()).filter(result -> !submittedOnly || result.getSubmission().isSubmitted())
                    .ifPresent(result -> {
                        results.put(result.getId(), result);
                        participationByResultId.put(result.getId(), participation);
                    });
        }
        var storedFeedback = loadStoredFeedback(results.keySet());
        var feedbackItems = programmingFeedbackSynthesizerService.loadFeedbackItems(participationByResultId, itemsByResultId(storedFeedback));
        return results.values().stream()
                .map(result -> calculatePointsPerGradingCriterion(result, storedFeedback.getOrDefault(result.getId(), List.of()), feedbackItems.get(result.getId()), course))
                .toList();
    }

    /**
     * Get a map of result ids to the respective build job ids if build log files for this build job exist. The containers
     * of a multi-container build link their jobs to one result; such a result maps to the first of its jobs that has a
     * log file, in the order of the job ids.
     *
     * @param participationId the participation id for which the results and build logs should be checked
     * @return a map of result ids to respective build job ids if the build log files exist, null otherwise
     */
    public Map<Long, String> getLogsAvailabilityForResults(Long participationId) {
        Map<Long, String> logsAvailability = new HashMap<>();
        Set<ResultBuildJob> buildJobs = buildJobRepository.findBuildJobIdsWithResultForParticipationId(participationId);
        ProgrammingExerciseNamesDTO names = null;
        for (var buildJob : buildJobs) {
            // all build jobs belong to the same programming exercise, so we can fetch the names only once
            if (names == null) {
                names = programmingExerciseRepository.findNames(buildJob.programmingExerciseId());
            }
            if (buildLogEntryService.buildJobHasLogFile(buildJob.buildJobId(), names)) {
                logsAvailability.merge(buildJob.resultId(), buildJob.buildJobId(), (known, other) -> known.compareTo(other) <= 0 ? known : other);
            }
            else {
                // a sibling job of the same result may have a log file, which this job must not hide
                logsAvailability.putIfAbsent(buildJob.resultId(), null);
            }
        }
        return logsAvailability;
    }

    @NonNull
    private List<Feedback> prepareFeedback(Result result, List<Feedback> feedbackList, boolean saveResult) {
        validateGradingInstructions(feedbackList, result.getExerciseId());
        var withLongText = feedbackList.stream().filter(feedback -> feedback.getId() != null && feedback.getHasLongFeedbackText()).toList();
        var retainedIds = withLongText.stream().filter(feedback -> feedback.getLongFeedback().isEmpty()).map(Feedback::getId).toList();
        if (!retainedIds.isEmpty()) {
            var stored = longFeedbackTextRepository.findByFeedbackIds(retainedIds).stream().collect(Collectors.toMap(text -> text.getFeedback().getId(), Function.identity()));
            for (Feedback feedback : withLongText) {
                if (feedback.getLongFeedback().isEmpty()) {
                    LongFeedbackText text = stored.get(feedback.getId());
                    if (text == null) {
                        feedback.setHasLongFeedbackText(false);
                    }
                    else {
                        feedback.setLongFeedbackText(Set.of(text));
                    }
                }
            }
        }
        feedbackList.forEach(feedback -> feedback.setResult(result));
        // When the result is saved now, its cascade persists the complete feedback set in one transaction.
        // Callers deferring the result save still need the generated feedback IDs immediately.
        if (!saveResult && !feedbackList.isEmpty()) {
            var replacedIds = withLongText.stream().map(Feedback::getId).filter(id -> !retainedIds.contains(id)).toList();
            if (!replacedIds.isEmpty()) {
                longFeedbackTextRepository.deleteByFeedbackIds(replacedIds);
            }
            feedbackRepository.saveAllAndFlush(feedbackList);
        }
        return feedbackList;
    }

    @NonNull
    private Result shouldSaveResult(@NonNull Result result, boolean shouldSave) {
        if (shouldSave) {
            // long feedback text is deleted as it otherwise causes duplicate entries errors and will be saved again with {@link resultRepository.save}
            // the copy is never null, so the null tolerance of deleteLongFeedback cannot leak into the lookups below
            deleteLongFeedback(new ArrayList<>(result.getFeedbacks()), result);

            // Set all long feedback IDs to null to make hibernate aware that the long feedback doesn't exist.
            result.getFeedbacks().forEach(feedback -> feedback.getLongFeedback().ifPresent(longFeedbackText -> longFeedbackText.setId(null)));
            // Note: This also saves the feedback objects in the database because of the 'cascade = CascadeType.ALL' option.
            return resultRepository.saveAssessmentWithFeedback(result);
        }
        else {
            return result;
        }
    }

    /**
     * Retrieves paginated and filtered aggregated feedback details for a given exercise, including the count of each unique feedback detail text,
     * test case name, task name, and error category.
     * <br>
     * For each feedback detail:
     * 1. The relative count is calculated as a percentage of the total distinct results for the exercise.
     * 2. Task names are assigned based on associated test case names, with a mapping created between test cases and tasks from the exercise database.
     * Feedback items not assigned to any task are labeled as "Not assigned to a task."
     * 3. Error categories are classified as one of "Student Error," "Ares Error," or "AST Error," based on feedback content.
     * <br>
     * It supports filtering by:
     * - Search term: Case-insensitive filtering on feedback detail text.
     * - Test case names: Filters feedback based on specific test case names. Only active test cases are included in the filtering options.
     * - Task names: Filters feedback based on specified task names and includes unassigned tasks if "Not assigned to a task" is selected.
     * - Occurrence range: Filters feedback where the number of occurrences (COUNT) is within the specified minimum and maximum range.
     * - Error categories: Filters feedback based on selected error categories, such as "Student Error," "Ares Error," and "AST Error."
     * <br>
     * Pagination and sorting:
     * - Sorting is applied based on the specified column and order (ascending or descending).
     * - The result is paginated according to the provided page number and page size.
     * Additionally one can group the feedback detail text.
     *
     * @param exerciseId    The ID of the exercise for which feedback details should be retrieved.
     * @param data          The {@link FeedbackPageableDTO} containing page number, page size, search term, sorting options, and filtering parameters
     *                          (task names, test cases, occurrence range, error categories).
     * @param groupFeedback The flag to enable grouping and aggregation of feedback details.
     * @return A {@link FeedbackAnalysisResponseDTO} object containing:
     *         - A {@link SearchResultPageDTO} of paginated feedback details.
     *         - The total number of distinct results for the exercise.
     *         - A set of task names, including "Not assigned to a task" if applicable.
     *         - A list of active test case names used in the feedback.
     *         - A list of predefined error categories ("Student Error," "Ares Error," "AST Error") available for filtering.
     */
    public FeedbackAnalysisResponseDTO getFeedbackDetailsOnPage(long exerciseId, FeedbackPageableDTO data, boolean groupFeedback) {

        // 1. Fetch programming exercise with associated test cases
        ProgrammingExercise programmingExercise = programmingExerciseRepository.findWithTestCasesByIdElseThrow(exerciseId);

        // 2. Get the distinct count of results for calculating relative feedback counts
        long distinctResultCount = studentParticipationRepository.countDistinctResultsByExerciseId(exerciseId);

        // 3. Extract only active test case names for use in filtering options
        List<String> activeTestCaseNames = programmingExercise.getTestCases().stream().filter(ProgrammingExerciseTestCase::isActive).map(ProgrammingExerciseTestCase::getTestName)
                .toList();

        // 4. Retrieve all tasks associated with the exercise and map their names
        List<ProgrammingExerciseTask> tasks = programmingExerciseTaskService.getTasksWithUnassignedTestCases(exerciseId);
        Set<String> taskNames = tasks.stream().map(ProgrammingExerciseTask::getTaskName).collect(Collectors.toSet());

        // 5. Include unassigned tasks if specified by the filter; otherwise, only include specified tasks
        List<String> includeNotAssignedToTask = new ArrayList<>(taskNames);
        if (!data.getFilterTasks().isEmpty()) {
            includeNotAssignedToTask.removeAll(data.getFilterTasks());
        }
        else {
            includeNotAssignedToTask.clear();
        }

        // 6. Define the occurrence range based on filter parameters
        long minOccurrence = data.getFilterOccurrence().length == 2 ? Long.parseLong(data.getFilterOccurrence()[0]) : 0;
        long maxOccurrence = data.getFilterOccurrence().length == 2 ? Long.parseLong(data.getFilterOccurrence()[1]) : Integer.MAX_VALUE;

        // 7. Define the error categories to filter based on user selection
        List<String> filterErrorCategories = data.getFilterErrorCategories();

        // 8. Set up pagination and sorting based on input data
        final Pageable pageable = groupFeedback ? Pageable.unpaged() : PageUtil.createDefaultPageRequest(data, PageUtil.ColumnMapping.FEEDBACK_ANALYSIS);

        // 9. Query the database based on groupFeedback attribute to retrieve paginated and filtered feedback
        final Page<FeedbackDetailDTO> feedbackDetailPage = studentParticipationRepository.findFilteredFeedbackByExerciseId(exerciseId,
                StringUtils.isBlank(data.getSearchTerm()) ? "" : data.getSearchTerm().toLowerCase(Locale.ROOT), data.getFilterTestCases(), includeNotAssignedToTask, minOccurrence,
                maxOccurrence, filterErrorCategories, pageable);

        List<FeedbackDetailDTO> processedDetails;
        int totalPages;
        long totalCount;
        long highestOccurrenceOfGroupedFeedback = 0;
        if (!groupFeedback) {
            // Process and map feedback details, calculating relative count and assigning task names
            processedDetails = feedbackDetailPage.getContent().stream()
                    .map(detail -> new FeedbackDetailDTO(detail.feedbackIds().subList(0, Math.min(detail.feedbackIds().size(), MAX_FEEDBACK_IDS)), detail.count(),
                            (detail.count() * 100.00) / distinctResultCount, detail.detailTexts(), detail.testCaseName(), detail.taskName(), detail.errorCategory(),
                            detail.hasLongFeedbackText()))
                    .toList();
            totalPages = feedbackDetailPage.getTotalPages();
            totalCount = feedbackDetailPage.getTotalElements();
        }
        else {
            // Fetch all feedback details
            List<FeedbackDetailDTO> allFeedbackDetails = feedbackDetailPage.getContent();

            // Apply grouping and aggregation with a similarity threshold of 90%
            List<FeedbackDetailDTO> aggregatedFeedbackDetails = aggregateFeedback(allFeedbackDetails, SIMILARITY_THRESHOLD);

            highestOccurrenceOfGroupedFeedback = aggregatedFeedbackDetails.stream().mapToLong(FeedbackDetailDTO::count).max().orElse(0);
            // Apply manual sorting
            Comparator<FeedbackDetailDTO> comparator = getComparatorForFeedbackDetails(data);
            List<FeedbackDetailDTO> processedDetailsPreSort = new ArrayList<>(aggregatedFeedbackDetails);
            processedDetailsPreSort.sort(comparator);
            // Apply manual pagination
            int page = data.getPage();
            int pageSize = data.getPageSize();
            int start = Math.max(0, (page - 1) * pageSize);
            int end = Math.min(start + pageSize, processedDetailsPreSort.size());
            processedDetails = processedDetailsPreSort.subList(start, end);
            processedDetails = processedDetails.stream()
                    .map(detail -> new FeedbackDetailDTO(detail.feedbackIds().subList(0, Math.min(detail.feedbackIds().size(), 5)), detail.count(),
                            (detail.count() * 100.00) / distinctResultCount, detail.detailTexts(), detail.testCaseName(), detail.taskName(), detail.errorCategory(),
                            detail.hasLongFeedbackText()))
                    .toList();
            totalPages = (int) Math.ceil((double) processedDetailsPreSort.size() / pageSize);
            totalCount = aggregatedFeedbackDetails.size();
        }

        // 10. Predefined error categories available for filtering on the client side
        final List<String> ERROR_CATEGORIES = List.of("Student Error", "Ares Error", "AST Error");

        // 11. Return response containing processed feedback details, task names, active test case names, and error categories
        return new FeedbackAnalysisResponseDTO(new SearchResultPageDTO<>(processedDetails, totalPages), totalCount, taskNames, activeTestCaseNames, ERROR_CATEGORIES,
                highestOccurrenceOfGroupedFeedback);
    }

    private Comparator<FeedbackDetailDTO> getComparatorForFeedbackDetails(FeedbackPageableDTO search) {
        Map<String, Comparator<FeedbackDetailDTO>> comparators = Map.of("count", Comparator.comparingLong(FeedbackDetailDTO::count), "detailTexts",
                Comparator.comparing(detail -> detail.detailTexts().isEmpty() ? "" : detail.detailTexts().getFirst(), // Sort by the first element of the list
                        String.CASE_INSENSITIVE_ORDER),
                "testCaseName", Comparator.comparing(FeedbackDetailDTO::testCaseName, String.CASE_INSENSITIVE_ORDER), "taskName",
                Comparator.comparing(FeedbackDetailDTO::taskName, String.CASE_INSENSITIVE_ORDER));

        Comparator<FeedbackDetailDTO> comparator = comparators.getOrDefault(search.getSortedColumn(), (a, b) -> 0);
        return search.getSortingOrder() == SortingOrder.ASCENDING ? comparator : comparator.reversed();
    }

    private List<FeedbackDetailDTO> aggregateFeedback(List<FeedbackDetailDTO> feedbackDetails, double similarityThreshold) {
        List<FeedbackDetailDTO> processedDetails = new ArrayList<>();

        for (FeedbackDetailDTO base : feedbackDetails) {
            boolean isMerged = false;

            for (FeedbackDetailDTO processed : processedDetails) {
                // Ensure feedbacks have the same testCaseName and taskName
                if (base.testCaseName().equals(processed.testCaseName()) && base.taskName().equals(processed.taskName())) {
                    double similarity = NameSimilarity.levenshteinSimilarity(base.detailTexts().getFirst(), processed.detailTexts().getFirst());

                    if (similarity > similarityThreshold) {
                        // Merge the current base feedback into the processed feedback
                        List<Long> mergedFeedbackIds = new ArrayList<>(processed.feedbackIds());
                        if (processed.feedbackIds().size() < MAX_FEEDBACK_IDS) {
                            mergedFeedbackIds.addAll(base.feedbackIds());
                        }

                        List<String> mergedTexts = new ArrayList<>(processed.detailTexts());
                        mergedTexts.add(base.detailTexts().getFirst());

                        long mergedCount = processed.count() + base.count();

                        // Replace the processed entry with the updated one
                        processedDetails.remove(processed);
                        FeedbackDetailDTO updatedProcessed = new FeedbackDetailDTO(mergedFeedbackIds, mergedCount, 0, mergedTexts, processed.testCaseName(), processed.taskName(),
                                processed.errorCategory(), processed.hasLongFeedbackText());
                        processedDetails.add(updatedProcessed); // Add the updated entry
                        isMerged = true;
                        break; // No need to check further
                    }
                }
            }

            if (!isMerged) {
                // If not merged, add it as a new entry in processedDetails
                FeedbackDetailDTO newEntry = new FeedbackDetailDTO(base.feedbackIds(), base.count(), 0, List.of(base.detailTexts().getFirst()), base.testCaseName(),
                        base.taskName(), base.errorCategory(), base.hasLongFeedbackText());
                processedDetails.add(newEntry);
            }
        }

        return processedDetails;
    }

    /**
     * Retrieves the maximum feedback count for a given exercise.
     * <br>
     * This method calls the repository to fetch the maximum number of feedback occurrences across all feedback items for a specific exercise.
     * This is used for filtering feedback based on the number of occurrences.
     *
     * @param exerciseId The ID of the exercise for which the maximum feedback count is to be retrieved.
     * @return The maximum count of feedback occurrences for the given exercise.
     */
    public long getMaxCountForExercise(long exerciseId) {
        return studentParticipationRepository.findMaxCountForExercise(exerciseId);
    }

    /**
     * Retrieves a paginated list of students affected by specific feedback entries for a given exercise.
     * <br>
     * This method filters students based on feedback IDs and returns participation details for each affected student.
     * <br>
     *
     * @param exerciseId  for which the affected student participation data is requested.
     * @param feedbackIds used to filter the participation to only those affected by specific feedback entries.
     * @return A {@link List} of {@link FeedbackAffectedStudentDTO} objects, each representing a student affected by the feedback.
     */
    public List<FeedbackAffectedStudentDTO> getAffectedStudentsWithFeedbackIds(long exerciseId, List<Long> feedbackIds) {
        // The ids of automatic test-case feedback are synthetic (negative) and address the typed row, so the result - which is what identifies the affected student - has to be
        // looked up. The feedback analysis groups test-case feedback only, so SCA ids are not expected here and are ignored.
        List<Long> rowIds = feedbackIds.stream().filter(Objects::nonNull).filter(ProgrammingFeedbackSynthesizerService::isSyntheticId)
                .filter(id -> !ProgrammingFeedbackSynthesizerService.isSyntheticScaId(id)).map(ProgrammingFeedbackSynthesizerService::rowIdFromSyntheticId).distinct().toList();
        if (rowIds.isEmpty()) {
            return List.of();
        }
        List<Long> resultIds = testCaseFeedbackRepository.findResultIdsByIds(rowIds);
        if (resultIds.isEmpty()) {
            return List.of();
        }
        return studentParticipationRepository.findAffectedStudentsByResultIds(exerciseId, resultIds);
    }

    /**
     * Deletes long feedback texts for the provided list of feedback items to prevent duplicate entries in the {@link LongFeedbackTextRepository}.
     * <br>
     * This method processes the provided list of feedback items, identifies those with associated long feedback texts, and removes them in bulk
     * from the repository to avoid potential duplicate entry errors when saving new feedback entries.
     * <p>
     * Primarily used to ensure data consistency in the {@link LongFeedbackTextRepository}, especially during operations where feedback entries are
     * overridden or updated. The deletion is performed only for feedback items with a non-null ID and an associated long feedback text.
     * <p>
     * This approach reduces the need for individual deletion calls and performs batch deletion in a single database operation.
     * <p>
     * **Note:** This method should only be used for manually assessed submissions, not for fully automatic assessments, due to its dependency on the
     * {@link Result#updateAllFeedbackItems} method, which is designed for manual feedback management. Using this method with automatic assessments could
     * lead to unintended behavior or data inconsistencies.
     *
     * @param feedbackList The collection of {@link Feedback} objects for which the long feedback texts are to be deleted. Only feedback items that have long feedback texts and a
     *                         non-null ID will be processed.
     * @param result       The {@link Result} object associated with the feedback items, used to update feedback list before processing.
     */
    public void deleteLongFeedback(Collection<Feedback> feedbackList, Result result) {
        if (feedbackList == null) {
            return;
        }
        final Set<Long> updatedFeedbackIds = feedbackList.stream().map(Feedback::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        final Set<Long> feedbackIdsWithLongText = feedbackList.stream().filter(feedback -> feedback.getHasLongFeedbackText() && feedback.getId() != null).map(Feedback::getId)
                .collect(Collectors.toSet());

        // If an existing long feedback is replaced by short text, the incoming feedback is no longer marked as long.
        // Use the persisted result state to still clean up the old LongFeedbackText row for that feedback id.
        result.getFeedbacks().stream().filter(feedback -> feedback.getId() != null && updatedFeedbackIds.contains(feedback.getId()) && feedback.getHasLongFeedbackText())
                .map(Feedback::getId).forEach(feedbackIdsWithLongText::add);
        if (!feedbackIdsWithLongText.isEmpty()) {
            longFeedbackTextRepository.deleteByFeedbackIds(new ArrayList<>(feedbackIdsWithLongText));
        }
        List<Feedback> feedbacks = new ArrayList<>(feedbackList);
        result.updateAllFeedbackItems(feedbacks, true);
    }

    /**
     * Calculates the sum of points of all feedbacks. Additionally, computes the sum of points of feedbacks belonging to the same {@link GradingCriterion}.
     * Points are rounded as defined by the course settings.
     *
     * @param result         for which the points should be summed up.
     * @param storedFeedback the stored feedback of the result, which is the only feedback that can be linked to a grading instruction
     * @param feedbackItems  all feedback items of the result, including the automatic feedback of a programming result
     * @param course         with the exercise the result belongs to.
     * @return the result together with the total points and the points per criterion.
     */
    private static ResultWithPointsPerGradingCriterionDTO calculatePointsPerGradingCriterion(final Result result, final List<StoredFeedbackDTO> storedFeedback,
            final List<FeedbackItemDTO> feedbackItems, final Course course) {
        final Map<Long, Double> pointsPerCriterion = new HashMap<>();
        final Map<Long, Integer> gradingInstructionsUseCount = new HashMap<>();

        for (final StoredFeedbackDTO feedback : storedFeedback) {
            var instruction = feedback.item().gradingInstruction();
            if (instruction != null) {
                final double feedbackPoints = Feedback.computeTotalScore(0, gradingInstructionsUseCount, instruction.id(), instruction.credits(), instruction.usageCount(),
                        feedback.item().credits());
                pointsPerCriterion.merge(feedback.gradingCriterionId(), feedbackPoints, Double::sum);
            }
        }
        final double pointsWithoutCriterion = feedbackItems.stream().filter(item -> item.gradingInstruction() == null && item.credits() != null)
                .mapToDouble(FeedbackItemDTO::credits).sum();

        final double totalPoints = RoundingUtil
                .roundScoreSpecifiedByCourseSettings(pointsWithoutCriterion + pointsPerCriterion.values().stream().mapToDouble(points -> points).sum(), course);

        // round the point sums per criterion once at the end
        pointsPerCriterion.entrySet().forEach(entry -> {
            Double rounded = RoundingUtil.roundScoreSpecifiedByCourseSettings(entry.getValue(), course);
            entry.setValue(rounded);
        });

        return new ResultWithPointsPerGradingCriterionDTO(ResultWithPointsPerGradingCriterionDTO.ResultForExportDTO.of(result, feedbackItems), totalPoints, pointsPerCriterion);
    }

}
