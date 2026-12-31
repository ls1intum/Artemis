package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.MAX_NUMBER_OF_LOCKED_SUBMISSIONS_PER_TUTOR;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.ManualResultCreationRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.FeedbackService;
import de.tum.cit.aet.artemis.athena.api.AthenaApi;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.LockedAlertException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.AssessmentCandidateDTO;
import de.tum.cit.aet.artemis.exercise.dto.LockedSubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDateRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionOwnerDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithComplaintDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.team.TeamAssessmentService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;

@Profile(PROFILE_CORE)
@Lazy
@Service
// TODO: this class has too many dependencies to other services. We should reduce this
public class SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);

    private static final String ENTITY_NAME = "submission";

    private final ExerciseDateService exerciseDateService;

    protected final SubmissionRepository submissionRepository;

    protected final ResultRepository resultRepository;

    protected final AuthorizationCheckService authCheckService;

    protected final StudentParticipationRepository studentParticipationRepository;

    protected final ParticipationService participationService;

    protected final UserRepository userRepository;

    protected final FeedbackRepository feedbackRepository;

    protected final ParticipationRepository participationRepository;

    protected final ComplaintRepository complaintRepository;

    protected final FeedbackService feedbackService;

    protected final ManualResultCreationRepository manualResultCreationRepository;

    private final Optional<AthenaApi> athenaApi;

    protected final TeamAssessmentService teamAssessmentService;

    public SubmissionService(SubmissionRepository submissionRepository, UserRepository userRepository, AuthorizationCheckService authCheckService,
            ResultRepository resultRepository, StudentParticipationRepository studentParticipationRepository, ParticipationService participationService,
            FeedbackRepository feedbackRepository, ExerciseDateService exerciseDateService, ParticipationRepository participationRepository,
            ComplaintRepository complaintRepository, FeedbackService feedbackService, Optional<AthenaApi> athenaApi, ManualResultCreationRepository manualResultCreationRepository,
            TeamAssessmentService teamAssessmentService) {
        this.submissionRepository = submissionRepository;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.resultRepository = resultRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.participationService = participationService;
        this.feedbackRepository = feedbackRepository;
        this.exerciseDateService = exerciseDateService;
        this.participationRepository = participationRepository;
        this.complaintRepository = complaintRepository;
        this.feedbackService = feedbackService;
        this.athenaApi = athenaApi;
        this.manualResultCreationRepository = manualResultCreationRepository;
        this.teamAssessmentService = teamAssessmentService;
    }

    /**
     * Check that the user is allowed to make the submission
     *
     * @param exercise    the exercise for which a submission should be saved
     * @param submission  the submission that should be saved
     * @param currentUser the current user
     */
    public void checkSubmissionAllowanceElseThrow(Exercise exercise, Submission submission, User currentUser) {
        // The exercise was loaded from the database by the caller, so its course is a persisted entity and not something
        // the client could have tampered with. Re-reading it by id would only repeat a row we are already holding.
        final var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        if (!authCheckService.isAtLeastStudentInCourse(course, currentUser)) {
            throw new AccessForbiddenException();
        }

        // Fetch the submission with the corresponding participation if the id is set (on update) and check that the
        // user of the participation is the same as the user who executes this call (or student in the team).
        // This prevents injecting submissions to other users.
        if (submission.getId() != null) {
            // Ask the database who owns the submission instead of loading it: the entity drags in its participation,
            // exercise, exercise group, exam and course through eager associations, which is several statements to
            // compare a login. This runs on every autosave.
            SubmissionOwnerDTO owner = submissionRepository.findOwnerBySubmissionId(submission.getId()).orElseThrow(AccessForbiddenException::new);
            if (owner.studentLogin() != null && !owner.studentLogin().equals(currentUser.getLogin())) {
                throw new AccessForbiddenException();
            }
            if (owner.teamShortName() != null && !authCheckService.isStudentInTeam(course, owner.teamShortName(), currentUser)) {
                throw new AccessForbiddenException();
            }
        }
    }

    /**
     * Check if the limit of simultaneously locked submissions (i.e. unfinished assessments) has been reached for the current user in the given course. Throws a
     * BadRequestAlertException if the limit has been reached.
     *
     * @param courseId the id of the course
     */
    public void checkSubmissionLockLimit(long courseId) {
        checkSubmissionLockLimit(courseId, userRepository.getUserIdElseThrow());
    }

    /**
     * Check the lock limit with the authenticated assessor already loaded for this request.
     *
     * @param courseId   course containing the submission
     * @param assessorId current assessor
     */
    public void checkSubmissionLockLimit(long courseId, long assessorId) {
        long numberOfLockedSubmissions = submissionRepository.countLockedSubmissionsByUserIdAndCourseId(assessorId, courseId);
        if (numberOfLockedSubmissions >= MAX_NUMBER_OF_LOCKED_SUBMISSIONS_PER_TUTOR) {
            throw new BadRequestAlertException("The limit of locked submissions has been reached", "submission", "lockedSubmissionsLimitReached");
        }
    }

    /**
     * Get simultaneously locked submissions (i.e. unfinished assessments) for the current user in the given course.
     *
     * @param courseId the id of the course
     * @return the locked submissions for the current user in the given course
     */
    public List<LockedSubmissionRowDTO> getLockedSubmissions(long courseId) {
        return submissionRepository.findLockedSubmissionsByUserIdAndCourseId(userRepository.getUserIdElseThrow(), courseId);
    }

    /**
     * Lists the submissions a tutor has assessed in an exercise, without test runs.
     * <p>
     * An exam shows the latest submission of each participation if the tutor has assessed it in the given correction round. Its results also contain those without an
     * assessor, such as the results of builds. A course exercise shows every submission the tutor has assessed, only with the results of the tutor.
     *
     * @param exerciseId      the id of the exercise we are looking for
     * @param tutorId         the id of the tutor we are interested in
     * @param examMode        whether the exercise belongs to an exam
     * @param correctionRound the correction round the exam submissions need a result for
     * @return the submissions, ordered by id
     */
    public List<SubmissionWithResultsRowDTO> getAllSubmissionsAssessedByTutorForCorrectionRoundAndExerciseIgnoreTestRuns(long exerciseId, long tutorId, boolean examMode,
            int correctionRound) {
        if (!examMode) {
            return withSubmissions(groupBySubmission(submissionRepository.findResultRowsByExerciseIdAndAssessorId(exerciseId, tutorId).stream()), null);
        }
        // The exam lists have never reported the assessor, which is always the requesting tutor.
        Map<Long, List<SubmissionResultRowDTO>> results = groupBySubmission(
                submissionRepository.findExamResultRowsByExerciseIdAndAssessorId(exerciseId, tutorId).stream().map(SubmissionResultRowDTO::withoutAssessor));
        results.values().removeIf(
                submissionResults -> submissionResults.stream().noneMatch(result -> result.isCorrectionRoundResult() && Objects.equals(result.correctionRound(), correctionRound)));
        return withSubmissions(results, null);
    }

    private static Map<Long, List<SubmissionResultRowDTO>> groupBySubmission(Stream<SubmissionResultRowDTO> results) {
        return results.collect(Collectors.groupingBy(SubmissionResultRowDTO::submissionId, HashMap::new, Collectors.toCollection(ArrayList::new)));
    }

    private List<SubmissionWithResultsRowDTO> withSubmissions(Map<Long, List<SubmissionResultRowDTO>> resultsBySubmission, @Nullable Map<Long, Integer> submissionCounts) {
        if (resultsBySubmission.isEmpty()) {
            return List.of();
        }
        return submissionRepository.findRowsWithParticipationByIds(resultsBySubmission.keySet()).stream().map(row -> new SubmissionWithResultsRowDTO(row.submission(),
                row.participation(), resultsBySubmission.get(row.submission().id()), submissionCounts == null ? null : submissionCounts.get(row.participation().id()))).toList();
    }

    private List<Long> assessableSubmissionIds(Exercise exercise, boolean examMode, int correctionRound) {
        if (examMode) {
            long assessorId = correctionRound > 0 ? userRepository.getUserIdElseThrow() : 0L;
            return studentParticipationRepository.findExamAssessmentCandidateIds(exercise.getId(), correctionRound, assessorId);
        }
        // Course exercises only support a single correction round.
        if (correctionRound > 0) {
            return List.of();
        }
        var candidates = studentParticipationRepository.findCourseAssessmentCandidates(exercise.getId(), ZonedDateTime.now());
        var onTime = candidates.stream().filter(AssessmentCandidateDTO::onTime).map(AssessmentCandidateDTO::submissionId).toList();
        return onTime.isEmpty() ? candidates.stream().map(AssessmentCandidateDTO::submissionId).toList() : onTime;
    }

    /**
     * Given an exercise, find the submission to assess using Athena, if enabled.
     *
     * @param <S>                 the submission type
     * @param exercise            the exercise for which we want to retrieve a submission without manual result
     * @param athenaConfig        the Athena settings of the course the exercise belongs to
     * @param skipAssessmentQueue skip the Athena assessment queue and return a random submission
     * @param examMode            flag to determine if test runs should be removed. This should be set to true for exam exercises
     * @param correctionRound     the correction round we want our submission to have results for
     * @param findSubmissionById  method to find a submission by id
     * @return a submission without any manual result or an empty Optional if no submission without manual result could be found
     */
    public <S extends Submission> Optional<S> getAthenaSubmissionToAssess(Exercise exercise, CourseAthenaConfigDTO athenaConfig, boolean skipAssessmentQueue, boolean examMode,
            int correctionRound, Function<Long, Optional<S>> findSubmissionById) {
        if (exercise.areFeedbackSuggestionsEnabled(athenaConfig) && athenaApi.isPresent() && !skipAssessmentQueue && correctionRound == 0) {
            var assessableSubmissions = assessableSubmissionIds(exercise, examMode, correctionRound);
            var athenaSubmissionId = athenaApi.get().getProposedSubmissionId(exercise, athenaConfig, assessableSubmissions);
            if (athenaSubmissionId.isPresent()) {
                var submission = findSubmissionById.apply(athenaSubmissionId.get());
                // Test again if it is still assessable (Athena might have taken some time to respond and another assessment might have started in the meantime):
                if (submission.isPresent() && (submission.get().getLatestResult() == null || !submission.get().getLatestResult().isManual())) {
                    return submission;
                }
                else {
                    log.debug("Athena proposed submission {} is not assessable anymore", athenaSubmissionId.get());
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Given an exercise, find a submission to assess using Athena (or alternatively randomly).
     *
     * @param <S>                 the submission type
     * @param exercise            the exercise for which we want to retrieve a submission without manual result
     * @param athenaConfig        the Athena settings of the course the exercise belongs to
     * @param skipAssessmentQueue skip the Athena assessment queue and return a random submission
     * @param correctionRound     the correction round we want our submission to have results for
     * @param examMode            flag to determine if test runs should be removed. This should be set to true for exam exercises
     * @param findSubmissionById  method to find a submission by id
     * @return a submission without any manual result or an empty Optional if no submission without manual result could be found
     */
    public <S extends Submission> Optional<S> getRandomAssessableSubmission(Exercise exercise, CourseAthenaConfigDTO athenaConfig, boolean skipAssessmentQueue, boolean examMode,
            int correctionRound, Function<Long, Optional<S>> findSubmissionById) {
        var submissionProposedByAthena = getAthenaSubmissionToAssess(exercise, athenaConfig, skipAssessmentQueue, examMode, correctionRound, findSubmissionById);
        if (submissionProposedByAthena.isPresent()) {
            return submissionProposedByAthena;
        }

        return (Optional<S>) getRandomAssessableSubmission(exercise, examMode, correctionRound);
    }

    /**
     * Given an exercise, find a random submission for that exercise which still doesn't have any manual result.
     * No manual result means that no user has started an assessment for the corresponding submission yet.
     * For exam exercises we should also remove the test run participations as these should not be graded by the tutors.
     * If {@code correctionRound} is bigger than 0, only submissions are shown for which the user has not assessed the first result.
     *
     * @param exercise        the exercise for which we want to retrieve a submission without manual result
     * @param correctionRound the correction round we want our submission to have results for
     * @param examMode        flag to determine if test runs should be removed. This should be set to true for exam exercises
     * @return a submission without any manual result or an empty Optional if no submission without manual result could be found
     */
    public Optional<Submission> getRandomAssessableSubmission(Exercise exercise, boolean examMode, int correctionRound) {
        return getRandomAssessableSubmissionId(exercise, examMode, correctionRound).flatMap(submissionRepository::findWithEagerResultsAndAssessorById);
    }

    protected Optional<Long> getRandomAssessableSubmissionId(Exercise exercise, boolean examMode, int correctionRound) {
        var ids = assessableSubmissionIds(exercise, examMode, correctionRound);
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(ThreadLocalRandom.current().nextInt(ids.size())));
    }

    /**
     * Get all currently locked submissions across the given exercises (used for an exam).
     * These are all submissions for which users started, but did not yet finish the assessment.
     *
     * @param exerciseIds the ids of the exam's exercises
     * @return the submissions that have locked results in the exam
     */
    public List<LockedSubmissionRowDTO> getLockedSubmissions(Collection<Long> exerciseIds) {
        return submissionRepository.findLockedSubmissionsByExerciseIds(exerciseIds);
    }

    /**
     * Removes sensitive information (e.g. example solution of the exercise) from the submission based on the role of the current user. This should be called before sending a
     * submission to the client.
     * ***IMPORTANT***: Do not call this method from a transactional context as this would remove the sensitive information also from the entities in the
     * database without explicitly saving them.
     *
     * @param submission Submission to be modified.
     * @param user       the currently logged-in user which is used for hiding specific submission details based on instructor and teaching assistant rights
     */
    public void hideDetails(Submission submission, User user) {
        // do not send old submissions or old results to the client
        if (submission.getParticipation() != null) {
            submission.getParticipation().setSubmissions(null);

            Exercise exercise = submission.getParticipation().getExercise();
            if (exercise != null) {
                // make sure that sensitive information is not sent to the client for students
                if (!authCheckService.isAtLeastTeachingAssistantForExercise(exercise, user)) {
                    exercise.filterSensitiveInformation();
                    submission.setResults(new HashSet<>());
                }
                // remove information about the student or team from the submission for tutors to ensure a double-blind assessment
                // the student themself is allowed to see the participant (i.e. themself or their team) of their participation
                if (submission.getParticipation() instanceof StudentParticipation studentParticipation && !authCheckService.isAtLeastInstructorForExercise(exercise, user)
                        && !authCheckService.isOwnerOfParticipation(studentParticipation, user)) {
                    studentParticipation.filterSensitiveInformation();
                }
            }
        }
    }

    /**
     * Creates a new Result object, assigns it to the given submission and stores the changes to the database.
     *
     * @param submission the submission for which a new result should be created
     * @return the newly created result
     */
    public Result saveNewEmptyResult(Submission submission) {
        return saveNewEmptyResult(submission, submission.getParticipation().getExercise().getId());
    }

    /**
     * Creates a new Result object, assigns it to the given submission and stores the changes to the database.
     *
     * @param submission the submission for which a new result should be created
     * @param exerciseId the id of the exercise to which the submission belongs
     * @return the newly created result
     */
    public Result saveNewEmptyResult(Submission submission, long exerciseId) {
        Result result = new Result();
        result.setSubmission(submission);
        result.setExerciseId(exerciseId);
        // addResult sets the correction round and the owning submission reference. The inverse collection
        // does not need a merge, which would cascade to every previous correction round.
        submission.addResult(result);
        return resultRepository.save(result);
    }

    private static void setExerciseIdFromSubmission(Submission submission, Result result) {
        if (submission.getParticipation() != null && submission.getParticipation().getExercise() != null) {
            result.setExerciseId(submission.getParticipation().getExercise().getId());
        }
    }

    /**
     * Copy Feedbacks from one Result to another Result
     *
     * @param newResult new result to copy feedback to
     * @param oldResult old result to copy feedback from
     * @return the set of newly created feedbacks
     */
    public Set<Feedback> copyFeedbackToNewResult(Result newResult, Result oldResult) {
        Collection<Feedback> oldFeedback = oldResult.getFeedbacks();
        copyFeedbackToResult(newResult, oldFeedback);
        if (oldFeedback != null) {
            resultRepository.save(newResult);
        }
        feedbackService.copyTypedFeedbackToResult(newResult, oldResult);
        return newResult.getFeedbacks();
    }

    /**
     * Copy feedback from a feedback list to a Result
     *
     * @param result    the result to copy feedback to
     * @param feedbacks the feedbacks which are copied
     */
    private void copyFeedbackToResult(Result result, Collection<Feedback> feedbacks) {
        if (feedbacks == null) {
            return;
        }
        feedbacks.forEach(feedback -> {
            Feedback newFeedback = feedbackService.copyFeedback(feedback);
            result.addFeedback(newFeedback);
        });
    }

    /**
     * Builds, without saving it, the manual result the current user starts to assess the submission with in the given correction round. From the second round on, the
     * result is a copy of the result of the previous round, because an assessment in a later round contains all previous work, which the tutor can then edit.
     *
     * @param submission      the submission the result belongs to
     * @param correctionRound the correction round of the result
     * @return the new result with its feedback copies, not persisted yet
     */
    private Result buildManualResultForCorrectionRound(Submission submission, int correctionRound) {
        Result newResult = new Result();
        newResult.setSubmission(submission);
        newResult.setExerciseId(submission.getParticipation().getExercise().getId());
        newResult.setAssessor(userRepository.getUser());
        newResult.setCorrectionRound(correctionRound);
        newResult.setAssessmentType(AssessmentType.MANUAL);

        Result previousRoundResult = submission.getResultForCorrectionRound(correctionRound - 1);
        if (previousRoundResult != null) {
            // The copies are saved together with the result through its cascade, so nothing is written before the round is known to be free.
            previousRoundResult.getFeedbacks().forEach(feedback -> newResult.addFeedback(feedbackService.copyFeedback(feedback)));
            feedbackService.copyTypedFeedbackToResult(newResult, previousRoundResult);
            newResult.setScore(previousRoundResult.getScore());
            newResult.setRated(previousRoundResult.isRated());
            newResult.copyProgrammingExerciseBuildOutcome(previousRoundResult);
        }
        return newResult;
    }

    /**
     * Creates the manual result of the current user for the given correction round, unless another tutor has created a manual result of that round in the meantime.
     *
     * @param submission      the submission the result belongs to
     * @param correctionRound the correction round of the result
     * @return the created result, which is also added to the submission
     * @throws LockedAlertException if another tutor created a manual result of the round since the submission was loaded
     */
    private Result createManualResultForCorrectionRound(Submission submission, int correctionRound) {
        Result newResult = buildManualResultForCorrectionRound(submission, correctionRound);
        // Nothing is written for a submission another tutor locked in the meantime: saving that tutor's result from here could overwrite or remove its feedback.
        Result savedResult = manualResultCreationRepository.saveManualResultIfCorrectionRoundIsFree(submission.getId(), correctionRound, newResult)
                .orElseThrow(() -> new LockedAlertException("This submission is being assessed by another tutor", ENTITY_NAME, "alreadyAssessed"));
        submission.addResult(savedResult);
        return savedResult;
    }

    /**
     * This method is used to create a new result, after a complaint has been accepted.
     * The new result contains the updated feedback of the result the complaint belongs to.
     *
     * @param submission         the submission where the original result and the result after the complaintResponse belong to
     * @param oldResult          the original result, before the response
     * @param feedbacks          the new feedbacks after the response
     * @param assessmentNoteText the new text of the assessment note
     * @return the newly created result
     */
    public Result createResultAfterComplaintResponse(Submission submission, Result oldResult, List<Feedback> feedbacks, String assessmentNoteText) {
        Result newResult = new Result();
        setExerciseIdFromSubmission(submission, newResult);
        newResult.setSubmission(submission);
        updateAssessmentNoteAfterComplaintResponse(newResult, assessmentNoteText, submission.getLatestResult().getAssessor());
        copyFeedbackToResult(newResult, feedbacks);
        // the automatic feedback of a programming result is not part of the request
        feedbackService.copyTypedFeedbackToResult(newResult, oldResult);
        newResult.setScore(oldResult.getScore());
        newResult.setRated(oldResult.isRated());
        newResult.copyProgrammingExerciseBuildOutcome(oldResult);
        // Assign the next round before the caller persists the completed result and all its copies together.
        submission.addResult(newResult);
        return newResult;
    }

    private void updateAssessmentNoteAfterComplaintResponse(Result newResult, String assessmentNoteText, User assessor) {
        AssessmentNote newNote = new AssessmentNote();
        newNote.setCreator(assessor);
        newNote.setNote(assessmentNoteText);
        newResult.setAssessmentNote(newNote);
    }

    /**
     * Assess missing work without overwriting existing manual assessments. Bound the number of submissions
     * locked by one transaction independently of the size of the exam.
     *
     * @param participations the eligible exam participations
     * @param assessor       the instructor running the assessment
     * @param feedbackText   the explanation for the zero score
     * @param rounds         number of correction rounds in the exam
     */
    public void assessMissingExamWork(List<StudentParticipation> participations, User assessor, String feedbackText, int rounds) {
        final int batchSize = 100;
        for (int offset = 0; offset < participations.size(); offset += batchSize) {
            var batch = participations.subList(offset, Math.min(offset + batchSize, participations.size()));
            var candidates = new ArrayList<Result>();
            for (var studentParticipation : batch) {
                if (!studentParticipation.getExercise().isExamExercise()) {
                    continue;
                }
                var submission = studentParticipation.findLatestSubmission().orElseThrow();
                for (int correctionRound = 0; correctionRound < rounds; correctionRound++) {
                    Result result = new Result();
                    result.setSubmission(submission);
                    result.setCorrectionRound(correctionRound);
                    setExerciseIdFromSubmission(submission, result);
                    result.setAssessor(assessor);
                    result.setCompletionDate(ZonedDateTime.now());
                    result.setScore(0D, studentParticipation.getExercise().getCourseViaExerciseGroupOrCourseMember());
                    result.rated(true);
                    // Semi-automatic results occupy a manual correction round.
                    result.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
                    var feedback = new Feedback();
                    feedback.setCredits(0.0);
                    feedback.setDetailText(feedbackText);
                    feedback.setPositive(false);
                    feedback.setType(FeedbackType.AUTOMATIC);
                    result.addFeedback(feedback);
                    candidates.add(result);
                }
            }
            var saved = manualResultCreationRepository.saveExamResultsIfFree(candidates);
            candidates.forEach(result -> result.getSubmission().submitted(true));
            saved.forEach(result -> result.getSubmission().addResult(result));
        }
    }

    /**
     * Adds a new and empty programmingSubmission to the provided studentParticipation.
     *
     * @param studentParticipation the studentParticipation a new empty programming submission is created for
     */
    public void addEmptyProgrammingSubmissionToParticipation(StudentParticipation studentParticipation) {
        if (studentParticipation.getExercise().isExamExercise()) {
            Submission submission = new ProgrammingSubmission();
            submission.setSubmissionDate(ZonedDateTime.now());
            submission.setType(SubmissionType.INSTRUCTOR);
            submission.setParticipation(studentParticipation);
            studentParticipation.setSubmissions(Set.of(submissionRepository.save(submission)));
        }
    }

    /**
     * Serves as a wrapper method to {@link SubmissionService#lockSubmission} for exam test runs
     * Creates an empty draft assessment with the user as an assessor and copies the automatic feedback (if present) into the new result.
     * NOTE: We only support one correction round for test runs.
     *
     * @param submission the submission
     * @return the draft assessment
     */
    public Result prepareTestRunSubmissionForAssessment(Submission submission) {
        Optional<Result> existingAutomaticResult = Optional.empty();
        Result latestResult = submission.getLatestResult();
        if (latestResult != null && AssessmentType.AUTOMATIC == latestResult.getAssessmentType()) {
            existingAutomaticResult = resultRepository.findByIdWithEagerFeedbacks(latestResult.getId());
        }

        // we only support one correction round for test runs
        var draftAssessment = lockSubmission(submission, 0);

        // copy feedback from automatic result
        if (existingAutomaticResult.isPresent()) {
            draftAssessment.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
            draftAssessment.setFeedbacks(copyFeedbackToNewResult(draftAssessment, existingAutomaticResult.get()));
            // copyFeedbackToNewResult saves the draft before the typed test-case/SCA copies are attached -
            // save again so the typed rows are persisted with the draft. Deliberately keep (and return) the
            // original object instead of the merge result: the merge replaces the eagerly fetched test-case
            // and message associations of the copies with uninitialized proxies, which would break the
            // response with the feedback of the draft.
            resultRepository.saveAssessmentWithFeedback(draftAssessment);
        }

        return draftAssessment;
    }

    /**
     * Defence in depth for {@link #checkCorrectionRoundIsValidElseThrow(Exercise, int)}: the endpoints validate the round against
     * the exercise before they lock, this only makes sure that no path which skips that validation can persist a result for a
     * negative round. The upper bound is not checked here because the exercise reachable from a submission does not
     * necessarily have its exam loaded.
     *
     * @param correctionRound the correction round to check
     * @throws BadRequestAlertException if the correction round is negative
     */
    protected static void checkCorrectionRoundIsNotNegativeElseThrow(int correctionRound) {
        if (correctionRound < 0) {
            throw new BadRequestAlertException("The correction round must not be negative", ENTITY_NAME, "invalidCorrectionRound");
        }
    }

    /**
     * Soft locks the submission to prevent other tutors from receiving and assessing it. We set the assessor and save the result to soft lock the assessment in the client, i.e.
     * the client will not allow tutors to assess a submission when an assessor is already assigned. If no result exists for this submission we create one first, atomically,
     * so that two tutors who open the submission at the same time do not both create a result for the round.
     * A completed assessment of a course team exercise is returned unchanged, so that its tutor can reopen it without claiming it.
     * An unfinished draft of another assessor is also returned unchanged.
     *
     * @param submission      the submission to lock
     * @param correctionRound the correction round to lock the submission for, must not be negative
     * @return the locked result
     * @throws BadRequestAlertException if the correction round is negative
     * @throws LockedAlertException     if another tutor created the result of the round since the submission was loaded
     */
    protected Result lockSubmission(Submission submission, int correctionRound) {
        checkCorrectionRoundIsNotNegativeElseThrow(correctionRound);
        Result result = submission.getResultForCorrectionRound(correctionRound);
        teamAssessmentService.checkCanAssessElseThrow(submission, result == null || result.getAssessmentType() == null);
        if (result != null && result.getCompletionDate() != null && submission.getParticipation().getExercise().isTeamMode()) {
            return result;
        }
        if (result != null && result.getCompletionDate() == null && result.getAssessor() != null
                && !Objects.equals(result.getAssessor().getId(), userRepository.getUserIdElseThrow())) {
            // The draft belongs to another assessor, who may be saving or submitting it right now. Opening it only reads it, and writing back the copy loaded here could
            // overwrite their changes with stale values.
            return result;
        }
        if (result == null) {
            result = createManualResultForCorrectionRound(submission, correctionRound);
        }

        if (result.getAssessor() == null) {
            result.setAssessor(userRepository.getUser());
        }

        // The round this result belongs to is stored on the result itself. This is the one place where a manual result
        // for a correction round is created or claimed, and the round the tutor asked for takes precedence over the one
        // Submission.addResult would derive.
        result.setCorrectionRound(correctionRound);
        result.setAssessmentType(AssessmentType.MANUAL);
        // Deliberately keep (and return) the object the submission's result set already holds instead of the
        // merge result: the set ignores re-adding an equal copy, so a caller that adds the returned result back
        // would keep the stale instance. Returning the original also avoids the assessor (and every other
        // association) turning into an uninitialized proxy, which the merge result does.
        resultRepository.saveAssessmentWithFeedback(result);
        return result;
    }

    /**
     * Loads the latest submission of each given participation with its results.
     *
     * @param participationIds the ids of student participations
     * @return the latest submission by participation; a participation without a submission has no entry
     */
    public Map<Long, SubmissionOverviewDTO> findLatestSubmissions(Collection<Long> participationIds) {
        if (participationIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> latestSubmissionIds = submissionRepository.findSubmissionDatesByParticipationIds(participationIds).stream()
                .collect(Collectors.toMap(SubmissionDateRowDTO::participationId, Function.identity(), BinaryOperator.maxBy(SubmissionDateRowDTO.OLDEST_FIRST))).values().stream()
                .map(SubmissionDateRowDTO::id).collect(Collectors.toSet());
        return withSubmissions(findResultsBySubmission(latestSubmissionIds), null).stream()
                .collect(Collectors.toMap(row -> row.participation().id(), row -> SubmissionOverviewDTO.of(row.submission(), row.results())));
    }

    private Map<Long, List<SubmissionResultRowDTO>> findResultsBySubmission(Collection<Long> submissionIds) {
        Map<Long, List<SubmissionResultRowDTO>> results = submissionIds.stream().collect(Collectors.toMap(Function.identity(), submissionId -> new ArrayList<>()));
        if (!results.isEmpty()) {
            submissionRepository.findResultRowsBySubmissionIds(results.keySet()).forEach(result -> results.get(result.submissionId()).add(result));
        }
        return results;
    }

    /**
     * Checks if the exercise due date has passed. For exam exercises it checks if the latest possible exam end date has passed.
     *
     * @param exercise course exercise or exam exercise that is checked
     */
    public void checkIfExerciseDueDateIsReached(Exercise exercise) {
        final boolean isExamMode = exercise.isExamExercise();
        // Tutors cannot start assessing submissions if the exercise due date hasn't been reached yet
        if (isExamMode) {
            checkThatAssessmentIsPossibleElseThrow(exercise, null);
        }
        else {
            // special check for programming exercises as they use buildAndTestStudentSubmissionAfterDueDate instead of dueDate
            if (exercise instanceof ProgrammingExercise programmingExercise) {
                if (programmingExercise.getBuildAndTestStudentSubmissionsAfterDueDate() != null
                        && programmingExercise.getBuildAndTestStudentSubmissionsAfterDueDate().isAfter(ZonedDateTime.now())) {
                    log.debug("The due date to build and test of exercise '{}' has not been reached yet.", exercise.getTitle());
                    throw new AccessForbiddenException("The due date to build and test of exercise '" + exercise.getTitle() + "' has not been reached yet.");
                }
            }

            if (exerciseDateService.isBeforeEarliestDueDate(exercise).orElse(false)) {
                log.debug("The due date of exercise '{}' has not been reached yet.", exercise.getTitle());
                throw new AccessForbiddenException("The due date of exercise '" + exercise.getTitle() + "' has not been reached yet.");
            }
        }
    }

    /**
     * The correction round is a request parameter, so a caller can send any int. A round outside {@code [0, numberOfCorrectionRounds)}
     * would otherwise be stored on a new manual result that no dashboard, lookup or score calculation ever reaches again.
     * Call this before locking a submission, at a point where the exercise (and its exam, for exam exercises) is loaded.
     *
     * @param exercise        the exercise the submission belongs to
     * @param correctionRound the requested correction round
     * @throws BadRequestAlertException if the round is negative or not below the exercise's number of correction rounds
     */
    public void checkCorrectionRoundIsValidElseThrow(Exercise exercise, int correctionRound) {
        if (correctionRound < 0 || correctionRound >= exercise.getNumberOfCorrectionRounds()) {
            throw new BadRequestAlertException("The correction round " + correctionRound + " does not exist for exercise " + exercise.getId(), ENTITY_NAME,
                    "invalidCorrectionRound");
        }
    }

    /**
     * Like {@link #checkCorrectionRoundIsValidElseThrow(Exercise, int)}, but for an endpoint that opens one specific submission. Such a
     * submission may already hold a result for a round beyond the exercise's number of correction rounds: the response to a complaint
     * is stored as an additional manual result with the next round. Opening that existing result is valid and creates nothing.
     *
     * @param exercise        the exercise the submission belongs to
     * @param submissionId    the id of the submission that is opened
     * @param correctionRound the requested correction round
     * @throws BadRequestAlertException if the round is negative, or neither below the exercise's number of correction rounds nor the round of an
     *                                      existing result of the submission
     */
    public void checkCorrectionRoundIsValidElseThrow(Exercise exercise, long submissionId, int correctionRound) {
        boolean isRoundOfTheExercise = correctionRound >= 0 && correctionRound < exercise.getNumberOfCorrectionRounds();
        if (isRoundOfTheExercise || (correctionRound >= 0 && resultRepository.existsManualResultBySubmissionIdAndCorrectionRound(submissionId, correctionRound))) {
            return;
        }
        checkCorrectionRoundIsValidElseThrow(exercise, correctionRound);
    }

    /**
     * Checks that manual assessment of the given exam exercise is already possible, i.e. that the exam is over for every
     * student and, for programming exercises, that the tests have run once more on the final submissions.
     * <p>
     * This is the shared gate every endpoint that opens an assessment goes through, for all exercise types: without it
     * tutors can start grading while students are still working, and would grade a submission the student then replaces
     * (see issue #13358). It is a no-op for course exercises (they are covered by
     * {@link #checkIfExerciseDueDateIsReached}) and for instructor test runs, which happen before the exam starts and
     * must stay assessable.
     * <p>
     * NOTE: the check is exam-wide, i.e. based on the latest individual end date of all student exams, not on the
     * individual student behind the given participation. Granting one student more working time therefore postpones
     * assessment of the whole exercise. For practice exams the latest individual end date is derived from the start of the
     * availability window rather than from each attempt, so the gate opens earlier than the last attempt can end; test
     * exams cannot be assessed anyway, as they are validated to zero correction rounds.
     *
     * @param exercise      the exercise whose submission a tutor wants to assess
     * @param participation the participation the submission belongs to, or {@code null} if no specific participation is
     *                          addressed (then test runs cannot be detected, which is correct for endpoints that never
     *                          serve test run submissions)
     * @throws AccessForbiddenAlertException if assessment is not possible yet, carrying the date from which on it is
     */
    public void checkThatAssessmentIsPossibleElseThrow(Exercise exercise, @Nullable Participation participation) {
        checkAssessmentWindowElseThrow(exercise, participation instanceof StudentParticipation studentParticipation && studentParticipation.isTestRun());
    }

    /**
     * @param exercise the exercise whose assessment window is checked
     * @param testRun  whether the assessment is for an instructor test run
     */
    public void checkAssessmentWindowElseThrow(Exercise exercise, boolean testRun) {
        if (!exercise.isExamExercise() || testRun) {
            return;
        }

        var examAssessmentDates = exerciseDateService.getExamAssessmentDates(exercise);
        if (examAssessmentDates == null) {
            // the exam has no dates yet, so there is nothing to wait for; this matches the previous behaviour
            return;
        }
        final ZonedDateTime now = ZonedDateTime.now();
        if (now.isBefore(examAssessmentDates.latestExamEndDate())) {
            log.debug("Assessment of exam exercise '{}' is not possible yet, the exam is over for all students at {}.", exercise.getTitle(),
                    examAssessmentDates.latestExamEndDate());
            throw new AccessForbiddenAlertException(
                    "Assessment is not possible yet, the exam of exercise '" + exercise.getTitle() + "' is still running until " + examAssessmentDates.latestExamEndDate(),
                    ENTITY_NAME, "assessmentNotPossibleExamRunning", Map.of("date", ISO_OFFSET_DATE_TIME.format(examAssessmentDates.latestExamEndDate())), true);
        }
        if (now.isBefore(examAssessmentDates.assessmentPossibleFrom())) {
            log.debug("Assessment of exam exercise '{}' is not possible yet, the tests still run on the final submissions until {}.", exercise.getTitle(),
                    examAssessmentDates.assessmentPossibleFrom());
            throw new AccessForbiddenAlertException(
                    "Assessment is not possible yet, the tests of exercise '" + exercise.getTitle() + "' still run on the final submissions until "
                            + examAssessmentDates.assessmentPossibleFrom(),
                    ENTITY_NAME, "assessmentNotPossibleTestsPending", Map.of("date", ISO_OFFSET_DATE_TIME.format(examAssessmentDates.assessmentPossibleFrom())), true);
        }
    }

    /**
     * Lists the latest submission of every participation in an exercise with all its results. Submissions can be filtered to include only already submitted submissions.
     *
     * @param exerciseId    the id of the exercise we are interested into
     * @param submittedOnly if true, it returns only submissions with submitted flag set to true
     * @param examMode      set flag to ignore exam test run submissions
     * @return the submissions, ordered by id
     */
    public List<SubmissionWithResultsRowDTO> getAllSubmissionsForExercise(long exerciseId, boolean submittedOnly, boolean examMode) {
        Map<Long, List<SubmissionDateRowDTO>> submissionsByParticipation = submissionRepository.findSubmissionDatesByExerciseId(exerciseId, !examMode).stream()
                .collect(Collectors.groupingBy(SubmissionDateRowDTO::participationId));
        List<Long> latestSubmissionIds = submissionsByParticipation.values().stream().map(submissions -> submissions.stream().max(SubmissionDateRowDTO.OLDEST_FIRST).orElseThrow())
                .filter(submission -> !submittedOnly || Boolean.TRUE.equals(submission.submitted())).map(SubmissionDateRowDTO::id).toList();
        Map<Long, Integer> submissionCounts = submissionsByParticipation.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().size()));
        return withSubmissions(findResultsBySubmission(latestSubmissionIds), submissionCounts);
    }

    /**
     * This method gets all complaints of an exercise and returns them together with their corresponding submission in a DTO
     *
     * @param exerciseId      the exerciseId of the exercise of which the complaints are fetched
     * @param instructorQueue whether the endpoint selects the instructor queue
     * @return a list of DTOs containing a complaint and its submission
     */
    public List<SubmissionWithComplaintDTO> getSubmissionsWithComplaintsForExercise(Long exerciseId, boolean instructorQueue) {
        // get all complaints which belong to the exercise
        List<Complaint> complaints = complaintRepository.getAllComplaintsByExerciseIdAndComplaintType(exerciseId, ComplaintType.COMPLAINT);

        User caller = userRepository.getUser();
        complaints = complaints.stream().filter(complaint -> complaint.getStudent() == null || !complaint.getStudent().equals(complaint.getResult().getAssessor()))
                .filter(complaint -> instructorQueue || !caller.equals(complaint.getResult().getAssessor())).toList();

        return getSubmissionsWithComplaintsFromComplaints(complaints);
    }

    /**
     * This method gets all more feature requests of an exercise and returns them together with their corresponding submission in a DTO
     *
     * @param exerciseId the exerciseId of the exercise of which the complaints are fetched
     * @return a list of DTOs containing a complaint and its submission
     */
    public List<SubmissionWithComplaintDTO> getSubmissionsWithMoreFeedbackRequestsForExercise(Long exerciseId) {
        var requests = complaintRepository.findFeedbackRequestsForTutor(exerciseId, userRepository.getCurrentUserLogin());
        return getSubmissionsWithComplaintsFromComplaints(requests);
    }

    /**
     * Splits a list of complaints into a DTO containing the corresponding complaint and its submission
     *
     * @param complaints the list of complaints that should be split
     * @return the list of DTOs
     */
    private List<SubmissionWithComplaintDTO> getSubmissionsWithComplaintsFromComplaints(List<Complaint> complaints) {
        List<SubmissionWithComplaintDTO> submissionWithComplaintDTOs = new ArrayList<>();

        if (!complaints.isEmpty()) {
            var complaintMap = complaints.stream().collect(Collectors.toMap(complaint -> complaint.getResult().getId(), value -> value));
            // get the ids of all results which have a complaint, and with those fetch all their submissions
            List<Long> submissionIds = complaints.stream().map(complaint -> complaint.getResult().getSubmission().getId()).distinct().toList();

            // add each submission with its complaint to the DTO
            withSubmissions(findResultsBySubmission(submissionIds), null).forEach(submission -> {
                Optional<SubmissionResultRowDTO> complainedResult = submission.results().stream().filter(result -> Boolean.TRUE.equals(result.hasComplaint())).findFirst();
                if (complainedResult.isEmpty()) {
                    return;
                }
                Complaint complaintOfSubmission = complaintMap.get(complainedResult.get().id());
                prepareComplaint(complaintOfSubmission);
                SubmissionResponseDTO submissionDTO = SubmissionResponseDTO.ofWithoutParticipant(submission.withResults(result -> !result.isAthenaBased()));
                submissionWithComplaintDTOs.add(new SubmissionWithComplaintDTO(submissionDTO, ComplaintDTO.of(complaintOfSubmission)));
            });
        }

        return submissionWithComplaintDTOs;
    }

    /**
     * Helper method to prepare the complaint for the client
     *
     * @param complaint the complaint which gets prepared
     */
    private void prepareComplaint(Complaint complaint) {
        StudentParticipation studentParticipation = (StudentParticipation) complaint.getResult().getSubmission().getParticipation();
        studentParticipation.setParticipant(null);
        studentParticipation.setExercise(null);
        complaint.setParticipant(null);
    }

    /**
     * Search for all submissions fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged,
     * meaning that there is only a predefined portion of the result returned to the user, so that the server doesn't
     * have to send hundreds/thousands of submissions if there are that many in Artemis.
     *
     * @param search     DTO containing the search term and information required for pagination and sorting
     * @param exerciseId Id of the exercise the submissions belongs to
     * @return A wrapper object containing a list of all found submissions and the total number of pages
     */
    public SearchResultPageDTO<SubmissionResponseDTO> getSubmissionsOnPageWithSize(SearchTermPageableSearchDTO<String> search, Long exerciseId) {
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.STUDENT_PARTICIPATION);
        String searchTerm = search.getSearchTerm();
        Page<Long> participationIds = studentParticipationRepository.findIdPageByExerciseIdAndStudentName(exerciseId, searchTerm, pageable);
        if (participationIds.isEmpty()) {
            return new SearchResultPageDTO<>(List.of(), participationIds.getTotalPages());
        }

        Map<Long, List<SubmissionDateRowDTO>> submissionsByParticipation = submissionRepository.findSubmissionDatesByParticipationIds(participationIds.getContent()).stream()
                .collect(Collectors.groupingBy(SubmissionDateRowDTO::participationId));
        // This list does not report the assessors.
        Map<Long, List<SubmissionResultRowDTO>> results = findResultsBySubmission(
                submissionsByParticipation.values().stream().flatMap(Collection::stream).map(SubmissionDateRowDTO::id).toList());
        results.values().forEach(submissionResults -> submissionResults.replaceAll(SubmissionResultRowDTO::withoutAssessor));

        Map<Long, List<SubmissionResultRowDTO>> resultsOfLatestSubmissions = submissionsByParticipation.values().stream()
                .map(submissions -> submissions.stream().max(SubmissionDateRowDTO.OLDEST_FIRST).orElseThrow().id()).collect(Collectors.toMap(Function.identity(), results::get));
        Map<Long, SubmissionResponseDTO> latestSubmissions = withSubmissions(resultsOfLatestSubmissions, null).stream().collect(Collectors.toMap(row -> row.participation().id(),
                row -> SubmissionResponseDTO.ofWithParticipationSubmissions(row, submissionsByParticipation.get(row.participation().id()), results)));
        List<SubmissionResponseDTO> submissionsOnPage = participationIds.stream().map(latestSubmissions::get).filter(Objects::nonNull).toList();
        return new SearchResultPageDTO<>(submissionsOnPage, participationIds.getTotalPages());
    }
}
