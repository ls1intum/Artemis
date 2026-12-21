package de.tum.cit.aet.artemis.exam.service;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamScheduleDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamSubmissionGateDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamSubmissionGateDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.compare.DnDMapping;
import de.tum.cit.aet.artemis.quiz.domain.compare.SAMapping;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamSubmissionService {

    private static final Logger log = LoggerFactory.getLogger(ExamSubmissionService.class);

    private final ExamRepository examRepository;

    private final StudentExamRepository studentExamRepository;

    private final ParticipationService participationService;

    private final AuthorizationCheckService authorizationCheckService;

    public ExamSubmissionService(ExamRepository examRepository, StudentExamRepository studentExamRepository, ParticipationService participationService,
            AuthorizationCheckService authorizationCheckService) {
        this.examRepository = examRepository;
        this.studentExamRepository = studentExamRepository;
        this.participationService = participationService;
        this.authorizationCheckService = authorizationCheckService;
    }

    /**
     * Check if the submission is an exam submission and if so, check that the current user is allowed to submit.
     *
     * @param exercise the exercise for which a submission should be saved
     * @param user     the user that wants to submit
     */
    public void checkSubmissionAllowanceElseThrow(Exercise exercise, User user) {
        if (!isAllowedToSubmitDuringExam(exercise, user, false)) {
            throw new AccessForbiddenException("Submission not allowed for " + user.getLogin() + " for exercise " + exercise.getId() + " in the exam.");
        }
    }

    /**
     * Check if the user is allowed to submit (submission is in time & user's student exam has the exercise or it is a test run).
     * Note: if the exercise is not an exam, this method will return true
     *
     * @param exercise        the exercise for which a submission should be saved
     * @param user            the user that wants to submit
     * @param withGracePeriod whether the grace period should be taken into account or not
     * @return true if it is not an exam of if it is an exam and the submission is in time and the exercise is part of the user's student exam
     */
    public boolean isAllowedToSubmitDuringExam(Exercise exercise, User user, boolean withGracePeriod) {
        if (!exercise.isExamExercise()) {
            return true;
        }

        Exam exam = exercise.getExerciseGroup().getExam();
        Optional<StudentExamSubmissionGateDTO> optionalSubmissionGate = findSubmissionGateForUser(user, exam, exercise.getId());
        if (optionalSubmissionGate.isEmpty()) {
            // We check for practice exams here for performance issues as this will not be the case for all students who are participating in the exam
            // isAllowedToSubmitDuringExam is called everytime an exercise is saved (e.g. auto save every 30 seconds for every student) therefore it is best to limit
            // unnecessary database calls
            if (!isExamTestRunSubmission(exercise, user, exam)) {
                throw new EntityNotFoundException("Student exam with for userId \"" + user.getId() + "\" and examId \"" + exam.getId() + "\" does not exist");
            }
            return true;
        }
        StudentExamSubmissionGateDTO submissionGate = optionalSubmissionGate.get();

        // Users are only allowed to access exercises that are part of their own student exam. The database answered this
        // as part of the projection above, so the exercise collection never has to be loaded.
        if (!submissionGate.containsRequestedExercise()) {
            return false;
        }

        // if the student exam was already submitted, the user cannot save anymore
        if (submissionGate.isHandedIn()) {
            return false;
        }

        // Check that the submission is in time
        return isSubmissionInTime(exercise, submissionGate, withGracePeriod);
    }

    /**
     * Reads the values needed to decide whether the user may work on the exercise: membership of the exercise in the user's student exam, whether it was handed in
     * and the working time data.
     *
     * @param user       the user
     * @param exam       the exam
     * @param exerciseId the id of the requested exercise
     * @return the projection of the user's relevant student exam, if one exists
     */
    public Optional<StudentExamSubmissionGateDTO> findSubmissionGateForUser(User user, Exam exam, long exerciseId) {
        var now = ZonedDateTime.now();
        boolean practice = exam.isTestOrPractice(now);
        var submissionGates = studentExamRepository.findSubmissionGatesByUserIdAndExamId(user.getId(), exam.getId(), exerciseId, practice);
        if (exam.getExamMode().isReal()) {
            return submissionGates.stream().findFirst();
        }
        if (practice) {
            return submissionGates.stream().filter(submissionGate -> !submissionGate.isHandedIn()).findFirst();
        }
        if (submissionGates.size() < 2) {
            return submissionGates.stream().findFirst();
        }

        // Only overlapping supervised attempts need another read. Check the attempt that owns the actual save target,
        // even if it is already closed. Another attempt must never authorize a write to that participation.
        var owners = studentExamRepository.findAttemptIdsForLatestParticipation(user.getId(), exam.getId(), exerciseId);
        if (!owners.isEmpty()) {
            if (owners.size() > 1) {
                throw new AccessForbiddenException("The participation belongs to multiple student exams.");
            }
            return submissionGates.stream().filter(gate -> owners.contains(gate.studentExamId())).findFirst();
        }

        // Late starts have no participation yet. A handed-in attempt with the same exercise makes an unlinked save ambiguous.
        var matching = submissionGates.stream().filter(StudentExamSubmissionGateDTO::containsRequestedExercise).toList();
        var closed = matching.stream().filter(StudentExamSubmissionGateDTO::isHandedIn).findFirst();
        if (closed.isPresent()) {
            return closed;
        }
        // Prefer an active attempt. The caller still enforces the deadline, including any applicable grace period.
        return matching.stream().filter(gate -> !gate.hasWorkingTime() || StudentExam.individualEndDate(exam, gate.startedDate(), gate.workingTime()).isAfter(now)).findFirst()
                .or(() -> matching.stream().findFirst()).or(() -> submissionGates.stream().findFirst());
    }

    /**
     * Check if the submission is made as part of a test run exam
     * Only Instructors have access to test runs.
     *
     * @param exercise the exercise
     * @param user     the user
     * @param exam     the exam
     * @return returns whether the submission is part of a test run exam.
     */
    private boolean isExamTestRunSubmission(Exercise exercise, User user, Exam exam) {
        // Check if user is an instructor or admin
        if (authorizationCheckService.isAtLeastInstructorInCourse(exam.getCourse(), user)) {
            // fetch all testRuns for the instructor
            List<StudentExam> testRuns = studentExamRepository.findAllTestRunsWithExercisesByExamIdForUser(exam.getId(), user.getId());
            // if a test run contains the exercise, then the instructor is allowed to submit
            return testRuns.stream().anyMatch(testRun -> testRun.getExercises().contains(exercise));
        }
        // only instructors can access and submit to test runs
        return false;
    }

    /**
     * We want to prevent multiple submissions for text, modeling, file upload and quiz exercises. Therefore we check if
     * a submission for this exercise+student already exists.
     * - If a submission exists, we will always overwrite this submission, even if the id of the received submission
     * deviates from the one we've got from the database.
     * - If no submission exists (on creation) we allow adding one (implicitly via repository.save()).
     * <p>
     * TODO: we might want to move this to the SubmissionService
     *
     * The submission is modified in place, so the caller keeps the instance it passed in. What is returned instead is
     * the participation this call resolved, so the per-type save can reuse it rather than reading the same row again.
     * It is returned rather than left on the submission because {@code Submission#participation} is deserialized from
     * the request body: a caller that read it back off the submission would be trusting whatever participation the
     * client named. Two cases deliberately return null and leave the lookup to the caller: several participations,
     * where that lookup decides (and reports) which one applies, and a test run, where the lookup filters on
     * {@code testRun = FALSE} and would therefore select a different participation than this one.
     *
     * @param exercise   the exercise for which the submission should be saved
     * @param submission the submission, whose id is set in place when an earlier submission exists
     * @param user       the current user
     * @return the projected participation the caller may reuse, or null if the caller has to resolve it itself
     */
    @Nullable
    public StudentParticipationSubmitTargetDTO preventMultipleSubmissions(Exercise exercise, Submission submission, User user) {
        // Return immediately if it is not an exam submission or if it is a programming exercise or if it is a practice exam exercise
        if (!exercise.isExamExercise() || exercise instanceof ProgrammingExercise || !exercise.getExam().getExamMode().isReal()) {
            return null;
        }

        // A projection rather than the participation entity: loading that one pulls the whole exercise graph behind it,
        // which nothing here reads, and the caller already holds the exercise.
        List<ExamSubmissionGateDTO> participations = participationService.findExamSubmissionGate(exercise, user.getId());
        if (participations.isEmpty()) {
            return null;
        }
        // The rows are ordered graded first, then newest first. A test run added alongside the graded participation cannot
        // decide which submission is overwritten, and among several test runs the newest is the one the save writes.
        ExamSubmissionGateDTO existing = participations.getFirst();
        // Instead of creating a new submission, we want to overwrite the already existing submission. Therefore we set the
        // id of the received submission to the id of the existing submission. Without one, the id is cleared, so a client
        // id that names another participation's submission cannot decide which row is written.
        submission.setId(existing.existingSubmissionId());
        // Team participations are owned by a Team, not by a User, so they cannot be rebuilt from these fields. A file
        // upload needs the participation's existing submissions as well - FileUploadSubmissionService reads the previous
        // file off them to delete it when the name changed and to evict the cache when it did not, and the projection
        // does not carry them. Both callers resolve the participation themselves, exactly as they do when several exist.
        if (participations.size() == 1 && !existing.testRun() && !exercise.isTeamMode() && !(exercise instanceof FileUploadExercise)) {
            return new StudentParticipationSubmitTargetDTO(existing.participationId(), existing.initializationState(), existing.initializationDate(), existing.individualDueDate(),
                    existing.testRun(), null);
        }

        return null;
    }

    private boolean isSubmissionInTime(Exercise exercise, StudentExamSubmissionGateDTO submissionGate, boolean withGracePeriod) {
        // The exam has to be re-read rather than taken from exercise.getExerciseGroup().getExam(): callers may hold an
        // exercise that was loaded before the exam dates were last changed, and this check has to see the current dates.
        // ExamSubmissionServiceTest#testCheckSubmissionAllowance_isSubmissionInTime covers exactly that case.
        // Read only the dates, not the exam entity: this gate uses nothing else, and loading the entity also hydrates the
        // course through an eager association.
        ExamScheduleDTO examSchedule = examRepository.findScheduleById(exercise.getExerciseGroup().getExam().getId())
                .orElseThrow(() -> new EntityNotFoundException("Exam", exercise.getExerciseGroup().getExam().getId()));
        ZonedDateTime calculatedEndDate = withGracePeriod ? examSchedule.endDate().plusSeconds(Objects.requireNonNullElse(examSchedule.gracePeriod(), 0)) : examSchedule.endDate();
        if (submissionGate.hasWorkingTime()) {
            calculatedEndDate = submissionGate.individualEndDate(examSchedule, withGracePeriod);
        }
        if (calculatedEndDate == null) {
            // A practice exam has no end date before the student started it, because the working time counts from that start. Treat it as not in time
            // rather than as open-ended.
            return false;
        }
        return examSchedule.startDate().isBefore(ZonedDateTime.now()) && calculatedEndDate.isAfter(ZonedDateTime.now());
    }

    /**
     * Returns {@code true} if the drag and drop answer submitted answer of a quiz exercise are equal to each other
     * and {@code false} otherwise.
     *
     * @param answer1 a drag and drop submitted answer
     * @param answer2 a drag and drop submitted answer to be compared with {@code answer1} for equality
     * @return {@code true} if the answers are equal to each other and {@code false} otherwise
     */
    public static boolean isContentEqualTo(DragAndDropSubmittedAnswer answer1, DragAndDropSubmittedAnswer answer2) {
        // we use a record with dragItemId and dropLocationId and use streams to create those records for both submitted answers and compare them using sets
        Set<DnDMapping> mappings1 = answer1.toDnDMapping();
        Set<DnDMapping> mappings2 = answer2.toDnDMapping();
        return Objects.equals(mappings1, mappings2);
    }

    /**
     * Returns {@code true} if the multiple choice answer submitted answer of a quiz exercise are equal to each other
     * and {@code false} otherwise.
     *
     * @param answer1 a multiple choice submitted answer
     * @param answer2 a multiple choice submitted answer to be compared with {@code answer1} for equality
     * @return {@code true} if the answers are equal to each other and {@code false} otherwise
     */
    public static boolean isContentEqualTo(MultipleChoiceSubmittedAnswer answer1, MultipleChoiceSubmittedAnswer answer2) {
        // we compare if all selected options are the same by comparing the selection option id sets, e.g. (1,3,5) vs. (2,4,5)
        Set<Long> selections1 = answer1.toSelectedIds();
        Set<Long> selections2 = answer2.toSelectedIds();
        return Objects.equals(selections1, selections2);
    }

    /**
     * Returns {@code true} if the short answer submitted answer of a quiz exercise are equal to each other
     * and {@code false} otherwise.
     *
     * @param answer1 a short answer submitted answer
     * @param answer2 a short answer submitted answer to be compared with {@code answer1} for equality
     * @return {@code true} if the answers are equal to each other and {@code false} otherwise
     */
    public static boolean isContentEqualTo(ShortAnswerSubmittedAnswer answer1, ShortAnswerSubmittedAnswer answer2) {
        // we use a record with spotId and spotText and use streams to create those records for both submitted answers and compare them using sets
        Set<SAMapping> mappings1 = answer1.toSAMappings();
        Set<SAMapping> mappings2 = answer2.toSAMappings();
        return Objects.equals(mappings1, mappings2);
    }

    /**
     * Returns {@code true} if the quiz submissions are equal to each other
     * and {@code false} otherwise.
     *
     * @param submission1 a quiz submission
     * @param submission2 a quiz submission to be compared with {@code submission1} for equality
     * @return {@code true} if the quiz submissions are equal to each other and {@code false} otherwise
     */
    public static boolean isContentEqualTo(@Nullable QuizSubmission submission1, @Nullable QuizSubmission submission2) {
        if (submission1 == null && submission2 == null) {
            return true;
        }
        else if (submission1 == null || submission2 == null) {
            return false;
        }

        var answers1 = submission1.getSubmittedAnswers();
        var answers2 = submission2.getSubmittedAnswers();
        if (answers1.size() != answers2.size()) {
            return false;
        }

        for (var answer1 : answers1) {
            for (var answer2 : answers2) {
                QuizQuestion quizQuestion1 = answer1.getQuizQuestion();
                QuizQuestion quizQuestion2 = answer2.getQuizQuestion();

                // we should still be able to compare even if the quizQuestion or the quizQuestion id is null
                if (quizQuestion1 == null || quizQuestion1.getId() == null || quizQuestion2 == null || quizQuestion2.getId() == null
                        || quizQuestion1.getId().equals(quizQuestion2.getId())) {
                    if (!isContentEqualTo(answer1, answer2)) {
                        return false;
                    }
                }
            }
        }
        // we did not find any differences
        return true;
    }

    /**
     * Returns {@code true} if the quiz submissions are equal to each other
     * and {@code false} otherwise.
     *
     * @param answer1 a quiz submission
     * @param answer2 a quiz submission to be compared with {@code submission1} for equality
     * @return {@code true} if the quiz submissions are equal to each other and {@code false} otherwise; unsupported or
     *         mismatched answer types are logged and also yield {@code false}
     */
    public static boolean isContentEqualTo(SubmittedAnswer answer1, SubmittedAnswer answer2) {
        return switch (answer1) {
            case DragAndDropSubmittedAnswer dndSubmittedAnswer1 when answer2 instanceof DragAndDropSubmittedAnswer dndSubmittedAnswer2 ->
                isContentEqualTo(dndSubmittedAnswer1, dndSubmittedAnswer2);
            case MultipleChoiceSubmittedAnswer mcSubmittedAnswer1 when answer2 instanceof MultipleChoiceSubmittedAnswer mcSubmittedAnswer2 ->
                isContentEqualTo(mcSubmittedAnswer1, mcSubmittedAnswer2);
            case ShortAnswerSubmittedAnswer shortAnswerSubmittedAnswer1 when answer2 instanceof ShortAnswerSubmittedAnswer shortAnswerSubmittedAnswer2 ->
                isContentEqualTo(shortAnswerSubmittedAnswer1, shortAnswerSubmittedAnswer2);
            default -> {
                log.error("Cannot compare {} and {} for equality, classes unknown", answer1, answer2);
                yield false;
            }
        };
    }

    /**
     * Returns {@code true} if the text submissions are equal to each other
     * and {@code false} otherwise.
     *
     * @param submission1 a text submission
     * @param submission2 a text submission to be compared with {@code submission1} for equality
     * @return {@code true} if the text submissions are equal to each other and {@code false} otherwise
     */
    public static boolean isContentEqualTo(@Nullable TextSubmission submission1, @Nullable TextSubmission submission2) {
        if (submission1 == null && submission2 == null) {
            return true;
        }
        else if (submission1 == null || submission2 == null) {
            return false;
        }
        return Objects.equals(submission1.getText(), submission2.getText());
    }

    /**
     * Returns {@code true} if the modeling submissions are equal to each other
     * and {@code false} otherwise.
     *
     * @param submission1 a modeling submission
     * @param submission2 a modeling submission to be compared with {@code submission1} for equality
     * @return {@code true} if the modeling submissions are equal to each other and {@code false} otherwise
     */
    public static boolean isContentEqualTo(@Nullable ModelingSubmission submission1, @Nullable ModelingSubmission submission2) {
        if (submission1 == null && submission2 == null) {
            return true;
        }
        else if (submission1 == null || submission2 == null) {
            return false;
        }
        return Objects.equals(submission1.getModel(), submission2.getModel()) && Objects.equals(submission1.getExplanationText(), submission2.getExplanationText());
    }
}
